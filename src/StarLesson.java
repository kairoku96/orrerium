import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Lesson: Inside a Star (AST101). The Sun from its surface to its centre; the balance of gravity and gas pressure,
 * as a ball of gas that springs back when squeezed; energy wandering out from the core, against neutrinos that fly
 * straight out; and how a star's mass decides which part of it is stirred.
 *
 * <p>Made around what first-year students are known to get wrong: a solid or sharp surface, a star "on fire", and
 * gravity with nothing to hold it up.</p>
 */
final class StarLesson extends CutLesson {

    StarLesson(LessonStudio.Host host) { super(host); }

    LessonStudio.Step insideStep, balanceStep, energyStep, massStep, fireCheck, coolCheck;
    static final Color HOT = new Color(255, 250, 226), WARM = new Color(255, 206, 96), OUT = new Color(240, 128, 44), EDGE = new Color(190, 70, 26);
    static final Color PULL = new Color(130, 190, 255), PUSH = new Color(255, 170, 90), GHOST = new Color(170, 240, 255);

    // ------------------------------------------------------------------ step 1: the layers

    /** The core's edge and the bottom of the stirred layer, in Sun radii. */
    static final double CORE = 0.25, STIRRED = 0.71;
    /**
     * The Sun inside: distance from the centre (radii), temperature (million K), density (g/cm³). It runs through NASA's
     * figures for the centre, the core's edge, the bottom of the convection zone and the surface; a test checks that it
     * weighs one Sun and that its pressure holds it up all the way down.
     */
    static final double[][] SUN = {
            {0, 15.6, 150}, {0.05, 14.7, 121}, {0.1, 13.0, 86}, {0.15, 11.0, 57}, {0.2, 9.4, 35}, {0.25, 8.0, 20.5}, {0.3, 6.8, 12},
            {0.4, 5.1, 3.95}, {0.5, 3.9, 1.32}, {0.6, 3.1, 0.49}, {0.7, 2.25, 0.19}, {0.8, 1.35, 0.087}, {0.9, 0.6, 0.026},
            {0.95, 0.28, 0.0082}, {0.99, 0.055, 7e-4}, {1, 0.00577, 2e-7}};
    /** Column {@code what} of {@link #SUN} at r radii, evenly in its logarithm between the rows. */
    static double sun(double r, int what) {
        for (int i = 1; i < SUN.length; i++) if (r <= SUN[i][0] || i == SUN.length - 1) {
            double f = clamp((r - SUN[i - 1][0]) / (SUN[i][0] - SUN[i - 1][0]), 0, 1);
            return Math.exp(Math.log(SUN[i - 1][what]) * (1 - f) + Math.log(SUN[i][what]) * f);
        }
        throw new AssertionError();
    }
    static String heat(double r) {
        double c = sun(r, 1) * 1e6 - 273;
        return c > 995_000 ? String.format("%.1f million °C", c / 1e6) : String.format("%,.0f °C", c > 20_000 ? Math.rint(c / 1000) * 1000 : Math.rint(c / 100) * 100);
    }
    static String dense(double r) {
        double d = sun(r, 2);
        return d >= 9.5 ? String.format("%.0f × water", d) : d >= 0.95 ? String.format("%.1f × water", d) : d >= 0.01 ? String.format("%.2f × water", d) : d >= 1e-3 ? String.format("%.3f × water", d) : "thinner than air";
    }

    double down, downTo = Double.NaN;                       // how far down the probe is: 0 the surface, 1 the centre

    /** The Sun with a wedge out of it, darker inside where something bright is to be drawn on it. */
    final Globe sun = globe(52), ball = globe(52), star = globe(52), bowl = globe(90), whole = globe(0);
    {
        for (Globe g : new Globe[]{sun, ball, bowl, whole}) g.kelvin = T_SUN;
        bright(sun, false); bright(ball, false); bright(bowl, true);
        for (Globe g : new Globe[]{sun, bowl}) { g.stirFrom = STIRRED; g.stirTo = 1; g.stirCells = 9; }
    }

