import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Lesson: Inside the Planets (AST101 Days 20–27). Density as the first clue; a melted planet sorting itself, iron to
 * the middle; earthquake waves ({@link Quake}) that show Earth's liquid outer core; and eight worlds cut open.
 */
final class InteriorLesson extends CutLesson {

    InteriorLesson(LessonStudio.Host host) { super(host); }

    LessonStudio.Step densityStep, sinkStep, quakeStep, cutStep, moonCheck, solidCheck;
    static final Color IRON = new Color(255, 150, 66), LIQUID = new Color(255, 190, 80), INNER_C = new Color(255, 236, 190), MANTLE = new Color(176, 84, 52), CRUST = new Color(150, 156, 160);
    static final Color P_C = new Color(255, 226, 120), S_C = new Color(120, 200, 255);

    // ------------------------------------------------------------------ step 1: density

    /** Mass (10²⁴ kg) and mean radius (km), from NASA's planetary fact sheets. */
    record World(String name, double mass, double radius) { double density() { return mass * 1e24 / (4 / 3.0 * Math.PI * Math.pow(radius * 1e3, 3)) / 1000; } }
    static final World[] WORLDS = {
            new World("Mercury", 0.33010, 2439.7), new World("Venus", 4.8673, 6051.8), new World("Earth", 5.9722, 6371.0), new World("Moon", 0.07346, 1737.4),
            new World("Mars", 0.64169, 3389.5), new World("Jupiter", 1898.13, 69911), new World("Saturn", 568.32, 58232), new World("Uranus", 86.811, 25362), new World("Neptune", 102.409, 24622)};
    static final Color[] WORLD_C = {PLANET_C[0], PLANET_C[1], PLANET_C[2], new Color(200, 200, 205), PLANET_C[3], PLANET_C[4], PLANET_C[5], PLANET_C[6], PLANET_C[7]};
    static final String[] NAMES = java.util.Arrays.stream(WORLDS).map(World::name).toArray(String[]::new);
    static final double MYSTERY = 1.9;
    int world = 2;

    static String made(double d) { return d < 1.75 ? "mostly gas and ices" : d < 2.6 ? "ice and rock" : d < 3.6 ? "mostly rock" : d < 4.5 ? "rock and some iron" : "rock and a lot of iron"; }

    /** Each world as a whole ball with its own map, and last the unnamed moon of the check. */
    private final Globe[] balls = new Globe[WORLDS.length + 1];
    private static final double RISE = 0.62, FLOOR = -2.7;                                  // scene units per unit of density; where 0 is

