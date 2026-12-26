import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Lesson: Saturn's Rings (AST101 Days 25–27). Marked ring pieces on their own Kepler orbits over the
 * real rings, and the 2:1 rhythm with the real Mimas that keeps the inner edge of the Cassini Division.
 */
final class RingsLesson extends LessonKit {

    RingsLesson(LessonStudio.Host host) { super(host); }

    static final double MMU = 1e6;                                       // scene unit: 1000 km
    /** Saturn's equatorial radius (m) and J2 (Jacobson et al. 2006). */
    static final double R_SAT = 6.0268e7, J2 = 0.016291;
    /** The Cassini Division: from the B ring's outer edge to the A ring's inner one (m). */
    static final double GAP_IN = 1.1757e8, GAP_OUT = 1.2217e8;
    static final double INNER = 7.8e7, OUTER = 1.36e8;                   // the marked pieces' first and last orbits
    static final double P_MIMAS = 0.9424218 * DAY;
    /**
     * The simulation draws the rings too small: in saturn_ring.png the A ring's edge, the Cassini Division and
     * the F ring all fall at 0.937 of their true distances (in its units, 58,232 km). Marks on them are drawn to match.
     */
    static final double AS_DRAWN = 0.937;
    static final Color MIMAS_C = new Color(150, 220, 255);
    static final int PIECES = 9;

    LessonStudio.Step pieceStep, gapStep;
    double t0;
    boolean solid;
    double[][] frame;                                                    // the ring plane: two axes in it, and its pole
    double[] camGoal = {0, 0, 1.6e8, 30, 0};

    /** The time (s) a ring piece takes to go round at distance a (m) from Saturn's centre, bulge of its equator included. */
    static double period(double gm, double a) {
        return 2 * Math.PI / Math.sqrt(gm / (a * a * a) * (1 + 1.5 * J2 * sq(R_SAT / a)));
    }
    double period(double a) { return period(host.gm("Saturn"), a); }

    double[] rel(double t) { return sub(pos(host.stateAt("Mimas", t)), pos(host.stateAt("Saturn", t))); }

    void open(double cam) {
        host.showOnly(null, "Saturn"); host.setOrbits(false, false); host.setTime(0);
        // Saturn's northern summer: the side of the rings that we look at is lit. Its next one is in 2046.
        jumpTo(secondsOf(2017, 5, 24, 12, 0));
        double[] p = SolarSystemSimulation.iauPoleEcliptic(5, host.simTime());
        double[] n = norm(SolarSystemSimulation.eclToWorld(p[0], p[1], p[2])), x = norm(cross(v(0, 0, 1), n));
        frame = new double[][]{x, cross(n, x), n};
        camGoal = new double[]{0, 0, cam, Math.toDegrees(Math.acos(n[2])) + 14, Math.toDegrees(Math.atan2(n[0], n[1])), 0};
        t0 = host.simTime();
    }
    /** The point at distance a (m) and angle q in the ring plane, in scene units, as the rings are drawn. */
    double[] at(double[] sat, double a, double q) {
        if (a < 1.4e8) a *= AS_DRAWN;
        return add(sat, add(scaleV(frame[0], a * Math.cos(q) / MMU), scaleV(frame[1], a * Math.sin(q) / MMU)));
    }
    double[] saturn() { return scaleV(pos(host.state("Saturn")), 1 / MMU); }
    double angle(double[] rel) { return Math.atan2(dot(rel, frame[1]), dot(rel, frame[0])); }

    void circle(LessonStudio.R3 r, double[] sat, double a, Color c, float w, boolean dashed) {
        double[][] p = new double[180][];
        for (int i = 0; i < 180; i++) p[i] = at(sat, a, 2 * Math.PI * i / 180);
        r.polyline(p, true, c, w, dashed);
    }

    // ------------------------------------------------------------------ the pieces

    static double radius(int i) { return INNER + (OUTER - INNER) * i / (PIECES - 1); }
    static Color colour(int i) { return mix(PERI_C, ACCENT, i / (PIECES - 1.0)); }
    void run(boolean on) { host.setTime(on ? 3600 : 0); }
    void lineUp() { jumpTo(secondsOf(2017, 5, 24, 12, 0)); t0 = host.simTime(); }

