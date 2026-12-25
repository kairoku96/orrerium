import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;
import java.util.stream.IntStream;
import javax.swing.SwingUtilities;

/**
 * The sky over a place on the Moon, laid behind the ground {@link MoonTerrainRenderer} draws. All
 * of it is the simulation's own: its stars and Milky Way ({@link SkyLight}), the Sun and planets
 * where its integration puts them, and the 3-D view's Earth, with its clouds and air,
 * painted as that view paints it, from this very spot. There is no air here: nothing is refracted or dimmed,
 * and the sky between the stars is black by day too.
 *
 * <p><b>One exposure.</b> Ground and sky are in the same light (that of a white surface in full
 * sunlight at 1 AU), so one exposure serves both: set for the sunlit ground it leaves the stars
 * out, and set for the stars it burns Earth out, as a camera's would.
 *
 * <p><b>Earth is dim.</b> The 3-D view's Earth returns about a quarter of the light measured for the
 * real one (a full disc of 0.11, not 0.43: its clouds are too thin, and it is the one planet not
 * scaled to its measured albedo). It is shown here as that view has it; the light on the ground
 * ({@link MoonLight}) is the measured one.
 *
 * <p><b>Eclipses.</b> When Earth hides the Sun, its air bends some of the light round it: a red
 * {@link Ring}, which lights the ground too.
 *
 * <p><b>Glare.</b> The Sun and Earth have the halo of the 3-D view's point spread function, over the
 * ground too, carrying the light that clears the hills.
 *
 * <p>{@link #frame} works out what a picture holds; {@link MoonSkyRenderer} draws it on the GPU,
 * and {@link #draw} on the CPU, slowly: the picture the other is checked against.
 *
 * <p>Directions are {east, north, up} at the site, the axes of the ground's own grid, or, where
 * said, level with the eye. Planets are points (none is wider than about an arc minute).
 */
final class MoonSky {
    private static final double AU_KM = 149_597_870.7, C_AUD = 299_792.458 * 86_400 / AU_KM, DAY = 86_400;
    private static final double EARTH_KM = 6371.0084, DEG2_PER_SR = Math.pow(180 / Math.PI, 2);
    /** Earth's picture is laid in out to this many of its radii: past its air. */
    static final double AIR = 1.016;

    /** Paints the simulation's Earth as it stands at the simulation's clock. Called on Swing's thread. */
    interface EarthPainter {
        /** The largest radius it can paint (pixels). */
        double room();
        /**
         * Paint Earth with its outline {@code r} pixels in radius about ({@code cx}, {@code cy}), seen from the
         * direction {@code eye} (a unit vector in the 3-D view's axes) at {@code k} of its radii.
         */
        void paint(Graphics2D g, double cx, double cy, double r, double[] eye, double k, double exposure);
    }

    private final MoonTerrain ground;
    private final EarthPainter painter;
    private final double[] sunRGB = new double[3];

    /** {@code painter}: of a simulation whose clock stands at the times asked for; null leaves Earth out. */
    MoonSky(MoonTerrain ground, EarthPainter painter) {
        this.ground = ground;
        this.painter = painter;
        SkyLight.blackbody(SolarDisc.T_EFF, sunRGB);
    }

    // --------------------------------------------------------------------------- where things are

    /** A point of light: its direction and V magnitude. */
    record Body(String name, double[] dir, double mag, double bv) { }

    /** Where everything stands at one instant, seen from the site. */
    static final class Places {
        final double t;
        final MoonLight light;
        /** Ecliptic J2000 to {east, north, up}, row by row. */
        final double[] toLocal;
        /** The Moon's velocity over the speed of light (ecliptic): it moves the stars by up to 21". */
        final double[] beta;
        /** Earth's centre to the eye (km, ecliptic). */
        final double[] earthToSite;
        final java.util.List<Body> bodies = new java.util.ArrayList<>();

        Places(MoonTerrain g, double t) {
            this.t = t;
            light = MoonLight.at(g, t);
            double tt = Astro.ttSeconds(t);
            double[] M = MoonEphemeris.bodyToEcliptic(tt), S = SolarSystemSimulation.ephemerisStates(t);
            double la = Math.toRadians(g.latDeg), lo = Math.toRadians(g.lonDeg);
            double[][] axes = {{-Math.sin(lo), Math.cos(lo), 0},
                    {-Math.sin(la) * Math.cos(lo), -Math.sin(la) * Math.sin(lo), Math.cos(la)},
                    {Math.cos(la) * Math.cos(lo), Math.cos(la) * Math.sin(lo), Math.sin(la)}};
            toLocal = new double[9];
            for (int k = 0; k < 3; k++) System.arraycopy(Astro.apply(M, axes[k][0], axes[k][1], axes[k][2]), 0, toLocal, 3 * k, 3);
            double[] m = MoonEphemeris.geocentricEclipticAU(t);
            double[] site = MoonEphemeris.siteEcliptic(g.latDeg, g.lonDeg, g.height(0, 0) / 1000, tt);
            beta = MoonLight.beta(t, S);
            earthToSite = new double[3];
            double[] at = new double[3];                                    // the eye, from the Sun (AU)
            for (int c = 0; c < 3; c++) {
                earthToSite[c] = m[c] * AU_KM + site[c];
                at[c] = S[12 + c] + earthToSite[c] / AU_KM;
            }
            for (int i = 0; i < BV.length; i++) {
                if (i == 2) continue;
                double[] p = {S[6 * i], S[6 * i + 1], S[6 * i + 2]}, v = {S[6 * i + 3], S[6 * i + 4], S[6 * i + 5]};
                double tau = lightDays(p, v, at);
                double[] q = {p[0] - v[0] * tau, p[1] - v[1] * tau, p[2] - v[2] * tau}, los = sub(q, at);
                double d = norm(los), r = norm(q), phase = Math.acos(clamp((los[0] * q[0] + los[1] * q[1] + los[2] * q[2]) / (d * r)));
                double[] pole = i == 5 ? SolarSystemSimulation.iauPoleEcliptic(5, t) : null;
                double sinB = pole == null ? 0 : Math.abs(pole[0] * los[0] + pole[1] * los[1] + pole[2] * los[2]) / d;
                bodies.add(new Body(SolarSystemSimulation.bodyName(i), local(aberrate(los)), magnitude(i, r * d, Math.toDegrees(phase), sinB), BV[i]));
                double[] H = i == 4 ? JUPITER_H : i == 5 ? TITAN_H : null;   // the moons a star chart would show
                for (int k = 0; H != null && k < H.length; k++) {
                    double[] o = SatelliteEphemeris.positionKm(i, k, Astro.ttSeconds(t - tau * DAY));
                    double[] w = {los[0] + o[0] / AU_KM, los[1] + o[1] / AU_KM, los[2] + o[2] / AU_KM};
                    bodies.add(new Body(SolarSystemSimulation.MOON_NAMES[i][k], local(aberrate(w)), H[k] + 5 * Math.log10(r * d), 1.0));
                }
            }
        }

