import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** "Tonight's sky" against published almanac facts for real places and dates. */
class TonightTest {
    private static final ZoneId TORONTO = ZoneId.of("America/Toronto");

    private static double at(ZoneId z, int y, int mo, int d, int h, int mi) { return Tonight.simOf(ZonedDateTime.of(y, mo, d, h, mi, 0, 0, z).toInstant()); }
    private static SkyView toronto(double now) { return Tonight.observer("Toronto", 43.6532, -79.3832, TORONTO, now); }
    private static Tonight.Event find(List<Tonight.Event> l, String title) {
        return l.stream().filter(e -> e.title().contains(title)).findFirst().orElse(null);
    }

    @Test
    void aWinterNightInToronto() {
        double now = at(TORONTO, 2026, 12, 24, 12, 30);
        Tonight.Report r = Tonight.report(toronto(now), now);
        assertEquals(at(TORONTO, 2026, 12, 24, 16, 46), r.sunset(), 180);
        assertEquals(at(TORONTO, 2026, 12, 25, 7, 49), r.sunrise(), 180);
        assertTrue(r.darkFrom() > r.sunset() + 5400 && r.darkTo() < r.sunrise() - 5400);
        assertTrue(r.lit() > 0.95, "a day after full moon");
        for (Tonight.Planet p : r.planets()) {
            assertTrue(p.alt() >= Tonight.LOW && p.best() >= r.sunset() && p.best() <= r.sunrise(), p.toString());
            assertTrue(p.from() <= p.best() && p.best() <= p.to(), p.toString());
        }
        Tonight.Event q = find(r.events(), "Quadrantids");
        assertNotNull(q);
        assertEquals(at(TORONTO, 2027, 1, 3, 23, 0), q.sim(), 1.2 * 86400);
        for (int i = 1; i < r.events().size(); i++) assertTrue(r.events().get(i).sim() >= r.events().get(i - 1).sim());
    }

    /** After midnight the page still shows the night that is going on; after sunrise, the next one. */
    @Test
    void tonightLastsUntilSunrise() {
        SkyView s = toronto(0);
        assertEquals(at(TORONTO, 2026, 12, 23, 12, 0), Tonight.noon(s, at(TORONTO, 2026, 12, 24, 3, 0)), 1);
        assertEquals(at(TORONTO, 2026, 12, 24, 12, 0), Tonight.noon(s, at(TORONTO, 2026, 12, 24, 9, 0)), 1);
        assertEquals(at(TORONTO, 2026, 12, 24, 12, 0), Tonight.noon(s, at(TORONTO, 2026, 12, 24, 22, 0)), 1);
    }

    /** 8 April 2024: total at Niagara Falls at 15:20, and not seen at all from Sydney. 14 March 2025: total lunar over Toronto. */
    @Test
    void eclipsesAreTheOnesSeenFromHere() {
        double now = at(TORONTO, 2024, 3, 20, 12, 0);
        List<Tonight.Event> l = new java.util.ArrayList<>();
        Tonight.eclipses(Tonight.observer("Niagara Falls", 43.08, -79.07, TORONTO, now), now, l);
        Tonight.Event sun = find(l, "Total solar eclipse"), moon = find(l, "lunar");
        assertNotNull(sun);
        assertEquals(at(TORONTO, 2024, 4, 8, 15, 20), sun.sim(), 300);
        assertNotNull(moon);                                       // the small partial one of 17 September 2024
        assertEquals("Partial lunar eclipse", moon.title());
        assertEquals(at(TORONTO, 2024, 9, 17, 22, 44), moon.sim(), 300);
        assertEquals(0.085, Tonight.umbral(moon.sim()), 0.02);

        l.clear();
        double later = at(TORONTO, 2025, 1, 1, 12, 0);
        Tonight.eclipses(toronto(later), later, l);
        assertEquals("Total lunar eclipse", find(l, "lunar").title());
        assertEquals(at(TORONTO, 2025, 3, 14, 2, 59), find(l, "lunar").sim(), 300);

        l.clear();
        ZoneId syd = ZoneId.of("Australia/Sydney");
        Tonight.eclipses(Tonight.observer("Sydney", -33.87, 151.21, syd, now), now, l);
        Tonight.Event s = find(l, "olar eclipse");
        assertTrue(s == null || s.sim() > at(syd, 2024, 5, 1, 0, 0));
    }

    /** In June the Sun never sets at 78° north; in December it never rises. */
    @Test
    void theFarNorth() {
        ZoneId z = ZoneId.of("Arctic/Longyearbyen");
        double june = at(z, 2026, 6, 20, 13, 0), dec = at(z, 2026, 12, 20, 13, 0);
        Tonight.Report a = Tonight.report(Tonight.observer("Longyearbyen", 78.22, 15.65, z, june), june);
        assertTrue(a.sunUpAllDay() && Double.isNaN(a.sunset()) && a.planets().isEmpty());
        Tonight.Report b = Tonight.report(Tonight.observer("Longyearbyen", 78.22, 15.65, z, dec), dec);
        assertTrue(!b.sunUpAllDay() && Double.isNaN(b.sunset()));
    }

    @Test
    void directionsAreInPlainWords() {
        assertEquals("southwest", TonightPanel.facing(230));
        assertEquals("north", TonightPanel.facing(355));
        assertEquals("about 3 fists above the horizon", TonightPanel.height(31));
    }
}
