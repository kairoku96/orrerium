import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.File;
import java.util.List;
import java.util.Locale;
import javax.imageio.ImageIO;

/**
 * The sky from places outside the Solar System: pictures with the constellation lines and the
 * Sun marked, how the view from beside the Sun differs from the view the app has always drawn,
 * and the time it takes.
 *
 * <pre>java StarSpaceShots &lt;output folder&gt;</pre>
 */
final class StarSpaceShots {
    private static final int W = 1600, H = 1000;
    private static final double YEARS = 26.98;
    private static StarCatalog cat;
    private static SkyLight sky;
    private static StarSpace space;

    public static void main(String[] args) throws Exception {
        File out = new File(args.length > 0 ? args[0] : "renders/star-space");
        if (!out.isDirectory() && !out.mkdirs()) throw new java.io.IOException("can't make " + out);
        cat = StarCatalog.get(); sky = SkyLight.get(); space = StarSpace.get();
        double[] sun = {0, 0, 0}, orion = dir(83, 2), plough = dir(180, 56);

        for (double[] d : new double[][]{orion, plough, dir(266, -29)}) differ(d);

        double[] alpha = place("Rigil Kentaurus"), sirius = place("Sirius"), vega = place("Vega");
        for (String n : new String[]{"Rigil Kentaurus", "Sirius", "Vega", "Arcturus", "Aldebaran", "Betelgeuse"}) fromStar(n);
        for (int i = 0; i < space.near.length; i++) if (List.of("Proxima Centauri", "Wolf 359").contains(space.nearName[i]))
            System.out.printf(Locale.ROOT, "%s: %.2f light-years, V %.2f%n", space.nearName[i], space.near[i] * StarSpace.LY, space.nearV[i]);

        picture(out, "1_orion_from_the_sun", null, orion, 60, "Orion from the Sun");
        double[] side = unit(cross(orion, new double[]{0, 0, 1}));
        for (int ly : new int[]{25, 100, 250}) picture(out, "2_orion_" + ly + "ly", scale(side, ly / StarSpace.LY), orion, 60, "Looking the same way after " + ly + " light-years sideways");
        picture(out, "3_plough_from_the_sun", null, plough, 60, "The Plough (Big Dipper) from the Sun");
        double[] side2 = unit(cross(plough, new double[]{0, 0, 1}));
        picture(out, "3_plough_50ly", scale(side2, 50 / StarSpace.LY), plough, 60, "The Plough after 50 light-years sideways");
        picture(out, "4_sun_from_alpha_centauri", nudge(alpha), unit(scale(alpha, -1)), 60, "The Sun from Alpha Centauri, 4.3 light-years away");
        picture(out, "5_sun_from_sirius", nudge(sirius), unit(scale(sirius, -1)), 60, "The Sun from Sirius, 8.6 light-years away");
        picture(out, "6_sun_from_vega", nudge(vega), unit(scale(vega, -1)), 60, "The Sun from Vega, 25 light-years away");
        double[] pleiades = null;
        for (int i = 0; i < cat.n; i++) if (cat.properName[i].equals("Alcyone")) pleiades = space.place(cat, i, YEARS);
        double len = length(pleiades);
        picture(out, "7_pleiades_from_the_sun", null, unit(pleiades), 30, "The Pleiades from the Sun, " + Math.round(len * StarSpace.LY) + " light-years away");
        picture(out, "7_pleiades_close", scale(unit(pleiades), len - 60 / StarSpace.LY), unit(pleiades), 30, "The Pleiades from 60 light-years away");

        SkyLight.View v = look(orion, 60);
        float[] buf = new float[W * H * 3];
        double[] ms = new double[2];
        for (int k = 0; k < 24; k++) {
            double[] at = scale(side, 10 + k);
            long t0 = System.nanoTime();
            sky.seenFrom(cat, YEARS, space, at, 1e-5);
            long t1 = System.nanoTime();
            java.util.Arrays.fill(buf, 0);
            sky.render(buf, W, H, v, EYE, true, 1, cat, YEARS, space, at, true, 1e-5);
            if (k >= 8) { ms[0] += (t1 - t0) / 16e6; ms[1] += (System.nanoTime() - t1) / 16e6; }
        }
        System.out.printf(Locale.ROOT, "moving: %.1f ms to place the stars, %.1f ms to draw them at %d x %d%n", ms[0], ms[1], W, H);
    }

    private static final double EYE = SkyLight.S10 * Math.pow(2, SkyLight.EYE_EV);

    /** The view from 1 AU beside the Sun against the one from the Sun, with the Sun left out. */
    private static void differ(double[] to) {
        SkyLight.View v = look(to, 60);
        float[] a = new float[W * H * 3], b = new float[W * H * 3];
        sky.render(a, W, H, v, EYE, true, 1, cat, YEARS);
        double[] at = scale(to, 1 / StarSpace.AU);               // toward the view: the Sun is behind
        sky.render(b, W, H, v, EYE, true, 1, cat, YEARS, space, at, true, 1e-5);
        int[] p = new int[W * H], q = new int[W * H];
        SkyLight.encode(a, p, W, H);
        SkyLight.encode(b, q, W, H);
        int n = 0, most = 0;
        for (int i = 0; i < p.length; i++) if (p[i] != q[i]) {
            n++;
            for (int s = 0; s < 24; s += 8) most = Math.max(most, Math.abs((p[i] >> s & 255) - (q[i] >> s & 255)));
        }
        System.out.printf(Locale.ROOT, "from 1 AU off: %d of %d pixels differ, by at most %d of 255%n", n, p.length, most);
    }

