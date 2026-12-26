import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.CompletableFuture;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.DoubleUnaryOperator;
import javax.swing.SwingUtilities;

/**
 * Standing on the Moon: the whole canvas is what someone at the Apollo 17 landing site sees, at the
 * simulation's own clock. Walk over the ground, look round, set the camera's exposure, and jump to
 * the times worth seeing. {@link MoonTerrainRenderer} and {@link MoonSky} make the picture.
 *
 * <p>The ground, its maps on the GPU and the first shadows are loaded on another thread when the
 * view opens, and let go when it closes. A GPU is needed: without one the view says so.</p>
 */
final class MoonView {

    /** What the view needs from the simulation. */
    interface Host {
        double simTimeSec();
        void goToSimTime(double t);
        void goToNow();
        /** Seconds of the simulation's clock in a real one; 0 when paused. */
        double timeScale();
        /** The share of the pixels, each way, that a changing picture is to be drawn with now (see {@link Detail}). */
        default double detailScale() { return 1; }
        /** Whether to show text over the picture. */
        boolean showText();
        void repaint();
        Component component();
        MoonSky.EarthPainter earthPainter();
    }

    /** When Apollo 17 landed. */
    static final double LANDING = MoonLight.time("1972-12-11T19:55:00Z");
    /** Eye height (m); walking pace, and how much faster with Shift. */
    private static final double EYE = 1.7, PACE = 1.4, FASTER = 10;
    /** How far from the landing site one may walk (m): the finest map's ground. */
    static final double FAR = 4200;
    private static final double FOV_MIN = 1, FOV_MAX = 100, HOUR = 3600, DAY = 86_400;
    /** The dimmest exposure, the longest the meter takes for the ground, and for the stars alone (stops). */
    private static final double EV_MIN = -6, EV_GROUND = 16, EV_MAX = 20.5;
    /** The most the meter lets glare veil the picture: its mean light, where white is 1. */
    private static final double VEIL = 0.05;
    /** The most pixels drawn: a larger window's picture is enlarged. */
    private static final double MOST_PIXELS = 2.4e6;

    private final Host host;
    double east, north, az = 241, up = 14, fov = 60;
    /** The exposure in stops (0: a white surface in full sunlight is just white), and whether the meter sets it. */
    double ev = 2.5;
    boolean auto = true;

    MoonTerrain ground;
    private MoonTerrainRenderer renderer;
    private MoonSky sky;
    private String trouble;
    private final GpuRetry retry = new GpuRetry();       // when to start again after the GPU's context was lost
    private volatile int opened;                         // counts openings, so that a load that comes too late is dropped
    private boolean open, settle;
    private double goal = Double.NaN;                    // the exposure the meter asks for

    private final Set<Integer> held = new HashSet<>();
    private boolean shift;
    private double walkE, walkN;                         // walking velocity (m/s)
    private final KeyEventDispatcher releases = e -> {
        shift = e.isShiftDown();
        if (e.getID() == KeyEvent.KEY_RELEASED) held.remove(e.getKeyCode());
        return false;
    };

    /** The ground's scale while the picture is changing; it is drawn in full once it is still. */
    private static final double MOVING = 0.7;
    private double sharp;                                // the ground's scale in the picture
    private BufferedImage picture, enlarged;
    private double[] drawn;                              // what the picture is of
    private double drawnT;
    private volatile boolean newShadows;

    MoonView(Host host) { this.host = host; }

    /** Load what the view needs, on another thread; it paints a notice until that is done. */
    void open() {
        if (open) return;
        open = true;
        trouble = null;
        settle = true;
        retry.reset();
        opened++;
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(releases);
        load(null, 0);
    }

