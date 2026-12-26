/**
 * Earth's shadow where the Moon crosses it: the share of full sunlight (linear r, g, b) that
 * reaches each point of the Moon's surface in a lunar eclipse.
 *
 * <p>The light is {@link MoonLight}'s, as on the ground of the Moon: what Earth, with its air up to
 * {@link UmbraLight#H_TOP_KM}, leaves of the Sun's limb-darkened disc, plus the sunlight that the
 * air below bends into the shadow ({@link UmbraLight}). It depends on the distance from the
 * shadow's axis; how far behind Earth a point is changes over the Moon by under half a percent,
 * the umbra's radius by 8 km in 4,600, so it is worked out at the Moon's centre.
 *
 * <p>Positions are geocentric, ecliptic J2000, in km. The axis runs from where the Sun is
 * <i>seen</i>, 20″ ahead of where it is, because Earth has moved on when the light that passed it
 * reaches the Moon. Without that an eclipse would come 40 s late.
 */
final class EarthShadow {

    /** The table runs from the axis to this many Earth radii, clear of the penumbra (1.32 at most). */
    private static final double RHO_MAX = 1.4;
    private static final int N = 1024;
    /** The disc is averaged over a grid of this many points a side. */
    private static final int GRID = 64;
    private static final double SUN_KM = 695_700, MOON_KM = 1737.4;

    /** Light against distance from the axis (RGB, 1 = full sunlight), for {@link #tableKey}. */
    private static float[] table;
    private static long tableKey = Long.MIN_VALUE;

    private final float[] rgb;
    private final double ax, ay, az;            // the axis, unit, away from the Sun
    private final double mx, my, mz;            // the Moon's centre

    /** The mean light on the disc the observer sees (RGB, 1 = full sunlight), and its luminance: what the full Moon's magnitude falls by. */
    final double[] mean = new double[3];
    final double share;

    /**
     * The shadow on the Moon at {@code moon}, with Earth's velocity over that of light {@code beta},
     * seen along the unit vector {@code view}; null when the shadow misses the Moon.
     */
    static EarthShadow on(double[] moon, double[] sun, double[] beta, double[] view) {
        double ds = Math.sqrt(dot(sun, sun));
        double[] a = new double[3];
        for (int c = 0; c < 3; c++) a[c] = -(sun[c] + ds * beta[c]);
        double n = Math.sqrt(dot(a, a));
        for (int c = 0; c < 3; c++) a[c] /= n;
        double along = dot(moon, a), off = Math.sqrt(Math.max(0, dot(moon, moon) - along * along));
        if (along <= 0 || off > RHO_MAX * UmbraLight.R_KM + MOON_KM) return null;
        EarthShadow s = new EarthShadow(moon, a, along, ds, view);
        return s.share < 1 - 1e-6 ? s : null;
    }

    private EarthShadow(double[] moon, double[] a, double along, double ds, double[] view) {
        ax = a[0]; ay = a[1]; az = a[2];
        mx = moon[0]; my = moon[1]; mz = moon[2];
        rgb = table(along, ds);
        // The full Moon is about as bright at its limb as at its centre: every part counts alike.
        double[] r = Math.abs(view[2]) < 0.9 ? new double[]{view[1], -view[0], 0} : new double[]{0, view[2], -view[1]};
        double rn = Math.sqrt(dot(r, r));
        for (int c = 0; c < 3; c++) r[c] /= rn;
        double[] u = {view[1] * r[2] - view[2] * r[1], view[2] * r[0] - view[0] * r[2], view[0] * r[1] - view[1] * r[0]};
        double[] l = new double[3];
        double sum = 0;
        int count = 0;
        for (int j = 0; j < GRID; j++)
            for (int i = 0; i < GRID; i++) {
                double x = (2 * i + 1.0) / GRID - 1, y = (2 * j + 1.0) / GRID - 1, q = x * x + y * y;
                if (q > 1) continue;
                double w = Math.sqrt(1 - q);
                at(x * r[0] + y * u[0] - w * view[0], x * r[1] + y * u[1] - w * view[1], x * r[2] + y * u[2] - w * view[2], l);
                for (int c = 0; c < 3; c++) mean[c] += l[c];
                sum += GroundSky.lum(l);
                count++;
            }
        for (int c = 0; c < 3; c++) mean[c] /= count;
        share = sum / count;
    }

    /** The light at the point of the Moon's surface with outward normal (nx, ny, nz), into {@code out}. */
    void at(double nx, double ny, double nz, double[] out) {
        double x = mx + MOON_KM * nx, y = my + MOON_KM * ny, z = mz + MOON_KM * nz;
        double al = x * ax + y * ay + z * az;
        light(rgb, Math.sqrt(Math.max(0, x * x + y * y + z * z - al * al)), out);
    }

    private static void light(float[] rgb, double offKm, double[] out) {
        double p = offKm / UmbraLight.R_KM / RHO_MAX * (N - 1);
        if (!(p < N - 1)) { out[0] = out[1] = out[2] = 1; return; }
        int i = (int) p;
        double f = p - i;
        for (int c = 0; c < 3; c++) out[c] = rgb[3 * i + c] + (rgb[3 * i + 3 + c] - rgb[3 * i + c]) * f;
    }

    /**
     * The table {@code along} km behind Earth, with the Sun {@code ds} km beyond it. Kept while
     * the distances stay within 0.02%: 2 km in the umbra's edge, which the Moon crosses in 2 s.
     */
    private static synchronized float[] table(double along, double ds) {
        long ka = Math.round(Math.log(along) / 2e-4), kd = Math.round(Math.log(ds) / 2e-4), key = ka * 1_000_000 + kd;
        if (key == tableKey) return table;
        along = Math.exp(ka * 2e-4);
        ds = Math.exp(kd * 2e-4);
        float[] t = new float[3 * N];
        double[] bent = new double[3];
        for (int i = 0; i < N; i++) {
            double off = i * RHO_MAX / (N - 1) * UmbraLight.R_KM;
            double toSun = Math.hypot(along + ds, off), sep = Math.atan2(off, along) - Math.atan2(off, along + ds);
            double seen = MoonLight.throughShadow(sep, Math.hypot(along, off), toSun, Math.asin(SUN_KM / toSun), bent);
            for (int c = 0; c < 3; c++) t[3 * i + c] = (float) Math.min(1, seen + bent[c]);
        }
        table = t;
        tableKey = key;
        return t;
    }

    private static double dot(double[] a, double[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
}