    private static void fromStar(String name) {
        double[] s = place(name);
        double d = length(s), ra = Math.toDegrees(Math.atan2(-s[1], -s[0])), de = Math.toDegrees(Math.asin(-s[2] / d));
        System.out.printf(Locale.ROOT, "from %s, %.1f light-years: the Sun is magnitude %.2f at RA %.2f h, Dec %+.1f%n",
                name, d * StarSpace.LY, StarSpace.SUN_MV + 5 * Math.log10(d / 10), (ra + 360) % 360 / 15, de);
    }

    private static void picture(File out, String file, double[] at, double[] to, double fov, String title) throws Exception {
        SkyLight.View v = look(to, fov);
        float[] buf = new float[W * H * 3];
        if (at == null) sky.render(buf, W, H, v, EYE, true, 1, cat, YEARS);
        else sky.render(buf, W, H, v, EYE, true, 1, cat, YEARS, space, at, true, 1e-5);
        BufferedImage im = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        SkyLight.encode(buf, ((DataBufferInt) im.getRaster().getDataBuffer()).getData(), W, H);
        Graphics2D g = im.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(110, 150, 220, 110));
        double[] here = at == null ? new double[3] : at;
        for (StarSpace.Figure f : space.figures(cat)) {
            Path2D.Double path = new Path2D.Double();
            double[] last = null;
            for (int k = 0; k < f.star().length; k++) {
                double[] p = screen(v, space.corner(cat, f, k, here, YEARS));
                if (p != null && last != null && Math.hypot(p[0] - last[0], p[1] - last[1]) < 4 * W) { path.moveTo(last[0], last[1]); path.lineTo(p[0], p[1]); }
                last = p;
            }
            g.draw(path);
        }
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 15));
        for (int i = 0; i < cat.n; i++) {                        // the brightest, by name
            double[] p = cat.properName[i].isEmpty() ? null : space.place(cat, i, YEARS);
            if (p == null) continue;
            double m = cat.vmag[i];
            if (at != null) for (int c = 0; c < 3; c++) p[c] -= at[c];
            double r = length(p);
            m = StarSpace.magnitude(m, space.bright[i], r);
            if (m < 2 && r > 0.01) label(g, v, scale(p, 1 / r), cat.properName[i], new Color(190, 205, 235));
        }
        if (at != null) label(g, v, unit(scale(at, -1)), String.format(Locale.ROOT, "the Sun, magnitude %.1f", StarSpace.SUN_MV + 5 * Math.log10(length(at) / 10)), new Color(255, 214, 120));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 20));
        g.setColor(Color.WHITE);
        g.drawString(title, 24, 36);
        ImageIO.write(im, "png", new File(out, file + ".png"));
    }

    private static void label(Graphics2D g, SkyLight.View v, double[] d, String s, Color c) {
        double[] p = screen(v, d);
        if (p == null || p[0] < 0 || p[1] < 0 || p[0] > W || p[1] > H) return;
        g.setColor(c);
        g.drawString(s, (float) p[0] + 9, (float) p[1] - 7);
    }

    private static double[] screen(SkyLight.View v, double[] d) {
        double[] m = v.rot();
        double z = -(m[6] * d[0] + m[7] * d[1] + m[8] * d[2]);
        if (z < 0.05) return null;
        return new double[]{v.cx() + v.f() * (m[0] * d[0] + m[1] * d[1] + m[2] * d[2]) / z, v.cy() + v.f() * (m[3] * d[0] + m[4] * d[1] + m[5] * d[2]) / z};
    }

    /** Toward {@code to}, north up, {@code fov} degrees high. */
    private static SkyLight.View look(double[] to, double fov) {
        double[] back = scale(unit(to), -1), right = unit(cross(to, new double[]{0, 0, 1})), down = cross(back, right);
        if (down[2] > 0) down = scale(down, -1);
        return new SkyLight.View(new double[]{right[0], right[1], right[2], down[0], down[1], down[2], back[0], back[1], back[2]},
                H / 2.0 / Math.tan(Math.toRadians(fov / 2)), W / 2.0, H / 2.0);
    }

    /** A tenth of a light-year toward the Sun: beside a star, clear of its glare. */
    private static double[] nudge(double[] p) { return scale(p, 1 - 0.1 / StarSpace.LY / length(p)); }

    private static double[] place(String name) {
        for (int i = 0; i < cat.n; i++) if (cat.properName[i].equals(name)) return space.place(cat, i, YEARS);
        throw new IllegalArgumentException(name);
    }

    private static double[] dir(double ra, double de) {
        double a = Math.toRadians(ra), d = Math.toRadians(de);
        return new double[]{Math.cos(d) * Math.cos(a), Math.cos(d) * Math.sin(a), Math.sin(d)};
    }
    private static double length(double[] a) { return Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]); }
    private static double[] scale(double[] a, double k) { return new double[]{a[0] * k, a[1] * k, a[2] * k}; }
    private static double[] unit(double[] a) { return scale(a, 1 / length(a)); }
    private static double[] cross(double[] a, double[] b) { return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]}; }
}
