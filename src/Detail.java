import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;

/**
 * How finely a moving picture is drawn, so that slow computers keep up: at a fraction of the
 * screen's pixels while it changes, and at all of them once it rests. The user picks a level, or
 * leaves it to the time frames take ({@link Level#AUTO}).
 */
final class Detail {
    enum Level {
        AUTO("Automatic", "Full detail, unless this computer can't keep the motion smooth. Best for most computers."),
        LOW("Low", "Smoothest, for slow computers: moving views are drawn with a quarter of the pixels, and films leave out the rays round the Sun."),
        BALANCED("Medium", "Moving views are drawn with about half the pixels."),
        HIGH("High", "Full detail always, even if the motion stutters.");
        final String label, about;
        Level(String label, String about) { this.label = label; this.about = about; }
    }

    /** The scales a frame is drawn at: a few, as each change makes new pictures of the new size. */
    private static final double[] SCALES = {1, 0.75, 0.5};
    /** A frame slower than this (35 a second) is too slow; one is made finer only if it should stay well within it. */
    static final double SLOW_MS = 28, ROOM = 0.7;
    private static final long REST_NS = 200_000_000L, HOLD_NS = 15_000_000_000L;
    /** Frames averaged before the scale changes. */
    private static final int FRAMES = 8;

    private Level level = Level.AUTO;
    private int step;                              // of SCALES, automatic
    private boolean resting = true;
    private long changed, holdUntil;
    private double sumMs, beforeMs;                // since the scale last changed, and per frame before it went down
    private int n;

    Level level() { return level; }

    void set(Level l) { level = l; step = 0; beforeMs = 0; clear(); }

    /** A new frame at {@code now} (ns), the last having taken {@code ms} to paint (0: not painted); {@code moved}: the picture changes. */
    void frame(long now, double ms, boolean moved) {
        if (ms > 0 && !resting && level == Level.AUTO) took(now, ms);
        if (moved) changed = now;
        boolean rest = now - changed > REST_NS;
        if (rest != resting) clear();              // what a still picture costs says nothing of a moving one
        resting = rest;
    }

    private void clear() { sumMs = 0; n = -2; }    // (the first frames of a new size also make its pictures)

    private void took(long now, double ms) {
        if (++n <= 0) return;
        sumMs += ms;
        if (n < FRAMES) return;
        double mean = sumMs / n;
        clear();
        if (beforeMs > 0) {                        // the first reading at a coarser scale: did it help?
            boolean helped = mean < 0.9 * beforeMs;
            beforeMs = 0;
            if (!helped) { step--; holdUntil = now + HOLD_NS; return; }
        }
        if (mean > SLOW_MS && step < SCALES.length - 1 && now >= holdUntil) { beforeMs = mean; step++; }
        else if (step > 0 && mean * Math.pow(SCALES[step - 1] / SCALES[step], 2) < ROOM * SLOW_MS) step--;
    }

    /** The share of the screen's pixels, across and down, to draw this frame with. */
    double scale() {
        if (resting) return 1;
        return switch (level) { case AUTO -> SCALES[step]; case LOW -> 0.5; case BALANCED -> 0.75; case HIGH -> 1; };
    }

    /** {@code img} (packed RGB) at w × h: itself if it is that size, else enlarged into {@code spare}, or a new picture where that doesn't fit. */
    static BufferedImage fit(BufferedImage img, int w, int h, BufferedImage spare) {
        if (img.getWidth() == w && img.getHeight() == h) return img;
        if (spare == null || spare.getWidth() != w || spare.getHeight() != h) spare = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        enlarge(((DataBufferInt) img.getRaster().getDataBuffer()).getData(), img.getWidth(), img.getHeight(),
                ((DataBufferInt) spare.getRaster().getDataBuffer()).getData(), w, h);
        return spare;
    }

    /**
     * Enlarge {@code src} (sw × sh) smoothly to fill {@code dst} (w × h), both opaque RGB:
     * bilinear, the pixels' centres kept in place. Java2D does it on one core.
     */
    static void enlarge(int[] src, int sw, int sh, int[] dst, int w, int h) {
        int[] at = new int[w], part = new int[w];
        for (int x = 0; x < w; x++) {
            double u = Math.max(0, Math.min(sw - 1, (x + 0.5) * sw / w - 0.5));
            at[x] = Math.min((int) u, Math.max(0, sw - 2));
            part[x] = (int) Math.round((u - at[x]) * 256);
        }
        SolarSystemSimulation.parallelRows(0, h, w, (y0, y1) -> {
            // The two rows of src around a row of dst, stretched across: most serve the next row too.
            int[] upper = new int[w], lower = new int[w];
            int has = -2;
            for (int y = y0; y < y1; y++) {
                double v = Math.max(0, Math.min(sh - 1, (y + 0.5) * sh / h - 0.5));
                int j = Math.min((int) v, Math.max(0, sh - 2)), f = (int) Math.round((v - j) * 256), o = y * w;
                if (j != has) {
                    if (j == has + 1) { int[] t = upper; upper = lower; lower = t; }
                    else across(src, j * sw, sw, at, part, upper);
                    across(src, Math.min(j + 1, sh - 1) * sw, sw, at, part, lower);
                    has = j;
                }
                for (int x = 0; x < w; x++) dst[o + x] = mix(upper[x], lower[x], f);
            }
        });
    }

    private static void across(int[] src, int row, int sw, int[] at, int[] part, int[] out) {
        int right = sw > 1 ? 1 : 0;
        for (int x = 0; x < out.length; x++) { int i = row + at[x]; out[x] = mix(src[i], src[i + right], part[x]); }
    }

    /** f/256 of the way from colour {@code p} to {@code q}: red and blue at once, then green. */
    private static int mix(int p, int q, int f) {
        int e = 256 - f;
        return ((p & 0xFF00FF) * e + (q & 0xFF00FF) * f + 0x800080 >>> 8) & 0xFF00FF | ((p & 0xFF00) * e + (q & 0xFF00) * f + 0x8000 >>> 8) & 0xFF00;
    }
}
