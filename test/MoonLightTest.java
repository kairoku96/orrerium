import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The Sun, Earth and shadows over the Apollo 17 site. */
class MoonLightTest {
    private static MoonTerrain g;

    @BeforeAll
    static void load() { g = MoonSite.GROUND; }

    private static MoonLight at(String utc) { return MoonLight.at(g, MoonLight.time(utc)); }

    /** The Sun stood about 13 degrees up in the east at the landing, and Earth 45 degrees up in the south-west. */
    @Test
    void landingDaySky() {
        MoonLight l = at("1972-12-11T19:55:00Z");
        assertEquals(13.3, Math.toDegrees(l.sunUp()), 0.3);
        assertEquals(95.8, Math.toDegrees(l.sunAz()), 0.5);
        assertEquals(45.3, Math.toDegrees(Math.asin(l.earth()[2])), 0.3);
        assertTrue(l.earth()[0] < 0 && l.earth()[1] < 0, "Earth is in the south-west");
    }

    /** At the total lunar eclipse of 26 June 2029 Earth covers the Sun, seen from here, and is new. */
    @Test
    void eclipseOf2029() {
        MoonLight l = at("2029-06-26T03:22:00Z");
        double cos = 0;
        for (int c = 0; c < 3; c++) cos += l.sun()[c] * l.earth()[c];
        assertTrue(Math.acos(Math.min(1, cos)) + l.sunRadius() < l.earthRadius(), "Earth hides the whole Sun");
        assertTrue(l.earthlight()[1] < 1e-7);
    }

    /** A full Earth gives about a ten-thousandth of the Sun's light. */
    @Test
    void earthlight() {
        double[] e = at("1972-12-05T00:00:00Z").earthlight();
        double y = 0.2126 * e[0] + 0.7152 * e[1] + 0.0722 * e[2];
        assertTrue(y > 0.9e-4 && y < 1.4e-4, "earthlight " + y);
        assertTrue(e[2] > e[1] && e[1] > e[0], "it is bluish");
    }

    @Test
    void sunShareOfAHalfHiddenSun() {
        assertEquals(0, MoonLight.sunShare(-1), 1e-12);
        assertEquals(0.5, MoonLight.sunShare(0), 1e-12);
        assertEquals(1, MoonLight.sunShare(1), 1e-12);
    }

    /** The horizon maps against looking along the ground in small steps, at places on every grid. */
    @Test
    void horizonMapsAreTheGroundsOwn() {
        double az = Math.toRadians(95.8), se = Math.sin(az), cn = Math.cos(az);
        MoonHorizon z = new MoonHorizon(g, az);
        java.util.Random r = new java.util.Random(3);
        for (MoonHorizon.Map m : z.maps)
            for (int q = 0; q < 60; q++) {
                int k = (m.n() - 1) / 2, reach = (int) (k * 0.6), i = k + r.nextInt(2 * reach) - reach, j = k + r.nextInt(2 * reach) - reach;
                double u = (i - k) * m.step(), v = (j - k) * m.step(), e = u * se + v * cn, n = u * cn - v * se, h0 = g.height(e, n), best = -1;
                for (double d = m.skip(); Math.hypot(u + d, v) < MoonTerrain.REACH; d += Math.max(1, d * 1e-3)) {
                    double h = g.height(e + d * se, n + d * cn), th = d / MoonTerrain.R;
                    best = Math.max(best, Math.atan2(MoonTerrain.rise(h, h0, th), (MoonTerrain.R + h) * Math.sin(th)));
                }
                // The maps' own nodes are a little apart: a tenth of the Sun's width, near enough.
                assertEquals(Math.toDegrees(best), Math.toDegrees(m.a()[j * m.n() + i]), 0.06, "at " + e + ", " + n);
            }
    }
}
