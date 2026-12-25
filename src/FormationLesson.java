import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Lesson: How the Solar System Formed (AST101 Day 18). The real planets' orbits, nearly one flat plane and
 * all run the same way; a turning cloud that falls together, its up-and-down and in-and-out motion lost in
 * collisions while each grain keeps its spin about the axis, so it ends as a disc (or, with no turn, all in the
 * Sun); and the young disc's temperature, 280 K at Earth falling as 1/√r (Hayashi 1981), with ice solid below 150 K.
 */
final class FormationLesson extends LessonKit {

    FormationLesson(LessonStudio.Host host) { super(host); }

    LessonStudio.Step patternStep, cloudStep, frostStep, spinCheck, starCheck;
    static final Color ICE = new Color(150, 214, 255), ROCK = new Color(226, 186, 140);

    // ------------------------------------------------------------------ step 1: the pattern

    static final String[] GIANTS = {"Jupiter", "Saturn", "Uranus", "Neptune"}, ROCKY = {"Mercury", "Venus", "Earth", "Mars"};
    boolean side;

    /** Angle (degrees) between a planet's orbit and Earth's, from their angular momenta. */
    double tilt(String planet) { return Math.toDegrees(Math.acos(clamp(dot(axis(planet), axis("Earth")), -1, 1))); }
    double[] axis(String planet) { double[] s = host.state(planet); return norm(cross(pos(s), vel(s))); }

    /** An arrow on each planet, the way it is going. */
    void ways(LessonStudio.R3 r, double length, String... names) {
        for (String n : names) {
            double[] s = host.state(n), p = scaleV(pos(s), 1 / AU), u = norm(vel(s));
            r.arrow(add(p, scaleV(u, length * 0.25)), add(p, scaleV(u, length)), alpha(planetColor(n), 230), 2.6f);
        }
    }

    // ------------------------------------------------------------------ step 2: the cloud

    /** Model units: the cloud's radius, and GM of what is in the middle, are 1; SECONDS of real time is one time unit. */
    static final double SECONDS = 2.5, TURN2 = 0.5, RUB = 0.5, SUN_R = 0.06, SHOWN = 40;
    double[][] grains = new double[0][];                    // {x, y, z, vx, vy, vz, brightness}; null once in the Sun
    int fallen;
    boolean turning = true, falling;

    static double[][] cloud(int n, boolean turning) {
        Random rnd = new Random(46);
        double w = turning ? Math.sqrt(TURN2) : 0;
        double[][] g = new double[n][];
        for (int i = 0; i < n; ) {
            double x = 2 * rnd.nextDouble() - 1, y = 2 * rnd.nextDouble() - 1, z = 2 * rnd.nextDouble() - 1;
            if (x * x + y * y + z * z > 1) continue;
            g[i++] = new double[]{x, y, z, -w * y, w * x, 0, 0.55 + 0.45 * rnd.nextDouble()};
        }
        return g;
    }

    /**
     * One grain {@code h} time units on: gravity toward the middle, and collisions that rub out its motion up
     * and down and in and out, at a rate that goes with the local orbital one, but leave its turning about the
     * axis alone. False once it is in the Sun.
     */
    static boolean fall(double[] q, double h) {
        double r2 = q[0] * q[0] + q[1] * q[1] + q[2] * q[2], r = Math.sqrt(r2);
        if (r < SUN_R) return false;
        double k = h / (r2 * r);
        q[3] -= k * q[0]; q[4] -= k * q[1]; q[5] -= k * q[2];
        double s = Math.hypot(q[0], q[1]), keep = Math.exp(-RUB * h / (r * Math.sqrt(r)));
        q[5] *= keep;
        if (s > 1e-9) {
            double ux = q[0] / s, uy = q[1] / s, in = q[3] * ux + q[4] * uy, lost = in * (keep - 1);
            q[3] += lost * ux; q[4] += lost * uy;
        }
        q[0] += h * q[3]; q[1] += h * q[4]; q[2] += h * q[5];
        return true;
    }

    void startCloud(boolean turn, boolean go) { turning = turn; grains = cloud(2600, turn); fallen = 0; falling = go; }