    void pieces(LessonStudio.R3 r) {
        double[] sat = saturn();
        double dt = host.simTime() - t0, q0 = -0.5;
        double[] last = null;
        for (int i = 0; i < PIECES; i++) {
            double a = radius(i), P = period(solid ? (INNER + OUTER) / 2 : a), q = q0 + 2 * Math.PI * dt / P;
            double[] p = at(sat, a, q);
            if (last != null) r.line(last, p, alpha(Color.WHITE, 120), 1.6f, false);
            r.dot(p, 7, colour(i), -20);
            last = p;
            if (i == 0) r.label(p, "inner piece", colour(i), 13.5f, 0, -20);
            if (i == PIECES - 1) r.label(p, "outer piece", colour(i), 13.5f, 0, -20);
        }
    }
    static String hours(double sec) { return String.format("%.1f hours", sec / 3600); }

    // ------------------------------------------------------------------ the gap

    boolean outside;                                                     // the test piece: outside the rhythm, or in it
    double testA, testP, testQ0, prevD = Double.NaN;
    final List<double[]> meets = new ArrayList<>();                      // {angle of each pass}

    void pickTest(boolean off) {
        outside = off;
        lineUp();
        testA = off ? 1.04e8 : GAP_IN;
        testP = off ? period(testA) : P_MIMAS / 2;
        testQ0 = angle(rel(t0)) + 2.4;
        prevD = Double.NaN;
        meets.clear();
    }
    void runGap(boolean on) { host.setTime(on ? 5 * 3600 : 0); }

    double testAngle(double t) { return testQ0 + 2 * Math.PI * (t - t0) / testP; }
    /** Record each time the ring piece passes Mimas. */
    void watchPasses() {
        double now = host.simTime(), qm = angle(rel(now)), d = Math.IEEEremainder(testAngle(now) - qm, 2 * Math.PI);
        if (!Double.isNaN(prevD) && prevD < 0 && d >= 0 && d - prevD < Math.PI) {
            meets.add(new double[]{qm});
            if (meets.size() > 40) meets.remove(0);
        }
        prevD = d;
    }

    void gapScene(LessonStudio.R3 r, boolean marks) {
        double[] sat = saturn();
        double now = host.simTime();
        double[] mr = rel(now), m = add(sat, scaleV(mr, 1 / MMU));
        double q = testAngle(now);
        circle(r, sat, len(mr), alpha(MIMAS_C, 120), 1.6f, false);
        if (marks) for (double[] k : meets) {
            r.line(at(sat, testA, k[0]), at(sat, len(mr), k[0]), alpha(PERI_C, 90), 1.4f, false);
            r.dot(at(sat, testA, k[0]), 6, alpha(PERI_C, 230), -10);
        }
        double[] p = at(sat, testA, q);
        r.dot(p, 8, SUN_C, -20);
        r.label(p, "ring piece", SUN_C, 14f, 0, -20);
        r.dot(m, 9, MIMAS_C, -20);
        r.label(m, "Mimas", MIMAS_C, 14f, 0, 24);
    }

    // ------------------------------------------------------------------ the steps

    static final String TO_SCALE = "The marked pieces are drawn far too big. Real ones are smaller than a house.";
    static final String GAP_NOTE = "Mimas and the ring piece are drawn far too big so you can see them.";

