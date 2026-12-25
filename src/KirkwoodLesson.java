import java.awt.*;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Lesson: Gaps in the Asteroid Belt (AST101 Day 28). The real main belt, 877,256 numbered asteroids
 * from the JPL Small-Body Database binned by semi-major axis ({@code assets/asteroids/main_belt_a.csv},
 * written by {@code tools.FetchAsteroids}), with the Kirkwood gaps where an orbit would keep a
 * whole-number rhythm with the real Jupiter; and a test asteroid whose meetings with Jupiter pile up
 * in one place at a resonance and spread all round off it.
 */
final class KirkwoodLesson extends LessonKit {

    KirkwoodLesson(LessonStudio.Host host) { super(host); }

    /** Resonances as {asteroid orbits, Jupiter orbits}: 3:1, 5:2, 7:3, 2:1. */
    static final int[][] RES = {{3, 1}, {5, 2}, {7, 3}, {2, 1}};
    static final String[] PICKS = {"2:1 (3.28 AU)", "3:1 (2.50 AU)", "Off rhythm (3.05 AU)"};
    double[] binA, binN;            // histogram: bin start (AU) and count
    int total;
    double testA = 3.05;
    double lam0, tStart, prevD = Double.NaN;
    final List<double[][]> meets = new ArrayList<>();          // each pass: {the test asteroid, Jupiter} (AU)
    double[] camGoal = {0, 0, 5.8 * AU, 10, 0};

    void load() {
        if (binA != null) return;
        try {
            List<double[]> rows = new ArrayList<>();
            for (String line : Files.readAllLines(Assets.path("asteroids", "main_belt_a.csv"), StandardCharsets.UTF_8)) {
                if (line.startsWith("#") || line.startsWith("a_")) continue;
                String[] f = line.split(",");
                rows.add(new double[]{Double.parseDouble(f[0]), Double.parseDouble(f[1])});
            }
            binA = new double[rows.size()]; binN = new double[rows.size()];
            for (int i = 0; i < rows.size(); i++) { binA[i] = rows.get(i)[0]; binN[i] = rows.get(i)[1]; total += (int) binN[i]; }
        } catch (IOException | RuntimeException ex) {
            binA = new double[0]; binN = new double[0];
            System.err.println("Kirkwood lesson: can't read assets/asteroids/main_belt_a.csv: " + ex);
        }
    }

    double aJ() { return host.planetA(host.planet("Jupiter")) / AU; }
    /** Where an asteroid would go round p times per q orbits of Jupiter (Kepler III). */
    double resA(int[] r) { return aJ() * Math.pow((double) r[1] / r[0], 2.0 / 3); }
    double jupLon(double t) { double[] j = pos(host.stateAt("Jupiter", t)); return Math.atan2(j[1], j[0]); }

    void resetTest() {
        tStart = host.simTime();
        lam0 = jupLon(tStart) + Math.PI;
        prevD = Double.NaN;
        meets.clear();
    }
    /** The test asteroid on a circular orbit of radius testA (AU, scene units), moving at its Kepler speed. */
    double[] testPos(double t) {
        double P = Math.pow(testA, 1.5) * YEAR, l = lam0 + 2 * Math.PI * (t - tStart) / P;
        return v(testA * Math.cos(l), testA * Math.sin(l), 0);
    }

    static double[][] circle(double rad) {
        double[][] p = new double[160][];
        for (int i = 0; i < 160; i++) p[i] = v(rad * Math.cos(2 * Math.PI * i / 160), rad * Math.sin(2 * Math.PI * i / 160), 0);
        return p;
    }