    /**
     * Load the view on another thread, after {@code wait} seconds; in place of the renderer
     * {@code lost}, if not null, whose GPU context is gone. The last picture stays meanwhile.
     */
    private void load(MoonTerrainRenderer lost, double wait) {
        int turn = opened;
        double t = host.simTimeSec();
        MoonTerrain had = ground;
        Thread.ofPlatform().daemon().name("moon view").start(() -> {
            MoonTerrain g = had;
            MoonTerrainRenderer r = null;
            String bad = null;
            try {
                Thread.sleep((long) (1000 * wait));
                if (turn != opened) return;
                if (lost != null) r = new MoonTerrainRenderer(g, lost);
                else {
                    // Side by side: the ground's colours, the ephemerides, the stars and the heights;
                    // then the shadows, only roughly (they are made in full once the view is up).
                    double[] site = MoonTerrain.site("apollo17");
                    var colours = CompletableFuture.supplyAsync(() -> MoonTerrainRenderer.colours(site[0], site[1]));
                    CompletableFuture.runAsync(() -> { SolarSystemSimulation.ephemerisStates(t); MoonEphemeris.geocentricEclipticAU(t); });
                    CompletableFuture.runAsync(SkyLight::get);
                    if (g == null) g = MoonTerrain.load("apollo17");
                    r = new MoonTerrainRenderer(g, colours, new MoonHorizon(g, MoonLight.at(g, t).sunAz(), true));
                }
                // A small picture, for the sky's maps and to have the GPU's programs ready.
                MoonSky first = new MoonSky(g, null);
                r.draw(first.frame(new MoonTerrainRenderer.View(0, 0, EYE, 0, 0, 60, first.at(t).light, 1), t, 64, 36));
            } catch (Throwable e) {
                System.err.println("The view from the Moon: " + e);
                bad = e instanceof java.io.IOException ? "The map of the landing site can't be read." : "This view needs a graphics card, and none could be used.";
                if (r != null) r.dispose();
                r = null;
            }
            MoonTerrain ground = g;
            MoonTerrainRenderer made = r;
            String said = bad;
            SwingUtilities.invokeLater(() -> {
                if (!open || turn != opened) { if (made != null) made.dispose(); return; }
                if (made == null && lost != null) { again(lost); host.repaint(); return; }
                trouble = said;
                if (made != null) {
                    this.ground = ground;
                    made.shadowsReady = () -> { newShadows = true; };
                    renderer = made;
                    newShadows = true;                       // draw, though nothing has moved
                    if (sky == null) sky = new MoonSky(ground, host.earthPainter());
                }
                host.repaint();
            });
        });
    }

    /** The GPU failed, and {@code lost} with it: start another when it is time to, or say that there is trouble. */
    private void again(MoonTerrainRenderer lost) {
        renderer = null;
        double wait = retry.failed(System.nanoTime());
        if (wait < 0) trouble = "The graphics card could not draw this view.";
        else load(lost, wait);
    }

    /** Let go of the maps and the GPU's memory. Where one stood is kept. */
    void close() {
        if (!open) return;
        open = false;
        opened++;
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(releases);
        held.clear();
        walkE = walkN = 0;
        if (renderer != null) renderer.dispose();
        renderer = null; sky = null; ground = null; picture = null; drawn = null;
    }

    boolean ready() { return renderer != null; }

    // ------------------------------------------------------------------------------------ moving

    /** {@code dt} seconds of walking, turning and the meter's adapting. */
    void tick(double dt) {
        dt = Math.min(dt, 0.1);
        Window w = SwingUtilities.getWindowAncestor(host.component());
        if (w != null && !w.isActive()) held.clear();
        double turn = 0.9 * fov * dt;
        az = turned(az + turn * (down(KeyEvent.VK_RIGHT) - down(KeyEvent.VK_LEFT)));
        up = Math.max(-89, Math.min(89, up + turn * (down(KeyEvent.VK_UP) - down(KeyEvent.VK_DOWN))));
        double f = down(KeyEvent.VK_W) - down(KeyEvent.VK_S), r = down(KeyEvent.VK_D) - down(KeyEvent.VK_A);
        walk(f, r, shift ? PACE * FASTER : PACE, dt);
        if (auto && !Double.isNaN(goal)) ev += Math.abs(goal - ev) < 0.02 ? 0 : (goal - ev) * -Math.expm1(-dt / 0.5);
    }

