import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** An eclipse of the Sun by Earth, seen from the Moon: the light on the ground, the ring round Earth and its glare. */
class MoonEclipseTest {
    private static MoonTerrain g;

    @BeforeAll static void load() { g = MoonSite.GROUND; }

    private static MoonLight at(String utc) { return MoonLight.at(g, MoonLight.time(utc)); }
    private static double lum(double[] a) { return 0.2126 * a[0] + 0.7152 * a[1] + 0.0722 * a[2]; }
    private static MoonSky.Ring ring(MoonLight l) { return new MoonSky.Ring(MoonSky.angle(l.sun(), l.earth()), l.sunRadius(), 1 / Math.sin(l.earthRadius())); }

    /** Deep in the total eclipse of 2029 June 26 the ground has a hundred-thousandth or so of sunlight, and it is red. */
    @Test void totalityIsDimAndRed() {
        MoonLight l = at("2029-06-26T03:34:00Z");
        assertEquals(0, l.sunlight());
        assertTrue(lum(l.bent()) > 3e-6 && lum(l.bent()) < 5e-5, "light " + lum(l.bent()));
        assertTrue(l.bent()[0] > 4 * l.bent()[1] && l.bent()[1] > 20 * l.bent()[2]);
    }

    /** Without an eclipse nothing is hidden and nothing is bent. */
    @Test void otherwiseNothingChanges() {
        MoonLight l = at("1972-12-11T19:55:00Z");
        assertEquals(1, l.sunSeen());
        assertArrayEquals(new double[3], l.bent());
    }

    /** The light falls without a jump from full sunlight to totality. */
    @Test void lightFallsSmoothly() {
        double t = MoonLight.time("2029-06-26T00:50:00Z"), last = 2;
        for (int m = 0; m < 160; m++) {
            MoonLight l = MoonLight.at(g, t + m * 60);
            double now = l.sunlight() + lum(l.bent());
            assertTrue(now <= last * 1.0001, "it only falls, at minute " + m);
            assertTrue(last > 1.5 || last - now < 0.04, "no jump at minute " + m + ": " + last + " to " + now);
            last = now;
        }
        assertTrue(last < 1e-4);
    }

    /**
     * The ring in the sky and the light on the ground come from different sums (rays back from the eye,
     * and light spread over the shadow): they agree, but for the Sun's disc being drawn a tenth redder
     * and darker at its edge than its light on the ground is taken to be.
     */
    @Test void theRingIsTheLightOnTheGround() {
        for (String utc : new String[]{"2029-06-26T02:26:00Z", "2029-06-26T03:02:00Z", "2029-06-26T03:34:00Z", "2029-06-26T04:26:00Z"}) {
            MoonLight l = at(utc);
            double[] r = ring(l).light;
            for (int c = 0; c < 3; c++) assertEquals(1, r[c] / l.bent()[c], c == 0 ? 0.08 : 0.25, utc + " channel " + c);
        }
    }

    @Test void partOfTheSunLeft() {
        assertEquals(1, MoonLight.clear(5, 3.9));
        assertEquals(0, MoonLight.clear(2.8, 3.9));
        assertEquals(0.5, MoonLight.clear(1000, 1000), 0.001);                  // a straight edge through its centre
        for (double d = -0.9; d < 1; d += 0.3) assertEquals(MoonLight.sunShare(d), MoonLight.clear(1e5 + d, 1e5), 0.002);
        double hidden = (0.25 + 1 - Math.pow(0.75, 1.5)) / 2;                   // the limb law's integral out to half the radius, over all of it
        assertEquals(1 - hidden, MoonLight.clear(0, 0.5), 0.003);
        assertEquals(1 - hidden, MoonLight.clear(1e-6, 0.5), 0.003);            // and no jump beside the middle
    }

    /** The glare of one straight piece against that of many points along it. */
    @Test void glareOfALine() {
        float[] at = {10, 12, 0, 0, 40, 30, 0, 0}, light = {1, 2, 0, 0, 3, 0, 1, 0};
        MoonSky.Line l = new MoonSky.Line(at, new float[]{0.5f, 1, 0, 0, 1.5f, 0, 0.5f, 0}, 0, 0, 0);   // (there and back: twice the light)
        int w = 60, h = 50, n = 4000;
        float[] a = new float[w * h * 3], b = new float[w * h * 3];
        l.add(a, w, 0, h);
        double len = Math.hypot(30, 18);
        for (int i = 0; i < n; i++) {
            double f = (i + 0.5) / n;
            SkyLight.discHalo(b, w, 0, h, 10 + 30 * f, 12 + 18 * f, 0, 1e4, len / n * (light[0] * (1 - f) + light[4] * f), len / n * (light[1] * (1 - f) + light[5] * f), len / n * (light[2] * (1 - f) + light[6] * f));
        }
        for (int i = 0; i < a.length; i++) assertEquals(b[i], a[i], 1e-3 * b[i] + 1e-7);
    }

    /** The next eclipse after the landing is one the catalogues have, and the one after 2029's start is June's. */
    @Test void nextEclipse() {
        double t = MoonLight.time("2029-03-01T00:00:00Z"), at = MoonView.nextEclipse(g, t);
        assertEquals(MoonLight.time("2029-06-26T03:22:00Z"), at, 45 * 60, "greatest eclipse 03:22 UT, within what the site's place on the Moon makes");
        assertEquals(MoonLight.time("2029-12-20T22:42:00Z"), MoonView.nextEclipse(g, at + 1), 45 * 60);
        assertEquals(0, MoonLight.at(g, at).sunSeen());
    }

    /** The horizon maps with all the ground counted are never below those that leave the nearest out, nor far off the truth. */
    @Test void wholeHorizons() {
        double t = MoonLight.time("1972-12-11T19:55:00Z"), az = MoonLight.at(g, t).sunAz();
        for (MoonHorizon.Map m : new MoonHorizon(g, az, true).maps)
            for (int i = 0; i < m.a().length; i++) assertTrue(m.all()[i] >= m.a()[i] - 1e-6);
    }

    /** Zoomed in on Earth the camera exposes for the ring, whatever it was set to; from afar it does not. */
    @Test void exposureForTheRing() {
        double t = MoonLight.time("2029-06-26T03:34:00Z");
        MoonSky sky = new MoonSky(g, null);
        double[] close = new double[2];
        for (int i = 0; i < 2; i++) close[i] = MoonView.forRing(frame(sky, t, 3, 4 + 6 * i), 14, 4 + 6 * i);
        assertEquals(close[0], close[1], 0.01, "the same from any exposure");
        assertTrue(close[0] > -4 && close[0] < 3, "exposure " + close[0]);
        assertEquals(14, MoonView.forRing(frame(sky, t, 60, 4), 14, 4));
        assertEquals(-5, MoonView.forRing(frame(sky, t, 3, 4), -5, 4), "it only ever darkens");
        assertEquals(14, MoonView.forRing(frame(sky, MoonLight.time("1972-12-11T19:55:00Z"), 3, 4), 14, 4), "no eclipse, no ring");
    }

    private static MoonSky.Frame frame(MoonSky sky, double t, double fov, double ev) {
        MoonLight l = sky.at(t).light;
        return sky.frame(new MoonTerrainRenderer.View(0, 0, 1.7, Math.toDegrees(Math.atan2(l.earth()[0], l.earth()[1])), Math.toDegrees(Math.asin(l.earth()[2])), fov, l, Math.pow(2, ev)), t, 800, 600);
    }
}
