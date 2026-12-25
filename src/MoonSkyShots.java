import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;
import java.util.Locale;
import javax.imageio.ImageIO;

/**
 * The sky over the Apollo 17 site: pictures by day and by night, where everything stands (to set
 * beside JPL Horizons), how the GPU's picture differs from the CPU's, and the time a frame takes.
 *
 * <pre>java MoonSkyShots &lt;output folder&gt; [the parts wanted: places, speed, or pictures' names]</pre>
 */
final class MoonSkyShots {
    static final String NIGHT = "1972-12-05T00:00:00Z";
    private static final int W = 1920, H = 1080;

    public static void main(String[] args) throws Exception {
        File out = new File(args.length > 0 ? args[0] : "renders/moon-sky");
        if (!out.isDirectory() && !out.mkdirs()) throw new java.io.IOException("can't make " + out);
        only = Arrays.asList(args).subList(Math.min(1, args.length), args.length);
        MoonTerrain g = MoonTerrain.load("apollo17");
        if (wanted("places")) for (String utc : new String[]{NIGHT, MoonTerrainShots.LANDING}) {
            MoonSky.Places p = new MoonSky.Places(g, MoonLight.time(utc));
            say(utc);
            row("Sun", p.light.sun(), 0, p.light.sunRadius());
            row("Earth", p.light.earth(), 0, p.light.earthRadius());
            for (MoonSky.Body b : p.bodies) row(b.name(), b.dir(), b.mag(), 0);
        }
        MoonTerrainRenderer r = new MoonTerrainRenderer(g);
        sim = new SolarSystemSimulation();
        sim.setSize(1100, 1100);
        sim.simulationPaused = true;
        MoonSky sky = new MoonSky(g, sim.earthPainter());
        double day = MoonLight.time(MoonTerrainShots.LANDING), night = MoonLight.time(NIGHT);
        shot(g, r, sky, out, "day_earth", day, 241, 25, 60, 14);
        shot(g, r, sky, out, "day_sun", day, 95.8, 10, 45, 14);
        shot(g, r, sky, out, "day_away", day, 280, 8, 45, 14);
        shot(g, r, sky, out, "earth_day_close", day, 240.9, 45.3, 3, 2);
        shot(g, r, sky, out, "earth_night_close", night, 246.5, 56.4, 3, 2);
        shot(g, r, sky, out, "night_wide", night, 200, 22, 60, 40_000);
        shot(g, r, sky, out, "night_east", night, 100, 22, 60, 40_000);
        shot(g, r, sky, out, "stars", night, 160, 45, 70, 1_500_000);
        shot(g, r, sky, out, "night_earth", night, 246.5, 32, 60, 1000);
        double dark = MoonLight.time("2029-06-26T03:34:00Z"), third = MoonLight.time("2029-06-26T04:55:00Z"), partial = MoonLight.time("2029-06-26T05:15:00Z");
        shot(g, r, sky, out, "eclipse_wide", dark, 241, 25, 60, 60_000);
        shot(g, r, sky, out, "eclipse_ground", dark, 100, 5, 60, 250_000);
        close(g, r, sky, out, "eclipse_ring", dark, 3, 2);
        close(g, r, sky, out, "eclipse_edge", third, 3, 0.5);
        close(g, r, sky, out, "eclipse_partial", partial, 3, 0.05);
        shot(g, r, sky, out, "eclipse_end", third, 241, 25, 60, 500);
        if (wanted("places")) { checkEarth(g, sky, night); checkEarth(g, sky, day); }
        // Turning on the spot, walking, then with the clock running at 1000 times.
        String[] what = {"day, turning", "day, walking", "day, clock at 1000x", "night, turning", "night, all stars"};
        if (wanted("speed")) for (int run = 0; run < what.length; run++) {
            int n = 40;
            double[] ms = new double[n], gpu = new double[n], shadow = new double[n];
            for (int k = -3; k < n; k++) {
                double t = (run > 2 ? night : day) + (run == 2 ? k * 16 : 0);
                clock(t);
                r.shadowMs = 0;
                long t0 = System.nanoTime();
                MoonTerrainRenderer.View v = new MoonTerrainRenderer.View(run == 1 ? k * 0.5 : 0, 0, 1.7, run == 1 || run == 2 ? 241 : 9 * k, 22, 60, sky.at(t).light, run == 4 ? 1_500_000 : run == 3 ? 40_000 : 14);
                r.draw(sky.frame(v, t, W, H));
                if (k < 0) continue;
                shadow[k] = r.shadowMs;
                ms[k] = (System.nanoTime() - t0) / 1e6 - r.shadowMs; gpu[k] = r.lastMs;
            }
            for (double[] a : new double[][]{ms, gpu, shadow}) Arrays.sort(a);
            say("%s: whole frame median %.1f ms, slowest %.1f (of it on the GPU %.1f); shadows %.0f at most; a picture of Earth %.0f ms", what[run], ms[n / 2], ms[n - 1], gpu[n / 2], shadow[n - 1], sky.earthMs);
        }
        r.dispose();
        System.exit(0);
    }

