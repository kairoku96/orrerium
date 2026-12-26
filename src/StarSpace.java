import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import java.util.zip.GZIPInputStream;

/**
 * The stars where they are in space, to see the sky from outside the Solar System: the distances
 * of the stars {@link SkyLight} draws (Gaia DR3 and Hipparcos, through AT-HYG 3.2; see
 * {@code scripts/build_star_distances.py}), and the stars within 100 light-years too faint to be
 * among them.
 *
 * <p>A place is a vector from the Sun in parsecs, on equatorial (ICRS) axes. From there each star
 * is seen along the line to it, and as bright as the inverse square of its distance makes it.
 * There is no dust between the stars: nearby it dims them little.
 *
 * <p>Some stars have no measured distance (13 of the bright ones, and 1 in 12 of the others,
 * nearly all at the faint limit). They stay as the Sun sees them, and so does the Milky Way's
 * diffuse light, the sum of stars too faint and far to draw: both hold while the way travelled
 * is short beside their distance, some hundreds of light-years.
 */
final class StarSpace {
    /** Light-years in a parsec; astronomical units in a parsec. */
    static final double LY = 3.261563777, AU = 206_264.806;
    /** The Sun's absolute magnitude: V = −26.74 at 1 AU. */
    static final double SUN_MV = -26.74 + 5 * Math.log10(10 * AU);

    /** Distances (pc) of the Bright Star Catalogue's stars and of {@link SkyLight}'s others, in their order; 0 unknown. */
    final float[] bright, faint;
    /** The near stars neither holds: directions from the Sun, distance (pc), V, B−V and name ("" if none). */
    double[] nx, ny, nz;
    float[] near, nearV, nearBV;
    String[] nearName;
    /** How many of the near ones are not only there for their planets (see {@link StarPlanets}). */
    int nearFirst;
    /** The planets known around stars, by the star's number in {@link Places}. */
    final java.util.Map<Integer, StarPlanets> planets = new java.util.HashMap<>();
    /** Measured radii (Sun = 1) by name. */
    private final java.util.Map<String, Double> radii = new java.util.HashMap<>();

    private static StarSpace shared;
    private static boolean loadFailed;

    /** The distances, loaded on first use; null if their file is missing. */
    static synchronized StarSpace get() {
        if (shared == null && !loadFailed) {
            try {
                shared = new StarSpace(Assets.path("sky").toFile());
            } catch (Exception e) {
                loadFailed = true;
                System.err.println("Star distances unavailable: " + e);
            }
        }
        return shared;
    }

