import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Working the Sun's glare out at every 4th pixel far from it gives the picture that working out every pixel does. */
class GlareFieldTest {
    private static final int W = 401, H = 263;

    /** A halo that falls off with the square of the distance, added to an area. */
    private static void halo(GlareField.Area a, double cx, double cy) {
        for (int j = 0; j < a.h(); j++) for (int i = 0; i < a.w(); i++) {
            double r2 = Math.pow(a.x(i) - cx, 2) + Math.pow(a.y(j) - cy, 2), l = 90 / (20 + r2);
            int o = (j * a.w() + i) * 3;
            a.buf()[o] += (float) l; a.buf()[o + 1] += (float) (0.8 * l); a.buf()[o + 2] += (float) (0.5 * l);
        }
    }

    private static int[] picture(double cx, double cy, double r) {
        GlareField f = new GlareField();
        f.start(W, H, cx, cy, r);
        for (GlareField.Area a : f.areas()) halo(a, cx, cy);
        int[] out = new int[W * H];
        for (int y = 0; y < H; y++) { f.row(y, 0, 150, out, y * W); f.row(y, 150, W, out, y * W + 150); }      // (in pieces, as the frame is laid)
        return out;
    }

    @Test
    void theGridMatchesEveryPixelWhereverTheSunIs() {
        for (double[] sun : new double[][]{{200, 130}, {3, 5}, {398, 260}, {-30, 100}, {200, -45}, {470, 330}}) {
            int[] every = picture(sun[0], sun[1], 1e4), grid = picture(sun[0], sun[1], 50);
            int far = 0;
            for (int i = 0; i < every.length; i++) {
                int d = 0;
                for (int s = 0; s < 32; s += 8) d = Math.max(d, Math.abs((every[i] >>> s & 255) - (grid[i] >>> s & 255)));
                assertTrue(d <= 1, "off by " + d + " at " + i % W + ", " + i / W + " with the Sun at " + sun[0] + ", " + sun[1]);
                if (d > 0) far++;
            }
            assertTrue(far < 0.03 * every.length, far + " pixels differ");
        }
    }

    @Test
    void withoutLightTheFrameIsLeftAlone() {
        GlareField f = new GlareField();
        f.start(W, H, 100, 100, 30);
        int[] out = new int[W];
        java.util.Arrays.fill(out, -1);
        f.row(200, 0, W, out, 0);
        for (int v : out) assertEquals(0, v);
    }
}
