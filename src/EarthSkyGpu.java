import com.jogamp.common.nio.Buffers;
import com.jogamp.opengl.GL;
import com.jogamp.opengl.GL2;
import java.nio.FloatBuffer;

/**
 * {@link SkyView}'s sky on the GPU: the light of the air ({@link GroundSky}), the Milky Way and the
 * stars too faint to pick out, as {@code SkyView.makeSkyBackground} works them out on the CPU: on cells
 * of a few pixels, interpolated in linear light, with each faint star spread over the eye's cell.
 * It shares {@link SkyGpu}'s stars, map and noise, and its picture and reading back.
 *
 * <p>Rows count downward, as in {@link SkyGpu}.</p>
 */
final class EarthSkyGpu {
    /**
     * What to draw: w × h pixels in bw × bh cells.
     *
     * @param cam      the camera's right, up and forward (rows) in east-north-up axes
     * @param toEnu    equatorial J2000 to east-north-up (rows)
     * @param scale    the stereographic projection's pixels per radian at the centre
     * @param sky      the light of the air
     * @param exposure the eye's, on that light, and {@code sat} the colour left in it
     * @param starlight display value of 1 S10, or 0 if the stars' light would not show
     * @param eye      width of the eye's cell (radians)
     * @param air      the air's transmission against sin(altitude), −1 to 1
     * @param limits   how much deeper the eye reaches in each direction (on the sky's own grid), or null
     * @param faint    stars fainter than this, plus that, belong to the glow
     * @param least    the least of {@code limits}
     * @param years    the date, in Julian years from J2000
     */
    record Shot(int w, int h, int bw, int bh, double[] cam, double[] toEnu, double scale, GroundSky.Sky sky, double exposure,
                double sat, double starlight, double eye, float[] air, float[] limits, double faint, double least, double years) {
        /** The half-width (px) of the widest star's patch: the one in the picture's corner. */
        double widest() { return Math.max(1, eye * scale * (1 + (w * (double) w + h * (double) h) / (16 * scale * scale))); }
    }

    private final SkyGpu shared;
    private final int cells, stars, show, gridTex, airTex, cellTex, starTex, cellFbo, starFbo;
    private final int[] buf = new int[3];                      // the cells' numbers, the Tycho-2 stars' magnitudes, the bright stars
    private int bright;
    private double brightAt = Double.NaN;
    private int w, h, bw, bh;
    private GroundSky.Sky skyIn;
    private float[] limitsIn, airIn;

