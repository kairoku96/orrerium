import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Lesson: Jupiter's Moons in Step (AST101 Days 25–27). The four Galilean moons on their real orbits:
 * Kepler's third law around Jupiter, and the 1 : 2 : 4 resonance of Io, Europa and Ganymede, shown by
 * where their meetings fall and by the Laplace angle λ_Io − 3λ_Europa + 2λ_Ganymede, which the real
 * moons hold at 180°.
 */
final class JupiterMoonsLesson extends LessonKit {

    JupiterMoonsLesson(LessonStudio.Host host) { super(host); }

    static final double MMU = 1e6;                                       // scene unit: 1000 km
    static final String[] MOONS = WeighLesson.GALILEAN;
    static final double[] P = WeighLesson.P_GAL;
    static final Color[] MOON_C = WeighLesson.MOON_C;
    double[][][] paths = new double[4][][];                              // each moon's orbit about Jupiter (m)
    double t0;                                                           // when the step began (sim s)
    double prevIE = Double.NaN, prevEG = Double.NaN;                     // last frame's angle between the pairs
    final List<double[]> meetIE = new ArrayList<>(), meetEG = new ArrayList<>();   // where the pairs met (m, about Jupiter)
    double[] camGoal = {0, 0, 2.2e9, 12, 0};

    double[] rel(String moon, double t) { return sub(pos(host.stateAt(moon, t)), pos(host.stateAt("Jupiter", t))); }
    static double lon(double[] p) { return Math.atan2(p[1], p[0]); }

    void trace() {
        double t = host.simTime();
        for (int k = 0; k < 4; k++) {
            int n = 120;
            paths[k] = new double[n][];
            for (int i = 0; i < n; i++) paths[k][i] = rel(MOONS[k], t + P[k] * DAY * i / n);
        }
    }

    void start() {
        t0 = host.simTime();
        prevIE = prevEG = Double.NaN;
        meetIE.clear(); meetEG.clear();
    }

    void drawOrbits(LessonStudio.R3 r, double[] jk, int n) {
        for (int k = 0; k < n; k++) {
            double[][] p = new double[paths[k].length][];
            for (int i = 0; i < p.length; i++) p[i] = add(jk, scaleV(paths[k][i], 1 / MMU));
            r.polyline(p, true, alpha(MOON_C[k], 110), 1.3f, false);
        }
    }

    /** Record where a pair of moons meets (the inner one passing the outer), as the angle between them wraps. */
    double meet(double prev, double[] inner, double[] outer, List<double[]> out) {
        double d = Math.IEEEremainder(lon(inner) - lon(outer), 2 * Math.PI);
        if (!Double.isNaN(prev) && prev < 0 && d >= 0 && d - prev < Math.PI) {
            out.add(scaleV(outer, 1.0));
            if (out.size() > 24) out.remove(0);
        }
        return d;
    }

    // ---- AST101: the guided steps ----

    LessonStudio.Step fastStep, stepStep;
    boolean running;
    void run(boolean on) { running = on; host.setTime(on ? 0.6 * DAY : 0); }

    /** The first {@code n} moons on their real orbits, as named dots, with the part of its last lap each has just covered. */
    void moons(LessonStudio.R3 r, int n, boolean trail) {
        double[] jk = scaleV(pos(host.state("Jupiter")), 1 / MMU);
        double now = host.simTime();
        for (int k = 0; k < n; k++) {
            double[][] p = new double[paths[k].length][];
            for (int i = 0; i < p.length; i++) p[i] = add(jk, scaleV(paths[k][i], 1 / MMU));
            r.polyline(p, true, alpha(MOON_C[k], 130), 1.8f, false);
            double dt = Math.min(now - t0, 0.22 * P[k] * DAY);
            if (trail && dt > 0) {
                double[][] q = new double[25][];
                for (int i = 0; i < 25; i++) q[i] = add(jk, scaleV(rel(MOONS[k], now - dt * (24 - i) / 24), 1 / MMU));
                r.polyline(q, false, MOON_C[k], 4f, false);
            }
            double[] m = add(jk, scaleV(rel(MOONS[k], now), 1 / MMU));
            r.dot(m, 8, MOON_C[k]);
            r.label(m, MOONS[k], MOON_C[k], 14f, 0, 23);
        }
    }

