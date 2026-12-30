import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** The updater's decisions; replacing a real packaged app is tested by scripts/test_update.sh. */
class UpdaterTest {
    @Test
    void versionsCompareAsNumbers() {
        assertTrue(Changelog.compareVersions("1.10.0", "1.9.3") > 0);
        assertTrue(Changelog.compareVersions("1.1.0", "2.0.0") < 0);
        assertEquals(0, Changelog.compareVersions("1.2", "1.2.0"));
    }

    @Test
    void changelogGivesReleasedVersionsSinceTheLastOne() {
        List<Changelog.Entry> all = Changelog.parse("""
                # Changelog
                ## [Unreleased]
                - not out yet
                ## [1.3.0] - 2027-01-05
                ### New
                - Rings & <moons>
                ## [1.2.0] - 2026-12-24
                - Updates
                ## [1.1.0]
                - Old
                """.replace("\n", "\r\n"));
        assertEquals(List.of("1.3.0", "1.2.0", "1.1.0"), all.stream().map(Changelog.Entry::version).toList());
        assertEquals("2027-01-05", all.get(0).date());
        assertEquals("", all.get(2).date());
        List<Changelog.Entry> news = Changelog.since(all, "1.1.0");
        assertEquals(2, news.size());
        String html = Changelog.toHtml(news);
        assertTrue(html.contains("Rings &amp; &lt;moons&gt;"), html);
        assertFalse(html.contains("not out yet"));
    }

    /** The project's own changelog reads as publish.ps1 and the app expect. */
    @Test
    void theProjectChangelogIsWellFormed() throws IOException {
        String text = Files.readString(Path.of("CHANGELOG.md"));
        assertTrue(text.contains("## [Unreleased]"));
        List<Changelog.Entry> all = Changelog.parse(text);
        assertFalse(all.isEmpty());
        for (int i = 0; i < all.size(); i++) {
            assertTrue(all.get(i).body().contains("- "), all.get(i).version());
            if (i > 0) assertTrue(Changelog.compareVersions(all.get(i - 1).version(), all.get(i).version()) > 0);
        }
    }

    @Test
    void onlyPlainNamesAreTakenFromARelease() throws IOException {
        Properties p = new Properties();
        p.setProperty("version", "1.2.0");
        p.setProperty("k.file", "Orrerium-1.2.0-setup.exe");
        p.setProperty("k.sha256", "AB".repeat(32));
        assertEquals("ab".repeat(32), Updater.Release.of(p, "k", "z").sha256());
        assertNull(Updater.Release.of(p, "k", "z").zip());
        p.setProperty("z.file", "Orrerium-1.2.0-windows-x64.zip");
        assertNull(Updater.Release.of(p, "k", "z").zip(), "its size is needed too");
        p.setProperty("z.size", "129645102");
        assertEquals(129645102, Updater.Release.of(p, "k", "z").zipSize());
        p.setProperty("z.file", "../x.zip");
        assertNull(Updater.Release.of(p, "k", "z").zip());
        assertThrows(IOException.class, () -> Updater.Release.of(p, "other", "z"));
        for (String bad : List.of("../x.exe", "a/b.zip", "C:\\x.exe", "")) {
            p.setProperty("k.file", bad);
            assertThrows(IOException.class, () -> Updater.Release.of(p, "k", "z"), bad);
        }
    }

    @Test
    void unzipStaysInsideItsFolder(@TempDir Path dir) throws IOException {
        Path good = zip(dir.resolve("good.zip"), "Orrerium/app/a.txt"), bad = zip(dir.resolve("bad.zip"), "../escaped.txt");
        Updater.unzip(good, dir.resolve("out"));
        assertEquals("hi", Files.readString(dir.resolve("out/Orrerium/app/a.txt")));
        assertThrows(IOException.class, () -> Updater.unzip(bad, dir.resolve("out")));
        assertFalse(Files.exists(dir.resolve("escaped.txt")));
    }

