import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Saturn's rings averaged over a pixel. */
class RingSlabTest {
    /** Opaque rings with a clear gap 6 samples wide. */
    private static int[] rings() {
        int[] lut = new int[2048];
        java.util.Arrays.fill(lut, 0xFFC0A080);
        for (int i = 1000; i < 1006; i++) lut[i] = 0;
        return lut;
    }

    @Test void aThinGapDimsEveryPixelItCrossesAlike() {
        RingSlab slab = new RingSlab(rings(), 0.4, 0.3, 0.3, true, 1);
        RingSlab.Mean m = new RingSlab.Mean();
        double least = 1, most = 0;
        for (double at = 994; at <= 1011; at += 0.5) {         // pixels 24 samples wide, wherever they lie over it
            slab.mean(at, 24, 0.3, m);
            least = Math.min(least, m.alpha); most = Math.max(most, m.alpha);
        }
        assertEquals(18 / 24.0, least, 0.005);
        assertEquals(18 / 24.0, most, 0.005);
    }

    @Test void theShadowIsTheMeanLightLetThrough() {
        double[] through = new double[256];
        for (int a = 0; a < 256; a++) through[a] = 1 - a / 255.0;
        double[] sums = RingSlab.lightSums(rings(), through);
        assertEquals(0, RingSlab.light(sums, 500, 24), 1e-9);
        assertEquals(6 / 24.0, RingSlab.light(sums, 1002.5, 24), 1e-9);
        assertEquals(1, RingSlab.light(sums, -50, 24), 1e-9, "past the rings");
        assertEquals(0.5, RingSlab.light(sums, -0.5, 24), 1e-9, "half across their edge");
        assertEquals(1, RingSlab.light(sums, 1002, 1), 1e-9, "inside the gap");
    }

    /** The width across the rings against a small step sideways. */
    @Test void stretchIsTheSlopeOfTheRadius() {
        double[] p = {0.2, 0.9, 0.387}, q = {1.5, 0.3, 0};
        q[2] = -(q[0] * p[0] + q[1] * p[1]) / p[2];
        double h = 1e-6, gx = (radius(q[0] + h, q[1], p) - radius(q[0] - h, q[1], p)) / (2 * h), gy = (radius(q[0], q[1] + h, p) - radius(q[0], q[1] - h, p)) / (2 * h);
        double n = Math.sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2]);
        assertEquals(Math.hypot(gx, gy), RingSlab.stretch(q[0], q[1], q[2], 0, 0, 1, p[0] / n, p[1] / n, p[2] / n), 1e-5);
    }

    private static double radius(double x, double y, double[] p) {
        double z = -(x * p[0] + y * p[1]) / p[2];
        return Math.sqrt(x * x + y * y + z * z);
    }
}
