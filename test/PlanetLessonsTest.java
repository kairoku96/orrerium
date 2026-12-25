import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The physics in AST101's lessons on tides, Saturn's rings and comets gives the numbers their texts quote. */
class PlanetLessonsTest {
    private static final double DAY = 86400, AU = LessonKit.AU;

    @Test
    void theSunsTideIsAboutHalfTheMoons() {
        double m = TidesLesson.tideScale(TidesLesson.M_MOON, 3.844e8), s = TidesLesson.tideScale(TidesLesson.M_SUN, AU);
        assertEquals(0.36, m, 0.01);
        assertEquals(0.46, s / m, 0.01);
        double spring = TidesLesson.range(m, s, 0), neap = TidesLesson.range(m, s, 90);
        assertEquals(spring, TidesLesson.range(m, s, 180), 1e-9);       // new and full moon alike
        assertEquals(1.5 * (m + s), spring, 1e-9);
        assertEquals(1.5 * (m - s), neap, 1e-9);
    }

    /** Whatever way the marked side starts, the moon ends turning once per orbit with its long axis toward Earth. */
    @Test
    void tidesLockTheSpin() {
        for (double start = 0; start < 6; start += 0.7) {
            double spin = TidesLesson.FAST, face = start, place = 0, h = 1 / 120.0;
            for (int i = 0; i < 120 * 90; i++) {
                double[] q = TidesLesson.tidalStep(spin, face, place, h);
                spin = q[0]; face = q[1];
                place += 2 * Math.PI / TidesLesson.LAP * h;
            }
            assertEquals(1, spin, 0.03, "from " + start);
            assertEquals(0, Math.sin(face - place), 0.05, "from " + start);
        }
    }

    @Test
    void ringPiecesKeepTheirTimes() {
        double gm = 3.7931e16;
        assertEquals(6.2, RingsLesson.period(gm, RingsLesson.INNER) / 3600, 0.1);
        assertEquals(14.2, RingsLesson.period(gm, RingsLesson.OUTER) / 3600, 0.1);
        assertEquals(2, RingsLesson.P_MIMAS / RingsLesson.period(gm, RingsLesson.GAP_IN), 0.02);      // the gap's edge: 2 to 1 with Mimas
        assertTrue(RingsLesson.P_MIMAS / RingsLesson.period(gm, 1.04e8) > 2.3);                       // deep in the rings: no such rhythm
    }

    @Test
    void halleyWasClosestInFebruary1986() {
        double best = 1e99, when = 0;
        for (double t = CometsLesson.PERI - 30 * DAY; t < CometsLesson.PERI + 30 * DAY; t += DAY / 4) {
            double d = LessonKit.len(CometsLesson.at("1P/Halley", t));
            if (d < best) { best = d; when = t; }
        }
        assertEquals(0.587, best / AU, 0.003);
        assertEquals(CometsLesson.PERI, when, 2 * DAY);
    }

    /** Dust that sunlight pushes as hard as the Sun pulls flies straight on; pushed less, it still falls behind the comet, outward. */
    @Test
    void sunlightPushesDustAwayFromTheSun() {
        double[] p = {AU, 0, 0}, w = {0, 29780, 0};
        double[] free = CometsLesson.drift(p, w, 1, 20 * DAY);
        assertEquals(AU, free[0], 1);
        assertEquals(29780 * 20 * DAY, free[1], 1e3);
        double[] comet = CometsLesson.drift(p, w, 0, 20 * DAY), dust = CometsLesson.drift(p, w, 0.5, 20 * DAY);
        assertEquals(AU, LessonKit.len(comet), 1e-3 * AU);              // a circular orbit stays one
        double[] tail = LessonKit.norm(LessonKit.sub(dust, comet)), out = LessonKit.norm(comet);
        assertTrue(LessonKit.dot(tail, out) > 0.9);
    }

    /** A turning cloud ends as a thin disc that turns much faster; one that isn't turning all falls into the Sun. */
    @Test
    void aTurningCloudBecomesADisc() {
        double[][] still = FormationLesson.cloud(1500, false), turning = FormationLesson.cloud(1500, true);
        assertEquals(1, FormationLesson.shape(turning)[0], 0.06);
        double[] spinBefore = new double[turning.length];
        for (int i = 0; i < turning.length; i++) spinBefore[i] = turning[i][0] * turning[i][4] - turning[i][1] * turning[i][3];
        for (double[][] g : new double[][][]{still, turning})
            for (int i = 0; i < g.length; i++) for (int k = 0; g[i] != null && k < 6000; k++) if (!FormationLesson.fall(g[i], 0.0025)) g[i] = null;
        assertEquals(0, java.util.Arrays.stream(still).filter(java.util.Objects::nonNull).count());
        double[] s = FormationLesson.shape(turning);
        assertTrue(s[0] < 0.08, "height " + s[0]);
        assertTrue(s[1] > 2, "speed-up " + s[1]);
        int left = 0;
        for (int i = 0; i < turning.length; i++) if (turning[i] != null) {
            left++;
            assertEquals(spinBefore[i], turning[i][0] * turning[i][4] - turning[i][1] * turning[i][3], 1e-9);    // angular momentum kept
        }
        assertTrue(left > turning.length / 4, left + " left");
    }

    @Test
    void theFrostLineIsBetweenMarsAndJupiter() {
        assertEquals(3.5, FormationLesson.frostLine(1), 0.05);
        assertEquals(4, FormationLesson.frostLine(16) / FormationLesson.frostLine(1), 1e-9);
    }
}
