import java.awt.*;
import java.awt.geom.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Lesson: Comets and Shooting Stars (AST101 Days 28–29). Halley's Comet on its real 1986 visit, with
 * the simulation's tails; and the orbits of Swift–Tuttle and Tempel–Tuttle, whose dust the Earth
 * meets on the real dates of the Perseids and the Leonids.
 */
final class CometsLesson extends LessonKit {

    CometsLesson(LessonStudio.Host host) { super(host); }

    static final String HALLEY = "1P/Halley";
    static final Color ICE = new Color(190, 235, 255), DUST = new Color(255, 214, 150);
    static final String COMET_SIZE = "The comet's centre is drawn far too big. The orbits and distances are to scale.";

    LessonStudio.Step tailStep, wayStep, showerStep, awayCheck;
    double[] camGoal = {0, 0, 3 * AU, 15, 0};
    double from, span;                                               // the dates on the slider

    // ------------------------------------------------------------------ the comet

    /** A catalogued comet's place (m, heliocentric world) at sim time t, integrated like the planets. */
    static double[] at(String name, double t) {
        double[] s = new double[6 * NBodyEphemeris.N_BODIES];
        NBodyEphemeris.shared().heliocentric(Astro.ttSeconds(t), s);
        int o = 6 * NBodyEphemeris.indexOf(name);
        double[] w = SolarSystemSimulation.eclToWorld(s[o], s[o + 1], s[o + 2]);
        return scaleV(w, AU);
    }
    double[] now(String name) { return host.bodyOrbit(name, host.bodyEccAnomaly(name)); }
    /** The way it is moving (a unit vector). */
    double[] heading(String name) {
        double E = host.bodyEccAnomaly(name);
        return norm(sub(host.bodyOrbit(name, E + 1e-4), host.bodyOrbit(name, E - 1e-4)));
    }

    /** The Sun and the comet both in view, closer in as they draw together. */
    void frame() {
        double[] c = now(HALLEY);
        double d = len(c);
        camGoal = new double[]{c[0] / 2, c[1] / 2, Math.max(0.7 * AU, 0.64 * d), 15, 0, c[2] / 2};
    }
    void visit(double start, double length, double day) {
        from = start; span = length;
        host.showOnly(HALLEY, "Earth"); host.setOrbits(true, false); host.cometTails(false); host.setTime(0);
        jumpTo(day);
        frame();
    }
    /** Halley's closest point of this visit: 1986 February 9. */
    static final double PERI = secondsOf(1986, 2, 9, 12, 0);

    void path(LessonStudio.R3 r, String name, double reach) {
        double a = host.bodyA(name) / AU, e = host.bodyEcc(name);
        double half = Math.acos(clamp((1 - reach / a) / e, -1, 1));             // as far out as {@code reach} AU
        double[][] p = new double[200][];
        for (int i = 0; i < 200; i++) p[i] = scaleV(host.bodyOrbit(name, half * (2 * i / 199.0 - 1)), 1 / AU);
        r.polyline(p, false, alpha(ICE, 150), 1.8f, false);
    }
    void halley(LessonStudio.R3 r) { halley(r, true); }
    void halley(LessonStudio.R3 r, boolean tail) {
        names(r, 12, "Earth");
        path(r, HALLEY, 8);
        if (tail) tails(r);
        double[] c = scaleV(now(HALLEY), 1 / AU);
        r.ring(c, 11, alpha(ICE, 220), 1.8f);
        r.label(c, "Halley's Comet", ICE, 14f, 0, 28);
        r.label(v(0, 0, 0), "Sun", SUN_C, 14f, 0, 26);
    }
    // ---- the tails

    static final double GM = 1.32712440018e20;                       // the Sun's (m³/s²)
    static final double OLDEST = 40 * DAY, ACTIVE = 3.2;             // the oldest dust drawn, and where the ice starts to turn to gas (AU)
    /** Dust grains: {age when seen (0-1), how hard sunlight pushes it as a share of the Sun's pull, its puff's direction}. */
    static final double[][] GRAINS = new double[1500][];
    static {
        java.util.Random rnd = new java.util.Random(1986);
        for (int i = 0; i < GRAINS.length; i++)
            GRAINS[i] = new double[]{Math.pow(rnd.nextDouble(), 1.4), 0.3 + 0.7 * rnd.nextDouble(), rnd.nextGaussian(), rnd.nextGaussian(), rnd.nextGaussian(), rnd.nextDouble()};
    }

