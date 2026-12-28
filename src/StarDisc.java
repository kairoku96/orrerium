import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * A star drawn as the Sun is ({@link SolarDisc}), at its own temperature: a sphere in true perspective whose
 * light dims and reddens toward the edge (the same grey atmosphere, seen through the same eye), with its glow
 * round it. Each star is exposed so that its own surface shows, as the view is when it looks at the Sun.
 *
 * <p>The glow has the shape of the view's glare at a bright limb ({@link SkyLight#discHalo}), but it is
 * exposed longer than the surface, as in photographs that join two exposures: in the exposure that shows the
 * surface, the true glare is too faint to see.
 */
final class StarDisc {
    /** The disc's mean brightness (the Sun's own, see SolarSystemSimulation) and the brightest any channel may get. */
    static final double MEAN = SolarSystemSimulation.SUN_METER_TARGET, MOST = 0.95;
    /** The glow at the limb over the disc's mean brightness; how fast it falls outside and over the disc, and where it ends (star radii from the limb). */
    static final double GLOW = 0.34, SOFT = 0.19, OVER = 0.03, REACH = 1.7;

    /** Linear RGB leaving the surface of a star of {@code t} kelvin at N + 1 values of μ from 0 to 1, and last its mean colour, as exposed. */
    static double[] light(double t) {
        int n = SolarDisc.N;
        double[] out = new double[3 * (n + 2)], c = new double[3];
        for (int i = 0; i <= n; i++) {
            double y = SkyLight.blackbody(t * Math.pow(0.75 * (i / (double) n + 2.0 / 3), 0.25), c);
            for (int k = 0; k < 3; k++) out[3 * i + k] = c[k] * y;
        }
        for (int k = 0; k < 3; k++) {
            double m = 0;                                                    // 2 ∫ I(μ) μ dμ
            for (int i = 0; i < n; i++) m += (out[3 * i + k] * i + out[3 * i + 3 + k] * (i + 1)) / n / n;
            out[3 * n + 3 + k] = m;
        }
        double mean = 0.2126 * out[3 * n + 3] + 0.7152 * out[3 * n + 4] + 0.0722 * out[3 * n + 5];
        double top = Math.max(out[3 * n], Math.max(out[3 * n + 1], out[3 * n + 2])), e = Math.min(MEAN / mean, MOST / top);
        for (int k = 0; k < out.length; k++) out[k] *= e;
        return out;
    }

    /**
     * The colour codes (0–255) of the disc of a star of {@code t} kelvin at 256 values of μ from 0 to 1, for a star cut open:
     * exposed brighter than {@link #light}, with half its darkening toward the edge, so that it glows beside its bright inside.
     */
    static double[][] codes(double t) {
        double[] lt = light(t);
        double[][] out = new double[256][3];
        double top = Math.max(lt[3 * SolarDisc.N], Math.max(lt[3 * SolarDisc.N + 1], lt[3 * SolarDisc.N + 2])), more = 0.99 / top;
        for (int i = 0; i < 256; i++) {
            double mu = i / 255.0 * SolarDisc.N;
            int k = Math.min(SolarDisc.N - 1, (int) mu);
            for (int ch = 0; ch < 3; ch++) out[i][ch] = SkyLight.code((float) (more / 2 * (lt[3 * SolarDisc.N + ch] + lt[3 * k + ch] + (lt[3 * k + 3 + ch] - lt[3 * k + ch]) * (mu - k))), 512);
        }
        return out;
    }

    /** The glow's strength {@code x} star radii outside the limb (negative: inside), 1 at the limb. */
    static double glow(double x) {
        if (x >= REACH) return 0;
        double end = 1 - Math.max(0, x) / REACH;
        return (1 - 2 * Math.atan(x < 0 ? -x / OVER : x / SOFT) / Math.PI) * end * end;
    }

