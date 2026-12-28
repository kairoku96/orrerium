import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;

/**
 * A solid ball in a lesson's 3-D scene with a wedge taken out of it from pole to pole, so its layers show on the two cut
 * faces: ray-traced at each pixel from the scene's own camera, so it turns and zooms with the view. What is drawn with it
 * (paths on the faces, probes, arrows round the outside) is hidden where the ball is in front.
 *
 * <p>It stands on the z axis at {@link #x}, {@link #y}, {@link #z}; places are given in its own radii from its centre.</p>
 */
final class Globe {
    double x, y, z, radius = 1;
    /** Which way the wedge opens (radians from +x), and half its angle: 0 for a whole ball, π/2 for half of one. */
    double toward = Math.PI / 2, half = Math.toRadians(60);
    /** The layers' outer edges from the outside in, the first 1, with their colours. */
    double[] edge = {1};
    Color[] layer = {Color.GRAY};
    /** Whether each layer shades smoothly into the one inside it. */
    boolean smooth;
    /** The innermost layer is left whole: a ball standing out of the cut. */
    boolean wholeCore;
    /** Above 0: the innermost layer has no sharp edge, but fades out into the one round it by this far from the centre. */
    double fuzzy;
    /** Above 0: it is a star of this surface temperature (K), its outside and glow drawn as the Sun's are ({@link StarDisc}). */
    double kelvin;
    /** Where its gas is stirred, from and to (radii), in how many loops to a face (0: nowhere), and the time that moves it. */
    double stirFrom, stirTo, stirTime;
    int stirCells;
    /** The outside: a map (packed RGB, longitude across from −180°), or null for the first layer's colour. */
    int[] map;
    int mapW, mapH;

    // ------------------------------------------------------------------ places

    /** A place on a cut face: {@code side} 1 is the right one as you look into the wedge, −1 the left; {@code down} is the angle from the top. */
    double[] face(int side, double r, double down) { return at(r, toward + side * half, down); }
    /** A place {@code r} radii out, {@code round} radians round from +x and {@code down} from the top. */
    static double[] at(double r, double round, double down) {
        return new double[]{r * Math.sin(down) * Math.cos(round), r * Math.sin(down) * Math.sin(round), r * Math.cos(down)};
    }
    double[] scene(double[] p) { return new double[]{x + radius * p[0], y + radius * p[1], z + radius * p[2]}; }

    // ------------------------------------------------------------------ rays

    private static final int NONE = 0, OUTSIDE = 1, RIGHT = 2, LEFT = 3, CORE = 4;

    /** One frame's camera, in the ball's own axes and radii. */
    private double ex, ey, ez, ax, ay, bx, by;              // the eye; the faces' normals, both pointing into the wedge
    private double lx, ly, lz;                              // toward the light, over the viewer's left shoulder

    private void look(LessonStudio.R3 r) {
        ex = (r.ex - x) / radius; ey = (r.ey - y) / radius; ez = (r.ez - z) / radius;
        double sh = Math.sin(half), ch = Math.cos(half), cu = Math.cos(toward), su = Math.sin(toward);
        ax = sh * cu + ch * su; ay = sh * su - ch * cu;
        bx = sh * cu - ch * su; by = sh * su + ch * cu;
        double n = Math.sqrt(ex * ex + ey * ey + ez * ez), h = Math.max(1e-9, Math.hypot(ex, ey));
        lx = ex / n + 0.45 * ey / h; ly = ey / n - 0.45 * ex / h; lz = ez / n + 0.45;
        n = Math.sqrt(lx * lx + ly * ly + lz * lz);
        lx /= n; ly /= n; lz /= n;
    }

