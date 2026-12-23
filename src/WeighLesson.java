import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Lesson: Weighing the Solar System (AST221 Day 7). Kepler's third law on the real planets with
 * their measured periods, Newton's form of it, and masses weighed from real orbits: the Sun from
 * Earth's, Jupiter from its four large moons, and Pluto + Charon from Charon's orbit about their
 * shared barycentre.
 */
final class WeighLesson extends LessonKit {

    WeighLesson(LessonStudio.Host host) { super(host); }

    static final String[] PLANETS = {"Mercury", "Venus", "Earth", "Mars", "Jupiter", "Saturn", "Uranus", "Neptune"};
    /** Measured sidereal orbital periods (years; NASA planetary fact sheets). */
    static final double[] P_YR = {0.2408467, 0.61519726, 1.0000174, 1.8808476, 11.862615, 29.447498, 84.016846, 164.79132};
    static final String[] GALILEAN = {"Io", "Europa", "Ganymede", "Callisto"};
    /** Sidereal periods of the Galilean moons and Charon (days; JPL). */
    static final double[] P_GAL = {1.769138, 3.551181, 7.154553, 16.689017};
    static final double P_CHARON = 6.387230;
    static final Color[] MOON_C = {new Color(255, 214, 120), new Color(200, 225, 255), new Color(180, 255, 190), new Color(255, 160, 200)};

    /** Each Galilean moon's path relative to Jupiter over one orbit (m), traced from the ephemeris. */
    double[][][] galPath = new double[4][][];
    /** Charon's and Pluto's paths about their barycentre (m), and the orbit pole. */
    double[][] charonPath, plutoPath;
    double[] camGoal = {0, 0, 1, 30, 0};
    double massRatio = 2, t0, phase0;

    /** Semi-major axis of a traced closed orbit: half the sum of its nearest and farthest points. */
    static double semiMajor(double[][] path) {
        double lo = Double.MAX_VALUE, hi = 0;
        for (double[] p : path) { double r = len(p); lo = Math.min(lo, r); hi = Math.max(hi, r); }
        return (lo + hi) / 2;
    }

    void traceGalilean() {
        double t = host.simTime();
        for (int k = 0; k < 4; k++) {
            int n = 90;
            galPath[k] = new double[n][];
            for (int i = 0; i < n; i++) {
                double ti = t + P_GAL[k] * DAY * i / n;
                galPath[k][i] = sub(pos(host.stateAt(GALILEAN[k], ti)), pos(host.stateAt("Jupiter", ti)));
            }
        }
    }

    void traceCharon() {
        double t = host.simTime();
        int n = 90;
        charonPath = new double[n][];
        plutoPath = new double[n][];
        for (int i = 0; i < n; i++) {
            double ti = t + P_CHARON * DAY * i / n;
            double[] b = pos(host.systemBaryAt("Pluto", ti));
            charonPath[i] = sub(pos(host.stateAt("Charon", ti)), b);
            plutoPath[i] = sub(pos(host.stateAt("Pluto", ti)), b);
        }
        // Look straight down the orbit's pole.
        double[] nrm = norm(cross(charonPath[0], charonPath[n / 4]));
        if (nrm[2] < 0) nrm = scaleV(nrm, -1);
        double sp = Math.sqrt(Math.max(1e-9, 1 - nrm[2] * nrm[2]));
        camGoal = new double[]{0, 0, 2.6e7, Math.toDegrees(Math.acos(nrm[2])), Math.toDegrees(Math.atan2(nrm[0] / sp, nrm[1] / sp))};
    }

    /** {M_total, a, r_Pluto, r_Charon} (kg, m) from the traced orbits. */
    double[] plutoCharon() {
        double rC = semiMajor(charonPath), rP = semiMajor(plutoPath), a = rC + rP;
        double P = P_CHARON * DAY;
        return new double[]{4 * Math.PI * Math.PI * a * a * a / (G * P * P), a, rP, rC};
    }

    // ---- AST101: the guided steps ----

    LessonStudio.Step raceStep, pullStep, jupStep, balStep, heavyStep;
    int racer = 4, moon = 0;
    double raceT0;                        // when the race started (sim s)
    boolean letGo; double letT; double[] letP, letV;
    static final double GM_E = 3.986004e14;
    static final Color GHOST = new Color(200, 170, 255);

    void startRace(int k) { racer = k; raceT0 = host.simTime(); host.setTime(P_YR[k] * YEAR / 14); }
    static String years(double y) { return y < 1.9 ? String.format("%.0f days", y * 365.25) : String.format(y < 20 ? "%.1f years" : "%.0f years", y); }
    double auOf(int k) { return host.planetA(host.planet(PLANETS[k])) / AU; }

    /** The part of planet k's orbit covered since the race began (at most one lap). */
    void lap(LessonStudio.R3 r, int k) {
        double t1 = host.simTime(), dt = Math.min(t1 - raceT0, P_YR[k] * YEAR);
        if (dt <= 0) return;
        int n = Math.max(2, (int) (120 * dt / (P_YR[k] * YEAR)));
        double[][] p = new double[n + 1][];
        for (int i = 0; i <= n; i++) p[i] = scaleV(pos(host.stateAt(PLANETS[k], raceT0 + dt * i / n)), 1 / AU);
        r.polyline(p, false, planetColor(PLANETS[k]), 4f, false);
    }
    static double[][] circle(double q) {
        double[][] p = new double[120][];
        for (int i = 0; i < 120; i++) p[i] = v(q * Math.cos(2 * Math.PI * i / 120), q * Math.sin(2 * Math.PI * i / 120), 0);
        return p;
    }
    void setMass(double x) {
        double[] e = pos(host.state("Earth"));
        massRatio = x; phase0 = Math.atan2(e[1], e[0]); t0 = host.simTime();
    }

