import java.awt.*;
import java.util.List;

/**
 * AST101's guided steps for {@link LessonStudio.LightLesson}: a star's luminosity, a bubble around
 * it, and sunlight spreading thinner with distance, with that lesson's packets of light.
 */
final class LightGuide extends LessonKit {

    final LessonStudio.LightLesson o;
    LightGuide(LessonStudio.LightLesson o) { super(o.host); this.o = o; }

    static final double UPA = LessonStudio.LightLesson.UPA, CONE = LessonStudio.LightLesson.CONE;
    static final Color[] SHEET = {new Color(255, 206, 110), new Color(255, 160, 90), new Color(255, 115, 90)};
    double back = 5, backTo = 5;              // how far the viewer has stepped back (solar radii)
    double detTo = Double.NaN;
    LessonStudio.Step powerStep, bubbleStep, spreadStep;

    void tick(double dt) {
        back = LessonStudio.ease(back, backTo, dt, 2);
        if (Double.isNaN(detTo)) return;                 // AST221's slider keeps what it sets
        o.detAU = LessonStudio.ease(o.detAU, detTo, dt, 2);
        if (Math.abs(o.detAU - detTo) < 1e-3) { o.detAU = detTo; detTo = Double.NaN; }
    }

    /** One bundle of sunlight crossing a sheet at 1, 2 and 3 times Earth's distance, cut into Earth-distance squares. */
    void sheets(LessonStudio.R3 r, boolean told) {
        double far = 3.3 * UPA;
        for (int sx = -1; sx <= 1; sx += 2)
            for (int sy = -1; sy <= 1; sy += 2)
                r.line(v(0, 0, 0), LessonStudio.LightLesson.gn(far, sx * CONE, sy * CONE), new Color(255, 220, 150, 90), 1.4f, true);
        for (int k = 1; k <= 3; k++) {
            double rk = k * UPA;
            int cut = told ? k : 1;
            for (int i = 0; i < cut; i++)
                for (int j = 0; j < cut; j++) {
                    double u0 = -CONE + 2 * CONE * i / cut, u1 = -CONE + 2 * CONE * (i + 1) / cut;
                    double w0 = -CONE + 2 * CONE * j / cut, w1 = -CONE + 2 * CONE * (j + 1) / cut;
                    double[][] q = {LessonStudio.LightLesson.gn(rk, u0, w0), LessonStudio.LightLesson.gn(rk, u1, w0),
                            LessonStudio.LightLesson.gn(rk, u1, w1), LessonStudio.LightLesson.gn(rk, u0, w1)};
                    r.poly(q, alpha(SHEET[k - 1], 150 / (k * k) + 25), alpha(SHEET[k - 1], 235), 2f);
                }
            r.label(LessonStudio.LightLesson.gn(rk, 0, CONE), k == 1 ? "Earth's distance: 1 square" : k + " times as far" + (told ? ": " + k * k + " squares" : ""),
                    SHEET[k - 1], 14f, 0, -20);
        }
    }

    void panel(LessonStudio.R3 r) {
        double rd = o.detAU * UPA, hw = CONE / o.detAU;
        double[][] q = {LessonStudio.LightLesson.gn(rd, -hw, -hw), LessonStudio.LightLesson.gn(rd, hw, -hw),
                LessonStudio.LightLesson.gn(rd, hw, hw), LessonStudio.LightLesson.gn(rd, -hw, hw)};
        boolean hit = !o.detT.isEmpty() && o.now - o.detT.peekLast() < 0.15;
        r.poly(q, new Color(120, 255, 170, hit ? 210 : 110), new Color(150, 255, 190), 2.6f, -0.02);
        r.label(LessonStudio.LightLesson.gn(rd, 0, -hw), "your solar panel", GREEN, 14f, 0, 22);
    }

    static String share(double au) {
        double p = 100 / (au * au);
        return String.format(p < 10 ? "%.1f%%" : "%.0f%%", p);
    }