    /** Walk {@code f} forward and {@code r} to the right (−1 to 1) at {@code pace} m/s for {@code dt} seconds. */
    void walk(double f, double r, double pace, double dt) {
        double n = Math.max(1, Math.hypot(f, r)), a = Math.toRadians(az), k = -Math.expm1(-dt / 0.12);
        walkE += ((f * Math.sin(a) + r * Math.cos(a)) / n * pace - walkE) * k;
        walkN += ((f * Math.cos(a) - r * Math.sin(a)) / n * pace - walkN) * k;
        if (Math.hypot(walkE, walkN) < 0.02) { walkE = walkN = 0; return; }
        if (ground == null) return;
        // The pace is along the ground: uphill it covers less of the map.
        double v = Math.hypot(walkE, walkN), rise = (ground.height(east + walkE / v, north + walkN / v) - ground.height(east, north)), c = dt / Math.sqrt(1 + rise * rise);
        east += walkE * c; north += walkN * c;
        double d = Math.hypot(east, north);
        if (d > FAR) { east *= FAR / d; north *= FAR / d; }
    }

    private int down(int key) { return held.contains(key) ? 1 : 0; }

    private static double turned(double deg) { return ((deg % 360) + 360) % 360; }

    /** The view was dragged by so many pixels: the scene follows the pointer. */
    void drag(int dx, int dy) {
        double k = fov / Math.max(1, host.component().getHeight());
        az = turned(az - dx * k / Math.max(0.2, Math.cos(Math.toRadians(up))));
        up = Math.max(-89, Math.min(89, up + dy * k));
        host.repaint();
    }

    void zoom(double wheel) {
        fov = Math.max(FOV_MIN, Math.min(FOV_MAX, fov * Math.pow(1.15, wheel)));
        host.repaint();
    }

    private void expose(double stops) {
        auto = false;
        ev = Math.max(EV_MIN, Math.min(EV_MAX, Math.rint(2 * (ev + stops)) / 2));
    }

    /** The view's keys; true if {@code code} is one. The host sees to Esc and Space. */
    boolean handleKey(int code, boolean shift) {
        switch (code) {
            case KeyEvent.VK_W, KeyEvent.VK_A, KeyEvent.VK_S, KeyEvent.VK_D,
                 KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_UP, KeyEvent.VK_DOWN -> held.add(code);
            case KeyEvent.VK_EQUALS, KeyEvent.VK_PLUS, KeyEvent.VK_ADD -> zoom(-1);
            case KeyEvent.VK_MINUS, KeyEvent.VK_SUBTRACT -> zoom(1);
            case KeyEvent.VK_OPEN_BRACKET -> expose(-0.5);
            case KeyEvent.VK_CLOSE_BRACKET -> expose(0.5);
            case KeyEvent.VK_E -> auto = true;
            case KeyEvent.VK_HOME -> { east = north = 0; }
            case KeyEvent.VK_COMMA -> go(shift ? Jump.DAY_BACK : Jump.HOUR_BACK);
            case KeyEvent.VK_PERIOD -> go(shift ? Jump.DAY_ON : Jump.HOUR_ON);
            case KeyEvent.VK_1 -> go(Jump.LANDING);
            case KeyEvent.VK_2 -> go(Jump.SUNRISE);
            case KeyEvent.VK_3 -> go(Jump.NOON);
            case KeyEvent.VK_4 -> go(Jump.SUNSET);
            case KeyEvent.VK_5 -> go(Jump.MIDNIGHT);
            case KeyEvent.VK_6 -> go(Jump.ECLIPSE);
            case KeyEvent.VK_T -> go(Jump.NOW);
            default -> { return false; }
        }
        host.repaint();
        return true;
    }

