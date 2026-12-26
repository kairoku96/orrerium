import org.junit.jupiter.api.Test;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The Moon and planets seen through the air in Sky from Earth. The air in front of the Moon is as
 * bright as the sky beside it, so its disc can't be darker than that sky; only where it covers the
 * Sun, which is drawn as through a filter, is it dark. Without air it is a dark disc in the dark.
 */
class SkyDiscTest {

    private static final int W = 640, H = 480;
    private static final double[] GREENWICH = {51.4779, -0.0015}, MEXICO = {25.2866, -104.1385}, TORONTO = {43.65, -79.38};

    private double t;
    private final SkyView sv = new SkyView(new SkyView.Host() {
        public double simTimeSec() { return t; }
        public void repaint() { }
        public java.awt.Component component() { return null; }
        public void goToNow() { }
    });

    /** A picture centred on a body, with its disc's radius and the Sun's place in it (px). */
    private record Shot(BufferedImage im, double r, double sunX, double sunY, double sunR) {
        int at(double x, double y, int c) { return im.getRGB((int) x, (int) y) >> (16 - 8 * c) & 0xFF; }
        /** The sky's code on row {@code y}, from beside the disc: the mean of a few pixels on both sides. */
        double sky(int y, int c) {
            double s = 0;
            for (int k = 0; k < 16; k++) s += at(W / 2.0 - r - 6 - k, y, c) + at(W / 2.0 + r + 6 + k, y, c);
            return s / 32;
        }
    }

    private Shot shot(double[] place, String utc, String body, double fov, boolean air) {
        t = Duration.between(Instant.parse("2000-01-01T12:00:00Z"), Instant.parse(utc)).toMillis() / 1000.0;
        sv.setLocation("Test", place[0], place[1], ZoneOffset.UTC, false);
        sv.lessonMode = true;
        sv.showBodyNames = sv.showEcliptic = sv.showConstLines = sv.showConstNames = sv.showStarNames = false;
        sv.showAtmosphere = air;
        double[] b = sv.bodyInfo(body, t);
        sv.look(b[1], b[0]);
        sv.setFov(fov);
        BufferedImage im = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = im.createGraphics();
        sv.paint(g, W, H);
        g.dispose();
        double[] p = new double[4], q = new double[4];
        assertTrue(sv.projectEnu(sv.enuOf(body, t), p));
        boolean sun = sv.projectEnu(sv.enuOf("Sun", t), q);
        double half = Math.toRadians(1 / 7200.0);
        return new Shot(im, b[5] * half * p[3], sun ? q[0] : -1e9, sun ? q[1] : -1e9, sv.bodyInfo("Sun", t)[5] * half * q[3]);
    }

    /** No pixel of the disc is darker than the sky on its row, by more than the dither, except over the Sun. */
    private static void neverDarker(Shot s, String what) {
        int n = 0;
        for (int y = (int) (H / 2.0 - s.r); y <= H / 2.0 + s.r; y++)
            for (int c = 0; c < 3; c++) {
                double sky = s.sky(y, c);
                for (int x = (int) (W / 2.0 - s.r); x <= W / 2.0 + s.r; x++) {
                    if (Math.hypot(x + 0.5 - s.sunX, y + 0.5 - s.sunY) < s.sunR + 1.5) continue;
                    n++;
                    assertTrue(s.at(x, y, c) >= sky - 3, what + ": " + s.at(x, y, c) + " on a sky of " + sky + " at " + x + "," + y + " channel " + c);
                }
            }
        assertTrue(n > 100, what + ": the disc is in the picture");
    }

    @Test
    void theDaytimeMoonIsNeverDarkerThanTheSky() {
        for (double fov : new double[]{2, 20}) {
            neverDarker(shot(GREENWICH, "2000-02-02T10:36:07Z", "Moon", fov, true), "9% lit, field " + fov);
            neverDarker(shot(GREENWICH, "2024-04-15T17:30:00Z", "Moon", fov, true), "half lit, field " + fov);
            neverDarker(shot(GREENWICH, "2024-04-20T17:30:00Z", "Moon", fov, true), "gibbous, field " + fov);
            neverDarker(shot(GREENWICH, "2024-04-10T19:40:00Z", "Moon", fov, true), "crescent at dusk, field " + fov);
        }
        neverDarker(shot(GREENWICH, "2024-01-18T20:00:00Z", "Moon", 2, true), "half lit by night");
        neverDarker(shot(GREENWICH, "2025-02-14T13:00:00Z", "Venus", 0.03, true), "Venus by day");
        neverDarker(shot(GREENWICH, "2024-12-31T15:00:00Z", "Jupiter", 0.03, true), "Jupiter by day");
    }