    /** Every world standing at its density, the one chosen large; {@code mystery} adds an unnamed moon, and picks that out instead. */
    void ladder(LessonStudio.R3 r, boolean mystery) {
        open(r);
        int n = WORLDS.length + (mystery ? 1 : 0);
        double wide = (n - 1) * 1.1 / 2;
        String[] names = {"water  1", "surface rock  2.8", "iron  7.9"};
        double[] at = {1, 2.8, 7.9};
        Color[] col = {new Color(110, 180, 255), new Color(214, 170, 130), IRON};
        shelf(r, wide, FLOOR, new Color(255, 255, 255, 14), new Color(255, 255, 255, 60), 60);
        for (int i = 0; i < 3; i++) {
            double z = FLOOR + RISE * at[i];
            shelf(r, wide, z, alpha(col[i], 34), alpha(col[i], 130), 50 - i);
            r.label(new double[]{wide + 0.75, 0.7, z}, names[i], col[i], 13.5f, -58, 0);
        }
        for (int i = 0; i < n; i++) {
            boolean odd = i == WORLDS.length, on = mystery ? odd : i == world;
            Globe b = balls[i];
            if (b == null) {
                b = balls[i] = globe(0);
                if (odd) { b.map = rock(new Color(214, 226, 232), new Color(150, 160, 168), new Color(120, 96, 84), 0.12, 4); b.mapW = 768; b.mapH = 384; }
                else wrap(b, WORLDS[i].name);
                b.layer = new Color[]{odd ? new Color(200, 215, 225) : WORLD_C[i]};
            }
            double d = odd ? MYSTERY : WORLDS[i].density();
            b.x = wide - 1.1 * i; b.z = FLOOR + RISE * d; b.radius = on ? 0.5 : 0.36;
            Color w = odd ? new Color(210, 240, 255) : WORLD_C[i];
            r.line(new double[]{b.x, 0, FLOOR}, new double[]{b.x, 0, b.z}, alpha(w, on ? 220 : 110), on ? 3f : 1.8f);
            b.draw(r);
            if (!odd && WORLDS[i].name.equals("Saturn")) rings(r, b);
            r.label(new double[]{b.x, 0, FLOOR}, odd ? "a moon" : WORLDS[i].name, on ? Color.WHITE : w, on ? 14f : 12.5f, 0, i % 2 == 0 ? 16 : 40);
            if (on) r.label(new double[]{b.x, 0, b.z + b.radius}, String.format("%.1f", d), Color.WHITE, 15f, 0, -16);
        }
    }
    /** A level sheet behind everything on it. */
    private static void shelf(LessonStudio.R3 r, double wide, double z, Color fill, Color edge, double back) {
        double x = wide + 0.75;
        r.poly(new double[][]{{-x, -0.7, z}, {x, -0.7, z}, {x, 0.7, z}, {-x, 0.7, z}}, fill, edge, 1.3f, back);
    }
    private static void rings(LessonStudio.R3 r, Globe g) {
        double[] o = new double[4];
        if (!r.proj(g.x, g.y, g.z, o)) return;
        double px = o[3] * g.radius * 0.055;
        for (int i = 0; i < 20; i++) {
            double at = 1.24 + 0.055 * i;
            if (at > 1.95 && at < 2.03) continue;                                           // the Cassini Division
            g.line(r, Globe.round(at, Math.PI / 2), at < 1.53 ? new Color(222, 202, 160, 60) : mix(new Color(214, 194, 152), new Color(168, 150, 116), 0.5 + 0.5 * Math.sin(2.4 * i)), Math.max(0.5, px * (at < 1.53 ? 0.9 : 1.35)));
        }
    }

    // ------------------------------------------------------------------ step 2: sorting

    /** The iron's share of the young planet: enough for a core like Earth's, 0.55 of the way out. */
    static final double IRON_SHARE = 0.3;
    /** The bits in order from the centre out: {angle, shown distance, 1 if iron}. */
    double[][] mix0 = new double[0][];
    boolean melted = true, sinking;
    double sortIn;
    Random rnd = new Random(3);

    void mixUp(boolean melt, boolean go) {
        melted = melt; sinking = go; sortIn = 0; rnd = new Random(3);
        mix0 = new double[2600][];
        for (int i = 0; i < mix0.length; i++) mix0[i] = new double[]{2 * Math.PI * rnd.nextDouble(), Math.sqrt((i + 0.5) / mix0.length), rnd.nextDouble() < IRON_SHARE ? 1 : 0};
    }

    /** Iron changes places with lighter rock a little below it, again and again; where it is solid nothing can move. */
    void sort(double dt) {
        if (!sinking || !melted) return;
        int n = mix0.length;
        for (sortIn += Math.min(dt, 0.05); sortIn >= 1 / 60.0; sortIn -= 1 / 60.0) {
            for (int i = 0; i < n; i++) {
                int hop = 1 + rnd.nextInt(12);
                if (i >= hop && mix0[i][2] > 0 && mix0[i - hop][2] == 0) { double[] q = mix0[i]; mix0[i] = mix0[i - hop]; mix0[i - hop] = q; }
            }
            for (int i = 0; i < n; i++) mix0[i][1] += (Math.sqrt((i + 0.5) / n) - mix0[i][1]) * 0.2;
        }
    }
    /** How much of the iron is in the middle, where it would all fit: about 30% when mixed, 100% once sorted. */
    double sorted() {
        int iron = 0, in = 0;
        for (double[] q : mix0) if (q[2] > 0) iron++;
        for (int i = 0; i < iron; i++) if (mix0[i][2] > 0) in++;
        return iron == 0 ? 0 : in / (double) iron;
    }

    private final Globe young = globe(52);
    private boolean skinMelted;

