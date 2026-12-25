import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * What can be seen tonight from one place: the hours of darkness, the Moon, the planets worth looking
 * for and when, and the next showers, eclipses and planet meetings that are really visible there.
 * Everything is measured on the sky of {@link SkyView}; the showers' rates are the International Meteor
 * Organization's, thinned by how high the radiant stands and how far the hour is from the peak.
 */
final class Tonight {
    private Tonight() {}

    static final double DAY = 86400, DEG = Math.PI / 180;
    /** Lowest a planet can stand and still clear houses and trees (degrees). */
    static final double LOW = 7;
    /** Apparent height of a disc's middle as its top edge meets the horizon (the bending of light is already in it). */
    static final double EDGE = -0.267;

    record Planet(String name, double best, double alt, double az, double mag, double from, double to) {
        String how() { return mag < 3 ? "Easy to see by eye" : mag < 6.5 ? "You need binoculars" : "You need a telescope"; }
    }
    /** {@code target}: what to look at, or null to face ({@code az}, {@code alt}). */
    record Event(double sim, String title, String text, String target, double az, double alt) {}
    /** Times are sim seconds, NaN when it doesn't happen that night; {@code phase} is the Moon's angle past new (degrees). */
    record Report(double noon, double sunset, double sunrise, double darkFrom, double darkTo, boolean sunUpAllDay,
                  double phase, double lit, double moonRise, double moonSet, double nextFull, double nextNew,
                  List<Planet> planets, List<Event> events) {}

    static double simOf(java.time.Instant i) {
        return i.getEpochSecond() - java.time.LocalDateTime.of(2000, 1, 1, 12, 0).toEpochSecond(java.time.ZoneOffset.UTC);
    }
    static java.time.ZonedDateTime local(double sim, java.time.ZoneId z) {
        return java.time.LocalDateTime.of(2000, 1, 1, 12, 0).toInstant(java.time.ZoneOffset.UTC).plusSeconds(Math.round(sim)).atZone(z);
    }

    /** A sky of its own to measure on, so the one on screen isn't disturbed: same place, any thread. */
    static SkyView observer(String place, double lat, double lon, java.time.ZoneId zone, double now) {
        SkyView s = new SkyView(new SkyView.Host() {
            public double simTimeSec() { return now; }
            public void repaint() { }
            public java.awt.Component component() { return null; }
            public void goToNow() { }
        });
        s.setLocation(place, lat, lon, zone, false);
        return s;
    }

    /** The local noon that starts tonight: today's, or yesterday's while last night isn't over yet. */
    static double noon(SkyView sky, double now) {
        java.time.ZonedDateTime l = local(now, sky.zone);
        double today = simOf(l.toLocalDate().atTime(12, 0).atZone(sky.zone).toInstant());
        return now < today && sky.quick("Sun", now)[0] < EDGE ? today - DAY : today;
    }