    void tick(double dt) {
        testR = Double.isNaN(testGoal) ? testR : ease(testR, testGoal, dt, 0.9);
        if (!falling) return;
        double h = Math.min(dt, 0.05) / SECONDS;
        int sub = Math.max(1, (int) Math.ceil(h / 0.0025));
        for (int i = 0; i < grains.length; i++) {
            double[] q = grains[i];
            for (int k = 0; q != null && k < sub; k++) if (!fall(q, h / sub)) { grains[i] = q = null; fallen++; }
        }
    }

    /** {height compared with width (1 for a ball), times faster it turns than at first} of the grains still out there. */
    static double[] shape(double[][] g) {
        double z2 = 0, s2 = 0, l = 0;
        int n = 0;
        for (double[] q : g) if (q != null) { z2 += q[2] * q[2]; s2 += q[0] * q[0] + q[1] * q[1]; l += q[0] * q[4] - q[1] * q[3]; n++; }
        return n < 20 ? new double[]{Double.NaN, Double.NaN} : new double[]{Math.sqrt(2 * z2 / s2), l / s2 / Math.sqrt(TURN2)};
    }

    /** 1 for the round cloud, 0 once it is flat, in twentieths: the view closes in as it shrinks. */
    double wide() { double h = shape(grains)[0]; return h > 0 ? Math.rint(20 * clamp(h, 0, 1)) / 20 : 1; }