    void sinkScene(LessonStudio.R3 r, LessonStudio.Hud hud) {
        double done = sorted();
        hud.title(melted ? "A melted young planet" : "A small, cold world", melted ? IRON : ACCENT);
        hud.row("iron near the middle", String.format("%.0f%%", 100 * done), IRON);
        hud.row("layers", done > 0.97 ? "core and mantle" : done > 0.5 ? "forming" : "none: all mixed");
        if (young.map == null || skinMelted != melted) {
            skinMelted = melted;
            young.map = melted ? rock(new Color(92, 44, 30), new Color(58, 30, 26), new Color(255, 150, 50), 0.16, 1) : rock(new Color(140, 130, 122), new Color(92, 86, 82), new Color(70, 66, 64), 0.1, 2);
            young.mapW = 768; young.mapH = 384;
            shaded(young, melted ? x -> mix(new Color(120, 46, 20), new Color(84, 34, 20), x) : x -> mix(new Color(60, 56, 54), new Color(44, 42, 42), x));
        }
        open(r);
        young.radius = melted ? 1 : 0.75;
        young.draw(r);
        double[] o = new double[4];
        double px = r.proj(0, 0, 0, o) ? o[3] * young.radius * 0.0125 : 3;
        for (int kind = 0; kind < 2; kind++) for (double[] q : mix0) if (q[2] == kind) {
            Color c = kind == 1 ? melted ? new Color(255, 206, 110) : new Color(214, 206, 190) : melted ? new Color(196, 104, 66) : new Color(128, 118, 110);
            young.dot(r, young.face(q[0] < Math.PI ? 1 : -1, q[1] * 0.985, q[0] < Math.PI ? q[0] : 2 * Math.PI - q[0]), kind == 1 ? px * 1.08 : px, c);
        }
        Color rock = melted ? new Color(232, 146, 104) : new Color(170, 160, 150), iron = melted ? new Color(255, 206, 110) : new Color(224, 216, 200);
        if (done > 0.97) {
            beside(r, young, young.face(1, 0.78, 1.2), -0.35, "Mantle", "rock", rock);
            beside(r, young, young.face(1, 0.3, 1.7), 0.25, "Core", "iron", iron);
        } else {
            r.label(CENTRE, "bright: iron", iron, 14f, (int) (o[3] * young.radius * 1.12) + 95, -16);
            r.label(CENTRE, "dull: rock", rock, 14f, (int) (o[3] * young.radius * 1.12) + 95, 12);
        }
        hud.note(melted ? "Hugely sped up: this took millions of years." : "Many asteroids are still mixed like this today.");
    }

    // ------------------------------------------------------------------ step 3: earthquakes

    static final double QUAKE_SPEED = 130, QUAKE_END = 1500;    // seconds of Earth's time in one of ours; when the last waves are up
    double station = 60, since;
    boolean shaking;
    List<Quake.Ray> pFan, sFan;

    void shake() { since = 0; shaking = true; }

    static String minutes(double sec) { return String.format("after %.0f minutes", sec / 60); }
    static String pText(int d) {
        double strong = Quake.ARRIVALS[0][d];
        return Double.isNaN(strong) ? "only very faint" : minutes(strong);
    }
    static String sText(int d) { double t = Quake.ARRIVALS[2][d]; return Double.isNaN(t) ? "never" : minutes(t); }

    /** The Earth with the quake at the top of the cut: S waves on the left face, P waves on the right. */
    private final Globe quaking = globe(62);
    { layers(quaking, new double[]{1, Quake.CORE / Quake.EARTH, Quake.INNER / Quake.EARTH}, new Color[]{new Color(84, 44, 32), new Color(128, 82, 26), new Color(150, 130, 92)}); }

