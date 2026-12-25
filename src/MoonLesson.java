import java.awt.*;
import java.awt.geom.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Lesson: Moon Phases and Eclipses (AST101 Day 7). The real Moon (ELP/MPP02) going round the real
 * Earth: its phases from the Sun–Earth–Moon angle, its uniform spin that keeps one face toward us
 * (with the libration an eccentric orbit gives), and why the 5° tilt of its orbit lets only a
 * couple of new moons a year cast a shadow on Earth, shown on every new moon of 2026.
 */
final class MoonLesson extends LessonKit {

    MoonLesson(LessonStudio.Host host) { super(host); }

    static final double KMU = 1e6;                                  // scene unit: 1000 km
    static final double SYNODIC = 29.530589 * DAY, SIDEREAL = 27.321662 * DAY;
    /** A solar eclipse needs the new Moon within about this far (°) of the Sun line, seen from Earth. */
    static final double ECLIPSE_LIMIT = 1.5;

    double[][] orbitRel;            // the Moon's path relative to Earth over one month around now (m)
    double month0, month1;          // the month on the slider: from one new moon to the next
    double[] markNoSpin;            // the near side's direction when its spin was stopped, held fixed
    boolean noSpin;                 // same face: imagine the Moon didn't spin
    boolean trueSizes;              // draw the Earth and Moon at their true size
    int pick;                       // eclipses: which new moon of 2026
    int phasesView, faceView;       // phases: 0 = from Earth, 1 = from above; same face: 0 = from above, 1 = from Earth
    LessonStudio.Step phasesStep, shineStep, faceStep, redStep, quarterCheck, eclipseCheck, crescentCheck;
    double[] newMoonT, newMoonLat;  // every new moon of 2026 and the Moon's ecliptic latitude at each
    double[] camGoal = {0, 0, 5.2e8, 25, 0};
    /** The earthshine step's exposure (stops over the view's own). */
    double shineEv = 7;
    /** The total lunar eclipse of 2026 March 3 (NASA/Espenak): umbra entered, totality, greatest, umbra left (UTC). */
    static final int[] ECL_U1 = {2026, 3, 3, 9, 50}, ECL_U2 = {2026, 3, 3, 11, 4}, ECL_MAX = {2026, 3, 3, 11, 33},
            ECL_U3 = {2026, 3, 3, 12, 3}, ECL_U4 = {2026, 3, 3, 13, 17};
    /** Earth's mean radius and geometric albedo (the light a full Earth returns, relative to a white Lambert disc). */
    static final double R_EARTH = 6.371e6, EARTH_GEOM_ALBEDO = 0.367;

    // ------------------------------------------------------------------ geometry

    /** The Moon now, in scene units. */
    double[] moonK() { double t = host.simTime(); return scaleV(add(earth(t), moonRel(t)), 1 / KMU); }

    double[] earth(double t) { return pos(host.stateAt("Earth", t)); }
    double[] moonRel(double t) { return sub(pos(host.stateAt("Moon", t)), earth(t)); }

    /** Angle Sun–Earth–Moon (°): 0 at new moon, 180 at full. */
    double elongation(double t) {
        double[] e = earth(t);
        return sep(scaleV(e, -1), moonRel(t));
    }
    /** How far the Moon is ahead of the Sun in ecliptic longitude (°, 0–360): under 180 while waxing. */
    double ahead(double t) {
        double d = eclLon(moonRel(t)) - eclLon(scaleV(earth(t), -1));
        return ((d % 360) + 360) % 360;
    }
    static String phaseName(double ahead) {
        String[] n = {"New moon", "Waxing crescent", "First quarter", "Waxing gibbous", "Full moon", "Waning gibbous", "Last quarter", "Waning crescent"};
        ahead = (ahead % 360 + 360) % 360;
        int q = (int) Math.round(ahead / 90);                       // the nearest of new, first quarter, full, last quarter
        // The four main phases are moments: they are named while the Moon looks the part (a half Moon 42-58% lit).
        if (Math.abs(ahead - 90 * q) <= (q % 2 == 0 ? 14 : 9)) return n[2 * q % 8];
        return n[2 * (int) (ahead / 90) + 1];
    }

    /** The new moon (least elongation) within 16 days of {@code t}. */
    double newMoonNear(double t) {
        double best = 1e9, bt = t;
        for (double x = t - 16 * DAY; x <= t + 16 * DAY; x += 3 * 3600) {
            double el = elongation(x);
            if (el < best) { best = el; bt = x; }
        }
        for (double x = bt - 3 * 3600; x <= bt + 3 * 3600; x += 120) {
            double el = elongation(x);
            if (el < best) { best = el; bt = x; }
        }
        return bt;
    }

    void findNewMoons() {
        if (newMoonT != null) return;
        newMoonT = new double[12];
        newMoonLat = new double[12];
        double t = secondsOf(2026, 1, 18);
        for (int k = 0; k < 12; k++) {
            t = newMoonNear(t);
            newMoonT[k] = t;
            newMoonLat[k] = eclLat(moonRel(t));
            t += SYNODIC;
        }
    }

