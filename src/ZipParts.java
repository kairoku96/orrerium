import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntConsumer;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/**
 * Unpacks a zip on a web server by fetching only what changed. A zip ends with a list of its files
 * and their checksums: those a folder already has are copied from there, and only the others' bytes
 * are asked for. Most of an update is maps and the Java runtime, which seldom change.
 * Unix permissions and symbolic links are kept: a Mac app needs both.
 */
final class ZipParts {
    /** A file in the zip: where its header starts, its size there and unpacked, and its Unix mode (0: none given). */
    record Item(String name, int method, long crc, long packed, long size, long at, int mode) {
        boolean folder() { return name.endsWith("/"); }
        boolean link() { return (mode & 0170000) == 0120000; }
    }
    private record Range(long from, long to, List<Item> items) { }

    /** The end of the zip that is read first; the list of files is far smaller. */
    private static final int TAIL = 1 << 18;
    /** Files nearer than this in the zip are fetched together, with what lies between. */
    private static final int GAP = 1 << 16;
    /** With more than this share of the zip to fetch, the whole of it is as well: that can be resumed. */
    private static final double MOST = 0.6;
    /** Requests, and files copied, at the same time. */
    private static final int AT_ONCE = 6;

    private final HttpClient http;
    private final java.util.function.Supplier<HttpRequest.Builder> request;
    /** The zip's length. It has to be known: GitHub's server refuses to be asked for "the last n bytes". */
    private final long total;
    private final IntConsumer percent;
    /** Where the first answer came from, after redirects: the other parts are asked for there. */
    private volatile java.net.URI found;
    private long received, wanted;

    ZipParts(HttpClient http, java.util.function.Supplier<HttpRequest.Builder> request, long total, IntConsumer percent) {
        this.http = http;
        this.request = request;
        this.total = total;
        this.percent = percent;
    }

    /** Bytes received so far. */
    synchronized long received() { return received; }

    private synchronized void got(int n) {
        received += n;
        if (wanted > 0) percent.accept((int) Math.min(100, 100 * received / wanted));
    }

    /**
     * Unpack into {@code into}, taking from {@code have} what is the same there; {@code top} is the
     * folder in the zip that {@code have} is a copy of. False, with nothing written, if the server
     * can't send parts or there is little to gain.
     */
    boolean unpack(Path have, String top, Path into) throws IOException, InterruptedException {
        byte[] tail = get(Math.max(0, total - TAIL), total);
        List<Item> all = tail == null ? null : list(tail, total);
        if (all == null) return false;
        long end = total;                                         // of an item: where the next begins, or the zip's end
        List<Range> ranges = new ArrayList<>();
        List<Item> same = new ArrayList<>();
        List<Item> ordered = new ArrayList<>(all);
        ordered.sort(Comparator.comparingLong(Item::at));
        long bytes = 0;
        for (int i = 0; i < ordered.size(); i++) {
            Item e = ordered.get(i);
            if (e.folder()) continue;
            if (e.method != 0 && e.method != 8) return false;
            if (e.name.startsWith(top) && same(inside(have, e.name.substring(top.length())), e)) { same.add(e); continue; }
            long from = e.at, to = i + 1 < ordered.size() ? ordered.get(i + 1).at : end;
            Range last = ranges.isEmpty() ? null : ranges.getLast();
            if (last != null && from - last.to < GAP) {
                ranges.removeLast();
                bytes -= last.to - last.from;
                last.items.add(e);
                ranges.add(new Range(last.from, to, last.items));
            } else ranges.add(new Range(from, to, new ArrayList<>(List.of(e))));
            bytes += ranges.getLast().to - ranges.getLast().from;
        }
        if (bytes > MOST * total) return false;
        synchronized (this) { wanted = received + bytes; }

        for (Item e : all) if (e.folder()) Files.createDirectories(inside(into, e.name));
        List<Callable<Void>> work = new ArrayList<>();
        List<Item> links = java.util.Collections.synchronizedList(new ArrayList<>());
        List<byte[]> targets = new ArrayList<>();
        for (Range r : ranges) work.add(() -> {
            byte[] b = get(r.from, r.to);
            if (b == null) throw new IOException("a part of the download is missing");
            for (Item e : r.items) {
                byte[] data = e.link() ? unpacked(b, (int) (e.at - r.from), e) : null;
                if (data == null) write(b, (int) (e.at - r.from), e, inside(into, e.name));
                else synchronized (links) { links.add(e); targets.add(data); }
            }
            return null;
        });
        for (Item e : same) {
            Path from = inside(have, e.name.substring(top.length()));
            if (e.link()) synchronized (links) { links.add(e); targets.add(target(from)); }
            else work.add(() -> { copy(from, e, inside(into, e.name)); return null; });
        }
        all(work);
        // Links last, so that no file is written through one; and none may lead out of the folder.
        for (int i = 0; i < links.size(); i++) {
            Path to = inside(into, links.get(i).name), target = Path.of(new String(targets.get(i), StandardCharsets.UTF_8));
            if (target.isAbsolute() || !to.resolveSibling(target).normalize().startsWith(into.normalize()))
                throw new IOException("bad link in the download: " + links.get(i).name);
            Files.createDirectories(to.getParent());
            Files.createSymbolicLink(to, target);
        }
        return true;
    }

