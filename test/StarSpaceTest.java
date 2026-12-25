import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** The stars in space: distances against measured ones, and the sky seen from elsewhere. */
class StarSpaceTest {
    private final StarCatalog cat = StarCatalog.get();
    private final SkyLight sky = SkyLight.get();
    private final StarSpace space = StarSpace.get();

    private int star(String name) {
        for (int i = 0; i < cat.n; i++) if (cat.properName[i].equals(name)) return i;
        throw new AssertionError(name);
    }
    private static double length(double[] a) { return Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]); }

    @Test void everyStarHasItsDistance() {
        assertEquals(cat.n, space.bright.length);
        assertEquals(sky.tychoCount(), space.faint.length);
        int none = 0;
        for (float d : space.bright) if (d == 0) none++;
        assertTrue(none < 20, none + " bright stars without one");
    }

    /** Hipparcos and Gaia distances, in light-years. */
    @Test void knownDistances() {
        Object[][] known = {{"Sirius", 8.6}, {"Rigil Kentaurus", 4.35}, {"Procyon", 11.46}, {"Altair", 16.7}, {"Vega", 25.0},
                {"Arcturus", 36.7}, {"Aldebaran", 66.0}, {"Regulus", 79.0}, {"Spica", 250.0}};
        for (Object[] k : known) assertEquals((double) k[1], space.bright[star((String) k[0])] * StarSpace.LY, 0.03 * (double) k[1], (String) k[0]);
        for (int i = 0; i < space.nearFirst; i++) {
            assertTrue(space.near[i] > 1.3 && space.near[i] < 31, "a near star at " + space.near[i]);
            if (space.nearName[i].equals("Proxima Centauri")) assertEquals(4.25, space.near[i] * StarSpace.LY, 0.01);
        }
    }

    /** From Alpha Centauri the Sun is a first-magnitude star in Cassiopeia. */
    @Test void theSunFromAlphaCentauri() {
        double[] at = space.place(cat, star("Rigil Kentaurus"), 0);
        StarSpace.Points o = space.others(at);
        int sun = o.n - 1;
        assertEquals(0.45, 10 - 2.5 * Math.log10(0.2126 * o.r[sun] + 0.7152 * o.g[sun] + 0.0722 * o.b[sun]), 0.05);
        assertEquals(2.66, Math.toDegrees(Math.atan2(o.y[sun], o.x[sun])) / 15, 0.02);
        assertEquals(60.8, Math.toDegrees(Math.asin(o.z[sun])), 0.1);
    }

    /** Halfway to a star it is four times as bright and in the same place; past it, it is behind. */
    @Test void approachingAStar() {
        int i = star("Vega");
        double[] p = space.place(cat, i, 0);
        StarSpace.Points[] home = sky.seenFrom(cat, 0, space, new double[3], 0), half = sky.seenFrom(cat, 0, space, new double[]{p[0] / 2, p[1] / 2, p[2] / 2}, 0);
        assertEquals(4, half[0].g[i] / home[0].g[i], 1e-3);
        assertEquals(home[0].x[i], half[0].x[i], 1e-6);
        StarSpace.Points[] past = sky.seenFrom(cat, 0, space, new double[]{2 * p[0], 2 * p[1], 2 * p[2]}, 0);
        assertEquals(-home[0].x[i], past[0].x[i], 1e-6);
        assertEquals(1, past[0].g[i] / home[0].g[i], 1e-3);
    }

    /** From the Sun nothing changes: the stars are as they have always been drawn, and none is drawn twice. */
    @Test void theViewFromTheSunIsTheSame() {
        StarSpace.Points[] home = sky.seenFrom(cat, 0, space, new double[3], 0);
        double[] d = new double[3];
        for (int i = 0; i < home[1].n; i++) {
            sky.tycho(i, d);
            assertEquals(d[0], home[1].x[i], 2e-7);
            assertEquals(d[2], home[1].z[i], 2e-7);
        }
        for (int i = 0; i < home[2].n - 1; i++) assertEquals(0, home[2].g[i], 1e-9);
    }

    /** At a star itself, nothing is infinite or undefined. */
    @Test void atAStar() {
        for (StarSpace.Points q : sky.seenFrom(cat, 0, space, space.place(cat, star("Sirius"), 0), 1e-5))
            for (int i = 0; i < q.n; i++) assertTrue(Float.isFinite(q.x[i] + q.y[i] + q.z[i] + q.r[i] + q.g[i] + q.b[i]));
    }

    @Test void constellationsJoinStars() {
        int with = 0, all = 0;
        for (StarSpace.Figure f : space.figures(cat)) for (int k = 0; k < f.star().length; k++) {
            all++;
            if (f.star()[k] >= 0) with++;
            double[] a = space.corner(cat, f, k, new double[3], 0);
            assertEquals(1, a[0] * f.dir()[k][0] + a[1] * f.dir()[k][1] + a[2] * f.dir()[k][2], 1e-6);
        }
        assertTrue(with > 0.97 * all, with + " of " + all + " corners have their star");
    }
}
