import java.awt.*;
import java.awt.geom.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Lesson: Hot Bodies Glow (AST221 Day 5). Planck's law and Wien's law for the real Sun, the
 * Stefan–Boltzmann law as a star beside the Sun, each planet's equilibrium temperature from its
 * live distance, how an eccentric orbit changes it, and where an Earth-like orbit would be around
 * a cooler, smaller star.
 */
final class BlackbodyLesson extends LessonKit {

    BlackbodyLesson(LessonStudio.Host host) { super(host); }

    static final String[] PLANETS = {"Mercury", "Venus", "Earth", "Mars", "Jupiter", "Saturn", "Uranus", "Neptune"};
    /** Bond albedos (NASA planetary fact sheets). */
    static final double[] ALBEDO = {0.088, 0.76, 0.306, 0.250, 0.343, 0.342, 0.300, 0.290};
    /** Measured temperatures (K): mean surface for the rocky planets, effective (emitted) for the giants. */
    static final double[] T_MEAS = {440, 737, 288, 210, 124, 95, 59, 59};
    static final String[] MEAS_NOTE = {"mean surface", "surface: greenhouse", "mean surface", "mean surface",
            "effective: inner heat", "effective: inner heat", "effective", "effective: inner heat"};

    double temp = T_SUN;            // what-if temperature (K)
    double radius = 1;              // what-if radius (solar radii)
    int zone;                       // 0 = inner planets, 1 = outer planets

    /** Equilibrium temperature of a fast-rotating planet with Bond albedo A at distance d from a star (T, R). */
    static double tEq(double T, double R, double A, double d) { return T * Math.pow(1 - A, 0.25) * Math.sqrt(R / (2 * d)); }
    /** Distance where a planet with albedo A comes to temperature Te. */
    static double dFor(double T, double R, double A, double Te) { return R / 2 * sq(T * Math.pow(1 - A, 0.25) / Te); }

    static double[] nearSun(double radiusRs, double pitch, double yaw) { return new double[]{0, 0, radiusRs * R_SUN, pitch, yaw}; }

    /** Centre of the what-if star beside the Sun (solar radii): clear of the Sun at any size. */
    double starX() { return 1 + 0.9 + 1.25 * radius; }
    /** Frame the Sun and the what-if star together. */
    double[] pairView() {
        double x = starX(), left = -1.2, right = x + 1.15 * radius;
        return new double[]{(left + right) / 2 * R_SUN, 0, Math.max(2.4, 0.62 * (right - left)) * R_SUN, 8, 0};
    }

    void sunOnly() { host.showOnly(null); host.setOrbits(false, false); host.setTime(DAY); }

    /** Planck curves on log axes, with the visible band, the Sun's curve and a what-if curve. */
    void planckInset(Graphics2D g, Rectangle b, double T) {
        Plot p = new Plot(b, 100, 3000, false, 1e9, 1e17, true);
        // The visible band, as a rainbow behind the curves.
        for (int nm = 380; nm < 750; nm += 5) {
            g.setColor(alpha(Color.getHSBColor((float) (0.75 * (750 - nm) / 370.0), 0.9f, 0.9f), 55));
            g.fill(new Rectangle2D.Double(p.px(nm), p.plotTop(), p.px(nm + 5) - p.px(nm) + 0.5, p.plotBottom() - p.plotTop()));
        }
        p.axes(g, "λ (nm)", "Bλ (W m⁻² m⁻¹ sr⁻¹)", new double[]{500, 1000, 2000, 3000}, new String[]{"500", "1000", "2000", "3000"},
                new double[]{1e10, 1e12, 1e14, 1e16}, new String[]{"10¹⁰", "10¹²", "10¹⁴", "10¹⁶"});
        int n = 240;
        double[] xs = new double[n], sun = new double[n], wi = new double[n];
        for (int i = 0; i < n; i++) {
            xs[i] = 100 + 2900.0 * i / (n - 1);
            sun[i] = planck(xs[i] * 1e-9, T_SUN);
            wi[i] = planck(xs[i] * 1e-9, T);
        }
        p.curve(g, xs, sun, alpha(SUN_C, 150), 1.4f);
        p.curve(g, xs, wi, starColor(T), 2.4f);
        double peak = WIEN / T * 1e9;
        if (peak > 100 && peak < 3000) {
            p.vline(g, peak, alpha(Color.WHITE, 140));
            p.label(g, peak, planck(peak * 1e-9, T), String.format("λmax = %.0f nm", peak), Color.WHITE, 6, -4);
        }
        p.label(g, 2200, planck(2200e-9, T_SUN), "the Sun, 5772 K", alpha(SUN_C, 220), -40, 16);
        g.setColor(starColor(T));
        g.fill(new Ellipse2D.Double(p.plotRight() - 30, p.plotTop() + 6, 22, 22));
    }

    /** Normalised blackbody curves of the Sun and of Earth (255 K) on a logarithmic wavelength axis. */
    static void sunEarthInset(Graphics2D g, Rectangle b) {
        Plot p = new Plot(b, 0.1, 100, true, 0, 1.1, false);
        p.axes(g, "λ (µm)", null, new double[]{0.1, 1, 10, 100}, new String[]{"0.1", "1", "10", "100"},
                new double[]{}, new String[]{});
        int n = 200;
        double[] xs = new double[n], s = new double[n], e = new double[n];
        double ps = planck(WIEN / T_SUN, T_SUN), pe = planck(WIEN / 255, 255);
        for (int i = 0; i < n; i++) {
            xs[i] = 0.1 * Math.pow(1000, i / (n - 1.0));
            // λ B_λ per log-wavelength interval peaks near the same place as B_λ; plot B_λ / its peak.
            s[i] = planck(xs[i] * 1e-6, T_SUN) / ps;
            e[i] = planck(xs[i] * 1e-6, 255) / pe;
        }
        p.curve(g, xs, s, SUN_C, 2f);
        p.curve(g, xs, e, ACCENT, 2f);
        p.label(g, 0.95, 0.9, "Sun, 5772 K", SUN_C, 4, 0);
        p.label(g, 20, 0.9, "Earth, 255 K", ACCENT, 4, 0);
        p.label(g, 0.1, 1.05, "each curve scaled to peak at 1", DIM, 4, 0);
    }

