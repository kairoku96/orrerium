import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Scrolling the ordinary view out past the planets, among the stars, and back. */
class ZoomToStarsTest {
    private static Object call(SolarSystemSimulation s, String name, Class<?>[] types, Object... args) throws Exception {
        Method m = SolarSystemSimulation.class.getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(s, args);
    }

    /** A notch of the wheel, with time to glide; the camera's distance after it (m). */
    private static double notch(SolarSystemSimulation s, double factor) throws Exception {
        s.dollyBy(factor);
        for (int i = 0; i < 60; i++) call(s, "easeCamera", new Class<?>[]{double.class}, 1 / 60.0);
        call(s, "seeAfar", new Class<?>[0]);
        return (Double) call(s, "computeCameraDistance", new Class<?>[0]);
    }

    @Test void theWheelGoesOnToTheStarsAndBack() throws Exception {
        SolarSystemSimulation s = new SolarSystemSimulation();
        s.setSize(1600, 1000);
        call(s, "setViewPitch", new Class<?>[]{double.class}, 1.0);
        double d = 0, last = 0;
        int n = 0;
        do {
            last = d;
            d = notch(s, 1 / SolarSystemSimulation.WHEEL_STEP);
            assertTrue(d > last || d > 0.999 * StarFlight.FAR, "it stopped at " + StarFlight.distance(d));
            assertEquals(d > SolarSystemSimulation.AFAR, s.afar);
            assertEquals(s.afar, s.flying);
            if (s.afar) assertEquals(d, StarFlight.length(s.flight.eye), 0.05 * d);      // about the Sun
        } while (d < 0.999 * StarFlight.FAR && ++n < 100);
        assertTrue(n < 60, n + " notches");
        assertEquals(StarFlight.FAR, notch(s, 1 / SolarSystemSimulation.WHEEL_STEP), 1e-6 * StarFlight.FAR);
        for (n = 0; s.afar && n < 100; n++) notch(s, SolarSystemSimulation.WHEEL_STEP);
        assertFalse(s.flying, "the ordinary view again");
    }

    @Test void flyingByHandComesBackToWhereItWasLeft() throws Exception {
        SolarSystemSimulation s = new SolarSystemSimulation();
        s.setSize(1600, 1000);
        s.currentZoom = s.zoomForEyeDistance(5 * StarFlight.LY);
        call(s, "seeAfar", new Class<?>[0]);
        assertTrue(s.afar);
        s.enterFlight();
        assertTrue(s.flying && !s.afar);
        s.flight.eye[0] += StarFlight.LY;
        s.exitFlight();
        assertFalse(s.flying);
        call(s, "seeAfar", new Class<?>[0]);
        assertTrue(s.afar);
        assertEquals(5 * StarFlight.LY, (Double) call(s, "computeCameraDistance", new Class<?>[0]), 1e-6 * StarFlight.LY);
    }
}
