package br.coach.deadfront;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.view.WindowManager;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Salva prints e vídeos da tela na galeria (pastas Aurora). O vídeo não tem som. */
class Recorder {
    private final Context context;
    private final MediaProjection projection;
    private MediaRecorder recorder;
    private VirtualDisplay display;
    private ParcelFileDescriptor file;
    private Uri uri;

    Recorder(Context context, MediaProjection projection) {
        this.context = context;
        this.projection = projection;
    }

    private Uri create(Uri collection, String folder, String name, String mime) throws IOException {
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        if (Build.VERSION.SDK_INT >= 29) v.put("relative_path", folder + "/Aurora");
        Uri result = context.getContentResolver().insert(collection, v);
        if (result == null) throw new IOException("sem acesso à galeria");
        return result;
    }

    private static String stamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date());
    }

    void saveScreenshot(byte[] jpeg) throws IOException {
        Uri target = create(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "Pictures",
                "aurora_" + stamp() + ".jpg", "image/jpeg");
        OutputStream out = context.getContentResolver().openOutputStream(target);
        try { out.write(jpeg); } finally { out.close(); }
    }

    boolean isRecording() { return recorder != null; }

    void start() throws IOException {
        Point p = new Point();
        ((WindowManager) context.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealSize(p);
        float scale = Math.min(1f, 1280f / Math.max(p.x, p.y));
        int width = Math.round(p.x * scale) / 16 * 16, height = Math.round(p.y * scale) / 16 * 16;
        try {
            uri = create(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "Movies",
                    "aurora_" + stamp() + ".mp4", "video/mp4");
            file = context.getContentResolver().openFileDescriptor(uri, "rw");
            recorder = new MediaRecorder();
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            recorder.setVideoSize(width, height);
            recorder.setVideoFrameRate(30);
            recorder.setVideoEncodingBitRate(5000000);
            recorder.setOutputFile(file.getFileDescriptor());
            recorder.prepare();
            display = projection.createVirtualDisplay("aurora-video", width, height,
                    context.getResources().getDisplayMetrics().densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, recorder.getSurface(), null, null);
            recorder.start();
        } catch (Exception e) {
            cleanup(true);
            throw new IOException(e);
        }
    }

    /** @return true se o vídeo ficou salvo. */
    boolean stop() {
        if (recorder == null) return false;
        boolean ok = true;
        try { recorder.stop(); } catch (RuntimeException e) { ok = false; } // gravação curta demais
        cleanup(!ok);
        return ok;
    }

    private void cleanup(boolean delete) {
        if (display != null) { display.release(); display = null; }
        if (recorder != null) { recorder.release(); recorder = null; }
        if (file != null) {
            try { file.close(); } catch (IOException ignored) { }
            file = null;
        }
        if (delete && uri != null) context.getContentResolver().delete(uri, null, null);
        uri = null;
    }
}
