import java.awt.*;
import java.util.function.DoubleFunction;

/**
 * What the lessons on the insides of stars and planets share: a {@link Globe} with a wedge out of it, standing in space
 * where the Sun was, which can be turned and zoomed like everything else; its maps, and names in a column beside it.
 */
abstract class CutLesson extends LessonKit {
    CutLesson(LessonStudio.Host host) { super(host); }

    /** Where the viewer stands at yaw 0, seen from the globe: every wedge opens this way. */
    static final double FRONT = Math.PI / 2;
    static final double[] CENTRE = {0, 0, 0};

    /** Empty space: no Sun, planets or orbits. */
    void bare() { host.showOnly(null); host.setOrbits(false, false); host.setTime(0); host.sunShown(false); }

    /** A camera goal: {@code fit} scene units from the middle of the view to its edge, looking a little from the side and from above. */
    static double[] view(double fit, double pitch, double yaw) { return new double[]{0, 0, fit * R_SUN, pitch, yaw}; }

    static LessonStudio.Step space(LessonStudio.Step s, double fit) { return space(s, fit, 66, 18); }
    static LessonStudio.Step space(LessonStudio.Step s, double fit, double pitch, double yaw) {
        return s.unit(R_SUN).notToScale().cam(() -> view(fit, pitch, yaw));
    }

    /** Nothing in these scenes is behind the Sun, which isn't there. */
    static void open(LessonStudio.R3 r) { r.occluder(-1e9, -1e9, 0, Double.MAX_VALUE); }

    static Globe globe(double halfDegrees) {
        Globe g = new Globe();
        g.toward = FRONT; g.half = Math.toRadians(halfDegrees);
        return g;
    }
    static void layers(Globe g, double[] edge, Color[] c) { g.edge = edge; g.layer = c; }
    /** Colours that change all the way in, {@code n} steps of them, and at {@code sharp} places all at once. */
    static void shaded(Globe g, DoubleFunction<Color> at, double... sharp) {
        java.util.TreeSet<Double> r = new java.util.TreeSet<>();
        for (int i = 0; i <= 24; i++) r.add(i / 24.0);
        for (double e : sharp) { r.add(e - 0.004); r.add(e + 0.004); }
        double[] edge = r.descendingSet().stream().mapToDouble(Double::doubleValue).toArray();
        g.edge = edge; g.smooth = true;
        g.layer = java.util.Arrays.stream(edge).mapToObj(at).toArray(Color[]::new);
    }
    static Color between(double x, double[] at, Color[] c) {
        for (int i = 1; i < at.length; i++) if (x <= at[i]) return mix(c[i - 1], c[i], clamp((x - at[i - 1]) / (at[i] - at[i - 1]), 0, 1));
        return c[c.length - 1];
    }

    /** Wrap the body's own map round it, if there is one. */
    void wrap(Globe g, String body) {
        LessonStudio.Host.BodyMap m = host.map(body);
        g.map = m == null ? null : m.px();
        if (m != null) { g.mapW = m.w(); g.mapH = m.h(); }
    }

    /** A made-up rocky surface: two colours in patches, and a third along cracks {@code crack} wide. */
    static int[] rock(Color a, Color b, Color c, double crack, int seed) {
        int w = 768, h = 384;
        int[] px = new int[w * h];
        SolarSystemSimulation.parallelRows(0, h, w, (from, to) -> {
            for (int j = from; j < to; j++) for (int i = 0; i < w; i++) {
                double[] p = Globe.at(1, 2 * Math.PI * (i + 0.5) / w - Math.PI, Math.PI * (j + 0.5) / h);
                double n = 0, k = 0;
                for (int o = 0; o < 4; o++) n += noise(p, 3 << o, seed + o) / (1 << o);
                for (int o = 0; o < 2; o++) k += noise(p, 4 << o, seed + 9 + o) / (1 << o);
                Color q = mix(a, b, clamp(0.5 + 0.7 * n, 0, 1));
                double f = clamp(1 - Math.abs(k) / Math.max(1e-9, crack), 0, 1);
                px[j * w + i] = mix(q, c, f * f).getRGB();
            }
        });
        return px;
    }
    /** Smooth noise, about −1 to 1. */
    private static double noise(double[] p, double k, int seed) {
        double x = p[0] * k + 100, y = p[1] * k + 100, z = p[2] * k + 100;
        int i = (int) x, j = (int) y, l = (int) z;
        double u = x - i, v = y - j, w = z - l, s = 0;
        u = u * u * (3 - 2 * u); v = v * v * (3 - 2 * v); w = w * w * (3 - 2 * w);
        for (int c = 0; c < 8; c++) {
            int a = c & 1, b = c >> 1 & 1, d = c >> 2, h = (i + a) * 374761393 + (j + b) * 668265263 + (l + d) * 1274126177 + seed * 974711;
            h = (h ^ h >>> 13) * 1274126177;
            s += ((h ^ h >>> 16) & 0xFFFF) / 32767.5 * (a == 0 ? 1 - u : u) * (b == 0 ? 1 - v : v) * (d == 0 ? 1 - w : w);
        }
        return s - 1;
    }

    /** A name to the right of the globe, {@code down} of its radius below its middle, with a line to a place on it and what it is under it. */
    static void beside(LessonStudio.R3 r, Globe g, double[] p, double down, String name, String about, Color c) {
        double[] q = g.scene(p), o = new double[4], m = new double[4];
        if (!g.seen(r, p) || !r.proj(q[0], q[1], q[2], o) || !r.proj(g.x, g.y, g.z, m)) return;
        double R = m[3] * g.radius, x = Math.min(m[0] + 1.12 * R + 95, r.w - 110), y = m[1] + down * R;
        g.name(r, p, name, c, x - o[0], y - o[1]);
        if (about != null) r.label(q, about, DIM, 12.5f, (int) (x - o[0]), (int) (y - o[1]) + 23);
    }
}
