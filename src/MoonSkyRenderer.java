import com.jogamp.common.nio.Buffers;
import com.jogamp.opengl.GL;
import com.jogamp.opengl.GL2;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.function.IntConsumer;

/**
 * Draws a {@link MoonSky.Frame} on the GPU, in {@link MoonTerrainRenderer}'s context, with the ground
 * in front: the same light, point by point, as {@link MoonSky#draw} works out on the CPU.
 *
 * <p>The steps, all in linear light: the ground (its edges smoothed by {@link #SAMPLES} samples a
 * pixel); the sky behind it (the Milky Way's map, the stars and planets, the discs of the Sun and
 * Earth); then the two together, the glare over both, and the display's tone curve and noise.
 * A star whose place is behind the ground is left out, its halo too.</p>
 *
 * <p>It also reads the light as a camera's meter does ({@link #meter}), from a small copy of the picture.</p>
 */
final class MoonSkyRenderer {
    private static final int SAMPLES = 4, STEP = 4, METER_W = 64, METER_H = 36;
    /** The sky's light is kept to this at most (white is 1), so that half floats hold the Sun's disc. */
    private static final double MOST = 8;
    private static final double DEG2_PER_SR = Math.pow(180 / Math.PI, 2), YEAR = 365.25 * 86_400;

    private final int diffuse, points, quads, disc, ring, join, meter;
    private final int[] fbo = new int[5], tex = new int[2], buf = new int[4], msaa = new int[2], small = new int[2];
    private static final int GROUND = 0, LAND = 1, SKY = 2, OUT = 3, METER = 4;
    private final int milky, noise, limb, earthTex;
    private final int faint;                                      // Tycho-2 stars loaded, brightest first
    private final double faintest;                                // light of the brightest of them (V = 10 stars)
    private float[] star;                                         // the bright stars: direction, light
    private double starYears = Double.NaN;
    private MoonSky.Earth loaded;
    private int ringTex;
    private MoonSky.Ring ringLoaded;
    private int w, h, gw, gh, gridN;                             // the picture's size, and the ground's in it
    private final float pointMost;

    /**
     * The last picture's light, as metered on the ground, or on all of it where there is little
     * ground: Σ L, Σ L² and Σ L³ over it, at the exposure it was drawn with; then how much the sky
     * counted, 0 to 1; then the glare's mean over the whole picture, each part counted as white at most.
     */
    final double[] metered = new double[5];