    /** How strongly the comet gives off gas and dust at r AU: none far out, 1 at 0.6 AU. */
    static double activity(double r) { return r >= ACTIVE ? 0 : clamp(sq((ACTIVE - r) / (ACTIVE - 0.6)), 0, 1.2); }

    /** Where a grain is now (m) that left the point p at velocity w (m/s) {@code age} seconds ago: the Sun's pull on it is weaker by the push of its light. */
    static double[] drift(double[] p, double[] w, double push, double age) {
        double x = p[0], y = p[1], z = p[2], vx = w[0], vy = w[1], vz = w[2], mu = GM * (1 - push);
        int n = Math.max(2, (int) Math.ceil(age / (2 * DAY)));
        double h = age / n;
        for (int i = 0; i < n; i++) {
            x += vx * h / 2; y += vy * h / 2; z += vz * h / 2;
            double r2 = x * x + y * y + z * z, k = -mu / (r2 * Math.sqrt(r2)) * h;
            vx += k * x; vy += k * y; vz += k * z;
            x += vx * h / 2; y += vy * h / 2; z += vz * h / 2;
        }
        return v(x, y, z);
    }

    /**
     * Halley's two tails. Dust: grains let go along the last weeks of its orbit, each then on its own
     * path under the Sun's pull and the push of sunlight. Gas: carried straight off by the solar wind
     * (400 km/s), so it lags the line from the Sun only by the comet's own motion.
     */
    void tails(LessonStudio.R3 r) {
        double a = host.bodyA(HALLEY), e = host.bodyEcc(HALLEY), E0 = host.bodyEccAnomaly(HALLEY), n = Math.sqrt(GM / (a * a * a));
        double[] c = now(HALLEY);
        double act = activity(len(c) / AU);
        if (act <= 0) return;
        double[][] px = new double[36][], vx = new double[36][];        // the comet's place and velocity each step back in time
        double M0 = E0 - e * Math.sin(E0);
        for (int i = 0; i < px.length; i++) {
            double M = Math.IEEEremainder(M0 - n * OLDEST * i / (px.length - 1.0), 2 * Math.PI), E = Math.signum(M) * LessonStudio.keplerE(Math.abs(M), e);
            px[i] = host.bodyOrbit(HALLEY, E);
            double d = 1e-5;
            vx[i] = scaleV(sub(host.bodyOrbit(HALLEY, E + d), host.bodyOrbit(HALLEY, E - d)), n / (1 - e * Math.cos(E)) / (2 * d));
        }
        for (double[] g : GRAINS) {
            double f = g[0] * (px.length - 1.001);
            int i = (int) f;
            double[] p = lerp(px[i], px[i + 1], f - i), w = lerp(vx[i], vx[i + 1], f - i);
            double out = activity(len(p) / AU);
            if (Math.sqrt(out) <= g[5] * 0.9) continue;                            // fewer grains left it while it was colder
            double[] q = drift(p, add(w, v(320 * g[2], 320 * g[3], 320 * g[4])), g[1], g[0] * OLDEST);
            double fade = Math.pow(1 - g[0], 1.2);
            r.dot(scaleV(q, 1 / AU), 1.3 + 1.6 * fade, alpha(DUST, (int) (25 + 120 * fade)), 0.02);
        }
        double[] wind = norm(sub(scaleV(norm(c), 4e5), vx[0]));
        double L = 0.55 * Math.sqrt(Math.min(1, act));
        double[] c1 = scaleV(c, 1 / AU), side = norm(cross(wind, v(0.1, 0.2, 1)));
        for (int k = 0; k < 5; k++) for (int i = 0; i < 40; i++) {       // five soft rays, fading outward
            double f0 = i / 40.0, f1 = (i + 1) / 40.0, off = (k - 2) * 0.035 * L;
            r.seg(add(c1, add(scaleV(wind, L * f0), scaleV(side, off * f0))), add(c1, add(scaleV(wind, L * f1), scaleV(side, off * f1))),
                    alpha(GAS, (int) (115 * sq(1 - f0) * Math.min(1, act + 0.2))), (float) (2 + 5 * f0));
        }
        r.glow(c1, 0.05 * Math.sqrt(act), new Color(205, 255, 225, 190), 0);
    }
    static final Color GAS = new Color(120, 180, 255);

