import java.awt.*;
import java.awt.event.KeyEvent;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.swing.SwingUtilities;

/**
 * Flying: a camera with a place in space, moved through it. The lens never changes; things grow
 * because the camera gets nearer to them.
 *
 * <p>The place is kept in metres from the Sun, on the simulation's world axes: a double holds it
 * to a few metres a light-year out. The speed follows the distance to the nearest surface or star,
 * so that one is left gently and the space between the stars crossed in seconds. Beside a planet
 * or a moon the camera goes along with it round its star, and near a star along with that.
 *
 * <p>A trip ({@link #go}) flies the camera to a star or a planet by itself.
 */
final class StarFlight {
    static final double AU = 1.495978707e11, PC = AU * StarSpace.AU, LY = PC / StarSpace.LY;
    /** The farthest from the Sun one may fly: beyond, the diffuse light behind the stars would no longer be the true one. */
    static final double FAR = 1000 * LY;
    /** Speed, in distances to the nearest thing a second; with Shift, so many times faster; and the most (m/s). */
    static final double PACE = 0.6, FASTER = 4, MOST = 3 * PC;
    /** The share of the way to the nearest thing a notch of the wheel moves. */
    private static final double NOTCH = 0.2;
    /** Nearer to a star's middle than this many of its radii it does not go. */
    static final double STAR_NEAREST = 1.15;
    /** Within this of a star (m) it is a sun: drawn as a disc, with its planets, and gone along with. */
    static final double SYSTEM = 3000 * AU;

    /** What the simulation gives the flight. */
    interface Host {
        double simTimeSec();
        double timeScale();
        Component component();
        /**
         * The nearest planet, moon or the Sun to a place: {planet or −1, moon or −1}, and into {@code height}
         * the distance (m) to it. {{@link #OTHER}, k} is planet k of the star {@link #star}, and {OTHER, −1} that star.
         */
        int[] nearestBody(double[] eye, double[] height);
        /** A body's place from the Sun, its radius and its name. */
        double[] bodyPlace(int[] body);
        double bodyRadius(int[] body);
        String bodyName(int[] body);
        /** The nearest star other than the Sun: its distance (m) and into {@code which} its number. */
        double nearestStar(double[] eye, int[] which);
        String starName(int star);
        double starRadius(int star);
        /** What there is to say of the star or planet {@code body} stands for, line by line. */
        List<String> about(int[] body);
        /** Unit vectors of the view: right, down and forward. */
        double[][] axes();
        /** Turn the view by so much, without gliding (rad). */
        void turn(double yaw, double pitch);
        /** Glide the view round to a direction. */
        void face(double[] dir);
        /** Look in a direction at once. */
        void look(double[] dir);
    }

    final Host host;
    /** The camera (m from the Sun, world axes). */
    final double[] eye = new double[3];
    /** The velocity asked for and reached, in {@link #PACE}s; the wheel's distance still to go, in nearest distances. */
    private final double[] speed = new double[3];
    private double wheel;
    /** The nearest body and star, as of the last tick. */
    int[] body = {-1, -1};
    double height, starAway;
    int star = -1;
    /** The last tick's speed (m/s). */
    double pace;
    private int[] ride;
    private double[] ridden;

    /** What was picked: a star's number, or {@link #SUN}; −1 nothing. */
    static final int SUN = -2, OTHER = -2;
    int picked = -1;

    private final Set<Integer> held = new HashSet<>();
    private boolean shift;
    private final KeyEventDispatcher releases = e -> {
        shift = e.isShiftDown();
        if (e.getID() == KeyEvent.KEY_RELEASED) held.remove(e.getKeyCode());
        return false;
    };

    StarFlight(Host host) { this.host = host; }

    void open(double[] from) {
        System.arraycopy(from, 0, eye, 0, 3);
        speed[0] = speed[1] = speed[2] = wheel = pace = 0;
        picked = -1;
        ride = null;
        trip = null;
        look();
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(releases);
    }

    void close() {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(releases);
        held.clear();
    }

    /** Be at a place, still: the ordinary view has the camera (see SolarSystemSimulation.seeAfar). */
    void place(double[] at) {
        System.arraycopy(at, 0, eye, 0, 3);
        speed[0] = speed[1] = speed[2] = wheel = pace = 0;
        ride = null;
        trip = null;
        look();
    }

    /** The distance the speed goes by: to the nearest surface or star. */
    double near() { return Math.max(1, Math.min(height, Math.max(0, starAway - (star < 0 ? 0 : STAR_NEAREST * host.starRadius(star))))); }

