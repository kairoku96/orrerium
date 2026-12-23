import java.awt.*;
import java.awt.geom.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Lesson: How Far Is Light? (AST101 Days 3–4). A pulse of light leaving the real Sun and crossing
 * the real planets' distances, timed; the Solar System shrunk to a grapefruit Sun; and what light
 * travel time means for seeing the Sun and talking to a spacecraft.
 */
final class ScaleLesson extends LessonKit {

    ScaleLesson(LessonStudio.Host host) { super(host); }

    static final String[] PLANETS = {"Mercury", "Venus", "Earth", "Mars", "Jupiter", "Saturn", "Uranus", "Neptune"};
    /** Equatorial diameters (km). */
    static final double[] DIAM_KM = {4879, 12104, 12756, 6792, 142984, 120536, 51118, 49528};
    static final double SUN_DIAM_KM = 1.3914e6;
    /** Proxima Centauri's distance (m): 4.246 light-years. */
    static final double PROXIMA = 4.246 * LY;
    int target = 2;
    double pulseAge;                // seconds since the current light pulse left the Sun (real time)
    double[] camGoal = {0, 0, 1.6 * AU, 30, 0};

    double dist(String n) { return len(pos(host.state(n))); }

    void frame() {
        double d = dist(PLANETS[target]) / AU;
        camGoal = new double[]{0, 0, Math.max(0.6, d * 1.12) * AU, 25, 0};
    }

    /**
     * The light pulse is a sphere about the Sun. Its on-screen outline would run ahead of every planet
     * off the line of sight (a point on a sphere seen from close by projects inside its outline), so
     * the pulse arrives early by eye, worst for the outer planets. Draw instead the line on the sphere
     * that runs through the direction of each planet shown, a few degrees at most from the ecliptic:
     * it is the real wavefront, and it touches each planet at the very moment the light gets there.
     */
    double[][] shell(double rad) {
        int n = target + 1;
        double[][] dir = new double[n][];                           // {longitude, latitude} of each planet from the Sun
        for (int i = 0; i < n; i++) {
            double[] p = pos(host.state(PLANETS[i]));
            dir[i] = new double[]{Math.atan2(p[1], p[0]), Math.asin(p[2] / len(p))};
        }
        java.util.Arrays.sort(dir, (a, b) -> Double.compare(a[0], b[0]));
        double[][] p = new double[240][];
        for (int i = 0; i < 240; i++) {
            double lon = -Math.PI + 2 * Math.PI * i / 240;
            int k = n - 1;                                          // the last planet at or before this longitude (wrapping round)
            for (int j = 0; j < n; j++) if (dir[j][0] <= lon) k = j;
            double[] a = dir[k], b = dir[(k + 1) % n];
            double span = b[0] - a[0], f = lon - a[0];
            if (span <= 0) span += 2 * Math.PI;
            if (f < 0) f += 2 * Math.PI;
            double lat = a[1] + (b[1] - a[1]) * (1 - Math.cos(Math.PI * f / span)) / 2;
            p[i] = v(rad * Math.cos(lat) * Math.cos(lon), rad * Math.cos(lat) * Math.sin(lon), rad * Math.sin(lat));
        }
        return p;
    }

    /** The pulse's speed-up: it reaches the chosen planet in 4 real seconds. */
    double speedUp() { return dist(PLANETS[target]) / C / 4; }

    static String duration(double s) {
        if (s < 120) return String.format("%.0f seconds", s);
        if (s < 7200) return String.format("%.1f minutes", s / 60);
        return String.format("%.1f hours", s / 3600);
    }

    /** Size in a model where the Sun is a 10 cm grapefruit. */
    static String model(double metres) {
        double k = 0.10 / (SUN_DIAM_KM * 1e3), x = metres * k;
        if (x < 0.01) return String.format("%.1f mm", x * 1000);
        if (x < 1) return String.format("%.0f cm", x * 100);
        if (x < 1000) return String.format("%.0f m", x);
        return String.format("%,.0f km", x / 1000);
    }

    // ---- AST101: the guided steps ----