    void guided(List<LessonStudio.Step> s) {
        final double KM = 1e6;      // 1000 km

        raceStep = step("How long is a year on Jupiter?", """
                A planet's **year** is the time it takes to go once around the Sun. Jupiter is about **5 times**
                farther from the Sun than Earth is.
                """)
                .was("Kepler's third law")
                .predict("How long does Jupiter take to go around once?", 2,
                        "**12 years.** Its path is 5 times longer, and it also moves more slowly.",
                        () -> startRace(4),
                        "1 Earth year", "5 Earth years", "12 Earth years")
                .tryIt("Race Earth against other planets. How many Earth years is one trip for **Saturn**?")
                .key("The farther a planet is from the Sun, the longer its year. It has farther to go **and** it moves more slowly.")
                .more("""
                        Far from the Sun its pull is weaker, so a planet there moves more slowly.

                        Kepler found the exact pattern in 1619. It is called **Kepler's third law**, and it works for
                        every planet, asteroid and comet.

                        Neptune takes 165 years. It has gone around only once since it was discovered in 1846.
                        """)
                .maths("""
                        With the year **P** in Earth years and the distance **a** in AU,

                        $ P² = a³

                        **Jupiter:** a = 5.2, so a³ = 5.2 × 5.2 × 5.2 = 141. P² = 141, so P = √141 = 11.9 years.
                        """)
                .unit(AU).symbols(16)
                .cam(() -> new double[]{0, 0, 1.14 * Math.max(1.4, auOf(racer)) * AU, 25, 0})
                .enter(() -> { host.showOnly(null, PLANETS); host.setOrbits(true, false); racer = 4; raceT0 = host.simTime(); host.setTime(0); })
                .live(() -> { if (host.timeScale() > 0 && host.simTime() > raceT0 + P_YR[racer] * YEAR * 1.15) raceT0 = host.simTime(); })
                .controls(c -> {
                    String[] n = {"Mercury", "Venus", "Mars", "Jupiter", "Saturn", "Neptune"};
                    int[] of = {0, 1, 3, 4, 5, 7};
                    c.choices("Race Earth against", n, () -> { for (int i = 0; i < 6; i++) if (of[i] == racer) return i; return -1; }, k -> startRace(of[k]));
                    c.play("Start the race", "Pause", () -> host.timeScale() > 0, on -> { if (on) startRace(racer); else host.setTime(0); });
                })
                .scene((r, hud, t) -> {
                    lap(r, 2); lap(r, racer);
                    names(r, 16, "Earth", PLANETS[racer]);
                    double y = (host.simTime() - raceT0) / YEAR;
                    boolean told = !raceStep.predict.open();
                    hud.title("Earth against " + PLANETS[racer], ACCENT);
                    hud.row("years gone by", String.format("%.1f", y));
                    hud.row("trips by Earth", String.format("%.1f", y / P_YR[2]), planetColor("Earth"));
                    hud.row("trips by " + PLANETS[racer], String.format("%.2f", y / P_YR[racer]), planetColor(PLANETS[racer]));
                    hud.gap();
                    hud.row("distance from the Sun", au(auOf(racer)));
                    hud.row("one trip takes", told ? years(P_YR[racer]) : "?", SUN_C);
                    hud.note(SIZES);
                });

        pullStep = step("What keeps Earth in its orbit?", """
                Earth moves at **30 km every second** (green arrow). The whole time, the Sun's gravity pulls
                it inward (orange arrow).
                """)
                .was("Newton weighs the Sun")
                .predict("What would Earth do if the Sun's pull suddenly stopped?", 0,
                        "It would fly off in a straight line. The Sun's pull is what keeps bending its path into an orbit.",
                        () -> release(true),
                        "Fly off in a straight line", "Fall into the Sun", "Keep going around")
                .tryIt("Switch the Sun's pull off and on. Compare the what-if Earth with the real one.")
                .key("Gravity bends a planet's path into an orbit. The stronger the pull, the faster it must move. So an orbit tells us the **mass** in the middle.")
                .more("""
                        Isaac Newton worked this out in the 1680s. From Earth's distance and the length of our
                        year we can find how hard the Sun pulls, and so how much it weighs: **330,000 Earths**.

                        You can feel the same thing when you swing a ball on a string. Your hand is the pull. Let
                        go and the ball flies off straight.
                        """)
                .maths("""
                        $ M = 4π² a³ / (G P²)

                        Distance a = 1.496 × 10¹¹ m, year P = 3.156 × 10⁷ s, G = 6.674 × 10⁻¹¹

                        The Sun's mass is **M = 1.99 × 10³⁰ kg**.
                        """)
                .unit(AU).symbols(20)
                .cam(() -> new double[]{0, 0, 1.5 * AU, 20, 0})
                .enter(() -> { host.showOnly(null, "Earth"); host.setOrbits(true, false); host.setTime(12 * DAY); letGo = false; })
                .live(() -> { if (letGo && host.simTime() - letT > 105 * DAY) release(true); })
                .controls(c -> {
                    c.toggle("Switch off the Sun's pull (what-if)", () -> letGo, this::release);
                    c.play("Play", "Pause", () -> host.timeScale() > 0, on -> host.setTime(on ? 12 * DAY : 0));
                })
                .scene((r, hud, t) -> {
                    double[] st = host.state("Earth"), p = scaleV(pos(st), 1 / AU), d = norm(vel(st));
                    r.arrow(p, add(p, scaleV(d, 0.42)), GREEN, 4f);
                    r.label(add(p, scaleV(d, 0.42)), "motion", GREEN, 14f, 0, -18);
                    r.arrow(p, scaleV(p, 0.6), ORANGE, 4f);
                    r.label(scaleV(p, 0.58), "Sun's pull", ORANGE, 14f, 0, 22);
                    if (letGo) {
                        double[] g = add(letP, scaleV(letV, host.simTime() - letT));
                        r.line(letP, g, GHOST, 2.4f, true);
                        r.dot(g, 10, GHOST);
                        r.label(g, "Earth with no pull", GHOST, 14f, 0, -24);
                    }
                    names(r, 20, "Earth");
                    hud.title("Earth's orbit", ACCENT);
                    hud.row("Earth's speed", String.format("%.0f km/s", len(vel(st)) / 1e3), GREEN);
                    hud.row("Sun's pull", letGo ? "off (what-if)" : "on", ORANGE);
                    hud.note("Earth is drawn far too big so you can see it.");
                });

        jupStep = step("How can you weigh Jupiter?", """
                Nobody can put Jupiter on a scale. But it has **moons**, and we can time how fast they go
                around it. These are the four that Galileo found in 1610.
                """)
                .was("Weigh Jupiter with its moons")
                .predict("We weigh Jupiter using fast, close Io. Then with slow, distant Callisto. What do we get?", 1,
                        "The same answer both times: **318 Earths**. Every moon feels the pull of the same Jupiter.",
                        () -> moon = 3,
                        "Io gives a heavier Jupiter", "The same answer", "Callisto gives a heavier Jupiter")
                .tryIt("Pick each moon in turn. What changes, and what stays the same?")
                .key("Anything in orbit can weigh what it goes around. You only need its **distance** and the **time** for one trip.")
                .more("""
                        This is how we know the mass of nearly everything in space: the Sun from its planets,
                        planets from their moons, and stars from their companions.

                        Planets with no moons, like Venus, were weighed by the way they pull on passing
                        spacecraft.
                        """)
                .maths("""
                        $ M = 4π² a³ / (G P²)

                        **Io:** a = 422,000 km, P = 1.77 days

                        **Callisto:** a = 1,883,000 km, P = 16.7 days

                        Both give M = 1.9 × 10²⁷ kg.
                        """)
                .unit(KM)
                .cam("Jupiter", () -> new double[]{0, 0, moon < 2 ? 1.05e9 : 2.1e9, 20, 0})
                .enlarge("Jupiter", () -> 2.0)
                .enter(() -> { host.showOnly(null, "Jupiter"); host.setOrbits(false, false); host.setTime(0.4 * DAY); traceGalilean(); moon = 0; })
                .controls(c -> {
                    c.choices("Weigh Jupiter with", GALILEAN, () -> moon, k -> moon = k);
                    c.play("Play", "Pause", () -> host.timeScale() > 0, on -> host.setTime(on ? 0.4 * DAY : 0));
                })
                .scene((r, hud, t) -> {
                    double[] J = scaleV(pos(host.state("Jupiter")), 1 / KM);
                    for (int k = 0; k < 4; k++) {
                        double[][] pts = new double[galPath[k].length][];
                        for (int i = 0; i < pts.length; i++) pts[i] = add(J, scaleV(galPath[k][i], 1 / KM));
                        boolean on = k == moon;
                        r.polyline(pts, true, alpha(MOON_C[k], on ? 255 : 90), on ? 3f : 1.4f, false);
                        double[] m = scaleV(pos(host.state(GALILEAN[k])), 1 / KM);
                        r.dot(m, on ? 9 : 6, MOON_C[k]);
                        if (on) r.line(J, m, alpha(MOON_C[k], 200), 1.8f, true);
                        r.label(m, GALILEAN[k], MOON_C[k], on ? 15f : 13f, 0, 24);
                    }
                    double a = semiMajor(galPath[moon]), P = P_GAL[moon] * DAY, M = 4 * Math.PI * Math.PI * a * a * a / (P * P);
                    hud.title("Weighing Jupiter with " + GALILEAN[moon], MOON_C[moon]);
                    hud.row("distance", String.format("%,d km", Math.round(a / 1e6) * 1000));
                    hud.row("time for one trip", String.format("%.1f days", P_GAL[moon]));
                    hud.row("so Jupiter's mass is", jupStep.predict.open() ? "?" : String.format("%.0f Earths", M / GM_E), SUN_C);
                    hud.note("Jupiter is drawn 2 times too big and its moons bigger still. The orbits are to scale.");
                });

        balStep = step("What do Pluto and its moon go around?", """
                Pluto's moon **Charon** is half as wide as Pluto, which is huge for a moon. Here they are at
                their real sizes and distance.
                """)
                .was("Pluto and Charon weigh each other")
                .predict("What point does Charon circle?", 1,
                        "A balance point in the empty space between them. Pluto circles it too! It is called the {k:centre of mass}.",
                        () -> host.setTime(0.8 * DAY),
                        "The centre of Pluto", "A point between them", "The centre of the Sun")
                .tryIt("Play it and watch the white cross. Which body stays closer to it?")
                .key("Two bodies in orbit both circle their shared **centre of mass**. The heavier one is closer to it and moves less.")
                .more("""
                        It works like a seesaw. A heavy person has to sit close to the middle to balance a light
                        one.

                        Pluto is 8 times heavier than Charon, so Charon is 8 times farther from the cross.

                        The Moon and Earth do this too, but Earth is so much heavier that the balance point is
                        inside Earth.
                        """)
                .maths("""
                        $ mass₁ × distance₁ = mass₂ × distance₂

                        Pluto is about 2,100 km from the cross and Charon about 17,500 km. 17,500 / 2,100 = 8, so
                        Pluto has about 8 times Charon's mass.
                        """)
                .unit(KM)
                .cam("bary:Pluto", () -> camGoal)
                .enter(() -> { host.showOnly(null, "Pluto"); host.setOrbits(false, false); host.setTime(0); traceCharon(); camGoal[2] = 2.15e7; })
                .controls(c -> c.play("Play", "Pause", () -> host.timeScale() > 0, on -> host.setTime(on ? 0.8 * DAY : 0)))
                .scene((r, hud, t) -> {
                    double[] B = scaleV(pos(host.systemBaryAt("Pluto", host.simTime())), 1 / KM);
                    double[] C = scaleV(pos(host.state("Charon")), 1 / KM), P = scaleV(pos(host.state("Pluto")), 1 / KM);
                    boolean told = !balStep.predict.open();
                    double[] pc = plutoCharon();
                    if (told) {
                        double[][] cp = new double[charonPath.length][], pp = new double[plutoPath.length][];
                        for (int i = 0; i < cp.length; i++) { cp[i] = add(B, scaleV(charonPath[i], 1 / KM)); pp[i] = add(B, scaleV(plutoPath[i], 1 / KM)); }
                        r.polyline(cp, true, VIOLET, 2.2f, false);
                        r.polyline(pp, true, SUN_C, 2.2f, false);
                        r.line(P, C, alpha(INK, 170), 1.6f, true);
                        double[] x = scaleV(norm(sub(C, P)), 0.75), n = norm(cross(sub(cp[0], B), sub(cp[cp.length / 4], B))), y = cross(n, x);
                        r.line(add(B, add(x, y)), sub(B, add(x, y)), Color.WHITE, 3f);
                        r.line(add(B, sub(x, y)), sub(B, sub(x, y)), Color.WHITE, 3f);
                        r.label(B, "centre of mass", Color.WHITE, 14f, 120, 0);
                    }
                    r.label(add(P, scaleV(norm(sub(P, C)), 2.6)), "Pluto", SUN_C, 14f, 0, 0);
                    r.label(add(C, scaleV(norm(sub(C, P)), 1.9)), "Charon", VIOLET, 14f, 0, 0);
                    hud.title("Pluto and Charon", VIOLET);
                    hud.row("one trip takes", String.format("%.1f days", P_CHARON));
                    if (told) {
                        hud.row("Pluto to the cross", String.format("%,d km", Math.round(pc[2] / 1e5) * 100), SUN_C);
                        hud.row("Charon to the cross", String.format("%,d km", Math.round(pc[3] / 1e5) * 100), VIOLET);
                    }
                });

        heavyStep = step("What if the Sun were heavier?", """
                The violet planet is a **what-if** Earth. It is just as far from its star as we are from the Sun.
                You choose how heavy its star is.
                """)
                .predict("Make the star twice as heavy as the Sun. The planet's year gets…", 0,
                        "Shorter: **258 days**. A heavier star pulls harder, so the planet must move faster to stay in orbit.",
                        () -> setMass(2),
                        "Shorter", "Longer", "It stays the same")
                .tryIt("Change the star's mass. Can you make the year last half as long as ours?")
                .key("A heavier star pulls harder, so its planets go around faster. Timing a planet tells us how heavy its star is.")
                .more("""
                        Astronomers do this with planets around other stars. They can't visit the star, but they can
                        time the planet and work out the star's mass.

                        To halve the year at the same distance, the star must be 4 times as heavy as the Sun.
                        """)
                .maths("""
                        With the star's mass **M** in Suns, at Earth's distance:

                        $ year = 365 days / √M

                        For M = 2, that is 365 / 1.41 = 258 days. For M = 4, 365 / 2 = 183 days.
                        """)
                .unit(AU).symbols(18)
                .cam(() -> new double[]{0, 0, 1.3 * AU, 15, 0})
                .enter(() -> { host.showOnly(null, "Earth"); host.setOrbits(true, false); host.setTime(25 * DAY); setMass(1); })
                .controls(c -> {
                    c.slider("Star's mass", 0.25, 4, () -> massRatio, this::setMass, x -> String.format("%.2f Suns", x));
                    c.play("Play", "Pause", () -> host.timeScale() > 0, on -> host.setTime(on ? 25 * DAY : 0));
                })
                .scene((r, hud, t) -> {
                    double P = Math.sqrt(1 / massRatio) * YEAR, th = phase0 + 2 * Math.PI * (host.simTime() - t0) / P;
                    double q = 1.09;                             // drawn just outside, so the two never overlap
                    double[] g = v(q * Math.cos(th), q * Math.sin(th), 0);
                    r.polyline(circle(q), true, alpha(VIOLET, 170), 1.8f, true);
                    r.dot(g, 12, GHOST);
                    r.label(g, "what-if Earth", VIOLET, 14f, 0, -26);
                    names(r, 18, "Earth");
                    hud.title("Two years compared", VIOLET);
                    hud.row("star's mass", String.format("%.2f Suns", massRatio));
                    hud.row("what-if year", heavyStep.predict.open() ? "?" : String.format("%.0f days", P / DAY), VIOLET);
                    hud.row("our year", "365 days", ACCENT);
                    hud.note("Both are at Earth's distance. The violet path is drawn a little outside so you can see both.");
                });

        ast101(s, raceStep, pullStep, jupStep, balStep, heavyStep,
                step("Check: a planet four times as far", """
                        Imagine a new planet **4 times** farther from the Sun than Earth, between Mars and Jupiter.
                        """)
                .reviews("How long is a year on Jupiter?")
                .unit(AU).symbols(16)
                .cam(() -> new double[]{0, 0, 5.9 * AU, 25, 0})
                .enter(() -> { host.showOnly(null, "Earth", "Mars", "Jupiter"); host.setOrbits(true, false); host.setTime(20 * DAY); })
                .quiz("How long is its year?", 1,
                      "8 years. It has a path 4 times as long and moves at half Earth's speed. With Kepler's law: 4 × 4 × 4 = 64, and √64 = 8.",
                      "4 years", "8 years", "16 years", "1 year")
                .why("That would be right if it moved as fast as Earth. Farther planets move more slowly.",
                     null,
                     "Too long. Work out 4 × 4 × 4 = 64, then take the square root.",
                     "Farther planets take longer. Mars, at 1.5 times our distance, already takes almost 2 years.")
                .scene((r, hud, t) -> {
                    r.polyline(circle(4), true, VIOLET, 2.4f, true);
                    double th = 2 * Math.PI * host.simTime() / (8 * YEAR);
                    double[] p = v(4 * Math.cos(th), 4 * Math.sin(th), 0);
                    r.dot(p, 11, GHOST);
                    r.label(p, "new planet", VIOLET, 14f, 0, -26);
                    names(r, 16, "Earth", "Mars", "Jupiter");
                    hud.note(SIZES);
                }),

                step("Check: a heavier host star", """
                        Two planets are the same distance from their stars. One star is the Sun. The other is
                        **twice as heavy**.
                        """)
                .reviews("What if the Sun were heavier?")
                .unit(AU).symbols(18)
                .cam(() -> new double[]{0, 0, 1.3 * AU, 15, 0})
                .enter(() -> { host.showOnly(null, "Earth"); host.setOrbits(true, false); host.setTime(0); })
                .quiz("Which planet has the shorter year?", 1,
                      "The heavier star pulls harder, so its planet has to move faster and gets around sooner.",
                      "The one around the Sun", "The one around the heavier star", "They are the same")
                .why("The Sun pulls less hard than the heavier star, so Earth moves more slowly.",
                     null,
                     "Distance isn't everything. The star's mass sets how hard it pulls.")
                .scene((r, hud, t) -> {
                    names(r, 18, "Earth");
                    hud.note("Earth is drawn far too big so you can see it.");
                }));

        ast101(s, jupStep.exam("Mars and Venus", """
                        Here is how we weigh Jupiter. Mars has two small moons, and Venus has none. Before any spacecraft
                        went there, astronomers knew the mass of Mars much better than the mass of Venus.
                        """, null, () -> moon = 3)
                .quiz("Why was Mars easier to weigh?", 2,
                      "A moon feels its planet's pull. From its distance and the time for one trip we can work out the planet's mass, just as we can for Jupiter.",
                      "Mars is bigger than Venus", "Mars is closer to the Sun", "We could time its moons", "Its red colour shows what it is made of")
                .why("Mars is only about half as wide as Venus. What can you do with a moon?",
                     "Mars is farther from the Sun than Venus is. What does Mars have that Venus doesn't?",
                     null,
                     "Colour doesn't tell us a mass. What feels the planet's gravity?"));
    }

