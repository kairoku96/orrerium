import javax.swing.*;
import java.awt.*;
import java.net.URI;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * The updater's face: a strip above the view saying a new version is ready, the Help menu's
 * <i>Check for updates</i>, and the <i>What's new</i> window shown once after an update.
 * The strip shows only while the search bar does, so a lesson, a cinematic or a hidden UI is never
 * interrupted; whatever is answered, a downloaded update goes in when the app closes.
 */
final class UpdateBar extends JPanel {
    private final JFrame frame;
    /** Leaves the app the usual way (settings saved); {@link #beforeExit} runs as part of it. */
    private final Runnable quit;
    /** What the updater itself remembers: the version that ran last. */
    private final AppSettings memory = AppSettings.load(AppSettings.file("updates.properties"), "Orrerium - updates");
    boolean automatic = true;

    private Updater.Ready ready;
    private boolean restart, dismissed, busy;
    /** The user asked for the update being fetched, so the strip shows how far it is. */
    private boolean watched;
    private String fetching;
    private final JLabel progress = new JLabel();

    UpdateBar(JFrame frame, Runnable quit, BooleanSupplier uiShown) {
        super(new FlowLayout(FlowLayout.CENTER, 10, 4));
        this.frame = frame;
        this.quit = quit;
        setBackground(new Color(52, 92, 168));
        setVisible(false);
        new Timer(500, _ -> {
            boolean show = (ready != null ? !dismissed : watched && fetching != null) && uiShown.getAsBoolean();
            if (show != isVisible()) { setVisible(show); frame.revalidate(); }
        }).start();
    }

    /** Once the window is up: shows what an update brought, then looks for the next one, at every launch. */
    void start() {
        // A copy older than the updater left settings behind but no version: those were 1.1.0 or less.
        String last = memory.get("version", java.nio.file.Files.exists(AppSettings.file()) ? "1.1.0" : null), now = Updater.version();
        if (now != null) {
            if (last != null && last.matches("\\d+(\\.\\d+)*")) {
                List<Changelog.Entry> news = Changelog.since(Changelog.parse(Changelog.read()), last);
                if (!news.isEmpty()) later(1500, () -> showNews(news));
            }
            if (!now.equals(last)) { memory.put("version", now); memory.save(); }
        }
        if (!Updater.available()) return;
        Thread.ofPlatform().daemon().name("update-cleanup").start(() -> {
            Updater.cleanUp();                                    // first: it empties the folder an update is put together in
            SwingUtilities.invokeLater(() -> { if (automatic) check(false); });
        });
    }

    private static void later(int ms, Runnable r) {
        Timer t = new Timer(ms, _ -> r.run());
        t.setRepeats(false);
        t.start();
    }

    /** Looks for a new version in the background. {@code asked}: the user did, so say how it went. */
    void check(boolean asked) {
        if (!Updater.available()) {
            if (asked) say("This copy runs from the source code. Update it with git pull.");
            return;
        }
        if (ready != null) { dismissed = false; return; }
        if (busy) { watched |= asked; return; }
        busy = true;
        watched = asked;
        if (asked) frame.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        Thread.ofPlatform().daemon().name("update-check").priority(Thread.MIN_PRIORITY).start(() -> {
            Updater.Ready found = null;
            Exception error = null;
            try {
                Updater.Release rel = Updater.look();
                if (rel != null) {
                    SwingUtilities.invokeLater(() -> fetching(rel.version()));
                    int[] shown = {-1};
                    found = Updater.prepare(rel, p -> {
                        synchronized (shown) { if (p <= shown[0]) return; shown[0] = p; }
                        SwingUtilities.invokeLater(() -> progress.setText(p < 100 ? "Downloading Orrerium " + rel.version() + "\u2026 " + p + "%"
                                : "Checking Orrerium " + rel.version() + "\u2026"));
                    });
                }
            } catch (Exception e) { error = e; }
            Updater.Ready r = found;
            Exception failed = error;
            SwingUtilities.invokeLater(() -> {
                busy = false;
                fetching = null;
                frame.setCursor(Cursor.getDefaultCursor());
                if (r != null) offer(r);
                else if (failed != null) {
                    System.err.println("Update check: " + failed);
                    if (watched) sayFailed(failed);
                } else if (watched) say("Orrerium " + Updater.version() + " is the newest version.");
            });
        });
    }

    /** There is a new version, and it is on its way. */
    private void fetching(String version) {
        fetching = version;
        frame.setCursor(Cursor.getDefaultCursor());
        progress.setText("Downloading Orrerium " + version + "\u2026");
        progress.setForeground(Color.WHITE);
        removeAll();
        add(progress);
    }

    private void offer(Updater.Ready r) {
        ready = r;
        removeAll();
        JLabel text = new JLabel("Orrerium " + r.version() + " is ready to install.");
        text.setForeground(Color.WHITE);
        JButton now = new JButton("Restart now"), later = new JButton("Later");
        later.setToolTipText("It is installed when you close Orrerium");
        for (JButton b : new JButton[]{now, later}) b.setFocusable(false);      // keys stay with the view
        now.addActionListener(_ -> { restart = true; quit.run(); });
        later.addActionListener(_ -> dismissed = true);
        add(text);
        add(now);
        add(later);
    }

    /** The last step of closing the app: hands a downloaded update to the installer script. */
    void beforeExit() {
        if (ready == null) return;
        try { Updater.applyOnExit(ready, restart); }
        catch (Exception e) { System.err.println("Update not installed: " + e); }
    }

    private void say(String text) {
        JOptionPane.showMessageDialog(frame, text, "Updates", JOptionPane.INFORMATION_MESSAGE);
    }

    private void sayFailed(Exception e) {
        String why = e instanceof Updater.CannotUpdate ? e.getMessage()
                : "Couldn't get the update. Check the internet connection and try again.";
        Object[] choices = {"Open the download page", "Close"};
        if (JOptionPane.showOptionDialog(frame, why, "Updates", JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE,
                null, choices, choices[1]) != 0) return;
        try { Desktop.getDesktop().browse(URI.create(Updater.RELEASES + "/latest")); }
        catch (Exception x) { say("The download page is " + Updater.RELEASES); }
    }

    void showAllNews() {
        List<Changelog.Entry> all = Changelog.parse(Changelog.read());
        if (all.isEmpty()) say("This copy has no changelog.");
        else showNews(all);
    }

    private void showNews(List<Changelog.Entry> entries) {
        JOptionPane.showMessageDialog(frame, newsPane(entries), "What's new in Orrerium", JOptionPane.PLAIN_MESSAGE);
    }

    static JComponent newsPane(List<Changelog.Entry> entries) {
        JEditorPane page = new JEditorPane("text/html", Changelog.toHtml(entries));
        page.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
        page.setEditable(false);
        page.setCaretPosition(0);
        // No sideways scrolling: the text wraps to the window.
        JScrollPane scroll = new JScrollPane(page, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setPreferredSize(new Dimension(460, 380));
        return scroll;
    }
}