    // --------------------------------------------------------------------------------- the clock

    /** The jumps offered: each one's button, and the key for it. */
    enum Jump {
        LANDING("Landing 1972", "1"), SUNRISE("Next sunrise", "2"), NOON("Next noon", "3"), SUNSET("Next sunset", "4"), MIDNIGHT("Next midnight", "5"), ECLIPSE("Next eclipse", "6"),
        DAY_BACK("− 1 day", "<"), HOUR_BACK("− 1 hour", ","), HOUR_ON("+ 1 hour", "."), DAY_ON("+ 1 day", ">"), NOW("Now", "T");
        final String name, key;
        Jump(String name, String key) { this.name = name; this.key = key; }
    }

    void go(Jump j) {
        double t = host.simTimeSec();
        switch (j) {
            case LANDING -> host.goToSimTime(LANDING);
            case NOW -> host.goToNow();
            case HOUR_BACK -> host.goToSimTime(t - HOUR);
            case HOUR_ON -> host.goToSimTime(t + HOUR);
            case DAY_BACK -> host.goToSimTime(t - DAY);
            case DAY_ON -> host.goToSimTime(t + DAY);
            case ECLIPSE -> {
                if (!ready()) return;
                double at = nextEclipse(ground, t);
                if (Double.isNaN(at)) return;
                host.goToSimTime(at);
                MoonLight l = MoonLight.at(ground, at);                        // turn to Earth, with the ground in view
                az = turned(Math.toDegrees(Math.atan2(l.earth()[0], l.earth()[1])));
                up = Math.toDegrees(Math.asin(l.earth()[2])) - 22;
                fov = 60;
            }
            default -> {
                if (!ready()) return;
                double at = next(ground, east, north, j, t);
                if (Double.isNaN(at)) return;
                host.goToSimTime(at);
                if (j == Jump.SUNRISE || j == Jump.SUNSET) {                 // turn to see it
                    MoonLight l = MoonLight.at(ground, at);
                    az = turned(Math.toDegrees(l.sunAz()));
                    up = Math.max(-5, Math.min(40, Math.toDegrees(l.sunUp()) + 5));
                }
            }
        }
        settle = true;
    }

    /**
     * When the Sun next rises (its centre clears the hills seen from {@code east}, {@code north}),
     * stands highest, sets or stands lowest, after {@code t}; NaN if not within a month and a half.
     */
    static double next(MoonTerrain g, double east, double north, Jump j, double t) {
        DoubleUnaryOperator f = j == Jump.SUNRISE || j == Jump.SUNSET ? x -> {
            MoonLight l = MoonLight.at(g, x);
            double[] d = new MoonSky.Camera(g, new MoonTerrainRenderer.View(east, north, EYE, 0, 0, 60, l, 1), 2, 2).level(l.sun());
            double h = Math.asin(d[2]);
            return h < Math.toRadians(-8) || h > Math.toRadians(40) ? h : h - g.skyline(east, north, EYE, Math.atan2(d[0], d[1]), null);
        } : x -> MoonLight.at(g, x + 900).sunUp() - MoonLight.at(g, x - 900).sunUp();
        double step = 3 * HOUR, way = j == Jump.SUNRISE || j == Jump.MIDNIGHT ? 1 : -1, a = t + 0.2 * HOUR, fa = way * f.applyAsDouble(a);
        for (double b = a + step; b < t + 45 * DAY; a = b, b += step) {
            double fb = way * f.applyAsDouble(b);
            if (fa < 0 && fb >= 0) {
                double lo = a, hi = b;
                while (hi - lo > 1) { double m = (lo + hi) / 2; if (way * f.applyAsDouble(m) < 0) lo = m; else hi = m; }
                return hi;
            }
            fa = fb;
        }
        return Double.NaN;
    }