    /** Let a what-if Earth go: from here it moves in a straight line at the speed it had. */
    void release(boolean on) {
        letGo = on;
        double[] st = host.state("Earth");
        letT = host.simTime(); letP = scaleV(pos(st), 1 / AU); letV = scaleV(vel(st), 1 / AU);
    }

    LessonStudio.LessonDef build() {
        List<LessonStudio.Step> s = new ArrayList<>();
        final double KM = 1e6;      // 1000 km

        s.add(step("Kepler's third law", """
                Kepler found that a planet's orbital period P and its orbit's size (semi-major axis
                a) are tied together. In years and AU,

                $ P² = a³

                The inset plots the measured periods of all eight planets against their distances,
                on logarithmic axes. They fall on one straight line of slope 3/2. Far planets are not
                only farther; they also move more slowly, so a year on Neptune lasts 165 Earth years.

                Look closely at a³ / P²: from Jupiter outward it comes out a little above 1, by up to
                0.3%. That difference is real. An outer planet circles the Sun _and_ the planets inside
                its orbit, about 0.1% more mass than the Sun alone, and the exact law contains the masses
                (next step). Jupiter also tugs Saturn's orbit a little larger and smaller over the
                centuries.
                """)
                .unit(AU)
                .cam(() -> new double[]{0, 0, 31 * AU, 42, 0})
                .enter(() -> { host.showOnly(null, PLANETS); host.setOrbits(true, true); host.setTime(0.5 * YEAR); })
                .controls(c -> timeSlider(c, "years", YEAR, 4))
                .scene((r, hud, t) -> {
                    hud.title("Measured orbits: a³ and P² come out the same", ACCENT);
                    hud.row("planet   a (AU)   P (yr)", "a³          P²          a³ / P²", DIM);
                    for (int i = 0; i < 8; i++) {
                        double a = host.planetA(host.planet(PLANETS[i])) / AU, a3 = a * a * a, p2 = P_YR[i] * P_YR[i];
                        // Digits come from the measured period, so the live a never flickers between 1.000 and 0.9999.
                        hud.row(String.format("%s   %s   %s", PLANETS[i], sig(a, Math.cbrt(p2)), sig(P_YR[i])),
                                String.format("%s   %s   %.3f", sig(a3, p2), sig(p2), a3 / p2));
                    }
                    hud.formula("P² = a³   (P in years, a in AU)");
                    hud.inset("Period vs distance (log-log)", 250, 210, (g, b) -> {
                        Plot p = new Plot(b, 0.3, 40, true, 0.15, 250, true);
                        p.axes(g, "a (AU)", "P (yr)", new double[]{1, 10}, new String[]{"1", "10"},
                                new double[]{1, 10, 100}, new String[]{"1", "10", "100"});
                        int n = 60;
                        double[] xs = new double[n], ys = new double[n];
                        for (int i = 0; i < n; i++) { xs[i] = 0.3 * Math.pow(40 / 0.3, i / (n - 1.0)); ys[i] = Math.pow(xs[i], 1.5); }
                        p.curve(g, xs, ys, alpha(ACCENT, 160), 1.4f);
                        for (int i = 0; i < 8; i++) {
                            double a = host.planetA(host.planet(PLANETS[i])) / AU;
                            p.dot(g, a, P_YR[i], 3.5, SUN_C);
                        }
                        p.label(g, 2, Math.pow(2, 1.5), "P = a^1.5", ACCENT, 6, 14);
                    });
                }));

        s.add(step("Newton weighs the Sun", """
                Newton showed why Kepler's law holds. For a circular orbit, gravity supplies exactly
                the centripetal force:

                $ G M m / r² = m v² / r,   with   v = 2πr / P

                Rearranging gives Kepler's third law with the mass in it:

                $ P² = 4π² a³ / G(M + m)

                For Earth, m is tiny compared with M. Measure Earth's year and its distance, and you
                have **weighed the Sun**: about 2 × 10³⁰ kg. (The exact form has M + m. Even for
                Jupiter, m is only a thousandth of M.)

                > The green arrow is Earth's real velocity; the orange arrow is the Sun's pull.
                """)
                .unit(AU)
                .cam(() -> new double[]{0, 0, 1.3 * AU, 30, 0})
                .enter(() -> { host.showOnly(null, "Earth"); host.setOrbits(true, true); host.setTime(10 * DAY); })
                .controls(c -> timeSlider(c, "days", DAY, 30))
                .scene((r, hud, t) -> {
                    double[] st = host.state("Earth"), p = scaleV(pos(st), 1 / AU), vv = vel(st);
                    double rr = len(pos(st)), sp = len(vv);
                    r.arrow(p, add(p, scaleV(norm(vv), 0.35)), GREEN, 3f);
                    r.label(add(p, scaleV(norm(vv), 0.35)), String.format("v = %.2f km/s", sp / 1e3), GREEN, 12f, 0, -14);
                    r.arrow(p, scaleV(p, 0.72), ORANGE, 3f);
                    r.label(scaleV(p, 0.7), "gravity", ORANGE, 12f, 0, 16);
                    double a = host.planetA(host.planet("Earth")), P = P_YR[2] * YEAR;
                    double M = 4 * Math.PI * Math.PI * a * a * a / (G * P * P);
                    hud.title("Weighing the Sun", SUN_C);
                    hud.row("Earth's semi-major axis a", sci(a, 4) + " m");
                    hud.row("Earth's sidereal year P", sci(P, 4) + " s");
                    hud.row("G", "6.674 × 10⁻¹¹ m³ kg⁻¹ s⁻²");
                    hud.row("M = 4π² a³ / G P²", sci(M, 3) + " kg", SUN_C);
                    hud.gap();
                    hud.row("from today's speed: v² r / G", sci(sp * sp * rr / G, 3) + " kg", DIM);
                    hud.formula("M = 4π² a³ / (G P²)");
                }));

        s.add(step("Weigh Jupiter with its moons", """
                Any orbit weighs the body at its centre. Here are Jupiter's four large moons, which
                Galileo found in 1610, on their real orbits. For each one, measure its orbit's size a
                (traced here from its real motion) and its period P, then

                $ M_Jupiter = 4π² a³ / G P²

                All four give the same answer: **1.90 × 10²⁷ kg**, 318 Earths. The inset shows P²
                against a³: a straight line through the origin, whose slope is 4π² / GM.

                > Time runs at half a day per second: Io laps the others.
                """.replace("M_Jupiter", "M(Jupiter)"))
                .unit(KM)
                .cam("Jupiter", () -> new double[]{0, 0, 2.15e9, 14, 0})
                .enter(() -> {
                    host.showOnly(null, "Jupiter"); host.setOrbits(false, true); host.setTime(0.5 * DAY);
                    traceGalilean();
                })
                .controls(c -> timeSlider(c, "days", DAY, 3))
                .scene((r, hud, t) -> {
                    double[] J = scaleV(pos(host.state("Jupiter")), 1 / KM);
                    hud.title("Jupiter's moons weigh Jupiter", SUN_C);
                    double[] a3 = new double[4], p2 = new double[4];
                    for (int k = 0; k < 4; k++) {
                        double[][] path = galPath[k];
                        double[][] pts = new double[path.length][];
                        for (int i = 0; i < path.length; i++) pts[i] = add(J, scaleV(path[i], 1 / KM));
                        r.polyline(pts, true, alpha(MOON_C[k], 150), 1.4f, false);
                        double[] m = scaleV(pos(host.state(GALILEAN[k])), 1 / KM);
                        r.dot(m, 4, MOON_C[k]);
                        double a = semiMajor(path), P = P_GAL[k] * DAY;
                        a3[k] = a * a * a; p2[k] = P * P;
                        hud.row(GALILEAN[k], String.format("a %,9.0f km   P %6.3f d   M %s kg", a / 1e3, P_GAL[k],
                                sci(4 * Math.PI * Math.PI * a3[k] / (G * p2[k]), 3)), MOON_C[k]);
                    }
                    hud.gap();
                    hud.row("Jupiter system mass (JPL GM / G)", sci(host.gm("Jupiter") / G, 3) + " kg", DIM);
                    hud.formula("M = 4π² a³ / (G P²)");
                    hud.inset("P² vs a³ for Jupiter's moons", 240, 200, (g, b) -> {
                        double xm = a3[3] * 1.1, ym = p2[3] * 1.1;
                        Plot p = new Plot(b, 0, xm, false, 0, ym, false);
                        p.axes(g, "a³", "P²", new double[]{}, new String[]{}, new double[]{}, new String[]{});
                        p.curve(g, new double[]{0, xm}, new double[]{0, xm * 4 * Math.PI * Math.PI / host.gm("Jupiter")}, alpha(ACCENT, 170), 1.4f);
                        for (int k = 0; k < 4; k++) {
                            p.dot(g, a3[k], p2[k], 4, MOON_C[k]);
                            p.label(g, a3[k], p2[k], GALILEAN[k], MOON_C[k], -50, -6);
                        }
                    });
                }));

        s.add(step("Pluto and Charon weigh each other", """
                Charon is so big, half Pluto's width, that Pluto visibly orbits too. Both circle their
                {k:centre of mass} (the barycentre, the white cross), which lies in the empty space
                between them, outside Pluto. These are the real motions, traced from the ephemeris
                and viewed straight down the orbit's axis.

                Kepler III with the **sum** of their distances from the barycentre gives the **total**
                mass:

                $ M_P + M_C = 4π² (r_P + r_C)³ / G P²

                and the balance point splits it: the heavier body sits closer,

                $ M_P r_P = M_C r_C

                > This is exactly how astronomers weigh binary stars (Day 8).
                """.replace("M_P", "M(Pluto)").replace("M_C", "M(Charon)").replace("r_P", "r(Pluto)").replace("r_C", "r(Charon)"))
                .unit(KM)
                .cam("bary:Pluto", () -> camGoal)
                .enter(() -> {
                    host.showOnly(null, "Pluto"); host.setOrbits(false, true); host.setTime(0.5 * DAY);
                    traceCharon();
                })
                .controls(c -> timeSlider(c, "days", DAY, 2))
                .scene((r, hud, t) -> {
                    double[] B = scaleV(pos(host.systemBaryAt("Pluto", host.simTime())), 1 / KM);
                    double[][] cp = new double[charonPath.length][], pp = new double[plutoPath.length][];
                    for (int i = 0; i < cp.length; i++) { cp[i] = add(B, scaleV(charonPath[i], 1 / KM)); pp[i] = add(B, scaleV(plutoPath[i], 1 / KM)); }
                    r.polyline(cp, true, alpha(VIOLET, 170), 1.6f, false);
                    r.polyline(pp, true, alpha(SUN_C, 200), 1.6f, false);
                    double[] C = scaleV(pos(host.state("Charon")), 1 / KM), P = scaleV(pos(host.state("Pluto")), 1 / KM);
                    r.line(B, C, alpha(VIOLET, 200), 1.4f, true);
                    r.line(B, P, alpha(SUN_C, 220), 1.4f, true);
                    double c = 600 / 1e3;
                    r.line(add(B, v(-c, 0, 0)), add(B, v(c, 0, 0)), Color.WHITE, 2f);
                    r.line(add(B, v(0, -c, 0)), add(B, v(0, c, 0)), Color.WHITE, 2f);
                    double[] pc = plutoCharon();
                    double ratio = pc[2] / pc[3], mP = pc[0] / (1 + ratio), mC = pc[0] - mP;
                    hud.title("Pluto + Charon", VIOLET);
                    hud.row("Charon's period P", String.format("%.3f days", P_CHARON));
                    hud.row("Pluto to barycentre", String.format("%,.0f km  (Pluto's radius: 1,188 km)", pc[2] / 1e3), SUN_C);
                    hud.row("Charon to barycentre", String.format("%,.0f km", pc[3] / 1e3), VIOLET);
                    hud.row("total mass 4π²a³ / GP²", sci(pc[0], 3) + " kg");
                    hud.row("mass ratio  M(Charon) / M(Pluto)", String.format("%.3f", ratio));
                    hud.row("Pluto  /  Charon", sci(mP, 2) + "  /  " + sci(mC, 2) + " kg");
                    hud.formula("M₁ r₁ = M₂ r₂");
                }));

        s.add(step("What if the Sun were heavier?", """
                The violet planet orbits 1 AU from a what-if star of mass M, starting beside Earth.
                With a = 1 AU and M in solar masses,

                $ P = √(a³ / M)  years

                A heavier star pulls harder, so the planet must move faster to stay in orbit and the
                year is shorter: around a star of 2 solar masses, a planet at 1 AU orbits in 0.71 years.

                > Change the star's mass and watch the what-if planet pull ahead of, or fall behind,
                Earth.
                """)
                .unit(AU)
                .cam(() -> new double[]{0, 0, 1.35 * AU, 25, 0})
                .enter(() -> {
                    host.showOnly(null, "Earth"); host.setOrbits(true, true); host.setTime(20 * DAY);
                    double[] e = pos(host.state("Earth"));
                    phase0 = Math.atan2(e[1], e[0]); t0 = host.simTime();
                })
                .controls(c -> {
                    c.slider("Star's mass M", 0.25, 4, () -> massRatio, x -> {
                        double[] e = pos(host.state("Earth"));
                        massRatio = x; phase0 = Math.atan2(e[1], e[0]); t0 = host.simTime();
                    }, x -> String.format("%.2f solar masses", x));
                    timeSlider(c, "days", DAY, 60);
                })
                .scene((r, hud, t) -> {
                    double P = Math.sqrt(1 / massRatio) * YEAR;
                    double th = phase0 + 2 * Math.PI * (host.simTime() - t0) / P;
                    int n = 120;
                    double[][] ring = new double[n][];
                    for (int i = 0; i < n; i++) ring[i] = v(Math.cos(2 * Math.PI * i / n), Math.sin(2 * Math.PI * i / n), 0);
                    r.polyline(ring, true, alpha(VIOLET, 140), 1.4f, true);
                    double[] g = v(Math.cos(th), Math.sin(th), 0);
                    r.dot(g, 7, new Color(200, 170, 255));
                    r.ring(g, 9, new Color(235, 220, 255, 200), 1.5f);
                    r.label(g, "what-if planet", VIOLET, 12f, 0, -18);
                    hud.title("Orbit at 1 AU", VIOLET);
                    hud.row("star's mass M", String.format("%.2f solar masses", massRatio));
                    hud.row("what-if year  √(1 / M)", String.format("%.3f yr = %.0f days", P / YEAR, P / DAY), VIOLET);
                    hud.row("Earth's year", "1.000 yr = 365 days", ACCENT);
                    hud.formula("P² = a³ / M   (years, AU, solar masses)");
                }));

        s.add(step("Check: weigh 51 Pegasi", """
                The first planet found around a Sun-like star, 51 Pegasi b, has an orbital period of
                **4.23 days** and a semi-major axis of **0.05 AU**.
                """)
                .unit(AU)
                .cam(() -> new double[]{0, 0, 1.35 * AU, 25, 0})
                .enter(() -> { host.showOnly(null, "Mercury", "Venus", "Earth"); host.setOrbits(true, true); host.setTime(5 * DAY); })
                .quiz("What is the total mass of the star + planet system?", 1,
                      "In years, AU and solar masses, M = a³ / P². P = 4.23 / 365.25 = 0.01158 yr, so "
                    + "M = 0.05³ / 0.01158² = 1.25 × 10⁻⁴ / 1.34 × 10⁻⁴ ≈ 0.93 solar masses. The planet is about "
                    + "0.46 Jupiter masses, 0.04% of that, so M(total) ≈ M(star) is an excellent approximation.",
                      "About 0.05 solar masses", "About 0.93 solar masses", "About 1.9 solar masses", "About 11 solar masses")
                .why("0.05 is the orbit's size in AU. The mass comes from Kepler's third law, M = a³ / P², with P in years.",
                     null,
                     "Check each piece of M = a³ / P²: P in years is 4.23 / 365.25, and a = 0.05 AU is cubed.",
                     "Much too heavy for a Sun-like star. Check that P is in years (4.23 / 365.25), that a is cubed and that P is squared.")
                .scene((r, hud, t) -> {
                    int n = 90;
                    double[][] ring = new double[n][];
                    for (int i = 0; i < n; i++) ring[i] = v(0.05 * Math.cos(2 * Math.PI * i / n), 0.05 * Math.sin(2 * Math.PI * i / n), 0);
                    r.polyline(ring, true, PINK, 2f, false);
                    r.label(v(0.05, 0, 0), "51 Peg b's orbit, to scale", PINK, 12f, 0, -16);
                }));

        s.add(step("Check: a heavier host star", """
                An Earth-mass planet orbits its star at **1 AU**, but the star is **twice as massive**
                as the Sun.
                """)
                .unit(AU)
                .cam(() -> new double[]{0, 0, 1.35 * AU, 25, 0})
                .enter(() -> {
                    host.showOnly(null, "Earth"); host.setOrbits(true, true); host.setTime(0);
                })
                .quiz("Is its year longer or shorter than Earth's?", 0,
                      "P² = a³ / M = 1 / 2, so P = 0.71 years. A heavier star pulls harder, so the planet "
                    + "has to move faster to stay in a 1 AU orbit, and it gets round sooner.",
                      "Shorter: about 0.71 years", "Longer: about 1.41 years", "Shorter: 0.5 years", "The same: 1 year")
                .why(null,
                     "A heavier star pulls harder. To stay on a 1 AU orbit, must the planet move faster or slower?",
                     "P² = a³ / M gives P² = 1/2. That's P squared, so take the square root.",
                     "The period depends on the star's mass as well: Newton's version of Kepler's law is P² = a³ / M.")
                .scene((r, hud, t) -> {
                    int n = 120;
                    double[][] ring = new double[n][];
                    for (int i = 0; i < n; i++) ring[i] = v(Math.cos(2 * Math.PI * i / n), Math.sin(2 * Math.PI * i / n), 0);
                    r.polyline(ring, true, alpha(VIOLET, 140), 1.4f, true);
                    double[] e = norm(pos(host.state("Earth")));
                    double[] g = v(-e[0], -e[1], 0);
                    r.dot(g, 7, new Color(200, 170, 255));
                    r.label(g, "Earth-mass planet, 1 AU", VIOLET, 12f, 0, -18);
                    r.labelBelow(v(0, 0, 0), R_SUN / AU, "a star of 2 solar masses in the Sun's place", SUN_C, 12f);
                }));

        guided(s);
        return new LessonStudio.LessonDef("Intermediate", "Weighing the Solar System",
                "Kepler's third law and Newton's version of it",
                "Check P² = a³ on the eight planets, weigh the Sun from Earth's year, Jupiter from its "
              + "moons, and Pluto and Charon from their dance about a point in empty space.",
                new Color(255, 150, 120), s, _ -> { });
    }
}