    /** Do all of {@code work}, a few at a time; the first failure ends it. */
    private static void all(List<Callable<Void>> work) throws IOException, InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(AT_ONCE, Thread.ofPlatform().daemon().name("update-part-", 0).priority(Thread.MIN_PRIORITY).factory());
        try {
            List<Future<Void>> jobs = new ArrayList<>();
            for (Callable<Void> w : work) jobs.add(pool.submit(w));
            for (Future<Void> j : jobs) j.get();
        } catch (ExecutionException e) {
            throw e.getCause() instanceof IOException io ? io : new IOException(e.getCause());
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(1, java.util.concurrent.TimeUnit.MINUTES);       // the folder may be emptied next
        }
    }

    /** The bytes from {@code from} up to {@code to}; null if the server sends no parts, or the zip isn't as long as it should be. */
    private byte[] get(long from, long to) throws IOException, InterruptedException {
        HttpRequest.Builder q = request.get().header("Range", "bytes=" + from + "-" + (to - 1));
        if (found != null) q.uri(found);
        HttpResponse<InputStream> r = http.send(q.build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = r.body()) {
            if (r.statusCode() != 206 || !r.headers().firstValue("Content-Range").orElse("").equals("bytes " + from + "-" + (to - 1) + "/" + total))
                return null;
            found = r.uri();
            byte[] b = new byte[(int) (to - from)];
            for (int n = 0, k; n < b.length; n += k) {
                k = in.read(b, n, b.length - n);
                if (k < 0) throw new IOException("the download was cut off");
                got(k);
            }
            return b;
        }
    }

    /** The files listed at the end of a zip of {@code total} bytes; null if the list isn't all in {@code tail}, or is of a kind not read here. */
    static List<Item> list(byte[] tail, long total) {
        ByteBuffer b = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN);
        int p = tail.length - 22;
        while (p >= 0 && b.getInt(p) != 0x06054b50) p--;
        if (p < 0) return null;
        int n = b.getShort(p + 10) & 0xFFFF;
        long size = b.getInt(p + 12) & 0xFFFFFFFFL, at = b.getInt(p + 16) & 0xFFFFFFFFL, start = at - (total - tail.length);
        if (n == 0xFFFF || at == 0xFFFFFFFFL || start < 0 || start + size > p) return null;
        List<Item> out = new ArrayList<>();
        int q = (int) start;
        for (int i = 0; i < n; i++) {
            if (q + 46 > p || b.getInt(q) != 0x02014b50) return null;
            int name = b.getShort(q + 28) & 0xFFFF, extra = b.getShort(q + 30) & 0xFFFF, note = b.getShort(q + 32) & 0xFFFF;
            if (q + 46 + name > p) return null;
            out.add(new Item(new String(tail, q + 46, name, StandardCharsets.UTF_8), b.getShort(q + 10) & 0xFFFF, b.getInt(q + 16) & 0xFFFFFFFFL,
                    b.getInt(q + 20) & 0xFFFFFFFFL, b.getInt(q + 24) & 0xFFFFFFFFL, b.getInt(q + 42) & 0xFFFFFFFFL,
                    tail[q + 5] == 3 ? b.getInt(q + 38) >>> 16 : 0));
            q += 46 + name + extra + note;
        }
        return out;
    }

    private static Path inside(Path root, String name) throws IOException {
        Path to = root.resolve(name).normalize();
        if (!to.startsWith(root.normalize())) throw new IOException("bad path in the download: " + name);
        return to;
    }

    private static boolean same(Path f, Item e) throws IOException {
        CRC32 c = new CRC32();
        if (e.link()) {
            if (!Files.isSymbolicLink(f)) return false;
            c.update(target(f));
            return c.getValue() == e.crc;
        }
        if (!Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS) || Files.size(f) != e.size) return false;
        try (InputStream in = new CheckedInputStream(Files.newInputStream(f), c)) { in.transferTo(java.io.OutputStream.nullOutputStream()); }
        return c.getValue() == e.crc;
    }

    private static byte[] target(Path link) throws IOException {
        return Files.readSymbolicLink(link).toString().getBytes(StandardCharsets.UTF_8);
    }

    /** The contents only: on a Mac, a copy that brought the "downloaded" mark along would be stopped at its first start. */
    private static void copy(Path from, Item e, Path to) throws IOException {
        Files.createDirectories(to.getParent());
        try (InputStream in = Files.newInputStream(from); var out = Files.newOutputStream(to, java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE)) {
            in.transferTo(out);
        }
        permit(to, e);
    }

    private static void permit(Path f, Item e) throws IOException {
        if (e.mode == 0 || !f.getFileSystem().supportedFileAttributeViews().contains("posix")) return;
        EnumSet<PosixFilePermission> p = EnumSet.noneOf(PosixFilePermission.class);
        PosixFilePermission[] bits = PosixFilePermission.values();              // owner's r w x, the group's, the others': bits 8 to 0
        for (int i = 0; i < 9; i++) if ((e.mode >> (8 - i) & 1) != 0) p.add(bits[i]);
        Files.setPosixFilePermissions(f, p);
    }

    /** Unpack one file whose header is at {@code p} of {@code b}, and check it. */
    private static void write(byte[] b, int p, Item e, Path to) throws IOException {
        Files.createDirectories(to.getParent());
        Files.write(to, unpacked(b, p, e), java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE);
        permit(to, e);
    }

    private static byte[] unpacked(byte[] b, int p, Item e) throws IOException {
        ByteBuffer h = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        if (p + 30 > b.length || h.getInt(p) != 0x04034b50) throw new IOException("the download was damaged");
        int at = p + 30 + (h.getShort(p + 26) & 0xFFFF) + (h.getShort(p + 28) & 0xFFFF);
        if (at + e.packed > b.length) throw new IOException("the download was damaged");
        InputStream raw = new ByteArrayInputStream(b, at, (int) e.packed);
        CRC32 c = new CRC32();
        Inflater inf = new Inflater(true);
        byte[] data;
        try (InputStream in = e.method == 0 ? raw : new InflaterInputStream(raw, inf)) {
            data = in.readAllBytes();
        } finally { inf.end(); }
        c.update(data);
        if (data.length != e.size || c.getValue() != e.crc) throw new IOException("the download was damaged");
        return data;
    }
}