        /** The unit vector {east, north, up} of an ecliptic direction. */
        double[] local(double[] e) {
            double[] v = Astro.apply(toLocal, e[0], e[1], e[2]);
            double n = norm(v);
            return new double[]{v[0] / n, v[1] / n, v[2] / n};
        }

        /** A direction as the moving Moon sees it. */
        private double[] aberrate(double[] v) {
            double n = norm(v);
            return new double[]{v[0] / n + beta[0], v[1] / n + beta[1], v[2] / n + beta[2]};
        }

        private static double lightDays(double[] p, double[] v, double[] at) {
            double tau = 0;
            for (int k = 0; k < 4; k++)
                tau = Math.hypot(Math.hypot(p[0] - v[0] * tau - at[0], p[1] - v[1] * tau - at[1]), p[2] - v[2] * tau - at[2]) / C_AUD;
            return tau;
        }
    }

    /** B − V of the planets and dwarf planets, in the simulation's order (Mallama et al. 2017 for the planets). */
    private static final double[] BV = {0.97, 0.82, 0, 1.43, 0.83, 1.04, 0.56, 0.41, 0.87, 0.73, 0.64, 0.78};
    /** Absolute magnitudes of Io, Europa, Ganymede and Callisto, and of Titan, as in {@link SkyView}. */
    private static final double[] JUPITER_H = {-1.68, -1.41, -2.09, -1.05}, TITAN_H = {-1.28};

    /** V magnitude, by {@link SkyView}'s formulas: {@code rd} the two distances' product (AU²), {@code p} the phase (deg), {@code sinB} Saturn's ring opening. */
    private static double magnitude(int i, double rd, double p, double sinB) {
        double d5 = 5 * Math.log10(rd);
        return d5 + switch (i) {
            case 0 -> -0.42 + 0.0380 * p - 0.000273 * p * p + 0.000002 * p * p * p;
            case 1 -> -4.40 + 0.0009 * p + 0.000239 * p * p - 0.00000065 * p * p * p;
            case 3 -> -1.52 + 0.016 * p;
            case 4 -> -9.40 + 0.005 * p;
            case 5 -> -8.88 + 0.044 * p - 2.60 * sinB + 1.25 * sinB * sinB;
            case 6 -> -7.19;
            case 7 -> -6.87;
            case 8 -> -1.00;
            case 9 -> 3.34 + 0.03 * p;
            case 10 -> 0.2;
            case 11 -> -1.2;
            default -> throw new IllegalArgumentException("body " + i);
        };
    }

    private Places places;

    Places at(double t) {
        if (places == null || places.t != t) places = new Places(ground, t);
        return places;
    }

    // ------------------------------------------------------------------------------------- Earth

    /** The largest picture of Earth, and the smallest (pixels square). */
    private static final int PATCH = 1024, LEAST = 64;
    /** Earth's radius in its picture, as a share of the picture's half width. */
    static final double FILL = 0.92;

    /** Earth's light (radiance, linear r g b) as the 3-D view paints it. */
    static final class Earth {
        double t, exposure;
        int n;                                   // the picture's size
        float[] pic;
        double[] right, down;                    // its axes ({east, north, up} at the site)
        double[] sum = new double[3];            // mean radiance over Earth's disc
        double cx, cy, lit;                      // where its light is centred (Earth radii), and its lit share
    }

    private Earth earth;
    /** The time the last picture of Earth took (ms). */
    double earthMs;