    static void bright(Globe g, boolean dim) {
        double[] at = {0, 0.12, CORE, 0.5, STIRRED, 0.97, 1};
        Color[] col = dim ? new Color[]{new Color(214, 150, 60), new Color(206, 138, 50), new Color(180, 104, 36), new Color(150, 80, 28), new Color(130, 58, 20), new Color(104, 38, 14), new Color(214, 190, 170)}
                : new Color[]{HOT, HOT, WARM, new Color(250, 170, 66), OUT, EDGE, new Color(255, 240, 228)};
        shaded(g, x -> between(x, at, col));
    }
    static void edges(LessonStudio.R3 r, Globe g, double at, Color c) {
        for (int side = -1; side <= 1; side += 2) {
            double[][] p = new double[61][];
            for (int i = 0; i < p.length; i++) p[i] = g.face(side, at, Math.PI * i / 60);
            g.line(r, p, c, 1.5);
        }
    }

    double clock;                                           // real seconds, for the stirring

    void insideScene(LessonStudio.R3 r, LessonStudio.Hud hud, boolean told) {
        double at = 1 - down;
        hud.title("The probe", SUN_C);
        hud.row("depth", String.format("%,.0f km", Math.rint(down * R_SUN / 1e6) * 1000));
        hud.row("temperature", told ? heat(at) : "?", PERI_C);
        hud.row("density", told ? dense(at) : "?", PULL);
        hud.row("layer", at <= CORE ? "core" : at <= STIRRED ? "radiative zone" : "convection zone");
        open(r);
        sun.stirTime = Math.floor(30 * clock) / 30;
        sun.draw(r);
        edges(r, sun, CORE, alpha(Color.WHITE, 150));
        edges(r, sun, STIRRED, alpha(Color.WHITE, 120));
        double[][] way = new double[25][];
        for (int i = 0; i < way.length; i++) way[i] = new double[]{0, 0, 1 - down * i / 24};
        sun.line(r, way, alpha(Color.WHITE, 230), 2);
        sun.dot(r, way[24], 7, Color.BLACK);
        sun.dot(r, way[24], 5.2, Color.WHITE);
        beside(r, sun, sun.face(1, 0.9, 1.15), -0.62, "Convection zone", "hot gas rises and sinks", new Color(255, 170, 110));
        beside(r, sun, sun.face(1, 0.5, 1.5), -0.08, "Radiative zone", "light carries the energy", new Color(255, 206, 130));
        beside(r, sun, sun.face(1, 0.13, 1.9), 0.46, "Core", "where the energy is made", HOT);
        hud.note("The Sun's surface is white. The colours inside only tell the layers apart: bright gas is rising, dark gas is sinking.");
    }

    // ------------------------------------------------------------------ step 2: the balance

    double size = 1, speed, push = 1, fell;                 // the Sun's radius, how fast it changes, the heat behind its pressure, time fallen
    boolean pressure = true;

    /**
     * A ball of gas that keeps its proportions, its radius x and time in units of its own size and √(R³/GM): gravity on
     * its surface goes as 1/x², and the push of gas squeezed without losing heat as 1/x³ (its pressure, as density^5/3).
     */
    static double force(double x, double push) { return push / (x * x * x) - 1 / (x * x); }
    static final double FALL_UNIT = Math.sqrt(R_SUN * R_SUN * R_SUN / 1.32712440018e20);        // seconds

    void rest() { size = 1; speed = 0; push = 1; pressure = true; fell = 0; }
    void squeeze(double to) { if (!pressure) rest(); size = to; speed = 0; }

    void settle(double dt) {
        double h = Math.min(dt, 0.05) * (pressure ? 0.95 : 0.3);
        if (!pressure && size <= 0.06) return;
        for (int i = 0; i < 40; i++) {
            speed += h / 40 * (force(size, pressure ? push : 0) - (pressure ? 0.45 * speed : 0));
            size += h / 40 * speed;
            if (!pressure) fell += h / 40;
            if (size < 0.06) { size = 0.06; speed = 0; break; }
        }
    }

