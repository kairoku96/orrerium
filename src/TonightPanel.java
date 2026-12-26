import javax.swing.*;
import java.awt.*;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** "Tonight's sky", docked beside the view: {@link Tonight}'s report for the observer's place, each entry one click from the sky. */
final class TonightPanel extends JPanel {

    interface Host {
        SkyView sky();
        /** Set the clock to {@code sim} and look at a body from the ground, or toward (az, alt) if {@code target} is null. */
        void show(double sim, String target, double azDeg, double altDeg);
    }

    private static final int W = 300;
    private static final Color CARD = new Color(26, 33, 54), INK = LessonStudio.INK, DIM = LessonStudio.DIM;
    private final Host host;
    private final JPanel list = new JPanel() {
        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    };
    private final JScrollPane scroll;
    private SwingWorker<Tonight.Report, Void> worker;
    private boolean guessed;
    private ZoneId zone;

    TonightPanel(Host host, Runnable onClose) {
        this.host = host;
        setLayout(new BorderLayout());
        setPreferredSize(new Dimension(W + 56, 10));
        setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, new Color(60, 70, 100)));
        JPanel head = new JPanel(new BorderLayout());
        head.setBorder(BorderFactory.createEmptyBorder(10, 14, 8, 12));
        JLabel title = new JLabel("Tonight's sky");
        title.setFont(LessonStudio.uiFont(Font.BOLD, 19f));
        head.add(title, BorderLayout.WEST);
        JButton close = new JButton("✕");
        close.addActionListener(_ -> onClose.run());
        head.add(close, BorderLayout.EAST);
        add(head, BorderLayout.NORTH);
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        list.setBorder(BorderFactory.createEmptyBorder(0, 14, 14, 14));
        JPanel top = new JPanel(new BorderLayout());
        top.add(list, BorderLayout.NORTH);
        scroll = new JScrollPane(top, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(18);
        add(scroll, BorderLayout.CENTER);
    }

    /** Work tonight out for the observer's place and the real date. */
    void refresh() {
        SkyView s = host.sky();
        guessed = !s.placeChosen();
        if (guessed) s.guessPlace();
        String place = s.placeName;
        double lat = s.latDeg, lon = s.lonDeg, now = Tonight.simOf(java.time.Instant.now());
        zone = s.zone;
        if (worker != null) worker.cancel(true);
        list.removeAll();
        placeCard(place, null);
        list.add(text("Working out your sky…", 13f, DIM));
        relayout();
        worker = new SwingWorker<>() {
            protected Tonight.Report doInBackground() { return Tonight.report(Tonight.observer(place, lat, lon, zone, now), now); }
            protected void done() {
                if (isCancelled()) return;
                try { fill(place, get()); }
                catch (Exception e) {
                    list.removeAll();
                    placeCard(place, null);
                    list.add(text("Tonight's sky couldn't be worked out: " + e.getMessage(), 13f, INK));
                    relayout();
                }
            }
        };
        worker.execute();
    }

    private void relayout() { list.revalidate(); list.repaint(); }

    private void placeCard(String place, Tonight.Report r) {
        JPanel c = card();
        c.add(text("<b>" + esc(place) + "</b>", 15f, INK));
        if (r != null) {
            c.add(text(Tonight.local(r.noon(), zone).format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.ENGLISH)), 13f, INK));
            c.add(gap(4));
            if (r.sunUpAllDay()) c.add(text("The Sun doesn't set here tonight, so the sky stays bright.", 13f, DIM));
            else if (Double.isNaN(r.sunset())) c.add(text("The Sun doesn't rise here today.", 13f, DIM));
            else {
                c.add(text("Sunset " + clock(r.sunset()) + "&nbsp;&nbsp;•&nbsp;&nbsp;Sunrise " + clock(r.sunrise()), 13f, DIM));
                c.add(text(Double.isNaN(r.darkFrom()) || Double.isNaN(r.darkTo()) ? "It doesn't get completely dark tonight."
                        : "Fully dark from " + clock(r.darkFrom()) + " to " + clock(r.darkTo()), 13f, DIM));
            }
        }
        if (guessed) c.add(text("This place is a guess. Choose yours for the right times.", 13f, LessonStudio.ORANGE));
        c.add(gap(6));
        c.add(button("Change place…", () -> { host.sky().showLocationDialog(); refresh(); }));
        list.add(c);
        list.add(gap(10));
    }

    private void fill(String place, Tonight.Report r) {
        list.removeAll();
        placeCard(place, r);

        heading("The Moon");
        JPanel m = card();
        boolean south = host.sky().latDeg < 0;
        JLabel moon = new JLabel(text("<b>" + MoonLesson.phaseName(r.phase()) + "</b><br>" + Math.round(100 * r.lit()) + "% lit", 14f, INK).getText());
        moon.setFont(LessonStudio.uiFont(Font.PLAIN, 14f));
        moon.setForeground(INK);
        moon.setIcon(new MoonIcon(r.phase(), south));
        moon.setIconTextGap(12);
        moon.setAlignmentX(LEFT_ALIGNMENT);
        m.add(moon);
        m.add(gap(4));
        String up = Double.isNaN(r.moonRise()) ? "" : "Rises " + clock(r.moonRise()), down = Double.isNaN(r.moonSet()) ? "" : "Sets " + clock(r.moonSet());
        boolean riseFirst = !(r.moonSet() < r.moonRise());
        String both = (riseFirst ? up : down) + (up.isEmpty() || down.isEmpty() ? "" : "&nbsp;&nbsp;•&nbsp;&nbsp;") + (riseFirst ? down : up);
        if (!both.isEmpty()) m.add(text(both, 13f, DIM));
        boolean full = r.nextFull() < r.nextNew();
        m.add(text("Next " + (full ? "full" : "new") + " moon: " + date(full ? r.nextFull() : r.nextNew()), 13f, DIM));
        list.add(m);
        list.add(gap(10));

        heading("Planets you can see");
        if (r.planets().isEmpty()) list.add(text("None tonight: they are all too close to the Sun, or too low.", 13f, DIM));
        for (Tonight.Planet p : r.planets()) {
            JPanel c = card();
            c.add(text("<b>" + p.name() + "</b>", 15f, LessonKit.planetColor(p.name())));
            c.add(text(p.how(), 13f, INK));
            c.add(text("Best at " + clock(p.best()) + ": look " + facing(p.az()) + ", " + height(p.alt()) + ".", 13f, INK));
            c.add(text("In view from " + clock(p.from()) + " to " + clock(p.to()), 13f, DIM));
            c.add(gap(6));
            c.add(button("Show me", () -> host.show(p.best(), p.name(), p.az(), p.alt())));
            list.add(c);
            list.add(gap(8));
        }

        heading("Coming up");
        for (Tonight.Event e : r.events()) {
            JPanel c = card();
            c.add(text("<b>" + esc(e.title()) + "</b>", 14f, INK));
            c.add(text(date(e.sim()) + ", " + clock(e.sim()), 13f, LessonStudio.ACCENT));
            c.add(text(esc(e.text()), 13f, INK));
            c.add(gap(6));
            c.add(button("Show me", () -> host.show(e.sim(), e.target(), e.az(), e.alt())));
            list.add(c);
            list.add(gap(8));
        }
        relayout();
        SwingUtilities.invokeLater(() -> scroll.getVerticalScrollBar().setValue(0));
    }

    // ------------------------------------------------------------------ wording

    private static final String[] WAYS = {"north", "northeast", "east", "southeast", "south", "southwest", "west", "northwest"};
    static String facing(double az) { return WAYS[(int) Math.round(((az % 360) + 360) % 360 / 45) % 8]; }
    /** Height in fists at arm's length (10° each), as the lesson "Reading the Sky" measures it. */
    static String height(double alt) {
        if (alt > 75) return "almost straight up";
        int f = Math.max(1, (int) Math.round(alt / 10));
        return f == 1 ? "about 1 fist above the horizon" : "about " + f + " fists above the horizon";
    }
    private String clock(double t) { return Double.isNaN(t) ? "—" : Tonight.local(t, zone).format(DateTimeFormatter.ofPattern("HH:mm")); }
    private String date(double t) {
        var d = Tonight.local(t, zone);
        boolean thisYear = d.getYear() == java.time.ZonedDateTime.now(zone).getYear();
        return d.format(DateTimeFormatter.ofPattern(thisYear ? "EEE, MMM d" : "MMM d, yyyy", Locale.ENGLISH));
    }
    private static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;"); }

    // ------------------------------------------------------------------ pieces

    private void heading(String s) {
        JLabel l = new JLabel(s);
        l.setFont(LessonStudio.uiFont(Font.BOLD, 14f));
        l.setForeground(LessonStudio.SUN_C);
        l.setBorder(BorderFactory.createEmptyBorder(4, 0, 6, 0));
        l.setAlignmentX(LEFT_ALIGNMENT);
        list.add(l);
    }
    private static JPanel card() {
        JPanel p = new JPanel() {
            @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
        };
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBackground(CARD);
        p.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        p.setAlignmentX(LEFT_ALIGNMENT);
        return p;
    }
    private static Component gap(int h) { return Box.createVerticalStrut(h); }
    private static JLabel text(String html, float size, Color c) {
        // Only text too long for a line gets a fixed width: Swing wraps html at the width it is given.
        JLabel l = new JLabel("<html>" + html + "</html>");
        l.setFont(LessonStudio.uiFont(Font.PLAIN, size));
        if (l.getPreferredSize().width > W - 24) l.setText("<html><div style='width:" + Math.round((W - 24) / 1.3) + "px'>" + html + "</div></html>");
        l.setForeground(c);
        l.setAlignmentX(LEFT_ALIGNMENT);
        return l;
    }
    private static JButton button(String s, Runnable r) {
        JButton b = new JButton(s);
        b.setFont(LessonStudio.uiFont(Font.BOLD, 13f));
        b.setFocusable(false);
        b.setAlignmentX(LEFT_ALIGNMENT);
        b.addActionListener(_ -> r.run());
        return b;
    }

    /** The Moon's lit shape, as it looks in the evening sky (mirrored south of the equator). */
    private record MoonIcon(double phase, boolean south) implements Icon {
        public int getIconWidth() { return 46; }
        public int getIconHeight() { return 46; }
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            double r = 21;
            g.translate(x + 23, y + 23);
            g.setColor(new Color(52, 58, 76));
            g.fill(new Ellipse2D.Double(-r, -r, 2 * r, 2 * r));
            boolean waxing = phase < 180;
            if (waxing == south) g.scale(-1, 1);                    // lit on the right while waxing, seen from the north
            double k = Math.cos(Math.toRadians(phase));             // the terminator's half-width, + for a crescent
            Path2D p = new Path2D.Double(new Arc2D.Double(-r, -r, 2 * r, 2 * r, 90, -180, Arc2D.OPEN));
            for (int i = 0; i <= 40; i++) { double a = Math.PI * i / 40; p.lineTo(k * r * Math.sin(a), r * Math.cos(a)); }
            p.closePath();
            g.setColor(new Color(236, 232, 220));
            g.fill(p);
            g.dispose();
        }
    }
}
