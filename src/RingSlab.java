/**
 * Saturn's rings averaged over a pixel, for the CPU's ring drawing (SolarSystemSimulation.drawSaturn;
 * the sphere shader does the same). A pixel of a small or tilted Saturn covers many of the profile's
 * samples: taking only the one at its middle breaks a thin gap up into dots. Light and opacity are
 * what add up over a pixel, so those are averaged, not the profile.
 *
 * <p>Both depend on the sine of the angle the rings are seen at, which changes little across them:
 * they are added up along the profile for a few such angles, so that any width takes two look-ups.</p>
 */
final class RingSlab {
    /** The most samples the shader takes over a pixel. */
    static final int TAPS = 24;
    private static final int LEVELS = 12;

    private final int n;
    private final double lo, step;
    /** For each angle, running sums over the profile of opacity and of light (linear RGB): 4 a sample. */
    private final double[][] sums = new double[LEVELS + 1][];

    /** What {@link #mean} found: opacity (0–1) and light (linear RGB, already times it). */
    static final class Mean { double alpha, r, g, b; }

    /** The rings lit at sine {@code mu0} and seen at sines {@code muLo} to {@code muHi}. */
    RingSlab(int[] lut, double mu0, double muLo, double muHi, boolean lit, double refShade) {
        n = lut.length;
        lo = Math.max(1e-3, muLo);
        step = Math.max(1e-9, (Math.min(1, muHi) - lo) / LEVELS);
        boolean one = muHi - muLo < 1e-9;                    // one angle for them all
        java.util.stream.IntStream.rangeClosed(0, one ? 0 : LEVELS).parallel().forEach(l -> {
            double mu = lo + l * step;
            double[] o = new double[256], e = new double[256], s = new double[4 * (n + 1)];
            for (int a = 0; a < 256; a++) {
                double tau = SolarSystemSimulation.ringTau(a);
                o[a] = 1 - Math.exp(-tau / mu);
                e[a] = o[a] * refShade * SolarSystemSimulation.ringReflect(tau, mu0, mu, lit);
            }
            final float[] DEC = LinearLight.DECODE;
            for (int i = 0; i < n; i++) {
                int c = lut[i], k = 4 * i;
                double q = e[c >>> 24];
                s[k + 4] = s[k] + o[c >>> 24];
                s[k + 5] = s[k + 1] + q * DEC[c >> 16 & 255];
                s[k + 6] = s[k + 2] + q * DEC[c >> 8 & 255];
                s[k + 7] = s[k + 3] + q * DEC[c & 255];
            }
            sums[l] = s;
        });
        if (one) java.util.Arrays.fill(sums, sums[0]);
    }

    /** The rings over {@code width} (at least 1) of the profile's samples about position {@code at}, seen at sine {@code mu}; there is none past its ends. */
    void mean(double at, double width, double mu, Mean out) {
        width = Math.max(1, width);
        double x0 = Math.max(0, Math.min(n, at + 0.5 - width / 2)), x1 = Math.max(0, Math.min(n, at + 0.5 + width / 2));
        out.alpha = out.r = out.g = out.b = 0;
        if (x1 <= x0) return;
        double f = Math.max(0, Math.min(LEVELS - 1e-6, (mu - lo) / step));
        int l = (int) f, i0 = Math.min((int) x0, n - 1), i1 = Math.min((int) x1, n - 1);
        double g = f - l, f0 = x0 - i0, f1 = x1 - i1;
        for (int k = 0; k < 2; k++) {
            double[] s = sums[l + k];
            double w = (k == 0 ? 1 - g : g) / width;
            int a = 4 * i0, b = 4 * i1;
            out.alpha += w * (s[b] + (s[b + 4] - s[b]) * f1 - s[a] - (s[a + 4] - s[a]) * f0);
            out.r += w * (s[b + 1] + (s[b + 5] - s[b + 1]) * f1 - s[a + 1] - (s[a + 5] - s[a + 1]) * f0);
            out.g += w * (s[b + 2] + (s[b + 6] - s[b + 2]) * f1 - s[a + 2] - (s[a + 6] - s[a + 2]) * f0);
            out.b += w * (s[b + 3] + (s[b + 7] - s[b + 3]) * f1 - s[a + 3] - (s[a + 7] - s[a + 3]) * f0);
        }
    }

    /**
     * How far (planet radii) the place where a ray meets the ring plane moves across the rings for a
     * step of 1 across the ray: at {@code q}, with ray direction {@code d} (unit) and the plane's normal
     * {@code p}.
     */
    static double stretch(double qx, double qy, double qz, double dx, double dy, double dz, double px, double py, double pz) {
        double r = Math.sqrt(qx * qx + qy * qy + qz * qz), dn = dx * px + dy * py + dz * pz;
        if (r < 1e-9 || Math.abs(dn) < 1e-9) return 1e9;
        double k = (qx * dx + qy * dy + qz * dz) / (r * dn);
        double x = qx / r - px * k, y = qy / r - py * k, z = qz / r - pz * k;
        return Math.sqrt(x * x + y * y + z * z);
    }

    /**
     * The same for the rings' shadow: how far across the rings the place that shades surface point
     * {@code n} (unit) moves, for a step of 1 across the line of sight {@code v}. {@code h} is that
     * place, where the ray toward the Sun {@code l} meets the ring plane. A pixel at the limb of a disc
     * {@code rad} px in radius sees the surface at no less than about √(1/2 rad), not edge-on.
     */
    static double shadowStretch(double hx, double hy, double hz, double nx, double ny, double nz, double vx, double vy, double vz,
                                double lx, double ly, double lz, double px, double py, double pz, double rad) {
        double r = Math.sqrt(hx * hx + hy * hy + hz * hz), ln = lx * px + ly * py + lz * pz, vn = vx * nx + vy * ny + vz * nz;
        if (r < 1e-9 || Math.abs(ln) < 1e-9) return 1e9;
        vn = Math.copySign(Math.max(Math.abs(vn), Math.sqrt(0.5 / rad)), vn);
        double k = (hx * lx + hy * ly + hz * lz) / (r * ln);
        double x = hx / r - px * k, y = hy / r - py * k, z = hz / r - pz * k;
        k = (x * vx + y * vy + z * vz) / vn;
        x -= nx * k; y -= ny * k; z -= nz * k;
        return Math.sqrt(x * x + y * y + z * z);
    }

    /** Running sums over the profile of the sunlight each sample lets through ({@code through}, by opacity): see {@link #light}. */
    static double[] lightSums(int[] lut, double[] through) {
        double[] s = new double[lut.length + 1];
        for (int i = 0; i < lut.length; i++) s[i + 1] = s[i] + through[lut[i] >>> 24];
        return s;
    }

    /** The sunlight let through on average over {@code width} samples about position {@code at}: all of it past the rings' ends. */
    static double light(double[] sums, double at, double width) {
        int n = sums.length - 1;
        width = Math.max(1, Math.min(width, 4 * n));
        double x0 = at + 0.5 - width / 2, x1 = x0 + width, a = Math.max(0, Math.min(n, x0)), b = Math.max(0, Math.min(n, x1));
        return (sum(sums, b) - sum(sums, a) + width - (b - a)) / width;
    }

    private static double sum(double[] s, double x) {
        int i = Math.min((int) x, s.length - 2);
        return s[i] + (s[i + 1] - s[i]) * (x - i);
    }
}
