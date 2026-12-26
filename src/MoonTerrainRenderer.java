import com.jogamp.common.nio.Buffers;
import com.jogamp.opengl.GL;
import com.jogamp.opengl.GL2;
import com.jogamp.opengl.GLCapabilities;
import com.jogamp.opengl.GLDrawableFactory;
import com.jogamp.opengl.GLOffscreenAutoDrawable;
import com.jogamp.opengl.GLProfile;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/**
 * Draws a {@link MoonTerrain} as seen by someone standing on it, on the GPU.
 *
 * <p>The mesh is a fan about the eye: a column of vertices every pixel or two across the view, its
 * rings {@code RINGS} steps outward from the feet to the edge of the ground, each step the same
 * share of the distance. So a hill 20 km off gets as many vertices per pixel as the ground close by,
 * and the skyline is followed pixel by pixel. The vertex shader looks the heights up (the same
 * spline as {@link MoonTerrain#height}) and bends the ground away with the Moon's curve; the
 * slopes are worked out again at each pixel.</p>
 *
 * <p>The light is the simulation's own ({@link MoonLight}): the Sun's, as much of its disc as
 * clears the ground toward it ({@link MoonHorizon} for the hills, and a look along the nearest
 * ground at each pixel), and Earth's, which nothing hides (it stands far above these hills). The
 * ground has the Moon map's colour and the lunar photometry of {@link LinearLight}. Light
 * scattered from one slope to another is left out. {@link MoonSkyRenderer} puts the sky behind it.</p>
 */
final class MoonTerrainRenderer {
    /** Rings of the fan, and the first one's distance from the eye's foot (m). */
    private static final int RINGS = 1100;
    private static final double NEAR = 0.25;
    /** How far (rad) the horizon at a pixel may be from the maps' own at the nodes round it, at most: nearer calls are looked at closely. */
    private static final double DOUBT = Math.toRadians(1.5);

    /**
     * A view: the eye's place (metres east and north of the site) and its height above the ground
     * there; where it looks (azimuth from north through east, and up from the level); the
     * vertical field of view, all in degrees; the light, and the exposure that multiplies it.
     */
    record View(double east, double north, double eye, double az, double up, double fov, MoonLight light, double exposure) { }

    private final MoonTerrain ground;
    private final GLOffscreenAutoDrawable drawable;
    private int prog, vbo, ibo, columns, indices, fbo, colour, depth, fboW, fboH, phaseTex, albedoTex;
    private final int[] tex, shade, shadeAll;
    private MoonHorizon horizon;
    private MoonSkyRenderer sky;
    /**
     * What to draw, for checks: 0 the ground; 1 the share of the Sun's light that reaches it, 0 to
     * 255; 2 its distance along the ground, as 24-bit parts of {@link MoonTerrain#REACH}; 3 the
     * ground in linear light, no more than the display's brightest.
     */
    int show;
    /** Whether to look along the ground toward the Sun at every pixel, needed or not: for checks. */
    boolean everywhere;
    /** Whether new renderers may read heights four at a time: for checks. */
    static boolean gather = true;
    /** The GPU's name, and the last frame's time on it (ms, waited for). */
    String gpu;
    double lastMs;

    private float[] albedo;                               // the ground's colours, as loaded
    private java.util.concurrent.Future<float[]> colours;

    /** The colours of the ground around a place, as a renderer needs them. */
    static float[] colours(double latDeg, double lonDeg) { return MoonLight.reflectance(latDeg, lonDeg, ALBEDO_N, MoonTerrain.REACH); }

    MoonTerrainRenderer(MoonTerrain ground) { this(ground, null); }

    /** In place of {@code lost}, whose GPU context is gone (or null): what it had worked out is used again. */
    MoonTerrainRenderer(MoonTerrain ground, MoonTerrainRenderer lost) {
        this(ground, lost == null ? null : java.util.concurrent.CompletableFuture.completedFuture(lost.albedo), lost == null ? null : lost.horizon);
    }

    /** With the ground's colours ({@link #colours}) being worked out elsewhere, and horizon maps to begin with; either may be null. */
    MoonTerrainRenderer(MoonTerrain ground, java.util.concurrent.Future<float[]> colours, MoonHorizon horizon) {
        this.ground = ground;
        this.colours = colours;
        coming = horizon;
        tex = new int[ground.levels.length];
        shade = new int[tex.length];
        shadeAll = new int[tex.length];
        GLProfile glp = GLProfile.get(GLProfile.GL2);
        GLCapabilities caps = new GLCapabilities(glp);
        caps.setOnscreen(false);
        caps.setFBO(true);
        caps.setDoubleBuffered(false);
        caps.setDepthBits(0);
        drawable = GLDrawableFactory.getFactory(glp).createOffscreenAutoDrawable(null, caps, null, 16, 16);
        try {
            drawable.display();
            run(this::init);
        } catch (RuntimeException e) {
            dispose();
            throw e;
        }
    }

