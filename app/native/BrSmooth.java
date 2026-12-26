package io.github.beatreelapp.twa;

import android.opengl.GLES20;

import org.json.JSONObject;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;

/** v206 smooth slow motion: the pictures between two pictures of the film, made on the phone's graphics chip. The shaders come from the page (SMV, SMH, SMS in
 *  index.html), the steps are the same as SmGL there. Works inside BrFast's graphics context. */
final class BrSmooth {
    private static final class Tx { final int t, w, h; Tx(int t, int w, int h) { this.t = t; this.w = w; this.h = h; } }
    private static final class Pr { int p; final HashMap<String, Integer> u = new HashMap<>(); }
    private static final String[] UN = { "A", "B", "F", "G", "px", "cx", "t", "m", "lam" };
    private final BrFast g;
    private final int W, H;
    private final HashMap<String, Pr> P = new HashMap<>();
    private final int[] fb = new int[1];
    private final FloatBuffer tri = ByteBuffer.allocateDirect(24).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private final ArrayList<Integer> all = new ArrayList<>();
    private final int[][] lv = new int[4][2];
    private Tx[] full = new Tx[2];
    private Tx[][] small = new Tx[2][4];
    private final Tx[] step;                       // on the way from the full picture to the first small one (shared)
    private final Tx[][][] fw = new Tx[2][4][2];
    private final Tx er;
    private final ByteBuffer rb;
    private Tx f0, f1;
    /** slow phones: the biggest of the four sizes is left out (a quarter of the work, 0.3 dB less) */
    boolean lite = false;