    /** Waves of one kind on one face: every other ray as an arrow, and the front they make together. */
    void drawFan(LessonStudio.R3 v, List<Quake.Ray> fan, int side, Color col) {
        if (since <= 0) return;
        double[] last = null;
        for (int k = 0; k < fan.size(); k++) {
            Quake.Ray r = fan.get(k);
            double[][] way = new double[r.path().length][];
            double[] a = r.path()[0], tip = way[0] = quaking.face(side, 1, 0);
            int n = 1;
            for (int i = 1; i < r.path().length && a[2] < since; i++) {
                double[] q = r.path()[i];
                double f = Math.min(1, (since - a[2]) / Math.max(1e-9, q[2] - a[2]));
                tip = way[n++] = quaking.face(side, (a[1] + (q[1] - a[1]) * f) / Quake.EARTH, a[0] + (q[0] - a[0]) * f);
                a = q;
            }
            boolean going = since < r.time();
            if (going && last != null && apart(last, tip) < 0.3) quaking.line(v, new double[][]{last, LessonStudio.lerp(last, tip, 0.5), tip}, alpha(col, 120), 5);
            last = going ? tip : null;
            if (k % 2 == 1) continue;
            Color c = alpha(col, r.inner() ? 120 : 235);
            quaking.line(v, way, n, new Color(8, 10, 20, 150), 3.8);
            quaking.line(v, way, n, c, 1.9);
            if (!r.arrives() && !going) {                                                   // stopped: a cross
                for (int s = -1; s <= 1; s += 2) {
                    double[] p = quaking.face(side, Quake.CORE / Quake.EARTH, r.path()[r.path().length - 1][0]), d = quaking.face(side, 1, 0), e = quaking.face(side, 1, Math.PI / 2);
                    quaking.line(v, new double[][]{shift(p, d, e, -0.018, -0.018 * s), shift(p, d, e, 0.018, 0.018 * s)}, BAD, 2.6);
                }
                continue;
            }
            int b = n - 2;
            while (b > 0 && apart(way[b], tip) < 0.05) b--;
            if (b >= 0 && apart(way[b], tip) > 0.02) quaking.arrow(v, LessonStudio.lerp(tip, way[b], Math.min(1, 0.05 / apart(way[b], tip))), tip, c, 1.9);
        }
    }
    private static double apart(double[] a, double[] b) { return Math.sqrt(sq(a[0] - b[0]) + sq(a[1] - b[1]) + sq(a[2] - b[2])); }
    private static double[] shift(double[] p, double[] d, double[] e, double u, double w) {
        return new double[]{p[0] + u * d[0] + w * e[0], p[1] + u * d[1] + w * e[1], p[2] + u * d[2] + w * e[2]};
    }

    void quakeScene(LessonStudio.R3 r, LessonStudio.Hud hud, boolean told) {
        if (pFan == null) { pFan = Quake.fan(false); sFan = Quake.fan(true); }
        int d = (int) Math.round(station);
        hud.title("The listening stations", GREEN);
        hud.row("distance from the quake", d + "°");
        hud.row("P waves arrive", told ? pText(d) : "?", P_C);
        hud.row("S waves arrive", told ? sText(d) : "?", S_C);
        hud.row("time since the quake", String.format("%.0f minutes", since / 60));
        open(r);
        if (quaking.map == null) wrap(quaking, "Earth");
        quaking.draw(r);
        drawFan(r, sFan, -1, S_C);
        drawFan(r, pFan, 1, P_C);
        // Where the waves have come up all round the Earth by now, and the ring the stations stand on.
        for (int side = 0; side < 2; side++) for (int k = 180; since > 0 && since < QUAKE_END && k > 0; k--) {
            double t = Quake.ARRIVALS[2 * side][k];
            if (Double.isNaN(t) || t > since || since - t > 60) continue;
            quaking.line(r, quaking.around(1.004, Math.toRadians(k)), alpha(side == 0 ? P_C : S_C, 200), 2.4);
            break;
        }
        double a = Math.toRadians(station);
        quaking.line(r, quaking.around(1.006, a), alpha(GREEN, 150), 1.6);
        for (int side = -1; side <= 1; side += 2) {
            double t = side > 0 ? Quake.ARRIVALS[0][d] : Quake.ARRIVALS[2][d];
            double[] q = quaking.face(side, 1.008, a);
            if (told && !Double.isNaN(t) && since >= t) quaking.dot(r, q, 14, alpha(side > 0 ? P_C : S_C, 120));
            quaking.dot(r, q, 8.5, Color.BLACK);
            quaking.dot(r, q, 7, GREEN);
        }
        double[] top = {0, 0, 1.01};
        quaking.dot(r, top, 7.5, BAD);
        r.label(top, "earthquake", BAD, 14f, 0, -20);
        r.label(quaking.face(-1, 1.22, Math.toRadians(62)), "S waves", S_C, 14.5f, -30, 0);
        r.label(quaking.face(1, 1.22, Math.toRadians(62)), "P waves", P_C, 14.5f, 30, 0);
        double[] stop = quaking.face(-1, Quake.CORE / Quake.EARTH, 0.9);
        if (told && since > 480 && quaking.seen(r, stop)) quaking.name(r, stop, "S waves stop here", new Color(255, 150, 150), -40, 70);
        if (told) {
            beside(r, quaking, quaking.face(1, 0.4, 1.7), 0.35, "Outer core", "liquid iron", new Color(255, 224, 170));
            beside(r, quaking, quaking.face(1, 0.1, 1.9), 0.72, "Inner core", "solid iron", Color.WHITE);
        }
        hud.note("The waves' paths and times come from Earth's measured layers. Real quakes send both kinds every way.");
    }