    void dispose() {
        try { drawable.destroy(); } catch (RuntimeException ignored) { }       // its context may be gone
    }

    private void run(java.util.function.Consumer<GL2> work) {
        Throwable[] failed = new Throwable[1];
        drawable.invoke(true, d -> {
            try { work.accept(d.getGL().getGL2()); } catch (Throwable t) { failed[0] = t; }
            return true;
        });
        if (failed[0] != null) throw new IllegalStateException(failed[0]);
    }

    private void init(GL2 gl) {
        gpu = gl.glGetString(GL.GL_RENDERER);
        // Sixteen heights in four looks, where the card can.
        String four = gather && gl.isExtensionAvailable("GL_ARB_texture_gather") ? "#version 120\n#extension GL_ARB_texture_gather : enable\n#define GATHER\n" : "#version 120\n";
        prog = program(gl, four + VERTEX, four + FRAGMENT, "aFan");
        gl.glPixelStorei(GL.GL_UNPACK_ALIGNMENT, 4);
        for (int i = 0; i < tex.length; i++) {
            MoonTerrain.Level l = ground.levels[i];
            tex[i] = floatTexture(gl, 0, l.n(), l.n(), 1, l.c());
        }
        float[] phase = new float[181];
        for (int g = 0; g <= 180; g++) phase[g] = (float) LinearLight.regolithPhase(Math.toRadians(g));
        phaseTex = floatTexture(gl, 0, 181, 1, 1, phase);
        try {
            albedo = colours != null ? colours.get() : colours(ground.latDeg, ground.lonDeg);
        } catch (InterruptedException | java.util.concurrent.ExecutionException e) {
            throw new IllegalStateException(e);
        }
        colours = null;
        albedoTex = floatTexture(gl, 0, ALBEDO_N, ALBEDO_N, 3, albedo);
        int[] b = new int[2];
        gl.glGenBuffers(2, b, 0);
        vbo = b[0]; ibo = b[1];
    }

    private static final int ALBEDO_N = 257;

    /** Load {@code a} ({@code w × h}, 1 or 3 channels) into texture {@code id}, or a new one if 0. */
    private static int floatTexture(GL2 gl, int id, int w, int h, int channels, float[] a) {
        int[] t = {id};
        if (id == 0) gl.glGenTextures(1, t, 0);
        gl.glBindTexture(GL.GL_TEXTURE_2D, t[0]);
        for (int p : new int[]{GL.GL_TEXTURE_MIN_FILTER, GL.GL_TEXTURE_MAG_FILTER}) gl.glTexParameteri(GL.GL_TEXTURE_2D, p, GL.GL_LINEAR);
        for (int p : new int[]{GL.GL_TEXTURE_WRAP_S, GL.GL_TEXTURE_WRAP_T}) gl.glTexParameteri(GL.GL_TEXTURE_2D, p, GL.GL_CLAMP_TO_EDGE);
        gl.glTexImage2D(GL.GL_TEXTURE_2D, 0, channels == 1 ? GL2.GL_LUMINANCE32F : GL.GL_RGB32F, w, h, 0,
                channels == 1 ? GL.GL_LUMINANCE : GL.GL_RGB, GL.GL_FLOAT, FloatBuffer.wrap(a));
        int e = gl.glGetError();
        if (e != 0) throw new IllegalStateException("GL error " + e + " loading a " + w + " x " + h + " grid");
        return t[0];
    }

