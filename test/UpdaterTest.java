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
        assertEquals("ab".repeat(32), Updater.Release.of(p, "k").sha256());
        assertThrows(IOException.class, () -> Updater.Release.of(p, "other"));
        for (String bad : List.of("../x.exe", "a/b.zip", "C:\\x.exe", "")) {
            p.setProperty("k.file", bad);
            assertThrows(IOException.class, () -> Updater.Release.of(p, "k"), bad);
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

    private static Path zip(Path file, String entry) throws IOException {
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(file))) {
            z.putNextEntry(new ZipEntry(entry));
            z.write("hi".getBytes());
        }
        return file;
    }
}
