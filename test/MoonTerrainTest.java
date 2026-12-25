import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The Apollo 17 ground against NASA's own height maps, read without any of the app's code. */
class MoonTerrainTest {
    private static MoonTerrain g;

    @BeforeAll
    static void load() { g = MoonSite.GROUND; }

    @Test
    void siteHeightIsTheNacMaps() {
        assertEquals(-2626.9, g.height(0, 0), 0.5);
    }

    /**
     * The skyline 1.7 m above the site, {azimuth, height (deg)}: worked out from the raw NAC and
     * SLDEM2015 rasters with 3-D vectors on the sphere, no projection or spline.
     */
    @Test
    void skylineIsTheRawMaps() {
        double[][] raw = {{0, 14.1746}, {40, 7.8170}, {80, 6.4946}, {100, 3.9623}, {120, 1.0633}, {140, 6.0646},
                {180, 2.4129}, {220, 10.036}, {240, 11.3131}, {280, 4.2800}, {300, 2.3886}, {340, 11.414}};
        for (double[] r : raw)
            assertEquals(r[1], Math.toDegrees(g.skyline(0, 0, 1.7, Math.toRadians(r[0]), null)), 0.04, "azimuth " + r[0]);
    }

    /** No step where one grid hands over to the next: neighbouring metres stay within a cliff's slope. */
    @Test
    void gridsJoinWithoutSteps() {
        for (double az = 0; az < 2 * Math.PI; az += 0.05)
            for (double d : new double[]{4250, 5000, 15300, 18000})
                for (double k = -20; k < 20; k++) {
                    double a = g.height((d + k) * Math.sin(az), (d + k) * Math.cos(az)), b = g.height((d + k + 1) * Math.sin(az), (d + k + 1) * Math.cos(az));
                    assertTrue(Math.abs(a - b) < 2, "a step of " + (b - a) + " m at " + d);
                }
    }

    /** The spline passes through the heights it is made from. */
    @Test
    void splineGoesThroughItsNodes() {
        int n = 41;
        float[] h = new float[n * n], c;
        java.util.Random r = new java.util.Random(1);
        for (int i = 0; i < h.length; i++) h[i] = r.nextFloat() * 100;
        c = h.clone();
        MoonTerrain.splineCoefficients(c, n);
        double[] w = {1 / 6.0, 4 / 6.0, 1 / 6.0};
        for (int y = 1; y < n - 1; y++)
            for (int x = 1; x < n - 1; x++) {
                double s = 0;
                for (int j = 0; j < 3; j++) for (int i = 0; i < 3; i++) s += w[i] * w[j] * c[(y + j - 1) * n + x + i - 1];
                assertEquals(h[y * n + x], s, 1e-3);
            }
    }
}