    /** The fan's vertices: (column 0..1, ring number), ring by ring outward, so near ground is drawn first. */
    private void mesh(GL2 gl, int cols) {
        if (cols == columns) return;
        columns = cols;
        FloatBuffer v = Buffers.newDirectFloatBuffer((cols + 1) * (RINGS + 1) * 2);
        for (int j = 0; j <= RINGS; j++) for (int i = 0; i <= cols; i++) v.put(i / (float) cols).put(j);
        IntBuffer q = Buffers.newDirectIntBuffer(cols * RINGS * 6);
        for (int j = 0; j < RINGS; j++)
            for (int i = 0; i < cols; i++) {
                int a = j * (cols + 1) + i, b = a + cols + 1;
                q.put(a).put(a + 1).put(b).put(b).put(a + 1).put(b + 1);
            }
        indices = q.position();
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, vbo);
        gl.glBufferData(GL.GL_ARRAY_BUFFER, v.position() * 4L, v.flip(), GL.GL_STATIC_DRAW);
        gl.glBindBuffer(GL.GL_ELEMENT_ARRAY_BUFFER, ibo);
        gl.glBufferData(GL.GL_ELEMENT_ARRAY_BUFFER, indices * 4L, q.flip(), GL.GL_STATIC_DRAW);
    }

    private void target(GL2 gl, int w, int h) {
        if (w == fboW && h == fboH) return;
        int[] n = new int[1];
        if (fbo == 0) {
            gl.glGenFramebuffers(1, n, 0); fbo = n[0];
            gl.glGenRenderbuffers(1, n, 0); colour = n[0];
            gl.glGenRenderbuffers(1, n, 0); depth = n[0];
        }
        gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, fbo);
        gl.glBindRenderbuffer(GL.GL_RENDERBUFFER, colour);
        gl.glRenderbufferStorage(GL.GL_RENDERBUFFER, GL.GL_RGBA8, w, h);
        gl.glFramebufferRenderbuffer(GL.GL_FRAMEBUFFER, GL.GL_COLOR_ATTACHMENT0, GL.GL_RENDERBUFFER, colour);
        gl.glBindRenderbuffer(GL.GL_RENDERBUFFER, depth);
        gl.glRenderbufferStorage(GL.GL_RENDERBUFFER, GL.GL_DEPTH_COMPONENT24, w, h);
        gl.glFramebufferRenderbuffer(GL.GL_FRAMEBUFFER, GL.GL_DEPTH_ATTACHMENT, GL.GL_RENDERBUFFER, depth);
        int s = gl.glCheckFramebufferStatus(GL.GL_FRAMEBUFFER);
        if (s != GL.GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("framebuffer " + s);
        fboW = w; fboH = h;
    }

    /** The last horizon maps' time to work out and load, or only to load if they came from another thread (ms). */
    double shadowMs;
    /**
     * Set to have new horizon maps worked out on another thread, the last ones serving until then
     * (all but the first): called there when they are ready to be drawn with. A Sun moving fast
     * gets drafts, and a full set once it slows.
     */
    Runnable shadowsReady;
    /** For maps made while the view runs: some of the cores, as a graphics chip that shares the processor's power slows when all are busy. */
    private static final java.util.concurrent.ForkJoinPool FEW = new java.util.concurrent.ForkJoinPool(Math.max(2, Runtime.getRuntime().availableProcessors() / 4));
    private volatile MoonHorizon coming;
    private volatile boolean working;

    /** Horizon maps toward this Sun, unless those loaded are within a twentieth of its disc of it. */
    private void shadows(GL2 gl, MoonLight l) {
        MoonHorizon next = coming;
        coming = null;
        long t0 = System.nanoTime();
        double az = l.sunAz();
        if (next == null) {
            double off = horizon == null ? Math.PI : Math.abs(Math.IEEEremainder(az - horizon.az, 2 * Math.PI));
            if (!(horizon != null && horizon.draft) && off * Math.tan(Math.abs(l.sunUp())) < l.sunRadius() / 20 && off < l.sunRadius() / 4) return;
            if (horizon != null && shadowsReady != null) {
                if (working || l.sunUp() < -0.1) return;                       // (at night there are none to draw)
                working = true;
                boolean draft = off > 2 * l.sunRadius();
                FEW.execute(() -> {
                    try { coming = new MoonHorizon(ground, az, draft); } finally { working = false; }
                    shadowsReady.run();
                });
                return;
            }
            next = new MoonHorizon(ground, az);
        }
        horizon = next;
        for (int i = 0; i < shade.length; i++) {
            MoonHorizon.Map m = horizon.maps[i];
            shade[i] = floatTexture(gl, shade[i], m.n(), m.n(), 1, m.a());
            shadeAll[i] = floatTexture(gl, shadeAll[i], m.n(), m.n(), 1, m.all());
        }
        gl.glFinish();
        shadowMs = (System.nanoTime() - t0) / 1e6;
    }

    /** The view, {@code w × h} pixels; alpha is 0 where there is sky. */
    BufferedImage draw(View v, int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        run(gl -> {
            mesh(gl, Math.max(64, w));
            target(gl, w, h);
            shadows(gl, v.light);
            gl.glFinish();
            long t0 = System.nanoTime();
            paint(gl, v, w, h, (double) w / h, fbo, show);
            gl.glFinish();
            lastMs = (System.nanoTime() - t0) / 1e6;
            int[] px = ((DataBufferInt) img.getRaster().getDataBuffer()).getData(), row = new int[w];
            gl.glPixelStorei(GL.GL_PACK_ALIGNMENT, 4);
            gl.glReadPixels(0, 0, w, h, GL2.GL_BGRA, GL2.GL_UNSIGNED_INT_8_8_8_8_REV, IntBuffer.wrap(px));
            for (int y = 0; y < h / 2; y++) {                                      // GL rows count up
                System.arraycopy(px, y * w, row, 0, w);
                System.arraycopy(px, (h - 1 - y) * w, px, y * w, w);
                System.arraycopy(row, 0, px, (h - 1 - y) * w, w);
            }
            int e = gl.glGetError();
            if (e != 0) throw new IllegalStateException("GL error " + e);
        });
        return img;
    }

    /**
     * The picture {@code f} describes, sky and all; it is good until the one after the next is drawn. {@link #lastMs} is then the time until it was
     * read back.
     */
    BufferedImage draw(MoonSky.Frame f) {
        BufferedImage img = spare;
        spare = last;
        if (img == null || img.getWidth() != f.w || img.getHeight() != f.h) img = new BufferedImage(f.w, f.h, BufferedImage.TYPE_INT_RGB);
        last = img;
        int[] out = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
        run(gl -> {
            if (sky == null) sky = new MoonSkyRenderer(gl);
            // Half a column a pixel: a fifth quicker with smoothed edges, and hardly to be told from one.
            int gw = Math.max(2, (int) Math.round(f.w * f.groundScale)), gh = Math.max(2, (int) Math.round(f.h * f.groundScale));
            mesh(gl, Math.max(64, gw / 2));
            shadows(gl, f.p.light);
            long t0 = System.nanoTime();
            sky.draw(gl, f, gw, gh, to -> paint(gl, f.view, gw, gh, (double) f.w / f.h, to, 3), out);
            lastMs = (System.nanoTime() - t0) / 1e6;
        });
        return img;
    }

    private BufferedImage last, spare;

    /** The light of the last picture with a sky: see {@link MoonSkyRenderer#metered}. */
    double[] metered() { return sky.metered; }

    private void paint(GL2 gl, View v, int w, int h, double aspect, int fbo, int show) {
        gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, fbo);
        gl.glViewport(0, 0, w, h);
        gl.glClearColor(0, 0, 0, 0);
        gl.glClearDepth(1);
        gl.glEnable(GL.GL_DEPTH_TEST);
        gl.glDepthFunc(GL.GL_LESS);
        gl.glDepthMask(true);
        gl.glDisable(GL.GL_BLEND);
        gl.glDisable(GL.GL_CULL_FACE);
        gl.glClear(GL.GL_COLOR_BUFFER_BIT | GL.GL_DEPTH_BUFFER_BIT);
        gl.glUseProgram(prog);

        double az = Math.toRadians(v.az), up = Math.toRadians(v.up), ty = Math.tan(Math.toRadians(v.fov) / 2), tx = ty * aspect;
        double[] f = {Math.sin(az) * Math.cos(up), Math.cos(az) * Math.cos(up), Math.sin(up)};
        double[] r = {Math.cos(az), -Math.sin(az), 0};
        double[] u = {-Math.sin(az) * Math.sin(up), -Math.cos(az) * Math.sin(up), Math.cos(up)};
        vec(gl, "uRight", r); vec(gl, "uUp", u); vec(gl, "uFwd", f);
        gl.glUniform2f(at(gl, "uTan"), (float) tx, (float) ty);

        // The fan covers the azimuths of the picture's corners; the whole circle if it holds the zenith or nadir.
        double span = 0;
        for (int sy = -1; sy <= 1; sy += 2) {
            double fwd = Math.cos(up) - sy * ty * Math.sin(up);
            span = Math.max(span, fwd <= 0 ? Math.PI : Math.atan2(tx, fwd));
        }
        span = Math.min(Math.PI, span * 1.02);
        gl.glUniform2f(at(gl, "uAz"), (float) (az - span), (float) (2 * span));
        gl.glUniform3f(at(gl, "uRing"), (float) NEAR, (float) (Math.log(MoonTerrain.REACH / NEAR) / RINGS), RINGS);
        gl.glUniform3f(at(gl, "uEye"), (float) v.east, (float) v.north,
                (float) (ground.height(v.east, v.north) - ground.base + v.eye));
        gl.glUniform1f(at(gl, "uBase"), (float) ground.base);
        MoonLight l = v.light;
        MoonSky.Camera level = new MoonSky.Camera(ground, v, w, h);           // the level tips as the eye goes round the Moon
        vec(gl, "uSun", level.level(l.sun()));
        gl.glUniform1f(at(gl, "uSunR"), (float) l.sunRadius());
        gl.glUniform1f(at(gl, "uSunE"), (float) (l.sunlight() * v.exposure));
        vec(gl, "uEarth", level.level(l.earth()));
        // In an eclipse the light bent round Earth comes from within a degree of its centre: it is lit as Earth's.
        double[] e = l.earthlight(), b = l.bent();
        vec(gl, "uEarthE", new double[]{(e[0] + b[0]) * v.exposure, (e[1] + b[1]) * v.exposure, (e[2] + b[2]) * v.exposure});
        gl.glUniform1i(at(gl, "uShow"), show);
        gl.glUniform1f(at(gl, "uDoubt"), everywhere ? 10 : (float) DOUBT);
        gl.glUniform2f(at(gl, "uToSun"), (float) Math.sin(horizon.az), (float) Math.cos(horizon.az));
        gl.glUniform2f(at(gl, "uAlbedoG"), ALBEDO_N, (float) MoonTerrain.REACH);
        for (int i = 0; i < tex.length; i++) {
            gl.glActiveTexture(GL.GL_TEXTURE0 + i);
            gl.glBindTexture(GL.GL_TEXTURE_2D, tex[i]);
            gl.glUniform1i(at(gl, "uH" + i), i);
            gl.glUniform2f(at(gl, "uG" + i), ground.levels[i].n(), (float) ground.levels[i].step());
        }
        for (int i = 0; i < shade.length; i++) {
            MoonHorizon.Map m = horizon.maps[i];
            unit(gl, "uS" + i, tex.length + i, shade[i]);
            unit(gl, "uA" + i, 2 * tex.length + 2 + i, shadeAll[i]);
            gl.glUniform3f(at(gl, "uM" + i), m.n(), (float) m.step(), (float) m.skip());
        }
        unit(gl, "uPhase", 2 * tex.length, phaseTex);
        unit(gl, "uAlbedo", 2 * tex.length + 1, albedoTex);

        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, vbo);
        gl.glBindBuffer(GL.GL_ELEMENT_ARRAY_BUFFER, ibo);
        gl.glEnableVertexAttribArray(0);
        gl.glVertexAttribPointer(0, 2, GL.GL_FLOAT, false, 0, 0);
        gl.glDrawElements(GL.GL_TRIANGLES, indices, GL.GL_UNSIGNED_INT, 0);
        gl.glDisableVertexAttribArray(0);
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, 0);
        gl.glBindBuffer(GL.GL_ELEMENT_ARRAY_BUFFER, 0);
        gl.glUseProgram(0);
        gl.glActiveTexture(GL.GL_TEXTURE0);
    }

    private void unit(GL2 gl, String name, int unit, int texture) {
        gl.glActiveTexture(GL.GL_TEXTURE0 + unit);
        gl.glBindTexture(GL.GL_TEXTURE_2D, texture);
        gl.glUniform1i(at(gl, name), unit);
    }

    private int at(GL2 gl, String name) { return gl.glGetUniformLocation(prog, name); }

    private void vec(GL2 gl, String name, double[] a) { gl.glUniform3f(at(gl, name), (float) a[0], (float) a[1], (float) a[2]); }

    /** A program with its attributes {@code names} at 0, 1, … */
    static int program(GL2 gl, String vs, String fs, String... names) {
        int p = gl.glCreateProgram();
        int[] ok = new int[1];
        byte[] log = new byte[4096];
        int[] len = new int[1];
        for (int k = 0; k < 2; k++) {
            int s = gl.glCreateShader(k == 0 ? GL2.GL_VERTEX_SHADER : GL2.GL_FRAGMENT_SHADER);
            gl.glShaderSource(s, 1, new String[]{k == 0 ? vs : fs}, null);
            gl.glCompileShader(s);
            gl.glGetShaderiv(s, GL2.GL_COMPILE_STATUS, ok, 0);
            if (ok[0] == 0) {
                gl.glGetShaderInfoLog(s, log.length, len, 0, log, 0);
                throw new IllegalStateException("Terrain shader: " + new String(log, 0, len[0]));
            }
            gl.glAttachShader(p, s);
        }
        for (int k = 0; k < names.length; k++) gl.glBindAttribLocation(p, k, names[k]);
        gl.glLinkProgram(p);
        gl.glGetProgramiv(p, GL2.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) {
            gl.glGetProgramInfoLog(p, log.length, len, 0, log, 0);
            throw new IllegalStateException("Terrain shader: " + new String(log, 0, len[0]));
        }
        return p;
    }

    // ------------------------------------------------------------------ shaders (GLSL 1.20)

    /** {@link MoonTerrain#height} and its slopes: (height − base, ∂/∂east, ∂/∂north). */
    private static final String GROUND = """
            uniform sampler2D uH0, uH1, uH2;
            uniform vec2 uG0, uG1, uG2;               // nodes a side, spacing (m)
            const float FEATHER = %s;
            vec4 weights(float f){ float g = 1.0 - f; return vec4(g*g*g, 4.0 - 6.0*f*f + 3.0*f*f*f, 4.0 - 6.0*g*g + 3.0*g*g*g, f*f*f)/6.0; }
            vec4 slopes(float f){ float g = 1.0 - f; return vec4(-g*g, -4.0*f + 3.0*f*f, 4.0*g - 3.0*g*g, f*f)*0.5; }
            vec3 spline(sampler2D t, vec2 g, vec2 p){
              float mid = floor((g.x - 1.0)*0.5);
              vec2 q = vec2(p.x, -p.y)/g.y + mid;
              vec2 i = clamp(floor(q), 1.0, g.x - 3.0), f = q - i;
              vec4 wx = weights(f.x), wy = weights(f.y), sx = slopes(f.x), sy = slopes(f.y);
              vec3 s = vec3(0.0);
              #ifdef GATHER
              // Each look has four nodes: (left, below), (right, below), (right, above), (left, above), rows counting down.
              vec4 nw = textureGather(t, i/g.x), ne = textureGather(t, (i + vec2(2.0, 0.0))/g.x);
              vec4 sw = textureGather(t, (i + vec2(0.0, 2.0))/g.x), se = textureGather(t, (i + 2.0)/g.x);
              vec4 r0 = vec4(nw.wz, ne.wz), r1 = vec4(nw.xy, ne.xy), r2 = vec4(sw.wz, se.wz), r3 = vec4(sw.xy, se.xy);
              vec4 a = vec4(dot(r0, wx), dot(r1, wx), dot(r2, wx), dot(r3, wx));
              s = vec3(dot(a, wy), dot(vec4(dot(r0, sx), dot(r1, sx), dot(r2, sx), dot(r3, sx)), wy), -dot(a, sy));
              #else
              for (int j = 0; j < 4; j++){
                vec4 c;
                float y = (i.y + float(j) - 0.5)/g.x;
                c.x = LOOK(t, vec2((i.x - 0.5)/g.x, y));
                c.y = LOOK(t, vec2((i.x + 0.5)/g.x, y));
                c.z = LOOK(t, vec2((i.x + 1.5)/g.x, y));
                c.w = LOOK(t, vec2((i.x + 2.5)/g.x, y));
                float a = dot(c, wx);
                s += vec3(a*wy[j], dot(c, sx)*wy[j], -a*sy[j]);
              }
              #endif
              return vec3(s.x, s.yz/g.y);
            }
            float share(vec2 g, vec2 p){
              float half_ = floor((g.x - 1.0)*0.5)*g.y;
              return smoothstep(0.0, 1.0, (1.0 - max(abs(p.x), abs(p.y))/half_)/FEATHER);
            }
            vec3 ground(vec2 p){
              float a = share(uG0, p), b = share(uG1, p);
              vec3 s = vec3(0.0);
              if (a > 0.0) s += a*spline(uH0, uG0, p);
              if (a < 1.0 && b > 0.0) s += (1.0 - a)*b*spline(uH1, uG1, p);
              if (a < 1.0 && b < 1.0) s += (1.0 - a)*(1.0 - b)*spline(uH2, uG2, p);
              return s;
            }
            """.formatted(Double.toString(MoonTerrain.FEATHER));

    private static final String VERTEX = "#define LOOK(t, p) texture2DLod(t, p, 0.0).r\n" + GROUND + """
            attribute vec2 aFan;                      // column 0..1, ring
            uniform vec2 uAz, uTan;                   // first azimuth, span; half-tangents of the view
            uniform vec3 uRing, uEye, uRight, uUp, uFwd;
            uniform float uBase;
            centroid varying vec3 vPos;                        // from the eye (m): east, north, up at the eye
            centroid varying vec2 vPlace;                      // metres east and north of the site
            centroid varying vec3 vAway;                       // the direction away from the eye, and the distance
            void main(){
              float az = uAz.x + aFan.x*uAz.y, d = uRing.x*exp(aFan.y*uRing.y);
              vec2 dir = vec2(sin(az), cos(az));
              vPlace = uEye.xy + d*dir;
              float h = ground(vPlace).x, th = d/1737400.0, s = sin(0.5*th);
              // The same as MoonTerrain.rise, arranged so that floats keep centimetres.
              float up = (h - uEye.z) - 2.0*s*s*(1737400.0 + uBase + h);
              vPos = vec3(dir*(1737400.0 + uBase + h)*sin(th), up);
              vAway = vec3(dir, d);
              float w = dot(vPos, uFwd);
              gl_Position = vec4(dot(vPos, uRight)/uTan.x, dot(vPos, uUp)/uTan.y, (2.0*aFan.y/uRing.z - 1.0)*w, w);
            }
            """;

    private static final String FRAGMENT = "#define LOOK(t, p) texture2D(t, p).r\n" + GROUND + """
            uniform vec3 uSun, uEarth, uEarthE;
            uniform float uSunR, uSunE;
            uniform vec2 uToSun, uAlbedoG;
            uniform vec3 uM0, uM1, uM2;               // horizon maps: nodes a side, spacing, ground left out (m)
            uniform sampler2D uS0, uS1, uS2, uA0, uA1, uA2, uPhase, uAlbedo;
            uniform int uShow;
            uniform float uDoubt;
            centroid varying vec3 vPos;
            centroid varying vec2 vPlace;
            centroid varying vec3 vAway;
            const float R = 1737400.0, PI = 3.14159265;

            // The spline's height alone, by four filtered looks instead of sixteen.
            float quick(sampler2D t, vec2 g, vec2 p){
              vec2 q = vec2(p.x, -p.y)/g.y + floor((g.x - 1.0)*0.5), i = floor(q), f = q - i;
              vec4 wx = weights(f.x), wy = weights(f.y);
              vec2 a = vec2(wx.x + wx.y, wy.x + wy.y), b = 1.0 - a;
              vec2 lo = (i - 0.5 + vec2(wx.y, wy.y)/a)/g.x, hi = (i + 1.5 + vec2(wx.w, wy.w)/b)/g.x;
              return a.y*(a.x*LOOK(t, lo) + b.x*LOOK(t, vec2(hi.x, lo.y))) + b.y*(a.x*LOOK(t, vec2(lo.x, hi.y)) + b.x*LOOK(t, hi));
            }
            // The steepest rise toward the Sun over the ground from one grid step away to `reach`.
            float nearby(sampler2D t, vec2 g, float h, float reach){
              float d = 0.8*g.y, grow = pow(1.1*reach/d, 1.0/23.0), top = -1.0;
              for (int k = 0; k < 24; k++){
                top = max(top, (quick(t, g, vPlace + d*uToSun) - h)/d - 0.5*d/R);
                d *= grow;
              }
              return atan(top);
            }
            float far(sampler2D s, vec3 m){
              vec2 q = vec2(dot(vPlace, uToSun), dot(vPlace, vec2(uToSun.y, -uToSun.x)))/m.y + 0.5*m.x;
              return LOOK(s, q/m.x);
            }
            // The least and most of the whole horizon at the four nodes round this place, taken into `r`.
            vec2 around(sampler2D s, vec3 m, vec2 r){
              vec2 q = floor(vec2(dot(vPlace, uToSun), dot(vPlace, vec2(uToSun.y, -uToSun.x)))/m.y + 0.5*m.x - 0.5) + 0.5;
              float a = LOOK(s, q/m.x), b = LOOK(s, (q + vec2(1.0, 0.0))/m.x), c = LOOK(s, (q + vec2(0.0, 1.0))/m.x), d = LOOK(s, (q + 1.0)/m.x);
              return vec2(min(r.x, min(min(a, b), min(c, d))), max(r.y, max(max(a, b), max(c, d))));
            }
            vec2 bounds(){
              float a = share(uG0, vPlace), b = share(uG1, vPlace);
              vec2 r = vec2(9.0, -9.0);
              if (a > 0.0) r = around(uA0, uM0, r);
              if (a < 1.0 && b > 0.0) r = around(uA1, uM1, r);
              if (a < 1.0 && b < 1.0) r = around(uA2, uM2, r);
              return r;
            }
            // The horizon toward the Sun (radians above the level here), h the height here.
            float horizon(float h){
              float a = share(uG0, vPlace), b = share(uG1, vPlace), z = 0.0;
              if (a > 0.0) z += a*max(far(uS0, uM0), nearby(uH0, uG0, a < 1.0 ? quick(uH0, uG0, vPlace) : h, uM0.z));
              if (a < 1.0 && b > 0.0) z += (1.0 - a)*b*max(far(uS1, uM1), nearby(uH1, uG1, a > 0.0 || b < 1.0 ? quick(uH1, uG1, vPlace) : h, uM1.z));
              if (a < 1.0 && b < 1.0) z += (1.0 - a)*(1.0 - b)*max(far(uS2, uM2), nearby(uH2, uG2, b > 0.0 ? quick(uH2, uG2, vPlace) : h, uM2.z));
              return z;
            }
            // MoonLight.sunShare.
            float sunShare(float d){
              d = clamp(d, -1.0, 1.0);
              return 0.5*((d*sqrt(1.0 - d*d) + asin(d))/PI + 0.5) + 0.5*(0.5 + 0.75*(d - d*d*d/3.0));
            }
            // The regolith's brightness under light from l at incidence mu0 (LinearLight.photometric and regolithPhase).
            float regolith(vec3 n, vec3 view, vec3 l){
              float mu0 = dot(n, l), mu = max(dot(n, view), 0.0);
              if (mu0 <= 0.0) return 0.0;
              float deg = degrees(acos(clamp(dot(l, view), -1.0, 1.0)));
              float L = clamp(1.0 + deg*(-0.019 + deg*(2.42e-4 - deg*1.46e-6)), 0.0, 1.0);
              return LOOK(uPhase, vec2((deg + 0.5)/181.0, 0.5))*(2.0*L*mu0/(mu0 + mu) + (1.0 - L)*mu0);
            }
            void main(){
              if (uShow == 2){
                float d = clamp(vAway.z/%s, 0.0, 1.0)*255.0, a = floor(d), b = floor((d - a)*255.0);
                gl_FragColor = vec4(a/255.0, b/255.0, (d - a)*255.0 - b, 1.0);
                return;
              }
              vec3 s = ground(vPlace);
              vec3 n = normalize(vec3(-s.yz, 1.0));
              // The level tips away from the eye's with the Moon's curve.
              float th = vAway.z/R;
              vec2 dir = normalize(vAway.xy);
              float away = dot(n.xy, dir);
              n = vec3(n.xy + dir*(away*(cos(th) - 1.0) + n.z*sin(th)), n.z*cos(th) - away*sin(th));
              vec3 view = -normalize(vPos);
              float seen = 0.0;
              if (dot(n, uSun) > -uSunR){
                float up = asin(clamp(cos(th)*uSun.z + sin(th)*dot(dir, uSun.xy), -1.0, 1.0));
                float slope = atan(dot(s.yz, uToSun));          // the ground's own rise toward the Sun
                if (up > slope - uSunR){
                  vec2 r = bounds();
                  if (up - uSunR > max(slope, r.y + uDoubt)) seen = 1.0;
                  else if (up + uSunR > r.x - uDoubt) seen = sunShare((up - max(slope, horizon(s.x)))/uSunR);
                }
              }
              if (uShow == 1){ gl_FragColor = vec4(vec3(seen), 1.0); return; }
              vec3 light = vec3(seen*uSunE*regolith(n, view, uSun)) + uEarthE*regolith(n, view, uEarth);
              vec2 q = vec2(vPlace.x, -vPlace.y)/uAlbedoG.y*0.5 + 0.5;
              light *= texture2D(uAlbedo, (q*(uAlbedoG.x - 1.0) + 0.5)/uAlbedoG.x).rgb;
              if (uShow == 3){ gl_FragColor = vec4(min(light, 1.36), 1.0); return; }
              // LinearLight.tone and toSrgb.
              light = mix(light, 0.9 + 0.1*(1.0 - exp(-max(light - 0.9, 0.0)*10.0)), step(0.9, light));
              gl_FragColor = vec4(mix(12.92*light, 1.055*pow(max(light, 1e-9), vec3(1.0/2.4)) - 0.055, step(0.0031308, light)), 1.0);
            }
            """.formatted(Double.toString(MoonTerrain.REACH));
}
