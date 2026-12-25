import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Walking, the clock's jumps and the camera of the view from the Moon (no GPU needed). */
class MoonViewTest {
    private static MoonTerrain g;

    @BeforeAll static void load() { g = MoonSite.GROUND; }

    private static MoonView view() {
        MoonView v = new MoonView(null);
        v.ground = g;
        return v;
    }

    @Test void walksTheWayItLooks() {
        MoonView v = view();
        v.az = 90;
        for (int i = 0; i < 600; i++) v.walk(1, 0, 1.4, 1 / 60.0);
        assertEquals(14, v.east, 0.6, "ten seconds at 1.4 m/s, less the start");
        assertEquals(0, v.north, 1e-6);
        double e = v.east;
        for (int i = 0; i < 120; i++) v.walk(0, 0, 1.4, 1 / 60.0);
        assertTrue(v.east - e < 0.3, "stops when the key is let go");
        MoonView d = view();
        d.az = 0;
        for (int i = 0; i < 600; i++) d.walk(1, 1, 1.4, 1 / 60.0);
        assertEquals(d.east, d.north, 0.1);
        assertEquals(14, Math.hypot(d.east, d.north), 0.6, "no faster on the diagonal");
    }

    @Test void staysOnTheDetailedGround() {
        MoonView v = view();
        v.az = 200;
        for (int i = 0; i < 6000; i++) v.walk(1, 0, 14, 0.1);
        assertEquals(MoonView.FAR, Math.hypot(v.east, v.north), 1);
    }

    @Test void jumpsLandOnTheSunsHours() {
        double t = MoonView.LANDING;
        double rise = MoonView.next(g, 0, 0, MoonView.Jump.SUNRISE, t), noon = MoonView.next(g, 0, 0, MoonView.Jump.NOON, t);
        double set = MoonView.next(g, 0, 0, MoonView.Jump.SUNSET, t), low = MoonView.next(g, 0, 0, MoonView.Jump.MIDNIGHT, t);
        assertTrue(t < noon && noon < set && set < low && low < rise, "it is morning at the landing");
        // Half the Sun's disc stands clear of the hills at sunrise and at sunset, and it is on its way up or down.
        for (double x : new double[]{rise, set}) {
            MoonLight l = MoonLight.at(g, x);
            double over = l.sunUp() - g.skyline(0, 0, 1.7, l.sunAz(), null);
            assertEquals(0, Math.toDegrees(over), 0.01);
            double later = MoonLight.at(g, x + 3600).sunUp() - l.sunUp();
            assertEquals(x == rise ? 1 : -1, Math.signum(later));
        }
        // Highest: 90 degrees less the site's latitude, give or take the 1.5 degrees of the Moon's tilt.
        assertEquals(90 - 20.19, Math.toDegrees(MoonLight.at(g, noon).sunUp()), 1.7);
        assertEquals(-(90 - 20.19), Math.toDegrees(MoonLight.at(g, low).sunUp()), 1.7);
        double again = MoonView.next(g, 0, 0, MoonView.Jump.NOON, noon);
        assertEquals(29.53, (again - noon) / 86_400, 0.4, "a lunar day");
    }

    @Test void cameraMatchesSunny16() {
        // A white surface in full sunlight is just white at f/16 and 1/ISO seconds: at f/8 a quarter of that.
        assertEquals(1 / 640.0, MoonView.shutter(0), 1e-9);
        assertEquals(1 / 160.0, MoonView.shutter(2), 1e-9);
    }

    @Test void meterSettlesOnItsKey() {
        // A picture of one brightness, 100 pixels of it: the exposure asked for brings it to the key.
        double l = 0.05, ev = 3;
        double asked = MoonView.asked(new double[]{100 * l, 100 * l * l, 100 * l * l * l, 0, 0}, ev);
        assertEquals(Cinematic.AutoExposure.KEY, l * Math.pow(2, asked - ev), 1e-9);
        assertTrue(MoonView.asked(new double[]{100 * l, 100 * l * l, 100 * l * l * l, 0, 0.4}, ev) < ev, "stops down for glare");
        assertTrue(MoonView.asked(new double[]{0, 0, 0, 0, 0}, 3) > 3, "opens up in the dark");
        assertTrue(MoonView.asked(new double[]{0, 0, 0, 0, 0}, 15) < MoonView.asked(new double[]{0, 0, 0, 1, 0}, 18), "longer for the stars alone");
    }
}