    static String heat(double rAU) {
        double k = 1 / (rAU * rAU);
        return String.format(k >= 0.995 ? "%.1f times Earth's" : "%.2f of Earth's", k);
    }

    // ------------------------------------------------------------------ meteor showers

    static final String[] PARENT = {"109P/Swift-Tuttle", "55P/Tempel-Tuttle"}, SHOWER = {"Perseids", "Leonids"}, COMET = {"Swift–Tuttle", "Tempel–Tuttle"};
    int shower;
    double[][] dust;                                                 // {eccentric anomaly, three offsets (AU)}
    double crossT;                                                   // when Earth is closest to the trail

    /** The shortest distance (AU) from Earth at time t to a comet's orbit as it is now. */
    double toTrail(double t) {
        double[] e = pos(host.stateAt("Earth", t));
        String n = PARENT[shower];
        double best = 1e99;
        int at = 0, N = 900;
        for (int i = 0; i < N; i++) { double d = len(sub(host.bodyOrbit(n, near(i, N)), e)); if (d < best) { best = d; at = i; } }
        double lo = near(at - 1, N), hi = near(at + 1, N);
        for (int k = 0; k < 40; k++) {
            double a = lo + (hi - lo) / 3, b = hi - (hi - lo) / 3;
            if (len(sub(host.bodyOrbit(n, a), e)) < len(sub(host.bodyOrbit(n, b), e))) hi = b; else lo = a;
        }
        return len(sub(host.bodyOrbit(n, (lo + hi) / 2), e)) / AU;
    }
    /** The part of the orbit near the Sun (eccentric anomaly within ±0.9), in N samples. */
    static double near(int i, int N) { return 0.9 * (2.0 * i / (N - 1) - 1); }

    private final double[] crossed = {Double.NaN, Double.NaN};       // crossT for each shower, once found

    void pickShower(int k) {
        shower = k;
        host.showOnly(PARENT[k], "Earth"); host.setOrbits(true, false); host.setTime(0);
        from = secondsOf(2026, 1, 1, 0, 0); span = 365 * DAY;
        java.util.Random rnd = new java.util.Random(12 + k);
        dust = new double[2600][];
        for (int i = 0; i < dust.length; i++)
            dust[i] = new double[]{0.62 * (2 * rnd.nextDouble() - 1), 0.022 * rnd.nextGaussian(), 0.022 * rnd.nextGaussian(), 0.022 * rnd.nextGaussian(), 0.7 + 0.8 * rnd.nextDouble()};
        jumpTo(from + 60 * DAY);
        if (!Double.isNaN(crossed[k])) { crossT = crossed[k]; return; }
        crossT = from;
        double best = 1e99;
        for (int d = 0; d <= 365; d++) { double q = toTrail(from + d * DAY); if (q < best) { best = q; crossT = from + d * DAY; } }
        for (double st = DAY / 2; st > 1800; st /= 2)
            for (double t : new double[]{crossT - st, crossT + st}) { double q = toTrail(t); if (q < best) { best = q; crossT = t; } }
        crossed[k] = crossT;
    }
    boolean raining() { return Math.abs(host.simTime() - crossT) < 4 * DAY; }

