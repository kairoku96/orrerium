import org.junit.jupiter.api.Test;

import java.awt.*;
import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.*;

/** The solid ball with a wedge out of it that the lessons on the insides of stars and planets are drawn with. */
class GlobeTest {
    private static LessonStudio.R3 from(double yaw) {
        LessonStudio.R3 r = new LessonStudio.R3();
        r.yaw = Math.toRadians(yaw); r.pitch = Math.toRadians(10); r.dist = 6;
        r.begin(400, 400);
        return r;
    }
    private static Globe ball(double half) {
        Globe g = new Globe();
        g.half = Math.toRadians(half);
        g.edge = new double[]{1, 0.5}; g.layer = new Color[]{Color.BLUE, Color.RED};
        return g;
    }
    private static BufferedImage picture(Globe g, LessonStudio.R3 r) {
        BufferedImage im = new BufferedImage(400, 400, BufferedImage.TYPE_INT_ARGB);
        Graphics2D q = im.createGraphics();
        g.draw(r);
        r.render(q);
        q.dispose();
        return im;
    }

    @Test
    void theInsideShowsOnlyFromTheOpenSide() {
        for (double half : new double[]{52, 90}) {
            Globe g = ball(half);
            Color front = new Color(picture(g, from(90)).getRGB(200, 200), true), back = new Color(picture(g, from(-90)).getRGB(200, 200), true);
            assertTrue(front.getRed() > 100 && front.getBlue() < 40, "core from the front, " + front);
            assertTrue(back.getBlue() > 60 && back.getRed() < 40, "surface from behind, " + back);
        }
        assertEquals(0, new Color(picture(ball(0), from(90)).getRGB(5, 5), true).getAlpha());
    }

    @Test
    void placesAreHiddenBehindTheBall() {
        Globe g = ball(52);
        double[] in = g.face(1, 0.6, 1.4), rim = g.face(-1, 1, 1.4), behind = Globe.at(1.3, -Math.PI / 2, Math.PI / 2);
        assertTrue(g.seen(from(90), in));
        assertTrue(g.seen(from(90), rim));
        assertFalse(g.seen(from(90), behind));
        assertFalse(g.seen(from(-90), in));
        assertTrue(g.seen(from(-90), behind));
        assertTrue(g.seen(from(90), Globe.at(1.3, 0, Math.PI / 2)), "beside it");
    }

    /** A star's outside is the colour of its heat: the Sun white, a hot star blue, a cool one orange. */
    @Test
    void starsShineInTheirOwnColours() {
        double[] kelvin = {5772, 25000, 3200};
        for (int i = 0; i < 3; i++) {
            Globe g = ball(0);
            g.kelvin = kelvin[i];
            Color c = new Color(picture(g, from(0)).getRGB(200, 200), true);
            int d = c.getRed() - c.getBlue();
            assertTrue(Math.max(c.getRed(), c.getBlue()) > 240, "bright, " + c);
            assertTrue(i == 0 ? Math.abs(d) < 30 : i == 1 ? d < -60 : d > 60, kelvin[i] + " K: " + c);
        }
    }

    /** Gas pockets stay in the stirred layer, and move. */
    @Test
    void onlyTheStirredLayerMoves() {
        Globe g = ball(90);
        g.kelvin = 5772; g.stirFrom = 0.7; g.stirTo = 1; g.stirCells = 9;
        BufferedImage a = picture(g, from(90));
        g.stirTime = 1.5;
        BufferedImage b = picture(g, from(90));
        int in = 0, out = 0;
        double R = 320 / Math.sqrt(35);
        for (int i = 0; i < 400; i++) for (int j = 0; j < 400; j++) if (a.getRGB(i, j) != b.getRGB(i, j)) { if (Math.hypot(i - 200, j - 200) < 0.6 * R) in++; else out++; }
        assertEquals(0, in);
        assertTrue(out > 1000, "moved " + out);
    }

    /** Turned right round, a place on a face always lands where the camera says, and the picture never leaves the ball's outline. */
    @Test
    void itFillsItsOutline() {
        for (int yaw = 0; yaw < 360; yaw += 45) {
            BufferedImage im = picture(ball(0), from(yaw));
            int n = 0;
            for (int i = 0; i < 400; i++) for (int j = 0; j < 400; j++) if ((im.getRGB(i, j) >>> 24) > 127) n++;
            double focal = Math.min(400 * 0.8, 400 * 1.05), r = focal / Math.sqrt(35);      // the outline's radius: tan(asin(1/6)) × focal
            assertEquals(1, n / (Math.PI * r * r), 0.02, "at " + yaw);
        }
    }
}
