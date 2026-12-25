import java.awt.*;
import java.util.List;

/**
 * AST101's guided steps for {@link LessonStudio.OrbitLesson}: the shape of an orbit, eccentricity,
 * perihelion and aphelion, Kepler's second law and the real orbits, with that lesson's orbits.
 */
final class OrbitGuide extends LessonKit {

    final LessonStudio.OrbitLesson o;
    OrbitGuide(LessonStudio.OrbitLesson o) { super(o.host); this.o = o; }

    static final String[] INNER = {"Mercury", "Venus", "Earth", "Mars"};
    static final String[] BODIES = {"Earth", "Mars", "Mercury", "Pluto", "Halley's Comet"};
    static final int[] BODY_OF = {1, 2, 3, 4, 5};             // their places in the lesson's own list
    boolean circles;
    double shown;                                             // the circles fade in
    LessonStudio.Step shapeStep, distStep, speedStep;

    void tick(double dt) { shown = LessonStudio.ease(shown, circles ? 1 : 0, dt, 4); }

    static String mkm(double au) { return String.format("%.0f million km", au * AU / 1e9); }

    void end(LessonStudio.R3 r, double[] p, Color c, String text, int dy) {
        r.line(v(0, 0, 0), p, c, 3.4f);
        r.dot(p, 6, c, -0.05);
        r.label(p, text, c, 14f, 0, dy);
    }
    void now(LessonStudio.R3 r, double[] p, String name, Color c) { r.label(p, name, c, 14f, 0, 34); }

    void playing(LessonStudio.Controls c, String label, double rate) {
        c.play(label, "Pause", () -> host.timeScale() > 0, on -> host.setTime(on ? rate : 0));
    }

