import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Other stars as suns, and their planets. */
class StarPlanetsTest {
    private static final StarCatalog cat = StarCatalog.get();
    private static final SkyLight sky = SkyLight.get();
    private static final StarSpace space = StarSpace.get();

    private static int star(String name) {
        int n = sky.places(cat, 0, space).n;
        for (int i = 0; i < n; i++) if (space.name(cat, i).equals(name)) return i;
        return fail("no " + name);
    }

    @Test void trappist1HasItsSevenPlanets() {
        StarPlanets s = space.planets.get(star("TRAPPIST-1"));
        assertEquals(7, s.planets.size());
        assertTrue(s.tiltKnown);
        assertEquals(40.5, space.distance(s.star) * StarSpace.LY, 0.1);
        StarPlanets.Planet e = s.planets.get(3);
        assertEquals("TRAPPIST-1 e", e.name());
        assertEquals(6.10, e.period() / 86_400, 0.01);
        assertEquals(0.92, e.radius(), 0.01);
        assertEquals(2, space.planets.get(star("Proxima Centauri")).planets.size());
    }

    /** At the measured time of a transit the planet is between us and its star; half a year of its later, beyond it. */
    @Test void planetsPassInFrontOfTheirStarWhenTheyWereSeenTo() {
        StarPlanets.Planet b = space.planets.get(star("TRAPPIST-1")).planets.get(0);
        double t = (2457322.51419 - 2451545.0) * 86_400;
        for (int n : new int[]{0, 1, -300}) {
            double[] p = b.at(t + n * b.period());
            assertTrue(p[2] > 0.99 * b.a() * (1 - b.e()), "not on our side");
            assertTrue(Math.hypot(p[0], p[1]) < 0.1192 * 6.957e8 / 1.495978707e11, "misses the star's disc");
        }
        assertTrue(b.at(t + b.period() / 2)[2] < -0.98 * b.a());
    }

    @Test void orbitsKeepTheirShape() {
        for (StarPlanets s : space.planets.values()) for (StarPlanets.Planet p : s.planets) {
            double[] near = p.at(p.start()), far = p.at(p.start() + p.period() / 2);
            assertEquals(p.a() * (1 - p.e()), StarFlight.length(near), 1e-6 * p.a(), p.name());
            assertEquals(p.a() * (1 + p.e()), StarFlight.length(far), 1e-6 * p.a(), p.name());
        }
    }

    @Test void towardUsIsTowardTheSun() {
        double[] u = {0.6, 0, 0.8};
        assertArrayEquals(new double[]{-0.6, 0, -0.8}, StarPlanets.equatorial(u, new double[]{0, 0, 1}), 1e-12);
        double[] north = StarPlanets.equatorial(u, new double[]{1, 0, 0}), east = StarPlanets.equatorial(u, new double[]{0, 1, 0});
        assertTrue(north[2] > 0);
        assertArrayEquals(new double[]{0, 1, 0}, east, 1e-12);
    }

    /** The sizes worked out from brightness and colour agree with measured ones (R☉). */
    @Test void sizesWorkedOutAgreeWithMeasuredOnes() {
        assertEquals(1, StarSpace.radius(StarSpace.SUN_MV, 0.65), 0.08);
        for (String n : List.of("Sirius", "Vega", "Procyon", "Pollux", "Arcturus", "Proxima Centauri", "Aldebaran", "Fomalhaut")) {
            StarSpace.Sun s = space.sun(cat, sky, star(n));
            assertTrue(s.measured(), n);
            assertEquals(1, StarSpace.radius(s.mv(), s.bv()) / s.radius(), 0.25, n);
        }
        // and over all the stars with planets, half are within 12%
        double[] off = space.planets.values().stream().mapToDouble(p -> {
            StarSpace.Sun s = space.sun(cat, sky, p.star);
            return Math.abs(Math.log(StarSpace.radius(s.mv(), s.bv()) / s.radius()));
        }).sorted().toArray();
        assertTrue(off[off.length / 2] < 0.12, "half are off by more than " + off[off.length / 2]);
    }

    /** A star's disc gives the light the star is seen to have. */
    @Test void theDiscGivesTheStarsLight() {
        for (String n : List.of("Sirius", "Betelgeuse", "TRAPPIST-1", "Van Maanen's Star")) {
            StarSpace.Sun s = space.sun(cat, sky, star(n));
            assertEquals(Math.pow(10, -0.4 * (s.mv() - StarSpace.SUN_MV)), s.radiance() * s.radius() * s.radius(), 1e-9 * s.radiance() * s.radius() * s.radius() + 1e-15, n);
            for (float l : s.limb()) assertTrue(l > 0 && l < 3, n);
        }
    }
}