    MoonSkyRenderer(GL2 gl) {
        diffuse = MoonTerrainRenderer.program(gl, DIFFUSE_V, DIFFUSE_F, "aPixel");
        points = MoonTerrainRenderer.program(gl, POINT_V, POINT_F, "aDir", "aFlux");
        quads = MoonTerrainRenderer.program(gl, QUAD_V, POINT_F, "aCorner", "aAt", "aLight");
        disc = MoonTerrainRenderer.program(gl, PLAIN_V, DISC_F, "aCorner");
        ring = MoonTerrainRenderer.program(gl, PLAIN_V, RING_F, "aCorner");
        join = MoonTerrainRenderer.program(gl, PLAIN_V, JOIN_F, "aCorner");
        meter = MoonTerrainRenderer.program(gl, PLAIN_V, METER_F, "aCorner");
        gl.glGenFramebuffers(5, fbo, 0);
        gl.glGenTextures(2, tex, 0);
        gl.glGenBuffers(4, buf, 0);
        gl.glGenRenderbuffers(2, msaa, 0);
        gl.glGenRenderbuffers(2, small, 0);
        float[] size = new float[2];
        gl.glGetFloatv(GL.GL_ALIASED_POINT_SIZE_RANGE, size, 0);
        pointMost = size[1];

        // The whole picture as one rectangle.
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[0]);
        gl.glBufferData(GL.GL_ARRAY_BUFFER, 32, FloatBuffer.wrap(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}), GL.GL_STATIC_DRAW);

        SkyLight sky = SkyLight.get();
        int n = sky == null ? 0 : sky.tychoCount();
        FloatBuffer b = Buffers.newDirectFloatBuffer(Math.max(1, n) * 6);
        double[] d = new double[3];
        float[] rgb = new float[3];
        for (int i = 0; i < n; i++) {
            sky.tycho(i, d);
            sky.tychoFlux(i, rgb);
            b.put((float) d[0]).put((float) d[1]).put((float) d[2]).put(rgb);
        }
        faint = n;
        faintest = n == 0 ? 0 : Math.pow(10, -0.4 * (sky.tycho(0, d) - 10));
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[1]);
        gl.glBufferData(GL.GL_ARRAY_BUFFER, Math.max(1, n) * 24L, b.rewind(), GL.GL_STATIC_DRAW);
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, 0);

        milky = texture(gl, GL.GL_LINEAR_MIPMAP_LINEAR, GL.GL_LINEAR, GL.GL_REPEAT);
        gl.glPixelStorei(GL.GL_UNPACK_ALIGNMENT, 4);
        int levels = 0;
        for (int[] s; sky != null && (s = sky.mapSize(levels)) != null; levels++) {
            gl.glTexImage2D(GL.GL_TEXTURE_2D, levels, GL.GL_RGB16F, s[0], s[1], 0, GL.GL_RGB, GL.GL_FLOAT, null);
            int rows = Math.min(128, s[1]);
            FloatBuffer strip = Buffers.newDirectFloatBuffer(rows * s[0] * 3);
            float[] a = new float[rows * s[0] * 3];
            for (int y = 0; y < s[1]; y += rows) {
                sky.mapRows(levels, y, Math.min(s[1], y + rows), a);
                strip.clear().put(a).rewind();
                gl.glTexSubImage2D(GL.GL_TEXTURE_2D, levels, 0, y, s[0], Math.min(rows, s[1] - y), GL.GL_RGB, GL.GL_FLOAT, strip);
            }
        }
        gl.glTexParameteri(GL.GL_TEXTURE_2D, GL2.GL_TEXTURE_MAX_LEVEL, Math.max(0, levels - 1));

        noise = texture(gl, GL.GL_NEAREST, GL.GL_NEAREST, GL.GL_REPEAT);
        limb = texture(gl, GL.GL_LINEAR, GL.GL_LINEAR, GL.GL_CLAMP_TO_EDGE);
        gl.glTexImage2D(GL.GL_TEXTURE_2D, 0, GL.GL_RGB32F, SolarDisc.N + 1, 1, 0, GL.GL_RGB, GL.GL_FLOAT, FloatBuffer.wrap(SolarDisc.LIMB));
        earthTex = texture(gl, GL.GL_LINEAR, GL.GL_LINEAR, GL.GL_CLAMP_TO_EDGE);
        check(gl, "the sky's maps");
    }

    private static int texture(GL2 gl, int min, int mag, int wrap) {
        int[] t = new int[1];
        gl.glGenTextures(1, t, 0);
        gl.glBindTexture(GL.GL_TEXTURE_2D, t[0]);
        gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MIN_FILTER, min);
        gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MAG_FILTER, mag);
        gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_S, wrap);
        gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_T, GL.GL_CLAMP_TO_EDGE);
        return t[0];
    }

    private static void check(GL2 gl, String what) {
        int e = gl.glGetError();
        if (e != 0) throw new IllegalStateException("GL error " + e + " in " + what);
    }

    /** The ground's own framebuffers, {@code w × h}. */
    private void ground(GL2 gl, int w, int h) {
        if (w == gw && h == gh) return;
        gl.glBindRenderbuffer(GL.GL_RENDERBUFFER, msaa[0]);
        gl.glRenderbufferStorageMultisample(GL.GL_RENDERBUFFER, SAMPLES, GL.GL_RGBA16F, w, h);
        gl.glBindRenderbuffer(GL.GL_RENDERBUFFER, msaa[1]);
        gl.glRenderbufferStorageMultisample(GL.GL_RENDERBUFFER, SAMPLES, GL.GL_DEPTH_COMPONENT24, w, h);
        gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, fbo[GROUND]);
        gl.glFramebufferRenderbuffer(GL.GL_FRAMEBUFFER, GL.GL_COLOR_ATTACHMENT0, GL.GL_RENDERBUFFER, msaa[0]);
        gl.glFramebufferRenderbuffer(GL.GL_FRAMEBUFFER, GL.GL_DEPTH_ATTACHMENT, GL.GL_RENDERBUFFER, msaa[1]);
        complete(gl);
        picture(gl, 0, w, h);
        gw = w; gh = h;
    }

    /** The ground's texture (0) or the sky's (1). */
    private void picture(GL2 gl, int i, int w, int h) {
        gl.glBindTexture(GL.GL_TEXTURE_2D, tex[i]);
        gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MIN_FILTER, GL.GL_LINEAR);
        gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MAG_FILTER, GL.GL_LINEAR);
        gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_S, GL.GL_CLAMP_TO_EDGE);
        gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_T, GL.GL_CLAMP_TO_EDGE);
        gl.glTexImage2D(GL.GL_TEXTURE_2D, 0, GL.GL_RGBA16F, w, h, 0, GL.GL_RGBA, GL.GL_FLOAT, null);
        gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, fbo[LAND + i]);
        gl.glFramebufferTexture2D(GL.GL_FRAMEBUFFER, GL.GL_COLOR_ATTACHMENT0, GL.GL_TEXTURE_2D, tex[i], 0);
        complete(gl);
    }

    private void size(GL2 gl, int w, int h) {
        if (w == this.w && h == this.h) return;
        picture(gl, 1, w, h);
        // The display's rounding noise for every pixel: repeated in tiles it would show as stripes.
        IntBuffer bits = Buffers.newDirectIntBuffer(w * h);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) bits.put(SkyLight.noise(x, y));
        gl.glBindTexture(GL.GL_TEXTURE_2D, noise);
        gl.glTexImage2D(GL.GL_TEXTURE_2D, 0, GL.GL_RGB10_A2, w, h, 0, GL.GL_RGBA, GL2.GL_UNSIGNED_INT_2_10_10_10_REV, bits.flip());
        for (int i = 0; i < 2; i++) {
            gl.glBindRenderbuffer(GL.GL_RENDERBUFFER, small[i]);
            gl.glRenderbufferStorage(GL.GL_RENDERBUFFER, i == 0 ? GL.GL_RGBA8 : GL.GL_RGBA32F, i == 0 ? w : METER_W, i == 0 ? h : METER_H);
            gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, fbo[OUT + i]);
            gl.glFramebufferRenderbuffer(GL.GL_FRAMEBUFFER, GL.GL_COLOR_ATTACHMENT0, GL.GL_RENDERBUFFER, small[i]);
            complete(gl);
        }
        // The Milky Way's grid: a corner every few pixels.
        int gw = (w + STEP - 1) / STEP, gh = (h + STEP - 1) / STEP;
        FloatBuffer v = Buffers.newDirectFloatBuffer((gw + 1) * (gh + 1) * 2);
        for (int j = 0; j <= gh; j++) for (int i = 0; i <= gw; i++) v.put(i * STEP).put(j * STEP);
        IntBuffer q = Buffers.newDirectIntBuffer(gw * gh * 6);
        for (int j = 0; j < gh; j++) for (int i = 0; i < gw; i++) {
            int a = j * (gw + 1) + i, b = a + gw + 1;
            q.put(a).put(a + 1).put(b).put(b).put(a + 1).put(b + 1);
        }
        gridN = q.position();
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[2]);
        gl.glBufferData(GL.GL_ARRAY_BUFFER, v.position() * 4L, v.flip(), GL.GL_STATIC_DRAW);
        gl.glBindBuffer(GL.GL_ELEMENT_ARRAY_BUFFER, buf[3]);
        gl.glBufferData(GL.GL_ELEMENT_ARRAY_BUFFER, gridN * 4L, q.flip(), GL.GL_STATIC_DRAW);
        this.w = w; this.h = h;
        check(gl, "a picture of " + w + " x " + h);
    }

    private static void complete(GL2 gl) {
        int s = gl.glCheckFramebufferStatus(GL.GL_FRAMEBUFFER);
        if (s != GL.GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("framebuffer " + s);
    }

    /**
     * Draw {@code f} into {@code out} (packed RGB, top row first). {@code ground} paints the ground's
     * linear light, with alpha 1, {@code groundW × groundH} pixels, into the framebuffer it is given.
     */
    void draw(GL2 gl, MoonSky.Frame f, int groundW, int groundH, IntConsumer ground, int[] out) {
        size(gl, f.w, f.h);
        ground(gl, groundW, groundH);
        ground.accept(fbo[GROUND]);
        gl.glBindFramebuffer(GL2.GL_READ_FRAMEBUFFER, fbo[GROUND]);
        gl.glBindFramebuffer(GL2.GL_DRAW_FRAMEBUFFER, fbo[LAND]);
        gl.glBlitFramebuffer(0, 0, gw, gh, 0, 0, gw, gh, GL.GL_COLOR_BUFFER_BIT, GL.GL_NEAREST);

        gl.glDisable(GL.GL_DEPTH_TEST);
        gl.glDisable(GL.GL_CULL_FACE);
        gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, fbo[SKY]);
        gl.glViewport(0, 0, w, h);
        gl.glClearColor(0, 0, 0, 1);
        gl.glClear(GL.GL_COLOR_BUFFER_BIT);
        gl.glEnable(GL.GL_BLEND);
        gl.glBlendFunc(GL.GL_ONE, GL.GL_ONE);
        if (f.scale * SkyLight.SMAX > 2e-5) milkyWay(gl, f);
        stars(gl, f);
        discs(gl, f);
        gl.glDisable(GL.GL_BLEND);

        meter(gl, f);
        gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, fbo[OUT]);
        gl.glViewport(0, 0, w, h);
        gl.glUseProgram(join);
        unit(gl, join, "uLand", 0, tex[0]);
        unit(gl, join, "uSky", 1, tex[1]);
        unit(gl, join, "uNoise", 2, noise);
        gl.glUniform2f(at(gl, join, "uSize"), w, h);
        glare(gl, join, "0", f.sunGlare);
        glare(gl, join, "1", f.earthGlare);
        line(gl, join, f);
        rectangle(gl);
        gl.glUseProgram(0);
        gl.glActiveTexture(GL.GL_TEXTURE0);
        gl.glPixelStorei(GL.GL_PACK_ALIGNMENT, 4);
        gl.glReadPixels(0, 0, w, h, GL2.GL_BGRA, GL2.GL_UNSIGNED_INT_8_8_8_8_REV, IntBuffer.wrap(out));
        check(gl, "the sky");
    }

    private void milkyWay(GL2 gl, MoonSky.Frame f) {
        gl.glUseProgram(diffuse);
        unit(gl, diffuse, "uMap", 0, milky);
        camera(gl, diffuse, f);
        gl.glUniform1f(at(gl, diffuse, "uFoot"), (float) (STEP / f.cam.f / (Math.PI / 2048)));
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[2]);
        gl.glBindBuffer(GL.GL_ELEMENT_ARRAY_BUFFER, buf[3]);
        gl.glEnableVertexAttribArray(0);
        gl.glVertexAttribPointer(0, 2, GL.GL_FLOAT, false, 0, 0);
        gl.glDrawElements(GL.GL_TRIANGLES, gridN, GL.GL_UNSIGNED_INT, 0);
        gl.glDisableVertexAttribArray(0);
        gl.glBindBuffer(GL.GL_ELEMENT_ARRAY_BUFFER, 0);
    }

    private void stars(GL2 gl, MoonSky.Frame f) {
        // A pixel's solid angle is least at the picture's corners: the most light a star can give there.
        double F = f.cam.f, corner = Math.pow(1 + (w * w + h * h) / (4 * F * F), 1.5), most = f.scale * F * F * corner / DEG2_PER_SR;
        double v = 10 + 2.5 * Math.log10(most * 3 / SkyLight.MIN_ENERGY);     // (no channel is 3 times the whole)
        int n = faint == 0 || faintest * most * 3 < SkyLight.MIN_ENERGY ? 0 : SkyLight.get().tychoCountTo(v);
        if (n > 0) {
            gl.glUseProgram(points);
            camera(gl, points, f);
            gl.glUniform1f(at(gl, points, "uMost"), pointMost);
            unit(gl, points, "uLand", 0, tex[0]);
            gl.glEnable(GL2.GL_VERTEX_PROGRAM_POINT_SIZE);
            gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[1]);
            for (int k = 0; k < 2; k++) {
                gl.glEnableVertexAttribArray(k);
                gl.glVertexAttribPointer(k, 3, GL.GL_FLOAT, false, 24, 12L * k);
            }
            gl.glDrawArrays(GL.GL_POINTS, 0, n);
            for (int k = 0; k < 2; k++) gl.glDisableVertexAttribArray(k);
            gl.glDisable(GL2.GL_VERTEX_PROGRAM_POINT_SIZE);
        }

        // The bright stars and the planets, whose halos can be wider than a point may be.
        bright(f.p.t / YEAR);
        FloatBuffer b = Buffers.newDirectFloatBuffer((star.length / 6 + f.p.bodies.size()) * 6 * 7);
        double[] m = f.rot;
        for (int i = 0; i < star.length; i += 6) {
            double x = star[i], y = star[i + 1], z = star[i + 2];
            quad(b, f, m[0] * x + m[1] * y + m[2] * z, m[3] * x + m[4] * y + m[5] * z, m[6] * x + m[7] * y + m[8] * z, star[i + 3], star[i + 4], star[i + 5]);
        }
        float[] rgb = new float[3];
        for (MoonSky.Body o : f.p.bodies) {
            double[] c = f.cam.axes(o.dir());
            SkyLight.starColour(o.bv(), rgb);
            double e = Math.pow(10, -0.4 * (o.mag() - 10));
            quad(b, f, c[0], c[1], c[2], e * rgb[0], e * rgb[1], e * rgb[2]);
        }
        int count = b.position() / 7;
        if (count == 0) return;
        gl.glUseProgram(quads);
        gl.glUniform2f(at(gl, quads, "uSize"), w, h);
        unit(gl, quads, "uLand", 0, tex[0]);
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, 0);
        for (int k = 0; k < 3; k++) gl.glEnableVertexAttribArray(k);
        gl.glVertexAttribPointer(0, 2, GL.GL_FLOAT, false, 28, b.duplicate().position(0));
        gl.glVertexAttribPointer(1, 2, GL.GL_FLOAT, false, 28, b.duplicate().position(2));
        gl.glVertexAttribPointer(2, 3, GL.GL_FLOAT, false, 28, b.duplicate().position(4));
        gl.glDrawArrays(GL.GL_TRIANGLES, 0, count);
        for (int k = 0; k < 3; k++) gl.glDisableVertexAttribArray(k);
    }

    /** The point toward {@code (cx, cy, cz)} in the camera's axes, as two triangles: corner, centre, light. */
    private void quad(FloatBuffer b, MoonSky.Frame f, double cx, double cy, double cz, double r, double g, double bl) {
        if (cz > -1e-3) return;
        double F = f.cam.f, x = w / 2.0 + F * cx / -cz, y = h / 2.0 + F * cy / -cz, k = f.scale * F * F / (-cz * cz * cz * DEG2_PER_SR);
        double e = k * Math.max(r, Math.max(g, bl));
        if (e < SkyLight.MIN_ENERGY) return;
        double reach = Math.min(257, Math.max(5, SkyLight.haloReach(e, 0) + 1));
        if (x + reach < 0 || y + reach < 0 || x - reach > w || y - reach > h) return;
        for (int i = 0; i < 6; i++) {
            int sx = i == 1 || i == 3 || i == 4 ? 1 : -1, sy = i == 2 || i == 4 || i == 5 ? 1 : -1;
            b.put((float) (x + sx * reach)).put((float) (y + sy * reach)).put((float) x).put((float) y).put((float) (k * r)).put((float) (k * g)).put((float) (k * bl));
        }
    }

    /** The Bright Star Catalogue at the date, to the nearest year. */
    private void bright(double years) {
        if (star != null && Math.abs(years - starYears) < 1) return;
        StarCatalog cat = StarCatalog.get();
        starYears = years;
        star = new float[cat == null ? 0 : cat.n * 6];
        float[] rgb = new float[3];
        for (int i = 0; i < star.length / 6; i++) {
            double[] e = cat.directionAt(i, years), q = Astro.eclToEq(e[0], e[1], e[2]);
            SkyLight.starColour(cat.bv[i], rgb);
            double l = Math.pow(10, -0.4 * (cat.vmag[i] - 10));
            for (int c = 0; c < 3; c++) { star[6 * i + c] = (float) q[c]; star[6 * i + 3 + c] = (float) (l * rgb[c]); }
        }
    }

    private void discs(GL2 gl, MoonSky.Frame f) {
        MoonLight l = f.p.light;
        gl.glBlendFunc(GL.GL_ONE, GL.GL_ONE_MINUS_SRC_ALPHA);
        double[] d = l.sun(), east = {d[1], -d[0], 0}, up = {d[1] * east[2] - d[2] * east[1], d[2] * east[0] - d[0] * east[2], d[0] * east[1] - d[1] * east[0]};
        disc(gl, disc, f, d, l.sunRadius(), 1, east, up, limb, 0, f.sunL);
        earth(gl, f, l);
        if (f.ring != null) ring(gl, f, l);
    }

    /** The Sun through Earth's air, added over Earth. */
    private void ring(GL2 gl, MoonSky.Frame f, MoonLight l) {
        MoonSky.Ring o = f.ring;
        if (ringTex == 0) ringTex = texture(gl, GL.GL_LINEAR, GL.GL_LINEAR, GL.GL_CLAMP_TO_EDGE);
        if (o != ringLoaded) {
            gl.glActiveTexture(GL.GL_TEXTURE0);
            gl.glBindTexture(GL.GL_TEXTURE_2D, ringTex);
            gl.glTexImage2D(GL.GL_TEXTURE_2D, 0, GL.GL_RGB32F, MoonSky.Ring.NA, MoonSky.Ring.NB, 0, GL.GL_RGB, GL.GL_FLOAT, FloatBuffer.wrap(o.sum));
            ringLoaded = o;
        }
        gl.glBlendFunc(GL.GL_ONE, GL.GL_ONE);
        gl.glUseProgram(ring);
        gl.glUniform3f(at(gl, ring, "uRing"), (float) Math.tan(l.earthRadius()), (float) o.k, (float) MoonSky.ringBlur(f.cam, f.cam.axes(l.earth()), o.k));
        double[][] ax = MoonSky.ringAxes(l);
        disc(gl, ring, f, l.earth(), l.earthRadius(), MoonSky.AIR * 1.01, ax[0], ax[1], ringTex, 0, f.view.exposure());
    }

    private void earth(GL2 gl, MoonSky.Frame f, MoonLight l) {
        MoonSky.Earth e = f.earth;
        if (e == null) return;
        if (e != loaded) {
            gl.glActiveTexture(GL.GL_TEXTURE0);
            gl.glBindTexture(GL.GL_TEXTURE_2D, earthTex);
            gl.glTexImage2D(GL.GL_TEXTURE_2D, 0, GL.GL_RGB16F, e.n, e.n, 0, GL.GL_RGB, GL.GL_FLOAT, FloatBuffer.wrap(e.pic));
            loaded = e;
        }
        disc(gl, disc, f, l.earth(), l.earthRadius(), MoonSky.AIR, e.right, e.down, earthTex, MoonSky.FILL, f.view.exposure());
    }

    /** A disc toward {@code d}, as {@link MoonSky}'s; {@code fill} 0 for the Sun, else the radius of Earth's in its picture. */
    private void disc(GL2 gl, int p, MoonSky.Frame f, double[] d, double rad, double reach, double[] ax, double[] ay, int texture, double fill, double light) {
        double[] c = f.cam.axes(d), x1 = f.cam.axes(MoonSky.unit(ax)), y1 = f.cam.axes(MoonSky.unit(ay));
        if (c[2] >= -0.02 || !f.cam.reaches(c, rad * reach)) return;
        double x0 = w / 2.0 + f.cam.f * c[0] / -c[2], y0 = h / 2.0 + f.cam.f * c[1] / -c[2], m = f.cam.f * Math.tan(rad * reach) / (c[2] * c[2]) * 1.1 + 2;
        int l = (int) Math.max(0, x0 - m), r = (int) Math.min(w, x0 + m + 1), t = (int) Math.max(0, y0 - m), b = (int) Math.min(h, y0 + m + 1);
        if (t >= b || l >= r) return;
        gl.glUseProgram(p);
        unit(gl, p, "uPic", 0, texture);
        gl.glUniform3f(at(gl, p, "uF"), (float) f.cam.f, w / 2f, h / 2f);
        // Along the axes from the disc's centre, whose own part is left out: floats keep their precision.
        gl.glUniform2f(at(gl, p, "uAt"), (float) x0, (float) y0);
        vec(gl, p, "uC", c); vec(gl, p, "uX", x1); vec(gl, p, "uY", y1);
        gl.glUniform4f(at(gl, p, "uDisc"), (float) (1 / Math.tan(rad)), (float) (reach * reach), (float) fill, (float) light);
        gl.glEnable(GL.GL_SCISSOR_TEST);
        gl.glScissor(l, t, r - l, b - t);
        rectangle(gl);
        gl.glDisable(GL.GL_SCISSOR_TEST);
    }

    /** Read the light of a small copy of the picture into {@link #metered}. */
    private void meter(GL2 gl, MoonSky.Frame f) {
        gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, fbo[METER]);
        gl.glViewport(0, 0, METER_W, METER_H);
        gl.glUseProgram(meter);
        unit(gl, meter, "uLand", 0, tex[0]);
        unit(gl, meter, "uSky", 1, tex[1]);
        gl.glUniform2f(at(gl, meter, "uSize"), METER_W, METER_H);
        gl.glUniform2f(at(gl, meter, "uPicture"), w, h);
        glare(gl, meter, "0", f.sunGlare);
        glare(gl, meter, "1", f.earthGlare);
        line(gl, meter, f);
        rectangle(gl);
        float[] a = new float[METER_W * METER_H * 4];
        gl.glReadPixels(0, 0, METER_W, METER_H, GL.GL_RGBA, GL.GL_FLOAT, FloatBuffer.wrap(a));
        double land = 0;
        for (int i = 0; i < a.length; i += 4) land += a[i];
        double share = land / (a.length / 4.0), x = Math.max(0, Math.min(1, (0.12 - share) / 0.09)), sky = x * x * (3 - 2 * x);
        java.util.Arrays.fill(metered, 0);
        metered[3] = sky;
        for (int i = 0; i < a.length; i += 4) {
            double g = a[i] > 0.01 ? a[i + 1] / a[i] : 0, s = a[i + 2], q = (1 - a[i]) * sky;
            metered[4] += a[i + 3] / (METER_W * METER_H);
            metered[0] += a[i] * g + q * s;
            metered[1] += a[i] * g * g + q * s * s;
            metered[2] += a[i] * g * g * g + q * s * s * s;
        }
    }

    private static void line(GL2 gl, int p, MoonSky.Frame f) {
        MoonSky.Line l = f.ringGlare, far = f.ringFar;
        gl.glUniform1i(at(gl, p, "uLine"), l == null ? 0 : 1);
        if (l == null) return;
        gl.glUniform4fv(at(gl, p, "uAt"), MoonSky.Line.N, l.at(), 0);
        gl.glUniform4fv(at(gl, p, "uLight"), MoonSky.Line.N, l.light(), 0);
        gl.glUniform4fv(at(gl, p, "uFarAt"), MoonSky.Line.FEW, far.at(), 0);
        gl.glUniform4fv(at(gl, p, "uFarLight"), MoonSky.Line.FEW, far.light(), 0);
        gl.glUniform3f(at(gl, p, "uRound"), (float) l.x(), (float) l.y(), (float) l.r());
    }

    private void glare(GL2 gl, int p, String k, MoonSky.Halo g) {
        gl.glUniform4f(at(gl, p, "uHalo" + k), g == null ? 0 : (float) g.x(), g == null ? 0 : (float) g.y(), g == null ? 0 : (float) g.r(), g == null ? 0 : (float) Math.min(1e6, g.reach()));
        gl.glUniform3f(at(gl, p, "uGlow" + k), g == null ? 0 : (float) g.red(), g == null ? 0 : (float) g.green(), g == null ? 0 : (float) g.blue());
    }

    private void rectangle(GL2 gl) {
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[0]);
        gl.glEnableVertexAttribArray(0);
        gl.glVertexAttribPointer(0, 2, GL.GL_FLOAT, false, 0, 0);
        gl.glDrawArrays(GL.GL_TRIANGLE_STRIP, 0, 4);
        gl.glDisableVertexAttribArray(0);
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, 0);
    }

    private void camera(GL2 gl, int p, MoonSky.Frame f) {
        gl.glUniform3f(at(gl, p, "uF"), (float) f.cam.f, w / 2f, h / 2f);
        gl.glUniform2f(at(gl, p, "uSize"), w, h);
        gl.glUniform1f(at(gl, p, "uScale"), (float) f.scale);
        for (int j = 0; j < 3; j++) gl.glUniform3f(at(gl, p, "uR" + j), (float) f.rot[3 * j], (float) f.rot[3 * j + 1], (float) f.rot[3 * j + 2]);
    }

    private static void vec(GL2 gl, int p, String name, double[] a) { gl.glUniform3f(at(gl, p, name), (float) a[0], (float) a[1], (float) a[2]); }

    private static int at(GL2 gl, int p, String name) { return gl.glGetUniformLocation(p, name); }

    private static void unit(GL2 gl, int p, String name, int unit, int texture) {
        gl.glActiveTexture(GL.GL_TEXTURE0 + unit);
        gl.glBindTexture(GL.GL_TEXTURE_2D, texture);
        gl.glUniform1i(at(gl, p, name), unit);
    }

    // ------------------------------------------------------------------ shaders (GLSL 1.20)
    // Rows count downward here, as in the picture: gl_FragCoord is the pixel's own place in it. Only
    // the ground's texture is the other way up.

    private static final String TO_CLIP = "vec4 clip(vec2 p){ return vec4(2.0*p/uSize - 1.0, 0.0, 1.0); }\n";

    private static final String PLAIN_V = "#version 120\nattribute vec2 aCorner;\nvoid main(){ gl_Position = vec4(aCorner, 0.0, 1.0); }\n";

    /** {@link SkyLight}'s diffuse light at the corners of a grid; its map is looked up here, where any level can be asked for. */
    private static final String DIFFUSE_V = "#version 120\nuniform vec2 uSize;\n" + TO_CLIP + """
            attribute vec2 aPixel;
            uniform vec3 uF, uR0, uR1, uR2;           // focal length and centre; equatorial to camera axes
            uniform float uFoot, uScale;              // a cell's width in the map's finest texels, at the centre
            uniform sampler2D uMap;
            varying vec3 vLight;
            void main(){
              vec2 c = (aPixel - uF.yz)/uF.x;
              float n2 = dot(c, c) + 1.0;
              vec3 e = uR0*c.x + uR1*c.y - uR2;
              vec2 q = vec2(0.5 - atan(e.y, e.x)/6.28318531, 0.5 - atan(e.z, length(e.xy))/3.14159265);
              vLight = texture2DLod(uMap, q, max(0.0, log2(uFoot/n2))).rgb*uScale;
              gl_Position = clip(aPixel);
            }
            """;
    private static final String DIFFUSE_F = "#version 120\nvarying vec3 vLight;\nvoid main(){ gl_FragColor = vec4(vLight, 0.0); }\n";

    private static final String BEHIND = """
            uniform sampler2D uLand;
            bool behind(vec2 p){
              vec2 q = p/uSize;
              return all(greaterThan(q, vec2(0.0))) && all(lessThan(q, vec2(1.0))) && texture2DLod(uLand, vec2(q.x, 1.0 - q.y), 0.0).a > 0.5;
            }
            """;

    private static final String POINT_V = "#version 120\nuniform vec2 uSize;\n" + TO_CLIP + BEHIND + """
            attribute vec3 aDir, aFlux;
            uniform vec3 uF, uR0, uR1, uR2;
            uniform float uScale, uMost;
            varying vec2 vAt;
            varying vec3 vLight;
            void main(){
              float z = -dot(uR2, aDir);
              gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
              gl_PointSize = 1.0;
              vAt = vec2(0.0); vLight = vec3(0.0);
              if (z < 1e-3) return;
              vAt = uF.yz + uF.x*vec2(dot(uR0, aDir), dot(uR1, aDir))/z;
              vLight = aFlux*(uScale*uF.x*uF.x/(z*z*z*%s));
              float e = max(vLight.r, max(vLight.g, vLight.b));
              if (e < %s || behind(vAt)) return;
              float k = e*%s;
              float reach = k < 1.0 ? 4.0 : max(4.0, %s*sqrt(max(0.0, pow(k, 2.0/3.0) - 1.0)) + 1.0);
              gl_PointSize = min(uMost, 2.0*reach + 1.0);
              gl_Position = clip(vAt);
            }
            """.formatted(num(DEG2_PER_SR), num(SkyLight.MIN_ENERGY), num(peak() / SkyLight.HALO_FLOOR), num(SkyLight.HALO_R0));

    private static final String QUAD_V = "#version 120\nuniform vec2 uSize;\n" + TO_CLIP + BEHIND + """
            attribute vec2 aCorner, aAt;
            attribute vec3 aLight;
            varying vec2 vAt;
            varying vec3 vLight;
            void main(){
              vAt = aAt; vLight = aLight;
              gl_Position = behind(aAt) ? vec4(2.0, 2.0, 2.0, 1.0) : clip(aCorner);
            }
            """;

    /** {@link SkyLight#splat}: the core's light over the pixel, and the halo. */
    private static final String POINT_F = """
            #version 120
            varying vec2 vAt;
            varying vec3 vLight;
            vec2 phi(vec2 x){
              vec2 z = abs(x)/1.41421356, t = 1.0/(1.0 + 0.3275911*z);
              vec2 e = (((((1.061405429*t - 1.453152027)*t) + 1.421413741)*t - 0.284496736)*t + 0.254829592)*t*exp(-z*z);
              return mix(0.5*e, 1.0 - 0.5*e, step(0.0, x));
            }
            void main(){
              vec2 d = gl_FragCoord.xy - vAt;
              float k = 0.0;
              if (max(abs(d.x), abs(d.y)) < 4.0){
                vec2 a = phi((d + 0.5)/%1$s) - phi((d - 0.5)/%1$s);
                k = %2$s*a.x*a.y;
              }
              float q = 1.0 + dot(d, d)*%3$s, g = %4$s/(q*sqrt(q)), e = max(vLight.r, max(vLight.g, vLight.b));
              if (e*%4$s >= %5$s && e*g >= 0.5*%5$s) k += g;
              gl_FragColor = vec4(vLight*k, 0.0);
            }
            """.formatted(num(SkyLight.CORE_SIGMA), num(1 - SkyLight.HALO), num(1 / (SkyLight.HALO_R0 * SkyLight.HALO_R0)), num(peak()), num(SkyLight.HALO_FLOOR));

    /** {@link MoonSky}'s disc: 16 looks a pixel at the Sun's face or Earth's picture. */
    private static final String DISC_F = """
            #version 120
            uniform vec3 uF, uC, uX, uY;              // focal length, centre; the disc's centre and axes in the camera's
            uniform vec2 uAt;
            uniform vec4 uDisc;                       // 1 / tan of its radius, reach squared, fill, light
            uniform sampler2D uPic;
            void main(){
              vec3 sum = vec3(0.0);
              float n = 0.0;
              vec2 from = gl_FragCoord.xy - 0.5 - uAt;
              for (int j = 0; j < 4; j++) for (int i = 0; i < 4; i++){
                vec2 d = from + (vec2(float(i), float(j)) + 0.5)/4.0;
                // The ray is F/-c.z times the centre's direction, plus d across the picture.
                float z = uF.x/-uC.z + dot(d, uC.xy);
                if (z <= 0.0) continue;
                vec2 p = vec2(dot(d, uX.xy), dot(d, uY.xy))/z*uDisc.x;
                float q = dot(p, p);
                if (q > uDisc.y) continue;
                n += 1.0;
                vec3 c = uDisc.z == 0.0 ? texture2D(uPic, vec2((sqrt(max(0.0, 1.0 - q))*%1$s.0 + 0.5)/%2$s.0, 0.5)).rgb
                                        : texture2D(uPic, 0.5 + 0.5*uDisc.z*p).rgb;
                sum += min(c*uDisc.w, vec3(%3$s));
              }
              gl_FragColor = vec4(sum/16.0, n/16.0);
            }
            """.formatted(SolarDisc.N, SolarDisc.N + 1, num(MOST));

    /** {@link MoonSky.Ring#at}, at sixteen points of each pixel as {@link #DISC_F}. */
    private static final String RING_F = """
            #version 120
            uniform vec3 uF, uC, uX, uY, uRing;       // uRing: tan of Earth's radius, distance (its radii), half the depth to average over
            uniform vec2 uAt;
            uniform vec4 uDisc;
            uniform sampler2D uPic;
            void main(){
              vec3 sum = vec3(0.0);
              vec2 from = gl_FragCoord.xy - 0.5 - uAt;
              for (int j = 0; j < 4; j++) for (int i = 0; i < 4; i++){
                vec2 d = from + (vec2(float(i), float(j)) + 0.5)/4.0;
                float z = uF.x/-uC.z + dot(d, uC.xy);
                if (z <= 0.0) continue;
                vec2 p = vec2(dot(d, uX.xy), dot(d, uY.xy))/z;
                float s2 = dot(p, p), b = uRing.y*sqrt(s2/(1.0 + s2)), a = (abs(atan(p.y, p.x))/3.14159265*%1$s.0 + 0.5)/%2$s.0;
                if (b + uRing.z < 1.0 || b - uRing.z > %3$s) continue;
                vec2 h = (vec2(b - uRing.z, b + uRing.z) - 1.0)*%4$s + %5$s;
                sum += (texture2D(uPic, vec2(a, h.y)).rgb - texture2D(uPic, vec2(a, h.x)).rgb)/(2.0*uRing.z);
              }
              gl_FragColor = vec4(min(sum*uDisc.w/16.0, vec3(%6$s)), 0.0);
            }
            """.formatted(MoonSky.Ring.NA - 1, MoonSky.Ring.NA, num(MoonSky.AIR), num((MoonSky.Ring.NB - 1.0) / MoonSky.Ring.NB / (MoonSky.AIR - 1)), num(0.5 / MoonSky.Ring.NB), num(MOST));

    /** {@link SkyLight#discHalo} for the Sun, Earth and the ring of an eclipse, at a pixel of the picture. */
    private static final String GLARE = """
            #version 120
            uniform vec4 uHalo0, uHalo1;              // centre, radius, reach (pixels)
            uniform vec3 uGlow0, uGlow1;
            uniform vec4 uAt[%5$s], uLight[%5$s];     // MoonSky.Line
            uniform vec4 uFarAt[%8$s], uFarLight[%8$s];
            uniform vec3 uRound;                      // where it runs: centre, radius
            uniform int uLine;
            vec3 halo(vec4 o, vec3 light, vec2 at){
              vec2 d = at - o.xy;
              float d2 = dot(d, d);
              if (light.g <= 0.0 || d2 > o.w*o.w) return vec3(0.0);
              float q = 1.0 + max(0.0, d2 - o.z*o.z)*%1$s, g = %2$s/(q*sqrt(q));
              if (o.z > 0.0) g = min(g, %3$s/(o.z*o.z)*(0.5 - atan((sqrt(d2) - o.z)/%4$s)/3.14159265));
              return light*max(g, 0.0);
            }
            // MoonSky.Line.add: a piece of the line from p to q (from the pixel).
            vec3 piece(vec2 p, vec2 q, vec3 at0, vec3 at1){
              vec2 d = q - p;
              float n = max(length(d), 1e-6);
              d /= n;
              float l = dot(p, d), m = l + n, c = p.x*d.y - p.y*d.x, a = %6$s + c*c;
              float s = inversesqrt(a + l*l), t = inversesqrt(a + m*m);
              // m t − l s and s − t, arranged to keep their digits far from the line
              float even = m*l > 0.0 ? n*(m + l)/((a + l*l)*(a + m*m)*(m*t + l*s)) : (m*t - l*s)/a;
              float gap = n*(m + l)*s*t/(1.0/s + 1.0/t), far = (gap - l*even)/n;
              return (even - far)*at0 + far*at1;
            }
            vec3 line(vec2 o){
              vec3 sum = vec3(0.0);
              if (abs(distance(o, uRound.xy) - uRound.z) > 0.5*uRound.z + 4.0){
                for (int i = 0; i < %8$s; i++){
                  int k = i == %8$s - 1 ? 0 : i + 1;
                  sum += piece(uFarAt[i].xy - o, uFarAt[k].xy - o, uFarLight[i].rgb, uFarLight[k].rgb);
                }
              } else {
                for (int i = 0; i < %5$s; i++){
                  int k = i == %5$s - 1 ? 0 : i + 1;
                  sum += piece(uAt[i].xy - o, uAt[k].xy - o, uLight[i].rgb, uLight[k].rgb);
                }
              }
              return sum*%7$s;
            }
            vec3 glare(vec2 at){ return halo(uHalo0, uGlow0, at) + halo(uHalo1, uGlow1, at) + (uLine == 1 ? line(at) : vec3(0.0)); }
            """.formatted(num(1 / (SkyLight.HALO_R0 * SkyLight.HALO_R0)), num(peak()), num(SkyLight.HALO / Math.PI), num(SkyLight.HALO_R0),
            MoonSky.Line.N, num(SkyLight.HALO_R0 * SkyLight.HALO_R0), num(MoonSky.Line.K), MoonSky.Line.FEW);

    private static final String JOIN_F = GLARE + """
            uniform sampler2D uLand, uSky, uNoise;
            uniform vec2 uSize;
            void main(){
              vec2 p = gl_FragCoord.xy/uSize;
              vec4 land = texture2D(uLand, vec2(p.x, 1.0 - p.y));
              vec3 c = texture2D(uSky, p).rgb;
              // Along the skyline a bright sky counts no more than white, or a sliver of it would hide the edge.
              if (land.a > 0.0) c = min(c, 1.0)*(1.0 - land.a) + land.rgb;
              c += glare(gl_FragCoord.xy);
              // LinearLight.tone and toSrgb, then rounded with noise as SkyLight.encode.
              c = mix(c, 0.9 + 0.1*(1.0 - exp(-max(c - 0.9, 0.0)*10.0)), step(0.9, c));
              c = mix(12.92*c, 1.055*pow(max(c, 1e-9), vec3(1.0/2.4)) - 0.055, step(0.0031308, c));
              vec3 n = texture2D(uNoise, p).rgb*(1023.0/1024.0);
              gl_FragColor = vec4(min(floor(255.0*c + n), 255.0)/255.0, 1.0);
            }
            """;

    /** The light on each cell of a small copy: the ground's share, the light of ground and of sky, and the glare. */
    private static final String METER_F = GLARE + """
            uniform sampler2D uLand, uSky;
            uniform vec2 uSize, uPicture;
            const vec3 Y = vec3(0.2126, 0.7152, 0.0722);
            void main(){
              // 64 looks spread over the cell. (Mipmaps would do, but Intel's driver reads a half float picture's as black.)
              vec4 sum = vec4(0.0);
              for (int j = 0; j < 8; j++) for (int i = 0; i < 8; i++){
                vec2 p = (gl_FragCoord.xy - 0.5 + (vec2(float(i), float(j)) + 0.5)/8.0)/uSize;
                vec4 land = texture2D(uLand, vec2(p.x, 1.0 - p.y));
                sum += vec4(land.a, dot(land.rgb, Y), dot(min(texture2D(uSky, p).rgb, 2.0), Y), dot(min(glare(p*uPicture), 1.0), Y));
              }
              gl_FragColor = sum/64.0;
            }
            """;

    /** The halo's peak per unit of a star's light (a pixel). */
    private static double peak() { return SkyLight.HALO * 0.5 / (Math.PI * SkyLight.HALO_R0 * SkyLight.HALO_R0); }
    private static String num(double x) { return Double.toString(x).replace('E', 'e'); }
}