    void guided(List<LessonStudio.Step> s) {
        Runnable jupiter = () -> { host.showOnly(null, "Jupiter"); host.setOrbits(false, false); trace(); start(); };
        String size = "Jupiter is drawn 2 times too big and its moons bigger still. The orbits are to scale.";

        fastStep = step("Which moon goes around fastest?", """
                In 1610 Galileo saw four moons circling Jupiter: **Io, Europa, Ganymede and Callisto**. Here they
                are on their real orbits.
                """)
                .was("Four moons, four clocks")
                .predict("Which one gets around Jupiter fastest?", 0,
                        "Io, the closest, in just 1.8 days. Jupiter pulls hardest on it, so it moves fastest, and it has the shortest path.",
                        () -> { start(); run(true); },
                        "Io, the closest", "Callisto, the farthest", "They all take the same time")
                .tryIt("Start the race. How many trips does Io make before **Callisto** finishes one?")
                .key("The closer a moon is, the faster it goes around. Planets follow the same rule around the Sun: {k:Kepler's third law}.")
                .more("""
                        These moons were a big surprise. Many people believed that everything went around the Earth. Here
                        were four worlds that clearly didn't.

                        You can see them yourself with ordinary binoculars. Look again a few hours later and they have
                        moved.

                        Ganymede is the largest moon in the Solar System. It is bigger than the planet Mercury.
                        """)
                .maths("""
                        $ P² / a³ is the same for every moon

                        **Io:** a = 422,000 km, P = 1.77 days. **Europa:** 671,000 km, 3.55 days.

                        Europa is 1.59 times farther. 1.59 × 1.59 × 1.59 = 4.0, and √4.0 = 2. So Europa's trip takes 2
                        times as long.
                        """)
                .unit(MMU)
                .cam("Jupiter", () -> new double[]{0, 0, 2.15e9, 14, 0})
                .enlarge("Jupiter", () -> 2.0)
                .enter(() -> { jupiter.run(); run(false); })
                .controls(c -> {
                    c.play("Start the race", "Pause", () -> running, this::run);
                    c.button("Back to the start", this::start);
                })
                .scene((r, hud, t) -> {
                    moons(r, 4, true);
                    double days = (host.simTime() - t0) / DAY;
                    hud.title("Trips around Jupiter", ACCENT);
                    hud.row("days gone by", String.format("%.1f", days));
                    for (int k = 0; k < 4; k++) hud.row(MOONS[k], String.format("%.1f", days / P[k]), MOON_C[k]);
                    hud.note(size);
                });

        stepStep = step("What rhythm do the moons keep?", """
                Look at the three inner moons: **Io, Europa and Ganymede**. Their trips fit together in a very neat
                way.
                """)
                .was("In step: 1 : 2 : 4")
                .predict("While Ganymede goes around once, how many trips does Io make?", 2,
                        "**4 trips**, and Europa makes 2. A pattern of simple numbers like this is called a {k:resonance}.",
                        () -> { start(); run(true); },
                        "1", "3", "4")
                .tryIt("Let it run and watch the dots. Do the moons pass each other in new places, or the same ones?")
                .key("Io, Europa and Ganymede keep a **4 : 2 : 1** rhythm. They always meet in the same places, so their tugs on each other add up.")
                .more("""
                        **Red dots** mark where Io passes Europa. **Blue-green dots** mark where Europa passes Ganymede.

                        Those regular tugs keep Io's orbit slightly stretched. So Jupiter's pull on Io grows and shrinks,
                        and that squeezes and bends the whole moon. The rubbing heats its inside. Io has more active
                        volcanoes than any other world we know.

                        Because of the rhythm, the three moons can never all line up on the same side of Jupiter.
                        """)
                .unit(MMU)
                .cam("Jupiter", () -> new double[]{0, 0, 1.22e9, 10, 0})
                .enlarge("Jupiter", () -> 2.0)
                .enter(() -> { jupiter.run(); run(false); })
                .controls(c -> {
                    c.play("Play", "Pause", () -> running, this::run);
                    c.button("Back to the start", this::start);
                })
                .scene((r, hud, t) -> {
                    double now = host.simTime();
                    double[] jk = scaleV(pos(host.state("Jupiter")), 1 / MMU);
                    double[] io = rel("Io", now), eu = rel("Europa", now), ga = rel("Ganymede", now);
                    prevIE = meet(prevIE, io, eu, meetIE);
                    prevEG = meet(prevEG, eu, ga, meetEG);
                    moons(r, 3, false);
                    for (double[] m : meetIE) r.dot(add(jk, scaleV(m, 1 / MMU)), 6, alpha(PERI_C, 220));
                    for (double[] m : meetEG) r.dot(add(jk, scaleV(m, 1 / MMU)), 6, alpha(TEAL, 220));
                    double days = (now - t0) / DAY;
                    hud.title("Trips around Jupiter", ACCENT);
                    for (int k = 0; k < 3; k++) hud.row(MOONS[k], String.format("%.1f", days / P[k]), MOON_C[k]);
                    if (!meetIE.isEmpty()) hud.row("red dots", "Io passed Europa", PERI_C);
                    if (!meetEG.isEmpty()) hud.row("blue-green dots", "Europa passed Ganymede", TEAL);
                    hud.note(size);
                });

        ast101(s, fastStep, stepStep,
                step("Check: Ganymede's trip", """
                        Europa goes around Jupiter in **3.5 days**. In the time Ganymede goes around once, Europa goes
                        around **twice**.
                        """)
                .reviews("What rhythm do the moons keep?")
                .unit(MMU)
                .cam("Jupiter", () -> new double[]{0, 0, 1.22e9, 10, 0})
                .enlarge("Jupiter", () -> 2.0)
                .enter(() -> { jupiter.run(); run(false); })
                .quiz("How long does Ganymede take to go around?", 2,
                      "Twice as long as Europa: 2 × 3.5 = 7 days.",
                      "1.8 days", "3.5 days", "7 days", "14 days")
                .why("That is half of Europa's time. Ganymede is farther out, so it takes longer.",
                     "That is Europa's own time. Europa makes two trips while Ganymede makes one.",
                     null,
                     "That would be four of Europa's trips. It makes only two.")
                .scene((r, hud, t) -> { moons(r, 3, false); hud.note(size); }),

                step("Check: the fastest moon", """
                        A new moon is found around Jupiter, **closer in than Io.**
                        """)
                .reviews("Which moon goes around fastest?")
                .unit(MMU)
                .cam("Jupiter", () -> new double[]{0, 0, 0.95e9, 14, 0})
                .enlarge("Jupiter", () -> 1.5)
                .enter(() -> { jupiter.run(); run(true); })
                .quiz("How long does it take to go around, compared with Io?", 0,
                      "Closer in, Jupiter pulls harder and the path is shorter, so the trip takes less time. Jupiter really has "
                    + "such moons. One of them, Metis, takes only 7 hours.",
                      "Less time than Io", "More time than Io", "The same time")
                .why(null,
                     "Moons farther out take longer. This one is closer in.",
                     "Every moon's trip time depends on its distance from Jupiter.")
                .scene((r, hud, t) -> {
                    double[] jk = scaleV(pos(host.state("Jupiter")), 1 / MMU);
                    double q = 280, a = 2 * Math.PI * (host.simTime() - t0) / (0.957 * DAY);
                    double[][] ring = new double[120][];
                    for (int i = 0; i < 120; i++) ring[i] = add(jk, v(q * Math.cos(2 * Math.PI * i / 120), q * Math.sin(2 * Math.PI * i / 120), 0));
                    r.polyline(ring, true, VIOLET, 2.2f, true);
                    double[] m = add(jk, v(q * Math.cos(a), q * Math.sin(a), 0));
                    r.dot(m, 8, VIOLET);
                    r.label(m, "new moon", VIOLET, 14f, 0, 23);
                    moons(r, 2, false);
                }));

        ast101(s, stepStep.exam("Counting trips", """
                        Io, Europa and Ganymede keep a simple rhythm: **4 trips, 2 trips and 1 trip** in the same time.
                        You watch until Io has gone around **8 times**.
                        """, null, () -> { start(); run(true); host.setTime(1.2 * DAY); })
                .quiz("How many trips has Ganymede made?", 0,
                      "Io makes 4 trips for each one of Ganymede's, so 8 trips of Io's are 2 of Ganymede's. Europa has made 4.",
                      "2", "4", "8", "32")
                .why(null,
                     "That is Europa's count. Ganymede goes around half as often as Europa.",
                     "Ganymede is farther from Jupiter than Io, so it takes longer to go around.",
                     "Ganymede is the slowest of the three, so it makes fewer trips than Io."));
    }

    LessonStudio.LessonDef build() {
        List<LessonStudio.Step> s = new ArrayList<>();

        guided(s);
        return new LessonStudio.LessonDef("Intermediate", "Jupiter's Moons in Step",
                "Four moons and a hidden rhythm",
                "Race the four moons Galileo saw around Jupiter, count their trips, and "
              + "discover the rhythm that three of them keep.",
                new Color(255, 200, 140), s, _ -> { });
    }
}