    // ------------------------------------------------------------------ step 4: cut open

    /** A layer: its outer edge as a share of the radius, its name, what it is, and its colour. */
    record Layer(double edge, String name, String about, Color colour) { }
    record Inside(String name, String core, Layer... layers) { }
    private static final Color GAS_J = new Color(226, 188, 140), LIQ_H = new Color(176, 124, 86), METAL_H = new Color(120, 132, 168), ICES = new Color(96, 190, 206), HEAVY = new Color(120, 92, 78);
    /** Layers' edges from NASA's planet pages and OpenStax Astronomy, from the outside in. */
    static final Inside[] CUTS = {
            new Inside("Mercury", "85% of the way out", new Layer(1, "Crust and mantle", "rock", MANTLE), new Layer(0.85, "Core", "iron, partly liquid", LIQUID)),
            new Inside("Earth", "55% of the way out", new Layer(1, "Crust", "thin, solid rock", CRUST), new Layer(0.993, "Mantle", "rock: solid, but it flows", MANTLE),
                    new Layer(Quake.CORE / Quake.EARTH, "Outer core", "liquid iron", LIQUID), new Layer(Quake.INNER / Quake.EARTH, "Inner core", "solid iron", INNER_C)),
            new Inside("The Moon", "20% of the way out", new Layer(1, "Crust and mantle", "rock", new Color(150, 144, 138)), new Layer(0.19, "Core", "iron", LIQUID)),
            new Inside("Mars", "about halfway out", new Layer(1, "Crust and mantle", "rock", new Color(190, 92, 56)), new Layer(0.53, "Core", "liquid iron and sulfur", LIQUID)),
            new Inside("Jupiter", "small and fuzzy", new Layer(1, "Clouds and gas", "a thin skin", GAS_J), new Layer(0.985, "Liquid hydrogen", "squeezed by the weight above", LIQ_H),
                    new Layer(59 / 71.0, "Metallic hydrogen", "liquid that conducts like metal", METAL_H), new Layer(14 / 71.0, "Core", "rock and ices, mixed in", HEAVY)),
            new Inside("Saturn", "small", new Layer(1, "Clouds and gas", "a thin skin", new Color(236, 214, 160)), new Layer(0.97, "Liquid hydrogen", "squeezed by the weight above", new Color(196, 158, 104)),
                    new Layer(0.5, "Metallic hydrogen", "liquid that conducts like metal", METAL_H), new Layer(16 / 60.0, "Core", "rock and ices", HEAVY)),
            new Inside("Uranus", "rock, 30% of the way out", new Layer(1, "Hydrogen and helium", "gas, then liquid", new Color(176, 226, 232)), new Layer(18 / 26.0, "Ices", "hot, dense and fluid", ICES), new Layer(8 / 26.0, "Core", "rock", HEAVY)),
            new Inside("Neptune", "rock, 40% of the way out", new Layer(1, "Hydrogen and helium", "gas, then liquid", new Color(96, 130, 230)), new Layer(20 / 25.0, "Ices", "hot, dense and fluid", ICES), new Layer(10 / 25.0, "Core", "rock", HEAVY))};
    static final int[] CUT_WORLD = {0, 2, 3, 4, 5, 6, 7, 8};
    int cut = 1;

    private final Globe open = globe(52);
    private int cutNow = -1;