    /** The real belt as a histogram, with the resonances marked (and the test asteroid's orbit, if any). */
    void histInset(Graphics2D g, Rectangle b, double mark) {
        double max = 0;
        for (double n : binN) max = Math.max(max, n);
        Plot p = new Plot(b, 2.0, 3.6, false, 0, max * 1.1, false);
        p.axes(g, "a (AU)", "asteroids", new double[]{2.0, 2.4, 2.8, 3.2, 3.6}, new String[]{"2.0", "2.4", "2.8", "3.2", "3.6"},
                new double[]{0, max}, new String[]{"0", String.format("%,.0f", max)});
        g.setColor(new Color(220, 180, 130, 200));
        for (int i = 0; i < binA.length; i++) {
            if (binA[i] < 2.0 || binA[i] >= 3.6) continue;
            double x0 = p.px(binA[i]), x1 = p.px(binA[i] + 0.01), y = p.py(binN[i]);
            g.fill(new Rectangle2D.Double(x0, y, Math.max(1, x1 - x0 - 0.3), p.plotBottom() - y));
        }
        g.setFont(LessonStudio.uiFont(Font.PLAIN, 10f));
        for (int[] r : RES) {
            double x = p.px(resA(r));
            g.setColor(new Color(120, 200, 255, 200));
            g.draw(new Line2D.Double(x, p.plotTop() + 12, x, p.plotBottom()));
            g.drawString(r[0] + ":" + r[1], (float) (x - 8), (float) (p.plotTop() + 10));
        }
        if (!Double.isNaN(mark)) {
            g.setColor(SUN_C);
            double x = p.px(mark);
            g.setStroke(new BasicStroke(2f));
            g.draw(new Line2D.Double(x, p.plotTop(), x, p.plotBottom()));
        }
    }

    // ---- AST101: the guided steps ----

    LessonStudio.Step beltStep, whyStep;
    boolean marks;
    double[][] rocks;                      // {average distance (AU), angle at t = 0, height factor}
    static final Color GAP = new Color(120, 200, 255);

    /** Asteroids drawn at random from the real belt's average distances. */
    void sampleRocks() {
        load();
        if (rocks != null || total == 0) return;
        java.util.Random rnd = new java.util.Random(28);
        rocks = new double[6000][];
        for (int i = 0; i < rocks.length; i++) {
            double u = rnd.nextDouble() * total;
            int k = 0;
            while (k < binN.length - 1 && u >= binN[k]) u -= binN[k++];
            rocks[i] = new double[]{binA[k] + 0.01 * rnd.nextDouble(), 2 * Math.PI * rnd.nextDouble(), rnd.nextGaussian() * 0.008, 0.55 + 0.55 * rnd.nextDouble()};
        }
    }
    void belt(LessonStudio.R3 r) {
        if (rocks == null) return;
        double yr = host.simTime() / YEAR;
        for (double[] q : rocks) {
            double a = q[1] + 2 * Math.PI * yr / Math.pow(q[0], 1.5);
            r.dot(v(q[0] * Math.cos(a), q[0] * Math.sin(a), q[0] * q[2]), q[3], new Color(226, 196, 150, 210));
        }
    }
    void run(boolean on) { host.setTime(on ? 0.8 * YEAR : 0); }