    // ---- AST101: the guided steps ----

    LessonStudio.Step colourStep, brightStep, warmStep, marsStep, zoneStep;
    double tempTo = Double.NaN, radiusTo = Double.NaN;
    boolean airless;                       // planets without the warming of their air
    int starPick;
    static final String[] STAR_NAMES = {"The Sun", "Orange star", "Small red star", "Hot white star"};
    static final double[][] STAR = {{T_SUN, 1}, {4500, 0.7}, {3500, 0.4}, {8500, 1.8}};

    /** Eases the guided steps' star to its target; NaN = no target, so AST221's sliders keep what they set. */
    void tick(double dt) {
        if (!Double.isNaN(tempTo)) { temp = LessonStudio.ease(temp, tempTo, dt, 2); if (Math.abs(temp - tempTo) < 1) { temp = tempTo; tempTo = Double.NaN; } }
        if (!Double.isNaN(radiusTo)) { radius = LessonStudio.ease(radius, radiusTo, dt, 2); if (Math.abs(radius - radiusTo) < 1e-3) { radius = radiusTo; radiusTo = Double.NaN; } }
    }
    void star(double T, double R) { temp = tempTo = T; radius = radiusTo = R; }
    static String celsius(double k) { return String.format("%.0f °C", k - 273.15).replace('-', '−'); }

    static String kelvin(double T) { return String.format("%,.0f K", Math.round(T / 100) * 100.0); }

    static String colourName(double T) {
        return T < 3700 ? "orange-red" : T < 5200 ? "orange" : T < 6500 ? "yellow-white" : T < 9500 ? "white" : "blue-white";
    }

    void whatIfStar(LessonStudio.R3 r) {
        double[] c = v(starX(), 0, 0);
        Color col = starColor(temp);
        r.glow(c, radius * 1.9, alpha(col, 110), 0.5);
        r.sphere(c, radius, 34, 68, (nx, ny, nz, mu) -> LessonStudio.scale(col, 0.5 + 0.5 * mu));
        r.labelBelow(c, radius, "your star: " + kelvin(temp), col, 14f);
        r.labelBelow(v(0, 0, 0), 1, "the Sun: 5,800 K", SUN_C, 14f);
    }

    /** How a star's light is shared among the colours: its Planck curve scaled to its own peak, over the rainbow. */
    static void coloursInset(Graphics2D g, Rectangle b, double T) {
        double x0 = b.x + 4, w = b.width - 8, top = b.y + 26, base = b.getMaxY() - 24;
        for (int nm = 390; nm < 700; nm += 3) {
            g.setColor(alpha(wave(nm), 190));
            g.fill(new Rectangle2D.Double(x0 + w * (nm - 100) / 1400, top, 3 * w / 1400 + 0.6, base - top));
        }
        double pk = WIEN / T * 1e9, mx = planck(pk * 1e-9, T);
        Path2D.Double p = new Path2D.Double();
        for (int i = 0; i <= 200; i++) {
            double nm = 100 + 7.0 * i, y = base - (base - top - 6) * planck(nm * 1e-9, T) / mx;
            if (i == 0) p.moveTo(x0, y); else p.lineTo(x0 + w * (nm - 100) / 1400, y);
        }
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(p);
        double px = x0 + w * (pk - 100) / 1400;
        g.fill(new Ellipse2D.Double(px - 5, top + 1, 10, 10));
        g.setFont(LessonStudio.uiFont(Font.BOLD, 12f));
        FontMetrics fm = g.getFontMetrics();
        g.drawString("peak", (float) clamp(px - fm.stringWidth("peak") / 2.0, x0, x0 + w - 40), (float) top - 6);
        g.setFont(LessonStudio.uiFont(Font.PLAIN, 11.5f));
        fm = g.getFontMetrics();
        g.setColor(DIM);
        g.drawString("ultraviolet", (float) x0, (float) base + 16);
        g.drawString("infrared", (float) (x0 + w - fm.stringWidth("infrared")), (float) base + 16);
        g.setColor(INK);
        g.drawString("visible", (float) (x0 + w * 445 / 1400 - fm.stringWidth("visible") / 2.0), (float) base + 16);
    }

