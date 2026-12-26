import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The light of the sky seen from the ground. */
class GroundSkyTest {
    /** The tables, which share each row's way through the air, against the rays traced one by one. */
    @Test void theTablesAreTheRays() {
        GroundSky g = GroundSky.earth(1);
        double[] out = new double[3];
        int wide = GroundSky.AZ_N / 2 + 1;
        for (int k : new int[]{0, 40, 79, 80, 81, 120, 300, 440}) {          // the source at -20° + k/4
            double alt = Math.toRadians(-20 + k * 0.25);
            double[] src = {0, Math.cos(alt), Math.sin(alt)};
            float[] t = g.node(k);
            for (int j = 0; j < GroundSky.ALT_N; j += 3)
                for (int i = 0; i < wide; i += 4) {
                    double va = GroundSky.altAt(j), az = Math.PI * i / (wide - 1);
                    g.ray(new double[]{Math.sin(az) * Math.cos(va), Math.cos(az) * Math.cos(va), Math.sin(va)}, src, null, out, null);
                    for (int c = 0; c < 3; c++)
                        assertEquals(out[c], t[(j * wide + i) * 3 + c], 1e-6 * out[c] + 1e-30, "source " + k + ", row " + j + ", column " + i);
                }
        }
    }
}
