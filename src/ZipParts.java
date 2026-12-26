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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/**
 * Unpacks a zip on a web server by fetching only what changed. A zip ends with a list of its files
 * and their checksums: those a folder already has are copied from there, and only the others' bytes
 * are asked for. Most of an update is maps and the Java runtime, which seldom change.
 */
final class ZipParts {
    /** A file in the zip: where its header starts, and its size there and unpacked. */
    record Item(String name, int method, long crc, long packed, long size, long at) {
        boolean folder() { return name.endsWith("/"); }
    }
    private record Range(long from, long to, List<Item> items) { }

    /** The end of the zip that is read first; the list of files is far smaller. */
    private static final int TAIL = 1 << 18;
    /** Files nearer than this in the zip are fetched together, with what lies between. */
    private static final int GAP = 1 << 16;
    /** With more than this share of the zip to fetch, the whole of it is as well: that can be resumed. */
    private static final double MOST = 0.6;

    private final HttpClient http;
    private final java.util.function.Supplier<HttpRequest.Builder> request;
    /** Bytes received so far. */
    long received;

    ZipParts(HttpClient http, java.util.function.Supplier<HttpRequest.Builder> request) { this.http = http; this.request = request; }

    /**
     * Unpack into {@code into}, taking from {@code have} what is the same there; {@code top} is the
     * folder in the zip that {@code have} is a copy of. False, with nothing written, if the server
     * can't send parts or there is little to gain.
     */
    boolean unpack(Path have, String top, Path into) throws IOException, InterruptedException {
        long[] total = new long[1];
        byte[] tail = get("bytes=-" + TAIL, total);
        List<Item> all = tail == null ? null : list(tail, total[0]);
        if (all == null) return false;
        long end = total[0];                                         // of an item: where the next begins, or the zip's end
        List<Range> ranges = new ArrayList<>();
        List<Item> same = new ArrayList<>();
        List<Item> ordered = new ArrayList<>(all);
        ordered.sort(Comparator.comparingLong(Item::at));
        long wanted = 0;
        for (int i = 0; i < ordered.size(); i++) {
            Item e = ordered.get(i);
            if (e.folder()) continue;
            if (e.method != 0 && e.method != 8) return false;
            if (e.name.startsWith(top) && same(inside(have, e.name.substring(top.length())), e)) { same.add(e); continue; }
            long from = e.at, to = i + 1 < ordered.size() ? ordered.get(i + 1).at : end;
            Range last = ranges.isEmpty() ? null : ranges.getLast();
            if (last != null && from - last.to < GAP) {
                ranges.removeLast();
                wanted -= last.to - last.from;
                last.items.add(e);
                ranges.add(new Range(last.from, to, last.items));
            } else ranges.add(new Range(from, to, new ArrayList<>(List.of(e))));
            wanted += ranges.getLast().to - ranges.getLast().from;
        }
        if (wanted > MOST * total[0]) return false;

        for (Item e : all) if (e.folder()) Files.createDirectories(inside(into, e.name));
        for (Item e : same) {
            Path to = inside(into, e.name);
            Files.createDirectories(to.getParent());
            Files.copy(inside(have, e.name.substring(top.length())), to);
        }
        for (Range r : ranges) {
            byte[] b = get("bytes=" + r.from + "-" + (r.to - 1), total);
            if (b == null || b.length != r.to - r.from) throw new IOException("a part of the download is missing");
            for (Item e : r.items) write(b, (int) (e.at - r.from), e, inside(into, e.name));
        }
        return true;
    }

    /** The bytes of a range, and the whole's length; null if the server sends no parts. */
    private byte[] get(String range, long[] total) throws IOException, InterruptedException {
        HttpResponse<InputStream> r = http.send(request.get().header("Range", range).build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = r.body()) {
            var m = java.util.regex.Pattern.compile("bytes \\d+-\\d+/(\\d+)").matcher(r.headers().firstValue("Content-Range").orElse(""));
            if (r.statusCode() != 206 || !m.matches()) return null;
            total[0] = Long.parseLong(m.group(1));
            byte[] b = in.readAllBytes();
            received += b.length;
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
                    b.getInt(q + 20) & 0xFFFFFFFFL, b.getInt(q + 24) & 0xFFFFFFFFL, b.getInt(q + 42) & 0xFFFFFFFFL));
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
        if (!Files.isRegularFile(f) || Files.size(f) != e.size) return false;
        CRC32 c = new CRC32();
        try (InputStream in = new CheckedInputStream(Files.newInputStream(f), c)) { in.transferTo(java.io.OutputStream.nullOutputStream()); }
        return c.getValue() == e.crc;
    }

    /** Unpack one file whose header is at {@code p} of {@code b}, and check it. */
    private static void write(byte[] b, int p, Item e, Path to) throws IOException {
        ByteBuffer h = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        if (p + 30 > b.length || h.getInt(p) != 0x04034b50) throw new IOException("the download was damaged");
        int data = p + 30 + (h.getShort(p + 26) & 0xFFFF) + (h.getShort(p + 28) & 0xFFFF);
        if (data + e.packed > b.length) throw new IOException("the download was damaged");
        Files.createDirectories(to.getParent());
        InputStream raw = new ByteArrayInputStream(b, data, (int) e.packed);
        CRC32 c = new CRC32();
        Inflater inf = new Inflater(true);
        try (InputStream in = new CheckedInputStream(e.method == 0 ? raw : new InflaterInputStream(raw, inf), c)) {
            Files.copy(in, to);
        } finally { inf.end(); }
        if (Files.size(to) != e.size || c.getValue() != e.crc) throw new IOException("the download was damaged");
    }
}
