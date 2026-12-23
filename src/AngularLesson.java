import java.awt.*;
import java.awt.geom.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Lesson: How Big Does It Look? (AST221 Days 2 and 4). Angular size and the small-angle
 * approximation on the real 2024 total eclipse, the thin wedge a radian-sized idea makes at the
 * Moon, the Sun's solid angle as seen from each planet, and how tiny a planet's disc is.
 */
final class AngularLesson extends LessonKit {

    AngularLesson(LessonStudio.Host host) { super(host); }

    static final String[] WORLDS = {"Mercury", "Venus", "Earth", "Mars", "Jupiter", "Saturn", "Uranus", "Neptune", "Pluto"};
    static final double R_MOON = 1737.4e3, R_EARTH = 6371.0e3;
    /** Greatest eclipse (UTC, to the minute) of three real central eclipses: two total, one annular. */
    static final int[][] ECLIPSES = {{2024, 4, 8, 18, 17}, {2027, 8, 2, 10, 7}, {2024, 10, 2, 18, 45}};
    static final String[] ECLIPSE_NAMES = {"Total: Apr 8, 2024", "Total: Aug 2, 2027", "Annular: Oct 2, 2024"};
    /** AST101 fields of view for Jupiter, from the naked eye to a big telescope (degrees). */
    static final double[] FIELDS = {60, 7, 1, 0.1};
    static final String[] FIELD_NAMES = {"Naked eye (60°)", "Binoculars (7°)", "Small telescope (1°)", "Big telescope (0.1°)"};
    int world = 2;
    int moonView;                 // 0 = the whole Earth–Moon line, 1 = at the Moon
    int eclipse, coneView, field; // AST101: which eclipse, side view / down the line, which field of view
    boolean showHand = true, eclipseHand;
    double[] view = {0, 0, 1};
    double[] camGoal = {0, 0, 1, 50, 0};

    /** Where the Sun–Moon line meets the ground (m, heliocentric): the middle of the shadow's path. */
    double[] shadowPoint() {
        double[] e = pos(host.state("Earth")), m = pos(host.state("Moon")), u = norm(m);
        double[] w = sub(m, e);                                  // the axis is m + s·u, onward from the Sun
        double b = dot(w, u), disc = b * b - (dot(w, w) - R_EARTH * R_EARTH);
        if (disc < 0) return add(e, scaleV(norm(sub(add(m, scaleV(u, -b)), e)), R_EARTH));   // a near miss: the nearest ground
        return add(m, scaleV(u, -b - Math.sqrt(disc)));
    }

    void frameCone() {
        double[] e = pos(host.state("Earth")), m = pos(host.state("Moon")), p = shadowPoint(), u = norm(m);
        double yaw = Math.toDegrees(Math.atan2(u[0], u[1])), pitch = Math.toDegrees(Math.acos(u[2]));
        double[] mid = sub(lerp(p, m, 0.5), e), mm = sub(m, e);
        // Side view: across the line. Down the line: from the ground side, along the axis, tipped a little.
        camGoal = coneView == 0
                ? new double[]{mid[0], mid[1], 0.6 * len(sub(m, p)), 72, yaw + 90, mid[2]}
                : new double[]{mm[0], mm[1], 4.5e6, pitch - 10, yaw + 12, mm[2]};
    }

    /** A direction {@code x}° right and {@code y}° up of {@code t} on the sky, in the frame where {@code up} is up. */
    static double[] skyAt(double[] t, double[] up, double x, double y) {
        double[] right = norm(cross(t, up)), u = cross(right, t);
        return norm(add(t, add(scaleV(right, Math.tan(Math.toRadians(x))), scaleV(u, Math.tan(Math.toRadians(y))))));
    }

    /**
     * The four fingers of a right hand held up at arm's length, back toward you, in degrees on the sky
     * (x right, y up, the little finger's tip at the origin): base centre x and y, length, width at the
     * base and at the tip, and lean (° clockwise), little finger first. Widths follow the classic
     * rule of thumb: the little finger about 1° across, the three middle fingers about 5°.
     */
    static final double[][] FINGERS = {
            {0.15, -5.2, 5.2, 1.15, 0.95, 5},
            {-1.45, -5.6, 7.1, 1.60, 1.35, 2},
            {-3.20, -5.4, 7.9, 1.70, 1.45, 0},
            {-4.95, -5.0, 7.0, 1.70, 1.40, -3}};

    /** A tapering finger with a round tip, sunk a little into the palm so the outline joins smoothly. */
    static Shape finger(double bx, double by, double len, double w0, double w1, double leanDeg) {
        double a = Math.toRadians(leanDeg), dx = Math.sin(a), dy = Math.cos(a), px = dy, py = -dx, sink = 1.4;
        double cx = bx + dx * (len - w1 / 2), cy = by + dy * (len - w1 / 2);
        Path2D.Double p = new Path2D.Double();
        p.moveTo(bx - dx * sink + px * w0 / 2, by - dy * sink + py * w0 / 2);
        p.lineTo(cx + px * w1 / 2, cy + py * w1 / 2);
        for (int i = 1; i <= 16; i++) {
            double t = Math.PI * i / 16;
            p.lineTo(cx + (px * Math.cos(t) + dx * Math.sin(t)) * w1 / 2, cy + (py * Math.cos(t) + dy * Math.sin(t)) * w1 / 2);
        }
        p.lineTo(bx - dx * sink - px * w0 / 2, by - dy * sink - py * w0 / 2);
        p.closePath();
        return p;
    }

    /** Where finger k's centre line is, and its half-width, at height y: exactly the edges {@link #finger} draws. */
    static double[] fingerAt(int k, double y) {
        double[] f = FINGERS[k];
        double a = Math.toRadians(f[5]), along = (y - f[1]) / Math.cos(a), sink = 1.4;
        return new double[]{f[0] + Math.tan(a) * (y - f[1]), (f[3] + (f[4] - f[3]) * clamp((along + sink) / (f[2] - f[4] / 2 + sink), 0, 1)) / 2};
    }