    void balanceScene(LessonStudio.R3 r, LessonStudio.Hud hud) {
        double in = 1 / sq(size), out = pressure ? push / (size * size * size) : 0;
        hud.title("The Sun's outer gas", SUN_C);
        hud.row("size", String.format("%.0f%%", 100 * size));
        hud.row("gravity, pulling in", String.format("%.2f", Math.min(in, 99)), PULL);
        hud.row("pressure, pushing out", String.format("%.2f", out), PUSH);
        if (!pressure) hud.row("time falling", String.format("%.0f minutes", fell * FALL_UNIT / 60), BAD);
        else hud.row("result", Math.abs(out - in) < 0.012 && Math.abs(speed) < 0.012 ? "in balance" : out > in ? "pushed out" : "pulled in", GREEN);
        open(r);
        ball.radius = size;
        ball.draw(r);
        double[] o = new double[4];
        double far = Math.sqrt(sq(r.ex) + sq(r.ey) + sq(r.ez));
        if (far > 1.05 && r.proj(0, 0, 0, o)) r.ring(CENTRE, o[3] / Math.sqrt(1 - 1 / sq(far)), alpha(Color.WHITE, 130), 1.4f);
        // Along the rim of each cut face: gravity from outside, pressure from inside, tip to tip at the surface.
        double one = 0.25, li = one * Math.min(in, 1.9), lo = Math.min(one * Math.min(out, 1.9), 0.8 * size);
        for (int side = -1; side <= 1; side += 2) for (int i = 0; i < 6; i++) {
            double a = Math.toRadians(18 + 28.8 * i);
            ball.arrow(r, ball.face(side, 1 + li / size, a), ball.face(side, 1.015, a), PULL, 4.5);
            if (lo > 0.02) ball.arrow(r, ball.face(side, 1 - lo / size, a), ball.face(side, 0.985, a), PUSH, 4.5);
        }
        double mid = Math.toRadians(18 + 28.8 * 2);
        r.label(ball.scene(ball.face(1, 1 + li / size, mid)), "gravity", PULL, 14f, 40, -4);
        if (lo > 0.02) r.label(ball.scene(ball.face(1, 1 - lo / size, mid)), "gas pressure", PUSH, 14f, -56, 0);
        hud.note("Longer arrows are stronger. The white ring is the Sun's normal size.");
    }

    // ------------------------------------------------------------------ step 3: the way out

    static final int BITS = 120;
    static final double WANDER_YEARS = 170_000, WANDER_SECONDS = 7, HOP = STIRRED / Math.sqrt(WANDER_SECONDS * 30);
    double[][] bits = new double[0][];                      // {x, y, z} in Sun radii, past the surface once out, then its direction
    final List<List<double[]>> trails = new ArrayList<>();
    double sent, hopIn;
    boolean ghosts, going;
    Random rnd = new Random(5);

    void send(boolean neutrinos) {
        ghosts = neutrinos; going = true; sent = 0; hopIn = 0; rnd = new Random(5);
        bits = new double[BITS][];
        trails.clear();
        for (int i = 0; i < BITS; i++) {
            double[] p = scaleV(anyWay(), 0.12 * Math.cbrt(rnd.nextDouble())), d = anyWay();
            bits[i] = new double[]{p[0], p[1], p[2], d[0], d[1], d[2]};
            trails.add(new ArrayList<>());
        }
    }