    void guided(List<LessonStudio.Step> s) {
        beltStep = step("Is the asteroid belt evenly filled?", """
                Between Mars and Jupiter lies the **asteroid belt**: more than a million known chunks of rock, left
                over from when the planets formed. It fills the brown band.
                """)
                .was("Gaps in the asteroid belt")
                .predict("If we plotted the real asteroids, what would we see?", 1,
                        "There are **gaps**! At some distances from the Sun there are hardly any asteroids. Look for the dark rings.",
                        () -> { },
                        "Evenly spread asteroids", "Bands with empty gaps", "One thin ring")
                .tryIt("Turn on the markers to find the gaps. Then match them to the dips in the chart.")
                .key("The asteroid belt has empty gaps, called {k:Kirkwood gaps}. They are at certain exact distances from the Sun.")
                .more("""
                        The chart counts **877,256** real asteroids from NASA's records by their average distance from
                        the Sun.

                        The 3-D view shows 6,000 dots spread the same way, each at its average distance and in one flat
                        layer. Real asteroids also move in and out and up and down, so a photo of the belt would not
                        show the gaps so clearly.

                        The belt isn't crowded! The rocks are usually about a million kilometres apart. Spacecraft fly
                        through it safely.
                        """)
                .unit(AU).symbols(14)
                .cam(() -> new double[]{0, 0, (beltStep.predict.open() ? 5.7 : 3.6) * AU, beltStep.predict.open() ? 16 : 4, 0})
                .enter(() -> { host.showOnly(null, "Mars", "Jupiter"); host.setOrbits(true, false); host.setTime(0.15 * YEAR); sampleRocks(); marks = false; })
                .controls(c -> {
                    c.toggle("Mark the gaps", () -> marks, x -> marks = x);
                    c.play("Play", "Pause", () -> host.timeScale() > 0, on -> host.setTime(on ? 0.15 * YEAR : 0));
                })
                .scene((r, hud, t) -> {
                    boolean told = !beltStep.predict.open();
                    if (told) belt(r);
                    else {
                        for (int i = 0; i < 120; i++) {
                            double a = 2 * Math.PI * i / 120, b = 2 * Math.PI * (i + 1) / 120;
                            r.poly(new double[][]{v(2.1 * Math.cos(a), 2.1 * Math.sin(a), 0), v(3.4 * Math.cos(a), 3.4 * Math.sin(a), 0),
                                    v(3.4 * Math.cos(b), 3.4 * Math.sin(b), 0), v(2.1 * Math.cos(b), 2.1 * Math.sin(b), 0)}, new Color(200, 160, 110, 70), null, 0, 0.3);
                        }
                        r.label(v(0, 2.75, 0), "asteroid belt", new Color(236, 206, 160), 14f, 0, 0);
                    }
                    names(r, 14, "Mars", "Jupiter");
                    if (marks && told) for (int i = 0; i < RES.length; i++) {
                        double q = resA(RES[i]);
                        r.polyline(circle(q), true, GAP, 1.8f, true);
                        if (i != 2) r.label(v(0, q, 0), String.format("gap: %.1f AU", q), GAP, 13f, 0, 0);
                    }
                    if (told) hud.inset("Asteroids at each distance", 340, 210, (g, b) -> plainHist(g, b, marks));
                    hud.note("Planets and asteroids are drawn far too big. Distances are to scale.");
                });

        whyStep = step("What made the gaps?", """
                Meet a test asteroid (yellow). Each time **Jupiter** passes it, Jupiter's gravity gives it a small tug.
                A red dot marks each pass.
                """)
                .was("Why the gaps? A rhythm with Jupiter")
                .predict("In a gap, an asteroid goes around exactly twice for each trip of Jupiter. Where do they pass?", 0,
                        "At the same place every time. The small tugs all add up, and in the end they pull the asteroid out of its orbit.",
                        () -> pickTest(1),
                        "Always at the same place", "At a new place each time", "They never pass")
                .tryIt("Compare an asteroid in a gap with one outside. Where do the red dots land?")
                .key("In a gap, an asteroid keeps in step with Jupiter. The tugs come at the same places and **add up**, until the asteroid is thrown out.")
                .more("""
                        It is like pushing a child on a swing. Push at the same point every time and the swing goes higher
                        and higher. Push at random moments and nothing much happens.

                        This is a {k:resonance}, the same kind of rhythm that Jupiter's moons keep.

                        Asteroids thrown out of the gaps can end up crossing Earth's orbit. Some meteorites came to us this
                        way.
                        """)
                .maths("""
                        Jupiter's year is 11.9 years. Half of that is 5.93 years. Kepler's third law gives the distance:

                        $ a³ = P² = 5.93² = 35.2,  so a = 3.28 AU

                        That is where the outer gap is.
                        """)
                .unit(AU).symbols(18)
                .cam(() -> new double[]{0, 0, 5.8 * AU, 8, 0})
                .enter(() -> { host.showOnly(null, "Jupiter"); host.setOrbits(true, false); load(); pickTest(0); })
                .controls(c -> {
                    c.choices("Put the asteroid", new String[]{"Outside a gap", "In the 3.3 AU gap", "In the 2.5 AU gap"},
                            () -> Math.abs(testA - resA(RES[3])) < 0.005 ? 1 : Math.abs(testA - resA(RES[0])) < 0.005 ? 2 : 0, this::pickTest);
                    c.play("Play", "Pause", () -> host.timeScale() > 0, this::run);
                })
                .scene((r, hud, t) -> {
                    double[] ap = testPos(host.simTime()), jp = scaleV(pos(host.state("Jupiter")), 1 / AU);
                    double d = Math.IEEEremainder(Math.atan2(ap[1], ap[0]) - Math.atan2(jp[1], jp[0]), 2 * Math.PI);
                    if (!Double.isNaN(prevD) && prevD < 0 && d >= 0 && d - prevD < Math.PI) {
                        meets.add(new double[][]{ap, jp});
                        if (meets.size() > 40) meets.remove(0);
                    }
                    prevD = d;
                    r.polyline(circle(testA), true, alpha(SUN_C, 170), 1.8f, true);
                    for (double[][] m : meets) {
                        r.line(m[0], m[1], alpha(PERI_C, 80), 1.4f, false);
                        r.dot(m[0], 7, alpha(PERI_C, 230));
                    }
                    r.dot(ap, 9, SUN_C);
                    r.label(ap, "asteroid", SUN_C, 14f, 0, -22);
                    names(r, 18, "Jupiter");
                    double ratio = Math.pow(aJ() / testA, 1.5);
                    hud.title("The test asteroid", SUN_C);
                    hud.row("distance from the Sun", String.format("%.2f AU", testA));
                    hud.row("trips for each of Jupiter's", String.format(Math.abs(ratio - Math.rint(ratio)) < 0.01 ? "exactly %.0f" : "%.2f", ratio), ACCENT);
                    hud.row("passes so far", String.valueOf(meets.size()), PERI_C);
                    hud.note(Math.abs(ratio - Math.rint(ratio)) < 0.01
                            ? "The test asteroid's path doesn't change here. A real one would slowly be pulled off it."
                            : "The test asteroid's path doesn't change here. A real one's would change only a little.");
                });

        ast101(s, beltStep, whyStep,
                step("Check: in step with Jupiter", """
                        Jupiter takes about **12 years** to go around the Sun. An asteroid in one gap goes around exactly
                        **twice** in that time.
                        """)
                .reviews("What made the gaps?")
                .unit(AU).symbols(18)
                .cam(() -> new double[]{0, 0, 5.8 * AU, 8, 0})
                .enter(() -> { host.showOnly(null, "Jupiter"); host.setOrbits(true, false); load(); pickTest(1); run(true); })
                .quiz("How long is that asteroid's year?", 1,
                      "It makes 2 trips in 12 years, so each trip takes 6 years.",
                      "2 years", "6 years", "12 years", "24 years")
                .why("It makes 2 trips in 12 years. How long is each one?",
                     null,
                     "That is Jupiter's year. The asteroid is faster.",
                     "The asteroid is closer to the Sun than Jupiter, so its year is shorter.")
                .scene((r, hud, t) -> {
                    double[] ap = testPos(host.simTime());
                    r.polyline(circle(testA), true, alpha(SUN_C, 170), 1.8f, true);
                    r.dot(ap, 9, SUN_C);
                    r.label(ap, "asteroid", SUN_C, 14f, 0, -22);
                    names(r, 18, "Jupiter");
                }),

                step("Check: an empty orbit", """
                        At **2.5 AU** from the Sun there are hardly any asteroids. Just inside and just outside that
                        distance there are thousands.
                        """)
                .reviews("What made the gaps?")
                .unit(AU).symbols(14)
                .cam(() -> new double[]{0, 0, 3.6 * AU, 4, 0})
                .enter(() -> { host.showOnly(null, "Mars"); host.setOrbits(true, false); host.setTime(0.15 * YEAR); sampleRocks(); })
                .quiz("Why is that orbit nearly empty?", 2,
                      "An asteroid there makes exactly 3 trips for each of Jupiter's. The tugs come at the same places, add up, and throw it out.",
                      "No asteroids ever formed there", "The Sun's heat destroyed them", "Jupiter's tugs added up and threw them out")
                .why("There are plenty just inside and outside it. Something emptied this one orbit.",
                     "Asteroids closer to the Sun are fine, so heat isn't the reason.",
                     null)
                .scene((r, hud, t) -> {
                    belt(r);
                    r.polyline(circle(resA(RES[0])), true, GAP, 2f, true);
                    r.label(v(0, resA(RES[0]), 0), "2.5 AU", GAP, 14f, 0, 0);
                    names(r, 14, "Mars");
                }));

        ast101(s, whyStep.exam("Safe or not?", """
                        This asteroid is between two gaps. For each trip of Jupiter's it goes around **2.23 times**, which
                        isn't a simple number.
                        """, () -> run(false), () -> { pickTest(0); host.setTime(2 * YEAR); })
                .quiz("Will Jupiter's tugs throw it out of its orbit?", 2,
                      "Jupiter passes it at a different place each time, so the tugs pull in different directions and mostly cancel out.",
                      "Yes, the tugs always add up", "No, Jupiter never passes it", "No, the tugs come at different places", "Yes, it is too close to the Sun")
                .why("They add up only when they come at the same places every time. Do they here?",
                     "Jupiter goes around more slowly, so the asteroid keeps overtaking it.",
                     null,
                     "Its distance alone doesn't matter. Thousands of asteroids orbit closer in than this one."));
    }

