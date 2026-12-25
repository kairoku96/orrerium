import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Lesson stars are drawn as the Sun is. */
class StarDiscTest {
    @Test
    void aStarAsHotAsTheSunLooksLikeTheSun() {
        double[] l = StarDisc.light(SolarDisc.T_EFF);
        for (int i = 0; i < SolarDisc.LIMB.length; i++) assertEquals(SolarDisc.LIMB[i] * StarDisc.MEAN, l[i], 0.004, "sample " + i);
    }

    @Test
    void coolStarsAreRedderAndNoStarIsWashedOut() {
        double before = Double.MAX_VALUE;
        for (double t : new double[]{2800, 4000, 5772, 10000, 40000}) {
            double[] l = StarDisc.light(t);
            int n = SolarDisc.N;
            double redness = l[3 * n + 3] / l[3 * n + 5];
            assertTrue(redness < before, t + " K");
            before = redness;
            for (double x : l) assertTrue(x >= 0 && x <= 1, t + " K: " + x);
            assertTrue(l[0] < l[3 * n], "the edge is dimmer than the middle");
        }
    }

    @Test
    void theGlowFadesToNothing() {
        assertEquals(1, StarDisc.glow(0), 1e-12);
        for (double x = 0; x < StarDisc.REACH; x += 0.05) assertTrue(StarDisc.glow(x + 0.05) < StarDisc.glow(x));
        assertEquals(0, StarDisc.glow(StarDisc.REACH));
    }
}