    /** What the ray from the eye along d meets first: its kind, with how far along (in d's lengths) in {@code far[0]}. */
    private int meet(double dx, double dy, double dz, double[] far) {
        double a = dx * dx + dy * dy + dz * dz, b = ex * dx + ey * dy + ez * dz, c = ex * ex + ey * ey + ez * ez;
        double q = b * b - a * (c - 1);
        if (q <= 0) return NONE;
        q = Math.sqrt(q);
        double t0 = (-b - q) / a, t1 = (-b + q) / a;
        if (t1 <= 0) return NONE;
        double core = Double.POSITIVE_INFINITY;
        if (wholeCore) {
            double rc = edge[edge.length - 1], k = b * b - a * (c - rc * rc);
            if (k > 0 && (-b - Math.sqrt(k)) / a > 0) core = (-b - Math.sqrt(k)) / a;
        }
        far[0] = -Math.sqrt(Math.max(1e-12, c - b * b / a));    // how near the centre it passes, if nothing is left there
        int kind = OUTSIDE;
        double t = Math.max(t0, 0);
        if (half > 0) {
            // The stretch of the ray in the wedge: in front of both faces' planes.
            double pa = ax * (ex + t * dx) + ay * (ey + t * dy), pb = bx * (ex + t * dx) + by * (ey + t * dy);
            double da = ax * dx + ay * dy, db = bx * dx + by * dy;
            if (pa > 0 && pb > 0) {
                double ta = da < 0 ? t - pa / da : Double.POSITIVE_INFINITY, tb = db < 0 ? t - pb / db : Double.POSITIVE_INFINITY;
                t = Math.min(ta, tb);
                kind = t >= t1 ? NONE : (half > 1.57 ? rightOf(ex + t * dx, ey + t * dy) : ta < tb) ? RIGHT : LEFT;
            }
        }
        if (core < t || core < Double.POSITIVE_INFINITY && kind == NONE) { far[0] = core; return CORE; }
        if (kind != NONE) far[0] = t;
        return kind;
    }
    /** For half a ball, whose two faces are one plane: which side of the axis a place on it is. */
    private boolean rightOf(double px, double py) { return px * Math.cos(toward + half) + py * Math.sin(toward + half) > 0; }

    /** Whether a place (the ball's own radii from its centre) can be seen past the ball. */
    boolean seen(LessonStudio.R3 r, double[] p) {
        look(r);
        double[] far = new double[1];
        return meet(p[0] - ex, p[1] - ey, p[2] - ez, far) == NONE || far[0] > 1 - 0.012 / Math.max(0.05, Math.sqrt(sq(p[0] - ex) + sq(p[1] - ey) + sq(p[2] - ez)));
    }
    private static double sq(double v) { return v * v; }

    // ------------------------------------------------------------------ the picture

    private int[] mapSeen;
    private double[] drawnFor;
    private BufferedImage img;