    /** By day the half Moon's night side is the blue of the sky, and its sunlit side pale on it. */
    @Test
    void onlyTheSunlitSideShowsByDay() {
        Shot s = shot(GREENWICH, "2024-04-15T17:30:00Z", "Moon", 2, true);
        for (int c = 0; c < 3; c++) {
            assertEquals(s.sky(H / 2, c), s.at(W / 2.0 - 0.6 * s.r, H / 2.0, c), 4, "night side, channel " + c);
            assertTrue(s.at(W / 2.0 + 0.85 * s.r, H / 2.0, c) > s.sky(H / 2, c) + 25, "sunlit side, channel " + c);
        }
    }

    /** A crescent 190 times as bright as the dusk behind it stands out from it. */
    @Test
    void theCrescentShowsAtDusk() {
        Shot s = shot(GREENWICH, "2024-04-10T19:40:00Z", "Moon", 2, true);
        int best = 0;
        for (double a = 0; a < 2 * Math.PI; a += 0.01)
            for (double r = 0.9 * s.r; r < s.r - 0.5; r += 0.5)
                best = Math.max(best, s.at(W / 2.0 + r * Math.cos(a), H / 2.0 + r * Math.sin(a), 1));
        assertTrue(best > s.sky(H / 2, 1) + 40, "crescent " + best + " on a sky of " + s.sky(H / 2, 1));
    }

    /** So does a thinner one, 30 hours from new and 9° from the Sun's place below the horizon, also where it is thinner than a pixel. */
    @Test
    void aThinCrescentShows() {
        for (double fov : new double[]{2, 20}) {
            assertTrue(crescent(shot(TORONTO, "2024-04-10T00:40:00Z", "Moon", fov, true)) > 15, "30 hours old, field " + fov);
            assertTrue(crescent(shot(TORONTO, "2024-04-11T00:50:00Z", "Moon", fov, true)) > 50, "54 hours old, field " + fov);
        }
    }

    /** How far the brightest pixel of the limb stands out from the sky on its row. */
    private static double crescent(Shot s) {
        double best = 0;
        for (double a = 0; a < 2 * Math.PI; a += 0.01)
            for (double r = 0.85 * s.r; r < s.r - 0.5; r += 0.5) {
                double y = H / 2.0 + r * Math.sin(a);
                best = Math.max(best, s.at(W / 2.0 + r * Math.cos(a), y, 1) - s.sky((int) y, 1));
            }
        return best;
    }

    /** Beside a thin crescent the rest of the Moon shows by earthshine; the glare of a half Moon hides it, and so does the day. */
    @Test
    void earthshine() {
        assertTrue(dark(shot(TORONTO, "2024-04-11T00:50:00Z", "Moon", 2, true)) > 4, "54 hours old");
        assertTrue(dark(shot(TORONTO, "2024-04-12T01:00:00Z", "Moon", 2, true)) > 4, "78 hours old");
        assertEquals(0, dark(shot(TORONTO, "2024-04-16T03:00:00Z", "Moon", 2, true)), 2, "half Moon");
        assertEquals(0, dark(shot(TORONTO, "2024-04-12T20:00:00Z", "Moon", 2, true)), 2, "crescent by day");
        // In a total eclipse the Sun lights none of what we see of the Moon, and Earth all of it, more than the sky does.
        double[] m = mean(shot(MEXICO, "2024-04-08T18:18:29Z", "Moon", 2, true), 0);
        double bare = mean(shot(MEXICO, "2024-04-08T18:18:29Z", "Moon", 2, false), 0)[1];
        assertTrue(m[1] > bare + 30 && m[1] < 130, "totality: " + m[1]);
    }

    /** How far the earthlit side of the disc, away from the Sun, stands out from the sky (green). */
    private static double dark(Shot s) {
        double sx = s.sunX - W / 2.0, sy = s.sunY - H / 2.0, d = Math.hypot(sx, sy), sum = 0;
        int n = 0;
        for (double x = -0.8; x <= 0.8; x += 0.02)
            for (double y = -0.8; y <= 0.8; y += 0.02) {
                if (x * x + y * y > 0.64 || x * sx + y * sy > -0.25 * d) continue;
                double py = H / 2.0 + y * s.r;
                sum += s.at(W / 2.0 + x * s.r, py, 1) - s.sky((int) py, 1);
                n++;
            }
        return sum / n;
    }