    /**
     * The thumb's axis, a curve from its root in the palm out to its tip (the metacarpal angled out from
     * the wrist, the two phalanges turning back up), and its width at the root and the tip.
     */
    static final double[][] THUMB = {{-3.6, -12.9}, {-7.6, -10.6}, {-9.2, -6.9}};
    static final double THUMB_W0 = 3.1, THUMB_W1 = 1.75;
    /** Where along the thumb the heel's edge joins it, and the web; how far the web runs up the index finger. */
    static final double HEEL_T = 0.12, WEB_T = 0.8, WEB_TOP = -5.0;

    /** {x, y, unit tangent x, y, half-width} of the thumb a fraction t of the way from its root to its tip. */
    static double[] thumbAt(double t) {
        double[] a = THUMB[0], c = THUMB[1], b = THUMB[2];
        double u = 1 - t, tx = 2 * u * (c[0] - a[0]) + 2 * t * (b[0] - c[0]), ty = 2 * u * (c[1] - a[1]) + 2 * t * (b[1] - c[1]), m = Math.hypot(tx, ty);
        return new double[]{u * u * a[0] + 2 * u * t * c[0] + t * t * b[0], u * u * a[1] + 2 * u * t * c[1] + t * t * b[1],
                            tx / m, ty / m, (THUMB_W0 + (THUMB_W1 - THUMB_W0) * t * (2 - t)) / 2};
    }
    /** The thumb's edge at t: the side toward the fingers (+1) or the outer side (−1). */
    static double[] thumbEdge(double t, int side) {
        double[] s = thumbAt(t);
        return new double[]{s[0] + side * s[3] * s[4], s[1] - side * s[2] * s[4], s[2], s[3]};
    }

    /** The thumb from the heel out: a tube tapering along its curved axis, with a round tip. */
    static Shape thumb() {
        int n = 24;
        Path2D.Double p = new Path2D.Double();
        for (int i = 0; i <= n; i++) {
            double[] e = thumbEdge(HEEL_T + (1 - HEEL_T) * i / n, 1);
            if (i == 0) p.moveTo(e[0], e[1]); else p.lineTo(e[0], e[1]);
        }
        double[] tip = thumbAt(1);
        for (int i = 1; i < 16; i++) {
            double t = Math.PI * i / 16;
            p.lineTo(tip[0] + (tip[3] * Math.cos(t) + tip[2] * Math.sin(t)) * tip[4], tip[1] + (-tip[2] * Math.cos(t) + tip[3] * Math.sin(t)) * tip[4]);
        }
        for (int i = n; i >= 0; i--) {
            double[] e = thumbEdge(HEEL_T + (1 - HEEL_T) * i / n, -1);
            p.lineTo(e[0], e[1]);
        }
        p.closePath();
        return p;
    }

    /**
     * The whole hand as one outline: fingers, palm, thumb and the web between thumb and index finger.
     * The heel runs into the thumb's outer edge, and the web leaves the index finger and meets the thumb,
     * each along that edge's own direction, so the outline has no corner anywhere.
     */
    static Area handShape() {
        Area a = new Area();
        for (double[] f : FINGERS) a.add(new Area(finger(f[0], f[1], f[2], f[3], f[4], f[5])));
        double[] heel = thumbEdge(HEEL_T, -1);
        Path2D.Double palm = new Path2D.Double();
        palm.moveTo(0.78, -5.4);
        palm.curveTo(0.95, -8.5, 0.85, -11.5, 0.2, -13.6);           // the little-finger edge, down to the heel
        palm.curveTo(-1.2, -15.8, heel[0] - heel[2] * 2.6, heel[1] - heel[3] * 2.6, heel[0], heel[1]);
        palm.curveTo(-5.0, -12.0, -5.6, -8.5, -5.6, -5.3);           // back up inside the thumb and the web
        palm.lineTo(-3.0, -5.9);
        palm.closePath();
        a.add(new Area(palm));
        a.add(new Area(thumb()));
        double lean = Math.toRadians(FINGERS[3][5]);
        double[] ix = fingerAt(3, WEB_TOP), th = thumbEdge(WEB_T, 1);
        double sx = ix[0] - ix[1] * Math.cos(lean);
        Path2D.Double web = new Path2D.Double();
        web.moveTo(sx, WEB_TOP);                                      // down the index finger's side, round the crotch, out the thumb
        web.curveTo(sx - Math.sin(lean) * 1.9, WEB_TOP - Math.cos(lean) * 1.9, th[0] - th[2] * 1.3, th[1] - th[3] * 1.3, th[0], th[1]);
        for (double t = WEB_T; t >= 0; t -= 0.1) web.lineTo(thumbAt(t)[0], thumbAt(t)[1]);
        web.lineTo(-3.0, -9.0);
        web.lineTo(ix[0], WEB_TOP);
        web.closePath();
        a.add(new Area(web));
        return a;
    }
    private static Area handShape;

