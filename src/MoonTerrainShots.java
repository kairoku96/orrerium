import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;
import java.util.Locale;
import javax.imageio.ImageIO;

/**
 * The Apollo 17 terrain test: writes pictures of the ground around the landing site from eye
 * height by day, early in the morning and at night, the skyline as numbers, checks of the drawn
 * skyline and shadows against slower sums, and the time a frame takes.
 *
 * <pre>java MoonTerrainShots &lt;output folder&gt;</pre>
 */
final class MoonTerrainShots {
    private static final double EYE = 1.7;
    /** The Sun over the site at the landing, 1972-12-11 19:55 UTC. */
    static final String LANDING = "1972-12-11T19:55:00Z";

    /** The crew's panorama near the lander: mission time 117:47:43, 7 h 25 min 46 s after the landing. */
    static final String PANORAMA = "1972-12-12T03:20:43Z";

    public static void main(String[] args) throws Exception {
        File out = new File(args.length > 0 ? args[0] : "renders/moon-terrain");
        if (!out.isDirectory() && !out.mkdirs()) throw new java.io.IOException("can't make " + out);
        MoonTerrain g = MoonTerrain.load("apollo17");
        MoonTerrainRenderer r = new MoonTerrainRenderer(g);
        say("drawn by %s", r.gpu);

        // Landing day, the Sun just up, and the middle of the night under Earth's light alone.
        MoonLight day = light(g, "landing", MoonLight.time(LANDING)), pan = light(g, "crew's panorama", MoonLight.time(PANORAMA));
        double rise = sunAt(g, MoonLight.time("1972-12-09T00:00:00Z"), 5.0), night = MoonLight.time("1972-12-05T00:00:00Z");
        MoonLight dawn = light(g, "early morning", rise), dark = light(g, "night", night);
        String[] names = {"north", "east", "south", "west"};
        double worst = 0;
        for (int k = 0; k < 4; k++) {
            MoonTerrainRenderer.View v = new MoonTerrainRenderer.View(0, 0, EYE, 90 * k, 3, 45, day, 14);
            BufferedImage big = r.draw(v, 3200, 1800);
            worst = Math.max(worst, skylineError(g, big, v));
            save(half(big), new File(out, names[k] + ".png"));
        }
        say("drawn skyline against the heights: worst %.3f degrees (a pixel is %.3f)", worst, 45 / 1800.0);
        save(panorama(r, pan, 14), new File(out, "panorama.png"));
        save(panorama(r, dawn, 14), new File(out, "panorama_dawn.png"));
        save(panorama(r, dark, 40_000), new File(out, "panorama_earthlight.png"));
        say("horizon maps: %.0f ms", r.shadowMs);
        checkShadows(g, r, day, new File(out, "shadow_check.csv"));
        checkShadows(g, r, dawn, new File(out, "shadow_check_dawn.csv"));

        try (java.io.PrintWriter w = new java.io.PrintWriter(new File(out, "skyline.csv"))) {
            w.println("azimuth_deg,height_deg,distance_m");
            double[] d = new double[1];
            for (int a = 0; a < 360; a++) {
                double h = Math.toDegrees(g.skyline(0, 0, EYE, Math.toRadians(a), d));
                w.printf(Locale.ROOT, "%d,%.4f,%.0f%n", a, h, d[0]);
            }
        }

        for (MoonLight l : new MoonLight[]{day, dawn}) {
            double[] ms = new double[60];
            for (int k = 0; k < ms.length; k++) {
                r.draw(new MoonTerrainRenderer.View(0, 0, EYE, 6 * k, 3, 45, l, 14), 1920, 1080);
                ms[k] = r.lastMs;
            }
            Arrays.sort(ms);
            say("1920 x 1080 frame, Sun %.1f degrees up: median %.1f ms, slowest %.1f ms", Math.toDegrees(l.sunUp()), ms[30], ms[59]);
        }
        r.dispose();
        System.exit(0);
    }

    private static MoonLight light(MoonTerrain g, String what, double t) {
        MoonLight l = MoonLight.at(g, t);
        say("%s: Sun azimuth %.1f, height %.1f, %.3f across; Earth azimuth %.1f, height %.1f, %.2f across, %.0f%% lit, light %.2g of the Sun's",
                what, (Math.toDegrees(l.sunAz()) + 360) % 360, Math.toDegrees(l.sunUp()), Math.toDegrees(2 * l.sunRadius()),
                (Math.toDegrees(Math.atan2(l.earth()[0], l.earth()[1])) + 360) % 360, Math.toDegrees(Math.asin(l.earth()[2])),
                Math.toDegrees(2 * l.earthRadius()), 50 * (1 + Math.cos(l.earthPhase())), l.earthlight()[1]);
        return l;
    }

    /** When the rising Sun reaches {@code up} degrees, searching the 5 days after {@code t}. */
    private static double sunAt(MoonTerrain g, double t, double up) {
        double lo = t, hi = t + 5 * 86400;
        while (hi - lo > 1) {
            double m = (lo + hi) / 2;
            if (Math.toDegrees(MoonLight.at(g, m).sunUp()) < up) lo = m; else hi = m;
        }
        return hi;
    }

