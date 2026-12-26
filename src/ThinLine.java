import java.awt.Rectangle;
import java.awt.geom.PathIterator;
import java.util.Arrays;

/**
 * Draws thin smooth lines, such as orbits, straight into a picture, several times faster than
 * Java2D's general outline filler. Each piece of the line is a strip, and each pixel gets the area
 * of the strip in it; the areas of a path's pieces add up, to one at most, before the colour is
 * laid on, so the joints show no beads. The ends of a strip are cut along its pixel columns (rows, for a steep
 * one), which is right to a small part of a pixel for a line that bends gently.
 */
final class ThinLine {
    private float[] area = new float[0];         // of the path, per pixel of the picture; zero between paths
    private int[] touched = new int[4096];       // the pixels where it is not zero
    private int n;
    private int x0, y0, x1, y1, w;               // drawn within these

    /**
     * Draw {@code path} (scaled by sx, sy) {@code width} pixels wide over {@code px}, premultiplied
     * ARGB {@code w} pixels wide, within {@code clip}, in the colour {@code argb} (not premultiplied).
     */
    void draw(int[] px, int w, Rectangle clip, PathIterator path, double sx, double sy, double width, int argb) {
        this.w = w;
        x0 = Math.max(0, clip.x); y0 = Math.max(0, clip.y);
        x1 = Math.min(w, clip.x + clip.width); y1 = Math.min(px.length / w, clip.y + clip.height);
        if (x0 >= x1 || y0 >= y1) return;
        if (area.length < px.length) area = new float[px.length];
        n = 0;
        double[] c = new double[6];
        double mx = 0, my = 0, ax = 0, ay = 0;
        for (; !path.isDone(); path.next()) {
            int kind = path.currentSegment(c);
            if (kind == PathIterator.SEG_CLOSE) { piece(ax, ay, mx, my, width); ax = mx; ay = my; continue; }
            if (kind != PathIterator.SEG_MOVETO && kind != PathIterator.SEG_LINETO) throw new IllegalArgumentException("curves are not drawn");
            double x = c[0] * sx, y = c[1] * sy;
            if (kind == PathIterator.SEG_MOVETO) { mx = x; my = y; } else piece(ax, ay, x, y, width);
            ax = x; ay = y;
        }
        int al = argb >>> 24, r = argb >> 16 & 255, g = argb >> 8 & 255, b = argb & 255;
        for (int i = 0; i < n; i++) {
            int at = touched[i];
            float k = Math.min(1f, area[at]) * al / 255f;
            area[at] = 0;
            int s = px[at];
            float q = 1 - k;
            px[at] = (int) (255 * k + (s >>> 24) * q + 0.5f) << 24 | (int) (r * k + (s >> 16 & 255) * q + 0.5f) << 16
                    | (int) (g * k + (s >> 8 & 255) * q + 0.5f) << 8 | (int) (b * k + (s & 255) * q + 0.5f);
        }
    }

    private void piece(double ax, double ay, double bx, double by, double width) {
        double dx = bx - ax, dy = by - ay, l = Math.sqrt(dx * dx + dy * dy);
        if (!(l > 0) || l > 1e9) return;
        if (Math.abs(dx) >= Math.abs(dy)) {
            if (dx > 0) strip(ax, ay, bx, by, width * l / dx, x0, x1, y0, y1, true); else strip(bx, by, ax, ay, -width * l / dx, x0, x1, y0, y1, true);
        } else if (dy > 0) strip(ay, ax, by, bx, width * l / dy, y0, y1, x0, x1, false); else strip(by, bx, ay, ax, -width * l / dy, y0, y1, x0, x1, false);
    }

    /** From (u, v) to (u2, v2), u the way it mostly runs; {@code t} thick along v. {@code flat}: u is x. */
    private void strip(double u, double v, double u2, double v2, double t, int ua, int ub, int va, int vb, boolean flat) {
        double slope = (v2 - v) / (u2 - u), from = Math.max(u, ua), to = Math.min(u2, ub);
        if (from >= to) return;
        for (int i = (int) from; i < ub && i < to; i++) {
            double a = Math.max(from, i), b = Math.min(to, i + 1), share = b - a;
            if (share <= 0) continue;
            double p = v + (a - u) * slope - t / 2, q = v + (b - u) * slope - t / 2, lo = Math.min(p, q), hi = Math.max(p, q);
            int j = Math.max(va, (int) Math.floor(lo)), last = Math.min(vb - 1, (int) Math.floor(hi + t));
            // How much of the strip lies above each pixel's edge, averaged over the column; the pixel holds the difference.
            double over = above(j, lo, hi, t);
            for (; j <= last; j++) {
                double next = above(j + 1, lo, hi, t);
                float k = (float) ((over - next) * share);
                over = next;
                if (k <= 0) continue;
                int at = flat ? j * w + i : i * w + j;
                if (area[at] == 0) {
                    if (n == touched.length) touched = Arrays.copyOf(touched, 2 * n);
                    touched[n++] = at;
                }
                area[at] += k;
            }
        }
    }

    /** The mean, as the strip's near edge goes from {@code lo} to {@code hi}, of its thickness beyond {@code e}. */
    private static double above(double e, double lo, double hi, double t) {
        return t - mean(e - hi, e - lo) + mean(e - t - hi, e - t - lo);
    }

    /** The mean of max(0, x) for x from a to b. */
    private static double mean(double a, double b) {
        if (b <= 0) return 0;
        if (a >= 0) return (a + b) / 2;
        return b * b / (2 * (b - a));
    }
}