    void guided(List<LessonStudio.Step> s) {
        pieceStep = step("Are Saturn's rings solid?", """
                Saturn's rings look like one smooth, solid disc. We have marked a straight row of spots across them, from
                the inner edge to the outer edge.
                """)
                .predict("Let the rings turn. What will happen to the straight row?", 1,
                        "**It winds up into a spiral.** The inner spots run ahead, so the rings can't be one solid piece.",
                        () -> { solid = false; lineUp(); run(true); },
                        "It stays straight, like a spoke of a wheel", "The inner spots run ahead", "The outer spots run ahead")
                .tryIt("Compare the real rings with an imagined solid disc. What happens to the row in each?")
                .key("Saturn's rings are **countless pieces of ice**, each on its own orbit. The inner pieces go around faster.")
                .more("""
                        Most of the pieces are between the size of a grain of sand and the size of a house. They are almost
                        pure water ice, which is why the rings are so bright.

                        This is {k:Kepler's third law} again. It works for planets around the Sun, moons around Jupiter and ring
                        pieces around Saturn.

                        The main rings are about 270,000 km across but mostly only about 10 metres thick. A sheet of paper that
                        thin for its size would be almost 3 km wide.
                        """)
                .maths("""
                        $ P² / a³ is the same for every piece

                        **Inner piece:** 78,000 km from Saturn's centre, 6.2 hours. **Outer piece:** 136,000 km, 14.2 hours.

                        136 / 78 = 1.74. 1.74 × 1.74 × 1.74 = 5.3, and √5.3 = 2.3. So the outer piece takes 2.3 times as long.
                        """)
                .unit(MMU)
                .cam("Saturn", () -> camGoal)
                .enlarge("Saturn", () -> 1)
                .enter(() -> { open(1.55e8); solid = false; })
                .controls(c -> {
                    c.choices("The rings", new String[]{"As they really are", "Imagine a solid disc"}, () -> solid ? 1 : 0, k -> { solid = k == 1; lineUp(); run(true); });
                    c.play("Play", "Pause", () -> host.timeScale() > 0, this::run);
                    c.button("Line them up again", this::lineUp);
                })
                .scene((r, hud, t) -> {
                    boolean told = !pieceStep.predict.open();
                    double dt = host.simTime() - t0, mid = period((INNER + OUTER) / 2);
                    pieces(r);
                    hud.title(solid ? "Imagined: a solid disc" : "The real rings", solid ? ORANGE : ACCENT);
                    hud.row("hours gone by", String.format("%.1f", dt / 3600));
                    hud.row("inner piece, trips", told ? String.format("%.1f", dt / (solid ? mid : period(INNER))) : "?", colour(0));
                    hud.row("outer piece, trips", told ? String.format("%.1f", dt / (solid ? mid : period(OUTER))) : "?", colour(PIECES - 1));
                    hud.note(TO_SCALE);
                });

        gapStep = step("What keeps the big gap open?", """
                The dark band in the rings is the {k:Cassini Division}, 4,600 km wide. The moon **Mimas** orbits outside
                the rings. The yellow piece is at the gap's inner edge.
                """)
                .predict("This piece goes around twice for each trip of Mimas. What do Mimas's tugs do?", 0,
                        "They come at the same place every time, so they **add up**. Pieces that drift into this rhythm are pushed out of it.",
                        () -> { pickTest(false); runGap(true); },
                        "They add up", "They cancel out", "Nothing: Mimas is outside the rings")
                .tryIt("Compare a piece at the gap with one deep in the rings. Where do the red dots land?")
                .key("At the gap's edge, ring pieces keep a **2 to 1** rhythm with Mimas. Its tugs add up and keep the gap open.")
                .more("""
                        This is a {k:resonance}, like the rhythm of Jupiter's moons.

                        The gap isn't quite empty. It has some thin, faint ringlets in it.

                        Moons shape the rings in another way too. A small moon beside a narrow ring can keep its edge sharp, like a
                        sheepdog with its flock. It is called a {k:shepherd moon}. Tiny **Pan** and **Daphnis** even orbit inside
                        the rings, and each has swept its own gap clean.
                        """)
                .maths("""
                        Mimas takes 22.6 hours to go around. Half of that is **11.3 hours**.

                        By {k:Kepler's third law}, a ring piece takes 11.3 hours when it is about 117,000 km from Saturn's centre.
                        The gap begins at 117,600 km, less than 1% away.
                        """)
                .unit(MMU)
                .cam("Saturn", () -> camGoal)
                .enlarge("Saturn", () -> 1)
                .enter(() -> { open(2.05e8); pickTest(false); })
                .live(this::watchPasses)
                .controls(c -> {
                    c.choices("Put the piece", new String[]{"At the gap", "Deep in the rings"}, () -> outside ? 1 : 0, k -> { pickTest(k == 1); runGap(true); });
                    c.play("Play", "Pause", () -> host.timeScale() > 0, this::runGap);
                })
                .scene((r, hud, t) -> {
                    boolean told = !gapStep.predict.open();
                    gapScene(r, told);
                    hud.title("The ring piece", SUN_C);
                    hud.row("one trip", hours(testP));
                    hud.row("one trip of Mimas", hours(P_MIMAS), MIMAS_C);
                    hud.row("trips for each of Mimas's", outside ? String.format("%.2f", P_MIMAS / testP) : "exactly 2", ACCENT);
                    if (told) hud.row("passes so far", String.valueOf(meets.size()), PERI_C);
                    hud.note(GAP_NOTE);
                });

        ast101(s, pieceStep, gapStep,
                step("Check: a race in the rings", """
                        Two pieces of ice start side by side. Piece **A** is near the rings' inner edge. Piece **B** is near the
                        outer edge.
                        """)
                .reviews("Are Saturn's rings solid?")
                .unit(MMU)
                .cam("Saturn", () -> camGoal)
                .enlarge("Saturn", () -> 1)
                .enter(() -> open(1.55e8))
                .quiz("Which one gets back to its starting place first?", 0,
                      "Closer in, Saturn pulls harder and the path is shorter. Piece A needs about 6 hours, and piece B about 14.",
                      "Piece A", "Piece B", "They arrive together", "Neither: the rings don't turn")
                .why(null,
                     "Piece B has the longer path, and Saturn pulls on it less.",
                     "They would only if the rings were one solid disc.",
                     "Something that didn't move would fall into Saturn. What keeps it up?")
                .scene((r, hud, t) -> {
                    double[] sat = saturn();
                    for (int i = 0; i < 2; i++) {
                        double a = i == 0 ? INNER : OUTER;
                        double[] p = at(sat, a, -0.5);
                        circle(r, sat, a, alpha(i == 0 ? PERI_C : ACCENT, 170), 1.6f, true);
                        r.dot(p, 8, i == 0 ? PERI_C : ACCENT, -20);
                        r.label(p, i == 0 ? "A" : "B", i == 0 ? PERI_C : ACCENT, 18f, 0, -24);
                    }
                    hud.note(TO_SCALE);
                }),

                step("Check: a gap in another ring", """
                        Astronomers find a planet with rings around another star. One narrow band of its rings is **almost
                        empty**, and a moon orbits outside them.
                        """)
                .reviews("What keeps the big gap open?")
                .unit(MMU)
                .cam("Saturn", () -> camGoal)
                .enlarge("Saturn", () -> 1)
                .enter(() -> open(2.05e8))
                .quiz("What most likely keeps the gap open?", 3,
                      "Pieces there keep a simple rhythm with the moon. Its small tugs come at the same place each time, so they add up.",
                      "The ice there has melted", "The moon's shadow", "No ice was ever there", "The moon's tugs, adding up in a rhythm")
                .why("Then the ice closer to the star or the planet should be gone too.",
                     "A shadow sweeps over all of the rings, and it can't push ice around.",
                     "Pieces bump and drift, so they would soon fill the gap. Something keeps them out.",
                     null)
                .scene((r, hud, t) -> hud.note("The picture shows Saturn. The other planet is made up.")));

        ast101(s, pieceStep.exam("James Keeler's discovery", """
                        In 1895 the astronomer James Keeler measured how fast different parts of Saturn's rings move. The inner
                        parts were moving **faster** than the outer parts.
                        """, null, () -> { solid = false; lineUp(); run(true); })
                .quiz("What did that prove?", 2,
                      "In a solid disc the outer edge must move fastest, as on a merry-go-round. Separate pieces on their own orbits do the opposite.",
                      "The rings are one solid disc", "The rings are standing still", "The rings are many separate pieces", "The rings are falling into Saturn")
                .why("On a turning solid disc, which moves faster: a point near the middle, or one on the rim?",
                     "He measured their speeds, and they weren't zero.",
                     null,
                     "Moving around Saturn at the right speed is just what keeps them from falling."));
    }

    LessonStudio.LessonDef build() {
        List<LessonStudio.Step> s = new ArrayList<>();

        guided(s);
        return new LessonStudio.LessonDef("Intermediate", "Saturn's Rings",
                "Countless pieces of ice, and a moon that keeps a gap",
                "Mark a line across the rings and watch it wind up, then see how the small moon Mimas keeps the "
              + "widest gap open.",
                new Color(238, 214, 160), s, _ -> { });
    }
}