    void guided(List<LessonStudio.Step> s) {
        colourStep = step("What does a star's colour tell you?", """
                Here is the real Sun beside a star that you control. Both are the same size. Stars come in
                different colours: some are orange-red, some yellow-white, some blue-white.
                """)
                .was("The Sun is (nearly) a blackbody")
                .predict("Which star is the hottest?", 2,
                        "The blue-white one. It is the opposite of a water tap: for stars, **red is cool and blue is hot**.",
                        () -> tempTo = 15000,
                        "The orange-red star", "The yellow-white star", "The blue-white star")
                .tryIt("Slide from cool to hot. Watch the star's colour, and where the peak goes in the box.")
                .key("A star's colour is a thermometer. **Cooler stars look redder. Hotter stars look bluer.**")
                .more("""
                        Every star gives off light of all colours, but not equally. The curve in the box shows how much.
                        Its highest point slides toward blue as the star gets hotter. This is {k:Wien's law}.

                        You have seen it with metal: a warm stove ring glows dull red, and a very hot wire glows
                        white.

                        People glow too, at 37 °C, but in infrared light that our eyes can't see.
                        """)
                .maths("""
                        $ peak wavelength = 2,900,000 nm / temperature (K)

                        **Sun:** 2,900,000 / 5,800 = 500 nm, in the middle of visible light.

                        **3,000 K star:** 970 nm, in the infrared. **15,000 K star:** 190 nm, in the ultraviolet.

                        Kelvins (K) are degrees Celsius plus 273.
                        """)
                .unit(R_SUN)
                .cam(this::pairView)
                .enter(() -> { sunOnly(); star(3200, 1); })
                .controls(c -> c.slider("Your star's temperature", Math.log(2800), Math.log(20000), () -> Math.log(temp), x -> temp = tempTo = Math.exp(x), x -> kelvin(Math.exp(x))))
                .scene((r, hud, t) -> {
                    whatIfStar(r);
                    hud.title("Your star", starColor(temp));
                    hud.row("temperature", kelvin(temp));
                    hud.row("colour", colourName(temp), starColor(temp));
                    hud.inset("The colours in its light", 300, 200, (g, b) -> coloursInset(g, b, temp));
                });

        brightStep = step("How much brighter is a hotter star?", """
                Now compare how much light they give off. Your star starts as a twin of the Sun: same size,
                same temperature.
                """)
                .was("Stefan–Boltzmann: hot stars are fierce")
                .predict("Make it twice as hot but keep its size. How much more light does it give off?", 2,
                        "**16 times more!** Doubling the temperature doubles the light four times over: 2 × 2 × 2 × 2.",
                        () -> { tempTo = 2 * T_SUN; radiusTo = 1; },
                        "2 times", "4 times", "16 times")
                .tryIt("Make a star that is cooler than the Sun but gives off more light. What must you change?")
                .key("Hotter stars shine much brighter. **Twice as hot means 16 times the light.** Bigger stars shine brighter too.")
                .more("""
                        The total light depends on two things: how hot the surface is and how much surface there is.

                        That is why a cool **red giant** can outshine the Sun: it is enormous. Red dwarfs are both cool
                        and small, so they are very faint. Not one can be seen without a telescope.
                        """)
                .maths("""
                        The {k:Stefan–Boltzmann law}, compared with the Sun:

                        $ light = (radius)² × (temperature / 5,800 K)⁴

                        Twice as hot: 2⁴ = 16. Twice as wide: 2² = 4. Both: 64.
                        """)
                .unit(R_SUN)
                .cam(this::pairView)
                .enter(() -> { sunOnly(); star(T_SUN, 1); })
                .controls(c -> {
                    c.slider("Its temperature", 3000, 12000, () -> temp, x -> temp = tempTo = x, x -> kelvin(x));
                    c.slider("Its size", 0.2, 4, () -> radius, x -> radius = radiusTo = x, x -> String.format("%.1f times the Sun", x));
                })
                .scene((r, hud, t) -> {
                    whatIfStar(r);
                    double L = radius * radius * Math.pow(temp / T_SUN, 4);
                    hud.title("Your star and the Sun", starColor(temp));
                    hud.row("temperature", String.format("%.1f times the Sun's", temp / T_SUN));
                    hud.row("width", String.format("%.1f times the Sun's", radius));
                    hud.row("light it gives off", brightStep.predict.open() ? "?" : (L < 10 ? String.format("%.2g", L) : String.format("%,.0f", L)) + " times the Sun's", SUN_C);
                });

        warmStep = step("Which planet is the hottest?", """
                Sunlight warms the planets. Mercury is the closest to the Sun, then Venus, then Earth, then
                Mars.
                """)
                .was("How warm is each planet?")
                .predict("Which planet has the hottest surface?", 1,
                        "**Venus, at 464 °C.** Its thick air traps heat like a blanket. This is the {k:greenhouse effect}.",
                        () -> airless = false,
                        "Mercury", "Venus", "Earth")
                .tryIt("Take away the heat trapped by the air. Which planet changes most? What happens to Earth?")
                .key("Distance from the Sun sets how much heat a planet gets. Its **air** decides how much heat it keeps.")
                .more("""
                        Earth's greenhouse effect warms us by about 33 degrees. Without it, the average would be
                        −18 °C and the oceans would freeze.

                        Mercury has almost no air. Its days reach 430 °C, but its nights fall to −180 °C.

                        The giant planets have no solid surface, so their temperatures are for their cloud tops.
                        Jupiter, Saturn and Neptune also give off heat from inside.
                        """)
                .maths("""
                        Without a greenhouse effect, a planet's temperature in kelvins is about

                        $ T = 279 K × (1 − A)^¼ / √d

                        where **d** is its distance in AU and **A** is the share of sunlight it reflects.

                        For Earth, d = 1 and A = 0.31, so T = 254 K, or −19 °C.
                        """)
                .unit(AU).symbols(17)
                .cam(() -> zone == 0 ? new double[]{0, 0, 1.7 * AU, 25, 0} : new double[]{0, 0, 31 * AU, 30, 0})
                .enter(() -> { host.showOnly(null, PLANETS); host.setOrbits(true, false); host.setTime(5 * DAY); zone = 0; airless = false; })
                .controls(c -> {
                    c.toggle("Take away the heat trapped by air (what-if)", () -> airless, x -> airless = x);
                    c.choices("Show", new String[]{"Inner planets", "Outer planets"}, () -> zone, k -> zone = k);
                })
                .scene((r, hud, t) -> {
                    boolean told = !warmStep.predict.open();
                    hud.title(airless ? "Average, without trapped heat" : "Average temperature", ORANGE);
                    orbits(r, PLANETS);
                    for (int i = zone * 4; i < zone * 4 + 4; i++) {
                        double[] p = pos(host.state(PLANETS[i]));
                        double k = airless ? tEq(T_SUN, R_SUN, ALBEDO[i], len(p)) : T_MEAS[i];
                        String deg = told ? celsius(k) : "?";
                        r.label(scaleV(p, 1 / AU), PLANETS[i] + (told ? ": " + deg : ""), heat(told ? k : 288), 14f, 0, i == 4 || i == 5 ? 38 : 32);
                        hud.row(PLANETS[i], deg, heat(told ? k : 288));
                    }
                    hud.note(SIZES);
                });

        marsStep = step("Does Mars get warmer when it is closer?", """
                Mars's orbit is stretched. Its distance from the Sun changes from **207** to **249** million km
                and back again in each Martian year.
                """)
                .was("An eccentric orbit: Mars's seasons of distance")
                .predict("How much warmer is Mars at its closest than at its farthest?", 1,
                        "About **20 degrees**. It gets 45% more sunlight at its closest point.",
                        () -> { host.setTime(0); glideTo(host.simTime() + toPeri(), 6); },
                        "No warmer", "About 20 degrees", "About 200 degrees")
                .tryIt("Play a Martian year. Watch its distance and its temperature together.")
                .key("A planet on a stretched orbit warms up when it is close to the Sun and cools when it is far away.")
                .more("""
                        On Earth this hardly matters, because our orbit is almost a circle. Our seasons come from the
                        tilt of Earth's axis.

                        Mars is tilted too, by 25°. Its southern summer comes when it is closest to the Sun, so it is
                        hotter than the northern summer. That is when huge dust storms can cover the whole planet.
                        """)
                .unit(AU).symbols(22)
                .cam(() -> new double[]{0, 0, 1.95 * AU, 22, 0})
                .enter(() -> { host.showOnly(null, "Mars"); host.setOrbits(true, false); host.setTime(0); jumpTo(host.simTime() + toPeri() - 250 * DAY); })
                .controls(c -> c.play("Play a Martian year", "Pause", () -> host.timeScale() > 0, on -> host.setTime(on ? 45 * DAY : 0)))
                .scene((r, hud, t) -> {
                    int i = host.planet("Mars");
                    double[] P = scaleV(host.planetOrbit(i, 0), 1 / AU), Q = scaleV(host.planetOrbit(i, Math.PI), 1 / AU);
                    double[] m = scaleV(pos(host.state("Mars")), 1 / AU);
                    boolean told = !marsStep.predict.open();
                    double now = tEq(T_SUN, R_SUN, ALBEDO[3], len(m) * AU);
                    orbits(r, "Mars");
                    r.line(v(0, 0, 0), P, PERI_C, 3f, false);
                    r.line(v(0, 0, 0), Q, APO_C, 3f, false);
                    r.label(P, "closest" + (told ? ": " + celsius(tEq(T_SUN, R_SUN, ALBEDO[3], len(P) * AU)) : ""), PERI_C, 14f, 0, -34);
                    r.label(Q, "farthest" + (told ? ": " + celsius(tEq(T_SUN, R_SUN, ALBEDO[3], len(Q) * AU)) : ""), APO_C, 14f, 0, -34);
                    r.label(m, "Mars", planetColor("Mars"), 14f, 0, 34);
                    hud.title("Mars now", ORANGE);
                    hud.row("distance", String.format("%.0f million km", len(m) * AU / 1e9));
                    hud.row("average temperature", told ? celsius(now) : "?", ORANGE);
                    hud.note("Mars is drawn far too big so you can see it. Its orbit is to scale.");
                });

        zoneStep = step("Where could another Earth be?", """
                In the green ring, a planet like Earth could have **liquid water**. This is called the
                {k:habitable zone}. Here it is around the Sun.
                """)
                .was("Around a different star")
                .predict("Swap the Sun for a small, cool, red star. Where does the green ring go?", 0,
                        "Much closer in. A small red star gives off so little light that a planet must huddle close to stay warm.",
                        () -> pickStar(2),
                        "Closer to the star", "Farther from the star", "It stays in the same place")
                .tryIt("Try each star. Which one would put Earth's orbit in the green ring?")
                .key("Every star has a zone where water could be liquid. It is **close to faint stars** and **far from bright ones**.")
                .more("""
                        Most stars are small and red, so many of the planets we find in habitable zones are very close
                        to their stars. Such a planet may always keep the same side facing its star, as the Moon does
                        with Earth.

                        Being in the zone isn't enough. A planet also needs the right air. The Moon is in the Sun's
                        habitable zone, but it is dry.
                        """)
                .maths("""
                        The ring moves with the square root of the star's light, compared with the Sun:

                        $ distance = √(star's light) × 0.95 to 1.67 AU

                        The small red star gives off 2% of the Sun's light, and √0.02 = 0.15. Its ring runs from about
                        0.14 to 0.25 AU.
                        """)
                .unit(AU).symbols(15)
                .cam(() -> new double[]{0, 0, clamp(1.95 * Math.sqrt(light()), 0.42, 20) * AU, 25, 0})
                .enter(() -> { host.showOnly(null, "Mercury", "Venus", "Earth", "Mars"); host.setOrbits(true, false); host.setTime(5 * DAY); pickStar(0); })
                .controls(c -> c.choices("Put this star in the Sun's place", STAR_NAMES, () -> starPick, this::pickStar))
                .scene((r, hud, t) -> {
                    double k = Math.sqrt(light()), in = 0.95 * k, out = 1.67 * k;
                    int n = 90;
                    for (int i = 0; i < n; i++) {
                        double a = 2 * Math.PI * i / n, b = 2 * Math.PI * (i + 1) / n;
                        r.poly(new double[][]{v(in * Math.cos(a), in * Math.sin(a), 0), v(out * Math.cos(a), out * Math.sin(a), 0),
                                v(out * Math.cos(b), out * Math.sin(b), 0), v(in * Math.cos(b), in * Math.sin(b), 0)}, new Color(90, 220, 130, 62), null, 0, 0.3);
                    }
                    r.polyline(ringOf(in), true, GREEN, 1.8f, false);
                    r.polyline(ringOf(out), true, GREEN, 1.8f, false);
                    r.label(v(0, (in + out) / 2, 0), "habitable zone", GREEN, 14f, 0, 0);
                    names(r, 15, "Mercury", "Venus", "Earth", "Mars");
                    if (starPick > 0) r.dot(v(0, 0, 0), 9 + 4 * radius, starColor(temp), -5);
                    hud.title(STAR_NAMES[starPick], starColor(temp));
                    hud.row("temperature", kelvin(temp));
                    hud.row("light it gives off", light() < 0.995 ? String.format("%.0f%% of the Sun's", 100 * light()) : light() < 1.01 ? "1 Sun" : String.format("%.0f times the Sun's", light()));
                    hud.row("habitable zone", String.format("%.2f to %.2f AU", in, out), GREEN);
                    hud.note("Our planets' orbits are shown for comparison. Planets are drawn far too big.");
                });

        ast101(s, colourStep, brightStep, warmStep, marsStep, zoneStep,
                step("Check: a red star and a blue star", """
                        You look up and see two stars. One is **orange-red**. The other is **blue-white**.
                        """)
                .reviews("What does a star's colour tell you?")
                .unit(AU)
                .cam(() -> MagnitudeLesson.ATOM_CAM)
                .notToScale()
                .enter(() -> { sunOnly(); star(3200, 1); })
                .quiz("Which one is hotter?", 1,
                      "Blue-white stars are the hottest. Their surfaces can be 10,000 K or more. Orange-red stars are about 3,000 K.",
                      "The orange-red star", "The blue-white star", "You can't tell from the colour")
                .why("On a tap red means hot. For stars it is the other way around.",
                     null,
                     "You can. Colour is how astronomers take a star's temperature from far away.")
                .scene((r, hud, t) -> {
                    double[] a = add(MagnitudeLesson.ATOM, v(0.3, 0, 0)), b = add(MagnitudeLesson.ATOM, v(-0.3, 0, 0));
                    Color red = starColor(3200), blue = starColor(15000);
                    r.glow(a, 0.36, alpha(red, 110), 0.5); r.glow(b, 0.36, alpha(blue, 110), 0.5);
                    r.sphere(a, 0.2, 34, 68, (nx, ny, nz, mu) -> LessonStudio.scale(red, 0.5 + 0.5 * mu));
                    r.sphere(b, 0.2, 34, 68, (nx, ny, nz, mu) -> LessonStudio.scale(blue, 0.5 + 0.5 * mu));
                    r.labelBelow(a, 0.2, "orange-red star", red, 14f);
                    r.labelBelow(b, 0.2, "blue-white star", blue, 14f);
                }),

                step("Check: hotter than Mercury", """
                        Mercury is much closer to the Sun than Venus is. Yet Venus is hotter.
                        """)
                .reviews("Which planet is the hottest?")
                .unit(AU).symbols(20)
                .cam(() -> new double[]{0, 0, 0.95 * AU, 25, 0})
                .enter(() -> { host.showOnly(null, "Mercury", "Venus"); host.setOrbits(true, false); host.setTime(3 * DAY); })
                .quiz("Why is Venus so hot?", 2,
                      "Its thick air, mostly carbon dioxide, lets sunlight in but keeps heat from getting out: the greenhouse effect.",
                      "It is bigger than Mercury", "It makes its own light", "Its thick air traps heat")
                .why("Size isn't the reason. Jupiter is the biggest planet, and its cloud tops are freezing.",
                     "Planets don't make their own light. They reflect sunlight.",
                     null)
                .scene((r, hud, t) -> { names(r, 20, "Mercury", "Venus"); hud.note(SIZES); }));

        ast101(s, brightStep.exam("A cool star that outshines the Sun", """
                        Some red stars are **cooler** than the Sun, but they give off hundreds of times more light.
                        """, null, () -> { tempTo = 3500; radiusTo = 4; })
                .quiz("How can that be?", 2,
                      "They are enormous. Each square metre gives off less light than the Sun's, but there are far more square metres. Here a star just 4 times as wide as the Sun already gives off more light.",
                      "Red light is brighter than yellow light", "They are closer to us", "They are much bigger than the Sun", "They are hotter inside")
                .why("Red is the colour of the **coolest** stars. Each square metre of them gives off less light.",
                     "Being closer makes a star **look** brighter. It doesn't change how much light it gives off.",
                     null,
                     "The light comes from the surface, and that is cooler than the Sun's. What else could be different?"));
    }

