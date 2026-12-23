import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** {@code CHANGELOG.md} as the app shows it: the released versions, newest first, and their notes. */
final class Changelog {
    private Changelog() { }

    /** One version's section; {@code body} is its Markdown (### headings, - bullets, plain lines). */
    record Entry(String version, String date, String body) { }

    private static final Pattern HEADING = Pattern.compile("## \\[(\\d+(?:\\.\\d+)*)](?:\\s*-\\s*(\\S+))?.*");

    /** The file packed beside the assets, or the one in the project folder; "" if there is none. */
    static String read() {
        Path assets = Assets.DIR.toAbsolutePath().getParent();
        try {
            return assets == null ? "" : Files.readString(assets.resolve("CHANGELOG.md"), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    /** The released versions in file order; the Unreleased section is left out. */
    static List<Entry> parse(String markdown) {
        List<Entry> out = new ArrayList<>();
        String version = null, date = null;
        StringBuilder body = new StringBuilder();
        for (String line : (markdown + "\n## end").lines().toList()) {
            if (line.startsWith("## ")) {
                if (version != null) out.add(new Entry(version, date, body.toString().strip()));
                Matcher m = HEADING.matcher(line);
                version = m.matches() ? m.group(1) : null;
                date = version != null && m.group(2) != null ? m.group(2) : "";
                body.setLength(0);
            } else {
                body.append(line).append('\n');
            }
        }
        return out;
    }

    /** The entries newer than {@code version}; all of them if it is null. */
    static List<Entry> since(List<Entry> entries, String version) {
        return entries.stream().filter(e -> version == null || compareVersions(e.version(), version) > 0).toList();
    }

    /** Compares dotted version numbers part by part: 1.10.0 is newer than 1.9, and 1.2 equals 1.2.0. */
    static int compareVersions(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int c = Integer.compare(i < x.length ? Integer.parseInt(x[i]) : 0, i < y.length ? Integer.parseInt(y[i]) : 0);
            if (c != 0) return c;
        }
        return 0;
    }

    static String toHtml(List<Entry> entries) {
        StringBuilder h = new StringBuilder("<html><body>");
        for (Entry e : entries) {
            h.append("<p style='font-size:14pt'><b>").append(e.version()).append("</b>");
            if (!e.date().isEmpty()) h.append("&nbsp;&nbsp;<span style='font-size:10pt'>").append(escape(e.date())).append("</span>");
            h.append("</p>");
            boolean list = false;
            for (String line : e.body().lines().toList()) {
                boolean bullet = line.startsWith("- ");
                if (list && !bullet && !line.isBlank()) { h.append("</ul>"); list = false; }
                if (bullet) {
                    if (!list) { h.append("<ul style='margin-left:18px;margin-top:2px'>"); list = true; }
                    h.append("<li style='margin-bottom:4px'>").append(escape(line.substring(2))).append("</li>");
                } else if (line.startsWith("### ")) {
                    h.append("<p><b>").append(escape(line.substring(4))).append("</b></p>");
                } else if (!line.isBlank()) {
                    h.append("<p>").append(escape(line)).append("</p>");
                }
            }
            if (list) h.append("</ul>");
        }
        return h.append("</body></html>").toString();
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
