import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/**
 * The light on a place on the Moon at an instant, from the simulation itself: where its Sun and
 * Earth stand in that place's sky, how large and how bright they are. Directions are unit vectors
 * {east, north, up}; light is relative to sunlight at 1 AU, as in {@link LinearLight}.
 *
 * @param sun        toward the Sun's centre
 * @param sunRadius  the Sun's angular radius (radians)
 * @param sunlight   its light, (1 AU / distance)², less what Earth hides in an eclipse
 * @param sunSeen    the share of its light that Earth leaves: 1 but for an eclipse
 * @param earth      toward Earth's centre
 * @param earthRadius Earth's angular radius (radians)
 * @param earthPhase the Sun–Earth–Moon angle (radians): 0 a full Earth, π a new one
 * @param earthlight Earth's light at normal incidence, linear r, g, b
 * @param bent       sunlight bent into Earth's shadow by its air ({@link UmbraLight}), red in the depth of an eclipse
 */
record MoonLight(double[] sun, double sunRadius, double sunlight, double sunSeen,
                 double[] earth, double earthRadius, double earthPhase, double[] earthlight, double[] bent) {

    private static final double AU_KM = 149_597_870.7, SUN_KM = 695_700, EARTH_KM = 6371.0084;
    /**
     * Earth's geometric albedo in linear r, g, b: that measured in the B, V and R_C bands (0.512,
     * 0.434, 0.392; Mallama et al. 2017, table 7), read off at 465, 549 and 610 nm. V's is the 3-D
     * view's own value. Whole-Earth measurements, so clouds and air are in the colour.
     */
    static final double[] EARTH_ALBEDO = {0.406, 0.434, 0.492};
    /** The Moon's, which its map is scaled to (as the 3-D view's albedoGain). */
    static final double MOON_ALBEDO = 0.12;

    /** The light at the site of {@code g} at sim time {@code t} (UTC seconds from J2000). */
    static MoonLight at(MoonTerrain g, double t) {
        double[] S = SolarSystemSimulation.ephemerisStates(t), m = MoonEphemeris.geocentricEclipticAU(t);
        double tt = Astro.ttSeconds(t);
        double[] site = MoonEphemeris.siteEcliptic(g.latDeg, g.lonDeg, g.height(0, 0) / 1000, tt), M = MoonEphemeris.bodyToEcliptic(tt);
        double[] toEarth = new double[3], toSun = new double[3], earthToSun = new double[3];
        for (int c = 0; c < 3; c++) {
            toEarth[c] = -m[c] * AU_KM - site[c];
            earthToSun[c] = -S[12 + c] * AU_KM;
            toSun[c] = toEarth[c] + earthToSun[c];
        }
        // Seen from a moving Moon the Sun stands up to 21" ahead of where it is, as the stars do.
        // (Earth moves with the Moon, so it stands within 1" of where it is.)
        double[] beta = beta(t, S), seen = new double[3];
        for (int c = 0; c < 3; c++) seen[c] = toSun[c] + beta[c] * norm(toSun);
        double ds = norm(toSun), de = norm(toEarth), cos = 0;
        for (int c = 0; c < 3; c++) cos -= toEarth[c] * earthToSun[c] / (de * norm(earthToSun));
        double phase = Math.acos(Math.max(-1, Math.min(1, cos)));
        // As SolarSystemSimulation.planetshine: a Lambert sphere of Earth's geometric albedo.
        double e = (EARTH_KM / de) * (EARTH_KM / de) * LinearLight.lambertPhase(phase) * sq(AU_KM / norm(earthToSun));
        double alpha = Math.asin(SUN_KM / ds), full = sq(AU_KM / ds), sep = MoonSky.angle(seen, toEarth), share = 1;
        double[] bent = new double[3];
        if (sep < 0.06) {
            share = throughShadow(sep, de, ds, alpha, bent);
            for (int c = 0; c < 3; c++) bent[c] *= full;
        }
        return new MoonLight(local(g, M, seen), alpha, full * share, share,
                local(g, M, toEarth), Math.asin(EARTH_KM / de), phase, new double[]{e * EARTH_ALBEDO[0], e * EARTH_ALBEDO[1], e * EARTH_ALBEDO[2]}, bent);
    }

    /**
     * Sunlight in an eclipse by Earth, 1 being all of it, at a point {@code de} km from Earth and
     * {@code ds} km from the Sun, which stand {@code sep} apart in its sky; {@code alpha} is the
     * Sun's angular radius. Earth, and its air up to where it neither bends nor dims, hide the
     * Sun: the share they leave is returned. The air below that bends some light round, into
     * {@code bent} (r, g, b). The two add up to all the light there is (see {@link UmbraLight}).
     */
    static double throughShadow(double sep, double de, double ds, double alpha, double[] bent) {
        // The point from the shadow's axis: the line from the Sun, where it is seen, through Earth.
        double off = de * ds * Math.sin(sep) / Math.sqrt(ds * ds + de * de - 2 * ds * de * Math.cos(sep));
        UmbraLight.earth(Math.sqrt(de * de - off * off), alpha).at(off / UmbraLight.R_KM, bent);
        return clear(sep / alpha, Math.asin((UmbraLight.R_KM + UmbraLight.H_TOP_KM) / de) / alpha);
    }

    /** The share of the Sun's light past a dark disc {@code r} solar radii wide, {@code d} from its centre, its limb darkened as {@link LinearLight#sunLimb}. */
    static double clear(double d, double r) {
        if (d >= 1 + r) return 1;
        if (d <= r - 1) return 0;
        int n = 256;
        double sum = 0, all = 0;
        for (int i = 0; i < n; i++) {
            double u = (i + 0.5) / n, w = u * LinearLight.sunLimb(Math.sqrt(1 - u * u));
            double c = d < 1e-9 ? (u < r ? -1 : 1) : (u * u + d * d - r * r) / (2 * u * d);      // the ring's part nearer than r to the disc's centre
            sum += w * (1 - Math.acos(Math.max(-1, Math.min(1, c))) / Math.PI);
            all += w;
        }
        return sum / all;
    }

    /** The Moon's velocity over the speed of light (ecliptic), at sim time {@code t} with states {@code S}. */
    static double[] beta(double t, double[] S) {
        double[] a = MoonEphemeris.geocentricEclipticAU(t - 60), b = MoonEphemeris.geocentricEclipticAU(t + 60), v = new double[3];
        for (int c = 0; c < 3; c++) v[c] = (S[15 + c] + (b[c] - a[c]) * 720) * AU_KM / 86_400 / 299_792.458;
        return v;
    }

    /** Sim time of a UTC instant. */
    static double time(String utc) {
        return java.time.Duration.between(java.time.Instant.parse("2000-01-01T12:00:00Z"), java.time.Instant.parse(utc)).toMillis() / 1000.0;
    }

    double sunAz() { return Math.atan2(sun[0], sun[1]); }
    double sunUp() { return Math.asin(sun[2]); }

    /** An ecliptic vector as the unit vector {east, north, up} at the site. */
    private static double[] local(MoonTerrain g, double[] M, double[] s) {
        double[] b = new double[3];
        double n = norm(s), la = Math.toRadians(g.latDeg), lo = Math.toRadians(g.lonDeg);
        for (int c = 0; c < 3; c++) b[c] = (M[c] * s[0] + M[3 + c] * s[1] + M[6 + c] * s[2]) / n;     // to the Moon's own axes
        double out = b[0] * Math.cos(lo) + b[1] * Math.sin(lo);
        return new double[]{-b[0] * Math.sin(lo) + b[1] * Math.cos(lo),
                -out * Math.sin(la) + b[2] * Math.cos(la), out * Math.cos(la) + b[2] * Math.sin(la)};
    }

    private static double norm(double[] a) { return Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]); }
    private static double sq(double x) { return x * x; }

    /**
     * The share of the Sun's light that clears a horizon standing {@code d} solar radii below the
     * Sun's centre (−1 all hidden, 1 all seen), its limb darkened as {@link LinearLight#sunLimb}.
     */
    static double sunShare(double d) {
        d = Math.max(-1, Math.min(1, d));
        return 0.5 * ((d * Math.sqrt(1 - d * d) + Math.asin(d)) / Math.PI + 0.5) + 0.5 * (0.5 + 0.75 * (d - d * d * d / 3));
    }

    // ------------------------------------------------------------------ the Moon map's colours

    /**
     * The Moon's reflectance (linear r, g, b: its full-phase brightness) around the site, on an
     * {@code n × n} grid of nodes over ±{@code half} metres, north row first: the 3-D view's own
     * map, scaled as there so that the whole Moon has its measured geometric albedo.
     */
    static float[] reflectance(MoonTerrain g, int n, double half) {
        double[] a = mean("moon_diffuse.jpg");
        double gain = MOON_ALBEDO / lum(a), la0 = Math.toRadians(g.latDeg);
        try (ImageInputStream in = ImageIO.createImageInputStream(texture("moon_diffuse.jpg"))) {
            ImageReader r = ImageIO.getImageReaders(in).next();
            r.setInput(in);
            int W = r.getWidth(0), H = r.getHeight(0);
            double reach = half * 1.5 / MoonTerrain.R, pad = reach / Math.cos(la0);
            int x0 = (int) ((g.lonDeg / 360 + 0.5 - pad / (2 * Math.PI)) * W), x1 = (int) ((g.lonDeg / 360 + 0.5 + pad / (2 * Math.PI)) * W) + 2;
            int y0 = (int) ((0.5 - (la0 + reach) / Math.PI) * H), y1 = (int) ((0.5 - (la0 - reach) / Math.PI) * H) + 2;
            ImageReadParam p = r.getDefaultReadParam();
            p.setSourceRegion(new Rectangle(x0, y0, x1 - x0, y1 - y0));
            BufferedImage im = r.read(0, p);
            r.dispose();
            float[] out = new float[n * n * 3];
            for (int j = 0; j < n; j++)
                for (int i = 0; i < n; i++) {
                    double e = (2.0 * i / (n - 1) - 1) * half, nn = (1 - 2.0 * j / (n - 1)) * half, rho = Math.hypot(e, nn), c = rho / MoonTerrain.R;
                    double s = rho > 0 ? Math.sin(c) / rho : 1 / MoonTerrain.R;
                    double lat = Math.asin(Math.cos(c) * Math.sin(la0) + nn * s * Math.cos(la0));
                    double lon = Math.toRadians(g.lonDeg) + Math.atan2(e * s, Math.cos(la0) * Math.cos(c) - nn * s * Math.sin(la0));
                    double x = (lon / (2 * Math.PI) + 0.5) * W - 0.5 - x0, y = (0.5 - lat / Math.PI) * H - 0.5 - y0;
                    int ix = (int) x, iy = (int) y;
                    double fx = x - ix, fy = y - iy;
                    for (int k = 0; k < 4; k++) {
                        int q = im.getRGB(ix + (k & 1), iy + (k >> 1));
                        double w = ((k & 1) == 0 ? 1 - fx : fx) * (k < 2 ? 1 - fy : fy) * gain;
                        for (int ch = 0; ch < 3; ch++) out[(j * n + i) * 3 + ch] += (float) (w * LinearLight.DECODE[q >> (16 - 8 * ch) & 255]);
                    }
                }
            return out;
        } catch (IOException ex) {
            throw new java.io.UncheckedIOException(ex);
        }
    }

    private static File texture(String f) { return Assets.file("textures/" + f); }
    private static double lum(double[] a) { return 0.2126 * a[0] + 0.7152 * a[1] + 0.0722 * a[2]; }

    /** A map's mean linear colour over the sphere, from every 8th pixel of every 8th row. */
    private static double[] mean(String file) {
        try (ImageInputStream in = ImageIO.createImageInputStream(texture(file))) {
            ImageReader r = ImageIO.getImageReaders(in).next();
            r.setInput(in);
            ImageReadParam p = r.getDefaultReadParam();
            p.setSourceSubsampling(8, 8, 4, 4);
            BufferedImage im = r.read(0, p);
            r.dispose();
            double[] a = new double[3];
            double sw = 0;
            for (int y = 0; y < im.getHeight(); y++) {
                double w = Math.cos(((y + 0.5) / im.getHeight() - 0.5) * Math.PI);
                for (int x = 0; x < im.getWidth(); x++) {
                    int q = im.getRGB(x, y);
                    for (int c = 0; c < 3; c++) a[c] += w * LinearLight.DECODE[q >> (16 - 8 * c) & 255];
                }
                sw += w * im.getWidth();
            }
            for (int c = 0; c < 3; c++) a[c] /= sw;
            return a;
        } catch (IOException ex) {
            throw new java.io.UncheckedIOException(ex);
        }
    }
}
