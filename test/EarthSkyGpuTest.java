import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.awt.*;
import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.*;

/** Sky from Earth drawn with the GPU against the CPU's. */
class EarthSkyGpuTest {
    private static final int W = 641, H = 402;
    private static final double DAY = 86_400;

    /** The same view twice, one with the GPU. */
    @Test void theGpusSkyIsTheCpus() {
        GLSphereRenderer gpu = new GLSphereRenderer();
        Assumptions.assumeTrue(gpu.isAvailable(), "no GPU here");
        try {
            double[] now = new double[1];
            SkyView a = view(now, null), b = view(now, gpu);
            // Local time runs from noon-ish (.25 of a day after J2000's noon) at 100° W.
            double[][] shots = {        // days, latitude, azimuth, altitude, field, light pollution's limit
                    {200.75, 40, 175, 30, 100, Double.NaN}, {200.75, 40, 175, 30, 30, Double.NaN}, {200.70, -35, 200, 60, 150, Double.NaN},
                    {200.25, 40, 175, 30, 100, Double.NaN}, {200.58, 40, 290, 15, 80, Double.NaN}, {200.62, 40, 290, 10, 60, Double.NaN},
                    {205.80, 10, 90, 45, 110, Double.NaN}, {200.75, 40, 175, 30, 100, 4}, {200.75, 40, 0, 88, 200, Double.NaN}, {9500.7, 60, 30, 20, 60, Double.NaN}};
            for (double[] s : shots) {
                now[0] = s[0] * DAY;
                int[][] px = new int[2][];
                for (int k = 0; k < 2; k++) {
                    SkyView v = k == 0 ? a : b;
                    v.setLocation("x", s[1], -100, java.time.ZoneOffset.UTC, false);
                    v.limitOverride = s[5];
                    v.look(s[2], s[3]);
                    v.setFov(s[4]);
                    BufferedImage im = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
                    Graphics2D g = im.createGraphics();
                    v.paint(g, W, H);
                    g.dispose();
                    px[k] = im.getRGB(0, 0, W, H, null, 0, W);
                }
                Assumptions.assumeFalse(gpu.skyLost(), "the GPU gave up");
                assertTrue(b.onGpu && !a.onGpu, "the GPU drew the second");
                int off = 0, worst = 0, where = 0;
                for (int i = 0; i < px[0].length; i++) {
                    int most = 0;
                    for (int c = 0; c < 24; c += 8) most = Math.max(most, Math.abs((px[0][i] >> c & 255) - (px[1][i] >> c & 255)));
                    if (most > worst) { worst = most; where = i; }
                    if (most > 0) off++;
                }
                if (Boolean.getBoolean("say")) System.out.println(java.util.Arrays.toString(s) + " worst " + worst + " at " + where % W + "," + where / W + ", off " + 100 * off / px[0].length + "%");
                else assertTrue(worst <= 1 && off < px[0].length / 5, java.util.Arrays.toString(s) + ": " + worst + " codes off at " + where % W + ", " + where / W + ", " + off + " pixels off");
            }
        } finally { gpu.dispose(); }
    }

    private static SkyView view(double[] now, GLSphereRenderer gpu) {
        SkyView v = new SkyView(new SkyView.Host() {
            public GLSphereRenderer gpu() { return gpu; }
            public double simTimeSec() { return now[0]; }
            public void repaint() { }
            public Component component() { return null; }
            public void goToNow() { }
        });
        v.lessonMode = true;                              // (no panels over it)
        return v;
    }
}