    private void look() {
        double[] h = new double[1];
        int[] s = {-1};
        starAway = host.nearestStar(eye, s);
        star = s[0];
        body = host.nearestBody(eye, h);
        height = h[0];
    }

    /** {@code dt} seconds of flight, once the bodies are at their places for the new time. */
    void tick(double dt) {
        dt = Math.min(dt, 0.1);
        if (ride != null) {                                      // the body beside us has moved on
            double[] p = host.bodyPlace(ride);
            for (int c = 0; c < 3; c++) eye[c] += p[c] - ridden[c];
        }
        if (trip != null) {
            ride = null;
            travel(dt);
            ride();
            return;
        }
        look();
        if (height <= 1) {                                       // a body has run into us: stand clear of it
            double[] p = host.bodyPlace(body), out = {eye[0] - p[0], eye[1] - p[1], eye[2] - p[2]};
            double n = Math.max(1, length(out)), r = 1.2 * host.bodyRadius(body);
            for (int c = 0; c < 3; c++) eye[c] = p[c] + out[c] / n * r;
        }
        Window w = SwingUtilities.getWindowAncestor(host.component());
        if (w != null && !w.isActive()) held.clear();
        double a = 0.6 * dt;
        double yaw = a * (down(KeyEvent.VK_RIGHT) - down(KeyEvent.VK_LEFT)), pitch = a * (down(KeyEvent.VK_UP) - down(KeyEvent.VK_DOWN));
        if (yaw != 0 || pitch != 0) host.turn(yaw, pitch);
        fly(down(KeyEvent.VK_D) - down(KeyEvent.VK_A), down(KeyEvent.VK_Q) - down(KeyEvent.VK_E), down(KeyEvent.VK_W) - down(KeyEvent.VK_S), shift, dt);
        ride();
    }

    private void ride() {
        ride = body[0] != -1 && height < 300 * host.bodyRadius(body) ? body : starAway < SYSTEM ? new int[]{OTHER, -1} : null;
        ridden = ride == null ? null : host.bodyPlace(ride);
    }

    // ------------------------------------------------------------------------------------- trips

    /** A trip under way: where it goes, from where, and how far on it is. */
    private final class Trip {
        String name;
        /** The place it goes to (which may move), and where to stand, from there. */
        java.util.function.Supplier<double[]> goal;
        double[] stand, from;
        /** What it sets out beside, and must not go through: middles and radii. */
        final List<double[]> round = new ArrayList<>();
        double a, b, length, half, time, t;
    }

    private Trip trip;
    /** Where the trip under way goes, or null. */
    String going() { return trip == null ? null : trip.name; }
    void stop() { trip = null; }

    /** Seconds of turning to face the goal before setting out. */
    private static final double TURN = 1;

    /**
     * Fly to {@code away} metres from {@code goal}, facing it. Where {@code normal} is given, the view
     * from there is 25° above the plane it is square to: planets' orbits seen as ellipses, not edge on.
     *
     * <p>Leaving and arriving, the speed is in proportion to the distance from each end, so that the
     * start and the goal each shrink and grow steadily whatever lies between, from a few
     * thousand kilometres to a thousand light-years.
     */
    void go(String name, java.util.function.Supplier<double[]> goal, double away, double[] normal) {
        Trip r = new Trip();
        double[] g = goal.get(), u = {eye[0] - g[0], eye[1] - g[1], eye[2] - g[2]};
        double n = length(u);
        for (int c = 0; c < 3; c++) u[c] = n > 0 ? u[c] / n : c == 0 ? 1 : 0;
        if (normal != null) {
            double s = u[0] * normal[0] + u[1] * normal[1] + u[2] * normal[2], up = s < 0 ? -1 : 1;
            double[] flat = {u[0] - s * normal[0], u[1] - s * normal[1], u[2] - s * normal[2]};
            double m = length(flat), lift = Math.toRadians(25);
            if (m > 1e-6) for (int c = 0; c < 3; c++) u[c] = flat[c] / m * Math.cos(lift) + up * normal[c] * Math.sin(lift);
        }
        r.name = name;
        r.goal = goal;
        r.stand = new double[]{u[0] * away, u[1] * away, u[2] * away};
        r.from = eye.clone();
        look();
        double[] at = host.bodyPlace(body);
        r.round.add(new double[]{at[0], at[1], at[2], host.bodyRadius(body)});
        if (starAway < SYSTEM) {
            at = host.bodyPlace(new int[]{OTHER, -1});
            r.round.add(new double[]{at[0], at[1], at[2], host.starRadius(star)});
        }
        double far = length(new double[]{g[0] + r.stand[0] - eye[0], g[1] + r.stand[1] - eye[1], g[2] + r.stand[2] - eye[2]});
        r.a = Math.max(1e4, near());
        r.b = 0.5 * away;
        r.half = Math.log1p(far / 2 / r.a);
        r.length = r.half + Math.log1p(far / 2 / r.b);
        r.time = Math.max(2, Math.min(12, 0.3 * r.length));
        speed[0] = speed[1] = speed[2] = wheel = 0;
        held.clear();
        host.face(new double[]{g[0] - eye[0], g[1] - eye[1], g[2] - eye[2]});
        trip = r;
    }

