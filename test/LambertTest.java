import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Lambert's problem. */
class LambertTest {

    @Test
    void curtisExample5_2() {
        // Curtis, Orbital Mechanics for Engineering Students, Example 5.2 (geocentric, km, s).
        double[] r1 = {5000, 10000, 2100}, r2 = {-14600, 2500, 7000};
        double[] v = Lambert.solve(r1, r2, 3600, 398600, new double[]{0, 0, 1});
        assertNotNull(v);
        double[] v1 = {-5.9925, 1.9254, 3.2456}, v2 = {-3.3125, -4.1966, -0.38529};
        for (int i = 0; i < 3; i++) {
            assertEquals(v1[i], v[i], 2e-3, "v1[" + i + "]");
            assertEquals(v2[i], v[3 + i], 2e-3, "v2[" + i + "]");
        }
    }

    @Test
    void reproducesAHohmannTransfer() {
        // Circular coplanar orbits at 1 and 1.524 AU; a 179.9° transfer in the Hohmann time must
        // leave at the Hohmann perihelion speed.
        double mu = NBodyEphemeris.GM_SUN, r1 = 1.0, r2 = 1.524;
        double a = 0.5 * (r1 + r2), tof = Math.PI * Math.sqrt(a * a * a / mu);
        double th = Math.toRadians(179.9);
        double[] v = Lambert.solve(new double[]{r1, 0, 0}, new double[]{r2 * Math.cos(th), r2 * Math.sin(th), 0},
                tof, mu, new double[]{0, 0, 1});
        assertNotNull(v);
        double vHoh = Math.sqrt(mu * (2 / r1 - 1 / a));
        assertEquals(vHoh, Math.hypot(v[0], v[1]), 2e-3 * vHoh);
    }

    @Test
    void solutionPropagatesToTheTarget() {
        // The solved conic, propagated exactly for the time of flight, must arrive at r2.
        double mu = NBodyEphemeris.GM_SUN;
        double[] r1 = {0.9, -0.4, 0.02}, r2 = {-1.1, 1.2, -0.05};
        for (double tof : new double[]{120, 250, 400}) {
            double[] v = Lambert.solve(r1, r2, tof, mu, new double[]{0, 0, 1});
            double[] s = {r1[0], r1[1], r1[2], v[0], v[1], v[2]};
            NBodyEphemeris.drift(mu, s, 0, tof);
            double miss = Math.sqrt(Math.pow(s[0] - r2[0], 2) + Math.pow(s[1] - r2[1], 2) + Math.pow(s[2] - r2[2], 2));
            assertTrue(miss < 1e-9, "missed by " + miss + " AU for tof " + tof);
        }
    }
}
