import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Lesson: Reading the Sky (AST221 Day 3). The real sky over the UTM campus on the evening
 * the slides use (Sept 21, 2026): altitude and azimuth, the celestial pole at the observer's
 * latitude, RA and Dec, sidereal time and hour angle, and planning an observation of the real
 * Saturn, then near opposition.
 */
final class SkyLesson extends LessonKit {

    SkyLesson(LessonStudio.Host host) { super(host); }

    static final String[] PLACES = {"Mississauga", "Mauna Kea", "Quito", "Reykjavík", "North Pole"};
    static final double[][] PLACE_LL = {{UTM_LAT, UTM_LON}, {19.8207, -155.4681}, {-0.1807, -78.4678}, {64.1466, -21.9426}, {90, 0}};
    static final String[] PLACE_TZ = {TORONTO, "Pacific/Honolulu", "America/Guayaquil", "Atlantic/Reykjavik", "UTC"};
    int place;
    /** The step's view, fixed when the step starts so the user can look around freely. */
    double[] view = {180, 30, 100};
    /** Saturn's rise / transit / set tonight (sim seconds), found once per step. */
    double[] rts;

    void atUtm() { place = 0; host.skyPlace(UTM, UTM_LAT, UTM_LON, TORONTO); }
    /** Sept 21, 2026, 9 pm EDT (01:00 UTC on the 22nd): the evening of the slides' planning example. */
    void evening() { host.goToUTC(2026, 9, 22, 1, 0); }
    void setPlace(int k) {
        place = k;
        host.skyPlace(k == 0 ? UTM : PLACES[k], PLACE_LL[k][0], PLACE_LL[k][1], PLACE_TZ[k]);
    }

    /**
     * 9 pm local time on Sept 21, 2026 at the chosen place, so its stars are out. At the equinox the
     * Sun circles the North Pole's horizon all day, so there it is 9 pm on Dec 21, in the polar night.
     */
    void nightAtPlace() {
        java.time.ZonedDateTime local = place == 4
                ? java.time.ZonedDateTime.of(2026, 12, 21, 21, 0, 0, 0, java.time.ZoneOffset.UTC)
                : java.time.ZonedDateTime.of(2026, 9, 21, 21, 0, 0, 0, java.time.ZoneId.of(PLACE_TZ[place]));
        java.time.ZonedDateTime u = local.withZoneSameInstant(java.time.ZoneOffset.UTC);
        host.goToUTC(u.getYear(), u.getMonthValue(), u.getDayOfMonth(), u.getHour(), u.getMinute());
    }

    /** Where to look: centred on a body's azimuth, a little above it. */
    double[] lookAt(String name, double fov) {
        double[] b = host.skyBody(name);
        return new double[]{Math.round(b[1]), Math.round(Math.max(18, b[0] + 8)), fov};
    }

    /** Hour angle LST − RA, wrapped to (−12 h, 12 h]; negative = east of the meridian, still rising. */
    static double hourAngle(double lst, double ra) {
        double h = ((lst - ra) % 24 + 24) % 24;
        return h > 12 ? h - 24 : h;
    }
    static String hm(double hours) {
        double a = Math.abs(hours);
        int h = (int) a, m = (int) Math.round((a - h) * 60);
        if (m == 60) { h++; m = 0; }
        return (hours < 0 ? "−" : "+") + h + "h" + String.format("%02d", m) + "m";
    }

    void placeRows(LessonStudio.Hud hud) {
        hud.row("place", (place == 0 ? UTM : PLACES[place]) + String.format("  (%.1f°%s)", Math.abs(host.skyLat()), host.skyLat() >= 0 ? "N" : "S"));
        hud.row("local time", host.skyLocalTime().replaceAll("\\s+\\(.*\\)$", ""));
    }

    /** Points of a circle of constant declination (a body's daily path across the sky). */
    double[][] decCircle(double decDeg, int n) {
        double[][] p = new double[n + 1][];
        for (int i = 0; i <= n; i++) p[i] = host.skyEnuRaDec(24.0 * i / n, decDeg);
        return p;
    }
    /** Draw only the part of a polyline above the horizon. */
    static void aboveHorizon(LessonStudio.R3 r, double[][] p, Color c, float w, boolean dashed) {
        List<double[]> run = new ArrayList<>();
        for (int i = 0; i <= p.length; i++) {
            boolean up = i < p.length && p[i][2] > -0.002;
            if (up) run.add(p[i]);
            if ((!up || i == p.length) && run.size() > 1) { r.polyline(run.toArray(new double[0][]), false, c, w, dashed); }
            if (!up) run.clear();
        }
    }