    LessonStudio.Step lightStep, modelStep;
    /** How far the walk out from the grapefruit Sun has come, and where it is heading (metres in the model). */
    double walk = 3, walkTo = 3;
    static final double MODEL = 0.10 / (SUN_DIAM_KM * 1e3);           // model metres per real metre
    static final String[] THINGS = {"a grain of sand", "a grain of sand", "a grain of sand", "a grain of sand",
            "a marble", "a small marble", "a bead", "a bead"};

    void guided(List<LessonStudio.Step> s) {
        lightStep = step("How long does sunlight take to reach us?", """
                Light is the fastest thing there is: **300,000 km every second**. That is seven times
                around the Earth in one second.
                """)
                .was("Light takes time")
                .predict("How long does light take to get from the Sun to Earth?", 1,
                        "About **8 minutes**. The Sun is 150 million km away, so even light needs time to get here.",
                        () -> { target = 2; frame(); pulseAge = 0; },
                        "No time at all", "About 8 minutes", "About a day")
                .tryIt("Send a pulse of light to each planet. How long does it take to reach **Neptune**?")
                .key("Light takes 8 minutes to reach us, so we see the Sun as it was 8 minutes ago. Looking far away is looking back in time.")
                .more("""
                        The yellow ring is a pulse of light leaving the Sun. It is sped up so it always arrives in
                        a few seconds. The planets are where they really are today.

                        Light from Neptune is about 4 hours old when we see it. Light from the nearest star beyond
                        the Sun is more than 4 years old.
                        """, () -> { target = 7; frame(); pulseAge = 0; })
                .maths("""
                        $ time = distance / speed of light

                        For Earth: 150,000,000 km / 300,000 km/s = 500 s, or 8.3 minutes.

                        The distance from the Sun to Earth is called 1 {k:astronomical unit} (AU). So light takes
                        about 8.3 minutes for each AU.
                        """)
                .watch(() -> v(0, 0, 0))
                .unit(AU)
                .cam(() -> camGoal)
                .symbols(14)
                .enter(() -> {
                    host.showOnly(null, PLANETS); host.setOrbits(true, false); host.setTime(0);
                    target = 2; frame(); pulseAge = 0;
                })
                .controls(c -> c.choices("Send light to", PLANETS, () -> target, k -> { target = k; frame(); pulseAge = 0; }))
                .scene((r, hud, t) -> {
                    double k = speedUp(), travelled = C * k * pulseAge, d = dist(PLANETS[target]);
                    boolean told = !lightStep.predict.open();
                    r.polyline(shell(travelled / AU), true, new Color(255, 236, 160, 230), 3f, false);
                    orbits(r, PLANETS);
                    int from = target > 3 ? 4 : 0;                                // the inner planets crowd together in a wide view
                    for (int i = from; i <= target; i++) {
                        double di = dist(PLANETS[i]);
                        double[] p = scaleV(pos(host.state(PLANETS[i])), 1 / AU);
                        boolean reached = travelled >= di;
                        if (reached) r.ring(p, 20, SUN_C, 2.4f);
                        r.label(p, PLANETS[i] + (reached && told ? ": " + duration(di / C) : ""), reached ? SUN_C : planetColor(PLANETS[i]), 14f, 0, 36);
                    }
                    hud.title("From the Sun to " + PLANETS[target], SUN_C);
                    hud.row("distance", String.format("%,.0f million km", d / 1e9));
                    hud.row("light takes", told ? duration(d / C) : "?", SUN_C);
                    hud.note(SIZES);
                });

        modelStep = step("How empty is the Solar System?", """
                Imagine the Sun shrunk to a **grapefruit**, 10 cm wide, with everything else shrunk by the
                same amount. Now walk outward from it.
                """)
                .was("Shrink it to a grapefruit")
                .predict("How far from the grapefruit is Earth?", 2,
                        "**11 metres** away, and Earth is just a grain of sand 1 mm wide.",
                        () -> walkTo = 13,
                        "About 10 cm", "About 1 metre", "About 11 metres")
                .tryIt("Keep walking. How far is it to **Neptune**, the last planet?")
                .key("The planets are tiny and very far apart. The Solar System is almost all empty space.")
                .more("""
                        Pictures in books squeeze the planets together and draw them far too big. At true scale
                        they would be too small to see.

                        In this model the nearest star, Proxima Centauri, is a grape about **2,900 km away**. That
                        is like walking from Toronto to Calgary.
                        """, () -> walkTo = 340)
                .maths("""
                        The Sun is 1,391,400 km wide, so 10 cm in the model stands for 1.39 million km: everything
                        is 14 billion times smaller.

                        **Earth's distance:** 150,000,000 km / 1,391,400 km × 10 cm = 1,080 cm, or 11 m.

                        **Earth's width:** 12,756 km / 1,391,400 km × 10 cm = 0.09 cm, or about 1 mm.
                        """)
                .unit(AU)
                .cam(() -> new double[]{0, 0, Math.max(0.42 * AU, 1.3 * walk / MODEL), 35, 0})
                .locked()
                .symbols(12)
                .enter(() -> { host.showOnly(null, PLANETS); host.setOrbits(true, false); host.setTime(0); walk = walkTo = 3; })
                .live(() -> { })
                .controls(c -> {
                    c.slider("Walk away from the grapefruit", Math.log(3), Math.log(340), () -> Math.log(walk),
                            x -> walk = walkTo = Math.exp(x), x -> String.format("%.0f metres", Math.exp(x)));
                    c.button("Walk to Neptune", () -> walkTo = 340);
                })
                .scene((r, hud, t) -> {
                    double w = walk / MODEL / AU;
                    r.polyline(circleAU(w), true, alpha(ACCENT, 210), 2.4f, true);
                    r.label(v(0, -w, 0), String.format("you: %.0f m out", walk), ACCENT, 14f, 0, 20);
                    orbits(r, PLANETS);
                    int last = -1;
                    for (int i = 0; i < 8; i++) {
                        double d = dist(PLANETS[i]) * MODEL;
                        if (d > walk) continue;
                        last = i;
                        if (d > 0.16 * walk) r.label(scaleV(pos(host.state(PLANETS[i])), 1 / AU), PLANETS[i], planetColor(PLANETS[i]), 14f, 0, 32);
                    }
                    hud.title("The grapefruit model", SUN_C);
                    hud.row("the Sun", "a 10 cm grapefruit", SUN_C);
                    if (last >= 0) {
                        hud.row("last planet passed", PLANETS[last], planetColor(PLANETS[last]));
                        hud.row("its distance", model(dist(PLANETS[last])));
                        hud.row("its size", model(DIAM_KM[last] * 1e3) + ", " + THINGS[last]);
                    } else hud.row("planets passed", "none yet");
                    hud.note("Planets are drawn far too big here. The box shows their true sizes beside the Sun.");
                    hud.inset("True sizes, side by side", 300, 190, ScaleLesson::sizesInset);
                });

        ast101(s, lightStep, modelStep,
                step("Check: if the Sun went dark", "Imagine that the Sun suddenly stopped shining.")
                .reviews("How long does sunlight take to reach us?")
                .unit(AU)
                .cam(() -> new double[]{0, 0, 1.25 * AU, 30, 0})
                .symbols(16)
                .enter(() -> { host.showOnly(null, "Mercury", "Venus", "Earth"); host.setOrbits(true, false); host.setTime(0); })
                .quiz("How long until we'd notice on Earth?", 1,
                      "The last light from the Sun would still be on its way. It needs 8 minutes to cross 150 million km, "
                    + "so our sky would stay bright for 8 more minutes.",
                      "Right away", "About 8 minutes", "About 1 second", "About a day")
                .why("Light isn't instant. The Sun's last light still has 150 million km to cross.",
                     null,
                     "Light reaches us from the **Moon** in about 1 second. The Sun is 400 times farther away.",
                     "Light is much faster than that. It covers 300,000 km every second.")
                .scene((r, hud, t) -> { names(r, 16, "Mercury", "Venus", "Earth"); hud.note(SIZES); }),

                step("Check: talking to a spacecraft at Neptune", """
                        Radio messages travel at the speed of light. Neptune is about **30 times** farther from
                        the Sun than Earth is.
                        """)
                .reviews("How long does sunlight take to reach us?")
                .unit(AU)
                .cam(() -> new double[]{0, 0, 33 * AU, 35, 0})
                .symbols(16)
                .enter(() -> { host.showOnly(null, "Earth", "Neptune"); host.setOrbits(true, false); host.setTime(0); })
                .quiz("How long does a message take to get there?", 2,
                      "Light takes about 8 minutes for Earth's distance, so 30 times as far takes 30 × 8 = 240 minutes: "
                    + "4 hours. The answer needs another 4 hours to come back.",
                      "About 8 minutes", "About 30 minutes", "About 4 hours", "About 4 days")
                .why("8 minutes is the Sun-to-Earth trip. Neptune is 30 times farther.",
                     "Close, but light needs 8 minutes, not 1, for each Earth-distance. Multiply 30 by 8.",
                     null,
                     "Too long. Multiply 30 by 8 minutes, then turn that into hours.")
                .scene((r, hud, t) -> {
                    double[] e = scaleV(pos(host.state("Earth")), 1 / AU), n = scaleV(pos(host.state("Neptune")), 1 / AU);
                    r.line(e, n, alpha(ACCENT, 170), 1.8f, true);
                    double f = (t % 4) / 4;
                    r.dot(lerp(e, n, f), 5, ACCENT);
                    r.label(lerp(e, n, f), "message", ACCENT, 13f, 0, -16);
                    names(r, 16, "Earth", "Neptune");
                    hud.note(SIZES);
                }));

        ast101(s, lightStep.exam("News from a distant star", """
                        The yellow ring is sunlight. It reaches us in 8 minutes. Another star is so far away that its
                        light takes **100 years** to get here. Tonight, that star explodes.
                        """, null, () -> { target = 7; frame(); pulseAge = 0; })
                .quiz("When will we see the explosion?", 2,
                      "The light of the explosion still has to make the trip, and that takes 100 years. Until then we see the star as it used to be. Even from Neptune, light needs about 4 hours.",
                      "Tonight", "In about 8 minutes", "In 100 years", "Never")
                .why("Light is fast, but it isn't instant. How long is its trip from this star?",
                     "That is the trip from the **Sun** to Earth. This star is much farther away.",
                     null,
                     "The light is on its way to us. It just needs time."));
    }

