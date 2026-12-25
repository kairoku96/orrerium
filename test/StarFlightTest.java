import java.awt.Component;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Flying: the camera's place, its speed and the distances shown. */
class StarFlightTest {
    /** A planet of 6,000 km, and a star 4 light-years along x; the view looks along +x. */
    private static final class Space implements StarFlight.Host {
        double[] planet = {StarFlight.AU, 0, 0};
        final double[] star = {4 * StarFlight.LY, 0, 0};
        public double simTimeSec() { return 0; }
        public double timeScale() { return 1; }
        public Component component() { return new java.awt.Container(); }
        private double to(double[] a, double[] b) { return StarFlight.length(new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]}); }
        public int[] nearestBody(double[] eye, double[] height) {
            double p = to(eye, planet) - 6e6, s = StarFlight.length(eye) - 7e8;
            height[0] = Math.max(1, Math.min(p, s));
            return new int[]{p < s ? 0 : -1, -1};
        }
        public double[] bodyPlace(int[] b) { return b[0] == StarFlight.OTHER ? star.clone() : b[0] < 0 ? new double[3] : planet.clone(); }
        public double bodyRadius(int[] b) { return b[0] < 0 ? 7e8 : 6e6; }
        public String bodyName(int[] b) { return b[0] < 0 ? "the Sun" : "Planet"; }
        public double nearestStar(double[] eye, int[] which) { which[0] = 7; return to(eye, star); }
        public String starName(int i) { return "Star"; }
        public double starRadius(int i) { return 1e9; }
        public java.util.List<String> about(int[] b) { return java.util.List.of(); }
        public void look(double[] d) { }
        public double[][] axes() { return new double[][]{{0, -1, 0}, {0, 0, -1}, {1, 0, 0}}; }
        public void turn(double yaw, double pitch) { }
        public void face(double[] d) { }
    }

    private static StarFlight at(Space s, double x, double y) {
        StarFlight f = new StarFlight(s);
        f.eye[0] = x; f.eye[1] = y;
        return f;
    }

    @Test void distancesComeInTheUnitThatSuitsThem() {
        assertEquals("384,400 km", StarFlight.distance(3.844e8));
        assertEquals("1.00 AU", StarFlight.distance(StarFlight.AU));
        assertEquals("1,000 AU", StarFlight.distance(1000 * StarFlight.AU));
        assertEquals("4.24 light-years", StarFlight.distance(4.24 * StarFlight.LY));
        assertEquals("431 light-years", StarFlight.distance(431 * StarFlight.LY));
        assertEquals(9.4607e15, StarFlight.LY, 1e12);
    }

    @Test void theSpeedGoesByTheDistanceToTheNearestThing() {
        Space s = new Space();
        StarFlight f = at(s, StarFlight.AU - 1e8, 0);
        for (int i = 0; i < 60; i++) f.fly(0, 0, 0, false, 0.02);
        double[] from = f.eye.clone();
        f.fly(0, 0, -1, false, 10);                       // (the longest step is half the way)
        assertEquals(0.5 * (1e8 - 6e6), from[0] - f.eye[0], 1e5);
        // Between the stars the same key covers light-years.
        StarFlight g = at(s, 2 * StarFlight.LY, 0);
        for (int i = 0; i < 100; i++) g.fly(0, 0, -1, false, 0.01);
        double gone = 2 * StarFlight.LY - g.eye[0];
        assertTrue(gone > 0.5 * StarFlight.LY && gone < 1.5 * StarFlight.LY, StarFlight.distance(gone));
    }

    @Test void itNeverGoesIntoAPlanetOrAStar() {
        Space s = new Space();
        StarFlight f = at(s, StarFlight.AU - 1e8, 0);
        for (int i = 0; i < 3000; i++) f.fly(0, 0, 1, true, 0.02);
        assertTrue(StarFlight.AU - f.eye[0] >= 6e6, "through the ground");
        assertTrue(StarFlight.AU - f.eye[0] < 6.1e6, "stopped short");
        StarFlight g = at(s, 3.9 * StarFlight.LY, 0);
        for (int i = 0; i < 3000; i++) g.fly(0, 0, 1, true, 0.02);
        assertEquals(1.15e9, s.star[0] - g.eye[0], 1e7);
    }

    @Test void theWheelTakesAShareOfTheWayAndBack() {
        Space s = new Space();
        StarFlight f = at(s, StarFlight.AU - 1e9, 0);
        f.wheel(-1);
        for (int i = 0; i < 200; i++) f.fly(0, 0, 0, false, 0.01);
        double left = StarFlight.AU - f.eye[0] - 6e6;
        assertEquals(Math.exp(-0.2), left / (1e9 - 6e6), 2e-3);
        f.wheel(1);
        for (int i = 0; i < 200; i++) f.fly(0, 0, 0, false, 0.01);
        assertEquals(1e9, StarFlight.AU - f.eye[0], 2e6);
    }

    @Test void itStopsAThousandLightYearsOut() {
        StarFlight f = at(new Space(), -999 * StarFlight.LY, 0);
        for (int i = 0; i < 500; i++) f.fly(0, 0, -1, true, 0.05);
        assertEquals(StarFlight.FAR, StarFlight.length(f.eye), 1e-6 * StarFlight.FAR);
        assertTrue(f.rows(null, Double.NaN).get(1).contains("as far as"));
    }

    @Test void besideAPlanetItGoesAlongWithIt() {
        Space s = new Space();
        StarFlight f = at(s, StarFlight.AU - 1e8, 0);
        f.tick(0.01);
        s.planet = new double[]{StarFlight.AU, 5e9, 1e8};
        f.tick(0.01);
        assertArrayEquals(new double[]{StarFlight.AU - 1e8, 5e9, 1e8}, f.eye, 1);
    }

    @Test void aBodyThatRunsIntoItPushesItClear() {
        Space s = new Space();
        StarFlight f = at(s, StarFlight.AU - 1e10, 0);
        f.tick(0.01);
        s.planet = new double[]{StarFlight.AU - 1e10 + 1e6, 0, 0};
        f.tick(0.01);
        assertEquals(1.2 * 6e6, s.planet[0] - f.eye[0], 1e3);
        for (int i = 0; i < 50; i++) f.fly(0, 0, -1, false, 0.02);
        assertTrue(s.planet[0] - f.eye[0] > 7.5e6, "can't leave");
    }

    @Test void aTripEndsBeforeItsGoalAndSetsOutGently() {
        Space s = new Space();
        StarFlight f = at(s, StarFlight.AU - 1e8, 0);
        f.go("Star", () -> s.star.clone(), 1e10, null);
        double first = 0, was = StarFlight.length(f.eye);
        int n = 0;
        for (; f.going() != null && n < 5000; n++) {
            f.tick(0.02);
            double d = StarFlight.length(f.eye);
            if (n == 60) first = Math.abs(d - was);
        }
        assertTrue(n * 0.02 < 14, "took " + n * 0.02 + " s");
        assertTrue(first < 1e9, "leapt away");
        assertEquals(1e10, s.star[0] - f.eye[0], 1e5);
        assertEquals(0, f.eye[1], 1e5);
    }

    @Test void aTripDoesNotGoThroughWhereItSetsOut() {
        Space s = new Space();
        StarFlight f = at(s, StarFlight.AU + 1e7, 1e5);              // behind the planet, the way back leads through it
        f.go("Sun", () -> new double[3], 1e10, null);
        double least = 1e30;
        for (int n = 0; f.going() != null && n < 5000; n++) {
            f.tick(0.02);
            least = Math.min(least, StarFlight.length(new double[]{f.eye[0] - s.planet[0], f.eye[1], f.eye[2]}));
        }
        assertTrue(least > 6e6, "went through the planet");
        assertEquals(1e10, StarFlight.length(f.eye), 1e5);
    }

    @Test void aKeyEndsATrip() {
        Space s = new Space();
        StarFlight f = at(s, 1e10, 0);
        f.go("Star", () -> s.star.clone(), 1e10, null);
        assertEquals("Star", f.going());
        f.handleKey(java.awt.event.KeyEvent.VK_S);
        assertNull(f.going());
    }

    @Test void theNearestStarIsFound() {
        StarCatalog cat = StarCatalog.get();
        StarSpace space = StarSpace.get();
        StarSpace.Places p = SkyLight.get().places(cat, 0, space);
        double[] at = {20, -13, 7};
        int best = 0;
        for (int i = 0; i < p.n; i++) if (p.away(i, at) < p.away(best, at)) best = i;
        assertEquals(p.away(best, at), p.away(p.nearest(at), at), 1e-5);
        // From the Sun it is Proxima Centauri, at 4.24 light-years.
        int proxima = p.nearest(new double[3]);
        assertEquals("Proxima Centauri", space.name(cat, proxima));
        assertEquals(4.246, p.away(proxima, new double[3]) * StarSpace.LY, 0.01);
        assertEquals(11.1, space.magnitude(cat, SkyLight.get(), proxima), 0.2);
    }

    @Test void aStarsLightIsHeldUntilItOutshinesTheHoldInDaylight() {
        double h = StarSpace.HOLD;
        assertEquals(h / 3, StarSpace.held(h / 3, 1e-5));
        assertEquals(h, StarSpace.held(100 * h, 1e-5));
        assertEquals(10 * h, StarSpace.held(1e6 * h, 1e-5), 1e-6 * h);
        double[] light = new double[60];
        for (int i = 0; i < 60; i++) light[i] = StarSpace.held(h * Math.pow(10, i / 6.0 - 1), 1e-5);
        double[] sorted = light.clone();
        Arrays.sort(sorted);
        assertArrayEquals(sorted, light);                  // nearer is never dimmer
    }
}