    /** Draw it, behind whatever {@link #line}, {@link #dot} and {@link #arrow} add to it. */
    void draw(LessonStudio.R3 r) {
        order = 0;
        double[] o = new double[4], u = new double[4], v = new double[4];
        double dx = x - r.ex, dy = y - r.ey, dz = z - r.ez, d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (d <= 1.01 * radius || !r.proj(x, y, z, o)) return;
        dx /= d; dy /= d; dz /= d;
        // Two directions across the line of sight, in the ball's radii.
        double h = Math.hypot(dx, dy);
        double[] a = h > 1e-6 ? new double[]{-dy / h, dx / h, 0} : new double[]{1, 0, 0};
        double[] b = {dy * a[2] - dz * a[1], dz * a[0] - dx * a[2], dx * a[1] - dy * a[0]};
        if (!r.proj(x + radius * a[0], y + radius * a[1], z + radius * a[2], u) || !r.proj(x + radius * b[0], y + radius * b[1], z + radius * b[2], v)) return;
        // The view takes (i, j, k), the place d k − eye + i a + j b in the ball's radii, to (X w, Y w, w) on screen; turned round, a pixel gives its ray.
        double k = d / radius;
        double[] m = {u[0] * u[2] - o[0] * o[2], v[0] * v[2] - o[0] * o[2], o[0] * o[2] / k,
                u[1] * u[2] - o[1] * o[2], v[1] * v[2] - o[1] * o[2], o[1] * o[2] / k, u[2] - o[2], v[2] - o[2], o[2] / k};
        if (kelvin > 0) { r.starGlow(new double[]{x, y, z}, radius, kelvin, 3 * radius); if (litFor != kelvin) light(); }
        stirUp();
        double[] n = inverse(m);
        if (n == null) return;
        double[] ray = new double[9];                       // rows: x, y, z of the ray for (X, Y, 1)
        double[] f = {dx, dy, dz};
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) ray[3 * i + j] = a[i] * n[j] + b[i] * n[3 + j] + f[i] * n[6 + j];
        look(r);
        // Its outline on screen.
        double reach = 1 / Math.sqrt(1 - 1 / (k * k)), x0 = 1e9, y0 = 1e9, x1 = -1e9, y1 = -1e9;
        double[] q = new double[4];
        for (int i = 0; i < 40; i++) {
            double c = reach * radius * 1.01 * Math.cos(2 * Math.PI * i / 40), s = reach * radius * 1.01 * Math.sin(2 * Math.PI * i / 40);
            if (!r.proj(x + c * a[0] + s * b[0], y + c * a[1] + s * b[1], z + c * a[2] + s * b[2], q)) return;
            x0 = Math.min(x0, q[0]); x1 = Math.max(x1, q[0]); y0 = Math.min(y0, q[1]); y1 = Math.max(y1, q[1]);
        }
        double[] box = {Math.max(-1, x0), Math.max(-1, y0), Math.min(r.w + 1, x1), Math.min(r.h + 1, y1)};
        if (box[2] - box[0] < 1 || box[3] - box[1] < 1) return;
        perUnit = o[3] * radius;
        r.add(new Picture(kelvin > 0 ? o[2] + 2.5 * radius : o[2], box, ray));   // (a star's glow goes over it, and both behind what stands beside it)
    }
    private double perUnit;                                 // px in a radius

    private final class Picture extends LessonStudio.R3.Prim {
        final double[] box, ray;
        Picture(double depth, double[] box, double[] ray) { this.depth = depth; this.box = box; this.ray = ray; sx = (box[0] + box[2]) / 2; sy = (box[1] + box[3]) / 2; }
        @Override void draw(Graphics2D g) {
            double s = Math.max(1, Math.min(2, Math.abs(g.getTransform().getScaleX())));
            int px = (int) Math.floor(box[0]), py = (int) Math.floor(box[1]), w = (int) Math.ceil((box[2] - px) * s), h = (int) Math.ceil((box[3] - py) * s);
            double[] now = new double[29 + 5 * edge.length];
            int i = 0;
            for (double v : ray) now[i++] = v / ray[8];
            for (double v : new double[]{ex, ey, ez, toward, half, px, py, w, h, s, smooth ? 1 : 0, wholeCore ? 1 : 0, kelvin, fuzzy, stirCells, stirCells > 0 ? stirTime : 0, stirFrom, stirTo}) now[i++] = v;
            for (int j = 0; j < edge.length; j++) { now[i++] = edge[j]; now[i++] = layer[j].getRGB(); }
            if (img == null || map != mapSeen || !Arrays.equals(now, drawnFor)) { paint(px, py, w, h, s, ray); drawnFor = now; mapSeen = map; }
            AffineTransform to = AffineTransform.getTranslateInstance(px, py);
            to.scale(1 / s, 1 / s);
            g.drawImage(img, to, null);
        }
    }

    private void paint(int px, int py, int w, int h, double s, double[] ray) {
        if (img == null || img.getWidth() != w || img.getHeight() != h) img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE);
        int[] out = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
        byte[] kinds = new byte[w * h];
        double soft = 0.75 / (perUnit * s);
        SolarSystemSimulation.parallelRows(0, h, w, (from, to) -> {
            double[] far = new double[1], c = new double[3];
            for (int j = from; j < to; j++) for (int i = 0; i < w; i++) {
                int kind = shade(px + (i + 0.5) / s, py + (j + 0.5) / s, ray, soft, far, c);
                kinds[j * w + i] = (byte) kind;
                out[j * w + i] = (kind == NONE ? (int) most(c) : 255) << 24 | (int) c[0] << 16 | (int) c[1] << 8 | (int) c[2];
            }
        });
        // Where two kinds of surface meet, nine rays to the pixel: no stair-steps.
        SolarSystemSimulation.parallelRows(0, h, w, (from, to) -> {
            double[] far = new double[1], c = new double[3];
            for (int j = from; j < to; j++) for (int i = 0; i < w; i++) {
                int o = j * w + i, kind = kinds[o];
                if ((i == 0 || kinds[o - 1] == kind) && (i == w - 1 || kinds[o + 1] == kind) && (j == 0 || kinds[o - w] == kind) && (j == h - 1 || kinds[o + w] == kind)) continue;
                double cr = 0, cg = 0, cb = 0;
                double hit = 0;
                for (int k = 0; k < 9; k++) { hit += shade(px + (i + (k % 3 + 0.5) / 3) / s, py + (j + (k / 3 + 0.5) / 3) / s, ray, soft, far, c) != NONE ? 255 : most(c); cr += c[0]; cg += c[1]; cb += c[2]; }
                out[o] = (int) (hit / 9) << 24 | (int) (cr / 9) << 16 | (int) (cg / 9) << 8 | (int) (cb / 9);
            }
        });
    }

    /** The colour (0–255 each, into {@code c}) at a place on screen, and what is there; for nothing, a star's glow seen through its wedge, the most of the three its opacity. */
    private int shade(double sx, double sy, double[] ray, double soft, double[] far, double[] c) {
        double dx = ray[0] * sx + ray[1] * sy + ray[2], dy = ray[3] * sx + ray[4] * sy + ray[5], dz = ray[6] * sx + ray[7] * sy + ray[8];
        far[0] = 0;
        int kind = meet(dx, dy, dz, far);
        if (kind == NONE) {                                 // (the glow drawn round the star fades inward as this comes in)
            if (kelvin <= 0 || far[0] >= 0) { c[0] = c[1] = c[2] = 0; return kind; }
            double v = StarDisc.GLOW * StarDisc.glow(-Math.max(0, 1 + far[0])), most = 0;
            for (int k = 0; k < 3; k++) { c[k] = SkyLight.code((float) (v * mean[k]), 512); most = Math.max(most, c[k]); }
            for (int k = 0; k < 3; k++) c[k] = Math.max(0, (limb[k] - c[k]) / (1 - most / 255));
            return kind;
        }
        double t = far[0], X = ex + t * dx, Y = ey + t * dy, Z = ez + t * dz, r = Math.sqrt(X * X + Y * Y + Z * Z);
        double light;
        if (kind == OUTSIDE || kind == CORE) {
            if (kelvin > 0 && kind == OUTSIDE) {
                double mu = -(X * dx + Y * dy + Z * dz) / (r * Math.sqrt(dx * dx + dy * dy + dz * dz));
                double[] q = disc[(int) Math.max(0, Math.min(255, 255 * mu + 0.5))];
                c[0] = q[0]; c[1] = q[1]; c[2] = q[2];
                return kind;
            }
            if (kind == CORE) colour(0, soft, c);
            else if (map != null) mapped(X, Y, Z, c);
            else put(layer[0], c);
            light = 0.2 + 0.85 * Math.max(0, (X * lx + Y * ly + Z * lz) / r);
        } else {
            colour(r, soft, c);
            if (stirCells > 0 && r > stirFrom - 0.02 && r < stirTo + 0.02) stirred(Math.hypot(X, Y), Z, r, soft, c);
            double nx = kind == RIGHT ? ax : bx, ny = kind == RIGHT ? ay : by;
            light = kelvin > 0 ? 1 : 0.78 + 0.24 * Math.max(0, nx * lx + ny * ly);
        }
        for (int k = 0; k < 3; k++) c[k] = Math.max(0, Math.min(255, c[k] * light));
        return kind;
    }

    private static double most(double[] c) { return Math.max(c[0], Math.max(c[1], c[2])); }

    // A star's light: its disc by μ, its glow's mean colour (linear), and that glow's codes at the limb.
    private double[][] disc;
    private final double[] mean = new double[3], limb = new double[3];
    private double litFor;
    private void light() {
        double[] lt = StarDisc.light(kelvin);
        disc = StarDisc.codes(kelvin);
        for (int k = 0; k < 3; k++) { mean[k] = lt[3 * SolarDisc.N + 3 + k]; limb[k] = SkyLight.code((float) (StarDisc.GLOW * mean[k]), 512); }
        litFor = kelvin;
    }

    // Pockets of gas going round in loops, the same on both faces: up while hot, spreading as they rise, over, and down once cooled.
    private double[][][] pockets = {};                      // by loop: {out from the axis, up, size, heat 0–1, which, the way it goes}
    private void stirUp() {
        if (stirCells == 0) return;
        double mid = (stirFrom + stirTo) / 2, half = (stirTo - stirFrom) / 2 * 0.78;
        int rings = half > 0.22 ? 3 : 1;                    // (a deep zone has room for loops inside loops)
        pockets = new double[stirCells][][];
        for (int i = 0; i < stirCells; i++) {
            java.util.List<double[]> in = new java.util.ArrayList<>();
            for (int l = 0; l < rings; l++) {
                double wide = 1 - 0.36 * l;
                int n = rings > 1 ? 10 - 4 * l : 6;
                for (int j = 0; j < n; j++) {
                    double q = 2 * Math.PI * (j + 0.37 * i) / n + 0.55 * stirTime, up = -Math.cos(q);
                    double at = mid + half * wide * up, a = Math.PI * (i + 0.5) / stirCells + (i % 2 == 0 ? 1 : -1) * Math.PI / stirCells / 2 * 0.7 * wide * Math.sin(q);
                    double[] pocket = {at * Math.sin(a), at * Math.cos(a), half * (rings > 1 ? 0.21 : 0.56) * (1 + 0.25 * up), 0.5 + 0.5 * Math.sin(q), i * 7 + l * 3 + j, 0, 0};
                    // Which way it is going, from its loop.
                    double go = half * wide * Math.sin(q), round = at * (i % 2 == 0 ? 1 : -1) * Math.PI / stirCells / 2 * 0.7 * wide * Math.cos(q);
                    double u = go * Math.sin(a) + round * Math.cos(a), v = go * Math.cos(a) - round * Math.sin(a), w = Math.max(1e-9, Math.hypot(u, v));
                    pocket[5] = u / w; pocket[6] = v / w;
                    in.add(pocket);
                }
            }
            pockets[i] = in.toArray(double[][]::new);
        }
    }
    private static final double[] RISING = {255, 240, 170}, SINKING = {104, 26, 12};
    private void stirred(double out, double up, double r, double soft, double[] c) {
        int i = Math.max(0, Math.min(stirCells - 1, (int) (Math.acos(Math.max(-1, Math.min(1, up / r))) / Math.PI * stirCells)));
        // The gas curls: places are shifted a little, by waves smaller than the pockets.
        double wave = 2.2 / pockets[i][0][2], bend = 0.16 * pockets[i][0][2];
        double sway = bend * (Math.sin(wave * up + 0.9 * stirTime) + 0.6 * Math.sin(1.9 * wave * (up + out) - 0.7 * stirTime)), lift = bend * (Math.sin(wave * out - 0.8 * stirTime) + 0.6 * Math.sin(2.1 * wave * (out - up) + stirTime));
        for (double[] p : pockets[i]) {
            double au = out - p[0] + sway, av = up - p[1] + lift, R = p[2];
            if (au * au + av * av > 1.9 * R * R) continue;
            double du = (au * p[5] + av * p[6]) / 1.25, dv = (av * p[5] - au * p[6]) / 0.85, d = du * du + dv * dv;   // drawn out along its way
            double a = Math.atan2(dv, du);
            R *= 1 + 0.05 * Math.sin(3 * a + 2 * p[4] + 0.6 * stirTime);
            d = Math.sqrt(d);
            double f = Math.max(0, Math.min(1, (R - d) / Math.max(2 * soft, 0.7 * R)));
            f = f * f * (3 - 2 * f);
            if (f <= 0) continue;
            double strength = 0.15 + 0.85 * Math.abs(2 * p[3] - 1);                         // (as warm as the gas round it while it turns over)
            for (int k = 0; k < 3; k++) c[k] += ((SINKING[k] + (RISING[k] - SINKING[k]) * p[3]) - c[k]) * 0.94 * f * strength;
        }
    }

    private static void put(Color q, double[] c) { c[0] = q.getRed(); c[1] = q.getGreen(); c[2] = q.getBlue(); }

    /** The colour of the inside, {@code r} out. */
    private void colour(double r, double soft, double[] c) {
        int i = edge.length - 1;
        while (i > 0 && r > edge[i]) i--;
        if (fuzzy > 0 && i == edge.length - 1) i--;
        put(layer[i], c);
        if (smooth) {
            if (i + 1 < edge.length) blend(layer[i + 1], (edge[i] - r) / Math.max(1e-9, edge[i] - edge[i + 1]), c);
            return;
        }
        double in = i + 1 < edge.length && fuzzy == 0 ? edge[i + 1] : 0, depth = 0.86 + 0.14 * (r - in) / Math.max(1e-9, edge[i] - in);
        for (int k = 0; k < 3; k++) c[k] *= depth;
        if (i > 0 && edge[i] - r < soft) blend(layer[i - 1], 0.5 * (1 - (edge[i] - r) / soft), c);
        if (fuzzy > 0) { double f = Math.max(0, Math.min(1, 1.15 - r / fuzzy)); blend(layer[edge.length - 1], f * f * (3 - 2 * f), c); }
        else if (i + 1 < edge.length && r - in < soft) blend(layer[i + 1], 0.5 * (1 - (r - in) / soft), c);
    }
    private static void blend(Color q, double f, double[] c) {
        c[0] += (q.getRed() - c[0]) * f; c[1] += (q.getGreen() - c[1]) * f; c[2] += (q.getBlue() - c[2]) * f;
    }

    private void mapped(double X, double Y, double Z, double[] c) {
        double u = (Math.atan2(Y, X) / (2 * Math.PI) + 0.5) * mapW - 0.5, v = Math.acos(Math.max(-1, Math.min(1, Z))) / Math.PI * mapH - 0.5;
        int i = (int) Math.floor(u), j = Math.max(0, Math.min(mapH - 2, (int) Math.floor(v)));
        double fu = u - i, fv = Math.max(0, Math.min(1, v - j));
        int i0 = Math.floorMod(i, mapW), i1 = Math.floorMod(i + 1, mapW), a = map[j * mapW + i0], b = map[j * mapW + i1], p = map[(j + 1) * mapW + i0], q = map[(j + 1) * mapW + i1];
        for (int k = 0; k < 3; k++) {
            int s = 16 - 8 * k;
            c[k] = ((a >> s & 255) * (1 - fu) + (b >> s & 255) * fu) * (1 - fv) + ((p >> s & 255) * (1 - fu) + (q >> s & 255) * fu) * fv;
        }
    }

    private static double[] inverse(double[] m) {
        double a = m[4] * m[8] - m[5] * m[7], b = m[5] * m[6] - m[3] * m[8], c = m[3] * m[7] - m[4] * m[6], det = m[0] * a + m[1] * b + m[2] * c;
        if (Math.abs(det) < 1e-300) return null;
        return new double[]{a / det, (m[2] * m[7] - m[1] * m[8]) / det, (m[1] * m[5] - m[2] * m[4]) / det, b / det, (m[0] * m[8] - m[2] * m[6]) / det,
                (m[2] * m[3] - m[0] * m[5]) / det, c / det, (m[1] * m[6] - m[0] * m[7]) / det, (m[0] * m[4] - m[1] * m[3]) / det};
    }

    // ------------------------------------------------------------------ things on it and round it

    private int order;

    /** Something on the ball or in front of it, in the order it was added. */
    private final class Mark extends LessonStudio.R3.Prim {
        final Shape shape; final Color c; final float width;
        Mark(LessonStudio.R3 r, Shape shape, Color c, double width) {
            this.shape = shape; this.c = c; this.width = (float) width;
            Rectangle2D b = shape.getBounds2D();
            sx = b.getCenterX(); sy = b.getCenterY();
            depth = Math.sqrt(sq(r.ex - x) + sq(r.ey - y) + sq(r.ez - z)) - (3 + 1e-5 * order++) * radius;
        }
        @Override void draw(Graphics2D g) {
            g.setColor(c);
            if (width <= 0) { g.fill(shape); return; }
            g.setStroke(new BasicStroke(width, width > 3.5f ? BasicStroke.CAP_BUTT : BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(shape);
        }
    }

    /** A line through places on or round the ball ({@code n} of them), where the ball doesn't hide it. */
    void line(LessonStudio.R3 r, double[][] p, int n, Color c, double width) {
        Path2D.Double way = new Path2D.Double();
        double[] o = new double[4];
        boolean pen = false, any = false;
        for (int i = 0; i < n; i++) {
            boolean here = seen(r, p[i]);
            if (i > 0 && here != pen) {                     // it goes behind the ball, or comes out: just where?
                double[] in = here ? p[i] : p[i - 1], out = here ? p[i - 1] : p[i];
                for (int k = 0; k < 9; k++) { double[] m = LessonStudio.lerp(in, out, 0.5); if (seen(r, m)) in = m; else out = m; }
                double[] q = scene(in);
                if (!r.proj(q[0], q[1], q[2], o)) here = false;
                else if (pen) { way.lineTo(o[0], o[1]); any = true; }
                else way.moveTo(o[0], o[1]);
            }
            double[] q = scene(p[i]);
            if (!here || !r.proj(q[0], q[1], q[2], o)) { pen = false; continue; }
            if (pen || i > 0) { way.lineTo(o[0], o[1]); any = true; } else way.moveTo(o[0], o[1]);
            pen = true;
        }
        if (any) r.add(new Mark(r, way, c, width));
    }
    void line(LessonStudio.R3 r, double[][] p, Color c, double width) { line(r, p, p.length, c, width); }

    void dot(LessonStudio.R3 r, double[] p, double px, Color c) {
        double[] q = scene(p), o = new double[4];
        if (seen(r, p) && r.proj(q[0], q[1], q[2], o)) r.add(new Mark(r, new Ellipse2D.Double(o[0] - px, o[1] - px, 2 * px, 2 * px), c, 0));
    }

    /** An arrow from one place to another, where the ball doesn't hide it, with a dark edge so it stands out on anything. */
    void arrow(LessonStudio.R3 r, double[] p, double[] q, Color c, double width) {
        double[] a = scene(p), b = scene(q), o = new double[4], e = new double[4];
        if (!r.proj(a[0], a[1], a[2], o) || !r.proj(b[0], b[1], b[2], e)) return;
        double dx = e[0] - o[0], dy = e[1] - o[1], d = Math.hypot(dx, dy), h = Math.min(d, 5 + 2.6 * width);
        if (d < 2) return;
        dx /= d; dy /= d;
        double[][] way = new double[9][];
        for (int i = 0; i < 9; i++) way[i] = LessonStudio.lerp(p, q, i / 8.0 * Math.max(0.01, 1 - 0.8 * h / d));
        Color dark = new Color(8, 10, 20, c.getAlpha() * 3 / 4);
        Path2D.Double tip = null;
        if (seen(r, q)) {
            tip = new Path2D.Double();
            tip.moveTo(e[0], e[1]);
            tip.lineTo(e[0] - dx * h - dy * h * 0.55, e[1] - dy * h + dx * h * 0.55);
            tip.lineTo(e[0] - dx * h + dy * h * 0.55, e[1] - dy * h - dx * h * 0.55);
            tip.closePath();
        }
        line(r, way, dark, width + 2.4);
        if (tip != null) r.add(new Mark(r, tip, dark, 2.4));
        line(r, way, c, width);
        if (tip != null) r.add(new Mark(r, tip, c, 0));
    }

    /** A name for a place on the ball, {@code (dx, dy)} px from it on a thin line; nothing while the place is hidden. */
    void name(LessonStudio.R3 r, double[] p, String s, Color c, double dx, double dy) {
        double[] q = scene(p), o = new double[4];
        if (!seen(r, p) || !r.proj(q[0], q[1], q[2], o)) return;
        r.add(new Mark(r, new Ellipse2D.Double(o[0] - 2.8, o[1] - 2.8, 5.6, 5.6), c, 0));
        if (Math.hypot(dx, dy) > 12) r.add(new Mark(r, new Line2D.Double(o[0], o[1], o[0] + dx, o[1] + dy), LessonStudio.alpha(c, 190), 1.3));
        r.label(q, s, c, 14f, (int) dx, (int) dy);
    }

    /** A circle on the ball {@code down} from the top, open where the wedge is. */
    double[][] around(double r, double down) {
        double[][] p = new double[121][];
        for (int i = 0; i < p.length; i++) p[i] = at(r, toward + half + 2 * (Math.PI - half) * i / 120, down);
        return p;
    }

    /** A circle round the ball {@code down} from the top (radians), {@code r} radii from the centre. */
    static double[][] round(double r, double down) {
        double[][] p = new double[122][];                   // (a little past the start: no seam)
        for (int i = 0; i < p.length; i++) p[i] = at(r, 2 * Math.PI * i / 120, down);
        return p;
    }
}
