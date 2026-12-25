import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The planets of another star, on their measured orbits (NASA Exoplanet Archive; see
 * {@code scripts/build_planet_systems.py}).
 *
 * <p>What is measured of a distant orbit is its period, its size, its shape and which way its long
 * axis points as seen from here, when the planet passes in front of its star or is nearest to it, and for
 * some its tilt to our line of sight. The way it is turned on our sky is known for almost none:
 * all are drawn with their nodes due north. A tilt nobody has measured is taken from the star's
 * other planets, or is {@link #TILT}, the middle of what chance gives.
 */
final class StarPlanets {
    static final double TILT = 60;

    /** The star's number in {@link StarSpace.Places}, its radius (Sun = 1), temperature (K) and the archive's name for it. */
    int star;
    final double radius, kelvin;
    final String name;
    final List<Planet> planets = new ArrayList<>();
    /** Whether any of its orbits has a measured tilt. */
    boolean tiltKnown;

    /**
     * A planet: period (s), orbit's half length (AU), eccentricity, tilt (rad; 90° passes in front of
     * the star), argument of periastron (rad), a time (s after J2000) of periastron, radius (Earth = 1)
     * and whether that is measured, the year it was found. {@code timed}: where on its orbit it is, is known.
     */
    record Planet(String name, double period, double a, double e, double tilt, double omega, double start, boolean timed, double radius, boolean sized, int year) {
        /** Where it is at time {@code t}: AU from the star, along north, along east (as seen from the Sun) and toward the Sun. */
        double[] at(double t) { return on(anomaly(2 * Math.PI * ((t - start) / period - Math.floor((t - start) / period)), e)); }

        /** The point of its orbit at eccentric anomaly {@code ea}. */
        double[] on(double ea) {
            double x = a * (Math.cos(ea) - e), y = a * Math.sqrt(1 - e * e) * Math.sin(ea), c = Math.cos(omega), s = Math.sin(omega);
            double along = x * c - y * s, up = x * s + y * c;    // up is toward us when the orbit is edge on
            return new double[]{along, up * Math.cos(tilt), up * Math.sin(tilt)};
        }
    }

    private StarPlanets(int star, double radius, double kelvin, String name) { this.star = star; this.radius = radius; this.kelvin = kelvin; this.name = name; }

    /** Kepler's equation: the eccentric anomaly at mean anomaly {@code m}. */
    static double anomaly(double m, double e) {
        double ea = e > 0.8 ? Math.PI : m;
        for (int i = 0; i < 50; i++) {
            double d = (ea - e * Math.sin(ea) - m) / (1 - e * Math.cos(ea));
            ea -= d;
            if (Math.abs(d) < 1e-12) break;
        }
        return ea;
    }

    private static double num(String s, double none) { return s.isEmpty() ? none : Double.parseDouble(s); }
    private static double time(double jd) { return (jd - 2451545.0) * 86_400; }

    /** Read the file into {@code space}, which gets the stars it does not hold as well. */
    static void load(Path file, StarSpace space) throws IOException {
        List<double[]> more = new ArrayList<>();
        List<String> names = new ArrayList<>();
        List<StarPlanets> added = new ArrayList<>();
        List<String[]> rows = new ArrayList<>();
        StarPlanets s = null;
        for (String l : Files.readAllLines(file)) {
            if (l.startsWith("#")) continue;
            String[] f = l.split(",", -1);
            if (f[0].equals("S")) {
                if (s != null) s.fill(rows);
                rows.clear();
                double kelvin = num(f[6], 5772), v = num(f[5], 10);
                s = new StarPlanets(Integer.parseInt(f[1]), num(f[7], 1), kelvin, f[8]);
                if (s.star >= 0) {
                    space.planets.put(s.star, s);
                    int j = s.star - space.bright.length;
                    if (j >= 0 && j < space.faint.length && !(space.faint[j] > 0)) space.faint[j] = (float) num(f[4], 0);
                }
                else {
                    more.add(new double[]{Math.toRadians(num(f[2], 0)), Math.toRadians(num(f[3], 0)), num(f[4], 0), v, colour(kelvin)});
                    names.add(s.name);
                    added.add(s);
                }
            } else rows.add(f);
        }
        if (s != null) s.fill(rows);
        int first = space.add(more, names);
        for (int i = 0; i < added.size(); i++) {
            added.get(i).star = first + i;
            space.planets.put(first + i, added.get(i));
        }
    }

    /** The B−V of a star of {@code kelvin} (the inverse of {@link SkyLight#bvTemperature}). */
    private static double colour(double kelvin) {
        double lo = -0.4, hi = 2;
        for (int i = 0; i < 40; i++) {
            double m = (lo + hi) / 2;
            if (SkyLight.bvTemperature(m) > kelvin) lo = m; else hi = m;
        }
        return lo;
    }

    private void fill(List<String[]> rows) {
        double sum = 0;
        int n = 0;
        for (String[] f : rows) if (!f[5].isEmpty()) { sum += Double.parseDouble(f[5]); n++; }
        tiltKnown = n > 0;
        double tilt = n > 0 ? sum / n : TILT;
        for (String[] f : rows) {
            double p = num(f[2], 1) * 86_400, e = Math.max(0, Math.min(0.97, num(f[4], 0))), w = Math.toRadians(num(f[6], 90)), start = 0;
            if (!f[7].isEmpty()) {                               // in front of its star at that time: 90° on from the node
                double nu = Math.PI / 2 - w, ea = 2 * Math.atan2(Math.sqrt(1 - e) * Math.sin(nu / 2), Math.sqrt(1 + e) * Math.cos(nu / 2));
                start = time(Double.parseDouble(f[7])) - (ea - e * Math.sin(ea)) / (2 * Math.PI) * p;
            } else if (!f[8].isEmpty()) start = time(Double.parseDouble(f[8]));
            planets.add(new Planet(f[1], p, num(f[3], 1), e, Math.toRadians(num(f[5], tilt)), w, start,
                    !f[7].isEmpty() || !f[8].isEmpty(), num(f[9], 1), f[10].equals("1"), (int) num(f[11], 0)));
        }
    }

    /** {@code p} (as {@link Planet#at} gives it) on equatorial axes, for a star in direction {@code u} from the Sun. */
    static double[] equatorial(double[] u, double[] p) {
        double h = Math.hypot(u[0], u[1]);
        double ex = h > 1e-9 ? -u[1] / h : 0, ey = h > 1e-9 ? u[0] / h : 1;                 // east
        double nx = -u[2] * ey, ny = u[2] * ex, nz = u[0] * ey - u[1] * ex;                 // north = u × east
        return new double[]{p[0] * nx + p[1] * ex - p[2] * u[0], p[0] * ny + p[1] * ey - p[2] * u[1], p[0] * nz - p[2] * u[2]};
    }
}
