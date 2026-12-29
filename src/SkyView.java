import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import javax.imageio.ImageIO;
import javax.swing.*;

/**
 * "Sky from Earth": a planetarium view of the real sky from a place on Earth at the sim's
 * date and time, driven by the same ephemerides as the 3-D view.
 *
 * <p>Every position goes through the full reduction an observatory would use:
 * <ol>
 *   <li>geometric positions — planets, dwarf planets, comets and asteroids from the N-body
 *       integration, the Moon from ELP/MPP02, planetary moons from their fitted theories,
 *       stars from the Yale Bright Star Catalogue with proper motion;</li>
 *   <li>light-time (we see Jupiter where it was ~40 minutes ago) and annual aberration
 *       (Earth's 30 km/s orbital velocity tilts incoming light by up to 20″);</li>
 *   <li>topocentric parallax — from the observer's place on the Earth's surface, not its
 *       centre (it shifts the Moon by up to a degree, which is what makes eclipses local);</li>
 *   <li>precession and nutation to the true equator of date, then Earth rotation (Greenwich
 *       apparent sidereal time) to the local horizon; and</li>
 *   <li>atmospheric refraction, which lifts objects near the horizon by ~½°.</li>
 * </ol>
 * The Sun, Moon and planets are drawn as lit spheres at their true angular size and
 * orientation (IAU pole and prime meridian), so phases, the Moon's libration and the tilt
 * of Saturn's rings come out of the geometry. The sky is coloured by the Sun's altitude
 * (day, civil / nautical / astronomical twilight, night), stars dim by atmospheric extinction
 * toward the horizon, and the faintest visible star tracks the sky brightness.
 */
final class SkyView {

    /** What the planetarium needs from the simulation. */
    interface Host {
        double simTimeSec();
        void repaint();
        Component component();
        /** Set the sim clock to the current real time. */
        void goToNow();
    }

    private final Host host;

    // ---------------------------------------------------------------- observer & view state
    double latDeg = 51.4779, lonDeg = -0.0015;          // east-positive longitude
    String placeName = "Greenwich, UK";
    /** The observer's civil time zone (for showing local time); the computer's zone until a place sets one. */
    java.time.ZoneId zone = java.time.ZoneId.systemDefault();
    private double viewAz = Math.toRadians(180), viewAlt = Math.toRadians(25);   // looking south
    private double fovDeg = 100;
    private static final double FOV_MIN = 0.02, FOV_MAX = 200;

    /** Names beside the Sun, Moon and planets (a lesson step that labels them itself turns these off). */
    boolean showBodyNames = true;
    boolean showConstLines = true, showConstNames = true, showStarNames = true, showAltAzGrid = false,
            showEqGrid = false, showEcliptic = true, showGround = true, showAtmosphere = true;

    // ---- Lesson hooks (see LessonStudio): a lesson draws its own readouts over the sky ----
    /** While a lesson runs the sky's own HUD and info panel step aside for the lesson's. */
    boolean lessonMode;
    /**
     * Naked-eye limiting magnitude set by a lesson (light pollution), or NaN for the sky's own
     * value from the Sun's altitude and the Moon.
     */
    double limitOverride = Double.NaN;
    /**
     * Telescope aperture (mm) a lesson looks through, or NaN to let a narrow field stand in for
     * optical aid. A telescope of aperture D gathers (D / 7 mm)² times the light of a dark-adapted
     * pupil, so it reaches 5 log₁₀(D / 7 mm) magnitudes fainter.
     */
    double apertureMm = Double.NaN;
    /**
     * Density of the air a lesson observes through, relative to the sky's own (1). Extinction is
     * scattering by the air column, so it scales with the density; 0 is no air.
     */
    double airDensity = 1;
    /** Only stars whose B−V passes this test are drawn (a lesson's spectral-class filter); null = all. */
    java.util.function.DoublePredicate starFilter;
    /**
     * Keep celestial north up, as an equatorially mounted telescope does, instead of the zenith.
     * With the zenith up (an alt-az view) the field rotates as a target crosses the sky: a
     * tracked Saturn's rings would turn through tens of degrees in a night.
     */
    boolean northUp;

    /** Selected object (by name) for the info panel, or null. */
    private String selectedName;
    private double[] riseSet;           // {rise, transit, set} sim seconds (NaN = none) for the selection
    private String riseSetKey = "";
    private long riseSetNanos;

    private static final double DAY = 86_400.0;
    private static final double C_AUD = 299_792.458 * DAY / 149_597_870.7;   // light speed, AU/day
    private static final double AU_KM = 149_597_870.7;

    SkyView(Host host) {
        this.host = host;
        loadLocation();
        // Build the sky's scattering tables and load the star files while the view opens.
        Thread.ofVirtual().start(() -> { GroundSky.nightLuminance(); SkyLight.get(); });
    }

    // ---------------------------------------------------------------- per-frame geometry

    /** One solar-system object as seen from the observer this frame. */
    static final class Obj {
        String name, kind;
        int planet = -1, moonOf = -1, moon = -1;  // indices into the sim's tables
        double[] dir;          // apparent topocentric direction, ecliptic J2000 unit vector
        double distAU;         // observer distance
        double radiusKm;       // physical radius (0 = point)
        double mag;            // visual magnitude
        double phaseAngle;     // Sun–object–observer angle (rad)
        double[] sunDir;       // object → Sun unit vector (ecliptic J2000)
        EarthShadow shadow;    // Earth's shadow on the Moon in a lunar eclipse, else null
        double alt, az;        // apparent (refracted) altitude, azimuth (rad)
        int rgb;
        double sx, sy, rPx;    // screen placement this frame (rPx = disc radius, 0 if a point)
        boolean onScreen;
    }

    /** Frame state shared by the drawing passes. */
    private double[] H;                 // ecliptic-J2000 → local ENU (east, north, up), 3×3 row-major
    private double[] PC;                // ecliptic-J2000 → true equator of date
    private double[] beta;              // Earth velocity / c (aberration)
    private double[] obsEcl;            // observer's geocentric position (AU, ecliptic J2000)
    private double lst;                 // local apparent sidereal time (rad)
    private double sunAltDeg, sunAzRad, moonAltDeg, moonIllum;
    /** Fraction of the Sun's disc not covered by the Moon (1 = no eclipse, 0 = total). */
    private double sunVisible = 1;
    private double limitMag;
    private final List<Obj> objs = new ArrayList<>();
    private int W, Hh;
    private double cx, cy, scale;       // stereographic: screen = c + scale·k·(x, −y)
    private double[] camR, camU, camF;  // camera basis in ENU

    /** Sim time the frame state below was computed for. */
    private double frameT = Double.NaN;

    private void computeFrame(double t) {
        frameT = t;
        double tt = Astro.ttSeconds(t);
        double[] P = Astro.j2000ToTrueOfDate(tt);
        double ce = Math.cos(Astro.EPS_J2000), se = Math.sin(Astro.EPS_J2000);
        double[] C = {1, 0, 0, 0, ce, -se, 0, se, ce};          // ecliptic → equatorial J2000
        PC = Astro.mul(P, C);
        lst = Astro.gast(t) + Math.toRadians(lonDeg);
        double cl = Math.cos(lst), sl = Math.sin(lst);
        double phi = Math.toRadians(latDeg), cp = Math.cos(phi), sp = Math.sin(phi);
        double[] enu = {-sl, cl, 0, -sp * cl, -sp * sl, cp, cp * cl, cp * sl, sp};
        H = Astro.mul(enu, PC);

        // Observer's geocentric position on the WGS-84 ellipsoid (sea level), of date → J2000 ecliptic.
        double f = 1 / 298.257223563, u = Math.atan((1 - f) * Math.tan(phi));
        double rs = (1 - f) * Math.sin(u), rc = Math.cos(u), a = 6378.137 / AU_KM;
        double[] od = {a * rc * cl, a * rc * sl, a * rs};
        obsEcl = applyT(PC, od);

        double[] S = SolarSystemSimulation.ephemerisStates(t);
        double[] E = {S[12], S[13], S[14]};
        beta = new double[]{S[15] / C_AUD, S[16] / C_AUD, S[17] / C_AUD};

        objs.clear();
        // The Sun.
        Obj sun = new Obj();
        sun.name = "Sun"; sun.kind = "Star (G2V)"; sun.radiusKm = 695_700; sun.rgb = 0xFFF4E0;
        double[] gs = {-E[0] - obsEcl[0], -E[1] - obsEcl[1], -E[2] - obsEcl[2]};
        sun.distAU = norm(gs);
        sun.dir = aberrate(gs);
        sun.mag = -26.74 + 5 * Math.log10(sun.distAU);
        objs.add(sun);
        // The Moon (geocentric ELP/MPP02 → topocentric).
        double[] mg = MoonEphemeris.geocentricEclipticAU(t);
        Obj moon = new Obj();
        moon.name = "Moon"; moon.kind = "Moon"; moon.radiusKm = 1737.4; moon.rgb = 0xD8D4CC;
        moon.planet = 2; moon.moonOf = 2; moon.moon = 0;
        double[] gm = {mg[0] - obsEcl[0], mg[1] - obsEcl[1], mg[2] - obsEcl[2]};
        moon.distAU = norm(gm);
        moon.dir = unit(gm);
        double[] moonHelio = {E[0] + mg[0], E[1] + mg[1], E[2] + mg[2]};
        setPhase(moon, moonHelio);
        moon.mag = -12.73 + moonPhaseMag(moon.phaseAngle) + 5 * Math.log10(moon.distAU * AU_KM / 384_400.0);
        // In a lunar eclipse it fades by the light Earth's shadow takes from its disc.
        if (!probing) moon.shadow = EarthShadow.on(km(mg), new double[]{-E[0] * AU_KM, -E[1] * AU_KM, -E[2] * AU_KM}, beta, moon.dir);
        if (moon.shadow != null) moon.mag -= 2.5 * Math.log10(moon.shadow.share);
        objs.add(moon);

        // Planets, dwarf planets and their moons.
        int nb = NBodyEphemeris.N_BODIES;
        for (int i = 0; i < SolarSystemSimulation.bodyCount(); i++) {
            if (i == 2) continue;
            double[] p = {S[6 * i], S[6 * i + 1], S[6 * i + 2]};
            double[] v = {S[6 * i + 3], S[6 * i + 4], S[6 * i + 5]};
            double tau = norm(sub(p, E)) / C_AUD;                       // light-time (days)
            double[] pr = {p[0] - v[0] * tau, p[1] - v[1] * tau, p[2] - v[2] * tau};
            Obj o = new Obj();
            o.name = SolarSystemSimulation.bodyName(i);
            o.kind = i < 8 ? "Planet" : "Dwarf planet";
            o.planet = i;
            o.radiusKm = SolarSystemSimulation.bodyRadiusM(i) / 1000.0;
            o.rgb = PLANET_RGB[i];
            double[] g = {pr[0] - E[0] - obsEcl[0], pr[1] - E[1] - obsEcl[1], pr[2] - E[2] - obsEcl[2]};
            o.distAU = norm(g);
            o.dir = aberrate(g);
            setPhase(o, pr);
            o.mag = planetMagnitude(i, norm(pr), o.distAU, o.phaseAngle, o.dir);
            objs.add(o);
            // This planet's moons, at the same light-time.
            String[] mn = SolarSystemSimulation.MOON_NAMES[i];
            for (int m = 0; m < SatelliteEphemeris.count(i); m++) {
                double[] k = SatelliteEphemeris.positionKm(i, m, Astro.ttSeconds(t - tau * DAY));
                double[] q = {pr[0] + k[0] / AU_KM, pr[1] + k[1] / AU_KM, pr[2] + k[2] / AU_KM};
                Obj s = new Obj();
                s.name = mn[m]; s.kind = "Moon of " + o.name;
                s.planet = i; s.moonOf = i; s.moon = m;
                s.radiusKm = SolarSystemSimulation.moonRadiusM(i, m) / 1000.0;
                s.rgb = 0xCFC8BC;
                double[] gq = {q[0] - E[0] - obsEcl[0], q[1] - E[1] - obsEcl[1], q[2] - E[2] - obsEcl[2]};
                s.distAU = norm(gq);
                s.dir = aberrate(gq);
                setPhase(s, q);
                Double hMag = MOON_H.get(mn[m]);
                s.mag = (hMag == null ? 8 : hMag) + 5 * Math.log10(norm(q) * s.distAU);
                objs.add(s);
            }
        }
        // Comets and asteroids (integrated test particles).
        for (int k = NBodyEphemeris.N_MASSIVE; k < nb; k++) {
            String name = NBodyEphemeris.TEST[k - NBodyEphemeris.N_MASSIVE];
            double[] p = {S[6 * k], S[6 * k + 1], S[6 * k + 2]};
            double[] v = {S[6 * k + 3], S[6 * k + 4], S[6 * k + 5]};
            double tau = norm(sub(p, E)) / C_AUD;
            double[] pr = {p[0] - v[0] * tau, p[1] - v[1] * tau, p[2] - v[2] * tau};
            Obj o = new Obj();
            o.name = name;
            boolean comet = name.contains("/");
            o.kind = comet ? "Comet" : "Minor body";
            o.rgb = comet ? 0xBFEFFF : 0xD8D0B8;
            double[] g = {pr[0] - E[0] - obsEcl[0], pr[1] - E[1] - obsEcl[1], pr[2] - E[2] - obsEcl[2]};
            o.distAU = norm(g);
            o.dir = aberrate(g);
            setPhase(o, pr);
            double r = norm(pr);
            double[] ph = MINOR_PHOT.get(name);
            o.mag = comet ? ph[0] + 5 * Math.log10(o.distAU) + 2.5 * ph[1] * Math.log10(r)
                          : ph[0] + 5 * Math.log10(r * o.distAU) + 0.03 * Math.toDegrees(o.phaseAngle);
            objs.add(o);
        }
        for (Obj o : objs) {
            double[] h = Astro.apply(H, o.dir[0], o.dir[1], o.dir[2]);
            double altTrue = Math.asin(clamp(h[2]));
            o.alt = altTrue + refraction(altTrue);
            o.az = Math.atan2(h[0], h[1]);
        }
        sunAltDeg = Math.toDegrees(objs.get(0).alt);
        sunAzRad = objs.get(0).az;
        moonAltDeg = Math.toDegrees(objs.get(1).alt);
        moonIllum = (1 + Math.cos(objs.get(1).phaseAngle)) / 2;
        sunVisible = 1 - discOverlap(objs.get(0), objs.get(1));
        if (!probing) limitMag = limitingMagnitude();
    }

    /** Set while {@link #trueAltitude} borrows the frame pipeline for another time (no sky is computed then). */
    private boolean probing;

    /**
     * Fraction of body {@code a}'s disc hidden behind body {@code b} (circle–circle overlap
     * of their true angular discs) — the obscuration of a solar eclipse as seen from here.
     */
    private static double discOverlap(Obj a, Obj b) {
        double r1 = Math.asin(Math.min(1, a.radiusKm / (a.distAU * AU_KM)));
        double r2 = Math.asin(Math.min(1, b.radiusKm / (b.distAU * AU_KM)));
        double d = Math.acos(clamp(dot(a.dir, b.dir)));
        if (d >= r1 + r2) return 0;
        if (d <= Math.abs(r1 - r2)) return Math.min(1, (r2 * r2) / (r1 * r1));
        double c1 = Math.acos(clamp((d * d + r1 * r1 - r2 * r2) / (2 * d * r1)));
        double c2 = Math.acos(clamp((d * d + r2 * r2 - r1 * r1) / (2 * d * r2)));
        double k = Math.sqrt(Math.max(0, (-d + r1 + r2) * (d + r1 - r2) * (d - r1 + r2) * (d + r1 + r2)));
        return (r1 * r1 * c1 + r2 * r2 * c2 - 0.5 * k) / (Math.PI * r1 * r1);
    }

    private static double[] km(double[] au) { return new double[]{au[0] * AU_KM, au[1] * AU_KM, au[2] * AU_KM}; }

    /** Phase geometry: object → Sun direction and the Sun–object–observer angle. */
    private void setPhase(Obj o, double[] helio) {
        double r = norm(helio);
        o.sunDir = new double[]{-helio[0] / r, -helio[1] / r, -helio[2] / r};
        double c = -(o.dir[0] * o.sunDir[0] + o.dir[1] * o.sunDir[1] + o.dir[2] * o.sunDir[2]);   // (obj→obs)·(obj→sun)
        o.phaseAngle = Math.acos(clamp(c));
    }

    /** Annual aberration: apparent direction = normalize(u + v⊕/c). */
    private double[] aberrate(double[] g) {
        double n = norm(g);
        return unit(new double[]{g[0] / n + beta[0], g[1] / n + beta[1], g[2] / n + beta[2]});
    }

    /** Refraction (rad) to add to a true altitude — Saemundsson's formula, standard atmosphere. */
    static double refraction(double altTrue) {
        double h = Math.toDegrees(altTrue);
        if (h < -2) return 0;
        double rArcmin = 1.02 / Math.tan(Math.toRadians(h + 10.3 / (h + 5.11)));
        return Math.toRadians(Math.max(0, rArcmin) / 60.0);
    }

    /**
     * Faintest magnitude visible against the current sky, from its brightness: Crumey's (2014)
     * threshold for a point source, ~6.2 under a dark sky, through twilight to about −4 in
     * daylight; a bright Moon or an eclipse change the sky and so the limit. This is against the
     * sky as a whole (its hemisphere mean); each star is then held to the sky right behind it
     * ({@link #limitDelta}), so stars by a bright horizon go first. Narrow fields act like
     * optical aid (+~2.5 mag per 10× in field width), which lets the planets' fainter moons
     * appear when zoomed in.
     */
    private double limitingMagnitude() { return withOptics(skyLimit()); }

    /**
     * Dark adaptation for a lesson's dusk, in seconds of the scene's clock (0, the default: none).
     * The eye's limit follows a darkening sky this far behind, as the rods take over over several
     * minutes; a brightening sky is followed at once (the pupil closes in a second). Only the
     * sky's own limit adapts, not the gain of a narrow field or a telescope, so zooming in still
     * shows fainter stars at once.
     */
    double darkAdaptTau = 0;
    private double adaptedLimit = Double.NaN, adaptedAt = Double.NaN;