    private void travel(double dt) {
        Trip r = trip;
        r.t += dt;
        double[] from = eye.clone(), g = r.goal.get();
        double s = Math.max(0, Math.min(1, (r.t - TURN) / r.time)), u = r.length * s * s * (3 - 2 * s);
        double[] way = {g[0] + r.stand[0] - r.from[0], g[1] + r.stand[1] - r.from[1], g[2] + r.stand[2] - r.from[2]};
        double far = length(way);
        if (u < r.half) for (int c = 0; c < 3; c++) eye[c] = r.from[c] + (far > 0 ? way[c] / far : 0) * Math.min(far / 2, r.a * Math.expm1(u));
        else for (int c = 0; c < 3; c++) eye[c] = g[c] + r.stand[c] - (far > 0 ? way[c] / far : 0) * Math.min(far / 2, r.b * Math.expm1(r.length - u));
        for (double[] o : r.round) {
            double[] d = {eye[0] - o[0], eye[1] - o[1], eye[2] - o[2]};
            double m = length(d), least = Math.min(1.3 * o[3], length(new double[]{r.from[0] - o[0], r.from[1] - o[1], r.from[2] - o[2]}));
            if (m > 0 && m < least) for (int c = 0; c < 3; c++) eye[c] = o[c] + d[c] / m * least;
        }
        look();
        if (r.t > TURN) host.look(new double[]{g[0] - eye[0], g[1] - eye[1], g[2] - eye[2]});
        pace = dt > 0 ? length(new double[]{eye[0] - from[0], eye[1] - from[1], eye[2] - from[2]}) / dt : 0;
        if (s >= 1) { trip = null; pace = 0; }
    }

    /** Move for {@code dt} seconds toward {@code right}, {@code down} and {@code forward} (−1 to 1 each). */
    void fly(double right, double down, double forward, boolean fast, double dt) {
        double[] want = {right, down, forward};
        double n = Math.max(1, Math.sqrt(right * right + down * down + forward * forward)), k = -Math.expm1(-dt / 0.15), sum = 0;
        for (int c = 0; c < 3; c++) {
            speed[c] += (want[c] / n * (fast ? FASTER : 1) - speed[c]) * k;
            sum += speed[c] * speed[c];
        }
        if (sum < 1e-6) speed[0] = speed[1] = speed[2] = 0;
        double turn = wheel * -Math.expm1(-dt * 12);
        wheel = Math.abs(wheel) < 1e-4 ? 0 : wheel - turn;
        look();
        double near = near(), v = Math.min(PACE * near, MOST), step = Math.min(0.5, v * dt / near) * near;
        double[][] x = host.axes();
        double[] from = eye.clone();
        // The wheel's part in log distance, as the 3-D view's: the same share of the way each notch.
        double dolly = near * -Math.expm1(-Math.max(-1, Math.min(1, turn)));
        for (int c = 0; c < 3; c++) eye[c] += step * (speed[0] * x[0][c] + speed[1] * x[1][c] + speed[2] * x[2][c]) + dolly * x[2][c];
        double d = length(eye);
        if (d > FAR) for (int c = 0; c < 3; c++) eye[c] *= FAR / d;
        double was = starAway;
        look();
        if (near() <= 1 && (height <= 1 || starAway < was)) {     // as near as it goes: stay
            System.arraycopy(from, 0, eye, 0, 3);
            look();
        }
        pace = dt > 0 ? Math.sqrt(sq(eye[0] - from[0]) + sq(eye[1] - from[1]) + sq(eye[2] - from[2])) / dt : 0;
    }