    /** When Earth next hides the whole Sun from the site of {@code g} after {@code t}, at the deepest; NaN if not within some years. */
    static double nextEclipse(MoonTerrain g, double t) {
        DoubleUnaryOperator apart = x -> { MoonLight l = MoonLight.at(g, x); return MoonSky.angle(l.sun(), l.earth()); };
        double from = t - DAY;
        for (int k = 0; k < 30; k++) {
            double full = SolarSystemSimulation.nextEarthEclipse(false, from, 1);
            if (Double.isNaN(full)) return full;
            double lo = full - 4 * HOUR, hi = full + 4 * HOUR;
            while (hi - lo > 1) { double a = lo + (hi - lo) / 3, b = hi - (hi - lo) / 3; if (apart.applyAsDouble(a) < apart.applyAsDouble(b)) hi = b; else lo = a; }
            MoonLight l = MoonLight.at(g, lo);
            if (lo > t + 60 && l.sunSeen() == 0) return lo;
            from = full + 10 * DAY;
        }
        return Double.NaN;
    }

    // ----------------------------------------------------------------------------------- picture

    private final List<Rectangle> buttons = new ArrayList<>();

    void click(int x, int y) {
        for (int i = 0; i < buttons.size(); i++) if (buttons.get(i).contains(x, y)) { go(Jump.values()[i]); host.repaint(); return; }
    }

    boolean onButton(int x, int y) { return buttons.stream().anyMatch(b -> b.contains(x, y)); }

    /** A hash of where the view looks from, and where to. */
    long lookingAt() { return java.util.Objects.hash(east, north, az, up, fov); }

    void paint(Graphics2D g2, int w, int h) {
        buttons.clear();
        if (w < 2 || h < 2) return;
        if (ready() && trouble == null) {
            try {
                render(g2, w, h);
                retry.worked(System.nanoTime());
            } catch (RuntimeException e) {
                System.err.println("The view from the Moon: " + e.toString().lines().findFirst().orElse(""));
                MoonTerrainRenderer lost = renderer;
                lost.dispose();
                again(lost);
            }
        }
        if (picture == null || trouble != null) {
            g2.setColor(Color.BLACK);
            g2.fillRect(0, 0, w, h);
            notice(g2, w, h, trouble != null ? trouble : "Getting the landing site ready…", trouble != null ? "Esc: back to the solar system" : null);
            return;
        }
        // At the screen's own pixels, one to one, when it is that size: stretching is slow.
        AffineTransform at = g2.getTransform();
        int x0 = (int) Math.floor(at.getTranslateX()), y0 = (int) Math.floor(at.getTranslateY());
        int dw = (int) Math.ceil(at.getTranslateX() + w * at.getScaleX()) - x0, dh = (int) Math.ceil(at.getTranslateY() + h * at.getScaleY()) - y0;
        Graphics2D g = (Graphics2D) g2.create();
        g.setTransform(new AffineTransform());
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        if (Math.abs(dw - picture.getWidth()) <= 1 && Math.abs(dh - picture.getHeight()) <= 1) g.drawImage(picture, x0, y0, null);
        else g.drawImage(enlarged = Detail.fit(picture, dw, dh, enlarged), x0, y0, null);
        g.dispose();
        if (host.showText()) text(g2, w, h);
    }

