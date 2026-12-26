import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.stream.IntStream;
import java.util.zip.GZIPInputStream;

/**
 * The measured ground around a lunar landing site, out to 105 km: nested square height grids
 * written by {@code scripts/build_moon_site.py} (LROC NAC stereo heights near the site,
 * SLDEM2015 beyond them), each finer one laid into the next.
 *
 * <p>Places are metres east and north of the site along the Moon's 1737.4 km sphere (azimuthal
 * equidistant); heights are metres above that sphere. Between its nodes the ground is a cubic
 * spline through the measured heights, so it is smooth and passes through every one of them. It
 * has no detail the measurements don't have.</p>
 */
final class MoonTerrain {
    /** The Moon's reference sphere (m). */
    static final double R = 1_737_400;
    /** The ground is drawn out to here (m). */
    static final double REACH = 104_000;
    /** A finer grid eases into the next over this share of its half-width, at its edge. */
    static final double FEATHER = 0.15;

    /**
     * One grid: {@code n × n} nodes {@code step} metres apart, centred on the site, north row
     * first. {@code c} holds the cubic B-spline coefficients (m, relative to {@link #base}),
     * not the heights.
     */
    record Level(int n, double step, float[] c) {
        double half() { return (n - 1) / 2 * step; }
    }

    final double latDeg, lonDeg;
    /** Subtracted from every height in the grids, so that floats keep their precision (m). */
    final double base;
    /** Finest first. */
    final Level[] levels;

    private MoonTerrain(double lat, double lon, double base, Level[] levels) {
        latDeg = lat; lonDeg = lon; this.base = base; this.levels = levels;
    }

