import java.awt.*;
import java.awt.geom.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Lesson: The Sun Wobbles Too (AST221 Days 7 and 8). The Sun's real path about the
 * Solar-System barycentre from the N-body integration, as an astrometrist at 10 pc would see it;
 * its radial-velocity curve for any viewing inclination, and Jupiter's minimum mass from it;
 * real transits of Jupiter and Earth with their light curves; and the binary-star mass relations.
 */
final class WobbleLesson extends LessonKit {

    WobbleLesson(LessonStudio.Host host) { super(host); }

    static final String[] GIANTS = {"Jupiter", "Saturn", "Uranus", "Neptune"};
    static final double SPAN_YR = 30;
    double[][] sunPath;        // the Sun's position about the barycentre (m, world) over ±15 years
    double[][] sunVel;         // ... and velocity (m/s)
    double[] pathT;            // sample times (years from now)
    double t0;
    double incl = 90, azim;    // viewing direction: inclination from the ecliptic pole (°), azimuth (°)
    int transitBody;           // 0 = Jupiter, 1 = Earth
    double[] tn;               // transit observer direction (unit, world)
    double[] lcT, lcF;         // light curve: hours from mid-transit, relative flux
    double tMid;

    void sampleSun() {
        int n = 361;
        t0 = host.simTime();
        sunPath = new double[n][]; sunVel = new double[n][]; pathT = new double[n];
        for (int i = 0; i < n; i++) {
            pathT[i] = -SPAN_YR / 2 + SPAN_YR * i / (n - 1);
            double[] b = host.sunBaryAt(t0 + pathT[i] * YEAR);
            sunPath[i] = pos(b); sunVel[i] = vel(b);
        }
    }

    /** Unit vector toward a distant observer at inclination i from the ecliptic pole. */
    double[] observer() {
        double i = Math.toRadians(incl), a = Math.toRadians(azim);
        return v(Math.sin(i) * Math.cos(a), Math.sin(i) * Math.sin(a), Math.cos(i));
    }
    /** Radial velocity (m/s, + = receding) of a velocity v seen from direction n. */
    static double rv(double[] v, double[] n) { return -dot(v, n); }

    /** Area of overlap of two discs (radii R, r, centres d apart) as a fraction of the first one's area. */
    static double overlap(double R, double r, double d) {
        if (d >= R + r) return 0;
        if (d <= Math.abs(R - r)) return Math.min(R, r) * Math.min(R, r) / (R * R);
        double c1 = Math.acos(clamp((d * d + R * R - r * r) / (2 * d * R), -1, 1));
        double c2 = Math.acos(clamp((d * d + r * r - R * R) / (2 * d * r), -1, 1));
        double k = Math.sqrt(Math.max(0, (-d + R + r) * (d + R - r) * (d - R + r) * (d + R + r)));
        return (R * R * c1 + r * r * c2 - 0.5 * k) / (Math.PI * R * R);
    }

    String tBody() { return transitBody == 0 ? "Jupiter" : "Earth"; }
    double tRadius() { return transitBody == 0 ? 6.9911e7 : 6.371e6; }

    /** Set up a transit seen by an observer along the planet's direction a little later, and its light curve. */
    void setupTransit() {
        // The transit is centred a few seconds of playback ahead: 0.6 d at 2 h/s for Jupiter, 0.2 d at 1 h/s for Earth.
        double lead = transitBody == 0 ? 0.6 * DAY : 0.2 * DAY, half = transitBody == 0 ? 1.5 * DAY : 0.6 * DAY;
        tMid = host.simTime() + lead;
        tn = norm(pos(host.stateAt(tBody(), tMid)));
        int n = 241;
        lcT = new double[n]; lcF = new double[n];
        for (int i = 0; i < n; i++) {
            double t = tMid - half + 2 * half * i / (n - 1);
            lcT[i] = (t - tMid) / 3600;
            lcF[i] = 1 - transitDepthAt(t);
        }
    }
    /** Fraction of the Sun's disc the planet covers at time t, for the transit observer. */
    double transitDepthAt(double t) {
        double[] p = pos(host.stateAt(tBody(), t));
        if (dot(p, tn) <= 0) return 0;                       // behind the Sun
        double[] perp = sub(p, scaleV(tn, dot(p, tn)));
        return overlap(R_SUN, tRadius(), len(perp));
    }

    /** The binary checks are drawn in empty space well away from the Sun: centre (AU) and camera. */
    static final double[] BIN_C = {0, 4, 2};
    // Seen from the side away from the Sun (yaw 180°), so the Sun's glow never sits behind the pair.
    static final double[] BIN_CAM = {BIN_C[0] * AU, BIN_C[1] * AU, 0.75 * AU, 62, 180, BIN_C[2] * AU};

