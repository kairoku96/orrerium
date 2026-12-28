import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Earthquake waves through the Earth: rays traced shell by shell through the speeds of the Preliminary Reference Earth
 * Model (Dziewonski & Anderson 1981), bending as Snell's law says. S waves stop at the liquid outer core.
 */
final class Quake {
    private Quake() { }

    static final double EARTH = 6371, CORE = 3480, INNER = 1221.5;     // km

    /** PREM's speed (km/s) at a radius (km): of the P waves, or the S waves (0 in the liquid). */
    static double speed(double r, boolean s) {
        double x = r / EARTH;
        double[] c = r < INNER ? s ? new double[]{3.6678, 0, -4.4475, 0} : new double[]{11.2622, 0, -6.3640, 0}
                : r < CORE ? s ? new double[]{0, 0, 0, 0} : new double[]{11.0487, -4.0362, 4.8023, -13.5732}
                : r < 3630 ? s ? new double[]{6.9254, 1.4672, -2.0834, 0.9783} : new double[]{15.3891, -5.3181, 5.5242, -2.5514}
                : r < 5600 ? s ? new double[]{11.1671, -13.7818, 17.4575, -9.2777} : new double[]{24.9520, -40.4673, 51.4832, -26.6419}
                : r < 5701 ? s ? new double[]{22.3459, -17.2473, -2.0834, 0.9783} : new double[]{29.2766, -23.6027, 5.5242, -2.5514}
                : r < 5771 ? s ? new double[]{9.9839, -4.9324, 0, 0} : new double[]{19.0957, -9.8672, 0, 0}
                : r < 5971 ? s ? new double[]{22.3512, -18.5856, 0, 0} : new double[]{39.7027, -32.6166, 0, 0}
                : r < 6151 ? s ? new double[]{8.9496, -4.4597, 0, 0} : new double[]{20.3926, -12.2569, 0, 0}
                : r < 6346.6 ? s ? new double[]{2.1519, 2.3481, 0, 0} : new double[]{4.1875, 3.9382, 0, 0}
                : r < 6356 ? new double[]{s ? 3.9 : 6.8, 0, 0, 0} : new double[]{s ? 3.2 : 5.8, 0, 0, 0};
        return c[0] + x * (c[1] + x * (c[2] + x * c[3]));
    }

    /**
     * One ray from the surface: its places as {angle round the Earth (radians), radius (km), time (s)}. It {@code arrives}
     * unless it is an S wave that met the liquid core, and {@code inner} says whether it met the inner core.
     */
    record Ray(double[][] path, boolean s, boolean arrives, boolean inner) {
        /** Where it comes up, as an angle from the quake (degrees, 0–180). */
        double exit() { double a = Math.toDegrees(path[path.length - 1][0]) % 360; return a > 180 ? 360 - a : a; }
        /** Which layer it turned in: 0 the mantle, 1 the outer core, 2 off the inner core, 3 inside that. */
        int depth() {
            double low = EARTH;
            for (double[] q : path) low = Math.min(low, q[1]);
            return low > CORE + 1e-6 ? 0 : !inner ? 1 : low > INNER - 1e-6 ? 2 : 3;
        }
        double time() { return path[path.length - 1][2]; }
    }

    private static final double[] EDGE = edges();
    private static double[] edges() {
        double[] stops = {0, INNER, CORE, 3630, 5600, 5701, 5771, 5971, 6151, 6346.6, 6356, EARTH};
        List<Double> e = new ArrayList<>(List.of(0.0));
        for (int i = 1; i < stops.length; i++) {
            int n = (int) Math.ceil((stops[i] - stops[i - 1]) / 10);
            for (int k = 1; k <= n; k++) e.add(stops[i - 1] + (stops[i] - stops[i - 1]) * k / n);
        }
        return e.stream().mapToDouble(Double::doubleValue).toArray();
    }