    // ---- AST101: the guided steps ----

    LessonStudio.Step whereStep, poleStep;
    /** The night the slider covers: Sept 21, 2026, 7:30 pm to 5 am in Mississauga. */
    static final double NIGHT0 = secondsOf(2026, 9, 21, 23, 30), NIGHT_SPAN = 9.5 * 3600, NINE_PM = secondsOf(2026, 9, 22, 1, 0);

    /** Follow Saturn's bearing, with the horizon still in view. */
    void frameSaturn() {
        double[] b = host.skyBody("Saturn");
        view = new double[]{b[1], Math.max(20, b[0] / 2 + 8), 100};
    }

    void guided(List<LessonStudio.Step> s) {
        whereStep = step("How do you tell a friend where to look?", """
                This is the real evening sky over the UTM campus on September 21, 2026. The bright "star"
                in the ring, low in the east, is **Saturn**.
                """)
                .was("Altitude and azimuth")
                .predict("What two things does your friend need to know to find Saturn?", 0,
                        "How high to look, and which way to face. These two angles are called {k:altitude} and {k:azimuth}.",
                        () -> { },
                        "How high it is, and which way to face", "How far away it is, and how bright", "How big it is, and its colour")
                .tryIt("Slide through the night. How high does Saturn get, and which way are you facing then?")
                .key("**Altitude** is how high something is above the horizon. **Azimuth** is which way to face, measured from north through east.")
                .more("""
                        **Altitude** goes from 0° at the horizon to 90° straight overhead. The point overhead is
                        called the {k:zenith}.

                        **Azimuth** is a compass direction in degrees: north 0°, east 90°, south 180°, west 270°.

                        Both keep changing through the night as Earth turns. Someone in another city would measure
                        different numbers at the same moment.

                        On the grid, lines are 15° apart in altitude and 30° apart in azimuth.
                        """, () -> host.setTime(1500))
                .maths("""
                        Halfway from the horizon to overhead is 45°. A fist at arm's length covers about 10°, so
                        you can count altitude in fists.

                        Saturn is due south, azimuth 180°, when it is highest. From Mississauga that night it
                        climbs to about **49°**, or five fists.
                        """)
                .watch(() -> host.skyEnu("Saturn"))
                .sky(() -> view)
                .enter(() -> {
                    atUtm(); evening();
                    host.skyLayers(true, false, true, true); host.skyBodyNames(false);
                    host.goToUTC(2026, 9, 21, 23, 5);                // 7:05 pm, the Sun just up
                    host.skyDarkAdapt(8 * 60);                       // the eye takes minutes to adapt to the dark
                    frameSaturn();
                    glideTo(NINE_PM, 8);
                    host.setTime(0);
                })
                .live(() -> { loop(NIGHT0, NIGHT_SPAN); frameSaturn(); })
                .locked()
                .controls(c -> dates(c, "Time of night", () -> NIGHT0, NIGHT_SPAN, 1500, SkyLesson::clock, "Play the night"))
                .scene((r, hud, t) -> {
                    double[] sat = host.skyEnu("Saturn"), b = host.skyBody("Saturn");
                    double az = b[1], alt = b[0];
                    boolean told = !whereStep.predict.open(), up = alt > 0;
                    if (up) { r.ring(sat, 14, SUN_C, 2.4f); r.label(sat, "Saturn", SUN_C, 15f, 0, -28); }
                    if (told && up) {
                        double[] foot = enu(az, 0);
                        arc(r, foot, sat, PERI_C, 4f, false);
                        r.label(lerp(foot, sat, 0.5), String.format("altitude %.0f°", alt), PERI_C, 15f, 74, 0);
                        int n = 60;
                        double[][] h = new double[n + 1][];
                        for (int i = 0; i <= n; i++) h[i] = enu(az * i / n, 0);
                        r.polyline(h, false, APO_C, 4f, false);
                        r.label(enu(az - 14, 0), String.format("azimuth %.0f°", az), APO_C, 15f, 0, 26);
                    }
                    hud.title("Saturn from Mississauga", ACCENT);
                    hud.row("time", clock(host.simTime()));
                    hud.row("altitude", told ? String.format("%.0f°", alt) : "?", PERI_C);
                    hud.row("azimuth", told ? String.format("%.0f° (%s)", az, compass(az)) : "?", APO_C);
                });

        poleStep = step("Why does the pole star show your latitude?", """
                You are facing **north** from Mississauga. The whole sky turns once a day around one still
                point, the {k:north celestial pole}. Polaris, the pole star, sits almost exactly there.
                """)
                .was("The pole star sits at your latitude")
                .predict("You fly south to Quito, on the equator. What happens to the pole star?", 2,
                        "It sinks all the way to the horizon. The farther south you go, the lower it gets.",
                        () -> goPlace(2),
                        "It climbs overhead", "It stays at the same height", "It sinks to the horizon")
                .tryIt("Visit each place. Compare its latitude with the height of the pole star.")
                .key("The height of the pole star above the horizon is the same number as your **latitude**.")
                .more("""
                        The sky seems to turn because **Earth** spins. The still point is where Earth's axis
                        points.

                        At the North Pole it is straight overhead. At the equator it lies on the horizon. Sailors
                        used it for centuries to find how far north they were.

                        Stars inside the green circle never set. They are called {k:circumpolar}.

                        Each place is shown at 9 pm its own time (the North Pole in December, when it is dark
                        there).
                        """, () -> { goPlace(0); host.setTime(1800); })
                .maths("""
                        $ altitude of the pole = your latitude

                        Mississauga is at 43.5° N, so the pole is 43.5° up. A star never sets if it is closer to
                        the pole than your latitude.
                        """)
                .watch(() -> host.skyEnuRaDec(0, 90))
                .sky(() -> view)
                .enter(() -> { goPlace(0); host.skyLayers(true, false, true, true); host.skyBodyNames(false); host.setTime(0); })
                .controls(c -> {
                    c.choices("Where are you?", PLACES, () -> place, this::goPlace);
                    c.play("Spin the sky", "Pause", () -> host.timeScale() > 0, on -> host.setTime(on ? 1800 : 0));
                })
                .scene((r, hud, t) -> {
                    double[] ncp = host.skyEnuRaDec(0, 90);
                    double lat = host.skyLat(), alt = altOf(ncp);
                    if (alt > 0.5) {
                        arc(r, enu(0, 0), ncp, PERI_C, 4f, false);
                        r.label(lerp(enu(0, 0), ncp, 0.5), String.format("%.0f° up", alt), PERI_C, 15f, 56, 0);
                    }
                    if (lat < 89.5 && lat > 3) {
                        skyCircle(r, ncp, lat, alpha(GREEN, 200), 2f, true);
                        r.label(norm(add(scaleV(ncp, Math.cos(Math.toRadians(lat))), scaleV(v(0, 0, 1), Math.sin(Math.toRadians(lat))))),
                                "stars in this circle never set", GREEN, 13.5f, 0, -16);
                    }
                    r.ring(ncp, 13, SUN_C, 2.6f);
                    r.label(ncp, "pole star", SUN_C, 15f, 0, -28);
                    hud.title(place == 0 ? "Mississauga" : PLACES[place], ACCENT);
                    hud.row("your latitude", String.format("%.0f°%s", Math.abs(lat), lat >= 0.5 ? " N" : ""), PERI_C);
                    hud.row("height of the pole star", String.format("%.0f°", Math.abs(alt)), PERI_C);
                    hud.row("time there", host.skyLocalTime().replaceAll("^\\S+ +(\\d+:\\d+).*$", "$1"));
                });

        ast101(s, whereStep, poleStep,
                step("Check: reading altitude and azimuth", """
                        You are facing **west**. A bright planet hangs due west, exactly **halfway** between the
                        horizon and straight overhead.
                        """)
                .reviews("How do you tell a friend where to look?")
                .sky(() -> view)
                .enter(() -> {
                    atUtm(); evening(); host.setTime(0);
                    host.skyLayers(true, false, true, true); host.skyBodyNames(false);
                    view = new double[]{270, 35, 110};
                })
                .quiz("What are the planet's altitude and azimuth?", 0,
                      "Halfway up to overhead (90°) is 45°. West is 270° around from north: north 0°, east 90°, south 180°, west 270°.",
                      "Altitude 45°, azimuth 270°", "Altitude 270°, azimuth 45°",
                      "Altitude 45°, azimuth 90°", "Altitude 90°, azimuth 270°")
                .why(null,
                     "Those are swapped. Altitude is never more than 90°, which is straight overhead.",
                     "Azimuth 90° is due **east**. Keep going around: south is 180°, then west.",
                     "Altitude 90° is straight overhead. The planet is only halfway up.")
                .scene((r, hud, t) -> {
                    double[] w0 = enu(270, 0), z = v(0, 0, 1);
                    arc(r, w0, z, alpha(INK, 170), 2f, true);
                    r.label(z, "straight overhead", INK, 14f, 0, -16);
                    r.dot(z, 4, INK);
                    r.dot(enu(270, 45), 5, SUN_C);
                    r.ring(enu(270, 45), 14, SUN_C, 2.4f);
                    r.label(enu(270, 45), "the planet", SUN_C, 15f, 0, -28);
                }),

                step("Check: the pole star in Reykjavík", """
                        In Mississauga, at latitude **43.5° N**, the pole star is 43.5° above the horizon. Now you
                        fly north to Reykjavík, Iceland, at latitude **64° N**.
                        """)
                .reviews("Why does the pole star show your latitude?")
                .sky(() -> view)
                .enter(() -> {
                    setPlace(0); nightAtPlace(); host.setTime(0);
                    host.skyLayers(true, false, true, true); host.skyBodyNames(false);
                    view = new double[]{0, 40, 110};
                })
                .quiz("How high is the pole star in Reykjavík?", 1,
                      "The pole star's height equals your latitude, so it is 64° up. Go all the way to the North Pole and it is "
                    + "straight overhead, at 90°.",
                      "43.5°, the same as in Mississauga", "About 64°", "About 26°", "Straight overhead, 90°")
                .why("Its height changes as you travel north or south. That is how sailors found their latitude.",
                     null,
                     "26° is how far it is from **overhead** (90° − 64°). The question asks for its height above the horizon.",
                     "It is overhead only at the North Pole, latitude 90°.")
                .scene((r, hud, t) -> {
                    double[] ncp = host.skyEnuRaDec(0, 90);
                    arc(r, enu(0, 0), ncp, PERI_C, 4f, false);
                    r.label(lerp(enu(0, 0), ncp, 0.5), "43.5° up", PERI_C, 15f, 62, 0);
                    r.ring(ncp, 13, SUN_C, 2.6f);
                    r.label(ncp, "pole star, from Mississauga", SUN_C, 15f, 0, -28);
                }));

        ast101(s, poleStep.exam("A night at the North Pole", """
                        Tonight you are in Mississauga, where the pole star is 44° up. Now imagine that you stand at the
                        **North Pole**, with the pole star straight overhead.
                        """, null, () -> { goPlace(4); host.setTime(1800); })
                .quiz("What do the stars do there during the night?", 1,
                      "The whole sky turns around the pole star. At the North Pole that point is straight overhead, so every star goes around level with the horizon and none of them set.",
                      "They rise in the east and set in the west", "They circle around you and never set", "They stay still", "They rise and set straight up and down")
                .why("That is what most stars do here. Which point does the sky turn around, and where is it at the Pole?",
                     null,
                     "Earth still spins there, so the sky still seems to turn.",
                     "That is what you would see from the equator, where the pole star is on the horizon."));
    }

