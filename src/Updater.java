import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Updates a packaged copy of the app from its GitHub releases, which {@code publish.ps1} and the
 * Packages workflow make. {@link #look} reads the newest release's {@code latest.properties}; {@link #prepare}
 * then fetches only the files that changed ({@link ZipParts}) from the release's zip of the app. If that
 * can't be done it downloads this copy's whole installer (going on where an earlier try stopped) and checks
 * its SHA-256. {@link #applyOnExit} then starts a small script that waits for the app to close and puts the
 * new version in place:
 * <ul>
 *   <li>Windows: replaces the app's own files in its folder. In an installed copy (no {@code portable.txt})
 *       that is safe for the installer too: a later setup .exe, or uninstalling, clears the whole folder.
 *       With the whole installer, it runs that instead;</li>
 *   <li>macOS: replaces the .app bundle.</li>
 * </ul>
 * All but the setup .exe first run the new copy's self-test, and keep the old files until the new version has
 * started ({@link #cleanUp}). Run from source there is nothing to replace, so {@link #available} is false.
 *
 * <p>{@code -Dsss.update=now} (or {@code restart}) updates without a window, for
 * {@code scripts/test_update.sh}; {@code -Dsss.update.url} reads the release from elsewhere.
 */
final class Updater {
    static final String RELEASES = "https://github.com/kairoku96/orrerium/releases";

    private static final String OS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
    private static final boolean WINDOWS = OS.startsWith("windows"), MAC = OS.startsWith("mac");
    /** What the Windows app folder holds; an update replaces these and leaves anything else there alone. */
    private static final List<String> APP_FILES = List.of("app", "runtime", "Orrerium.exe", "Orrerium.ico", "portable.txt");
    private static final String STAGING = ".orrerium-update";

    /** A verified download, ready to go in: {@code staged} is the new app, or the setup .exe. */
    record Ready(String version, Path staged) { }

    /** Why this copy can't update itself, in words for the user. */
    static final class CannotUpdate extends IOException {
        CannotUpdate(String message) { super(message); }
    }

    /** This copy's version, from the packaged launcher; null when run from source. */
    static String version() { return System.getProperty("jpackage.app-version"); }

    /** The packaged launcher (Orrerium.exe, or Orrerium.app/Contents/MacOS/Orrerium), or null. */
    private static Path launcher() {
        String p = System.getProperty("jpackage.app-path");
        return p == null ? null : Path.of(p).toAbsolutePath();
    }

    static boolean available() { return version() != null && launcher() != null && (WINDOWS || MAC); }

    /** The folder holding Orrerium.exe, or the .app bundle. */
    private static Path appRoot() { return WINDOWS ? launcher().getParent() : launcher().getParent().getParent().getParent(); }
    private static boolean portable() { return WINDOWS && Files.exists(appRoot().resolve("portable.txt")); }
    /** Where the new app is unpacked: on the same disk as the old one, so that swapping them is a rename. */
    private static Path staging() { return (WINDOWS ? appRoot() : appRoot().getParent()).resolve(STAGING); }
    private static Path downloads() { return AppSettings.file("updates"); }

    // ---- Finding and fetching ----------------------------------------------------------------------

    /** Another folder or server to read the release from, in tests; null for GitHub. */
    private static String base() { return System.getProperty("sss.update.url"); }

    private static HttpClient client() {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NORMAL).build();
    }

    /** The newest release if it is newer than this copy; null if it isn't. One small file, but call it off the event thread. */
    static Release look() throws Exception {
        try (HttpClient http = client()) {
            HttpResponse<String> r = http.send(ask(base() != null ? base() + "/latest.properties"
                    : RELEASES + "/latest/download/latest.properties").timeout(Duration.ofSeconds(10)).build(), HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() == 404) return null;                    // nothing released yet
            if (r.statusCode() != 200) throw new IOException("the release list answered " + r.statusCode());
            Properties latest = new Properties();
            latest.load(new java.io.StringReader(r.body()));
            Release rel = Release.of(latest, key(), zipKey());
            return Changelog.compareVersions(rel.version(), version()) <= 0 ? null : rel;
        }
    }

    /** Fetches and checks {@code rel}, telling {@code percent} how far it is. Call it off the event thread. */
    static synchronized Ready prepare(Release rel, IntConsumer percent) throws Exception {
        if (!alone()) throw new CannotUpdate("Another Orrerium window is already getting the update.");
        try (HttpClient http = client()) {
            boolean swap = MAC || portable(), writable = Files.isWritable(staging().getParent());
            if (swap && !writable)
                throw new CannotUpdate("Orrerium " + rel.version() + " is out, but this copy is in a folder it can't change.");
            Files.createDirectories(downloads());
            Path file = downloads().resolve(rel.file());
            String from = (base() != null ? base() : RELEASES + "/download/v" + rel.version()) + "/";
            boolean had = Files.isRegularFile(file) && sha256(file).equals(rel.sha256());
            if (!had && writable && rel.zip() != null) {
                Path app = stageChanges(http, from + rel.zip(), rel.zipSize(), percent);
                if (app != null) return new Ready(rel.version(), app);
            }
            if (!had) download(http, from + rel.file(), file, rel.sha256(), percent);
            return new Ready(rel.version(), swap ? stage(file) : file);
        }
    }

    /**
     * Download {@code url} to {@code file} and check it. What arrives is kept beside it until it is
     * all there: a lost connection, or quitting the app, only holds it up.
     */
    static void download(HttpClient http, String url, Path file, String sha256, IntConsumer percent) throws Exception {
        Path part = file.resolveSibling(file.getFileName() + ".part");
        boolean whole = !Files.exists(part);                       // nothing in it is from an earlier try
        for (int failed = 0; ; ) {
            long have = Files.exists(part) ? Files.size(part) : 0;
            try {
                HttpRequest.Builder q = ask(url);
                if (have > 0) q.header("Range", "bytes=" + have + "-");
                HttpResponse<InputStream> d = http.send(q.build(), HttpResponse.BodyHandlers.ofInputStream());
                try (InputStream in = d.body()) {
                    boolean more = d.statusCode() == 206 && d.headers().firstValue("Content-Range").orElse("").startsWith("bytes " + have + "-");
                    if (more || d.statusCode() == 200) {
                        try (var out = Files.newOutputStream(part, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                                more ? StandardOpenOption.APPEND : StandardOpenOption.TRUNCATE_EXISTING)) {
                            long got = more ? have : 0, all = got + d.headers().firstValueAsLong("Content-Length").orElse(0);
                            byte[] b = new byte[1 << 16];
                            for (int n; (n = in.read(b)) >= 0; ) {
                                out.write(b, 0, n);
                                got += n;
                                if (all > 0) percent.accept((int) Math.min(100, 100 * got / all));
                            }
                        }
                    } else if (d.statusCode() != 416)              // (416: there is no more)
                        throw new CannotFetch("the download answered " + d.statusCode());
                }
            } catch (CannotFetch e) {
                throw e;
            } catch (IOException e) {
                // Go on from there, unless it keeps failing without getting anywhere.
                failed = Files.exists(part) && Files.size(part) > have ? 0 : failed + 1;
                if (failed >= 3) throw e;
                Thread.sleep(1000L * failed);
                continue;
            }
            if (sha256(part).equals(sha256)) break;
            Files.delete(part);
            if (whole) throw new IOException("the download was damaged");
            whole = true;                                          // what was there was of something else: once more from the start
        }
        Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
    }

    /** The server's answer is no. */
    private static final class CannotFetch extends IOException {
        CannotFetch(String message) { super(message); }
    }

    /** The new version put together from this copy's files and the few that changed; null if the whole has to be downloaded. */
    private static Path stageChanges(HttpClient http, String url, long size, IntConsumer percent) throws Exception {
        try {
            emptyStaging();
            String name = WINDOWS ? "Orrerium" : "Orrerium.app";
            ZipParts z = new ZipParts(http, () -> ask(url), size, percent);
            if (!z.unpack(appRoot(), name + "/", staging())) return null;
            Path app = staging().resolve(name);
            if (MAC) run(120, "/usr/bin/codesign", "--verify", "--deep", "--strict", app.toString());
            else if (!portable()) Files.deleteIfExists(app.resolve("portable.txt"));      // the zip is the portable copy's
            run(120, app.resolve(WINDOWS ? "Orrerium.exe" : "Contents/MacOS/Orrerium").toString());
            System.out.println("Downloaded " + (z.received() + 1023) / 1024 + " KB of changes");
            return app;
        } catch (IOException e) {
            System.err.println("Updating by parts: " + e);
            return null;
        }
    }

    private static void emptyStaging() throws IOException {
        deleteTree(staging());
        Files.createDirectories(staging());
        if (WINDOWS) Files.setAttribute(staging(), "dos:hidden", true);
    }

    /** This copy's entry in {@code latest.properties}. */
    private static String key() {
        if (WINDOWS) return portable() ? "windows-portable" : "windows-setup";
        return System.getProperty("os.arch").equals("aarch64") ? "mac-arm64" : "mac-x64";
    }

    /** This copy's app as a zip, to fetch only the changes from: its entry in {@code latest.properties}. */
    private static String zipKey() { return WINDOWS ? "windows-portable" : key() + "-zip"; }

    /**
     * One installer of a release, and the zip of the same app (null if it has none). The names end up
     * in paths and URLs, so only plain ones are taken.
     */
    record Release(String version, String file, String sha256, String zip, long zipSize) {
        private static final String NAME = "[A-Za-z0-9][A-Za-z0-9._-]*";

        static Release of(Properties p, String key, String zipKey) throws IOException {
            String v = p.getProperty("version", ""), f = p.getProperty(key + ".file", ""),
                    sha = p.getProperty(key + ".sha256", "").toLowerCase(Locale.ROOT);
            if (!v.matches("\\d{1,6}(\\.\\d{1,6}){0,3}") || !f.matches(NAME) || !sha.matches("[0-9a-f]{64}"))
                throw new IOException("the release has no usable " + key + " entry");
            String zip = p.getProperty(zipKey + ".file", ""), size = p.getProperty(zipKey + ".size", "");
            boolean parts = zip.matches(NAME) && size.matches("[1-9]\\d{0,11}");
            return new Release(v, f, sha, parts ? zip : null, parts ? Long.parseLong(size) : 0);
        }
    }

    private static HttpRequest.Builder ask(String url) {
        return HttpRequest.newBuilder(URI.create(url)).header("User-Agent", "Orrerium").timeout(Duration.ofSeconds(30));
    }

    static String sha256(Path file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new DigestInputStream(Files.newInputStream(file), md)) {
            in.transferTo(java.io.OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(md.digest());
    }

    // ---- Unpacking ---------------------------------------------------------------------------------

    /** Unpacks the download beside the running app and runs the new copy's self-test. */
    private static Path stage(Path file) throws Exception {
        emptyStaging();
        Path app, exe;
        if (WINDOWS) {
            unzip(file, staging());
            app = staging().resolve("Orrerium");
            exe = app.resolve("Orrerium.exe");
        } else {
            Path mount = Files.createTempDirectory("orrerium-update");
            run(120, "hdiutil", "attach", "-nobrowse", "-readonly", "-noautoopen", "-mountpoint", mount.toString(), file.toString());
            try {
                app = staging().resolve("Orrerium.app");
                run(300, "ditto", mount.resolve("Orrerium.app").toString(), app.toString());
            } finally {
                run(60, "hdiutil", "detach", "-force", mount.toString());
            }
            exe = app.resolve("Contents/MacOS/Orrerium");
        }
        run(120, exe.toString());        // with -Dsss.selftest: see run()
        return app;
    }

    /** Runs a program to its end; an error if it fails. The new app sees the self-test flag and nothing else does. */
    private static void run(int seconds, String... command) throws Exception {
        ProcessBuilder b = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
        b.environment().put("JAVA_TOOL_OPTIONS", "-Dsss.selftest=1");
        Process p = b.start();
        if (!p.waitFor(seconds, TimeUnit.SECONDS)) { p.destroyForcibly(); throw new IOException(command[0] + " did not finish"); }
        if (p.exitValue() != 0) throw new IOException(command[0] + " failed (" + p.exitValue() + ")");
    }

    static void unzip(Path zip, Path into) throws IOException {
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                Path to = into.resolve(e.getName()).normalize();
                if (!to.startsWith(into.normalize())) throw new IOException("bad path in the download: " + e.getName());
                if (e.isDirectory()) { Files.createDirectories(to); continue; }
                Files.createDirectories(to.getParent());
                Files.copy(in, to);
            }
        }
    }

    // ---- Putting it in place -----------------------------------------------------------------------

    /** Starts the script that installs {@code r} once every window of this copy has closed. Exit right after. */
    static void applyOnExit(Ready r, boolean restart) throws IOException {
        Path script = downloads().resolve(WINDOWS ? "apply.ps1" : "apply.sh"), log = downloads().resolve("update.log");
        Files.writeString(script, WINDOWS ? WINDOWS_SCRIPT : MAC_SCRIPT, StandardCharsets.US_ASCII);
        List<String> c = new ArrayList<>();
        if (WINDOWS) {
            c.addAll(List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-ExecutionPolicy", "Bypass",
                    "-File", script.toString(), "-Root", appRoot().toString(), "-New", r.staged().toString(), "-Log", log.toString()));
            if (restart) c.add("-Restart");
        } else {
            c.addAll(List.of("/bin/sh", script.toString(), Long.toString(ProcessHandle.current().pid()),
                    appRoot().toString(), r.staged().toString(), restart ? "restart" : "quit"));
        }
        new ProcessBuilder(c).directory(downloads().toFile())            // not the app folder, which it renames
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile())).start();
    }

    /**
     * After an update: removes the replaced files, now that the new version has started, and old
     * downloads. The names are exactly those {@link #applyOnExit}'s scripts leave behind.
     */
    static synchronized void cleanUp() {
        try {
            if (!alone()) return;                               // the update there is another window's
            deleteTree(staging());
            if (WINDOWS) for (String n : APP_FILES) deleteTree(appRoot().resolve(n + ".old"));
            else deleteTree(appRoot().resolveSibling(".Orrerium.app.old"));
            if (!Files.isDirectory(downloads())) return;
            try (DirectoryStream<Path> files = Files.newDirectoryStream(downloads(), "Orrerium-*")) {
                for (Path f : files) {
                    var m = java.util.regex.Pattern.compile("Orrerium-(\\d+(?:\\.\\d+)*)-.*").matcher(f.getFileName().toString());
                    if (m.matches() && Changelog.compareVersions(m.group(1), version()) <= 0) Files.delete(f);
                }
            }
        } catch (Exception e) {
            System.err.println("Update clean-up: " + e);        // tried again at the next start
        }
    }

    private static java.nio.channels.FileLock lock;

    /** Whether the update folders are this process's to change: the first window has them until it closes. */
    private static boolean alone() throws IOException {
        if (lock != null) return true;
        Files.createDirectories(downloads());
        var c = java.nio.channels.FileChannel.open(downloads().resolve("lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        lock = c.tryLock();
        if (lock == null) c.close();
        return lock != null;
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return;
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
                if (WINDOWS) f.toFile().setWritable(true);        // jlink's files are read-only
                Files.deleteIfExists(f);
                return FileVisitResult.CONTINUE;
            }
            // Already gone: a second window of the app is tidying up too.
            @Override public FileVisitResult visitFileFailed(Path f, IOException e) throws IOException {
                if (e instanceof NoSuchFileException) return FileVisitResult.CONTINUE;
                throw e;
            }
            @Override public FileVisitResult postVisitDirectory(Path d, IOException e) throws IOException {
                Files.deleteIfExists(d);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /** {@code -Dsss.update=now|restart}: check, download, and install on exit, with no window. */
    static boolean runHeadless(boolean restart) {
        if (!available()) { System.out.println("Not a packaged copy: nothing to update"); return false; }
        cleanUp();
        try {
            Release rel = look();
            Ready r = rel == null ? null : prepare(rel, _ -> { });
            System.out.println(r == null ? "Orrerium " + version() + " is up to date" : "Installing Orrerium " + r.version());
            if (r != null) applyOnExit(r, restart);
            return true;
        } catch (Exception e) {
            System.out.println("Update failed: " + e);
            return false;
        }
    }

    // ASCII only: Windows PowerShell reads a script without a byte-order mark in the system code page.
    private static final String WINDOWS_SCRIPT = """
            param([string]$Root, [string]$New, [string]$Log, [switch]$Restart)
            $ErrorActionPreference = 'Stop'
            function Log($t) { Add-Content -LiteralPath $Log -Encoding UTF8 -Value "$(Get-Date -Format s) $t" -ErrorAction SilentlyContinue }
            function Running { @(Get-Process Orrerium -ErrorAction SilentlyContinue | Where-Object { $_.Path -and $_.Path.StartsWith("$Root\\", 'OrdinalIgnoreCase') }) }
            $exe = Join-Path $Root 'Orrerium.exe'
            try {
                for ($i = 0; (Running) -and $i -lt 240; $i++) { Start-Sleep -Milliseconds 250 }
                if (Running) { throw 'another Orrerium window is still open' }
                if ($New -like '*.exe') {
                    # A folder chosen at install time has to be named again. Its short form has no spaces
                    # to be lost between the setup program and msiexec.
                    $opts = @('/passive', '/norestart')
                    if ($Root -ne (Join-Path $env:LOCALAPPDATA 'Programs\\Orrerium')) {
                        $opts += 'INSTALLDIR=' + (New-Object -ComObject Scripting.FileSystemObject).GetFolder($Root).ShortPath
                    }
                    $code = (Start-Process -FilePath $New -ArgumentList $opts -Wait -PassThru).ExitCode
                    if ($code -ne 0 -and $code -ne 3010) { throw "the installer ended with code $code" }
                } else {
                    $done = @()
                    try {
                        foreach ($item in Get-ChildItem -LiteralPath $New -Force) {
                            $to = Join-Path $Root $item.Name
                            # A virus scanner may hold a file for a moment: try for 15 s.
                            for ($try = 1; ; $try++) {
                                try {
                                    if (Test-Path -LiteralPath $to) {
                                        if (Test-Path -LiteralPath "$to.old") { Remove-Item -LiteralPath "$to.old" -Recurse -Force }
                                        Move-Item -LiteralPath $to -Destination "$to.old"
                                    }
                                    if ($done -notcontains $to) { $done += $to }
                                    Move-Item -LiteralPath $item.FullName -Destination $to
                                    break
                                } catch { if ($try -ge 30) { throw }; Start-Sleep -Milliseconds 500 }
                            }
                        }
                    } catch {
                        foreach ($to in $done) {
                            if (Test-Path -LiteralPath $to) { Remove-Item -LiteralPath $to -Recurse -Force }
                            if (Test-Path -LiteralPath "$to.old") { Move-Item -LiteralPath "$to.old" -Destination $to }
                        }
                        throw
                    }
                    # An installed copy: the version Windows shows in its list of apps.
                    if (-not (Test-Path -LiteralPath (Join-Path $Root 'portable.txt'))) { try {
                        $ver = (Select-String -LiteralPath (Join-Path $Root 'app\\Orrerium.cfg') -Pattern 'app-version=([0-9.]+)').Matches[0].Groups[1].Value
                        Get-ChildItem 'HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall' -ErrorAction SilentlyContinue |
                            Where-Object { $_.GetValue('DisplayName') -eq 'Orrerium' -and $_.GetValue('WindowsInstaller') -eq 1 } |
                            Set-ItemProperty -Name DisplayVersion -Value $ver
                    } catch { Log "the list of apps still shows the old version: $_" } }
                }
                Log "installed $New"
            } catch { Log "update failed, the old version stays: $_" }
            if ($Restart -and (Test-Path -LiteralPath $exe)) { Start-Process -FilePath $exe -WorkingDirectory $env:USERPROFILE }
            """;

    private static final String MAC_SCRIPT = """
            #!/bin/sh
            # apply.sh <pid of the app> <Orrerium.app> <new Orrerium.app> <restart|quit>
            old="$(dirname "$2")/.Orrerium.app.old"
            i=0
            while kill -0 "$1" 2>/dev/null && [ $i -lt 240 ]; do sleep 0.25; i=$((i + 1)); done
            if kill -0 "$1" 2>/dev/null; then
                echo "$(date) update failed, the old version stays: it is still open"
                exit 1
            fi
            rm -rf "$old"
            if mv "$2" "$old" && mv "$3" "$2"; then
                echo "$(date) installed $3"
            else
                if [ ! -e "$2" ] && [ -e "$old" ]; then mv "$old" "$2"; fi
                echo "$(date) update failed, the old version stays"
            fi
            if [ "$4" = restart ]; then open "$2"; fi
            """;
}
