package io.github.beatreelapp.twa;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.ClipData;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.database.Cursor;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.media.Image;
import android.media.MediaExtractor;
import android.media.MediaMetadataRetriever;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaScannerConnection;
import android.opengl.EGL14;
import android.opengl.EGLExt;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.view.Surface;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.Base64;

import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * BeatReel native features:
 *  - save a finished video to the gallery (Movies/BeatReel)
 *  - receive a song or video shared from another app ("Share" -> BeatReel)
 *  - a notification when a video is saved while the app is in the background
 *  - make the video with the phone's own H.264 chip (MediaCodec), like native editors do
 *  - share the saved video straight to TikTok, Instagram, WhatsApp... (like CapCut)
 */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
@CapacitorPlugin(
    name = "BeatReel",
    permissions = {
        @Permission(alias = "storage", strings = { Manifest.permission.WRITE_EXTERNAL_STORAGE })
    }
)
public class BeatReelPlugin extends Plugin {

    // ---- v107 Edit export with Media3 Transformer (like CapCut: the video is decoded picture by picture on the phone's chip,
    // never played; the page only draws the text layer, sent as PNG pictures when it changes; the sound is the page's AAC) ----
    private androidx.media3.transformer.Transformer m3;
    private final Handler m3H = new Handler(Looper.getMainLooper());
    private Runnable m3Poll;
    private PluginCall m3Call;

    private File m3Dir() { File d = new File(getContext().getCacheDir(), "m3"); d.mkdirs(); return d; }

    @PluginMethod
    public void m3Reset(PluginCall call) {
        File[] fs = m3Dir().listFiles();
        if (fs != null) for (File f : fs) f.delete();
        call.resolve();
    }

    @PluginMethod
    public void m3Cache(PluginCall call) {
        try {
            String name = call.getString("name", "");
            if (!name.matches("[a-z0-9_.]{1,40}")) { call.reject("bad name"); return; }
            byte[] b = Base64.decode(call.getString("data", ""), Base64.DEFAULT);
            try (FileOutputStream os = new FileOutputStream(new File(m3Dir(), name), !call.getBoolean("first", false))) { os.write(b); }
            call.resolve();
        } catch (Throwable e) { call.reject("m3Cache " + e); }
    }

    @PluginMethod
    public void m3Cancel(PluginCall call) {
        m3H.post(() -> { PluginCall c = m3Call; try { if (m3 != null) m3.cancel(); } catch (Throwable t) { } m3Stop(); if (c != null) c.reject("cancel"); });
        call.resolve();
    }

    @PluginMethod
    public void m3Export(PluginCall call) {
        m3H.post(() -> { try { m3Start(call); } catch (Throwable e) { m3 = null; call.reject("m3 start " + e); } });
    }

    private void m3Start(PluginCall call) throws Exception {
        if (m3 != null) { call.reject("m3 busy"); return; }
        final File dir = m3Dir();
        final int w = call.getInt("w", 1080), h = call.getInt("h", 1920), kbps = call.getInt("kbps", 12000);
        final int fps = call.getInt("fps", 30);
        m3Fps = Math.max(1, fps);
        m3Enh = call.getObject("enh", null);
        brEnhNote = "";
        // v133 Overlay: video layers are composited on the main video FIRST, then look, effects and transitions run on the
        // whole picture (composition effects), then the text layer. (Clip-level effects under layers made the main video
        // run ~1 s late on the virtual phone; the composition way is exact.) The page draws in the same order.
        final JSArray lys = call.getArray("layers");
        final boolean hasLy = lys != null && lys.length() > 0;
        java.util.List<androidx.media3.common.Effect> mainFx = new ArrayList<>();
        final String fxName0 = call.getString("fx", "");
        if (fxName0 != null && !fxName0.isEmpty()) brAddFx(mainFx, new org.json.JSONObject(brRead(new File(dir, fxName0))).put("dir", dir.getPath()));
        m3Fit = call.getBoolean("fit", false);
        java.util.List<androidx.media3.transformer.EditedMediaItem> items = m3Items(call.getArray("clips"), w, h, false, null);
        // text layer: PNG pictures, each one shown from its frame number until the next one
        JSArray ov = call.getArray("ovl");
        final int n = ov == null ? 0 : ov.length();
        final int[] ovF = new int[n];
        final String[] ovN = new String[n];
        for (int i = 0; i < n; i++) { org.json.JSONObject o = ov.getJSONObject(i); ovF[i] = o.getInt("f"); ovN[i] = o.getString("n"); }
        java.util.List<androidx.media3.common.Effect> comp = new ArrayList<>();
        // v110: looks, effects and transitions (our own GLSL, sent by the page), before the text layer
        comp.addAll(mainFx);
        if (n > 0) {
            androidx.media3.effect.BitmapOverlay bo = new androidx.media3.effect.BitmapOverlay() {
                int cur = -1; Bitmap bmp;
                @Override public Bitmap getBitmap(long presentationTimeUs) {
                    int f = (int) Math.round(presentationTimeUs * fps / 1e6);
                    int lo = 0, hi = n - 1, k = 0;
                    while (lo <= hi) { int m = (lo + hi) >>> 1; if (ovF[m] <= f) { k = m; lo = m + 1; } else hi = m - 1; }
                    if (k != cur || bmp == null) {
                        BitmapFactory.Options op = new BitmapFactory.Options();
                        op.inPreferredConfig = Bitmap.Config.ARGB_8888;
                        Bitmap nb = BitmapFactory.decodeFile(new File(dir, ovN[k]).getPath(), op);
                        if (nb != null) { bmp = nb; cur = k; }
                        if (bmp == null) bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    }
                    return bmp;
                }
            };
            comp.add(new androidx.media3.effect.OverlayEffect(com.google.common.collect.ImmutableList.of(bo)));
        }
        androidx.media3.transformer.Composition composition = m3Compose(items, lys, w, h, false, comp);
        final File vOut = new File(dir, "m3_video.mp4");
        vOut.delete();
        final String aacName = call.getString("aac", "");
        final JSArray sizes = call.getArray("sizes");
        final byte[] asc = Base64.decode(call.getString("asc", ""), Base64.DEFAULT);
        final int sr = call.getInt("sr", 48000), ch = call.getInt("ch", 2);
        androidx.media3.transformer.Transformer t = new androidx.media3.transformer.Transformer.Builder(getContext())
            .setVideoMimeType(androidx.media3.common.MimeTypes.VIDEO_H264)
            .setEncoderFactory(new androidx.media3.transformer.DefaultEncoderFactory.Builder(getContext())
                .setRequestedVideoEncoderSettings(new androidx.media3.transformer.VideoEncoderSettings.Builder().setBitrate(kbps * 1000).build())
                .setEnableFallback(true).build())
            .addListener(new androidx.media3.transformer.Transformer.Listener() {
                @Override public void onCompleted(androidx.media3.transformer.Composition c, androidx.media3.transformer.ExportResult r) {
                    m3Stop();
                    new Thread(() -> {
                        try {
                            File fin = new File(dir, "m3_out.mp4");
                            m3Mux(vOut, aacName.isEmpty() ? null : new File(dir, aacName), sizes, asc, sr, ch, fin);
                            tmp = fin;
                            JSObject o = new JSObject();
                            o.put("size", fin.length());
                            o.put("enh", brEnhNote.isEmpty() || brEnhNote.startsWith("off") ? brEnhNote : "on " + brEnhNote);
                            call.resolve(o);
                        } catch (Throwable e) { call.reject("m3 mux " + e); }
                    }).start();
                }
                @Override public void onError(androidx.media3.transformer.Composition c, androidx.media3.transformer.ExportResult r, androidx.media3.transformer.ExportException e) {
                    m3Stop();
                    call.reject("m3 " + e.errorCode + " " + e.getMessage() + (e.getCause() != null ? " / " + e.getCause() : ""));
                }
            }).build();
        m3 = t;
        m3Call = call;
        t.start(composition, vOut.getPath());
        final androidx.media3.transformer.ProgressHolder ph = new androidx.media3.transformer.ProgressHolder();
        m3Poll = new Runnable() {
            @Override public void run() {
                if (m3 == null) return;
                try {
                    if (m3.getProgress(ph) == androidx.media3.transformer.Transformer.PROGRESS_STATE_AVAILABLE) {
                        JSObject o = new JSObject(); o.put("p", ph.progress); notifyListeners("m3prog", o);
                    }
                } catch (Throwable e) { }
                m3H.postDelayed(this, 400);
            }
        };
        m3H.postDelayed(m3Poll, 400);
    }

    private void m3Stop() { m3 = null; m3Call = null; if (m3Poll != null) m3H.removeCallbacks(m3Poll); }

