import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.function.Consumer;

/**
 * A picture that stays the same from frame to frame, kept in the screen's own pixels so that
 * showing it is a plain copy: painting it anew, or stretching it to a sharp screen's pixels, costs
 * more than the rest of a lesson's frame. It is painted again when what it shows, its size or the
 * screen's scale changes.
 */
final class Kept {
    private final boolean opaque;
    private BufferedImage img;
    private AffineTransform at;
    private double[] shows;

    /** {@code opaque}: it covers all of its rectangle. */
    Kept(boolean opaque) { this.opaque = opaque; }

    /** Show the w × h picture at (x, y): {@code paint} draws it with its corner at (0, 0), and {@code of} are the numbers it depends on. */
    void draw(Graphics2D g, int x, int y, int w, int h, double[] of, Consumer<Graphics2D> paint) {
        AffineTransform was = g.getTransform(), in = new AffineTransform(was);
        in.translate(x, y);
        if (in.getShearX() != 0 || in.getShearY() != 0 || in.getScaleX() <= 0 || in.getScaleY() <= 0) {
            g.translate(x, y);
            paint.accept(g);
            g.setTransform(was);
            return;
        }
        // Whole pixels move the picture; a part of one is painted into it.
        double x0 = Math.floor(in.getTranslateX()), y0 = Math.floor(in.getTranslateY());
        in = new AffineTransform(in.getScaleX(), 0, 0, in.getScaleY(), in.getTranslateX() - x0, in.getTranslateY() - y0);
        int dw = (int) Math.ceil(w * in.getScaleX() + in.getTranslateX()), dh = (int) Math.ceil(h * in.getScaleY() + in.getTranslateY());
        if (dw < 1 || dh < 1) return;
        if (img == null || img.getWidth() != dw || img.getHeight() != dh || !in.equals(at) || !java.util.Arrays.equals(of, shows)) {
            img = new BufferedImage(dw, dh, opaque ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB_PRE);
            Graphics2D q = img.createGraphics();
            q.setRenderingHints(g.getRenderingHints());
            q.transform(in);
            paint.accept(q);
            q.dispose();
            at = in;
            shows = of.clone();
        }
        g.setTransform(new AffineTransform());
        g.drawImage(img, (int) x0, (int) y0, null);
        g.setTransform(was);
    }
}
