import java.util.stream.IntStream;

/**
 * How high the ground stands toward the Sun, seen from every place around a {@link MoonTerrain}:
 * what decides where its mountains' shadows fall. The Sun is hidden from a place by as much of its
 * disc as is below that horizon.
 *
 * <p>There is one square map per height grid, turned so that its rows run along the Sun's azimuth
 * (u toward the Sun, v to the right of it). Along each row the ground is a curve in a vertical
 * plane, the Moon's own curve included, and the horizon seen from a point is its tangent to the
 * upper convex hull of the ground beyond. The hull is built up as the row is walked away from the
 * Sun, so a whole map costs little more than reading the heights, and no peak is stepped over.</p>
 *
 * <p>A map leaves out the ground nearer than {@link Map#skip}, which the renderer looks at itself,
 * at every pixel where it could matter: {@link Map#all}, which leaves none out, tells it where the
 * Sun is far enough above or below the horizon that it can't. The Sun's azimuth is taken as the same over the whole ground; it differs by
 * 0.15° at 20 km with the Sun 13° up.</p>
 */
final class MoonHorizon {
    /**
     * {@code n × n} nodes {@code step} metres apart, centred on the site: row {@code v}, column
     * {@code u}; {@code a} the horizon's angle above the level there (radians), and {@code all} the
     * same with the ground nearer than {@code skip} counted too, from the next node on.
     */
    record Map(int n, double step, double skip, float[] a, float[] all) { }

    /** The spacing of each grid's map, in the grid's own steps. */
    private static final int[] COARSER = {2, 2, 1};
    /** A map leaves out this many of its own steps toward the Sun. */
    private static final int SKIP = 15;

    /** How much wider a quick draft's spacing is. */
    static final int DRAFT = 3;

    final double az;
    final boolean draft;
    final Map[] maps;

    MoonHorizon(MoonTerrain g, double az) { this(g, az, false); }

    /** {@code draft}: coarser, in about a ninth of the time, for a Sun that is moving fast. */
    MoonHorizon(MoonTerrain g, double az, boolean draft) {
        this.az = az;
        this.draft = draft;
        maps = new Map[g.levels.length];
        for (int l = 0; l < maps.length; l++) maps[l] = map(g, l, az, draft ? DRAFT : 1);
    }

    private static Map map(MoonTerrain g, int l, double az, int wider) {
        boolean last = l == g.levels.length - 1;
        double step = g.levels[l].step() * COARSER[l] * wider, half = last ? MoonTerrain.REACH : g.levels[l].half() * Math.sqrt(2);
        int k = (int) Math.ceil(half / step) + 1, n = 2 * k + 1;
        float[] out = new float[n * n], all = new float[n * n];
        double se = Math.sin(az), cn = Math.cos(az), R = MoonTerrain.R, far = g.levels[g.levels.length - 1].step();
        IntStream.range(0, n).parallel().forEach(row -> {
            double v = (row - k) * step, edge = Math.sqrt(Math.max(0, MoonTerrain.REACH * MoonTerrain.REACH - v * v));
            double[] hx = new double[n + (int) (MoonTerrain.REACH / far) + 2], hy = new double[hx.length], px = new double[n], py = new double[n], ax = new double[hx.length], ay = new double[hx.length];
            int top = 0, atop = 0;
            for (double u = edge; u > (k + 0.5) * step; u -= far) {
                double h = g.height(u * se + v * cn, u * cn - v * se);
                top = add(hx, hy, top, u, h); atop = add(ax, ay, atop, u, h);
            }
            for (int i = n - 1; i >= 0; i--) {
                double u = (i - k) * step, th = u / R;
                if (last && Math.abs(u) > edge) { out[row * n + i] = all[row * n + i] = -1; px[i] = Double.NaN; continue; }
                double h = g.height(u * se + v * cn, u * cn - v * se);
                px[i] = u; py[i] = h;
                int j = i + SKIP;
                if (j < n && !Double.isNaN(px[j])) top = add(hx, hy, top, px[j], py[j]);
                if (i + 1 < n && !Double.isNaN(px[i + 1])) atop = add(ax, ay, atop, px[i + 1], py[i + 1]);
                double x = (R + h) * Math.sin(th), y = h * Math.cos(th) - 2 * R * sq(Math.sin(th / 2));
                out[row * n + i] = top == 0 ? -1 : (float) (tangent(hx, hy, top, x, y) + th);
                all[row * n + i] = atop == 0 ? -1 : (float) (tangent(ax, ay, atop, x, y) + th);
            }
        });
        return new Map(n, step, SKIP * step, out, all);
    }

    /** The angle of the hull's tangent from (x, y): going round it from its near end the slope from there rises to the tangent, then falls. */
    private static double tangent(double[] hx, double[] hy, int top, double x, double y) {
        int lo = 0, hi = top - 1;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if ((hy[mid + 1] - y) * (hx[mid] - x) >= (hy[mid] - y) * (hx[mid + 1] - x)) lo = mid + 1; else hi = mid;
        }
        return Math.atan2(hy[lo] - y, hx[lo] - x);
    }

    /** Add the ground at distance {@code u}, height {@code h} to the hull (farthest first); the new size. */
    private static int add(double[] hx, double[] hy, int top, double u, double h) {
        double th = u / MoonTerrain.R, x = (MoonTerrain.R + h) * Math.sin(th), y = h * Math.cos(th) - 2 * MoonTerrain.R * sq(Math.sin(th / 2));
        while (top >= 2 && (hy[top - 1] - y) * (hx[top - 2] - x) <= (hy[top - 2] - y) * (hx[top - 1] - x)) top--;
        hx[top] = x; hy[top] = y;
        return top + 1;
    }

    private static double sq(double x) { return x * x; }

    /**
     * The share of the Sun's light reaching the ground at (e, n), found the slow way: by looking
     * along the ground toward the Sun in small steps. What the maps are checked against.
     */
    static double sunShareSlow(MoonTerrain g, MoonLight s, double e, double n) {
        double az = s.sunAz(), se = Math.sin(az), cn = Math.cos(az), h0 = g.height(e, n), rho = Math.hypot(e, n), th0 = rho / MoonTerrain.R;
        double up = Math.asin(Math.cos(th0) * s.sun()[2] + (rho > 0 ? Math.sin(th0) * (s.sun()[0] * e + s.sun()[1] * n) / rho : 0));
        double best = -1;
        for (double d = 0.25; d < MoonTerrain.REACH; d += Math.max(0.25, d * 1.5e-3)) {
            double x = e + d * se, y = n + d * cn;
            if (Math.hypot(x, y) > MoonTerrain.REACH) break;
            double th = d / MoonTerrain.R, h = g.height(x, y);
            best = Math.max(best, Math.atan2(MoonTerrain.rise(h, h0, th), (MoonTerrain.R + h) * Math.sin(th)));
        }
        return MoonLight.sunShare((up - best) / s.sunRadius());
    }
}
