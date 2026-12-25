package io.github.beatreelapp.twa;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;

/** The phone's video chip and its graphics chip together, no picture ever goes through the processor:
 *  decoder -> graphics texture -> (any size, any order) -> encoder. */
final class BrFast {
    interface Sink { /** false = enough */ boolean frame(long ptUs) throws Exception; }

    private EGLDisplay dp = EGL14.EGL_NO_DISPLAY;
    private EGLContext cx = EGL14.EGL_NO_CONTEXT;
    private EGLSurface es = EGL14.EGL_NO_SURFACE;
    private int pO, p2, tex;
    private SurfaceTexture st;
    Surface dec;
    private HandlerThread ht;
    private final Object lock = new Object();
    private int avail = 0;
    private final float[] mx = new float[16];
    private final FloatBuffer qb = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private final int[] fbo = new int[1];

    private static int sh(int t, String s) {
        int h = GLES20.glCreateShader(t); GLES20.glShaderSource(h, s); GLES20.glCompileShader(h);
        int[] ok = new int[1]; GLES20.glGetShaderiv(h, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("shader " + GLES20.glGetShaderInfoLog(h));
        return h;
    }
    private static int prog(String v, String f) {
        int p = GLES20.glCreateProgram(); GLES20.glAttachShader(p, sh(GLES20.GL_VERTEX_SHADER, v)); GLES20.glAttachShader(p, sh(GLES20.GL_FRAGMENT_SHADER, f)); GLES20.glLinkProgram(p);
        int[] ok = new int[1]; GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("link " + GLES20.glGetProgramInfoLog(p));
        return p;
    }

    /** target = the encoder's surface, or null to draw only into textures */
    BrFast(Surface target) {
        dp = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] v = new int[2];
        if (!EGL14.eglInitialize(dp, v, 0, v, 1)) throw new RuntimeException("egl init");
        int[] at = { EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            target != null ? 0x3142 : EGL14.EGL_SURFACE_TYPE, target != null ? 1 : EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE };
        EGLConfig[] cf = new EGLConfig[1]; int[] n = new int[1];
        if (!EGL14.eglChooseConfig(dp, at, 0, cf, 0, 1, n, 0) || n[0] < 1) throw new RuntimeException("egl config");
        cx = EGL14.eglCreateContext(dp, cf[0], EGL14.EGL_NO_CONTEXT, new int[]{ EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE }, 0);
        es = target != null ? EGL14.eglCreateWindowSurface(dp, cf[0], target, new int[]{ EGL14.EGL_NONE }, 0)
            : EGL14.eglCreatePbufferSurface(dp, cf[0], new int[]{ EGL14.EGL_WIDTH, 16, EGL14.EGL_HEIGHT, 16, EGL14.EGL_NONE }, 0);
        if (!EGL14.eglMakeCurrent(dp, es, es, cx)) throw new RuntimeException("egl current " + EGL14.eglGetError());
        String vs = "attribute vec4 aP;attribute vec4 aT;uniform mat4 uM;varying vec2 vT;void main(){gl_Position=aP;vT=(uM*aT).xy;}";
        pO = prog(vs, "#extension GL_OES_EGL_image_external : require\nprecision highp float;varying vec2 vT;uniform samplerExternalOES uS;void main(){gl_FragColor=vec4(texture2D(uS,vT).rgb,1.);}");
        p2 = prog(vs, "precision highp float;varying vec2 vT;uniform sampler2D uS;void main(){gl_FragColor=vec4(texture2D(uS,vT).rgb,1.);}");
        qb.put(new float[]{ -1, -1, 0, 0, 1, -1, 1, 0, -1, 1, 0, 1, 1, 1, 1, 1 }).position(0);
        int[] t = new int[1]; GLES20.glGenTextures(1, t, 0); tex = t[0];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex); par(GLES11Ext.GL_TEXTURE_EXTERNAL_OES);
        GLES20.glGenFramebuffers(1, fbo, 0);
        st = new SurfaceTexture(tex);
        ht = new HandlerThread("brfast"); ht.start();
        st.setOnFrameAvailableListener(s -> { synchronized (lock) { avail++; lock.notifyAll(); } }, new Handler(ht.getLooper()));
        dec = new Surface(st);
    }
    private static void par(int k) {
        GLES20.glTexParameteri(k, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR); GLES20.glTexParameteri(k, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(k, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE); GLES20.glTexParameteri(k, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
    }
    int texture(int w, int h) {
        int[] t = new int[1]; GLES20.glGenTextures(1, t, 0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0]); par(GLES20.GL_TEXTURE_2D);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
        int e = GLES20.glGetError(); if (e != 0) throw new RuntimeException("texture " + w + "x" + h + " gl " + e);
        return t[0];
    }
    void freeTexture(int t) { GLES20.glDeleteTextures(1, new int[]{ t }, 0); }
    /** the picture just given back by the decoder is now in the texture */
    void take(long ms) throws Exception {
        synchronized (lock) {
            long end = System.currentTimeMillis() + ms;
            while (avail == 0) { long w = end - System.currentTimeMillis(); if (w <= 0) throw new RuntimeException("no picture from the decoder"); lock.wait(w); }
            avail--;
        }
        st.updateTexImage(); st.getTransformMatrix(mx);
    }
    private static final float[] ID = { 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1 };
    /** from: 0 = the decoder's picture, else a texture; to: 0 = the encoder, else a texture */
    void draw(int from, int to, int w, int h) {
        if (to != 0) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0]);
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, to, 0);
        } else GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        int p = from == 0 ? pO : p2;
        GLES20.glViewport(0, 0, w, h); GLES20.glUseProgram(p); GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(from == 0 ? GLES11Ext.GL_TEXTURE_EXTERNAL_OES : GLES20.GL_TEXTURE_2D, from == 0 ? tex : from);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(p, "uS"), 0);
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(p, "uM"), 1, false, from == 0 ? mx : ID, 0);
        int a = GLES20.glGetAttribLocation(p, "aP"), b = GLES20.glGetAttribLocation(p, "aT");
        qb.position(0); GLES20.glVertexAttribPointer(a, 2, GLES20.GL_FLOAT, false, 16, qb); GLES20.glEnableVertexAttribArray(a);
        qb.position(2); GLES20.glVertexAttribPointer(b, 2, GLES20.GL_FLOAT, false, 16, qb); GLES20.glEnableVertexAttribArray(b);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }
    void read(int w, int h, ByteBuffer to) { to.position(0); GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, to); }
    void show(long ptUs) { EGLExt.eglPresentationTimeANDROID(dp, es, ptUs * 1000L); if (!EGL14.eglSwapBuffers(dp, es)) throw new RuntimeException("egl swap " + EGL14.eglGetError()); }
    void release() {
        try { if (dec != null) dec.release(); } catch (Exception ignored) { }
        try { if (st != null) st.release(); } catch (Exception ignored) { }
        try { if (ht != null) ht.quitSafely(); } catch (Exception ignored) { }
        if (dp != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(dp, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (es != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dp, es);
            if (cx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dp, cx);
        }
    }

    static MediaExtractor open(Context c, String path, MediaFormat[] out) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        if (path.startsWith("content:")) ex.setDataSource(c, Uri.parse(path), null); else ex.setDataSource(path);
        for (int i = 0; i < ex.getTrackCount(); i++) {
            MediaFormat f = ex.getTrackFormat(i); String m = f.getString(MediaFormat.KEY_MIME);
            if (m != null && m.startsWith("video/")) { ex.selectTrack(i); out[0] = f; return ex; }
        }
        ex.release(); throw new RuntimeException("no video track");
    }
    /** size as stored in the file (before turning), long side at most lim */
    static int[] size(MediaFormat f, int lim) {
        int w = f.getInteger(MediaFormat.KEY_WIDTH), h = f.getInteger(MediaFormat.KEY_HEIGHT);
        double k = Math.min(1.0, (double) lim / Math.max(w, h));
        return new int[]{ Math.max(16, (int) Math.round(w * k / 8) * 8), Math.max(16, (int) Math.round(h * k / 8) * 8) };
    }
    /** every picture of [from, to) goes to the texture, then to the sink; returns how many pictures were decoded */
    int decode(MediaExtractor ex, MediaFormat f, long from, long to, Sink s) throws Exception {
        if (f.containsKey(MediaFormat.KEY_ROTATION)) f.setInteger(MediaFormat.KEY_ROTATION, 0);
        MediaCodec d = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME));
        int n = 0;
        try {
            d.configure(f, dec, null, 0); d.start();
            ex.seekTo(Math.max(0, from), MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            boolean in = false; long idle = System.currentTimeMillis();
            while (true) {
                if (System.currentTimeMillis() - idle > 12000) throw new RuntimeException("decoder stuck after " + n);
                while (!in) {
                    int i = d.dequeueInputBuffer(0); if (i < 0) break;
                    ByteBuffer b = d.getInputBuffer(i); int z = b == null ? -1 : ex.readSampleData(b, 0);
                    if (z < 0) { d.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); in = true; }
                    else { d.queueInputBuffer(i, 0, z, ex.getSampleTime(), 0); ex.advance(); }
                }
                int o = d.dequeueOutputBuffer(bi, 5000); if (o < 0) continue;
                idle = System.currentTimeMillis(); n++;
                boolean end = (bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0, use = bi.size > 0 && bi.presentationTimeUs >= from && bi.presentationTimeUs < to;
                long pt = bi.presentationTimeUs;
                d.releaseOutputBuffer(o, use);
                if (use) { take(5000); if (!s.frame(pt)) break; }
                if (end || pt >= to) break;
            }
        } finally { try { d.stop(); } catch (Exception ignored) { } d.release(); }
        return n;
    }

    /** the encoder and what it made */
    static final class Enc {
        final MediaCodec c; final Surface sf; final String name; MediaFormat of; int keys = 0, others = 0; long bytes = 0;
        final ArrayList<byte[]> data = new ArrayList<>(); final ArrayList<long[]> info = new ArrayList<>();
        private final MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo(); private final android.os.Bundle sync = new android.os.Bundle(); boolean end = false;
        Enc(int w, int h, int br, int gop) throws Exception {
            c = MediaCodec.createEncoderByType("video/avc"); name = c.getName();
            try { br = c.getCodecInfo().getCapabilitiesForType("video/avc").getVideoCapabilities().getBitrateRange().clamp(br); } catch (Exception ignored) { }
            MediaFormat f = MediaFormat.createVideoFormat("video/avc", w, h);
            f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            f.setInteger(MediaFormat.KEY_BIT_RATE, br); f.setInteger(MediaFormat.KEY_FRAME_RATE, 30); f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, gop);
            c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); sf = c.createInputSurface(); c.start(); sync.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
        }
        void key() { try { c.setParameters(sync); } catch (Exception ignored) { } }
        int got() { return keys + others; }
        void drain(long us) {
            while (true) {
                int o = c.dequeueOutputBuffer(bi, us);
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { of = c.getOutputFormat(); continue; }
                if (o < 0) return;
                if (bi.size > 0 && (bi.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    ByteBuffer b = c.getOutputBuffer(o); byte[] a = new byte[bi.size]; b.position(bi.offset); b.get(a); data.add(a); boolean k = (bi.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
                    info.add(new long[]{ bi.presentationTimeUs, k ? 1 : 0 }); if (k) keys++; else others++; bytes += a.length;
                }
                end |= (bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0; c.releaseOutputBuffer(o, false);
                if (end) return;
            }
        }
        void finish() { c.signalEndOfInputStream(); long t = System.currentTimeMillis(); while (!end) { drain(10000); if (System.currentTimeMillis() - t > 12000) throw new RuntimeException("encoder does not end"); } }
        void release() { try { c.stop(); } catch (Exception ignored) { } try { c.release(); } catch (Exception ignored) { } try { sf.release(); } catch (Exception ignored) { } }
        void write(File f, int rot) throws Exception {
            MediaMuxer m = new MediaMuxer(f.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); if (rot != 0) m.setOrientationHint(rot); int t = m.addTrack(of); m.start(); MediaCodec.BufferInfo b = new MediaCodec.BufferInfo();
            for (int i = 0; i < data.size(); i++) { b.set(0, data.get(i).length, info.get(i)[0], info.get(i)[1] == 1 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0); m.writeSampleData(t, ByteBuffer.wrap(data.get(i)), b); }
            m.stop(); m.release();
        }
    }
}