    /** A web server for {@code body} that can send parts (not "the last n bytes": GitHub's refuses that), and breaks off after {@code most} bytes of an answer. */
    private static com.sun.net.httpserver.HttpServer serve(byte[] body, boolean parts, int most, List<String> asked) throws IOException {
        var s = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/", x -> {
            String r = x.getRequestHeaders().getFirst("Range");
            asked.add(String.valueOf(r));
            int from = 0, to = body.length;
            if (parts && r != null) {
                String[] ends = r.substring(6).split("-", -1);
                if (ends[0].isEmpty()) { x.sendResponseHeaders(501, -1); x.close(); return; }
                from = Integer.parseInt(ends[0]);
                if (!ends[1].isEmpty()) to = Math.min(to, Integer.parseInt(ends[1]) + 1);
                if (from >= to) { x.sendResponseHeaders(416, -1); x.close(); return; }
                x.getResponseHeaders().add("Content-Range", "bytes " + from + "-" + (to - 1) + "/" + body.length);
                x.sendResponseHeaders(206, to - from);
            } else x.sendResponseHeaders(200, body.length);
            x.getResponseBody().write(body, from, Math.min(most, to - from));
            x.getResponseBody().flush();
            if (most < to - from) throw new IOException("cut off");
            x.close();
        });
        s.start();
        return s;
    }

    private static String url(com.sun.net.httpserver.HttpServer s) { return "http://127.0.0.1:" + s.getAddress().getPort() + "/f"; }

    private static byte[] noise(int n, long seed) {
        byte[] b = new byte[n];
        new java.util.Random(seed).nextBytes(b);
        return b;
    }

    @Test
    void aDownloadGoesOnWhereItStopped(@TempDir Path dir) throws Exception {
        byte[] body = noise(300_000, 1);
        String sha = Updater.sha256(Files.write(dir.resolve("whole"), body));
        List<String> asked = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        Path f = dir.resolve("f"), part = dir.resolve("f.part");
        try (var http = java.net.http.HttpClient.newHttpClient()) {
            var s = serve(body, true, 120_000, asked);
            try {
                Files.write(part, java.util.Arrays.copyOf(body, 1000));             // from an earlier run
                Updater.download(http, url(s), f, sha, _ -> { });
                assertArrayEquals(body, Files.readAllBytes(f));
                assertFalse(Files.exists(part));
                assertEquals("bytes=1000-", asked.getFirst());
                assertTrue(asked.size() >= 3, "it was cut off twice: " + asked);
                Files.write(part, body);                                            // all there, but not yet checked
                Updater.download(http, url(s), f, sha, _ -> { });
            } finally { s.stop(0); }
            for (boolean parts : new boolean[]{true, false}) {
                s = serve(body, parts, body.length, asked);
                try {
                    Files.write(part, noise(5000, 2));                              // of something else
                    Updater.download(http, url(s), f, sha, _ -> { });
                    assertArrayEquals(body, Files.readAllBytes(f));
                    assertThrows(IOException.class, () -> Updater.download(http, url0(asked, body), f, "0".repeat(64), _ -> { }));
                    assertFalse(Files.exists(part), "a damaged download is not kept");
                } finally { s.stop(0); }
            }
        }
    }

    private static String url0(List<String> asked, byte[] body) throws IOException { return url(serve(body, true, body.length, asked)); }

    @Test
    void onlyWhatChangedIsFetched(@TempDir Path dir) throws Exception {
        byte[] map = noise(900_000, 3), oldJar = noise(40_000, 4), newJar = noise(41_000, 5);
        var bytes = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bytes)) {
            z.putNextEntry(new ZipEntry("Orrerium/app/"));
            for (Object[] e : new Object[][]{{"app/map.jpg", map}, {"app/app.jar", newJar}, {"app/notes.txt", "new".repeat(500).getBytes()}, {"Orrerium.exe", "exe".getBytes()}}) {
                z.putNextEntry(new ZipEntry("Orrerium/" + e[0]));
                z.write((byte[]) e[1]);
            }
        }
        Path have = dir.resolve("have");
        Files.createDirectories(have.resolve("app"));
        Files.write(have.resolve("app/map.jpg"), map);
        Files.write(have.resolve("app/app.jar"), oldJar);
        Files.writeString(have.resolve("Orrerium.exe"), "exe");
        List<String> asked = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        try (var http = java.net.http.HttpClient.newHttpClient()) {
            var s = serve(bytes.toByteArray(), true, Integer.MAX_VALUE, asked);
            try {
                String u = url(s);
                List<Integer> percent = new java.util.ArrayList<>();
                ZipParts p = new ZipParts(http, () -> java.net.http.HttpRequest.newBuilder(java.net.URI.create(u)), bytes.size(), percent::add);
                Path out = dir.resolve("out/Orrerium");
                assertTrue(p.unpack(have, "Orrerium/", dir.resolve("out")));
                assertArrayEquals(map, Files.readAllBytes(out.resolve("app/map.jpg")));
                assertArrayEquals(newJar, Files.readAllBytes(out.resolve("app/app.jar")));
                assertEquals("new".repeat(500), Files.readString(out.resolve("app/notes.txt")));
                assertEquals("exe", Files.readString(out.resolve("Orrerium.exe")));
                assertTrue(p.received() < 400_000, p.received() + " bytes");
                assertEquals(100, percent.getLast());
                assertFalse(new ZipParts(http, () -> java.net.http.HttpRequest.newBuilder(java.net.URI.create(u)), bytes.size() + 1, _ -> { })
                        .unpack(have, "Orrerium/", dir.resolve("out1")), "not the zip that was announced");
                Files.delete(have.resolve("app/map.jpg"));                          // nearly all of it is new
                assertFalse(p.unpack(have, "Orrerium/", dir.resolve("out2")));
                assertFalse(Files.exists(dir.resolve("out2")));
            } finally { s.stop(0); }
            var plain = serve(bytes.toByteArray(), false, Integer.MAX_VALUE, asked);
            try {
                String u = url(plain);
                assertFalse(new ZipParts(http, () -> java.net.http.HttpRequest.newBuilder(java.net.URI.create(u)), bytes.size(), _ -> { }).unpack(have, "Orrerium/", dir.resolve("out3")));
            } finally { plain.stop(0); }
        }
    }

    private static Path zip(Path file, String entry) throws IOException {
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(file))) {
            z.putNextEntry(new ZipEntry(entry));
            z.write("hi".getBytes());
        }
        return file;
    }
}