    /**
     * Your right hand held up at arm's length, back toward you, at its true angular size: the
     * little finger is about 1° wide, three fingers about 5°, a closed fist about 10°. The tip of
     * the little finger sits {@code below}° under {@code t}. One smooth outline, so no finger shows
     * a seam where it meets the palm.
     */
    static void hand(LessonStudio.R3 r, double[] t, double[] up, double below) {
        if (handShape == null) handShape = handShape();
        Color fill = new Color(236, 192, 160, 64), edge = new Color(255, 222, 196, 205);
        List<double[]> run = new ArrayList<>();
        double[] seg = new double[6];
        for (PathIterator it = handShape.getPathIterator(null, 0.03); !it.isDone(); it.next()) {
            int type = it.currentSegment(seg);
            if (type == PathIterator.SEG_MOVETO) run.clear();
            if (type != PathIterator.SEG_CLOSE) run.add(skyAt(t, up, seg[0], seg[1] - below));
            else if (run.size() > 2) r.poly(run.toArray(new double[0][]), fill, edge, 1.4f);
        }
        Color mark = new Color(255, 225, 150, 235);
        double ym = -1.3;
        double[] lf = fingerAt(0, ym);
        r.line(skyAt(t, up, lf[0] - lf[1], ym - below), skyAt(t, up, lf[0] + lf[1], ym - below), mark, 1.6f);
        r.label(skyAt(t, up, lf[0] + lf[1], ym - below), "1°", mark, 12f, 16, 4);
        double y5 = -3.6;
        double[] ring = fingerAt(1, y5), index = fingerAt(3, y5);
        r.line(skyAt(t, up, index[0] - index[1], y5 - below), skyAt(t, up, ring[0] + ring[1], y5 - below), mark, 1.6f);
        r.label(skyAt(t, up, (index[0] - index[1] + ring[0] + ring[1]) / 2, y5 - below), "three fingers ≈ 5°", mark, 11.5f, 0, 16);
        r.label(skyAt(t, up, -2.8, -11 - below), "your hand at arm's length", new Color(255, 225, 200, 215), 11.5f, 0, 0);
    }

    /** The sky's "up" for the hand: celestial north on an equatorial telescope, otherwise the zenith. */
    double[] skyUp(boolean northUp) { return northUp ? host.skyEnuRaDec(0, 90) : v(0, 0, 1); }

    /** Angular radius (rad) of a sphere of radius R at distance d. */
    static double angR(double R, double d) { return Math.asin(Math.min(1, R / d)); }

    void frameWorld() {
        double[] p = pos(host.state(WORLDS[world]));
        double d = len(p);
        camGoal = new double[]{p[0] / 2, p[1] / 2, 0.62 * d, 48, 0, p[2] / 2};
    }

    void frameMoon() {
        double[] e = pos(host.state("Earth")), m = pos(host.state("Moon"));
        double[] em = sub(m, e);
        // The Moon is up to ~35,000 km above or below the ecliptic as seen from Earth: centre in 3-D.
        camGoal = moonView == 0
                ? new double[]{em[0] / 2, em[1] / 2, 0.62 * len(em), 55, 20, em[2] / 2}
                : new double[]{em[0], em[1], 7.0e6, 62, 20, em[2]};
    }

    // ---- AST101: the guided steps ----

    /** The 2024 eclipse over Niagara Falls: the slider's span (UTC), and the moment of its middle. */
    static final double NIAGARA0 = secondsOf(2024, 4, 8, 18, 10), NIAGARA_SPAN = 2.25 * 3600, NIAGARA_MID = secondsOf(2024, 4, 8, 19, 19);
    LessonStudio.Step coverStep, ringStep, discStep;