    void pickTest(int k) { testA = k == 1 ? resA(RES[3]) : k == 2 ? resA(RES[0]) : 3.05; resetTest(); run(true); }

    /** The real belt as a bar chart by distance, with plain labels. */
    void plainHist(Graphics2D g, Rectangle b, boolean gaps) {
        double max = 0;
        for (double n : binN) max = Math.max(max, n);
        double x0 = b.x + 8, w = b.width - 16, base = b.getMaxY() - 34, h = base - b.y - 22;
        g.setColor(new Color(226, 190, 140));
        for (int i = 0; i < binA.length; i++) {
            if (binA[i] < 2.0 || binA[i] >= 3.5) continue;
            double y = h * binN[i] / max;
            g.fill(new Rectangle2D.Double(x0 + w * (binA[i] - 2) / 1.5, base - y, w * 0.01 / 1.5 + 0.3, y));
        }
        g.setFont(LessonStudio.uiFont(Font.PLAIN, 11.5f));
        g.setColor(DIM);
        FontMetrics fm = g.getFontMetrics();
        for (double a = 2.0; a < 3.45; a += 0.5) {
            String s = String.format("%.1f", a);
            g.drawString(s, (float) clamp(x0 + w * (a - 2) / 1.5 - fm.stringWidth(s) / 2.0, x0, x0 + w - 20), (float) base + 14);
        }
        String s = "average distance from the Sun (AU)";
        g.drawString(s, (float) (b.getCenterX() - fm.stringWidth(s) / 2.0), (float) base + 29);
        if (gaps) for (int[] q : RES) {
            double x = x0 + w * (resA(q) - 2) / 1.5;
            g.setColor(GAP);
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f, new float[]{4f, 3f}, 0f));
            g.draw(new Line2D.Double(x, b.y + 16, x, base));
            g.drawString("gap", (float) x - 10, b.y + 12);
        }
    }

    LessonStudio.LessonDef build() {
        List<LessonStudio.Step> s = new ArrayList<>();

        guided(s);
        return new LessonStudio.LessonDef("Intermediate", "Gaps in the Asteroid Belt",
                "How Jupiter shapes the asteroid belt",
                "See where the real asteroids are, find the empty rings among them, and "
              + "watch how Jupiter's small tugs add up to clear them out.",
                new Color(220, 180, 130), s, _ -> { });
    }
}