    /** The Moon beside the Sun can't be seen; on the Sun it is dark, until totality. */
    @Test
    void solarEclipse() {
        Shot s = shot(MEXICO, "2024-04-08T17:45:00Z", "Moon", 3, true);
        int bite = 0;
        for (int y = 0; y < H; y++)
            for (int x = 0; x < W; x++) {
                double dm = Math.hypot(x + 0.5 - W / 2.0, y + 0.5 - H / 2.0), ds = Math.hypot(x + 0.5 - s.sunX, y + 0.5 - s.sunY);
                if (dm < s.r - 1.5 && ds < s.sunR - 1.5) { bite++; assertTrue(s.at(x, y, 1) < 10, "the Moon on the Sun"); }
                if (dm < s.r && ds > s.sunR + 1.5) assertTrue(s.at(x, y, 1) > 200, "the Moon beside the Sun");
            }
        assertTrue(bite > 1000);
        // In totality the sky in front of the Moon is as bright as that far from the corona, and earthshine adds a little to it.
        Shot tot = shot(MEXICO, "2024-04-08T18:18:29Z", "Moon", 6, true);
        double[] m = mean(tot, 0);
        for (int c = 0; c < 3; c++)
            assertEquals(tot.at(8, H / 2.0, c) + 7, m[c], 10, "totality, channel " + c);
    }

    /** In a total lunar eclipse the Moon is a dim copper disc, and the sky darkens and fills with stars. */
    @Test
    void lunarEclipse() {
        Shot full = shot(MEXICO, "2025-03-14T03:30:00Z", "Moon", 2, true);
        double before = sv.bodyInfo("Moon", t)[4], limit = sv.limitMag(t), sky = full.sky(H / 2, 1);
        assertEquals(-12.63, before, 0.02, "not yet in the shadow");
        Shot tot = shot(MEXICO, "2025-03-14T06:58:00Z", "Moon", 2, true);
        double mag = sv.bodyInfo("Moon", t)[4];
        assertTrue(mag > -4 && mag < 0, "magnitude in totality " + mag);
        assertTrue(sv.limitMag(t) > limit + 1, "stars come out");
        assertTrue(tot.sky(H / 2, 1) < sky / 3, "the sky darkens");
        double[] m = mean(tot, 0), out = {tot.sky(H / 2, 0), tot.sky(H / 2, 1), tot.sky(H / 2, 2)};
        assertTrue(m[0] > 60 && m[0] < 170, "dim, not black: " + m[0]);
        assertTrue(m[0] > 1.3 * m[1] && m[1] > 1.3 * m[2] && m[2] > out[2] - 3, "copper: " + m[0] + ", " + m[1] + ", " + m[2]);
        // With no air in front it is the same Moon.
        double[] bare = mean(shot(MEXICO, "2025-03-14T06:58:00Z", "Moon", 2, false), 0);
        assertTrue(bare[0] > 60 && bare[0] < 170 && bare[0] > 1.3 * bare[1] && bare[1] > 1.3 * bare[2], "without air");
    }

    /** Halfway in, the part in the umbra is lost beside the part still in sunlight, which stays white. */
    @Test
    void partialLunarEclipse() {
        Shot s = shot(MEXICO, "2025-03-14T05:45:00Z", "Moon", 2, true);
        double[] lit = mean(s, -0.6), dark = mean(s, 0.6);
        for (int c = 0; c < 3; c++) {
            assertEquals(s.sky(H / 2, c), dark[c], 6, "in the umbra, channel " + c);
            assertTrue(lit[c] > dark[c] + 40, "in sunlight, channel " + c);
        }
        assertEquals(lit[0], lit[2], 20, "white");
    }

    /** Mean codes of a patch of the disc, {@code down} radii below its centre. */
    private static double[] mean(Shot s, double down) {
        double[] m = new double[3];
        int n = 0;
        for (double y = -0.25; y <= 0.25; y += 0.02)
            for (double x = -0.25; x <= 0.25; x += 0.02, n++)
                for (int c = 0; c < 3; c++) m[c] += s.at(W / 2.0 + x * s.r, H / 2.0 + (down + y) * s.r, c);
        for (int c = 0; c < 3; c++) m[c] /= n;
        return m;
    }

    /** With no air there is nothing in front of the Moon: a dark night side, hiding the stars. */
    @Test
    void withoutAirTheNightSideIsDark() {
        Shot s = shot(GREENWICH, "2000-02-02T10:36:07Z", "Moon", 2, false);
        for (double a = 0; a < 2 * Math.PI; a += 0.1)
            for (int c = 0; c < 3; c++) assertTrue(s.at(W / 2.0 + 0.5 * s.r * Math.cos(a), H / 2.0 + 0.5 * s.r * Math.sin(a), c) < 12);
    }
}