    void guided(List<LessonStudio.Step> s) {
        final double KM = 1e6;

        coverStep = step("How can the Moon hide the whole Sun?", """
                April 8, 2024, Niagara Falls. The Moon slides over the Sun and day turns to night. Yet the
                Sun is **400 times wider** than the Moon!
                """)
                .was("Angular size")
                .predict("How can the small Moon cover the huge Sun?", 1,
                        "The Sun is 400 times wider but also about 400 times farther away. So they look the same size: a {k:total solar eclipse}.",
                        () -> { eclipseHand = false; glideTo(NIAGARA_MID, 6); },
                        "The Moon swells up near the Sun", "The Moon is much closer to us", "The Sun shrinks for a while")
                .tryIt("Slide through the eclipse. Then turn on the hand: is the Sun wider than your little finger?")
                .key("How big something looks depends on its real size **and** its distance. We measure that look as an angle: its **angular size**.")
                .more("""
                        The Sun and the Moon both cover about **half a degree** of sky. A full circle is 360°,
                        and your little finger at arm's length is about 1° wide. So either one hides behind half
                        a finger.

                        Move something twice as far away and it looks half as big.

                        Never look at the Sun without eclipse glasses. Only the few minutes when it is fully
                        covered are safe.
                        """, () -> eclipseHand = true)
                .maths("""
                        For an object of width D at distance d,

                        $ angular size ≈ 57.3° × D / d

                        **Sun:** 57.3° × 1,391,400 km / 149,800,000 km = 0.53°

                        **Moon that day:** 57.3° × 3,475 km / 355,000 km = 0.56°

                        The 57.3 only turns the ratio into degrees.
                        """)
                .watch(() -> host.skyEnu("Sun"))
                .sky("Sun", () -> new double[]{0, eclipseHand ? -7 : 0, eclipseHand ? 26 : 2.5})
                .enter(() -> {
                    host.skyPlace("Niagara Falls, NY", 43.0962, -79.0377, TORONTO);
                    host.goToUTC(2024, 4, 8, 18, 45);                 // the Moon has begun to cover the Sun
                    host.setTime(0);
                    host.skyNorthUp(false);
                    host.skyLayers(false, false, false, true); host.skyBodyNames(false);
                    eclipseHand = false;
                })
                .live(() -> loop(NIAGARA0, NIAGARA_SPAN))
                .controls(c -> {
                    dates(c, "Move through the eclipse", () -> NIAGARA0, NIAGARA_SPAN, 600, t -> clock(t), "Play the eclipse");
                    c.toggle("Hold up my hand", () -> eclipseHand, x -> eclipseHand = x);
                })
                .scene((r, hud, t) -> {
                    double[] sun = host.skyBody("Sun"), moon = host.skyBody("Moon");
                    double[] se = host.skyEnu("Sun"), me = host.skyEnu("Moon");
                    if (eclipseHand) { hand(r, se, skyUp(false), 0.45); r.label(se, "Sun and Moon: about ½°", SUN_C, 14f, 0, -34); }
                    else {
                        r.label(se, "Sun", SUN_C, 15f, -210, -60);
                        r.label(me, "Moon", INK, 15f, 210, -60);
                    }
                    hud.title("Niagara Falls, April 8, 2024", SUN_C);
                    hud.row("time", clock(host.simTime()));
                    hud.row("Sun hidden", String.format("%.0f%%", 100 * host.skyEclipsed()));
                    if (coverStep.predict.open()) return;
                    hud.row("the Sun looks", String.format("%.2f° wide", sun[5] / 3600), SUN_C);
                    hud.row("the Moon looks", String.format("%.2f° wide", moon[5] / 3600));
                });

        ringStep = step("Why do some eclipses leave a ring?", """
                You are floating behind the Moon, looking at its dark side. The gold circle is how big
                the **Sun** looks from the ground, brought up to the Moon so you can compare them.
                """)
                .was("Same angle, different sizes")
                .predict("The Moon's distance changes. What if it crosses the Sun while it is far away?", 0,
                        "Far away, the Moon looks smaller than the Sun and can't cover it. A bright ring is left: an {k:annular eclipse}.",
                        () -> showEclipse(2),
                        "A ring of Sun is left around it", "It covers the Sun for longer", "There is no eclipse")
                .tryIt("Compare the three eclipses. How far away is the Moon in each one?")
                .key("A near Moon covers the whole Sun: a **total** eclipse. A far Moon looks smaller and leaves a ring: an **annular** eclipse.")
                .more("""
                        The Moon's orbit is a slightly stretched circle. Its distance from Earth changes from about
                        357,000 km at its closest ({k:perigee}) to 407,000 km at its farthest ({k:apogee}).

                        "Annular" comes from the Latin word for ring.

                        The side view shows the same line-up at true scale: how small and far apart things
                        really are.
                        """, () -> showEclipse(0))
                .maths("""
                        The Moon is 3,475 km wide. Seen from the ground:

                        **Near**, 353,800 km away: 57.3° × 3,475 / 353,800 = 0.56°

                        **Far**, 400,000 km away: 57.3° × 3,475 / 400,000 = 0.50°

                        The Sun looks 0.53° wide. So the near Moon covers it and the far Moon doesn't.
                        """)
                .watch(() -> scaleV(pos(host.state("Moon")), 1 / KM))
                .unit(KM)
                .cam("Earth", () -> camGoal)
                .enter(() -> {
                    host.showOnly(null, "Earth"); host.setOrbits(false, false); host.setTime(0);
                    coneView = 1; showEclipse(0);
                })
                .controls(c -> {
                    c.choices("Eclipse", ECLIPSE_NAMES, () -> eclipse, this::showEclipse);
                    c.choices("View", new String[]{"Behind the Moon", "From the side"}, () -> 1 - coneView, k -> { coneView = 1 - k; frameCone(); });
                })
                .scene((r, hud, t) -> {
                    double[] p = shadowPoint(), m = pos(host.state("Moon")), u = norm(m);
                    double dS = len(p), dM = len(sub(m, p));
                    double aS = Math.asin(R_SUN / dS), aM = Math.asin(R_MOON / dM);   // angular radii from the ground
                    double[] side = norm(cross(u, v(0, 0, 1))), up = cross(side, u);
                    double[] pk = scaleV(p, 1 / KM), mk = scaleV(m, 1 / KM);
                    double coneR = Math.tan(aS) * dM / KM, reach = dM * 1.12 / KM;
                    boolean total = aM > aS, above = coneView == 0;
                    if (above)
                        for (int i = 0; i < 2; i++) {
                            double[] dir = norm(add(scaleV(u, -1), scaleV(up, (i == 0 ? 1 : -1) * Math.tan(aS))));
                            r.seg(pk, add(pk, scaleV(dir, reach)), alpha(SUN_C, 200), 1.4f);
                        }
                    double[][] ring = new double[120][];
                    for (int i = 0; i < 120; i++) {
                        double th = 2 * Math.PI * i / 120;
                        ring[i] = add(mk, scaleV(add(scaleV(side, Math.cos(th)), scaleV(up, Math.sin(th))), coneR));
                    }
                    if (!above) {                                     // its night side is black on black
                        double[][] limb = new double[90][];
                        for (int i = 0; i < 90; i++) {
                            double th = 2 * Math.PI * i / 90;
                            limb[i] = add(mk, scaleV(add(scaleV(side, Math.cos(th)), scaleV(up, Math.sin(th))), R_MOON / KM));
                        }
                        r.poly(limb, new Color(120, 135, 165, 70), new Color(190, 205, 235, 220), 1.8f);
                    }
                    r.polyline(ring, true, SUN_C, above ? 2f : 4f, false);
                    if (above) {
                        r.label(mk, "Moon", INK, 14f, 0, -24);
                        r.label(pk, "Earth", new Color(170, 208, 255), 14f, 0, 24);
                        r.label(lerp(pk, mk, 0.5), "light from the Sun's edges", SUN_C, 13f, 0, -20);
                        hud.note("Side view at true size: the Moon really is this small and far away.");
                    } else {
                        r.label(add(mk, scaleV(up, coneR)), "how big the Sun looks", SUN_C, 14f, 0, -20);
                        r.label(add(mk, scaleV(up, -R_MOON / KM)), "the Moon's dark side", INK, 14f, 0, 26);
                    }
                    hud.title(total ? "Total eclipse" : "Annular eclipse", total ? SUN_C : ORANGE);
                    hud.row("the Moon is", fmtKm(Math.round(dM / 1e6) * 1000.0) + " km away");
                    hud.row("the Moon looks", String.format("%.2f° wide", Math.toDegrees(2 * aM)));
                    hud.row("the Sun looks", String.format("%.2f° wide", Math.toDegrees(2 * aS)), SUN_C);
                    hud.inset("What you'd see from the ground", 262, 250, (g, b) -> eclipseInset(g, b, aS, aM));
                });

        discStep = step("How big does Jupiter look to your eye?", """
                Jupiter is **11 times wider than Earth**. Here it is at its brightest, over Mississauga at
                midnight on January 10, 2026.
                """)
                .was("A planet's tiny disc")
                .predict("Looking up with just your eyes, what does Jupiter look like?", 1,
                        "Jupiter is 630 million km away, so it looks 40 times narrower than the Moon: just a dot. A telescope shows its disc.",
                        () -> field = 3,
                        "A small round disc", "A bright point of light", "Too faint to see")
                .tryIt("Step through the four views. Which is the first to show Jupiter as a disc?")
                .key("Even a giant planet looks tiny from far away. It takes a telescope to see it as more than a point of light.")
                .more("""
                        The dashed circle shows how big the full Moon would look in the same view.

                        The small dots in a line beside Jupiter are its four biggest moons, where they really were
                        that night. Galileo saw them in 1610 with a small telescope.

                        The planets don't twinkle as much as stars do, because each is a tiny disc and not a
                        perfect point.
                        """, () -> field = 2)
                .maths("""
                        $ 57.3° × 143,000 km / 633,000,000 km = 0.013°

                        Angles this small are counted in {k:arcseconds} (″): 1° = 60 arcminutes = 3,600
                        arcseconds. Jupiter is **47″** wide. The full Moon is about 1,870″.
                        """)
                .watch(() -> host.skyEnu("Jupiter"))
                .sky("Jupiter", () -> new double[]{0, 0, FIELDS[field]})
                .enter(() -> {
                    host.skyPlace(UTM, UTM_LAT, UTM_LON, TORONTO);
                    host.goToUTC(2026, 1, 10, 5, 0);
                    host.setTime(0);
                    host.skyNorthUp(true);
                    host.skyLayers(false, false, false, true); host.skyBodyNames(false);
                    field = 0; showHand = false;
                })
                .controls(c -> {
                    c.choices("Look with", FIELD_NAMES, () -> field, k -> field = k);
                    c.toggle("Hold up my hand (naked eye)", () -> showHand, x -> { showHand = x; if (x) field = 0; });
                })
                .scene((r, hud, t) -> {
                    double[] j = host.skyBody("Jupiter"), je = host.skyEnu("Jupiter"), up = skyUp(true);
                    double moonR = 0.259;                                  // the full Moon's angular radius (°)
                    if (FIELDS[field] < 10) {                              // at 60° it is a speck
                        LessonKit.skyCircle(r, je, moonR, alpha(INK, 190), 1.6f, true);
                        if (moonR < 0.45 * FIELDS[field]) r.label(skyAt(je, up, 0, moonR), "the full Moon, this big", INK, 14f, 0, -16);
                    } else r.ring(je, 14, SUN_C, 2f);
                    r.label(je, "Jupiter", SUN_C, 14f, 0, field == 3 ? 78 : 30);
                    if (showHand && FIELDS[field] >= 20) hand(r, je, up, 0.6);   // a hand is a naked-eye ruler
                    hud.title(FIELD_NAMES[field].replaceAll(" \\(.*", ""), SUN_C);
                    hud.row("width of this view", FIELD_NAMES[field].replaceAll(".*\\(|\\)", ""));
                    if (discStep.predict.open()) return;
                    hud.row("Jupiter looks", String.format("%.3f° wide", j[5] / 3600), SUN_C);
                    hud.row("the full Moon looks", "0.52° wide");
                });

        ast101(s, coverStep, ringStep, discStep,
                step("Check: the Moon's angular size", """
                        The full Moon over Mississauga, with your hand held out at arm's length. Your little
                        finger is about 1° wide. Three fingers are about 5°.
                        """)
                .reviews("How can the Moon hide the whole Sun?")
                .sky(() -> view)
                .enter(() -> {
                    host.skyPlace(UTM, UTM_LAT, UTM_LON, TORONTO);
                    host.goToUTC(2026, 10, 26, 4, 0);
                    host.setTime(0);
                    host.skyNorthUp(false);
                    host.skyLayers(false, false, false, true); host.skyBodyNames(false);
                    double[] b = host.skyBody("Moon");
                    view = new double[]{b[1], b[0] - 7, 26};
                })
                .quiz("About how wide does the Moon look?", 1,
                      "The Moon covers about half a degree, half the width of your little finger at arm's length. "
                    + "The Sun looks the same size. (57.3° × 3,475 km / 384,000 km = 0.52°.)",
                      "About 5°", "About 0.5°", "About 0.05°", "About 30°")
                .why("5° is three fingers wide. Compare the Moon with one little finger.",
                     null,
                     "That is ten times too small. At 0.05° the Moon would look like a dot.",
                     "30° is a third of the way from the horizon to straight overhead. The Moon is far smaller than your hand.")
                .scene((r, hud, t) -> {
                    hand(r, host.skyEnu("Moon"), skyUp(false), 0.6);
                    r.label(host.skyEnu("Moon"), "Moon", INK, 14f, 0, -26);
                }));

        ast101(s, ringStep.exam("Eclipses in the far future", """
                        The Moon is slowly moving away from Earth, by about 4 cm a year. Here it is today, wide
                        enough to cover the whole Sun.
                        """, null, () -> showEclipse(2))
                .quiz("What will people see hundreds of millions of years from now?", 2,
                      "A more distant Moon looks smaller. One day it will look too small to cover the whole Sun, even when it is at its closest, and every solar eclipse will leave a ring.",
                      "Longer total eclipses", "No solar eclipses at all", "Solar eclipses that always leave a ring", "The same eclipses as today")
                .why("To cover the Sun for longer, the Moon would have to look bigger. It is moving away.",
                     "The Moon will still pass in front of the Sun. Think about how big it will look.",
                     null,
                     "The Sun will look about the same size. Will the Moon?"));
    }