    private double[] anyWay() { return Globe.at(1, 2 * Math.PI * rnd.nextDouble(), Math.acos(2 * rnd.nextDouble() - 1)); }
    private static double outAt(double[] q) { return Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2]); }

    void wander(double dt) {
        if (!going || bits.length == 0) return;
        double h = Math.min(dt, 0.05);
        sent += h;
        if (ghosts) {
            for (double[] q : bits) for (int k = 0; k < 3; k++) q[k] += h / 2 * q[3 + k];
            if (sent > 4) going = false;
            return;
        }
        // Above the core the energy hops at random, as light does from particle to particle; the stirred gas then lifts it.
        for (hopIn += h; hopIn >= 1 / 30.0; hopIn -= 1 / 30.0) for (int i = 0; i < BITS; i++) {
            double[] q = bits[i];
            double r = outAt(q);
            if (r > 1.6) continue;
            if (r < STIRRED) {
                List<double[]> way = trails.get(i);
                way.add(new double[]{q[0], q[1], q[2]});
                if (way.size() > 45) way.removeFirst();
                double[] d = anyWay();
                for (int k = 0; k < 3; k++) q[k] += HOP * d[k];
            } else {
                double up = (r < 1 ? 0.2 : 0.7) / 30;
                for (int k = 0; k < 3; k++) q[k] += q[k] / r * up;
                if (!trails.get(i).isEmpty()) trails.get(i).removeFirst();
            }
        }
        if (out() == BITS) going = false;
    }
    int out() { int n = 0; for (double[] q : bits) if (outAt(q) >= 1) n++; return n; }

    void energyScene(LessonStudio.R3 r, LessonStudio.Hud hud, boolean told) {
        hud.title(ghosts ? "Neutrinos from the core" : "Energy from the core", ghosts ? GHOST : SUN_C);
        hud.row("time since it was made", !told ? "?" : ghosts ? String.format("%.1f seconds", Math.min(sent * 0.5, 2) * R_SUN / C)
                : String.format("%,.0f years", Math.rint(sent / WANDER_SECONDS * WANDER_YEARS / 1000) * 1000));
        hud.row("reached the surface", told ? String.format("%d of %d", out(), BITS) : "?");
        open(r);
        bowl.stirTime = Math.floor(30 * clock) / 30;
        bowl.draw(r);
        edges(r, bowl, CORE, alpha(Color.WHITE, 120));
        edges(r, bowl, STIRRED, alpha(Color.WHITE, 100));
        for (int i = 0; !ghosts && i < 20; i++) {
            List<double[]> way = trails.get(i);
            for (int k = 0; k < 4; k++) {                                                  // fading behind it
                int a = way.size() * k / 4, b = Math.min(way.size(), way.size() * (k + 1) / 4 + 1);
                if (b - a > 1) bowl.line(r, way.subList(a, b).toArray(double[][]::new), new Color(255, 240, 150, 40 + 45 * k), 1.4);
            }
        }
        for (int i = 0; i < bits.length; i += ghosts ? 2 : 1) {
            double[] q = bits[i];
            double at = outAt(q), most = ghosts ? 2 : 1.35;
            if (at > most) continue;
            int seen = (int) clamp(255 * (most - at) / 0.35, 0, 255);
            if (ghosts) bowl.arrow(r, new double[]{q[0] - 0.12 * q[3], q[1] - 0.12 * q[4], q[2] - 0.12 * q[5]}, q, alpha(GHOST, seen), 1.7);
            else bowl.dot(r, q, 3.2, new Color(255, 250, 190, seen));
        }
        beside(r, bowl, bowl.face(1, 0.86, 1.15), -0.62, "Rising hot gas", "takes about a month", new Color(255, 170, 110));
        beside(r, bowl, bowl.face(1, 0.5, 1.5), -0.08, "Light, bouncing about", told ? "over 100,000 years" : "takes ?", new Color(255, 206, 130));
        beside(r, bowl, bowl.face(1, 0.1, 1.9), 0.46, "Fusion", "hydrogen into helium", HOT);
        hud.note(ghosts ? "The front half of the Sun is left out. Slowed down: this really takes about 2 seconds." : "The front half of the Sun is left out. Each dot is a packet of energy; real light takes far smaller, far more hops.");
    }

    // ------------------------------------------------------------------ step 4: other stars

    record Kind(String name, String mass, String width, String surface, String life, double radius, double kelvin, double from, double to) { }
    /** From where to where each star is stirred (its radii); the massive one's core and the red dwarf's all. */
    static final Kind[] KINDS = {
            new Kind("Red dwarf", "0.2 Suns", "0.2 Suns", "2,900 °C", "over a trillion years", 0.22, 3200, 0, 1),
            new Kind("The Sun", "1 Sun", "1 Sun", "5,500 °C", "10 billion years", 1, 5772, STIRRED, 1),
            new Kind("Massive star", "10 Suns", "4 Suns", "25,000 °C", "about 25 million years", 4, 25000, 0, 0.25)};
    int kind = 1;

    private int cutKind = -1;

    void massScene(LessonStudio.R3 r, LessonStudio.Hud hud, boolean told) {
        Kind q = KINDS[kind];
        hud.title(q.name, starColor(q.kelvin));
        hud.row("mass", q.mass);
        hud.row("width", q.width);
        hud.row("surface", q.surface, PERI_C);
        hud.row("shines for", told ? q.life : "?", GREEN);
        if (kind != cutKind) {
            cutKind = kind;
            star.kelvin = q.kelvin;
            star.stirFrom = q.from == 0 ? 0.03 : q.from; star.stirTo = q.to; star.stirCells = q.from > 0 ? 9 : q.to < 1 ? 3 : 4;
            double[] k = StarDisc.codes(q.kelvin)[200];
            Color skin = new Color((int) k[0], (int) k[1], (int) k[2]);
            double[] at = {0, 0.25, 0.96, 1};
            Color[] c = {HOT, mix(HOT, skin, 0.5), LessonStudio.scale(skin, 0.55), skin};
            shaded(star, x -> { Color b = between(x, at, c); return x >= q.from && x <= q.to && x < 0.997 ? mix(b, new Color(190, 60, 20), 0.3) : b; },
                    q.from > 0 ? new double[]{q.from} : q.to < 1 ? new double[]{q.to} : new double[0]);
            if (kind == 1) bright(star, false);                                            // as in the first step
        }
        open(r);
        star.stirTime = Math.floor(30 * clock) / 30;
        star.draw(r);
        if (q.from > 0) edges(r, star, q.from, alpha(Color.BLACK, 150));
        if (q.to < 1) edges(r, star, q.to, alpha(Color.BLACK, 150));
        Color warm = new Color(255, 170, 110), calm = new Color(255, 226, 170);
        if (kind == 0) beside(r, star, star.face(1, 0.6, 1.3), -0.3, "Stirred all through", "fresh fuel for the core", warm);
        else {
            beside(r, star, star.face(1, kind == 1 ? 0.88 : 0.6, 1.2), -0.45, kind == 1 ? "Stirred layer" : "Calm layer", kind == 1 ? "hot gas rises and sinks" : "light carries the energy", kind == 1 ? warm : calm);
            beside(r, star, star.face(1, kind == 1 ? 0.45 : 0.12, 1.7), 0.2, kind == 1 ? "Calm inside" : "Stirred core", kind == 1 ? "light carries the energy" : "hot gas rises and sinks", kind == 1 ? calm : warm);
        }
        // The three beside it at their true sizes, along the view's own left to right as the step opens.
        double x = -1.68;
        for (Kind o : KINDS) {
            double R = 0.21 * o.radius / 4;
            double[] p = {x * Math.cos(SIDE), x * Math.sin(SIDE), -0.98};
            r.star(p, R, o.kelvin);
            r.labelBelow(p, 0.22, o == KINDS[1] ? "Sun" : o == KINDS[0] ? "Red dwarf" : "Massive", o == q ? Color.WHITE : DIM, 12.5f);
            x += o == KINDS[1] ? 0.36 : 0.3;
        }
        r.label(new double[]{-1.4 * Math.cos(SIDE), -1.4 * Math.sin(SIDE), -0.68}, "Their true sizes", DIM, 12.5f, 0, 0);
        hud.note("The cut stars are drawn the same size. Bright pockets of gas are rising, dark ones are sinking.");
    }
    /** Which way is right on screen as a step opens, from the x axis. */
    static final double SIDE = Math.toRadians(162);

    // ------------------------------------------------------------------ the steps

    void tick(double dt) {
        clock += dt;
        if (!Double.isNaN(downTo)) { down = ease(down, downTo, dt, 0.9); if (Math.abs(down - downTo) < 0.002) { down = downTo; downTo = Double.NaN; } }
        settle(dt);
        wander(dt);
    }

    void guided(List<LessonStudio.Step> s) {
        insideStep = step("What is inside the Sun?", """
                The Sun is a ball of hot gas. It has no solid surface to stand on. Here a slice is cut out of it, with a probe that can
                go down as deep as you like.
                """)
                .predict("Where is the Sun hottest?", 2,
                        "**At the centre:** more than 15 million °C. The bright surface we see is only about 5,500 °C.",
                        () -> downTo = 1,
                        "At the bright surface", "Halfway down", "At the centre")
                .tryIt("Slide the probe down. How deep must it go before the gas is as dense as water?")
                .key("The Sun is **gas all the way down**. It gets hotter and denser toward the centre, the {k:core}.")
                .more("""
                        The Sun has three main layers. The energy is made in the **core**. In the **radiative zone**, light carries
                        it outward. In the {k:convection zone}, hot gas rises, cools and sinks, like soup boiling in a pot.

                        Pictures often show the Sun yellow or orange. Seen from space, it is white.

                        The core is 150 times as dense as water, but it is still a gas: it is much too hot to be anything else.

                        Nobody can send a real probe in. Sound waves make the Sun's surface shake, and the way it shakes tells us what
                        is inside, just as earthquakes do for Earth.
                        """)
                                .enter(() -> { bare(); down = 0; downTo = Double.NaN; })
                .controls(c -> c.slider("Probe", 0, 1, () -> down, x -> { down = x; downTo = Double.NaN; }, x -> String.format("%.0f%% of the way down", 100 * x)))
                .scene((r, hud, t) -> insideScene(r, hud, !insideStep.predict.open()));

        balanceStep = step("What stops the Sun from collapsing?", """
                The Sun is very heavy, and its own gravity pulls all of its gas inward. So why doesn't it fall in on itself?
                """)
                .predict("Suppose you squeeze the Sun a little, then let go. What happens?", 1,
                        "**It springs back.** Squeezed gas pushes harder, so the pressure wins until the two are in balance again.",
                        () -> squeeze(0.8),
                        "Gravity wins and it falls in", "It springs back", "It stays squeezed")
                .tryIt("Switch off the gas pressure. How long does the Sun take to fall in?")
                .key("In a star, **gravity** pulling in and **gas pressure** pushing out are in balance. This is called {k:hydrostatic equilibrium}.")
                .more("""
                        A balloon works in the same way. The rubber pulls in, the air pushes out, and the balloon stays the size where
                        the two match.

                        The balance holds at every depth. Deeper down there is more weight above, so the pressure must be higher. That
                        is why the centre has to be so hot and dense.

                        With no pressure, the Sun would fall in within half an hour. It has lasted 4.6 billion years, so the balance
                        must be very good.
                        """)
                .maths("""
                        How long would the fall take? For a ball of mass M and radius R:

                        $ time = 1.11 × √(R³ / GM)

                        For the Sun, √(R³ / GM) is 1,593 seconds, so the fall takes about 1,770 seconds. That is **29 minutes**.
                        """)
                                .enter(() -> { bare(); rest(); })
                .controls(c -> {
                    c.button("Squeeze it", () -> squeeze(0.8));
                    c.button("Puff it up", () -> squeeze(1.25));
                    c.toggle("Gas pressure", () -> pressure, on -> { rest(); pressure = on; });
                })
                .scene((r, hud, t) -> balanceScene(r, hud));

        energyStep = step("How does the Sun's energy get out?", """
                The core is so hot and dense that hydrogen joins together into helium. This {k:nuclear fusion} gives off the energy
                that makes the Sun shine.
                """)
                .predict("How long does energy made at the centre take to reach the surface?", 2,
                        "**More than 100,000 years.** Light can't go straight: it keeps bumping into particles, so its energy only wanders outward.",
                        () -> send(false),
                        "About 2 seconds", "About 8 minutes", "More than 100,000 years")
                .tryIt("Now send {k:neutrinos}, tiny particles that hardly ever hit anything. How long do they take?")
                .key("**Fusion** in the core powers the Sun. Its energy wanders out as light for over 100,000 years, then rising hot gas carries it to the top.")
                .more("""
                        So the sunlight on your face began as energy made before people first planted crops. Only the last 8 minutes were
                        spent crossing space.

                        Nobody knows the time exactly. Estimates run from about 100,000 years to a million.

                        Neutrinos leave the Sun in about 2 seconds. Billions of them go through your thumbnail every second. Detectors deep
                        underground have caught a few, which shows that fusion is going on in the core right now.
                        """, () -> send(true))
                .maths("""
                        Fusion turns a little mass into energy:

                        $ E = m c²

                        The Sun gives off 3.8 × 10²⁶ joules each second. Dividing by c² gives about 4 billion kg: the Sun gets **4 million
                        tonnes** lighter every second. It hardly notices.
                        """)
                                .enter(() -> { bare(); send(false); going = false; })
                .controls(c -> {
                    c.choices("Send out", new String[]{"Light", "Neutrinos"}, () -> ghosts ? 1 : 0, k -> send(k == 1));
                    c.button("Send again", () -> send(ghosts));
                })
                .scene((r, hud, t) -> energyScene(r, hud, !energyStep.predict.open()));

        massStep = step("Are all stars built like the Sun?", """
                Hot gas that rises and cool gas that sinks is called {k:convection}. It stirs a star. How much of the star is stirred
                depends on its mass.
                """)
                .predict("A small red star is stirred all the way through. What does that mean for its fuel?", 1,
                        "**It can use nearly all of it.** Stirring keeps bringing fresh hydrogen to the core, so the star shines for over a trillion years.",
                        () -> kind = 0,
                        "It uses only the fuel at its centre", "It can use nearly all its fuel", "It runs out of fuel sooner")
                .tryIt("Look inside all three stars. Which one is stirred in the middle, but calm on the outside?")
                .key("A star's **mass** decides how it is built. Small stars are stirred all through, the Sun only near the top, and massive stars only in the middle.")
                .more("""
                        A {k:red dwarf} is stirred from top to bottom because its cool gas blocks light, so moving gas has to carry the energy.

                        A massive star makes so much energy in its small core that light alone can't carry it off. The core boils.

                        The Sun's core is not stirred. When the hydrogen there runs out, in about 5 billion years, most of its hydrogen will
                        still be unused higher up.
                        """)
                                .enter(() -> { bare(); kind = 1; })
                .controls(c -> c.choices("Cut open", new String[]{"Red dwarf", "The Sun", "Massive star"}, () -> kind, k -> kind = k))
                .scene((r, hud, t) -> massScene(r, hud, !massStep.predict.open()));

        fireCheck = step("Check: is the Sun on fire?", """
                A friend tells you that the Sun is a giant fire, burning its gas the way a stove does.
                """)
                .reviews("How does the Sun's energy get out?")
                                .enter(() -> { bare(); send(false); })
                .quiz("What really makes the Sun shine?", 1,
                      "The Sun runs on fusion. A fire needs oxygen, and a Sun that burned like a stove would have run out in a few thousand years.",
                      "Its hydrogen burns with oxygen", "Hydrogen joins into helium in its core", "Hot lava comes up from below", "Its surface glows by itself")
                .why("There is hardly any oxygen in the Sun. What happens to hydrogen when it is squeezed and very hot?",
                     null,
                     "The Sun has no rock to melt. It is gas all the way down.",
                     "The surface would soon cool. Something deeper keeps heating it.")
                .scene((r, hud, t) -> {
                    if (fireCheck.quiz.solved) { energyScene(r, hud, true); return; }
                    open(r);
                    whole.draw(r);
                });

        coolCheck = step("Check: if the core cooled", """
                Imagine that the Sun's core suddenly made less heat, so the gas pressure inside it dropped.
                """)
                .reviews("What stops the Sun from collapsing?")
                                .enter(() -> { bare(); rest(); })
                .quiz("What would the Sun do first?", 0,
                      "Gravity would win for a while and squeeze the Sun, until its gas pushed back hard enough to balance again.",
                      "Shrink", "Swell up", "Explode", "Stay exactly the same size")
                .why(null,
                     "Swelling needs a stronger push from inside. Did the pressure go up or down?",
                     "An explosion needs a sudden push outward. Here the push got weaker.",
                     "It stays the same size only while the pull and the push match. Do they still?")
                .scene((r, hud, t) -> { push = coolCheck.quiz.solved ? 0.84 : 1; balanceScene(r, hud); });

        for (LessonStudio.Step q : new LessonStudio.Step[]{insideStep, balanceStep, energyStep, fireCheck, massStep, fireCheck, coolCheck}) space(q, 1.32);
        ast101(s, insideStep, balanceStep, energyStep, massStep, fireCheck, coolCheck);

        ast101(s, energyStep.exam("The day the core stops", """
                        Imagine that fusion in the Sun's core stopped right now. Nothing else has changed yet.
                        """, null, () -> send(true))
                .quiz("What would we notice first on Earth?", 1,
                      "Neutrinos fly straight out, so they would stop about 8 minutes later. The light would go on for thousands of years: its energy is still on its way out.",
                      "The Sun would go dark in 8 minutes", "The Sun's neutrinos would stop in 8 minutes", "The Sun would turn blue", "Nothing at all for thousands of years")
                .why("Sunlight takes 8 minutes from the **surface**. How long ago was its energy made in the core?",
                     null,
                     "Bluer means hotter. Would the Sun get hotter without fusion?",
                     "That is true of its light. But does something else come straight from the core?"));
    }

    LessonStudio.LessonDef build() {
        List<LessonStudio.Step> s = new ArrayList<>();
        guided(s);
        return new LessonStudio.LessonDef("Beginner", "Inside a Star",
                "What the Sun is like all the way down",
                "Send a probe to the centre of the Sun, squeeze it to see what holds it up, and follow its energy on the long way out.",
                new Color(255, 196, 96), s, this::tick);
    }
}
