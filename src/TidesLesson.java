import java.awt.*;
import java.awt.geom.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Lesson: Tides (AST101 Day 12). The height of the sea is the equilibrium tide of the real Moon and
 * Sun at their real distances (½ (3 cos² z − 1) times 0.36 m and 0.16 m); only the picture of the
 * bulges is exaggerated. The last step slows a spinning moon by its own tidal bulge until it is locked.
 */
final class TidesLesson extends LessonKit {

    /** The Moon's month, its orbit and the slider over it are the Moon lesson's. */
    final MoonLesson moon;

    TidesLesson(LessonStudio.Host host) { super(host); moon = new MoonLesson(host); }

    static final double KMU = MoonLesson.KMU, R_E = MoonLesson.R_EARTH, BIG = 20;
    /** Mass of the Moon and of the Sun in Earths. */
    static final double M_MOON = 0.0123000371, M_SUN = 332946.05;
    static final Color WATER = new Color(70, 150, 255), MOON_T = new Color(214, 220, 236), ISLAND = GREEN;

    // ------------------------------------------------------------------ the tide

    /** Height (m) of the equilibrium tide straight under a body of mass {@code m} (Earths) {@code d} metres away. */
    static double tideScale(double m, double d) { return m * R_E * Math.pow(R_E / d, 3); }
    static double p2(double c) { return (3 * c * c - 1) / 2; }

    /** Height of the sea (m, against no tide) in the direction {@code n} from Earth's centre, at time t. */
    double sea(double[] n, double t) {
        double[] m = moon.moonRel(t), s = scaleV(moon.earth(t), -1);
        return tideScale(M_MOON, len(m)) * p2(dot(n, norm(m))) + tideScale(M_SUN, len(s)) * p2(dot(n, norm(s)));
    }

    /** The difference between high and low tide on the equator (m) when the Moon is {@code ahead}° ahead of the Sun. */
    static double range(double moonM, double sunM, double ahead) {
        return 1.5 * Math.sqrt(moonM * moonM + sunM * sunM + 2 * moonM * sunM * Math.cos(2 * Math.toRadians(ahead)));
    }
    double range(double t) { return range(tideScale(M_MOON, len(moon.moonRel(t))), tideScale(M_SUN, len(moon.earth(t))), moon.ahead(t)); }

    /** The direction (world) from Earth's centre of a place on the equator, turning with the Earth. */
    static double[] equator(double lonDeg, double t) {
        double q = Math.toRadians(280.46062 + 360.98564736629 * t / DAY + lonDeg), e = Math.toRadians(23.4393);
        return v(Math.sin(q) * Math.cos(e), -Math.cos(q), -Math.sin(q) * Math.sin(e));
    }