    void showEclipse(int k) {
        eclipse = k;
        int[] d = ECLIPSES[k];
        host.goToUTC(d[0], d[1], d[2], d[3], d[4]);
        frameCone();
    }
    /** The time on a clock at Niagara Falls (EDT). */
    static String clock(double t) { return dateText(t - 4 * 3600, "h:mm a"); }

    LessonStudio.LessonDef build() {
        List<LessonStudio.Step> s = new ArrayList<>();
        final double KM = 1e6;          // scene unit for the Earth–Moon step: 1000 km

        s.add(step("Angular size", """
                April 8, 2024, 3:18 pm, Niagara Falls. The Moon slides exactly over the Sun: a
                {k:total solar eclipse}. The Sun is 400 times wider than the Moon, but also about
                400 times farther away, so the two look the same size.

                What we measure in the sky is an {k:angular size} θ, not a real size. For a body of
                diameter D at distance d, as long as the angle is small,

                $ θ ≈ D / d   (in radians)

                This is the {k:small-angle approximation}: for small θ, sin θ ≈ tan θ ≈ θ.

                > The field is 2.5° wide. Time runs at 3 seconds per second; slide it to replay the
                eclipse.
                """)
                .watch(() -> host.skyEnu("Sun"))
                .only("AST221")
                .sky(() -> view)
                .enter(() -> {
                    host.skyPlace("Niagara Falls, NY", 43.0962, -79.0377, TORONTO);
                    host.goToUTC(2024, 4, 8, 19, 18);
                    host.setTime(3);
                    host.skyLayers(false, false, false, true);
                    double[] b = host.skyBody("Sun");
                    view = new double[]{Math.round(b[1] * 10) / 10.0, Math.round(b[0] * 10) / 10.0, 2.5};
                })
                .controls(c -> c.slider("Time speed", 0, 60, () -> host.timeScale(), x -> host.setTime(x < 0.5 ? 0 : x),
                        x -> x < 0.5 ? "paused" : String.format("%.0f s per second", x)))
                .scene((r, hud, t) -> {
                    double[] sun = host.skyBody("Sun"), moon = host.skyBody("Moon");
                    double[] se = host.skyEnu("Sun"), me = host.skyEnu("Moon");
                    r.label(se, String.format("Sun  %.1f′", sun[5] / 60), SUN_C, 12.5f, 0, -150);
                    r.label(me, String.format("Moon  %.1f′", moon[5] / 60), INK, 12.5f, 0, 150);
                    double dSunKm = sun[6] * AU / 1e3, dMoonKm = moon[6] * AU / 1e3;
                    hud.title("Angular sizes right now", SUN_C);
                    hud.row("local time", host.skyLocalTime().replaceAll("\\s+\\(.*\\)$", ""));
                    hud.row("Sun hidden by the Moon", String.format("%.1f%%", 100 * host.skyEclipsed()));
                    hud.gap();
                    hud.row("Sun: D / d", String.format("1,391,400 km / %s km", fmtKm(dSunKm)), SUN_C);
                    hud.row("Sun's angular diameter", String.format("%.4f rad = %.3f°", 1.3914e6 / dSunKm, sun[5] / 3600), SUN_C);
                    hud.row("Moon: D / d", String.format("3,474.8 km / %s km", fmtKm(dMoonKm)));
                    hud.row("Moon's angular diameter", String.format("%.4f rad = %.3f°", 3474.8 / dMoonKm, moon[5] / 3600));
                    hud.formula("θ ≈ D / d");
                }));

        // AST101 doesn't use radians: the same eclipse in degrees, with your hand for scale.
        s.add(step("A radian is huge; sky angles are tiny", """
                The white lines run from the centre of the Earth to the two edges of the Moon. They
                enclose the Moon's angular diameter: 3,475 km across at its average distance of 384,400 km gives
                **0.0090 rad = 0.52°**.

                A full radian is 57.3° and, since 1° = 60′ (arcminutes) and 1′ = 60″ (arcseconds),

                $ 1 rad = 206,265″

                That number gives the {k:parsec}: the distance at which 1 AU spans 1″, which is
                206,265 AU.

                > Switch to the view at the Moon: there the two lines are 3,475 km apart. Back at
                Earth they meet.
                """)
                .unit(KM)
                .cam("Earth", () -> camGoal)
                .enter(() -> {
                    host.showOnly(null, "Earth"); host.setOrbits(false, true); host.setTime(0);
                    host.goToUTC(2026, 9, 22, 1, 0);
                    frameMoon();
                })
                .controls(c -> c.choices("View", new String[]{"Earth to Moon", "At the Moon"}, () -> moonView,
                        k -> { moonView = k; frameMoon(); }))
                .scene((r, hud, t) -> {
                    double[] e = scaleV(pos(host.state("Earth")), 1 / KM), m = scaleV(pos(host.state("Moon")), 1 / KM);
                    double[] los = norm(sub(m, e)), side = norm(cross(los, v(0, 0, 1)));
                    double rm = R_MOON / KM;
                    double[] l1 = add(m, scaleV(side, rm)), l2 = add(m, scaleV(side, -rm));
                    r.seg(e, l1, Color.WHITE, 1.4f);
                    r.seg(e, l2, Color.WHITE, 1.4f);
                    r.ring(m, moonView == 0 ? 7 : 4, alpha(INK, 160), 1.4f);
                    double d = len(sub(m, e)) * KM, th = 2 * R_MOON / d;
                    if (moonView == 1) {
                        r.line(l1, l2, SUN_C, 2.2f, false);
                        r.label(m, "D = 3,475 km", SUN_C, 13f, 0, -40);
                        r.label(lerp(e, m, 0.97), "to Earth: 384,400 km", INK, 12f, 0, 18);
                    } else {
                            r.label(lerp(e, m, 0.5), String.format("θ = %.2f°", Math.toDegrees(th)), SUN_C, 13f, 0, -16);
                    }
                    hud.title("The Moon's angular diameter", SUN_C);
                    hud.row("diameter D", "3,474.8 km");
                    hud.row("distance d (centre to centre)", fmtKm(d / 1e3) + " km");
                    hud.row("θ = D / d", String.format("%.5f rad", th), SUN_C);
                    hud.row("in degrees  (× 57.296)", String.format("%.3f°", Math.toDegrees(th)));
                    hud.row("in arcseconds  (× 206,265)", String.format("%,.0f″", th / ARCSEC));
                    hud.row("tan θ − θ", sci(Math.tan(th) - th, 1) + " rad", DIM);
                    hud.formula("1 rad = 57.296° = 206,265″");
                }));

        s.add(step("Solid angle: how much sky the Sun covers", """
                Angular size is one-dimensional. The two-dimensional version is {k:solid angle} Ω,
                an "angular area": the area an object covers on a sphere of radius 1 around you.
                It is measured in {k:steradians} (sr). The whole sky is the unit sphere's whole
                area,

                $ Ω(whole sky) = 4π sr

                A disc of angular radius α (small) covers Ω ≈ πα². From Earth the Sun covers
                6.8 × 10⁻⁵ sr: about 5 millionths of the sky.

                > Pick a world to see how big the Sun looks from there. The inset shows the Sun at true
                scale in a 2° field; the dashed ring is how it looks from Earth.
                """)
                .unit(AU)
                .cam(() -> camGoal)
                .enter(() -> {
                    host.showOnly(null, WORLDS); host.setOrbits(true, true); host.setTime(0);
                    frameWorld();
                })
                .controls(c -> c.choices("Seen from", WORLDS, () -> world, k -> {
                    world = k; frameWorld();
                }))
                .scene((r, hud, t) -> {
                    double[] p = scaleV(pos(host.state(WORLDS[world])), 1 / AU);
                    double d = len(p) * AU, a = angR(R_SUN, d), om = 2 * Math.PI * (1 - Math.cos(a));
                    r.line(v(0, 0, 0), p, alpha(SUN_C, 170), 1.6f, true);
                    r.ring(p, 9, SUN_C, 2f);
                    r.label(p, WORLDS[world], SUN_C, 12.5f, 0, -22);
                    hud.title("The Sun from " + WORLDS[world], SUN_C);
                    hud.row("distance", au(d / AU));
                    hud.row("angular diameter 2α", angle(2 * a / ARCSEC), SUN_C);
                    hud.row("solid angle Ω ≈ πα²", sci(om, 2) + " sr", SUN_C);
                    hud.row("fraction of the sky Ω / 4π", sci(om / (4 * Math.PI), 1));
                    hud.row("compared with Earth's view", String.format("%.3g×", om / 6.80e-5));
                    hud.formula("Ω ≈ π α²   (α = R / d)");
                    hud.inset("The Sun from " + WORLDS[world] + " (2° field)", 220, 220, (g, b) -> sunInset(g, b, a));
                }));

        s.add(step("A planet's tiny disc", """
                Jupiter at opposition, January 10, 2026, seen from Mississauga at midnight through a
                telescope. The field here is only **0.1° wide** (6′).

                Jupiter is 143,000 km across, eleven times wider than Earth, but it is 4.2 AU away.
                Its disc spans

                $ θ = D / d ≈ 47″

                about 1/40 of the Moon's width. The four dots in a line are the Galilean moons, at
                their real positions that night.

                > Zoom out with the scroll wheel to see how small Jupiter is to the naked eye.
                """)
                .watch(() -> host.skyEnu("Jupiter"))
                .only("AST221")
                .sky("Jupiter", () -> new double[]{0, 0, 0.1})
                .enter(() -> {
                    host.skyPlace(UTM, UTM_LAT, UTM_LON, TORONTO);
                    host.goToUTC(2026, 1, 10, 5, 0);
                    host.setTime(60);
                    host.skyNorthUp(true);
                    host.skyLayers(false, false, false, true);
                })
                .controls(c -> c.slider("Time speed", 0, 30, () -> host.timeScale() / 60, x -> host.setTime(x < 0.3 ? 0 : x * 60),
                        x -> x < 0.3 ? "paused" : String.format("%.0f min per second", x)))
                .scene((r, hud, t) -> {
                    double[] j = host.skyBody("Jupiter");
                    double dKm = j[6] * AU / 1e3;
                    hud.title("Jupiter tonight", SUN_C);
                    hud.row("distance d", String.format("%.3f AU = %s km", j[6], fmtKm(dKm)));
                    hud.row("equatorial diameter D", "142,984 km");
                    hud.row("θ = D / d", String.format("%.2e rad = %.1f″", 142984 / dKm, 142984 / dKm / ARCSEC), SUN_C);
                    hud.row("the Moon, for comparison", "≈ 1,870″ (31′)");
                    hud.row("magnitude", String.format("%.1f", j[4]));
                    hud.formula("θ (arcsec) = 206,265 × D / d");
                }));

        s.add(step("Check: the Moon's angular size", """
                From the slides: the Moon has diameter **3.5 × 10³ km** and distance
                **3.8 × 10⁵ km**.
                """)
                .reviews("A radian is huge; sky angles are tiny")
                .only("AST221")
                .unit(KM)
                .cam("Earth", () -> camGoal)
                .enter(() -> {
                    host.showOnly(null, "Earth"); host.setOrbits(false, true); host.setTime(0);
                    moonView = 1; frameMoon();
                })
                .quiz("What is the Moon's angular diameter?", 1,
                      "θ = D / d = 3.5 × 10³ / 3.8 × 10⁵ = 0.0092 rad, and 0.0092 × 57.3° = 0.53°: about half a "
                    + "degree, the same as the Sun (1.4 × 10⁶ km / 1.5 × 10⁸ km = 0.0093 rad).",
                      "About 5°", "About 0.5°", "About 0.05°", "About 30°")
                .why("5° is about three fingers' width at arm's length, far more than the Moon covers. Redo θ = D / d, then turn radians into degrees once, with × 57.3.",
                     null,
                     "Too small: check the powers of ten in 3.5 × 10³ / 3.8 × 10⁵, and that you turned radians into degrees with × 57.3.",
                     "30° is a third of the way from the horizon to the zenith. Check that you turned radians into degrees only once.")
                .scene((r, hud, t) -> {
                    double[] m = scaleV(pos(host.state("Moon")), 1 / KM);
                    r.ring(m, 4, alpha(INK, 160), 1.4f);
                }));

        s.add(step("Check: the Sun's solid angle", """
                From the slides: the Sun has radius **7 × 10⁵ km** and is **1.5 × 10⁸ km** away.
                """)
                .reviews("Solid angle: how much sky the Sun covers")
                .unit(AU)
                .cam(() -> camGoal)
                .enter(() -> {
                    host.showOnly(null, "Earth"); host.setOrbits(true, true); host.setTime(0);
                    world = 2; frameWorld();
                })
                .quiz("What solid angle does the Sun cover in Earth's sky?", 2,
                      "α = R / d = 7 × 10⁵ / 1.5 × 10⁸ = 4.7 × 10⁻³ rad, so Ω ≈ πα² = π × (4.7 × 10⁻³)² ≈ "
                    + "6.8 × 10⁻⁵ sr. Divide by 4π sr: the Sun fills about 5 millionths of the sky.",
                      "4π sr", "4.7 × 10⁻³ sr", "6.8 × 10⁻⁵ sr", "0.53 sr")
                .why("4π steradians is the whole sky, every direction at once. The Sun is a small disc in it.",
                     "That's α = R / d, the Sun's angular radius in radians: an angle, not an area on the sky. A small disc covers Ω ≈ πα².",
                     null,
                     "0.53 is the Sun's angular diameter in degrees, an angle. Solid angle is an area on the sky, in steradians.")
                .scene((r, hud, t) -> {
                    double[] p = scaleV(pos(host.state("Earth")), 1 / AU);
                    r.line(v(0, 0, 0), p, alpha(SUN_C, 170), 1.6f, true);
                    r.label(lerp(v(0, 0, 0), p, 0.5), "d = 1.5 × 10⁸ km", SUN_C, 12.5f, 0, -16);
                    r.ring(p, 9, ACCENT, 2f);
                    r.labelBelow(v(0, 0, 0), R_SUN / AU, "Sun: R = 7 × 10⁵ km", SUN_C, 12.5f);
                    hud.inset("The Sun from Earth (2° field)", 220, 220, (g, b) -> sunInset(g, b, angR(R_SUN, len(p) * AU)));
                }));

        guided(s);
        return new LessonStudio.LessonDef("Beginner", "How Big Does It Look?",
                "Angular size, the small-angle approximation and solid angle",
                "Watch the Moon exactly cover the Sun over Niagara Falls, measure the thin wedge of a "
              + "half-degree angle, see how big the Sun looks from every planet, and how tiny Jupiter's disc is.",
                new Color(255, 200, 110), s, _ -> { });
    }