    void goPlace(int k) {
        setPlace(k);
        nightAtPlace();
        view = new double[]{0, Math.max(25, Math.min(70, host.skyLat() * 0.8 + 8)), 110};
    }
    /** The time on a clock in Mississauga (EDT). */
    static String clock(double t) { return dateText(t - 4 * 3600, "h:mm a"); }
    static String compass(double az) {
        return new String[]{"north", "northeast", "east", "southeast", "south", "southwest", "west", "northwest"}[(int) Math.round(az / 45) % 8];
    }

    LessonStudio.LessonDef build() {
        List<LessonStudio.Step> s = new ArrayList<>();

        s.add(step("Altitude and azimuth", """
                This is the real sky over the UTM campus at **9 pm on September 21, 2026**, the
                evening the course slides use. The bright "star" low in the east is
                **Saturn**.

                To say where something is in _your_ sky you need two angles:

                {k:Altitude} is the angle up from the horizon: 0° on the horizon, 90° straight
                overhead at the {k:zenith}.

                {k:Azimuth} is the direction around the horizon, measured from **north through
                east**: N = 0°, E = 90°, S = 180°, W = 270°.

                > The step opens at sunset: watch the sky darken, the stars come out as your eyes
                adapt, and Saturn rise in the east. The orange grid marks every 15° of altitude
                and 30° of azimuth. Drag to look around; scroll to zoom; double-click to come back.
                """)
                .watch(() -> host.skyEnu("Saturn"))
                .sky(() -> view)
                .enter(() -> {
                    atUtm(); evening();
                    host.skyLayers(true, false, true, true);
                    view = lookAt("Saturn", 100);                    // where Saturn will be at 9 pm
                    double nine = host.simTime();
                    host.goToUTC(2026, 9, 21, 23, 5);                // 7:05 pm, the Sun just up
                    host.skyDarkAdapt(8 * 60);                       // the eye takes minutes to adapt to the dark
                    glideTo(nine, 10);
                    host.setTime(120);
                })
                .controls(c -> timeSlider(c, "min", 60, 30))
                .scene((r, hud, t) -> {
                    double[] sat = host.skyEnu("Saturn"), b = host.skyBody("Saturn");
                    double az = b[1], alt = b[0];
                    double[] foot = enu(az, 0);
                    arc(r, foot, sat, PERI_C, 3f, false);
                    r.label(lerp(foot, sat, 0.5), String.format("altitude %.0f°", alt), PERI_C, 13f, 62, 0);
                    int n = 60;
                    double[][] h = new double[n + 1][];
                    for (int i = 0; i <= n; i++) h[i] = enu(az * i / n, 0);
                    r.polyline(h, false, APO_C, 3f, false);
                    r.label(enu(az * 0.8, 0), String.format("azimuth %.0f° (from N through E)", az), APO_C, 13f, 0, 22);
                    r.ring(sat, 12, SUN_C, 2f);
                    r.label(v(0, 0, 1), "zenith (altitude 90°)", INK, 12f, 0, -14);
                    r.dot(v(0, 0, 1), 4, INK);
                    hud.title("Saturn from Mississauga", ACCENT);
                    placeRows(hud);
                    hud.gap();
                    hud.row("altitude", String.format("%.1f°", alt), PERI_C);
                    hud.row("azimuth", String.format("%.1f°", az), APO_C);
                    hud.formula("altitude 0° (horizon) → 90° (zenith);   azimuth N 0°, E 90°, S 180°, W 270°");
                }));

        s.add(step("The pole star sits at your latitude", """
                Earth spins about an axis that points at the {k:north celestial pole} (NCP), close
                to Polaris. As Earth turns, every star circles that point once a day. Speed up time
                and watch the sky turn around it.

                Here is the key fact: **the altitude of the NCP equals your latitude**. At the North
                Pole it is overhead; on the equator it sits on the northern horizon. In Mississauga
                it is 43.5° up.

                Stars closer to the pole than your latitude never dip below the horizon. They are
                {g:circumpolar}.

                > Pick a different place and watch the pole move. Each is shown at 9 pm local time
                (the North Pole in December: at the equinox the Sun skims its horizon all day).
                """)
                .watch(() -> host.skyEnuRaDec(0, 90))
                .sky(() -> view)
                .enter(() -> {
                    setPlace(place); nightAtPlace(); host.setTime(900);
                    host.skyLayers(true, false, true, true);
                    view = new double[]{0, Math.max(25, Math.min(70, host.skyLat() * 0.8 + 8)), 110};
                })
                .controls(c -> {
                    c.choices("Observer", PLACES, () -> place, k -> {
                        setPlace(k);
                        nightAtPlace();
                        view = new double[]{0, Math.max(25, Math.min(70, host.skyLat() * 0.8 + 8)), 110};
                    });
                    timeSlider(c, "min", 60, 60);
                })
                .scene((r, hud, t) -> {
                    double[] ncp = host.skyEnuRaDec(0, 90);
                    double lat = host.skyLat(), alt = altOf(ncp);
                    double[] foot = enu(0, 0);
                    if (alt > 0.5) {
                        arc(r, foot, ncp, PERI_C, 3f, false);
                        r.label(lerp(foot, ncp, 0.5), String.format("altitude %.1f° = latitude", alt), PERI_C, 13f, 90, 0);
                    }
                    if (lat < 89.5 && lat > 0.5) {
                        skyCircle(r, ncp, lat, alpha(GREEN, 200), 2f, true);
                        r.label(norm(add(scaleV(ncp, Math.cos(Math.toRadians(lat))), scaleV(v(0, 0, 1), Math.sin(Math.toRadians(lat))))),
                                "circumpolar stars stay inside this circle", GREEN, 12f, 0, -14);
                    }
                    r.ring(ncp, 9, SUN_C, 2.2f);
                    r.label(ncp, "north celestial pole", SUN_C, 12.5f, 0, -22);
                    hud.title("The celestial pole", ACCENT);
                    placeRows(hud);
                    hud.gap();
                    hud.row("observer's latitude", String.format("%.1f°", lat), PERI_C);
                    hud.row("altitude of the NCP", String.format("%.1f°", alt), PERI_C);
                    hud.formula("altitude of the celestial pole = observer's latitude");
                }));

        // AST101 checks: the course stops before RA, Dec and sidereal time, so these test the two steps it keeps.
        s.add(step("Right ascension and declination", """
                Altitude and azimuth change all night and depend on where you stand. Astronomers
                also need a grid fixed to the **stars**: Earth's latitude and longitude, projected
                onto the sky.

                {k:Declination} (Dec) is sky latitude: 0° on the {k:celestial equator} (above
                Earth's equator), +90° at the NCP.

                {k:Right ascension} (RA) is sky longitude, measured **eastward in hours** (24 h =
                360°, so 1 h = 15°). RA = 0 h is where the Sun crosses the equator at the March
                equinox. Tonight that point is in Pisces, right beside Saturn.

                Stars keep their RA and Dec for centuries (they drift only by proper motion). The Sun,
                Moon and planets wander through the grid.

                > The green grid is RA / Dec. Speed up time: it turns with the stars, while
                altitude / azimuth stays put.
                """)
                .sky(() -> view)
                .enter(() -> {
                    atUtm(); evening(); host.setTime(120);
                    host.skyLayers(false, true, true, true);
                    view = new double[]{135, 50, 125};
                })
                .controls(c -> timeSlider(c, "min", 60, 60))
                .scene((r, hud, t) -> {
                    double[][] eq = decCircle(0, 192);
                    aboveHorizon(r, eq, TEAL, 3f, false);
                    for (int hr = 0; hr < 24; hr++) {
                        double[] p = host.skyEnuRaDec(hr, 0);
                        if (p[2] < 0.02) continue;
                        r.dot(p, 3, TEAL);
                        r.label(p, hr + "h", TEAL, 11.5f, 0, 14);
                    }
                    double[] q = host.skyEnuRaDec(0, 0);
                    if (q[2] > 0) r.label(q, "RA 0h: the March equinox point", TEAL, 12f, 0, 32);
                    double[] eqLabel = host.skyEnuRaDec(host.skyLst() - 1.5, 0);
                    r.label(eqLabel, "celestial equator (Dec 0°)", TEAL, 12.5f, 0, -16);
                    double[] dn = host.skyBody("Deneb"), sb = host.skyBody("Saturn");
                    double[] dnFoot = host.skyEnuRaDec(dn[2], 0);
                    arc(r, dnFoot, host.skyEnu("Deneb"), VIOLET, 3f, false);
                    r.label(lerp(dnFoot, host.skyEnu("Deneb"), 0.5), String.format("Dec %+.0f°", dn[3]).replace('-', '−'), VIOLET, 12.5f, 44, 0);
                    r.label(host.skyEnu("Deneb"), "Deneb", VIOLET, 12.5f, 0, -18);
                    r.ring(host.skyEnu("Saturn"), 11, SUN_C, 2f);
                    hud.title("The equatorial grid", TEAL);
                    placeRows(hud);
                    hud.gap();
                    hud.row("Saturn  RA", hms(sb[2]), SUN_C);
                    hud.row("Saturn  Dec", dms(sb[3]), SUN_C);
                    hud.row("Deneb  RA", hms(dn[2]), VIOLET);
                    hud.row("Deneb  Dec", dms(dn[3]), VIOLET);
                    hud.formula("RA: 0h → 24h eastward (1h = 15°);   Dec: −90° → +90°");
                }));

        s.add(step("Sidereal time and hour angle", """
                The {k:meridian} is the line from north through the zenith to south. A star is
                highest when it crosses it ({k:transit}).

                {k:Local sidereal time} (LST) is simply **the RA that is on your meridian right
                now**. It runs about 4 minutes a day faster than clock time, because Earth must turn
                a little more than once to face the Sun again.

                A target's {k:hour angle} says how long ago it transited:

                $ HA = LST − RA

                HA < 0: still rising in the east, it transits in |HA| hours. HA > 0: already past the
                meridian, sinking in the west.

                > Speed up time and watch Saturn's hour angle count up to zero as it reaches the
                meridian.
                """)
                .sky(() -> view)
                .enter(() -> {
                    atUtm(); evening(); host.setTime(300);
                    host.skyLayers(false, true, true, true);
                    view = new double[]{160, 38, 115};
                })
                .controls(c -> timeSlider(c, "min", 60, 30))
                .scene((r, hud, t) -> {
                    double[] n0 = enu(0, 0), s0 = enu(180, 0), z = v(0, 0, 1);
                    arc(r, n0, z, alpha(INK, 170), 2f, true);
                    arc(r, z, s0, alpha(INK, 170), 2f, true);
                    r.label(enu(180, 62), "meridian", INK, 12.5f, 0, 0);
                    double lst = host.skyLst();
                    double[] sb = host.skyBody("Saturn");
                    double ha = hourAngle(lst, sb[2]);
                    // Saturn's path along its circle of declination, from the meridian to Saturn.
                    int n = 40;
                    double[][] p = new double[n + 1][];
                    for (int i = 0; i <= n; i++) p[i] = host.skyEnuRaDec(lst - ha * i / n, sb[3]);
                    r.polyline(p, false, ORANGE, 3f, false);
                    r.label(p[n / 2], "HA = " + hm(ha), ORANGE, 13f, 0, -16);
                    double[] mer = host.skyEnuRaDec(lst, 0);
                    r.label(mer, "on the meridian now: RA " + hms(lst).substring(0, 6), TEAL, 12f, 0, 18);
                    r.ring(host.skyEnu("Saturn"), 11, SUN_C, 2f);
                    hud.title("Hour angle", ORANGE);
                    placeRows(hud);
                    hud.gap();
                    hud.row("local sidereal time", hms(lst), TEAL);
                    hud.row("Saturn's RA", hms(sb[2]), SUN_C);
                    hud.row("hour angle  LST − RA", hm(ha), ORANGE);
                    hud.row(ha < 0 ? "transits in" : "transited", hm(Math.abs(ha)).substring(1) + (ha < 0 ? "" : " ago"));
                    hud.formula("HA = LST − RA");
                }));

        s.add(step("Planning: can I see Saturn tonight?", """
                Three questions plan any observation.

                **1. Is it up at night?** The Sun's RA tonight is about 12 h (it is the September
                equinox). A target is best placed when its RA is about **12 h away from the Sun's**:
                then it transits in the middle of the night. Saturn's RA is about 0 h 51 m, almost exactly opposite
                the Sun. Saturn reaches {k:opposition} on October 4.

                **2. How high does it get?** At transit its zenith angle is the difference between
                your latitude φ and its declination δ:

                $ altitude at transit = 90° − |φ − δ|

                **3. Any timing constraints?** Moon phase, twilight, a moon of Saturn at its
                greatest elongation...

                > The dashed orange curve is Saturn's path across tonight's sky.
                """)
                .sky(() -> view)
                .enter(() -> {
                    atUtm(); evening(); host.setTime(600);
                    host.skyLayers(true, false, true, true);
                    rts = host.skyRiseTransitSet("Saturn");
                    view = new double[]{150, 30, 130};
                })
                .controls(c -> timeSlider(c, "min", 60, 60))
                .scene((r, hud, t) -> {
                    double[] sb = host.skyBody("Saturn"), sun = host.skyBody("Sun");
                    double lat = host.skyLat(), lst = host.skyLst();
                    aboveHorizon(r, decCircle(sb[3], 240), ORANGE, 2.4f, true);
                    double[] tr = host.skyEnuRaDec(lst, sb[3]);
                    if (sb[0] < 47) {
                        r.dot(tr, 4, ORANGE);
                        r.label(tr, "transit " + host.skyClock(rts[1]), ORANGE, 12.5f, 0, -16);
                    }
                    r.ring(host.skyEnu("Saturn"), 11, SUN_C, 2f);
                    double dRa = ((sb[2] - sun[2]) % 24 + 24) % 24;
                    hud.title("Observing plan: Saturn", SUN_C);
                    placeRows(hud);
                    hud.gap();
                    hud.row("Sun's RA", hms(sun[2]));
                    hud.row("Saturn's RA / Dec", hms(sb[2]).substring(0, 6) + "  /  " + dms(sb[3]).replaceAll("′.*", "′"));
                    hud.row("RA from the Sun", String.format("%.1f h  (12 h = opposite)", dRa), ORANGE);
                    hud.gap();
                    hud.row("rises / transits / sets", host.skyClock(rts[0]) + "  /  " + host.skyClock(rts[1]) + "  /  " + host.skyClock(rts[2]), ORANGE);
                    hud.row("90° − |φ − δ|", String.format("%.1f°", 90 - Math.abs(lat - sb[3])), PERI_C);
                    hud.row("Saturn's altitude now", String.format("%.1f°", sb[0]));
                    hud.formula(String.format("altitude at transit = 90° − |%.1f° − %.1f°| = %.1f°", lat, sb[3], 90 - Math.abs(lat - sb[3])));
                }));

        s.add(step("Check: a star at RA 15h35m", """
                Same evening, 9 pm. The slides ask about a star with **RA = 15h35m02s**. That is
                **Alphecca**, the brightest star in Corona Borealis, marked here in the west.
                """)
                .reviews("Sidereal time and hour angle")
                .sky(() -> view)
                .enter(() -> {
                    atUtm(); evening(); host.setTime(0);
                    host.skyLayers(true, false, true, true);
                    view = new double[]{270, 30, 110};
                })
                .quiz("Could you observe Alphecca tonight, and when?", 0,
                      "The Sun's RA is about 12 h, so a star at 15.6 h is only about 3.6 h east of the Sun. It "
                    + "transits about 3.6 h after the Sun does (mid-afternoon) and is already sinking in the west "
                    + "after dark. Catch it early in the evening, before it sets around midnight.",
                      "Yes, but only in the early evening, in the west",
                      "Yes, all night long",
                      "No, it is only above the horizon in daytime",
                      "Only just before dawn, in the east")
                .why(null,
                     "Stars that are up all night are about 12 h of RA from the Sun, opposite it in the sky. Alphecca's RA is only a few hours from the Sun's.",
                     "It's 9 pm, after dark, and Alphecca is marked above the western horizon, so it is up at night.",
                     "Stars that rise just before dawn are a few hours west of the Sun, at smaller RA. Alphecca's RA is larger than the Sun's: it is east of the Sun.")
                .scene((r, hud, t) -> {
                    double[] a = host.skyEnu("Alphecca"), ab = host.skyBody("Alphecca"), sun = host.skyBody("Sun");
                    r.ring(a, 11, SUN_C, 2f);
                    r.label(a, "Alphecca", SUN_C, 12.5f, 0, -22);
                    hud.title("Alphecca in Corona Borealis", SUN_C);
                    placeRows(hud);
                    hud.gap();
                    hud.row("Alphecca's RA", hms(ab[2]));
                    hud.row("Sun's RA", hms(sun[2]));
                }));

        s.add(step("Check: how high will Saturn get?", """
                Saturn has declination δ ≈ +2.6°, and Mississauga is at latitude φ = 43.5° N.
                """)
                .reviews("Planning: can I see Saturn tonight?")
                .sky(() -> view)
                .enter(() -> {
                    atUtm(); evening(); host.setTime(0);
                    host.skyLayers(true, false, true, true);
                    view = new double[]{140, 32, 130};       // Saturn, still low in the east, and the meridian
                })
                .quiz("What is Saturn's highest altitude as seen from Mississauga?", 1,
                      "At transit the zenith angle is |φ − δ| = 43.5° − 2.6° = 40.9°, so the altitude is "
                    + "90° − 40.9° ≈ 49°. That happens around 2 am (daylight time), when its hour angle is zero.",
                      "2.6°", "About 49°", "43.5°", "About 87°")
                .why("2.6° is Saturn's declination, its angle from the celestial equator, not its height above your horizon.",
                     null,
                     "43.5° is your latitude: the height of the celestial pole, not of Saturn.",
                     "That's how high Saturn would get seen from the equator. At transit the zenith angle is |φ − δ|, and you're at φ = 43.5°.")
                .scene((r, hud, t) -> {
                    double[] sb = host.skyBody("Saturn");
                    aboveHorizon(r, decCircle(sb[3], 240), alpha(ORANGE, 200), 2f, true);
                    double[] n0 = enu(0, 0), s0 = enu(180, 0), z = v(0, 0, 1);
                    arc(r, n0, z, alpha(INK, 150), 1.6f, true);
                    arc(r, z, s0, alpha(INK, 150), 1.6f, true);
                    r.label(enu(180, 70), "meridian", INK, 12f, 0, 0);
                    r.ring(host.skyEnu("Saturn"), 11, SUN_C, 2f);
                    r.label(host.skyEnu("Saturn"), "Saturn now", SUN_C, 12.5f, 0, -22);
                    r.label(host.skyEnuRaDec(host.skyLst() + 3, sb[3]), "its path tonight", ORANGE, 12f, 0, -16);
                    hud.title("Saturn", SUN_C);
                    placeRows(hud);
                    hud.row("Saturn's declination δ", dms(sb[3]).replaceAll("′.*", "′"));
                    hud.row("latitude φ", String.format("%.1f°", host.skyLat()));
                    hud.row("altitude now", String.format("%.1f°", sb[0]));
                }));

        guided(s);
        return new LessonStudio.LessonDef("Beginner", "Reading the Sky",
                "Altitude, azimuth, RA, Dec and planning an observation",
                "Stand on the UTM campus on the evening the slides use, find the celestial pole at your "
              + "latitude, read RA and Dec off the real sky, and plan when Saturn is best placed.",
                new Color(110, 200, 255), s, _ -> { });
    }
}
