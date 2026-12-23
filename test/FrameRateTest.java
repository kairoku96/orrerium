import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The rate the 3-D view is drawn at ({@link SolarSystemSimulation#frameRate}) for each display. */
class FrameRateTest {

    @Test
    void anUnknownDisplayGetsSixty() {
        assertEquals(60, SolarSystemSimulation.frameRate(0));    // REFRESH_RATE_UNKNOWN
        assertEquals(60, SolarSystemSimulation.frameRate(-1));
        assertEquals(60, SolarSystemSimulation.frameRate(1));    // Windows: "the hardware default"
    }

    @Test
    void anOrdinaryDisplayIsMatched() {
        for (int hz : new int[]{24, 30, 50, 60, 75, 90, 120, 144, 165})
            assertEquals(hz, SolarSystemSimulation.frameRate(hz));
    }

    @Test
    void aVeryFastDisplayGetsAWholeFractionOfItsRate() {
        assertEquals(120, SolarSystemSimulation.frameRate(240));
        assertEquals(120, SolarSystemSimulation.frameRate(360));
        assertEquals(165, SolarSystemSimulation.frameRate(330));
    }
}