    double light() { return radius * radius * Math.pow(temp / T_SUN, 4); }
    void pickStar(int k) { starPick = k; tempTo = STAR[k][0]; radiusTo = STAR[k][1]; }
    static double[][] ringOf(double q) {
        double[][] p = new double[140][];
        for (int i = 0; i < 140; i++) p[i] = v(q * Math.cos(2 * Math.PI * i / 140), q * Math.sin(2 * Math.PI * i / 140), 0);
        return p;
    }
    /** From icy blue to hot orange, for a temperature label (K). */
    static Color heat(double k) { return k < 180 ? new Color(150, 200, 255) : k < 265 ? new Color(190, 225, 255) : k < 320 ? new Color(170, 240, 170) : new Color(255, 160, 90); }
    /** Seconds until Mars is next at its closest point to the Sun. */
    double toPeri() {
        int i = host.planet("Mars");
        double E = host.planetEccAnomaly(i), M = E - host.planetEcc(i) * Math.sin(E), P = 686.98 * DAY;
        return (1 - (((M / (2 * Math.PI)) % 1) + 1) % 1) * P;
    }

    LessonStudio.LessonDef build() {
        List<LessonStudio.Step> s = new ArrayList<>();

        s.add(step("The Sun is (nearly) a blackbody", """
                A {k:blackbody} absorbs all light that falls on it and, in thermal equilibrium,
                re-radiates the energy with a spectrum that depends **only on its temperature**:
                Planck's law,

                $ Bλ(T) = (2hc² / λ⁵) / (e^(hc/λkT) − 1)

                Stars are close to blackbodies. The inset shows the curve for the real Sun (5772 K) and
                for any temperature you choose. Hotter bodies are brighter at **every** wavelength, and
                their peak moves to shorter wavelengths, {k:Wien's law}:

                $ λmax = 2.898 × 10⁻³ m·K / T

                That is why cool stars look red and hot stars blue-white. A room-temperature object
                (300 K) peaks at 10 µm, far in the infrared, which is why a cold blackbody looks black.
                """)
                .unit(R_SUN)
                .cam(() -> nearSun(4.5, 55, 25))
                .enter(() -> { sunOnly(); temp = T_SUN; })
                .controls(c -> {
                    c.slider("Temperature T", 2000, 30000, () -> temp, x -> temp = x, x -> String.format("%,.0f K", x));
                    c.button("Reset to the Sun (5772 K)", () -> temp = T_SUN);
                })
                .scene((r, hud, t) -> {
                    r.labelBelow(v(0, 0, 0), 1, "the Sun: 5772 K", SUN_C, 12.5f);
                    double F = SIGMA * Math.pow(temp, 4), L = 4 * Math.PI * R_SUN * R_SUN * F;
                    hud.title("A blackbody at " + String.format("%,.0f K", temp), starColor(temp));
                    hud.row("peak wavelength λmax", String.format("%.0f nm", WIEN / temp * 1e9), ACCENT);
                    hud.row("surface flux σT⁴", sci(F, 2) + " W/m²");
                    hud.row("luminosity at the Sun's size", sci(L, 2) + " W  = " + String.format("%.3g L(Sun)", L / L_SUN));
                    hud.formula("λmax T = 2.898 × 10⁻³ m·K");
                    hud.inset("Planck curves", 290, 220, (g, b) -> planckInset(g, b, temp));
                }));

        s.add(step("Stefan–Boltzmann: hot stars are fierce", """
                Add up a blackbody's emission over all wavelengths and directions and you get its
                surface flux, the {k:Stefan–Boltzmann law}:

                $ F = σ T⁴,   σ = 5.67 × 10⁻⁸ W m⁻² K⁻⁴

                Double the temperature and each square metre shines 2⁴ = 16 times brighter. A star's
                luminosity is that flux times its surface area:

                $ L = 4π R² σ T⁴

                The star beside the Sun is yours to set. The slides' example: an M dwarf at 3000 K
                with 0.1 times the Sun's radius, against the Sun at about 6000 K.
                """)
                .unit(R_SUN)
                .cam(this::pairView)
                .enter(() -> { sunOnly(); temp = 3000; radius = 0.1; })
                .controls(c -> {
                    c.slider("Star's temperature", 2500, 12000, () -> temp, x -> temp = x, x -> String.format("%,.0f K", x));
                    c.slider("Star's radius", 0.1, 3, () -> radius, x -> radius = x, x -> String.format("%.2f solar radii", x));
                    c.button("The slides' M dwarf: 3000 K, 0.1 solar radii", () -> { temp = 3000; radius = 0.1; });
                    c.button("A Sun twin", () -> { temp = T_SUN; radius = 1; });
                })
                .scene((r, hud, t) -> {
                    double[] c0 = v(starX(), 0, 0);
                    Color col = starColor(temp);
                    r.glow(c0, radius * 1.8, alpha(col, 90), 0.5);
                    int n = radius > 0.8 ? 30 : 14;
                    r.sphere(c0, radius, n, 2 * n, (nx, ny, nz, mu) -> LessonStudio.scale(col, 0.55 + 0.45 * mu));
                    r.labelBelow(c0, radius, String.format("%,.0f K, %.2f solar radii", temp, radius), col, 12.5f);
                    r.labelBelow(v(0, 0, 0), 1, "the Sun: 5772 K", SUN_C, 12.5f);
                    double fr = Math.pow(temp / T_SUN, 4), lr = radius * radius * fr;
                    hud.title("The star vs the Sun", col);
                    hud.row("temperature ratio T / T(Sun)", String.format("%.3f", temp / T_SUN));
                    hud.row("surface flux ratio (T / T(Sun))⁴", fmtRatio(fr), ACCENT);
                    hud.row("area ratio (R / R(Sun))²", fmtRatio(radius * radius));
                    hud.row("luminosity ratio L / L(Sun)", fmtRatio(lr), ACCENT);
                    hud.formula("L = 4πR² σT⁴");
                }));

        s.add(step("How warm is each planet?", """
                A planet absorbs sunlight on its disc (area πR²) and re-radiates as a blackbody from its
                whole surface (4πR²). Balancing the two gives its {k:equilibrium temperature}:

                $ T(eq) = T(Sun) × (1 − A)^¼ × √(R(Sun) / 2d)

                where A is the fraction of sunlight it reflects (its albedo) and d its distance. The labels
                show T(eq) from each planet's real distance today.

                Compare the measured temperatures. Venus is far hotter (a runaway greenhouse); Earth is
                33 K warmer (a mild greenhouse); Jupiter, Saturn and Neptune give off extra heat from
                inside. Planets are so cool that they glow in the **infrared**, at about 10–50 µm.
                """)
                .beyondSlides()                 // planet temperatures, albedo and the greenhouse effect aren't in the slides
                .unit(AU)
                .cam(() -> zone == 0 ? new double[]{0, 0, 1.7 * AU, 35, 0} : new double[]{0, 0, 31 * AU, 40, 0})
                .enter(() -> { host.showOnly(null, PLANETS); host.setOrbits(true, true); host.setTime(5 * DAY); })
                .controls(c -> c.choices("Show", new String[]{"Inner planets", "Outer planets"}, () -> zone, k -> zone = k))
                .scene((r, hud, t) -> {
                    hud.title("Equilibrium vs measured", ACCENT);
                    for (int i = 0; i < 8; i++) {
                        double[] p = pos(host.state(PLANETS[i]));
                        double d = len(p), Te = tEq(T_SUN, R_SUN, ALBEDO[i], d);
                        if ((zone == 0) == (i < 4)) r.label(scaleV(p, 1 / AU), String.format("%.0f K", Te), ORANGE, 12f, 0, 18);
                        hud.row(PLANETS[i], String.format("%.2f AU   T(eq) %3.0f K   measured %3.0f K", d / AU, Te, T_MEAS[i]),
                                Math.abs(T_MEAS[i] - Te) > 40 ? ORANGE : INK);
                    }
                    hud.formula("T(eq) = T(Sun) (1 − A)^¼ √(R(Sun) / 2d)");
                    hud.inset("Sun vs Earth: where each one glows", 260, 170, BlackbodyLesson::sunEarthInset);
                }));

        s.add(step("An eccentric orbit: Mars's seasons of distance", """
                Mars's orbit is noticeably eccentric (e = 0.093), so its distance from the Sun swings
                from 1.38 AU to 1.67 AU. Since T(eq) ∝ 1 / √d, its equilibrium temperature swings
                too:

                $ T(perihelion) / T(aphelion) = √(Q / q) ≈ 1.10

                about 20 K. Sunlight at Mars is 45% stronger at perihelion, which makes southern summer
                (near perihelion) the season of global dust storms.
                """)
                .beyondSlides()                 // equilibrium temperature isn't in the slides
                .unit(AU)
                .cam(() -> new double[]{0, 0, 1.9 * AU, 30, 0})
                .enter(() -> { host.showOnly(null, "Earth", "Mars"); host.setOrbits(true, true); host.setTime(20 * DAY); })
                .controls(c -> timeSlider(c, "days", DAY, 40))
                .scene((r, hud, t) -> {
                    int i = host.planet("Mars");
                    double a = host.planetA(i), e = host.planetEcc(i);
                    double[] P = scaleV(host.planetOrbit(i, 0), 1 / AU), Q = scaleV(host.planetOrbit(i, Math.PI), 1 / AU);
                    double[] m = scaleV(pos(host.state("Mars")), 1 / AU);
                    double d = len(m) * AU, Tq = tEq(T_SUN, R_SUN, ALBEDO[3], a * (1 - e)), TQ = tEq(T_SUN, R_SUN, ALBEDO[3], a * (1 + e));
                    r.line(v(0, 0, 0), P, PERI_C, 2.4f, false);
                    r.line(v(0, 0, 0), Q, APO_C, 2.4f, false);
                    r.label(P, String.format("perihelion: %.0f K", Tq), PERI_C, 12.5f, 0, -18);
                    r.label(Q, String.format("aphelion: %.0f K", TQ), APO_C, 12.5f, 0, -18);
                    r.label(m, String.format("%.0f K", tEq(T_SUN, R_SUN, ALBEDO[3], d)), ORANGE, 12.5f, 0, 18);
                    hud.title("Mars", ORANGE);
                    hud.row("distance now", au(d / AU));
                    hud.row("T(eq) now", String.format("%.1f K", tEq(T_SUN, R_SUN, ALBEDO[3], d)), ORANGE);
                    hud.row("at perihelion  q = " + au(a * (1 - e) / AU), String.format("%.1f K", Tq), PERI_C);
                    hud.row("at aphelion  Q = " + au(a * (1 + e) / AU), String.format("%.1f K", TQ), APO_C);
                    hud.row("sunlight at q vs Q  (Q / q)²", String.format("%.2f×", sq((1 + e) / (1 - e))));
                    hud.formula("T(eq) ∝ 1 / √d");
                }));

        s.add(step("Around a different star", """
                Put a different star in the Sun's place. Its luminosity L = 4πR²σT⁴ sets where a planet
                is comfortable. The green ring is where an Earth-like planet (albedo 0.3) would sit at
                Earth's 255 K:

                $ d = (R / 2) × (T (1 − A)^¼ / 255 K)²

                For the Sun that is 1 AU. Around the slides' M dwarf (3000 K, 0.1 solar radii, about 1/1400 of
                the Sun's luminosity) it shrinks to **0.027 AU**, fourteen times closer than Mercury.
                Planets that close are locked with one face to their star, like the Moon to Earth.
                """)
                .beyondSlides()                 // equilibrium temperature and habitable zones aren't in the slides
                .unit(AU)
                .cam(() -> {
                    double d = dFor(temp, radius * R_SUN, ALBEDO[2], 255) / AU;
                    return new double[]{0, 0, clamp(1.5 * d, 0.06, 20) * AU, 30, 0};
                })
                .enter(() -> {
                    host.showOnly(null, "Mercury", "Venus", "Earth", "Mars"); host.setOrbits(true, true); host.setTime(5 * DAY);
                    temp = 3000; radius = 0.1;
                })
                .controls(c -> {
                    c.slider("Star's temperature", 2500, 10000, () -> temp, x -> temp = x, x -> String.format("%,.0f K", x));
                    c.slider("Star's radius", 0.1, 3, () -> radius, x -> radius = x, x -> String.format("%.2f solar radii", x));
                    c.button("The slides' M dwarf: 3000 K, 0.1 solar radii", () -> { temp = 3000; radius = 0.1; });
                    c.button("The Sun", () -> { temp = T_SUN; radius = 1; });
                })
                .scene((r, hud, t) -> {
                    double d = dFor(temp, radius * R_SUN, ALBEDO[2], 255) / AU;
                    int n = 140;
                    double[][] ring = new double[n][];
                    for (int i = 0; i < n; i++) ring[i] = v(d * Math.cos(2 * Math.PI * i / n), d * Math.sin(2 * Math.PI * i / n), 0);
                    r.polyline(ring, true, GREEN, 2.4f, true);
                    r.label(ring[n / 8], String.format("255 K at %.3g AU", d), GREEN, 12.5f, 0, -16);
                    r.labelBelow(v(0, 0, 0), R_SUN / AU, String.format("the real Sun; your star would be %.2f× its size", radius), DIM, 11.5f);
                    double L = radius * radius * Math.pow(temp / T_SUN, 4);
                    hud.title("A what-if star", starColor(temp));
                    hud.row("temperature / radius", String.format("%,.0f K  /  %.2f solar radii", temp, radius));
                    hud.row("luminosity", fmtRatio(L) + " the Sun's", ACCENT);
                    hud.row("Earth-like orbit (255 K)", String.format("%.3g AU", d), GREEN);
                    hud.gap();
                    for (int i = 0; i < 4; i++) {
                        double dp = len(pos(host.state(PLANETS[i])));
                        hud.row(PLANETS[i] + " would be", String.format("%.0f K", tEq(temp, radius * R_SUN, ALBEDO[i], dp)));
                    }
                    hud.formula("L = 4πR²σT⁴");
                }));

        s.add(step("Check: surface flux", """
                An M dwarf has a temperature of **3000 K**. A Sun-like G star has **6000 K**.
                """)
                .unit(R_SUN)
                .cam(() -> new double[]{1.9 * R_SUN, 0, 4.2 * R_SUN, 8, 0})
                .enter(() -> { sunOnly(); temp = 3000; radius = 0.1; })
                .quiz("How does the G star's surface flux compare with the M dwarf's?", 2,
                      "F = σT⁴, so F(G) / F(M) = (6000 / 3000)⁴ = 2⁴ = 16. Each square metre of the G star "
                    + "radiates 16 times more.",
                      "2 times", "4 times", "16 times", "1600 times")
                .why("2 is the ratio of the temperatures. Surface flux grows much faster than temperature: F = σT⁴.",
                     "That's (6000 / 3000)², the second power. Stefan–Boltzmann has T to the fourth: F = σT⁴.",
                     null,
                     "That brings in the stars' sizes, which gives their luminosities. Surface flux is per square metre of surface, so size doesn't enter.")
                .scene((r, hud, t) -> {
                    double[] c0 = v(3.8, 0, 0);
                    Color col = starColor(3000);
                    r.sphere(c0, 0.1, 10, 20, (nx, ny, nz, mu) -> LessonStudio.scale(col, 0.55 + 0.45 * mu));
                    r.labelBelow(c0, 0.1, "M dwarf", col, 12.5f);
                    r.labelBelow(v(0, 0, 0), 1, "G star (like the Sun)", SUN_C, 12.5f);
                }));

        s.add(step("Check: luminosity", """
                Now include their sizes: the M dwarf (3000 K) has **0.1** times the Sun's radius; the G
                star (6000 K) has **1** solar radius.
                """)
                .unit(R_SUN)
                .cam(() -> new double[]{1.9 * R_SUN, 0, 4.2 * R_SUN, 8, 0})
                .enter(() -> { sunOnly(); temp = 3000; radius = 0.1; })
                .quiz("How much more luminous is the G star?", 3,
                      "L = 4πR²σT⁴, so L(G) / L(M) = (1 / 0.1)² × (6000 / 3000)⁴ = 100 × 16 = 1600.",
                      "16 times", "100 times", "160 times", "1600 times")
                .why("16 is the flux from each square metre. The G star also has far more square metres: its surface area is 4πR².",
                     "100 is the ratio of the surface areas alone. Each square metre of the hotter star also gives off more: F = σT⁴.",
                     "That uses the ratio of the radii, 10, without squaring it. Surface area goes as R².",
                     null)
                .scene((r, hud, t) -> {
                    double[] c0 = v(3.8, 0, 0);
                    Color col = starColor(3000);
                    r.sphere(c0, 0.1, 10, 20, (nx, ny, nz, mu) -> LessonStudio.scale(col, 0.55 + 0.45 * mu));
                    r.labelBelow(c0, 0.1, "M dwarf: 3000 K, 0.1 solar radii", col, 12.5f);
                    r.labelBelow(v(0, 0, 0), 1, "G star: 6000 K, 1 solar radius", SUN_C, 12.5f);
                }));

        s.add(step("Check: the Sun's colour", """
                The Sun's surface is at about **5800 K**.
                """)
                .reviews("The Sun is (nearly) a blackbody")
                .unit(R_SUN)
                .cam(() -> nearSun(4.5, 55, 25))
                .enter(() -> { sunOnly(); temp = 5800; })
                .quiz("Where does its spectrum peak?", 1,
                      "λmax = 2.898 × 10⁻³ m·K / 5800 K = 5.0 × 10⁻⁷ m = 500 nm: blue-green, right in the "
                    + "middle of the visible band (380–750 nm). Our eyes evolved to use the light the Sun "
                    + "gives most of.",
                      "About 50 nm, ultraviolet", "About 500 nm, in the visible", "About 5 µm, infrared", "About 1 mm, radio")
                .why("A peak in the ultraviolet belongs to a star about ten times hotter than the Sun. Check the powers of ten in λmax = 2.898 × 10⁻³ m·K / T.",
                     null,
                     "A peak at 5 µm belongs to something at about 600 K, like a hot oven, far cooler than the Sun. Check the powers of ten in Wien's law.",
                     "A peak near 1 mm belongs to something only a few kelvin above absolute zero, like the cosmic microwave background. Check the powers of ten in Wien's law.")
                .scene((r, hud, t) -> hud.inset("Planck curve", 290, 220, (g, b) -> planckInset(g, b, 5800))));

        guided(s);
        return new LessonStudio.LessonDef("Intermediate", "Hot Bodies Glow",
                "Blackbodies: Planck, Wien and Stefan–Boltzmann",
                LessonStudio.SHOW_BEYOND_SLIDES
                    ? "Read the Sun's temperature off its spectrum, put a red dwarf beside it, take the "
                    + "temperature of every planet from its real distance, and move the Earth-like zone "
                    + "around a cooler star."
                    : "Read the Sun's temperature off its spectrum with Planck's and Wien's laws, then put a "
                    + "red dwarf beside it and compare their surface fluxes and luminosities.",
                new Color(255, 120, 90), s, this::tick);
    }

    static String fmtRatio(double x) {
        return x >= 100 ? String.format("%,.0f×", x) : x >= 0.01 ? String.format("%.3g×", x) : sci(x, 2) + "×";
    }
}
