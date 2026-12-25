import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The sky over the Apollo 17 site. */
class MoonSkyTest {
    private static MoonTerrain g;

    @BeforeAll
    static void load() { g = MoonSite.GROUND; }

    /**
     * Where JPL Horizons (DE441, the Moon's mean-Earth axes) has them from 30.77168 E, 20.1908 N,
     * −2.63 km: name, azimuth, height (degrees), V magnitude (0: not compared).
     */
    private static final Object[][] NIGHT = {{"Sun", 49.853099, -61.618190, 0.0}, {"Earth", 246.482496, 56.426154, 0.0},
            {"Mercury", 64.430924, -46.880127, 0.397}, {"Venus", 74.290817, -35.660771, -3.959}, {"Mars", 75.743000, -36.012053, 1.640},
            {"Jupiter", 339.017387, -68.857242, -1.912}, {"Saturn", 220.206133, 63.240096, -0.458}, {"Uranus", 84.729371, -16.723504, 5.576}};
    private static final Object[][] LANDING = {{"Sun", 95.853144, 13.349840, 0.0}, {"Earth", 240.876440, 45.281988, 0.0},
            {"Mercury", 102.413269, 33.528165, -0.297}, {"Venus", 107.556551, 39.969033, -3.945}, {"Mars", 111.456369, 42.999491, 1.652},
            {"Jupiter", 87.204252, -8.450942, -1.902}, {"Saturn", 275.384083, -16.634379, -0.486}, {"Uranus", 138.393681, 62.631898, 5.565}};

    @Test
    void placesAgreeWithHorizons() {
        against("1972-12-05T00:00:00Z", NIGHT);
        against("1972-12-11T19:55:00Z", LANDING);
    }

    private static void against(String utc, Object[][] jpl) {
        MoonSky.Places p = new MoonSky.Places(g, MoonLight.time(utc));
        for (Object[] row : jpl) {
            MoonSky.Body b = p.bodies.stream().filter(o -> o.name().equals(row[0])).findFirst().orElse(null);
            double[] d = b != null ? b.dir() : row[0].equals("Sun") ? p.light.sun() : p.light.earth();
            assertEquals(0, Math.toDegrees(MoonSky.angle(d, dir((double) row[1], (double) row[2]))), 0.004, row[0] + " at " + utc);
            if (b != null) assertEquals((double) row[3], b.mag(), 0.15, row[0] + " at " + utc);
        }
    }

    private static double[] dir(double az, double up) {
        double a = Math.toRadians(az), h = Math.toRadians(up);
        return new double[]{Math.sin(a) * Math.cos(h), Math.cos(a) * Math.cos(h), Math.sin(h)};
    }

    /** Stars are drawn where the Moon's turning puts them, and nothing shows through the ground. */
    @Test
    void starsStandWhereTheyShould() {
        double t = MoonLight.time("1972-12-05T00:00:00Z");
        MoonSky sky = new MoonSky(g, null);
        MoonSky.Places p = sky.at(t);
        double[][] radec = {{95.98796, -52.69566}, {101.28716, -16.71612}, {24.42852, -57.23675}, {78.63447, -8.20164}, {279.23473, 38.78369}, {213.91530, 19.18241}};
        int seen = 0;
        for (double[] q : radec) {                               // Canopus, Sirius, Achernar, Rigel, Vega, Arcturus
            double a = Math.toRadians(q[0]), de = Math.toRadians(q[1]);
            double[] e = Astro.eqToEcl(Math.cos(de) * Math.cos(a), Math.cos(de) * Math.sin(a), Math.sin(de)), s = new double[3];
            for (int c = 0; c < 3; c++) s[c] = e[c] + p.beta[c];
            double[] d = p.local(s);
            double az = Math.toDegrees(Math.atan2(d[0], d[1])), up = Math.toDegrees(Math.asin(d[2]));
            if (up < 0) continue;
            seen++;
            MoonTerrainRenderer.View v = new MoonTerrainRenderer.View(0, 0, 1.7, az + 3, up - 2, 12, p.light, 200);
            double[] at = new MoonSky.Camera(g, v, 600, 400).pixel(d);
            BufferedImage im = sky.draw(v, t, new BufferedImage(600, 400, BufferedImage.TYPE_INT_ARGB), 1, 600, 400);
            int best = -1, bx = 0, by = 0;
            for (int y = 0; y < 400; y++) for (int x = 0; x < 600; x++) {
                int k = im.getRGB(x, y) >> 8 & 255;
                if (k > best) { best = k; bx = x; by = y; }
            }
            assertTrue(best > 20, "a star near " + q[0] + " " + q[1]);
            assertEquals(at[0], bx + 0.5, 1.6, "right ascension " + q[0]);
            assertEquals(at[1], by + 0.5, 1.6, "right ascension " + q[0]);
        }
        assertTrue(seen >= 2, "bright stars are up");

        BufferedImage ground = new BufferedImage(60, 40, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 40; y++) for (int x = 0; x < 60; x++) ground.setRGB(x, y, 0xFF404040);
        MoonTerrainRenderer.View east = new MoonTerrainRenderer.View(0, 0, 1.7, 90, 0, 40, p.light, 1);
        BufferedImage im = sky.draw(east, t, ground, 1, 60, 40);
        for (int y = 0; y < 40; y++) for (int x = 0; x < 60; x++) assertEquals(0x40, im.getRGB(x, y) & 255, 1);
    }

    @Test
    void overlappingDiscs() {
        assertEquals(0, MoonSky.overlap(3, 1, 2), 1e-12);
        assertEquals(1, MoonSky.overlap(0.5, 1, 2), 1e-12);
        assertEquals(0.25, MoonSky.overlap(0, 2, 1), 1e-12);
        assertEquals(0.5, MoonSky.overlap(1000, 1, 1000), 1e-3);
    }

    /** Away from the site the level tilts with the ground: Earth sinks by a degree in 30 km walked away from it. */
    @Test
    void levelFollowsTheMoonsCurve() {
        MoonLight l = MoonLight.at(g, MoonLight.time("1972-12-05T00:00:00Z"));
        double az = Math.atan2(l.earth()[0], l.earth()[1]), d = MoonTerrain.R * Math.toRadians(1);
        MoonTerrainRenderer.View v = new MoonTerrainRenderer.View(-d * Math.sin(az), -d * Math.cos(az), 1.7, 0, 0, 40, l, 1);
        double up = Math.asin(new MoonSky.Camera(g, v, 100, 100).level(l.earth())[2]);
        assertEquals(1, Math.toDegrees(Math.asin(l.earth()[2]) - up), 1e-6);
    }
}
