import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;

import static org.junit.jupiter.api.Assertions.*;

/** The quick ways to draw the sky and the orbits against the exact ones they stand in for. */
class SkyGpuTest {
    private static final int W = 640, H = 400;

    /** The GPU's sky is the CPU's to one display code, near the Sun and away from it, for the eye and for a camera. */
    @Test void theGpusSkyIsTheCpus() {
        GLSphereRenderer gpu = new GLSphereRenderer();
        Assumptions.assumeTrue(gpu.isAvailable(), "no GPU here");
        try {
            SkyLight sky = SkyLight.get();
            StarCatalog cat = StarCatalog.get();
            double[] rot = {0.36, 0.93, 0, -0.53, 0.2, -0.83, -0.77, 0.3, 0.56};
            double[] from = {20, -30, 12};
            int[] cpu = new int[W * H], drawn = new int[W * H], without = {12, 20_000, 20_001};
            for (boolean eye : new boolean[]{true, false})
                for (double f : new double[]{400, 4000}) {
                    double scale = SkyLight.S10 * Math.pow(2, eye ? SkyLight.EYE_EV : 24);
                    SkyLight.View v = new SkyLight.View(rot, f, W / 2.0, H / 2.0);
                    SkyGpu.Shot shot = SkyGpu.Shot.of(W, H, v, scale, eye, 1.25);
                    sky.draw(cpu, W, H, v, scale, eye, 1.25, cat, 25);
                    Assumptions.assumeTrue(gpu.sky(shot, 25, null) && gpu.takeSky(drawn), "this GPU leaves the sky to the CPU");
                    same(cpu, drawn, "eye " + eye + ", f " + f);
                    sky.draw(cpu, W, H, v, scale, eye, 1.25, cat, 25, StarSpace.get(), from, true, 3, without);
                    assertTrue(gpu.sky(shot, 25, sky.away(cat, 25, StarSpace.get(), from, true, 3, without)) && gpu.takeSky(drawn));
                    same(cpu, drawn, "away, eye " + eye + ", f " + f);
                }
        } finally { gpu.dispose(); }
    }

    private static void same(int[] a, int[] b, String what) {
        int off = 0;
        for (int i = 0; i < a.length; i++) {
            int most = 0;
            for (int k = 0; k < 24; k += 8) most = Math.max(most, Math.abs((a[i] >> k & 255) - (b[i] >> k & 255)));
            assertTrue(most <= 1, what + ": pixel " + i % W + ", " + i / W + " is " + most + " codes off");
            if (most > 0) off++;
        }
        assertTrue(off < a.length / 5, what + ": " + off + " pixels off");
    }

    /** A thin line is laid on as Java2D would, but for a trace at its edges. */
    @Test void aThinLineIsJava2Ds() {
        for (double scale : new double[]{1, 1.5}) {
            Path2D.Double ring = new Path2D.Double();
            for (int i = 0; i <= 720; i++) {
                double t = Math.toRadians(i / 2.0), x = 210 + 260 * Math.cos(t), y = 130 + 90 * Math.sin(t);
                if (i == 0) ring.moveTo(x, y); else ring.lineTo(x, y);
            }
            BufferedImage a = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB_PRE), b = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB_PRE);
            Color c = new Color(180, 90, 140, 150);
            Graphics2D g = a.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.scale(scale, scale);
            g.setColor(c);
            g.draw(ring);
            g.dispose();
            int[] pa = ((DataBufferInt) a.getRaster().getDataBuffer()).getData(), pb = ((DataBufferInt) b.getRaster().getDataBuffer()).getData();
            new ThinLine().draw(pb, W, new Rectangle(0, 0, W, H), ring.getPathIterator(null), scale, scale, scale, c.getRGB());
            long sa = 0, sb = 0;
            for (int i = 0; i < pa.length; i++) {
                int x = pa[i] >>> 24, y = pb[i] >>> 24;
                sa += x; sb += y;
                assertTrue(Math.abs(x - y) <= 24, "scale " + scale + ", pixel " + i % W + ", " + i / W + ": " + x + " and " + y);
            }
            assertEquals(1, sb / (double) sa, 0.01, "as much ink");
        }
    }
}
