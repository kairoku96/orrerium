import com.jogamp.common.nio.Buffers;
import com.jogamp.opengl.GL;
import com.jogamp.opengl.GL2;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/**
 * {@link SkyLight}'s sky on the GPU: the Milky Way's map and the stars, the same light point by point
 * as it works out on the CPU, added to the framebuffer bound. {@link MoonSkyRenderer} draws it behind the
 * ground, and {@link GLSphereRenderer} behind the planets ({@link #picture}), each in its own GL context.
 *
 * <p>Rows count downward here, as in the picture: gl_FragCoord is the pixel's own place in it.</p>
 */
final class SkyGpu {
    private static final int STEP = 4;
    private static final double DEG2_PER_SR = Math.pow(180 / Math.PI, 2);
    /** The most pixels a halo reaches from a star's centre: from the Solar System, and close to one. */
    private static final int MOST_HALO = 256, FAR_HALO = 6000;

    /**
     * What to draw: the view, w × h pixels; {@code scale}, the linear value of 1 S10; and, as the
     * dark-adapted eye sees it, the area (deg²) a star's light is pooled over, the width (radians)
     * the diffuse light is smoothed to and the colour left in it. For a camera those are 0, 0, 1.
     */
    record Shot(int w, int h, SkyLight.View view, double scale, double cell, double foot, double colour) {
        static Shot of(int w, int h, SkyLight.View v, double scale, boolean eye, double pxScale) {
            return eye ? new Shot(w, h, v, scale, SkyLight.EYE_CELL_DEG2 / (pxScale * pxScale), Math.toRadians(Math.sqrt(SkyLight.EYE_CELL_DEG2)), SkyLight.EYE_SATURATION)
                    : new Shot(w, h, v, scale, 0, 0, 1);
        }
    }

    /**
     * The place the sky is seen from, outside the Solar System (pc): see {@link SkyLight#render}'s
     * other form. {@code near} are the stars worked out on the CPU, the bright and the near ones;
     * {@code without} the Tycho-2 stars left out, by number, in order.
     */
    record Away(double[] at, float[] distances, StarSpace.Points[] near, int[] without, double body) { }

    private final int diffuse, spread, points, quads, milky, gridTex, gridFbo;
    final int noise;
    private final int[] buf = new int[4];                         // the faint stars, the grid's nodes, the picture's corners, the distances
    private final int faint;                                      // Tycho-2 stars loaded, brightest first
    private final double faintest;                                // light of the brightest of them (V = 10 stars)
    private final float pointMost;
    private boolean placed;                                       // the distances are loaded
    private int w, h, gw, gh;                                      // the picture, and the Milky Way's grid of nodes