    private void render(Graphics2D g2, int w, int h) {
        AffineTransform at = g2.getTransform();
        double sx = Math.max(0.1, at.getScaleX()), sy = Math.max(0.1, at.getScaleY()), k = Math.min(1, Math.sqrt(MOST_PIXELS / (w * sx * h * sy)));
        double[] pose = {east, north, az, up, fov, ev};
        if (drawn != null && !settle && !java.util.Arrays.equals(pose, java.util.Arrays.copyOf(drawn, 6))) k *= host.detailScale();   // on the move
        int pw = Math.max(2, (int) Math.ceil(w * sx * k)), ph = Math.max(2, (int) Math.ceil(h * sy * k));
        double t = host.simTimeSec();
        for (int tries = 0; ; tries++) {
            double[] now = {east, north, az, up, fov, ev, pw, ph};
            // While the clock runs nothing moves by a tenth of a pixel for a while: the sky's turning
            // and Earth's (its disc 0.033 across) are the fastest.
            double f = ph / 2.0 / Math.tan(Math.toRadians(fov) / 2), moves = Math.abs(t - drawnT) * f * (2.7e-6 + 7.3e-5 * 0.0166);
            boolean same = picture != null && java.util.Arrays.equals(now, drawn), still = same && (moves < 0.1 || host.timeScale() < 60);
            if (still && moves < 0.1 && !newShadows && sharp == 1) return;
            newShadows = false;
            MoonSky.Places p = sky.at(t);
            MoonSky.Frame of = sky.frame(new MoonTerrainRenderer.View(east, north, EYE, az, up, fov, p.light, Math.pow(2, ev)), t, pw, ph);
            sharp = of.groundScale = still || settle || picture == null ? 1 : MOVING;
            picture = renderer.draw(of);
            drawn = now; drawnT = t;
            double asked = forRing(of, asked(renderer.metered(), ev), ev);
            goal = asked;
            if (!auto || !settle) return;
            // After a jump the camera has had its time to adapt: settle at once.
            if (Math.abs(asked - ev) < 0.1 || tries == 12) { settle = false; return; }
            ev = asked;
        }
    }

    /** The exposure (stops) a meter asks for, from the light it read ({@link MoonSkyRenderer#metered}) at {@code ev}. */
    static double asked(double[] m, double ev) {
        double most = EV_GROUND + (EV_MAX - EV_GROUND) * m[3];
        if (!(m[0] > 1e-9) || !(m[1] > 0)) return Math.min(most, ev + 5);       // black: open up
        double e = ev + Math.min(Math.log(Cinematic.AutoExposure.KEY * m[0] / m[1]), Math.log(Cinematic.AutoExposure.HIGHLIGHT * m[1] / m[2])) / Math.log(2);
        // Facing the Sun it is stopped down until the glare leaves the scene to be seen.
        if (m[4] > 1e-6) e = Math.min(e, ev + Math.log(VEIL / m[4]) / Math.log(2));
        return Math.max(EV_MIN, Math.min(most, e));
    }

    /**
     * The exposure for Earth's ring in an eclipse, where picture {@code f}, taken at {@code ev}, is
     * mostly of it: half its length is under {@link #RING_WHITE} times white in its strongest colour. It is a pixel or so
     * wide, which a meter of the whole picture hardly sees, and burns out. {@code asked} holds while
     * Earth is small; the change from one to the other is gradual.
     */
    static double forRing(MoonSky.Frame f, double asked, double ev) {
        MoonSky.Line o = f.ringGlare;
        if (o == null || o.x() < -o.r() || o.x() > f.w + o.r() || o.y() < -o.r() || o.y() > f.h + o.r()) return asked;
        double x = Math.max(0, Math.min(1, (o.r() / f.h - 0.06) / 0.12)), large = x * x * (3 - 2 * x);
        int n = o.at().length / 4;
        double[][] part = new double[n][];                      // brightness of a pixel's width, length
        double all = 0;
        for (int i = 0; i < n; i++) {
            int p = 4 * i, q = 4 * ((i + 1) % n);
            double length = Math.hypot(o.at()[q] - o.at()[p], o.at()[q + 1] - o.at()[p + 1]);
            part[i] = new double[]{Math.max(o.light()[p], Math.max(o.light()[p + 1], o.light()[p + 2])), length};
            all += length;
        }
        java.util.Arrays.sort(part, java.util.Comparator.comparingDouble(a -> a[0]));
        double half = 0, sum = 0;
        for (double[] a : part) { half = a[0]; if ((sum += a[1]) >= all / 2) break; }
        half /= Math.max(1, o.r() * RING_KM / 6378);            // wider than a pixel, its light is spread out
        if (!(half > 0)) return asked;
        return asked - large * Math.max(0, asked - Math.max(EV_MIN, ev + Math.log(RING_WHITE / half) / Math.log(2)));
    }

