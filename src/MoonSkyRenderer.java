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
    private static final int SAMPLES = 4, METER_W = 64, METER_H = 36;
    /** The sky's light is kept to this at most (white is 1), so that half floats hold the Sun's disc. */
    private static final double MOST = 8;
    private static final double YEAR = 365.25 * 86_400;

    private final SkyGpu sky;
    private final int disc, ring, join, meter;
    private final int[] fbo = new int[5], tex = new int[2], buf = new int[1], msaa = new int[2], small = new int[2];
    private static final int GROUND = 0, LAND = 1, SKY = 2, OUT = 3, METER = 4;
    private final int limb, earthTex;
    private MoonSky.Earth loaded;
    private int ringTex;
    private MoonSky.Ring ringLoaded;
    private int w, h, gw, gh;                                    // the picture's size, and the ground's in it

    /**
     * The last picture's light, as metered on the ground, or on all of it where there is little
     * ground: Σ L, Σ L² and Σ L³ over it, at the exposure it was drawn with; then how much the sky
     * counted, 0 to 1; then the glare's mean over the whole picture, each part counted as white at most.
     */
    final double[] metered = new double[5];

    MoonSkyRenderer(GL2 gl) {
        sky = new SkyGpu(gl);
        disc = MoonTerrainRenderer.program(gl, PLAIN_V, DISC_F, "aCorner");
        ring = MoonTerrainRenderer.program(gl, PLAIN_V, RING_F, "aCorner");
        join = MoonTerrainRenderer.program(gl, PLAIN_V, JOIN_F, "aCorner");
        meter = MoonTerrainRenderer.program(gl, PLAIN_V, METER_F, "aCorner");
        gl.glGenFramebuffers(5, fbo, 0);
        gl.glGenTextures(2, tex, 0);
        gl.glGenBuffers(1, buf, 0);
        gl.glGenRenderbuffers(2, msaa, 0);
        gl.glGenRenderbuffers(2, small, 0);

        // The whole picture as one rectangle.
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[0]);
        gl.glBufferData(GL.GL_ARRAY_BUFFER, 32, FloatBuffer.wrap(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}), GL.GL_STATIC_DRAW);

        limb = SkyGpu.texture(gl, GL.GL_LINEAR, GL.GL_LINEAR, GL.GL_CLAMP_TO_EDGE);
        gl.glTexImage2D(GL.GL_TEXTURE_2D, 0, GL.GL_RGB32F, SolarDisc.N + 1, 1, 0, GL.GL_RGB, GL.GL_FLOAT, FloatBuffer.wrap(SolarDisc.LIMB));
        earthTex = SkyGpu.texture(gl, GL.GL_LINEAR, GL.GL_LINEAR, GL.GL_CLAMP_TO_EDGE);
        SkyGpu.check(gl, "the sky's maps");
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
        SkyGpu.complete(gl);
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
        SkyGpu.complete(gl);
    }

    private void size(GL2 gl, int w, int h) {
        if (w == this.w && h == this.h) return;
        picture(gl, 1, w, h);
        sky.size(gl, w, h);
        for (int i = 0; i < 2; i++) {
            gl.glBindRenderbuffer(GL.GL_RENDERBUFFER, small[i]);
            gl.glRenderbufferStorage(GL.GL_RENDERBUFFER, i == 0 ? GL.GL_RGBA8 : GL.GL_RGBA32F, i == 0 ? w : METER_W, i == 0 ? h : METER_H);
            gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, fbo[OUT + i]);
            gl.glFramebufferRenderbuffer(GL.GL_FRAMEBUFFER, GL.GL_COLOR_ATTACHMENT0, GL.GL_RENDERBUFFER, small[i]);
            SkyGpu.complete(gl);
        }
        this.w = w; this.h = h;
        SkyGpu.check(gl, "a picture of " + w + " x " + h);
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
        SkyGpu.Shot shot = new SkyGpu.Shot(w, h, new SkyLight.View(f.rot, f.cam.f, w / 2.0, h / 2.0), f.scale, 0, 0, 1);
        sky.milkyWay(gl, shot, fbo[SKY]);
        sky.stars(gl, shot, f.p.t / YEAR, null, tex[0], planets(f));
        discs(gl, f);
        gl.glDisable(GL.GL_BLEND);

        meter(gl, f);
        gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, fbo[OUT]);
        gl.glViewport(0, 0, w, h);
        gl.glUseProgram(join);
        SkyGpu.unit(gl, join, "uLand", 0, tex[0]);
        SkyGpu.unit(gl, join, "uSky", 1, tex[1]);
        SkyGpu.unit(gl, join, "uNoise", 2, sky.noise);
        gl.glUniform2f(SkyGpu.at(gl, join, "uSize"), w, h);
        glare(gl, join, "0", f.sunGlare);
        glare(gl, join, "1", f.earthGlare);
        line(gl, join, f);
        rectangle(gl);
        gl.glUseProgram(0);
        gl.glActiveTexture(GL.GL_TEXTURE0);
        gl.glPixelStorei(GL.GL_PACK_ALIGNMENT, 4);
        gl.glReadPixels(0, 0, w, h, GL2.GL_BGRA, GL2.GL_UNSIGNED_INT_8_8_8_8_REV, IntBuffer.wrap(out));
        SkyGpu.check(gl, "the sky");
    }

    /** The planets, as points for {@link SkyGpu#stars}. */
    private static double[] planets(MoonSky.Frame f) {
        double[] o = new double[f.p.bodies.size() * 6];
        float[] rgb = new float[3];
        int i = 0;
        for (MoonSky.Body b : f.p.bodies) {
            System.arraycopy(f.cam.axes(b.dir()), 0, o, i, 3);
            SkyLight.starColour(b.bv(), rgb);
            double e = Math.pow(10, -0.4 * (b.mag() - 10));
            for (int k = 0; k < 3; k++) o[i + 3 + k] = e * rgb[k];
            i += 6;
        }
        return o;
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
        if (ringTex == 0) ringTex = SkyGpu.texture(gl, GL.GL_LINEAR, GL.GL_LINEAR, GL.GL_CLAMP_TO_EDGE);
        if (o != ringLoaded) {
            gl.glActiveTexture(GL.GL_TEXTURE0);
            gl.glBindTexture(GL.GL_TEXTURE_2D, ringTex);
            gl.glTexImage2D(GL.GL_TEXTURE_2D, 0, GL.GL_RGB32F, MoonSky.Ring.NA, MoonSky.Ring.NB, 0, GL.GL_RGB, GL.GL_FLOAT, FloatBuffer.wrap(o.sum));
            ringLoaded = o;
        }
        gl.glBlendFunc(GL.GL_ONE, GL.GL_ONE);
        gl.glUseProgram(ring);
        gl.glUniform3f(SkyGpu.at(gl, ring, "uRing"), (float) Math.tan(l.earthRadius()), (float) o.k, (float) MoonSky.ringBlur(f.cam, f.cam.axes(l.earth()), o.k));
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
        SkyGpu.unit(gl, p, "uPic", 0, texture);
        gl.glUniform3f(SkyGpu.at(gl, p, "uF"), (float) f.cam.f, w / 2f, h / 2f);
        // Along the axes from the disc's centre, whose own part is left out: floats keep their precision.
        gl.glUniform2f(SkyGpu.at(gl, p, "uAt"), (float) x0, (float) y0);
        vec(gl, p, "uC", c); vec(gl, p, "uX", x1); vec(gl, p, "uY", y1);
        gl.glUniform4f(SkyGpu.at(gl, p, "uDisc"), (float) (1 / Math.tan(rad)), (float) (reach * reach), (float) fill, (float) light);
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
        SkyGpu.unit(gl, meter, "uLand", 0, tex[0]);
        SkyGpu.unit(gl, meter, "uSky", 1, tex[1]);
        gl.glUniform2f(SkyGpu.at(gl, meter, "uSize"), METER_W, METER_H);
        gl.glUniform2f(SkyGpu.at(gl, meter, "uPicture"), w, h);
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
        gl.glUniform1i(SkyGpu.at(gl, p, "uLine"), l == null ? 0 : 1);
        if (l == null) return;
        gl.glUniform4fv(SkyGpu.at(gl, p, "uAt"), MoonSky.Line.N, l.at(), 0);
        gl.glUniform4fv(SkyGpu.at(gl, p, "uLight"), MoonSky.Line.N, l.light(), 0);
        gl.glUniform4fv(SkyGpu.at(gl, p, "uFarAt"), MoonSky.Line.FEW, far.at(), 0);
        gl.glUniform4fv(SkyGpu.at(gl, p, "uFarLight"), MoonSky.Line.FEW, far.light(), 0);
        gl.glUniform3f(SkyGpu.at(gl, p, "uRound"), (float) l.x(), (float) l.y(), (float) l.r());
    }

    private void glare(GL2 gl, int p, String k, MoonSky.Halo g) {
        gl.glUniform4f(SkyGpu.at(gl, p, "uHalo" + k), g == null ? 0 : (float) g.x(), g == null ? 0 : (float) g.y(), g == null ? 0 : (float) g.r(), g == null ? 0 : (float) Math.min(1e6, g.reach()));
        gl.glUniform3f(SkyGpu.at(gl, p, "uGlow" + k), g == null ? 0 : (float) g.red(), g == null ? 0 : (float) g.green(), g == null ? 0 : (float) g.blue());
    }

    private void rectangle(GL2 gl) {
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[0]);
        gl.glEnableVertexAttribArray(0);
        gl.glVertexAttribPointer(0, 2, GL.GL_FLOAT, false, 0, 0);
        gl.glDrawArrays(GL.GL_TRIANGLE_STRIP, 0, 4);
        gl.glDisableVertexAttribArray(0);
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, 0);
    }

    private static void vec(GL2 gl, int p, String name, double[] a) { gl.glUniform3f(SkyGpu.at(gl, p, name), (float) a[0], (float) a[1], (float) a[2]); }

    // ------------------------------------------------------------------ shaders (GLSL 1.20)
    // Rows count downward here, as in the picture: gl_FragCoord is the pixel's own place in it. Only
    // the ground's texture is the other way up.

    private static final String PLAIN_V = "#version 120\nattribute vec2 aCorner;\nvoid main(){ gl_Position = vec4(aCorner, 0.0, 1.0); }\n";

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
            """.formatted(SolarDisc.N, SolarDisc.N + 1, SkyGpu.num(MOST));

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
            """.formatted(MoonSky.Ring.NA - 1, MoonSky.Ring.NA, SkyGpu.num(MoonSky.AIR), SkyGpu.num((MoonSky.Ring.NB - 1.0) / MoonSky.Ring.NB / (MoonSky.AIR - 1)), SkyGpu.num(0.5 / MoonSky.Ring.NB), SkyGpu.num(MOST));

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
            """.formatted(SkyGpu.num(1 / (SkyLight.HALO_R0 * SkyLight.HALO_R0)), SkyGpu.num(SkyGpu.peak()), SkyGpu.num(SkyLight.HALO / Math.PI), SkyGpu.num(SkyLight.HALO_R0),
            MoonSky.Line.N, SkyGpu.num(SkyLight.HALO_R0 * SkyLight.HALO_R0), SkyGpu.num(MoonSky.Line.K), MoonSky.Line.FEW);

    private static final String JOIN_F = GLARE + SkyGpu.TO_DISPLAY + """
            uniform sampler2D uLand, uSky, uNoise;
            uniform vec2 uSize;
            void main(){
              vec2 p = gl_FragCoord.xy/uSize;
              vec4 land = texture2D(uLand, vec2(p.x, 1.0 - p.y));
              vec3 c = texture2D(uSky, p).rgb;
              // Along the skyline a bright sky counts no more than white, or a sliver of it would hide the edge.
              if (land.a > 0.0) c = min(c, 1.0)*(1.0 - land.a) + land.rgb;
              c += glare(gl_FragCoord.xy);
              gl_FragColor = vec4(display(c, texture2D(uNoise, p).rgb), 1.0);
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

}