    /**
     * Earth seen from the site now, for a view of {@code radPx} pixels to its radius: the picture at
     * hand while nothing on it has moved by a third of a pixel, else a new one, no larger than is needed.
     */
    private Earth earth(Places p, double exposure, double radPx) {
        int n = LEAST;
        double room = painter.room() / 1.03;                              // (its air too)
        while (n < PATCH && FILL * n / 2 < 0.9 * radPx && FILL * n <= room) n *= 2;
        if (earth != null && earth.n == n && Math.abs(p.t - earth.t) * 7.3e-5 * Math.min(radPx, n / 2.0) < 0.3
                && exposure / earth.exposure < 1.5 && earth.exposure / exposure < 1.5) return earth;
        long t0 = System.nanoTime();
        Earth e = new Earth();
        e.t = p.t; e.exposure = exposure; e.n = n;
        double[] w = unit(SolarSystemSimulation.eclToWorld(p.earthToSite[0], p.earthToSite[1], p.earthToSite[2]));
        double k = 1 / Math.sin(p.light.earthRadius());
        // Bright parts from a short exposure, dark ones (the night side) from one like the view's.
        float[] shortE = paint(n, w, k, 0.6), longE = exposure > 0.9 ? paint(n, w, k, exposure) : null;
        float[] a = e.pic = new float[n * n * 3];
        for (int i = 0; i < a.length; i++) a[i] = longE != null && longE[i] < 0.85f ? (float) (longE[i] / exposure) : shortE[i] / 0.6f;
        // The picture's axes, by the angles of the 3-D view's camera (SolarSystemSimulation.skyView).
        double cp = clamp(w[2]), sp = Math.sqrt(Math.max(1e-12, 1 - cp * cp)), sy = w[0] / sp, cy = w[1] / sp;
        e.right = p.local(toEcl(-cy, sy, 0));
        e.down = p.local(toEcl(sy * cp, cy * cp, -sp));
        double lum = 0, peak = 0, disc = Math.PI * FILL * FILL * n * n / 4;
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
            double u = (2 * (x + 0.5) / n - 1) / FILL, v = (2 * (y + 0.5) / n - 1) / FILL;
            if (u * u + v * v > AIR * AIR) continue;
            int o = (y * n + x) * 3;
            for (int c = 0; c < 3; c++) e.sum[c] += a[o + c] / disc;
            double l = 0.2126 * a[o] + 0.7152 * a[o + 1] + 0.0722 * a[o + 2];
            lum += l; peak += l * l; e.cx += l * u; e.cy += l * v;
        }
        if (lum > 0) { e.cx /= lum; e.cy /= lum; e.lit = Math.min(1, lum * lum / peak / disc); }
        earthMs = (System.nanoTime() - t0) / 1e6;
        return earth = e;
    }

    private static double[] toEcl(double x, double y, double z) { return new double[]{-y, x, z}; }

    /** Earth at one exposure, {@code n} pixels square, back in linear light. */
    private float[] paint(int n, double[] eye, double k, double exposure) {
        BufferedImage im = new BufferedImage(n, n, BufferedImage.TYPE_INT_RGB);
        Runnable r = () -> {
            Graphics2D g = im.createGraphics();
            painter.paint(g, n / 2.0, n / 2.0, FILL * n / 2, eye, k, exposure);
            g.dispose();
        };
        if (SwingUtilities.isEventDispatchThread()) r.run();
        else try {
            SwingUtilities.invokeAndWait(r);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw new IllegalStateException(e.getCause());
        }
        int[] px = ((DataBufferInt) im.getRaster().getDataBuffer()).getData();
        float[] a = new float[px.length * 3];
        for (int i = 0; i < px.length; i++) for (int c = 0; c < 3; c++) a[3 * i + c] = LINEAR[px[i] >> (16 - 8 * c) & 255];
        return a;
    }

    /** The linear light each display code stands for (the inverse of LinearLight's tone and sRGB curves). */
    private static final float[] LINEAR = new float[256];
    static {
        for (int i = 0; i < 256; i++) {
            double x = LinearLight.toLinear(i / 255.0), w = 1 - LinearLight.KNEE;
            LINEAR[i] = (float) (x <= LinearLight.KNEE ? x : LinearLight.KNEE - w * Math.log(Math.max(0.01, 1 - (x - LinearLight.KNEE) / w)));
        }
    }

    /**
     * The Sun as Earth's air shows it round Earth's edge in an eclipse: what an observer in the shadow
     * sees as a ring of every sunset and sunrise on Earth at once. Each ray that grazes Earth is bent
     * and dimmed by its air as {@link Atmosphere.Limb} says, and shows the Sun's disc ({@link SolarDisc})
     * where it then points, or black space. The ring is only some kilometres deep, far less than a
     * pixel in most views, so its light is kept summed outward from the ground: the mean over any
     * depth is the difference of two sums. {@link UmbraLight} is the same light on the ground.
     */
    static final class Ring {
        /** Directions round Earth, from the Sun's side (0) to the far one (π); and heights, from the ground to the top of the air. */
        static final int NA = 512, NB = 256;
        final double sep, sunR, k;
        /** Radiance (linear r, g, b, a white surface in sunlight being 1) summed over impact parameter (Earth radii): NB rows of NA. */
        final float[] sum = new float[NA * NB * 3];
        /** Its light over that of a white surface in full sunlight, at normal incidence. */
        final double[] light = new double[3];
        /**
         * By direction round Earth (both sides together): the light in the ring, and that of the Sun past the air
         * with its mean distance from Earth's centre (rad); r, g, b as {@link #light}, NA of each.
         */
        final double[] round = new double[NA * 3], past = new double[NA * 3], pastAt = new double[NA];
        /** Where the light of the Sun past the air is centred, toward the Sun from Earth's centre (rad). */
        final double pastCentre;

        /** The Sun's centre {@code sep} from Earth's, its radius {@code sunR} (rad), seen from {@code k} Earth radii. */
        Ring(double sep, double sunR, double k) {
            this.sep = sep; this.sunR = sunR; this.k = k;
            Atmosphere.Limb limb = Atmosphere.forPlanet(2).limb();
            double db = (AIR - 1) / (NB - 1);
            double top = Math.asin(AIR / k);
            double[][] part = IntStream.range(0, NA).parallel().mapToObj(i -> {
                double phi = Math.PI * i / (NA - 1), cos = Math.cos(phi), sin = Math.sin(phi), end = i == 0 || i == NA - 1 ? 0.5 : 1;
                double[] t = new double[4], s = new double[3], at = new double[3], o = new double[2];
                for (int j = 1; j < NB; j++) {
                    for (int q = 0; q < 4; q++) {
                        double b = 1 + (j - 1 + (q + 0.5) / 4) * db;
                        if (b < limb.b0) continue;                                    // it meets the ground
                        limb.at(b, t);
                        double seen = Math.asin(b / k), to = seen - t[3], x = to * cos - sep, y = to * sin, r2 = (x * x + y * y) / (sunR * sunR);
                        if (r2 >= 1) continue;
                        SolarDisc.limb(Math.sqrt(1 - r2), s);
                        double w = SolarDisc.RADIANCE * db / 4, solid = 2 * end * Math.PI / (NA - 1) * b / (k * k * Math.cos(seen));
                        for (int c = 0; c < 3; c++) {
                            double l = w * s[c] * t[c];
                            at[c] += l;
                            round[3 * i + c] += l * solid / Math.PI;
                        }
                    }
                    for (int c = 0; c < 3; c++) sum[(j * NA + i) * 3 + c] = (float) at[c];
                }
                double depth = Math.max(0, sep + sunR - top);
                for (int q = 0; q < 64 && depth > 0; q++) {
                    double to = top + (q + 0.5) / 64 * depth, x = to * cos - sep, y = to * sin, r2 = (x * x + y * y) / (sunR * sunR);
                    if (r2 >= 1) continue;
                    SolarDisc.limb(Math.sqrt(1 - r2), s);
                    double w = SolarDisc.RADIANCE * 2 * end / (NA - 1) * Math.sin(to) * depth / 64;
                    for (int c = 0; c < 3; c++) past[3 * i + c] += w * s[c];
                    o[0] += w * s[1]; o[1] += w * s[1] * to;
                }
                pastAt[i] = o[0] > 0 ? o[1] / o[0] : top;
                return new double[]{o[0], o[1] * cos};
            }).toArray(double[][]::new);
            double l = 0, x = 0;
            for (double[] o : part) { l += o[0]; x += o[1]; }
            for (int i = 0; i < round.length; i++) light[i % 3] += round[i];
            pastCentre = l > 0 ? x / l : sep;
        }

        /** The mean radiance at ({@code x}, {@code y}) Earth radii (of tangent), x toward the Sun, over {@code half} (radii) either way outward. */
        void at(double x, double y, double tan, double half, double[] out) {
            double s = Math.hypot(x, y) * tan, b = k * s / Math.sqrt(1 + s * s), a = Math.abs(Math.atan2(y, x)) / Math.PI * (NA - 1);
            Arrays.fill(out, 0);
            if (b + half < 1 || b - half > AIR) return;
            int i = Math.min(NA - 2, (int) a);
            for (int way = -1; way <= 1; way += 2) {
                double h = Math.max(0, Math.min(NB - 1, (b + way * half - 1) / (AIR - 1) * (NB - 1)));
                int j = Math.min(NB - 2, (int) h);
                double f = a - i, g = h - j;
                for (int c = 0, o = (j * NA + i) * 3; c < 3; c++, o++)
                    out[c] += way / (2 * half) * ((sum[o] * (1 - f) + sum[o + 3] * f) * (1 - g) + (sum[o + 3 * NA] * (1 - f) + sum[o + 3 * NA + 3] * f) * g);
            }
        }
    }

    /**
     * Glare of light along a closed line on the picture: the halo of {@link SkyLight}'s point spread
     * function, {@code (1 + d²/r0²)^(−3/2)}, summed over straight pieces between {@code N} corners,
     * the light per pixel of length running evenly from one corner to the next: that sum is exact.
     * Four numbers a corner in {@code at} (x, y, 0, 0) and in {@code light} (r, g, b per pixel, 0).
     * It runs about ({@code x}, {@code y}) at about {@code r} pixels.
     */
    record Line(float[] at, float[] light, double x, double y, double r) {
        /** Corners; and those of the coarse line that does for places far from it. */
        static final int N = 96, FEW = 24;
        static final double K = SkyLight.HALO * 0.5 * SkyLight.HALO_R0 / Math.PI;

        void add(float[] buf, int w, int y0, int y1) {
            double r02 = SkyLight.HALO_R0 * SkyLight.HALO_R0;
            for (int y = y0; y < y1; y++) for (int x = 0; x < w; x++) {
                double r = 0, g = 0, b = 0;
                for (int i = 0, n0 = at.length / 4; i < n0; i++) {
                    int p = 4 * i, q = 4 * ((i + 1) % n0);
                    double dx = at[q] - at[p], dy = at[q + 1] - at[p + 1], n = Math.sqrt(dx * dx + dy * dy);
                    if (n < 1e-6) continue;
                    double px = at[p] - (x + 0.5), py = at[p + 1] - (y + 0.5), l = (px * dx + py * dy) / n, m = l + n;
                    double a = r02 + Math.max(0, px * px + py * py - l * l), s = 1 / Math.sqrt(a + l * l), t = 1 / Math.sqrt(a + m * m);
                    // ∫ dl and ∫ l dl of (a + l²)^(−3/2), then the light at each end's share
                    double even = (m * t - l * s) / a, far = (s - t - l * even) / n, near = even - far;
                    r += near * light[p] + far * light[q]; g += near * light[p + 1] + far * light[q + 1]; b += near * light[p + 2] + far * light[q + 2];
                }
                int o = (y * w + x) * 3;
                buf[o] += (float) (K * r); buf[o + 1] += (float) (K * g); buf[o + 2] += (float) (K * b);
            }
        }
    }

    /**
     * Where light round Earth's edge in an eclipse makes glare: the ring's, that of the air Earth's
     * picture {@code e} shows lit from behind, and the share {@code thin} of that of the Sun past the air.
     */
    private Line line(Ring o, Earth e, MoonLight l, Camera cam, double thin, double exposure, int corners) {
        int half = corners / 2;                      // corners from the Sun's side to the far one, closest near the Sun
        double edge = l.earthRadius();
        double[][] ax = ringAxes(l), sum = new double[half + 1][5];    // light r, g, b; and the mean distance's sum and weight
        for (int i = 0; i < Ring.NA; i++) {
            double f = Math.sqrt(i / (Ring.NA - 1.0)) * half;
            for (int c = 0; c < 3; c++) {
                double a = o.round[3 * i + c], b = thin * o.past[3 * i + c];
                share(sum, f, c, a + b);
                if (c == 1) { share(sum, f, 3, a * edge + b * o.pastAt[i]); share(sum, f, 4, a + b); }
            }
        }
        if (e != null) {                             // (worked out once for each picture)
            if (airOf != e || airRing != o) { air = airlight(e, ax, edge); airOf = e; airRing = o; }
            for (int i = 0; i < air.length; i++) for (int c = 0; c < 3; c++) share(sum, Math.sqrt((i + 0.5) / air.length) * half, c, air[i][c]);
        }
        float[] at = new float[4 * corners], light = new float[4 * corners];
        double[] ec = cam.axes(l.earth()), x1 = cam.axes(ax[0]), y1 = cam.axes(ax[1]);
        for (int i = 0; i < corners; i++) {
            int j = i <= half ? i : corners - i;
            // The pieces cut inside the circle by a twelfth of their angle squared on average: set the corners out by that.
            double before = Math.PI * (j == 0 ? 1 : 2 * j - 1) / (half * half), after = Math.PI * (j == half ? 2 * j - 1 : 2 * j + 1) / (half * half);
            double phi = Math.PI * j * j / (half * half), r = Math.tan(sum[j][4] > 0 ? sum[j][3] / sum[j][4] : edge) * (1 + (before * before + after * after) / 24);
            double a = r * Math.cos(phi), b = (i <= half ? 1 : -1) * r * Math.sin(phi), z = -(ec[2] + a * x1[2] + b * y1[2]);
            at[4 * i] = (float) (cam.w / 2 + cam.f * (ec[0] + a * x1[0] + b * y1[0]) / z);
            at[4 * i + 1] = (float) (cam.h / 2 + cam.f * (ec[1] + a * x1[1] + b * y1[1]) / z);
        }
        double px = cam.f / Math.pow(-ec[2], 1.5), px2 = exposure * Math.PI * px * px;
        for (int i = 0; i < corners; i++) {
            int j = i <= half ? i : corners - i, p = 4 * ((i + corners - 1) % corners), q = 4 * i, r = 4 * ((i + 1) % corners);
            double length = 0.5 * (Math.hypot(at[q] - at[p], at[q + 1] - at[p + 1]) + Math.hypot(at[r] - at[q], at[r + 1] - at[q + 1]));
            for (int c = 0; c < 3; c++) light[q + c] = (float) (px2 * sum[j][c] / (j == 0 || j == half ? 1 : 2) / Math.max(1e-6, length));
        }
        return new Line(at, light, cam.w / 2 + cam.f * ec[0] / -ec[2], cam.h / 2 + cam.f * ec[1] / -ec[2], px * edge);
    }

    private Earth airOf;
    private Ring airRing;
    private double[][] air;

    /** The light of Earth's picture {@code e} by direction round it from the Sun's side to the far one, in 360 even parts, both sides together. */
    private static double[][] airlight(Earth e, double[][] ax, double edge) {
        double[][] sum = new double[360][3];
        double solid = 4 * edge * edge / (FILL * FILL * e.n * e.n) / Math.PI;
        double[] rx = {dot(e.right, ax[0]), dot(e.right, ax[1])}, dx = {dot(e.down, ax[0]), dot(e.down, ax[1])};
        for (int y = 0; y < e.n; y++) for (int x = 0; x < e.n; x++) {
            int p = (y * e.n + x) * 3;
            if (!(e.pic[p] + e.pic[p + 1] + e.pic[p + 2] > 1e-6f)) continue;
            double u = x + 0.5 - e.n / 2.0, v = y + 0.5 - e.n / 2.0;
            double[] to = sum[Math.min(359, (int) (Math.abs(Math.atan2(u * rx[1] + v * dx[1], u * rx[0] + v * dx[0])) / Math.PI * 360))];
            for (int c = 0; c < 3; c++) to[c] += e.pic[p + c] * solid;
        }
        return sum;
    }

    /** Put {@code v} into the two rows either side of {@code f}. */
    private static void share(double[][] sum, double f, int c, double v) {
        int i = Math.min(sum.length - 2, (int) f);
        sum[i][c] += v * (i + 1 - f); sum[i + 1][c] += v * (f - i);
    }

    private Ring ring;

    /** The ring of an eclipse, or null while the Sun is clear of Earth's air. The last one serves while the Sun has moved by under {@code still} (rad). */
    private Ring ring(MoonLight l, double still) {
        double sep = angle(l.sun(), l.earth()), k = 1 / Math.sin(l.earthRadius());
        if (sep > l.sunRadius() + Math.asin(AIR / k)) return null;
        if (ring == null || Math.abs(sep - ring.sep) > still || Math.abs(k / ring.k - 1) > 1e-4) ring = new Ring(sep, l.sunRadius(), k);
        return ring;
    }

    /** Across the sky from Earth's centre toward the Sun, and square to that. */
    static double[][] ringAxes(MoonLight l) {
        double[] d = l.earth(), s = l.sun();
        double dot = d[0] * s[0] + d[1] * s[1] + d[2] * s[2];
        double[] x = {s[0] - dot * d[0], s[1] - dot * d[1], s[2] - dot * d[2]};
        x = norm(x) < 1e-9 ? unit(new double[]{d[1], -d[0], 0}) : unit(x);
        return new double[][]{x, cross(d, x)};
    }

    /** Half the depth (Earth radii) a quarter of a pixel covers at Earth, or a little more: the ring's light is averaged over it. */
    static double ringBlur(Camera cam, double[] c, double k) { return 0.6 * k * Math.pow(-c[2], 1.5) / cam.f / 4; }

    // ----------------------------------------------------------------------------------- picture

    /** The part of a disc's light that clears the hills: its share, and its centre in disc radii (right, up). */
    private record Clear(double share, double x, double y) { }

    private double[] hills, hillsAt;
    private double hillsAz;

    /** How much of a disc of radius {@code r} toward {@code d} (level with the eye) clears the skyline. */
    private Clear clear(MoonTerrainRenderer.View v, double[] d, double r) {
        double az = Math.atan2(d[0], d[1]), up = Math.asin(clamp(d[2])), n = 0, k = 0, sx = 0, sy = 0;
        if (up > Math.toRadians(35)) return new Clear(1, 0, 0);            // no hill here comes near
        if (up < Math.toRadians(-10)) return new Clear(0, 0, 0);
        // The skyline over the disc's width, kept while the eye stays and the disc moves under a fiftieth of itself.
        double[] key = {v.east(), v.north(), v.eye(), r};
        if (hills == null || !Arrays.equals(key, hillsAt) || Math.abs(Math.IEEEremainder(az - hillsAz, 2 * Math.PI)) * Math.cos(up) > r / 50) {
            hills = IntStream.range(0, 9).parallel().mapToDouble(i -> ground.skyline(v.east(), v.north(), v.eye(), az + (i - 4) / 4.5 * r / Math.cos(up), null)).toArray();
            hillsAt = key; hillsAz = az;
        }
        for (int i = 0; i < 9; i++) {
            double x = (i - 4) / 4.5, sky = hills[i];
            for (int j = 0; j < 33; j++) {
                double y = (j - 16) / 16.5;
                if (x * x + y * y > 1) continue;
                k++;
                if (up + y * r > sky) { n++; sx += x; sy += y; }
            }
        }
        return n == 0 ? new Clear(0, 0, 0) : new Clear(n / k, sx / n, sy / n);
    }

    /** Light spread round a bright disc of radius {@code r} pixels at (x, y): {@link SkyLight#discHalo}'s arguments. */
    record Halo(double x, double y, double r, double reach, double red, double green, double blue) { }

    /** What a picture holds, for {@link #draw} and {@link MoonSkyRenderer}. */
    static final class Frame {
        Places p;
        MoonTerrainRenderer.View view;
        Camera cam;
        int w, h;
        /** The ground may be drawn this much smaller each way, for speed; the sky never is. */
        double groundScale = 1;
        /** Equatorial axes to the camera's ({right, down, back}), row by row, for the stars. */
        final double[] rot = new double[9];
        /** Linear value of 1 S10, and of the Sun's mean disc. */
        double scale, sunL;
        /** Earth's picture, or null if none is needed. */
        Earth earth;
        /** The Sun through Earth's air, or null when there is no eclipse. */
        Ring ring;
        /** Glare of the Sun, of Earth, and of the ring, or null. */
        Halo sunGlare, earthGlare;
        Line ringGlare, ringFar;
    }

    /** What the view {@code v} holds, {@code w × h} pixels, at sim time {@code t}. */
    Frame frame(MoonTerrainRenderer.View v, double t, int w, int h) {
        Frame o = new Frame();
        Places p = o.p = at(t);
        Camera cam = o.cam = new Camera(ground, v, w, h);
        o.view = v; o.w = w; o.h = h;
        o.scale = SkyLight.S10 * v.exposure();
        o.sunL = v.exposure() * SolarDisc.RADIANCE;
        // The stars turn with the aberration at the view's centre (over a wide view the rest of it
        // is under a tenth of a pixel).
        double[] b = p.beta, f = cam.fwdSite, back = p.local(sub(Astro.apply(transpose(p.toLocal), f[0], f[1], f[2]), b));
        double[] turn = between(back, f);
        for (int k = 0; k < 3; k++) {
            double[] e = Astro.eqToEcl(k == 0 ? 1 : 0, k == 1 ? 1 : 0, k == 2 ? 1 : 0), l = Astro.apply(p.toLocal, e[0], e[1], e[2]);
            double[] c = cam.axes(Astro.apply(turn, l[0], l[1], l[2]));
            for (int j = 0; j < 3; j++) o.rot[3 * j + k] = c[j];
        }
        MoonLight l = p.light;
        double[] sc = cam.axes(l.sun()), ec = cam.axes(l.earth());
        boolean shown = ec[2] < 0 && cam.reaches(ec, l.earthRadius() * 2 + 0.02);
        if (painter != null && (shown || v.exposure() > 200 && ec[2] < 0)) o.earth = earth(p, v.exposure(), cam.f * l.earthRadius());
        if (ec[2] < -0.05) o.ring = ring(l, Math.min(0.2 / cam.f, l.sunRadius() / 50));
        // Glare: of the Sun that Earth, its air and the hills leave, of the light through that air, and of Earth.
        double thin = 0;                                                   // the Sun's part so thin that its glare is a line's
        if (o.ring != null) { double x = clamp((0.6 - l.sunSeen()) / 0.3); x = Math.max(0, x); thin = x * x * (3 - 2 * x); }
        if (sc[2] < -0.05) {
            Clear c = clear(v, cam.level(l.sun()), l.sunRadius());
            double open = c.share * (1 - overlap(angle(l.sun(), l.earth()), l.sunRadius(), Math.asin(AIR * Math.sin(l.earthRadius()))));
            double dx = l.sunRadius() * c.x, dy = l.sunRadius() * c.y;
            if (o.ring != null) {                                              // what is left of it is off its centre
                double[] x = cam.axes(ringAxes(l)[0]);
                dx += (o.ring.pastCentre - o.ring.sep) * x[0]; dy -= (o.ring.pastCentre - o.ring.sep) * x[1];
            }
            o.sunGlare = halo(cam, sc, l.sunRadius(), dx, dy, open, o.sunL * (1 - thin), sunRGB);
        }
        if (o.ring != null) {
            o.ringGlare = line(o.ring, o.earth, l, cam, thin, v.exposure(), Line.N);
            o.ringFar = line(o.ring, o.earth, l, cam, thin, v.exposure(), Line.FEW);
        }
        else if (o.earth != null && ec[2] < -0.05) {
            Earth e = o.earth;
            Clear c = clear(v, cam.level(l.earth()), l.earthRadius());
            double[] at = cam.axes(e.right), dn = cam.axes(e.down);
            double x = e.cx * at[0] + e.cy * dn[0], y = -(e.cx * at[1] + e.cy * dn[1]), lit = Math.max(1e-6, e.lit);
            o.earthGlare = halo(cam, ec, l.earthRadius(), l.earthRadius() * x, l.earthRadius() * y, lit * c.share, v.exposure() / lit, e.sum);
        }
        return o;
    }

    private float[] lin = new float[0];

    /**
     * The view {@code v}, {@code w × h} pixels, at sim time {@code t}, with {@code land} (the
     * renderer's picture of it, {@code ss} times as large each way) in front of the sky.
     */
    BufferedImage draw(MoonTerrainRenderer.View v, double t, BufferedImage land, int ss, int w, int h) {
        Frame o = frame(v, t, w, h);
        Places p = o.p;
        Camera cam = o.cam;
        if (lin.length != w * h * 3) lin = new float[w * h * 3];
        else Arrays.fill(lin, 0);
        float[] buf = lin;
        int[] gp = ((DataBufferInt) land.getRaster().getDataBuffer()).getData();
        double scale = o.scale;
        SkyLight sky = SkyLight.get();
        if (sky != null) sky.render(buf, w, h, new SkyLight.View(o.rot, cam.f, w / 2.0, h / 2.0), scale, false, 1, StarCatalog.get(), t / (365.25 * DAY));

        // Planets, as the stars are drawn.
        float[] rgb = new float[3];
        for (Body b : p.bodies) {
            double[] c = cam.axes(b.dir);
            if (c[2] > -1e-3) continue;
            double x = w / 2.0 + cam.f * c[0] / -c[2], y = h / 2.0 + cam.f * c[1] / -c[2];
            if (x < -60 || y < -60 || x > w + 60 || y > h + 60) continue;
            int gx = (int) (x * ss), gy = (int) (y * ss);
            if (gx >= 0 && gy >= 0 && gx < w * ss && gy < h * ss && gp[gy * w * ss + gx] >>> 24 != 0) continue;   // behind a hill
            SkyLight.starColour(b.bv, rgb);
            double e = Math.pow(10, -0.4 * (b.mag - 10)) * scale / (-c[2] * c[2] * c[2] / (cam.f * cam.f) * DEG2_PER_SR);
            SkyLight.splat(buf, w, h, x, y, e * rgb[0], e * rgb[1], e * rgb[2]);
        }

        // The Sun's disc, then Earth in front of it.
        MoonLight l = p.light;
        disc(buf, w, h, cam, l.sun(), l.sunRadius(), 1, (rx, ry, q, out) -> {
            SolarDisc.limb(Math.sqrt(Math.max(0, 1 - q)), out);
            for (int k = 0; k < 3; k++) out[k] *= o.sunL;
        });
        Earth e = o.earth;
        if (e != null) {
            float[] pic = e.pic;
            int m = e.n;
            double ex = v.exposure(), k = FILL;
            disc(buf, w, h, cam, l.earth(), l.earthRadius(), AIR, (rx, ry, q, out) -> {
                // rx, ry: Earth radii along the picture's own axes
                double u = (rx * k + 1) * m / 2 - 0.5, s = (ry * k + 1) * m / 2 - 0.5;
                int i = Math.max(0, Math.min(m - 2, (int) u)), j = Math.max(0, Math.min(m - 2, (int) s));
                double fx = u - i, fy = s - j;
                for (int c = 0, a = (j * m + i) * 3; c < 3; c++, a++)
                    out[c] = ex * ((pic[a] * (1 - fx) + pic[a + 3] * fx) * (1 - fy) + (pic[a + 3 * m] * (1 - fx) + pic[a + 3 * m + 3] * fx) * fy);
            }, e.right, e.down);
        }
        if (o.ring != null) {
            double[][] ax = ringAxes(l);
            double tan = Math.tan(l.earthRadius()), half = ringBlur(cam, cam.axes(l.earth()), o.ring.k);
            float[] add = new float[buf.length];
            disc(add, w, h, cam, l.earth(), l.earthRadius(), AIR * 1.01, (x, y, q, out) -> {
                o.ring.at(x, y, tan, half, out);
                for (int c = 0; c < 3; c++) out[c] *= v.exposure();
            }, ax[0], ax[1]);
            for (int i = 0; i < buf.length; i++) buf[i] += add[i];
        }

        // The ground in front.
        int W = w * ss;
        float share = 1f / (ss * ss);
        IntStream.range(0, h).parallel().forEach(y -> {
            for (int x = 0; x < w; x++) {
                int a = (y * w + x) * 3, hit = 0;
                float r = 0, g = 0, bl = 0;
                for (int j = 0; j < ss; j++) for (int i = 0; i < ss; i++) {
                    int c = gp[(y * ss + j) * W + x * ss + i];
                    if (c >>> 24 == 0) continue;
                    hit++;
                    r += LINEAR[c >> 16 & 255]; g += LINEAR[c >> 8 & 255]; bl += LINEAR[c & 255];
                }
                if (hit == 0) continue;
                // Along the skyline a bright sky counts no more than white, or a sliver of it would hide the edge.
                float s = 1 - hit * share;
                buf[a] = Math.min(buf[a], 1) * s + r * share;
                buf[a + 1] = Math.min(buf[a + 1], 1) * s + g * share;
                buf[a + 2] = Math.min(buf[a + 2], 1) * s + bl * share;
            }
        });

        for (Halo g : new Halo[]{o.sunGlare, o.earthGlare})
            if (g != null) IntStream.range(0, h).parallel().forEach(j -> SkyLight.discHalo(buf, w, j, j + 1, g.x, g.y, g.r, g.reach, g.red, g.green, g.blue));
        if (o.ringGlare != null) IntStream.range(0, h).parallel().forEach(j -> o.ringGlare.add(buf, w, j, j + 1));
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        SkyLight.encode(buf, ((DataBufferInt) out.getRaster().getDataBuffer()).getData(), w, h);
        return out;
    }

    /** The view's axes and focal length. */
    static final class Camera {
        final double f, w, h;
        private final double[] r, u, a;             // right, up, ahead, level with the eye
        /** Ahead, in the site's axes. */
        final double[] fwdSite;
        private final double ce, cn, cos, sin;      // toward the eye from the site, and how far round the Moon

        Camera(MoonTerrain g, MoonTerrainRenderer.View v, int w, int h) {
            this.w = w; this.h = h;
            f = h / 2.0 / Math.tan(Math.toRadians(v.fov()) / 2);
            double az = Math.toRadians(v.az()), up = Math.toRadians(v.up()), d = Math.hypot(v.east(), v.north());
            a = new double[]{Math.sin(az) * Math.cos(up), Math.cos(az) * Math.cos(up), Math.sin(up)};
            r = new double[]{Math.cos(az), -Math.sin(az), 0};
            u = new double[]{-Math.sin(az) * Math.sin(up), -Math.cos(az) * Math.sin(up), Math.cos(up)};
            ce = d > 0 ? v.east() / d : 0; cn = d > 0 ? v.north() / d : 0;
            cos = Math.cos(d / MoonTerrain.R); sin = Math.sin(d / MoonTerrain.R);
            fwdSite = turn(a, -1);
        }

        /** A direction in the site's axes, level with the eye: the ground curves away between them. */
        double[] level(double[] d) { return turn(d, 1); }

        private double[] turn(double[] d, int way) {
            double out = d[0] * ce + d[1] * cn, k = out * cos - way * d[2] * sin - out;
            return new double[]{d[0] + k * ce, d[1] + k * cn, d[2] * cos + way * out * sin};
        }

        /** A direction in the site's axes as {right, down, toward the viewer}. */
        double[] axes(double[] site) {
            double[] d = level(site);
            return new double[]{d[0] * r[0] + d[1] * r[1], -(d[0] * u[0] + d[1] * u[1] + d[2] * u[2]), -(d[0] * a[0] + d[1] * a[1] + d[2] * a[2])};
        }

        /** Whether anything within {@code rad} of {@code c} (from {@link #axes}) can be in the picture. */
        boolean reaches(double[] c, double rad) {
            double m = f * Math.tan(Math.min(1.5, rad)) / (c[2] * c[2]) + 2, x = f * c[0] / -c[2], y = f * c[1] / -c[2];
            return Math.abs(x) < w / 2 + m && Math.abs(y) < h / 2 + m;
        }

        /** The pixel a direction in the site's axes falls on, or null if it is behind. */
        double[] pixel(double[] site) {
            double[] c = axes(site);
            return c[2] > -1e-6 ? null : new double[]{w / 2 + f * c[0] / -c[2], h / 2 + f * c[1] / -c[2]};
        }
    }

    private interface Paint { void at(double x, double y, double q, double[] out); }

    private static void disc(float[] buf, int w, int h, Camera cam, double[] d, double rad, double reach, Paint paint) {
        double[] east = {d[1], -d[0], 0}, a = cross(d, east);
        disc(buf, w, h, cam, d, rad, reach, paint, east, a);
    }

    /**
     * Paint a disc of angular radius {@code rad} toward {@code d} over the sky, out to {@code reach}
     * radii, from what {@code paint} gives at each point of it: x and y along {@code ax} and
     * {@code ay} and the squared distance from the centre, in radii (of tangent).
     */
    private static void disc(float[] buf, int w, int h, Camera cam, double[] d, double rad, double reach, Paint paint, double[] ax, double[] ay) {
        double[] c = cam.axes(d), x1 = cam.axes(unit(ax)), y1 = cam.axes(unit(ay));
        if (c[2] >= -0.02 || !cam.reaches(c, rad * reach)) return;
        double x0 = w / 2.0 + cam.f * c[0] / -c[2], y0 = h / 2.0 + cam.f * c[1] / -c[2], m = cam.f * Math.tan(rad * reach) / (c[2] * c[2]) * 1.1 + 2;
        int l = (int) Math.max(0, x0 - m), r = (int) Math.min(w - 1, x0 + m), t = (int) Math.max(0, y0 - m), b = (int) Math.min(h - 1, y0 + m);
        double inv = 1 / Math.tan(rad), out2 = reach * reach;
        if (t > b || l > r) return;
        IntStream.rangeClosed(t, b).parallel().forEach(y -> {
            double[] one = new double[3];
            for (int x = l; x <= r; x++) {
                double s0 = 0, s1 = 0, s2 = 0;
                int in = 0;
                for (int k = 0; k < 16; k++) {
                    double px = x + ((k & 3) + 0.5) / 4 - w / 2.0, py = y + ((k >> 2) + 0.5) / 4 - h / 2.0;
                    double z = -(px * c[0] + py * c[1] - cam.f * c[2]);          // −(ray · centre)
                    if (z >= 0) continue;
                    double u = (px * x1[0] + py * x1[1] - cam.f * x1[2]) / -z * inv, v = (px * y1[0] + py * y1[1] - cam.f * y1[2]) / -z * inv, q = u * u + v * v;
                    if (q > out2) continue;
                    paint.at(u, v, q, one);
                    s0 += one[0]; s1 += one[1]; s2 += one[2];
                    in++;
                }
                if (in == 0) continue;
                int o = (y * w + x) * 3;
                float keep = 1 - in / 16f;
                buf[o] = (float) (buf[o] * keep + s0 / 16); buf[o + 1] = (float) (buf[o + 1] * keep + s1 / 16); buf[o + 2] = (float) (buf[o + 2] * keep + s2 / 16);
            }
        });
    }

    /**
     * The halo of a disc of angular radius {@code rad} toward {@code c} ({@link Camera#axes}) of
     * which the share {@code open} shines, centred ({@code dx}, {@code dy}) radians right of and
     * above its centre, with radiance {@code l} times {@code rgb}.
     */
    private static Halo halo(Camera cam, double[] c, double rad, double dx, double dy, double open, double l, double[] rgb) {
        if (!(open > 0) || !(l > 0)) return null;
        double x = cam.w / 2 + cam.f * (c[0] / -c[2] + dx), y = cam.h / 2 + cam.f * (c[1] / -c[2] - dy);
        double px = cam.f / Math.pow(-c[2], 1.5), full = px * rad * Math.sqrt(open), e = l * Math.PI * full * full;
        double r = Math.max(0.1 * full, Math.min(full, px * (rad - Math.hypot(dx, dy))));   // kept inside the disc: glare has no rim of its own
        double er = e * rgb[0], eg = e * rgb[1], eb = e * rgb[2];
        return new Halo(x, y, r, SkyLight.haloReach(Math.max(er, Math.max(eg, eb)), r), er, eg, eb);
    }

    /** The share of a disc of radius {@code a} hidden by one of radius {@code b}, their centres {@code d} apart. */
    static double overlap(double d, double a, double b) {
        if (d >= a + b) return 0;
        if (d <= b - a) return 1;
        if (d <= a - b) return b * b / (a * a);
        double p = Math.acos(clamp((d * d + a * a - b * b) / (2 * d * a))), q = Math.acos(clamp((d * d + b * b - a * a) / (2 * d * b)));
        return (a * a * (p - Math.sin(2 * p) / 2) + b * b * (q - Math.sin(2 * q) / 2)) / (Math.PI * a * a);
    }

    // -------------------------------------------------------------------------------- arithmetic

    static double angle(double[] a, double[] b) { return Math.atan2(norm(cross(a, b)), a[0] * b[0] + a[1] * b[1] + a[2] * b[2]); }
    private static double norm(double[] a) { return Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]); }
    static double[] unit(double[] a) { double n = norm(a); return new double[]{a[0] / n, a[1] / n, a[2] / n}; }
    private static double dot(double[] a, double[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
    private static double[] sub(double[] a, double[] b) { return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
    private static double[] cross(double[] a, double[] b) { return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]}; }
    private static double clamp(double x) { return Math.max(-1, Math.min(1, x)); }
    private static double[] transpose(double[] m) { return new double[]{m[0], m[3], m[6], m[1], m[4], m[7], m[2], m[5], m[8]}; }

    /** The rotation (row by row) taking unit vector {@code a} to the nearby {@code b}. */
    private static double[] between(double[] a, double[] b) {
        double[] v = cross(a, b);
        double k = 1 / (1 + a[0] * b[0] + a[1] * b[1] + a[2] * b[2]);
        return new double[]{1 - k * (v[1] * v[1] + v[2] * v[2]), k * v[0] * v[1] - v[2], k * v[0] * v[2] + v[1],
                k * v[0] * v[1] + v[2], 1 - k * (v[0] * v[0] + v[2] * v[2]), k * v[1] * v[2] - v[0],
                k * v[0] * v[2] - v[1], k * v[1] * v[2] + v[0], 1 - k * (v[0] * v[0] + v[1] * v[1])};
    }
}