    BrSmooth(BrFast g, int w, int h, String vs, String head, JSONObject src) throws Exception {
        this.g = g; W = w; H = h;
        tri.put(new float[]{ -1, -1, 3, -1, -1, 3 }).position(0);
        for (Iterator<String> it = src.keys(); it.hasNext(); ) { String k = it.next(); Pr r = new Pr(); r.p = link(vs, head + src.getString(k)); for (String n : UN) r.u.put(n, GLES20.glGetUniformLocation(r.p, n)); P.put(k, r); }
        GLES20.glGenFramebuffers(1, fb, 0);
        for (int i = 0; i < 4; i++) { lv[i][0] = Math.round(192f / (1 << i)); lv[i][1] = Math.max(4, Math.round(192f * h / w / (1 << i))); }
        if (h > w) for (int i = 0; i < 4; i++) { lv[i][1] = Math.round(192f / (1 << i)); lv[i][0] = Math.max(4, Math.round(192f * w / h / (1 << i))); }
        for (int k = 0; k < 2; k++) { full[k] = tx(w, h, false); for (int i = 0; i < 4; i++) { small[k][i] = tx(lv[i][0], lv[i][1], false); fw[k][i][0] = tx(lv[i][0], lv[i][1], true); fw[k][i][1] = tx(lv[i][0], lv[i][1], true); } }
        ArrayList<Tx> s = new ArrayList<>(); int a = w, b = h;
        while (a > lv[0][0] * 2.2) { a = Math.round(a / 2f); b = Math.round(b / 2f); s.add(tx(a, b, false)); }
        step = s.toArray(new Tx[0]);
        er = tx(lv[2][0], lv[2][1], false);
        rb = ByteBuffer.allocateDirect(er.w * er.h * 4).order(ByteOrder.nativeOrder());
    }
    private static int shader(int t, String s) {
        int h = GLES20.glCreateShader(t); GLES20.glShaderSource(h, s); GLES20.glCompileShader(h);
        int[] ok = new int[1]; GLES20.glGetShaderiv(h, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("smooth shader " + GLES20.glGetShaderInfoLog(h));
        return h;
    }
    private static int link(String v, String f) {
        int p = GLES20.glCreateProgram(); GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, v)); GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, f));
        GLES20.glBindAttribLocation(p, 0, "p"); GLES20.glLinkProgram(p);
        int[] ok = new int[1]; GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("smooth link " + GLES20.glGetProgramInfoLog(p));
        return p;
    }
    private Tx tx(int w, int h, boolean near) {
        int t = g.texture(w, h); all.add(t);
        if (near) { GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST); }
        return new Tx(t, w, h);
    }
    private void run(String k, Tx out, Tx a, Tx b, Tx f, Tx f2, float px, float py, float cx, float cy, float t, float m, float lam) {
        Pr r = P.get(k);
        GLES20.glUseProgram(r.p);
        if (out != null) { GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fb[0]); GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, out.t, 0); GLES20.glViewport(0, 0, out.w, out.h); }
        else { GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); GLES20.glViewport(0, 0, W, H); }
        Tx[] x = { a, b, f, f2 }; int n = 0;
        for (int i = 0; i < 4; i++) if (x[i] != null) { GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + n); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, x[i].t); GLES20.glUniform1i(r.u.get(UN[i]), n++); }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glUniform2f(r.u.get("px"), px, py); GLES20.glUniform2f(r.u.get("cx"), cx, cy); GLES20.glUniform1f(r.u.get("t"), t); GLES20.glUniform1f(r.u.get("m"), m); GLES20.glUniform1f(r.u.get("lam"), lam);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, tri); GLES20.glEnableVertexAttribArray(0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
    }
    /** the decoder's picture becomes picture i (0 = the earlier one, 1 = the later one) */
    void load(int i) {
        g.draw(0, full[i].t, W, H);
        Tx s = full[i];
        for (Tx z : step) { run("down", z, s, null, null, null, 1f / s.w, 1f / s.h, 0, 0, 0, 0, 0); s = z; }
        Tx[] l = small[i];
        run("first", l[0], s, null, null, null, 1f / l[0].w, 1f / l[0].h, 0, 0, 0, 0, 0);
        for (int k = 1; k < 4; k++) run("down", l[k], l[k - 1], null, null, null, 1f / l[k].w, 1f / l[k].h, 0, 0, 0, 0, 0);
    }
    void swap() { Tx a = full[0]; full[0] = full[1]; full[1] = a; Tx[] b = small[0]; small[0] = small[1]; small[1] = b; }
    private double mean() {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fb[0]); rb.position(0);
        GLES20.glReadPixels(0, 0, er.w, er.h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, rb);
        long s = 0; int n = er.w * er.h; for (int i = 0; i < n; i++) s += (rb.get(i * 4) & 255) + (rb.get(i * 4 + 1) & 255) + (rb.get(i * 4 + 2) & 255);
        return s / (n * 765.0);
    }
    /** how different the two pictures are, 0..1 */
    double same() { run("diff", er, small[0][2], small[1][2], null, null, 0, 0, 0, 0, 0, 0, 0); return mean(); }
    private Tx way(Tx[] a, Tx[] b, Tx[][] f) {
        Tx c = null;
        for (int i = 3; i >= (lite ? 1 : 0); i--) {
            Tx[] q = f[i]; float px = 1f / lv[i][0], py = 1f / lv[i][1];
            run("match", q[0], a[i], b[i], c != null ? c : q[1], null, px, py, c != null ? 1f / c.w : px, c != null ? 1f / c.h : py, 0, c != null ? 1 : 0, i > 1 ? .0012f : .0016f);
            run("smooth", q[1], a[i], null, q[0], null, px, py, 0, 0, 0, 0, 0);
            if (i >= 1) { run("match", q[0], a[i], b[i], q[1], null, px, py, px, py, 0, 1, .0016f); run("smooth", q[1], a[i], null, q[0], null, px, py, 0, 0, 0, 0, 0); }
            c = q[1];
        }
        return c;
    }
    /** finds where everything goes; returns what is still different after moving, 0..1 */
    double flow() {
        f0 = way(small[0], small[1], fw[0]); f1 = way(small[1], small[0], fw[1]);
        run("warp", er, small[0][0], small[1][0], f0, null, 0, 0, 1f / f0.w, 1f / f0.h, 0, 0, 0);
        return mean();
    }
    /** the picture at place t between the two, to the encoder */
    void draw(float t) { run("mixx", null, full[0], full[1], f0, f1, 0, 0, 1f / f0.w, 1f / f0.h, t, 0, 0); }
    void plain() { run("copy", null, full[0], null, null, null, 0, 0, 0, 0, 0, 0, 0); }
    void release() { for (int t : all) g.freeTexture(t); for (Pr r : P.values()) GLES20.glDeleteProgram(r.p); GLES20.glDeleteFramebuffers(1, fb, 0); }
}