    void guided(List<LessonStudio.Step> s) {
        final double MERC = 88 * DAY / 14;                    // one Mercury year in 14 s

        shapeStep = step("What shape is an orbit?", """
                These are the four inner planets on their real paths around the Sun. The path a planet
                follows is its {k:orbit}. They look like circles, but look carefully.
                """)
                .was("Every planet follows an orbit")
                .predict("Which orbit is the least like a circle around the Sun?", 0,
                        "Mercury's. The dashed line is a perfect circle around the Sun. Mercury's orbit is clearly off to one side of it.",
                        () -> circles = true,
                        "Mercury's", "Venus's", "Earth's")
                .tryIt("Turn on the perfect circles. Which planet's orbit fits its circle best?")
                .key("Orbits are not perfect circles. They are slightly stretched circles called {k:ellipses}, and the Sun is a little off-centre.")
                .more("""
                        Johannes Kepler worked this out in 1609 from Tycho Brahe's careful records of Mars.
                        It is called **Kepler's first law**.

                        Venus and Earth have orbits so close to circles that you can't see the difference by
                        eye. Mercury's and Mars's are easier to spot.

                        Time is sped up here: one second is ten days.
                        """)
                .unit(AU).symbols(16)
                .cam(() -> new double[]{0, 0, 1.75 * AU, 35, 20})
                .enter(() -> { host.showOnly(null, INNER); host.setOrbits(true, false); host.setTime(10 * DAY); circles = false; shown = 0; })
                .controls(c -> {
                    c.toggle("Show perfect circles", () -> circles, x -> circles = x);
                    playing(c, "Play", 10 * DAY);
                })
                .scene((r, hud, t) -> {
                    for (String n : INNER) {
                        LessonStudio.OrbitLesson.Planet p = o.new Planet(n);
                        if (shown > 0.02) {
                            double[] x = norm(p.at(0)), up = norm(cross(x, p.at(Math.PI / 2))), y = cross(up, x);
                            double[][] ring = new double[120][];
                            for (int i = 0; i < 120; i++) {
                                double th = 2 * Math.PI * i / 120;
                                ring[i] = add(scaleV(x, p.a() * Math.cos(th)), scaleV(y, p.a() * Math.sin(th)));
                            }
                            r.polyline(ring, true, alpha(planetColor(n), (int) (210 * shown)), 1.8f, true);
                        }
                    }
                    names(r, 16, INNER);
                    hud.title("Distance from the Sun now", ACCENT);
                    for (String n : INNER) hud.row(n, au(o.new Planet(n).r()), planetColor(n));
                    hud.note(circles ? "Dashed: perfect circles centred on the Sun. " + SIZES.substring(0, 40) + "." : SIZES);
                });

        distStep = step("How close does Mercury get to the Sun?", """
                Mercury has the most stretched orbit of all the planets. Each trip around the Sun takes
                it in close and back out again.
                """)
                .was("Perihelion: Mercury's closest point")
                .predict("How much farther out is Mercury at its farthest than at its closest?", 1,
                        "About **1.5 times**: from 46 out to 70 million km. That is a big change for a planet.",
                        () -> { double d = o.daysSincePeri(o.mercury); host.setTime(0); glideTo(host.simTime() + (((44 - d) % 88 + 88) % 88) * DAY, 5); },
                        "Hardly any farther", "About 1.5 times", "About 10 times")
                .tryIt("Move Mercury around its orbit. On which day is it closest? And farthest?")
                .key("{p:Perihelion} is the closest point to the Sun. {a:Aphelion} is the farthest. They are at opposite ends of the orbit.")
                .more("""
                        The names are Greek. _Peri_ means near, _apo_ means away from, and _helios_ is the Sun.

                        Every planet has both points. Earth is closest around January 3 and farthest around
                        July 4, but the difference is only 3%.

                        Mercury takes 88 days to go around once.
                        """)
                .maths("""
                        If **a** is half the long width of the orbit and **e** is its eccentricity,

                        $ closest = a (1 − e)
                        $ farthest = a (1 + e)

                        For Mercury a = 0.387 AU and e = 0.206:

                        closest 0.387 × 0.794 = 0.307 AU, farthest 0.387 × 1.206 = 0.467 AU
                        """)
                .watch(() -> o.mercury.now())
                .unit(AU).symbols(20)
                .cam(o.frame(o.mercury, 25, 0))
                .enter(() -> { host.showOnly(null, "Mercury"); host.setOrbits(true, false); o.scrubTo(o.mercury, 12); })
                .controls(c -> {
                    c.slider("Days since its closest point", 0, 87.9, () -> o.daysSincePeri(o.mercury), x -> o.scrubTo(o.mercury, x), x -> String.format("day %.0f of 88", x));
                    playing(c, "Play", MERC);
                })
                .scene((r, hud, t) -> {
                    LessonStudio.OrbitLesson.Planet m = o.mercury;
                    boolean told = !distStep.predict.open();
                    orbits(r, "Mercury");
                    end(r, m.at(0), PERI_C, told ? "perihelion: " + mkm(m.q()) : "closest", -22);
                    end(r, m.at(Math.PI), APO_C, told ? "aphelion: " + mkm(m.Q()) : "farthest", -22);
                    r.line(v(0, 0, 0), m.now(), alpha(Color.WHITE, 190), 1.8f, true);
                    now(r, m.now(), "Mercury", planetColor("Mercury"));
                    hud.title("Mercury", ACCENT);
                    hud.row("distance from the Sun now", told ? mkm(m.r()) : "?");
                    if (told) {
                        hud.row("closest (perihelion)", mkm(m.q()), PERI_C);
                        hud.row("farthest (aphelion)", mkm(m.Q()), APO_C);
                    }
                    hud.note("Mercury is drawn far too big so you can see it. Its orbit is to scale.");
                });

        LessonStudio.Step stretch = step("How do you describe a stretched orbit?", """
                The violet planet is a **what-if** planet. You decide how stretched its orbit is. Right now
                its orbit is a perfect circle with the Sun in the middle.
                """)
                .was("Stretch it: eccentricity")
                .predict("As you stretch the orbit, where does the Sun end up?", 1,
                        "Off to one side. The Sun sits at a point called a {k:focus}. The more stretched the orbit, the farther that is from the centre.",
                        () -> { o.autoE = false; o.ghost.eGoal = 0.6; },
                        "It stays in the middle", "Off to one side", "Outside the orbit")
                .tryIt("Stretch the orbit all the way. Then try to match Mercury, **0.21**. Does it still look like a circle?")
                .key("**Eccentricity** says how stretched an orbit is. 0 is a perfect circle. Close to 1 is very long and thin.")
                .more("""
                        An ellipse has two foci (the plural of focus). The Sun is at one. There is nothing at
                        the other.

                        You can draw an ellipse with two pins, a loop of string and a pencil. The pins are the
                        foci. The pink and orange lines are that string: together they are always the same length.
                        """)
                .maths("""
                        $ e = c / a

                        **a** is half the long width of the ellipse. **c** is how far the Sun is from the
                        centre.

                        Venus 0.007, Earth 0.017, Mars 0.093, Mercury 0.206, Halley's Comet 0.967
                        """)
                .unit(AU).symbols(13)
                .cam(() -> new double[]{-0.3 * AU, 0, 1.6 * AU, 30, 0})
                .enter(() -> {
                    host.showOnly(null); host.setOrbits(false, false); host.setTime(30 * DAY);
                    o.ghost.a = 1; o.ghost.e = o.ghost.eGoal = 0; o.autoE = false;
                })
                .controls(c -> {
                    c.slider("Stretch the orbit (eccentricity)", 0, 0.85, () -> o.ghost.e, o::userE, x -> String.format("%.2f", x));
                    playing(c, "Play", 30 * DAY);
                })
                .scene((r, hud, t) -> {
                    LessonStudio.OrbitLesson.Ghost g = o.ghost;
                    int f = LessonStudio.OrbitLesson.PATH | LessonStudio.OrbitLesson.BODY_DOT;
                    double c = g.a * g.e;
                    double[] mid = v(-c, 0, 0), other = v(-2 * c, 0, 0), p = g.now();
                    o.draw(r, g, f);
                    r.dot(p, 11, new Color(200, 170, 255), -0.05);
                    r.label(p, "what-if planet", VIOLET, 14f, 0, -26);
                    r.dot(mid, 4, INK);
                    if (g.e > 0.12) {
                        r.line(p, v(0, 0, 0), PINK, 2f);
                        r.line(p, other, ORANGE, 2f);
                        r.ring(other, 7, SUN_C, 2f);
                        r.label(other, "empty focus", SUN_C, 14f, 0, 24);
                        r.label(mid, "centre", INK, 14f, 0, -18);
                    }
                    r.label(v(0, 0, 0), "Sun", SUN_C, 14f, 0, 36);
                    hud.title("What-if orbit", VIOLET);
                    hud.row("eccentricity", String.format("%.2f", g.e), SUN_C);
                    hud.row("shape", g.e < 0.02 ? "a circle" : g.e < 0.15 ? "looks like a circle" : g.e < 0.45 ? "stretched" : "long and thin");
                    hud.row("closest to the Sun", au(g.q()), PERI_C);
                    hud.row("farthest", au(g.Q()), APO_C);
                });

        speedStep = step("Where does a planet move fastest?", """
                Mercury again. The white dots split its orbit into **equal times**: it takes 5½ days to go
                from any dot to the next.
                """)
                .was("Fast near the Sun, slow far away")
                .predict("Where on its orbit does Mercury move fastest?", 0,
                        "Closest to the Sun, where the Sun pulls hardest. The dots there are far apart: more distance in the same time.",
                        () -> host.setTime(MERC),
                        "Closest to the Sun", "Farthest from the Sun", "The same speed everywhere")
                .tryIt("Play the orbit and watch the green arrow. It gets longer when Mercury speeds up.")
                .key("A planet moves fastest at its closest point and slowest at its farthest. This is {k:Kepler's second law}.")
                .more("""
                        Every coloured slice has the **same area**. Near the Sun the slices are short and fat.
                        Far away they are long and thin.

                        Kepler said it this way: the line from the Sun to a planet sweeps out equal areas in
                        equal times.

                        It is like a skateboarder in a bowl: fastest at the bottom, slowest at the top.
                        """)
                .maths("""
                        The speeds go the opposite way to the distances:

                        $ fastest / slowest = farthest / closest

                        For Mercury: 59.0 / 38.9 = 1.52, and 69.8 / 46.0 = 1.52.
                        """)
                .watch(() -> o.mercury.now())
                .unit(AU).symbols(20)
                .cam(o.frame(o.mercury, 20, 0))
                .enter(() -> { host.showOnly(null, "Mercury"); host.setOrbits(true, false); o.scrubTo(o.mercury, 24); })
                .controls(c -> {
                    c.slider("Days since its closest point", 0, 87.9, () -> o.daysSincePeri(o.mercury), x -> o.scrubTo(o.mercury, x), x -> String.format("day %.0f of 88", x));
                    playing(c, "Play the orbit", MERC);
                })
                .scene((r, hud, t) -> {
                    LessonStudio.OrbitLesson.Planet m = o.mercury;
                    orbits(r, "Mercury");
                    o.drawEqualTimes(r, m);
                    double[] p = m.now(), q = m.at(m.E() + 1e-3);
                    double sp = m.speed(m.r());
                    boolean told = !speedStep.predict.open();
                    r.label(m.at(0), "closest", PERI_C, 14f, 0, -20);
                    r.label(m.at(Math.PI), "farthest", APO_C, 14f, 0, -20);
                    if (told) {
                        double[] tip = add(p, scaleV(norm(sub(q, p)), 0.2 * Math.pow(sp / 47, 2.2)));
                        r.arrow(p, tip, GREEN, 4f);
                        r.label(tip, String.format("%.0f km/s", sp), GREEN, 15f, 0, -16);
                    }
                    now(r, p, "Mercury", planetColor("Mercury"));
                    hud.title("Mercury's speed", GREEN);
                    hud.row("now", told ? String.format("%.0f km/s", sp) : "?", GREEN);
                    if (told) {
                        hud.row("at its closest", String.format("%.0f km/s", m.speed(m.q())), PERI_C);
                        hud.row("at its farthest", String.format("%.0f km/s", m.speed(m.Q())), APO_C);
                    }
                    hud.note("Mercury is drawn far too big so you can see it. Its orbit is to scale.");
                });

        LessonStudio.Step real = step("Do all orbits look the same?", """
                This is the orbit of **Halley's Comet**, which visits us about every 76 years. The small
                circle near the Sun is Earth's orbit.
                """)
                .was("Real orbits in our Solar System")
                .predict("Where does the comet spend most of its 76 years?", 2,
                        "Far away, where it crawls along. It rushes past the Sun in just a few months.",
                        () -> o.timeFor(o.bodyOrbit(o.body), 14),
                        "Close to the Sun", "It spends equal time everywhere", "Far from the Sun")
                .tryIt("Visit each orbit. Which one is most like a circle?")
                .key("Planets have almost circular orbits. Many comets have long, thin ones, so they are rarely close to the Sun.")
                .more("""
                        Halley's Comet was last near the Sun in 1986. It comes back in **2061**.

                        Pluto's orbit is stretched and tilted. For 20 years of each 248-year trip it is closer to the
                        Sun than Neptune.

                        Each orbit here plays in 14 seconds, whatever its real length.
                        """)
                .unit(AU).symbols(14)
                .cam(() -> o.frame(o.bodyOrbit(o.body), 35, 0).get())
                .enter(() -> { o.selectBody(5); host.setOrbits(true, false); host.setTime(0); })
                .controls(c -> {
                    c.choices("Fly to", BODIES, () -> o.body - 1, k -> { o.selectBody(BODY_OF[k]); host.setOrbits(true, false); o.timeFor(o.bodyOrbit(o.body), 14); });
                    c.play("Play", "Pause", () -> host.timeScale() > 0, on -> { if (on) o.timeFor(o.bodyOrbit(o.body), 14); else host.setTime(0); });
                })
                .scene((r, hud, t) -> {
                    LessonStudio.OrbitLesson.Orbit b = o.bodyOrbit(o.body);
                    String n = BODIES[o.body - 1];
                    double[] p = b.now();
                    orbits(r, "Earth");
                    if (o.body < 5) orbits(r, n); else { double[][] q = new double[240][]; for (int i = 0; i < 240; i++) q[i] = b.at(2 * Math.PI * i / 240); r.polyline(q, true, new Color(190, 235, 255, 170), 2f, false); }
                    end(r, b.at(0), PERI_C, o.body == 5 ? "" : "closest", -20);
                    end(r, b.at(Math.PI), APO_C, "farthest", -20);
                    if (o.body == 5) { r.dot(p, 6, new Color(190, 235, 255), -0.05); r.ring(p, 11, new Color(190, 235, 255), 2f); }
                    now(r, p, n, o.body == 5 ? new Color(190, 235, 255) : planetColor(n));
                    hud.title(n, ACCENT);
                    hud.row("one trip around the Sun", b.periodYears() < 1.5 ? String.format("%.0f days", b.periodYears() * 365.25) : String.format("%.0f years", b.periodYears()));
                    hud.row("closest to the Sun", au(b.q()), PERI_C);
                    hud.row("farthest", au(b.Q()), APO_C);
                    hud.row("eccentricity", String.format("%.2f", b.e()));
                    hud.note("1 AU is the distance from the Sun to Earth. " + (o.body == 5 ? "The comet is drawn far too big." : "Planets are drawn far too big."));
                });

        ast101(s, shapeStep, stretch, distStep, speedStep, real,
                step("Check: where is it fastest?", """
                        A planet goes around the Sun. The white dots show where it is every few days.
                        """)
                .reviews("Where does a planet move fastest?")
                .unit(AU).symbols(20)
                .cam(o.frame(o.mercury, 20, 0))
                .enter(() -> { host.showOnly(null, "Mercury"); host.setOrbits(true, false); o.scrubTo(o.mercury, 60); })
                .quiz("At which point is the planet moving fastest?", 1,
                      "At B, closest to the Sun. The dots there are farthest apart, so the planet covers more distance in the same time.",
                      "At A, far from the Sun", "At B, close to the Sun", "The same at A and B")
                .why("Look at the dots near A. They are close together, so the planet doesn't get far each day.",
                     null,
                     "Look at the dots. If the speed never changed, they would be evenly spaced.")
                .scene((r, hud, t) -> {
                    orbits(r, "Mercury");
                    o.drawEqualTimes(r, o.mercury);
                    double[] b = o.mercury.at(0), a = o.mercury.at(Math.PI);
                    r.ring(a, 12, SUN_C, 2.6f); r.label(a, "A", SUN_C, 20f, 0, -28);
                    r.ring(b, 12, SUN_C, 2.6f); r.label(b, "B", SUN_C, 20f, 0, -28);
                }),

                step("Check: a new comet", """
                        The violet path is the orbit of a newly found comet. The blue path near the Sun is
                        Earth's orbit.
                        """)
                .reviews("How do you describe a stretched orbit?")
                .unit(AU).symbols(10)
                .cam(() -> new double[]{-9 * AU, 0, 11.5 * AU, 30, 0})
                .enter(() -> {
                    host.showOnly(null, "Earth"); host.setOrbits(true, false);
                    o.ghost.a = 10; o.ghost.e = o.ghost.eGoal = 0.9; o.autoE = false; host.setTime(2 * YEAR);
                })
                .quiz("What is this comet's eccentricity?", 2,
                      "The orbit is long and thin with the Sun near one end, so its eccentricity is close to 1.",
                      "0", "About 0.02", "About 0.9", "About 10")
                .why("0 is a perfect circle. This orbit is long and thin.",
                     "0.02 is like Earth's orbit, which looks like a circle.",
                     null,
                     "A closed orbit's eccentricity is always between 0 and 1.")
                .scene((r, hud, t) -> {
                    o.draw(r, o.ghost, LessonStudio.OrbitLesson.PATH | LessonStudio.OrbitLesson.BODY_DOT);
                    r.label(o.ghost.now(), "comet", VIOLET, 14f, 0, -22);
                    names(r, 10, "Earth");
                    r.label(v(0, 0, 0), "Sun", SUN_C, 14f, 0, 34);
                }),

                step("Check: distance and the seasons", """
                        It is January 3. Earth is at **perihelion**, its closest point to the Sun, and it is
                        winter in Canada.
                        """)
                .reviews("How close does Mercury get to the Sun?")
                .unit(AU).symbols(21)
                .cam(() -> new double[]{0, 0, 1.3 * AU, 25, 0})
                .enter(() -> { host.showOnly(null, "Earth"); host.setOrbits(true, false); host.goToDate(2026, 1, 3); host.setTime(0); })
                .quiz("What does that tell you about the seasons?", 0,
                      "We are closest to the Sun in the middle of winter, so distance can't be the cause. The seasons come from the "
                    + "tilt of Earth's axis. Earth's distance changes by only 3% over the year.",
                      "They aren't caused by our distance from the Sun",
                      "Winter comes when we are far from the Sun",
                      "Earth's orbit is very stretched")
                .why(null,
                     "Perihelion is the **closest** point, and it happens in January.",
                     "Look at the orbit: it is almost a circle.")
                .scene((r, hud, t) -> {
                    LessonStudio.OrbitLesson.Planet e = o.earth;
                    orbits(r, "Earth");
                    end(r, e.at(0), PERI_C, "January 3: " + mkm(e.q()), -30);
                    end(r, e.at(Math.PI), APO_C, "July 4: " + mkm(e.Q()), -22);
                    hud.note("Earth is drawn far too big so you can see it. Its orbit is to scale.");
                }));

        ast101(s, stretch.exam("A perfect circle", """
                        This planet's orbit has an eccentricity of exactly **0**: a perfect circle, with the Sun in
                        the middle.
                        """, null, () -> { })
                .quiz("How does the planet's speed change as it goes around?", 0,
                      "It is always at the same distance, so the Sun always pulls equally hard and the speed never changes. A planet speeds up only when it gets closer to the Sun.",
                      "It doesn't change", "It is fastest on one side", "It slows down on every trip", "It speeds up on every trip")
                .why(null,
                     "That happens in a **stretched** orbit, where one side is closer to the Sun.",
                     "Nothing in space slows it down. What makes a planet speed up or slow down?",
                     "A planet speeds up as it gets closer to the Sun. Does this one get closer?"));
    }
}