    static double[][] circleAU(double rad) {
        double[][] p = new double[160][];
        for (int i = 0; i < 160; i++) p[i] = v(rad * Math.cos(2 * Math.PI * i / 160), rad * Math.sin(2 * Math.PI * i / 160), 0);
        return p;
    }

    /** The Sun (only part of it fits) and the eight planets at one scale. */
    static void sizesInset(Graphics2D g, Rectangle b) {
        double k = b.height * 1.5 / SUN_DIAM_KM, R = SUN_DIAM_KM * k / 2, cy = b.getCenterY() - 12;
        g.setColor(new Color(255, 224, 150));
        g.fill(new Ellipse2D.Double(b.x + 62 - 2 * R, cy - R, 2 * R, 2 * R));
        g.setFont(LessonStudio.uiFont(Font.BOLD, 11.5f));
        g.setColor(new Color(90, 60, 10));
        g.drawString("Sun", b.x + 14, (float) cy + 4);
        g.setFont(LessonStudio.uiFont(Font.PLAIN, 11f));
        double x = b.x + 90, gap = (b.x + b.width - 26 - x) / 7;
        for (int i = 0; i < 8; i++) {
            double r = Math.max(0.5, DIAM_KM[i] * k / 2), px = x + gap * i;
            g.setColor(PLANET_C[i]);
            g.fill(new Ellipse2D.Double(px - r, cy - r, 2 * r, 2 * r));
            String n = PLANETS[i];
            g.drawString(n, (float) (px - g.getFontMetrics().stringWidth(n) / 2.0), (float) (cy + (i % 2 == 0 ? 36 : 52)));
        }
    }

    void tick(double dt) {
        pulseAge = (pulseAge + dt) % 5.5;                                      // a new pulse every 5.5 s
        walk *= Math.exp(clamp(Math.log(walkTo / walk), -1.1 * dt, 1.1 * dt));
    }

    LessonStudio.LessonDef build() {
        List<LessonStudio.Step> s = new ArrayList<>();

        guided(s);
        return new LessonStudio.LessonDef("Beginner", "How Far Is Light?",
                "The scale of the Solar System and light travel time",
                "Send a pulse of light from the Sun across the real planets' distances, shrink the Solar "
              + "System to a grapefruit Sun, and find out why we see the Sun as it was 8 minutes ago.",
                new Color(255, 236, 160), s, this::tick);
    }
}