    void cutScene(LessonStudio.R3 r, LessonStudio.Hud hud, boolean told) {
        Inside q = CUTS[cut];
        World w = WORLDS[CUT_WORLD[cut]];
        hud.title(q.name, WORLD_C[CUT_WORLD[cut]]);
        hud.row("width", String.format("%,.0f km", Math.rint(2 * w.radius / 100) * 100));
        hud.row("density", String.format("%.1f × water", w.density()), new Color(110, 180, 255));
        hud.row("core", told ? q.core : "?", LIQUID);
        int n = q.layers.length;
        if (cut != cutNow) {
            cutNow = cut;
            double[] edge = new double[n];
            Color[] col = new Color[n];
            for (int i = 0; i < n; i++) { edge[i] = q.layers[i].edge; col[i] = q.layers[i].colour; }
            layers(open, edge, col);
            open.fuzzy = q.name.equals("Jupiter") ? 0.45 : 0;                               // its core has no sharp edge
            open.wholeCore = open.fuzzy == 0;
            wrap(open, w.name);
        }
        open(r);
        open.draw(r);
        if (q.name.equals("Saturn")) rings(r, open);
        for (int i = 0; i < n; i++) {
            Layer L = q.layers[i];
            boolean told2 = told || i == 0;
            double in = i + 1 < n ? q.layers[i + 1].edge : 0, down = -0.72 + 1.3 * i / Math.max(1, n - 1);
            double[] at = i + 1 < n ? open.face(1, (L.edge + in) / 2, 1.05 + 0.6 * i / n) : open.wholeCore ? Globe.at(L.edge * 1.003, FRONT + 0.5, 1.45) : open.face(1, 0.08, 1.6);
            beside(r, open, at, down, told2 ? L.name : "?", told2 ? L.about : null, mix(L.colour, Color.WHITE, 0.4));
        }
        hud.note("Every world is drawn the same size. " + (cut < 4 ? "The layers are to scale." : "Nobody knows a giant's layers exactly."));
    }

    private final Globe small = globe(52);
    { layers(small, new double[]{1}, new Color[]{new Color(112, 104, 100)}); }

    // ------------------------------------------------------------------ the steps

    void tick(double dt) {
        sort(dt);
        if (shaking) { since += Math.min(dt, 0.05) * QUAKE_SPEED; if (since > QUAKE_END) { since = QUAKE_END; shaking = false; } }
    }