    SkyGpu(GL2 gl) {
        diffuse = MoonTerrainRenderer.program(gl, DIFFUSE_V, DIFFUSE_F, "aNode");
        spread = MoonTerrainRenderer.program(gl, PLAIN_V, SPREAD_F, "aCorner");
        points = MoonTerrainRenderer.program(gl, POINT_V, POINT_F, "aDir", "aFlux", "aFar");
        quads = MoonTerrainRenderer.program(gl, QUAD_V, POINT_F, "aCorner", "aAt", "aLight");
        gl.glGenBuffers(4, buf, 0);
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[2]);
        gl.glBufferData(GL.GL_ARRAY_BUFFER, 32, FloatBuffer.wrap(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}), GL.GL_STATIC_DRAW);
        float[] size = new float[2];
        gl.glGetFloatv(GL.GL_ALIASED_POINT_SIZE_RANGE, size, 0);
        pointMost = size[1];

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
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[0]);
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
        gridTex = texture(gl, GL.GL_LINEAR, GL.GL_LINEAR, GL.GL_CLAMP_TO_EDGE);
        int[] o = new int[1];
        gl.glGenFramebuffers(1, o, 0);
        gridFbo = o[0];
        check(gl, "the sky's maps");
    }

    static int texture(GL2 gl, int min, int mag, int wrap) {
        int[] t = new int[1];
        gl.glGenTextures(1, t, 0);
        gl.glBindTexture(GL.GL_TEXTURE_2D, t[0]);
        gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MIN_FILTER, min);
        gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MAG_FILTER, mag);
        gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_S, wrap);
        gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_T, GL.GL_CLAMP_TO_EDGE);
        return t[0];
    }

    static void check(GL2 gl, String what) {
        int e = gl.glGetError();
        if (e != 0) throw new IllegalStateException("GL error " + e + " in " + what);
    }

    static void complete(GL2 gl) {
        int s = gl.glCheckFramebufferStatus(GL.GL_FRAMEBUFFER);
        if (s != GL.GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("framebuffer " + s);
    }

    /** Get ready for pictures of w × h pixels: the display's noise and the Milky Way's grid. */
    void size(GL2 gl, int w, int h) {
        if (w == this.w && h == this.h) return;
        // The display's rounding noise for every pixel: repeated in tiles it would show as stripes.
        IntBuffer bits = Buffers.newDirectIntBuffer(w * h);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) bits.put(SkyLight.noise(x, y));
        gl.glBindTexture(GL.GL_TEXTURE_2D, noise);
        gl.glTexImage2D(GL.GL_TEXTURE_2D, 0, GL.GL_RGB10_A2, w, h, 0, GL.GL_RGBA, GL2.GL_UNSIGNED_INT_2_10_10_10_REV, bits.flip());
        // The Milky Way's grid: a node every few pixels, each a texel of a small texture.
        gw = (w + STEP - 1) / STEP + 1; gh = (h + STEP - 1) / STEP + 1;
        FloatBuffer v = Buffers.newDirectFloatBuffer(gw * gh * 2);
        for (int j = 0; j < gh; j++) for (int i = 0; i < gw; i++) v.put(i).put(j);
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[1]);
        gl.glBufferData(GL.GL_ARRAY_BUFFER, v.position() * 4L, v.flip(), GL.GL_STATIC_DRAW);
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, 0);
        gl.glBindTexture(GL.GL_TEXTURE_2D, gridTex);
        gl.glTexImage2D(GL.GL_TEXTURE_2D, 0, GL.GL_RGBA16F, gw, gh, 0, GL.GL_RGBA, GL.GL_FLOAT, null);
        gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, gridFbo);
        gl.glFramebufferTexture2D(GL.GL_FRAMEBUFFER, GL.GL_COLOR_ATTACHMENT0, GL.GL_TEXTURE_2D, gridTex, 0);
        complete(gl);
        this.w = w; this.h = h;
        check(gl, "a picture of " + w + " x " + h);
    }

    /** Add the Milky Way's light to framebuffer {@code to}, which is left bound. */
    void milkyWay(GL2 gl, Shot s, int to) {
        if (s.scale * SkyLight.SMAX <= 2e-5) return;
        gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, gridFbo);
        gl.glViewport(0, 0, gw, gh);
        gl.glDisable(GL.GL_BLEND);
        gl.glUseProgram(diffuse);
        unit(gl, diffuse, "uMap", 0, milky);
        camera(gl, diffuse, s);
        double texel = Math.PI / 2048;
        gl.glUniform2f(at(gl, diffuse, "uGrid"), gw, gh);
        gl.glUniform3f(at(gl, diffuse, "uFoot"), (float) (STEP / s.view.f() / texel), (float) (s.foot / texel), (float) s.colour);
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[1]);
        gl.glEnableVertexAttribArray(0);
        gl.glVertexAttribPointer(0, 2, GL.GL_FLOAT, false, 0, 0);
        gl.glDrawArrays(GL.GL_POINTS, 0, gw * gh);
        gl.glDisableVertexAttribArray(0);

        gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, to);
        gl.glViewport(0, 0, w, h);
        gl.glEnable(GL.GL_BLEND);
        gl.glUseProgram(spread);
        unit(gl, spread, "uGridLight", 0, gridTex);
        gl.glUniform2f(at(gl, spread, "uGrid"), gw, gh);
        rectangle(gl);
    }

    private void rectangle(GL2 gl) {
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[2]);
        gl.glEnableVertexAttribArray(0);
        gl.glVertexAttribPointer(0, 2, GL.GL_FLOAT, false, 0, 0);
        gl.glDrawArrays(GL.GL_TRIANGLE_STRIP, 0, 4);
        gl.glDisableVertexAttribArray(0);
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, 0);
    }

    /**
     * The stars; none whose place is where {@code land}, a picture the other way up, has alpha over a half (0: no land).
     *
     * @param years the date, for the bright stars, in Julian years from J2000
     * @param away  where the stars are seen from, or null for the Solar System
     * @param more  other points: directions in the camera's axes, and light; 6 numbers each
     */
    void stars(GL2 gl, Shot s, double years, Away away, int land, double[] more) {
        double F = s.view.f();
        // A pixel's solid angle is least at the picture's corners: the most light a star can give there.
        double corner = Math.pow(1 + ((double) w * w + (double) h * h) / (4 * F * F), 1.5), most = s.cell > 0 ? s.scale / s.cell : s.scale * F * F * corner / DEG2_PER_SR;
        double v = 10 + 2.5 * Math.log10(most * 3 / SkyLight.MIN_ENERGY);     // (no channel is 3 times the whole)
        int n = faint == 0 || away == null && faintest * most * 3 < SkyLight.MIN_ENERGY ? 0 : away != null ? faint : SkyLight.get().tychoCountTo(v);
        if (n > 0) {
            gl.glUseProgram(points);
            camera(gl, points, s);
            gl.glUniform1f(at(gl, points, "uMost"), pointMost);
            gl.glUniform1f(at(gl, points, "uCell"), (float) s.cell);
            unit(gl, points, "uLand", 0, land);
            gl.glUniform1f(at(gl, points, "uBody"), away == null ? 0 : (float) away.body);
            gl.glEnable(GL2.GL_VERTEX_PROGRAM_POINT_SIZE);
            if (away != null) {
                gl.glUniform3f(at(gl, points, "uFrom"), (float) away.at[0], (float) away.at[1], (float) away.at[2]);
                gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[3]);
                if (!placed) gl.glBufferData(GL.GL_ARRAY_BUFFER, faint * 4L, FloatBuffer.wrap(away.distances, 0, faint), GL.GL_STATIC_DRAW);
                placed = true;
                gl.glEnableVertexAttribArray(2);
                gl.glVertexAttribPointer(2, 1, GL.GL_FLOAT, false, 4, 0);
            } else gl.glVertexAttrib1f(2, 0);
            gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[0]);
            for (int k = 0; k < 2; k++) {
                gl.glEnableVertexAttribArray(k);
                gl.glVertexAttribPointer(k, 3, GL.GL_FLOAT, false, 24, 12L * k);
            }
            int from = 0;
            if (away != null) for (int i : away.without) if (i >= from && i < n) { gl.glDrawArrays(GL.GL_POINTS, from, i - from); from = i + 1; }
            if (from < n) gl.glDrawArrays(GL.GL_POINTS, from, n - from);
            for (int k = 0; k < 3; k++) gl.glDisableVertexAttribArray(k);
            gl.glDisable(GL2.GL_VERTEX_PROGRAM_POINT_SIZE);
        }

        // The bright stars and the like, whose halos can be wider than a point may be.
        StarSpace.Points[] near = away != null ? away.near : new StarSpace.Points[]{SkyLight.get() == null ? new StarSpace.Points(0) : SkyLight.get().bright(StarCatalog.get(), years)};
        int count = more.length / 6;
        for (StarSpace.Points p : near) count += p.n;
        if (list == null || list.capacity() < count * 6 * 7) list = Buffers.newDirectFloatBuffer(Math.max(1, count) * 6 * 7);
        FloatBuffer b = list.clear();
        double[] m = s.view.rot();
        int reach = away != null ? FAR_HALO : MOST_HALO;
        for (StarSpace.Points p : near)
            for (int i = 0; i < p.n; i++) {
                double x = p.x[i], y = p.y[i], z = p.z[i];
                quad(b, s, m[0] * x + m[1] * y + m[2] * z, m[3] * x + m[4] * y + m[5] * z, m[6] * x + m[7] * y + m[8] * z, p.r[i], p.g[i], p.b[i], reach);
            }
        for (int i = 0; i < more.length; i += 6) quad(b, s, more[i], more[i + 1], more[i + 2], more[i + 3], more[i + 4], more[i + 5], reach);
        count = b.position() / 7;
        if (count > 0) {
            gl.glUseProgram(quads);
            gl.glUniform2f(at(gl, quads, "uSize"), w, h);
            unit(gl, quads, "uLand", 0, land);
            gl.glBindBuffer(GL.GL_ARRAY_BUFFER, 0);
            for (int k = 0; k < 3; k++) gl.glEnableVertexAttribArray(k);
            gl.glVertexAttribPointer(0, 2, GL.GL_FLOAT, false, 28, b.duplicate().position(0));
            gl.glVertexAttribPointer(1, 2, GL.GL_FLOAT, false, 28, b.duplicate().position(2));
            gl.glVertexAttribPointer(2, 3, GL.GL_FLOAT, false, 28, b.duplicate().position(4));
            gl.glDrawArrays(GL.GL_TRIANGLES, 0, count);
            for (int k = 0; k < 3; k++) gl.glDisableVertexAttribArray(k);
        }
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, 0);
    }

    private FloatBuffer list;

    /** The point toward {@code (cx, cy, cz)} in the camera's axes, as two triangles: corner, centre, light. */
    private void quad(FloatBuffer b, Shot s, double cx, double cy, double cz, double r, double g, double bl, int most) {
        if (cz > -1e-3) return;
        double F = s.view.f(), x = s.view.cx() + F * cx / -cz, y = s.view.cy() + F * cy / -cz;
        double k = s.cell > 0 ? s.scale / s.cell : s.scale * F * F / (-cz * cz * cz * DEG2_PER_SR);
        double e = k * Math.max(r, Math.max(g, bl));
        if (e < SkyLight.MIN_ENERGY) return;
        double reach = Math.min(most + 1, Math.max(5, SkyLight.haloReach(e, 0) + 1));
        if (x + reach < 0 || y + reach < 0 || x - reach > w || y - reach > h) return;
        for (int i = 0; i < 6; i++) {
            int sx = i == 1 || i == 3 || i == 4 ? 1 : -1, sy = i == 2 || i == 4 || i == 5 ? 1 : -1;
            b.put((float) (x + sx * reach)).put((float) (y + sy * reach)).put((float) x).put((float) y).put((float) (k * r)).put((float) (k * g)).put((float) (k * bl));
        }
    }

    // ------------------------------------------------------------------ a whole picture

    private int encode, skyTex, outTex, skyFbo, outFbo, noLand, pack, packed;
    private int pw, ph;

    int milky() { return milky; }
    /** The buffer of Tycho-2 stars, brightest first: direction and light, 6 floats each. */
    int tycho() { return buf[0]; }
    float pointMost() { return pointMost; }

    /**
     * Draw all of {@code s} encoded for display ({@link SkyLight#draw}) and set off its reading back,
     * without waiting for either: {@link #take} does.
     */
    void picture(GL2 gl, Shot s, double years, Away away) {
        size(gl, s.w, s.h);
        target(gl, s.w, s.h);
        if (encode == 0) {
            encode = MoonTerrainRenderer.program(gl, PLAIN_V, ENCODE_F, "aCorner");
            noLand = texture(gl, GL.GL_NEAREST, GL.GL_NEAREST, GL.GL_CLAMP_TO_EDGE);
            gl.glTexImage2D(GL.GL_TEXTURE_2D, 0, GL.GL_RGBA8, 1, 1, 0, GL.GL_RGBA, GL.GL_UNSIGNED_BYTE, Buffers.newDirectByteBuffer(4));
        }
        gl.glDisable(GL.GL_DEPTH_TEST);
        gl.glDisable(GL.GL_SCISSOR_TEST);
        gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, skyFbo);
        gl.glViewport(0, 0, w, h);
        gl.glClearColor(0, 0, 0, 0);
        gl.glClear(GL.GL_COLOR_BUFFER_BIT);
        gl.glEnable(GL.GL_BLEND);
        gl.glBlendFunc(GL.GL_ONE, GL.GL_ONE);
        milkyWay(gl, s, skyFbo);
        stars(gl, s, years, away, noLand, new double[0]);
        gl.glDisable(GL.GL_BLEND);
        show(gl, encode, p -> unit(gl, p, "uSky", 1, skyTex));
    }

    /** Make the picture's textures, of w × h pixels. */
    void target(GL2 gl, int w, int h) {
        if (skyFbo == 0) {
            int[] n = new int[2];
            gl.glGenFramebuffers(2, n, 0); skyFbo = n[0]; outFbo = n[1];
            gl.glGenBuffers(1, n, 0); pack = n[0];
            skyTex = texture(gl, GL.GL_NEAREST, GL.GL_NEAREST, GL.GL_CLAMP_TO_EDGE);
            outTex = texture(gl, GL.GL_NEAREST, GL.GL_NEAREST, GL.GL_CLAMP_TO_EDGE);
        }
        if (w == pw && h == ph) return;
        for (int i = 0; i < 2; i++) {
            gl.glBindTexture(GL.GL_TEXTURE_2D, i == 0 ? skyTex : outTex);
            gl.glTexImage2D(GL.GL_TEXTURE_2D, 0, i == 0 ? GL.GL_RGBA16F : GL.GL_RGBA8, w, h, 0, GL.GL_RGBA, i == 0 ? GL.GL_FLOAT : GL.GL_UNSIGNED_BYTE, null);
            gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, i == 0 ? skyFbo : outFbo);
            gl.glFramebufferTexture2D(GL.GL_FRAMEBUFFER, GL.GL_COLOR_ATTACHMENT0, GL.GL_TEXTURE_2D, i == 0 ? skyTex : outTex, 0);
            complete(gl);
        }
        pw = w; ph = h;
    }

    /** Draw the picture with {@code program}, given the display's noise and what {@code inputs} binds (from unit 1), and set off its reading back. */
    void show(GL2 gl, int program, java.util.function.IntConsumer inputs) {
        gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, outFbo);
        gl.glViewport(0, 0, w, h);
        gl.glUseProgram(program);
        unit(gl, program, "uNoise", 0, noise);
        inputs.accept(program);
        gl.glUniform2f(at(gl, program, "uSize"), w, h);
        rectangle(gl);
        gl.glUseProgram(0);
        gl.glActiveTexture(GL.GL_TEXTURE0);
        gl.glPixelStorei(GL.GL_PACK_ALIGNMENT, 4);
        gl.glBindBuffer(GL2.GL_PIXEL_PACK_BUFFER, pack);
        if (packed != w * h) gl.glBufferData(GL2.GL_PIXEL_PACK_BUFFER, w * h * 4L, null, GL2.GL_STREAM_READ);
        packed = w * h;
        gl.glReadPixels(0, 0, w, h, GL2.GL_BGRA, GL2.GL_UNSIGNED_INT_8_8_8_8_REV, 0);
        gl.glBindBuffer(GL2.GL_PIXEL_PACK_BUFFER, 0);
        check(gl, "the sky");
    }

    /** Wait for the last {@link #picture} and copy it into {@code out} (packed RGB). */
    void take(GL2 gl, int[] out) {
        gl.glBindBuffer(GL2.GL_PIXEL_PACK_BUFFER, pack);
        java.nio.ByteBuffer m = gl.glMapBuffer(GL2.GL_PIXEL_PACK_BUFFER, GL2.GL_READ_ONLY);
        if (m != null) {
            IntBuffer px = m.order(java.nio.ByteOrder.nativeOrder()).asIntBuffer();
            int w = pw;
            SolarSystemSimulation.parallelRows(0, ph, w, (y0, y1) -> px.get(y0 * w, out, y0 * w, (y1 - y0) * w));
            gl.glUnmapBuffer(GL2.GL_PIXEL_PACK_BUFFER);
        }
        gl.glBindBuffer(GL2.GL_PIXEL_PACK_BUFFER, 0);
        if (m == null) throw new IllegalStateException("could not map the sky's read-back buffer");
    }

    private void camera(GL2 gl, int p, Shot s) {
        double[] rot = s.view.rot();
        gl.glUniform3f(at(gl, p, "uF"), (float) s.view.f(), (float) s.view.cx(), (float) s.view.cy());
        gl.glUniform2f(at(gl, p, "uSize"), w, h);
        gl.glUniform1f(at(gl, p, "uScale"), (float) s.scale);
        for (int j = 0; j < 3; j++) gl.glUniform3f(at(gl, p, "uR" + j), (float) rot[3 * j], (float) rot[3 * j + 1], (float) rot[3 * j + 2]);
    }

    static int at(GL2 gl, int p, String name) { return gl.glGetUniformLocation(p, name); }

    static void unit(GL2 gl, int p, String name, int unit, int texture) {
        gl.glActiveTexture(GL.GL_TEXTURE0 + unit);
        gl.glBindTexture(GL.GL_TEXTURE_2D, texture);
        gl.glUniform1i(at(gl, p, name), unit);
    }

    // ------------------------------------------------------------------ shaders (GLSL 1.20)

    private static final String TO_CLIP = "vec4 clip(vec2 p){ return vec4(2.0*p/uSize - 1.0, 0.0, 1.0); }\n";

    static final String PLAIN_V = "#version 120\nattribute vec2 aCorner;\nvoid main(){ gl_Position = vec4(aCorner, 0.0, 1.0); }\n";

    /** {@link SkyLight}'s diffuse light at the nodes of a grid, a texel each; its map is looked up here, where any level can be asked for. */
    private static final String DIFFUSE_V = """
            #version 120
            attribute vec2 aNode;
            uniform vec2 uGrid;
            uniform vec3 uF, uR0, uR1, uR2;           // focal length and centre; equatorial to camera axes
            uniform vec3 uFoot;                       // in the map's finest texels: a cell's width at the centre, the least; colour left
            uniform float uScale;
            uniform sampler2D uMap;
            varying vec3 vLight;
            void main(){
              vec2 c = (aNode*%s - uF.yz)/uF.x;
              float n2 = dot(c, c) + 1.0;
              vec3 e = uR0*c.x + uR1*c.y - uR2;
              vec2 q = vec2(0.5 - atan(e.y, e.x)/6.28318531, 0.5 - atan(e.z, length(e.xy))/3.14159265);
              vec3 s = texture2DLod(uMap, q, max(0.0, log2(max(uFoot.y, uFoot.x/n2)))).rgb;
              vLight = mix(vec3(dot(s, vec3(0.2126, 0.7152, 0.0722))), s, uFoot.z)*uScale;
              gl_Position = vec4(2.0*(aNode + 0.5)/uGrid - 1.0, 0.0, 1.0);
            }
            """.formatted(num(STEP));
    private static final String DIFFUSE_F = "#version 120\nvarying vec3 vLight;\nvoid main(){ gl_FragColor = vec4(vLight, 0.0); }\n";
    /** Between the nodes it runs straight across and down, as {@link SkyLight}'s does (two triangles a cell would show their diagonal). */
    private static final String SPREAD_F = """
            #version 120
            uniform sampler2D uGridLight;
            uniform vec2 uGrid;
            void main(){ gl_FragColor = vec4(texture2D(uGridLight, ((gl_FragCoord.xy - 0.5)/%s + 0.5)/uGrid).rgb, 0.0); }
            """.formatted(num(STEP));

    private static final String BEHIND = """
            uniform sampler2D uLand;
            bool behind(vec2 p){
              vec2 q = p/uSize;
              return all(greaterThan(q, vec2(0.0))) && all(lessThan(q, vec2(1.0))) && texture2DLod(uLand, vec2(q.x, 1.0 - q.y), 0.0).a > 0.5;
            }
            """;

    /** A star; seen from {@code uFrom} if its distance is known ({@link StarSpace#seen}, {@link StarSpace#hold}). */
    private static final String POINT_V = "#version 120\nuniform vec2 uSize;\n" + TO_CLIP + BEHIND + """
            attribute vec3 aDir, aFlux;
            attribute float aFar;
            uniform vec3 uF, uR0, uR1, uR2, uFrom;
            uniform float uScale, uMost, uCell, uBody;
            varying vec2 vAt;
            varying vec3 vLight;
            void main(){
              vec3 dir = aDir, flux = aFlux;
              if (uBody > 0.0){
                if (aFar > 0.0){
                  vec3 p = aDir*aFar - uFrom;
                  float r = length(p), q = aFar/max(r, %5$s);
                  if (r > 0.0) dir = p/r;
                  flux *= q*q;
                }
                float l = dot(flux, vec3(0.2126, 0.7152, 0.0722));
                if (l > %6$s) flux *= max(%6$s, l*uBody)/l;
              }
              float z = -dot(uR2, dir);
              gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
              gl_PointSize = 1.0;
              vAt = vec2(0.0); vLight = vec3(0.0);
              if (z < 1e-3) return;
              vAt = uF.yz + uF.x*vec2(dot(uR0, dir), dot(uR1, dir))/z;
              vLight = flux*(uCell > 0.0 ? uScale/uCell : uScale*uF.x*uF.x/(z*z*z*%1$s));
              float e = max(vLight.r, max(vLight.g, vLight.b));
              if (e < %2$s || behind(vAt)) return;
              float k = e*%3$s;
              float reach = k < 1.0 ? 4.0 : max(4.0, %4$s*sqrt(max(0.0, pow(k, 2.0/3.0) - 1.0)) + 1.0);
              gl_PointSize = min(uMost, 2.0*reach + 1.0);
              gl_Position = clip(vAt);
            }
            """.formatted(num(DEG2_PER_SR), num(SkyLight.MIN_ENERGY), num(peak() / SkyLight.HALO_FLOOR), num(SkyLight.HALO_R0), num(1 / StarSpace.AU), num(StarSpace.HOLD));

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

    /** {@link LinearLight}'s tone curve and sRGB of c, then rounded with noise as {@link SkyLight#encode}. */
    static final String TO_DISPLAY = """
            vec3 display(vec3 c, vec3 noise){
              c = mix(c, 0.9 + 0.1*(1.0 - exp(-max(c - 0.9, 0.0)*10.0)), step(0.9, c));
              c = mix(12.92*c, 1.055*pow(max(c, 1e-9), vec3(1.0/2.4)) - 0.055, step(0.0031308, c));
              return min(floor(255.0*c + noise*(1023.0/1024.0)), 255.0)/255.0;
            }
            """;

    private static final String ENCODE_F = "#version 120\n" + TO_DISPLAY + """
            uniform sampler2D uSky, uNoise;
            uniform vec2 uSize;
            void main(){
              vec2 p = gl_FragCoord.xy/uSize;
              // (a star too bright for the half floats is infinite there: it is white all the same)
              gl_FragColor = vec4(display(min(texture2D(uSky, p).rgb, 100.0), texture2D(uNoise, p).rgb), 1.0);
            }
            """;

    /** The halo's peak per unit of a star's light (a pixel). */
    static double peak() { return SkyLight.HALO * 0.5 / (Math.PI * SkyLight.HALO_R0 * SkyLight.HALO_R0); }
    static String num(double x) { return Double.toString(x).replace('E', 'e'); }
}