    EarthSkyGpu(GL2 gl, SkyGpu shared) {
        this.shared = shared;
        cells = MoonTerrainRenderer.program(gl, CELL_V, CELL_F, "aCell");
        stars = MoonTerrainRenderer.program(gl, STAR_V, STAR_F, "aDir", "aFlux", "aMag");
        show = MoonTerrainRenderer.program(gl, SkyGpu.PLAIN_V, SHOW_F, "aCorner");
        gridTex = SkyGpu.texture(gl, GL.GL_NEAREST, GL.GL_NEAREST, GL.GL_REPEAT);
        airTex = SkyGpu.texture(gl, GL.GL_NEAREST, GL.GL_NEAREST, GL.GL_CLAMP_TO_EDGE);
        cellTex = SkyGpu.texture(gl, GL.GL_LINEAR, GL.GL_LINEAR, GL.GL_CLAMP_TO_EDGE);
        starTex = SkyGpu.texture(gl, GL.GL_NEAREST, GL.GL_NEAREST, GL.GL_CLAMP_TO_EDGE);
        int[] n = new int[2];
        gl.glGenFramebuffers(2, n, 0);
        cellFbo = n[0]; starFbo = n[1];
        gl.glGenBuffers(3, buf, 0);
        SkyLight sky = SkyLight.get();
        float[] v = new float[Math.max(1, sky.tychoCount())];
        double[] d = new double[3];
        for (int i = 0; i < sky.tychoCount(); i++) v[i] = (float) sky.tycho(i, d);
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[1]);
        gl.glBufferData(GL.GL_ARRAY_BUFFER, v.length * 4L, FloatBuffer.wrap(v), GL.GL_STATIC_DRAW);
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, 0);
        SkyGpu.check(gl, "the sky from Earth");
    }

    /** Whether the GPU's points are large enough for {@code s}'s stars. */
    boolean can(Shot s) { return s.starlight == 0 || 2 * s.widest() + 3 <= shared.pointMost(); }

    /** Draw {@code s} and set off its reading back, without waiting for either: {@link SkyGpu#take} does. */
    void picture(GL2 gl, Shot s) {
        shared.size(gl, s.w, s.h);
        shared.target(gl, s.w, s.h);
        size(gl, s);
        tables(gl, s);
        gl.glDisable(GL.GL_DEPTH_TEST);
        gl.glDisable(GL.GL_SCISSOR_TEST);
        gl.glDisable(GL.GL_BLEND);

        gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, cellFbo);
        gl.glViewport(0, 0, bw, bh);
        gl.glUseProgram(cells);
        view(gl, cells, s);
        SkyGpu.unit(gl, cells, "uMap", 2, shared.milky());
        gl.glUniform4f(at(gl, cells, "uCells"), bw, bh, w / (float) bw, h / (float) bh);
        gl.glUniform3f(at(gl, cells, "uLight"), (float) s.exposure, (float) s.sat, (float) s.starlight);
        gl.glUniform1f(at(gl, cells, "uTexel"), (float) (Math.PI / 2048));
        gl.glUniform1f(at(gl, cells, "uEye"), (float) s.eye);
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[0]);
        gl.glEnableVertexAttribArray(0);
        gl.glVertexAttribPointer(0, 2, GL.GL_FLOAT, false, 0, 0);
        gl.glDrawArrays(GL.GL_POINTS, 0, bw * bh);
        gl.glDisableVertexAttribArray(0);

        if (s.starlight > 0) glow(gl, s);

        shared.show(gl, show, p -> {
            SkyGpu.unit(gl, p, "uCellLight", 1, cellTex);
            SkyGpu.unit(gl, p, "uStars", 2, starTex);
            gl.glUniform4f(at(gl, p, "uCells"), bw, bh, w / (float) bw, h / (float) bh);
            gl.glUniform1f(at(gl, p, "uGlow"), s.starlight > 0 ? 1 : 0);
        });
    }

    /** The faint stars' light, added up in {@link #starTex}. */
    private void glow(GL2 gl, Shot s) {
        brightStars(gl, s.years);
        gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, starFbo);
        gl.glViewport(0, 0, w, h);
        gl.glClearColor(0, 0, 0, 0);
        gl.glClear(GL.GL_COLOR_BUFFER_BIT);
        // A point is dropped once its centre is outside the viewport: a margin keeps those that reach in.
        int margin = (int) Math.ceil(s.widest()) + 1;
        gl.glViewport(-margin, -margin, w + 2 * margin, h + 2 * margin);
        gl.glEnable(GL.GL_BLEND);
        gl.glBlendFunc(GL.GL_ONE, GL.GL_ONE);
        gl.glUseProgram(stars);
        view(gl, stars, s);
        gl.glUniform3f(at(gl, stars, "uSpan"), w + 2 * margin, h + 2 * margin, margin);
        gl.glUniform4f(at(gl, stars, "uStar"), (float) (s.starlight * Math.pow(Math.PI / 180, 2)), (float) s.eye, (float) s.sat, (float) s.faint);
        gl.glUniform2f(at(gl, stars, "uCentre"), w / 2f, h / 2f);
        gl.glEnable(GL2.GL_VERTEX_PROGRAM_POINT_SIZE);
        for (int k = 0; k < 3; k++) gl.glEnableVertexAttribArray(k);
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[2]);
        gl.glVertexAttribPointer(0, 3, GL.GL_FLOAT, false, 28, 0);
        gl.glVertexAttribPointer(1, 3, GL.GL_FLOAT, false, 28, 12);
        gl.glVertexAttribPointer(2, 1, GL.GL_FLOAT, false, 28, 24);
        gl.glDrawArrays(GL.GL_POINTS, 0, bright);
        SkyLight sky = SkyLight.get();
        int from = sky.tychoCountTo(s.faint + s.least), n = sky.tychoCount();
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, shared.tycho());
        gl.glVertexAttribPointer(0, 3, GL.GL_FLOAT, false, 24, 0);
        gl.glVertexAttribPointer(1, 3, GL.GL_FLOAT, false, 24, 12);
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[1]);
        gl.glVertexAttribPointer(2, 1, GL.GL_FLOAT, false, 4, 0);
        if (n > from) gl.glDrawArrays(GL.GL_POINTS, from, n - from);
        for (int k = 0; k < 3; k++) gl.glDisableVertexAttribArray(k);
        gl.glDisable(GL2.GL_VERTEX_PROGRAM_POINT_SIZE);
        gl.glDisable(GL.GL_BLEND);
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, 0);
    }

    /** The Bright Star Catalogue at the date (loaded again once the fastest star has moved half a second of arc). */
    private void brightStars(GL2 gl, double years) {
        if (Math.abs(years - brightAt) < 0.05) return;
        brightAt = years;
        StarCatalog cat = StarCatalog.get();
        bright = cat.n;
        FloatBuffer b = Buffers.newDirectFloatBuffer(Math.max(1, bright) * 7);
        float[] rgb = new float[3];
        for (int i = 0; i < bright; i++) {
            double[] e = cat.directionAt(i, years), q = Astro.eclToEq(e[0], e[1], e[2]);
            SkyLight.starColour(cat.bv[i], rgb);
            float f = (float) Math.pow(10, -0.4 * (cat.vmag[i] - 10));
            b.put((float) q[0]).put((float) q[1]).put((float) q[2]).put(f * rgb[0]).put(f * rgb[1]).put(f * rgb[2]).put((float) cat.vmag[i]);
        }
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[2]);
        gl.glBufferData(GL.GL_ARRAY_BUFFER, b.capacity() * 4L, b.rewind(), GL.GL_STATIC_DRAW);
    }

    private void size(GL2 gl, Shot s) {
        if (s.w == w && s.h == h) return;
        bw = s.bw; bh = s.bh;
        FloatBuffer v = Buffers.newDirectFloatBuffer(bw * bh * 2);
        for (int j = 0; j < bh; j++) for (int i = 0; i < bw; i++) v.put(i).put(j);
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, buf[0]);
        gl.glBufferData(GL.GL_ARRAY_BUFFER, v.position() * 4L, v.flip(), GL.GL_STATIC_DRAW);
        gl.glBindBuffer(GL.GL_ARRAY_BUFFER, 0);
        // (the stars add up in full floats: one alone is too little to change a half float)
        target(gl, cellFbo, cellTex, GL.GL_RGBA16F, bw, bh);
        target(gl, starFbo, starTex, GL.GL_RGBA32F, s.w, s.h);
        w = s.w; h = s.h;
        SkyGpu.check(gl, "a sky from Earth of " + w + " x " + h);
    }

    private static void target(GL2 gl, int fbo, int tex, int format, int w, int h) {
        gl.glBindTexture(GL.GL_TEXTURE_2D, tex);
        gl.glTexImage2D(GL.GL_TEXTURE_2D, 0, format, w, h, 0, GL.GL_RGBA, GL.GL_FLOAT, null);
        gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, fbo);
        gl.glFramebufferTexture2D(GL.GL_FRAMEBUFFER, GL.GL_COLOR_ATTACHMENT0, GL.GL_TEXTURE_2D, tex, 0);
        SkyGpu.complete(gl);
    }

    /** Load the light of the air with the eye's limits, and the air's transmission, if they changed. */
    private void tables(GL2 gl, Shot s) {
        if (skyIn != s.sky || limitsIn != s.limits) {
            skyIn = s.sky; limitsIn = s.limits;
            int n = GroundSky.AZ_N * GroundSky.ALT_N;
            FloatBuffer b = Buffers.newDirectFloatBuffer(4 * n);
            for (int k = 0; k < n; k++) b.put(s.sky.rad, 3 * k, 3).put(s.limits == null ? 0 : s.limits[k]);
            gl.glBindTexture(GL.GL_TEXTURE_2D, gridTex);
            gl.glTexImage2D(GL.GL_TEXTURE_2D, 0, GL.GL_RGBA32F, GroundSky.AZ_N, GroundSky.ALT_N, 0, GL.GL_RGBA, GL.GL_FLOAT, b.flip());
        }
        if (airIn != s.air && s.air != null) {
            airIn = s.air;
            FloatBuffer b = Buffers.newDirectFloatBuffer(4 * s.air.length);
            for (float a : s.air) b.put(a).put(a).put(a).put(a);
            gl.glBindTexture(GL.GL_TEXTURE_2D, airTex);
            gl.glTexImage2D(GL.GL_TEXTURE_2D, 0, GL.GL_RGBA32F, s.air.length, 1, 0, GL.GL_RGBA, GL.GL_FLOAT, b.flip());
        }
    }

    private void view(GL2 gl, int p, Shot s) {
        SkyGpu.unit(gl, p, "uGrid", 0, gridTex);
        SkyGpu.unit(gl, p, "uAir", 1, airTex);
        gl.glUniform1f(at(gl, p, "uAirN"), s.air == null ? 1 : s.air.length);
        gl.glUniform1f(at(gl, p, "uPx"), (float) s.scale);
        for (int j = 0; j < 3; j++) {
            gl.glUniform3f(at(gl, p, "uC" + j), (float) s.cam[3 * j], (float) s.cam[3 * j + 1], (float) s.cam[3 * j + 2]);
            gl.glUniform3f(at(gl, p, "uE" + j), (float) s.toEnu[3 * j], (float) s.toEnu[3 * j + 1], (float) s.toEnu[3 * j + 2]);
        }
    }

    private static int at(GL2 gl, int p, String name) { return SkyGpu.at(gl, p, name); }

    // ------------------------------------------------------------------ shaders (GLSL 1.20)

    /** The tables toward ENU direction v: {@link GroundSky.Sky#at} with the limit beside it, and the air's transmission. */
    private static final String TABLES = """
            uniform sampler2D uGrid, uAir;
            uniform float uAirN, uPx;
            uniform vec3 uC0, uC1, uC2, uE0, uE1, uE2;    // the camera's axes; equatorial to ENU
            vec4 node(float i, float j){ return texture2DLod(uGrid, (vec2(i, j) + 0.5)/vec2(%1$s, %2$s), 0.0); }
            vec4 sky(vec3 v){
              float y = sqrt(clamp(atan(v.z, length(v.xy))/1.57079633, 0.0, 1.0))*(%2$s - 1.0);
              float x = fract(atan(v.x, v.y)/6.28318531 + 1.0)*%1$s;
              float j = min(floor(y), %2$s - 2.0), i = min(floor(x), %1$s - 1.0);
              return mix(mix(node(i, j), node(i + 1.0, j), x - i), mix(node(i, j + 1.0), node(i + 1.0, j + 1.0), x - i), y - j);
            }
            float through(float up){ return texture2DLod(uAir, vec2((floor((clamp(up, -1.0, 1.0) + 1.0)*0.5*(uAirN - 1.0) + 0.5) + 0.5)/uAirN, 0.5), 0.0).r; }
            const vec3 LUM = vec3(0.2126, 0.7152, 0.0722);
            """.formatted(SkyGpu.num(GroundSky.AZ_N), SkyGpu.num(GroundSky.ALT_N));

    private static final String CELL_V = "#version 120\n" + TABLES + """
            attribute vec2 aCell;
            uniform vec4 uCells;                          // how many, and a cell's size (px)
            uniform vec3 uLight;                          // exposure, colour left, display value of 1 S10
            uniform sampler2D uMap;
            uniform float uEye, uTexel;
            varying vec3 vLight;
            void main(){
              vec2 q = (aCell + 0.5 - 0.5*uCells.xy)*uCells.zw/uPx;
              float d = 4.0 + dot(q, q);
              vec3 c = vec3(4.0*q.x, -4.0*q.y, 8.0 - d)/d;
              vec3 v = c.x*uC0 + c.y*uC1 + c.z*uC2;
              vec3 s = sky(v).rgb;
              vLight = mix(vec3(dot(s, LUM)), s, uLight.y)*uLight.x;
              if (uLight.z > 0.0){
                vec3 e = v.x*uE0 + v.y*uE1 + v.z*uE2;
                float foot = max(uEye, uCells.z*(1.0 + c.z)/(2.0*uPx));
                vec2 at = vec2(0.5 - atan(e.y, e.x)/6.28318531, 0.5 - atan(e.z, length(e.xy))/3.14159265);
                vec3 m = texture2DLod(uMap, at, max(0.0, log2(foot/uTexel))).rgb;
                vLight += mix(vec3(dot(m, LUM)), m, uLight.y)*(uLight.z*through(v.z));
              }
              gl_Position = vec4(2.0*(aCell + 0.5)/uCells.xy - 1.0, 0.0, 1.0);
            }
            """;
    private static final String CELL_F = "#version 120\nvarying vec3 vLight;\nvoid main(){ gl_FragColor = vec4(vLight, 0.0); }\n";

    /** A star too faint to pick out: its light over the eye's cell, a tent whose weights at the pixels sum to one. */
    private static final String STAR_V = "#version 120\n" + TABLES + """
            attribute vec3 aDir, aFlux;
            attribute float aMag;
            uniform vec3 uSpan;                           // the viewport with its margin, and that margin
            uniform vec2 uCentre;
            uniform vec4 uStar;                           // light on a pixel at 1 px per radian; the eye's cell; colour left; the limit
            varying vec2 vAt;
            varying float vReach;
            varying vec3 vLight;
            float side(float f, float r){ float n = floor(r - f) + 1.0; return n <= 0.0 ? 0.0 : n - n*(f + 0.5*(n - 1.0))/r; }
            float sum(float u, float r){ float f = fract(u); return side(f, r) + side(1.0 - f, r); }
            void main(){
              gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
              gl_PointSize = 1.0;
              vAt = vec2(0.0); vReach = 1.0; vLight = vec3(0.0);
              vec3 v = vec3(dot(uE0, aDir), dot(uE1, aDir), dot(uE2, aDir));
              float cz = dot(uC2, v);
              if (cz < -0.9 || aMag - sky(v).a <= uStar.w) return;
              float px = uPx*2.0/(1.0 + cz), r = max(1.0, uStar.y*px);
              vAt = uCentre + px*vec2(dot(uC0, v), -dot(uC1, v));
              vec2 p = vAt + uSpan.z;
              if (any(lessThan(p, vec2(0.0))) || any(greaterThan(p, uSpan.xy))) return;
              vReach = r;
              vLight = mix(vec3(dot(aFlux, LUM)), aFlux, uStar.z)*(uStar.x*px*px*through(v.z)/(sum(vAt.x - 0.5, r)*sum(vAt.y - 0.5, r)));
              gl_PointSize = 2.0*r + 2.0;
              gl_Position = vec4(2.0*p/uSpan.xy - 1.0, 0.0, 1.0);
            }
            """;
    private static final String STAR_F = """
            #version 120
            varying vec2 vAt;
            varying float vReach;
            varying vec3 vLight;
            void main(){
              vec2 k = max(vec2(0.0), 1.0 - abs(gl_FragCoord.xy - vAt)/vReach);
              gl_FragColor = vec4(vLight*(k.x*k.y), 0.0);
            }
            """;

    private static final String SHOW_F = """
            #version 120
            uniform sampler2D uCellLight, uStars, uNoise;
            uniform vec4 uCells;
            uniform vec2 uSize;
            uniform float uGlow;
            void main(){
              vec2 p = gl_FragCoord.xy/uSize;
              vec3 c = texture2D(uCellLight, gl_FragCoord.xy/uCells.zw/uCells.xy).rgb;
              if (uGlow > 0.0) c += texture2D(uStars, p).rgb;    // (by day nothing is drawn there: it holds any numbers, NaN too)
              c = clamp(c, 0.0, 1.0);
              c = mix(12.92*c, 1.055*pow(max(c, 1e-9), vec3(1.0/2.4)) - 0.055, step(0.0031308, c));
              gl_FragColor = vec4(min(floor(255.0*c + texture2D(uNoise, p).rgb*(1023.0/1024.0)), 255.0)/255.0, 1.0);
            }
            """;
}