    /**
     * The sea around the Earth, seen from above: a band whose thickness follows the tide, far too thick.
     * {@code m} and {@code s} are the Moon's and the Sun's shares of it.
     */
    void water(LessonStudio.R3 r, double[] ek, double re, double m, double s, Color line, boolean fill) {
        double now = host.simTime();
        double[] mu = flat(moon.moonRel(now)), su = flat(scaleV(moon.earth(now), -1));
        double hm = tideScale(M_MOON, len(moon.moonRel(now))), hs = tideScale(M_SUN, len(moon.earth(now)));
        int n = 120;
        double[][] in = new double[n][], out = new double[n][];
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            double[] d = v(Math.cos(a), Math.sin(a), 0);
            double h = m * hm * p2(dot(d, mu)) + s * hs * p2(dot(d, su));
            in[i] = add(ek, scaleV(d, re));
            out[i] = add(ek, scaleV(d, re * (1.2 + 0.62 * h)));
        }
        if (fill) {                                                      // one shape: round the outside, then back round the inside
            double[][] band = new double[2 * n + 2][];
            for (int i = 0; i <= n; i++) { band[i] = out[i % n]; band[2 * n + 1 - i] = in[i % n]; }
            r.poly(band, alpha(WATER, 150), null, 0, 2);
        }
        r.polyline(out, true, line, fill ? 2.4f : 1.8f, !fill);
    }
    static double[] flat(double[] a) { return norm(v(a[0], a[1], 0)); }

    // ------------------------------------------------------------------ step 1: a day at the beach

    static final double ISLAND_LON = -140, SPAN = 50 * 3600;
    LessonStudio.Step dayStep, springStep, lockStep;
    double[] camGoal = {0, 0, 5e8, 6, 0};
    double t0;                                                       // when the island's record starts

    /** From above, the Moon always to the left, so the bulges stay put and the Earth turns under them. */
    void frameMoonLeft() {
        double[] m = moon.moonRel(host.simTime());
        double[] c = scaleV(flat(m), 1.3e8);
        camGoal = new double[]{c[0], c[1], 3.4e8, 4, Math.toDegrees(Math.atan2(m[0], m[1])) - 90, 0};
    }
    double height(double t) { return sea(equator(ISLAND_LON, t), t); }

    /** The high tides (local maxima) at the island between two times. */
    List<Double> highs(double from, double to) {
        List<Double> out = new ArrayList<>();
        double st = 600, a = height(from - st), b = height(from);
        for (double t = from; t < to; t += st) {
            double c = height(t + st);
            if (b > a && b >= c) out.add(t);
            a = b; b = c;
        }
        return out;
    }

    /** The first high tide at the island by day. */
    double noonHigh() {
        for (double t : highs(t0, t0 + 30 * 3600)) if (dot(equator(ISLAND_LON, t), moon.earth(t)) < 0) return t;
        return t0;
    }

    void openDay() {
        host.showOnly(null, "Earth"); host.setOrbits(false, false); host.setTime(0);
        // Two days round a new moon, from low tide at the island.
        double t = secondsOf(2026, 10, 10, 18, 0), low = t;
        for (double x = t; x < t + 13 * 3600; x += 600) if (height(x) < height(low)) low = x;
        jumpTo(low);
        t0 = low;
        moon.sampleOrbit();
        frameMoonLeft();
    }
    void runDay(boolean on) {
        if (on && host.simTime() > t0 + SPAN - 60) jumpTo(t0);
        host.setTime(on ? 3 * 3600 : 0);
    }

    void drawDay(LessonStudio.R3 r, boolean told) {
        double now = host.simTime(), k = host.enlargement(), re = R_E * k / KMU;
        double[] ek = scaleV(moon.earth(now), 1 / KMU), mk = moon.moonK();
        moon.drawOrbit(r, ek, mk, MoonLesson.MOON_R * k / KMU);
        if (told) water(r, ek, re, 1, 1, new Color(150, 205, 255), true);
        double[] toM = flat(sub(mk, ek));
        r.labelBelow(ek, re * 1.3, "Earth", new Color(170, 208, 255), 14f);
        r.labelBelow(mk, MoonLesson.MOON_R * k / KMU, "Moon", INK, 14f);
        double[] n = equator(ISLAND_LON, now), p = add(ek, scaleV(v(n[0], n[1], 0), re));
        r.dot(p, 7, ISLAND, -5);
        r.ring(p, 11, ISLAND, 2.2f);
        r.label(p, "island", ISLAND, 14f, 0, -24);
        if (told) {
            r.label(add(ek, scaleV(toM, re * 1.62)), "bulge", WATER.brighter(), 13.5f, 6, 30);
            r.label(add(ek, scaleV(toM, -re * 1.62)), "bulge", WATER.brighter(), 13.5f, -6, 30);
        }
    }

    /** The sea at the island since the start. */
    void dayChart(Graphics2D g, Rectangle b, double until) {
        Plot p = new Plot(b, 0, SPAN / 3600, false, -0.45, 0.65, false);
        double[] tx = {0, 12, 24, 36, 48};
        p.axes(g, "hours", null, tx, labels(tx, "%.0f"), new double[]{-0.2, 0.4}, new String[]{"low", "high"});
        int n = Math.max(2, (int) Math.ceil((until - t0) / 900));
        double[] x = new double[n + 1], y = new double[n + 1];
        for (int i = 0; i <= n; i++) { double t = t0 + (until - t0) * i / n; x[i] = (t - t0) / 3600; y[i] = height(t); }
        p.curve(g, x, y, new Color(120, 190, 255), 2.6f);
        for (double h : highs(t0, until)) p.dot(g, (h - t0) / 3600, height(h), 4, SUN_C);
        p.dot(g, x[n], y[n], 5.5, ISLAND);
    }

    // ------------------------------------------------------------------ step 2: the month

    /** From above, the Sun always to the right. */
    void frameSunRight() {
        double[] c = scaleV(norm(scaleV(moon.earth(host.simTime()), -1)), 0.8e8);
        camGoal = sunGoal(c[0], c[1], c[2], 4.9e8, 4, -90);
    }
    void openMonth(double day) {
        host.showOnly(null, "Earth"); host.setOrbits(false, false); host.setTime(0);
        moon.openMonth(secondsOf(2026, 10, 10, 12, 0), day);
        moon.sampleOrbit();
        frameSunRight();
    }
    void drawMonth(LessonStudio.R3 r, boolean told) {
        double now = host.simTime(), k = host.enlargement(), re = R_E * k / KMU, rm = MoonLesson.MOON_R * k / KMU;
        double[] ek = scaleV(moon.earth(now), 1 / KMU), mk = moon.moonK(), sun = norm(scaleV(moon.earth(now), -1));
        moon.drawOrbit(r, ek, mk, rm);
        if (told) {
            water(r, ek, re, 1, 1, new Color(150, 205, 255), true);
            water(r, ek, re, 1, 0, MOON_T, false);
            water(r, ek, re, 0, 1, SUN_C, false);
        }
        double[] side = norm(v(-sun[1], sun[0], 0));
        for (int i = -1; i <= 1; i += 2) {
            double[] from = add(ek, add(scaleV(sun, 560), scaleV(side, 90 * i)));
            r.arrow(from, add(from, scaleV(sun, 150)), alpha(SUN_C, 220), 3f);
        }
        r.label(add(ek, scaleV(sun, 640)), "to the Sun", SUN_C, 15f, 0, 0);
        r.label(ek, "Earth", new Color(190, 220, 255), 14f, 0, 0);
        r.labelBelow(mk, rm, "Moon", INK, 14f);
    }
    /** Through the month: how far the sea rises and falls each day. */
    void monthChart(Graphics2D g, Rectangle b) {
        double days = (moon.month1 - moon.month0) / DAY;
        Plot p = new Plot(b, 0, days, false, 0, 1.0, false);
        double[] tx = {0, days / 4, days / 2, 3 * days / 4};
        p.axes(g, null, null, tx, new String[]{"new", "half", "full", "half"}, new double[]{0.25, 0.75}, new String[]{"small", "big"});
        int n = 90;
        double[] x = new double[n + 1], y = new double[n + 1];
        for (int i = 0; i <= n; i++) { x[i] = days * i / n; y[i] = range(moon.month0 + x[i] * DAY); }
        p.curve(g, x, y, new Color(120, 190, 255), 2.6f);
        p.dot(g, moon.dayOfMonth(), range(host.simTime()), 5.5, SUN_C);
    }

    // ------------------------------------------------------------------ step 3: locking

    /** A moon's spin and place, in turns of its orbit: the orbit takes {@link #LAP} seconds of real time. */
    static final double LAP = 9, SLOWING = 3, HOLD = 0.9, FAST = 4;
    double spin = FAST, face, place;
    boolean tides, moving;

    void youngMoon(boolean on) { spin = FAST; face = 0.6; place = 0; tides = on; moving = true; }

    /**
     * Spin (turns per orbit), and the marked side's angle, after dt seconds: the tidal bulge is carried
     * ahead by the spin, and Earth's pull on it slows the spin toward one turn per orbit; the long axis
     * is then held toward Earth.
     */
    static double[] tidalStep(double spin, double face, double place, double dt) {
        double off = face - place, w = 2 * Math.PI / LAP;
        spin += dt * (-(spin - 1) / SLOWING - HOLD * Math.sin(2 * off) / (2 * Math.PI));
        return new double[]{spin, face + spin * w * dt};
    }
    void moveMoon(double dt) {
        if (!moving) return;
        dt = Math.min(dt, 0.1);
        for (int i = 0; i < 4; i++) {
            double h = dt / 4;
            if (tides) { double[] q = tidalStep(spin, face, place, h); spin = q[0]; face = q[1]; }
            else face += spin * 2 * Math.PI / LAP * h;
            place += 2 * Math.PI / LAP * h;
        }
    }
    /** Held toward Earth, with hardly any rocking left (in its spin or its direction). */
    boolean locked() { return tides && Math.hypot(spin - 1, 0.6 * Math.sin(face - place)) < 0.12; }

    void lockPicture(Graphics2D g, Rectangle b) {
        double cx = b.getCenterX(), cy = b.getCenterY(), u = Math.min(b.width, b.height) / 2.0, R = 0.70 * u, re = 0.2 * u, rm = 0.15 * u;
        g.setStroke(new BasicStroke(1.6f));
        g.setColor(new Color(200, 210, 230, 110));
        g.draw(new Ellipse2D.Double(cx - R, cy - R, 2 * R, 2 * R));
        g.setPaint(new RadialGradientPaint(new Point2D.Double(cx - re * 0.3, cy - re * 0.3), (float) (re * 1.4), new float[]{0f, 1f},
                new Color[]{new Color(120, 180, 255), new Color(28, 70, 150)}));
        g.fill(new Ellipse2D.Double(cx - re, cy - re, 2 * re, 2 * re));
        g.setFont(LessonStudio.uiFont(Font.BOLD, 14f));
        g.setColor(Color.WHITE);
        g.drawString("Earth", (float) (cx - g.getFontMetrics().stringWidth("Earth") / 2.0), (float) cy + 5);
        double mx = cx + R * Math.cos(place), my = cy - R * Math.sin(place);
        // The bulge points at Earth, carried a little ahead while the moon still spins faster than it orbits.
        double lead = tides ? clamp(0.22 * (spin - 1), -0.5, 0.5) : 0, st = tides ? 0.22 : 0, along = place + lead;
        Graphics2D q = (Graphics2D) g.create();
        q.translate(mx, my);
        q.rotate(-along);
        q.setPaint(new RadialGradientPaint(new Point2D.Double(-rm * 0.2, -rm * 0.2), (float) (rm * 1.5), new float[]{0f, 1f},
                new Color[]{new Color(224, 222, 216), new Color(120, 118, 114)}));
        q.fill(new Ellipse2D.Double(-rm * (1 + st), -rm * (1 - st / 2), 2 * rm * (1 + st), 2 * rm * (1 - st / 2)));
        q.dispose();
        double[] f = {Math.cos(face), -Math.sin(face)};
        g.setColor(PERI_C);
        g.setStroke(new BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(mx + f[0] * rm * 0.45, my + f[1] * rm * 0.45, mx + f[0] * rm * 1.45, my + f[1] * rm * 1.45));
    }

    // ------------------------------------------------------------------ the steps

    static final String TIDE_SIZES = "Earth and Moon are drawn 20 times too big, and the water far too deep. Real sea tides are a metre or so.";

    void guided(List<LessonStudio.Step> s) {
        dayStep = step("How many high tides are there in a day?", """
                The sea rises and falls all day long: these are the {k:tides}. We are looking down on Earth's north pole.
                The green dot is an island, turning with Earth.
                """)
                .predict("How many high tides will the island have in one day?", 1,
                        "**Two.** The Moon's pull stretches the sea into two bulges, one facing the Moon and one on the far side. The island turns through both.",
                        () -> { jumpTo(t0); runDay(true); },
                        "One", "Two", "Four")
                .tryIt("Follow the island for a day. Where is it when the water is highest? When is it lowest?")
                .key("The Moon's gravity stretches the sea into **two bulges**. Earth turns through both, so most places get two high tides a day.")
                .more("""
                        Why a bulge on the **far** side too? Gravity gets weaker with distance. The Moon pulls the near sea
                        more than Earth's centre, and pulls Earth's centre more than the far sea. So Earth is stretched
                        both ways.

                        High tides are about 12 hours and 25 minutes apart, not 12. While Earth turns, the Moon moves along
                        its orbit, and the island has to catch up.

                        Real seas slosh around the land, so real tides come at different times and heights. In Canada's
                        **Bay of Fundy** the sea can rise 16 metres.
                        """)
                .maths("""
                        The stretch depends on the mass M of the body that pulls, and its distance d:

                        $ tide ∝ M / d³

                        For the Moon this gives a rise and fall of about **half a metre** in the open sea.
                        """)
                .unit(KMU)
                .cam("Earth", () -> camGoal)
                .enlarge("Earth", () -> BIG)
                .locked()
                .enter(this::openDay)
                .live(() -> { if (host.timeScale() > 0 && host.simTime() > t0 + SPAN) host.setTime(0); frameMoonLeft(); })
                .controls(c -> {
                    c.play("Play", "Pause", () -> host.timeScale() > 0, this::runDay);
                    c.slider("Hours gone by", 0, SPAN / 3600, () -> clamp((host.simTime() - t0) / 3600, 0, SPAN / 3600),
                            x -> { host.setTime(0); jumpTo(t0 + x * 3600); }, x -> String.format("%.0f hours", x));
                })
                .scene((r, hud, t) -> {
                    boolean told = !dayStep.predict.open();
                    double now = Math.min(host.simTime(), t0 + SPAN);
                    drawDay(r, told);
                    hud.title("At the island", ISLAND);
                    hud.row("hours gone by", String.format("%.0f", (now - t0) / 3600));
                    hud.row("high tides so far", told ? String.valueOf(highs(t0, now).size()) : "?", SUN_C);
                    if (told) hud.inset("The sea at the island", 320, 190, (g, b) -> dayChart(g, b, now));
                    hud.note(told ? TIDE_SIZES : "Earth and Moon are drawn 20 times too big. The distance between them is to scale.");
                });

        springStep = step("When are the tides biggest?", """
                Some days the sea rises much higher than on others. The Sun pulls on the sea too, about **half** as
                strongly as the Moon does.
                """)
                .predict("When is the difference between high and low tide biggest?", 1,
                        "At **both**. The Sun and the Moon then pull along the same line, so their bulges add up.",
                        () -> glideTo(moon.month0 + (moon.month1 - moon.month0) / 2, 5),
                        "Only at full moon", "At new moon and full moon", "At the two half moons")
                .tryIt("Move the Moon round its orbit. Where must it be to make the bulge as **small** as possible?")
                .key("Sun and Moon in line: big {k:spring tides}. Sun and Moon at right angles: small {k:neap tides}.")
                .more("""
                        The white dashed line is the Moon's share of the tide. The yellow one is the Sun's. The blue water is
                        both together.

                        Spring tides have nothing to do with the season. They come about every two weeks, all year. The sea
                        "springs up" higher.

                        The Moon matters more than the Sun because it is so close. The Sun's gravity is far stronger, but it
                        pulls almost equally on both sides of Earth, so it stretches Earth less.
                        """)
                .maths("""
                        $ tide ∝ M / d³

                        The Sun is 27 million times heavier than the Moon, but 389 times farther away.

                        $ 27,000,000 / 389³ = 0.46

                        So the Sun's tide is a little under half of the Moon's.
                        """)
                .unit(KMU)
                .cam("Earth", () -> camGoal)
                .enlarge("Earth", () -> BIG)
                .locked()
                .enter(() -> openMonth(4))
                .live(() -> { moon.turnMonth(); frameSunRight(); })
                .controls(c -> moon.monthControls(c))
                .scene((r, hud, t) -> {
                    boolean told = !springStep.predict.open();
                    double now = host.simTime(), h = range(now);
                    drawMonth(r, told);
                    hud.title(MoonLesson.phaseName(moon.ahead(now)), ACCENT);
                    hud.row("tides today", !told ? "?" : h > 0.68 ? "big (spring tides)" : h < 0.42 ? "small (neap tides)" : "in between", SUN_C);
                    if (told) hud.row("rise in the open sea", String.format("%.0f cm", 100 * h));
                    if (told) hud.inset("How big the tides are", 320, 190, this::monthChart);
                    hud.note(told ? TIDE_SIZES : "Earth and Moon are drawn 20 times too big. The distance between them is to scale.");
                });

        lockStep = step("What slowed the Moon's spin?", """
                Today the Moon turns once per orbit. The young Moon spun much faster. The red mark shows how one side of it
                turned.
                """)
                .predict("What slowed the Moon down?", 1,
                        "**Tides.** Earth stretched the Moon's rock into a bulge. Earth's pull on that bulge worked like a brake.",
                        () -> youngMoon(true),
                        "Rubbing against the air in space", "Earth's gravity stretching its rock", "It cooled down")
                .tryIt("Start over and watch the red mark. What does it do once the braking is finished?")
                .key("Tides brake a spinning moon until one side always faces its planet. This is {k:tidal locking}.")
                .more("""
                        Tides stretch rock as well as water, just less. The spin carries the bulge a little ahead of the line
                        to Earth. Earth pulls it back, and that slows the spin.

                        Once the Moon turned exactly once per orbit, the bulge stayed in line and the braking stopped.
                        Nearly all the big moons in the Solar System are locked like this.

                        The Moon brakes Earth too. Our day gets about 2 thousandths of a second longer each century, and the
                        Moon moves away from us by 3.8 cm a year.
                        """)
                .cam(() -> new double[]{0, 0, 3e11, 30, 0})
                .enter(() -> { host.showOnly(null); host.setOrbits(false, false); host.setTime(0); youngMoon(false); })
                .controls(c -> {
                    c.play("Play", "Pause", () -> moving, on -> moving = on);
                    c.button("Start over", () -> youngMoon(true));
                })
                .scene((r, hud, t) -> {
                    hud.title(locked() ? "Locked!" : "The young Moon", locked() ? GREEN : ACCENT);
                    hud.row("turns per orbit", String.format("%.1f", Math.max(0, spin)), PERI_C);
                    hud.stage("The Moon's orbit from above", 500, 500, this::lockPicture);
                    hud.note("Not to scale, and hugely sped up. The real braking took a very long time.");
                });

        ast101(s, dayStep, springStep, lockStep,
                step("Check: the next high tide", """
                        You are on the island. It is **noon**, and the tide is high.
                        """)
                .reviews("How many high tides are there in a day?")
                .unit(KMU)
                .cam("Earth", () -> camGoal)
                .enlarge("Earth", () -> BIG)
                .locked()
                .enter(() -> { openDay(); jumpTo(noonHigh()); })
                .live(this::frameMoonLeft)
                .quiz("When is the next high tide?", 1,
                      "There are two bulges, on opposite sides of Earth. After about half a turn, a little over 12 hours, the island reaches the other one.",
                      "About 6 in the evening", "Soon after midnight", "At noon tomorrow", "In about two weeks")
                .why("In 6 hours Earth makes a quarter turn. Is the island in a bulge then?",
                     null,
                     "That is a full turn. Does the island pass another bulge on the way?",
                     "Two weeks is the time between spring tides. High tide itself comes every day.")
                .scene((r, hud, t) -> { drawDay(r, true); hud.note(TIDE_SIZES); }),

                step("Check: a half Moon", """
                        Tonight the Moon looks **exactly half lit**. Seen from Earth, it is at a right angle to the Sun.
                        """)
                .reviews("When are the tides biggest?")
                .unit(KMU)
                .cam("Earth", () -> camGoal)
                .enlarge("Earth", () -> BIG)
                .locked()
                .enter(() -> openMonth(7.4))
                .live(this::frameSunRight)
                .quiz("What are the tides like?", 2,
                      "The Sun's bulges fall where the Moon's low water is, so they partly cancel. These small tides are neap tides.",
                      "The biggest of the month", "There are no tides at all", "The smallest of the month", "Only one high tide a day")
                .why("The biggest tides need the Sun and Moon to pull along the same line.",
                     "The Moon's pull is about twice the Sun's, so the two can't cancel completely.",
                     null,
                     "There are still two bulges. Only their size changes.")
                .scene((r, hud, t) -> { drawMonth(r, true); hud.title("Half Moon", ACCENT); hud.note(TIDE_SIZES); }));

        ast101(s, springStep.exam("Low tide walk", """
                        You want to walk far out on the beach and look into the rock pools. You need the day when the sea goes
                        out **the farthest**.
                        """, null, () -> glideTo(moon.month0 + (moon.month1 - moon.month0) / 2, 5))
                .quiz("Which day is best?", 3,
                      "At full moon the Sun and Moon pull in line. Spring tides rise higher, and they also fall lower.",
                      "Two days before the half Moon", "The day of the half Moon", "It is the same every day", "The day of the full Moon")
                .why("The tides are getting smaller then. The Sun's pull is working against the Moon's.",
                     "The Sun and Moon pull at right angles then. Does that make the tides big or small?",
                     "The Sun sometimes helps the Moon and sometimes works against it.",
                     null));
    }

    LessonStudio.LessonDef build() {
        List<LessonStudio.Step> s = new ArrayList<>();

        guided(s);
        return new LessonStudio.LessonDef("Beginner", "Tides",
                "How the Moon and Sun move the sea",
                "Ride an island through two high tides, line up the Sun and Moon for the biggest ones, and see how tides "
              + "stopped the Moon from spinning freely.",
                new Color(110, 180, 255), s, this::moveMoon);
    }
}