    static String fmtKm(double km) { return String.format("%,.0f", km); }

    /** The Sun and the Moon at true angular size (radii in radians) in a 1.2°-wide field, centred on each other. */
    static void eclipseInset(Graphics2D g, Rectangle b, double sunR, double moonR) {
        double cx = b.getCenterX(), cy = b.getCenterY(), pxPerDeg = b.width / 1.2;
        double rs = Math.toDegrees(sunR) * pxPerDeg, rm = Math.toDegrees(moonR) * pxPerDeg;
        if (rm >= rs) {                                   // totality: only the corona shows around the Moon
            g.setPaint(new RadialGradientPaint(new Point2D.Double(cx, cy), (float) (rs * 2.2),
                    new float[]{0f, 0.45f, 1f}, new Color[]{new Color(235, 240, 255, 200), new Color(200, 215, 255, 70), new Color(200, 215, 255, 0)}));
            g.fill(new Ellipse2D.Double(cx - rs * 2.2, cy - rs * 2.2, rs * 4.4, rs * 4.4));
        } else {
            g.setPaint(new RadialGradientPaint(new Point2D.Double(cx, cy), (float) rs,
                    new float[]{0f, 0.8f, 1f}, new Color[]{new Color(255, 248, 225), new Color(255, 222, 150), new Color(240, 170, 80)}));
            g.fill(new Ellipse2D.Double(cx - rs, cy - rs, 2 * rs, 2 * rs));
        }
        g.setColor(new Color(4, 4, 6));
        g.fill(new Ellipse2D.Double(cx - rm, cy - rm, 2 * rm, 2 * rm));
        g.setFont(LessonStudio.uiFont(Font.PLAIN, 11f));
        g.setColor(rm >= rs ? new Color(220, 228, 255) : new Color(255, 200, 120));
        String s = rm >= rs ? "Total: the Moon hides the whole Sun" : "Annular: a ring of Sun shows";
        g.drawString(s, (float) (b.x + 8), (float) (b.getMaxY() - 8));
    }