    void guided(List<LessonStudio.Step> s) {
        densityStep = step("How can we tell what a planet is made of?", """
                Nobody has drilled more than 12 km into Earth. But we can weigh a planet by its gravity and measure its size.
                Together they give its {k:density}: how heavy it is for its size.
                """)
                .predict("Rock at Earth's surface is about 3 times as dense as water. The whole Earth is 5.5 times. What does that tell us?", 1,
                        "**Something heavier is deep inside.** Iron fits best: it is dense, and there is plenty of it in the Solar System.",
                        () -> world = 2,
                        "Earth is hollow", "Something heavier is deep inside", "The rocks are full of water")
                .tryIt("Try each world. Which one is less dense than water?")
                .key("**Density** is the first clue to what is inside. A planet of rock and iron is dense. One made mostly of gas and ices is not.")
                .more("""
                        The four planets near the Sun are all dense, with a lot of rock and iron. The four giants are 1.6 or less.

                        The Moon is only 3.3, about the same as rock, so it can't have much iron.

                        Density is only a clue. Things deep in a planet are squeezed by the weight above, which makes them denser than
                        they would be on the ground.
                        """)
                .maths("""
                        $ density = mass / volume

                        Earth's mass is 5.97 × 10²⁴ kg and its volume is 1.08 × 10²¹ m³. That gives **5,510 kg/m³**. Water is 1,000 kg/m³,
                        so Earth is 5.5 times as dense.
                        """)
                .enter(() -> { bare(); world = 2; })
                .controls(c -> c.choices("World", NAMES, () -> world, k -> world = k))
                .scene((r, hud, t) -> {
                    double d = WORLDS[world].density();
                    hud.title(WORLDS[world].name, WORLD_C[world]);
                    hud.row("density", String.format("%.1f × water", d), new Color(110, 180, 255));
                    hud.row("made of", densityStep.predict.open() ? "?" : made(d));
                    ladder(r, false);
                    hud.note("The worlds are drawn the same size. The higher one stands, the denser it is.");
                });

        sinkStep = step("Why is the iron in the middle?", """
                The young planets were so hot that they melted. At first, their rock and iron were mixed together.
                """)
                .predict("What happens inside a melted planet?", 0,
                        "**The iron sinks.** It is heavier than rock, so it falls to the middle and the rock floats up. The planet sorts itself into layers.",
                        () -> mixUp(true, true),
                        "The iron sinks to the middle", "The rock sinks to the middle", "They stay mixed")
                .tryIt("Now try a small world that never melted. What is different?")
                .key("When a planet melts, heavy iron sinks to make the {k:core}, and lighter rock floats above it as the {k:mantle}. This is {k:differentiation}.")
                .more("""
                        It is like oil and vinegar: shake them together, and the heavier one soon settles at the bottom.

                        The lightest rock of all floated to the top and became the thin {k:crust} that we live on.

                        The heat came from rocks crashing into the growing planet, and from radioactive atoms inside it. Small worlds lose
                        their heat quickly, so many asteroids never melted.
                        """)
                .enter(() -> { bare(); mixUp(true, false); })
                .controls(c -> {
                    c.choices("This world was", new String[]{"Melted", "Never melted"}, () -> melted ? 0 : 1, k -> mixUp(k == 0, true));
                    c.button("Start over", () -> mixUp(melted, true));
                })
                .scene((r, hud, t) -> sinkScene(r, hud));

        quakeStep = step("How do we see inside the Earth?", """
                An earthquake sends waves right through the planet. {k:P waves} squeeze and stretch the rock. {k:S waves} shake it from
                side to side, and can't go through a liquid.
                """)
                .predict("After a big earthquake, places on the far side of Earth never feel its S waves. Why?", 1,
                        "**Part of the core is liquid.** The S waves stop there. That is how we know, though nobody has ever been.",
                        this::shake,
                        "They get too weak", "Part of the core is liquid", "Earth is hollow")
                .tryIt("Move the stations around the Earth. Where do neither P nor S waves arrive strongly?")
                .key("Earthquake waves show what is inside Earth: a solid mantle, a **liquid outer core** and a solid **inner core**.")
                .more("""
                        P waves can cross the liquid, but they bend as they enter it. That leaves a ring around the Earth, from about 100° to
                        140° from the quake, where hardly any arrive. It is called the shadow zone.

                        In 1936 Inge Lehmann noticed very faint P waves inside that ring. They had met something solid in the middle:
                        the inner core.

                        The mantle is solid rock, not liquid. But it is hot enough to flow slowly, a few centimetres each year.
                        """)
                .maths("""
                        The core's size comes from where the S waves stop: at about 100°.

                        If the waves went straight, a ray that just touches a core of radius R would come up at an angle A, where

                        $ cos(A / 2) = R / 6,371 km

                        Real waves bend upward, because they go faster deeper down. Allowing for that gives R = **3,480 km**.
                        """)
                .enter(() -> { bare(); station = 60; since = 0; shaking = false; })
                .controls(c -> {
                    c.slider("Stations", 5, 180, () -> station, x -> station = x, x -> String.format("%.0f° from the quake", x));
                    c.button("New earthquake", this::shake);
                })
                .scene((r, hud, t) -> quakeScene(r, hud, !quakeStep.predict.open()));

        cutStep = step("What if you cut a planet open?", """
                Here are eight worlds, each with a slice cut out. They are drawn the same size, so you can compare their layers.
                """)
                .predict("Jupiter is called a gas giant. What is most of it made of?", 1,
                        "**Liquid hydrogen.** The weight above squeezes the gas until it flows like a liquid. Deeper still, it acts like a metal.",
                        () -> cut = 4,
                        "Gas, all the way down", "Liquid hydrogen", "Solid rock")
                .tryIt("Cut open each world. Which one has the biggest core for its size?")
                .key("Rocky worlds have an iron core inside a rocky mantle. Jupiter and Saturn are mostly **liquid hydrogen**. Uranus and Neptune are mostly {k:ices}.")
                .more("""
                        Mercury's core fills most of it. A giant crash may have knocked off much of its rock long ago.

                        Jupiter has no surface to stand on. You would sink through thicker and thicker gas until it was liquid. The Juno
                        spacecraft found that its core has no sharp edge either: it is spread out and mixed with hydrogen.

                        Venus is missing because no one has measured its core. It is probably much like Earth's.
                        """)
                .enter(() -> { bare(); cut = 1; })
                .controls(c -> c.choices("Cut open", java.util.Arrays.stream(CUTS).map(Inside::name).toArray(String[]::new), () -> cut, k -> cut = k))
                .scene((r, hud, t) -> cutScene(r, hud, !cutStep.predict.open() || cut == 1));

        moonCheck = step("Check: a strange moon", """
                A spacecraft measures a moon of a giant planet. Its density is **1.9 times** that of water.
                """)
                .reviews("How can we tell what a planet is made of?")
                .enter(this::bare)
                .quiz("What is this moon most likely made of?", 2,
                      "It is denser than ice and less dense than rock, so a mix of the two fits. Several moons of Jupiter and Saturn are like this.",
                      "Mostly iron", "Only rock", "A mix of ice and rock", "Mostly hydrogen gas")
                .why("Iron is nearly 8 times as dense as water. Is this moon anywhere near that?",
                     "Rock is about 3 times as dense as water. This moon is less, so something lighter is in there too.",
                     null,
                     "A small moon's gravity can't hold on to hydrogen, and gas would be far less dense.")
                .scene((r, hud, t) -> {
                    hud.title("The moon", new Color(210, 240, 255));
                    hud.row("density", "1.9 × water", new Color(110, 180, 255));
                    ladder(r, true);
                    hud.note("The worlds are drawn the same size. The higher one stands, the denser it is.");
                });

        solidCheck = step("Check: a quake on a small world", """
                A lander on a small world feels a quake that happened on the far side. The **S waves** came straight through the middle.
                """)
                .reviews("How do we see inside the Earth?")
                .enter(this::bare)
                .quiz("What does that tell you about its middle?", 0,
                      "S waves can't go through a liquid. These got through, so there is no liquid layer in the way.",
                      "It is not liquid", "It is made of iron", "It is hollow", "It is very hot")
                .why(null,
                     "S waves go through solid iron and solid rock alike. What is the one thing they can't cross?",
                     "A wave needs something to shake. Could it cross an empty space?",
                     "Heat alone doesn't stop or pass S waves. What matters is whether the rock has melted.")
                .scene((r, hud, t) -> {
                    if (small.map == null) { small.map = rock(new Color(150, 140, 132), new Color(104, 97, 93), new Color(78, 74, 72), 0.1, 6); small.mapW = 768; small.mapH = 384; }
                    open(r);
                    small.draw(r);
                    double[] top = {0, 0, 1}, low = {0, 0, -1};
                    for (int side = -1; side <= 1; side += 2) for (int i = 1; i <= 2; i++) small.arrow(r, top, small.face(side, 0.99, Math.PI - 0.38 * i), alpha(S_C, 170), 2);
                    small.arrow(r, top, new double[]{0, 0, -0.95}, S_C, 4);
                    small.dot(r, top, 7, BAD);
                    small.dot(r, low, 8, GREEN);
                    r.label(top, "quake", BAD, 14f, 0, -20);
                    r.label(low, "lander", GREEN, 14f, 0, 24);
                    beside(r, small, CENTRE, 0, "S waves", null, S_C);
                });

        for (LessonStudio.Step q : new LessonStudio.Step[]{sinkStep, quakeStep, solidCheck}) space(q, 1.32);
        space(cutStep, 1.42).cam(() -> view(CUTS[cut].name.equals("Saturn") ? 1.95 : 1.42, 66, 18));
        space(densityStep, 4.4, 76, -14);
        space(moonCheck, 4.9, 76, -14);
        ast101(s, densityStep, sinkStep, quakeStep, cutStep, moonCheck, solidCheck);

        ast101(s, sinkStep.exam("An asteroid of iron", """
                        Most asteroids are rock. But a few are almost pure **iron**, and pieces of them fall to Earth as heavy iron meteorites.
                        """, null, () -> mixUp(true, true))
                .quiz("How was an iron asteroid most likely made?", 3,
                      "Iron collects in the middle only when a world melts. Later crashes broke that world up and left its core bare.",
                      "It is a piece of the Sun", "Iron dust gathered on its own", "It rusted in space", "It is the core of a small world that melted")
                .why("The Sun is almost all hydrogen and helium gas.",
                     "The dust was rock and iron mixed together. What could sort the iron out?",
                     "Rust is iron that has joined with oxygen. That doesn't make pure iron.",
                     null));
    }

    LessonStudio.LessonDef build() {
        List<LessonStudio.Step> s = new ArrayList<>();
        guided(s);
        return new LessonStudio.LessonDef("Beginner", "Inside the Planets",
                "Cores, mantles and what earthquakes tell us",
                "Compare the planets' densities, watch iron sink through a melted world, send earthquake waves through the Earth, and "
              + "cut eight worlds open.",
                new Color(255, 150, 90), s, this::tick);
    }
}