    // video from Media3 + the page's AAC frames -> one MP4
    private static void m3Mux(File video, File aac, JSArray sizes, byte[] asc, int sr, int ch, File out) throws Exception {
        out.delete();
        MediaExtractor ex = new MediaExtractor();
        ex.setDataSource(video.getPath());
        int vi = -1;
        for (int i = 0; i < ex.getTrackCount(); i++) { String m = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME); if (m != null && m.startsWith("video/")) { vi = i; break; } }
        if (vi < 0) throw new RuntimeException("no video track");
        ex.selectTrack(vi);
        android.media.MediaMuxer mm = new android.media.MediaMuxer(out.getPath(), android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        MediaFormat vf = ex.getTrackFormat(vi);
        // Media3 encodes a portrait video lying down and marks the turn; keep that mark or the video comes out sideways
        if (vf.containsKey(MediaFormat.KEY_ROTATION)) mm.setOrientationHint(vf.getInteger(MediaFormat.KEY_ROTATION));
        int vt = mm.addTrack(vf);
        int at = -1;
        byte[] ab = null;
        if (aac != null && aac.exists() && sizes != null && sizes.length() > 0 && asc.length > 0) {
            MediaFormat af = MediaFormat.createAudioFormat("audio/mp4a-latm", sr, ch);
            af.setByteBuffer("csd-0", ByteBuffer.wrap(asc));
            af.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            af.setInteger(MediaFormat.KEY_BIT_RATE, 160000);
            at = mm.addTrack(af);
            ab = new byte[(int) aac.length()];
            try (FileInputStream in = new FileInputStream(aac)) { int o = 0, r; while (o < ab.length && (r = in.read(ab, o, ab.length - o)) > 0) o += r; }
        }
        mm.start();
        ByteBuffer buf = ByteBuffer.allocateDirect(8 * 1024 * 1024);
        MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
        while (true) {
            buf.clear();
            int sz = ex.readSampleData(buf, 0);
            if (sz < 0) break;
            bi.set(0, sz, ex.getSampleTime(), (ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
            mm.writeSampleData(vt, buf, bi);
            ex.advance();
        }
        ex.release();
        if (at >= 0) {
            int o = 0;
            for (int i = 0; i < sizes.length(); i++) {
                int sz = sizes.getInt(i);
                if (sz <= 0 || o + sz > ab.length) break;
                ByteBuffer d = ByteBuffer.allocateDirect(sz); d.put(ab, o, sz); d.flip();
                bi.set(0, sz, Math.round(i * 1024 * 1e6 / sr), 0);
                mm.writeSampleData(at, d, bi);
                o += sz;
            }
        }
        mm.stop();
        mm.release();
    }
    private File tmp;
    private JSObject pendingShare;

    @Override
    public void load() {
        Intent it = getActivity().getIntent();
        if (it != null) takeShare(it);
    }

    @Override
    protected void handleOnNewIntent(Intent intent) {
        super.handleOnNewIntent(intent);
        takeShare(intent);
    }

    private void takeShare(Intent it) {
        try {
            if (!Intent.ACTION_SEND.equals(it.getAction())) return;
            Uri u = it.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u == null) return;
            it.setAction(Intent.ACTION_MAIN); // do not open the same file again after a restart
            if (getActivity() instanceof MainActivity) ((MainActivity) getActivity()).hideHome();
            deliver(u, it.getType(), null);
        } catch (Exception e) {
            JSObject d = new JSObject();
            d.put("error", String.valueOf(e));
            notifyListeners("shared", d, true);
        }
    }

    /** A song or video for the editor (shared from another app, or picked on the start screen). Copied in the background. */
    public void deliver(final Uri u, final String mimeHint, final String want) {
        new Thread(() -> {
            try {
                ContentResolver cr = getContext().getContentResolver();
                String mime = mimeHint;
                String crMime = cr.getType(u);
                if (crMime != null) mime = crMime;
                String name = "shared";
                try (Cursor c = cr.query(u, new String[] { OpenableColumns.DISPLAY_NAME }, null, null, null)) {
                    if (c != null && c.moveToFirst()) {
                        String n = c.getString(0);
                        if (n != null && n.length() > 0) name = n;
                    }
                } catch (Exception ignored) {}
                // tell the page right away which editor to open (it shows it and hides the start screen while the file is copied)
                JSObject pr = new JSObject();
                pr.put("name", name);
                pr.put("mime", mime == null ? "" : mime);
                if (want != null) pr.put("want", want);
                notifyListeners("prep", pr, false);
                File dir = new File(getContext().getCacheDir(), "shared");
                if (dir.exists()) {
                    File[] old = dir.listFiles();
                    if (old != null) for (File f : old) f.delete();
                }
                dir.mkdirs();
                String safe = name.replaceAll("[^A-Za-z0-9._ -]", "_");
                File out = new File(dir, System.currentTimeMillis() + "_" + safe);
                try (InputStream in = cr.openInputStream(u); OutputStream os = new FileOutputStream(out)) {
                    byte[] b = new byte[1 << 16];
                    int n;
                    while ((n = in.read(b)) > 0) os.write(b, 0, n);
                }
                JSObject d = new JSObject();
                d.put("path", out.getAbsolutePath());
                d.put("name", name);
                d.put("mime", mime == null ? "" : mime);
                if (want != null) d.put("want", want);
                pendingShare = d;
                notifyListeners("shared", d, true);
            } catch (Exception e) {
                JSObject d = new JSObject();
                d.put("error", String.valueOf(e));
                notifyListeners("shared", d, true);
            }
        }).start();
    }

    /** The page's file buttons open BeatReel's own gallery: kind video|media|image|music, multi, target = input id. */
    @PluginMethod
    public void gallery(PluginCall call) {
        if (getActivity() instanceof MainActivity) ((MainActivity) getActivity()).openGallery(call.getString("kind", "video"), Boolean.TRUE.equals(call.getBoolean("multi", false)), call.getString("target", "vf"));
        call.resolve();
    }

    /** v175: the chosen files as they are in the phone's library (content address + size), without a copy: event "picked" */
    public void deliverRefs(final java.util.List<GalleryView.Item> items, final String target) {
        new Thread(() -> {
            JSArray arr = new JSArray();
            for (GalleryView.Item it : items) {
                long n = 0;
                try (android.content.res.AssetFileDescriptor d = getContext().getContentResolver().openAssetFileDescriptor(it.uri, "r")) { if (d != null) n = d.getLength(); } catch (Exception ignored) { }
                JSObject f = new JSObject();
                f.put("path", it.uri.toString());
                f.put("name", it.name == null ? "file" : it.name);
                f.put("mime", it.mime == null ? (it.image ? "image/jpeg" : "video/mp4") : it.mime);
                f.put("size", Math.max(0, n));
                arr.put(f);
            }
            JSObject d = new JSObject();
            d.put("target", target);
            d.put("files", arr);
            notifyListeners("picked", d, false);
        }).start();
    }

    @PluginMethod
    public void openProg(PluginCall call) {
        if (getActivity() instanceof MainActivity) ((MainActivity) getActivity()).openProg(call.getInt("p", 0), call.getInt("k", 1), call.getInt("n", 1));
        call.resolve();
    }

    /** a file of the app's own page (fx/blank.mp4) as a phone path, for Media3 */
    @PluginMethod
    public void assetFile(PluginCall call) {
        String name = call.getString("name", "");
        try {
            File out = new File(getContext().getCacheDir(), "asset_" + name.replaceAll("[^A-Za-z0-9._-]", "_"));
            if (!out.exists() || out.length() == 0) try (InputStream in = getContext().getAssets().open("public/" + name); OutputStream os = new FileOutputStream(out)) {
                byte[] b = new byte[1 << 14]; int n;
                while ((n = in.read(b)) > 0) os.write(b, 0, n);
            }
            JSObject o = new JSObject();
            o.put("path", out.getAbsolutePath());
            call.resolve(o);
        } catch (Exception e) { call.reject("asset " + e); }
    }

    /** Several files for one page input (gallery or file picker). Copied in the background, then event "picked". */
    public void deliverMany(final java.util.List<Uri> us, final java.util.List<String> mimes, final String target) {
        if (us == null || us.isEmpty()) {
            JSObject d = new JSObject();
            d.put("target", target);
            d.put("files", new JSArray());
            notifyListeners("picked", d, false);
            return;
        }
        JSObject pr = new JSObject();
        pr.put("target", target);
        pr.put("n", us.size());
        notifyListeners("pickprep", pr, false);
        new Thread(() -> {
            JSArray arr = new JSArray();
            String err = null;
            try {
                ContentResolver cr = getContext().getContentResolver();
                File dir = new File(getContext().getCacheDir(), "picked");
                // v132: never empty the folder on a new pick: the project still plays and saves from the files picked before
                // (the 2nd video of 'Two layers' deleted the main video's file -> ERROR_CODE_IO_FILE_NOT_FOUND on his P20).
                // Only files older than 12 hours are removed; Android can also clear the cache when space is low.
                if (dir.exists()) {
                    File[] old = dir.listFiles();
                    long lim = System.currentTimeMillis() - 12L * 3600 * 1000;
                    if (old != null) for (File f : old) if (f.lastModified() < lim) f.delete();
                }
                dir.mkdirs();
                for (int k = 0; k < us.size(); k++) {
                    Uri u = us.get(k);
                    try {
                        String mime = mimes != null && k < mimes.size() ? mimes.get(k) : null;
                        String crMime = cr.getType(u);
                        if (crMime != null) mime = crMime;
                        String name = "file";
                        try (Cursor c = cr.query(u, new String[] { OpenableColumns.DISPLAY_NAME }, null, null, null)) {
                            if (c != null && c.moveToFirst()) { String n = c.getString(0); if (n != null && n.length() > 0) name = n; }
                        } catch (Exception ignored) {}
                        String safe = name.replaceAll("[^A-Za-z0-9._ -]", "_");
                        File out = new File(dir, System.currentTimeMillis() + "_" + k + "_" + safe);
                        try (InputStream in = cr.openInputStream(u); OutputStream os = new FileOutputStream(out)) {
                            byte[] b = new byte[1 << 16];
                            int n;
                            while ((n = in.read(b)) > 0) os.write(b, 0, n);
                        }
                        JSObject f = new JSObject();
                        f.put("path", out.getAbsolutePath());
                        f.put("name", name);
                        f.put("mime", mime == null ? "" : mime);
                        arr.put(f);
                    } catch (Exception e) { err = String.valueOf(e); }
                }
            } catch (Exception e) { err = String.valueOf(e); }
            JSObject d = new JSObject();
            d.put("target", target);
            d.put("files", arr);
            if (err != null) d.put("error", err);
            notifyListeners("picked", d, false);
        }).start();
    }

    /** The editor page asks for the native start screen (its "Home" button), or hides it (tests). */
    @PluginMethod
    public void showHome(PluginCall call) {
        if (getActivity() instanceof MainActivity) ((MainActivity) getActivity()).showHome();
        call.resolve();
    }

    @PluginMethod
    public void hideHome(PluginCall call) {
        if (getActivity() instanceof MainActivity) ((MainActivity) getActivity()).hideHome();
        call.resolve();
    }

    @PluginMethod
    public void getShared(PluginCall call) {
        JSObject r = new JSObject();
        if (pendingShare != null) r.put("file", pendingShare);
        pendingShare = null;
        call.resolve(r);
    }

    // ---- saving a video, sent from the page in base64 parts ----

    @PluginMethod
    public void fileStart(PluginCall call) {
        try {
            File dir = new File(getContext().getCacheDir(), "out");
            dir.mkdirs();
            File[] old = dir.listFiles();
            if (old != null) for (File f : old) f.delete();
            tmp = new File(dir, "video.tmp");
            new FileOutputStream(tmp).close();
            call.resolve();
        } catch (Exception e) {
            call.reject(String.valueOf(e));
        }
    }

    @PluginMethod
    public void fileAppend(PluginCall call) {
        try {
            if (tmp == null) { call.reject("no file"); return; }
            byte[] b = Base64.decode(call.getString("data", ""), Base64.DEFAULT);
            try (FileOutputStream os = new FileOutputStream(tmp, true)) { os.write(b); }
            call.resolve();
        } catch (Exception e) {
            call.reject(String.valueOf(e));
        }
    }

    @PluginMethod
    public void fileSave(PluginCall call) {
        if (Build.VERSION.SDK_INT < 29 && getPermissionState("storage") != PermissionState.GRANTED) {
            requestPermissionForAlias("storage", call, "storageBack");
            return;
        }
        doSave(call);
    }

    @PermissionCallback
    private void storageBack(PluginCall call) {
        if (getPermissionState("storage") == PermissionState.GRANTED) doSave(call);
        else call.reject("denied");
    }

    private void doSave(PluginCall call) {
        try {
            if (tmp == null || !tmp.exists()) { call.reject("no file"); return; }
            String name = call.getString("name", "beatreel_video.mp4");
            String mime = call.getString("mime", "video/mp4");
            Context ctx = getContext();
            String where;
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Video.Media.DISPLAY_NAME, name);
                v.put(MediaStore.Video.Media.MIME_TYPE, mime);
                v.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/BeatReel");
                v.put(MediaStore.Video.Media.IS_PENDING, 1);
                ContentResolver cr = ctx.getContentResolver();
                Uri u = cr.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
                if (u == null) { call.reject("insert failed"); return; }
                try (InputStream in = new FileInputStream(tmp); OutputStream os = cr.openOutputStream(u)) {
                    copy(in, os);
                }
                v.clear();
                v.put(MediaStore.Video.Media.IS_PENDING, 0);
                cr.update(u, v, null, null);
                where = u.toString();
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "BeatReel");
                dir.mkdirs();
                File out = new File(dir, name);
                try (InputStream in = new FileInputStream(tmp); OutputStream os = new FileOutputStream(out)) {
                    copy(in, os);
                }
                tmp.delete();
                tmp = null;
                // Android 9 and older: the gallery gives the file a content:// address, needed to share it to other apps
                final String path = out.getAbsolutePath();
                final AtomicBoolean done = new AtomicBoolean(false);
                MediaScannerConnection.scanFile(ctx, new String[] { path }, new String[] { mime }, (p, u) -> {
                    if (done.getAndSet(true)) return;
                    JSObject r = new JSObject();
                    r.put("uri", u != null ? u.toString() : path);
                    call.resolve(r);
                });
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    if (done.getAndSet(true)) return;
                    JSObject r = new JSObject();
                    r.put("uri", path);
                    call.resolve(r);
                }, 5000);
                return;
            }
            tmp.delete();
            tmp = null;
            JSObject r = new JSObject();
            r.put("uri", where);
            call.resolve(r);
        } catch (Exception e) {
            call.reject(String.valueOf(e));
        }
    }

    private static void copy(InputStream in, OutputStream os) throws Exception {
        byte[] b = new byte[1 << 16];
        int n;
        while ((n = in.read(b)) > 0) os.write(b, 0, n);
    }

    // ---- keep the screen on while a video is being made ----

    @PluginMethod
    public void keepOn(PluginCall call) {
        final boolean on = Boolean.TRUE.equals(call.getBoolean("on", true));
        getActivity().runOnUiThread(() -> {
            try {
                if (on) getActivity().getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getActivity().getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            } catch (Exception e) { }
        });
        call.resolve();
    }

    // v127: short DIRECT vibration when the picture snaps in Edit (centre, frame edges, 100%, full frame, ruler at 0/90/180).
    // The v126 touch tick followed the phone's touch-vibration setting, which is off on his Huawei, so nothing was felt.
    @PluginMethod
    public void haptic(PluginCall call) {
        int ms = call.getInt("ms", 30);
        if (ms < 5) ms = 5; if (ms > 80) ms = 80;
        try {
            android.os.Vibrator vb = (android.os.Vibrator) getContext().getSystemService(Context.VIBRATOR_SERVICE);
            if (vb != null && vb.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= 26) vb.vibrate(android.os.VibrationEffect.createOneShot(ms, android.os.VibrationEffect.DEFAULT_AMPLITUDE));
                else vb.vibrate(ms);
            }
        } catch (Exception e) { }
        call.resolve();
    }

    // ---- share the saved video to another app ----

    static final String[][] SHARE_APPS = {
        { "tiktok", "TikTok", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill" },
        { "instagram", "Instagram", "com.instagram.android" },
        { "whatsapp", "WhatsApp", "com.whatsapp", "com.whatsapp.w4b" },
        { "youtube", "YouTube", "com.google.android.youtube" },
        { "facebook", "Facebook", "com.facebook.katana", "com.facebook.lite" },
        { "snapchat", "Snapchat", "com.snapchat.android" },
    };

    /** Which of these apps are installed, with their own icon (drawn by the phone, not by us). */
    @PluginMethod
    public void shareApps(PluginCall call) {
        PackageManager pm = getContext().getPackageManager();
        JSArray list = new JSArray();
        for (String[] a : SHARE_APPS) {
            for (int k = 2; k < a.length; k++) {
                try {
                    pm.getApplicationInfo(a[k], 0);
                    JSObject o = new JSObject();
                    o.put("id", a[0]);
                    o.put("name", a[1]);
                    o.put("pkg", a[k]);
                    o.put("icon", iconOf(pm, a[k]));
                    list.put(o);
                    break;
                } catch (Exception ignored) { }
            }
        }
        JSObject r = new JSObject();
        r.put("apps", list);
        call.resolve(r);
    }

    private static String iconOf(PackageManager pm, String pkg) {
        try {
            Drawable d = pm.getApplicationIcon(pkg);
            Bitmap b = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            d.setBounds(0, 0, 128, 128);
            d.draw(cv);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.PNG, 100, bo);
            return "data:image/png;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    /** Opens the app (pkg) with the video ready to post, or the phone's share list when pkg is empty. */
    @PluginMethod
    public void share(PluginCall call) {
        String uri = call.getString("uri", "");
        String pkg = call.getString("pkg", "");
        if (uri == null || uri.isEmpty()) { call.reject("no video"); return; }
        try {
            Uri u = uri.startsWith("/") ? Uri.fromFile(new File(uri)) : Uri.parse(uri);
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("video/mp4");
            i.putExtra(Intent.EXTRA_STREAM, u);
            i.setClipData(ClipData.newRawUri("", u));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (pkg != null && !pkg.isEmpty()) {
                i.setPackage(pkg);
                try {
                    getActivity().startActivity(i);
                    call.resolve();
                    return;
                } catch (Exception notThere) {
                    i.setPackage(null);
                }
            }
            Intent ch = Intent.createChooser(i, "Share video");
            ch.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getActivity().startActivity(ch);
            call.resolve();
        } catch (Exception e) {
            call.reject(String.valueOf(e));
        }
    }

    // ---- video encoder of the phone (MediaCodec, hardware when the phone has it) ----
    // The page sends each finished picture (JPEG); it is drawn with OpenGL on the encoder's input surface
    // with an exact time stamp, and the H.264 data goes back to the page, which writes the MP4 as before.
    private MediaCodec enc;
    private Surface encSurf;
    private android.opengl.EGLDisplay eDpy = EGL14.EGL_NO_DISPLAY;
    private android.opengl.EGLContext eCtx = EGL14.EGL_NO_CONTEXT;
    private android.opengl.EGLSurface eSurf = EGL14.EGL_NO_SURFACE;
    private int glProg, glTex, encW, encH, encFps, glAP, glAT;
    private boolean texInit, cfgSent;
    private Bitmap encBmp;
    private byte[] encCfg;
    private FloatBuffer quad;
    private final MediaCodec.BufferInfo encInfo = new MediaCodec.BufferInfo();

    @PluginMethod
    public void encStart(PluginCall call) {
        encRelease();
        try {
            encW = call.getInt("w", 720);
            encH = call.getInt("h", 1280);
            encFps = call.getInt("fps", 30);
            int kbps = call.getInt("kbps", 7000);
            MediaFormat f = MediaFormat.createVideoFormat("video/avc", encW, encH);
            f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            f.setInteger(MediaFormat.KEY_BIT_RATE, kbps * 1000);
            f.setInteger(MediaFormat.KEY_FRAME_RATE, encFps);
            f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
            enc = MediaCodec.createEncoderByType("video/avc");
            enc.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            encSurf = enc.createInputSurface();
            enc.start();
            // OpenGL on the encoder surface
            eDpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] ver = new int[2];
            if (!EGL14.eglInitialize(eDpy, ver, 0, ver, 1)) throw new RuntimeException("egl init");
            int[] attr = { EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, 0x3142 /* EGL_RECORDABLE_ANDROID */, 1, EGL14.EGL_NONE };
            android.opengl.EGLConfig[] cfg = new android.opengl.EGLConfig[1];
            int[] n = new int[1];
            if (!EGL14.eglChooseConfig(eDpy, attr, 0, cfg, 0, 1, n, 0) || n[0] < 1) throw new RuntimeException("egl config");
            eCtx = EGL14.eglCreateContext(eDpy, cfg[0], EGL14.EGL_NO_CONTEXT, new int[] { EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE }, 0);
            if (eCtx == null || eCtx == EGL14.EGL_NO_CONTEXT) throw new RuntimeException("egl context");
            eSurf = EGL14.eglCreateWindowSurface(eDpy, cfg[0], encSurf, new int[] { EGL14.EGL_NONE }, 0);
            if (eSurf == null || eSurf == EGL14.EGL_NO_SURFACE) throw new RuntimeException("egl surface");
            if (!EGL14.eglMakeCurrent(eDpy, eSurf, eSurf, eCtx)) throw new RuntimeException("egl current");
            int vs = shader(GLES20.GL_VERTEX_SHADER, "attribute vec4 aP;attribute vec2 aT;varying vec2 vT;void main(){gl_Position=aP;vT=aT;}");
            int fs = shader(GLES20.GL_FRAGMENT_SHADER, "precision mediump float;varying vec2 vT;uniform sampler2D uS;void main(){gl_FragColor=texture2D(uS,vT);}");
            glProg = GLES20.glCreateProgram();
            GLES20.glAttachShader(glProg, vs);
            GLES20.glAttachShader(glProg, fs);
            GLES20.glLinkProgram(glProg);
            int[] ok = new int[1];
            GLES20.glGetProgramiv(glProg, GLES20.GL_LINK_STATUS, ok, 0);
            if (ok[0] == 0) throw new RuntimeException("gl link");
            glAP = GLES20.glGetAttribLocation(glProg, "aP");
            glAT = GLES20.glGetAttribLocation(glProg, "aT");
            int[] t = new int[1];
            GLES20.glGenTextures(1, t, 0);
            glTex = t[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, glTex);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            // x, y, u, v : the first row of the picture is the top of the video
            float[] q = { -1, -1, 0, 1,  1, -1, 1, 1,  -1, 1, 0, 0,  1, 1, 1, 0 };
            quad = ByteBuffer.allocateDirect(q.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            quad.put(q).position(0);
            texInit = false;
            cfgSent = false;
            encCfg = null;
            JSObject r = new JSObject();
            r.put("name", enc.getName());
            call.resolve(r);
        } catch (Throwable e) {
            encRelease();
            call.reject("encStart " + e);
        }
    }

    // Which picture sizes the phone's H.264 encoder can make at 30 fps (the export quality panel greys out the others).
    // Same encoder as encStart (createEncoderByType), so the answer matches what the export will use.
    @PluginMethod
    public void encCaps(PluginCall call) {
        MediaCodec m = null;
        try {
            m = MediaCodec.createEncoderByType("video/avc");
            MediaCodecInfo.VideoCapabilities vc = m.getCodecInfo().getCapabilitiesForType("video/avc").getVideoCapabilities();
            JSArray sizes = call.getArray("sizes");
            JSArray ok = new JSArray();
            if (sizes != null) {
                for (int i = 0; i < sizes.length(); i++) {
                    boolean y;
                    try {
                        org.json.JSONArray s = sizes.getJSONArray(i);
                        y = vc.areSizeAndRateSupported(s.getInt(0), s.getInt(1), 30);
                    } catch (Throwable t) { y = false; }
                    ok.put(y);
                }
            }
            JSObject r = new JSObject();
            r.put("ok", ok);
            r.put("name", m.getName());
            r.put("maxW", vc.getSupportedWidths().getUpper());
            r.put("maxH", vc.getSupportedHeights().getUpper());
            call.resolve(r);
        } catch (Throwable e) {
            call.reject("encCaps " + e);
        } finally {
            if (m != null) { try { m.release(); } catch (Throwable t) { } }
        }
    }

    private static int shader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("gl shader " + GLES20.glGetShaderInfoLog(s));
        return s;
    }

    @PluginMethod
    public void encFrame(PluginCall call) {
        try {
            if (enc == null) { call.reject("no encoder"); return; }
            String d = call.getString("d", "");
            int i = call.getInt("i", 0);
            byte[] jpg = Base64.decode(d, Base64.DEFAULT);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inMutable = true;
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap b = null;
            if (encBmp != null) {
                o.inBitmap = encBmp;
                try { b = BitmapFactory.decodeByteArray(jpg, 0, jpg.length, o); } catch (IllegalArgumentException ex) { b = null; }
            }
            if (b == null) { o.inBitmap = null; b = BitmapFactory.decodeByteArray(jpg, 0, jpg.length, o); }
            if (b == null) { call.reject("bad picture"); return; }
            encBmp = b;
            if (!EGL14.eglMakeCurrent(eDpy, eSurf, eSurf, eCtx)) throw new RuntimeException("egl current");
            GLES20.glViewport(0, 0, encW, encH);
            GLES20.glUseProgram(glProg);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, glTex);
            if (!texInit) { GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0); texInit = true; }
            else GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, b);
            quad.position(0);
            GLES20.glVertexAttribPointer(glAP, 2, GLES20.GL_FLOAT, false, 16, quad);
            GLES20.glEnableVertexAttribArray(glAP);
            quad.position(2);
            GLES20.glVertexAttribPointer(glAT, 2, GLES20.GL_FLOAT, false, 16, quad);
            GLES20.glEnableVertexAttribArray(glAT);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            int ge = GLES20.glGetError();
            if (ge != GLES20.GL_NO_ERROR) throw new RuntimeException("gl error " + ge);
            EGLExt.eglPresentationTimeANDROID(eDpy, eSurf, i * 1000000000L / encFps);
            if (!EGL14.eglSwapBuffers(eDpy, eSurf)) throw new RuntimeException("egl swap");
            call.resolve(encDrain(false));
        } catch (Throwable e) {
            call.reject("encFrame " + e);
        }
    }

    private JSObject encDrain(boolean end) {
        JSArray out = new JSArray();
        int idle = 0;
        while (true) {
            int ix = enc.dequeueOutputBuffer(encInfo, end ? 10000 : 0);
            if (ix == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!end || ++idle > 500) break;
                continue;
            }
            if (ix == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                try {
                    MediaFormat nf = enc.getOutputFormat();
                    ByteBuffer a = nf.getByteBuffer("csd-0"), b2 = nf.getByteBuffer("csd-1");
                    if (a != null) {
                        byte[] x = new byte[a.remaining() + (b2 != null ? b2.remaining() : 0)];
                        int n0 = a.remaining();
                        a.duplicate().get(x, 0, n0);
                        if (b2 != null) b2.duplicate().get(x, n0, b2.remaining());
                        encCfg = x;
                    }
                } catch (Exception ignored) { }
                continue;
            }
            if (ix < 0) continue;
            idle = 0;
            ByteBuffer bb = enc.getOutputBuffer(ix);
            if (bb != null && encInfo.size > 0) {
                byte[] a = new byte[encInfo.size];
                bb.position(encInfo.offset);
                bb.get(a, 0, encInfo.size);
                if ((encInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) { if (encCfg == null) encCfg = a; }
                else {
                    JSObject o = new JSObject();
                    o.put("d", Base64.encodeToString(a, Base64.NO_WRAP));
                    o.put("t", encInfo.presentationTimeUs);
                    o.put("k", (encInfo.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0);
                    out.put(o);
                }
            }
            boolean eos = (encInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
            enc.releaseOutputBuffer(ix, false);
            if (eos) break;
        }
        JSObject r = new JSObject();
        r.put("out", out);
        if (encCfg != null && !cfgSent) { r.put("cfg", Base64.encodeToString(encCfg, Base64.NO_WRAP)); cfgSent = true; }
        return r;
    }

    @PluginMethod
    public void encEnd(PluginCall call) {
        try {
            if (enc == null) { call.reject("no encoder"); return; }
            enc.signalEndOfInputStream();
            JSObject r = encDrain(true);
            encRelease();
            call.resolve(r);
        } catch (Throwable e) {
            encRelease();
            call.reject("encEnd " + e);
        }
    }

    @PluginMethod
    public void encAbort(PluginCall call) {
        encRelease();
        call.resolve();
    }

    private void encRelease() {
        try { if (enc != null) { try { enc.stop(); } catch (Exception ignored) { } enc.release(); } } catch (Exception ignored) { }
        enc = null;
        try {
            if (eDpy != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(eDpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (eSurf != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eDpy, eSurf);
                if (eCtx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eDpy, eCtx);
            }
        } catch (Exception ignored) { }
        eSurf = EGL14.EGL_NO_SURFACE;
        eCtx = EGL14.EGL_NO_CONTEXT;
        eDpy = EGL14.EGL_NO_DISPLAY;
        try { if (encSurf != null) encSurf.release(); } catch (Exception ignored) { }
        encSurf = null;
        encBmp = null;
    }

    // ---- ✂️ Auto split: the phone's own decoder reads every picture of the video (no web player, no seeking) ----
    // Per picture it keeps a tiny 64x36 colour sample and returns numbers; the page decides where the cuts are.
    private final AtomicBoolean shotStop = new AtomicBoolean(false);
    private final ArrayList<int[]> shotTh = new ArrayList<>();
    private final ArrayList<Long> shotThT = new ArrayList<>();
    private int shotThW = 96, shotThH = 54, shotRot = 0;
    private static final int GW = 64, GH = 36, RING = 10;

    @PluginMethod
    public void shotScan(PluginCall call) {
        final String path = call.getString("path", "");
        shotStop.set(false);
        new Thread(() -> {
            try { call.resolve(shotRun(path)); }
            catch (Throwable e) { call.reject("shots " + e); }
        }).start();
    }

    @PluginMethod
    public void shotCancel(PluginCall call) { shotStop.set(true); call.resolve(); }

    /** Small JPEG pictures for the given times (seconds), taken from the last scan. */
    /** v173: one full-size picture of a video at time t (Freeze on a layer) */
    @PluginMethod
    public void frameAt(PluginCall call) {
        final String path = call.getString("path", "");
        final double t = call.getDouble("t", 0d);
        new Thread(() -> {
            android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
            try {
                if (path.startsWith("content:")) r.setDataSource(getContext(), Uri.parse(path));
                else r.setDataSource(path.startsWith("file:") ? Uri.parse(path).getPath() : path);
                Bitmap b = r.getFrameAtTime(Math.round(t * 1e6), android.media.MediaMetadataRetriever.OPTION_CLOSEST);
                if (b == null) { call.reject("no frame"); return; }
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                b.compress(Bitmap.CompressFormat.JPEG, 96, bo);
                JSObject o = new JSObject();
                o.put("w", b.getWidth()); o.put("h", b.getHeight());
                o.put("data", Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP));
                call.resolve(o);
            } catch (Throwable e) { call.reject("frame " + e); }
            finally { try { r.release(); } catch (Throwable e) { } }
        }).start();
    }

    // v200: small pictures of a video, for the film under the window of the strips. near = false: the closest key picture (quick);
    // near = true: exactly this moment. One reader stays open for the video that is being looked at.
    private MediaMetadataRetriever stR; private String stP = "";
    private final java.util.concurrent.ExecutorService stX = java.util.concurrent.Executors.newSingleThreadExecutor();
    @PluginMethod
    public void stripAt(PluginCall call) {
        final String path = call.getString("path", "");
        final double t = call.getDouble("t", 0d);
        final int h = Math.max(48, Math.min(400, call.getInt("h", 150)));
        final boolean near = Boolean.TRUE.equals(call.getBoolean("near", false));
        stX.execute(() -> {
            try {
                if (stR == null || !stP.equals(path)) {
                    if (stR != null) try { stR.release(); } catch (Exception ignored) { }
                    stR = new MediaMetadataRetriever(); stP = path;
                    if (path.startsWith("content:")) stR.setDataSource(getContext(), Uri.parse(path)); else stR.setDataSource(path.startsWith("file:") ? Uri.parse(path).getPath() : path);
                }
                int op = near ? MediaMetadataRetriever.OPTION_CLOSEST : MediaMetadataRetriever.OPTION_CLOSEST_SYNC;
                long us = Math.round(t * 1e6) + (near ? 0 : 1000);
                Bitmap b = Build.VERSION.SDK_INT >= 27 ? stR.getScaledFrameAtTime(us, op, h * 4, h) : stR.getFrameAtTime(us, op);
                if (b == null) { call.reject("no frame"); return; }
                if (b.getHeight() > h * 2) b = Bitmap.createScaledBitmap(b, Math.max(1, Math.round((float) h * b.getWidth() / b.getHeight())), h, true);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                b.compress(Bitmap.CompressFormat.JPEG, 82, bo);
                JSObject o = new JSObject();
                o.put("data", Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP));
                call.resolve(o);
            } catch (Throwable e) { try { if (stR != null) stR.release(); } catch (Throwable x) { } stR = null; stP = ""; call.reject("strip " + e); }
        });
    }

    @PluginMethod
    public void shotThumbs(PluginCall call) {
        JSArray out = new JSArray();
        try {
            JSArray ts = call.getArray("times");
            for (int k = 0; ts != null && k < ts.length() && k < 120; k++) {
                long want = Math.round(ts.getDouble(k) * 1e6);
                int best = -1; long bd = Long.MAX_VALUE;
                for (int i = 0; i < shotThT.size(); i++) { long d = Math.abs(shotThT.get(i) - want); if (d < bd) { bd = d; best = i; } }
                if (best < 0) { out.put(""); continue; }
                Bitmap b = Bitmap.createBitmap(shotTh.get(best), shotThW, shotThH, Bitmap.Config.ARGB_8888);
                if (shotRot != 0) { Matrix m = new Matrix(); m.postRotate(shotRot); b = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true); }
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                b.compress(Bitmap.CompressFormat.JPEG, 82, bo);
                out.put(Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP));
            }
            JSObject r = new JSObject();
            r.put("th", out);
            call.resolve(r);
        } catch (Throwable e) { call.reject("thumbs " + e); }
    }

    private static int clamp8(int v) { return v < 0 ? 0 : (v > 255 ? 255 : v); }

    private JSObject shotRun(String path) throws Exception {
        long t0 = System.currentTimeMillis();
        final boolean cu = path != null && path.startsWith("content:");
        if (path == null || path.length() == 0 || (!cu && !new File(path).exists())) throw new RuntimeException("no file");
        shotTh.clear(); shotThT.clear(); shotRot = 0;
        long durUs = 0;
        try {
            MediaMetadataRetriever mr = new MediaMetadataRetriever();
            if (cu) mr.setDataSource(getContext(), Uri.parse(path)); else mr.setDataSource(path);
            String r = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if (r != null) shotRot = ((Integer.parseInt(r) % 360) + 360) % 360;
            String d = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d != null) durUs = Long.parseLong(d) * 1000L;
            mr.release();
        } catch (Exception ignored) { }
        MediaExtractor ex = new MediaExtractor();
        MediaCodec dec = null;
        String decName = "";
        int fps = 0, vw = 0, vh = 0;
        // numbers per kept picture
        ArrayList<Double> T = new ArrayList<>(), Yl = new ArrayList<>(), SDl = new ArrayList<>(), D1 = new ArrayList<>();
        ArrayList<double[]> SP = new ArrayList<>();
        byte[][] ring = new byte[RING][];
        try {
            if (cu) ex.setDataSource(getContext(), Uri.parse(path), null); else ex.setDataSource(path);
            int tr = -1; MediaFormat fmt = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String m = f.getString(MediaFormat.KEY_MIME);
                if (m != null && m.startsWith("video/")) { tr = i; fmt = f; break; }
            }
            if (tr < 0) throw new RuntimeException("no video track");
            ex.selectTrack(tr);
            String mime = fmt.getString(MediaFormat.KEY_MIME);
            if (durUs <= 0 && fmt.containsKey(MediaFormat.KEY_DURATION)) durUs = fmt.getLong(MediaFormat.KEY_DURATION);
            if (fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) { try { fps = fmt.getInteger(MediaFormat.KEY_FRAME_RATE); } catch (Exception e2) { try { fps = Math.round(fmt.getFloat(MediaFormat.KEY_FRAME_RATE)); } catch (Exception ignored) { } } }
            vw = fmt.getInteger(MediaFormat.KEY_WIDTH); vh = fmt.getInteger(MediaFormat.KEY_HEIGHT);
            // ask the decoder to go as fast as it can (not real time); some phones refuse these keys, then plain settings
            dec = MediaCodec.createDecoderByType(mime);
            try {
                MediaFormat f1 = ex.getTrackFormat(tr);
                f1.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
                f1.setInteger(MediaFormat.KEY_PRIORITY, 1);
                f1.setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE);
                dec.configure(f1, null, null, 0);
            } catch (Exception e) {
                try { dec.release(); } catch (Exception ignored) { }
                dec = MediaCodec.createDecoderByType(mime);
                MediaFormat f2 = ex.getTrackFormat(tr);
                f2.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
                dec.configure(f2, null, null, 0);
            }
            decName = dec.getName();
            dec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inEnd = false, outEnd = false;
            long nextKeep = Long.MIN_VALUE, nextTh = Long.MIN_VALUE;
            int lastPct = -1, n = 0;
            byte[] hsv = new byte[GW * GH * 3];
            int[] rgb = new int[GW * GH * 3];
            while (!outEnd) {
                if (shotStop.get()) throw new RuntimeException("cancelled");
                while (!inEnd) {
                    int ii = dec.dequeueInputBuffer(0);
                    if (ii < 0) break;
                    ByteBuffer ib = dec.getInputBuffer(ii);
                    int sz = ib == null ? -1 : ex.readSampleData(ib, 0);
                    if (sz < 0) { dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEnd = true; }
                    else { dec.queueInputBuffer(ii, 0, sz, ex.getSampleTime(), 0); ex.advance(); }
                }
                int oi = dec.dequeueOutputBuffer(info, 3000);
                if (oi < 0) continue;
                boolean eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                long pt = info.presentationTimeUs;
                // keep about 30 pictures a second (a 60 fps video: every second picture), like the tested settings
                boolean keep = info.size > 0 && pt >= nextKeep;
                boolean wantTh = keep && pt >= nextTh;
                if (keep) {
                    Image im = null;
                    try { im = dec.getOutputImage(oi); } catch (Exception ignored) { }
                    if (im == null) throw new RuntimeException("no picture access (" + decName + ")");
                    int[] thOut = sampleImage(im, rgb, wantTh);
                    im.close();
                    // colour sample -> HSV like OpenCV (H 0..180) + brightness
                    double ys = 0, ysq = 0, yc = 0;
                    for (int p = 0; p < GW * GH; p++) {
                        int r = rgb[p * 3], g = rgb[p * 3 + 1], b = rgb[p * 3 + 2];
                        int mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b)), df = mx - mn;
                        int h = 0;
                        if (df > 0) {
                            double hh;
                            if (mx == r) hh = 60.0 * (g - b) / df; else if (mx == g) hh = 120 + 60.0 * (b - r) / df; else hh = 240 + 60.0 * (r - g) / df;
                            if (hh < 0) hh += 360;
                            h = (int) Math.round(hh / 2) % 180;
                        }
                        int sv = mx == 0 ? 0 : (int) Math.round(255.0 * df / mx);
                        hsv[p * 3] = (byte) h; hsv[p * 3 + 1] = (byte) sv; hsv[p * 3 + 2] = (byte) mx;
                        double gy = 0.299 * r + 0.587 * g + 0.114 * b;
                        ys += gy;
                        int px = p % GW, py = p / GW;
                        if (py >= 7 && py < 29 && px >= 13 && px < 51) { yc += gy; ysq += gy * gy; }
                    }
                    double cn = 22 * 38, cm = yc / cn;
                    byte[] cur = hsv.clone();
                    ring[n % RING] = cur;
                    T.add(pt / 1e6); Yl.add(ys / (GW * GH)); SDl.add(Math.sqrt(Math.max(0, ysq / cn - cm * cm)));
                    D1.add(n > 0 ? hsvDist(ring[(n - 1) % RING], cur) : 0.0);
                    SP.add(new double[8]);
                    // change from picture i-1 to this one, for i = n-1 .. n-8 (needed for one-picture mixes and flashes)
                    for (int L = 1; L <= 8; L++) { int i = n - L; if (i >= 1) SP.get(i)[L - 1] = hsvDist(ring[(i - 1) % RING], cur); }
                    if (wantTh && thOut != null) { shotTh.add(thOut); shotThT.add(pt); nextTh = pt + 250000; }
                    nextKeep = pt + 30000; // 1/33 s
                    n++;
                    if (durUs > 0) { int pc = (int) Math.min(99, pt * 100 / durUs); if (pc >= lastPct + 4) { lastPct = pc; JSObject pr = new JSObject(); pr.put("p", pc); notifyListeners("shotprog", pr, false); } }
                }
                dec.releaseOutputBuffer(oi, false);
                if (eos) outEnd = true;
            }
        } finally {
            try { if (dec != null) { try { dec.stop(); } catch (Exception ignored) { } dec.release(); } } catch (Exception ignored) { }
            try { ex.release(); } catch (Exception ignored) { }
        }
        JSObject r = new JSObject();
        JSArray jt = new JSArray(), jd = new JSArray(), jy = new JSArray(), js = new JSArray(), jsp = new JSArray();
        for (int i = 0; i < T.size(); i++) {
            jt.put(Math.round(T.get(i) * 10000) / 10000.0);
            jd.put(Math.round(D1.get(i) * 100) / 100.0);
            jy.put(Math.round(Yl.get(i) * 100) / 100.0);
            js.put(Math.round(SDl.get(i) * 100) / 100.0);
            JSArray a = new JSArray();
            for (double v : SP.get(i)) a.put(Math.round(v * 100) / 100.0);
            jsp.put(a);
        }
        r.put("t", jt); r.put("d1", jd); r.put("Y", jy); r.put("SD", js); r.put("sp", jsp);
        r.put("ms", System.currentTimeMillis() - t0);
        r.put("dec", decName); r.put("w", vw); r.put("h", vh); r.put("fps", fps); r.put("rot", shotRot);
        return r;
    }

    private static double hsvDist(byte[] a, byte[] b) {
        long s = 0;
        for (int i = 0; i < a.length; i++) s += Math.abs((a[i] & 0xFF) - (b[i] & 0xFF));
        return s / (double) a.length;
    }

    /** Reads a 128x72 grid of the picture, averages 2x2 into 64x36 RGB; optionally also a small thumbnail (ARGB). */
    private int[] sampleImage(Image im, int[] rgb, boolean wantTh) {
        Image.Plane[] pl = im.getPlanes();
        Rect cr = im.getCropRect();
        int cw = cr.width(), ch = cr.height(), x0 = cr.left, y0 = cr.top;
        int hi = im.getFormat() == 0x36 ? 1 : 0; // 10-bit (P010): take the high byte
        ByteBuffer yb = pl[0].getBuffer(), ub = pl[1].getBuffer(), vb = pl[2].getBuffer();
        int yr = pl[0].getRowStride(), yp = pl[0].getPixelStride(), ur = pl[1].getRowStride(), up = pl[1].getPixelStride(), vr = pl[2].getRowStride(), vp = pl[2].getPixelStride();
        int ylim = yb.limit(), ulim = ub.limit(), vlim = vb.limit();
        java.util.Arrays.fill(rgb, 0);
        for (int gy = 0; gy < 72; gy++) {
            int y = y0 + (int) ((gy + 0.5) * ch / 72);
            for (int gx = 0; gx < 128; gx++) {
                int x = x0 + (int) ((gx + 0.5) * cw / 128);
                int yi = y * yr + x * yp + hi, ui = (y / 2) * ur + (x / 2) * up + hi, vi = (y / 2) * vr + (x / 2) * vp + hi;
                int Y = yi < ylim ? (yb.get(yi) & 0xFF) : 0, U = ui < ulim ? (ub.get(ui) & 0xFF) : 128, V = vi < vlim ? (vb.get(vi) & 0xFF) : 128;
                int c = 298 * (Y - 16), d = U - 128, e = V - 128;
                int R = clamp8((c + 409 * e + 128) >> 8), G = clamp8((c - 100 * d - 208 * e + 128) >> 8), B = clamp8((c + 516 * d + 128) >> 8);
                int p = ((gy >> 1) * GW + (gx >> 1)) * 3;
                rgb[p] += R; rgb[p + 1] += G; rgb[p + 2] += B;
            }
        }
        for (int i = 0; i < rgb.length; i++) rgb[i] = (rgb[i] + 2) >> 2;
        if (!wantTh) return null;
        boolean port = ch > cw;
        int tw = port ? 54 : 96, th = port ? 96 : 54;
        shotThW = tw; shotThH = th;
        int[] out = new int[tw * th];
        for (int ty = 0; ty < th; ty++) {
            int y = y0 + (int) ((ty + 0.5) * ch / th);
            for (int tx = 0; tx < tw; tx++) {
                int x = x0 + (int) ((tx + 0.5) * cw / tw);
                int yi = y * yr + x * yp + hi, ui = (y / 2) * ur + (x / 2) * up + hi, vi = (y / 2) * vr + (x / 2) * vp + hi;
                int Y = yi < ylim ? (yb.get(yi) & 0xFF) : 0, U = ui < ulim ? (ub.get(ui) & 0xFF) : 128, V = vi < vlim ? (vb.get(vi) & 0xFF) : 128;
                int c = 298 * (Y - 16), d = U - 128, e = V - 128;
                out[ty * tw + tx] = 0xFF000000 | (clamp8((c + 409 * e + 128) >> 8) << 16) | (clamp8((c - 100 * d - 208 * e + 128) >> 8) << 8) | clamp8((c + 516 * d + 128) >> 8);
            }
        }
        return out;
    }

    // ---- v226 smart edit: the small pictures of a video for the eye (ear/eye.js): 64x36 grey, 30 a second, and 8x5 colours of each; 60 at a time ----
    private final AtomicBoolean eyeStop = new AtomicBoolean(false);

    @PluginMethod
    public void eyeScan(PluginCall call) {
        final String path = call.getString("path", "");
        final double a = call.getDouble("a", 0d), b = call.getDouble("b", 1e9);
        final int id = call.getInt("id", 0);
        eyeStop.set(false);
        new Thread(() -> {
            try { call.resolve(eyeRun(path, a, b, id)); }
            catch (Throwable e) { call.reject("eye " + e); }
        }).start();
    }

    @PluginMethod
    public void eyeCancel(PluginCall call) { eyeStop.set(true); call.resolve(); }

    private JSObject eyeRun(String path, double a, double b, int id) throws Exception {
        long t0 = System.currentTimeMillis();
        final boolean cu = path != null && path.startsWith("content:");
        if (path != null && path.startsWith("file:")) path = Uri.parse(path).getPath();
        if (path == null || path.length() == 0 || (!cu && !new File(path).exists())) throw new RuntimeException("no file");
        final int B = 60;
        byte[] g = new byte[GW * GH * B], c = new byte[120 * B];
        JSArray ts = new JSArray();
        int k = 0, n = 0, rot = 0;
        int[] rgb = new int[GW * GH * 3], cs = new int[120], cn = new int[40];
        MediaExtractor ex = new MediaExtractor();
        MediaCodec dec = null;
        try {
            if (cu) ex.setDataSource(getContext(), Uri.parse(path), null); else ex.setDataSource(path);
            int tr = -1; String mime = "";
            for (int i = 0; i < ex.getTrackCount(); i++) {
                String m = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if (m != null && m.startsWith("video/")) { tr = i; mime = m; break; }
            }
            if (tr < 0) throw new RuntimeException("no video track");
            ex.selectTrack(tr);
            try { rot = ex.getTrackFormat(tr).getInteger(MediaFormat.KEY_ROTATION); } catch (Exception ignored) { }
            if (a > 0.01) ex.seekTo((long) (a * 1e6), MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            dec = MediaCodec.createDecoderByType(mime);
            try {
                MediaFormat f1 = ex.getTrackFormat(tr);
                f1.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
                f1.setInteger(MediaFormat.KEY_PRIORITY, 1);
                f1.setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE);
                dec.configure(f1, null, null, 0);
            } catch (Exception e) {
                try { dec.release(); } catch (Exception ignored) { }
                dec = MediaCodec.createDecoderByType(mime);
                MediaFormat f2 = ex.getTrackFormat(tr);
                f2.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
                dec.configure(f2, null, null, 0);
            }
            dec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inEnd = false, outEnd = false;
            long next = (long) (a * 1e6) - 1000, last = (long) Math.min(9e15, b * 1e6);
            while (!outEnd) {
                if (eyeStop.get()) throw new RuntimeException("cancelled");
                while (!inEnd) {
                    int ii = dec.dequeueInputBuffer(0);
                    if (ii < 0) break;
                    ByteBuffer ib = dec.getInputBuffer(ii);
                    int sz = ib == null ? -1 : ex.readSampleData(ib, 0);
                    if (sz < 0 || ex.getSampleTime() > last + 500000) { dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEnd = true; }
                    else { dec.queueInputBuffer(ii, 0, sz, ex.getSampleTime(), 0); ex.advance(); }
                }
                int oi = dec.dequeueOutputBuffer(info, 3000);
                if (oi < 0) continue;
                boolean eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                long pt = info.presentationTimeUs;
                if (info.size > 0 && pt >= next && pt <= last) {
                    Image im = null;
                    try { im = dec.getOutputImage(oi); } catch (Exception ignored) { }
                    if (im == null) throw new RuntimeException("no picture access");
                    sampleImage(im, rgb, false);
                    im.close();
                    java.util.Arrays.fill(cs, 0); java.util.Arrays.fill(cn, 0);
                    int o = k * GW * GH;
                    for (int p = 0; p < GW * GH; p++) {
                        int r = rgb[p * 3], gg = rgb[p * 3 + 1], bb = rgb[p * 3 + 2];
                        g[o + p] = (byte) ((299 * r + 587 * gg + 114 * bb) / 1000);
                        int q = (p / GW) * 5 / GH * 8 + (p % GW) / 8;
                        cs[q * 3] += r; cs[q * 3 + 1] += gg; cs[q * 3 + 2] += bb; cn[q]++;
                    }
                    for (int q = 0; q < 40; q++) for (int z = 0; z < 3; z++) c[k * 120 + q * 3 + z] = (byte) (cs[q * 3 + z] / Math.max(1, cn[q]));
                    ts.put(Math.round(pt / 100.0) / 10000.0);
                    k++; n++;
                    next = pt + 30000;
                    if (k == B) { eyeSend(id, ts, g, c, k); ts = new JSArray(); k = 0; }
                }
                if (pt > last) eos = true;
                dec.releaseOutputBuffer(oi, false);
                if (eos) outEnd = true;
            }
            if (k > 0) eyeSend(id, ts, g, c, k);
        } finally {
            try { if (dec != null) { try { dec.stop(); } catch (Exception ignored) { } dec.release(); } } catch (Exception ignored) { }
            try { ex.release(); } catch (Exception ignored) { }
        }
        JSObject r = new JSObject();
        r.put("rot", rot); r.put("n", n); r.put("ms", System.currentTimeMillis() - t0);
        return r;
    }

    private void eyeSend(int id, JSArray ts, byte[] g, byte[] c, int k) {
        JSObject o = new JSObject();
        o.put("id", id); o.put("t", ts);
        o.put("g", Base64.encodeToString(java.util.Arrays.copyOf(g, k * GW * GH), Base64.NO_WRAP));
        o.put("c", Base64.encodeToString(java.util.Arrays.copyOf(c, k * 120), Base64.NO_WRAP));
        notifyListeners("eyepics", o, false);
    }

    // ---- notification ----

    @PluginMethod
    public void notifyDone(PluginCall call) {
        try {
            Context ctx = getContext();
            if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(getActivity(), new String[] { Manifest.permission.POST_NOTIFICATIONS }, 7701);
                call.resolve();
                return;
            }
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel("done", "Video ready", NotificationManager.IMPORTANCE_DEFAULT);
                ctx.getSystemService(NotificationManager.class).createNotificationChannel(ch);
            }
            Intent open = new Intent(ctx, getActivity().getClass());
            open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            NotificationCompat.Builder nb = new NotificationCompat.Builder(ctx, "done")
                .setSmallIcon(ctx.getApplicationInfo().icon)
                .setContentTitle(call.getString("title", "BeatReel"))
                .setContentText(call.getString("body", "Your video is ready"))
                .setContentIntent(pi)
                .setAutoCancel(true);
            NotificationManagerCompat.from(ctx).notify(1, nb.build());
            call.resolve();
        } catch (Exception e) {
            call.resolve();
        }
    }


    /** the clips as Media3 items (shared by the export and the phone preview). The preview player needs each
     *  item's duration BEFORE clipping (d, in seconds, from the page; read from the file if missing). */
    private java.util.List<androidx.media3.transformer.EditedMediaItem> m3Items(JSArray clips, int w, int h, boolean forPlayer, java.util.List<androidx.media3.common.Effect> extraFx) throws Exception {
        java.util.List<androidx.media3.transformer.EditedMediaItem> items = new ArrayList<>();
        java.util.HashMap<String, Long> durs = new java.util.HashMap<>();
        for (int i = 0; i < clips.length(); i++) {
            org.json.JSONObject c = clips.getJSONObject(i);
            String img = c.optString("img", "");
            if (!img.isEmpty()) { // v170 Freeze: a still picture (sent by the page into cache/m3) between two clips
                long ms = Math.max(34, Math.round(c.getDouble("b") * 1000));
                java.util.List<androidx.media3.common.Effect> ix = new ArrayList<>();
                ix.add(androidx.media3.effect.Presentation.createForWidthAndHeight(w, h, m3Fit ? androidx.media3.effect.Presentation.LAYOUT_SCALE_TO_FIT : androidx.media3.effect.Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP));
                if (extraFx != null) ix.addAll(extraFx);
                items.add(new androidx.media3.transformer.EditedMediaItem.Builder(new androidx.media3.common.MediaItem.Builder()
                        .setUri(Uri.fromFile(new File(m3Dir(), new File(img).getName()))).setMimeType("image/jpeg").setImageDurationMs(ms).build())
                    .setRemoveAudio(true).setDurationUs(ms * 1000).setFrameRate(m3Fps)
                    .setEffects(new androidx.media3.transformer.Effects(com.google.common.collect.ImmutableList.of(), com.google.common.collect.ImmutableList.copyOf(ix))).build());
                continue;
            }
            String p = c.getString("path");
            Uri u = p.startsWith("content:") || p.startsWith("file:") ? Uri.parse(p) : Uri.fromFile(new File(p));
            long a = Math.round(c.getDouble("a") * 1000), b = Math.round(c.getDouble("b") * 1000);
            long durMs = 0;
            if (forPlayer) {
                durMs = Math.round(c.optDouble("d", 0) * 1000);
                if (durMs <= 0) {
                    Long k = durs.get(p);
                    if (k == null) {
                        android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
                        try {
                            if (p.startsWith("content:")) r.setDataSource(getContext(), u); else r.setDataSource(p.startsWith("file:") ? u.getPath() : p);
                            String d = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION);
                            k = d == null ? 0L : Long.parseLong(d);
                        } finally { try { r.release(); } catch (Throwable e) { } }
                        durs.put(p, k);
                    }
                    durMs = k;
                }
                if (durMs > 0) { b = Math.min(b, durMs); a = Math.min(a, Math.max(0, b - 1)); }
            }
            float sp = (float) c.optDouble("sp", 1);
            androidx.media3.common.MediaItem mi = new androidx.media3.common.MediaItem.Builder().setUri(u)
                .setClippingConfiguration(new androidx.media3.common.MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(a).setEndPositionMs(b).build()).build();
            java.util.List<androidx.media3.common.Effect> fx = new ArrayList<>();
            org.json.JSONArray st = c.optJSONArray("st");
            if (st == null && Math.abs(sp - 1f) > 0.001f) fx.add(new androidx.media3.effect.SpeedChangeEffect(sp));
            // v145: faster than 1x gives more pictures per second than the save keeps: drop the extra ones (30 fps out)
            if (sp > 1.01f || (st != null && stMax(st) > 1.01f)) fx.add(androidx.media3.effect.FrameDropEffect.createDefaultFrameDropEffect(m3Fps));
            // v114: after the video, the song goes on over black: the page sends the same file with black=1, turned black here
            if (c.optInt("black", 0) == 1) fx.add(new androidx.media3.effect.Brightness(-1f));
            m3ScaleClip(fx, p, w, h, !forPlayer && c.optInt("black", 0) != 1);
            if (extraFx != null) fx.addAll(extraFx);
            androidx.media3.transformer.EditedMediaItem.Builder eb = new androidx.media3.transformer.EditedMediaItem.Builder(mi).setRemoveAudio(true)
                .setEffects(new androidx.media3.transformer.Effects(com.google.common.collect.ImmutableList.of(), com.google.common.collect.ImmutableList.copyOf(fx)));
            if (forPlayer && durMs > 0) eb.setDurationUs(durMs * 1000);
            if (st != null && st.length() >= 2) eb.setSpeed(new BrSpeed(st)); // v143 speed curve
            items.add(eb.build());
        }
        return items;
    }

    // ===== v133 Overlay (video over video), like CapCut's Overlay: each layer is its own video sequence in the Composition
    // (Media3 multi-sequence = official picture-in-picture, same for the preview player and the save). Every layer sequence
    // covers the whole timeline: gap, the clip, gap (gaps are blank frames, hidden with alpha 0); the FIRST sequence is drawn
    // on top and leads the timing, the main video is the LAST one (background). Each layer is resized to its exact pixel size
    // on the picture (Presentation) and placed with OverlaySettings per frame time: centre, rotation, opacity, shown only
    // between its start and end. Page sends layers bottom -> top, in output pixels: cx, cy (centre), pw, ph, r (degrees,
    // clockwise like the canvas), op (0..1), t0, t1 (timeline s), a (source start s), d (source length s), total (timeline s).
    private androidx.media3.transformer.Composition m3Compose(java.util.List<androidx.media3.transformer.EditedMediaItem> items, JSArray lys,
            final int w, final int h, boolean forPlayer, java.util.List<androidx.media3.common.Effect> comp) throws Exception {
        java.util.List<androidx.media3.transformer.EditedMediaItemSequence> seqs = new ArrayList<>();
        final int nL = lys == null ? 0 : lys.length();
        final long[] t0 = new long[nL], t1 = new long[nL];
        final float[] ax = new float[nL], ay = new float[nL], rot = new float[nL], al = new float[nL];
        final androidx.media3.common.OverlaySettings[][] kfS = new androidx.media3.common.OverlaySettings[nL][];
        final int[] kfFps = new int[nL];
        for (int j = nL - 1; j >= 0; j--) {
            org.json.JSONObject L = lys.getJSONObject(j);
            int i = nL - 1 - j; // top first
            String p = L.getString("path");
            Uri u = p.startsWith("content:") || p.startsWith("file:") ? Uri.parse(p) : Uri.fromFile(new File(p));
            long total = Math.round(L.getDouble("total") * 1e6);
            long s0 = Math.max(0, Math.round(L.getDouble("t0") * 1e6)), s1 = Math.min(total, Math.round(L.getDouble("t1") * 1e6));
            final float lsp = (float) L.optDouble("sp", 1);
            final org.json.JSONArray lst = L.optJSONArray("st");
            long a = Math.round(L.optDouble("a", 0) * 1000), len = L.has("sl") ? Math.max(1, Math.round(L.getDouble("sl") * 1000)) : Math.max(1, Math.round((s1 - s0) / 1000.0 * lsp));
            int pw = Math.max(2, (int) Math.round(L.getDouble("pw")) & ~1), ph = Math.max(2, (int) Math.round(L.getDouble("ph")) & ~1);
            t0[i] = s0; t1[i] = s1;
            ax[i] = (float) (L.getDouble("cx") / w * 2 - 1); ay[i] = (float) (1 - L.getDouble("cy") / h * 2);
            rot[i] = (float) -L.optDouble("r", 0); al[i] = (float) Math.max(0, Math.min(1, L.optDouble("op", 1)));
            // v138: keyframes / mirror: one OverlaySettings per frame (centre x/y in output pixels, scale of pw, turn, opacity)
            org.json.JSONArray kf = L.optJSONArray("kf");
            if (kf != null && kf.length() >= 5) {
                int nf = kf.length() / 5; kfS[i] = new androidx.media3.common.OverlaySettings[nf]; kfFps[i] = L.optInt("fps", 30);
                for (int f = 0; f < nf; f++) {
                    float sc = (float) kf.getDouble(f * 5 + 2);
                    kfS[i][f] = new androidx.media3.effect.StaticOverlaySettings.Builder().setOverlayFrameAnchor(0f, 0f)
                        .setBackgroundFrameAnchor((float) (kf.getDouble(f * 5) / w * 2 - 1), (float) (1 - kf.getDouble(f * 5 + 1) / h * 2))
                        .setScale(sc, Math.abs(sc)).setRotationDegrees((float) -kf.getDouble(f * 5 + 3))
                        .setAlphaScale((float) Math.max(0, Math.min(1, kf.getDouble(f * 5 + 4)))).build();
                }
            }
            androidx.media3.common.MediaItem mi = new androidx.media3.common.MediaItem.Builder().setUri(u)
                .setClippingConfiguration(new androidx.media3.common.MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(a).setEndPositionMs(a + len).build()).build();
            java.util.List<androidx.media3.common.Effect> lfx = new ArrayList<>();
            boolean lconst = lst == null && Math.abs(lsp - 1f) > 0.001f;
            if (lconst) lfx.add(new androidx.media3.effect.SpeedChangeEffect(lsp));
            if (lconst ? lsp > 1.01f : lst != null && stMax(lst) > 1.01f) lfx.add(androidx.media3.effect.FrameDropEffect.createDefaultFrameDropEffect(m3Fps));
            m3Scale(lfx, p, pw, ph, !forPlayer);
            androidx.media3.transformer.EditedMediaItem.Builder eb = new androidx.media3.transformer.EditedMediaItem.Builder(mi).setRemoveAudio(true)
                .setEffects(new androidx.media3.transformer.Effects(com.google.common.collect.ImmutableList.of(), com.google.common.collect.ImmutableList.copyOf(lfx)));
            if (lst != null && lst.length() >= 2) eb.setSpeed(new BrSpeed(lst)); // v143 speed curve of the layer
            if (forPlayer) {
                long dMs = Math.round(L.optDouble("d", 0) * 1000);
                if (dMs <= 0) {
                    android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
                    try {
                        if (p.startsWith("content:")) r.setDataSource(getContext(), u); else r.setDataSource(p.startsWith("file:") ? u.getPath() : p);
                        String d = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION);
                        dMs = d == null ? 0 : Long.parseLong(d);
                    } finally { try { r.release(); } catch (Throwable e) { } }
                }
                if (dMs > 0) eb.setDurationUs(dMs * 1000);
            }
            androidx.media3.transformer.EditedMediaItemSequence.Builder sb = new androidx.media3.transformer.EditedMediaItemSequence.Builder(
                com.google.common.collect.ImmutableSet.of(androidx.media3.common.C.TRACK_TYPE_VIDEO));
            // test switch (fill = "self"): the time before/after the layer is filled with the layer's own file, hidden
            // with alpha 0, instead of a gap (blank frames). The virtual phone compares both ways.
            String fill = L.optString("fill", "gap");
            if (s0 > 1000) { if (fill.equals("self")) lyFill(sb, u, s0, Math.round(L.optDouble("d", 0) * 1e6)); else sb.addGap(s0); }
            sb.addItem(eb.build());
            if (total - s1 > 1000) { if (fill.equals("self")) lyFill(sb, u, total - s1, Math.round(L.optDouble("d", 0) * 1e6)); else sb.addGap(total - s1); }
            seqs.add(sb.build());
        }
        seqs.add(new androidx.media3.transformer.EditedMediaItemSequence.Builder(items).build());
        androidx.media3.transformer.Composition.Builder cb = new androidx.media3.transformer.Composition.Builder(seqs)
            .setEffects(new androidx.media3.transformer.Effects(com.google.common.collect.ImmutableList.of(), com.google.common.collect.ImmutableList.copyOf(comp)));
        if (nL > 0) {
            final androidx.media3.common.OverlaySettings bg = new androidx.media3.effect.StaticOverlaySettings.Builder().build();
            final androidx.media3.common.OverlaySettings[] on = new androidx.media3.common.OverlaySettings[nL], off = new androidx.media3.common.OverlaySettings[nL];
            for (int i = 0; i < nL; i++) {
                on[i] = new androidx.media3.effect.StaticOverlaySettings.Builder().setOverlayFrameAnchor(0f, 0f)
                    .setBackgroundFrameAnchor(ax[i], ay[i]).setRotationDegrees(rot[i]).setAlphaScale(al[i]).build();
                off[i] = new androidx.media3.effect.StaticOverlaySettings.Builder().setAlphaScale(0f).build();
            }
            cb.setVideoCompositorSettings(new androidx.media3.common.VideoCompositorSettings() {
                @Override public androidx.media3.common.util.Size getOutputSize(java.util.List<androidx.media3.common.util.Size> in) {
                    return new androidx.media3.common.util.Size(w, h);
                }
                @Override public androidx.media3.common.OverlaySettings getOverlaySettings(int id, long t) {
                    if (id < 0 || id >= nL) return bg;
                    if (t < t0[id] || t >= t1[id]) return off[id];
                    if (kfS[id] != null) { int f = (int) Math.round((t - t0[id]) / 1e6 * kfFps[id]); return kfS[id][Math.max(0, Math.min(kfS[id].length - 1, f))]; }
                    return on[id];
                }
            });
        }
        return cb.build();
    }

    private static void lyFill(androidx.media3.transformer.EditedMediaItemSequence.Builder sb, Uri u, long durUs, long srcUs) {
        long left = durUs, src = Math.max(200000, srcUs > 0 ? srcUs - 50000 : 1000000);
        int g = 0;
        while (left > 1000 && g++ < 200) {
            long use = Math.min(left, src);
            androidx.media3.common.MediaItem mi = new androidx.media3.common.MediaItem.Builder().setUri(u)
                .setClippingConfiguration(new androidx.media3.common.MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(0).setEndPositionMs(use / 1000).build()).build();
            sb.addItem(new androidx.media3.transformer.EditedMediaItem.Builder(mi).setRemoveAudio(true).setDurationUs(srcUs > 0 ? srcUs : use).build());
            left -= use;
        }
    }

    // v179 Reverse: the part a..b goes straight from the decoder into the phone's encoder (surface to surface) with only key pictures;
    // the encoded pictures are then written in the opposite order, so no second encoding. File cache/rev/<id>.mp4, no sound.
    @PluginMethod
    public void reverse(PluginCall call) {
        final String path = call.getString("path", ""), id = call.getString("id", "");
        final double a = call.getDouble("a", 0d), b = call.getDouble("b", 0d);
        if (!id.matches("[a-z0-9_]{1,24}") || b <= a) { call.reject("bad input"); return; }
        new Thread(() -> {
            String why = "";
            try {
                if (revSlow || Boolean.TRUE.equals(call.getBoolean("slow", false))) why = "asked";
                else { call.resolve(revRun(path, id, a, b)); return; }
            } catch (Throwable e) { revSlow = true; why = revStage + " " + revErr(e); }
            // v180: second way, only with parts that already work on every phone we saw (picture files + the OpenGL encoder)
            try { JSObject r = revRun2(path, id, a, b); r.put("why", why); call.resolve(r); }
            catch (Throwable e) { call.reject("rev " + why + " | 2: " + revStage + " " + revErr(e)); }
        }).start();
    }

    // v195: many short parts, each backwards, one after the other in one file (all key pictures): one more video for the page, not ten.
    // parts = [from0, to0, from1, to1, ...] seconds. Answer: parts [{o: start in the new file, tl: source time of its first picture}].
    @PluginMethod
    public void reverseParts(PluginCall call) {
        final String path = call.getString("path", ""), id = call.getString("id", "");
        final JSArray pa = call.getArray("parts");
        if (!id.matches("[a-z0-9_]{1,24}") || pa == null || pa.length() < 2 || pa.length() > 80) { call.reject("bad input"); return; }
        final boolean slow = Boolean.TRUE.equals(call.getBoolean("slow", false));
        new Thread(() -> {
            long t0 = System.currentTimeMillis();
            java.util.ArrayList<File> fs = new java.util.ArrayList<>();
            java.util.ArrayList<Double> tls = new java.util.ArrayList<>();
            String why = slow ? "asked" : "", en = "";
            int np = 0, w = 0, h = 0, k = pa.length() / 2;
            android.media.MediaMuxer mm = null;
            try {
                for (int i = 0; i < k; i++) {
                    double a = pa.getDouble(2 * i), b = pa.getDouble(2 * i + 1);
                    String pid = id + "_" + i;
                    JSObject r = null;
                    if (!revSlow && !slow) {
                        try { r = revRun(path, pid, a, b); } catch (Throwable e) { revSlow = true; why = revStage + " " + revErr(e); }
                        if (r == null && i > 0) { // the two ways do not make the same kind of file: start again with the second one
                            for (File f : fs) f.delete();
                            fs.clear(); tls.clear(); np = 0; i = -1;
                            continue;
                        }
                    }
                    if (r == null) r = revRun2(path, pid, a, b);
                    fs.add(new File(r.getString("path")));
                    tls.add(r.getDouble("tl"));
                    np += r.getInteger("n", 0); w = r.getInteger("w", 0); h = r.getInteger("h", 0); en = r.getString("enc", "");
                    JSObject pr = new JSObject(); pr.put("id", id); pr.put("p", (i + 1) * 96 / k); notifyListeners("revprog", pr, false);
                }
                revStage = "join";
                File out = new File(new File(getContext().getCacheDir(), "rev"), id + ".mp4");
                mm = new android.media.MediaMuxer(out.getPath(), android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                int vt = -1;
                byte[][] csd = new byte[2][];
                ByteBuffer bb = ByteBuffer.allocateDirect(4 << 20);
                MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
                long off = 0, end = -1;
                JSArray pt = new JSArray();
                for (int i = 0; i < k; i++) {
                    MediaExtractor ex = new MediaExtractor();
                    try {
                        ex.setDataSource(fs.get(i).getPath());
                        MediaFormat f = ex.getTrackFormat(0);
                        ex.selectTrack(0);
                        byte[][] c = { bytesOf(f.getByteBuffer("csd-0")), bytesOf(f.getByteBuffer("csd-1")) };
                        if (i == 0) {
                            csd = c;
                            if (f.containsKey("rotation-degrees") && f.getInteger("rotation-degrees") != 0) mm.setOrientationHint(f.getInteger("rotation-degrees"));
                            vt = mm.addTrack(f);
                            mm.start();
                        } else if (!java.util.Arrays.equals(c[0], csd[0]) || !java.util.Arrays.equals(c[1], csd[1])) throw new RuntimeException("not the same encoder setup");
                        while (true) {
                            long ss = Build.VERSION.SDK_INT >= 28 ? ex.getSampleSize() : 0;
                            if (ss > bb.capacity()) bb = ByteBuffer.allocateDirect((int) ss + 1024);
                            bb.clear();
                            int sz = ex.readSampleData(bb, 0);
                            if (sz < 0) break;
                            long t = Math.max(end + 1000, off + ex.getSampleTime());
                            bi.set(0, sz, t, (ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                            mm.writeSampleData(vt, bb, bi);
                            end = t;
                            ex.advance();
                        }
                    } finally { try { ex.release(); } catch (Exception ignored) { } }
                    JSObject o = new JSObject();
                    o.put("o", off / 1e6); o.put("tl", tls.get(i));
                    pt.put(o);
                    off = end + 33333;
                }
                mm.stop();
                JSObject r = new JSObject();
                r.put("path", out.getAbsolutePath()); r.put("parts", pt); r.put("n", np); r.put("w", w); r.put("h", h);
                r.put("size", out.length()); r.put("enc", en); r.put("why", why); r.put("ms", System.currentTimeMillis() - t0);
                call.resolve(r);
            } catch (Throwable e) { call.reject("revparts " + revStage + " " + revErr(e) + (why.length() > 0 ? " | " + why : "")); }
            finally {
                try { if (mm != null) mm.release(); } catch (Exception ignored) { }
                for (File f : fs) f.delete();
            }
        }).start();
    }

    private static byte[] bytesOf(ByteBuffer b) {
        if (b == null) return new byte[0];
        ByteBuffer d = b.duplicate();
        d.rewind();
        byte[] r = new byte[d.remaining()];
        d.get(r);
        return r;
    }

    private volatile String revStage = "";
    private volatile boolean revSlow = false;

    private static String revErr(Throwable e) {
        String s = String.valueOf(e);
        if (e instanceof MediaCodec.CodecException) s += " [" + ((MediaCodec.CodecException) e).getDiagnosticInfo() + "]";
        StackTraceElement[] st = e.getStackTrace();
        String own = "";
        if (st != null) for (StackTraceElement t : st) if (t.getClassName().contains("BeatReel")) { own = ":" + t.getLineNumber(); break; }
        if (st != null && st.length > 0) s += " @" + st[0].getMethodName() + own;
        return s;
    }

    // v197: the pieces of an edit, already in their final time, in ONE file for the player and for the fast save: picture n (30 a second)
    // is the picture of the source at t[n]. Forward, backward, slow, fast or standing still: only the list of times decides.
    // First way: every source picture that is needed becomes one key picture, once, and is written as many times as it is shown.
    // Second way (encoders without key-only video): upright picture files drawn one after the other.
    @PluginMethod
    public void bakeTimes(PluginCall call) {
        final String path = call.getString("path", ""), id = call.getString("id", "");
        final JSArray ta = call.getArray("t");
        if (!id.matches("[a-z0-9_]{1,24}") || ta == null || ta.length() < 2 || ta.length() > 5400) { call.reject("bad input"); return; }
        final boolean slow = Boolean.TRUE.equals(call.getBoolean("slow", false));
        final double[] T = new double[ta.length()];
        try { for (int i = 0; i < T.length; i++) T[i] = Math.max(0, ta.getDouble(i)); } catch (Exception e) { call.reject("bad times"); return; }
        final JSObject sm = call.getObject("sm");
        new Thread(() -> {
            String why = slow ? "asked" : "";
            // v206: slow parts with new pictures in between; if the phone cannot, the edit is made as before
            if (sm != null) {
                try { call.resolve(bakeSmooth(path, id, T, sm)); return; } catch (Throwable e) { why = "S " + revStage + " " + revErr(e); }
            }
            // v200: first through the graphics chip (any size becomes 1080, whatever the encoder can take)
            if (!bakeNoG && !slow) {
                try { call.resolve(bakeRunG(path, id, T)); return; } catch (Throwable e) { bakeNoG = true; why = "G " + revStage + " " + revErr(e); }
            }
            if (!revSlow && !slow) {
                try { JSObject r = bakeRun(path, id, T); r.put("why", why); call.resolve(r); return; } catch (Throwable e) { revSlow = true; why += " | " + revStage + " " + revErr(e); }
            }
            try { JSObject r = bakeRun2(path, id, T); r.put("why", why); call.resolve(r); }
            catch (Throwable e) { call.reject("bake " + revStage + " " + revErr(e) + (why.length() > 0 ? " | " + why : "")); }
        }).start();
    }

    private void bakeSay(String id, int p) { JSObject pr = new JSObject(); pr.put("id", id); pr.put("p", p); notifyListeners("revprog", pr, false); }

    // the parts of the source that are needed: [from, to] in seconds, close ones together
    private static java.util.ArrayList<double[]> bakeRanges(double[] T) {
        double[] s = T.clone();
        java.util.Arrays.sort(s);
        java.util.ArrayList<double[]> R = new java.util.ArrayList<>();
        for (double t : s) {
            double[] l = R.isEmpty() ? null : R.get(R.size() - 1);
            if (l != null && t - l[1] < .6) l[1] = t; else R.add(new double[]{ t, t });
        }
        return R;
    }

    private File bakeRoot() {
        File root = new File(getContext().getCacheDir(), "rev");
        root.mkdirs();
        File[] olds = root.listFiles();
        if (olds != null) for (File o : olds) if (o.lastModified() < System.currentTimeMillis() - 12L * 3600 * 1000) o.delete();
        return root;
    }

    private static boolean bakeNoG = false;
    /** v200: decoder -> graphics chip (made smaller there) -> encoder, one pass in the order of the film. Every picture that is needed becomes one key
     *  picture; then they are written in the order of the edit. */
    private JSObject bakeRunG(String path, String id, double[] T) throws Exception {
        revStage = "open";
        final long t0 = System.currentTimeMillis();
        File root = bakeRoot(), raw = new File(root, id + ".raw"), out = new File(root, id + ".mp4");
        int rot = 0;
        MediaMetadataRetriever mr = new MediaMetadataRetriever();
        try {
            if (path.startsWith("content:")) mr.setDataSource(getContext(), Uri.parse(path)); else mr.setDataSource(path);
            String r = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if (r != null) rot = ((Integer.parseInt(r) % 360) + 360) % 360;
        } catch (Exception ignored) { } finally { try { mr.release(); } catch (Exception ignored) { } }
        MediaFormat[] f = new MediaFormat[1];
        MediaExtractor ex = BrFast.open(getContext(), path, f);
        BrFast g = null; BrFast.Enc en = null;
        android.media.MediaMuxer mm = null;
        final java.io.RandomAccessFile rf = new java.io.RandomAccessFile(raw, "rw");
        try {
            rf.setLength(0);
            revStage = "times";
            java.util.ArrayList<double[]> R = new java.util.ArrayList<>();
            for (double[] q : bakeRanges(T)) { double[] l = R.isEmpty() ? null : R.get(R.size() - 1); if (l != null && q[0] - l[1] < 2.5) l[1] = q[1]; else R.add(new double[]{ q[0], q[1] }); }
            java.util.TreeSet<Long> all = new java.util.TreeSet<>();
            for (double[] q : R) {
                ex.seekTo(Math.max(0, Math.round(q[0] * 1e6)), MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                long lim = Math.round(q[1] * 1e6) + 400000;
                while (true) { long st = ex.getSampleTime(); if (st < 0 || st > lim) break; all.add(st); if (!ex.advance()) break; }
            }
            if (all.isEmpty()) throw new RuntimeException("no times");
            final long[] want = new long[T.length];
            final java.util.TreeSet<Long> need = new java.util.TreeSet<>();
            for (int i = 0; i < T.length; i++) { Long p = all.floor(Math.round(T[i] * 1e6) + 3000); if (p == null) p = all.first(); want[i] = p; need.add(p); }
            final int[] z = BrFast.size(f[0], 1920);
            revStage = "encoder " + z[0] + "x" + z[1];
            final BrFast.Enc e = en = new BrFast.Enc(z[0], z[1], (int) Math.max(8000000L, Math.min(50000000L, (long) z[0] * z[1] * 20)), 0);
            revStage = "graphics";
            final BrFast G = g = new BrFast(e.sf);
            final java.util.TreeMap<Long, long[]> S = new java.util.TreeMap<>();
            final long[] off = { 0 }; final int[] sent = { 0 }, pc = { -1 };
            final int total = need.size();
            final BrFast.Sink store = pt -> {
                if (e.others > 0) throw new RuntimeException("not a key picture (" + e.name + ")");
                for (int i = 0; i < e.data.size(); i++) { byte[] b = e.data.get(i); rf.write(b, 0, b.length); S.put(e.info.get(i)[0], new long[]{ off[0], b.length }); off[0] += b.length; }
                e.data.clear(); e.info.clear();
                int p = Math.min(94, S.size() * 94 / Math.max(1, total)); if (p >= pc[0] + 4) { pc[0] = p; bakeSay(id, p); }
                return true; };
            for (double[] q : R) {
                Long a = need.ceiling(Math.round(q[0] * 1e6) - 60000), b = need.floor(Math.round(q[1] * 1e6) + 60000);
                if (a == null || b == null || b < a) continue;
                revStage = "run " + sent[0] + "/" + total;
                g.decode(ex, f[0], a, b + 1, pt -> {
                    if (!need.contains(pt)) return true;
                    e.key(); G.draw(0, 0, z[0], z[1]); G.show(pt); sent[0]++; revStage = "run " + sent[0] + "/" + total;
                    long w0 = System.currentTimeMillis();
                    do { e.drain(sent[0] - e.got() > 3 ? 2000 : 0); if (System.currentTimeMillis() - w0 > 8000) throw new RuntimeException("encoder stuck"); } while (sent[0] - e.got() > 3);
                    return store.frame(pt); });
            }
            revStage = "end"; e.finish(); store.frame(0);
            revStage = "write";
            if (S.isEmpty() || e.of == null) throw new RuntimeException("no pictures");
            if (S.size() < total * .97) throw new RuntimeException("only " + S.size() + " of " + total);
            mm = new android.media.MediaMuxer(out.getPath(), android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            if (rot != 0) mm.setOrientationHint(rot);
            int vt = mm.addTrack(e.of);
            mm.start();
            byte[] buf = new byte[1 << 20];
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            for (int i = 0; i < want.length; i++) {
                java.util.Map.Entry<Long, long[]> m = S.floorEntry(want[i] + 20);
                long[] s = m == null ? S.firstEntry().getValue() : m.getValue();
                if (buf.length < s[1]) buf = new byte[(int) s[1]];
                rf.seek(s[0]); rf.readFully(buf, 0, (int) s[1]);
                bi.set(0, (int) s[1], i == 0 ? 0 : Math.round(i * 1e6 / 30) - 2000, MediaCodec.BUFFER_FLAG_KEY_FRAME);
                mm.writeSampleData(vt, ByteBuffer.wrap(buf, 0, (int) s[1]), bi);
            }
            mm.stop();
            JSObject r = new JSObject();
            r.put("path", out.getAbsolutePath());
            r.put("n", S.size()); r.put("need", total); r.put("w", z[0]); r.put("h", z[1]);
            r.put("size", out.length()); r.put("enc", e.name + " G"); r.put("ms", System.currentTimeMillis() - t0);
            return r;
        } finally {
            try { if (mm != null) mm.release(); } catch (Exception ignored) { }
            if (g != null) g.release();
            if (en != null) en.release();
            try { rf.close(); } catch (Exception ignored) { }
            try { ex.release(); } catch (Exception ignored) { }
            raw.delete();
        }
    }

    /** v206: like bakeRunG, but every picture of the edit is made on its own: where the film runs slowly the picture is made new between two pictures of the film.
     *  Pictures that are the same again (anime holds a drawing 2 or 3 times) are skipped, so the movement stays even; never across a cut. */
    private JSObject bakeSmooth(String path, String id, final double[] T, JSObject sm) throws Exception {
        revStage = "open";
        final long t0 = System.currentTimeMillis();
        File root = bakeRoot(), raw = new File(root, id + ".raw"), out = new File(root, id + ".mp4");
        int rot = 0;
        MediaMetadataRetriever mr = new MediaMetadataRetriever();
        try {
            if (path.startsWith("content:")) mr.setDataSource(getContext(), Uri.parse(path)); else mr.setDataSource(path);
            String r = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if (r != null) rot = ((Integer.parseInt(r) % 360) + 360) % 360;
        } catch (Exception ignored) { } finally { try { mr.release(); } catch (Exception ignored) { } }
        MediaFormat[] f = new MediaFormat[1];
        MediaExtractor ex = BrFast.open(getContext(), path, f);
        BrFast g = null; BrFast.Enc en = null; BrSmooth so = null;
        android.media.MediaMuxer mm = null;
        final java.io.RandomAccessFile rf = new java.io.RandomAccessFile(raw, "rw");
        try {
            rf.setLength(0);
            final int N = T.length;
            final boolean[] slow = new boolean[N];
            for (int i = 0; i < N; i++) { double d = Math.min(i > 0 ? Math.abs(T[i] - T[i - 1]) : 9, i + 1 < N ? Math.abs(T[i + 1] - T[i]) : 9); slow[i] = d < .8 / 30; }
            Integer[] I = new Integer[N];
            for (int i = 0; i < N; i++) I[i] = i;
            java.util.Arrays.sort(I, (a, b) -> Double.compare(T[a], T[b]));
            final int[] z = BrFast.size(f[0], 1920);
            revStage = "encoder " + z[0] + "x" + z[1];
            final BrFast.Enc e = en = new BrFast.Enc(z[0], z[1], (int) Math.max(8000000L, Math.min(50000000L, (long) z[0] * z[1] * 20)), 0);
            revStage = "graphics";
            final BrFast G = g = new BrFast(e.sf);
            final BrSmooth S = so = new BrSmooth(g, z[0], z[1], sm.getString("v"), sm.getString("h"), sm.getJSONObject("s"));
            final long[][] at = new long[N][];
            final java.util.ArrayList<Integer> order = new java.util.ArrayList<>();
            final long[] off = { 0 }, best = { 0, 0 }; final int[] pc = { -1 }, got = { 0 }, made = { 0 }, pairs = { 0 };
            final java.util.concurrent.Callable<Void> keep = () -> {
                if (e.others > 0) throw new RuntimeException("not a key picture (" + e.name + ")");
                for (int i = 0; i < e.data.size(); i++) { byte[] b = e.data.get(i); rf.write(b, 0, b.length); at[order.get(got[0]++)] = new long[]{ off[0], b.length }; off[0] += b.length; }
                e.data.clear(); e.info.clear();
                int p = Math.min(94, got[0] * 94 / Math.max(1, N)); if (p >= pc[0] + 3) { pc[0] = p; bakeSay(id, p); }
                return null; };
            final Sent put = i -> {
                order.add(i); G.show(order.size() * 33333L); revStage = "run " + order.size() + "/" + N;
                long w0 = System.currentTimeMillis();
                do { e.drain(order.size() - e.got() > 3 ? 2000 : 0); if (System.currentTimeMillis() - w0 > 8000) throw new RuntimeException("encoder stuck"); } while (order.size() - e.got() > 3);
                keep.call(); };
            int q = 0;
            while (q < N) {
                int w = q;
                while (w + 1 < N && T[I[w + 1]] - T[I[w]] < .5) w++;
                final int from = q, to = w; q = w + 1;
                final int[] p = { from };
                final double[] tt = { -1, -1 };              // when the present picture began, when it was last seen
                final long a = Math.max(0, Math.round(T[I[from]] * 1e6) - 60000), b = Math.round(T[I[to]] * 1e6) + 450000;
                revStage = "film " + a / 1000;
                g.decode(ex, f[0], a, b, pt -> {
                    double t1 = pt / 1e6;
                    if (tt[0] < 0) { S.load(0); tt[0] = tt[1] = t1; return p[0] <= to; }
                    // pictures before the first one that is needed only move on
                    if (t1 < T[I[p[0]]] - .003) { S.load(0); tt[0] = tt[1] = t1; return true; }
                    S.load(1); double d0 = S.same();
                    if (d0 < .0009) { tt[1] = t1; return true; }
                    double a0 = t1 - tt[0] > .2 ? tt[1] : tt[0]; int ok = -1;
                    while (p[0] <= to && T[I[p[0]]] < t1 - .002) {
                        int i = I[p[0]++]; double u = (T[i] - a0) / (t1 - a0);
                        if (slow[i] && u > .04) {
                            if (ok < 0) { long c0 = System.currentTimeMillis(); double d1 = S.flow(); best[0] += System.currentTimeMillis() - c0; pairs[0]++; if (pairs[0] == 6 && best[0] > 6 * 170) { S.lite = true; best[1] = 1; } ok = d1 > .055 || (d0 > .09 && d1 > .022) ? 0 : 1; }
                            if (ok == 1) { S.draw((float) Math.min(.97, u)); made[0]++; put.go(i); continue; }
                        }
                        S.plain(); put.go(i);
                    }
                    S.swap(); tt[0] = tt[1] = t1;
                    return p[0] <= to; });
                if (tt[0] < 0) throw new RuntimeException("no picture at " + a / 1000);
                while (p[0] <= to) { S.plain(); put.go(I[p[0]++]); }
            }
            revStage = "end"; e.finish(); keep.call();
            revStage = "write";
            if (e.of == null || got[0] < N * .97) throw new RuntimeException("only " + got[0] + " of " + N);
            mm = new android.media.MediaMuxer(out.getPath(), android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            if (rot != 0) mm.setOrientationHint(rot);
            int vt = mm.addTrack(e.of);
            mm.start();
            byte[] buf = new byte[1 << 20];
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            long[] last = null;
            for (int i = 0; i < N; i++) {
                long[] s = at[i] == null ? last : at[i];
                if (s == null) for (int j = i; j < N && s == null; j++) s = at[j];
                last = s;
                if (buf.length < s[1]) buf = new byte[(int) s[1]];
                rf.seek(s[0]); rf.readFully(buf, 0, (int) s[1]);
                bi.set(0, (int) s[1], i == 0 ? 0 : Math.round(i * 1e6 / 30) - 2000, MediaCodec.BUFFER_FLAG_KEY_FRAME);
                mm.writeSampleData(vt, ByteBuffer.wrap(buf, 0, (int) s[1]), bi);
            }
            mm.stop();
            JSObject r = new JSObject();
            r.put("path", out.getAbsolutePath());
            r.put("n", N); r.put("need", N); r.put("w", z[0]); r.put("h", z[1]);
            r.put("size", out.length()); r.put("enc", e.name + " S"); r.put("sm", made[0] + " new, " + pairs[0] + " pairs, " + best[0] + " ms" + (best[1] > 0 ? " lite" : "")); r.put("ms", System.currentTimeMillis() - t0);
            return r;
        } finally {
            try { if (mm != null) mm.release(); } catch (Exception ignored) { }
            try { if (so != null) so.release(); } catch (Exception ignored) { }
            if (g != null) g.release();
            if (en != null) en.release();
            try { rf.close(); } catch (Exception ignored) { }
            try { ex.release(); } catch (Exception ignored) { }
            raw.delete();
        }
    }
    private interface Sent { void go(int i) throws Exception; }

    private JSObject bakeRun(String path, String id, double[] T) throws Exception {
        revStage = "open";
        long t0 = System.currentTimeMillis();
        final boolean cu = path.startsWith("content:");
        File root = bakeRoot(), raw = new File(root, id + ".raw"), out = new File(root, id + ".mp4");
        int rot = 0;
        MediaMetadataRetriever mr = new MediaMetadataRetriever();
        try {
            if (cu) mr.setDataSource(getContext(), Uri.parse(path)); else mr.setDataSource(path);
            String r = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if (r != null) rot = ((Integer.parseInt(r) % 360) + 360) % 360;
        } catch (Exception ignored) { } finally { try { mr.release(); } catch (Exception ignored) { } }
        java.util.ArrayList<double[]> R = bakeRanges(T);
        MediaExtractor ex = new MediaExtractor();
        MediaCodec dec = null, enc = null;
        Surface sf = null;
        java.io.RandomAccessFile rf = null;
        android.media.MediaMuxer mm = null;
        java.util.HashMap<Long, long[]> S = new java.util.HashMap<>(); // time -> {offset, size}
        MediaFormat of = null;
        try {
            if (cu) ex.setDataSource(getContext(), Uri.parse(path), null); else ex.setDataSource(path);
            int tr = -1; MediaFormat fmt = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String m = f.getString(MediaFormat.KEY_MIME);
                if (m != null && m.startsWith("video/")) { tr = i; fmt = f; break; }
            }
            if (tr < 0) throw new RuntimeException("no video track");
            ex.selectTrack(tr);
            // which picture stands at each time: from the times written in the file, before any decoding
            revStage = "times";
            java.util.TreeSet<Long> all = new java.util.TreeSet<>();
            for (double[] r : R) {
                ex.seekTo(Math.max(0, Math.round(r[0] * 1e6)), MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                long lim = Math.round(r[1] * 1e6) + 400000;
                while (true) { long st = ex.getSampleTime(); if (st < 0 || st > lim) break; all.add(st); if (!ex.advance()) break; }
            }
            if (all.isEmpty()) throw new RuntimeException("no times");
            long[] want = new long[T.length];
            java.util.TreeSet<Long> need = new java.util.TreeSet<>();
            for (int i = 0; i < T.length; i++) {
                Long p = all.floor(Math.round(T[i] * 1e6) + 3000);
                if (p == null) p = all.first();
                want[i] = p; need.add(p);
            }
            int w = fmt.getInteger(MediaFormat.KEY_WIDTH), h = fmt.getInteger(MediaFormat.KEY_HEIGHT);
            if (fmt.containsKey("crop-right") && fmt.containsKey("crop-left")) w = fmt.getInteger("crop-right") - fmt.getInteger("crop-left") + 1;
            if (fmt.containsKey("crop-bottom") && fmt.containsKey("crop-top")) h = fmt.getInteger("crop-bottom") - fmt.getInteger("crop-top") + 1;
            w &= ~1; h &= ~1;
            revStage = "encoder " + w + "x" + h;
            enc = MediaCodec.createEncoderByType("video/avc");
            String en = enc.getName();
            int br = (int) Math.max(8000000L, Math.min(70000000L, (long) w * h * 24));
            try { br = enc.getCodecInfo().getCapabilitiesForType("video/avc").getVideoCapabilities().getBitrateRange().clamp(br); } catch (Exception ignored) { }
            MediaFormat ef = MediaFormat.createVideoFormat("video/avc", w, h);
            ef.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            ef.setInteger(MediaFormat.KEY_BIT_RATE, br);
            ef.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
            ef.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 0);
            enc.configure(ef, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            sf = enc.createInputSurface();
            enc.start();
            revStage = "decoder";
            dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
            dec.configure(fmt, sf, null, 0);
            dec.start();
            rf = new java.io.RandomAccessFile(raw, "rw");
            rf.setLength(0);
            MediaCodec.BufferInfo di = new MediaCodec.BufferInfo(), ei = new MediaCodec.BufferInfo();
            byte[] buf = new byte[1 << 20];
            android.os.Bundle sync = new android.os.Bundle();
            sync.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
            boolean inEnd = false, decEnd = false, encEnd = false;
            int sent = 0, got = 0, ri = 0, total = need.size(), lastPct = -1;
            long off = 0, idle = System.currentTimeMillis();
            Long next = need.first();
            ex.seekTo(next, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            while (!encEnd) {
                revStage = "run " + sent + "/" + total;
                if (System.currentTimeMillis() - idle > 15000) throw new RuntimeException("stuck");
                while (!inEnd && !decEnd) {
                    int ii = dec.dequeueInputBuffer(0);
                    if (ii < 0) break;
                    ByteBuffer ib = dec.getInputBuffer(ii);
                    int sz = ib == null ? -1 : ex.readSampleData(ib, 0);
                    if (sz < 0) { dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEnd = true; }
                    else { dec.queueInputBuffer(ii, 0, sz, ex.getSampleTime(), 0); ex.advance(); }
                }
                if (!decEnd && sent - got < 3) {
                    int oi = dec.dequeueOutputBuffer(di, 2000);
                    if (oi >= 0) {
                        idle = System.currentTimeMillis();
                        boolean eos = (di.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                        long pt = di.presentationTimeUs;
                        boolean use = di.size > 0 && next != null && pt == next;
                        if (use) { try { enc.setParameters(sync); } catch (Exception ignored) { } dec.releaseOutputBuffer(oi, pt * 1000L); sent++; }
                        else dec.releaseOutputBuffer(oi, false);
                        if (use || (next != null && pt > next)) {
                            Long nx = need.higher(use ? next : pt - 1);
                            if (!use && need.contains(pt)) nx = pt; // cannot happen: times come in order
                            next = nx;
                            if (next == null) { decEnd = true; enc.signalEndOfInputStream(); }
                            else if (next - pt > 700000) { dec.flush(); inEnd = false; ex.seekTo(next, MediaExtractor.SEEK_TO_PREVIOUS_SYNC); }
                        } else if (eos) { decEnd = true; enc.signalEndOfInputStream(); }
                    }
                }
                int eo = enc.dequeueOutputBuffer(ei, 2000);
                if (eo == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) of = enc.getOutputFormat();
                else if (eo >= 0) {
                    idle = System.currentTimeMillis();
                    if (ei.size > 0 && (ei.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        if ((ei.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) == 0) throw new RuntimeException("not a key picture (" + en + ")");
                        ByteBuffer eb = enc.getOutputBuffer(eo);
                        if (buf.length < ei.size) buf = new byte[ei.size * 2];
                        eb.position(ei.offset); eb.limit(ei.offset + ei.size);
                        eb.get(buf, 0, ei.size);
                        rf.write(buf, 0, ei.size);
                        S.put(ei.presentationTimeUs, new long[]{ off, ei.size });
                        off += ei.size; got++;
                        int pc = Math.min(94, got * 94 / Math.max(1, total));
                        if (pc >= lastPct + 4) { lastPct = pc; bakeSay(id, pc); }
                    }
                    if ((ei.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) encEnd = true;
                    enc.releaseOutputBuffer(eo, false);
                }
            }
            revStage = "write";
            if (S.isEmpty() || of == null) throw new RuntimeException("no pictures");
            if (S.size() < total * .97) throw new RuntimeException("only " + S.size() + " of " + total);
            java.util.TreeMap<Long, long[]> SS = new java.util.TreeMap<>(S);
            mm = new android.media.MediaMuxer(out.getPath(), android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            if (rot != 0) mm.setOrientationHint(rot);
            int vt = mm.addTrack(of);
            mm.start();
            for (int i = 0; i < want.length; i++) {
                java.util.Map.Entry<Long, long[]> e = SS.floorEntry(want[i] + 20);
                long[] s = e == null ? SS.firstEntry().getValue() : e.getValue();
                if (buf.length < s[1]) buf = new byte[(int) s[1]];
                rf.seek(s[0]);
                rf.readFully(buf, 0, (int) s[1]);
                ei.set(0, (int) s[1], i == 0 ? 0 : Math.round(i * 1e6 / 30) - 2000, MediaCodec.BUFFER_FLAG_KEY_FRAME);
                mm.writeSampleData(vt, ByteBuffer.wrap(buf, 0, (int) s[1]), ei);
            }
            mm.stop();
            JSObject r = new JSObject();
            r.put("path", out.getAbsolutePath());
            r.put("n", S.size()); r.put("need", total); r.put("w", w); r.put("h", h);
            r.put("size", out.length()); r.put("enc", en); r.put("ms", System.currentTimeMillis() - t0);
            return r;
        } finally {
            try { if (mm != null) mm.release(); } catch (Exception ignored) { }
            try { if (dec != null) { try { dec.stop(); } catch (Exception ignored) { } dec.release(); } } catch (Exception ignored) { }
            try { if (enc != null) { try { enc.stop(); } catch (Exception ignored) { } enc.release(); } } catch (Exception ignored) { }
            try { if (sf != null) sf.release(); } catch (Exception ignored) { }
            try { if (rf != null) rf.close(); } catch (Exception ignored) { }
            try { ex.release(); } catch (Exception ignored) { }
            raw.delete();
        }
    }

    // the same with picture files (as revRun2, any order)
    private JSObject bakeRun2(String path, String id, double[] TT) throws Exception {
        long t0 = System.currentTimeMillis();
        revStage = "pictures";
        int std = 0, rng = 0, vh = 0;
        MediaExtractor ex = new MediaExtractor();
        try {
            if (path.startsWith("content:")) ex.setDataSource(getContext(), Uri.parse(path), null); else ex.setDataSource(path);
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String m = f.getString(MediaFormat.KEY_MIME);
                if (m == null || !m.startsWith("video/")) continue;
                if (f.containsKey("color-standard")) std = f.getInteger("color-standard");
                if (f.containsKey("color-range")) rng = f.getInteger("color-range");
                vh = Math.min(f.getInteger(MediaFormat.KEY_WIDTH), f.getInteger(MediaFormat.KEY_HEIGHT));
                break;
            }
        } catch (Exception ignored) { } finally { try { ex.release(); } catch (Exception ignored) { } }
        lyStop.set(false);
        java.util.ArrayList<double[]> RG = bakeRanges(TT);
        java.util.TreeMap<Double, File> pics = new java.util.TreeMap<>();
        java.util.ArrayList<File> dirs = new java.util.ArrayList<>();
        JSObject P = null;
        for (int k = 0; k < RG.size(); k++) {
            JSObject q = lyRun(path, id + "_" + k, 30, 1920, 95, Math.max(0, RG.get(k)[0] - .05), RG.get(k)[1] + .05);
            File d = new File(q.getString("dir"));
            dirs.add(d);
            org.json.JSONArray t = q.getJSONArray("t");
            for (int i = 0; i < t.length(); i++) pics.put(t.getDouble(i), new File(d, i + ".jpg"));
            if (P == null) P = q;
            bakeSay(id, (k + 1) * 55 / RG.size());
        }
        if (P == null || pics.isEmpty()) throw new RuntimeException("no pictures");
        final int N = TT.length;
        File[] SQ = new File[N];
        for (int i = 0; i < N; i++) { java.util.Map.Entry<Double, File> e = pics.floorEntry(TT[i] + .003); SQ[i] = e == null ? pics.firstEntry().getValue() : e.getValue(); }
        File root = bakeRoot();
        File out = new File(root, id + ".mp4");
        MediaCodec en = null;
        Surface sf = null;
        android.media.MediaMuxer mm = null;
        android.opengl.EGLDisplay dp = EGL14.EGL_NO_DISPLAY;
        android.opengl.EGLContext cx = EGL14.EGL_NO_CONTEXT;
        android.opengl.EGLSurface es = EGL14.EGL_NO_SURFACE;
        try {
            int w = Math.max(16, Math.round(P.getInt("w") / 8f) * 8), h = Math.max(16, Math.round(P.getInt("h") / 8f) * 8);
            revStage = "encoder " + w + "x" + h;
            MediaFormat f = MediaFormat.createVideoFormat("video/avc", w, h);
            f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            f.setInteger(MediaFormat.KEY_BIT_RATE, (int) Math.max(4000000L, Math.min(32000000L, (long) w * h * 14)));
            f.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
            f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
            en = MediaCodec.createEncoderByType("video/avc");
            en.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            sf = en.createInputSurface();
            en.start();
            revStage = "gl";
            dp = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] ver = new int[2];
            if (!EGL14.eglInitialize(dp, ver, 0, ver, 1)) throw new RuntimeException("egl init");
            int[] attr = { EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, 0x3142, 1, EGL14.EGL_NONE };
            android.opengl.EGLConfig[] cfg = new android.opengl.EGLConfig[1];
            int[] nc = new int[1];
            if (!EGL14.eglChooseConfig(dp, attr, 0, cfg, 0, 1, nc, 0) || nc[0] < 1) throw new RuntimeException("egl config");
            cx = EGL14.eglCreateContext(dp, cfg[0], EGL14.EGL_NO_CONTEXT, new int[] { EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE }, 0);
            es = EGL14.eglCreateWindowSurface(dp, cfg[0], sf, new int[] { EGL14.EGL_NONE }, 0);
            if (!EGL14.eglMakeCurrent(dp, es, es, cx)) throw new RuntimeException("egl current");
            // The JPEG files hold the video's own YUV numbers as they are: take them back out and turn them into the right colours.
            boolean hd = std == 1 || std == 6 || (std == 0 && vh >= 720), full = rng == 1;
            String mat = hd ? "vec3(y+1.5748*v,y-.1873*u-.4681*v,y+1.8556*u)" : "vec3(y+1.402*v,y-.3441*u-.7141*v,y+1.772*u)";
            String fsS = "precision highp float;varying vec2 vT;uniform sampler2D uS;void main(){vec3 p=texture2D(uS,vT).rgb;float y=dot(p,vec3(.299,.587,.114)),u=(p.b-y)/1.772,v=(p.r-y)/1.402;"
                + (full ? "" : "y=(y-.062745)*1.164384;u*=1.138393;v*=1.138393;") + "gl_FragColor=vec4(clamp(" + mat + ",0.,1.),1.);}";
            int pg = GLES20.glCreateProgram();
            GLES20.glAttachShader(pg, shader(GLES20.GL_VERTEX_SHADER, "attribute vec4 aP;attribute vec2 aT;varying vec2 vT;void main(){gl_Position=aP;vT=aT;}"));
            GLES20.glAttachShader(pg, shader(GLES20.GL_FRAGMENT_SHADER, fsS));
            GLES20.glLinkProgram(pg);
            int[] ok = new int[1];
            GLES20.glGetProgramiv(pg, GLES20.GL_LINK_STATUS, ok, 0);
            if (ok[0] == 0) throw new RuntimeException("gl link");
            int aP = GLES20.glGetAttribLocation(pg, "aP"), aT = GLES20.glGetAttribLocation(pg, "aT");
            int[] tx = new int[1];
            GLES20.glGenTextures(1, tx, 0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tx[0]);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            float[] q = { -1, -1, 0, 1,  1, -1, 1, 1,  -1, 1, 0, 0,  1, 1, 1, 0 };
            FloatBuffer qb = ByteBuffer.allocateDirect(q.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            qb.put(q).position(0);
            mm = new android.media.MediaMuxer(out.getPath(), android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            int vt = -1, wrote = 0, lastPct = -1;
            android.os.Bundle sync = new android.os.Bundle();
            sync.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
            Bitmap bmp = null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inMutable = true;
            boolean eos = false;
            long idle = System.currentTimeMillis();
            for (int i = 0; !eos; i++) {
                if (i < N) {
                    revStage = "draw " + i;
                    boolean same = i > 0 && SQ[i] == SQ[i - 1];
                    if (!same) {
                        o.inBitmap = bmp;
                        bmp = BitmapFactory.decodeFile(SQ[i].getPath(), o);
                        if (bmp == null) throw new RuntimeException("bad picture");
                    }
                    if (i > 0 && Math.abs(TT[i] - TT[i - 1]) > .4) try { en.setParameters(sync); } catch (Exception ignored) { }
                    GLES20.glViewport(0, 0, w, h);
                    GLES20.glUseProgram(pg);
                    if (i == 0) GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0); else if (!same) GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bmp);
                    qb.position(0);
                    GLES20.glVertexAttribPointer(aP, 2, GLES20.GL_FLOAT, false, 16, qb);
                    GLES20.glEnableVertexAttribArray(aP);
                    qb.position(2);
                    GLES20.glVertexAttribPointer(aT, 2, GLES20.GL_FLOAT, false, 16, qb);
                    GLES20.glEnableVertexAttribArray(aT);
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
                    EGLExt.eglPresentationTimeANDROID(dp, es, (i == 0 ? 0L : Math.round(i * 1e6 / 30) - 2000) * 1000L);
                    if (!EGL14.eglSwapBuffers(dp, es)) throw new RuntimeException("egl swap");
                    int pc = 55 + i * 43 / N;
                    if (pc >= lastPct + 4) { lastPct = pc; bakeSay(id, pc); }
                } else if (i == N) { revStage = "end"; en.signalEndOfInputStream(); idle = System.currentTimeMillis(); }
                else if (System.currentTimeMillis() - idle > 15000) throw new RuntimeException("stuck");
                while (true) {
                    int eo = en.dequeueOutputBuffer(bi, i >= N ? 10000 : 0);
                    if (eo == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { vt = mm.addTrack(en.getOutputFormat()); mm.start(); continue; }
                    if (eo < 0) break;
                    idle = System.currentTimeMillis();
                    if (bi.size > 0 && (bi.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        if (vt < 0) throw new RuntimeException("no format");
                        ByteBuffer eb = en.getOutputBuffer(eo);
                        eb.position(bi.offset); eb.limit(bi.offset + bi.size);
                        mm.writeSampleData(vt, eb, bi);
                        wrote++;
                    }
                    boolean e1 = (bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    en.releaseOutputBuffer(eo, false);
                    if (e1) { eos = true; break; }
                }
            }
            revStage = "write";
            if (wrote == 0) throw new RuntimeException("nothing encoded");
            mm.stop();
            JSObject r = new JSObject();
            r.put("path", out.getAbsolutePath());
            r.put("n", wrote); r.put("w", w); r.put("h", h); r.put("pics", pics.size());
            r.put("size", out.length()); r.put("enc", en.getName() + " way 2"); r.put("ms", System.currentTimeMillis() - t0);
            return r;
        } finally {
            try { if (mm != null) mm.release(); } catch (Exception ignored) { }
            try {
                if (dp != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(dp, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                    if (es != null && es != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dp, es);
                    if (cx != null && cx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dp, cx);
                }
            } catch (Exception ignored) { }
            try { if (en != null) { try { en.stop(); } catch (Exception ignored) { } en.release(); } } catch (Exception ignored) { }
            try { if (sf != null) sf.release(); } catch (Exception ignored) { }
            for (File dir : dirs) {
                File[] fs = dir.listFiles();
                if (fs != null) for (File x : fs) x.delete();
                dir.delete();
            }
        }
    }

    // The part as upright picture files, drawn in the opposite order on the encoder's surface.
    private JSObject revRun2(String path, String id, double from, double to) throws Exception {
        long t0 = System.currentTimeMillis();
        revStage = "pictures";
        int std = 0, rng = 0, vh = 0;
        MediaExtractor ex = new MediaExtractor();
        try {
            if (path.startsWith("content:")) ex.setDataSource(getContext(), Uri.parse(path), null); else ex.setDataSource(path);
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String m = f.getString(MediaFormat.KEY_MIME);
                if (m == null || !m.startsWith("video/")) continue;
                if (f.containsKey("color-standard")) std = f.getInteger("color-standard");
                if (f.containsKey("color-range")) rng = f.getInteger("color-range");
                vh = Math.min(f.getInteger(MediaFormat.KEY_WIDTH), f.getInteger(MediaFormat.KEY_HEIGHT));
                break;
            }
        } catch (Exception ignored) { } finally { try { ex.release(); } catch (Exception ignored) { } }
        lyStop.set(false);
        JSObject P = lyRun(path, id, 30, 1920, 95, from, to);
        File dir = new File(P.getString("dir"));
        File root = new File(getContext().getCacheDir(), "rev");
        root.mkdirs();
        File out = new File(root, id + ".mp4");
        MediaCodec en = null;
        Surface sf = null;
        android.media.MediaMuxer mm = null;
        android.opengl.EGLDisplay dp = EGL14.EGL_NO_DISPLAY;
        android.opengl.EGLContext cx = EGL14.EGL_NO_CONTEXT;
        android.opengl.EGLSurface es = EGL14.EGL_NO_SURFACE;
        try {
            org.json.JSONArray T = P.getJSONArray("t");
            int n0 = -1, n1 = -1;
            for (int i = 0; i < T.length(); i++) { double t = T.getDouble(i); if (t >= from - .008 && t < to - .002) { if (n0 < 0) n0 = i; n1 = i; } }
            if (n0 < 0) throw new RuntimeException("no pictures");
            int w = Math.max(16, Math.round(P.getInt("w") / 8f) * 8), h = Math.max(16, Math.round(P.getInt("h") / 8f) * 8);
            revStage = "encoder " + w + "x" + h;
            MediaFormat f = MediaFormat.createVideoFormat("video/avc", w, h);
            f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            f.setInteger(MediaFormat.KEY_BIT_RATE, (int) Math.max(4000000L, Math.min(20000000L, (long) w * h * 8)));
            f.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
            f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
            en = MediaCodec.createEncoderByType("video/avc");
            en.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            sf = en.createInputSurface();
            en.start();
            revStage = "gl";
            dp = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] ver = new int[2];
            if (!EGL14.eglInitialize(dp, ver, 0, ver, 1)) throw new RuntimeException("egl init");
            int[] attr = { EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, 0x3142, 1, EGL14.EGL_NONE };
            android.opengl.EGLConfig[] cfg = new android.opengl.EGLConfig[1];
            int[] nc = new int[1];
            if (!EGL14.eglChooseConfig(dp, attr, 0, cfg, 0, 1, nc, 0) || nc[0] < 1) throw new RuntimeException("egl config");
            cx = EGL14.eglCreateContext(dp, cfg[0], EGL14.EGL_NO_CONTEXT, new int[] { EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE }, 0);
            es = EGL14.eglCreateWindowSurface(dp, cfg[0], sf, new int[] { EGL14.EGL_NONE }, 0);
            if (!EGL14.eglMakeCurrent(dp, es, es, cx)) throw new RuntimeException("egl current");
            // The JPEG files hold the video's own YUV numbers as they are: take them back out and turn them into the right colours.
            boolean hd = std == 1 || std == 6 || (std == 0 && vh >= 720), full = rng == 1;
            String mat = hd ? "vec3(y+1.5748*v,y-.1873*u-.4681*v,y+1.8556*u)" : "vec3(y+1.402*v,y-.3441*u-.7141*v,y+1.772*u)";
            String fsS = "precision highp float;varying vec2 vT;uniform sampler2D uS;void main(){vec3 p=texture2D(uS,vT).rgb;float y=dot(p,vec3(.299,.587,.114)),u=(p.b-y)/1.772,v=(p.r-y)/1.402;"
                + (full ? "" : "y=(y-.062745)*1.164384;u*=1.138393;v*=1.138393;") + "gl_FragColor=vec4(clamp(" + mat + ",0.,1.),1.);}";
            int pg = GLES20.glCreateProgram();
            GLES20.glAttachShader(pg, shader(GLES20.GL_VERTEX_SHADER, "attribute vec4 aP;attribute vec2 aT;varying vec2 vT;void main(){gl_Position=aP;vT=aT;}"));
            GLES20.glAttachShader(pg, shader(GLES20.GL_FRAGMENT_SHADER, fsS));
            GLES20.glLinkProgram(pg);
            int[] ok = new int[1];
            GLES20.glGetProgramiv(pg, GLES20.GL_LINK_STATUS, ok, 0);
            if (ok[0] == 0) throw new RuntimeException("gl link");
            int aP = GLES20.glGetAttribLocation(pg, "aP"), aT = GLES20.glGetAttribLocation(pg, "aT");
            int[] tx = new int[1];
            GLES20.glGenTextures(1, tx, 0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tx[0]);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            float[] q = { -1, -1, 0, 1,  1, -1, 1, 1,  -1, 1, 0, 0,  1, 1, 1, 0 };
            FloatBuffer qb = ByteBuffer.allocateDirect(q.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            qb.put(q).position(0);
            mm = new android.media.MediaMuxer(out.getPath(), android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            int vt = -1, wrote = 0, lastPct = -1;
            double tl = T.getDouble(n1);
            Bitmap bmp = null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inMutable = true;
            boolean eos = false;
            long idle = System.currentTimeMillis();
            for (int i = n1; !eos; i--) {
                if (i >= n0) {
                    revStage = "draw " + (n1 - i);
                    o.inBitmap = bmp;
                    bmp = BitmapFactory.decodeFile(new File(dir, i + ".jpg").getPath(), o);
                    if (bmp == null) throw new RuntimeException("bad picture");
                    GLES20.glViewport(0, 0, w, h);
                    GLES20.glUseProgram(pg);
                    if (i == n1) GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0); else GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bmp);
                    qb.position(0);
                    GLES20.glVertexAttribPointer(aP, 2, GLES20.GL_FLOAT, false, 16, qb);
                    GLES20.glEnableVertexAttribArray(aP);
                    qb.position(2);
                    GLES20.glVertexAttribPointer(aT, 2, GLES20.GL_FLOAT, false, 16, qb);
                    GLES20.glEnableVertexAttribArray(aT);
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
                    EGLExt.eglPresentationTimeANDROID(dp, es, Math.round((tl - T.getDouble(i)) * 1e6) * 1000L);
                    if (!EGL14.eglSwapBuffers(dp, es)) throw new RuntimeException("egl swap");
                    int pc = 50 + (n1 - i) * 48 / Math.max(1, n1 - n0 + 1);
                    if (pc >= lastPct + 4) { lastPct = pc; JSObject pr = new JSObject(); pr.put("id", id); pr.put("p", pc); notifyListeners("revprog", pr, false); }
                } else if (i == n0 - 1) { revStage = "end"; en.signalEndOfInputStream(); idle = System.currentTimeMillis(); }
                else if (System.currentTimeMillis() - idle > 15000) throw new RuntimeException("stuck");
                while (true) {
                    int eo = en.dequeueOutputBuffer(bi, i < n0 ? 10000 : 0);
                    if (eo == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { vt = mm.addTrack(en.getOutputFormat()); mm.start(); continue; }
                    if (eo < 0) break;
                    idle = System.currentTimeMillis();
                    if (bi.size > 0 && (bi.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        if (vt < 0) throw new RuntimeException("no format");
                        ByteBuffer eb = en.getOutputBuffer(eo);
                        eb.position(bi.offset); eb.limit(bi.offset + bi.size);
                        mm.writeSampleData(vt, eb, bi);
                        wrote++;
                    }
                    boolean e1 = (bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    en.releaseOutputBuffer(eo, false);
                    if (e1) { eos = true; break; }
                }
            }
            revStage = "write";
            if (wrote == 0) throw new RuntimeException("nothing encoded");
            mm.stop();
            JSObject r = new JSObject();
            r.put("path", out.getAbsolutePath());
            r.put("n", wrote); r.put("w", w); r.put("h", h); r.put("tl", tl); r.put("sent", n1 - n0 + 1);
            r.put("size", out.length()); r.put("enc", en.getName() + " way 2"); r.put("ms", System.currentTimeMillis() - t0);
            return r;
        } finally {
            try { if (mm != null) mm.release(); } catch (Exception ignored) { }
            try {
                if (dp != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(dp, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                    if (es != null && es != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dp, es);
                    if (cx != null && cx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dp, cx);
                }
            } catch (Exception ignored) { }
            try { if (en != null) { try { en.stop(); } catch (Exception ignored) { } en.release(); } } catch (Exception ignored) { }
            try { if (sf != null) sf.release(); } catch (Exception ignored) { }
            File[] fs = dir.listFiles();
            if (fs != null) for (File x : fs) x.delete();
            dir.delete();
        }
    }

    private JSObject revRun(String path, String id, double from, double to) throws Exception {
        revStage = "open";
        long t0 = System.currentTimeMillis();
        final boolean cu = path.startsWith("content:");
        File root = new File(getContext().getCacheDir(), "rev");
        root.mkdirs();
        File[] olds = root.listFiles();
        if (olds != null) for (File o : olds) if (o.lastModified() < t0 - 12L * 3600 * 1000) o.delete();
        File raw = new File(root, id + ".raw"), out = new File(root, id + ".mp4");
        int rot = 0;
        MediaMetadataRetriever mr = new MediaMetadataRetriever();
        try {
            if (cu) mr.setDataSource(getContext(), Uri.parse(path)); else mr.setDataSource(path);
            String r = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if (r != null) rot = ((Integer.parseInt(r) % 360) + 360) % 360;
        } catch (Exception ignored) { } finally { try { mr.release(); } catch (Exception ignored) { } }
        MediaExtractor ex = new MediaExtractor();
        MediaCodec dec = null, enc = null;
        android.view.Surface sf = null;
        java.io.RandomAccessFile rf = null;
        android.media.MediaMuxer mm = null;
        java.util.ArrayList<long[]> S = new java.util.ArrayList<>(); // {offset, size, time}
        MediaFormat of = null;
        int w, h;
        String en;
        try {
            if (cu) ex.setDataSource(getContext(), Uri.parse(path), null); else ex.setDataSource(path);
            int tr = -1; MediaFormat fmt = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String m = f.getString(MediaFormat.KEY_MIME);
                if (m != null && m.startsWith("video/")) { tr = i; fmt = f; break; }
            }
            if (tr < 0) throw new RuntimeException("no video track");
            ex.selectTrack(tr);
            final long fromUs = Math.round(from * 1e6) - 8000, toUs = Math.round(to * 1e6) - 2000;
            ex.seekTo(Math.max(0, fromUs), MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            w = fmt.getInteger(MediaFormat.KEY_WIDTH); h = fmt.getInteger(MediaFormat.KEY_HEIGHT);
            if (fmt.containsKey("crop-right") && fmt.containsKey("crop-left")) w = fmt.getInteger("crop-right") - fmt.getInteger("crop-left") + 1;
            if (fmt.containsKey("crop-bottom") && fmt.containsKey("crop-top")) h = fmt.getInteger("crop-bottom") - fmt.getInteger("crop-top") + 1;
            w &= ~1; h &= ~1;
            revStage = "encoder " + w + "x" + h;
            enc = MediaCodec.createEncoderByType("video/avc");
            en = enc.getName();
            int br = (int) Math.max(8000000L, Math.min(70000000L, (long) w * h * 24));
            try { br = enc.getCodecInfo().getCapabilitiesForType("video/avc").getVideoCapabilities().getBitrateRange().clamp(br); } catch (Exception ignored) { }
            MediaFormat ef = MediaFormat.createVideoFormat("video/avc", w, h);
            ef.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            ef.setInteger(MediaFormat.KEY_BIT_RATE, br);
            ef.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
            ef.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 0); // only key pictures
            enc.configure(ef, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            sf = enc.createInputSurface();
            enc.start();
            revStage = "decoder";
            dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
            dec.configure(fmt, sf, null, 0);
            dec.start();
            rf = new java.io.RandomAccessFile(raw, "rw");
            rf.setLength(0);
            MediaCodec.BufferInfo di = new MediaCodec.BufferInfo(), ei = new MediaCodec.BufferInfo();
            boolean inEnd = false, decEnd = false, encEnd = false;
            int sent = 0, lastPct = -1;
            long off = 0, idle = System.currentTimeMillis();
            byte[] buf = new byte[1 << 20];
            android.os.Bundle sync = new android.os.Bundle();
            sync.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
            while (!encEnd) {
                revStage = "run " + sent + "/" + S.size();
                if (System.currentTimeMillis() - idle > 15000) throw new RuntimeException("stuck");
                while (!inEnd) {
                    int ii = dec.dequeueInputBuffer(0);
                    if (ii < 0) break;
                    ByteBuffer ib = dec.getInputBuffer(ii);
                    int sz = ib == null ? -1 : ex.readSampleData(ib, 0);
                    if (sz < 0 || ex.getSampleTime() > toUs + 1500000) { dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEnd = true; }
                    else { dec.queueInputBuffer(ii, 0, sz, ex.getSampleTime(), 0); ex.advance(); }
                }
                if (!decEnd && sent - S.size() < 3) { // never more than 3 pictures waiting in the encoder: none is dropped
                    int oi = dec.dequeueOutputBuffer(di, 2000);
                    if (oi >= 0) {
                        idle = System.currentTimeMillis();
                        boolean eos = (di.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                        long pt = di.presentationTimeUs;
                        boolean use = di.size > 0 && pt >= fromUs && pt < toUs;
                        if (use) { try { enc.setParameters(sync); } catch (Exception ignored) { } dec.releaseOutputBuffer(oi, pt * 1000L); sent++; }
                        else dec.releaseOutputBuffer(oi, false);
                        if (eos || pt >= toUs) { decEnd = true; enc.signalEndOfInputStream(); }
                    }
                }
                int eo = enc.dequeueOutputBuffer(ei, 2000);
                if (eo == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) of = enc.getOutputFormat();
                else if (eo >= 0) {
                    idle = System.currentTimeMillis();
                    if (ei.size > 0 && (ei.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        if ((ei.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) == 0) throw new RuntimeException("not a key picture (" + en + ")");
                        ByteBuffer eb = enc.getOutputBuffer(eo);
                        if (buf.length < ei.size) buf = new byte[ei.size * 2];
                        eb.position(ei.offset); eb.limit(ei.offset + ei.size);
                        eb.get(buf, 0, ei.size);
                        rf.write(buf, 0, ei.size);
                        S.add(new long[]{off, ei.size, ei.presentationTimeUs});
                        off += ei.size;
                        int pc = (int) Math.max(0, Math.min(95, (ei.presentationTimeUs - fromUs) * 95 / Math.max(1, toUs - fromUs)));
                        if (pc >= lastPct + 5) { lastPct = pc; JSObject pr = new JSObject(); pr.put("id", id); pr.put("p", pc); notifyListeners("revprog", pr, false); }
                    }
                    if ((ei.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) encEnd = true;
                    enc.releaseOutputBuffer(eo, false);
                }
            }
            revStage = "write";
            int n = S.size();
            if (n == 0 || of == null) throw new RuntimeException("no pictures");
            mm = new android.media.MediaMuxer(out.getPath(), android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            if (rot != 0) mm.setOrientationHint(rot);
            int vt = mm.addTrack(of);
            mm.start();
            long tl = S.get(n - 1)[2];
            for (int i = n - 1; i >= 0; i--) {
                long[] s = S.get(i);
                if (buf.length < s[1]) buf = new byte[(int) s[1]];
                rf.seek(s[0]);
                rf.readFully(buf, 0, (int) s[1]);
                ei.set(0, (int) s[1], tl - s[2], MediaCodec.BUFFER_FLAG_KEY_FRAME);
                mm.writeSampleData(vt, ByteBuffer.wrap(buf, 0, (int) s[1]), ei);
            }
            mm.stop();
            JSObject r = new JSObject();
            r.put("path", out.getAbsolutePath());
            r.put("n", n); r.put("w", w); r.put("h", h); r.put("tl", tl / 1e6); r.put("sent", sent);
            r.put("size", out.length()); r.put("enc", en); r.put("ms", System.currentTimeMillis() - t0);
            return r;
        } finally {
            try { if (mm != null) mm.release(); } catch (Exception ignored) { }
            try { if (dec != null) { try { dec.stop(); } catch (Exception ignored) { } dec.release(); } } catch (Exception ignored) { }
            try { if (enc != null) { try { enc.stop(); } catch (Exception ignored) { } enc.release(); } } catch (Exception ignored) { }
            try { if (sf != null) sf.release(); } catch (Exception ignored) { }
            try { if (rf != null) rf.close(); } catch (Exception ignored) { }
            try { ex.release(); } catch (Exception ignored) { }
            raw.delete();
        }
    }

    // Small JPEG pictures of a layer video for the Edit preview (the page cannot decode a 2nd video at once on some phones):
    // the phone's own decoder reads every picture (no player, no seeking), keeps about 30 a second, long side 640 px,
    // already turned upright; files cache/ly/<id>/<n>.jpg + times. Progress event 'lyprog' {id, p}.
    private final AtomicBoolean lyStop = new AtomicBoolean(false);

    @PluginMethod
    public void lyCancel(PluginCall call) { lyStop.set(true); call.resolve(); }

    @PluginMethod
    public void lyProxy(PluginCall call) {
        final String path = call.getString("path", ""), id = call.getString("id", "");
        final int fpsW = call.getInt("fps", 30), longSide = call.getInt("long", 640), jq = call.getInt("q", 72);
        final double from = call.getDouble("a", 0d), to = call.getDouble("b", -1d); // v176: only this part (seconds)
        if (!id.matches("[a-z0-9_]{1,24}")) { call.reject("bad id"); return; }
        lyStop.set(false);
        new Thread(() -> {
            try { call.resolve(lyRun(path, id, fpsW, longSide, jq, from, to)); }
            catch (Throwable e) { call.reject("ly " + e); }
        }).start();
    }

    private JSObject lyRun(String path, String id, int fpsW, int longSide, int jq, double from, double to) throws Exception {
        long tStart = System.currentTimeMillis();
        final boolean cu = path != null && path.startsWith("content:");
        if (path == null || path.length() == 0 || (!cu && !new File(path).exists())) throw new RuntimeException("no file");
        File root = new File(getContext().getCacheDir(), "ly");
        root.mkdirs();
        long lim = System.currentTimeMillis() - 12L * 3600 * 1000;
        File[] olds = root.listFiles();
        if (olds != null) for (File o : olds) if (o.lastModified() < lim) { File[] fs = o.listFiles(); if (fs != null) for (File f : fs) f.delete(); o.delete(); }
        File dir = new File(root, id);
        if (dir.exists()) { File[] fs = dir.listFiles(); if (fs != null) for (File f : fs) f.delete(); }
        dir.mkdirs();
        int rot = 0; long durUs = 0;
        try {
            MediaMetadataRetriever mr = new MediaMetadataRetriever();
            if (cu) mr.setDataSource(getContext(), Uri.parse(path)); else mr.setDataSource(path);
            String r = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if (r != null) rot = ((Integer.parseInt(r) % 360) + 360) % 360;
            String d = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d != null) durUs = Long.parseLong(d) * 1000L;
            mr.release();
        } catch (Exception ignored) { }
        MediaExtractor ex = new MediaExtractor();
        MediaCodec dec = null;
        String decName = "";
        int vw = 0, vh = 0, ow = 0, oh = 0, n = 0;
        JSArray times = new JSArray();
        try {
            if (cu) ex.setDataSource(getContext(), Uri.parse(path), null); else ex.setDataSource(path);
            int tr = -1; MediaFormat fmt = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String m = f.getString(MediaFormat.KEY_MIME);
                if (m != null && m.startsWith("video/")) { tr = i; fmt = f; break; }
            }
            if (tr < 0) throw new RuntimeException("no video track");
            ex.selectTrack(tr);
            final long fromUs = Math.round(from * 1e6) - 20000, toUs = to > 0 ? Math.round(to * 1e6) + 20000 : Long.MAX_VALUE;
            if (from > 0) ex.seekTo(Math.max(0, fromUs), MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            String mime = fmt.getString(MediaFormat.KEY_MIME);
            if (durUs <= 0 && fmt.containsKey(MediaFormat.KEY_DURATION)) durUs = fmt.getLong(MediaFormat.KEY_DURATION);
            vw = fmt.getInteger(MediaFormat.KEY_WIDTH); vh = fmt.getInteger(MediaFormat.KEY_HEIGHT);
            dec = MediaCodec.createDecoderByType(mime);
            try {
                MediaFormat f1 = ex.getTrackFormat(tr);
                f1.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
                f1.setInteger(MediaFormat.KEY_PRIORITY, 1);
                f1.setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE);
                dec.configure(f1, null, null, 0);
            } catch (Exception e) {
                try { dec.release(); } catch (Exception ignored) { }
                dec = MediaCodec.createDecoderByType(mime);
                MediaFormat f2 = ex.getTrackFormat(tr);
                f2.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
                dec.configure(f2, null, null, 0);
            }
            decName = dec.getName();
            dec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inEnd = false, outEnd = false;
            long nextKeep = Long.MIN_VALUE, step = 1000000L / Math.max(1, Math.min(60, fpsW)) - 2000;
            int lastPct = -1;
            byte[] nv = null;
            while (!outEnd) {
                if (lyStop.get()) throw new RuntimeException("cancelled");
                while (!inEnd) {
                    int ii = dec.dequeueInputBuffer(0);
                    if (ii < 0) break;
                    ByteBuffer ib = dec.getInputBuffer(ii);
                    int sz = ib == null ? -1 : ex.readSampleData(ib, 0);
                    if (sz < 0 || (toUs != Long.MAX_VALUE && ex.getSampleTime() > toUs + 1500000)) { dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEnd = true; }
                    else { dec.queueInputBuffer(ii, 0, sz, ex.getSampleTime(), 0); ex.advance(); }
                }
                int oi = dec.dequeueOutputBuffer(info, 3000);
                if (oi < 0) continue;
                boolean eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                long pt = info.presentationTimeUs;
                if (pt > toUs) { dec.releaseOutputBuffer(oi, false); break; }
                if (info.size > 0 && pt >= nextKeep && pt >= fromUs) {
                    Image im = null;
                    try { im = dec.getOutputImage(oi); } catch (Exception ignored) { }
                    if (im == null) throw new RuntimeException("no picture access (" + decName + ")");
                    Rect cr = im.getCropRect();
                    int cw = cr.width(), ch = cr.height();
                    boolean sw = rot == 90 || rot == 270;
                    int dw = sw ? ch : cw, dh = sw ? cw : ch; // upright size
                    float k = Math.min(1f, longSide / (float) Math.max(dw, dh));
                    if (ow == 0) { ow = Math.max(2, Math.round(dw * k) & ~1); oh = Math.max(2, Math.round(dh * k) & ~1); nv = new byte[ow * oh * 3 / 2]; }
                    lyNV21(im, nv, ow, oh, rot);
                    im.close();
                    File out = new File(dir, n + ".jpg");
                    try (FileOutputStream os = new FileOutputStream(out)) {
                        new android.graphics.YuvImage(nv, android.graphics.ImageFormat.NV21, ow, oh, null).compressToJpeg(new Rect(0, 0, ow, oh), jq, os);
                    }
                    times.put(Math.round(pt / 1000.0) / 1000.0);
                    n++;
                    nextKeep = pt + step;
                    if (durUs > 0) { int pc = (int) Math.max(0, Math.min(99, to > 0 ? (pt - fromUs) * 100 / Math.max(1, toUs - fromUs) : pt * 100 / durUs)); if (pc >= lastPct + 5) { lastPct = pc; JSObject pr = new JSObject(); pr.put("id", id); pr.put("p", pc); notifyListeners("lyprog", pr, false); } }
                }
                dec.releaseOutputBuffer(oi, false);
                if (eos) outEnd = true;
            }
        } finally {
            try { if (dec != null) { try { dec.stop(); } catch (Exception ignored) { } dec.release(); } } catch (Exception ignored) { }
            try { ex.release(); } catch (Exception ignored) { }
        }
        if (n == 0) throw new RuntimeException("no pictures");
        JSObject r = new JSObject();
        r.put("dir", dir.getAbsolutePath());
        r.put("n", n); r.put("w", ow); r.put("h", oh); r.put("rot", rot);
        r.put("dur", durUs / 1e6); r.put("t", times); r.put("ms", System.currentTimeMillis() - tStart); r.put("dec", decName);
        return r;
    }

    // YUV420 picture -> upright NV21 of size ow x oh (nearest sample; rot = how the picture must be turned to stand upright)
    private static void lyNV21(Image im, byte[] nv, int ow, int oh, int rot) {
        Image.Plane[] pl = im.getPlanes();
        Rect cr = im.getCropRect();
        int cw = cr.width(), ch = cr.height(), x0 = cr.left, y0 = cr.top;
        int hi = im.getFormat() == 0x36 ? 1 : 0;
        ByteBuffer yb = pl[0].getBuffer(), ub = pl[1].getBuffer(), vb = pl[2].getBuffer();
        int yr = pl[0].getRowStride(), yp = pl[0].getPixelStride(), ur = pl[1].getRowStride(), up = pl[1].getPixelStride(), vr = pl[2].getRowStride(), vp = pl[2].getPixelStride();
        int ylim = yb.limit(), ulim = ub.limit(), vlim = vb.limit();
        int[] sx = new int[ow * oh];
        // source pixel for each output pixel (u,v): rot 90 -> (v, 1-u), 180 -> (1-u, 1-v), 270 -> (1-v, u)
        for (int y = 0; y < oh; y++) {
            float v = (y + .5f) / oh;
            for (int x = 0; x < ow; x++) {
                float u = (x + .5f) / ow, su, sv;
                if (rot == 90) { su = v; sv = 1 - u; } else if (rot == 180) { su = 1 - u; sv = 1 - v; } else if (rot == 270) { su = 1 - v; sv = u; } else { su = u; sv = v; }
                int px = x0 + Math.min(cw - 1, (int) (su * cw)), py = y0 + Math.min(ch - 1, (int) (sv * ch));
                int yi = py * yr + px * yp + hi;
                nv[y * ow + x] = yi < ylim ? yb.get(yi) : 0;
                sx[y * ow + x] = (py << 16) | px;
            }
        }
        int base = ow * oh;
        for (int y = 0; y < oh; y += 2) {
            for (int x = 0; x < ow; x += 2) {
                int s = sx[y * ow + x], py = s >>> 16, px = s & 0xFFFF;
                int ui = (py / 2) * ur + (px / 2) * up + hi, vi = (py / 2) * vr + (px / 2) * vp + hi;
                int o = base + (y / 2) * ow + x;
                nv[o] = vi < vlim ? vb.get(vi) : (byte) 128;
                nv[o + 1] = ui < ulim ? ub.get(ui) : (byte) 128;
            }
        }
    }

    // ===== v112 Phone preview (test): the SAME Composition as the export (clips, speed, look, effects,
    // transitions; no text yet), played by Media3 CompositionPlayer on the phone's chip, full screen.
    private androidx.media3.transformer.CompositionPlayer pvP;
    private android.widget.FrameLayout pvV;

    @PluginMethod
    public void pvOpen(PluginCall call) {
        getActivity().runOnUiThread(() -> { try { pvStart(call); } catch (Throwable e) { pvEnd(); call.reject("pv " + e); } });
    }

    @PluginMethod
    public void pvClose(PluginCall call) {
        getActivity().runOnUiThread(() -> { pvEnd(); call.resolve(); });
    }

    private void pvStart(PluginCall call) throws Exception {
        pvEnd();
        final File dir = m3Dir();
        final int w = call.getInt("w", 720), h = call.getInt("h", 1280);
        // v133: the same Composition as the save, layers included (video over video on the phone's chip)
        final JSArray lys = call.getArray("layers");
        final boolean two = lys != null && lys.length() > 0;
        java.util.List<androidx.media3.common.Effect> mainFx = new ArrayList<>();
        final String fxName = call.getString("fx", "");
        if (fxName != null && !fxName.isEmpty()) brAddFx(mainFx, new org.json.JSONObject(brRead(new File(dir, fxName))).put("dir", dir.getPath()));
        m3Fit = call.getBoolean("fit", false);
        java.util.List<androidx.media3.transformer.EditedMediaItem> items = m3Items(call.getArray("clips"), w, h, true, null);
        androidx.media3.transformer.Composition composition = m3Compose(items, lys, w, h, true, mainFx);
        final String layInfo = two ? String.valueOf(lys.length()) : "";
        final android.app.Activity act = getActivity();
        final android.widget.FrameLayout root = new android.widget.FrameLayout(act);
        root.setBackgroundColor(0xFF000000);
        root.setClickable(true);
        android.util.DisplayMetrics dm = act.getResources().getDisplayMetrics();
        float k = Math.min(dm.widthPixels / (float) w, dm.heightPixels / (float) h);
        final android.view.SurfaceView sv = new android.view.SurfaceView(act);
        root.addView(sv, new android.widget.FrameLayout.LayoutParams(Math.round(w * k), Math.round(h * k), android.view.Gravity.CENTER));
        final android.widget.TextView tag = new android.widget.TextView(act);
        tag.setText("Phone preview · test");
        tag.setTextColor(0xFFE9C46A);
        tag.setTextSize(15);
        tag.setPadding(36, 36, 36, 36);
        root.addView(tag, new android.widget.FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP | android.view.Gravity.START));
        final android.widget.TextView close = new android.widget.TextView(act);
        close.setText("✕");
        close.setTextColor(0xFFFFFFFF);
        close.setTextSize(30);
        close.setPadding(48, 24, 48, 24);
        root.addView(close, new android.widget.FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP | android.view.Gravity.END));
        act.addContentView(root, new android.view.ViewGroup.LayoutParams(-1, -1));
        pvV = root;
        root.setFocusable(true);
        root.setFocusableInTouchMode(true);
        root.requestFocus();
        root.setOnKeyListener((v, kc, ev) -> {
            if (kc != android.view.KeyEvent.KEYCODE_BACK) return false;
            if (ev.getAction() == android.view.KeyEvent.ACTION_UP) { pvEnd(); notifyListeners("pvclosed", new JSObject()); }
            return true;
        });
        androidx.media3.transformer.CompositionPlayer.Builder pb = new androidx.media3.transformer.CompositionPlayer.Builder(getContext());
        if (two) pb.setVideoGraphFactory(new androidx.media3.effect.MultipleInputVideoGraph.Factory());
        final androidx.media3.transformer.CompositionPlayer p = pb.build();
        final String layI = layInfo;
        final int nLy = two ? lys.length() : 0;
        pvP = p;
        final long t0 = android.os.SystemClock.elapsedRealtime();
        p.addListener(new androidx.media3.common.Player.Listener() {
            @Override public void onPlayerError(androidx.media3.common.PlaybackException e) {
                tag.setText("Phone preview error: " + e.getErrorCodeName());
                JSObject o = new JSObject();
                o.put("e", e.getErrorCodeName() + " " + e.getMessage() + (e.getCause() != null ? " / " + e.getCause() : ""));
                notifyListeners("pverr", o);
            }
            @Override public void onPlaybackStateChanged(int st) {
                if (st == androidx.media3.common.Player.STATE_READY) {
                    JSObject o = new JSObject();
                    o.put("ms", android.os.SystemClock.elapsedRealtime() - t0);
                    o.put("layers", 1 + nLy);
                    o.put("layer", layI);
                    notifyListeners("pvready", o);
                }
            }
        });
        p.setRepeatMode(androidx.media3.common.Player.REPEAT_MODE_ALL);
        p.setComposition(composition);
        p.setVideoSurfaceView(sv);
        p.prepare();
        p.play();
        sv.setOnClickListener(v -> { if (pvP != null) { if (pvP.isPlaying()) pvP.pause(); else pvP.play(); } });
        close.setOnClickListener(v -> { pvEnd(); notifyListeners("pvclosed", new JSObject()); });
        call.resolve();
    }

    private void pvEnd() {
        if (pvP != null) { try { pvP.release(); } catch (Throwable e) { } pvP = null; }
        if (pvV != null) {
            android.view.ViewParent pa = pvV.getParent();
            if (pa instanceof android.view.ViewGroup) ((android.view.ViewGroup) pa).removeView(pvV);
            pvV = null;
        }
    }

    // ===== v110 Media3 stage 2: looks, effects and transitions drawn on the phone's GPU inside Media3,
    // with the SAME GLSL the page uses (sent by the page in fx.json). Any shader or GL problem throws,
    // the export fails and the page saves the old way. =====
    static final String BR_VS_PAGE = "attribute vec2 p;varying vec2 u;void main(){u=vec2((p.x+1.)*.5,(1.-p.y)*.5);gl_Position=vec4(p,0.,1.);}";
    static final String BR_VS_TR = "attribute vec2 p;varying vec2 _uv;void main(){_uv=p*.5+.5;gl_Position=vec4(p,0.,1.);}";
    static final String BR_VS_COPY = "attribute vec2 p;varying vec2 v;void main(){v=p*.5+.5;gl_Position=vec4(p,0.,1.);}";
    static final String BR_FS_COPY = "precision mediump float;varying vec2 v;uniform sampler2D s;void main(){gl_FragColor=texture2D(s,v);}";
    static final String[] BR_LK_U = { "k", "ex", "con", "sat", "tmp", "tnt", "fad", "ab", "ac", "as", "aw", "av" };
    // v128 keyframes (zoom, position, rotation, opacity) and mirror, like the page's kDraw: the picture is moved around the frame's
    // centre over black. Works in height units (x scaled by a = w/h) so a rotation keeps the picture's shape. v.y = 1 is the top.
    static final String BR_FS_KF = "#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n#else\nprecision mediump float;\n#endif\n"
        + "varying vec2 v;uniform sampler2D s;uniform float a,z,rr,op,mi;uniform vec2 tt;"
        + "void main(){vec2 Q=vec2((v.x-.5)*a,v.y-.5)-tt;float c=cos(rr),n=sin(rr);Q=vec2(c*Q.x-n*Q.y,n*Q.x+c*Q.y);Q/=vec2(z*mi,z);"
        + "vec2 u=vec2(Q.x/a+.5,Q.y+.5);if(u.x<0.||u.x>1.||u.y<0.||u.y>1.)gl_FragColor=vec4(0.,0.,0.,1.);else gl_FragColor=vec4(texture2D(s,u).rgb*op,1.);}";
    // v182 Blend: same maths as the canvas (W3C compositing) on the full picture under the layer. b = the layer's PNG (premultiplied, top-down).
    static final String BR_FS_BLEND = "#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n#else\nprecision mediump float;\n#endif\n"
        + "varying vec2 v;uniform sampler2D s;uniform sampler2D b;uniform float op,m;"
        + "void main(){vec3 d=texture2D(s,v).rgb;vec4 q=texture2D(b,vec2(v.x,1.-v.y));vec3 c=q.a>0.?min(q.rgb/q.a,vec3(1.)):vec3(0.);vec3 r=c;"
        + "if(m>3.5)r=min(d,c);else if(m>2.5)r=d+c-d*c;else if(m>1.5)r=d*c;else if(m>.5)r=mix(2.*d*c,1.-2.*(1.-d)*(1.-c),step(vec3(.5),d));"
        + "gl_FragColor=vec4(mix(d,r,q.a*op),1.);}";
    static final FloatBuffer BR_QUAD;
    static {
        FloatBuffer b = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();
        b.put(new float[] { -1, -1, 1, -1, -1, 1, 1, 1 });
        b.position(0);
        BR_QUAD = b;
    }

    static String brRead(File f) throws Exception {
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
            return new String(bo.toByteArray(), "UTF-8");
        }
    }

    static int brShader(int type, String src) throws androidx.media3.common.util.GlUtil.GlException {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) {
            String m = GLES20.glGetShaderInfoLog(s);
            GLES20.glDeleteShader(s);
            throw new androidx.media3.common.util.GlUtil.GlException("shader " + m);
        }
        return s;
    }

    static int brProgram(String vs, String fs) throws androidx.media3.common.util.GlUtil.GlException {
        int v = brShader(GLES20.GL_VERTEX_SHADER, vs);
        int f = brShader(GLES20.GL_FRAGMENT_SHADER, fs);
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, v);
        GLES20.glAttachShader(p, f);
        GLES20.glBindAttribLocation(p, 0, "p");
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        GLES20.glDeleteShader(v);
        GLES20.glDeleteShader(f);
        if (ok[0] == 0) {
            String m = GLES20.glGetProgramInfoLog(p);
            GLES20.glDeleteProgram(p);
            throw new androidx.media3.common.util.GlUtil.GlException("link " + m);
        }
        return p;
    }

    static void brTex(int unit, int id) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
    }

    static void brQuad() {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, BR_QUAD);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    static float[] brF(org.json.JSONArray a) throws org.json.JSONException {
        if (a == null) return new float[0];
        float[] o = new float[a.length()];
        for (int i = 0; i < o.length; i++) o[i] = (float) a.getDouble(i);
        return o;
    }

    static int[][] brRuns(org.json.JSONArray a) throws org.json.JSONException {
        if (a == null) return new int[0][];
        int[][] o = new int[a.length()][];
        for (int i = 0; i < o.length; i++) {
            org.json.JSONArray r = a.getJSONArray(i);
            o[i] = new int[r.length()];
            for (int j = 0; j < r.length(); j++) o[i][j] = r.getInt(j);
        }
        return o;
    }

    /** adds the effects of fx.json, in the page's order: look, then effects, then transitions (before the text layer) */
    static void brAddFx(java.util.List<androidx.media3.common.Effect> out, org.json.JSONObject F) throws org.json.JSONException {
        // v128: keyframes first (the page moves the picture, then look, effects and transitions are drawn on it)
        // v213: the background effect moves the clip itself, so the background stays still
        if (F.has("bg")) out.add(new BrEffect(5, F.getJSONObject("bg"), F));
        else if (F.has("kf")) out.add(new BrEffect(3, F.getJSONObject("kf"), F));
        if (F.has("look")) out.add(new BrEffect(0, F.getJSONObject("look"), F));
        org.json.JSONArray fx = F.optJSONArray("fx");
        if (fx != null) for (int i = 0; i < fx.length(); i++) out.add(new BrEffect(1, fx.getJSONObject(i), F));
        if (F.has("tr")) out.add(new BrEffect(2, F, F));
        // v182 Blend: still layers mixed with the picture (overlay, multiply, screen, darken), under the text layer
        org.json.JSONArray bl = F.optJSONArray("bl");
        if (bl != null && F.has("dir")) for (int i = 0; i < bl.length(); i++) out.add(new BrEffect(4, bl.getJSONObject(i), F));
    }

    static final class BrEffect implements androidx.media3.effect.GlEffect {
        final int kind;
        final org.json.JSONObject o, all;
        // v111: the last picture before a cut lives HERE, not in the shader program: Media3 rebuilds every
        // program at each new clip (DefaultVideoFrameProcessor.configure), which lost it in v110 (no transition).
        // Same GL context for the whole export, so the texture stays valid; it is freed with the context.
        int blTex = 0, blCur = -1; // v182: the blended layer's picture now on the GPU (kept when Media3 rebuilds the program)
        int savedTex = -1, savedFbo = -1, savedFor = -1, sw = 0, sh = 0;
        BrEffect(int kind, org.json.JSONObject o, org.json.JSONObject all) { this.kind = kind; this.o = o; this.all = all; }
        @Override
        public androidx.media3.effect.GlShaderProgram toGlShaderProgram(Context context, boolean useHdr)
            throws androidx.media3.common.VideoFrameProcessingException {
            try { return new BrProg(kind, o, all, this); }
            catch (Exception e) { throw androidx.media3.common.VideoFrameProcessingException.from(e); }
        }
    }

    static final class BrProg extends androidx.media3.effect.BaseGlShaderProgram {
        final int kind, fps;
        int copyP, mainP = 0, copyS, w = 1, h = 1;
        int[][] runs = new int[0][];
        // look
        float[][] packs = new float[0][];
        final int[] lkU = new int[BR_LK_U.length];
        int lkSh, lkHi, lkAsp;
        // one effect
        float[] fA = new float[4], bP, bQ, bB, bS, bSf;
        float fK = .8f;
        float[] fKs = null; // v171: strength for every frame (effect keyframes)
        float[] fAs = null; // v199: the effect's four numbers for every frame (Adjust panel)
        boolean film;
        int uA, uRes, uP, uT, uS, uQ, uK, uB;
        // transitions
        float[] tc = new float[0], td = new float[0];
        boolean[] ts = new boolean[0]; // v202: half before the cut, half after it
        int[] tProg = new int[0], tPr = new int[0], tRa = new int[0];
        final BrEffect own;
        // keyframes: one value per frame (page frame f = round(t * fps))
        float[] kz = new float[0], kx, ky, kr, ko, km;
        int kS, kA, kZ, kR, kO, kM, kT;
        // blend
        float[] bOp = new float[0]; int[] bF = new int[0]; String[] bN = new String[0]; float bM; int bS0, bB0, bO, bMo;

        // background (v213)
        int gDn, gGs, gMd, gPic = 0; float gS, gDm; float[] gC = new float[3], gP = new float[0], gAr = new float[0]; int[][] gR = new int[0][]; String gN = "";
        final int[] gT = { -1, -1, -1 }, gF = { -1, -1, -1 }, gW = { 1, 1, 1 }, gH = { 1, 1, 1 };

        void gDrop() {
            for (int i = 0; i < 3; i++) {
                try { if (gF[i] >= 0) androidx.media3.common.util.GlUtil.deleteFbo(gF[i]); } catch (Exception ignored) { }
                try { if (gT[i] >= 0) androidx.media3.common.util.GlUtil.deleteTexture(gT[i]); } catch (Exception ignored) { }
                gF[i] = gT[i] = -1;
            }
        }

        static void u1(int p, String n, float v) { int l = GLES20.glGetUniformLocation(p, n); if (l >= 0) GLES20.glUniform1f(l, v); }
        static void u2(int p, String n, float x, float y) { int l = GLES20.glGetUniformLocation(p, n); if (l >= 0) GLES20.glUniform2f(l, x, y); }

        /** one small pass into texture i of the blur chain */
        void gPass(int p, int i, int tex, float px, float py, float k) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, gF[i]);
            GLES20.glViewport(0, 0, gW[i], gH[i]);
            GLES20.glUseProgram(p);
            brTex(0, tex);
            GLES20.glUniform1i(GLES20.glGetUniformLocation(p, "s"), 0);
            u2(p, "px", px, py);
            u1(p, "m", k);
            u1(p, "sg", k);
            brQuad();
        }

        void drawBg(int tex, int f) throws androidx.media3.common.util.GlUtil.GlException {
            int run = -1;
            for (int i = 0; i < gR.length; i++) if (f >= gR[i][0] && f < gR[i][1]) { run = i; break; }
            if (run < 0) { copy(tex); return; } // after the last clip: black, like the page
            float a = w / (float) h, r = gAr[run] / a, fw = Math.min(1f, r), fh = Math.min(1f, 1f / r);
            if (fw > .996f) fw = 1f;
            if (fh > .996f) fh = 1f;
            if (gMd == 0) {
                int[] fb = new int[1];
                GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, fb, 0);
                float m = Math.min(fw, fh);
                gPass(gDn, 0, tex, m / gW[0] / 4f, m / gH[0] / 4f, m);
                gPass(gDn, 1, gT[0], 1f / gW[1] / 4f, 1f / gH[1] / 4f, 1f);
                float sg = Math.max(.5f, gS * Math.min(gW[1], gH[1]));
                gPass(gGs, 2, gT[1], 1f / gW[1], 0, sg);
                gPass(gGs, 1, gT[2], 0, 1f / gH[1], sg);
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fb[0]);
                GLES20.glViewport(0, 0, w, h);
            }
            float z = 1, x = 0, y = 0, ro = 0, op = 1, mi = 1, P = gP.length > 0 ? gP[Math.max(0, Math.min(f, gP.length - 1))] : 0f;
            int n = kz.length;
            if (f >= 0 && f < n && kx.length >= n && ky.length >= n && kr.length >= n && ko.length >= n && km.length >= n) {
                z = Math.max(.001f, kz[f] / 100f); x = kx[f]; y = ky[f]; ro = kr[f]; op = Math.max(0f, Math.min(1f, ko[f] / 100f)); mi = km[f] > .5f ? -1f : 1f;
            }
            GLES20.glUseProgram(mainP);
            if (gMd != 1) brTex(1, gMd == 2 ? gPic : gT[1]);
            brTex(0, tex);
            GLES20.glUniform1i(GLES20.glGetUniformLocation(mainP, "s"), 0);
            int l = GLES20.glGetUniformLocation(mainP, "b");
            if (l >= 0) GLES20.glUniform1i(l, 1);
            u1(mainP, "a", a); u1(mainP, "z", z); u1(mainP, "rr", (float) Math.toRadians(ro)); u1(mainP, "op", op); u1(mainP, "mi", mi);
            u1(mainP, "md", gMd); u1(mainP, "bz", 1f + .09f * P); u1(mainP, "dm", 1f - gDm * (1f - P));
            u2(mainP, "tt", x / 100f * a, -y / 100f); u2(mainP, "res", w, h);
            // one pixel inside, so the black around the fitted clip never shows
            u2(mainP, "fr", fw < 1f ? fw - 2f / w : 1f, fh < 1f ? fh - 2f / h : 1f);
            l = GLES20.glGetUniformLocation(mainP, "col");
            if (l >= 0) GLES20.glUniform3f(l, gC[0], gC[1], gC[2]);
            brQuad();
        }

        BrProg(int kind, org.json.JSONObject o, org.json.JSONObject all, BrEffect own) throws Exception {
            super(false, 1);
            this.kind = kind;
            this.own = own;
            this.fps = all.optInt("fps", 30);
            copyP = brProgram(BR_VS_COPY, BR_FS_COPY);
            copyS = GLES20.glGetUniformLocation(copyP, "s");
            if (kind == 0) {
                mainP = brProgram(BR_VS_PAGE, o.getString("fs"));
                org.json.JSONArray pk = o.getJSONArray("packs");
                packs = new float[pk.length()][];
                for (int i = 0; i < packs.length; i++) packs[i] = brF(pk.getJSONArray(i));
                runs = brRuns(o.getJSONArray("runs"));
                for (int i = 0; i < BR_LK_U.length; i++) lkU[i] = GLES20.glGetUniformLocation(mainP, BR_LK_U[i]);
                lkSh = GLES20.glGetUniformLocation(mainP, "sh");
                lkHi = GLES20.glGetUniformLocation(mainP, "hi");
                lkAsp = GLES20.glGetUniformLocation(mainP, "asp");
                pageCommon(mainP);
            } else if (kind == 1) {
                mainP = brProgram(BR_VS_PAGE, o.getString("fs"));
                runs = brRuns(o.getJSONArray("runs"));
                float[] a = brF(o.optJSONArray("A"));
                for (int i = 0; i < 4 && i < a.length; i++) fA[i] = a[i];
                fK = (float) o.optDouble("k", .8);
                org.json.JSONArray ks = o.optJSONArray("ks");
                if (ks != null && ks.length() > 0) fKs = brF(ks);
                org.json.JSONArray as = o.optJSONArray("As");
                if (as != null && as.length() >= 4) fAs = brF(as);
                film = o.optInt("film", 0) == 1;
                org.json.JSONObject b = all.getJSONObject("beat");
                bP = brF(b.optJSONArray("P")); bQ = brF(b.optJSONArray("Q")); bB = brF(b.optJSONArray("B"));
                bS = brF(b.optJSONArray("S")); bSf = brF(b.optJSONArray("Sf"));
                uA = GLES20.glGetUniformLocation(mainP, "A");
                uRes = GLES20.glGetUniformLocation(mainP, "res");
                uP = GLES20.glGetUniformLocation(mainP, "P");
                uT = GLES20.glGetUniformLocation(mainP, "T");
                uS = GLES20.glGetUniformLocation(mainP, "S");
                uQ = GLES20.glGetUniformLocation(mainP, "Q");
                uK = GLES20.glGetUniformLocation(mainP, "k");
                uB = GLES20.glGetUniformLocation(mainP, "B");
                pageCommon(mainP);
            } else if (kind == 3) {
                mainP = brProgram(BR_VS_COPY, BR_FS_KF);
                kz = brF(o.optJSONArray("z")); kx = brF(o.optJSONArray("x")); ky = brF(o.optJSONArray("y"));
                kr = brF(o.optJSONArray("r")); ko = brF(o.optJSONArray("o")); km = brF(o.optJSONArray("m"));
                kS = GLES20.glGetUniformLocation(mainP, "s"); kA = GLES20.glGetUniformLocation(mainP, "a");
                kZ = GLES20.glGetUniformLocation(mainP, "z"); kR = GLES20.glGetUniformLocation(mainP, "rr");
                kO = GLES20.glGetUniformLocation(mainP, "op"); kM = GLES20.glGetUniformLocation(mainP, "mi");
                kT = GLES20.glGetUniformLocation(mainP, "tt");
            } else if (kind == 4) {
                mainP = brProgram(BR_VS_COPY, BR_FS_BLEND);
                bOp = brF(o.getJSONArray("op"));
                bM = o.getInt("m");
                org.json.JSONArray pc = o.getJSONArray("pic");
                bF = new int[pc.length()]; bN = new String[bF.length];
                for (int i = 0; i < bF.length; i++) { bF[i] = pc.getJSONArray(i).getInt(0); bN[i] = new File(all.getString("dir"), pc.getJSONArray(i).getString(1)).getPath(); }
                bS0 = GLES20.glGetUniformLocation(mainP, "s"); bB0 = GLES20.glGetUniformLocation(mainP, "b");
                bO = GLES20.glGetUniformLocation(mainP, "op"); bMo = GLES20.glGetUniformLocation(mainP, "m");
            } else if (kind == 5) {
                org.json.JSONObject fs = o.getJSONObject("fs");
                mainP = brProgram(BR_VS_COPY, fs.getString("mix"));
                gMd = o.getInt("m"); gS = (float) o.getDouble("s"); gDm = (float) o.getDouble("dm");
                float[] cc = brF(o.getJSONArray("c"));
                for (int i = 0; i < 3 && i < cc.length; i++) gC[i] = cc[i];
                gP = brF(o.optJSONArray("P"));
                org.json.JSONArray ru = o.getJSONArray("runs");
                gR = new int[ru.length()][]; gAr = new float[gR.length];
                for (int i = 0; i < gR.length; i++) { org.json.JSONArray q = ru.getJSONArray(i); gR[i] = new int[] { q.getInt(0), q.getInt(1) }; gAr[i] = (float) q.getDouble(2); }
                org.json.JSONObject K = all.optJSONObject("kf");
                if (K != null) {
                    kz = brF(K.optJSONArray("z")); kx = brF(K.optJSONArray("x")); ky = brF(K.optJSONArray("y"));
                    kr = brF(K.optJSONArray("r")); ko = brF(K.optJSONArray("o")); km = brF(K.optJSONArray("m"));
                }
                if (gMd == 0) { gDn = brProgram(BR_VS_COPY, fs.getString("dn")); gGs = brProgram(BR_VS_COPY, fs.getString("gs")); }
                if (gMd == 2) {
                    Bitmap bm = BitmapFactory.decodeFile(new File(all.getString("dir"), o.getString("pic")).getPath());
                    if (bm == null) throw new androidx.media3.common.util.GlUtil.GlException("background picture");
                    int[] id = new int[1];
                    GLES20.glGenTextures(1, id, 0);
                    gPic = id[0];
                    brTex(1, gPic);
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bm, 0);
                    bm.recycle();
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                }
            } else {
                org.json.JSONArray tr = o.getJSONArray("tr");
                int n = tr.length();
                tc = new float[n]; td = new float[n]; ts = new boolean[n]; tProg = new int[n]; tPr = new int[n]; tRa = new int[n];
                java.util.HashMap<String, Integer> made = new java.util.HashMap<>();
                for (int i = 0; i < n; i++) {
                    org.json.JSONObject q = tr.getJSONObject(i);
                    tc[i] = (float) q.getDouble("c");
                    td[i] = (float) Math.max(.05, q.getDouble("d"));
                    ts[i] = q.optInt("ts") == 1;
                    String name = q.getString("name");
                    Integer have = made.get(name);
                    int p;
                    if (have != null) p = have;
                    else {
                        p = brProgram(BR_VS_TR, q.getString("fs"));
                        GLES20.glUseProgram(p);
                        GLES20.glUniform1i(GLES20.glGetUniformLocation(p, "from"), 0);
                        GLES20.glUniform1i(GLES20.glGetUniformLocation(p, "to"), 1);
                        org.json.JSONArray ps = q.optJSONArray("p");
                        if (ps != null) for (int j = 0; j < ps.length(); j++) trParam(p, ps.getJSONArray(j));
                        made.put(name, p);
                    }
                    tProg[i] = p;
                    tPr[i] = GLES20.glGetUniformLocation(p, "progress");
                    tRa[i] = GLES20.glGetUniformLocation(p, "ratio");
                }
            }
            androidx.media3.common.util.GlUtil.checkGlError();
        }

        /* the page's look/effect shaders read the picture through r = (x, y, w, h): (0,1,1,-1) turns their top-down
           coordinates into the GPU's bottom-up texture, so the same GLSL gives the same picture */
        void pageCommon(int p) {
            GLES20.glUseProgram(p);
            GLES20.glUniform1i(GLES20.glGetUniformLocation(p, "t"), 0);
            GLES20.glUniform4f(GLES20.glGetUniformLocation(p, "r"), 0f, 1f, 1f, -1f);
        }

        static void trParam(int p, org.json.JSONArray q) throws org.json.JSONException {
            int l = GLES20.glGetUniformLocation(p, q.getString(0));
            if (l < 0) return;
            String ty = q.getString(1);
            Object v = q.opt(2);
            float[] a = new float[4];
            int[] ia = new int[2];
            if (v instanceof org.json.JSONArray) {
                org.json.JSONArray va = (org.json.JSONArray) v;
                for (int i = 0; i < va.length() && i < 4; i++) a[i] = (float) va.optDouble(i, 0);
            } else if (v instanceof Boolean) a[0] = ((Boolean) v) ? 1 : 0;
            else if (v instanceof Number) a[0] = ((Number) v).floatValue();
            for (int i = 0; i < 2; i++) ia[i] = Math.round(a[i]);
            switch (ty) {
                case "float": GLES20.glUniform1f(l, a[0]); break;
                case "int": case "bool": GLES20.glUniform1i(l, ia[0]); break;
                case "vec2": GLES20.glUniform2f(l, a[0], a[1]); break;
                case "vec3": GLES20.glUniform3f(l, a[0], a[1], a[2]); break;
                case "vec4": GLES20.glUniform4f(l, a[0], a[1], a[2], a[3]); break;
                case "ivec2": GLES20.glUniform2i(l, ia[0], ia[1]); break;
                default: break;
            }
        }

        /* value of the run that holds frame f: its 3rd number (look id), 1 for a plain run, -1 when no run holds f */
        int runAt(int f) {
            for (int[] r : runs) if (f >= r[0] && f < r[1]) return r.length > 2 ? r[2] : 1;
            return -1;
        }

        void copy(int tex) {
            GLES20.glUseProgram(copyP);
            brTex(0, tex);
            GLES20.glUniform1i(copyS, 0);
            brQuad();
        }

        @Override
        public androidx.media3.common.util.Size configure(int inputWidth, int inputHeight) {
            if (kind == 2 && (inputWidth != own.sw || inputHeight != own.sh || own.savedTex < 0)) {
                try {
                    if (own.savedFbo >= 0) androidx.media3.common.util.GlUtil.deleteFbo(own.savedFbo);
                    if (own.savedTex >= 0) androidx.media3.common.util.GlUtil.deleteTexture(own.savedTex);
                    own.savedTex = androidx.media3.common.util.GlUtil.createTexture(inputWidth, inputHeight, false);
                    own.savedFbo = androidx.media3.common.util.GlUtil.createFboForTexture(own.savedTex);
                    own.savedFor = -1;
                    own.sw = inputWidth;
                    own.sh = inputHeight;
                } catch (androidx.media3.common.util.GlUtil.GlException e) { own.savedTex = -1; own.savedFbo = -1; }
            }
            w = inputWidth;
            h = inputHeight;
            if (kind == 5 && gMd == 0) {
                gDrop();
                float a = w / (float) h;
                gW[0] = Math.max(8, w / 4); gH[0] = Math.max(8, h / 4);
                gW[1] = gW[2] = a <= 1 ? 96 : Math.round(96 * a); gH[1] = gH[2] = a <= 1 ? Math.round(96 / a) : 96;
                try {
                    for (int i = 0; i < 3; i++) {
                        gT[i] = androidx.media3.common.util.GlUtil.createTexture(gW[i], gH[i], false);
                        gF[i] = androidx.media3.common.util.GlUtil.createFboForTexture(gT[i]);
                    }
                } catch (androidx.media3.common.util.GlUtil.GlException e) { throw new IllegalStateException("background " + e); }
            }
            return new androidx.media3.common.util.Size(inputWidth, inputHeight);
        }

        @Override
        public void drawFrame(int tex, long presentationTimeUs) throws androidx.media3.common.VideoFrameProcessingException {
            try {
                float t = presentationTimeUs / 1e6f;
                int f = Math.round(t * fps);
                if (kind == 5) drawBg(tex, f);
                else if (kind == 4) {
                    int k = -1;
                    for (int i = 0; i < bF.length && bF[i] <= f; i++) k = i;
                    if (f < 0 || f >= bOp.length || k < 0 || bOp[f] <= 0f) { copy(tex); return; }
                    if (own.blCur != k) {
                        Bitmap bm = BitmapFactory.decodeFile(bN[k]);
                        if (bm == null) throw new androidx.media3.common.util.GlUtil.GlException("blend picture " + k);
                        if (own.blTex == 0) { int[] id = new int[1]; GLES20.glGenTextures(1, id, 0); own.blTex = id[0]; }
                        brTex(1, own.blTex);
                        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bm, 0);
                        bm.recycle();
                        own.blCur = k;
                    }
                    GLES20.glUseProgram(mainP);
                    brTex(1, own.blTex);
                    brTex(0, tex);
                    GLES20.glUniform1i(bS0, 0);
                    GLES20.glUniform1i(bB0, 1);
                    GLES20.glUniform1f(bO, bOp[f]);
                    GLES20.glUniform1f(bMo, bM);
                    brQuad();
                } else if (kind == 3) {
                    int n = kz.length;
                    if (f < 0 || f >= n || kx.length < n || ky.length < n || kr.length < n || ko.length < n || km.length < n) { copy(tex); return; }
                    float z = kz[f] / 100f, x = kx[f], y = ky[f], r = kr[f], op = ko[f] / 100f;
                    boolean mir = km[f] > .5f;
                    if (Math.abs(z - 1f) < 1e-4f && x == 0 && y == 0 && r == 0 && op >= .9999f && !mir) { copy(tex); return; }
                    float a = w / (float) h;
                    GLES20.glUseProgram(mainP);
                    brTex(0, tex);
                    GLES20.glUniform1i(kS, 0);
                    GLES20.glUniform1f(kA, a);
                    GLES20.glUniform1f(kZ, Math.max(.001f, z));
                    GLES20.glUniform1f(kR, (float) Math.toRadians(r));
                    GLES20.glUniform1f(kO, Math.max(0f, Math.min(1f, op)));
                    GLES20.glUniform1f(kM, mir ? -1f : 1f);
                    GLES20.glUniform2f(kT, x / 100f * a, -y / 100f);
                    brQuad();
                } else if (kind == 0) {
                    int id = runAt(f);
                    if (id < 0 || id >= packs.length) { copy(tex); return; }
                    float[] u = packs[id];
                    GLES20.glUseProgram(mainP);
                    brTex(0, tex);
                    for (int i = 0; i < lkU.length && i < u.length; i++) if (lkU[i] >= 0) GLES20.glUniform1f(lkU[i], u[i]);
                    if (u.length >= 18) {
                        if (lkSh >= 0) GLES20.glUniform3f(lkSh, u[12], u[13], u[14]);
                        if (lkHi >= 0) GLES20.glUniform3f(lkHi, u[15], u[16], u[17]);
                    }
                    if (lkAsp >= 0) GLES20.glUniform1f(lkAsp, w / (float) h);
                    brQuad();
                } else if (kind == 1) {
                    if (runAt(f) < 0) { copy(tex); return; }
                    float kNow = fKs != null ? fKs[Math.max(0, Math.min(f, fKs.length - 1))] : fK;
                    if (fKs != null && kNow < .002f) { copy(tex); return; }
                    int fi = Math.max(0, Math.min(f, bP.length - 1));
                    GLES20.glUseProgram(mainP);
                    brTex(0, tex);
                    if (uA >= 0) {
                        if (fAs != null) { int ai = Math.max(0, Math.min(f, fAs.length / 4 - 1)) * 4; GLES20.glUniform4f(uA, fAs[ai], fAs[ai + 1], fAs[ai + 2], fAs[ai + 3]); }
                        else GLES20.glUniform4f(uA, fA[0], fA[1], fA[2], fA[3]);
                    }
                    if (uRes >= 0) GLES20.glUniform2f(uRes, w, h);
                    if (uP >= 0) GLES20.glUniform1f(uP, bP.length > 0 ? bP[fi] : 0f);
                    if (uT >= 0) GLES20.glUniform1f(uT, t);
                    if (uS >= 0) GLES20.glUniform1f(uS, film ? (bSf.length > 0 ? bSf[fi] : 0f) : (bS.length > 0 ? bS[fi] : 0f));
                    if (uQ >= 0) GLES20.glUniform1f(uQ, bQ.length > 0 ? bQ[fi] : 9f);
                    if (uK >= 0) GLES20.glUniform1f(uK, kNow);
                    if (uB >= 0) GLES20.glUniform1f(uB, bB.length > 0 ? bB[fi] : 0f);
                    brQuad();
                } else {
                    int i = -1;
                    for (int j = 0; j < tc.length; j++) if (t >= tc[j] - (ts[j] ? Math.max(.17f, td[j] / 2) : .17f) && t < tc[j] + (ts[j] ? td[j] / 2 : td[j])) { i = j; break; }
                    if (i < 0 || own.savedFbo < 0) { copy(tex); return; }
                    if (t < tc[i]) {
                        // keep the last picture before the cut (with its look and effects), like the page does
                        int[] fb = new int[1];
                        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, fb, 0);
                        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, own.savedFbo);
                        GLES20.glViewport(0, 0, w, h);
                        copy(tex);
                        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fb[0]);
                        GLES20.glViewport(0, 0, w, h);
                        own.savedFor = i;
                        if (!ts[i] || t < tc[i] - td[i] / 2) { copy(tex); return; }
                    }
                    if (own.savedFor != i) { copy(tex); return; }
                    float pr = Math.max(0f, Math.min(1f, (ts[i] ? .5f : 0f) + (t - tc[i]) / td[i]));
                    GLES20.glUseProgram(tProg[i]);
                    brTex(0, t < tc[i] ? tex : own.savedTex);
                    brTex(1, tex);
                    if (tPr[i] >= 0) GLES20.glUniform1f(tPr[i], pr);
                    if (tRa[i] >= 0) GLES20.glUniform1f(tRa[i], w / (float) h);
                    brQuad();
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                }
                androidx.media3.common.util.GlUtil.checkGlError();
            } catch (androidx.media3.common.util.GlUtil.GlException e) {
                throw androidx.media3.common.VideoFrameProcessingException.from(e, presentationTimeUs);
            }
        }

        @Override
        public void release() throws androidx.media3.common.VideoFrameProcessingException {
            super.release();
            GLES20.glDeleteProgram(copyP);
            if (mainP != 0) GLES20.glDeleteProgram(mainP);
            if (kind == 5) {
                gDrop();
                if (gDn != 0) GLES20.glDeleteProgram(gDn);
                if (gGs != 0) GLES20.glDeleteProgram(gGs);
                if (gPic != 0) GLES20.glDeleteTextures(1, new int[] { gPic }, 0);
            }
            java.util.HashSet<Integer> done = new java.util.HashSet<>();
            for (int p : tProg) if (done.add(p)) GLES20.glDeleteProgram(p);
            // the saved picture is kept for the next clip's program (see BrEffect)
        }
    }

    // ===== v181 Enhance at saving (no button): compression clean-up, edge-adaptive upscaling and sharpening (AMD FSR 1, MIT),
    // a little local contrast. The GLSL comes from the page (ENH). A good video already at full size is hardly touched.
    private org.json.JSONObject m3Enh = null;
    static volatile String brEnhNote = "";
    private final java.util.HashMap<String, float[]> enhInfo = new java.util.HashMap<>();

    /** width, height (upright), bits per pixel (H.264 worth) of a video file */
    private float[] m3Info(String p) {
        float[] v = enhInfo.get(p);
        if (v != null) return v;
        v = new float[] { 0, 0, .2f };
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            Uri u = Uri.parse(p);
            if (p.startsWith("content:")) r.setDataSource(getContext(), u); else r.setDataSource(p.startsWith("file:") ? u.getPath() : p);
            float W = Float.parseFloat(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)), H = Float.parseFloat(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            String ro = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            boolean sw = ro != null && Math.abs(Integer.parseInt(ro)) % 180 == 90;
            v[0] = sw ? H : W; v[1] = sw ? W : H;
            float fps = 30;
            try {
                String fc = android.os.Build.VERSION.SDK_INT >= 28 ? r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT) : null;
                float d = Float.parseFloat(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)) / 1000f;
                if (fc != null && d > .2f) fps = Math.max(10, Math.min(120, Float.parseFloat(fc) / d));
            } catch (Exception ignored) { }
            String br = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);
            if (br != null) v[2] = Float.parseFloat(br) / (W * H * fps);
        } catch (Exception ignored) { } finally { try { r.release(); } catch (Exception ignored) { } }
        enhInfo.put(p, v);
        return v;
    }

    // v213 Format with a background: the whole clip fits inside the frame (centred on black), BrEffect kind 5 then draws the background around it
    private boolean m3Fit = false;
    private void m3ScaleClip(java.util.List<androidx.media3.common.Effect> fx, String path, int w, int h, boolean save) {
        if (!m3Fit) { m3Scale(fx, path, w, h, save); return; }
        if (save && m3Enh != null) {
            float[] q = m3Info(path);
            if (q[0] >= 16 && q[1] >= 16) {
                float s = Math.min(w / q[0], h / q[1]);
                m3Scale(fx, path, Math.max(16, Math.min(w, Math.round(q[0] * s))), Math.max(16, Math.min(h, Math.round(q[1] * s))), true);
            }
        }
        fx.add(androidx.media3.effect.Presentation.createForWidthAndHeight(w, h, androidx.media3.effect.Presentation.LAYOUT_SCALE_TO_FIT));
    }

    private void m3Scale(java.util.List<androidx.media3.common.Effect> fx, String path, int w, int h, boolean save) {
        androidx.media3.common.Effect plain = androidx.media3.effect.Presentation.createForWidthAndHeight(w, h, androidx.media3.effect.Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP);
        if (!save || m3Enh == null) { fx.add(plain); return; }
        float[] q = m3Info(path);
        if (q[0] < 16 || q[1] < 16) { fx.add(plain); return; }
        float s = Math.max(w / q[0], h / q[1]), bpp = q[2];
        boolean up = s > 1.02f, low = bpp < .09f;
        if (!up) fx.add(plain);
        // clean-up only for strongly compressed files; sharpening follows how much the picture is enlarged
        float dn = low && s > .7f ? 120f : 0f, sh = s > 1.25f ? .9f : up ? .75f : low ? .5f : .35f, cl = up ? .25f : low ? .18f : .1f;
        fx.add(new BrUp(m3Enh, w, h, up, dn, sh, cl));
        String n = Math.round(q[0]) + "x" + Math.round(q[1]) + ">" + w + "x" + h + (dn > 0 ? "c" : "");
        if (brEnhNote.length() < 60 && !brEnhNote.contains(n)) brEnhNote += (brEnhNote.isEmpty() ? "" : ",") + n;
    }

    static final class BrUp implements androidx.media3.effect.GlEffect {
        final org.json.JSONObject o; final int w, h; final boolean up; final float dn, sh, cl;
        BrUp(org.json.JSONObject o, int w, int h, boolean up, float dn, float sh, float cl) { this.o = o; this.w = w; this.h = h; this.up = up; this.dn = dn; this.sh = sh; this.cl = cl; }
        @Override
        public androidx.media3.effect.GlShaderProgram toGlShaderProgram(Context context, boolean useHdr) throws androidx.media3.common.VideoFrameProcessingException {
            return new BrUpProg(this, useHdr);
        }
    }

    static final class BrUpProg extends androidx.media3.effect.BaseGlShaderProgram {
        final BrUp e;
        int iw = 1, ih = 1, pDn, pUp, pFin, pCopy;
        final int[] tx = { -1, -1 }, fb = { -1, -1 };
        final float[] crop = { 1, 1, 0, 0 };
        boolean ok;
        BrUpProg(BrUp e, boolean hdr) throws androidx.media3.common.VideoFrameProcessingException {
            super(hdr, 1);
            this.e = e;
            try {
                pCopy = brProgram(BR_VS_COPY, "precision highp float;varying vec2 v;uniform sampler2D s;uniform vec4 c;void main(){gl_FragColor=texture2D(s,v*c.xy+c.zw);}");
            } catch (Exception x) { throw androidx.media3.common.VideoFrameProcessingException.from(x); }
            try {
                if (hdr) throw new RuntimeException("hdr");
                if (e.dn > 0) pDn = brProgram(BR_VS_COPY, e.o.getString("dn"));
                if (e.up) pUp = brProgram(BR_VS_COPY, e.o.getString("up"));
                pFin = brProgram(BR_VS_COPY, e.o.getString("fin"));
                ok = true;
            } catch (Throwable x) { ok = false; brEnhNote = "off " + x; } // plain scaling instead: a save never fails because of this
        }

        @Override
        public androidx.media3.common.util.Size configure(int inputWidth, int inputHeight) {
            iw = inputWidth; ih = inputHeight;
            float s = Math.max(e.w / (float) iw, e.h / (float) ih);
            crop[0] = Math.min(1f, e.w / (iw * s)); crop[1] = Math.min(1f, e.h / (ih * s));
            crop[2] = (1 - crop[0]) / 2; crop[3] = (1 - crop[1]) / 2;
            drop();
            if (ok) try {
                if (pDn != 0) { tx[0] = androidx.media3.common.util.GlUtil.createTexture(iw, ih, false); fb[0] = androidx.media3.common.util.GlUtil.createFboForTexture(tx[0]); }
                if (pUp != 0) { tx[1] = androidx.media3.common.util.GlUtil.createTexture(e.w, e.h, false); fb[1] = androidx.media3.common.util.GlUtil.createFboForTexture(tx[1]); }
            } catch (Throwable x) { ok = false; brEnhNote = "off " + x; drop(); }
            return new androidx.media3.common.util.Size(e.w, e.h);
        }

        private void drop() {
            for (int i = 0; i < 2; i++) {
                try { if (fb[i] >= 0) androidx.media3.common.util.GlUtil.deleteFbo(fb[i]); } catch (Exception ignored) { }
                try { if (tx[i] >= 0) androidx.media3.common.util.GlUtil.deleteTexture(tx[i]); } catch (Exception ignored) { }
                fb[i] = tx[i] = -1;
            }
        }

        private void pass(int p, int fbo, int w, int h, int tex, float px, float py, float k0, float k1, float k2, float k3) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo);
            GLES20.glViewport(0, 0, w, h);
            GLES20.glUseProgram(p);
            brTex(0, tex);
            int u;
            if ((u = GLES20.glGetUniformLocation(p, "s")) >= 0) GLES20.glUniform1i(u, 0);
            if ((u = GLES20.glGetUniformLocation(p, "px")) >= 0) GLES20.glUniform2f(u, px, py);
            if ((u = GLES20.glGetUniformLocation(p, "c")) >= 0) GLES20.glUniform4f(u, crop[0], crop[1], crop[2], crop[3]);
            if ((u = GLES20.glGetUniformLocation(p, "k")) >= 0) GLES20.glUniform4f(u, k0, k1, k2, k3);
            brQuad();
        }

        @Override
        public void drawFrame(int tex, long presentationTimeUs) throws androidx.media3.common.VideoFrameProcessingException {
            try {
                int[] b = new int[1];
                GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, b, 0);
                if (!ok) pass(pCopy, b[0], e.w, e.h, tex, 0, 0, 0, 0, 0, 0);
                else {
                    int cur = tex;
                    if (pDn != 0) { pass(pDn, fb[0], iw, ih, cur, 1f / iw, 1f / ih, e.dn, 0, 0, 0); cur = tx[0]; }
                    if (pUp != 0) { pass(pUp, fb[1], e.w, e.h, cur, 1f / iw, 1f / ih, 0, 0, 0, 0); cur = tx[1]; }
                    pass(pFin, b[0], e.w, e.h, cur, 1f / e.w, 1f / e.h, e.sh, e.cl, 1, 7f * Math.min(e.w, e.h) / 1080f);
                }
                androidx.media3.common.util.GlUtil.checkGlError();
            } catch (androidx.media3.common.util.GlUtil.GlException x) {
                throw androidx.media3.common.VideoFrameProcessingException.from(x, presentationTimeUs);
            }
        }

        @Override
        public void release() throws androidx.media3.common.VideoFrameProcessingException {
            super.release();
            drop();
            for (int p : new int[] { pDn, pUp, pFin, pCopy }) if (p != 0) GLES20.glDeleteProgram(p);
        }
    }

    // v143 speed curve: the page sends steps [source seconds from the clip start, speed, ...] (speed stays the same until the next step);
    // Media3 moves every picture to its new time (SpeedChangingMediaSource), the effects and the text layer see the new times.
    static final class BrSpeed implements androidx.media3.common.audio.SpeedProvider {
        final long[] t; final float[] v;
        BrSpeed(org.json.JSONArray a) throws org.json.JSONException {
            int n = a.length() / 2; t = new long[n]; v = new float[n];
            for (int i = 0; i < n; i++) { t[i] = i == 0 ? 0 : Math.round(a.getDouble(i * 2) * 1e6); v[i] = (float) Math.max(0.05, Math.min(20, a.getDouble(i * 2 + 1))); }
            for (int i = 1; i < n; i++) if (t[i] <= t[i - 1]) t[i] = t[i - 1] + 1;
        }
        private int at(long us) { int lo = 0, hi = t.length - 1; while (lo < hi) { int m = (lo + hi + 1) >>> 1; if (t[m] <= us) lo = m; else hi = m - 1; } return lo; }
        @Override public float getSpeed(long timeUs) { return v[at(Math.max(0, timeUs))]; }
        @Override public long getNextSpeedChangeTimeUs(long timeUs) { int i = at(Math.max(0, timeUs)); return i + 1 < t.length ? t[i + 1] : androidx.media3.common.C.TIME_UNSET; }
    }

    // v145: frame rate of the current Media3 save (FrameDropEffect target) and the fastest step of a speed curve
    private int m3Fps = 30;
    static float stMax(org.json.JSONArray a) { float m = 0; for (int i = 1; i < a.length(); i += 2) m = Math.max(m, (float) a.optDouble(i, 1)); return m; }
}