    private static DataInputStream open(String name) throws IOException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(
                Files.newInputStream(Assets.path("moon", "surface", name + ".ter.gz")), 1 << 16), 1 << 16));
        if (in.readInt() == 0x54455231) return in;
        in.close();
        throw new IOException(name + ": not a terrain file");
    }

    /** Where a terrain lies: its latitude and longitude (deg), without reading the rest. */
    static double[] site(String name) throws IOException {
        try (DataInputStream in = open(name)) { return new double[]{in.readDouble(), in.readDouble()}; }
    }

    /** Read {@code assets/moon/surface/<name>.ter.gz}. Each grid is worked out while the next is read. */
    static MoonTerrain load(String name) throws IOException {
        try (DataInputStream in = open(name)) {
            double lat = in.readDouble(), lon = in.readDouble(), base = Double.NaN;
            Level[] ls = new Level[in.readInt()];
            java.util.concurrent.CompletableFuture<?>[] work = new java.util.concurrent.CompletableFuture<?>[ls.length];
            for (int l = 0; l < ls.length; l++) {
                int n = in.readInt();
                double step = in.readDouble(), lo = in.readDouble(), unit = in.readDouble();
                byte[] hi = in.readNBytes(n * n), low = in.readNBytes(n * n);
                if (low.length != n * n) throw new IOException(name + ": cut short");
                if (l == 0) base = Math.rint(lo);
                double b = base;
                float[] c = new float[n * n];
                work[l] = java.util.concurrent.CompletableFuture.runAsync(() -> {
                    IntStream.range(0, n).parallel().forEach(y -> {
                        int v = 0;
                        for (int x = 0, i = y * n; x < n; x++, i++) {
                            v = (v + ((hi[i] & 255) << 8 | low[i] & 255)) & 0xFFFF;
                            c[i] = (float) (lo - b + v * unit);
                        }
                    });
                    splineCoefficients(c, n);
                });
                ls[l] = new Level(n, step, c);
            }
            java.util.concurrent.CompletableFuture.allOf(work).join();
            return new MoonTerrain(lat, lon, base, ls);
        }
    }

    // ------------------------------------------------------------------ the spline

    /** Turn heights into the coefficients of the cubic B-spline through them (Unser 1999), in place. */
    static void splineCoefficients(float[] a, int n) {
        IntStream.range(0, n).parallel().forEach(y -> {
            double[] line = new double[n];
            for (int x = 0; x < n; x++) line[x] = a[y * n + x];
            filter(line);
            for (int x = 0; x < n; x++) a[y * n + x] = (float) line[x];
        });
        IntStream.range(0, n).parallel().forEach(x -> {
            double[] line = new double[n];
            for (int y = 0; y < n; y++) line[y] = a[y * n + x];
            filter(line);
            for (int y = 0; y < n; y++) a[y * n + x] = (float) line[y];
        });
    }

    private static void filter(double[] s) {
        final double z = Math.sqrt(3) - 2;
        int n = s.length;
        double sum = s[0], zk = z;
        for (int k = 1; k < Math.min(n, 30); k++, zk *= z) sum += zk * s[k];     // mirrored start
        s[0] = sum;
        for (int k = 1; k < n; k++) s[k] += z * s[k - 1];
        s[n - 1] = z / (z * z - 1) * (s[n - 1] + z * s[n - 2]);
        for (int k = n - 2; k >= 0; k--) s[k] = z * (s[k + 1] - s[k]);
        for (int k = 0; k < n; k++) s[k] *= 6;
    }

    /** Level {@code l}'s {height − base, ∂/∂east, ∂/∂north} at (e, n), into {@code out}. */
    private static void sample(Level l, double e, double n, double[] out) {
        double x = e / l.step + (l.n - 1) / 2, y = (l.n - 1) / 2 - n / l.step;
        int ix = Math.max(1, Math.min(l.n - 3, (int) Math.floor(x))), iy = Math.max(1, Math.min(l.n - 3, (int) Math.floor(y)));
        double fx = x - ix, fy = y - iy, h = 0, hx = 0, hy = 0;
        for (int j = 0; j < 4; j++) {
            double r = 0, rx = 0;
            for (int i = 0; i < 4; i++) {
                double c = l.c[(iy + j - 1) * l.n + ix + i - 1];
                r += c * weight(i, fx);
                rx += c * slope(i, fx);
            }
            h += r * weight(j, fy);
            hx += rx * weight(j, fy);
            hy += r * slope(j, fy);
        }
        out[0] = h; out[1] = hx / l.step; out[2] = -hy / l.step;
    }

    /** The height alone, as {@link #sample} finds it. */
    private static double height(Level l, double e, double n) {
        double x = e / l.step + (l.n - 1) / 2, y = (l.n - 1) / 2 - n / l.step;
        int ix = Math.max(1, Math.min(l.n - 3, (int) Math.floor(x))), iy = Math.max(1, Math.min(l.n - 3, (int) Math.floor(y)));
        double fx = x - ix, fy = y - iy, a = weight(0, fx), b = weight(1, fx), c = weight(2, fx), d = weight(3, fx), h = 0;
        for (int j = 0; j < 4; j++) {
            int o = (iy + j - 1) * l.n + ix - 1;
            h += (l.c[o] * a + l.c[o + 1] * b + l.c[o + 2] * c + l.c[o + 3] * d) * weight(j, fy);
        }
        return h;
    }

    private static double weight(int i, double f) {
        double g = 1 - f;
        return switch (i) {
            case 0 -> g * g * g / 6;
            case 1 -> (4 - 6 * f * f + 3 * f * f * f) / 6;
            case 2 -> (4 - 6 * g * g + 3 * g * g * g) / 6;
            default -> f * f * f / 6;
        };
    }

    private static double slope(int i, double f) {
        double g = 1 - f;
        return switch (i) {
            case 0 -> -g * g / 2;
            case 1 -> (-4 * f + 3 * f * f) / 2;
            case 2 -> (4 * g - 3 * g * g) / 2;
            default -> f * f / 2;
        };
    }

    // ------------------------------------------------------------------ the ground

    /** The share of level {@code l} in the ground at (e, n): 1 inside it, easing to 0 at its edge. */
    static double share(Level l, double e, double n) {
        double t = (1 - Math.max(Math.abs(e), Math.abs(n)) / l.half()) / FEATHER;
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    /** The ground's height (m above the 1737.4 km sphere) {@code e} metres east and {@code n} north of the site. */
    double height(double e, double n) {
        double h = 0, left = 1;
        for (int k = 0; k < levels.length && left > 0; k++) {
            double w = k == levels.length - 1 ? 1 : share(levels[k], e, n);
            if (w == 0) continue;
            h += left * w * height(levels[k], e, n);
            left *= 1 - w;
        }
        return base + h;
    }

    /**
     * How high the skyline stands (radians above the level) toward azimuth {@code az} (radians,
     * from north through east) for an eye {@code eye} metres above the ground at (e, n), the
     * Moon's curve included. {@code out}, if not null, receives the skyline's distance (m).
     */
    double skyline(double e, double n, double eye, double az, double[] out) {
        double top = height(e, n) + eye, best = -Math.PI / 2, at = 0, se = Math.sin(az), cn = Math.cos(az);
        for (double d = 0.5; d < REACH; d += Math.max(0.5, d * 4e-4)) {
            double h = height(e + d * se, n + d * cn), th = d / R;
            double a = Math.atan2(rise(h, top, th), (R + h) * Math.sin(th));
            if (a > best) { best = a; at = d; }
        }
        if (out != null) out[0] = at;
        return best;
    }

    /** How far a point {@code th} radians round the Moon at height {@code h} is above the level of an eye at {@code top} (m). */
    static double rise(double h, double top, double th) {
        double s = Math.sin(th / 2);
        return h * Math.cos(th) - top - 2 * R * s * s;
    }
}