    private static SolarSystemSimulation sim;
    private static java.util.List<String> only;
    private static boolean wanted(String part) { return only.isEmpty() || only.contains(part); }

    private static void clock(double t) throws Exception { javax.swing.SwingUtilities.invokeAndWait(() -> { if (sim.simTimeSec != t) sim.goToSimTime(t); }); }

    private static void shot(MoonTerrain g, MoonTerrainRenderer r, MoonSky sky, File out, String name, double t, double az, double up, double fov, double exposure) throws Exception {
        if (!wanted(name)) return;
        clock(t);
        MoonTerrainRenderer.View v = new MoonTerrainRenderer.View(0, 0, 1.7, az, up, fov, sky.at(t).light, exposure);
        BufferedImage gpu = r.draw(sky.frame(v, t, W, H)), cpu = sky.draw(v, t, r.draw(v, 2 * W, 2 * H), 2, W, H);
        ImageIO.write(gpu, "png", new File(out, name + ".png"));
        ImageIO.write(cpu, "png", new File(out, name + "_cpu.png"));
        long sum = 0;
        int[] over = new int[256];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            int a = gpu.getRGB(x, y), b = cpu.getRGB(x, y), d = 0;
            for (int s = 0; s < 24; s += 8) d = Math.max(d, Math.abs((a >> s & 255) - (b >> s & 255)));
            sum += d; over[d]++;
        }
        int far = 0, two = 0;
        for (int i = 3; i < 256; i++) { two += over[i]; if (i > 16) far += over[i]; }
        double[] m = r.metered();
        say("%s: GPU and CPU differ by %.2f codes on average, %.3f%% of pixels by over 2, %.3f%% by over 16; meter says %.1f stops", name, sum / (double) (W * H), 100.0 * two / (W * H), 100.0 * far / (W * H),
                Math.log(0.3 * m[0] / m[1]) / Math.log(2));
    }

    /** Earth in the middle of the picture. */
    private static void close(MoonTerrain g, MoonTerrainRenderer r, MoonSky sky, File out, String name, double t, double fov, double exposure) throws Exception {
        double[] e = MoonLight.at(g, t).earth();
        shot(g, r, sky, out, name, t, Math.toDegrees(Math.atan2(e[0], e[1])), Math.toDegrees(Math.asin(e[2])), fov, exposure);
    }

    /** Earth in the sky against where, how large and how bright {@link MoonLight} says it is. */
    private static void checkEarth(MoonTerrain g, MoonSky sky, double t) throws Exception {
        clock(t);
        MoonLight l = sky.at(t).light;
        double[] d = l.earth(), e = l.earthlight();
        int n = 800;
        MoonTerrainRenderer.View v = new MoonTerrainRenderer.View(0, 0, 1.7, Math.toDegrees(Math.atan2(d[0], d[1])), Math.toDegrees(Math.asin(d[2])), 4, l, 1);
        BufferedImage im = sky.draw(v, t, new BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB), 1, n, n);
        double r = n / 2.0 * Math.tan(l.earthRadius()) / Math.tan(Math.toRadians(2)), light = 0, far = 0;
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
            int c = im.getRGB(x, y);
            double s = 0.2126 * LinearLight.DECODE[c >> 16 & 255] + 0.7152 * LinearLight.DECODE[c >> 8 & 255] + 0.0722 * LinearLight.DECODE[c & 255];
            light += s;
            if (s > 0.02) far = Math.max(far, Math.hypot(x + 0.5 - n / 2.0, y + 0.5 - n / 2.0));
        }
        double said = 0.2126 * e[0] + 0.7152 * e[1] + 0.0722 * e[2];
        say("Earth: its lit edge at %.1f pixels, should be %.1f; its light over MoonLight's %.3f", far, r, light / (Math.PI * r * r) * Math.pow(Math.sin(l.earthRadius()), 2) / said);
    }

    private static void row(String name, double[] d, double mag, double r) {
        say("  %-10s az %9.4f  up %9.4f  mag %6.2f  across %.2f\"", name, (Math.toDegrees(Math.atan2(d[0], d[1])) + 360) % 360, Math.toDegrees(Math.asin(d[2])), mag, Math.toDegrees(2 * r) * 3600);
    }

    private static void say(String f, Object... a) { System.out.println(String.format(Locale.ROOT, f, a)); }
}
