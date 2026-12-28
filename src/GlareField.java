import java.util.Arrays;

/**
 * The light of the Sun's glare over a frame: worked out at every pixel near the Sun, where it is
 * steep, and at every {@link #STEP}th pixel farther out, where the halo and the iris's rays are so
 * smooth that running straight between those is the same picture to within a display code.
 */
final class GlareField {
    static final int STEP = 4;

    /** Pixels to work light out at: {@code w × h} of them, RGB in {@code buf}, {@code step} apart from pixel (x0, y0) of the frame. */
    record Area(float[] buf, int w, int h, int x0, int y0, int step) {
        /** The frame's own pixels. */
        static Area whole(float[] buf, int w, int h) { return new Area(buf, w, h, 0, 0, 1); }
        double x(int i) { return x0 + i * step + 0.5; }
        double y(int j) { return y0 + j * step + 0.5; }
        int firstX(double x) { return Math.max(0, (int) Math.floor((x - x0) / step)); }
        int lastX(double x) { return Math.min(w - 1, (int) Math.ceil((x - x0) / step)); }
        int firstY(double y) { return Math.max(0, (int) Math.floor((y - y0) / step)); }
        int lastY(double y) { return Math.min(h - 1, (int) Math.ceil((y - y0) / step)); }
    }

    private int w, h;
    private float[] nearBuf = {}, farBuf = {};
    private Area near, far;

    /**
     * Start afresh for a w × h frame, dark: every pixel within {@code r} of (cx, cy) is to be worked
     * out, and past that only the grid's. All of them if that is most of the frame anyway.
     */
    void start(int w, int h, double cx, double cy, double r) {
        this.w = w; this.h = h;
        int x0 = (int) Math.max(0, Math.min(w, Math.floor(cx - r))), x1 = (int) Math.max(x0, Math.min(w, Math.ceil(cx + r)));
        int y0 = (int) Math.max(0, Math.min(h, Math.floor(cy - r))), y1 = (int) Math.max(y0, Math.min(h, Math.ceil(cy + r)));
        boolean all = (long) (x1 - x0) * (y1 - y0) > 0.6 * w * h;
        if (all) { x0 = y0 = 0; x1 = w; y1 = h; }
        nearBuf = dark(nearBuf, (x1 - x0) * (y1 - y0) * 3);
        near = new Area(nearBuf, x1 - x0, y1 - y0, x0, y0, 1);
        far = null;
        if (all) return;
        int gw = (w - 1) / STEP + 2, gh = (h - 1) / STEP + 2;
        farBuf = dark(farBuf, gw * gh * 3);
        far = new Area(farBuf, gw, gh, 0, 0, STEP);
    }

    private static float[] dark(float[] buf, int n) {
        if (buf.length < n) return new float[n];
        Arrays.fill(buf, 0, n, 0);
        return buf;
    }

    /** What light is to be added to. */
    Area[] areas() { return far == null ? new Area[]{near} : new Area[]{near, far}; }
    Area near() { return near; }

    /**
     * Row {@code y}'s pixels [x0, x1) as display codes, premultiplied ARGB with the brightest channel
     * as their cover (a screen blend's), into {@code out} from {@code o}. Rounded with noise, as the
     * sky is, so the halo has no rings.
     */
    void row(int y, int x0, int x1, int[] out, int o) {
        boolean by = y >= near.y0 && y < near.y0 + near.h;
        int n0 = by ? Math.max(x0, near.x0) : x1, n1 = by ? Math.min(x1, near.x0 + near.w) : x1;
        if (n0 >= n1) n0 = n1 = x1;
        between(y, x0, n0, out, o);
        for (int x = n0, q = ((y - near.y0) * near.w + n0 - near.x0) * 3; x < n1; x++, q += 3)
            out[o + x - x0] = code(nearBuf[q], nearBuf[q + 1], nearBuf[q + 2], x, y);
        between(y, n1, x1, out, o + n1 - x0);
    }

    /** Pixels [x0, x1) of row {@code y} from the grid. */
    private void between(int y, int x0, int x1, int[] out, int o) {
        if (x0 >= x1) return;
        if (far == null) { Arrays.fill(out, o, o + x1 - x0, 0); return; }
        float v = (y % STEP) / (float) STEP;
        int up = y / STEP * far.w * 3, dn = up + far.w * 3;
        float[] f = farBuf;
        for (int x = x0; x < x1; ) {
            int i = x / STEP, end = Math.min(x1, (i + 1) * STEP), a = up + 3 * i, b = dn + 3 * i;
            float r0 = f[a] + (f[b] - f[a]) * v, g0 = f[a + 1] + (f[b + 1] - f[a + 1]) * v, b0 = f[a + 2] + (f[b + 2] - f[a + 2]) * v;
            float r1 = f[a + 3] + (f[b + 3] - f[a + 3]) * v, g1 = f[a + 4] + (f[b + 4] - f[a + 4]) * v, b1 = f[a + 5] + (f[b + 5] - f[a + 5]) * v;
            if (r0 + g0 + b0 + r1 + g1 + b1 == 0) { for (; x < end; x++) out[o++] = 0; continue; }
            for (; x < end; x++) {
                float u = (x - i * STEP) / (float) STEP;
                out[o++] = code(r0 + (r1 - r0) * u, g0 + (g1 - g0) * u, b0 + (b1 - b0) * u, x, y);
            }
        }
    }

    private static int code(float r, float g, float b, int x, int y) {
        if (r == 0 && g == 0 && b == 0) return 0;
        int bits = SkyLight.noise(x, y);
        int cr = SkyLight.code(r, bits), cg = SkyLight.code(g, bits), cb = SkyLight.code(b, bits);
        return Math.max(cr, Math.max(cg, cb)) << 24 | cr << 16 | cg << 8 | cb;
    }
}
