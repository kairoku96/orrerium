import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.jogamp.opengl.GLOffscreenAutoDrawable;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** Going back to the GPU after its context was lost, as when Windows sleeps and wakes. */
class GpuRetryTest {
    static {
        System.setProperty("java.awt.headless", "true");
        if (System.getProperty("sss.shot") == null) System.setProperty("sss.shot", "none");     // no animation timer
    }

    private static long s(double t) { return -5_000_000_000L + (long) (t * 1e9); }     // nanoTime may be negative

    @Test void triesAtOnceThenWaitsLongerThenStops() {
        GpuRetry r = new GpuRetry();
        double t = 0;
        for (double wait : GpuRetry.WAIT_S) {
            assertEquals(wait, r.failed(s(t)));
            assertFalse(r.gaveUp());
            if (wait > 0) assertFalse(r.due(s(t + wait - 0.1)), "not before " + wait + " s");
            assertTrue(r.due(s(t + wait)));
            t += wait;
        }
        assertEquals(-1, r.failed(s(t)));
        assertTrue(r.gaveUp());
        assertFalse(r.due(s(t + 1e6)), "never again by itself");
        r.reset();
        assertTrue(r.due(s(t)), "but when the user asks");
        assertEquals(0, r.failed(s(t)));
    }

    @Test void aLongGoodRunStartsTheCountAgain() {
        GpuRetry r = new GpuRetry();
        r.failed(s(0));
        r.worked(s(1));
        assertEquals(2, r.failed(s(2)), "a frame or two between failures is no recovery");
        r.worked(s(2 + GpuRetry.CALM_S));
        assertEquals(0, r.failed(s(3 + GpuRetry.CALM_S)));
    }

    // ------------------------------------------------------------------ with a GPU, on Windows

    private static Object get(Object o, String field) throws Exception {
        Field f = o.getClass().getDeclaredField(field);
        f.setAccessible(true);
        return f.get(o);
    }

    /** Delete the view's GL context behind its back. */
    private static void lose(SolarSystemSimulation sim) throws Exception {
        GLOffscreenAutoDrawable d = (GLOffscreenAutoDrawable) get(get(sim, "glSpheres"), "drawable");
        assertTrue(jogamp.opengl.windows.wgl.WGL.wglDeleteContext(d.getContext().getHandle()));
    }

    private static int[] paint(SolarSystemSimulation sim) {
        BufferedImage img = new BufferedImage(sim.getWidth(), sim.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        sim.paint(g);
        g.dispose();
        return ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
    }

    /** The view once its maps have come (they load in the background if another test loaded the class first). */
    private static int[] settled(SolarSystemSimulation sim) throws Exception {
        int[] last = paint(sim);
        for (int same = 0, i = 0; same < 5 && i < 200; i++) {
            Thread.sleep(50);
            int[] now = paint(sim);
            same = Arrays.equals(now, last) ? same + 1 : 0;
            last = now;
        }
        return last;
    }

    @Test void drawsTheSameAfterItsContextIsLost() throws Exception {
        assumeTrue(System.getProperty("os.name", "").startsWith("Windows"), "loses the context the Windows way");
        SolarSystemSimulation sim = new SolarSystemSimulation();
        sim.setSize(480, 300);
        Method focus = SolarSystemSimulation.class.getDeclaredMethod("focusPlanetHeadless", int.class, int.class, int.class, double.class);
        focus.setAccessible(true);
        focus.invoke(sim, 6, 480, 300, 0.6);                   // Uranus: air, and a small map
        paint(sim);
        assumeTrue(sim.gpuInUse(), "needs a GPU");
        int[] before = settled(sim);
        Object first = get(sim, "glSpheres");

        lose(sim);
        paint(sim);
        assertNotNull(get(sim, "glSpheres"), "a new renderer in the same frame");
        assertNotSame(first, get(sim, "glSpheres"));
        assertArrayEquals(before, settled(sim));

        lose(sim);                                           // again, too soon: it waits on the CPU
        paint(sim);
        assertNull(get(sim, "glSpheres"));
        assertTrue(sim.gpuInUse());
        Thread.sleep((long) (1000 * GpuRetry.WAIT_S[1]) + 50);
        assertArrayEquals(before, settled(sim));
        assertNotNull(get(sim, "glSpheres"));

        lose(sim);                                           // and for good
        paint(sim);
        GpuRetry retry = (GpuRetry) get(sim, "gpuRetry");
        while (!retry.gaveUp()) retry.failed(System.nanoTime());
        paint(sim);
        assertNull(get(sim, "glSpheres"));
        assertFalse(sim.gpuInUse(), "the menu shows it off");
        assertTrue(sim.gpuSpheres, "but what the user chose, and is saved, stays");

        sim.setGpuRendering(true);
        assertArrayEquals(before, settled(sim), "back when the user asks");
        assertTrue(sim.gpuInUse());

        sim.setGpuRendering(false);                          // a user who turned it off is left alone
        Object off = get(sim, "glSpheres");
        lose(sim);
        paint(sim);
        assertFalse(sim.gpuSpheres);
        assertSame(off, get(sim, "glSpheres"));
    }
}