    /** The ray that leaves the surface at {@code steep} degrees from straight down. */
    static Ray trace(double steep, boolean s) {
        // In each thin shell the speed is steady and the ray is straight; r sin(i) / v stays the same all along it.
        double p = EARTH * Math.sin(Math.toRadians(steep)) / speed(EARTH - 1, s);
        List<double[]> way = new ArrayList<>();
        double a = 0, t = 0;
        way.add(new double[]{0, EARTH, 0});
        boolean inner = false;
        double turnA = 0, turnT = 0;
        for (int k = EDGE.length - 1; k > 0; k--) {
            double r1 = EDGE[k], r2 = EDGE[k - 1], v = speed((r1 + r2) / 2, s);
            if (v <= 0) return new Ray(way.toArray(new double[0][]), s, false, false);
            double b = p * v;                                   // how near the centre this straight piece would pass
            if (b >= r1) { turnA = a; turnT = t; inner |= Math.abs(r1 - INNER) < 1e-6; break; }       // turned back at this edge
            if (r1 <= INNER + 1e-6) inner = true;
            if (b >= r2) {                                      // it turns inside the shell
                turnA = a + Math.acos(b / r1); turnT = t + Math.sqrt(r1 * r1 - b * b) / v;
                way.add(new double[]{turnA, b, turnT});
                break;
            }
            a += Math.acos(b / r1) - Math.acos(b / r2);
            t += (Math.sqrt(r1 * r1 - b * b) - Math.sqrt(r2 * r2 - b * b)) / v;
            way.add(new double[]{a, r2, t});
        }
        // Up again the way it came down, turned round.
        for (int i = way.size() - 1; i >= 0; i--) {
            double[] q = way.get(i);
            if (q[0] == turnA && q[2] == turnT) continue;
            way.add(new double[]{2 * turnA - q[0], q[1], 2 * turnT - q[2]});
        }
        return new Ray(way.toArray(new double[0][]), s, true, inner);
    }

    /** A few dozen rays to draw, evenly spread: by where they come up, or for S waves that stop, by the way they leave. */
    static List<Ray> fan(boolean s) {
        List<Ray> out = new ArrayList<>();
        int was = -1;
        double from = 0, left = 0;
        for (double i = 80; i > 0; i -= 0.02) {
            Ray r = trace(i, s);
            int way = r.arrives ? r.depth() : 9;
            double e = Math.toDegrees(r.path[r.path.length - 1][0]);
            if (way == 0 ? e >= (was < 0 ? 12 : from + 6) : way != was || (way == 1 ? Math.abs(e - from) > 7 && left - i > 0.4 : left - i > (way == 9 ? 3 : 1.8))) {
                out.add(r); was = way; from = e; left = i;
            }
        }
        return out;
    }

    /**
     * For each whole degree from the quake, the seconds until the first waves come up there, NaN where none do: strong P
     * waves (through the mantle or the outer core), faint ones (through the inner core, or off it), and S waves.
     */
    static final double[][] ARRIVALS = arrivals();
    private static double[][] arrivals() {
        double[][] t = new double[3][181];
        for (double[] q : t) Arrays.fill(q, Double.NaN);
        for (int kind = 0; kind < 2; kind++) {
            double before = 89.9;
            Ray last = trace(before, kind == 1);
            for (double i = 89.8; i > 0; i -= 0.1) {
                Ray r = trace(i, kind == 1);
                between(t, before, last, i, r);
                before = i; last = r;
            }
        }
        // Right by the quake the rays skim layers too thin to follow; there the times rise evenly.
        for (int row = 0; row < 3; row += 2) {
            t[row][0] = 0;
            for (int d = 1; d < 30; d++) if (Double.isNaN(t[row][d])) {
                int e = d;
                while (Double.isNaN(t[row][e])) e++;
                t[row][d] = t[row][d - 1] + (t[row][e] - t[row][d - 1]) / (e - d + 1);
            }
        }
        t[1][180] = t[1][179];                                  // (straight through the centre, give or take)
        return t;
    }

    /** Fill in the degrees between two rays that go the same way, tracing more between them where they come up far apart. */
    private static void between(double[][] t, double i0, Ray a, double i1, Ray b) {
        if (!a.arrives && !b.arrives) return;
        double e = b.exit(), f = a.exit();
        if ((a.depth() != b.depth() || a.arrives != b.arrives || Math.abs(e - f) > 1) && i0 - i1 > 1e-4) {
            double m = (i0 + i1) / 2;
            Ray c = trace(m, a.s);
            between(t, i0, a, m, c);
            between(t, m, c, i1, b);
            return;
        }
        if (a.depth() != b.depth() || a.arrives != b.arrives || Math.abs(e - f) > 5) return;
        double[] row = t[a.s ? 2 : a.inner ? 1 : 0];
        for (int d = (int) Math.ceil(Math.min(e, f)); d <= Math.max(e, f); d++) {
            double when = e == f ? b.time() : b.time() + (a.time() - b.time()) * (d - e) / (f - e);
            if (!(row[d] <= when)) row[d] = when;
        }
    }
}