    /** The Sun's disc at true angular scale in a 2°-wide field, with Earth's view dashed for scale. */
    static void sunInset(Graphics2D g, Rectangle b, double angRad) {
        double cx = b.getCenterX(), cy = b.getCenterY(), pxPerDeg = b.width / 2.0;
        double r = Math.toDegrees(angRad) * pxPerDeg, rE = 0.2666 * pxPerDeg;
        if (r < 1.2) {
            g.setColor(new Color(255, 240, 210));
            g.fill(new Ellipse2D.Double(cx - 1.4, cy - 1.4, 2.8, 2.8));
        } else {
            g.setPaint(new RadialGradientPaint(new Point2D.Double(cx, cy), (float) r,
                    new float[]{0f, 0.8f, 1f}, new Color[]{new Color(255, 248, 225), new Color(255, 222, 150), new Color(240, 170, 80)}));
            g.fill(new Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r));
        }
        g.setColor(new Color(150, 200, 255, 200));
        g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f, new float[]{4f, 4f}, 0f));
        g.draw(new Ellipse2D.Double(cx - rE, cy - rE, 2 * rE, 2 * rE));
        g.setStroke(new BasicStroke(1.5f));
        g.setColor(DIM);
        double y = b.getMaxY() - 8;
        g.draw(new Line2D.Double(b.x + 8, y, b.x + 8 + pxPerDeg / 2, y));
        g.setFont(LessonStudio.uiFont(Font.PLAIN, 10.5f));
        g.drawString("0.5°", (float) (b.x + 8), (float) (y - 5));
    }
}