    /**
     * A schematic binary for the checks, orbiting its centre of mass (the cross) once every 6 s of
     * playback. Each star's orbit radius is in proportion to its velocity semi-amplitude K, as for a
     * circular orbit (r = K P / 2π). With {@code darkB} the companion is a faint unseen body and only
     * star A's orbit is drawn (the astrometric binary). Edge-on observers look along −y ("to Earth").
     */
    static void binaryScene(LessonStudio.R3 r, double t, double kA, double kB, boolean darkB) {
        double[] c = BIN_C;
        double scale = 0.42 / Math.max(kA + kB, 1e-9);
        double rA = kA * scale, rB = kB * scale, ph = 2 * Math.PI * t / 6;
        int n = 120;
        double[][] oa = new double[n][], ob = new double[n][];
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            oa[i] = add(c, v(rA * Math.cos(a), rA * Math.sin(a), 0));
            ob[i] = add(c, v(rB * Math.cos(a), rB * Math.sin(a), 0));
        }
        r.polyline(oa, true, alpha(ACCENT, 170), 1.6f, true);
        if (!darkB) r.polyline(ob, true, alpha(ORANGE, 170), 1.6f, true);
        double[] A = add(c, v(rA * Math.cos(ph), rA * Math.sin(ph), 0));
        double[] B = add(c, v(-rB * Math.cos(ph), -rB * Math.sin(ph), 0));
        Color ca = new Color(170, 200, 255), cb = new Color(255, 190, 120);
        r.sphere(A, 0.035, 10, 20, (nx, ny, nz, mu) -> LessonStudio.scale(ca, 0.55 + 0.45 * mu));
        r.label(A, darkB ? "visible star" : "star A", ACCENT, 12f, 0, -18);
        if (darkB) {
            r.dot(B, 3, new Color(90, 90, 110));
            r.label(B, "dark companion", DIM, 11.5f, 70, -12);
        } else {
            r.sphere(B, 0.035, 10, 20, (nx, ny, nz, mu) -> LessonStudio.scale(cb, 0.55 + 0.45 * mu));
            r.label(B, "star B", ORANGE, 12f, 0, -18);
        }
        double k = 0.03;
        r.line(add(c, v(-k, 0, 0)), add(c, v(k, 0, 0)), Color.WHITE, 2f);
        r.line(add(c, v(0, -k, 0)), add(c, v(0, k, 0)), Color.WHITE, 2f);
        if (!darkB) {
            r.arrow(add(c, v(0, -0.32, 0)), add(c, v(0, -0.5, 0)), alpha(INK, 200), 2f);
            r.label(add(c, v(0, -0.5, 0)), "to Earth (edge-on)", INK, 11.5f, 0, 14);
        } else r.label(add(c, v(0, 0, 0)), "centre of mass", INK, 11.5f, -60, 14);
    }

    /** Synthetic double-lined binary for the checks: K_A, K_B (km/s), period (days), systemic velocity. */
    static void binaryInset(Graphics2D g, Rectangle b, double kA, double kB, double gamma) {
        Plot p = new Plot(b, 0, 2, false, -90, 90, false);
        p.axes(g, "phase (orbits)", "v (km/s)", new double[]{0, 1, 2}, new String[]{"0", "1", "2"},
                new double[]{-80, -40, 0, 40, 80}, new String[]{"−80", "−40", "0", "40", "80"});
        int n = 200;
        double[] x = new double[n], ya = new double[n], yb = new double[n];
        for (int i = 0; i < n; i++) {
            x[i] = 2.0 * i / (n - 1);
            ya[i] = gamma + kA * Math.sin(2 * Math.PI * x[i]);
            yb[i] = gamma - kB * Math.sin(2 * Math.PI * x[i]);
        }
        p.hline(g, gamma, alpha(Color.WHITE, 120));
        p.curve(g, x, ya, ACCENT, 2f);
        p.curve(g, x, yb, ORANGE, 2f);
        p.label(g, 0.25, gamma + kA, "star A", ACCENT, -10, -6);
        p.label(g, 0.25, gamma - kB, "star B", ORANGE, -10, 14);
    }

    // ---- AST101: the guided steps ----

    LessonStudio.Step loopStep, shiftStep, dimStep;
    boolean fromAbove;

    /** The Sun's path about the balance point, and the point itself, around the Sun as it is now (solar radii). */
    void sunLoop(LessonStudio.R3 r, boolean cross) {
        double[] now = pos(host.sunBaryAt(host.simTime()));
        double[][] pts = new double[sunPath.length][];
        for (int i = 0; i < pts.length; i++) pts[i] = scaleV(sub(sunPath[i], now), 1 / R_SUN);
        r.polyline(pts, false, alpha(SUN_C, 190), 2.2f, false);
        if (!cross) return;
        double[] b = scaleV(now, -1 / R_SUN);
        r.dot(b, 9, new Color(20, 24, 40), -4);              // seen through the Sun: it is often inside
        r.dot(b, 6, Color.WHITE, -4.1);
        r.labelBelow(b, 0, "balance point", Color.WHITE, 14f);
    }

    double[] watcher() { return fromAbove ? v(0, 0, 1) : v(1, 0, 0); }

    /** Lines the transit up with a distant observer and rewinds to just before it. */
    void transit(int body) {
        transitBody = body;
        setupTransit();
        jumpTo(tMid + 0.8 * lcT[0] * 3600);
        host.setTime(0);
    }
    void runTransit(boolean on) { host.setTime(on ? (transitBody == 0 ? 4 : 1.7) * 3600 : 0); }

    /** The view of an observer very far away along {@code tn}: the real Sun, filling the picture. */
    double[] distantView() {
        return new double[]{0, 0, 1.9 * R_SUN, Math.toDegrees(Math.acos(clamp(tn[2], -1, 1))), Math.toDegrees(Math.atan2(tn[0], tn[1])), 0};
    }
    void silhouette(LessonStudio.R3 r) {
        double[] p = pos(host.state(tBody()));
        if (dot(p, tn) <= 0) return;
        double[] q = add(scaleV(sub(p, scaleV(tn, dot(p, tn))), 1 / R_SUN), scaleV(tn, 1.05));
        Color dark = new Color(20, 24, 36);                  // just visible against the sky before it crosses
        r.sphere(q, tRadius() / R_SUN, 16, 32, (nx, ny, nz, mu) -> dark);
        r.ring(q, transitBody == 0 ? 62 : 14, alpha(ACCENT, 200), 1.6f);
        r.label(q, tBody(), ACCENT, 14f, 0, transitBody == 0 ? 78 : 30);
    }

    /** The star's brightness so far, drawn as the planet crosses. */
    void brightnessInset(Graphics2D g, Rectangle b) {
        double dep = sq(tRadius() / R_SUN), hrs = (host.simTime() - tMid) / 3600;
        Plot p = new Plot(b, lcT[0], -lcT[0], false, 1 - 1.35 * dep, 1 + 0.35 * dep, false);
        p.axes(g, "time", null, new double[0], new String[0],
                new double[]{1, 1 - dep}, new String[]{"100%", String.format(dep > 1e-3 ? "%.0f%%" : "%.2f%%", 100 * (1 - dep))});
        int n = 0;
        while (n < lcT.length && lcT[n] <= hrs) n++;
        if (n < 2) return;
        p.curve(g, java.util.Arrays.copyOf(lcT, n), java.util.Arrays.copyOf(lcF, n), SUN_C, 3f);
    }

    void guided(List<LessonStudio.Step> s) {
        Runnable sun = () -> {
            host.showOnly(null); host.setOrbits(false, false); host.setTime(0);
            host.setBarycentric(true);
            sampleSun();
        };
        loopStep = step("Does the Sun stay still?", """
                The Sun's gravity pulls on Jupiter. **Jupiter pulls back just as hard.** The orange arrow points toward
                Jupiter, far outside this picture.
                """)
                .was("The Sun orbits too")
                .predict("The Sun is 1,000 times heavier than Jupiter. What does it do?", 1,
                        "It moves in a small loop. Jupiter and the Sun both circle a shared balance point, the {k:centre of mass}.",
                        () -> host.setTime(YEAR),
                        "It stays perfectly still", "It moves in a small loop", "It circles Jupiter")
                .tryIt("Play a few decades. Compare the size of the Sun's loop with the size of the Sun.")
                .key("Planets tug on their stars. The heavy star moves only a little, but it **wobbles** around the balance point.")
                .more("""
                        This is the Sun's real path, worked out from the pull of every planet. Jupiter does most of the
                        work, with a loop every 12 years. Saturn makes the loops uneven.

                        The balance point is sometimes inside the Sun and sometimes just outside it.

                        A hammer thrower does the same thing. To swing a heavy ball around, they have to lean back and
                        turn in a small circle themselves.
                        """)
                .maths("""
                        $ Sun's mass × Sun's distance = Jupiter's mass × Jupiter's distance

                        Jupiter is 778 million km out and 1,047 times lighter than the Sun:

                        778 million / 1,047 = **743,000 km**. The Sun's radius is 696,000 km.
                        """)
                .unit(R_SUN)
                .cam(() -> new double[]{0, 0, 3.2 * R_SUN, 14, 0})
                .enter(sun)
                .controls(c -> c.play("Play", "Pause", () -> host.timeScale() > 0, on -> host.setTime(on ? YEAR : 0)))
                .scene((r, hud, t) -> {
                    host.setBarycentric(true);
                    if (Math.abs(host.simTime() - t0) > 14 * YEAR) sampleSun();
                    boolean told = !loopStep.predict.open();
                    if (told) sunLoop(r, true);
                    double[] j = norm(pos(host.state("Jupiter")));
                    r.arrow(scaleV(j, 1.12), scaleV(j, 2), ORANGE, 3.4f);
                    r.label(scaleV(j, 2.28), "to Jupiter", ORANGE, 14f, 0, 0);
                    hud.title("The Sun", SUN_C);
                    hud.row("date", month(host.simTime()));
                    double[] b = host.sunBaryAt(host.simTime());
                    if (told) hud.row("from the balance point", String.format("%,.0f km", Math.round(len(pos(b)) / 1e6) * 1000.0), SUN_C);
                    if (told) hud.row("speed of its wobble", String.format("%.0f km/h", len(vel(b)) * 3.6));
                });

        shiftStep = step("How can we find a planet we can't see?", """
                Imagine watching our Sun from another star. Jupiter is far too faint to see. But the Sun
                wobbles, so it moves **toward** you and then **away** again.
                """)
                .was("Radial velocity: the Doppler wobble")
                .predict("When a star moves toward you, what happens to its light?", 0,
                        "Its waves are squeezed closer together, so its light shifts toward blue. Moving away stretches them toward red.",
                        () -> host.setTime(YEAR),
                        "It shifts a little toward blue", "It shifts a little toward red", "It doesn't change")
                .tryIt("Watch the lines slide. Then look from above, so the Sun never moves toward you. What changes?")
                .key("A star whose light shifts to **blue, then red, over and over**, is being tugged by a planet we can't see.")
                .more("""
                        This is the {k:Doppler effect}. You hear it when an ambulance passes: the siren sounds higher as it
                        comes toward you and lower as it goes away.

                        Jupiter makes the Sun move at about 45 km/h, as fast as a racing cyclist. Astronomers can measure
                        that from many light years away!

                        The first planet found around a Sun-like star, **51 Pegasi b**, was found this way in 1995. It won a
                        Nobel Prize in 2019.
                        """)
                .maths("""
                        $ shift / wavelength = star's speed / speed of light

                        For the Sun, 12.5 m/s / 300,000,000 m/s = 0.00000004. A red line at 656 nm moves by only
                        0.00003 nm.
                        """)
                .unit(R_SUN)
                .cam(() -> fromAbove ? new double[]{0, 0, 3.4 * R_SUN, 68, 0, 1.3 * R_SUN} : new double[]{1.6 * R_SUN, 0, 3.4 * R_SUN, 40, 0})
                .enter(() -> { sun.run(); fromAbove = false; })
                .controls(c -> {
                    c.choices("Watch the Sun from", new String[]{"The side", "Above"}, () -> fromAbove ? 1 : 0, k -> fromAbove = k == 1);
                    c.play("Play", "Pause", () -> host.timeScale() > 0, on -> host.setTime(on ? YEAR : 0));
                })
                .scene((r, hud, t) -> {
                    host.setBarycentric(true);
                    if (Math.abs(host.simTime() - t0) > 14 * YEAR) sampleSun();
                    boolean told = !shiftStep.predict.open();
                    double[] vv = vel(host.sunBaryAt(host.simTime())), n = watcher();
                    double away = rv(vv, n), k = told ? clamp(away / 13, -1, 1) : 0;
                    Color tint = k < 0 ? LessonStudio.mix(Color.WHITE, new Color(90, 150, 255), -k) : LessonStudio.mix(Color.WHITE, new Color(255, 90, 70), k);
                    sunLoop(r, false);
                    r.arrow(scaleV(norm(vv), 1.05), scaleV(norm(vv), 1.75), GREEN, 3.4f);
                    r.label(scaleV(norm(vv), 1.95), "motion", GREEN, 14f, 0, -20);
                    // The light on its way to the observer: closer waves when the Sun approaches (hugely exaggerated).
                    double[] w = fromAbove ? v(1, 0, 0) : v(0, 0, 1);
                    int m = 260;
                    double[][] q = new double[m + 1][];
                    double wl = 0.34 * (1 + 0.42 * k);
                    for (int i = 0; i <= m; i++) {
                        double x = 1.15 + 2.55 * i / m;
                        q[i] = add(scaleV(n, x), scaleV(w, 0.15 * Math.sin(2 * Math.PI * ((x - 1.15) / wl - 1.4 * t))));
                    }
                    r.polyline(q, false, tint, 3f, false);
                    r.label(scaleV(n, 4.0), "to you", ACCENT, 14f, 0, 0);
                    hud.title("The Sun, seen from another star", SUN_C);
                    hud.row("the Sun is moving", Math.abs(away) < 2 ? "neither closer nor away" : away < 0 ? "toward you" : "away from you", told ? tint : INK);
                    hud.row("speed toward or away", String.format("%.0f km/h", Math.abs(away) * 3.6));
                    if (told) hud.inset("Lines in the Sun's light", 340, 132, (g, b) -> {
                        double h = (b.height - 44) / 2.0;
                        double[] at = new double[4], one = {0.95, 0.95, 0.95, 0.95};
                        for (int i = 0; i < 4; i++) at[i] = MagnitudeLesson.BALMER[i] + 11 * k;
                        g.setFont(LessonStudio.uiFont(Font.BOLD, 12f));
                        g.setColor(SUN_C);
                        g.drawString("now", b.x + 6, b.y + 12);
                        spectrum(g, new Rectangle2D.Double(b.x + 6, b.y + 16, b.width - 12, h), at, one);
                        g.setColor(DIM);
                        g.drawString("a star standing still", b.x + 6, (float) (b.y + 34 + h));
                        spectrum(g, new Rectangle2D.Double(b.x + 6, b.y + 38 + h, b.width - 12, h), MagnitudeLesson.BALMER, one);
                    });
                    hud.note("The colour shift is hugely exaggerated. The real one is far too small to see by eye.");
                });

        dimStep = step("What if a planet crosses its star?", """
                You are looking at our Sun from very far away, exactly along Jupiter's orbit. **Jupiter** is about to
                pass in front. It is drawn at its true size compared with the Sun.
                """)
                .was("Transits and eclipses")
                .predict("How much of the Sun's light will Jupiter block?", 0,
                        "Only about **1%**. Jupiter is 10 times narrower than the Sun, so it covers 1/10 × 1/10 = 1/100 of it.",
                        () -> { transit(transitBody); runTransit(true); },
                        "About 1%", "About 10%", "About 50%")
                .tryIt("Now send **Earth** across. How big is its dip? Read the numbers on the chart.")
                .key("When a planet passes in front of its star, the star dims a little. This is a {k:transit}. **Bigger planets block more light.**")
                .more("""
                        Most of the planets we know around other stars were found this way, many of them by the **Kepler**
                        space telescope. It watched 150,000 stars at once for tiny dips.

                        If the dip comes back at regular times, it is a planet. The time between dips is the planet's year.

                        Most planets never pass in front of their star as seen from here. Their orbits are tilted the
                        wrong way.
                        """)
                .maths("""
                        $ light blocked = (planet's width / star's width)²

                        **Jupiter:** (1 / 10)² = 1%. **Earth:** (1 / 109)² = 0.008%.
                        """)
                .unit(R_SUN)
                .cam(this::distantView)
                .enter(() -> { host.showOnly(null); host.setOrbits(false, false); host.setTime(0); transit(0); })
                .controls(c -> {
                    c.choices("Send across", new String[]{"Jupiter", "Earth"}, () -> transitBody, k -> { transit(k); runTransit(true); });
                    c.play("Play", "Pause", () -> host.timeScale() > 0, this::runTransit);
                })
                .scene((r, hud, t) -> {
                    boolean told = !dimStep.predict.open();
                    if (host.timeScale() > 0 && !host.gliding() && host.simTime() > tMid - lcT[0] * 3600) { transit(transitBody); runTransit(true); }
                    silhouette(r);
                    double depth = transitDepthAt(host.simTime());
                    hud.title("The Sun from far away", SUN_C);
                    hud.row("planet", tBody());
                    hud.row("light blocked", told ? depth == 0 ? "none" : String.format(transitBody == 0 ? "%.1f%%" : "%.3f%%", 100 * depth) : "?", SUN_C);
                    hud.row("time to cross", transitBody == 0 ? "about 30 hours" : "about 13 hours");
                    if (told) hud.inset("The Sun's brightness", 380, 200, this::brightnessInset);
                });

        Color big = new Color(170, 200, 255), small = new Color(255, 190, 120);
        ast101(s, loopStep, shiftStep, dimStep,
                step("Check: which star is heavier?", """
                        Two stars circle their balance point (the cross). **Star A** makes a small circle. **Star B** makes a
                        circle twice as big.
                        """)
                .reviews("Does the Sun stay still?")
                .unit(AU)
                .cam(() -> new double[]{BIN_C[0] * AU, BIN_C[1] * AU, 0.6 * AU, 42, 180, BIN_C[2] * AU})
                .enter(() -> { host.showOnly(null); host.setOrbits(false, false); host.setTime(0); })
                .quiz("Which star is heavier?", 0,
                      "The heavier one moves less, like a heavy child near the middle of a seesaw. Star A's circle is half as big, "
                    + "so it is twice as heavy.",
                      "Star A", "Star B", "They weigh the same")
                .why(null,
                     "Think of the Sun and Jupiter. Which one makes the small circle?",
                     "Two equal stars would make circles of the same size.")
                .scene((r, hud, t) -> {
                    double a = 2 * Math.PI * t / 9;
                    for (int k = 0; k < 2; k++) {
                        double q = k == 0 ? 0.17 : 0.34, sg = k == 0 ? 1 : -1;
                        Color col = k == 0 ? big : small;
                        double[][] ring = new double[120][];
                        for (int i = 0; i < 120; i++) ring[i] = add(BIN_C, v(q * Math.cos(2 * Math.PI * i / 120), q * Math.sin(2 * Math.PI * i / 120), 0));
                        r.polyline(ring, true, alpha(col, 190), 2f, false);
                        double[] p = add(BIN_C, v(sg * q * Math.cos(a), sg * q * Math.sin(a), 0));
                        r.glow(p, 0.09, alpha(col, 110), 0.2);
                        r.sphere(p, 0.045, 20, 40, (nx, ny, nz, mu) -> LessonStudio.scale(col, 0.55 + 0.45 * mu));
                        r.labelBelow(p, 0.045, k == 0 ? "star A" : "star B", col, 14f);
                    }
                    double k = 0.025;
                    r.line(add(BIN_C, v(-k, 0, 0)), add(BIN_C, v(k, 0, 0)), Color.WHITE, 2.6f);
                    r.line(add(BIN_C, v(0, -k, 0)), add(BIN_C, v(0, k, 0)), Color.WHITE, 2.6f);
                }),

                step("Check: a star that blinks", """
                        A star gets **1% dimmer** for a few hours. It happens again every **3 days**, always the same.
                        """)
                .reviews("What if a planet crosses its star?")
                .unit(R_SUN)
                .cam(this::distantView)
                .enter(() -> { host.showOnly(null); host.setOrbits(false, false); host.setTime(0); transit(0); jumpTo(tMid - 6 * 3600); })
                .quiz("What is the most likely reason?", 1,
                      "A planet passes in front of it once every orbit. Its year is only 3 days long, so it must be very close to its star.",
                      "The star wobbles", "A planet as big as Jupiter crosses it every 3 days", "The star is running out of fuel")
                .why("A wobble shifts the star's **colours**. It doesn't make regular dips in its brightness.",
                     null,
                     "Stars run out of fuel over millions or billions of years, not every 3 days.")
                .scene((r, hud, t) -> {
                    double day = (t * 0.6) % 9;
                    double[] ax = norm(cross(v(0, 0, 1), tn));
                    double x = 24 * ((day % 3) - 1.5) / 3;
                    if (Math.abs(x) < 3) {
                        double[] q = add(scaleV(ax, x), scaleV(tn, 1.05));
                        r.sphere(q, 0.1, 16, 32, (nx, ny, nz, mu) -> new Color(6, 6, 10));
                    }
                    hud.inset("The star's brightness", 380, 170, (g, b) -> {
                        Plot p = new Plot(b, 0, 9, false, 0.985, 1.004, false);
                        p.axes(g, "days", null, new double[]{0, 3, 6, 9}, new String[]{"0", "3", "6", "9"}, new double[]{1, 0.99}, new String[]{"100%", "99%"});
                        int n = 900;
                        double[] xs = new double[n], ys = new double[n];
                        for (int i = 0; i < n; i++) {
                            xs[i] = 9.0 * i / (n - 1);
                            ys[i] = 1 - overlap(1, 0.1, Math.abs(24 * ((xs[i] % 3) - 1.5) / 3));
                        }
                        p.curve(g, xs, ys, SUN_C, 2.4f);
                        p.vline(g, day, alpha(Color.WHITE, 170));
                    });
                }));

        ast101(s, dimStep.exam("Finding another Earth", """
                        Jupiter is about 10 times narrower than the Sun, and it blocks about 1% of the Sun's light. Earth
                        is about **100 times** narrower than the Sun.
                        """, () -> transit(1), () -> { transit(1); runTransit(true); })
                .quiz("How much of the Sun's light does Earth block?", 3,
                      "It covers 1/100 of the Sun's width and 1/100 of its height: 1/10,000 of its light, or 0.01%. That is why planets like Earth are so hard to find.",
                      "About 10%", "About 1%", "About 0.1%", "About 0.01%")
                .why("That is more than Jupiter blocks, and Earth is much smaller.",
                     "That is what Jupiter blocks. Earth is 10 times narrower than Jupiter.",
                     "Remember both directions: Earth is 10 times narrower than Jupiter **and** 10 times less high.",
                     null));
    }

    LessonStudio.LessonDef build() {
        List<LessonStudio.Step> s = new ArrayList<>();

        s.add(step("The Sun orbits too", """
                Newton's third law: if the Sun pulls Jupiter, Jupiter pulls the Sun. Both orbit their
                common {k:centre of mass}, and with all the planets, the Sun circles the
                {k:Solar-System barycentre} (the white cross).

                This is the Sun's real path over 30 years, from the simulation's N-body integration.
                Jupiter dominates: it has a thousandth of the Sun's mass at 5.2 AU, which puts the
                barycentre about 1.07 solar radii from the Sun's centre, **just outside its
                surface**. Saturn's pull bends the 12-year loop into a pattern that repeats every
                20 years.

                > The view is drawn around the barycentre, so the Sun itself moves.
                """)
                .unit(R_SUN)
                .cam(() -> new double[]{0, 0, 3.2 * R_SUN, 8, 0})
                .enter(() -> {
                    host.showOnly(null); host.setOrbits(false, false); host.setTime(YEAR);
                    host.setBarycentric(true);
                    sampleSun();
                })
                .controls(c -> timeSlider(c, "years", YEAR, 3))
                .scene((r, hud, t) -> {
                    host.setBarycentric(true);
                    double[] now = pos(host.sunBaryAt(host.simTime()));
                    double[][] pts = new double[sunPath.length][];
                    for (int i = 0; i < pts.length; i++) pts[i] = scaleV(sub(sunPath[i], now), 1 / R_SUN);
                    r.polyline(pts, false, alpha(SUN_C, 170), 1.6f, false);
                    double[] ssb = scaleV(now, -1 / R_SUN);
                    double c = 0.12;
                    r.line(add(ssb, v(-c, 0, 0)), add(ssb, v(c, 0, 0)), Color.WHITE, 2.2f);
                    r.line(add(ssb, v(0, -c, 0)), add(ssb, v(0, c, 0)), Color.WHITE, 2.2f);
                    r.label(ssb, "barycentre", INK, 12f, 0, 18);
                    double d = len(now);
                    hud.title("The Sun's reflex orbit", SUN_C);
                    hud.row("date", host.dateString());
                    hud.row("Sun's centre to barycentre", String.format("%.2f solar radii  (%,.0f km)", d / R_SUN, d / 1e3), SUN_C);
                    hud.row("Sun's speed about it", String.format("%.1f m/s", len(vel(host.sunBaryAt(host.simTime())))));
                    hud.gap();
                    double gmS = host.gm("Sun");
                    for (String gnt : GIANTS) {
                        double lever = host.gm(gnt) / gmS * len(pos(host.state(gnt)));
                        hud.row(gnt + "'s lever  (m / M) r", String.format("%.2f solar radii", lever / R_SUN));
                    }
                    hud.formula("M(Sun) r(Sun) = Σ m r");
                }));

        s.add(step("Astrometry: the wobble from 10 parsecs", """
                Could astronomers on another star see the Sun wobble? From 10 pc, looking down on the
                Solar System, the Sun's path would span about **1 milliarcsecond**: one solar radius
                at 10 pc is 0.47 mas.

                A star that wobbles on the sky with no visible partner is an {k:astrometric binary}.
                Its period and the size of its orbit (the angle times the distance) give the mass
                through Kepler's third law. Gaia, with precisions of tens of µas for bright stars,
                is finding thousands, including giant planets around nearby stars.

                > The inset is the Sun's track as seen face-on from 10 pc over the 30 years.
                """)
                .unit(R_SUN)
                .cam(() -> new double[]{0, 0, 3.2 * R_SUN, 8, 0})
                .enter(() -> {
                    host.showOnly(null); host.setOrbits(false, false); host.setTime(YEAR);
                    host.setBarycentric(true);
                    if (sunPath == null) sampleSun();
                })
                .controls(c -> timeSlider(c, "years", YEAR, 3))
                .scene((r, hud, t) -> {
                    host.setBarycentric(true);
                    double[] now = pos(host.sunBaryAt(host.simTime()));
                    double[][] pts = new double[sunPath.length][];
                    for (int i = 0; i < pts.length; i++) pts[i] = scaleV(sub(sunPath[i], now), 1 / R_SUN);
                    r.polyline(pts, false, alpha(SUN_C, 170), 1.6f, false);
                    double masPerM = 1 / (10 * PC) / ARCSEC * 1e3;
                    hud.title("Seen from 10 pc", SUN_C);
                    hud.row("Sun's offset now", String.format("%.2f mas", len(now) * masPerM), SUN_C);
                    hud.row("one solar radius at 10 pc", String.format("%.2f mas", R_SUN * masPerM));
                    hud.row("Gaia's precision (bright stars)", "≈ 0.01–0.1 mas", GREEN);
                    hud.formula("angle = size / distance");
                    hud.inset("The Sun from 10 pc (mas)", 230, 230, (g, b) -> {
                        double cx = b.getCenterX(), cy = b.getCenterY(), sc = (b.width / 2.0 - 14) / 1.2;
                        g.setColor(new Color(255, 255, 255, 40));
                        g.draw(new Line2D.Double(b.x + 4, cy, b.getMaxX() - 4, cy));
                        g.draw(new Line2D.Double(cx, b.y + 4, cx, b.getMaxY() - 4));
                        Path2D.Double p = new Path2D.Double();
                        for (int i = 0; i < sunPath.length; i++) {
                            double x = cx + sunPath[i][0] * masPerM * sc, y = cy - sunPath[i][1] * masPerM * sc;
                            if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
                        }
                        g.setColor(SUN_C);
                        g.setStroke(new BasicStroke(1.5f));
                        g.draw(p);
                        g.setColor(Color.WHITE);
                        g.fill(new Ellipse2D.Double(cx + now[0] * masPerM * sc - 4, cy - now[1] * masPerM * sc - 4, 8, 8));
                        g.setColor(DIM);
                        g.setFont(LessonStudio.uiFont(Font.PLAIN, 10.5f));
                        g.draw(new Line2D.Double(b.x + 8, b.getMaxY() - 8, b.x + 8 + 0.5 * sc, b.getMaxY() - 8));
                        g.drawString("0.5 mas", b.x + 10 + (float) (0.5 * sc), (float) b.getMaxY() - 4);
                    });
                }));

        s.add(step("Radial velocity: the Doppler wobble", """
                Far more planets have been found another way. As the Sun swings around the
                barycentre, it moves toward and away from a distant observer. Its light is
                {k:Doppler shifted}:

                $ Δλ / λ = v(r) / c

                where v(r) is the velocity along the line of sight. The inset is the Sun's real
                radial-velocity curve. Jupiter makes a 12-year swing of **±12.5 m/s** (a shift of
                0.00003 nm in Hα!). Saturn adds a smaller 30-year one.

                Only motion along the line of sight shows. Tilt the observer toward the pole of the
                orbits and the swing shrinks by sin i. Seen pole-on (i = 0°) there is no Doppler
                signal at all.

                > The green arrow is the Sun's velocity (greatly enlarged); the dashed line points to
                the observer.
                """)
                .unit(R_SUN)
                .cam(() -> new double[]{0, 0, 3.6 * R_SUN, 55, 0})
                .enter(() -> {
                    host.showOnly(null); host.setOrbits(false, false); host.setTime(0.5 * YEAR);
                    host.setBarycentric(true);
                    if (sunPath == null) sampleSun();
                })
                .controls(c -> {
                    c.slider("Inclination i", 0, 90, () -> incl, x -> incl = x, x -> String.format("%.0f°%s", x, x > 89.5 ? "  (edge-on)" : x < 0.5 ? "  (pole-on)" : ""));
                    c.slider("Observer's direction", 0, 360, () -> azim, x -> azim = x, x -> String.format("%.0f°", x));
                    timeSlider(c, "years", YEAR, 2);
                })
                .scene((r, hud, t) -> {
                    host.setBarycentric(true);
                    double[] b = host.sunBaryAt(host.simTime()), n = observer(), vv = vel(b);
                    double[] tip = scaleV(norm(vv), 1.2 + 0.1 * len(vv));      // starts at the limb so it is never hidden
                    r.arrow(scaleV(norm(vv), 1.0), tip, GREEN, 3f);
                    r.label(tip, String.format("%.1f m/s", len(vv)), GREEN, 12f, 0, -14);
                    r.line(v(0, 0, 0), scaleV(n, 3), alpha(ACCENT, 200), 1.6f, true);
                    r.label(scaleV(n, 3), "to the observer", ACCENT, 12f, 0, -14);
                    double[] jv = vel(host.state("Jupiter")), sv = vel(host.state("Saturn"));
                    double gs = host.gm("Sun");
                    double kJ = host.gm("Jupiter") / gs * len(jv), kS = host.gm("Saturn") / gs * len(sv);
                    double si = Math.sin(Math.toRadians(incl));
                    hud.title("Radial velocity of the Sun", ACCENT);
                    hud.row("radial velocity now", signed("%+.2f m/s", rv(vv, n)), ACCENT);
                    hud.row("Jupiter's share  K(J)", String.format("%.2f m/s × sin i = %.2f m/s", kJ, kJ * si));
                    hud.row("Saturn's share  K(S)", String.format("%.2f m/s × sin i = %.2f m/s", kS, kS * si));
                    hud.row("Hα shift for Jupiter's K", String.format("%.1e nm", 656.28 * kJ * si / C));
                    hud.formula("Δλ / λ = v(r) / c");
                    double now = (host.simTime() - t0) / YEAR;
                    hud.inset("The Sun's radial velocity (m/s)", 260, 180, (g, bx) -> {
                        Plot p = new Plot(bx, -SPAN_YR / 2, SPAN_YR / 2, false, -18, 18, false);
                        p.axes(g, "years from now", null, new double[]{-15, -10, -5, 0, 5, 10, 15}, new String[]{"−15", "−10", "−5", "0", "5", "10", "15"},
                                new double[]{-15, -10, -5, 0, 5, 10, 15}, new String[]{"−15", "−10", "−5", "0", "5", "10", "15"});
                        double[] ys = new double[sunVel.length];
                        for (int i = 0; i < ys.length; i++) ys[i] = rv(sunVel[i], n);
                        p.curve(g, pathT, ys, ACCENT, 2f);
                        if (now >= -SPAN_YR / 2 && now <= SPAN_YR / 2) p.vline(g, now, alpha(Color.WHITE, 150));
                    });
                }));

        s.add(step("Weighing a planet from the wobble", """
                For a planet of mass m on a circular orbit of period P around a star of mass M,
                momentum balance (M v(star) = m v(planet)) and Kepler's third law give

                $ m sin i = K × (P M² / 2πG)^⅓

                where K is the star's velocity semi-amplitude. Put in Jupiter's K = 12.5 m/s and
                P = 11.86 years and out comes 1.9 × 10²⁷ kg: **Jupiter's mass**. That is how the first
                planet around a Sun-like star, 51 Pegasi b, was weighed in 1995 (K = 56 m/s, P = 4.2
                days, m sin i = 0.46 Jupiter masses).

                Because only sin i is known, the result is a **minimum mass** unless the orbit's
                tilt is known, for example from a transit (next).
                """)
                .unit(R_SUN)
                .cam(() -> new double[]{0, 0, 3.6 * R_SUN, 55, 0})
                .enter(() -> {
                    host.showOnly(null); host.setOrbits(false, false); host.setTime(0.5 * YEAR);
                    host.setBarycentric(true);
                    if (sunPath == null) sampleSun();
                })
                .controls(c -> c.slider("Inclination i", 1, 90, () -> incl, x -> incl = x, x -> String.format("%.0f°", x)))
                .scene((r, hud, t) -> {
                    host.setBarycentric(true);
                    double gs = host.gm("Sun"), Msun = gs / G;
                    double kJ = host.gm("Jupiter") / gs * len(vel(host.state("Jupiter")));
                    double si = Math.sin(Math.toRadians(incl)), K = kJ * si, P = 11.862615 * YEAR;
                    double msini = K * Math.cbrt(P * Msun * Msun / (2 * Math.PI * G));
                    double mJ = host.gm("Jupiter") / G;
                    hud.title("Minimum mass from K and P", ACCENT);
                    hud.row("measured K (= 12.5 m/s × sin i)", String.format("%.2f m/s", K), ACCENT);
                    hud.row("period P", "11.86 years");
                    hud.row("m sin i", sci(msini, 2) + " kg", SUN_C);
                    hud.row("inferred if you assume i = 90°", String.format("%.2f Jupiter masses", msini / mJ));
                    hud.row("true mass", String.format("1.00 Jupiter mass  (i = %.0f°)", incl));
                    hud.formula("m sin i = K (P M² / 2πG)^⅓");
                }));

        s.add(step("Transits and eclipses", """
                If the orbit is seen almost exactly edge-on, the planet passes in front of its star
                once per orbit: a {k:transit}. The star dims by the fraction of its disc that is
                covered,

                $ depth = (R(planet) / R(star))²

                The observer here sits far away, exactly in line with the planet's real orbit at that
                moment. Jupiter blocks **1%** of the Sun for about 30 hours; Earth only 0.008% for 13
                hours, which is why Earth-size planets need space telescopes like Kepler and TESS.

                For two stars ({k:eclipsing binaries}) there are two dips per orbit, and the deeper one
                is when the **hotter** star is hidden.

                > Time runs at a couple of hours per second. Watch the inset.
                """)
                .unit(AU)
                .cam(() -> transitBody == 0 ? new double[]{tn[0] * 2.6 * AU, tn[1] * 2.6 * AU, 4 * AU, 50, 0, tn[2] * 2.6 * AU}
                                            : new double[]{tn[0] * 0.5 * AU, tn[1] * 0.5 * AU, 1.0 * AU, 50, 0, tn[2] * 0.5 * AU})
                .enter(() -> {
                    host.showOnly(null, "Jupiter", "Earth"); host.setOrbits(true, true);
                    setupTransit();
                    host.setTime(transitBody == 0 ? 2 * 3600 : 3600);
                })
                .controls(c -> c.choices("Transiting planet", new String[]{"Jupiter", "Earth"}, () -> transitBody, k -> {
                    transitBody = k; setupTransit(); host.setTime(k == 0 ? 2 * 3600 : 3600);
                }))
                .scene((r, hud, t) -> {
                    double far = transitBody == 0 ? 7 : 1.6;
                    r.line(v(0, 0, 0), scaleV(tn, far), alpha(ACCENT, 200), 1.6f, true);
                    r.label(scaleV(tn, far), "to the distant observer", ACCENT, 12f, 0, -14);
                    double depth = transitDepthAt(host.simTime());
                    double hrs = (host.simTime() - tMid) / 3600;
                    hud.title("Transit of " + tBody(), SUN_C);
                    hud.row("hours from mid-transit", signed("%+.1f", hrs));
                    hud.row("Sun's light blocked now", String.format("%.4f%%", 100 * depth), SUN_C);
                    hud.row("expected depth (R / R(Sun))²", String.format("%.4f%%", 100 * sq(tRadius() / R_SUN)));
                    hud.formula("depth = (R(planet) / R(star))²");
                    hud.inset("What the observer sees", 270, 250, (g, b) -> {
                        // The Sun's disc with the planet's silhouette, to scale.
                        double cx = b.getCenterX(), cy = b.y + 62, R = 54;
                        g.setPaint(new RadialGradientPaint(new Point2D.Double(cx, cy), (float) R, new float[]{0f, 0.85f, 1f},
                                new Color[]{new Color(255, 245, 220), new Color(255, 215, 140), new Color(225, 150, 70)}));
                        g.fill(new Ellipse2D.Double(cx - R, cy - R, 2 * R, 2 * R));
                        double[] pp = pos(host.state(tBody()));
                        if (dot(pp, tn) > 0) {
                            double[] perp = sub(pp, scaleV(tn, dot(pp, tn)));
                            double[] up = v(0, 0, 1), ax = norm(cross(up, tn)), ay = cross(tn, ax);
                            double px = cx + dot(perp, ax) / R_SUN * R, py = cy - dot(perp, ay) / R_SUN * R;
                            double pr = Math.max(0.7, tRadius() / R_SUN * R);
                            g.setColor(new Color(10, 10, 16));
                            g.fill(new Ellipse2D.Double(px - pr, py - pr, 2 * pr, 2 * pr));
                        }
                        Rectangle lc = new Rectangle(b.x, b.y + 124, b.width, b.height - 124);
                        double dep = sq(tRadius() / R_SUN);
                        Plot p = new Plot(lc, lcT[0], lcT[lcT.length - 1], false, 1 - 1.4 * dep, 1 + 0.3 * dep, false);
                        p.axes(g, "hours", null, new double[]{lcT[0] / 2, 0, -lcT[0] / 2}, new String[]{signed("%.0f", lcT[0] / 2), "0", String.format("%.0f", -lcT[0] / 2)},
                                new double[]{1, 1 - dep}, new String[]{"100%", String.format("%.3g%%", 100 * (1 - dep))});
                        p.curve(g, lcT, lcF, SUN_C, 2f);
                        if (hrs >= lcT[0] && hrs <= lcT[lcT.length - 1]) p.vline(g, hrs, alpha(Color.WHITE, 160));
                    });
                }));

        s.add(step("Check: which star is heavier?", """
                A double-lined spectroscopic binary: both stars' lines are seen, and their radial
                velocities trace the two curves in the inset (an edge-on orbit). Star A swings by
                **±30 km/s**, star B by **±60 km/s**.
                """)
                .unit(AU)
                .cam(() -> BIN_CAM)
                .enter(() -> { host.showOnly(null); host.setOrbits(false, false); host.setTime(0); })
                .quiz("Which star is more massive, and by how much?", 0,
                      "Both stars orbit the centre of mass in the same period, so M(A) v(A) = M(B) v(B): the "
                    + "heavier star moves slower. M(A) / M(B) = K(B) / K(A) = 60 / 30 = 2. Inclination does not "
                    + "matter for the ratio, since sin i cancels.",
                      "Star A, twice as massive", "Star B, twice as massive", "Star A, four times as massive", "They are equal")
                .why(null,
                     "The heavier star sits closer to the centre of mass and moves more slowly, like the heavier child on a seesaw. Which star swings by less?",
                     "The balance is M(A) v(A) = M(B) v(B): the speeds enter as a plain ratio, not squared.",
                     "Equal masses would swing by equal amounts, but these curves swing by ±30 and ±60 km/s.")
                .scene((r, hud, t) -> {
                    binaryScene(r, t, 30, 60, false);
                    hud.inset("Radial velocities", 260, 180, (g, b) -> binaryInset(g, b, 30, 60, 0));
                }));

        s.add(step("Check: an offset curve", """
                Another binary. Its two velocity curves swing about **+20 km/s** instead of zero.
                """)
                .unit(AU)
                .cam(() -> BIN_CAM)
                .enter(() -> { host.showOnly(null); host.setOrbits(false, false); host.setTime(0); })
                .quiz("Why is the zero point not zero?", 2,
                      "The pair as a whole is moving away from us at 20 km/s: that is the radial velocity of its "
                    + "centre of mass (the systemic velocity), added to both orbital curves.",
                      "One star is more massive", "The orbit is eccentric", "The whole system is moving away from us",
                      "The orbit is tilted to our line of sight")
                .why("Unequal masses give the two curves different sizes. They don't move the centre both curves swing about.",
                     "An eccentric orbit makes the curves lopsided instead of sine waves, and would shift the two stars' curves in opposite directions. Here both swing about the same +20 km/s.",
                     null,
                     "A tilt scales both curves by sin i, making them smaller. It doesn't move their centre.")
                .scene((r, hud, t) -> {
                    binaryScene(r, t, 30, 45, false);
                    hud.inset("Radial velocities", 260, 180, (g, b) -> binaryInset(g, b, 30, 45, 20));
                }));

        s.add(step("Check: an astrometric binary", """
                A face-on, circular astrometric binary **10 pc** away. The visible star moves in a circle
                of radius **0.3″** about the centre of mass of the pair (assume the companion is dark and
                far less massive, so this is the size of the orbit), with a period of **3 years**.
                """)
                .unit(AU)
                .cam(() -> BIN_CAM)
                .enter(() -> { host.showOnly(null); host.setOrbits(false, false); host.setTime(0); })
                .quiz("What is the total mass of the system?", 1,
                      "The orbit's size is a = 0.3″ × 10 pc = 3 AU (angle in arcseconds times distance in parsecs "
                    + "gives AU). Kepler III in solar units: M = a³ / P² = 27 / 9 = 3 solar masses.",
                      "1 solar mass", "3 solar masses", "9 solar masses", "27 solar masses")
                .why("First turn the angle into a size: a in AU = angle in arcseconds × distance in parsecs. Then use M = a³ / P².",
                     null,
                     "Check Kepler's third law, M = a³ / P²: is the period squared?",
                     "27 is a³ on its own. Kepler's third law divides by the period squared: M = a³ / P².")
                .scene((r, hud, t) -> binaryScene(r, t, 1, 0.08, true)));

        guided(s);
        return new LessonStudio.LessonDef("Advanced", "The Sun Wobbles Too",
                "Centre of mass, astrometric and spectroscopic binaries, transits",
                "Follow the Sun's real orbit about the Solar-System barycentre, measure its Doppler "
              + "wobble from any angle and weigh Jupiter with it, then watch Jupiter and Earth transit "
              + "the Sun for a distant observer.",
                new Color(255, 110, 110), s, _ -> { });
    }
}