    /** The height of air (km) most of the ring's light comes through. */
    private static final double RING_KM = 15, RING_WHITE = 2.5;

    /** The shutter time (s) that would give exposure {@code ev} at f/8 on ISO 160 film, as Apollo's surface cameras had. */
    static double shutter(double ev) { return Math.pow(2, ev) / 160 * Math.pow(8 / 16.0, 2); }   // white is white at f/16 and 1/ISO s in full sun

    // -------------------------------------------------------------------------------------- text

    private static final Color BACK = new Color(8, 14, 28, 190), HEAD = new Color(255, 205, 110), INK = new Color(215, 228, 248);

    private static void notice(Graphics2D g2, int w, int h, String a, String b) {
        g2.setFont(g2.getFont().deriveFont(Font.PLAIN, 16f));
        FontMetrics fm = g2.getFontMetrics();
        g2.setColor(INK);
        g2.drawString(a, (w - fm.stringWidth(a)) / 2, h / 2);
        if (b != null) g2.drawString(b, (w - fm.stringWidth(b)) / 2, h / 2 + 2 * fm.getHeight());
    }

    private static String compass(double deg) {
        return new String[]{"N", "NE", "E", "SE", "S", "SW", "W", "NW"}[(int) Math.floorMod(Math.round(deg / 45), 8L)];
    }

    /** What the view shows, line by line. */
    List<String> rows() {
        double t = host.simTimeSec(), scale = host.timeScale(), d = Math.hypot(east, north);
        MoonLight l = sky.at(t).light;
        double sunUp = Math.toDegrees(l.sunUp()), earthUp = Math.toDegrees(Math.asin(l.earth()[2]));
        double sunAz = turned(Math.toDegrees(l.sunAz())), earthAz = turned(Math.toDegrees(Math.atan2(l.earth()[0], l.earth()[1])));
        double s = shutter(ev);
        LocalDateTime utc = LocalDateTime.of(2000, 1, 1, 12, 0).plusSeconds((long) Math.floor(t));
        List<String> r = new ArrayList<>();
        r.add("STANDING ON THE MOON");
        r.add("Taurus-Littrow, Apollo 17's landing site");
        r.add(d < 1 ? "At the landing site" : String.format(Locale.ROOT, d < 1000 ? "%.0f m %s of the landing site" : "%.2f km %s of the landing site", d < 1000 ? d : d / 1000, compass(Math.toDegrees(Math.atan2(east, north)))));
        r.add(utc.format(DateTimeFormatter.ofPattern("yyyy-MM-dd  HH:mm:ss")) + " UTC" + (scale == 0 ? "  (paused)" : scale > 1.01 ? String.format(Locale.ROOT, "  (%,.0f× speed)", scale) : ""));
        r.add(String.format(Locale.ROOT, "Sun %+.1f° %s  •  Earth %+.1f° %s, %.0f%% lit", sunUp, compass(sunAz), earthUp, compass(earthAz), 50 * (1 + Math.cos(l.earthPhase()))));
        if (l.sunSeen() < 1) {
            double b = 0.2126 * l.bent()[0] + 0.7152 * l.bent()[1] + 0.0722 * l.bent()[2];
            r.add(l.sunSeen() > 0 ? String.format(Locale.ROOT, "Eclipse: Earth hides %.0f%% of the Sun's light", 100 * (1 - l.sunSeen()))
                    : String.format(Locale.ROOT, "Eclipse: 1/%,.0f of sunlight, bent round Earth by its air", 1 / b));
        }
        r.add(String.format(Locale.ROOT, "Looking %s (%.0f°)  •  field %.0f°", compass(az), az, fov));
        r.add("Camera f/8, ISO 160, " + (s >= 0.3 ? String.format(Locale.ROOT, s < 3 ? "%.1f s" : "%.0f s", s) : String.format(Locale.ROOT, "1/%.0f s", 1 / s)) + (auto ? "  (auto)" : "  (set by hand)"));
        return r;
    }