    private static double sq(double x) { return x * x; }
    static double length(double[] a) { return Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]); }

    private int down(int key) { return held.contains(key) ? 1 : 0; }

    void wheel(double notches) { trip = null; wheel = Math.max(-3, Math.min(3, wheel - NOTCH * notches)); }

    /** The flight's keys; true if {@code code} is one. The host sees to Esc and Space. */
    boolean handleKey(int code) {
        switch (code) {
            case KeyEvent.VK_W, KeyEvent.VK_A, KeyEvent.VK_S, KeyEvent.VK_D, KeyEvent.VK_Q, KeyEvent.VK_E,
                 KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_UP, KeyEvent.VK_DOWN -> { trip = null; held.add(code); }
            case KeyEvent.VK_EQUALS, KeyEvent.VK_PLUS, KeyEvent.VK_ADD -> wheel(-1);
            case KeyEvent.VK_MINUS, KeyEvent.VK_SUBTRACT -> wheel(1);
            case KeyEvent.VK_HOME -> { trip = null; picked = SUN; host.face(new double[]{-eye[0], -eye[1], -eye[2]}); }
            default -> { return false; }
        }
        return true;
    }

    // -------------------------------------------------------------------------------------- text

    /** A distance (m) in km, AU or light-years, whichever suits it. */
    static String distance(double m) {
        if (m < 0.1 * AU) return String.format(Locale.ROOT, "%,.0f km", m / 1000);
        if (m < 0.1 * LY) return String.format(Locale.ROOT, m < 100 * AU ? "%.2f AU" : "%,.0f AU", m / AU);
        return String.format(Locale.ROOT, m < 100 * LY ? "%.2f light-years" : "%,.0f light-years", m / LY);
    }

    /** What the flight shows, line by line; {@code pickedAway} is the distance to what was picked, or NaN. */
    List<String> rows(String pickedName, double pickedAway) {
        List<String> r = new ArrayList<>();
        double d = length(eye);
        r.add("FLYING THROUGH SPACE");
        r.add(distance(d) + " from the Sun" + (d > 0.999 * FAR ? "  (as far as this goes)" : ""));
        boolean atStar = starAway < height || body[0] == OTHER && height > 0.5 * starAway;
        if (atStar) {
            double rad = host.starRadius(star);
            r.add("Nearest star: " + host.starName(star) + ", " + distance(starAway < 20 * rad ? starAway - rad : starAway) + (starAway < 20 * rad ? " above it" : ""));
            if (starAway < SYSTEM) r.addAll(host.about(new int[]{OTHER, -1}));
        } else if (body[0] != -1 && height < 0.5 * d) {
            double[] p = host.bodyPlace(body);
            double rad = host.bodyRadius(body), above = length(new double[]{eye[0] - p[0], eye[1] - p[1], eye[2] - p[2]}) - rad;
            r.add("Nearest: " + host.bodyName(body) + ", " + distance(above) + (above < 20 * rad ? " above it" : " away"));
            if (body[0] == OTHER) r.addAll(host.about(body));
        }
        if (pickedName != null && !Double.isNaN(pickedAway) && !(atStar && star == picked)) r.add("To " + pickedName + ": " + distance(pickedAway));
        if (trip != null) r.add("Going to " + trip.name);
        r.add(pace > 500 ? "Moving " + distance(pace) + " a second" : "Still");
        double scale = host.timeScale();
        r.add(LocalDateTime.of(2000, 1, 1, 12, 0).plusSeconds((long) Math.floor(host.simTimeSec())).format(DateTimeFormatter.ofPattern("yyyy-MM-dd  HH:mm")) + " UTC" + (scale == 0 ? "  (paused)" : ""));
        return r;
    }

    private static final Color BACK = new Color(8, 14, 28, 190), HEAD = new Color(255, 205, 110), INK = new Color(215, 228, 248);

    void paintText(Graphics2D g2, int w, int h, List<String> rows) {
        Font f = g2.getFont().deriveFont(Font.PLAIN, 12f);
        g2.setFont(f);
        FontMetrics fm = g2.getFontMetrics(), bold = g2.getFontMetrics(f.deriveFont(Font.BOLD));
        int lh = fm.getHeight(), wide = bold.stringWidth(rows.get(0));
        for (String r : rows) wide = Math.max(wide, fm.stringWidth(r));
        g2.setColor(BACK);
        g2.fillRoundRect(14, 14, wide + 24, lh * rows.size() + 14, 12, 12);
        for (int i = 0; i < rows.size(); i++) {
            g2.setColor(i == 0 ? HEAD : INK);
            g2.setFont(i == 0 ? f.deriveFont(Font.BOLD) : f);
            g2.drawString(rows.get(i), 26, 21 + fm.getAscent() + i * lh);
        }
        g2.setFont(f);
        String[] hints = {"W S forward, back  •  A D left, right  •  E Q up, down  •  Shift faster  •  Scroll to move", "G go to a star  •  Drag to look  •  Click a star or planet to face it  •  Home face the Sun  •  Space pause  •  Esc exit"};
        if (fm.stringWidth(hints[0] + "  •  " + hints[1]) + 40 <= w) hints = new String[]{hints[0] + "  •  " + hints[1]};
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
    }
}
