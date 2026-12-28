import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * The sky seen from the ground: sunlight and moonlight scattered by Earth's air (the gas,
 * aerosols and ozone the 3-D view draws, {@link Atmosphere#forPlanet}), and the airglow, in the
 * renderer's linear unit (radiance factor I/F: a white Lambert surface lit and seen from
 * overhead is 1, V = 1.07 mag/arcsec²; see {@link SkyLight}).
 *
 * <p><b>Single scattering</b> is marched along each view ray from the observer to the top of
 * the air: {@code I/F = ¼ Σ_s ∫ ω_s σ_s P_s(Θ) T_src T_view dt}, with each point's own sunlight
 * dimmed along its path and cut off where the point is in Earth's shadow. In a solar eclipse it
 * is also cut by the part of the Sun the Moon hides <i>from that point</i>: the umbra is only
 * ~100 km across, and the sky beyond it, still sunlit, shines into it.
 *
 * <p><b>Multiple scattering</b> carries the sky through twilight once the air overhead is in
 * Earth's shadow: single scattering alone falls far below the measured twilight sky after the
 * Sun is ~7° down (Patat et al. 2006). It follows Hillaire (2020, "A Scalable and Production
 * Ready Sky and Atmosphere Rendering Technique"):
 * <ul>
 *   <li>At each height and Sun zenith angle, take J, the mean radiance of the singly scattered
 *       light arriving from all directions, including the sunlit ground (albedo {@link #ALBEDO}).</li>
 *   <li>Scatter it once more as if isotropically.</li>
 *   <li>Add the higher orders as the geometric series 1 / (1 − f), where f is the share of
 *       isotropic light that the surrounding air scatters back.</li>
 * </ul>
 * The result is tabulated once ({@link #psi}); a ray then adds {@code ∫ σ_s Ψ T_view dt}.
 *
 * <p><b>Airglow</b>, the night sky's own light, is a thin layer 90 km up. It brightens toward the
 * horizon as the path through it grows (van Rhijn) and is dimmed by the air below it.
 *
 * <p>Without an eclipse, a source lights a sky that is symmetric about its azimuth and depends
 * only on its altitude, so a table per source altitude is cached ({@link #sourceTable}) and the
 * Sun's and the Moon's are added. In an eclipse the Sun's sky is traced in full.
 *
 * <p>Not modelled:
 * <ul>
 *   <li>refraction (the Sun is taken where it appears);</li>
 *   <li>clouds;</li>
 *   <li>zodiacal light (about a quarter of a dark sky);</li>
 *   <li>the observer's height above sea level;</li>
 *   <li>light pollution (lessons set the limit themselves);</li>
 *   <li>the Moon's slightly redder colour (moonlight is given sunlight's).</li>
 * </ul>
 */
final class GroundSky {

    /** Earth radius (km). Lengths here are in Earth radii, as in {@link Atmosphere}. */
    static final double R_KM = 6371;
    /** Ground albedo per channel (soil and vegetation), lighting the air from below and drawn as the ground. */
    static final double[] ALBEDO = {0.13, 0.12, 0.09};
    /**
     * Airglow toward the zenith as seen from the ground (V mag/arcsec²): 60% of a 22.0 dark
     * zenith (Leinert et al. 1995, quoted by Crumey 2014). Starlight and zodiacal light make up the rest.
     */
    static final double AIRGLOW_ZENITH_MAG = 22.0 - 2.5 * Math.log10(0.6);
    /** Height of the airglow layer (km; the 557.7 nm OI and OH emission, 85–100 km). */
    static final double AIRGLOW_KM = 90;
    /** Linear RGB of the night sky's light at unit luminance: B−V = 1.03 at Paranal (Patat 2003). */
    static final double[] AIRGLOW_RGB = new double[3];
    static {
        SkyLight.blackbody(SkyLight.bvTemperature(1.03), AIRGLOW_RGB);
    }

    private static final Map<Double, GroundSky> CACHE = new java.util.HashMap<>();

    /** Earth's sky with the air {@code density} times its sea-level amount (its tables built on first use, ~0.1 s). */
    static synchronized GroundSky earth(double density) {
        return CACHE.computeIfAbsent(density, d -> new GroundSky(Atmosphere.forPlanet(2), d));
    }

    final Atmosphere a;
    private final int S;
    /** Extinction and scattering per unit of profile column, [species][channel]. */
    private final double[][] ext, scat;
    private final double rt;

    private GroundSky(Atmosphere a, double density) {
        this.a = a;
        S = a.sp.length;
        rt = 1 + a.top;
        ext = new double[S][3];
        scat = new double[S][3];
        for (int s = 0; s < S; s++)
            for (int c = 0; c < 3; c++) {
                ext[s][c] = a.k[s][c] * density;
                scat[s][c] = a.sp[s].omega[c] * ext[s][c];
            }
        buildPsi();
    }

    // --- the multiple-scattering table ----------------------------------------------------------

    /** Ψ: multiple-scattered light per unit of scattering, [height][Sun μ][channel]. */
    private static final int PSI_H = 32, PSI_MU = 96;
    private static final double PSI_MU_MIN = -0.6;
    private final float[] psi = new float[PSI_H * PSI_MU * 3];

    private double psiHeight(int i) { double y = i / (double) (PSI_H - 1); return a.top * y * y; }
    private double psiMu(int j) { return PSI_MU_MIN + (1 - PSI_MU_MIN) * j / (PSI_MU - 1); }

    private void buildPsi() {
        // Directions over the sphere (a Fibonacci lattice), each standing for an equal solid angle.
        int nd = 128;
        double[][] dirs = new double[nd][];
        double ga = Math.PI * (3 - Math.sqrt(5));
        for (int i = 0; i < nd; i++) {
            double z = 1 - (i + 0.5) * 2.0 / nd, rr = Math.sqrt(1 - z * z);
            dirs[i] = new double[]{rr * Math.cos(ga * i), rr * Math.sin(ga * i), z};
        }
        IntStream.range(0, PSI_H * PSI_MU).parallel().forEach(cell -> {
            int ih = cell / PSI_MU, jm = cell % PSI_MU;
            double r = 1 + psiHeight(ih), mu = psiMu(jm);
            double[] o = {0, 0, r}, sun = {Math.sqrt(Math.max(0, 1 - mu * mu)), 0, mu};
            double[] J = new double[3], f = new double[3], l1 = new double[3], fd = new double[3];
            for (double[] d : dirs) {
                firstOrder(o, d, sun, l1, fd);
                for (int c = 0; c < 3; c++) { J[c] += l1[c] / nd; f[c] += fd[c] / nd; }
            }
            for (int c = 0; c < 3; c++) psi[cell * 3 + c] = (float) (J[c] / (1 - Math.min(0.99, f[c])));
        });
    }

    /**
     * Along the ray from {@code o} in direction {@code d}, write two things:
     * <ul>
     *   <li>into {@code l1}: the singly scattered sunlight coming back along the ray (I/F), plus
     *       the sunlit ground where the ray ends there;</li>
     *   <li>into {@code f}: ∫ σ_scat T dt, the share of light sent out along the ray that the air
     *       scatters back.</li>
     * </ul>
     */
    private void firstOrder(double[] o, double[] d, double[] sun, double[] l1, double[] f) {
        java.util.Arrays.fill(l1, 0);
        java.util.Arrays.fill(f, 0);
        double r0 = Math.sqrt(dot(o, o)), mu = dot(o, d) / r0;
        double disc = r0 * r0 * (mu * mu - 1);
        boolean ground = mu < 0 && disc + 1 >= 0;
        double tMax = ground ? -r0 * mu - Math.sqrt(disc + 1) : -r0 * mu + Math.sqrt(Math.max(0, disc + rt * rt));
        if (!(tMax > 0)) return;
        double[] coef = coefficients(dot(d, sun));
        int n = 24;
        double[] od = new double[3], cs = new double[S], prof = new double[S], p = new double[3], ts = new double[3], tv = new double[3];
        for (int i = 0; i < n; i++) {
            double u0 = i / (double) n, u1 = (i + 1) / (double) n, um = (i + 0.5) / n;
            double t = tMax * um * um, dt = tMax * (u1 * u1 - u0 * u0);
            for (int k = 0; k < 3; k++) p[k] = o[k] + t * d[k];
            double r = Math.sqrt(dot(p, p));
            step(r - 1, dt, prof, od, tv);
            double mus = dot(p, sun) / r;
            double vis = Atmosphere.sunVisibleAbove(Math.asin(Atmosphere.horizonMu(r)), mus, SUN_ALPHA);
            if (vis > 0) transmittance(r, mus, cs, ts);
            for (int c = 0; c < 3; c++) {
                double j = 0, b = 0;
                for (int s = 0; s < S; s++) { j += coef[s * 3 + c] * prof[s]; b += scat[s][c] * prof[s]; }
                if (vis > 0) l1[c] += vis * j * ts[c] * tv[c] * dt;
                f[c] += b * tv[c] * dt;
            }
        }
        if (ground) {
            for (int k = 0; k < 3; k++) p[k] = o[k] + tMax * d[k];
            double mu0 = dot(p, sun) / Math.sqrt(dot(p, p));
            if (mu0 > 0) {
                transmittance(1, mu0, cs, ts);
                double vis = Atmosphere.sunVisible(1, mu0, SUN_ALPHA);
                for (int c = 0; c < 3; c++) l1[c] += ALBEDO[c] * mu0 * vis * ts[c] * Math.exp(-od[c]);
            }
        }
    }

    /** Angular radius of the Sun (rad), which softens the edge of Earth's shadow. */
    static final double SUN_ALPHA = 0.00465;

    /** Ψ at height h (radii) for a source at zenith cosine mu, per channel, into {@code out}. */
    private void psiAt(double h, double mu, double[] out) {
        double y = Math.sqrt(Math.max(0, Math.min(1, h / a.top))) * (PSI_H - 1);
        double x = (Math.max(PSI_MU_MIN, Math.min(1, mu)) - PSI_MU_MIN) / (1 - PSI_MU_MIN) * (PSI_MU - 1);
        int i0 = Math.min((int) y, PSI_H - 2), j0 = Math.min((int) x, PSI_MU - 2);
        double fy = y - i0, fx = x - j0;
        for (int c = 0; c < 3; c++) {
            double v00 = psi[(i0 * PSI_MU + j0) * 3 + c], v01 = psi[(i0 * PSI_MU + j0 + 1) * 3 + c];
            double v10 = psi[((i0 + 1) * PSI_MU + j0) * 3 + c], v11 = psi[((i0 + 1) * PSI_MU + j0 + 1) * 3 + c];
            out[c] = (v00 + (v01 - v00) * fx) * (1 - fy) + (v10 + (v11 - v10) * fx) * fy;
        }
    }

    /** ¼ ω σ P(Θ) per unit of profile column, [species·3 + channel], for scattering angle cos Θ. */
    private double[] coefficients(double cosT) {
        double[] coef = new double[S * 3];
        for (int s = 0; s < S; s++)
            for (int c = 0; c < 3; c++) {
                double P = a.sp[s].rayleigh() ? Atmosphere.rayleighPhase(cosT) : Atmosphere.henyeyGreenstein(a.sp[s].g[c], cosT);
                coef[s * 3 + c] = 0.25 * scat[s][c] * P;
            }
        return coef;
    }

    /** One march step at height h: the species profile into {@code prof}, and the view transmittance to its middle into {@code tv}, advancing {@code od}. */
    private void step(double h, double dt, double[] prof, double[] od, double[] tv) {
        for (int s = 0; s < S; s++) prof[s] = a.sp[s].profile(h);
        for (int c = 0; c < 3; c++) {
            double e = 0;
            for (int s = 0; s < S; s++) e += ext[s][c] * prof[s];
            tv[c] = Math.exp(-(od[c] + 0.5 * e * dt));
            od[c] += e * dt;
        }
    }

    /** Transmittance from radius r to space along zenith cosine mu, per channel, into {@code out}. */
    private void transmittance(double r, double mu, double[] cs, double[] out) {
        a.column(r, mu, cs);
        for (int c = 0; c < 3; c++) {
            double od = 0;
            for (int s = 0; s < S; s++) od += ext[s][c] * cs[s];
            out[c] = Math.exp(-od);
        }
    }

    // --- one view ray ---------------------------------------------------------------------------

    /**
     * The light scattered toward the observer along unit vector {@code v} (ENU, upward) from a
     * source of unit irradiance in direction {@code src}, into {@code out} (I/F per channel). The
     * transmittance from the ground to space along it goes into {@code tv} if that is not null.
     * With {@code eclipse}, each point sees only the part of the Sun the Moon leaves it.
     */
    void ray(double[] v, double[] src, Eclipse eclipse, double[] out, double[] tv) {
        java.util.Arrays.fill(out, 0);
        double mu = Math.max(0, v[2]);
        double tMax = -mu + Math.sqrt(mu * mu - 1 + rt * rt);
        double[] coef = src == null ? null : coefficients(dot(v, src));
        boolean ecl = eclipse != null && eclipse.near(tMax);
        int n = 40;
        double[] od = new double[3], cs = new double[S], prof = new double[S], p = new double[3], ps = new double[3],
                t3 = new double[3], ts = new double[3];
        for (int i = 0; i < n && src != null; i++) {
            double u0 = i / (double) n, u1 = (i + 1) / (double) n, um = (i + 0.5) / n;
            double t = tMax * um * um, dt = tMax * (u1 * u1 - u0 * u0);
            p[0] = t * v[0]; p[1] = t * v[1]; p[2] = 1 + t * v[2];
            double r = Math.sqrt(dot(p, p)), h = r - 1;
            step(h, dt, prof, od, t3);
            double mus = dot(p, src) / r;
            // Single scattering: the source must be above this point's horizon.
            double vis = Atmosphere.sunVisibleAbove(Math.asin(Atmosphere.horizonMu(r)), mus, SUN_ALPHA);
            if (ecl && vis > 0) vis *= eclipse.visible(v, t);
            if (vis > 0) {
                transmittance(r, mus, cs, ts);
                for (int c = 0; c < 3; c++) {
                    double j = 0;
                    for (int s = 0; s < S; s++) j += coef[s * 3 + c] * prof[s];
                    out[c] += vis * j * ts[c] * t3[c] * dt;
                }
            }
            // Multiple scattering, which gathers light from a neighbourhood around the point. In an
            // eclipse, scale it by the Sun's visible share spread over that neighbourhood.
            double ms = ecl ? eclipse.diffuse(t * v[0], t * v[1], t * v[2]) : 1;
            if (ms > 0) {
                psiAt(h, mus, ps);
                for (int c = 0; c < 3; c++) {
                    double b = 0;
                    for (int s = 0; s < S; s++) b += scat[s][c] * prof[s];
                    out[c] += ms * b * ps[c] * t3[c] * dt;
                }
            }
        }
        if (tv != null) {
            if (src == null) {
                a.rayColumn(1, mu, cs);
                for (int c = 0; c < 3; c++) {
                    double o = 0;
                    for (int s = 0; s < S; s++) o += ext[s][c] * cs[s];
                    tv[c] = Math.exp(-o);
                }
            } else for (int c = 0; c < 3; c++) tv[c] = Math.exp(-od[c]);
        }
    }

    // --- the eclipse ----------------------------------------------------------------------------

    /**
     * The Moon in front of the Sun:
     * <ul>
     *   <li>{@code moonDir}: its direction from the observer (ENU);</li>
     *   <li>{@code moonDist}, {@code moonRadius}: its distance and radius in Earth radii;</li>
     *   <li>{@code sunDir}, {@code sunAlpha}: the Sun's direction and angular radius.</li>
     * </ul>
     * Seen from a point {@code d} away from the observer, the Moon shifts by {@code d / moonDist}
     * radians against the Sun (parallax).
     */
    static final class Eclipse {
        final double[] moonDir, sunDir;
        final double moonDist, moonRadius, sunAlpha;
        private volatile float[] table;

        Eclipse(double[] moonDir, double moonDist, double moonRadius, double[] sunDir, double sunAlpha) {
            this.moonDir = moonDir; this.moonDist = moonDist; this.moonRadius = moonRadius;
            this.sunDir = sunDir; this.sunAlpha = sunAlpha;
        }

        /** Share of the Sun's disc in view from the point {@code t} radii along unit vector {@code v} from the observer. */
        double visible(double[] v, double t) {
            double mx = moonDist * moonDir[0] - t * v[0], my = moonDist * moonDir[1] - t * v[1], mz = moonDist * moonDir[2] - t * v[2];
            double m = Math.sqrt(mx * mx + my * my + mz * mz);
            double r2 = Math.asin(Math.min(1, moonRadius / m));
            double sep = Math.acos(Math.max(-1, Math.min(1, (mx * sunDir[0] + my * sunDir[1] + mz * sunDir[2]) / m)));
            return 1 - overlap(sep, sunAlpha, r2);
        }

        /**
         * The Sun's visible share at the point {@code q} (observer frame, radii), averaged over the
         * horizontal neighbourhood that multiple scattering draws its light from. The air is a thin
         * layer (vertical optical depth ~0.3), so a point sees its neighbours ρ away dimmed as
         * 1/ρ² (flattening within the layer's scale height H = 8 km) and by the air between,
         * e^(−ρ/L) with L = 1/σ ≈ 8 km / 0.097 ≈ {@link #DIFFUSE_KM} km near the ground: a weight
         * per unit area of e^(−ρ/L) / (ρ² + H²). The shadow is a cylinder along the Sun's
         * direction, so this depends only on the distance from its axis, and is tabulated against it.
         */
        double diffuse(double qx, double qy, double qz) {
            double dx = qx - moonDist * moonDir[0], dy = qy - moonDist * moonDir[1], dz = qz - moonDist * moonDir[2];
            double along = dx * sunDir[0] + dy * sunDir[1] + dz * sunDir[2];
            double px = dx - along * sunDir[0], py = dy - along * sunDir[1], pz = dz - along * sunDir[2];
            double x = Math.sqrt(px * px + py * py + pz * pz) * R_KM / AXIS_STEP_KM;
            float[] m = table != null ? table : diffuseTable();
            if (x >= m.length - 1) return m[m.length - 1];
            int i = (int) x;
            return m[i] + (m[i + 1] - m[i]) * (x - i);
        }

        private static final double AXIS_STEP_KM = 4, DIFFUSE_KM = 80;
        private static final int AXIS_N = 500;
        private synchronized float[] diffuseTable() {
            float[] t = table;
            if (t != null) return t;
            // The Sun's visible share against distance from the shadow axis, on the plane across
            // the axis through the observer's nearest point to it.
            double ax = -moonDist * moonDir[0], ay = -moonDist * moonDir[1], az = -moonDist * moonDir[2];
            double al = ax * sunDir[0] + ay * sunDir[1] + az * sunDir[2];
            double[] foot = {moonDist * moonDir[0] + al * sunDir[0], moonDist * moonDir[1] + al * sunDir[1], moonDist * moonDir[2] + al * sunDir[2]};
            double[] e1 = Math.abs(sunDir[2]) < 0.9 ? new double[]{-sunDir[1], sunDir[0], 0} : new double[]{1, 0, 0};
            double e1d = e1[0] * sunDir[0] + e1[1] * sunDir[1] + e1[2] * sunDir[2];
            for (int k = 0; k < 3; k++) e1[k] -= e1d * sunDir[k];
            double n1 = Math.sqrt(e1[0] * e1[0] + e1[1] * e1[1] + e1[2] * e1[2]);
            for (int k = 0; k < 3; k++) e1[k] /= n1;
            int nv = AXIS_N * 3;
            double[] vis = new double[nv];
            for (int i = 0; i < nv; i++) {
                double r = i * AXIS_STEP_KM / R_KM;
                double[] q = {foot[0] + r * e1[0], foot[1] + r * e1[1], foot[2] + r * e1[2]};
                double d = Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2]);
                vis[i] = d == 0 ? visible(sunDir, 0) : visible(new double[]{q[0] / d, q[1] / d, q[2] / d}, d);
            }
            // Convolve in 2-D with that weight, in polar samples around each point (ρ crowded near it).
            t = new float[AXIS_N];
            int nr = 64, nphi = 24;
            double L = DIFFUSE_KM, H = 8, rhoMax = 6 * L;
            for (int i = 0; i < AXIS_N; i++) {
                double r0 = i * AXIS_STEP_KM, sum = 0, wsum = 0;
                for (int a = 0; a < nr; a++) {
                    double u0 = a / (double) nr, u1 = (a + 1.0) / nr, um = (a + 0.5) / nr;
                    double rho = rhoMax * um * um, w = rho * (u1 * u1 - u0 * u0) * Math.exp(-rho / L) / (rho * rho + H * H);
                    for (int b = 0; b < nphi; b++) {
                        double phi = 2 * Math.PI * (b + 0.5) / nphi;
                        double x = r0 + rho * Math.cos(phi), y = rho * Math.sin(phi);
                        double u = Math.sqrt(x * x + y * y) / AXIS_STEP_KM;
                        int k = (int) u;
                        sum += w * (k >= nv - 1 ? vis[nv - 1] : vis[k] + (vis[k + 1] - vis[k]) * (u - k));
                        wsum += w;
                    }
                }
                t[i] = (float) (sum / wsum);
            }
            table = t;
            return t;
        }

        /** Could the Moon touch the Sun's disc from anywhere within {@code t} radii of the observer? */
        boolean near(double t) {
            double sep = Math.acos(Math.max(-1, Math.min(1, dot(moonDir, sunDir))));
            return sep < sunAlpha + Math.asin(Math.min(1, moonRadius / moonDist)) + (t + 0.02) / moonDist;
        }
    }

    /** Share of disc 1 (radius r1) covered by disc 2 (radius r2) at separation d (all rad). */
    static double overlap(double d, double r1, double r2) {
        if (d >= r1 + r2) return 0;
        if (d <= Math.abs(r1 - r2)) return Math.min(1, (r2 * r2) / (r1 * r1));
        double c1 = Math.acos(Math.max(-1, Math.min(1, (d * d + r1 * r1 - r2 * r2) / (2 * d * r1))));
        double c2 = Math.acos(Math.max(-1, Math.min(1, (d * d + r2 * r2 - r1 * r1) / (2 * d * r2))));
        double k = Math.sqrt(Math.max(0, (-d + r1 + r2) * (d + r1 - r2) * (d - r1 + r2) * (d + r1 + r2)));
        return (r1 * r1 * c1 + r2 * r2 * c2 - 0.5 * k) / (Math.PI * r1 * r1);
    }

    // --- tables ---------------------------------------------------------------------------------

    /** Rows of the sky tables in altitude (crowded toward the horizon), and columns in azimuth over 360°. */
    static final int ALT_N = 64, AZ_N = 144;
    /** Columns of a source's table: azimuth from the source, 0 to 180°. */
    private static final int DAZ_N = AZ_N / 2 + 1;
    /** Spacing (deg) of the source altitudes tabulated, and the lowest (below it a source lights nothing). */
    private static final double SRC_STEP = 0.25, SRC_MIN = -20;

    static double altAt(int j) { double y = j / (double) (ALT_N - 1); return Math.PI / 2 * y * y; }

    /** The tables made so far, by altitude: all 441 are 25 MB, and making one takes milliseconds. */
    private final Map<Integer, float[]> tables = new LinkedHashMap<>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Integer, float[]> e) { return size() > 512; }
    };

    /**
     * What {@link #ray} finds along a row of the table before it knows the source: rays at one altitude
     * climb through the same air whatever their azimuth. For each step: its place and length, the species'
     * profile, the light's way back to the eye, the horizon there and its rows in the tables.
     */
    private final class Row {
        static final int N = 40;
        final double[] t = new double[N], r = new double[N], horizon = new double[N], fy = new double[N],
                up = new double[N], down = new double[N];       // the source's cosines from which it is all up, or down
        final double[][] prof = new double[N][S], back = new double[N][3], glow = new double[N][3];
        final int[] i0 = new int[N];
        final Atmosphere.Radial[] at = new Atmosphere.Radial[N];
        final double ca, sa;

        Row(double alt) {
            ca = Math.cos(alt); sa = Math.sin(alt);
            double mu = Math.max(0, sa), tMax = -mu + Math.sqrt(mu * mu - 1 + rt * rt);
            double[] od = new double[3];
            for (int i = 0; i < N; i++) {
                double u0 = i / (double) N, u1 = (i + 1) / (double) N, um = (i + 0.5) / N;
                double dt = tMax * (u1 * u1 - u0 * u0), y = t[i] = tMax * um * um;
                r[i] = Math.sqrt(y * ca * (y * ca) + (1 + y * sa) * (1 + y * sa));
                double h = r[i] - 1;
                step(h, dt, prof[i], od, back[i]);
                horizon[i] = Math.asin(Atmosphere.horizonMu(r[i]));
                up[i] = Math.sin(horizon[i] + SUN_ALPHA) + 1e-9;
                down[i] = Math.sin(horizon[i] - SUN_ALPHA) - 1e-9;
                at[i] = a.radial(r[i]);
                double q = Math.sqrt(Math.max(0, Math.min(1, h / a.top))) * (PSI_H - 1);
                i0[i] = Math.min((int) q, PSI_H - 2);
                fy[i] = q - i0[i];
                for (int c = 0; c < 3; c++) {
                    back[i][c] *= dt;
                    for (int s = 0; s < S; s++) glow[i][c] += scat[s][c] * prof[i][s];
                    glow[i][c] *= back[i][c];
                }
            }
        }

        /** {@link #ray} at azimuth {@code az} from a source at altitude (sine, cosine) {@code ss}, {@code cs}, with no eclipse. */
        void light(double az, double ss, double cs, float[] out, int o) {
            double toward = Math.cos(az) * ca * cs;
            double[] coef = coefficients(toward + sa * ss), col = new double[S];
            double l0 = 0, l1 = 0, l2 = 0;
            for (int i = 0; i < N; i++) {
                double mus = (t[i] * toward + (1 + t[i] * sa) * ss) / r[i];
                double vis = mus >= up[i] ? 1 : mus <= down[i] ? 0 : Atmosphere.sunVisibleAbove(horizon[i], mus, SUN_ALPHA);
                double[] p = prof[i], b = back[i], g = glow[i];
                if (vis > 0) {
                    a.column(at[i], mus, col);
                    double j0 = 0, j1 = 0, j2 = 0, o0 = 0, o1 = 0, o2 = 0;
                    for (int s = 0; s < S; s++) {
                        j0 += coef[s * 3] * p[s]; j1 += coef[s * 3 + 1] * p[s]; j2 += coef[s * 3 + 2] * p[s];
                        o0 += ext[s][0] * col[s]; o1 += ext[s][1] * col[s]; o2 += ext[s][2] * col[s];
                    }
                    l0 += vis * j0 * Math.exp(-o0) * b[0];
                    l1 += vis * j1 * Math.exp(-o1) * b[1];
                    l2 += vis * j2 * Math.exp(-o2) * b[2];
                }
                double x = (Math.max(PSI_MU_MIN, Math.min(1, mus)) - PSI_MU_MIN) / (1 - PSI_MU_MIN) * (PSI_MU - 1);
                int k0 = Math.min((int) x, PSI_MU - 2), k = (i0[i] * PSI_MU + k0) * 3, m = k + PSI_MU * 3;
                double fx = x - k0, f = fy[i];
                l0 += g[0] * ((psi[k] + (psi[k + 3] - psi[k]) * fx) * (1 - f) + (psi[m] + (psi[m + 3] - psi[m]) * fx) * f);
                l1 += g[1] * ((psi[k + 1] + (psi[k + 4] - psi[k + 1]) * fx) * (1 - f) + (psi[m + 1] + (psi[m + 4] - psi[m + 1]) * fx) * f);
                l2 += g[2] * ((psi[k + 2] + (psi[k + 5] - psi[k + 2]) * fx) * (1 - f) + (psi[m + 2] + (psi[m + 5] - psi[m + 2]) * fx) * f);
            }
            out[o] = (float) l0; out[o + 1] = (float) l1; out[o + 2] = (float) l2;
        }
    }

    private Row[] rows;

    /** Build ahead the tables every sky needs, and those of a day, a dusk and an eclipse, whose first pictures then come at once. */
    void warmUp() {
        double[] moon = {0, 0.8, 0.6};
        for (double alt : new double[]{40, -5, -30}) {
            double a = Math.toRadians(alt);
            sky(new double[]{0, Math.cos(a), Math.sin(a)}, 1, moon, 2.5e-6, null, true);
        }
        sky(moon, 1, moon, 1e-9, new Eclipse(moon, 60, 0.2727, moon, 0.00465), true);
    }

    private synchronized Row[] rows() {
        if (rows == null) {
            Row[] q = new Row[ALT_N];
            for (int j = 0; j < ALT_N; j++) q[j] = new Row(altAt(j));
            rows = q;
        }
        return rows;
    }

    /** The sky lit by a unit source at altitude node {@code k} (azimuth 0): [alt row][Δaz column][channel]. */
    float[] node(int k) {
        synchronized (tables) {
            float[] t = tables.get(k);
            if (t != null) return t;
        }
        double alt = Math.toRadians(SRC_MIN + k * SRC_STEP);
        double ss = Math.sin(alt), cs = Math.cos(alt);
        float[] t = new float[ALT_N * DAZ_N * 3];
        Row[] rows = rows();
        IntStream.range(0, ALT_N).parallel().forEach(j -> {
            for (int i = 0; i < DAZ_N; i++) rows[j].light(Math.PI * i / (DAZ_N - 1), ss, cs, t, (j * DAZ_N + i) * 3);
        });
        synchronized (tables) { tables.put(k, t); }
        return t;
    }

    /**
     * The sky lit by a unit source at altitude {@code altDeg}, symmetric about its azimuth:
     * [alt row][Δaz column (0..180°)][channel], or null below {@link #SRC_MIN}. Interpolated
     * geometrically between the tabulated altitudes, since twilight fades exponentially.
     */
    float[] sourceTable(double altDeg) {
        double x = (Math.min(90, altDeg) - SRC_MIN) / SRC_STEP;
        if (!(x >= 0)) return null;
        int k = (int) Math.min(x, (90 - SRC_MIN) / SRC_STEP - 1);
        double f = x - k;
        float[] t0 = node(k), t1 = node(k + 1);
        float[] t = new float[t0.length];
        IntStream.range(0, ALT_N).parallel().forEach(j -> {
            for (int i = j * DAZ_N * 3, end = i + DAZ_N * 3; i < end; i++) {
                double v0 = Math.max(t0[i], 1e-30), v1 = Math.max(t1[i], 1e-30);
                t[i] = (float) (v0 * Math.pow(v1 / v0, f));
            }
        });
        return t;
    }

    // --- the sky for one moment -----------------------------------------------------------------

    /** The whole sky for one moment: radiance (I/F) against altitude and azimuth, the light on the ground, and the adaptation luminance. */
    static final class Sky {
        /** Linear RGB, [alt row][az column][channel]; azimuth from north through east. */
        final float[] rad = new float[ALT_N * AZ_N * 3];
        /** Radiance of the ground (albedo {@link #ALBEDO}) lit by the sources and the sky, linear RGB. */
        final double[] ground = new double[3];
        /** Mean luminance of the sky over the upper hemisphere, cosine-weighted (illuminance / π). */
        double hemisphere;

        /** Radiance toward altitude {@code alt} (rad, clamped to the horizon) and azimuth {@code az} (rad), into {@code out}. */
        void at(double alt, double az, double[] out) {
            double y = Math.sqrt(Math.max(0, Math.min(1, alt / (Math.PI / 2)))) * (ALT_N - 1);
            double x = az / (2 * Math.PI) * AZ_N;
            x -= Math.floor(x / AZ_N) * AZ_N;
            int j0 = Math.min((int) y, ALT_N - 2), i0 = Math.min((int) x, AZ_N - 1), i1 = (i0 + 1) % AZ_N;
            double fy = y - j0, fx = x - i0;
            for (int c = 0; c < 3; c++) {
                double v00 = rad[(j0 * AZ_N + i0) * 3 + c], v01 = rad[(j0 * AZ_N + i1) * 3 + c];
                double v10 = rad[((j0 + 1) * AZ_N + i0) * 3 + c], v11 = rad[((j0 + 1) * AZ_N + i1) * 3 + c];
                out[c] = (v00 + (v01 - v00) * fx) * (1 - fy) + (v10 + (v11 - v10) * fx) * fy;
            }
        }

        /** Luminance toward altitude {@code alt} and azimuth {@code az} (rad). */
        double luminance(double alt, double az) {
            double[] o = new double[3];
            at(alt, az, o);
            return lum(o);
        }
    }

    /**
     * The sky for one moment.
     * <ul>
     *   <li>{@code sun}, {@code moon}: ENU unit vectors toward each source, or null for none.</li>
     *   <li>{@code sunIrr}, {@code moonIrr}: their irradiance relative to the Sun's at 1 AU.</li>
     *   <li>{@code eclipse}: the Moon in front of the Sun, or null.</li>
     *   <li>{@code air}: whether there is air at all. Without it only the ground lit by the
     *       sources remains.</li>
     * </ul>
     */
    Sky sky(double[] sun, double sunIrr, double[] moon, double moonIrr, Eclipse eclipse, boolean air) {
        Sky sky = new Sky();
        if (air) {
            addSource(sky, sun, sunIrr, eclipse);
            addSource(sky, moon, moonIrr, null);
            addAirglow(sky);
        }
        // Hemisphere mean, cosine-weighted: ∫ L sin(alt) cos(alt) dalt dφ / π.
        double[] g = new double[3];
        for (int j = 0; j < ALT_N; j++) {
            double a0 = j == 0 ? 0 : 0.5 * (altAt(j - 1) + altAt(j)), a1 = j == ALT_N - 1 ? Math.PI / 2 : 0.5 * (altAt(j) + altAt(j + 1));
            double w = 0.5 * (sq(Math.sin(a1)) - sq(Math.sin(a0))) * (2 * Math.PI / AZ_N) / Math.PI;
            for (int i = 0; i < AZ_N; i++)
                for (int c = 0; c < 3; c++) g[c] += w * sky.rad[(j * AZ_N + i) * 3 + c];
        }
        sky.hemisphere = lum(g);
        // The ground: Lambert, lit by the sources it sees and by the sky.
        for (int c = 0; c < 3; c++) sky.ground[c] = ALBEDO[c] * g[c];
        double[] cs = new double[S], ts = new double[3];
        for (int k = 0; k < 2; k++) {
            double[] src = k == 0 ? sun : moon;
            if (src == null || src[2] < -0.02) continue;
            double vis = Atmosphere.sunVisible(1, src[2], SUN_ALPHA) * (k == 0 ? sunIrr : moonIrr);
            if (k == 0 && eclipse != null) vis *= eclipse.visible(src, 0);
            if (!(vis > 0)) continue;
            if (air) transmittance(1, Math.max(0, src[2]), cs, ts);
            else java.util.Arrays.fill(ts, 1);
            for (int c = 0; c < 3; c++) sky.ground[c] += ALBEDO[c] * vis * Math.max(0, src[2]) * ts[c];
        }
        return sky;
    }

    private void addSource(Sky sky, double[] src, double irr, Eclipse eclipse) {
        if (src == null || !(irr > 0)) return;
        double alt = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, src[2])))), az = Math.atan2(src[0], src[1]);
        if (eclipse != null && eclipse.near(0.2)) {
            // The Sun's sky traced, each point seeing its own part of the Sun: on every other row
            // and column (the sky is smooth on that scale), the rest interpolated geometrically.
            eclipse.diffuseTable();
            int hn = ALT_N / 2 + 1, wn = AZ_N / 2;
            float[] coarse = new float[hn * wn * 3];
            IntStream.range(0, hn * wn).parallel().forEach(cell -> {
                int j = Math.min(ALT_N - 1, 2 * (cell / wn)), i = 2 * (cell % wn);
                double va = altAt(j), vaz = 2 * Math.PI * i / AZ_N;
                double[] v = {Math.sin(vaz) * Math.cos(va), Math.cos(vaz) * Math.cos(va), Math.sin(va)}, out = new double[3];
                ray(v, src, eclipse, out, null);
                for (int c = 0; c < 3; c++) coarse[cell * 3 + c] = (float) Math.max(out[c], 1e-30);
            });
            for (int j = 0; j < ALT_N; j++) {
                int j0 = Math.min(j / 2, hn - 1), j1 = Math.min(j0 + 1, hn - 1);
                double fj = (j % 2) * 0.5;
                if (j == ALT_N - 1) { j0 = hn - 1; j1 = hn - 1; fj = 0; }
                for (int i = 0; i < AZ_N; i++) {
                    int i0 = i / 2, i1 = (i0 + 1) % wn;
                    double fi = (i % 2) * 0.5;
                    for (int c = 0; c < 3; c++) {
                        double a00 = Math.log(coarse[(j0 * wn + i0) * 3 + c]), a01 = Math.log(coarse[(j0 * wn + i1) * 3 + c]);
                        double a10 = Math.log(coarse[(j1 * wn + i0) * 3 + c]), a11 = Math.log(coarse[(j1 * wn + i1) * 3 + c]);
                        double l = (a00 + (a01 - a00) * fi) * (1 - fj) + (a10 + (a11 - a10) * fi) * fj;
                        sky.rad[(j * AZ_N + i) * 3 + c] += (float) (irr * Math.exp(l));
                    }
                }
            }
            return;
        }
        float[] t = sourceTable(alt);
        if (t == null) return;
        for (int i = 0; i < AZ_N; i++) {
            double d = Math.abs(2 * Math.PI * i / AZ_N - az) % (2 * Math.PI);
            if (d > Math.PI) d = 2 * Math.PI - d;
            double x = d / Math.PI * (DAZ_N - 1);
            int i0 = Math.min((int) x, DAZ_N - 2);
            double f = x - i0;
            for (int j = 0; j < ALT_N; j++)
                for (int c = 0; c < 3; c++) {
                    double v = t[(j * DAZ_N + i0) * 3 + c] * (1 - f) + t[(j * DAZ_N + i0 + 1) * 3 + c] * f;
                    sky.rad[(j * AZ_N + i) * 3 + c] += (float) (irr * v);
                }
        }
    }

    /**
     * Mean surface brightness of the starlight over the whole sky, outside the air (V
     * mag/arcsec²): the Bright Star Catalogue, Tycho-2 and the Gaia map of the fainter stars
     * add up to V = −6.48 (as {@code assets/sky} holds them; Roach &amp; Gordon 1973: −6.5).
     */
    static final double STARLIGHT_MEAN_MAG = 22.83;
    /** Linear RGB of the mean starlight at unit luminance (B−V ≈ 0.7). */
    private static final double[] STARLIGHT_RGB = new double[3];
    static { SkyLight.blackbody(SkyLight.bvTemperature(0.7), STARLIGHT_RGB); }

    /**
     * The night sky's own light: the airglow, a thin layer {@link #AIRGLOW_KM} up, scaled so its
     * zenith seen from the ground is {@link #AIRGLOW_ZENITH_MAG}; and the airglow and starlight
     * that the air in front scatters toward us (the starlight itself is drawn by the view).
     */
    private float[] airglow;

    private void addAirglow(Sky sky) {
        if (airglow == null) {
            float[] ag = new float[ALT_N * 3];
            double y = Math.pow(10, -0.4 * (AIRGLOW_ZENITH_MAG - SkyLight.WHITE_MAG));
            double rg = 1 / (1 + AIRGLOW_KM / R_KM);
            double[] tz = new double[3], none = new double[3];
            double[][] tv = new double[ALT_N][3], om = new double[ALT_N][3];
            double[] cs = new double[S];
            ray(new double[]{0, 0, 1}, null, null, none, tz);
            double[] mean = new double[3];
            double ys = Math.pow(10, -0.4 * (STARLIGHT_MEAN_MAG - SkyLight.WHITE_MAG));
            for (int j = 0; j < ALT_N; j++) {
                double alt = altAt(j), ca = Math.cos(alt);
                double vr = 1 / Math.sqrt(Math.max(1e-6, 1 - rg * rg * ca * ca));        // van Rhijn
                ray(new double[]{0, ca, Math.sin(alt)}, null, null, none, tv[j]);
                a.rayColumn(1, Math.sin(alt), cs);
                for (int c = 0; c < 3; c++) {
                    ag[j * 3 + c] = (float) (y * AIRGLOW_RGB[c] * vr * tv[j][c] / tz[c]);
                    double sc = 0, ex = 0;
                    for (int q = 0; q < S; q++) { sc += scat[q][c] * cs[q]; ex += ext[q][c] * cs[q]; }
                    om[j][c] = ex > 0 ? sc / ex : 0;
                }
                // Mean over the sphere around the lower air: this row's band of the upper half
                // (solid angle ∝ d sin alt), the lower half dark.
                double a0 = j == 0 ? 0 : 0.5 * (altAt(j - 1) + alt), a1 = j == ALT_N - 1 ? Math.PI / 2 : 0.5 * (alt + altAt(j + 1));
                for (int c = 0; c < 3; c++)
                    mean[c] += 0.5 * (Math.sin(a1) - Math.sin(a0)) * (ag[j * 3 + c] + ys * STARLIGHT_RGB[c] * tv[j][c]);
            }
            // The air in front scatters that light toward us too: along a path of transmittance
            // T it adds ω J (1 − T), which fills in the horizon, where the layer and the stars
            // are dimmed out. (Single scattering of light assumed to come evenly from above.)
            for (int j = 0; j < ALT_N; j++)
                for (int c = 0; c < 3; c++) ag[j * 3 + c] += (float) (om[j][c] * mean[c] * (1 - tv[j][c]));
            airglow = ag;
        }
        for (int j = 0; j < ALT_N; j++)
            for (int i = 0; i < AZ_N; i++)
                for (int c = 0; c < 3; c++) sky.rad[(j * AZ_N + i) * 3 + c] += airglow[j * 3 + c];
    }

    // --- seeing it ------------------------------------------------------------------------------

    static double lum(double[] rgb) { return 0.2126 * rgb[0] + 0.7152 * rgb[1] + 0.0722 * rgb[2]; }

    /** V surface brightness (mag/arcsec²) of luminance {@code y} (I/F). */
    static double mag(double y) { return SkyLight.WHITE_MAG - 2.5 * Math.log10(Math.max(y, 1e-30)); }

    /**
     * Field factor of the naked-eye limit (Crumey 2014, eq. 53). It covers observing conditions and
     * the observer: 1.4–2.4 in practice; 2 is his typical value (a limit of 6.2 under a 21.8 sky).
     */
    static final double FIELD_FACTOR = 2;

    /**
     * Faintest star (V) the naked eye sees against a sky of luminance {@code y} (I/F), from the
     * dark through daylight. Uses Crumey (2014): the threshold illuminance of a point source
     * against background B (cd/m²) is his eq. 34 with Blackwell's (1946) data (eq. 28). Crumey's
     * conversions: 1 cd/m² is V = 12.58 mag/arcsec², and m = −2.5 log ΔI − 13.99 for ΔI in lux.
     */
    static double limitingMagnitude(double y) {
        double B = Math.pow(10, (12.58 - mag(y)) / 2.5);
        double b4 = Math.pow(B, 0.25), b2 = Math.sqrt(B), b34 = b4 * b2;
        double a1 = 5.949e-8, a2 = -2.389e-7, a3 = 2.459e-7, a4 = 4.120e-4, a5 = -4.225e-4;
        double root = Math.sqrt(Math.max(0, a1 * b2 + a2 * b34 + a3 * B));
        double dI = FIELD_FACTOR * sq(root + a4 * b4 + a5 * b2);
        return -2.5 * Math.log10(dI) - 13.99;
    }

    private static double nightLum = Double.NaN;

    /** Hemisphere luminance (I/F) of the dark, moonless night sky at sea level: the airglow. */
    static synchronized double nightLuminance() {
        if (Double.isNaN(nightLum)) nightLum = earth(1).sky(null, 0, null, 0, null, true).hemisphere;
        return nightLum;
    }

    /** Hemisphere luminance (I/F) of a clear day sky with the Sun ~60° up, and the exposure that shows its zenith at ~0.3 of full scale. */
    static final double DAY_LUM = 0.1, DAY_EXPOSURE = 6.5;

    /**
     * The eye's exposure (display value per unit I/F) when adapted to a sky of hemisphere
     * luminance {@code y}. The eye takes in a range of ~10⁷ in sky brightness by adapting, but
     * its sensation grows by less: a power law from full dark adaptation
     * ({@link SkyLight#EYE_EV}, the 3-D view's eye, at the airglow) to a day sky shown as a
     * screen shows one, never past full dark adaptation.
     */
    static double exposure(double y) {
        double yn = nightLuminance(), en = Math.pow(2, SkyLight.EYE_EV);
        if (!(y > yn)) return en;
        double p = Math.log(en / DAY_EXPOSURE) / Math.log(DAY_LUM / yn);
        return en * Math.pow(y / yn, -p);
    }

    /**
     * How much colour the eye sees at adaptation luminance {@code y} (I/F): the rods' share at
     * night ({@link SkyLight#EYE_SATURATION}) up to the cones' full colour, across the mesopic
     * range 0.005–5 cd/m² (CIE 2010; 18.3 to 10.8 V mag/arcsec²), linear in log luminance.
     */
    static double saturation(double y) {
        double m = mag(y), f = Math.max(0, Math.min(1, (18.33 - m) / (18.33 - 10.83)));
        return SkyLight.EYE_SATURATION + (1 - SkyLight.EYE_SATURATION) * f;
    }

    private static double sq(double x) { return x * x; }
    private static double dot(double[] x, double[] y) { return x[0] * y[0] + x[1] * y[1] + x[2] * y[2]; }
}