    private void text(Graphics2D g2, int w, int h) {
        Font f = g2.getFont().deriveFont(Font.PLAIN, 12f);
        g2.setFont(f);
        FontMetrics fm = g2.getFontMetrics();
        List<String> rows = rows();
        int lh = fm.getHeight(), wide = 0;
        for (String r : rows) wide = Math.max(wide, fm.stringWidth(r));
        g2.setColor(BACK);
        g2.fillRoundRect(14, 14, wide + 24, lh * rows.size() + 14, 12, 12);
        for (int i = 0; i < rows.size(); i++) {
            g2.setColor(i == 0 ? HEAD : INK);
            g2.setFont(i == 0 ? f.deriveFont(Font.BOLD) : f);
            g2.drawString(rows.get(i), 26, 21 + fm.getAscent() + i * lh);
        }
        g2.setFont(f);
        String[] hints = {"W A S D walk  •  Shift faster  •  Drag to look  •  Scroll to zoom  •  [ ] exposure  •  E auto  •  Home landing site  •  Space pause  •  Esc exit"};
        if (fm.stringWidth(hints[0]) + 40 > w) hints = new String[]{"W A S D walk  •  Shift faster  •  Drag to look  •  Scroll to zoom", "[ ] exposure  •  E auto  •  Home landing site  •  Space pause  •  Esc exit"};
        int y = h - 12;
        for (int i = hints.length - 1; i >= 0; i--) {
            int hw = fm.stringWidth(hints[i]) + 24;
            y -= lh + 10;
            g2.setColor(BACK);
            g2.fillRoundRect((w - hw) / 2, y, hw, lh + 10, 12, 12);
            g2.setColor(INK);
            g2.drawString(hints[i], (w - hw) / 2 + 12, y + 5 + fm.getAscent());
            y -= 3;
        }
        // The jumps, in as many rows as they need.
        List<List<Integer>> lines = new ArrayList<>(List.of(new ArrayList<>()));
        Jump[] js = Jump.values();
        int used = 0;
        for (int i = 0; i < js.length; i++) {
            int bw = fm.stringWidth(js[i].name + "  " + js[i].key) + 26;
            if (used + bw > w - 20 && used > 0) { lines.add(new ArrayList<>()); used = 0; }
            lines.getLast().add(i);
            used += bw;
        }
        y -= 5 + lines.size() * (lh + 14);
        for (List<Integer> line : lines) {
            int total = -6;
            for (int i : line) total += fm.stringWidth(js[i].name + "  " + js[i].key) + 26;
            int x = (w - total) / 2;
            for (int i : line) {
                int bw = fm.stringWidth(js[i].name + "  " + js[i].key) + 20;
                g2.setColor(BACK);
                g2.fillRoundRect(x, y, bw, lh + 10, 12, 12);
                g2.setColor(new Color(110, 135, 175, 150));
                g2.drawRoundRect(x, y, bw, lh + 10, 12, 12);
                g2.setColor(INK);
                g2.drawString(js[i].name, x + 10, y + 5 + fm.getAscent());
                g2.setColor(HEAD);
                g2.drawString(js[i].key, x + 10 + fm.stringWidth(js[i].name + "  "), y + 5 + fm.getAscent());
                buttons.add(new Rectangle(x, y, bw, lh + 10));
                x += bw + 6;
            }
            y += lh + 14;
        }
    }
}