    /** The night sky during the crossing: meteors streaking away from one point. */
    void meteors(Graphics2D g, Rectangle b, double t) {
        g.setColor(new Color(6, 9, 22));
        g.fill(b);
        java.util.Random rnd = new java.util.Random(5);
        for (int i = 0; i < 90; i++) {
            double q = 0.5 + rnd.nextDouble() * 0.9;
            g.setColor(new Color(255, 255, 255, 70 + rnd.nextInt(130)));
            g.fill(new Ellipse2D.Double(b.x + rnd.nextDouble() * b.width - q, b.y + rnd.nextDouble() * b.height - q, 2 * q, 2 * q));
        }
        if (!raining()) return;
        double cx = b.getCenterX(), cy = b.y + b.height * 0.42;
        for (int k = 0; k < 6; k++) {
            double u = t / 1.1 + k * 0.37;
            java.util.Random m = new java.util.Random(31 * (long) Math.floor(u) + 977 * k);
            m.nextDouble();
            double f = u - Math.floor(u), a = 2 * Math.PI * m.nextDouble(), r0 = b.height * (0.12 + 0.35 * m.nextDouble()), L = b.height * 0.42;
            if (f > 0.6) continue;
            double head = r0 + L * f / 0.6, tail = Math.max(r0, head - L * 0.45);
            int al = (int) (235 * Math.sin(Math.PI * f / 0.6));
            Point2D p0 = new Point2D.Double(cx + tail * Math.cos(a), cy + tail * Math.sin(a)), p1 = new Point2D.Double(cx + head * Math.cos(a), cy + head * Math.sin(a));
            if (p0.distance(p1) < 1) continue;
            g.setPaint(new GradientPaint(p0, new Color(255, 236, 200, 0), p1, new Color(255, 246, 226, al)));
            g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Line2D.Double(p0, p1));
        }
    }

    void trail(LessonStudio.R3 r, boolean told) {
        String n = PARENT[shower];
        path(r, n, 4);
        if (told) for (double[] d : dust)
            r.dot(add(scaleV(host.bodyOrbit(n, d[0]), 1 / AU), v(d[1], d[2], d[3])), d[4], alpha(DUST, 170));
        double[] far = scaleV(host.bodyOrbit(n, 0.42), 1 / AU);
        r.label(far, told ? "the comet's dust" : "the comet's orbit", told ? DUST : ICE, 13.5f, 0, -20);
        names(r, 14, "Earth");
        r.label(v(0, 0, 0), "Sun", SUN_C, 14f, 0, 26);
        if (told && raining()) r.ring(scaleV(pos(host.state("Earth")), 1 / AU), 24, SUN_C, 3f);
    }

    // ------------------------------------------------------------------ the steps

    void guided(List<LessonStudio.Step> s) {
        tailStep = step("When does a comet grow a tail?", """
                A {k:comet} is a lump of ice and dust a few kilometres wide. This is **Halley's Comet** on its last visit, in
                1986. The long line is its orbit.
                """)
                .predict("When does Halley's Comet have a tail?", 1,
                        "**Only near the Sun.** Sunlight warms the ice, which turns to gas and carries dust off with it. Far away the comet is a dark, frozen lump.",
                        () -> host.setTime(18 * DAY),
                        "All the time", "Only when it is near the Sun", "Only when it is far from the Sun")
                .tryIt("Slide through the visit. When is the tail longest? Compare the sunlight there with Earth's.")
                .key("A comet is a dirty lump of ice. **Near the Sun** the ice turns to gas, and the comet grows a tail.")
                .more("""
                        The solid lump in the middle is the **nucleus**. Halley's is only about 15 km long. The glowing cloud of
                        gas and dust around it is the {k:coma}, which can be wider than a planet. The tail can stretch for
                        millions of kilometres.

                        Each visit costs the comet some ice. After many trips it has none left, and it stops making a tail.

                        Halley's Comet comes back in **2061**.
                        """)
                .unit(AU).symbols(12)
                .cam(() -> camGoal)
                .locked()
                .watch(() -> scaleV(now(HALLEY), 1 / AU))
                .enter(() -> visit(PERI - 365 * DAY, 730 * DAY, PERI - 365 * DAY))
                .live(() -> { loop(from, span); frame(); })
                .controls(c -> dates(c, "Date", () -> from, span == 0 ? 730 * DAY : span, 18 * DAY, LessonKit::month, "Play the visit"))
                .scene((r, hud, t) -> {
                    double d = len(now(HALLEY)) / AU;
                    halley(r);
                    hud.title("Halley's Comet", ICE);
                    hud.row("date", month(host.simTime()));
                    hud.row("distance from the Sun", au(d));
                    hud.row("sunlight there", tailStep.predict.open() ? "?" : heat(d), SUN_C);
                    hud.note(COMET_SIZE);
                });

        wayStep = step("Which way does the tail point?", """
                Halley's Comet is racing toward the Sun. Soon it will swing around and fly back out into the dark.
                """)
                .predict("On the way out, where will its tail be?", 2,
                        "**In front!** The tail always points away from the Sun, so a comet flies out tail first.",
                        () -> glideTo(PERI + 55 * DAY, 11),
                        "Behind it, like smoke from a train", "Pointing at the Sun", "In front of it, away from the Sun")
                .tryIt("Compare the two arrows before and after the closest point. Which one does the tail follow?")
                .key("Sunlight and the {k:solar wind} push on the gas and dust. So a comet's tail always points **away from the Sun**.")
                .more("""
                        There is no air in space to blow the tail back, so the comet's own motion doesn't matter much.

                        Look closely and you will find **two tails**. The blue one is gas, carried off by the solar wind. It is
                        straight and points directly away from the Sun. The yellow-white one is dust, pushed by sunlight. Dust
                        is slower, so it falls behind and its tail curves.
                        """)
                .unit(AU).symbols(12)
                .cam(() -> camGoal)
                .locked()
                .watch(() -> scaleV(now(HALLEY), 1 / AU))
                .enter(() -> visit(PERI - 100 * DAY, 220 * DAY, PERI - 50 * DAY))
                .live(() -> { loop(from, span); frame(); })
                .controls(c -> dates(c, "Date", () -> from, 220 * DAY, 11 * DAY, LessonKit::day, "Play"))
                .scene((r, hud, t) -> {
                    boolean told = !wayStep.predict.open(), out = host.simTime() > PERI;
                    halley(r);
                    double[] c = scaleV(now(HALLEY), 1 / AU);
                    double[] tip = add(c, scaleV(heading(HALLEY), 0.3));
                    r.arrow(add(c, scaleV(heading(HALLEY), 0.03)), tip, GREEN, 3.4f);
                    r.label(tip, "flying this way", GREEN, 13.5f, 0, 18);
                    if (told) {
                        // Beside the tail, on the side away from where it is going.
                        double[] u = norm(c), h = heading(HALLEY), beside = scaleV(norm(sub(h, scaleV(u, dot(h, u)))), -0.13);
                        double[] away = add(add(c, beside), scaleV(u, 0.42));
                        r.arrow(add(add(c, beside), scaleV(u, 0.06)), away, SUN_C, 3.4f);
                        r.line(v(0, 0, 0), c, alpha(SUN_C, 80), 1.4f, false);
                        r.label(away, "away from the Sun", SUN_C, 13.5f, 0, 18);
                    }
                    hud.title("Halley's Comet", ICE);
                    hud.row("date", day(host.simTime()));
                    hud.row("it is", out ? "flying away from the Sun" : "falling toward the Sun", GREEN);
                    hud.note(COMET_SIZE);
                });

        showerStep = step("Where do shooting stars come from?", """
                Every August, dozens of shooting stars an hour streak across the sky: the **Perseids**. They are linked to
                comet Swift–Tuttle, which was last here in 1992.
                """)
                .predict("Why do they come at the same time every year?", 0,
                        "The comet left dust all along its orbit. **Earth crosses that dust trail every August**, and the bits burn up in our air.",
                        () -> glideTo(crossT, 7),
                        "Earth crosses the comet's old dust trail", "The comet comes back every August", "August nights are the darkest")
                .tryIt("Move Earth around its orbit and find the shower. Then try the **Leonids**. What month are they in?")
                .key("Comets leave dust along their orbits. When Earth crosses a dust trail, we see a {k:meteor shower}, on the same dates each year.")
                .more("""
                        A shooting star isn't a star. It is a bit of dust, often no bigger than a grain of sand, that hits our
                        air at tens of kilometres per second and burns up about 100 km above us. Its proper name is a **meteor**.

                        The Perseids hit us at 59 km/s. All of them seem to come from one spot in the sky, because they are all
                        flying the same way, like snow into a car's headlights.

                        You need no telescope. Lie back somewhere dark after midnight and look up.
                        """)
                .unit(AU).symbols(14)
                .cam(() -> new double[]{0, 0, 1.45 * AU, 42, shower == 0 ? 200 : 20})
                .enter(() -> pickShower(0))
                .live(() -> loop(from, span))
                .controls(c -> {
                    c.choices("Meteor shower", SHOWER, () -> shower, this::pickShower);
                    dates(c, "Date in 2026", () -> from, 365 * DAY, 25 * DAY, x -> dateText(x, "MMMM d"), "Play the year");
                })
                .scene((r, hud, t) -> {
                    boolean told = !showerStep.predict.open(), rain = told && raining();
                    trail(r, told);
                    hud.title(rain ? "Meteor shower!" : SHOWER[shower], rain ? SUN_C : ACCENT);
                    hud.row("date", dateText(host.simTime(), "MMMM d"));
                    hud.row("left by comet", COMET[shower], ICE);
                    if (told) {
                        hud.row("Earth to the trail", rain ? "crossing it now" : String.format("%.2f AU", toTrail(host.simTime())), DUST);
                        hud.inset("The night sky", 300, 200, (g, b) -> meteors(g, b, t));
                    }
                    hud.note("Earth and the dust are drawn far too big, and the trail far too thick. The orbits are to scale.");
                });

        ast101(s, tailStep, wayStep, showerStep,
                awayCheck = step("Check: leaving the Sun", """
                        A comet has passed the Sun and is now flying **away** from it, back into the dark.
                        """)
                .reviews("Which way does the tail point?")
                .unit(AU).symbols(12)
                .cam(() -> camGoal)
                .enter(() -> visit(PERI - 100 * DAY, 220 * DAY, PERI + 55 * DAY))
                .live(this::frame)
                .quiz("Where is its tail?", 1,
                      "Sunlight and the solar wind push the tail away from the Sun. On the way out that is ahead of the comet.",
                      "Behind it, along the path it came", "In front of it", "It has no tail near the Sun", "Pointing at the Sun")
                .why("Smoke trails behind because of the air. Is there any air in space?",
                     null,
                     "Near the Sun is just where a comet's ice turns to gas.",
                     "Sunlight and the solar wind push outward. Which way does that send the gas and dust?")
                .scene((r, hud, t) -> {
                    halley(r, awayCheck.quiz.solved);                  // where the tail is, is the question
                    double[] c = scaleV(now(HALLEY), 1 / AU), tip = add(c, scaleV(heading(HALLEY), 0.26));
                    r.arrow(add(c, scaleV(heading(HALLEY), 0.05)), tip, GREEN, 3.4f);
                    r.label(tip, "flying this way", GREEN, 13.5f, 0, 18);
                    hud.note(COMET_SIZE);
                }),

                step("Check: thirty-three years", """
                        Comet Tempel–Tuttle visits the Sun only once every **33 years**. Yet its meteor shower, the Leonids,
                        comes **every November**.
                        """)
                .reviews("Where do shooting stars come from?")
                .unit(AU).symbols(14)
                .cam(() -> new double[]{0, 0, 1.45 * AU, 42, 20})
                .enter(() -> { pickShower(1); jumpTo(crossT - 25 * DAY); })
                .quiz("How is that possible?", 2,
                      "The dust stays spread along the orbit after the comet has gone. Earth crosses it at the same point, on the same date, every year.",
                      "The comet is always close to Earth in November", "The meteors are stars falling from Leo", "Its dust stays spread along its orbit", "Another comet comes each year")
                .why("It goes around only once in 33 years. Most of that time it is far away.",
                     "Shooting stars aren't stars. They are tiny bits of something else.",
                     null,
                     "One comet is enough. Think about what it leaves behind.")
                .scene((r, hud, t) -> {
                    trail(r, false);
                    hud.note("Earth is drawn far too big. The orbits are to scale.");
                }));

        ast101(s, tailStep.exam("A comet at Jupiter's distance", """
                        A comet is falling toward the Sun. Right now it is as far out as **Jupiter**, about five times farther from
                        the Sun than Earth is.
                        """, () -> { jumpTo(from); host.setTime(0); }, () -> host.setTime(18 * DAY))
                .quiz("What does it look like?", 0,
                      "So far from the Sun it is too cold for the ice to turn to gas. The tail grows as the comet gets closer.",
                      "A small, dark, frozen lump", "A glowing head with a long tail", "A long tail with no head", "A burning ball of fire")
                .why(null,
                     "The tail is made of ice that the Sun has warmed. How warm is it out there?",
                     "The tail comes from the comet's ice. What has to happen to the ice first?",
                     "Nothing burns in a comet. It shines by sunlight, and sunlight is weak out there."));
    }

    LessonStudio.LessonDef build() {
        List<LessonStudio.Step> s = new ArrayList<>();

        guided(s);
        return new LessonStudio.LessonDef("Beginner", "Comets and Shooting Stars",
                "Icy visitors and the dust they leave",
                "Ride along with Halley's Comet as it grows a tail, find out why it flies away tail first, and catch the "
              + "Perseid meteors as Earth crosses another comet's dust.",
                new Color(170, 226, 255), s, _ -> { });
    }
}