    static double secondsOf(int y, int m, int d) {
        return java.time.Duration.between(LocalDateTime.of(2000, 1, 1, 12, 0), LocalDateTime.of(y, m, d, 12, 0)).getSeconds();
    }
    static String dateOf(double t) {
        return LocalDateTime.of(2000, 1, 1, 12, 0).plusSeconds(Math.round(t)).format(DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH));
    }

    double orbitT0;

    void sampleOrbit() {
        orbitT0 = host.simTime();
        int n = 120;
        orbitRel = new double[n][];
        // A month later the Moon isn't quite where it was: share that out so the ring closes.
        double[] gap = sub(moonRel(orbitT0 + SIDEREAL / 2), moonRel(orbitT0 - SIDEREAL / 2));
        for (int i = 0; i < n; i++)
            orbitRel[i] = sub(moonRel(orbitT0 + SIDEREAL * (i / (double) n - 0.5)), scaleV(gap, i / (double) n - 0.5));
    }

    /**
     * Look at the real Moon from the Earth's side, the sim rendering its real surface and sunlit half:
     * a 1.5° field, so the disc keeps its true apparent size as the Moon's distance changes.
     */
    void frameFromEarth() {
        double[] u = norm(scaleV(moonRel(host.simTime()), -1));
        camGoal = new double[]{0, 0, len(moonRel(host.simTime())) * Math.tan(Math.toRadians(0.75)),
                Math.toDegrees(Math.acos(clamp(u[2], -1, 1))), Math.toDegrees(Math.atan2(u[0], u[1])), 0};
    }

    /**
     * The direction of the Moon's near side from uniform spin: it turns once per sidereal month,
     * keeping pace with its mean motion, so it faces where the Earth would be on a circular orbit.
     * Mean longitude (Meeus 47.1), brought back from the equinox of date to J2000.
     */
    double[] nearSide(double t) {
        double T = t / (36525 * DAY);
        double L = 218.3164477 + 481267.88123421 * T - 1.3969713 * T + 180;
        double r = Math.toRadians(L);
        return v(Math.sin(r), -Math.cos(r), 0);                       // ecliptic (cos L, sin L, 0) in world axes
    }

    /**
     * From above the Earth, the Sun always to the right of the picture, so a phase is always in the
     * same place on screen: new moon on the right, full moon on the left.
     */
    void frameEarth() {
        double[] c = scaleV(norm(scaleV(earth(host.simTime()), -1)), 1.15e8);     // Earth left of the middle: room for the sunlight
        camGoal = sunGoal(c[0], c[1], c[2], 5e8, 42, -90);
    }

    /** Side-on to the Sun line (the Sun to the left), so the Moon's tilt above and below it shows; as the Moon will be at {@code t}. */
    void frameSide(double t) {
        double[] half = scaleV(moonRel(t), 0.5);                                     // centred between the Earth and the Moon
        camGoal = sunGoal(half[0], half[1], half[2] + 7e7, 2.6e8, 88, -90);             // and low in the view, under the readouts
    }

    /** Glide the clock to a new moon of 2026: the weeks between go by on screen. */
    void glideToNewMoon(int k) {
        pick = k;
        double months = Math.abs(newMoonT[k] - host.simTime()) / SYNODIC;
        frameSide(newMoonT[k]);
        glideTo(newMoonT[k], Math.min(5, 1 + 1.3 * Math.sqrt(months)));
    }

    // ------------------------------------------------------------------ the month, as one slider

    /** Put the month that begins at the new moon near {@code t} on the slider, and the clock {@code day} days into it. */
    void openMonth(double t, double day) {
        month0 = newMoonNear(t);
        month1 = newMoonNear(month0 + SYNODIC);
        jumpTo(month0 + day * DAY);
    }
    /** When play runs past the next new moon, the slider starts on the month it begins. */
    void turnMonth() {
        if (host.simTime() < month1 || host.gliding()) return;
        month0 = month1;
        month1 = newMoonNear(month0 + SYNODIC);
    }
    double dayOfMonth() { return clamp((host.simTime() - month0) / DAY, 0, (month1 - month0) / DAY); }

    /** Play, and the slider that moves the Moon round its orbit. */
    void monthControls(LessonStudio.Controls c) {
        c.slider("Move the Moon", 0, 29.5, this::dayOfMonth, d -> { host.setTime(0); jumpTo(month0 + d * DAY); },
                d -> String.format("Day %.0f: %s", Math.floor(d), phaseName(ahead(host.simTime()))));
        c.play("Play the month", "Pause", () -> host.timeScale() > 0, on -> host.setTime(on ? 2 * DAY : 0));
    }

    // ------------------------------------------------------------------ drawing

    static final double MOON_R = 1737.4e3;
    /** How many times too big the Earth and Moon are drawn in the views from above. */
    static final double BIG = 20;

    double aboveSize() { return trueSizes ? 1 : BIG; }

    /** The line that says what is and isn't to scale. */
    void sizeNote(LessonStudio.Hud hud) {
        double k = host.enlargement();
        hud.note(k > 1.5 ? String.format("Earth and Moon are drawn %.0f times too big so you can see them. The distance between them is to scale.", k)
                          : "True sizes and distances. Space really is this empty!");
    }

    /**
     * The month from above: sunlight from the right, the Moon's orbit, the Earth and the Moon named
     * and (with {@code sight}) the half of the Moon that faces us, where its phase comes from.
     */
    void drawFromAbove(LessonStudio.R3 r, boolean sight) {
        double now = host.simTime(), k = host.enlargement();
        double[] e = earth(now), ek = scaleV(e, 1 / KMU), mk = moonK(), sun = norm(scaleV(e, -1));
        double re = R_EARTH * k / KMU, rm = MOON_R * k / KMU;
        drawOrbit(r, ek, mk, rm);
        double[] side = norm(v(-sun[1], sun[0], 0));
        for (int i = -2; i <= 1; i++) {                                    // (the readout inset covers the corner above)
            double[] from = add(ek, add(scaleV(sun, 780), scaleV(side, 100 * i)));
            r.arrow(from, add(from, scaleV(sun, -190)), alpha(SUN_C, 220), 3f);
        }
        r.label(add(ek, add(scaleV(sun, 700), scaleV(side, -285))), "Sunlight", SUN_C, 15f, 0, 0);
        if (k < 3) { r.ring(mk, 9, alpha(INK, 200), 1.6f); r.ring(ek, 11, new Color(130, 180, 240, 200), 1.6f); }
        r.labelBelow(ek, re, "Earth", new Color(170, 208, 255), 14f);
        // The Moon's name on the side away from Earth, clear of the lines between them.
        double[] a = new double[4], b = new double[4];
        if (r.proj(ek[0], ek[1], ek[2], a) && r.proj(mk[0], mk[1], mk[2], b)) {
            double d = Math.max(1, Math.hypot(b[0] - a[0], b[1] - a[1])), ux = (b[0] - a[0]) / d, uy = (b[1] - a[1]) / d;
            double off = Math.max(10, rm * b[3]);
            r.label(mk, "Moon", INK, 14f, (int) Math.round(ux * (off + 32)), (int) Math.round(uy * (off + 18)));
        }
        if (!sight) return;
        double[] toE = norm(sub(ek, mk)), across = norm(cross(v(0, 0, 1), toE));
        r.line(add(mk, scaleV(toE, 1.5 * rm + 6)), add(ek, scaleV(toE, -1.15 * re - 4)), alpha(ACCENT, 190), 1.8f, true);
        double[][] arc = new double[25][];
        for (int i = 0; i < arc.length; i++) {
            double q = Math.PI * (i / (arc.length - 1.0) - 0.5), R = 1.28 * rm + 3;
            arc[i] = add(mk, add(scaleV(toE, R * Math.cos(q)), scaleV(across, R * Math.sin(q))));
        }
        r.polyline(arc, false, ACCENT, 3.2f, false);
        // Its name beyond the arc's upper end, or its left one when the arc lies flat; clear of the Moon either way.
        double[] p = new double[4], q = new double[4];
        if (!r.proj(arc[0][0], arc[0][1], arc[0][2], p) || !r.proj(arc[24][0], arc[24][1], arc[24][2], q)) return;
        double dx = p[0] - q[0], dy = p[1] - q[1], d = Math.max(1, Math.hypot(dx, dy)), end = Math.signum(-dy * 1.2 - dx * 0.5 + 1e-9);
        dx *= end / d; dy *= end / d;
        r.label(end > 0 ? arc[0] : arc[24], "the half we see", ACCENT, 13f, (int) Math.round(62 * dx), (int) Math.round(16 * dy));
    }

    /** The inset that goes with the view from above: the Moon as we see it from Earth, and its phase. */
    void insetFromEarth(LessonStudio.Hud hud, String phase) {
        hud.inset("What we see from Earth", 262, 292, (g, b) -> {
            double rr = Math.min(b.width, b.height - 34) * 0.44;
            double cx = b.getCenterX(), cy = b.y + (b.height - 34) / 2.0;
            host.drawMoonFromEarth(g, cx, cy, rr);
            g.setColor(new Color(255, 255, 255, 46));
            g.setStroke(new BasicStroke(1f));
            g.draw(new Ellipse2D.Double(cx - rr, cy - rr, 2 * rr, 2 * rr));       // the disc, where it is dark
            g.setFont(LessonStudio.uiFont(Font.BOLD, 19f));
            g.setColor(INK);
            g.drawString(phase, (float) (cx - g.getFontMetrics().stringWidth(phase) / 2.0), b.y + b.height - 12);
        });
    }

    /** The inset that goes with the view from Earth: where the Moon is, from above, the Sun to the right. */
    void insetFromAbove(LessonStudio.Hud hud, boolean bounce) {
        double ah = Math.toRadians(ahead(host.simTime()));
        hud.inset(bounce ? "How the light gets there" : "Seen from above", 262, 230, (g, b) -> {
            double cx = b.getCenterX() - 14, cy = b.getCenterY(), R = Math.min(b.width, b.height) * 0.37;
            double mx = cx + R * Math.cos(ah), my = cy - R * Math.sin(ah);
            g.setStroke(new BasicStroke(1.2f));
            g.setColor(new Color(200, 210, 230, 110));
            g.draw(new Ellipse2D.Double(cx - R, cy - R, 2 * R, 2 * R));
            g.setColor(SUN_C);
            double x1 = b.x + b.width - 4;
            for (int i = -1; i <= 1; i++) arrow2(g, x1, cy + 34 * i, cx + R + 14, cy + 34 * i, SUN_C, 2f);
            g.setFont(LessonStudio.uiFont(Font.BOLD, 11.5f));
            g.drawString("Sunlight", (float) (x1 - 48), (float) (cy + 34 * 2 + 4));
            if (bounce) {
                arrow2(g, cx + R + 10, cy + 5, cx + 17, cy + 5, SUN_C, 2f);
                double d = Math.hypot(mx - cx, my - cy), ux = (mx - cx) / d, uy = (my - cy) / d;
                arrow2(g, cx + ux * 19, cy + uy * 19, mx - ux * 12, my - uy * 12, new Color(140, 196, 255), 2.4f);
            }
            halfLit(g, cx, cy, 13, new Color(92, 150, 226));
            halfLit(g, mx, my, 8, new Color(214, 214, 220));
            g.setColor(new Color(170, 208, 255));
            g.drawString("Earth", (float) (cx - 15), (float) (cy + 29));
            g.setColor(INK);
            g.drawString("Moon", (float) (mx - 15), (float) (my + (Math.sin(ah) >= 0 ? -14 : 23)));
        });
    }

    /** A ball lit from the right. */
    static void halfLit(Graphics2D g, double x, double y, double r, Color c) {
        g.setColor(LessonStudio.scale(c, 0.22));
        g.fill(new Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r));
        g.setColor(c);
        g.fill(new Arc2D.Double(x - r, y - r, 2 * r, 2 * r, -90, 180, Arc2D.CHORD));
    }
    static void arrow2(Graphics2D g, double x0, double y0, double x1, double y1, Color c, float w) {
        double d = Math.hypot(x1 - x0, y1 - y0), ux = (x1 - x0) / d, uy = (y1 - y0) / d, h = 8;
        g.setColor(c);
        g.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(x0, y0, x1 - ux * h * 0.8, y1 - uy * h * 0.8));
        Path2D.Double p = new Path2D.Double();
        p.moveTo(x1, y1);
        p.lineTo(x1 - ux * h - uy * h * 0.5, y1 - uy * h + ux * h * 0.5);
        p.lineTo(x1 - ux * h + uy * h * 0.5, y1 - uy * h - ux * h * 0.5);
        p.closePath();
        g.fill(p);
    }

    // ------------------------------------------------------------------ light on the Moon

    static double secondsOf(int[] utc) {
        return java.time.Duration.between(LocalDateTime.of(2000, 1, 1, 12, 0),
                LocalDateTime.of(utc[0], utc[1], utc[2], utc[3], utc[4])).getSeconds();
    }

    /** The share of a disc of angular radius a hidden by a disc of radius b whose centre is d away (all radians). */
    static double hidden(double a, double b, double d) {
        if (d >= a + b) return 0;
        if (d <= Math.abs(b - a)) return b >= a ? 1 : sq(b / a);
        double a2 = a * a, b2 = b * b;
        double x = Math.acos(clamp((d * d + a2 - b2) / (2 * d * a), -1, 1)), y = Math.acos(clamp((d * d + b2 - a2) / (2 * d * b), -1, 1));
        double area = a2 * (x - Math.sin(2 * x) / 2) + b2 * (y - Math.sin(2 * y) / 2);
        return area / (Math.PI * a2);
    }

    /**
     * Sunlight at the Moon's centre as a share of full sunlight: the part of the Sun's disc seen
     * past the Earth (and the lowest 60 km of its air), plus the light the air bends into the
     * shadow ({@link UmbraLight}, reddened; its luminance).
     */
    double sunlightOnMoon(double t) {
        double[] e = earth(t), rel = moonRel(t), m = add(e, rel);
        double aSun = Math.asin(R_SUN / len(m));
        double[] toE = sub(e, m);
        double aE = Math.asin(Math.min(1, (R_EARTH + UmbraLight.H_TOP_KM * 1e3) / len(toE)));
        double seen = 1 - hidden(aSun, aE, Math.toRadians(sep(scaleV(m, -1), toE)));
        double[] ax = norm(e);
        double along = dot(rel, ax);
        if (along <= 0) return seen;
        double off = len(sub(rel, scaleV(ax, along)));
        double[] rgb = new double[3];
        UmbraLight.earth(along / 1e3, aSun).at(off / (UmbraLight.R_KM * 1e3), rgb);
        return seen + 0.2126 * rgb[0] + 0.7152 * rgb[1] + 0.0722 * rgb[2];
    }

    /** "1 / 120,000" or "62%": a share of sunlight, readably. */
    static String share(double f) {
        if (f >= 0.01) return String.format("%.0f%%", 100 * f);
        double n = 1 / f, p = Math.pow(10, Math.floor(Math.log10(n)) - 1);
        return String.format("1 / %,.0f", Math.round(n / p) * p);
    }

    /**
     * Earthshine at the Moon as a share of sunlight: the Earth's disc, of geometric albedo p and
     * angular radius R/d, at phase angle α (Sun–Earth–Moon), lights it with p (R/d)² Φ(α),
     * Φ Lambert's phase law, (sin α + (π − α) cos α) / π.
     */
    double earthshine(double t) {
        double a = Math.toRadians(elongation(t)), d = len(moonRel(t));
        double phi = (Math.sin(a) + (Math.PI - a) * Math.cos(a)) / Math.PI;
        return EARTH_GEOM_ALBEDO * sq(R_EARTH / d) * phi;
    }

    /** The Moon's orbit, a line that passes behind the Earth and leaves the Moon's own disc (radius {@code rm}) clear. */
    void drawOrbit(LessonStudio.R3 r, double[] ek, double[] mk, double rm) {
        if (orbitRel == null) return;
        if (Math.abs(host.simTime() - orbitT0) > 5 * DAY) sampleOrbit();     // the orbit drifts: keep the month around now
        double[] a = new double[4], b = new double[4], q = new double[4];
        double re = R_EARTH * host.enlargement() / KMU;
        boolean seeE = r.proj(ek[0], ek[1], ek[2], a), seeM = r.proj(mk[0], mk[1], mk[2], b);
        int n = orbitRel.length;
        for (int i = 0; i < n; i++) {
            double[] p0 = add(ek, scaleV(orbitRel[i], 1 / KMU)), p1 = add(ek, scaleV(orbitRel[(i + 1) % n], 1 / KMU));
            if (!r.proj(p0[0], p0[1], p0[2], q)) continue;
            if (seeM && Math.hypot(q[0] - b[0], q[1] - b[1]) < 1.12 * rm * b[3]) continue;
            if (seeE && q[2] > a[2] && Math.hypot(q[0] - a[0], q[1] - a[1]) < re * a[3]) continue;
            r.seg(p0, p1, new Color(200, 210, 230, 130), 1.6f);
        }
    }

    /**
     * A close-up of the Earth from the side with the Moon's shadow going by {@code off} metres above
     * it (NaN: not a new moon), its outer part the penumbra; and under it the year's new moons: how
     * far above or below the Sun line each one passes, and which can cast a shadow on Earth.
     */
    void insetYear(LessonStudio.Hud hud, boolean reveal, double off, boolean hits) {
        hud.inset("Close-up of Earth", 300, 336, (g, box) -> {
            Rectangle top = new Rectangle(box.x, box.y, box.width, 150), b = new Rectangle(box.x, box.y + 186, box.width, box.height - 186);
            closeUp(g, top, off, hits);
            g.setFont(LessonStudio.uiFont(Font.BOLD, 11.5f));
            g.setColor(DIM);
            g.drawString("EVERY NEW MOON OF 2026", box.x + 2, box.y + 174);
            double x0 = b.x + 14, x1 = b.x + b.width - 14, cy = b.getCenterY() - 4, k = (b.height / 2.0 - 24) / 5.2;
            if (reveal) {
                g.setColor(new Color(255, 200, 92, 46));
                g.fill(new Rectangle2D.Double(b.x, cy - ECLIPSE_LIMIT * k, b.width, 2 * ECLIPSE_LIMIT * k));
            }
            g.setColor(alpha(SUN_C, 190));
            g.setStroke(new BasicStroke(1.3f));
            g.draw(new Line2D.Double(b.x, cy, b.x + b.width, cy));
            g.setFont(LessonStudio.uiFont(Font.PLAIN, 11.5f));
            FontMetrics fm = g.getFontMetrics();
            for (int i = 0; i < 12; i++) {
                double x = x0 + (x1 - x0) * i / 11, y = cy - newMoonLat[i] * k;
                boolean ecl = reveal && Math.abs(newMoonLat[i]) < ECLIPSE_LIMIT;
                double rr = i == pick ? 6.5 : 4.5;
                g.setColor(ecl ? SUN_C : new Color(176, 188, 212));
                g.fill(new Ellipse2D.Double(x - rr, y - rr, 2 * rr, 2 * rr));
                if (i == pick) { g.setColor(Color.WHITE); g.draw(new Ellipse2D.Double(x - 9.5, y - 9.5, 19, 19)); }
                String m = "JFMAMJJASOND".substring(i, i + 1);
                g.setColor(ecl ? SUN_C : DIM);
                g.drawString(m, (float) (x - fm.stringWidth(m) / 2.0), b.y + b.height - 6);
            }
            g.setColor(DIM);
            g.drawString("Moon passes above", b.x + 2, b.y + 12);
            g.drawString("Moon passes below", b.x + 2, b.y + b.height - 24);
            if (reveal) { g.setColor(SUN_C); g.drawString("eclipse zone", (float) (b.x + b.width - fm.stringWidth("eclipse zone") - 2), (float) (cy + ECLIPSE_LIMIT * k + 13)); }
        });
    }

    private void closeUp(Graphics2D g, Rectangle b, double off, boolean hits) {
        double re = 34, k = re / R_EARTH, cx = b.x + b.width * 0.34, cy = b.getCenterY(), x1 = b.x + b.width;
        Shape clip = g.getClip();
        g.clip(b);
        // From the side, as the main view looks: the Sun to the right.
        host.drawEarthFrom(g, norm(cross(norm(scaleV(earth(host.simTime()), -1)), v(0, 0, 1))), cx, cy, re);
        g.setFont(LessonStudio.uiFont(Font.BOLD, 12f));
        FontMetrics fm = g.getFontMetrics();
        if (!Double.isNaN(off)) {
            double y = cy - off * k, half = 3.45e6 * k;                    // the penumbra at the Earth is about 6,900 km across
            double lim = b.height / 2.0 - 8;
            boolean out = Math.abs(off * k) > lim + half;
            Color c = hits ? new Color(255, 160, 90) : new Color(170, 180, 210);
            if (!out) {
                g.setColor(alpha(c, 70));
                g.fill(new Rectangle2D.Double(b.x, y - half, b.width, 2 * half));
                arrow2(g, x1 - 4, y, hits ? cx + Math.sqrt(Math.max(0, re * re - (y - cy) * (y - cy))) + 2 : b.x + 6, y, c, 2.6f);
            }
            String s = hits ? "The shadow lands on Earth"
                    : String.format("Shadow misses by %,.0f km", Math.round((Math.abs(off) - R_EARTH) / 1e3 / 100) * 100.0);
            g.setColor(c);
            float ty = (float) (off > 0 == hits ? b.y + b.height - 8 : b.y + 14);     // clear of the shadow
            if (out) ty = (float) (off > 0 ? b.y + 14 : b.y + b.height - 8);
            g.drawString(s + (out ? off > 0 ? ", above here" : ", below here" : ""), (float) (x1 - fm.stringWidth(s + (out ? ", above here" : "")) - 2), ty);
        }
        g.setClip(clip);
    }

    /**
     * The Moon's track through the Earth's shadow as we see it, at the Moon's distance: the umbra
     * (radius R − d (R☉ − R) / D) and penumbra, both 1% wider for the air, as eclipse tables take them.
     */
    void insetShadow(LessonStudio.Hud hud) {
        double t = host.simTime();
        double[] c = shadowOffset(t);
        double D = len(earth(t)), d = len(moonRel(t));
        double um = 1.01 * (R_EARTH - d * (R_SUN - R_EARTH) / D), pe = 1.01 * (R_EARTH + d * (R_SUN + R_EARTH) / D);
        hud.inset("Earth's shadow, from Earth", 262, 210, (g, b) -> {
            double cx = b.getCenterX(), cy = b.getCenterY() + 4, k = (b.height / 2.0 - 12) / pe;
            g.setColor(new Color(64, 60, 70));
            g.fill(new Ellipse2D.Double(cx - pe * k, cy - pe * k, 2 * pe * k, 2 * pe * k));
            boolean told = !redStep.predict.open();                            // its colour is the question
            g.setColor(told ? new Color(74, 22, 16) : new Color(28, 27, 34));
            g.fill(new Ellipse2D.Double(cx - um * k, cy - um * k, 2 * um * k, 2 * um * k));
            double[] a = shadowOffset(t - 3 * 3600), z = shadowOffset(t + 3 * 3600);
            g.setColor(new Color(255, 255, 255, 90));
            g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f, new float[]{4f, 4f}, 0f));
            g.draw(new Line2D.Double(cx + a[0] * k, cy - a[1] * k, cx + z[0] * k, cy - z[1] * k));
            double rm = MOON_R * k, mx = cx + c[0] * k, my = cy - c[1] * k;
            boolean total = Math.hypot(c[0], c[1]) < um - MOON_R;
            g.setColor(total ? told ? new Color(206, 92, 58) : new Color(120, 118, 126) : new Color(226, 226, 230));
            g.fill(new Ellipse2D.Double(mx - rm, my - rm, 2 * rm, 2 * rm));
            g.setFont(LessonStudio.uiFont(Font.BOLD, 11.5f));
            g.setColor(told ? new Color(255, 168, 146) : new Color(190, 186, 200));
            g.drawString("dark shadow", (float) (cx - 34), (float) (cy + um * k - 5));
            g.setColor(new Color(190, 186, 200));
            g.drawString("faint outer shadow", (float) (cx - 52), (float) (cy + pe * k - 6));
        });
    }

    /** The Moon's place in the sky from the middle of the Earth's shadow (m at its distance): {right, up}, north up. */
    double[] shadowOffset(double t) {
        double[] ax = norm(earth(t)), rel = moonRel(t), off = sub(rel, scaleV(ax, dot(rel, ax)));
        double[] right = norm(cross(ax, v(0, 0, 1))), up = cross(right, ax);
        return new double[]{dot(off, right), dot(off, up)};
    }

    static String utc(double t) {
        return LocalDateTime.of(2000, 1, 1, 12, 0).plusSeconds(Math.round(t)).format(DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH));
    }

    /** Checks of the phases: the Earth and Moon from above at a paused moment of the month. */
    LessonStudio.Step aboveCheck(LessonStudio.Step s, double day) {
        return s.guided().unit(KMU).cam("Earth", () -> camGoal).enlarge("Earth", () -> BIG).locked()
                .enter(() -> {
                    host.showOnly(null, "Earth"); host.setOrbits(false, false); host.setTime(0);
                    openMonth(secondsOf(2026, 10, 10), day); sampleOrbit(); frameEarth();
                });
    }

    LessonStudio.LessonDef build() {
        List<LessonStudio.Step> s = new ArrayList<>();

        s.add(phasesStep = step("Why does the Moon change shape?", """
                The Moon makes no light of its own. The Sun lights **one half** of it, always.
                So why do we see a full Moon one week and a thin crescent the next?
                """)
                .guided()
                .was("Phases: the Moon is always half lit")
                .predict("The Moon moves round to the Sun's side of Earth. What will we see from Earth?", 2,
                        "The lit half now faces away from us, so we see almost nothing: a {k:new moon}.",
                        () -> glideTo(month1, 5),
                        "A full Moon", "A half Moon", "Almost no Moon at all")
                .tryIt("Drag the slider to move the Moon. Can you make a **half Moon**? A **full Moon**?")
                .key("Half of the Moon is always lit. Its phase is how much of that lit half faces us.")
                .more("""
                        At **new moon** the Moon is between us and the Sun, and its lit half faces away. A
                        week later, a quarter of the way round, we see half the disc lit: **first
                        quarter**. At **full moon** it is on the far side of Earth and we see its whole lit
                        face. Then it wanes back to new.

                        Phases are **not** Earth's shadow on the Moon. That is a lunar eclipse, and it
                        only happens at a full moon.

                        This is the real Moon, lit by the real Sun, on real dates.
                        """, () -> host.setTime(1.5 * DAY))
                .maths("""
                        A full set of phases takes **29.5 days**. The phase depends only on the angle
                        between the Sun and the Moon as seen from Earth: 0° at new moon, 90° at first
                        quarter, 180° at full moon.

                        $ lit part = (1 − cos angle) / 2
                        """)
                .watch(this::moonK)
                .unit(KMU)
                .cam("Earth", () -> camGoal)
                .enlarge("Earth", () -> phasesView == 0 ? aboveSize() : 1)
                .locked()
                // Round the Moon from the Sun's side to the far side: full, half, then new.
                .intro("""
                        at 0    target Moon span 4.5 R yaw sun+0 pitch 84
                        at 3    yaw sun+90 span 4 R
                        at 6    yaw sun+180 span 3.6 R pitch 86
                        """)
                .enter(() -> {
                    host.showOnly(null, "Earth"); host.setOrbits(false, false); host.setTime(0);
                    openMonth(secondsOf(2026, 10, 10), 15);               // full moon; play takes it on to new
                    sampleOrbit();
                    phasesStep.follow = phasesView == 0 ? "Earth" : "Moon";
                })
                .live(() -> { turnMonth(); if (phasesView == 0) frameEarth(); else frameFromEarth(); })
                .controls(c -> {
                    monthControls(c);
                    c.choices("View", new String[]{"From space", "From Earth"}, () -> phasesView, k -> {
                        phasesView = k;
                        phasesStep.follow = k == 0 ? "Earth" : "Moon";
                    });
                    c.toggle("Show true sizes", () -> trueSizes, x -> trueSizes = x);
                })
                .scene((r, hud, t) -> {
                    double now = host.simTime(), el = elongation(now), lit = (1 - Math.cos(Math.toRadians(el))) / 2;
                    String phase = phaseName(ahead(now));
                    if (phasesView == 0) {
                        drawFromAbove(r, true);
                        insetFromEarth(hud, phase);
                        sizeNote(hud);
                    } else {
                        insetFromAbove(hud, false);
                    }
                    hud.title(phase, ACCENT);
                    hud.row("day of the month", String.format("%.0f of 29.5", Math.floor(dayOfMonth())));
                    hud.row("lit part we see", String.format("%.0f%%", 100 * lit));
                }));

        s.add(shineStep = step("Why does the dark part of the Moon glow?", """
                Look closely at a thin crescent Moon. The rest of the disc isn't black: it glows a
                faint grey.
                """)
                .guided()
                .was("Earthshine: the dark part isn't black")
                .predict("Where does that faint glow come from?", 1,
                        "Sunlight hits Earth, bounces to the Moon's night side, and comes back to us. It is called {k:earthshine}.",
                        () -> { if (shineEv < 4) shineEv = 7; },
                        "The Moon glows a little by itself", "Sunlight bounced off Earth", "Light from the stars")
                .tryIt("Turn the brightness down to normal, then back up. When does the glow appear?")
                .key("The Moon's dark part is lit by Earth: sunlight that bounced off us.")
                .more("""
                        Seen from the Moon at that moment, Earth is nearly full and almost four times as
                        wide as the Moon looks to us. It lights the lunar night far better than a full
                        Moon lights ours.

                        Earthshine is still very faint next to sunlight. To show it, this view is
                        brightened, and the sunlit crescent burns out to white. Photos of earthshine look
                        like that too. An old ballad calls it "the old Moon in the new Moon's arms".
                        """)
                .maths("""
                        Earthshine on the Moon is about **1/10,000** as bright as sunlight. It depends on
                        how reflective Earth is, how big Earth looks from the Moon, and how much of
                        Earth's lit side faces it.

                        $ earthshine ≈ albedo × (R(Earth) / d)² × phase

                        Photographers count brightness in **stops**: each stop is 2 times the light, so 7
                        stops is 2 × 2 × 2 × 2 × 2 × 2 × 2 = 128 times.
                        """)
                .watch(this::moonK)
                .unit(KMU)
                .cam("Moon", () -> camGoal)
                .exposure(() -> shineEv)
                .enter(() -> {
                    host.showOnly(null, "Earth"); host.setOrbits(false, false); host.setTime(0);
                    jumpTo(newMoonNear(secondsOf(2026, 10, 10)) + 2.6 * DAY);   // a waxing crescent, three days old
                    frameFromEarth();
                })
                .controls(c -> c.slider("Brightness of the view", 0, 10, () -> shineEv, x -> shineEv = x,
                        x -> x < 0.05 ? "normal" : String.format(x < 3 ? "%.1f× the light" : "%,.0f× the light", Math.pow(2, x))))
                .scene((r, hud, t) -> {
                    double now = host.simTime(), el = elongation(now), lit = (1 - Math.cos(Math.toRadians(el))) / 2;
                    boolean told = !shineStep.predict.open();                  // don't give the answer away first
                    insetFromAbove(hud, told);
                    hud.title(told ? "Earthshine" : phaseName(ahead(now)), ACCENT);
                    hud.row("lit by the Sun", String.format("%.0f%%", 100 * lit), SUN_C);
                    if (!told) { hud.row("in the dark", String.format("the other %.0f%%", 100 * (1 - lit))); return; }
                    hud.row("lit only by Earth", String.format("the other %.0f%%", 100 * (1 - lit)), new Color(140, 196, 255));
                    hud.row("earthshine", share(earthshine(now)) + " of sunlight");
                }));

        s.add(faceStep = step("Why do we always see the same face?", """
                The Moon always shows us the same dark patches. Nobody saw its far side until a
                spacecraft flew behind it in 1959.
                """)
                .guided()
                .was("The same face, always")
                .predict("Does the Moon spin?", 1,
                        "It turns exactly once per orbit, so the same side (the red line) keeps facing us.",
                        () -> host.setTime(2 * DAY),
                        "No, that's why we see one face", "Yes, exactly once per orbit", "Yes, many times per orbit")
                .tryIt("Press play and follow the red line. Then pick **Imagine no spin**. What changes?")
                .key("The Moon spins once per orbit, so the same side always faces Earth.")
                .more("""
                        This is called {k:synchronous rotation}. Earth's tides slowed the Moon's spin until
                        it matched its orbit, long ago. Most big moons in the solar system do the same.

                        If the Moon didn't spin at all, we would be looking at its far side after two weeks.

                        "Far side" doesn't mean "dark side": every part of the Moon gets two weeks of day and
                        two weeks of night.
                        """)
                .maths("""
                        One spin = one orbit = **27.3 days**. (Phases take 29.5 days, because Earth moves
                        along its own orbit meanwhile and the Moon has to catch up with the Sun.)

                        The spin is perfectly steady but the orbit isn't quite a circle, so the Moon runs a
                        little ahead and behind. Its face rocks a few degrees either way, the
                        {k:libration}, and over time we see 59% of its surface.
                        """)
                .watch(() -> add(moonK(), scaleV(face(), MOON_R * host.enlargement() / KMU)))
                .unit(KMU)
                .cam("Earth", () -> camGoal)
                .enlarge("Earth", () -> faceView == 0 ? aboveSize() : 1)
                .locked()
                .enter(() -> {
                    host.showOnly(null, "Earth"); host.setOrbits(false, false); host.setTime(0);
                    openMonth(secondsOf(2026, 10, 10), 9);
                    sampleOrbit();
                    noSpin = false;
                    faceStep.follow = faceView == 1 ? "Moon" : "Earth";
                })
                .live(() -> { turnMonth(); if (faceView == 1) frameFromEarth(); else frameEarth(); })
                .controls(c -> {
                    c.choices("The Moon's spin", new String[]{"As it really is", "Imagine no spin"}, () -> noSpin ? 1 : 0, k -> {
                        noSpin = k == 1;
                        markNoSpin = nearSide(host.simTime());
                        host.holdMoonSpin(noSpin);
                    });
                    monthControls(c);
                    c.choices("View", new String[]{"From space", "From Earth"}, () -> faceView, k -> {
                        faceView = k;
                        faceStep.follow = k == 1 ? "Moon" : "Earth";
                    });
                    c.toggle("Show true sizes", () -> trueSizes, x -> trueSizes = x);
                })
                .scene((r, hud, t) -> {
                    double now = host.simTime();
                    double[] mk = moonK(), f = face();
                    double off = Math.abs(Math.IEEEremainder(eclLon(f) - eclLon(scaleV(moonRel(now), -1)), 360));
                    if (faceView == 0) {
                        drawFromAbove(r, false);
                        double rm = MOON_R * host.enlargement() / KMU;
                        r.line(add(mk, scaleV(f, rm)), add(mk, scaleV(f, rm + 85)), PERI_C, 4f, false);
                        r.label(add(mk, scaleV(f, rm + 100)), noSpin ? "the face we saw" : "the face we know", PERI_C, 13.5f, 0, 0);
                        insetFromEarth(hud, off < 30 ? "The face we know" : off < 150 ? "Turning away" : "The far side!");
                        sizeNote(hud);
                    } else insetFromAbove(hud, false);
                    hud.title(noSpin ? "Imagined: no spin" : "The real Moon", noSpin ? ORANGE : ACCENT);
                    hud.row("one orbit", "27.3 days");
                    hud.row("one spin", noSpin ? "never" : faceStep.predict.open() ? "?" : "27.3 days", PERI_C);
                }));

        s.add(step("Why isn't there an eclipse every month?", """
                In a {k:solar eclipse} the new moon's shadow lands on Earth. There is a new moon every
                month, passing between us and the Sun.
                """)
                .guided()
                .was("Why not an eclipse every month?")
                .predict("How often does the new moon's shadow hit Earth?", 1,
                        "The Moon's orbit is tilted, so its shadow usually misses. Here it is on Feb 17, 2026, one of the two hits of the year.",
                        () -> glideToNewMoon(1),
                        "Every month", "About twice a year", "About once in ten years")
                .tryIt("Slide through the new moons of 2026 and watch the shadow. Can you find the **other** eclipse?")
                .key("The Moon's orbit is tilted 5°. Most new moons pass above or below the Sun line, and the shadow misses us.")
                .more("""
                        You are looking at the Moon's orbit from the side. The yellow line runs from Earth
                        straight to the Sun.

                        The tilted orbit crosses the level of the Sun line at only two places. When a new
                        moon falls near one of them, the shadow lands. That happens about twice a year, in
                        {k:eclipse seasons}.

                        Full moons work the same way: usually the Moon passes above or below Earth's shadow,
                        and sometimes it goes through it. That is a **lunar** eclipse.
                        """)
                .maths("""
                        The orbit is tilted by **5.1°**. For a solar eclipse the new moon must be within
                        about **1.5°** of the Sun line, seen from Earth.

                        In 2026: February 17 (0.9° below, a ring-shaped annular eclipse) and August 12 (0.9°
                        above, a total eclipse).
                        """)
                .watch(this::moonK)
                .unit(KMU)
                .cam("Earth", () -> camGoal)
                .enlarge("Earth", () -> 1)
                .enter(() -> {
                    host.showOnly(null, "Earth"); host.setOrbits(false, false); host.setTime(0);
                    findNewMoons();
                    pick = 0;
                    jumpTo(newMoonT[0]);
                    sampleOrbit(); frameSide(host.simTime());
                })
                .controls(c -> c.slider("New moon of 2026", 0, 11, () -> pick, x -> {
                    int k = (int) Math.round(x);
                    if (k != pick) glideToNewMoon(k);                      // the weeks between go by on screen
                }, x -> dateOf(newMoonT[(int) Math.round(x)])))
                .scene((r, hud, t) -> {
                    double now = host.simTime(), k = host.enlargement();
                    double[] e = earth(now), ek = scaleV(e, 1 / KMU), rel = moonRel(now), mk = add(ek, scaleV(rel, 1 / KMU));
                    double[] sun = norm(scaleV(e, -1));
                    double re = R_EARTH * k / KMU, rm = MOON_R * k / KMU, beta = eclLat(rel);
                    boolean atNew = elongation(now) < 6, hits = Math.abs(beta) < ECLIPSE_LIMIT;
                    drawOrbit(r, ek, mk, rm);
                    r.ring(mk, 7, alpha(INK, 210), 1.5f);                    // its dark side is toward us
                    r.line(add(ek, scaleV(sun, 1.3 * re)), add(ek, scaleV(sun, 520)), alpha(SUN_C, 200), 1.8f, false);
                    r.label(add(ek, scaleV(sun, 455)), "to the Sun", SUN_C, 14f, 0, beta >= 0 ? 20 : -20);
                    r.labelBelow(ek, re, "Earth", new Color(170, 208, 255), 14f);
                    if (atNew) {                                             // the shadow: a cone that closes about at the Earth's distance
                        double[] up = v(0, 0, 1), top = add(mk, scaleV(up, rm)), bot = add(mk, scaleV(up, -rm));
                        double L = MOON_R / Math.sin(Math.asin((R_SUN - MOON_R) / len(add(e, rel)))) / KMU;
                        double[] ax = norm(add(e, rel)), tip = add(mk, scaleV(ax, L));
                        Color c = hits ? new Color(255, 150, 90, 120) : new Color(150, 160, 190, 80);
                        r.poly(new double[][]{top, tip, bot}, c, alpha(c, 210), 1.2f, 1);
                        r.label(add(mk, scaleV(ax, 0.45 * L)), "Moon's shadow", hits ? ORANGE : DIM, 13f, 0, beta >= 0 ? -24 : 24);
                    }
                    r.label(mk, "New Moon", INK, 14f, 0, beta >= 0 ? -26 : 28);
                    insetYear(hud, pick > 0, atNew ? dot(rel, v(0, 0, 1)) : Double.NaN, hits);
                    if (!atNew) hud.title("Time is passing", DIM);
                    else hud.title(hits ? "Solar eclipse!" : "No eclipse", hits ? SUN_C : ACCENT);
                    hud.row("new moon of", dateOf(newMoonT[pick]));
                    hud.row("the shadow", !atNew ? "..." : hits ? "hits Earth" : "misses Earth", hits && atNew ? SUN_C : INK);
                    hud.note("Side view, all to scale: Earth, the Moon, the distance and the tilt.");
                }));

        s.add(redStep = step("What happens when the Moon enters Earth's shadow?", """
                On **March 3, 2026** the full Moon goes right through Earth's shadow: a {k:total lunar
                eclipse}.
                """)
                .guided()
                .was("The Moon in Earth's shadow")
                .predict("Deep in Earth's shadow, what does the Moon look like?", 1,
                        "It turns {p:dark red}. A little sunlight leaks around Earth through our air, which removes the blue.",
                        () -> { host.setTime(0); glideTo(secondsOf(ECL_MAX), 7); },
                        "It disappears completely", "It turns red", "It turns blue")
                .tryIt("Slide through the eclipse. Watch the shadow's curved edge cross the Moon.")
                .key("In a lunar eclipse, Earth blocks the Sun. The Moon turns red with the light of every sunrise and sunset on Earth.")
                .more("""
                        The dark core of the shadow is the {k:umbra}. No sunlight reaches it directly. The
                        light that does get in has skimmed the edge of Earth through our atmosphere. The air
                        bends it into the shadow and scatters the blue out of it on the way.

                        This view brightens as the Moon darkens, as your eye would. Without that, the Moon
                        would nearly vanish.
                        """)
                .maths("""
                        At mid-eclipse the middle of the Moon gets about **1/13,000** of full sunlight. To
                        show it, the view is made thousands of times brighter than at the start.

                        A cloudier or dustier atmosphere can make an eclipse ten or a hundred times darker
                        still.
                        """)
                .watch(this::moonK)
                .unit(KMU)
                .cam("Moon", () -> camGoal)
                .autoExposure(0)
                .enter(() -> {
                    host.showOnly(null, "Earth"); host.setOrbits(false, false); host.setTime(0);
                    host.goToUTC(2026, 3, 3, 9, 30);
                    frameFromEarth();
                })
                .live(() -> {
                    frameFromEarth();
                    if (host.timeScale() > 0 && host.simTime() > ECL_END) host.setTime(0);     // play stops when it is over
                })
                .controls(c -> {
                    c.slider("Move through the eclipse", 0, 1, () -> clamp((host.simTime() - ECL_START) / (ECL_END - ECL_START), 0, 1),
                            x -> { host.setTime(0); jumpTo(ECL_START + x * (ECL_END - ECL_START)); },
                            _ -> utc(host.simTime()) + " UTC");
                    c.play("Play the eclipse", "Pause", () -> host.timeScale() > 0, on -> {
                        if (on && host.simTime() > ECL_END - 60) jumpTo(ECL_START);
                        host.setTime(on ? 480 : 0);
                    });
                    c.button("Go to the middle of the eclipse", () -> { host.setTime(0); glideTo(secondsOf(ECL_MAX), 5); });
                })
                .scene((r, hud, t) -> {
                    double now = host.simTime();
                    boolean total = now >= secondsOf(ECL_U2) && now < secondsOf(ECL_U3);
                    String stage = now < secondsOf(ECL_U1) ? "About to begin"
                            : now < secondsOf(ECL_U2) ? "The shadow moves across"
                            : total ? "Total: all of it in shadow"
                            : now < secondsOf(ECL_U4) ? "The shadow moves off" : "Over";
                    insetShadow(hud);
                    hud.title(stage, total ? PERI_C : ACCENT);
                    hud.row("time on March 3, 2026", utc(now) + " UTC");
                    hud.row("sunlight reaching the Moon", share(sunlightOnMoon(now)), PERI_C);
                    hud.note(String.format("This view is %s", viewGain(host.exposureEv())));
                }));

        s.add(quarterCheck = aboveCheck(step("Check: a first-quarter Moon", """
                Tonight the Moon is at **first quarter**: exactly half of its face is lit.
                """)
                .reviews("Why does the Moon change shape?"), 7.6)
                .quiz("Seen from Earth, what angle separates the Moon from the Sun?", 2,
                      "At first quarter the Moon is a quarter of the way round its orbit from new moon, so the Sun and "
                    + "the Moon are 90° apart in our sky. We see half of the lit half: half the disc. It is high in the "
                    + "south at sunset.",
                      "0°: it's next to the Sun", "45°", "90°", "180°: it's opposite the Sun")
                .why("Next to the Sun, the Moon turns its dark side to us: that's new moon.",
                     "At 45° from the Sun we'd see a crescent, less than half the disc lit. Compare the two lines from Earth in the scene.",
                     null,
                     "Opposite the Sun, the Moon shows us its whole lit side: that's full moon.")
                .scene((r, hud, t) -> {
                    drawFromAbove(r, false);
                    double[] ek = scaleV(earth(host.simTime()), 1 / KMU), sun = norm(scaleV(ek, -1)), toM = norm(sub(moonK(), ek));
                    double re = R_EARTH * host.enlargement() / KMU;
                    r.line(add(ek, scaleV(sun, 1.1 * re)), add(ek, scaleV(sun, 560)), alpha(SUN_C, 210), 2f, false);
                    r.line(add(ek, scaleV(toM, 1.1 * re)), add(ek, scaleV(toM, 330)), alpha(ACCENT, 210), 2f, false);
                    r.label(add(ek, scaleV(sun, 500)), "to the Sun", SUN_C, 13f, 0, 18);
                    double[][] arc = new double[25][];
                    for (int i = 0; i < arc.length; i++) arc[i] = add(ek, scaleV(norm(lerp(sun, toM, i / 24.0)), 1.9 * re));
                    r.polyline(arc, false, Color.WHITE, 2.2f, false);
                    r.label(add(ek, scaleV(norm(add(sun, toM)), 2.5 * re)), quarterCheck.quiz.solved ? "90°" : "?", Color.WHITE, 17f, 0, 0);
                    insetFromEarth(hud, "First quarter");
                    sizeNote(hud);
                }));

        s.add(crescentCheck = aboveCheck(step("Check: what makes a crescent?", """
                A few days after new moon we see a thin crescent. Most of the Moon's face is dark.
                """)
                .reviews("Why does the Moon change shape?"), 3.4)
                .quiz("Why is most of the Moon's face dark?", 1,
                      "Half of the Moon is lit, as always, but most of that half points away from us. No shadow falls on "
                    + "it: Earth isn't between it and the Sun.",
                      "Earth's shadow covers it", "Most of the lit half faces away from us", "The Sun lights only a thin strip of the Moon",
                      "Clouds on Earth hide it")
                .why("Find Earth's shadow in the scene: it points left, away from the Sun. The Moon is on the other side.",
                     null,
                     "Look at the Moon from space in the scene: the Sun lights a full half of it.",
                     "Clouds would hide the whole Moon, or blur it. The curved edge is the same everywhere on Earth.")
                .scene((r, hud, t) -> {
                    drawFromAbove(r, crescentCheck.quiz.solved);
                    double[] ek = scaleV(earth(host.simTime()), 1 / KMU);
                    shadow(r, ek, norm(ek), R_EARTH * host.enlargement() / KMU, 560, "Earth's shadow", -1);
                    insetFromEarth(hud, "Waxing crescent");
                    sizeNote(hud);
                }));

        s.add(eclipseCheck = aboveCheck(step("Check: eclipses and phases", """
                A solar eclipse needs the Moon's shadow to fall on Earth. A lunar eclipse needs
                Earth's shadow to fall on the Moon.
                """)
                .reviews("Why isn't there an eclipse every month?"), 11)
                .controls(this::monthControls)
                .quiz("At which phases can solar and lunar eclipses happen?", 0,
                      "A solar eclipse needs the Moon between the Sun and the Earth: new moon. A lunar eclipse needs the "
                    + "Earth between the Sun and the Moon: full moon. And only when that new or full moon falls near "
                    + "the Sun line, about twice a year.",
                      "Solar at new moon, lunar at full moon", "Solar at full moon, lunar at new moon",
                      "Both at any phase", "Both only at first quarter")
                .why(null,
                     "Swapped: at full moon the Moon is on the far side of Earth from the Sun, so it can't get in front of the Sun.",
                     "Sun, Earth and Moon have to line up for a shadow to land. At most phases the Moon is off to one side.",
                     "At first quarter the Moon is 90° from the Sun in our sky: nothing is in line to cast a shadow.")
                .live(() -> { turnMonth(); frameEarth(); })
                .scene((r, hud, t) -> {
                    drawFromAbove(r, false);
                    double k = host.enlargement();
                    double[] ek = scaleV(earth(host.simTime()), 1 / KMU), mk = moonK(), away = norm(ek);
                    shadow(r, ek, away, R_EARTH * k / KMU, 560, "Earth's shadow", -1);
                    shadow(r, mk, away, MOON_R * k / KMU, 300, "Moon's shadow", 1);
                    insetFromEarth(hud, phaseName(ahead(host.simTime())));
                    hud.note(String.format("Earth, Moon and shadows are drawn %.0f times too wide. At true size, most shadows miss.", k));
                }));

        ast101(s, phasesStep.exam("Moonrise at full moon", """
                        You are watching a **full Moon** come up over the eastern horizon. Here are the Sun's light, Earth
                        and the Moon at that moment, from above.
                        """, () -> { phasesView = 0; phasesStep.follow = "Earth"; frameEarth(); }, () -> { })
                .quiz("Where is the Sun?", 3,
                      "At full moon the Sun and the Moon are on opposite sides of Earth. So as the Moon rises in the east, the Sun is setting in the west.",
                      "High in the sky", "Right beside the Moon", "Behind the Moon", "Setting in the west")
                .why("Then the Moon would be only a quarter of the sky away from the Sun, and half lit.",
                     "Beside the Sun, the Moon would show us its dark side: a new moon.",
                     "Then the Moon's lit side would face away from us.",
                     null));

        return new LessonStudio.LessonDef("Beginner", "Moon Phases and Eclipses",
                "Phases, the Moon's one face, and why eclipses are rare",
                "Follow the real Moon around the real Earth: see where its phases come from, why it always "
              + "shows us one face, and why only two of 2026's twelve new moons put a shadow on Earth.",
                new Color(220, 220, 235), s, _ -> { });
    }

    static final double ECL_START = secondsOf(new int[]{2026, 3, 3, 9, 30}), ECL_END = secondsOf(new int[]{2026, 3, 3, 13, 36});

    /** Where the Moon's near side points: really, or as held when its spin was stopped. */
    double[] face() { return noSpin && markNoSpin != null ? markNoSpin : nearSide(host.simTime()); }

    /** How much brighter than usual the view is, in words. */
    static String viewGain(double ev) {
        double g = Math.pow(2, ev);
        if (g < 1.5) return "at normal brightness, as for a full Moon.";
        double p = Math.pow(10, Math.max(0, Math.floor(Math.log10(g))));
        return String.format("%,.0f times brighter than normal, as your eye would adapt.", Math.round(g / p) * p);
    }

    /** A body's shadow, a band pointing away from the Sun ({@code side}: which side its name goes, ±1). */
    static void shadow(LessonStudio.R3 r, double[] c, double[] away, double R, double length, String name, int side) {
        // As wide as the body looks, and starting at the edge of its night side.
        double[] across = norm(cross(r.toEye(c[0], c[1], c[2]), away)), end = add(c, scaleV(away, length));
        int n = 24;
        double[][] p = new double[n + 3][];
        for (int i = 0; i <= n; i++) {
            double a = Math.PI * (i / (double) n - 0.5);
            p[i] = add(c, add(scaleV(away, R * Math.cos(a)), scaleV(across, R * Math.sin(a))));
        }
        p[n + 1] = add(end, scaleV(across, 0.75 * R));
        p[n + 2] = add(end, scaleV(across, -0.75 * R));
        r.poly(p, new Color(150, 130, 210, 80), null, 0, 500);
        r.label(add(c, scaleV(away, 0.72 * length)), name, new Color(196, 180, 244), 13f, 0, 0);
    }
}
