import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Earth's shadow on the Moon in a lunar eclipse ({@link EarthShadow}): when it comes and how dark and red it is. */
class EarthShadowTest {

    private static final double AU_KM = 149_597_870.7;

    /** The Moon from Earth's centre, its direction, and Earth's shadow on it (or null), at sim time {@code t}. */
    private record Moon(double[] dir, EarthShadow shadow) {
        static Moon at(double t) {
            double[] S = SolarSystemSimulation.ephemerisStates(t), m = MoonEphemeris.geocentricEclipticAU(t);
            double[] km = new double[3], sun = new double[3], beta = new double[3], dir = new double[3];
            double n = Math.sqrt(m[0] * m[0] + m[1] * m[1] + m[2] * m[2]);
            for (int c = 0; c < 3; c++) {
                km[c] = m[c] * AU_KM;
                sun[c] = -S[12 + c] * AU_KM;
                beta[c] = S[15 + c] * AU_KM / 86_400 / 299_792.458;
                dir[c] = m[c] / n;
            }
            return new Moon(dir, EarthShadow.on(km, sun, beta, dir));
        }

        /** The light (luminance, 1 = full sunlight) on the darkest and the brightest point of the limb. */
        double[] limb() {
            double lo = 9, hi = 0, h = Math.hypot(dir[0], dir[1]);
            double[] r = {dir[1] / h, -dir[0] / h, 0}, l = new double[3];
            double[] q = {dir[1] * r[2] - dir[2] * r[1], dir[2] * r[0] - dir[0] * r[2], dir[0] * r[1] - dir[1] * r[0]};
            for (int i = 0; i < 360; i++) {
                double c = Math.cos(Math.toRadians(i)), s = Math.sin(Math.toRadians(i));
                shadow.at(c * r[0] + s * q[0], c * r[1] + s * q[1], c * r[2] + s * q[2], l);
                lo = Math.min(lo, GroundSky.lum(l));
                hi = Math.max(hi, GroundSky.lum(l));
            }
            return new double[]{lo, hi};
        }
    }

    /**
     * The umbra's edge passes a limb when the light there changes fastest, by ratio: how observers
     * time contacts. The first and last are at the limb deepest in the shadow, the second and
     * third (totality) at the one farthest out.
     */
    private static void contact(String published, boolean totality, double within) {
        double t = MoonLight.time(published), best = 0, at = 0;
        for (int d = -600; d <= 600; d += 10) {
            int k = totality ? 1 : 0;
            double s = Math.abs(Math.log(Moon.at(t + d + 45).limb()[k] / Moon.at(t + d - 45).limb()[k]));
            if (s > best) { best = s; at = d; }
        }
        assertEquals(0, at, within, published + ": seconds from the published time");
    }

    /** Contact times by F. Espenak (UT; the 2018 ones are given to the minute). */
    @Test
    void contactsComeOnTime() {
        contact("2025-03-14T05:09:33Z", false, 60);
        contact("2025-03-14T06:25:59Z", true, 60);
        contact("2025-03-14T07:31:23Z", true, 60);
        contact("2025-03-14T08:47:48Z", false, 60);
        contact("2018-07-27T18:24:00Z", false, 75);
        contact("2018-07-27T19:30:00Z", true, 75);
        contact("2018-07-27T21:13:00Z", true, 75);
        contact("2018-07-27T22:19:00Z", false, 75);
    }

    /** The penumbra's own contacts, 03:57 and 10:00 UT: no light is lost outside them, and some is within. */
    @Test
    void thePenumbraBeginsAndEndsOnTime() {
        for (String out : new String[]{"2025-03-14T03:54:00Z", "2025-03-14T10:03:30Z"}) assertNull(Moon.at(MoonLight.time(out)).shadow, out);
        for (String in : new String[]{"2025-03-14T04:01:00Z", "2025-03-14T09:56:30Z"}) {
            EarthShadow s = Moon.at(MoonLight.time(in)).shadow;
            assertNotNull(s, in);
            assertTrue(s.share > 0.99 && s.share < 1, in + ": " + s.share);
        }
    }

    /** The Moon fades without a jump into totality, where a ten-thousandth of its light is left, and it is red. */
    @Test
    void itFadesToRed() {
        double last = 1;
        for (int m = 0; m <= 175; m += 5) {
            Moon a = Moon.at(MoonLight.time("2025-03-14T04:03:00Z") + m * 60);
            assertTrue(a.shadow.share < last, m + " min");
            last = a.shadow.share;
        }
        assertTrue(last > 3e-5 && last < 3e-4, "light left " + last);
        double[] deep = Moon.at(MoonLight.time("2018-07-27T20:22:00Z")).shadow.mean;
        assertTrue(deep[0] > 3 * deep[1] && deep[1] > 5 * deep[2], "red " + deep[0] + ", " + deep[1] + ", " + deep[2]);
    }

    /** Other full Moons pass clear of the shadow, and a new Moon is on the other side of Earth. */
    @Test
    void otherwiseThereIsNoShadow() {
        for (String utc : new String[]{"2025-02-12T13:53:00Z", "2024-04-08T18:18:00Z", "2024-04-15T17:30:00Z"})
            assertNull(Moon.at(MoonLight.time(utc)).shadow, utc);
    }
}