    private StarSpace(File dir) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(new FileInputStream(new File(dir, "star_distances.bin.gz"))), 1 << 16))) {
            bright = floats(in);
            faint = floats(in);
            int n = in.readInt();
            nx = new double[n]; ny = new double[n]; nz = new double[n];
            near = new float[n]; nearV = new float[n]; nearBV = new float[n];
            for (int i = 0; i < n; i++) {
                double ra = in.readDouble(), de = in.readDouble();
                nx[i] = Math.cos(de) * Math.cos(ra); ny[i] = Math.cos(de) * Math.sin(ra); nz[i] = Math.sin(de);
                near[i] = in.readFloat();
                nearV[i] = in.readShort() / 1000f; nearBV[i] = in.readShort() / 1000f;
            }
            nearName = java.util.Arrays.copyOf(new String(in.readNBytes(in.readInt()), StandardCharsets.UTF_8).split("\n", -1), n);
            nearFirst = n;
        }
        for (String l : java.nio.file.Files.readAllLines(new File(dir, "star_sizes.csv").toPath())) {
            if (l.startsWith("#") || l.isBlank()) continue;
            String[] f = l.split(",");
            radii.put(f[0], Double.valueOf(f[1]));
        }
        StarPlanets.load(new File(dir, "planets.csv").toPath(), this);
    }

    /** Add a star that has planets and is in neither list; returns its number in {@link Places}. */
    int add(List<double[]> more, List<String> names) {
        int n = near.length, m = more.size();
        nx = java.util.Arrays.copyOf(nx, n + m); ny = java.util.Arrays.copyOf(ny, n + m); nz = java.util.Arrays.copyOf(nz, n + m);
        near = java.util.Arrays.copyOf(near, n + m); nearV = java.util.Arrays.copyOf(nearV, n + m); nearBV = java.util.Arrays.copyOf(nearBV, n + m);
        nearName = java.util.Arrays.copyOf(nearName, n + m);
        for (int i = 0; i < m; i++) {
            double[] s = more.get(i);                            // ra, dec (rad), distance, V, B−V
            nx[n + i] = Math.cos(s[1]) * Math.cos(s[0]); ny[n + i] = Math.cos(s[1]) * Math.sin(s[0]); nz[n + i] = Math.sin(s[1]);
            near[n + i] = (float) s[2]; nearV[n + i] = (float) s[3]; nearBV[n + i] = (float) s[4];
            nearName[n + i] = names.get(i);
        }
        return bright.length + faint.length + n;
    }

    // ----------------------------------------------------------------------- stars as other suns

    /**
     * A star close up. {@code radius} (Sun = 1) is measured, or worked out from its brightness and
     * colour; {@code radiance} is its disc's mean brightness beside the Sun's, which gives the light
     * the star is seen to have: V light over the disc's area.
     */
    record Sun(int star, double radius, boolean measured, double kelvin, double mv, double bv, double radiance, double[] rgb, float[] limb) {}

    private Sun lastSun;

    /** Star {@code i} of {@link Places} as a sun. */
    synchronized Sun sun(StarCatalog cat, SkyLight sky, int i) {
        if (lastSun != null && lastSun.star == i) return lastSun;
        int j = i - cat.n, k = j - faint.length;
        double bv = j < 0 ? cat.bv[i] : k < 0 ? sky.tychoBV(j) : nearBV[k];
        double mv = magnitude(magnitude(cat, sky, i), distance(i), 10);
        StarPlanets p = planets.get(i);
        String name = name(cat, i);
        Double r = j < 0 && twin(cat, i, name) ? null : radii.get(name);
        if (r == null && p != null) r = p.radius;
        double rad = r != null ? r : radius(mv, bv), t = SkyLight.bvTemperature(bv);
        float[] c = new float[3];
        SkyLight.starColour(bv, c);
        return lastSun = new Sun(i, rad, r != null, p != null ? p.kelvin : t, mv, bv, Math.pow(10, -0.4 * (mv - SUN_MV)) / (rad * rad),
                new double[]{c[0], c[1], c[2]}, SolarDisc.limbTable(t));
    }

    /** True if a brighter star of the catalogue has the same name as {@code i}: a double's fainter one. */
    private boolean twin(StarCatalog cat, int i, String name) {
        for (int j = 0; j < cat.n; j++) if (cat.vmag[j] < cat.vmag[i] && name(cat, j).equals(name)) return true;
        return false;
    }

    /** Distance (pc) from the Sun of star {@code i} of {@link Places}; 0 unknown. */
    double distance(int i) {
        int j = i - bright.length, k = j - faint.length;
        return j < 0 ? bright[i] : k < 0 ? faint[j] : near[k];
    }

    /** Angular diameter of the Sun at 10 pc (mas). */
    private static final double SUN_MAS = 2 * 6.957e8 / 1.495978707e11 / 10 * 1000;

    /**
     * A star's radius (Sun = 1) from its absolute magnitude and colour. The colour tells how bright
     * its surface is, and so what size gives that much light: Boyajian et al.'s (2014) relation from
     * stars measured by interferometry, to B−V = 1.15 for giants and 1.3 for the rest. Redder than
     * that B−V says little of the surface: cool giants take a relation, and red dwarfs a radius for
     * their magnitude, fitted to the 125 and 119 such stars with a radius in the NASA Exoplanet
     * Archive (they scatter by 8%). White dwarfs are all about as large as Earth.
     */
    static double radius(double mv, double bv) {
        if (mv > 10 && bv < 1.1) return 0.0125;
        if (mv > 8) return Math.max(0.1, Math.pow(10, 0.6204 - 0.09572 * mv));
        double b = Math.max(-0.35, Math.min(1.3, bv)), log = 0.49612 + b * (1.11136 + b * (-1.18694 + b * (0.91974 - b * 0.19526)));
        if (mv < 4 && bv > 1.15) log = 0.6783 + 0.45675 * Math.min(bv, 2.2);
        return Math.pow(10, log - 0.2 * mv) / SUN_MAS;
    }

    private static float[] floats(DataInputStream in) throws IOException {
        float[] a = new float[in.readInt()];
        for (int i = 0; i < a.length; i++) a[i] = in.readFloat();
        return a;
    }

    /** Stars as {@link SkyLight} draws them: directions, and linear light in V = 10 stars. */
    static final class Points {
        final float[] x, y, z, r, g, b;
        final int n;
        Points(int n) { this(new float[n], new float[n], new float[n], new float[n], new float[n], new float[n], n); }
        Points(float[] x, float[] y, float[] z, float[] r, float[] g, float[] b, int n) {
            this.x = x; this.y = y; this.z = z; this.r = r; this.g = g; this.b = b; this.n = n;
        }
    }

    /**
     * The stars {@code from} the Sun, at distances {@code pc}, as seen from {@code at}.
     * Nearer than 1 AU a star's light is held: it is no longer a point.
     */
    static Points seen(Points from, float[] pc, double[] at) {
        Points o = new Points(from.n);
        int parts = Math.max(1, from.n / 8192);
        IntStream.range(0, parts).parallel().forEach(part -> {
            for (int i = (int) ((long) from.n * part / parts), to = (int) ((long) from.n * (part + 1) / parts); i < to; i++) {
                double d = pc[i], x = from.x[i], y = from.y[i], z = from.z[i], k = 1;
                if (d > 0) {
                    x = x * d - at[0]; y = y * d - at[1]; z = z * d - at[2];
                    double r = Math.sqrt(x * x + y * y + z * z), q = d / Math.max(r, 1 / AU);
                    if (r > 0) { x /= r; y /= r; z /= r; }
                    k = q * q;
                }
                o.x[i] = (float) x; o.y[i] = (float) y; o.z[i] = (float) z;
                o.r[i] = (float) (from.r[i] * k); o.g[i] = (float) (from.g[i] * k); o.b[i] = (float) (from.b[i] * k);
            }
        });
        return o;
    }

    /**
     * The near stars that are not among the sky's points, and the Sun last, from {@code at}. The
     * map of the diffuse light holds these stars as the Sun sees them, so only what they gain on
     * that is drawn: none of it from the Sun, nearly all once they are bright enough to see.
     */
    Points others(double[] at) {
        int n = near.length;
        Points o = new Points(n + 1);
        float[] c = new float[3];
        for (int i = 0; i <= n; i++) {
            boolean sun = i == n;
            double d = sun ? 0 : near[i], x = (sun ? 0 : nx[i] * d) - at[0], y = (sun ? 0 : ny[i] * d) - at[1], z = (sun ? 0 : nz[i] * d) - at[2];
            double r = Math.max(Math.sqrt(x * x + y * y + z * z), 1 / AU), light;
            if (sun) {
                light = flux(SUN_MV + 5 * Math.log10(r / 10));
                double[] s = new double[3];
                SkyLight.blackbody(5772, s);
                for (int k = 0; k < 3; k++) c[k] = (float) s[k];
            } else {
                light = flux(nearV[i]) * Math.max(0, d * d / (r * r) - 1);
                SkyLight.starColour(nearBV[i], c);
            }
            o.x[i] = (float) (x / r); o.y[i] = (float) (y / r); o.z[i] = (float) (z / r);
            o.r[i] = (float) (light * c[0]); o.g[i] = (float) (light * c[1]); o.b[i] = (float) (light * c[2]);
        }
        return o;
    }

    /**
     * The most light of a star the dark-adapted eye's sky shows, in V = 10 stars: magnitude −2.2.
     * Nearer to a star the eye adapts to it, and it grows no brighter until it outshines that in
     * the exposure for sunlit bodies.
     */
    static final double HOLD = flux(-2.2);

    /** {@link #HOLD} the light of the stars of {@code p}; {@code body} is the bodies' exposure over the sky's. */
    static Points hold(Points p, double body) {
        IntStream.range(0, p.n).parallel().forEach(i -> {
            double l = 0.2126 * p.r[i] + 0.7152 * p.g[i] + 0.0722 * p.b[i];
            if (l <= HOLD) return;
            double k = held(l, body) / l;
            p.r[i] *= (float) k; p.g[i] *= (float) k; p.b[i] *= (float) k;
        });
        return p;
    }

    /** The light {@code l} of one star so held. */
    static double held(double l, double body) { return Math.max(Math.min(l, HOLD), l * body); }

    // ------------------------------------------------------------------------ the nearest star

    /** The place (pc) of every star of known distance; the bright ones' numbers come first, then the others', then the near ones'. */
    static final class Places {
        final double[] x, y, z;
        final int n, brights, faints;
        Places(Points b, Points f, StarSpace s) {
            brights = b.n; faints = f.n; n = b.n + f.n + s.near.length;
            x = new double[n]; y = new double[n]; z = new double[n];
            for (int i = 0; i < n; i++) {
                int j = i - brights, k = j - faints;
                double d = j < 0 ? s.bright[i] : k < 0 ? s.faint[j] : s.near[k];
                if (!(d > 0)) d = 1e9;                           // unknown: nowhere near
                x[i] = d * (j < 0 ? b.x[i] : k < 0 ? f.x[j] : s.nx[k]);
                y[i] = d * (j < 0 ? b.y[i] : k < 0 ? f.y[j] : s.ny[k]);
                z[i] = d * (j < 0 ? b.z[i] : k < 0 ? f.z[j] : s.nz[k]);
            }
        }

        /** The star nearest to {@code at}. */
        int nearest(double[] at) {
            int parts = 16;
            int[] best = new int[parts];
            IntStream.range(0, parts).parallel().forEach(p -> {
                double ax = at[0], ay = at[1], az = at[2], least = Double.MAX_VALUE;
                for (int i = (int) ((long) n * p / parts), to = (int) ((long) n * (p + 1) / parts); i < to; i++) {
                    double dx = x[i] - ax, dy = y[i] - ay, dz = z[i] - az, d = dx * dx + dy * dy + dz * dz;
                    if (d < least) { least = d; best[p] = i; }
                }
            });
            int b = best[0];
            for (int i : best) if (away(i, at) < away(b, at)) b = i;
            return b;
        }

        /** The distance (pc) from {@code at} to star {@code i}. */
        double away(int i, double[] at) { double dx = x[i] - at[0], dy = y[i] - at[1], dz = z[i] - at[2]; return Math.sqrt(dx * dx + dy * dy + dz * dz); }
    }

    /** Star {@code i} of {@link Places}: its magnitude from the Sun. */
    double magnitude(StarCatalog cat, SkyLight sky, int i) {
        int j = i - cat.n, k = j - faint.length;
        return j < 0 ? cat.vmag[i] : k < 0 ? sky.tycho(j, new double[3]) : nearV[k];
    }

    /** Star {@code i} of {@link Places}: its name, or "" for want of one. */
    String name(StarCatalog cat, int i) {
        int j = i - cat.n, k = j - faint.length;
        if (j >= 0 && k < 0 && planets.containsKey(i)) return planets.get(i).name;
        if (j < 0) return !cat.properName[i].isEmpty() ? cat.properName[i] : !cat.designation[i].isEmpty() ? cat.designation[i] : "HR " + cat.hr[i];
        return k < 0 ? "" : nearName[k];
    }

    /** Light of a star of magnitude {@code v}, in V = 10 stars. */
    static double flux(double v) { return Math.pow(10, -0.4 * (v - 10)); }

    /** Magnitude at {@code r} pc of a star that has magnitude {@code v} at {@code d} pc. */
    static double magnitude(double v, double d, double r) { return v + 5 * Math.log10(r / d); }

    /** Where bright star {@code i} of {@code cat} is at {@code years} after J2000 (pc), or null if its distance is unknown. */
    double[] place(StarCatalog cat, int i, double years) {
        if (!(bright[i] > 0)) return null;
        double[] e = cat.directionAt(i, years), q = Astro.eclToEq(e[0], e[1], e[2]);
        return new double[]{q[0] * bright[i], q[1] * bright[i], q[2] * bright[i]};
    }

    // ------------------------------------------------------------------------- constellations

    /** The corners of a constellation figure: the bright star at each, or −1 and its direction where there is none. */
    record Figure(String abbr, int[] star, double[][] dir) {}

    private List<Figure> figures;

    /** The constellation figures as lines from star to star. */
    synchronized List<Figure> figures(StarCatalog cat) {
        if (figures != null) return figures;
        double[][] s = new double[cat.n][];
        for (int i = 0; i < cat.n; i++) s[i] = cat.directionAt(i, 0);
        List<Figure> out = new ArrayList<>();
        for (StarCatalog.Figure f : cat.figures) {
            int[] star = new int[f.points().length];
            double[][] dir = new double[star.length][];
            for (int k = 0; k < star.length; k++) {
                double[] p = f.points()[k];
                star[k] = -1;
                double best = Double.MAX_VALUE;                  // the brightest star within 3′ of the corner
                for (int i = 0; i < cat.n; i++) {
                    double dx = s[i][0] - p[0], dy = s[i][1] - p[1], dz = s[i][2] - p[2];
                    if (dx * dx + dy * dy + dz * dz < 7.6e-7 && cat.vmag[i] < best) { best = cat.vmag[i]; star[k] = i; }
                }
                dir[k] = Astro.eclToEq(p[0], p[1], p[2]);
            }
            out.add(new Figure(f.abbr(), star, dir));
        }
        return figures = out;
    }

    /** The direction (equatorial) of corner {@code k} of figure {@code f}, seen from {@code at}. */
    double[] corner(StarCatalog cat, Figure f, int k, double[] at, double years) {
        double[] p = f.star[k] < 0 ? null : place(cat, f.star[k], years);
        if (p == null) return f.dir[k];
        for (int c = 0; c < 3; c++) p[c] -= at[c];
        double r = Math.sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2]);
        return r > 0 ? new double[]{p[0] / r, p[1] / r, p[2] / r} : f.dir[k];
    }
}