    private static final Map<String, Object[]> CACHE = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Object[]> e) { return size() > 8; }
    };

    /**
     * Draw a star of {@code t} kelvin. {@code m} (row by row) takes (a, b, 1), a point of the plane of the
     * sphere's outline with the outline as the unit circle, to (x z, y z, z) for the view point (x, y);
     * {@code sin} is the sine of the outline's angular radius. {@code body} false: the glow alone.
     */
    static void paint(Graphics2D g, double t, double[] m, double sin, boolean body) {
        AffineTransform at = g.getTransform();
        double s = Math.max(1, Math.max(Math.abs(at.getScaleX()), Math.abs(at.getScaleY())));
        // The box on screen that holds the glow.
        double x0 = 1e9, y0 = 1e9, x1 = -1e9, y1 = -1e9;
        for (int i = 0; i < 48; i++) {
            double a = (1 + REACH) * Math.cos(2 * Math.PI * i / 48) * 1.003, b = (1 + REACH) * Math.sin(2 * Math.PI * i / 48) * 1.003, z = m[6] * a + m[7] * b + m[8];
            if (z <= 0.1 * m[8]) { x0 = y0 = -1e9; x1 = y1 = 1e9; break; }
            double x = (m[0] * a + m[1] * b + m[2]) / z, y = (m[3] * a + m[4] * b + m[5]) / z;
            x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y);
        }
        Rectangle clip = g.getClipBounds();
        if (clip == null) clip = new Rectangle(0, 0, 4000, 3000);
        int px0 = (int) Math.floor(Math.max(x0, clip.x - 1)), py0 = (int) Math.floor(Math.max(y0, clip.y - 1));
        int w = (int) Math.ceil((Math.min(x1, clip.getMaxX() + 1) - px0) * s) + 1, h = (int) Math.ceil((Math.min(y1, clip.getMaxY() + 1) - py0) * s) + 1;
        if (w <= 1 || h <= 1) return;
        String key = Math.round(t / 5) + " " + (float) s + " " + px0 + " " + py0 + " " + w + " " + h + " " + body;
        for (int i = 0; i < 9; i++) key += " " + Math.round(m[i] / m[8] * (i < 6 ? 512 : 1 << 20));       // (a turn about the star changes only the last digits)
        Object[] hit;
        synchronized (CACHE) { hit = CACHE.get(key); }
        BufferedImage im = hit != null ? (BufferedImage) hit[0] : render(t, m, sin, body, px0, py0, w, h, s);
        if (hit == null) synchronized (CACHE) { CACHE.put(key, new Object[]{im}); }
        AffineTransform to = AffineTransform.getTranslateInstance(px0, py0);
        to.scale(1 / s, 1 / s);
        g.drawImage(im, to, null);
    }

    private static BufferedImage render(double t, double[] m, double sin, boolean body, int px0, int py0, int w, int h, double s) {
        BufferedImage im = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE);
        int[] out = ((DataBufferInt) im.getRaster().getDataBuffer()).getData();
        double[] lt = light(t);
        int n = SolarDisc.N;
        // Screen to the outline's plane: the inverse of m, up to a factor.
        double[] q = {m[4] * m[8] - m[5] * m[7], m[2] * m[7] - m[1] * m[8], m[1] * m[5] - m[2] * m[4],
                      m[5] * m[6] - m[3] * m[8], m[0] * m[8] - m[2] * m[6], m[2] * m[3] - m[0] * m[5],
                      m[3] * m[7] - m[4] * m[6], m[1] * m[6] - m[0] * m[7], m[0] * m[4] - m[1] * m[3]};
        double tan = sin / Math.sqrt(1 - sin * sin);
        double rad = s * Math.sqrt(Math.abs(m[0] * m[4] - m[1] * m[3])) / m[8];   // about its radius in pixels
        IntStream.range(0, h).parallel().forEach(j -> {
            double y = py0 + (j + 0.5) / s;
            for (int i = 0; i < w; i++) {
                double x = px0 + (i + 0.5) / s, c = q[6] * x + q[7] * y + q[8];
                double d = Math.hypot((q[0] * x + q[1] * y + q[2]) / c, (q[3] * x + q[4] * y + q[5]) / c);
                double cov = body ? Math.max(0, Math.min(1, (1 - d) * rad + 0.5)) : 0, v = GLOW * glow(d - 1);
                if (cov <= 0 && v <= 0) continue;
                // The ray's impact parameter over the star's radius, from its angle off the centre.
                double b = Math.min(1, d * tan / Math.sqrt(1 + d * d * tan * tan) / sin), mu = Math.sqrt(1 - b * b) * n;
                int k = Math.min(n - 1, (int) mu), bits = SkyLight.noise(i, j), px = 0, most = 0;
                for (int ch = 0; ch < 3; ch++) {
                    double halo = v * lt[3 * n + 3 + ch], disc = lt[3 * k + ch] + (lt[3 * k + 3 + ch] - lt[3 * k + ch]) * (mu - k);
                    int sh = bits >>> 10 * ch;
                    double code = cov * SkyLight.code((float) (disc + halo), sh) + (1 - cov) * SkyLight.code((float) halo, sh);
                    int cd = (int) Math.round(code);
                    px = px << 8 | cd;
                    most = Math.max(most, cd);
                }
                int a = Math.max(most, (int) Math.round(255 * cov + (1 - cov) * most));
                out[j * w + i] = a << 24 | px;
            }
        });
        return im;
    }

    private StarDisc() {}
}