    void guided(List<LessonStudio.Step> s) {
        powerStep = step("How much power does the Sun give off?", """
                Everything but the Sun is hidden. Each streak is a packet of light leaving it. The Sun
                shines in **every direction** at once, all the time.
                """)
                .was("Luminosity: a star's total power")
                .predict("You move twice as far from the Sun. What happens to the total power it gives off?", 2,
                        "It stays the same. The Sun doesn't know where you are! Its total power is called its {k:luminosity}.",
                        () -> backTo = 10,
                        "It doubles", "It is cut in half", "It stays the same")
                .tryIt("Step back and move closer again. Does the number of packets leaving the Sun change?")
                .key("**Luminosity** is the total power a star gives off in all directions. It doesn't depend on where you are.")
                .more("""
                        The Sun's luminosity is **3.8 × 10²⁶ watts**. In one second it gives off more energy than
                        people have used in all of history.

                        A light bulb works the same way. A 10-watt bulb uses 10 watts whether you are beside it or
                        across the street.
                        """)
                .unit(R_SUN)
                .cam(() -> LessonStudio.LightLesson.nearSun(0, back, 58, 25))
                .enter(() -> { o.sunOnly(R_SUN); o.setMode(LessonStudio.LightLesson.ISO, 60); back = backTo = 5; })
                .controls(c -> c.slider("Step back from the Sun", 4, 12, () -> back, x -> back = backTo = x, x -> String.format("%.1f million km", x * R_SUN / 1e9)))
                .scene((r, hud, t) -> {
                    o.photons(r);
                    hud.title("The Sun's luminosity", SUN_C);
                    hud.row("you are", String.format("%.1f million km away", back * R_SUN / 1e9));
                    hud.row("packets leaving the Sun", powerStep.predict.open() ? "?" : "60 every second");
                    hud.row("total power", powerStep.predict.open() ? "?" : "3.8 × 10²⁶ watts", SUN_C);
                    hud.note("Each streak stands for a huge number of particles of light.");
                });

        bubbleStep = step("Does a bigger bubble catch more light?", """
                Put an imaginary **bubble** around the Sun. Each time a packet of light goes through it, you
                see a flash.
                """)
                .was("Wrap it in a Gaussian bubble")
                .predict("Make the bubble twice as wide. How much light goes through it each second?", 1,
                        "The same amount. All the Sun's light must pass through the bubble, whatever its size. It is just spread over a bigger surface.",
                        () -> o.bubbleRs = 5,
                        "More", "The same amount", "Less")
                .tryIt("Change the size, then try the lumpy bubble. Do the two numbers in the box still match?")
                .key("All of a star's light goes through any bubble around it. A bigger bubble gets the **same light, spread thinner**.")
                .more("""
                        No light is made or lost in empty space. So the same power crosses every bubble, near or
                        far, round or lumpy.

                        That is why sunlight gets weaker as you move away. The next step shows by how much.

                        After you change the size, give the light a moment to reach the new surface.
                        """)
                .unit(R_SUN)
                .cam(() -> LessonStudio.LightLesson.nearSun(0, 8.2, 58, 25))
                .enter(() -> { o.sunOnly(R_SUN); o.setMode(LessonStudio.LightLesson.ISO, 60); o.bubbleRs = 2.5; o.lumpy = false; })
                .controls(c -> {
                    c.slider("Bubble size", 1.5, 6, () -> o.bubbleRs, x -> o.bubbleRs = x, x -> String.format("%.1f times the Sun", x));
                    c.toggle("Make it lumpy", () -> o.lumpy, x -> o.lumpy = x);
                })
                .scene((r, hud, t) -> {
                    o.photons(r);
                    o.bubble(r);
                    o.flashes(r, new Color(140, 230, 255));
                    boolean told = !bubbleStep.predict.open();
                    hud.title("Packets every second", TEAL);
                    hud.row("leaving the Sun", String.format("%.0f", o.emitT.size() / LessonStudio.LightLesson.WINDOW), SUN_C);
                    hud.row("going through the bubble", told ? String.format("%.0f", o.crossT.size() / LessonStudio.LightLesson.WINDOW) : "?", TEAL);
                });

        spreadStep = step("Why is sunlight weaker farther out?", """
                Follow one beam of sunlight. At Earth's distance it fills **one square**. The beam keeps
                spreading as it goes.
                """)
                .was("Flux: the same light, spread thinner")
                .predict("Twice as far away, how many of those squares does the same light fill?", 1,
                        "**4 squares**: 2 wide and 2 high. So each square gets only a quarter of the light.",
                        () -> detTo = 2,
                        "2", "4", "8")
                .tryIt("Move your solar panel to **3** times Earth's distance. How much sunlight does it get?")
                .key("Light spreads out as it travels. **Twice as far means one quarter as bright.** Three times as far means one ninth.")
                .more("""
                        This is the {k:inverse-square law}. The light landing on each square metre is called
                        {k:flux}, or brightness.

                        At Jupiter, 5 times our distance, sunlight is only 1/27 as strong as ours. At Neptune it is
                        1/900. Even so, noon on Neptune is about 400 times brighter than a full Moon night here.

                        It works for any light: a lamp, a candle or a star.
                        """)
                .maths("""
                        $ brightness = luminosity / (4π × distance²)

                        At Earth: 3.83 × 10²⁶ W / (4π × (1.496 × 10¹¹ m)²) = **1,361 watts** on each square metre.

                        At 2 AU: 1,361 / 2² = 340 W. At 3 AU: 1,361 / 3² = 151 W.
                        """)
                .unit(LessonStudio.LightLesson.UNIT_M)
                .cam(() -> LessonStudio.LightLesson.around(1.6, 1.8, 66, 20))
                .enter(() -> { o.sunOnly(LessonStudio.LightLesson.UNIT_M); o.setMode(LessonStudio.LightLesson.BUNDLE, 48); o.detAU = detTo = 1; })
                .controls(c -> c.slider("Your solar panel's distance", 0.7, 3.2, () -> o.detAU, x -> o.detAU = detTo = x, x -> String.format("%.1f times Earth's", x)))
                .scene((r, hud, t) -> {
                    boolean told = !spreadStep.predict.open();
                    o.photons(r);
                    sheets(r, told);
                    panel(r);
                    o.flashes(r, GREEN);
                    hud.title("Your solar panel", GREEN);
                    hud.row("distance", String.format("%.1f AU", o.detAU));
                    hud.row("sunlight it gets", told ? share(o.detAU) + " of Earth's" : "?", GREEN);
                    hud.note("The squares are drawn far too big. Distances are to scale.");
                });

        ast101(s, powerStep, bubbleStep, spreadStep,
                step("Check: moving Earth out", """
                        Suppose Earth were moved to **3 times** its distance from the Sun.
                        """)
                .reviews("Why is sunlight weaker farther out?")
                .unit(LessonStudio.LightLesson.UNIT_M)
                .cam(() -> LessonStudio.LightLesson.around(1.6, 1.8, 66, 20))
                .enter(() -> { o.sunOnly(LessonStudio.LightLesson.UNIT_M); o.setMode(LessonStudio.LightLesson.BUNDLE, 48); o.detAU = detTo = 3; })
                .quiz("How strong would sunlight be?", 2,
                      "The same light covers 3 × 3 = 9 squares, so each one gets one ninth.",
                      "Half as strong", "One third as strong", "One ninth as strong", "The same")
                .why("Count the squares the beam fills at 3 times the distance.",
                     "The beam gets 3 times wider **and** 3 times higher.",
                     null,
                     "The Sun gives off the same power, but at that distance it is spread over more squares.")
                .scene((r, hud, t) -> { o.photons(r); sheets(r, true); }),

                step("Check: what changes?", """
                        A spacecraft flies away from the Sun, out past Neptune.
                        """)
                .reviews("How much power does the Sun give off?")
                .unit(R_SUN)
                .cam(() -> LessonStudio.LightLesson.nearSun(0, 7, 58, 25))
                .enter(() -> { o.sunOnly(R_SUN); o.setMode(LessonStudio.LightLesson.ISO, 60); })
                .quiz("What changes as it goes?", 0,
                      "The Sun looks fainter because its light is spread thinner. Its luminosity, the total power it gives off, stays the same.",
                      "Only how bright the Sun looks", "Only the Sun's luminosity", "Both", "Neither")
                .why(null,
                     "Luminosity belongs to the Sun. It can't change because a spacecraft moves.",
                     "One of them belongs to the Sun alone, wherever you are.",
                     "Think of a car's headlights as it drives away.")
                .scene((r, hud, t) -> o.photons(r)));

        ast101(s, spreadStep.exam("Twin stars", """
                        Two stars have the **same luminosity**: they give off exactly the same light. But one of them
                        looks **4 times fainter** than the other. The beam shows how light spreads out.
                        """, null, () -> detTo = 2)
                .quiz("How much farther away is the fainter one?", 0,
                      "Twice as far. There the same light is spread over 2 × 2 = 4 squares, so it looks 4 times fainter.",
                      "2 times", "4 times", "8 times", "16 times")
                .why(null,
                     "At 4 times the distance the light covers 4 × 4 = 16 squares. That is too faint.",
                     "At 8 times the distance the light covers 8 × 8 = 64 squares. That is far too faint.",
                     "Think of the squares. How many times wider must the beam be to fill 4 of them?"));
    }
}
