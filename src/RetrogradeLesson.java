import java.awt.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Lesson: Mars Goes Backwards (AST101 Day 9). The real retrograde loop of Mars around its 2027
 * opposition, plotted night by night against the stars; the same months seen from above, where
 * the backward drift is just Earth overtaking Mars on the inside lane; and the phases of Venus that
 * Galileo saw, which an Earth-centred sky can't make.
 */
final class RetrogradeLesson extends LessonKit {

    RetrogradeLesson(LessonStudio.Host host) { super(host); }

    /** The 2027 opposition (Feb 19), and the span of Mars's track around it. */
    static final double OPP = MoonLesson.secondsOf(2027, 2, 19), SPAN0 = OPP - 125 * DAY, SPAN1 = OPP + 115 * DAY;
    static final int NIGHTS = 241;
    double[][] track;              // Mars's {RA h, Dec °} each night
    int station1 = -1, station2 = -1;
    double night;                  // the play head: nights since the track starts
    boolean playing = true;
    double[] skyView = {180, 45, 40};
    double[] camGoal = {0, 0, 2.3 * AU, 8, 0};

    void sampleTrack() {
        if (track != null) return;
        track = new double[NIGHTS][];
        for (int i = 0; i < NIGHTS; i++) {
            double[] b = host.skyBodyAt("Mars", SPAN0 + (SPAN1 - SPAN0) * i / (NIGHTS - 1));
            track[i] = new double[]{b[2], b[3]};
        }
        // The stations: where the right ascension stops growing, and where it starts again.
        for (int i = 1; i < NIGHTS - 1; i++) {
            double d0 = dRa(i - 1, i), d1 = dRa(i, i + 1);
            if (station1 < 0 && d0 > 0 && d1 <= 0) station1 = i;
            else if (station1 >= 0 && station2 < 0 && d0 < 0 && d1 >= 0) station2 = i;
        }
    }
    double dRa(int a, int b) { return Math.IEEEremainder(track[b][0] - track[a][0], 24); }
    double tOf(double i) { return SPAN0 + (SPAN1 - SPAN0) * i / (NIGHTS - 1); }
    static String date(double t) {
        return LocalDateTime.of(2000, 1, 1, 12, 0).plusSeconds(Math.round(t)).format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH));
    }

    void tick(double dt) {
        if (playing && track != null) night = (night + dt * 12) % NIGHTS;     // 12 nights a second
    }

    /** Where the ray from p along u leaves a sphere of radius R about the Sun. */
    static double[] toBackdrop(double[] p, double[] u, double R) {
        double pu = dot(p, u), s = -pu + Math.sqrt(Math.max(0, pu * pu - dot(p, p) + R * R));
        return add(p, scaleV(u, s));
    }

    int venusView;                 // 0 = through a telescope, 1 = from above
    LessonStudio.Step venusStep;

    /**
     * The telescope: look at the real Venus from the Earth's side at a fixed magnification (an 80″
     * field), so the sim's rendering shows its real phase and its real change in apparent size.
     */
    void frameVenus() {
        if (venusView == 1) { camGoal = new double[]{0, 0, 1.25 * AU, 10, 0}; return; }
        double now = host.simTime();
        double[] toEarth = sub(pos(host.stateAt("Earth", now)), pos(host.stateAt("Venus", now)));
        double[] u = norm(toEarth);
        camGoal = new double[]{0, 0, len(toEarth) * Math.tan(40 * ARCSEC),
                Math.toDegrees(Math.acos(clamp(u[2], -1, 1))), Math.toDegrees(Math.atan2(u[0], u[1])), 0};
    }

    /** Venus's lit fraction, angular diameter (″) and whether it is east of the Sun (an evening star). */
    double[] venus(double t) {
        double[] e = pos(host.stateAt("Earth", t)), v = pos(host.stateAt("Venus", t));
        double[] toSun = scaleV(v, -1), toEarth = sub(e, v);
        double i = Math.toRadians(sep(toSun, toEarth)), d = len(toEarth);
        double ahead = ((eclLon(sub(v, e)) - eclLon(scaleV(e, -1))) % 360 + 360) % 360;
        return new double[]{(1 + Math.cos(i)) / 2, 2 * 6.0518e6 / d / ARCSEC, ahead < 180 ? 1 : 0, d};
    }

    // ---- AST101: the guided steps ----

    LessonStudio.Step loopStep, passStep;

    /** Mars's {ecliptic longitude°, latitude°} from Earth on each night of the track. */
    double[][] eclTrack;
    void sampleEcl() {
        if (eclTrack != null) return;
        eclTrack = new double[NIGHTS][];
        for (int i = 0; i < NIGHTS; i++) eclTrack[i] = marsEcl(tOf(i));
    }
    double[] marsEcl(double t) {
        double[] d = sub(pos(host.stateAt("Mars", t)), pos(host.stateAt("Earth", t)));
        return new double[]{eclLon(d), Math.toDegrees(Math.asin(d[2] / len(d)))};
    }
    /** What we see from Earth: Mars's track against the stars so far, east to the left. */
    void trackInset(Graphics2D g, Rectangle b, boolean back) {
        double lo = 999, hi = -999, la = 99, ha = -99, l0 = eclTrack[0][0];
        double[] x = new double[NIGHTS], y = new double[NIGHTS];
        for (int i = 0; i < NIGHTS; i++) {
            x[i] = Math.IEEEremainder(eclTrack[i][0] - l0, 360); y[i] = eclTrack[i][1];
            lo = Math.min(lo, x[i]); hi = Math.max(hi, x[i]); la = Math.min(la, y[i]); ha = Math.max(ha, y[i]);
        }
        double k = (b.width - 36) / (hi - lo), cy = b.getCenterY() - 6, mid = (la + ha) / 2;
        java.util.Random rnd = new java.util.Random(4);
        for (int i = 0; i < 70; i++) {
            g.setColor(alpha(Color.WHITE, 50 + rnd.nextInt(110)));
            double d = 1 + rnd.nextDouble() * 1.3;
            g.fill(new java.awt.geom.Ellipse2D.Double(b.x + rnd.nextDouble() * b.width, b.y + rnd.nextDouble() * b.height, d, d));
        }
        double now = clamp((host.simTime() - SPAN0) / (SPAN1 - SPAN0) * (NIGHTS - 1), 0, NIGHTS - 1);
        g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        double px = 0, py = 0;
        for (int i = 0; i <= (int) now; i++) {
            double qx = b.getMaxX() - 18 - (x[i] - lo) * k, qy = cy - (y[i] - mid) * k;
            g.setColor(i > 0 && x[i] < x[i - 1] ? APO_C : GREEN);
            if (i > 0) g.draw(new java.awt.geom.Line2D.Double(px, py, qx, qy));
            px = qx; py = qy;
        }
        g.setColor(planetColor("Mars"));
        g.fill(new java.awt.geom.Ellipse2D.Double(px - 6, py - 6, 12, 12));
        g.setFont(LessonStudio.uiFont(Font.BOLD, 12f));
        g.setColor(back ? APO_C : GREEN);
        String s = back ? "moving backward" : "moving forward";
        g.drawString(s, (float) (b.getCenterX() - g.getFontMetrics().stringWidth(s) / 2.0), (float) b.getMaxY() - 6);
    }

    void guided(List<LessonStudio.Step> s) {
        loopStep = step("What path does Mars take across the stars?", """
                Every night Mars is in a slightly different place among the stars. Suppose you marked its
                place on a star map **every night for eight months**.
                """)
                .was("Mars goes backwards")
                .predict("What would your line of marks look like?", 1,
                        "It has a loop! Mars stops, goes backward for about 80 nights, stops again and carries on. This is {k:retrograde motion}.",
                        () -> { night = 0; playing = true; },
                        "A straight line", "A line with a loop in it", "A full circle")
                .tryIt("Slide through the nights. On what date does Mars start going backward?")
                .key("Planets usually drift east against the stars. Now and then one goes backward for a while. This is **retrograde motion**.")
                .more("""
                        The word planet comes from the Greek for wanderer. This backward drift puzzled
                        astronomers for 2,000 years.

                        It is slow. You wouldn't notice it in one evening, only by comparing nights. (Everything
                        in the sky also moves from east to west each night, because Earth spins.)

                        These are Mars's real positions from October 2026 to June 2027, among the stars of Leo
                        and Cancer. East is on the left, as it is when you face south.
                        """)
                .watch(() -> track == null ? null : host.skyEnuRaDec(track[(int) Math.round(night)][0], track[(int) Math.round(night)][1]))
                .sky(() -> skyView)
                .enter(() -> {
                    host.skyPlace(UTM, UTM_LAT, UTM_LON, TORONTO);
                    sampleTrack();
                    host.goToUTC(2026, 2, 19, 5, 0);          // the same stars a year before: no Moon, and Mars itself is elsewhere
                    host.setTime(0);
                    host.skyLayers(false, false, true, true); host.skyBodyNames(false);
                    double[] mid = norm(add(host.skyEnuRaDec(track[0][0], track[0][1]), host.skyEnuRaDec(track[NIGHTS - 1][0], track[NIGHTS - 1][1])));
                    mid = norm(add(mid, host.skyEnuRaDec(track[NIGHTS / 2][0], track[NIGHTS / 2][1])));
                    skyView = new double[]{Math.round(azOf(mid)), Math.round(altOf(mid)), 38};
                    night = 0; playing = false;
                })
                .controls(c -> {
                    c.slider("Night", 0, NIGHTS - 1, () -> night, x -> { night = x; playing = false; }, x -> date(tOf(x)));
                    c.play("Play the nights", "Pause", () -> playing, x -> playing = x);
                })
                .scene((r, hud, t) -> {
                    int k = (int) Math.round(night);
                    double[] prev = null;
                    for (int i = 0; i <= k; i++) {
                        double[] p = host.skyEnuRaDec(track[i][0], track[i][1]);
                        boolean b = i > 0 && dRa(i - 1, i) < 0;
                        if (prev != null) r.line(prev, p, b ? APO_C : GREEN, 3.4f, false);
                        prev = p;
                    }
                    if (k > station1) r.label(host.skyEnuRaDec(track[station1][0], track[station1][1]), "stops, goes back", APO_C, 14f, -84, 6);
                    if (k > station2) r.label(host.skyEnuRaDec(track[station2][0], track[station2][1]), "goes forward again", GREEN, 14f, 92, 6);
                    r.dot(prev, 7, planetColor("Mars"));
                    r.ring(prev, 13, SUN_C, 2.4f);
                    r.label(prev, "Mars", SUN_C, 15f, 0, 30);
                    boolean back = k > 0 && dRa(k - 1, k) < 0;
                    hud.title("Mars, one night at a time", ACCENT);
                    hud.row("night", date(tOf(night)));
                    hud.row("moving", back ? "backward (west)" : "forward (east)", back ? APO_C : GREEN);
                });

        passStep = step("Why does Mars seem to back up?", """
                Now look down from above. Earth is on the inside track and moves faster than Mars. The
                yellow line is where **we** look to see Mars.
                """)
                .was("Earth overtakes Mars")
                .predict("Earth is about to pass Mars. What does Mars really do?", 1,
                        "Mars keeps going forward. As we pass, our line of sight swings backward, like a slower car that seems to slide back.",
                        () -> { jumpTo(OPP - 75 * DAY); host.setTime(9 * DAY); },
                        "It turns around and goes back", "It keeps going forward", "It stops and waits")
                .tryIt("Play it and watch both views. Where is Earth when Mars seems to go backward?")
                .key("Mars never goes backward. It only **looks** that way when the faster Earth passes it on the inside.")
                .more("""
                        Earth catches up with Mars every 26 months. At the middle of the backward stretch the Sun,
                        Earth and Mars are in line. This is called {k:opposition}, and it is when Mars is closest
                        and brightest.

                        In 1543 Copernicus used this simple explanation to argue that the planets go around the
                        Sun. The older Earth-centred system needed circles on top of circles.
                        """)
                .watch(() -> scaleV(pos(host.state("Earth")), 1 / AU))
                .unit(AU).symbols(17)
                .cam(() -> new double[]{0, 0, 2.75 * AU, 5, 0})
                .enter(() -> {
                    sampleEcl();
                    host.showOnly(null, "Earth", "Mars"); host.setOrbits(true, false);
                    jumpTo(OPP - 75 * DAY); host.setTime(0);
                })
                .live(() -> loop(SPAN0, SPAN1 - SPAN0))
                .controls(c -> dates(c, "Date", () -> SPAN0, SPAN1 - SPAN0, 9 * DAY, t -> day(t), "Play"))
                .scene((r, hud, t) -> {
                    double now = host.simTime(), R = 2.55;
                    double[] prev = null;
                    for (int k = 12; k >= 0; k--) {
                        double tk = now - k * 10 * DAY;
                        if (tk < SPAN0) continue;
                        double[] e = scaleV(pos(host.stateAt("Earth", tk)), 1 / AU), m = scaleV(pos(host.stateAt("Mars", tk)), 1 / AU);
                        double[] end = toBackdrop(e, norm(sub(m, e)), R);
                        if (k > 0) r.line(e, end, alpha(INK, 90 - 6 * k), 1f, false);
                        else {
                            r.line(e, end, SUN_C, 2.6f, false);
                            r.dot(end, 7, planetColor("Mars"));
                            r.label(end, "where we see Mars", SUN_C, 14f, 0, end[1] > 0 ? -20 : 22);
                        }
                        prev = end;
                    }
                    java.util.Random rnd = new java.util.Random(11);
                    for (int i = 0; i < 150; i++) {
                        double th = 2 * Math.PI * rnd.nextDouble(), q = R + 0.02 + 0.13 * rnd.nextDouble();
                        r.dot(v(q * Math.cos(th), q * Math.sin(th), 0), 1 + rnd.nextDouble() * 1.4, alpha(Color.WHITE, 90 + rnd.nextInt(150)));
                    }
                    names(r, 17, "Earth", "Mars");
                    double[] a = marsEcl(now), z = marsEcl(now + DAY);
                    boolean back = Math.IEEEremainder(z[0] - a[0], 360) < 0;
                    hud.title("Seen from above", ACCENT);
                    hud.row("date", day(now));
                    hud.row("Mars really moves", "forward", GREEN);
                    hud.row("we see it move", passStep.predict.open() ? "?" : back ? "backward" : "forward", back ? APO_C : GREEN);
                    if (!passStep.predict.open()) hud.inset("What we see from Earth", 270, 190, (g, b) -> trackInset(g, b, back));
                    hud.note("Planets are drawn far too big. The real stars are vastly farther away than this ring.");
                });

        LessonStudio.Step phases = step("What does Venus look like in a telescope?", """
                In 1610 Galileo aimed his small telescope at Venus and drew what he saw. This is the real
                Venus as seen from Earth. The box shows where it is.
                """)
                .was("Venus has phases")
                .predict("When Venus comes close to us, what does it look like?", 0,
                        "A big, thin crescent. When it is close it is between us and the Sun, so most of its sunlit side faces away.",
                        () -> { host.setTime(0); glideTo(secondsOf(2026, 10, 4, 0, 0), 8); },
                        "Big, with a thin crescent lit", "Big and fully lit", "Small and fully lit")
                .tryIt("Slide through the months. Where is Venus when it looks small and nearly full?")
                .key("Venus shows phases, like the Moon. It looks nearly full only when it is **beyond the Sun**, so it must orbit the Sun.")
                .more("""
                        In the old Earth-centred system Venus always stayed between us and the Sun. Then it could
                        never look nearly full. Galileo's drawings were some of the first strong evidence that
                        the planets go around the Sun.

                        The view never zooms, so the change in size is real. Venus is six times closer to us at
                        its nearest than at its farthest.
                        """)
                .watch(() -> scaleV(pos(host.state("Venus")), 1 / AU))
                .unit(AU)
                .cam("Venus", () -> camGoal)
                .enter(() -> {
                    host.showOnly(null, "Venus", "Earth"); host.setOrbits(false, false);
                    venusView = 0;
                    jumpTo(secondsOf(2026, 4, 20, 0, 0)); host.setTime(0); frameVenus();
                })
                .live(() -> { loop(VENUS0, VENUS_SPAN); frameVenus(); })
                .controls(c -> dates(c, "Date", () -> VENUS0, VENUS_SPAN, 14 * DAY, t -> month(t), "Play"))
                .scene((r, hud, t) -> {
                    double[] vn = venus(host.simTime());
                    hud.title("Venus from Earth", ACCENT);
                    hud.row("date", day(host.simTime()));
                    hud.row("lit part we see", String.format("%.0f%%", 100 * vn[0]), SUN_C);
                    hud.row("distance from us", String.format("%.0f million km", vn[3] / 1e9));
                    insetAbove(hud, "Seen from above", "Earth", "Venus");
                });

        ast101(s, loopStep, passStep, phases,
                step("Check: when Mars goes backward", """
                        Mars looks as if it goes backward for about 80 days, once every 26 months.
                        """)
                .reviews("Why does Mars seem to back up?")
                .unit(AU).symbols(18)
                .cam(() -> new double[]{0, 0, 1.95 * AU, 5, 0})
                .enter(() -> { host.showOnly(null, "Earth", "Mars"); host.setOrbits(true, false); jumpTo(OPP); host.setTime(0); })
                .quiz("When does this happen?", 0,
                      "It happens when Earth passes Mars on the inside, as in this picture. Our line of sight swings backward, but Mars "
                    + "keeps going forward.",
                      "When Earth passes Mars", "When Mars stops and turns around", "When Mars is behind the Sun", "Every night around midnight")
                .why(null,
                     "Mars never turns around. Only our view of it changes.",
                     "Then Mars is on the far side of its orbit, and we aren't passing it.",
                     "Every night the whole sky moves west because Earth spins. This is a slow drift against the stars, over weeks.")
                .scene((r, hud, t) -> names(r, 18, "Earth", "Mars")),

                step("Check: a small, nearly full Venus", """
                        Through a telescope, Venus looks **small** and almost **fully lit**. A, B and C mark three
                        places on its orbit.
                        """)
                .reviews("What does Venus look like in a telescope?")
                .unit(AU).symbols(18)
                .cam(() -> sunGoal(0, 0, 0, 1.3 * AU, 5, 0))
                .enter(() -> { host.showOnly(null, "Earth"); host.setOrbits(true, false); host.goToUTC(2026, 6, 1, 0, 0); host.setTime(0); })
                .quiz("Where is Venus?", 2,
                      "At C, beyond the Sun. From there its sunlit side faces us, and it looks small because it is far away.",
                      "Between Earth and the Sun (A)", "Beside the Sun (B)", "Beyond the Sun (C)")
                .why("From A its dark side would face us, and it would look big because it is close.",
                     "From B we would see it about half lit.",
                     null)
                .scene((r, hud, t) -> {
                    double[] e = norm(scaleV(pos(host.state("Earth")), 1 / AU));
                    double lon = Math.atan2(e[1], e[0]), q = 0.723;
                    double[] off = {Math.toRadians(8), Math.toRadians(62), Math.toRadians(168)};
                    double[][] ring = new double[120][];
                    for (int i = 0; i < 120; i++) ring[i] = v(q * Math.cos(2 * Math.PI * i / 120), q * Math.sin(2 * Math.PI * i / 120), 0);
                    r.polyline(ring, true, alpha(planetColor("Venus"), 170), 1.8f, false);
                    for (int i = 0; i < 3; i++) {
                        double[] p = v(q * Math.cos(lon + off[i]), q * Math.sin(lon + off[i]), 0);
                        r.dot(p, 9, planetColor("Venus"));
                        r.label(p, "ABC".substring(i, i + 1), SUN_C, 20f, 0, -26);
                    }
                    names(r, 18, "Earth");
                }));

        ast101(s, passStep.exam("Does Jupiter back up too?", """
                        Mars seems to go backward for a while about every two years. Jupiter also goes around the Sun
                        outside Earth's orbit, and it moves even more slowly than Mars.
                        """, null, () -> { jumpTo(OPP - 75 * DAY); host.setTime(9 * DAY); })
                .quiz("Does Jupiter ever seem to go backward?", 1,
                      "Earth is on the inside and moves faster, so it passes Jupiter about once a year, just as it passes Mars here. Each time, our line of sight swings backward.",
                      "No, only Mars does that", "Yes, each time Earth passes it", "Yes, when it turns around in its orbit", "No, it is too far away")
                .why("What makes Mars seem to back up? See if the same thing happens with Jupiter.",
                     null,
                     "No planet turns around in its orbit. They always go the same way around the Sun.",
                     "Jupiter's loops are smaller, but they are there. Think about what Earth does."));
    }
    /** Venus's trip from one pass behind the Sun to the next. */
    static final double VENUS0 = secondsOf(2026, 1, 20, 0, 0), VENUS_SPAN = 560 * DAY;

    LessonStudio.LessonDef build() {
        List<LessonStudio.Step> s = new ArrayList<>();

        guided(s);
        return new LessonStudio.LessonDef("Beginner", "Mars Goes Backwards",
                "Retrograde motion and the phases of Venus",
                "Watch the real Mars loop backward against the stars around its 2027 opposition, see from "
              + "above that it's just Earth overtaking it, and follow Venus through the phases Galileo saw.",
                new Color(255, 140, 110), s, this::tick);
    }
}