    void drawCloud(LessonStudio.R3 r) {
        for (double[] q : grains) {
            if (q == null) continue;
            double d = Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2]);
            r.dot(v(q[0] * SHOWN, q[1] * SHOWN, q[2] * SHOWN), 1.3, alpha(mix(new Color(255, 206, 130), new Color(150, 170, 220), clamp(d * 1.3, 0, 1)), (int) (225 * q[6])));
        }
    }

    // ------------------------------------------------------------------ step 3: the frost line

    /** The young disc's temperature (K) at r AU around a star {@code times} as bright as the Sun, and where ice turns solid. */
    static double temperature(double r, double times) { return 280 * Math.pow(times, 0.25) / Math.sqrt(r); }
    static final double FREEZES = 150;
    static double frostLine(double times) { return sq(temperature(1, times) / FREEZES); }

    double testR = 0.7, testGoal = Double.NaN;
    double[][] bits;                                        // {distance (AU), angle, size, 1 if ice}

    void makeBits() {
        if (bits != null) return;
        Random rnd = new Random(18);
        List<double[]> b = new ArrayList<>();
        double a0 = Math.sqrt(0.3), a1 = Math.sqrt(6.6);
        for (int i = 0; i < 4200; i++) {
            // As many grains in each ring as a disc whose surface density falls as r^-1.5 has.
            double r = sq(a0 + (a1 - a0) * rnd.nextDouble());
            b.add(new double[]{r, 2 * Math.PI * rnd.nextDouble(), 0.8 + 0.5 * rnd.nextDouble(), 0});
            // Past the frost line there is at least as much ice again.
            if (r > frostLine(1)) b.add(new double[]{sq(Math.sqrt(frostLine(1)) + (a1 - Math.sqrt(frostLine(1))) * rnd.nextDouble()), 2 * Math.PI * rnd.nextDouble(), 0.9 + 0.6 * rnd.nextDouble(), 1});
        }
        bits = b.toArray(new double[0][]);
    }
    void drawBits(LessonStudio.R3 r, boolean ice) {
        double yr = host.simTime() / YEAR;
        for (double[] q : bits) {
            if (q[3] > 0 && !ice) continue;
            double a = q[1] + 2 * Math.PI * yr / Math.pow(q[0], 1.5);
            r.dot(v(q[0] * Math.cos(a), q[0] * Math.sin(a), 0), q[2], q[3] > 0 ? alpha(ICE, 210) : alpha(ROCK, 170));
        }
    }
    static double[][] circle(double rad) {
        double[][] p = new double[160][];
        for (int i = 0; i < 160; i++) p[i] = v(rad * Math.cos(2 * Math.PI * i / 160), rad * Math.sin(2 * Math.PI * i / 160), 0);
        return p;
    }
    static String celsius(double k) { return String.format("%.0f °C", k - 273.15).replace('-', '−'); }

    void frostScene(LessonStudio.R3 r, LessonStudio.Hud hud, boolean told, String testName) {
        drawBits(r, told);
        names(r, 13, "Mercury", "Venus", "Earth", "Mars", "Jupiter");
        if (told) {
            double f = frostLine(1);
            r.polyline(circle(f), true, ICE, 2.2f, true);
            r.label(v(0, f, 0), "frost line", ICE, 14f, 0, -8);
        }
        double q = -2.2;
        double[] p = v(testR * Math.cos(q), testR * Math.sin(q), 0);
        r.polyline(circle(testR), true, alpha(SUN_C, 150), 1.6f, true);
        r.dot(p, 9, SUN_C, -1);
        r.label(p, testName, SUN_C, 14f, 0, 24);
        hud.title("At the " + testName, SUN_C);
        hud.row("distance from the Sun", String.format("%.1f AU", testR));
        hud.row("temperature", celsius(temperature(testR, 1)), PERI_C);
        hud.row("rock and metal", "solid", ROCK);
        hud.row("water", told ? testR > frostLine(1) ? "solid ice" : "gas" : "?", ICE);
        hud.note("The planets are where they are today. The disc was there before them. Sizes are not to scale.");
    }

    // ------------------------------------------------------------------ the steps

    void guided(List<LessonStudio.Step> s) {
        patternStep = step("What pattern do the planets follow?", """
                Eight planets go around the Sun. This is the view from above. The arrows show which way each one is going.
                """)
                .predict("Now look at the orbits from the side. What will you see?", 1,
                        "**One flat disc.** Every orbit is within about 7° of Earth's, and all eight planets go the same way.",
                        () -> side = true,
                        "Orbits tilted every way, like a ball", "Nearly one flat disc", "Two discs that cross")
                .tryIt("Switch between the two views. Does any planet go the opposite way to the others?")
                .key("The planets all go around **the same way**, in nearly **one flat disc**. That is a clue to how they formed.")
                .more("""
                        If the Sun had caught its planets one by one, they would go every way, at every tilt. So they must have
                        formed together.

                        Mercury's orbit is tilted the most, by 7°. Pluto's is tilted by 17°, which is one reason it stands out.

                        There is a second pattern. The four planets close to the Sun are small and rocky, and the four far from it
                        are giants. Step 3 explains that one.
                        """)
                .unit(AU).symbols(11)
                .cam(() -> new double[]{0, 0, 33 * AU, side ? 89 : 8, 0})
                .enter(() -> { side = false; host.showOnly(null, ALL_PLANETS); host.setOrbits(true, false); host.setTime(0.8 * YEAR); })
                .controls(c -> {
                    c.choices("Look from", new String[]{"Above", "The side"}, () -> side ? 1 : 0, k -> side = k == 1);
                    c.play("Play", "Pause", () -> host.timeScale() > 0, on -> host.setTime(on ? 0.8 * YEAR : 0));
                })
                .scene((r, hud, t) -> {
                    boolean told = !patternStep.predict.open();
                    orbits(r, ROCKY);
                    names(r, 11, GIANTS);
                    ways(r, 6, GIANTS);
                    hud.title("Eight planets", ACCENT);
                    hud.row("going the same way", told ? "all 8" : "?");
                    hud.row("most tilted orbit", told ? String.format("Mercury, %.0f°", tilt("Mercury")) : "?");
                    hud.note(SIZES);
                });

        cloudStep = step("Why is the Solar System flat?", """
                The Solar System began as a huge cloud of gas and dust, the {k:solar nebula}. It was turning, very slowly. Then
                gravity began to pull it together.
                """)
                .predict("The turning cloud falls inward. What will it become?", 2,
                        "**A flat, spinning disc.** Bits moving up and down crashed together and stopped. The turning had nothing to cancel it.",
                        () -> startCloud(true, true),
                        "A smaller ball", "Nothing: it flies apart", "A flat, spinning disc")
                .tryIt("Now try a cloud that isn't turning at all. What is left at the end?")
                .key("As the cloud shrank it **spun faster** and **flattened** into a disc. The Sun formed in the middle, and the planets formed in the disc.")
                .more("""
                        Skaters spin faster when they pull their arms in. The cloud did the same as it shrank.

                        The planets still move the way the cloud turned. That is why they all go around the same way, in one flat
                        disc.

                        This was 4.6 billion years ago, but we can check the idea. Telescopes have photographed flat discs like
                        this around many young stars, some with gaps where planets may be growing.
                        """)
                .unit(AU)
                .cam(() -> new double[]{0, 0, (turning ? 24 + 23 * wide() : 47) * AU, 66, 0})
                .notToScale()
                .enter(() -> { host.showOnly(null); host.setOrbits(false, false); host.setTime(0); startCloud(true, false); })
                .controls(c -> {
                    c.choices("The cloud is", new String[]{"Turning slowly", "Not turning"}, () -> turning ? 0 : 1, k -> startCloud(k == 0, true));
                    c.play("Play", "Pause", () -> falling, on -> falling = on);
                    c.button("Start over", () -> startCloud(turning, true));
                })
                .scene((r, hud, t) -> {
                    drawCloud(r);
                    double[] q = shape(grains);
                    boolean none = Double.isNaN(q[0]);
                    hud.title(turning ? "A turning cloud" : "A cloud that isn't turning", ACCENT);
                    hud.row("shape", none ? "all gone into the Sun" : q[0] > 0.8 ? "a ball" : q[0] > 0.15 ? "getting flatter" : "a flat disc");
                    if (turning) hud.row("turning", !(q[1] > 1.1) ? "slowly" : String.format("%.0f times faster", q[1]), GREEN);
                    hud.row("fallen into the Sun", String.format("%d%%", Math.round(100.0 * fallen / Math.max(1, grains.length))), SUN_C);
                    hud.note("A simple model, hugely sped up. The real cloud was thousands of times wider than this.");
                });

        frostStep = step("Why are the rocky planets close to the Sun?", """
                The young disc was hot near the Sun and cold far away. Planets grew from the bits that were **solid**. The yellow
                dot is a test spot in the disc.
                """)
                .predict("Which solid stuff was there far from the Sun, but not close in?", 2,
                        "**Ice.** Past the frost line it was cold enough for water to freeze, so there was much more solid stuff to build with.",
                        () -> testGoal = 5.2,
                        "Iron", "Rock", "Ice")
                .tryIt("Slide the test spot out from the Sun. Where does water turn to ice? Which planet is past that line?")
                .key("Inside the {k:frost line} only rock and metal were solid, so the planets there are **small and rocky**. Past it, ice helped build **giants**.")
                .more("""
                        Rock and metal were only a tiny part of the cloud, so the inner planets stayed small.

                        Farther out, ice at least doubled the solid stuff. Jupiter's core grew so heavy that its gravity pulled in
                        the gas around it. Saturn, Uranus and Neptune are past the line too, outside this picture.

                        Space is nearly empty, and there water freezes straight from gas to ice, at about −120 °C instead of 0 °C.
                        """)
                .maths("""
                        The disc was about 280 K (7 °C) at Earth's distance. It got colder with the square root of the distance:

                        $ T = 280 K / √(distance in AU)

                        Ice needs about 150 K. 280 / 150 = 1.87, and 1.87 × 1.87 = **3.5 AU**. That is between Mars and Jupiter.
                        """)
                .unit(AU).symbols(13)
                .cam(() -> new double[]{0, 0, 6.1 * AU, 30, 0})
                .enter(() -> { host.showOnly(null, "Mercury", "Venus", "Earth", "Mars", "Jupiter"); host.setOrbits(true, false); host.setTime(0.05 * YEAR); makeBits(); testR = 0.7; testGoal = Double.NaN; })
                .controls(c -> {
                    c.slider("Test spot", 0.4, 6, () -> testR, x -> { testR = x; testGoal = Double.NaN; }, x -> String.format("%.1f AU", x));
                    c.play("Play", "Pause", () -> host.timeScale() > 0, on -> host.setTime(on ? 0.05 * YEAR : 0));
                })
                .scene((r, hud, t) -> frostScene(r, hud, !frostStep.predict.open(), "test spot"));

        spinCheck = step("Check: the Sun turns too", """
                The planets all go around the Sun the same way. The Sun itself also turns, about once in **27 days**.
                """)
                .reviews("Why is the Solar System flat?")
                .unit(AU).symbols(13)
                .cam(() -> new double[]{0, 0, 1.9 * AU, 25, 0})
                .enter(() -> { host.showOnly(null, ROCKY); host.setOrbits(true, false); host.setTime(20 * DAY); })
                .quiz("Which way does the Sun turn?", 0,
                      "The Sun and the planets were made from the same turning cloud, so they all kept its direction.",
                      "The same way as the planets go", "The opposite way to the planets", "Any way: it is just chance", "On its side, like a wheel")
                .why(null,
                     "The Sun formed in the middle of the same cloud. Which way was the cloud turning?",
                     "The Sun and planets were made together. What did the cloud's turning do to both?",
                     "Think of the flat disc. The Sun formed in the middle of it, turning with it.")
                .scene((r, hud, t) -> {
                    names(r, 13, ROCKY);
                    ways(r, 0.35, ROCKY);
                    if (spinCheck.quiz.solved) {
                        double[][] arc = new double[60][];
                        for (int i = 0; i < 60; i++) { double a = 1.6 * Math.PI * i / 59; arc[i] = v(0.2 * Math.cos(a), 0.2 * Math.sin(a), 0); }
                        r.polyline(arc, false, SUN_C, 2.8f, false);
                        r.arrow(arc[56], add(arc[59], scaleV(sub(arc[59], arc[57]), 1.5)), SUN_C, 2.8f);
                    }
                    hud.note(SIZES);
                });

        starCheck = step("Check: a brighter star", """
                Another young star has a disc around it. This star shines **16 times brighter** than the Sun.
                """)
                .reviews("Why are the rocky planets close to the Sun?")
                .unit(AU)
                .cam(() -> new double[]{0, 0, 16 * AU, 30, 0})
                .enter(() -> { host.showOnly(null); host.setOrbits(false, false); host.setTime(0); })
                .quiz("Where is its frost line?", 2,
                      "A brighter star warms its disc farther out. This one's frost line is 4 times as far from it as the Sun's.",
                      "Closer in than the Sun's", "As far out as the Sun's", "Farther out than the Sun's", "It has no frost line")
                .why("A brighter star makes its disc warmer. Would ice survive closer to it?",
                     "The brighter star heats the same distance more. Is it still cold enough for ice there?",
                     null,
                     "Far enough from any star it is cold. Where does that start for a bright one?")
                .scene((r, hud, t) -> {
                    double f = frostLine(1), far = frostLine(16);
                    r.polyline(circle(f), true, alpha(ICE, 170), 1.8f, true);
                    r.label(v(0, f, 0), "the Sun's frost line", alpha(ICE, 220), 13.5f, 0, -8);
                    if (starCheck.quiz.solved) {
                        r.polyline(circle(far), true, ICE, 2.4f, false);
                        r.label(v(0, far, 0), "this star's frost line", ICE, 14.5f, 0, -8);
                    }
                    hud.title("A star like the Sun, but brighter", SUN_C);
                    hud.note("The distances are to scale. The star is drawn as the Sun.");
                });

        ast101(s, patternStep, cloudStep, frostStep, spinCheck, starCheck);

        ast101(s, frostStep.exam("A giant in the wrong place", """
                        Astronomers found a giant planet as heavy as **Jupiter**, but closer to its star than Mercury is to the Sun.
                        There was never any ice there.
                        """, () -> { testR = 5.2; testGoal = Double.NaN; }, () -> testGoal = 0.4)
                .quiz("What is the best explanation?", 1,
                      "It needed ice and cold gas to grow, so it formed past the frost line. Later the disc's gravity made it drift inward.",
                      "It grew there from rock and metal", "It formed farther out and moved in", "It is really a small star", "The ice there has melted since")
                .why("Rock and metal were only a tiny part of the disc. Is that enough for a giant?",
                     null,
                     "It is only as heavy as Jupiter. That is about 80 times too light for a star.",
                     "So close to the star, water was a gas from the start. It never froze there."));
    }

    LessonStudio.LessonDef build() {
        List<LessonStudio.Step> s = new ArrayList<>();
        guided(s);
        return new LessonStudio.LessonDef("Beginner", "How the Solar System Formed",
                "From a cloud of dust to eight planets",
                "Find the pattern in the planets' orbits, let a turning cloud fall into a disc, and see why the giants are so far "
              + "from the Sun.",
                new Color(236, 180, 120), s, this::tick);
    }
}
