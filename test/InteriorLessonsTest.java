import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The physics in AST101's lessons on the insides of stars and planets gives the numbers their texts quote. */
class InteriorLessonsTest {
    private static final double R = LessonKit.R_SUN, M = 1.98841e30, G = LessonKit.G, KB = LessonKit.K_B, MH = 1.6605e-27;

    /** The Sun's density adds up to one Sun. */
    @Test
    void theSunWeighsOneSun() {
        assertEquals(1, mass(1) / M, 0.05);
        double[] row = StarLesson.SUN[0];
        assertEquals(15.6, row[1], 0.5);
        assertEquals(150, row[2], 5);
        assertEquals(1, StarLesson.sun(0.52, 2), 0.15);               // as dense as water about halfway down
    }
    private static double mass(double to) {
        double m = 0;
        int n = 4000;
        for (int i = 0; i < n; i++) { double r = to * (i + 0.5) / n; m += 4 * Math.PI * r * r * R * R * StarLesson.sun(r, 2) * 1000 * R * to / n; }
        return m;
    }

    /** The pressure of the Sun's gas, from its heat and density, is the weight of what is above it, all the way down. */
    @Test
    void theSunHoldsItselfUp() {
        for (double r = 0.05; r <= 0.9; r += 0.05) {
            double weight = 0, m = mass(r);
            int n = 4000;
            for (int i = 0; i < n; i++) {
                double x = r + (1 - r) * (i + 0.5) / n, dx = (1 - r) / n, rho = StarLesson.sun(x, 2) * 1000;
                m += 4 * Math.PI * x * x * R * R * rho * R * dx;
                weight += G * m * rho / (x * x * R * R) * R * dx;
            }
            // Fusion has turned part of the core's hydrogen into helium: fewer, heavier particles there.
            double each = 0.61 + 0.22 * Math.exp(-Math.pow(r / 0.11, 2));
            double push = StarLesson.sun(r, 2) * 1000 * KB * StarLesson.sun(r, 1) * 1e6 / (each * MH);
            assertEquals(1, push / weight, 0.12, "at " + r);
        }
    }

    @Test
    void theSunWouldFallInHalfAnHour() {
        assertEquals(1593, StarLesson.FALL_UNIT, 2);
        StarLesson s = new StarLesson(null);
        s.pressure = false;
        for (int i = 0; i < 2000; i++) s.settle(1 / 120.0);
        assertEquals(29, s.fell * StarLesson.FALL_UNIT / 60, 1);
        s.squeeze(0.8);                                               // pressure back on: it springs back
        double most = 0;
        for (int i = 0; i < 4000; i++) { s.settle(1 / 120.0); most = Math.max(most, s.size); }
        assertTrue(most > 1.02, "it never passed its own size");
        assertEquals(1, s.size, 0.01);
    }

    /** Wandering out takes about as long on screen as the clock beside it says; neutrinos take 2.3 seconds of the Sun's time. */
    @Test
    void energyWandersOut() {
        StarLesson s = new StarLesson(null);
        s.send(false);
        double half = 0;
        for (int i = 0; i < 60 * 90 && s.out() < StarLesson.BITS / 2; i++) { s.wander(1 / 60.0); half = s.sent; }
        double years = half / StarLesson.WANDER_SECONDS * StarLesson.WANDER_YEARS;
        assertTrue(years > 1e5 && years < 3e5, years + " years");
        assertEquals(2.3, LessonKit.R_SUN / LessonKit.C, 0.05);
    }

    @Test
    void densities() {
        double[] want = {5.43, 5.24, 5.51, 3.34, 3.93, 1.33, 0.687, 1.27, 1.64};
        for (int i = 0; i < want.length; i++) assertEquals(want[i], InteriorLesson.WORLDS[i].density(), 0.02, InteriorLesson.NAMES[i]);
    }

    @Test
    void ironSinksOnlyWhereItMelted() {
        InteriorLesson L = new InteriorLesson(null);
        L.mixUp(false, true);
        for (int i = 0; i < 1200; i++) L.sort(1 / 60.0);
        assertTrue(L.sorted() < 0.4);
        L.mixUp(true, true);
        for (int i = 0; i < 60 * 10; i++) L.sort(1 / 60.0);
        assertTrue(L.sorted() > 0.97, "sorted " + L.sorted());
    }

    /** Times from the standard tables for a quake at the surface (Jeffreys–Bullen, IASP91), and the two shadows. */
    @Test
    void earthquakeWavesArriveWhenTheyShould() {
        double[][] t = Quake.ARRIVALS;
        assertEquals(13.0, t[0][90] / 60, 0.2);
        assertEquals(23.9, t[2][90] / 60, 0.3);
        assertEquals(20.2, t[1][180] / 60, 0.2);
        assertEquals(10.2, t[0][60] / 60, 0.2);
        for (int d = 1; d <= 95; d++) { assertFalse(Double.isNaN(t[0][d]), "P at " + d); assertFalse(Double.isNaN(t[2][d]), "S at " + d); }
        for (int d = 105; d <= 180; d++) assertTrue(Double.isNaN(t[2][d]), "S in the shadow at " + d);
        for (int d = 101; d <= 140; d++) assertTrue(Double.isNaN(t[0][d]), "strong P in the shadow at " + d);
        for (int d = 146; d <= 170; d++) assertFalse(Double.isNaN(t[0][d]), "P at " + d);
        assertFalse(Double.isNaN(t[1][130]), "faint P through the inner core");
    }
}