    /** The sky's limit {@code L} at scene time {@code t} as an adapting eye has it. */
    private double adaptLimit(double L, double t) {
        double dt = t - adaptedAt;
        if (!(darkAdaptTau > 0) || Double.isNaN(adaptedLimit) || !(dt >= 0) || dt > 2 * 3600 || L <= adaptedLimit) adaptedLimit = L;
        else adaptedLimit += (L - adaptedLimit) * -Math.expm1(-dt / darkAdaptTau);
        adaptedAt = t;
        return adaptedLimit;
    }

    /** The faintest magnitude the sky itself allows the naked eye: its brightness (GroundSky), or a lesson's light pollution. */
    private double skyLimit() {
        if (!Double.isNaN(limitOverride)) return limitOverride;
        return GroundSky.limitingMagnitude(Math.max(groundSky().hemisphere, SPACE_SKY));
    }

    /**
     * Luminance (I/F) of the sky with no air, the floor of the eye's background: starlight and
     * zodiacal light, ~23 V mag/arcsec² (Leinert et al. 1998).
     */
    private static final double SPACE_SKY = Math.pow(10, -0.4 * (23.0 - SkyLight.WHITE_MAG));

    // The sky's light for this frame (GroundSky), and the limit against it in each direction.
    private GroundSky.Sky gsky;
    private String gskyKey = "";
    private float[] limGrid;
    private double limRef, limDeltaMin, limDeltaMax, skyExposure;

    /** The sky lit by the Sun, the Moon and the airglow now (recomputed when they move). */
    private GroundSky.Sky groundSky() {
        Obj sun = objs.get(0), moon = objs.get(1);
        double[] sd = enuDir(sun.az, sun.alt), md = enuDir(moon.az, moon.alt);
        double sunIrr = Math.pow(10, -0.4 * (sun.mag + 26.74)), moonIrr = Math.pow(10, -0.4 * (moon.mag + 26.74));
        GroundSky.Eclipse e = new GroundSky.Eclipse(md, moon.distAU * AU_KM / GroundSky.R_KM, moon.radiusKm / GroundSky.R_KM,
                sd, Math.asin(Math.min(1, sun.radiusKm / (sun.distAU * AU_KM))));
        boolean ecl = e.near(0.2);
        String key = String.format("%.5f %.5f %.5f %.5f %.5f %.5f %.4g %.4g %b %b %s", sd[0], sd[1], sd[2], md[0], md[1], md[2],
                sunIrr, moonIrr, ecl, showAtmosphere, (float) airDensity);
        if (gsky == null || !key.equals(gskyKey)) {
            gskyKey = key;
            gsky = GroundSky.earth(airDensity).sky(sd, sunIrr, md, moonIrr, ecl ? e : null, showAtmosphere);
            int n = GroundSky.ALT_N * GroundSky.AZ_N;
            if (limGrid == null) limGrid = new float[n];
            double[] c = new double[3];
            limRef = GroundSky.limitingMagnitude(Math.max(gsky.hemisphere, SPACE_SKY));
            double lo = 0, hi = 0;
            for (int k = 0; k < n; k++) {
                for (int ch = 0; ch < 3; ch++) c[ch] = gsky.rad[3 * k + ch];
                double d = GroundSky.limitingMagnitude(Math.max(GroundSky.lum(c), SPACE_SKY)) - limRef;
                limGrid[k] = (float) d;
                lo = Math.min(lo, d); hi = Math.max(hi, d);
            }
            limDeltaMin = lo; limDeltaMax = hi;
            skyExposure = GroundSky.exposure(Math.max(gsky.hemisphere, SPACE_SKY));
        }
        return gsky;
    }

    /**
     * How much deeper (+) or shallower (−) than {@link #limitMag} the eye reaches toward ENU
     * direction {@code (east, north, up)}, from the sky's brightness there; 0 under a lesson's
     * fixed limit.
     */
    private double limitDelta(double east, double north, double up) {
        if (!Double.isNaN(limitOverride) || limGrid == null) return 0;
        double alt = Math.asin(Math.max(0, Math.min(1, up)));
        double y = Math.sqrt(alt / (Math.PI / 2)) * (GroundSky.ALT_N - 1);
        double x = Math.atan2(east, north) / (2 * Math.PI) * GroundSky.AZ_N;
        x -= Math.floor(x / GroundSky.AZ_N) * GroundSky.AZ_N;
        int j0 = Math.min((int) y, GroundSky.ALT_N - 2), i0 = Math.min((int) x, GroundSky.AZ_N - 1), i1 = (i0 + 1) % GroundSky.AZ_N;
        double fy = y - j0, fx = x - i0;
        int r0 = j0 * GroundSky.AZ_N, r1 = r0 + GroundSky.AZ_N;
        double top = limGrid[r0 + i0] + (limGrid[r0 + i1] - limGrid[r0 + i0]) * fx;
        double bot = limGrid[r1 + i0] + (limGrid[r1 + i1] - limGrid[r1 + i0]) * fx;
        return top + (bot - top) * fy;
    }

    /** The range of {@link #limitDelta} over the sky. */
    private double deltaMin() { return Double.isNaN(limitOverride) ? limDeltaMin : 0; }
    private double deltaMax() { return Double.isNaN(limitOverride) ? limDeltaMax : 0; }

    /** A naked-eye limit {@code L} with the gain of the telescope, or of a narrow field standing in for optical aid. */
    private double withOptics(double L) {
        if (!Double.isNaN(apertureMm)) return L + 5 * Math.log10(Math.max(1.0, apertureMm / 7.0));
        double optical = 2.5 * Math.log10(Math.max(1.0, 60.0 / fovDeg));
        return L + Math.min(optical, 9);
    }

    /**
     * The limiting magnitude that point sources are sized against. Through a lesson's telescope the
     * real limit can reach magnitude 20, which would blow every catalogue star up into a maximal glare
     * disc; the telescope shows fainter things, but bright stars should not balloon on screen. So
     * sprites are sized against at most magnitude 7.5, while visibility still uses the real limit.
     */
    private double spriteLimit() { return Double.isNaN(apertureMm) ? limitMag : Math.min(limitMag, 7.5); }

    /** Extinction (mag) at apparent altitude {@code alt}: k·(X − 1) with Rozenberg's airmass, k ∝ air density. */
    private double extinction(double alt) {
        double s = Math.sin(Math.max(alt, -0.02));
        double X = 1.0 / (s + 0.025 * Math.exp(-11 * s));
        return 0.25 * airDensity * (X - 1);
    }

    // ---------------------------------------------------------------- projection

    private void setupProjection(int w, int h) {
        W = w; Hh = h; cx = w / 2.0; cy = h / 2.0;
        scale = (w / 2.0) / (2 * Math.tan(Math.toRadians(fovDeg) / 4));
        camF = enuDir(viewAz, viewAlt);
        camR = new double[]{Math.cos(viewAz), -Math.sin(viewAz), 0};
        if (northUp && PC != null) {
            // Celestial north (the true pole of date) in ENU; right = forward × up.
            double[] q = applyT(PC, new double[]{0, 0, 1});
            double[] pole = Astro.apply(H, q[0], q[1], q[2]);
            double[] r = cross(camF, pole);
            if (norm(r) > 1e-6) camR = unit(r);
        }
        camU = cross(camR, camF);
    }

    /** ENU unit vector for azimuth (from north through east) and altitude. */
    private static double[] enuDir(double az, double alt) {
        double ca = Math.cos(alt);
        return new double[]{Math.sin(az) * ca, Math.cos(az) * ca, Math.sin(alt)};
    }

    /** Stereographic screen position {x, y, k} of an ENU direction, or null if behind the viewer. */
    private double[] project(double[] v) {
        double x = dot(v, camR), y = dot(v, camU), z = dot(v, camF);
        if (z < -0.9) return null;
        double k = 2 / (1 + z);
        return new double[]{cx + scale * k * x, cy - scale * k * y, k};
    }

    /** ENU direction under a screen pixel (inverse stereographic). */
    private double[] unproject(double sx, double sy) {
        double X = (sx - cx) / scale, Y = (cy - sy) / scale, r2 = X * X + Y * Y, d = 4 + r2;
        double x = 4 * X / d, y = 4 * Y / d, z = (4 - r2) / d;
        return new double[]{x * camR[0] + y * camU[0] + z * camF[0],
                            x * camR[1] + y * camU[1] + z * camF[1],
                            x * camR[2] + y * camU[2] + z * camF[2]};
    }

    /** Apparent ENU direction (with refraction) of an ecliptic-J2000 direction. */
    private double[] eclToEnuApparent(double[] d) {
        double[] h = Astro.apply(H, d[0], d[1], d[2]);
        double alt = Math.asin(clamp(h[2]));
        double lift = refraction(alt);
        if (lift == 0) return h;
        double az = Math.atan2(h[0], h[1]);
        return enuDir(az, alt + lift);
    }

    // ---------------------------------------------------------------- painting

    void paint(Graphics2D g2, int w, int h) {
        double t = host.simTimeSec();
        computeFrame(t);
        if (darkAdaptTau > 0) limitMag = withOptics(adaptLimit(skyLimit(), t));
        else adaptedLimit = Double.NaN;
        setupProjection(w, h);
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        drawSkyBackground(g2, t);
        StarCatalog cat = StarCatalog.get();
        double darkness = clamp01((-sunAltDeg - 4) / 10);             // 0 by day, 1 once properly dark
        if (showAltAzGrid) drawAltAzGrid(g2);
        if (showEqGrid) drawEquatorialGrid(g2);
        if (showEcliptic) drawEcliptic(g2);
        if (cat != null && showConstLines) drawConstellationLines(g2, cat, darkness);
        if (cat != null) drawStars(g2, cat, t);
        if (cat != null && showConstNames) drawConstellationNames(g2, cat, darkness);
        drawSolarSystem(g2);
        if (showGround) {
            if (groundSeen) groundScaled.draw(g2, ground, bgDrawn);
            drawHorizonDecor(g2);
        }
        if (lessonMode) return;
        drawHud(g2, t);
        drawInfoPanel(g2, t);
    }

    // Cached sky / ground / Milky Way background.
    private BufferedImage bg, ground;
    private float[] bgCells, bgStars;
    private String bgKey = "";
    private boolean groundSeen;            // whether any ground is in the picture

    /**
     * The sky's light per pixel: sunlight and moonlight scattered by the air, and the airglow
     * ({@link GroundSky}), with the ground below the horizon lit by the same light. These are
     * worked out on cells of 4 × 4 pixels, at the cells' centres, and interpolated between
     * them in linear light. The eye's exposure follows the brightness of the whole sky
     * ({@link GroundSky#exposure}): fully dark-adapted on a moonless night, far less by day.
     *
     * <p>On that sky, the light of the stars too faint to see one by one: the Milky Way. It
     * is the 3-D view's ({@link SkyLight}), on the same photometric scale:
     * <ul>
     *   <li>the Gaia map of the stars fainter than Tycho-2's V = 10;</li>
     *   <li>the catalogue stars too faint to be drawn as points now ({@link #limitMag}), each
     *       one's light spread over the patch the eye pools it in. Zoom in and they leave the
     *       glow to become points: their light moves, it isn't added twice.</li>
     * </ul>
     * It is simply added to the sky's light, so it shows when the sky is dark enough beside it:
     * not by day, faintly in late twilight or under the Moon, fully on a moonless night. Air
     * dims it toward the horizon by the same extinction as the stars. Without the sky files it
     * falls back to the Milky Way's outline map.
     */
    private void drawSkyBackground(Graphics2D g2, double t) {
        if (W <= 0 || Hh <= 0) return;
        int bw = Math.max(1, W / 4), bh = Math.max(1, Hh / 4);
        double cw = W / (double) bw, ch = Hh / (double) bh;          // cell size (px)
        GroundSky.Sky gs = groundSky();
        // The eye's exposure for the starlight, in display value per S10; the Milky Way and the
        // faint stars are skipped when even its brightest parts (~2000 S10) would not show.
        double E = skyExposure, expo = SkyLight.S10 * E;
        boolean mw = expo * 2000 > 1e-3;
        String key = W + "x" + Hh + ":" + (float) viewAz + ":" + (float) viewAlt + ":" + (float) fovDeg
                + ":" + gskyKey + ":" + Math.round(Math.toDegrees(lst) * 20)
                + ":" + showGround + ":" + (float) latDeg + ":" + (float) lonDeg + ":" + northUp
                + (mw ? ":" + Math.round(limitMag * 20) + ":" + System.identityHashCode(starFilter) : "");
        if (!key.equals(bgKey) || bg == null) {
            bgKey = key;
            if (bg == null || bg.getWidth() != W || bg.getHeight() != Hh) bg = new BufferedImage(W, Hh, BufferedImage.TYPE_INT_RGB);
            ground = new BufferedImage(bw, bh, BufferedImage.TYPE_INT_ARGB);
            int[] gpx = new int[bw * bh];
            if (bgCells == null || bgCells.length != bw * bh * 3) bgCells = new float[bw * bh * 3];
            float[] cells = bgCells;
            StarCatalog cat = StarCatalog.get();
            SkyLight sky = mw && cat != null ? SkyLight.get() : null;
            double[] Ht = transpose(H);
            // The ground: an opaque overlay drawn over the sky layers (so constellation figures,
            // grids and set bodies vanish behind it), lit by the Sun, the Moon and the sky.
            // The eye's colour: the rods' grey at night, the cones' colour by day.
            float sat = (float) GroundSky.saturation(Math.max(gs.hemisphere, SPACE_SKY));
            double gl = GroundSky.lum(gs.ground);
            int groundRgb = 0xFF << 24;
            for (int c = 0; c < 3; c++)
                groundRgb |= clamp8(255 * LinearLight.toSrgb(Math.min(1, (gl + (gs.ground[c] - gl) * sat) * E))) << (16 - 8 * c);
            int groundArgb = groundRgb;
            double eyeRad = Math.toRadians(Math.sqrt(SkyLight.EYE_CELL_DEG2));
            float[] stars = null, air = null;
            if (sky != null) {
                // The air's transmission against sin(altitude).
                air = new float[1025];
                for (int i = 0; i < air.length; i++)
                    air[i] = (float) Math.pow(10, -0.4 * extinction(Math.asin(-1 + 2.0 * i / (air.length - 1))));
                if (bgStars == null || bgStars.length != W * Hh * 3) bgStars = new float[W * Hh * 3];
                else java.util.Arrays.fill(bgStars, 0f);
                stars = bgStars;
                poolFaintStars(sky, cat, t, stars, expo, eyeRad, sat, air);
            }
            float[] airT = air;
            double outline = Math.min(1, expo / (SkyLight.S10 * Math.pow(2, SkyLight.EYE_EV)));
            java.util.stream.IntStream.range(0, bh).parallel().forEach(y -> {
                double[] s = new double[3], sk = new double[3];
                for (int x = 0; x < bw; x++) {
                    double px = (x + 0.5) * cw, py = (y + 0.5) * ch;
                    double[] v = unproject(px, py);
                    double up = v[2];
                    if (showGround) gpx[y * bw + x] = up < 0 ? groundArgb : 0;
                    airLight(gs, v, sat, sk);
                    int o = (y * bw + x) * 3;
                    for (int c = 0; c < 3; c++) cells[o + c] = (float) sk[c];
                    if (sky != null) {
                        // ENU → ecliptic J2000 (approx. of date) → equatorial; the cell's width in
                        // angle (stereographic: scale·k pixels per radian), but no finer than the eye.
                        double[] e = Astro.apply(Ht, v[0], v[1], v[2]);
                        double[] q = Astro.eclToEq(e[0], e[1], e[2]);
                        double kk = 2 / (1 + dot(v, camF));
                        sky.sample(q[0], q[1], q[2], Math.max(eyeRad, cw / (scale * kk)), s);
                        double tr = airT[(int) Math.round((Math.max(-1, Math.min(1, up)) + 1) / 2 * (airT.length - 1))];
                        double lum = 0.2126 * s[0] + 0.7152 * s[1] + 0.0722 * s[2];
                        for (int c = 0; c < 3; c++) cells[o + c] += (float) ((lum + (s[c] - lum) * sat) * expo * tr);
                    } else if (mw && cat != null) {     // the outline map, as a fallback
                        double[] e = Astro.apply(Ht, v[0], v[1], v[2]);
                        double[] q = Astro.eclToEq(e[0], e[1], e[2]);
                        double m = cat.milkyWay(q[0], q[1], q[2]) * outline * (0.35 + 0.65 * Math.min(1, Math.max(0, up) * 4));
                        cells[o] += (float) (0.03 * m); cells[o + 1] += (float) (0.035 * m); cells[o + 2] += (float) (0.05 * m);
                    }
                }
            });
            interpolateCells(cells, bw, bh, cw, ch, stars);
            ground.setRGB(0, 0, bw, bh, gpx, 0, bw);
            bgDrawn++;
            groundSeen = java.util.Arrays.stream(gpx).anyMatch(p -> p != 0);
        }
        bgScaled.draw(g2, bg, bgDrawn);                       // on a HiDPI screen it is scaled up
    }

    private final Scaled bgScaled = new Scaled(), groundScaled = new Scaled();
    private int bgDrawn;                   // counts the backgrounds made

    /** A W × H layer at the screen's own resolution: scaled once per change, in bands side by side. */
    private final class Scaled {
        private BufferedImage img;
        private int version = -1;
        private double sx, sy, ox, oy;
        /** Bands of rows the picture is scaled in, and what each holds: a mixture, nothing, or one opaque colour. */
        private static final int BANDS = 16, MIXED = 0, EMPTY = 1, SOLID = 2;
        private final int[] holds = new int[BANDS];