    static Report report(SkyView sky, double now) {
        double noon = noon(sky, now), step = 300;
        int n = (int) (DAY / step);
        double[] sun = new double[n + 1], moon = new double[n + 1];
        String[] names = {"Mercury", "Venus", "Mars", "Jupiter", "Saturn", "Uranus", "Neptune"};
        double[][][] at = new double[names.length][n + 1][];
        for (int k = 0; k <= n; k++) {
            double t = noon + k * step;
            sun[k] = sky.quick("Sun", t)[0];
            moon[k] = sky.quick("Moon", t)[0];
            for (int i = 0; i < names.length; i++) at[i][k] = sky.quick(names[i], t);
        }
        List<Planet> planets = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            int best = -1, a = -1, b = -1;
            for (int k = 0; k <= n; k++) {
                double[] q = at[i][k];
                // The brightest planets show in twilight; the faint ones need a dark sky.
                double sunMax = q[4] < -3 ? -3 : q[4] < 3 ? -6 : -14;
                if (sun[k] > sunMax || q[0] < LOW) continue;
                if (a < 0) a = k;
                b = k;
                if (best < 0 || q[0] > at[i][best][0]) best = k;
            }
            if (best >= 0) planets.add(new Planet(names[i], noon + best * step, at[i][best][0], at[i][best][1], at[i][best][4], noon + a * step, noon + b * step));
        }
        planets.sort(Comparator.comparingDouble((Planet p) -> p.mag() < 3 ? 0 : p.mag()).thenComparingDouble(Planet::best));
        boolean always = true;
        for (double s : sun) if (s < EDGE) always = false;
        double set = crossing(sun, EDGE, noon, step, false, 0), eve = Double.isNaN(set) ? noon + DAY / 2 : set + 2 * 3600, ph = phase(eve);
        return new Report(noon, set, crossing(sun, EDGE, noon, step, true, 0), crossing(sun, -18, noon, step, false, 0),
                crossing(sun, -18, noon, step, true, 0), always, ph, (1 - Math.cos(ph * DEG)) / 2,
                crossing(moon, EDGE, noon, step, true, 0), crossing(moon, EDGE, noon, step, false, 0),
                nextPhase(eve, Math.PI), nextPhase(eve, 0), planets, events(sky, now));
    }

    /** When a height passes {@code level} (upward if {@code up}), or NaN. */
    private static double crossing(double[] h, double level, double t0, double step, boolean up, int from) {
        for (int k = from; k + 1 < h.length; k++)
            if (up ? h[k] < level && h[k + 1] >= level : h[k] >= level && h[k + 1] < level)
                return t0 + step * (k + (level - h[k]) / (h[k + 1] - h[k]));
        return Double.NaN;
    }

    /** Degrees the Moon has moved on from new. */
    static double phase(double t) {
        double p = Math.toDegrees(EventFinder.lon(EventFinder.moon(t)) - EventFinder.lon(EventFinder.sun(t)));
        return ((p % 360) + 360) % 360;
    }
    private static double nextPhase(double t, double angle) {
        List<Double> z = EventFinder.zeros(x -> EventFinder.lon(EventFinder.moon(x)) - EventFinder.lon(EventFinder.sun(x)) - angle, t, t + 31 * DAY, DAY / 2);
        return z.isEmpty() ? Double.NaN : z.get(0);
    }

    // ------------------------------------------------------------------ what is coming

    /**
     * The yearly showers anyone would notice: solar longitude of the peak (J2000), zenithal hourly rate, how
     * fast it fades (powers of ten per degree; Jenniskens 1994), and the radiant (RA, Dec in degrees).
     */
    static final Object[][] SHOWERS = {
        {"Quadrantids", 283.15, 80.0, 2.5, 230.0, 49.0}, {"Lyrids", 32.32, 18.0, 0.22, 271.0, 34.0},
        {"Eta Aquariids", 45.5, 50.0, 0.08, 338.0, -1.0}, {"Perseids", 140.0, 100.0, 0.35, 48.0, 58.0},
        {"Orionids", 208.0, 20.0, 0.12, 95.0, 16.0}, {"Leonids", 235.27, 10.0, 0.39, 152.0, 22.0},
        {"Geminids", 262.2, 150.0, 0.5, 112.0, 33.0}, {"Ursids", 270.7, 10.0, 0.61, 217.0, 76.0},
    };

    static List<Event> events(SkyView sky, double now) {
        List<Event> out = new ArrayList<>();
        double to = now + 120 * DAY;
        showers(sky, now, to, out);
        planetEvents(sky, now, to, out);
        eclipses(sky, now, out);
        out.sort(Comparator.comparingDouble(Event::sim));
        return out;
    }

    static void showers(SkyView sky, double from, double to, List<Event> out) {
        for (Object[] s : SHOWERS) {
            double lam = (Double) s[1] * DEG, zhr = (Double) s[2], fade = (Double) s[3];
            for (double peak : EventFinder.zeros(t -> EventFinder.lon(EventFinder.sun(t)) - lam, from, to, DAY)) {
                double best = 0, when = 0;
                double[] where = null;
                for (double t = Math.max(from, peak - 14 * 3600); t <= peak + 14 * 3600; t += 900) {
                    if (sky.quick("Sun", t)[0] > -12) continue;
                    double[] v = sky.enuOfRaDec((Double) s[4] / 15, (Double) s[5], t);
                    if (v[2] < 0.17) continue;
                    double rate = zhr * v[2] * Math.pow(10, -fade * Math.abs(t - peak) / DAY * 0.986);
                    if (rate > best) { best = rate; when = t; where = v; }
                }
                if (best < 3) continue;
                boolean moon = sky.quick("Moon", when)[0] > 0 && (1 - Math.cos(phase(when) * DEG)) / 2 > 0.4;
                out.add(new Event(when, s[0] + " meteor shower", "Shooting stars, up to about " + round(best) + " an hour from a dark place."
                        + (moon ? " Bright moonlight will hide many of them." : " The Moon won't get in the way."), null,
                        (Math.toDegrees(Math.atan2(where[0], where[1])) + 360) % 360, Math.toDegrees(Math.asin(where[2]))));
            }
        }
    }
    private static int round(double x) { return x < 10 ? (int) Math.round(x) : (int) Math.round(x / 5) * 5; }

    /** The moment within half a day of {@code t} when a body stands highest in a dark enough sky, or NaN. */
    static double bestView(SkyView sky, String name, double t, double from) {
        double best = LOW, when = Double.NaN;
        for (double x = Math.max(from, t - DAY / 2); x <= t + DAY / 2; x += 600) {
            if (sky.quick("Sun", x)[0] > -6) continue;
            double a = sky.quick(name, x)[0];
            if (a > best) { best = a; when = x; }
        }
        return when;
    }

    static void planetEvents(SkyView sky, double from, double to, List<Event> out) {
        for (int i : new int[]{3, 4, 5}) for (EventFinder.Found f : EventFinder.sunEvents(i, from, to)) {
            if (f.kind() != EventFinder.Kind.OPPOSITION) continue;
            add(sky, out, f.target(), f.sim(), from, f.target() + " at its best", "It is up all night, and at its closest and brightest around now.");
        }
        for (int i : new int[]{0, 1}) for (EventFinder.Found f : EventFinder.elongations(i, from, to)) {
            boolean evening = f.title().contains("eastern");
            add(sky, out, f.target(), f.sim(), from, "Good days to find " + f.target(), evening
                    ? "It is at its farthest from the Sun in the sky. Look west after sunset."
                    : "It is at its farthest from the Sun in the sky. Look east before sunrise.");
        }
        int[] naked = {0, 1, 3, 4, 5};
        for (int a = 0; a < naked.length; a++) for (int b = a + 1; b < naked.length; b++)
            for (EventFinder.Found f : EventFinder.pairConjunctions(naked[a], naked[b], from, to)) {
                String A = EventFinder.PLANETS[naked[a]], B = EventFinder.PLANETS[naked[b]];
                double sep = EventFinder.sep(EventFinder.geo(naked[a], f.sim()), EventFinder.geo(naked[b], f.sim())) / DEG;
                if (sep > 3) continue;
                add(sky, out, A, f.sim(), from, A + " and " + B + " close together",
                        sep < 0.5 ? "They are closer together than the width of the Moon." : String.format("They are only %.1f° apart. Your little finger at arm's length covers 1°.", sep));
            }
    }
    private static void add(SkyView sky, List<Event> out, String target, double t, double from, String title, String text) {
        double w = bestView(sky, target, t, from);
        if (Double.isNaN(w)) return;                               // it never clears the horizon in a dark sky here
        double[] q = sky.quick(target, w);
        out.add(new Event(w, title, text, target, q[1], q[0]));
    }

    /** The next solar and the next lunar eclipse that can be seen from here, within three years. */
    static void eclipses(SkyView sky, double from, List<Event> out) {
        for (double t = from; ; ) {
            double e = SolarSystemSimulation.nextEarthEclipse(true, t, +1);
            if (Double.isNaN(e) || e > from + 3 * 365.25 * DAY) break;
            double most = 0, when = 0;
            for (double x = Math.max(from, e - 4 * 3600); x < e + 4 * 3600; x += 120) {
                if (sky.quick("Sun", x)[0] < 0) continue;
                double c = sky.eclipsed(x);
                if (c > most) { most = c; when = x; }
            }
            if (most > 0.01) {
                double[] q = sky.quick("Sun", when);
                out.add(new Event(when, most > 0.9995 ? "Total solar eclipse" : "Solar eclipse",
                        (most > 0.9995 ? "The Moon covers the whole Sun here." : "The Moon covers " + Math.max(1, Math.round(100 * most)) + "% of the Sun here.")
                      + " Never look at the Sun without eclipse glasses.", "Sun", q[1], q[0]));
                break;
            }
            t = e + 5 * DAY;
        }
        for (double t = from; ; ) {
            double e = SolarSystemSimulation.nextEarthEclipse(false, t, +1);
            if (Double.isNaN(e) || e > from + 3 * 365.25 * DAY) break;
            double[] m = EventFinder.minimise(Tonight::fromShadow, e - 4 * 3600, e + 4 * 3600);
            double mag = umbral(m[0]);
            double[] q = sky.quick("Moon", m[0]);
            if (mag > 0.02 && q[0] > 0 && m[0] > from) {
                out.add(new Event(m[0], mag >= 1 ? "Total lunar eclipse" : "Partial lunar eclipse", mag >= 1
                        ? "The Moon goes right into Earth's shadow and turns dark red. It is safe to watch."
                        : "Earth's shadow takes a bite out of the Moon. It is safe to watch.", "Moon", q[1], q[0]));
                break;
            }
            t = e + 5 * DAY;
        }
    }
    /** Angle (rad) between the Moon and the middle of Earth's shadow. */
    private static double fromShadow(double t) { double[] s = EventFinder.sun(t); return EventFinder.sep(EventFinder.moon(t), new double[]{-s[0], -s[1], -s[2]}); }
    /** How much of the Moon's width is inside Earth's dark shadow (1 or more: all of it). */
    static double umbral(double t) {
        double au = 149597870.7, d = EventFinder.norm(EventFinder.moon(t)) * au, ds = EventFinder.norm(EventFinder.sun(t)) * au;
        double sm = Math.asin(1737.4 / d), u = 1.02 * (0.99834 * Math.asin(6378.137 / d) + 6378.137 / ds) - 1.02 * Math.asin(695700 / ds);
        return (u + sm - fromShadow(t)) / (2 * sm);
    }
}