    /** The whole circle, north at its left edge, in slices of 10 degrees. */
    private static BufferedImage panorama(MoonTerrainRenderer r, MoonLight l, double exposure) {
        BufferedImage pano = new BufferedImage(3600, 260, BufferedImage.TYPE_INT_RGB);
        Graphics2D p = pano.createGraphics();
        double fov = 2 * Math.toDegrees(Math.atan(Math.tan(Math.toRadians(5)) * 260 / 100));
        for (int k = 0; k < 36; k++)
            p.drawImage(half(r.draw(new MoonTerrainRenderer.View(0, 0, EYE, 10 * k + 5, 6, fov, l, exposure), 200, 520)), 100 * k, 0, null);
        p.dispose();
        return pano;
    }

    /**
     * Compare the drawn share of sunlight, at pixels scattered over the ground, with looking along
     * the ground toward the Sun in small steps ({@link MoonHorizon#sunShareSlow}); list them too.
     */
    private static void checkShadows(MoonTerrain g, MoonTerrainRenderer r, MoonLight l, File list) throws Exception {
        int w = 1600, h = 900, all = 0, lit = 0, off = 0;
        double ty = Math.tan(Math.toRadians(22.5)), tx = ty * w / h, sum = 0;
        java.util.Random rnd = new java.util.Random(17);
        try (java.io.PrintWriter out = new java.io.PrintWriter(list)) {
            out.printf(Locale.ROOT, "# sun east north up radius: %.9f %.9f %.9f %.9f%n", l.sun()[0], l.sun()[1], l.sun()[2], l.sunRadius());
            for (int k = 0; k < 6; k++) {
                double up = Math.toRadians(5), a0 = Math.toRadians(60 * k);
                MoonTerrainRenderer.View v = new MoonTerrainRenderer.View(0, 0, EYE, 60 * k, 5, 45, l, 1);
                r.show = 1;
                BufferedImage im = r.draw(v, w, h);
                r.show = 2;
                BufferedImage where = r.draw(v, w, h);
                for (int q = 0; q < 400; q++) {
                    int x = rnd.nextInt(w), y = rnd.nextInt(h * 6 / 10);
                    if (im.getRGB(x, y) >>> 24 == 0) continue;
                    double px = (2 * (x + 0.5) / w - 1) * tx, py = (1 - 2 * (y + 0.5) / h) * ty;
                    double az = a0 + Math.atan2(px, Math.cos(up) - py * Math.sin(up));
                    int c = where.getRGB(x, y);                                     // the very place drawn here
                    double d = ((c >> 16 & 255) + ((c >> 8 & 255) + (c & 255) / 255.0) / 255) / 255 * MoonTerrain.REACH;
                    double e = d * Math.sin(az), n = d * Math.cos(az);
                    double drawn = (im.getRGB(x, y) & 255) / 255.0, slow = MoonHorizon.sunShareSlow(g, l, e, n), gap = Math.abs(drawn - slow);
                    out.printf(Locale.ROOT, "%.2f,%.2f,%.4f,%.4f%n", e, n, drawn, slow);
                    all++; sum += gap;
                    if (slow > 0.5) lit++;
                    if (gap > 0.5) off++;
                }
            }
        }
        r.show = 0;
        say("shadows at %d pixels (%d sunlit): mean difference %.4f, on the wrong side %d", all, lit, sum / all, off);
    }

    /** The largest gap (degrees) between the picture's skyline and {@link MoonTerrain#skyline}, over its columns. */
    static double skylineError(MoonTerrain g, BufferedImage img, MoonTerrainRenderer.View v) {
        int w = img.getWidth(), h = img.getHeight();
        double ty = Math.tan(Math.toRadians(v.fov()) / 2), tx = ty * w / h, up = Math.toRadians(v.up()), worst = 0;
        for (int x = 20; x < w; x += 40) {
            int y = 0;
            while (y < h && (img.getRGB(x, y) >>> 24) == 0) y++;
            double px = (2 * (x + 0.5) / w - 1) * tx, py = (1 - 2.0 * y / h) * ty;
            double fwd = Math.cos(up) - py * Math.sin(up), rise = Math.sin(up) + py * Math.cos(up);
            double az = Math.toRadians(v.az()) + Math.atan2(px, fwd), seen = Math.atan2(rise, Math.hypot(px, fwd));
            worst = Math.max(worst, Math.abs(Math.toDegrees(seen - g.skyline(v.east(), v.north(), v.eye(), az, null))));
        }
        return worst;
    }

    /** Half the size, each pixel the mean of four (over black). */
    private static BufferedImage half(BufferedImage a) {
        BufferedImage b = new BufferedImage(a.getWidth() / 2, a.getHeight() / 2, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = b.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(a, 0, 0, b.getWidth(), b.getHeight(), null);
        g.dispose();
        return b;
    }

    private static void save(BufferedImage b, File f) throws java.io.IOException {
        ImageIO.write(b, "png", f);
        say("wrote %s", f);
    }

    private static void say(String f, Object... a) { System.out.println(String.format(Locale.ROOT, f, a)); }
}