        /** What rows [y0, y1) of {@code src} hold (a layer with alpha; others count as mixed). */
        private static int holds(BufferedImage src, int y0, int y1) {
            if (src.getType() != BufferedImage.TYPE_INT_ARGB) return MIXED;
            int w = src.getWidth();
            int[] px = ((java.awt.image.DataBufferInt) src.getRaster().getDataBuffer()).getData();
            int first = px[y0 * w];
            if (first != 0 && first >>> 24 != 255) return MIXED;
            for (int i = y0 * w; i < y1 * w; i++) if (px[i] != first) return MIXED;
            return first == 0 ? EMPTY : SOLID;
        }

        void draw(Graphics2D g2, BufferedImage src, int v) {
            java.awt.geom.AffineTransform at = g2.getTransform();
            double ax = at.getScaleX(), ay = at.getScaleY(), tx = at.getTranslateX(), ty = at.getTranslateY();
            boolean plain = at.getShearX() == 0 && at.getShearY() == 0 && ax > 0 && ay > 0;
            if (!plain || ax == 1 && ay == 1 && src.getWidth() == W) {
                Object old = g2.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g2.drawImage(src, 0, 0, W, Hh, null);
                if (old != null) g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, old);
                return;
            }
            // The screen pixels it can cover (the window can start part-way into one); those it doesn't stay clear.
            int x0 = (int) Math.ceil(tx - 0.5), y0 = (int) Math.ceil(ty - 0.5);
            int dw = Math.max(1, (int) Math.floor(tx + W * ax + 0.5) - x0), dh = Math.max(1, (int) Math.floor(ty + Hh * ay + 0.5) - y0);
            double fx = tx - x0, fy = ty - y0;
            if (img == null || img.getWidth() != dw || img.getHeight() != dh || version != v
                    || sx != ax || sy != ay || ox != fx || oy != fy) {
                if (img == null || img.getWidth() != dw || img.getHeight() != dh) img = new BufferedImage(dw, dh, BufferedImage.TYPE_INT_ARGB_PRE);
                version = v; sx = ax; sy = ay; ox = fx; oy = fy;
                double toSrc = src.getHeight() / (Hh * ay);
                java.util.stream.IntStream.range(0, BANDS).parallel().forEach(b -> {
                    int top = dh * b / BANDS, end = dh * (b + 1) / BANDS;
                    holds[b] = EMPTY;
                    if (end <= top) return;
                    // Above the horizon the ground's layer is empty and well below it one colour: nothing to scale.
                    int s0 = Math.max(0, Math.min(src.getHeight() - 1, (int) Math.floor((top - fy) * toSrc) - 2));
                    int s1 = Math.max(s0 + 1, Math.min(src.getHeight(), (int) Math.ceil((end - fy) * toSrc) + 2));
                    holds[b] = holds(src, s0, s1);
                    if (holds[b] == EMPTY) return;
                    if (holds[b] == SOLID) {
                        java.util.Arrays.fill(((java.awt.image.DataBufferInt) img.getRaster().getDataBuffer()).getData(), top * dw, end * dw, src.getRGB(0, s0));
                        return;
                    }
                    Graphics2D g = img.createGraphics();
                    g.clipRect(0, top, dw, end - top);
                    g.setComposite(java.awt.AlphaComposite.Clear);
                    g.fillRect(0, top, dw, end - top);
                    g.setComposite(java.awt.AlphaComposite.SrcOver);
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    g.translate(fx, fy);
                    g.scale(ax, ay);
                    g.drawImage(src, 0, 0, W, Hh, null);
                    g.dispose();
                });
            }
            g2.setTransform(java.awt.geom.AffineTransform.getTranslateInstance(0, 0));
            for (int b = 0; b < BANDS; ) {                          // each run of bands that hold something
                int from = b;
                while (b < BANDS && holds[b] != EMPTY) b++;
                int top = dh * from / BANDS, end = dh * b / BANDS;
                if (end > top) g2.drawImage(img, x0, y0 + top, x0 + dw, y0 + end, 0, top, dw, end, null);
                if (b == from) b++;
            }
            g2.setTransform(at);
        }
    }

    /** The faint stars of the last background, projected: pixel position, kernel half-width, RGB weight. */
    private float[] poolU, poolV, poolR, poolW;

    /**
     * Add the light of the stars fainter than the eye picks out now (more than a magnitude past
     * {@link #limitMag}, where {@link #drawStars} stops) to {@code out} (W × H, linear RGB): each
     * star's flux, dimmed by the air ({@code air}, against sin altitude), spread over the eye's
     * cell ({@link SkyLight#EYE_CELL_DEG2}, or a pixel if that is smaller) and seen at exposure
     * {@code expo} (linear value of 1 S10), with the colour the rods leave ({@code sat}). The
     * stars are projected in parallel, then added in one pass.
     */
    private void poolFaintStars(SkyLight sky, StarCatalog cat, double t, float[] out, double expo,
                                double eyeRad, float sat, float[] air) {
        // A star goes into the glow when it is more than a magnitude past the limit toward it.
        double faint = limitMag + 1;
        // Equatorial → camera (right, up, forward) and → ENU (east, north, up), through the
        // ecliptic and H.
        double[] E = new double[18];
        for (int k = 0; k < 3; k++) {
            double[] e = Astro.eqToEcl(k == 0 ? 1 : 0, k == 1 ? 1 : 0, k == 2 ? 1 : 0);
            double[] h = Astro.apply(H, e[0], e[1], e[2]);
            E[k] = dot(h, camR); E[3 + k] = dot(h, camU); E[6 + k] = dot(h, camF);
            E[9 + k] = h[2]; E[12 + k] = h[0]; E[15 + k] = h[1];
        }
        double years = t / (365.25 * DAY);
        int t0 = sky.tychoCountTo(faint + deltaMin()), nb = cat.n, total = nb + sky.tychoCount() - t0;
        if (poolU == null || poolU.length < total) {
            poolU = new float[total]; poolV = new float[total]; poolR = new float[total]; poolW = new float[3 * total];
        }
        float[] pu = poolU, pv = poolV, pr = poolR, pw = poolW;
        // Surface brightness of a flux of 1 (V = 10 star) on one pixel, per (pixels per radian)².
        double perPx = expo * Math.pow(Math.PI / 180, 2);
        int chunk = 8192, chunks = (total + chunk - 1) / chunk;
        int[] count = new int[chunks];
        java.util.stream.IntStream.range(0, chunks).parallel().forEach(c -> {
            float[] rgb = new float[3];
            double[] d = new double[3];
            int w = c * chunk;
            for (int idx = c * chunk, end = Math.min(total, idx + chunk); idx < end; idx++) {
                double x, y, z, bv, vm;
                if (idx < nb) {
                    vm = cat.vmag[idx];
                    if (vm <= faint + deltaMin()) continue;
                    bv = cat.bv[idx];
                    if (starFilter != null && !starFilter.test(bv)) continue;
                    double[] e = cat.directionAt(idx, years);
                    double[] q = Astro.eclToEq(e[0], e[1], e[2]);
                    x = q[0]; y = q[1]; z = q[2];
                    SkyLight.starColour(bv, rgb);
                    float f = (float) Math.pow(10, -0.4 * (cat.vmag[idx] - 10));
                    rgb[0] *= f; rgb[1] *= f; rgb[2] *= f;
                } else {
                    int i = t0 + idx - nb;
                    vm = sky.tycho(i, d);
                    if (starFilter != null && !starFilter.test(sky.tychoBV(i))) continue;
                    x = d[0]; y = d[1]; z = d[2];
                    sky.tychoFlux(i, rgb);
                }
                double cz = E[6] * x + E[7] * y + E[8] * z;
                if (cz < -0.9) continue;
                double pxPerRad = scale * 2 / (1 + cz);
                double u = cx + pxPerRad * (E[0] * x + E[1] * y + E[2] * z) - 0.5;   // pixel-centre coordinates
                double v = cy - pxPerRad * (E[3] * x + E[4] * y + E[5] * z) - 0.5;
                double r = Math.max(1, eyeRad * pxPerRad);                       // tent half-width: the eye's cell, or a pixel
                if (u < -r || v < -r || u > W - 1 + r || v > Hh - 1 + r) continue;
                double up = E[9] * x + E[10] * y + E[11] * z;
                if (vm - limitDelta(E[12] * x + E[13] * y + E[14] * z, E[15] * x + E[16] * y + E[17] * z, up) <= faint) continue;
                double k = perPx * pxPerRad * pxPerRad * air[(int) Math.round((Math.max(-1, Math.min(1, up)) + 1) / 2 * (air.length - 1))];
                float lum = 0.2126f * rgb[0] + 0.7152f * rgb[1] + 0.0722f * rgb[2];
                pu[w] = (float) u; pv[w] = (float) v; pr[w] = (float) r;
                for (int ch = 0; ch < 3; ch++) pw[3 * w + ch] = (float) (k * (lum + (rgb[ch] - lum) * sat));
                w++;
            }
            count[c] = w - c * chunk;
        });
        // Bands of rows side by side; within each, the stars in the same order as ever.
        int bands = 24;
        java.util.stream.IntStream.range(0, bands).parallel().forEach(b -> {
            int lo = Hh * b / bands, hi = Hh * (b + 1) / bands - 1;
            for (int c = 0; c < chunks; c++)
                for (int w = c * chunk, end = w + count[c]; w < end; w++)
                    if (pv[w] + pr[w] >= lo && pv[w] - pr[w] <= hi)
                        splat(out, lo, hi, pu[w], pv[w], pr[w], pw[3 * w], pw[3 * w + 1], pw[3 * w + 2]);
        });
    }

    /** Add a tent of half-width {@code r} px at pixel-centre coordinates (u, v), its weights summing to one, times (wr, wg, wb), on rows lo–hi. */
    private void splat(float[] out, int lo, int hi, double u, double v, double r, double wr, double wg, double wb) {
        int x0 = (int) Math.ceil(u - r), x1 = (int) Math.floor(u + r);
        int y0 = (int) Math.ceil(v - r), y1 = (int) Math.floor(v + r);
        double su = 0, sv = 0;
        for (int i = x0; i <= x1; i++) su += 1 - Math.abs(i - u) / r;
        for (int j = y0; j <= y1; j++) sv += 1 - Math.abs(j - v) / r;
        if (!(su > 0 && sv > 0)) return;
        double n = 1 / (su * sv);
        for (int j = Math.max(lo, y0), jEnd = Math.min(hi, y1); j <= jEnd; j++) {
            double wy = n * (1 - Math.abs(j - v) / r);
            for (int i = Math.max(0, x0), iEnd = Math.min(W - 1, x1); i <= iEnd; i++) {
                double w = wy * (1 - Math.abs(i - u) / r);
                int o = (j * W + i) * 3;
                out[o] += (float) (w * wr); out[o + 1] += (float) (w * wg); out[o + 2] += (float) (w * wb);
            }
        }
    }

    /** Linear display codes, in steps of 1/16 384 of full scale, to sRGB codes ×1024 (for the dither). */
    private static final int[] SRGB1024 = new int[(1 << 14) + 1];
    static {
        for (int i = 0; i < SRGB1024.length; i++)
            SRGB1024[i] = (int) Math.round(1024 * 255 * LinearLight.toSrgb(i / (double) (SRGB1024.length - 1)));
    }

    /**
     * Fill {@link #bg} from the cells (linear RGB at their centres): bilinear between them, as a
     * scaled image would be but in linear light, plus the faint stars' light ({@code stars}, per
     * pixel, or null), then to sRGB with a little noise so the night sky's few codes don't band.
     */
    private void interpolateCells(float[] cells, int bw, int bh, double cw, double ch, float[] stars) {
        int[] out = ((java.awt.image.DataBufferInt) bg.getRaster().getDataBuffer()).getData();
        int n = SRGB1024.length - 1;
        // Each column's two cells and weight (the same for every row).
        int[] col0 = new int[W], col1 = new int[W];
        float[] colF = new float[W];
        for (int X = 0; X < W; X++) {
            double u = Math.max(0, Math.min(bw - 1, (X + 0.5) / cw - 0.5));
            int i0 = Math.max(0, Math.min(bw - 2, (int) u));
            col0[X] = i0 * 3; col1[X] = Math.min(bw - 1, i0 + 1) * 3; colF[X] = (float) (u - i0);
        }
        java.util.stream.IntStream.range(0, Hh).parallel().forEach(Y -> {
            double v = Math.max(0, Math.min(bh - 1, (Y + 0.5) / ch - 0.5));
            int j0 = Math.max(0, Math.min(bh - 2, (int) v)), r0 = j0 * bw * 3, r1 = Math.min(bh - 1, j0 + 1) * bw * 3;
            float fy = (float) (v - j0);
            int row = Y * W;
            for (int X = 0; X < W; X++) {
                int a = r0 + col0[X], b = r0 + col1[X], c = r1 + col0[X], d = r1 + col1[X];
                float fx = colF[X];
                int hsh = noise(X, Y), p = 0;
                for (int k = 0; k < 3; k++) {
                    float top = cells[a + k] + (cells[b + k] - cells[a + k]) * fx;
                    float bot = cells[c + k] + (cells[d + k] - cells[c + k]) * fx;
                    float lin = top + (bot - top) * fy;
                    if (stars != null) lin += stars[(row + X) * 3 + k];
                    int code = lin <= 0 ? 0 : lin >= 1 ? 255 * 1024 : SRGB1024[(int) (lin * n + 0.5f)];
                    int q = (code + ((hsh >>> (10 * k)) & 1023)) >> 10;   // round with noise
                    p = p << 8 | Math.min(255, q);
                }
                out[row + X] = p;
            }
        });
    }

    /** Thirty random bits for pixel (X, Y): the dither's, ten for each channel. */
    private static int noise(int X, int Y) {
        int h = (X * 0x27d4eb2d) ^ (Y * 0x165667b1);
        h = (h ^ (h >>> 15)) * 0x2c1b3c6d;
        return h ^ (h >>> 12);
    }

    /** The air's own light toward ENU direction {@code v}, as the eye sees it now (linear display RGB), into {@code out}. */
    private void airLight(GroundSky.Sky gs, double[] v, double sat, double[] out) {
        gs.at(Math.asin(clamp(v[2])), Math.atan2(v[0], v[1]), out);
        double l = GroundSky.lum(out);
        for (int c = 0; c < 3; c++) out[c] = (l + (out[c] - l) * sat) * skyExposure;
    }

    private void drawStars(Graphics2D g2, StarCatalog cat, double t) {
        double years = t / (365.25 * DAY);
        boolean labels = showStarNames;
        Font f = g2.getFont().deriveFont(Font.PLAIN, 11f);
        g2.setFont(f);
        double labelLimit = Math.min(limitMag - 1.0, 1.6 + 2.5 * Math.log10(Math.max(1, 90 / fovDeg)));
        double faint = limitMag + 1 + deltaMax();
        // Stars well outside the picture are skipped before their exact apparent place is worked
        // out: `look` is the view's centre (ecliptic, then equatorial), `inView` the cosine of the
        // angle to its corner plus room for refraction (½°) and aberration (20″).
        double[] look = Astro.apply(transpose(H), camF[0], camF[1], camF[2]);
        double corner = 2 * Math.atan(Math.hypot(W / 2.0 + 10, Hh / 2.0 + 10) / (2 * scale)) + Math.toRadians(1.5);
        double inView = corner >= Math.PI ? -2 : Math.cos(corner);
        for (int i = 0; i < cat.n; i++) {
            if (cat.vmag[i] > faint) continue;
            if (starFilter != null && !starFilter.test(cat.bv[i])) continue;
            double[] d = cat.directionAt(i, years);
            if (dot(d, look) < inView) continue;
            d = aberrate(d);
            double[] v = eclToEnuApparent(d);
            if (showGround && v[2] < 0) continue;
            double[] s = project(v);
            if (s == null || s[0] < -10 || s[1] < -10 || s[0] > W + 10 || s[1] > Hh + 10) continue;
            // (held to the sky behind it: limitDelta shifts the star as the limit shifts there)
            double dl = limitDelta(v[0], v[1], v[2]);
            if (cat.vmag[i] - dl > limitMag + 1) continue;
            double m = cat.vmag[i] + extinction(Math.asin(clamp(v[2])));
            double[] sp = StarCatalog.pointSprite(m - dl, spriteLimit());
            if (sp[1] < 0.04) continue;
            int rgb = cat.rgb[i];
            double r = drawPointSource(g2, s[0], s[1], 0, sp, rgb);
            if (labels && m < labelLimit && !cat.displayName(i).isEmpty()
                    && (!cat.properName[i].isEmpty() || fovDeg < 25)) {
                g2.setColor(new Color(200, 215, 240, (int) (190 * Math.min(1, sp[1]))));
                g2.drawString(cat.displayName(i), (float) (s[0] + r + 3), (float) (s[1] - r - 1));
            }
        }
        // Past the catalogue's V ≈ 6.5 (zoomed in, or through a lesson's telescope), the Tycho-2
        // stars to V = 10 that the 3-D view's sky has too (SkyLight); fainter ones are in
        // the background's glow. They have no names here, and no proper motion.
        SkyLight sky = SkyLight.get();
        if (sky == null) return;
        double[] q = new double[3], lookEq = Astro.eclToEq(look[0], look[1], look[2]);
        for (int i = 0, n = sky.tychoCountTo(faint); i < n; i++) {
            double vm = sky.tycho(i, q);
            if (dot(q, lookEq) < inView) continue;
            double bv = sky.tychoBV(i);
            if (starFilter != null && !starFilter.test(bv)) continue;
            double[] v = eclToEnuApparent(aberrate(Astro.eqToEcl(q[0], q[1], q[2])));
            if (showGround && v[2] < 0) continue;
            double[] s = project(v);
            if (s == null || s[0] < -10 || s[1] < -10 || s[0] > W + 10 || s[1] > Hh + 10) continue;
            double dl = limitDelta(v[0], v[1], v[2]);
            if (vm - dl > limitMag + 1) continue;
            double[] sp = StarCatalog.pointSprite(vm - dl + extinction(Math.asin(clamp(v[2]))), spriteLimit());
            if (sp[1] < 0.04) continue;
            drawPointSource(g2, s[0], s[1], 0, sp, StarCatalog.bvToRgb(bv));
        }
    }

    private void drawConstellationLines(Graphics2D g2, StarCatalog cat, double darkness) {
        g2.setStroke(new BasicStroke(1f));
        g2.setColor(new Color(110, 150, 220, (int) (12 + 88 * darkness)));
        for (StarCatalog.Figure fig : cat.figures) {
            Path2D.Double p = new Path2D.Double();
            boolean pen = false;
            for (double[] d : fig.points()) {
                double[] v = eclToEnuApparent(d);
                double[] s = project(v);
                if (s == null) { pen = false; continue; }
                if (!pen) { p.moveTo(s[0], s[1]); pen = true; } else p.lineTo(s[0], s[1]);
            }
            g2.draw(p);
        }
    }

    private void drawConstellationNames(Graphics2D g2, StarCatalog cat, double darkness) {
        g2.setFont(g2.getFont().deriveFont(Font.PLAIN, fovDeg < 30 ? 13f : 11f));
        FontMetrics fm = g2.getFontMetrics();
        g2.setColor(new Color(150, 175, 225, (int) (18 + 132 * darkness)));
        for (StarCatalog.Label l : cat.labels) {
            double[] v = eclToEnuApparent(l.dir());
            if (showGround && v[2] < 0) continue;
            double[] s = project(v);
            if (s == null || s[0] < 0 || s[1] < 0 || s[0] > W || s[1] > Hh) continue;
            String txt = l.name().toUpperCase();
            g2.drawString(txt, (float) (s[0] - fm.stringWidth(txt) / 2.0), (float) s[1]);
        }
    }

    /** A great circle given as ecliptic-J2000 points, projected and stroked. */
    private void strokeCircle(Graphics2D g2, java.util.function.DoubleFunction<double[]> eclAt, int n) {
        Path2D.Double p = new Path2D.Double();
        boolean pen = false;
        double[] last = null;
        for (int k = 0; k <= n; k++) {
            double[] v = eclToEnuApparent(eclAt.apply(2 * Math.PI * k / n));
            double[] s = project(v);
            if (s == null || (last != null && Math.hypot(s[0] - last[0], s[1] - last[1]) > W)) { pen = false; last = s; continue; }
            if (!pen) { p.moveTo(s[0], s[1]); pen = true; } else p.lineTo(s[0], s[1]);
            last = s;
        }
        g2.draw(p);
    }

    private void drawEcliptic(Graphics2D g2) {
        g2.setStroke(new BasicStroke(1.1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{6f, 5f}, 0f));
        g2.setColor(new Color(235, 200, 90, 120));
        strokeCircle(g2, a -> new double[]{Math.cos(a), Math.sin(a), 0}, 360);
    }

    private void drawEquatorialGrid(Graphics2D g2) {
        g2.setStroke(new BasicStroke(0.8f));
        g2.setColor(new Color(120, 200, 170, 70));
        double[] Pt = transpose(PC);                       // of-date equatorial → ecliptic J2000
        for (int decDeg = -75; decDeg <= 75; decDeg += 15) {
            double dc = Math.toRadians(decDeg);
            strokeCircle(g2, a -> Astro.apply(Pt, Math.cos(dc) * Math.cos(a), Math.cos(dc) * Math.sin(a), Math.sin(dc)), 180);
        }
        for (int h = 0; h < 24; h += 2) {
            double ra = Math.toRadians(h * 15);
            strokeCircle(g2, a -> Astro.apply(Pt, Math.cos(a) * Math.cos(ra), Math.cos(a) * Math.sin(ra), Math.sin(a)), 180);
        }
    }

    private void drawAltAzGrid(Graphics2D g2) {
        g2.setStroke(new BasicStroke(0.8f));
        g2.setColor(new Color(200, 150, 110, 70));
        for (int alt = 0; alt < 90; alt += 15) {
            Path2D.Double p = new Path2D.Double();
            boolean pen = false;
            for (int k = 0; k <= 360; k += 2) {
                double[] s = project(enuDir(Math.toRadians(k), Math.toRadians(alt)));
                if (s == null) { pen = false; continue; }
                if (!pen) { p.moveTo(s[0], s[1]); pen = true; } else p.lineTo(s[0], s[1]);
            }
            g2.draw(p);
        }
        for (int az = 0; az < 360; az += 30) {
            Path2D.Double p = new Path2D.Double();
            boolean pen = false;
            for (int k = 0; k <= 90; k += 2) {
                double[] s = project(enuDir(Math.toRadians(az), Math.toRadians(k)));
                if (s == null) { pen = false; continue; }
                if (!pen) { p.moveTo(s[0], s[1]); pen = true; } else p.lineTo(s[0], s[1]);
            }
            g2.draw(p);
        }
    }

    /** Horizon line and the cardinal / intercardinal points. */
    private void drawHorizonDecor(Graphics2D g2) {
        g2.setStroke(new BasicStroke(1.2f));
        g2.setColor(new Color(150, 170, 150, 140));
        Path2D.Double p = new Path2D.Double();
        boolean pen = false;
        for (int k = 0; k <= 720; k++) {
            double[] s = project(enuDir(Math.toRadians(k / 2.0), 0));
            if (s == null) { pen = false; continue; }
            if (!pen) { p.moveTo(s[0], s[1]); pen = true; } else p.lineTo(s[0], s[1]);
        }
        g2.draw(p);
        String[] names = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        g2.setFont(g2.getFont().deriveFont(Font.BOLD, 15f));
        FontMetrics fm = g2.getFontMetrics();
        for (int k = 0; k < 8; k++) {
            double[] s = project(enuDir(Math.toRadians(45 * k), 0));
            if (s == null || s[0] < 0 || s[0] > W || s[1] < 0 || s[1] > Hh) continue;
            g2.setColor(k % 2 == 0 ? new Color(255, 210, 120, 230) : new Color(220, 200, 160, 160));
            g2.drawString(names[k], (float) (s[0] - fm.stringWidth(names[k]) / 2.0), (float) (s[1] + fm.getAscent() + 4));
        }
    }

    // ---------------------------------------------------------------- the Sun, Moon and planets

    private void drawSolarSystem(Graphics2D g2) {
        // Farthest first, so a nearer body covers a farther one (the Moon over the Sun = an eclipse).
        List<Obj> order = new ArrayList<>(objs);
        order.sort(Comparator.comparingDouble((Obj o) -> o.distAU).reversed());
        double[] Ht = transpose(H);
        Font lf = g2.getFont().deriveFont(Font.BOLD, 12f);
        for (Obj o : order) {
            o.onScreen = false;
            double[] v = enuDir(o.az, o.alt);
            if (showGround && o.alt < -Math.asin(Math.min(1, o.radiusKm / (o.distAU * AU_KM)))) continue;
            double[] s = project(v);
            if (s == null) continue;
            double pxPerRad = scale * s[2];
            double angR = o.radiusKm > 0 ? Math.asin(Math.min(1, o.radiusKm / (o.distAU * AU_KM))) : 0;
            double rPx = angR * pxPerRad;
            o.sx = s[0]; o.sy = s[1]; o.rPx = rPx;
            if (s[0] < -rPx - 40 || s[1] < -rPx - 40 || s[0] > W + rPx + 40 || s[1] > Hh + rPx + 40) continue;
            // (held to the sky behind it, as the stars are: Venus goes before a nearby horizon glow)
            double m = o.mag + extinction(o.alt) - limitDelta(v[0], v[1], v[2]);
            boolean isSun = o.name.equals("Sun");
            int rgb = isSun ? o.rgb : throughAir(lightColour(o), v);
            if (!isSun && m > limitMag + 0.3 && rPx < 1.5) continue;
            if (o.moonOf >= 0 && !o.name.equals("Moon") && moonHiddenByParent(o)) continue;
            o.onScreen = true;
            // Local screen axes at the object (stereographic is conformal: one rotation + scale).
            double[][] axes = screenAxes(o.dir, Ht);
            if (isSun) drawSun(g2, s[0], s[1], Math.max(rPx, 2.5));
            else if (rPx >= 4 || (o.planet == 5 && o.moonOf < 0 && rPx >= 1.6)) {
                // Resolved disc (phases show from a few pixels up); glare from a bright small disc
                // lies over it, starting at the limb.
                drawSphere(g2, o, s[0], s[1], rPx, axes);
                if (rPx < 10) drawGlare(g2, s[0], s[1], rPx, StarCatalog.pointSprite(m, spriteLimit()), rgb, true);
            }
            else {
                double[] sp = StarCatalog.pointSprite(m, spriteLimit());
                drawPointSource(g2, s[0], s[1], rPx, new double[]{Math.max(sp[0], 1.0), Math.max(0.35, sp[1])}, rgb);
                if (o.kind.equals("Comet")) drawCometHint(g2, o, s, axes);
            }
            boolean label = showBodyNames && (o.moonOf < 0 || o.name.equals("Moon") || fovDeg < 3);
            if (label && (m < limitMag || isSun || rPx > 2)) {
                g2.setFont(lf);
                boolean sel = o.name.equals(selectedName);
                g2.setColor(sel ? new Color(255, 230, 140) : new Color(255, 220, 170, 220));
                double off = Math.max(rPx, 3) + 4;
                g2.drawString(o.name, (float) (s[0] + off), (float) (s[1] - off));
            }
            if (o.name.equals(selectedName)) {
                double rr = Math.max(rPx, 4) + 7;
                g2.setStroke(new BasicStroke(1.4f));
                g2.setColor(new Color(255, 225, 120, 200));
                g2.draw(new Ellipse2D.Double(s[0] - rr, s[1] - rr, 2 * rr, 2 * rr));
            }
        }
    }

    /** A body's colour as a point of light: the Moon's is that of the light Earth's shadow leaves it, as bright as before (its magnitude has the fading). */
    private static int lightColour(Obj o) {
        if (o.shadow == null) return o.rgb;
        double[] a = new double[3];
        double was = 0, is = 0;
        for (int c = 0; c < 3; c++) {
            double l = LinearLight.DECODE[(o.rgb >> (16 - 8 * c)) & 0xFF];
            a[c] = l * o.shadow.mean[c];
            was = Math.max(was, l);
            is = Math.max(is, a[c]);
        }
        int out = 0;
        for (int c = 0; c < 3; c++) out = out << 8 | LinearLight.toCode(a[c] * was / is);
        return out;
    }

    /**
     * The colour {@code rgb} with the light of the air in front of it (toward ENU {@code v}) added.
     * Painted over the sky with opacity a, it leaves sky + a × rgb: light added, never taken away.
     */
    private int throughAir(int rgb, double[] v) {
        if (!showAtmosphere) return rgb;
        GroundSky.Sky gs = groundSky();
        double[] a = new double[3];
        airLight(gs, v, GroundSky.saturation(Math.max(gs.hemisphere, SPACE_SKY)), a);
        int out = 0;
        for (int c = 0; c < 3; c++)
            out = out << 8 | LinearLight.toCode(LinearLight.DECODE[(rgb >> (16 - 8 * c)) & 0xFF] + a[c]);
        return out;
    }

    /** Largest solid core (px) a point source is drawn with; brighter light goes into glare. */
    private static final double MAX_CORE_PX = 2.2;

    /**
     * A source too small to resolve: a compact core — never bigger than {@link #MAX_CORE_PX},
     * or than the body's true disc {@code truePx} plus a pixel — with the rest of its
     * brightness spread as glare that fades out, as an eye or camera spreads a bright point.
     * (A flat disc sized by brightness made a 1-px Moon look like an 18-px coin.) Returns the
     * drawn radius for label placement.
     */
    private double drawPointSource(Graphics2D g2, double x, double y, double truePx, double[] sp, int rgb) {
        double r = sp[0] * (fovDeg < 20 ? 1.15 : 1.0);
        int cr = (rgb >> 16) & 0xFF, cg = (rgb >> 8) & 0xFF, cb = rgb & 0xFF;
        if (r < 0.9) {
            g2.setColor(new Color(cr, cg, cb, (int) (255 * sp[1])));
            g2.fill(new Rectangle2D.Double(x - 0.6, y - 0.6, 1.2, 1.2));
            return r;
        }
        double core = Math.min(r, Math.max(MAX_CORE_PX, truePx + 1));
        if (r > core) drawGlare(g2, x, y, core, sp, rgb);
        g2.setColor(new Color(cr, cg, cb, (int) (255 * sp[1])));
        g2.fill(new Ellipse2D.Double(x - core, y - core, 2 * core, 2 * core));
        return core;
    }

    /** Glare around a bright point or small disc: brightest at the core, falling off smoothly. */
    private void drawGlare(Graphics2D g2, double x, double y, double core, double[] sp, int rgb) {
        drawGlare(g2, x, y, core, sp, rgb, false);
    }

    /** {@code outsideOnly}: leave the disc itself clear (glare drawn over a resolved sphere). */
    private void drawGlare(Graphics2D g2, double x, double y, double core, double[] sp, int rgb, boolean outsideOnly) {
        double gr = Math.max(core * 2.5, sp[0] * 2.4);
        float in = (float) Math.min(0.9, core / gr);
        int c = rgb & 0xFFFFFF;
        int a0 = (int) ((outsideOnly ? 110 : 170) * sp[1]);
        Color centre = outsideOnly ? new Color(c, true) : new Color(c | a0 << 24, true);
        g2.setPaint(new RadialGradientPaint((float) x, (float) y, (float) gr, new float[]{0f, in, Math.min(0.99f, in + 0.25f), 1f},
                new Color[]{centre, new Color(c | (a0 * 3 / 4) << 24, true),
                            new Color(c | (a0 / 5) << 24, true), new Color(c, true)}));
        g2.fill(new Ellipse2D.Double(x - gr, y - gr, 2 * gr, 2 * gr));
    }

    /** A planetary moon behind its planet's disc (occultation) is not visible. */
    private boolean moonHiddenByParent(Obj o) {
        for (Obj p : objs) {
            if (p.planet != o.moonOf || p.moonOf >= 0) continue;
            double sep = Math.acos(clamp(dot(p.dir, o.dir)));
            double pr = Math.asin(Math.min(1, p.radiusKm / (p.distAU * AU_KM)));
            return o.distAU > p.distAU && sep < pr;
        }
        return false;
    }

    /**
     * Ecliptic-J2000 tangent vectors that map to screen-right and screen-up at the direction
     * {@code d}, found by projecting a small step — exact for the conformal stereographic map.
     */
    private double[][] screenAxes(double[] d, double[] Ht) {
        double[] a = unit(cross(Math.abs(d[2]) < 0.9 ? new double[]{0, 0, 1} : new double[]{1, 0, 0}, d));
        double[] b = cross(d, a);
        double eps = 1e-6;
        double[] s0 = project(eclToEnuApparent(d));
        double[] sa = project(eclToEnuApparent(unit(new double[]{d[0] + eps * a[0], d[1] + eps * a[1], d[2] + eps * a[2]})));
        double[] sb = project(eclToEnuApparent(unit(new double[]{d[0] + eps * b[0], d[1] + eps * b[1], d[2] + eps * b[2]})));
        if (s0 == null || sa == null || sb == null) return new double[][]{a, b};
        // Screen displacements (y up) of a step along a and along b. The sky seen from inside the
        // celestial sphere is mirrored, so b need not lie 90° anticlockwise of a on screen: solve
        // the 2×2 map exactly for the tangent vectors that land on screen-right and screen-up.
        double ax = sa[0] - s0[0], ay = -(sa[1] - s0[1]), bx = sb[0] - s0[0], by = -(sb[1] - s0[1]);
        double det = ax * by - bx * ay;
        if (Math.abs(det) < 1e-30) return new double[][]{a, b};
        // [ax bx; ay by]·(α, β) = (1, 0) for right and (0, 1) for up.
        double ra = by / det, rb = -ay / det, ua = -bx / det, ub = ax / det;
        double[] right = unit(new double[]{ra * a[0] + rb * b[0], ra * a[1] + rb * b[1], ra * a[2] + rb * b[2]});
        double[] up = unit(new double[]{ua * a[0] + ub * b[0], ua * a[1] + ub * b[1], ua * a[2] + ub * b[2]});
        return new double[][]{right, up};
    }

    /** The glow around the Sun: its radius (px) for a disc of {@code r} px, and its colours at the fractions {@link #GLOW_AT} of it. */
    private double glowRadius(double r) { return Math.max(r * 6, 60) * (showAtmosphere && sunAltDeg > -1 ? 1.6 : 1.0); }
    private static final float[] GLOW_AT = {0f, 0.15f, 0.45f, 1f};
    private Color[] glowColours() {
        int ga = (int) (210 * Math.sqrt(Math.max(0, sunVisible)));
        return new Color[]{new Color(255, 250, 230, ga), new Color(255, 240, 200, ga * 120 / 210),
                           new Color(255, 220, 160, ga * 35 / 210), new Color(255, 210, 150, 0)};
    }

    private void drawSun(Graphics2D g2, double x, double y, double r) {
        double vis = Math.max(0, sunVisible);
        if (vis < 0.01) {
            // Totality: the corona — normally drowned by the photosphere — becomes visible,
            // pearly and falling off steeply with distance from the limb.
            double cr = r * 4.2, k = 1 - vis / 0.01;
            float in = (float) (r / cr);
            g2.setPaint(new RadialGradientPaint((float) x, (float) y, (float) cr,
                    new float[]{0f, in * 0.98f, in, in + (1 - in) * 0.15f, in + (1 - in) * 0.45f, 1f},
                    new Color[]{new Color(240, 240, 255, 0), new Color(240, 240, 255, 0), new Color(245, 245, 255, (int) (235 * k)),
                                new Color(225, 230, 250, (int) (120 * k)), new Color(200, 210, 240, (int) (35 * k)), new Color(190, 200, 235, 0)}));
            g2.fill(new Ellipse2D.Double(x - cr, y - cr, 2 * cr, 2 * cr));
        }
        double glow = glowRadius(r);
        g2.setPaint(new RadialGradientPaint((float) x, (float) y, (float) glow, GLOW_AT, glowColours()));
        g2.fill(new Ellipse2D.Double(x - glow, y - glow, 2 * glow, 2 * glow));
        // Photosphere with limb darkening.
        g2.setPaint(new RadialGradientPaint((float) x, (float) y, (float) r,
                new float[]{0f, 0.7f, 1f},
                new Color[]{new Color(255, 255, 245), new Color(255, 244, 215), new Color(240, 190, 120)}));
        g2.fill(new Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r));
    }

    /** Short anti-sunward tail hint for a comet drawn as a point. */
    private void drawCometHint(Graphics2D g2, Obj o, double[] s, double[][] axes) {
        double len = 14;
        double dx = -dot(o.sunDir, axes[0]), dy = dot(o.sunDir, axes[1]);
        double n = Math.hypot(dx, dy);
        if (n < 1e-6) return;
        dx /= n; dy /= n;
        g2.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.setPaint(new GradientPaint((float) s[0], (float) s[1], new Color(190, 235, 255, 160),
                (float) (s[0] + dx * len), (float) (s[1] - dy * len), new Color(190, 235, 255, 0)));
        g2.draw(new java.awt.geom.Line2D.Double(s[0], s[1], s[0] + dx * len, s[1] - dy * len));
    }

    /**
     * A lit sphere at its true orientation: each disc pixel's surface normal is lit by the
     * real Sun direction (so phases are exact) and, where a texture exists, coloured by the
     * map at that point's body-fixed longitude/latitude from the IAU rotation model.
     *
     * <p>Saturn's rings are ray-traced in the same pass, exactly as the 3-D view does it: the
     * ring plane is normal to Saturn's real IAU pole, its radial colour and opacity come from
     * the same {@code saturn_ring.png} profile ({@link #RING_INNER}–{@link #RING_OUTER} Saturn
     * radii, the C ring through the A ring with the Cassini Division), and each pixel is
     * depth-composited against the globe — so the near side of the rings crosses in front of
     * the planet and the far side passes behind it. Saturn's shadow falls across the rings,
     * the rings' shadow falls on the globe, and when the Sun lights the face of the rings
     * turned away from us we see them dimly, by light filtering through.
     *
     * <p>In a lunar eclipse each point of the Moon has the light {@link EarthShadow} leaves it: red
     * and down to a hundred-thousandth of sunlight, too little for the picture's 8-bit codes, so it
     * is kept apart until the exposure is set ({@link #eclipseGain}).
     *
     * <p>Earth lights the rest of the Moon ({@link #earthlight}); that, too, is kept apart.
     *
     * <p>The air between us and the body dims it and adds its own light ({@link #seeThroughAir}).
     */
    private void drawSphere(Graphics2D g2, Obj o, double x, double y, double r, double[][] axes) {
        double[] right = axes[0], up = axes[1];
        double[] L = o.dir;                                   // observer → body
        double[] S = o.sunDir;
        double[] R = bodyRotation(o);                         // body-fixed → equatorial J2000, or null
        Tex tex = texture(o);
        int[] lut = (o.planet == 5 && o.moonOf < 0) ? ringLut() : null;
        double[] pole = lut != null ? SolarSystemSimulation.iauPoleEcliptic(5, host.simTimeSec()) : null;
        // Ring-plane geometry in the screen basis (planet radii): a view ray through (u, v) meets
        // the plane P·pole = 0 at depth zR (toward the observer) = (u R·p + v U·p) / (L·p).
        double rP = 0, uP = 0, lP = 0, sP = 0;
        boolean ringVisible = false, litFace = false;
        if (lut != null) {
            rP = dot(right, pole); uP = dot(up, pole); lP = dot(L, pole); sP = dot(S, pole);
            ringVisible = Math.abs(lP) > 1e-6;                // edge-on rings vanish
            litFace = Math.signum(sP) == Math.signum(-lP);    // Sun and observer on the same side
        }
        double half = lut != null ? RING_OUTER : 1.0;        // raster half-extent in planet radii
        int n = (int) Math.ceil(r * half) + 1;
        int size = Math.min(2 * n + 1, 2400);
        double scale = (size - 1) / 2.0 / (r * half) * r;    // px per planet radius (≈ r, capped)
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        // A small crescent is thinner than a pixel: draw it finer, and take the mean light of each pixel.
        int fine = showAtmosphere && o.shadow == null && o.phaseAngle > Math.PI / 2 && size < 100 ? 4 : 1;
        size *= fine;
        scale *= fine;
        int[] px = new int[size * size];
        float[] sunlight = o.shadow == null ? null : new float[size * size * 3];   // of full sunlight, at each pixel
        double[] sl = new double[3];
        boolean isMoon = o.name.equals("Moon");
        int[] ground = isMoon && showAtmosphere ? new int[size * size] : null;     // the map's colours, for earthshine
        double groundLum = 0;                                // their luminance, summed
        int groundN = 0;
        double ambient = isMoon && !showAtmosphere ? 0.025 : 0.0;   // with no air: a hint of earthshine
        // Exposure: the albedo map is dim grey, but the sunlit Moon against a night sky is about
        // the brightest thing a display can show — expose it up (channels clamp at white).
        double gain = isMoon ? 1.8 : 1.0;
        double c0 = (size - 1) / 2.0;
        // Ring brightness: the optically thick A/B rings stay bright on their sunlit face until
        // the Sun is within a few degrees of the ring plane (then fade to the crossing); the face
        // turned from the Sun shows only a faint glow of light filtering through.
        double sunElev = Math.min(1, Math.abs(sP) * 10);
        double light = 0;                                    // the sunlit pixels' light, summed
        double full2 = 0, left1 = 0, left2 = 0;              // its square; both again in Earth's shadow
        double ringLight = litFace ? 0.92 * Math.min(1, 0.1 + sunElev) : 0.25 * sunElev;
        for (int j = 0; j < size; j++) {
            double v = (c0 - j) / scale;
            for (int i = 0; i < size; i++) {
                double u = (i - c0) / scale;
                double q = u * u + v * v;
                // --- globe ---
                boolean sHit = q <= 1.0, sunlit = false;
                int sColor = 0, sAlpha = 0;
                double w = 0;
                if (sHit) {
                    w = Math.sqrt(1 - q);
                    // Outward normal (ecliptic J2000): screen right/up + toward the observer (−L).
                    double nx = u * right[0] + v * up[0] - w * L[0];
                    double ny = u * right[1] + v * up[1] - w * L[1];
                    double nz = u * right[2] + v * up[2] - w * L[2];
                    double lit = Math.max(0, nx * S[0] + ny * S[1] + nz * S[2]);
                    sunlit = lit > 0;
                    if (sunlight != null) {
                        o.shadow.at(nx, ny, nz, sl);
                        for (int c = 0; c < 3; c++) sunlight[(j * size + i) * 3 + c] = (float) sl[c];
                    }
                    double shade = Math.min(1, ambient + shade(lit, w)) * gain;
                    if (lut != null && lit > 0 && Math.abs(sP) > 1e-6) {
                        // Ring shadow: follow the ray toward the Sun to the ring plane.
                        double t = -(nx * pole[0] + ny * pole[1] + nz * pole[2]) / sP;
                        if (t > 0) {
                            double hx = nx + t * S[0], hy = ny + t * S[1], hz = nz + t * S[2];
                            int a = ringAlpha(lut, Math.sqrt(hx * hx + hy * hy + hz * hz));
                            shade *= 1.0 - (a / 255.0) * 0.8;
                        }
                    }
                    int base = o.rgb;
                    if (tex != null && R != null) {
                        double[] e = Astro.eclToEq(nx, ny, nz);
                        double bx = R[0] * e[0] + R[3] * e[1] + R[6] * e[2];   // Rᵀ·e
                        double by = R[1] * e[0] + R[4] * e[1] + R[7] * e[2];
                        double bz = R[2] * e[0] + R[5] * e[1] + R[8] * e[2];
                        double lon = Math.atan2(by, bx), lat = Math.asin(clamp(bz));
                        base = tex.sample(0.5 + lon / (2 * Math.PI), 0.5 - lat / Math.PI);
                    }
                    if (ground != null) {
                        ground[j * size + i] = 0xFF000000 | base;
                        for (int c = 0; c < 3; c++) groundLum += LUM[c] * LinearLight.DECODE[base >> (16 - 8 * c) & 0xFF];
                        groundN++;
                    }
                    double edge = Math.min(1, (1 - Math.sqrt(q)) * scale * 1.5 + 0.2);   // anti-aliased limb
                    sAlpha = (int) (255 * Math.min(1, edge));
                    sColor = (clamp8(((base >> 16) & 0xFF) * shade) << 16) | (clamp8(((base >> 8) & 0xFF) * shade) << 8)
                            | clamp8((base & 0xFF) * shade);
                }
                // --- rings ---
                int rColor = 0, rAlpha = 0;
                double zR = 0;
                if (ringVisible) {
                    zR = (u * rP + v * uP) / lP;
                    double hx = u * right[0] + v * up[0] - zR * L[0];
                    double hy = u * right[1] + v * up[1] - zR * L[1];
                    double hz = u * right[2] + v * up[2] - zR * L[2];
                    double rad2 = hx * hx + hy * hy + hz * hz, rad = Math.sqrt(rad2);
                    if (rad >= RING_INNER && rad <= RING_OUTER) {
                        int lc = lut[(int) ((rad - RING_INNER) / (RING_OUTER - RING_INNER) * (lut.length - 1))];
                        rAlpha = (lc >>> 24) & 0xFF;
                        if (rAlpha > 0) {
                            double rs = ringLight;
                            double b = hx * S[0] + hy * S[1] + hz * S[2];      // Saturn's shadow on the rings
                            if (b < 0 && b * b - (rad2 - 1) > 0) rs *= 0.12;
                            rColor = (clamp8(((lc >> 16) & 0xFF) * rs) << 16) | (clamp8(((lc >> 8) & 0xFF) * rs) << 8)
                                    | clamp8((lc & 0xFF) * rs);
                        }
                    }
                }
                // --- depth composite (zR and w both measure toward the observer) ---
                int out;
                if (sHit && (rAlpha == 0 || w >= zR)) out = (sAlpha << 24) | sColor;
                else if (sHit) {
                    int a = rAlpha;
                    int cr = (((rColor >> 16) & 0xFF) * a + ((sColor >> 16) & 0xFF) * (255 - a)) / 255;
                    int cg = (((rColor >> 8) & 0xFF) * a + ((sColor >> 8) & 0xFF) * (255 - a)) / 255;
                    int cb = ((rColor & 0xFF) * a + (sColor & 0xFF) * (255 - a)) / 255;
                    out = (sAlpha << 24) | (cr << 16) | (cg << 8) | cb;
                } else if (rAlpha > 0) out = (rAlpha << 24) | rColor;
                else continue;
                px[j * size + i] = out;
                if (sunlit || rAlpha > 0) light += (out >>> 24) / 255.0 * (0.2126 * LinearLight.DECODE[(out >> 16) & 0xFF]
                        + 0.7152 * LinearLight.DECODE[(out >> 8) & 0xFF] + 0.0722 * LinearLight.DECODE[out & 0xFF]);
                if (sunlight != null) {
                    double full = 0, now = 0;
                    for (int c = 0; c < 3; c++) {
                        double l = LUM[c] * LinearLight.DECODE[(out >> (16 - 8 * c)) & 0xFF];
                        full += l;
                        now += l * sunlight[(j * size + i) * 3 + c];
                    }
                    full2 += full * full;
                    left1 += now;
                    left2 += now * now;
                }
            }
        }
        double spread = 1;                                   // how much dimmer the crescent is for being spread over whole pixels
        if (fine > 1) {
            size /= fine;
            double sharp = brightness(px);
            px = shrink(px, size, fine);
            ground = shrink(ground, size, fine);
            double soft = brightness(px);
            if (soft > 0) spread = sharp / soft;
        }
        int left = (int) Math.round(x - (size - 1) / 2.0), top = (int) Math.round(y - (size - 1) / 2.0);
        // The pixels' mean I/F, from the magnitude: irradiance (Sun at 1 AU = 1) = Σ I/F · dΩ / π.
        double angR = Math.asin(Math.min(1, o.radiusKm / (o.distAU * AU_KM))), px1 = angR / scale;
        double irr = Math.pow(10, -0.4 * (o.mag + 26.74)), eye = crescentGain(o.phaseAngle) * spread;
        double[] earthlight = ground == null ? null : earthlight(o, angR, irr, groundLum / groundN);
        if (isMoon && o.phaseAngle > MOON_LAW_END)
            irr *= LinearLight.lambertPhase(o.phaseAngle) / LinearLight.lambertPhase(MOON_LAW_END) * Math.pow(10, 0.4 * (moonPhaseMag(o.phaseAngle) - moonPhaseMag(MOON_LAW_END)));
        if (sunlight != null) {
            irr /= o.shadow.share;                           // the picture is of the Moon in full sunlight
            eye *= eclipseGain(irr / (angR * angR), left2 / left1 / (full2 / light));
        }
        if (showAtmosphere) seeThroughAir(px, sunlight, ground, earthlight, size, left, top, o, light > 0 ? Math.PI * irr / (light * px1 * px1) : 0, eye);
        else if (sunlight != null) {
            for (int k = 0; k < px.length; k++) {
                int out = px[k] >>> 24;
                for (int c = 0; c < 3; c++) out = out << 8 | LinearLight.toCode(Math.min(1, eye * sunlight[3 * k + c] * LinearLight.DECODE[px[k] >> (16 - 8 * c) & 0xFF]));
                px[k] = out;
            }
        }
        img.setRGB(0, 0, size, size, px, 0, size);
        g2.drawImage(img, left, top, null);
    }

    /** The luminance of a picture's bright parts: its mean over the light that comes from them. */
    private static double brightness(int[] px) {
        double sum = 0, sum2 = 0;
        for (int p : px) {
            double l = 0;
            for (int c = 0; c < 3; c++) l += LUM[c] * LinearLight.DECODE[p >> (16 - 8 * c) & 0xFF];
            l *= (p >>> 24) / 255.0;
            sum += l;
            sum2 += l * l;
        }
        return sum > 0 ? sum2 / sum : 0;
    }

    /** An ARGB picture {@code by} times smaller, {@code size} pixels a side, each the mean light of those it covers. */
    private static int[] shrink(int[] px, int size, int by) {
        if (px == null) return null;
        int[] small = new int[size * size];
        for (int k = 0; k < small.length; k++) {
            double a = 0;
            double[] sum = new double[3];
            for (int m = 0; m < by * by; m++) {
                int p = px[(k / size * by + m / by) * size * by + k % size * by + m % by];
                a += p >>> 24;
                for (int c = 0; c < 3; c++) sum[c] += (p >>> 24) * LinearLight.DECODE[p >> (16 - 8 * c) & 0xFF];
            }
            if (a == 0) continue;
            small[k] = (int) (a / (by * by) + 0.5);
            for (int c = 0; c < 3; c++) small[k] = small[k] << 8 | LinearLight.toCode(sum[c] / a);
        }
        return small;
    }

    /**
     * How much more exposure a crescent's own needs than a half or full disc's, at phase angle
     * {@code g}. However thin it is, its brightest point shows as bright as a half disc's, unless
     * the sky's own exposure is lower.
     */
    private static double crescentGain(double g) {
        return g <= Math.PI / 2 ? 1 : LinearLight.toLinear(brightest(Math.PI / 2)) / LinearLight.toLinear(brightest(g));
    }

    /** The shade of the brightest point of a disc at phase angle {@code g}, a quarter turn or more: it lies {@code a} in from the limb, under a Sun π − g − a high. */
    private static double brightest(double g) {
        double max = 0;
        for (int k = 0; k < 64; k++) {
            double a = (Math.PI - g) * k / 64;
            max = Math.max(max, shade(Math.sin(Math.PI - g - a), Math.sin(a)));
        }
        return max;
    }

    /** The share of full brightness (sRGB-encoded) of a disc's point: {@code lit} the sine of the Sun's height there, {@code w} the observer's. */
    private static double shade(double lit, double w) { return lit * (0.6 + 0.4 * Math.pow(w, 0.3)); }

    /** What the Moon's magnitude loses from full to phase angle {@code g}: Allen's curve, as in {@link LinearLight}. */
    private static double moonPhaseMag(double g) { return 0.026 * Math.toDegrees(g) + 4e-9 * Math.pow(Math.toDegrees(g), 4); }

    /**
     * How far that law is used for the crescent's picture, 15° from new. Run on past it, it would
     * have the crescent's surface brighten without limit toward the new Moon; from there the light
     * goes out as that of a Lambert sphere does.
     */
    private static final double MOON_LAW_END = Math.toRadians(165);

    /**
     * The earthshine on the Moon's face as the eye sees it: display light (r, g, b) per unit of
     * its map's linear light, {@code mean} of which is the mean on the disc. Earth lights the Moon
     * from where we stand, as the Sun does the full Moon, so the whole disc has its geometric
     * albedo, by {@link MoonLight}'s earthlight: a ten-thousandth of sunlight at the most.
     *
     * <p>That is far too faint for the exposure of the sunlit part, but the eye adapts to each part
     * of what it sees. Here it is to the earthlit side itself and to the veil that the sunlit
     * part's light ({@code irr}, the Sun's at 1 AU being 1), scattered in the eye, lays over it:
     * 10/θ³ + 5/θ² cd/m² per lux, θ degrees away (CIE 146:2002), taken one lunar radius
     * ({@code angR}) away. So the old Moon shows in the new Moon's arms, and is lost by half Moon.
     */
    private double[] earthlight(Obj o, double angR, double irr, double mean) {
        double d = EARTH_KM / (o.distAU * AU_KM), e = MoonLight.MOON_ALBEDO * d * d * LinearLight.lambertPhase(Math.PI - o.phaseAngle);
        double th = Math.toDegrees(angR), veil = Math.PI * irr * (10 / (th * th * th) + 5 / (th * th));
        double k = e / mean * Math.min(skyExposure, GroundSky.exposure(e * GroundSky.lum(MoonLight.EARTH_ALBEDO) + veil));
        return new double[]{k * MoonLight.EARTH_ALBEDO[0], k * MoonLight.EARTH_ALBEDO[1], k * MoonLight.EARTH_ALBEDO[2]};
    }
    private static final double EARTH_KM = 6371.0084;

    /**
     * How much more exposure the eclipsed Moon's picture gets than the full Moon's: what the eye
     * gains in adapting from the full disc's luminance {@code y} (I/F) to {@code level} of it, by
     * the same law as for the sky ({@link GroundSky#exposure}). That makes up for most of the
     * fading but not all, so a Moon in the umbra, 1/10,000 as bright, still looks dim. The disc's
     * luminance is the mean over the light that comes from it, not over its area: the eye adapts
     * to what is left in sunlight, however thin, not to the shadow beside it.
     */
    private static double eclipseGain(double y, double level) { return GroundSky.exposure(y * level) / GroundSky.exposure(y); }
    private static final double[] LUM = {0.2126, 0.7152, 0.0722};

    /**
     * A body's picture as seen through the air: its light dimmed and reddened on the way, plus the
     * light the air in front of it scatters toward us, the same as in the sky beside it. So by day
     * the Moon's night side is as blue as the sky, and its sunlit side is that much brighter.
     *
     * <p>{@code px} (size × size, ARGB, sRGB-encoded, at ({@code left}, {@code top}) on the screen)
     * shows the body at an exposure of its own, which suits a sunlit disc; {@code perUnit} is the
     * radiance (I/F) one unit of its linear light stands for, so that the whole adds up to the
     * body's magnitude. It is shown at the sky's exposure when that is the lower one, by day. In
     * the dark the sky's would turn any planet into a white blot; the eye adapts to a bright disc
     * by itself, so there the picture's own exposure stays, dimmed near the horizon only as far as
     * the reddest light is. (A crescent is lit at a slant, so its surface is dimmer than a full
     * disc's, and an eclipsed Moon dimmer still, and the eye opens up more: by {@code eye}, from
     * {@link #crescentGain} and {@link #eclipseGain}.) The colours are those of the body overhead.
     * {@code sunlight} is the share of full sunlight on each pixel (r, g, b) in a lunar eclipse, or null.
     * The Moon's {@code ground} is its map's colour at each pixel, seen by {@link #earthlight}; else null.
     *
     * <p>The Sun's disc is drawn as through a dark filter, and so is what is in front of it: the
     * Moon stays dark there, as eclipse glasses show it, until totality, when the filter comes
     * off. Around the disc, the Sun's glow lies over the Moon as it does over the sky.
     */
    private void seeThroughAir(int[] px, float[] sunlight, int[] ground, double[] earthlight, int size, int left, int top, Obj o, double perUnit, double eye) {
        GroundSky.Sky gs = groundSky();
        GroundSky air = GroundSky.earth(airDensity);
        double[] T = new double[3], Tz = new double[3], none = new double[3];
        air.ray(enuDir(o.az, Math.max(0, o.alt)), null, null, none, T);
        air.ray(new double[]{0, 0, 1}, null, null, none, Tz);
        double most = Math.max(1e-30, Math.max(T[0] / Tz[0], Math.max(T[1] / Tz[1], T[2] / Tz[2])));
        float[][] body = new float[3][256], dark = new float[3][256];     // display light of each code of the picture, and of the ground by earthshine
        for (int c = 0; c < 3; c++) {
            double k = T[c] * Math.min(perUnit * skyExposure, eye / (Tz[c] * most));
            for (int i = 0; i < 256; i++) body[c][i] = (float) (k * LinearLight.DECODE[i]);
            if (ground != null) for (int i = 0; i < 256; i++) dark[c][i] = (float) (T[c] * earthlight[c] * LinearLight.DECODE[i]);
        }
        // The air's light, on a grid of a few pixels, interpolated between its points.
        int step = Math.max(4, (size + 63) / 64), n = (size - 1) / step + 2;
        double sat = GroundSky.saturation(Math.max(gs.hemisphere, SPACE_SKY));
        float[] grid = new float[n * n * 3];
        double[] a = new double[3];
        for (int j = 0; j < n; j++)
            for (int i = 0; i < n; i++) {
                airLight(gs, unproject(left + i * step + 0.5, top + j * step + 0.5), sat, a);
                for (int c = 0; c < 3; c++) grid[(j * n + i) * 3 + c] = (float) a[c];
            }
        // The Sun behind it, if it is on the screen.
        Obj sun = objs.get(0);
        double sunR = Math.max(sun.rPx, 2.5), glow = glowRadius(sunR);
        boolean bySun = sun.onScreen && o.distAU < sun.distAU
                && Math.hypot(left + size / 2.0 - sun.sx, top + size / 2.0 - sun.sy) < glow + size;
        Color[] glowC = glowColours();
        double filter = Math.min(1, sunVisible / 0.01);        // off as the corona comes out (drawSun)
        java.util.stream.IntStream.range(0, size).parallel().forEach(j -> {
            int j0 = j / step;
            float fy = (j - j0 * step) / (float) step;
            for (int i = 0; i < size; i++) {
                int p = px[j * size + i];
                if (p >>> 24 == 0) continue;
                int i0 = i / step, g = (j0 * n + i0) * 3, h = g + n * 3;
                float fx = (i - i0 * step) / (float) step;
                double clear = 1, glare = 0, f = 0;            // share seen without the filter; the glow's opacity
                int s = 0;
                if (bySun) {
                    double d = Math.hypot(left + i + 0.5 - sun.sx, top + j + 0.5 - sun.sy);
                    clear = 1 - filter * clamp01(sunR - d + 0.5);
                    if (d < glow) {
                        while (s < 2 && d / glow >= GLOW_AT[s + 1]) s++;
                        f = (d / glow - GLOW_AT[s]) / (GLOW_AT[s + 1] - GLOW_AT[s]);
                        glare = clear * (glowC[s].getAlpha() + f * (glowC[s + 1].getAlpha() - glowC[s].getAlpha())) / 255;
                    }
                }
                int out = p >>> 24, hsh = noise(left + i, top + j);
                for (int c = 0; c < 3; c++) {
                    float t0 = grid[g + c] + (grid[g + 3 + c] - grid[g + c]) * fx, t1 = grid[h + c] + (grid[h + 3 + c] - grid[h + c]) * fx;
                    float b = body[c][(p >> (16 - 8 * c)) & 0xFF];
                    if (sunlight != null) b *= sunlight[(j * size + i) * 3 + c];
                    if (ground != null) b += dark[c][ground[j * size + i] >> (16 - 8 * c) & 0xFF];
                    double lin = clear * (b + t0 + (t1 - t0) * fy);
                    double code = SRGB1024[(int) (Math.min(1, lin) * (SRGB1024.length - 1) + 0.5)];
                    if (glare > 0) {
                        int c0 = glowC[s].getRGB() >> (16 - 8 * c) & 0xFF, c1 = glowC[s + 1].getRGB() >> (16 - 8 * c) & 0xFF;
                        code += (1024 * (c0 + f * (c1 - c0)) - code) * glare;
                    }
                    out = out << 8 | Math.min(255, ((int) code + ((hsh >>> (10 * c)) & 1023)) >> 10);
                }
                px[j * size + i] = out;
            }
        });
    }

    /** Saturn's ring extent in planet radii — the span of {@code saturn_ring.png} (same as the 3-D view). */
    private static final double RING_INNER = 1.11, RING_OUTER = 2.27;
    private int[] ringLut;
    private boolean ringLutTried;

    /** Radial ARGB profile of the rings (inner → outer; alpha = optical depth), as the 3-D view loads it. */
    private int[] ringLut() {
        if (ringLut != null || ringLutTried) return ringLut;
        ringLutTried = true;
        try {
            BufferedImage im = ImageIO.read(Assets.file("textures/saturn_ring.png"));
            if (im != null) ringLut = im.getRGB(0, im.getHeight() / 2, im.getWidth(), 1, null, 0, im.getWidth());
        } catch (Exception ignored) { }
        return ringLut;
    }

    private static int ringAlpha(int[] lut, double rad) {
        if (rad < RING_INNER || rad > RING_OUTER) return 0;
        return (lut[(int) ((rad - RING_INNER) / (RING_OUTER - RING_INNER) * (lut.length - 1))] >>> 24) & 0xFF;
    }

    /**
     * Body-fixed → equatorial-J2000 rotation (IAU WGCCRE), for texturing: the planets from the
     * sim's IAU model, the Moon from the IAU lunar model including its main nutation-like terms.
     */
    private double[] bodyRotation(Obj o) {
        double t = host.simTimeSec();
        double a0, d0, W;
        if (o.name.equals("Moon")) {
            double d = Astro.ttSeconds(t) / DAY, T = d / 36525.0;
            double E1 = Math.toRadians(125.045 - 0.0529921 * d), E2 = Math.toRadians(250.089 - 0.1059842 * d);
            double E3 = Math.toRadians(260.008 + 13.0120009 * d), E4 = Math.toRadians(176.625 + 13.3407154 * d);
            a0 = 269.9949 + 0.0031 * T - 3.8787 * Math.sin(E1) - 0.1204 * Math.sin(E2) + 0.0700 * Math.sin(E3) - 0.0172 * Math.sin(E4);
            d0 = 66.5392 + 0.0130 * T + 1.5419 * Math.cos(E1) + 0.0239 * Math.cos(E2) - 0.0278 * Math.cos(E3) + 0.0068 * Math.cos(E4);
            W = 38.3213 + 13.17635815 * d - 1.4e-12 * d * d + 3.5610 * Math.sin(E1) + 0.1208 * Math.sin(E2)
                    - 0.0642 * Math.sin(E3) + 0.0158 * Math.sin(E4);
        } else if (o.moonOf < 0 && o.planet >= 0 && o.planet < 8) {
            double[] pole = SolarSystemSimulation.iauPoleEcliptic(o.planet, t);
            double[] pe = Astro.eclToEq(pole[0], pole[1], pole[2]);
            a0 = Math.toDegrees(Math.atan2(pe[1], pe[0]));
            d0 = Math.toDegrees(Math.asin(clamp(pe[2])));
            W = SolarSystemSimulation.iauPrimeMeridianDeg(o.planet, t);
        } else return null;
        // R = Rz(a0 + 90°) · Rx(90° − d0) · Rz(W), as active rotations.
        double[] rz1 = activeZ(Math.toRadians(a0 + 90)), rx = activeX(Math.toRadians(90 - d0)), rz2 = activeZ(Math.toRadians(W));
        return Astro.mul(rz1, Astro.mul(rx, rz2));
    }

    private static double[] activeZ(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[]{c, -s, 0, s, c, 0, 0, 0, 1}; }
    private static double[] activeX(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[]{1, 0, 0, 0, c, -s, 0, s, c}; }

    /** A small equirectangular texture (0° longitude at the centre, east to the right). */
    private static final class Tex {
        final int w, h; final int[] rgb;
        Tex(int w, int h, int[] rgb) { this.w = w; this.h = h; this.rgb = rgb; }
        int sample(double u, double v) {
            u -= Math.floor(u);
            int x = Math.min(w - 1, (int) (u * w)), y = Math.max(0, Math.min(h - 1, (int) (v * h)));
            return rgb[y * w + x];
        }
    }
    private final java.util.Map<String, Tex> textures = new java.util.HashMap<>();

    private Tex texture(Obj o) {
        String key = o.name.equals("Moon") ? "moon" : (o.moonOf < 0 && o.planet >= 0 && o.planet < 8 && o.planet != 2)
                ? o.name.toLowerCase() : null;
        if (key == null) return null;
        if (textures.containsKey(key)) return textures.get(key);
        Tex t = null;
        try {
            File f = Assets.file("textures/" + key + "_diffuse.jpg");
            if (f.isFile()) {
                BufferedImage src = ImageIO.read(f);
                int w = Math.min(1024, src.getWidth()), h = Math.max(1, w / 2);
                BufferedImage s = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = s.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(src, 0, 0, w, h, null);
                g.dispose();
                t = new Tex(w, h, Pixels.argb(s));
            }
        } catch (Exception ignored) { }
        textures.put(key, t);
        return t;
    }

    // ---------------------------------------------------------------- HUD & info

    private void drawHud(Graphics2D g2, double t) {
        Font f = g2.getFont().deriveFont(Font.PLAIN, 12f);
        g2.setFont(f);
        FontMetrics fm = g2.getFontMetrics();
        java.time.LocalDateTime dt = utc(t);
        double lstH = Math.toDegrees(wrap(lst)) / 15;
        String[] rows = {
                "SKY FROM EARTH",
                placeName,
                String.format("%.4f°%s  %.4f°%s", Math.abs(latDeg), latDeg >= 0 ? "N" : "S", Math.abs(lonDeg), lonDeg >= 0 ? "E" : "W"),
                localTime(t),
                dt == null ? "" : dt.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd  HH:mm:ss")) + " UTC",
                String.format("Local sidereal time %02d:%02d", (int) lstH, (int) ((lstH % 1) * 60)),
                String.format("Sun %+.1f°  •  %s", sunAltDeg, skyState()),
                String.format("Field %s  •  stars to mag %.1f", fovDeg >= 1 ? String.format("%.0f°", fovDeg) : String.format("%.1f′", fovDeg * 60), Math.min(limitMag, 6.5)),
        };
        int w = 0;
        for (String r : rows) w = Math.max(w, fm.stringWidth(r));
        int x = 14, y = 14, lh = fm.getHeight();
        g2.setColor(new Color(8, 14, 28, 190));
        g2.fillRoundRect(x, y, w + 24, lh * rows.length + 14, 12, 12);
        for (int k = 0; k < rows.length; k++) {
            g2.setColor(k == 0 ? new Color(255, 205, 110) : new Color(215, 228, 248));
            g2.setFont(k == 0 ? f.deriveFont(Font.BOLD) : f);
            g2.drawString(rows[k], x + 12, y + 7 + fm.getAscent() + k * lh);
        }
        String hint = "Drag to look around  •  Scroll to zoom  •  Click an object  •  L location  •  T now  •  C lines  •  N names  •  G/Q grids  •  Esc exit";
        g2.setFont(f);
        int hw = fm.stringWidth(hint) + 24;
        g2.setColor(new Color(8, 14, 28, 170));
        g2.fillRoundRect((W - hw) / 2, Hh - lh - 22, hw, lh + 10, 12, 12);
        g2.setColor(new Color(205, 220, 245));
        g2.drawString(hint, (W - hw) / 2 + 12, Hh - 17 - fm.getDescent());
    }

    /** The instant in the observer's own time zone, e.g. "2026-10-03  00:01:57 EDT (UTC−04:00)". */
    private String localTime(double t) {
        try {
            java.time.ZonedDateTime z = java.time.LocalDateTime.of(2000, 1, 1, 12, 0).toInstant(java.time.ZoneOffset.UTC)
                    .plusSeconds((long) Math.floor(t)).atZone(zone);
            String off = z.getOffset().getId().equals("Z") ? "UTC" : "UTC" + z.getOffset().getId().replace('-', '−');
            return z.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd  HH:mm:ss zzz")) + "  (" + off + ")";
        } catch (Exception e) { return ""; }
    }

    private String skyState() {
        double s = sunAltDeg;
        if (s > -0.833) return "day";
        if (s > -6) return "civil twilight";
        if (s > -12) return "nautical twilight";
        if (s > -18) return "astronomical twilight";
        return "night";
    }

    private void drawInfoPanel(Graphics2D g2, double t) {
        if (selectedName == null) return;
        Obj o = find(selectedName);
        if (o == null) { selectedName = null; return; }
        double[] tod = Astro.apply(PC, o.dir[0], o.dir[1], o.dir[2]);
        double ra = wrap(Math.atan2(tod[1], tod[0])), dec = Math.asin(clamp(tod[2]));
        String key = o.name + ":" + Math.floor(t / 1800) + ":" + latDeg + ":" + lonDeg;
        long now = System.nanoTime();
        // Recompute when the half-hour or the object changes — at most twice a second while
        // the clock races, since each search re-evaluates the sky ~170 times.
        if (!key.equals(riseSetKey) && (riseSet == null || !riseSetKey.startsWith(o.name + ":") || now - riseSetNanos > 500_000_000L)) {
            riseSetKey = key; riseSetNanos = now; riseSet = riseTransitSet(o.name, t);
        }
        List<String> rows = new ArrayList<>();
        rows.add(o.name);
        rows.add(o.kind);
        rows.add(String.format("Magnitude %.1f", o.mag));
        rows.add(String.format("Altitude %+.2f°   Azimuth %.2f°", Math.toDegrees(o.alt), Math.toDegrees(wrap(o.az))));
        rows.add(String.format("RA %s   Dec %s  (of date)", hms(ra), dms(dec)));
        rows.add(o.name.equals("Moon") || o.name.equals("Sun")
                ? String.format("Distance %,.0f km", o.distAU * AU_KM)
                : String.format("Distance %.4f AU  (light %s)", o.distAU, lightTime(o.distAU)));
        if (o.radiusKm > 0) {
            double ang = 2 * Math.toDegrees(Math.asin(Math.min(1, o.radiusKm / (o.distAU * AU_KM)))) * 3600;
            rows.add(ang >= 120 ? String.format("Apparent diameter %.1f′", ang / 60) : String.format("Apparent diameter %.1f″", ang));
        }
        if (!o.name.equals("Sun"))
            rows.add(String.format("Illuminated %.0f%%  (phase angle %.1f°)", 50 * (1 + Math.cos(o.phaseAngle)), Math.toDegrees(o.phaseAngle)));
        if (riseSet != null) {
            rows.add("Rise " + clock(riseSet[0]) + "   Transit " + clock(riseSet[1]) + "   Set " + clock(riseSet[2])
                    + "  " + zone.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()));
        }
        Font f = g2.getFont().deriveFont(Font.PLAIN, 12f);
        g2.setFont(f);
        FontMetrics fm = g2.getFontMetrics();
        int w = 0;
        for (String r : rows) w = Math.max(w, fm.stringWidth(r));
        int lh = fm.getHeight(), x = W - w - 38, y = 14;
        g2.setColor(new Color(8, 14, 28, 200));
        g2.fillRoundRect(x, y, w + 24, lh * rows.size() + 14, 12, 12);
        for (int k = 0; k < rows.size(); k++) {
            g2.setColor(k == 0 ? new Color(255, 215, 130) : new Color(215, 228, 248));
            g2.setFont(k == 0 ? f.deriveFont(Font.BOLD, 13f) : f);
            g2.drawString(rows.get(k), x + 12, y + 7 + fm.getAscent() + k * lh);
        }
    }

    /**
     * Rise, transit and set (sim seconds, NaN if none) of a named object within ±12 h of
     * {@code t}: altitude scanned every 10 minutes, then the horizon crossings (at −0.833° for
     * the Sun and Moon's upper limb with refraction, −0.567° for points) refined by bisection.
     */
    private double[] riseTransitSet(String name, double t) {
        double h0 = Math.toRadians(name.equals("Sun") ? -0.833 : name.equals("Moon") ? 0.125 : -0.567);
        double step = 600, t0 = t - 12 * 3600;
        int n = (int) (24 * 3600 / step);
        double[] alts = new double[n + 1];
        for (int k = 0; k <= n; k++) alts[k] = trueAltitude(name, t0 + k * step);
        double rise = Double.NaN, set = Double.NaN, transit = Double.NaN, best = -9;
        for (int k = 0; k < n; k++) {
            if (alts[k] > best) { best = alts[k]; transit = t0 + k * step; }
            boolean a = alts[k] >= h0, b = alts[k + 1] >= h0;
            if (a != b) {
                double lo = t0 + k * step, hi = lo + step;
                for (int it = 0; it < 12; it++) {
                    double mid = (lo + hi) / 2;
                    boolean m = trueAltitude(name, mid) >= h0;
                    if (m == a) lo = mid; else hi = mid;
                }
                if (!a && Double.isNaN(rise)) rise = lo;
                if (a && Double.isNaN(set)) set = lo;
            }
        }
        if (alts[n] > best) transit = t0 + n * step;
        return new double[]{rise, transit, set};
    }

    /** True (unrefracted) geocentric-ish altitude of a named object at time {@code t}. */
    private double trueAltitude(String name, double t) {
        // Reuse the full pipeline for one object without disturbing this frame's state.
        double[] sH = H, sPC = PC, sB = beta, sO = obsEcl;
        double sL = lst, sSun = sunAltDeg, sSunAz = sunAzRad, sMoon = moonAltDeg, sIll = moonIllum, sLim = limitMag;
        double sT = frameT, sVis = sunVisible;
        List<Obj> saved = new ArrayList<>(objs);
        probing = true;
        try { computeFrame(t); } finally { probing = false; }
        Obj o = find(name);
        double alt = o == null ? -1 : o.alt - refraction(o.alt);
        H = sH; PC = sPC; beta = sB; obsEcl = sO; lst = sL; sunAltDeg = sSun; sunAzRad = sSunAz;
        moonAltDeg = sMoon; moonIllum = sIll; limitMag = sLim; frameT = sT; sunVisible = sVis;
        objs.clear(); objs.addAll(saved);
        return alt;
    }

    private Obj find(String name) {
        for (Obj o : objs) if (o.name.equals(name)) return o;
        return null;
    }

    // ---------------------------------------------------------------- input

    void drag(int dx, int dy) {
        double radPerPx = 1.0 / Math.max(1, scale);
        viewAz = wrap(viewAz - dx * radPerPx);
        viewAlt = Math.max(Math.toRadians(-89.9), Math.min(Math.toRadians(89.9), viewAlt + dy * radPerPx));
        host.repaint();
    }

    void zoom(double wheel) {
        fovDeg = Math.max(FOV_MIN, Math.min(FOV_MAX, fovDeg * (wheel < 0 ? 1 / 1.15 : 1.15)));
        host.repaint();
    }

    /** Select the solar-system object or bright star nearest a click. */
    void click(int x, int y) {
        Obj best = null;
        double bestD = 14;
        for (Obj o : objs) {
            if (!o.onScreen) continue;
            double d = Math.hypot(o.sx - x, o.sy - y) - o.rPx;
            if (d < bestD) { bestD = d; best = o; }
        }
        selectedName = best == null ? null : best.name;
        riseSetKey = "";
        // Clicking an object you can see re-centres on it.
        if (best != null) {
            viewAz = best.az;
            viewAlt = best.alt;
        }
        host.repaint();
    }

    /**
     * Apparent (refracted) {altitude, azimuth} in degrees of a named solar-system object at
     * sim time {@code t} from the current location, or null if unknown. For tests / tooling.
     */
    double[] altAzDeg(String name, double t) {
        computeFrame(t);
        Obj o = find(name);
        return o == null ? null : new double[]{Math.toDegrees(o.alt), Math.toDegrees(wrap(o.az))};
    }

    /** Apparent (refracted) {altitude, azimuth} in degrees of BSC star {@code hr} at sim time {@code t}. */
    double[] starAltAzDeg(int hr, double t) {
        computeFrame(t);
        StarCatalog cat = StarCatalog.get();
        for (int i = 0; i < cat.n; i++) {
            if (cat.hr[i] != hr) continue;
            double[] v = eclToEnuApparent(aberrate(cat.directionAt(i, t / (365.25 * DAY))));
            return new double[]{Math.toDegrees(Math.asin(clamp(v[2]))), Math.toDegrees(wrap(Math.atan2(v[0], v[1])))};
        }
        return null;
    }

    void setFov(double deg) { fovDeg = Math.max(FOV_MIN, Math.min(FOV_MAX, deg)); }

    /** Point the view at an azimuth / altitude (degrees). */
    void look(double azDeg, double altDeg) { viewAz = Math.toRadians(azDeg); viewAlt = Math.toRadians(altDeg); }

    /** Point the view at a named object (Sun, Moon, a planet or moon). Returns false if unknown. */
    boolean lookAt(String name) {
        computeFrame(host.simTimeSec());
        for (Obj o : objs) {
            if (o.name.equalsIgnoreCase(name)) {
                viewAz = o.az; viewAlt = o.alt; selectedName = o.name; riseSetKey = "";
                host.repaint();
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- lesson API

    /** The view {azimuth°, altitude°, field°}. */
    double[] view() { return new double[]{Math.toDegrees(viewAz), Math.toDegrees(viewAlt), fovDeg}; }

    private void ensureFrame(double t) { if (t != frameT || H == null) computeFrame(t); }

    /** {@link #bodyInfo} without working out how faint a star the sky lets through: for searches over many times. */
    double[] quick(String name, double t) {
        probing = true;
        try { return bodyInfo(name, t); } finally { probing = false; }
    }

    /**
     * What the observer sees of a named Sun / Moon / planet / moon, or a bright star by its
     * proper name, at sim time {@code t}: {apparent altitude°, azimuth°, RA (h, of date),
     * Dec (°, of date), V magnitude, apparent diameter (″), distance (AU; NaN for a star),
     * B−V (NaN unless a star)}; null if unknown.
     */
    double[] bodyInfo(String name, double t) {
        ensureFrame(t);
        Obj o = find(name);
        if (o != null) {
            double[] tod = Astro.apply(PC, o.dir[0], o.dir[1], o.dir[2]);
            double ang = o.radiusKm > 0 ? 2 * Math.toDegrees(Math.asin(Math.min(1, o.radiusKm / (o.distAU * AU_KM)))) * 3600 : 0;
            return new double[]{Math.toDegrees(o.alt), Math.toDegrees(wrap(o.az)),
                    Math.toDegrees(wrap(Math.atan2(tod[1], tod[0]))) / 15, Math.toDegrees(Math.asin(clamp(tod[2]))),
                    o.mag, ang, o.distAU, Double.NaN};
        }
        StarCatalog cat = StarCatalog.get();
        if (cat == null) return null;
        for (int i = 0; i < cat.n; i++) {
            if (!cat.properName[i].equalsIgnoreCase(name)) continue;
            double[] d = aberrate(cat.directionAt(i, t / (365.25 * DAY)));
            double[] v = eclToEnuApparent(d);
            double[] tod = Astro.apply(PC, d[0], d[1], d[2]);
            return new double[]{Math.toDegrees(Math.asin(clamp(v[2]))), Math.toDegrees(wrap(Math.atan2(v[0], v[1]))),
                    Math.toDegrees(wrap(Math.atan2(tod[1], tod[0]))) / 15, Math.toDegrees(Math.asin(clamp(tod[2]))),
                    cat.vmag[i], 0, Double.NaN, cat.bv[i]};
        }
        return null;
    }

    /** Apparent ENU unit vector (east, north, up; refraction included) of a body or star, or null. */
    double[] enuOf(String name, double t) {
        double[] b = bodyInfo(name, t);
        return b == null ? null : enuDir(Math.toRadians(b[1]), Math.toRadians(b[0]));
    }

    /** Apparent ENU unit vector of an equatorial (of date) direction, refraction included. */
    double[] enuOfRaDec(double raHours, double decDeg, double t) {
        ensureFrame(t);
        double ra = Math.toRadians(raHours * 15), dec = Math.toRadians(decDeg);
        double[] e = {Math.cos(dec) * Math.cos(ra), Math.cos(dec) * Math.sin(ra), Math.sin(dec)};
        return eclToEnuApparent(applyT(PC, e));
    }

    /**
     * Screen position of an ENU direction (any length) as last painted:
     * {x, y, 1, pixels per radian there}; false when it is behind the viewer.
     */
    boolean projectEnu(double[] v, double[] out) {
        if (camF == null) return false;
        double[] s = project(unit(v));
        if (s == null) return false;
        out[0] = s[0]; out[1] = s[1]; out[2] = 1; out[3] = scale * s[2];
        return true;
    }

    /** Local apparent sidereal time (hours) at sim time {@code t}. */
    double lstHours(double t) { ensureFrame(t); return Math.toDegrees(wrap(lst)) / 15; }
    double limitMag(double t) { ensureFrame(t); limitMag = limitingMagnitude(); return limitMag; }
    double sunAltDeg(double t) { ensureFrame(t); return sunAltDeg; }
    /** Fraction of the Sun's disc hidden by the Moon (0 = none, 1 = total). */
    double eclipsed(double t) { ensureFrame(t); return 1 - sunVisible; }
    /** {rise, transit, set} (sim seconds, NaN = none) of a solar-system object within ±12 h of {@code t}. */
    double[] riseTransitSetOf(String name, double t) { ensureFrame(t); return riseTransitSet(name, t); }
    String localTimeOf(double t) { return localTime(t); }
    String clockOf(double t) { return clock(t); }

    // ---------------------------------------------------------------- AI assistant

    private static final String[] COMPASS = {"N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
            "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"};
    private static String compass(double azDeg) { return COMPASS[(int) Math.round(((azDeg % 360) + 360) % 360 / 22.5) % 16]; }

    /**
     * A plain-text description of the sky from the observer's place at sim time {@code t}, for the
     * AI assistant: place and time, the Sun and the state of the sky, the Moon, every planet, the
     * brightest stars above the horizon and, when {@code onScreen}, where the view points and
     * what is in it.
     */
    String aiDescribe(double t, boolean onScreen) {
        computeFrame(t);
        StringBuilder b = new StringBuilder(2048);
        b.append("Observer: ").append(placeName).append(String.format(" (latitude %.4f° %s, longitude %.4f° %s)",
                Math.abs(latDeg), latDeg >= 0 ? "N" : "S", Math.abs(lonDeg), lonDeg >= 0 ? "E" : "W")).append('\n');
        b.append("Local time: ").append(localTime(t)).append('\n');
        double lstH = Math.toDegrees(wrap(lst)) / 15;
        b.append(String.format("Local sidereal time: %02dh%02dm (RA on the meridian)%n", (int) lstH, (int) ((lstH % 1) * 60)));
        Obj sun = objs.get(0), moon = objs.get(1);
        b.append(String.format("Sun: altitude %+.1f°, azimuth %.0f° (%s); sky: %s; faintest stars visible about magnitude %.1f%n",
                sunAltDeg, Math.toDegrees(wrap(sun.az)), compass(Math.toDegrees(sun.az)), skyState(), Math.min(limitMag, 6.5)));
        if (sunVisible < 0.999) b.append(String.format("SOLAR ECLIPSE in progress: %.1f%% of the Sun is covered%n", 100 * (1 - sunVisible)));
        // Moon: illuminated fraction, and waxing / waning from its elongation east or west of the Sun.
        double ill = (1 + Math.cos(moon.phaseAngle)) / 2;
        double lamM = Math.atan2(moon.dir[1], moon.dir[0]), lamS = Math.atan2(sun.dir[1], sun.dir[0]);
        double el = Math.toDegrees(Math.IEEEremainder(lamM - lamS, 2 * Math.PI));
        String phase = ill < 0.03 ? "new" : ill > 0.97 ? "full" : (el > 0 ? "waxing " : "waning ")
                + (ill < 0.47 ? "crescent" : ill > 0.53 ? "gibbous" : "half (quarter)");
        b.append(String.format("Moon: %s, %.0f%% lit; altitude %+.1f°, azimuth %.0f° (%s)%s%n", phase, 100 * ill,
                Math.toDegrees(moon.alt), Math.toDegrees(wrap(moon.az)), compass(Math.toDegrees(moon.az)),
                moon.alt > 0 ? "" : " - below the horizon"));
        b.append("Planets (apparent position from here):\n");
        for (Obj o : objs) {
            if (o.planet < 0 || o.moonOf >= 0 || o.name.equals("Sun") || o.name.equals("Moon")) continue;
            if (o.planet > 8) continue;      // Ceres, Haumea, Eris: skip in the summary
            double[] tod = Astro.apply(PC, o.dir[0], o.dir[1], o.dir[2]);
            double ra = wrap(Math.atan2(tod[1], tod[0])), dec = Math.asin(clamp(tod[2]));
            double alt = Math.toDegrees(o.alt);
            b.append(String.format("  %-8s mag %+.1f  altitude %+5.1f°  azimuth %3.0f° (%-3s)  RA %s  Dec %s  %.2f AU%s%n",
                    o.name, o.mag, alt, Math.toDegrees(wrap(o.az)), compass(Math.toDegrees(o.az)), hms(ra), dms(dec), o.distAU,
                    alt < 0 ? "  [below horizon]" : o.mag + extinction(o.alt) > limitMag ? "  [up, but too faint to see by eye now]" : "  [visible]"));
        }
        StarCatalog cat = StarCatalog.get();
        if (cat != null) {
            double years = t / (365.25 * DAY);
            List<Object[]> up = new ArrayList<>();
            for (int i = 0; i < cat.n; i++) {
                if (cat.vmag[i] > 2.0 || cat.properName[i].isEmpty()) continue;
                double[] v = eclToEnuApparent(aberrate(cat.directionAt(i, years)));
                double alt = Math.toDegrees(Math.asin(clamp(v[2])));
                if (alt < 0) continue;
                up.add(new Object[]{cat.vmag[i], cat.properName[i], alt, Math.toDegrees(wrap(Math.atan2(v[0], v[1])))});
            }
            up.sort(Comparator.comparingDouble(o -> (Double) o[0]));
            b.append("Brightest named stars above the horizon:");
            for (int k = 0; k < Math.min(14, up.size()); k++) {
                Object[] o = up.get(k);
                b.append(String.format(" %s (mag %.1f, alt %.0f°, %s);", o[1], (Double) o[0], (Double) o[2], compass((Double) o[3])));
            }
            b.append('\n');
        }
        if (onScreen && camF != null) {
            b.append(String.format("View: looking toward azimuth %.0f° (%s) at altitude %.0f°, field %s wide, %s up%n",
                    Math.toDegrees(wrap(viewAz)), compass(Math.toDegrees(viewAz)), Math.toDegrees(viewAlt),
                    fovDeg >= 1 ? String.format("%.0f°", fovDeg) : String.format("%.1f′", fovDeg * 60),
                    northUp ? "celestial north" : "the zenith"));
            b.append("Shown: ").append(showAltAzGrid ? "alt-az grid, " : "").append(showEqGrid ? "RA/Dec grid, " : "")
             .append(showConstLines ? "constellation lines, " : "").append(showGround ? "ground" : "no ground").append('\n');
            // Everything bright enough to see that projects inside the screen, brightest first.
            List<Object[]> seen = new ArrayList<>();          // {magnitude, label}
            for (Obj o : objs) {
                if (showGround && o.alt < 0) continue;
                if (!o.name.equals("Sun") && o.mag + extinction(o.alt) > limitMag) continue;
                double[] sp = project(enuDir(o.az, o.alt));
                if (sp == null || sp[0] < 0 || sp[1] < 0 || sp[0] > W || sp[1] > Hh) continue;
                seen.add(new Object[]{o.mag, o.name + String.format(" (%s, mag %.1f)", o.kind, o.mag)});
            }
            if (cat != null) {
                double years = t / (365.25 * DAY);
                java.util.Set<String> named = new java.util.HashSet<>();
                for (int i = 0; i < cat.n; i++) {
                    if (cat.properName[i].isEmpty() || cat.vmag[i] > limitMag || !named.add(cat.properName[i])) continue;
                    double[] v = eclToEnuApparent(aberrate(cat.directionAt(i, years)));
                    if (showGround && v[2] < 0) continue;
                    double[] sp = project(v);
                    if (sp == null || sp[0] < 0 || sp[1] < 0 || sp[0] > W || sp[1] > Hh) continue;
                    seen.add(new Object[]{cat.vmag[i], cat.properName[i] + String.format(" (star, mag %.1f)", cat.vmag[i])});
                }
            }
            seen.sort(Comparator.comparingDouble(o -> (Double) o[0]));
            List<String> inView = new ArrayList<>();
            for (int k = 0; k < Math.min(20, seen.size()); k++) inView.add((String) seen.get(k)[1]);
            b.append("In the field of view now (brightest first): ").append(inView.isEmpty() ? "nothing bright" : String.join(", ", inView)).append('\n');
            if (selectedName != null) b.append("Selected (clicked) object: ").append(selectedName).append('\n');
        }
        return b.toString();
    }

    /** Everything a lesson may change, to put back afterwards. */
    Object[] snapshot() {
        return new Object[]{latDeg, lonDeg, placeName, zone, viewAz, viewAlt, fovDeg, showConstLines, showConstNames,
                showStarNames, showAltAzGrid, showEqGrid, showEcliptic, showGround, showAtmosphere, selectedName,
                lessonMode, limitOverride, apertureMm, starFilter, northUp, airDensity};
    }
    void restore(Object[] s) {
        int k = 0;
        latDeg = (Double) s[k++]; lonDeg = (Double) s[k++]; placeName = (String) s[k++]; zone = (java.time.ZoneId) s[k++];
        viewAz = (Double) s[k++]; viewAlt = (Double) s[k++]; fovDeg = (Double) s[k++];
        showBodyNames = true;
        showConstLines = (Boolean) s[k++]; showConstNames = (Boolean) s[k++]; showStarNames = (Boolean) s[k++];
        showAltAzGrid = (Boolean) s[k++]; showEqGrid = (Boolean) s[k++]; showEcliptic = (Boolean) s[k++];
        showGround = (Boolean) s[k++]; showAtmosphere = (Boolean) s[k++]; selectedName = (String) s[k++];
        lessonMode = (Boolean) s[k++]; limitOverride = (Double) s[k++]; apertureMm = (Double) s[k++];
        starFilter = (java.util.function.DoublePredicate) s[k++];
        northUp = (Boolean) s[k++];
        airDensity = (Double) s[k++];
        bgKey = ""; riseSetKey = ""; frameT = Double.NaN;
    }

    /** Sky-mode keys; returns true if consumed. Esc is handled by the host (it leaves the mode). */
    boolean handleKey(int code) {
        double step = Math.toRadians(fovDeg / 12);
        switch (code) {
            case KeyEvent.VK_LEFT -> viewAz = wrap(viewAz - step);
            case KeyEvent.VK_RIGHT -> viewAz = wrap(viewAz + step);
            case KeyEvent.VK_UP -> viewAlt = Math.min(Math.toRadians(89.9), viewAlt + step);
            case KeyEvent.VK_DOWN -> viewAlt = Math.max(Math.toRadians(-89.9), viewAlt - step);
            case KeyEvent.VK_EQUALS, KeyEvent.VK_PLUS, KeyEvent.VK_ADD -> zoom(-1);
            case KeyEvent.VK_MINUS, KeyEvent.VK_SUBTRACT -> zoom(1);
            case KeyEvent.VK_C -> showConstLines = !showConstLines;
            case KeyEvent.VK_N -> { showConstNames = !showConstNames; showStarNames = showConstNames; }
            case KeyEvent.VK_G -> showAltAzGrid = !showAltAzGrid;
            case KeyEvent.VK_Q -> showEqGrid = !showEqGrid;
            case KeyEvent.VK_E -> showEcliptic = !showEcliptic;
            case KeyEvent.VK_F -> showGround = !showGround;
            case KeyEvent.VK_A -> showAtmosphere = !showAtmosphere;
            case KeyEvent.VK_L -> showLocationDialog();
            case KeyEvent.VK_T -> host.goToNow();
            default -> { return false; }
        }
        host.repaint();
        return true;
    }

    // ---------------------------------------------------------------- location

    private static final Object[][] PLACES = {
            {"Greenwich, UK", 51.4779, -0.0015, "Europe/London"}, {"New York, USA", 40.7128, -74.0060, "America/New_York"},
            {"Los Angeles, USA", 34.0522, -118.2437, "America/Los_Angeles"}, {"Toronto, Canada", 43.6532, -79.3832, "America/Toronto"},
            {"Mexico City, Mexico", 19.4326, -99.1332, "America/Mexico_City"}, {"São Paulo, Brazil", -23.5505, -46.6333, "America/Sao_Paulo"},
            {"Buenos Aires, Argentina", -34.6037, -58.3816, "America/Argentina/Buenos_Aires"}, {"Reykjavík, Iceland", 64.1466, -21.9426, "Atlantic/Reykjavik"},
            {"Paris, France", 48.8566, 2.3522, "Europe/Paris"}, {"Berlin, Germany", 52.5200, 13.4050, "Europe/Berlin"},
            {"Cairo, Egypt", 30.0444, 31.2357, "Africa/Cairo"}, {"Nairobi, Kenya", -1.2921, 36.8219, "Africa/Nairobi"},
            {"Cape Town, South Africa", -33.9249, 18.4241, "Africa/Johannesburg"}, {"Moscow, Russia", 55.7558, 37.6173, "Europe/Moscow"},
            {"Mumbai, India", 19.0760, 72.8777, "Asia/Kolkata"}, {"Beijing, China", 39.9042, 116.4074, "Asia/Shanghai"},
            {"Tokyo, Japan", 35.6762, 139.6503, "Asia/Tokyo"}, {"Singapore", 1.3521, 103.8198, "Asia/Singapore"},
            {"Sydney, Australia", -33.8688, 151.2093, "Australia/Sydney"}, {"Auckland, New Zealand", -36.8485, 174.7633, "Pacific/Auckland"},
            {"Mauna Kea Observatories, Hawaiʻi", 19.8207, -155.4681, "Pacific/Honolulu"}, {"Paranal Observatory, Chile", -24.6272, -70.4042, "America/Santiago"},
            {"South Pole", -90.0, 0.0, "Antarctica/McMurdo"}, {"North Pole", 90.0, 0.0, "UTC"},
    };

    /** Set the observer's place (e.g. from the eclipse globe's centre). */
    void setLocation(String name, double lat, double lon) { setLocation(name, lat, lon, true); }

    void setLocation(String name, double lat, double lon, boolean remember) {
        setLocation(name, lat, lon, zoneFor(name, lon), remember);
    }

    /** A known place's zone; otherwise the computer's zone if the longitude fits it, else the nautical zone. */
    private static java.time.ZoneId zoneFor(String name, double lon) {
        for (Object[] p : PLACES) if (p[0].equals(name)) return java.time.ZoneId.of((String) p[3]);
        java.time.ZoneId sys = java.time.ZoneId.systemDefault();
        int sysHours = sys.getRules().getStandardOffset(java.time.Instant.now()).getTotalSeconds() / 3600;
        int solar = (int) Math.round(lon / 15.0);
        return Math.abs(sysHours - solar) <= 1 ? sys : java.time.ZoneOffset.ofHours(Math.max(-12, Math.min(14, solar)));
    }

    void setLocation(String name, double lat, double lon, java.time.ZoneId tz, boolean remember) {
        zone = tz;
        placeName = name;
        latDeg = Math.max(-90, Math.min(90, lat));
        lonDeg = ((lon + 180) % 360 + 360) % 360 - 180;
        bgKey = ""; riseSetKey = "";
        if (remember) saveLocation();
        host.repaint();
    }

    void showLocationDialog() {
        JComboBox<String> preset = new JComboBox<>();
        preset.addItem("(custom)");
        for (Object[] p : PLACES) preset.addItem((String) p[0]);
        JTextField name = new JTextField(placeName, 18);
        JTextField lat = new JTextField(String.format("%.4f", latDeg), 9);
        JTextField lon = new JTextField(String.format("%.4f", lonDeg), 9);
        JTextField tz = new JTextField(zone.getId(), 18);
        preset.addActionListener(_ -> {
            int k = preset.getSelectedIndex() - 1;
            if (k < 0) return;
            name.setText((String) PLACES[k][0]);
            lat.setText(String.valueOf(PLACES[k][1]));
            lon.setText(String.valueOf(PLACES[k][2]));
            tz.setText((String) PLACES[k][3]);
        });
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 4, 4, 4); c.anchor = GridBagConstraints.WEST;
        Object[][] rows = {{"Preset", preset}, {"Name", name}, {"Latitude (° north +)", lat}, {"Longitude (° east +)", lon},
                {"Time zone (e.g. America/Toronto, UTC+9)", tz}};
        for (int r = 0; r < rows.length; r++) {
            c.gridx = 0; c.gridy = r; p.add(new JLabel((String) rows[r][0]), c);
            c.gridx = 1; p.add((Component) rows[r][1], c);
        }
        int ok = JOptionPane.showConfirmDialog(host.component(), p, "Observer location", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (ok != JOptionPane.OK_OPTION) return;
        try {
            double la = Double.parseDouble(lat.getText().trim()), lo = Double.parseDouble(lon.getText().trim());
            java.time.ZoneId z;
            try { z = java.time.ZoneId.of(tz.getText().trim()); }
            catch (Exception e) { z = zoneFor("", lo); }
            setLocation(name.getText().trim().isEmpty() ? "Custom location" : name.getText().trim(), la, lo, z, true);
        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(host.component(), "Latitude and longitude must be numbers in degrees.",
                    "Observer location", JOptionPane.WARNING_MESSAGE);
        }
    }

    /** Whether the user ever chose a place, or it is still the default. */
    boolean placeChosen() { return Files.isRegularFile(settingsFile()); }
    /** Until a place is chosen, one from the list in the computer's own time zone (not saved). */
    void guessPlace() {
        String z = java.time.ZoneId.systemDefault().getId();
        for (Object[] p : PLACES) if (p[3].equals(z)) { setLocation((String) p[0], (Double) p[1], (Double) p[2], false); return; }
    }

    private static Path settingsFile() {
        return AppSettings.file("sky.properties");
    }

    private void loadLocation() {
        try {
            Path f = settingsFile();
            if (!Files.isRegularFile(f)) return;
            Properties p = new Properties();
            try (var in = Files.newBufferedReader(f)) { p.load(in); }
            latDeg = Double.parseDouble(p.getProperty("lat", String.valueOf(latDeg)));
            lonDeg = Double.parseDouble(p.getProperty("lon", String.valueOf(lonDeg)));
            placeName = p.getProperty("name", placeName);
            try { zone = java.time.ZoneId.of(p.getProperty("zone", zone.getId())); } catch (Exception ignored) { }
        } catch (Exception ignored) { }
    }

    private void saveLocation() {
        try {
            Path f = settingsFile();
            Files.createDirectories(f.getParent());
            Properties p = new Properties();
            p.setProperty("lat", String.valueOf(latDeg));
            p.setProperty("lon", String.valueOf(lonDeg));
            p.setProperty("name", placeName);
            p.setProperty("zone", zone.getId());
            try (var out = Files.newBufferedWriter(f)) { p.store(out, "Orrerium - Sky from Earth observer"); }
        } catch (Exception ignored) { }
    }

    // ---------------------------------------------------------------- photometry tables

    /** Visual magnitude of planet / dwarf planet {@code i} (Astronomical Almanac formulae; H for the dwarfs). */
    private double planetMagnitude(int i, double r, double delta, double phase, double[] los) {
        double d5 = 5 * Math.log10(r * delta), p = Math.toDegrees(phase);
        switch (i) {
            case 0: return -0.42 + d5 + 0.0380 * p - 0.000273 * p * p + 0.000002 * p * p * p;
            case 1: return -4.40 + d5 + 0.0009 * p + 0.000239 * p * p - 0.00000065 * p * p * p;
            case 3: return -1.52 + d5 + 0.016 * p;
            case 4: return -9.40 + d5 + 0.005 * p;
            case 5: {
                // Rings: brightness depends on their opening angle B as seen from Earth.
                double[] pole = SolarSystemSimulation.iauPoleEcliptic(5, host.simTimeSec());
                double sinB = Math.abs(dot(pole, los));
                return -8.88 + d5 + 0.044 * p - 2.60 * sinB + 1.25 * sinB * sinB;
            }
            case 6: return -7.19 + d5;
            case 7: return -6.87 + d5;
            case 8: return -1.00 + d5;
            case 9: return 3.34 + d5 + 0.03 * p;     // Ceres
            case 10: return 0.2 + d5;                // Haumea
            case 11: return -1.2 + d5;               // Eris
            default: return 10;
        }
    }

    /** Absolute magnitude H of the planets' moons (JPL / IAU values, rounded). */
    private static final java.util.Map<String, Double> MOON_H = java.util.Map.ofEntries(
            java.util.Map.entry("Phobos", 11.8), java.util.Map.entry("Deimos", 12.9),
            java.util.Map.entry("Io", -1.68), java.util.Map.entry("Europa", -1.41),
            java.util.Map.entry("Ganymede", -2.09), java.util.Map.entry("Callisto", -1.05),
            java.util.Map.entry("Titan", -1.28), java.util.Map.entry("Enceladus", 2.1),
            java.util.Map.entry("Rhea", 0.1), java.util.Map.entry("Mimas", 3.3),
            java.util.Map.entry("Tethys", 0.7), java.util.Map.entry("Dione", 0.8),
            java.util.Map.entry("Iapetus", 1.5), java.util.Map.entry("Titania", 1.02),
            java.util.Map.entry("Oberon", 1.23), java.util.Map.entry("Umbriel", 2.10),
            java.util.Map.entry("Ariel", 1.45), java.util.Map.entry("Miranda", 3.49),
            java.util.Map.entry("Triton", -1.24), java.util.Map.entry("Charon", 1.0));

    /**
     * Minor-body photometry: asteroids {H}; comets {M1, K1} for the total magnitude
     * M1 + 5 log Δ + 2.5 K1 log r (typical published values; comet brightness is erratic).
     */
    private static final java.util.Map<String, double[]> MINOR_PHOT = java.util.Map.ofEntries(
            java.util.Map.entry("1P/Halley", new double[]{5.5, 3.2}), java.util.Map.entry("2P/Encke", new double[]{11.5, 2.4}),
            java.util.Map.entry("55P/Tempel-Tuttle", new double[]{9.0, 4.0}), java.util.Map.entry("109P/Swift-Tuttle", new double[]{4.0, 4.0}),
            java.util.Map.entry("C/1995 O1 Hale-Bopp", new double[]{-0.8, 3.0}),
            java.util.Map.entry("4 Vesta", new double[]{3.20}), java.util.Map.entry("2 Pallas", new double[]{4.13}),
            java.util.Map.entry("3 Juno", new double[]{5.33}), java.util.Map.entry("10 Hygiea", new double[]{5.43}),
            java.util.Map.entry("433 Eros", new double[]{10.4}), java.util.Map.entry("101955 Bennu", new double[]{20.2}),
            java.util.Map.entry("2060 Chiron", new double[]{5.9}), java.util.Map.entry("50000 Quaoar", new double[]{2.4}),
            java.util.Map.entry("90377 Sedna", new double[]{1.8}));

    /** Display tints for the planets and dwarf planets (sim order). */
    private static final int[] PLANET_RGB = {
            0xC9C4BC, 0xFFF4DA, 0x9CC4FF, 0xFFB08A, 0xFFE6C0, 0xF5E2B0, 0xC8F0F5, 0xA8C4FF, 0xE8DCCF,
            0xD0D4D8, 0xE8F0FF, 0xE0E6F0 };

    // ---------------------------------------------------------------- small helpers

    private static java.time.LocalDateTime utc(double t) {
        try {
            return java.time.LocalDateTime.ofInstant(java.time.LocalDateTime.of(2000, 1, 1, 12, 0)
                    .toInstant(java.time.ZoneOffset.UTC).plusSeconds((long) Math.floor(t)), java.time.ZoneOffset.UTC);
        } catch (Exception e) { return null; }
    }
    /** Clock time of sim instant {@code t} in the observer's zone. */
    private String clock(double t) {
        if (Double.isNaN(t)) return "—";
        try {
            return java.time.LocalDateTime.of(2000, 1, 1, 12, 0).toInstant(java.time.ZoneOffset.UTC)
                    .plusSeconds((long) Math.floor(t)).atZone(zone).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
        } catch (Exception e) { return "—"; }
    }
    private static String lightTime(double au) {
        double s = au * 499.004784;
        return s < 120 ? String.format("%.1f s", s) : s < 7200 ? String.format("%.1f min", s / 60) : String.format("%.2f h", s / 3600);
    }
    private static String hms(double ra) {
        double h = Math.toDegrees(ra) / 15;
        int hh = (int) h, mm = (int) ((h - hh) * 60);
        double ss = ((h - hh) * 60 - mm) * 60;
        return String.format("%02dh%02dm%04.1fs", hh, mm, ss);
    }
    private static String dms(double dec) {
        double d = Math.abs(Math.toDegrees(dec));
        int dd = (int) d, mm = (int) ((d - dd) * 60);
        double ss = ((d - dd) * 60 - mm) * 60;
        return String.format("%s%02d°%02d′%02.0f″", dec < 0 ? "−" : "+", dd, mm, ss);
    }
    private static double wrap(double a) { a %= 2 * Math.PI; return a < 0 ? a + 2 * Math.PI : a; }
    private static double clamp(double x) { return Math.max(-1, Math.min(1, x)); }
    private static double clamp01(double x) { return Math.max(0, Math.min(1, x)); }
    private static int clamp8(double v) { return v < 0 ? 0 : v > 255 ? 255 : (int) v; }
    private static double dot(double[] a, double[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
    private static double norm(double[] a) { return Math.sqrt(dot(a, a)); }
    private static double[] sub(double[] a, double[] b) { return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
    private static double[] unit(double[] a) { double n = norm(a); return new double[]{a[0] / n, a[1] / n, a[2] / n}; }
    private static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }
    private static double[] transpose(double[] M) { return new double[]{M[0], M[3], M[6], M[1], M[4], M[7], M[2], M[5], M[8]}; }
    /** Mᵀ·v. */
    private static double[] applyT(double[] M, double[] v) {
        return new double[]{M[0] * v[0] + M[3] * v[1] + M[6] * v[2], M[1] * v[0] + M[4] * v[1] + M[7] * v[2], M[2] * v[0] + M[5] * v[1] + M[8] * v[2]};
    }
}
