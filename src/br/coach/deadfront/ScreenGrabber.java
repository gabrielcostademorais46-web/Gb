package br.coach.deadfront;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.os.Handler;
import android.view.Display;
import android.view.WindowManager;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

/** Guarda o quadro mais recente da tela e só converte para JPEG quando pedido. */
class ScreenGrabber {
    private static final int MAX_SIDE = 960;
    private final Context context;
    private final Handler handler;
    private VirtualDisplay display;
    private ImageReader reader;
    private Image latest;
    private int width, height;

    ScreenGrabber(Context context, MediaProjection projection, Handler handler) {
        this.context = context;
        this.handler = handler;
        int[] s = size();
        width = s[0];
        height = s[1];
        reader = newReader();
        display = projection.createVirtualDisplay("coach", width, height,
                context.getResources().getDisplayMetrics().densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, handler);
    }

    private int[] size() {
        WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        Display d = wm.getDefaultDisplay();
        Point p = new Point();
        d.getRealSize(p);
        float scale = Math.min(1f, MAX_SIDE / (float) Math.max(p.x, p.y));
        return new int[]{Math.round(p.x * scale), Math.round(p.y * scale)};
    }

    private ImageReader newReader() {
        ImageReader r = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3);
        r.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
            public void onImageAvailable(ImageReader source) {
                synchronized (ScreenGrabber.this) {
                    if (source != reader) return;
                    if (latest != null) { latest.close(); latest = null; }
                    latest = source.acquireLatestImage();
                }
            }
        }, handler);
        return r;
    }

    /** O jogo costuma estar em paisagem: ajusta a captura quando a tela gira. */
    synchronized void refreshSize() {
        int[] s = size();
        if (display == null || (s[0] == width && s[1] == height)) return;
        width = s[0];
        height = s[1];
        ImageReader old = reader;
        if (latest != null) { latest.close(); latest = null; }
        reader = newReader();
        display.resize(width, height, context.getResources().getDisplayMetrics().densityDpi);
        display.setSurface(reader.getSurface());
        old.close();
    }

    /** @return JPEG da tela, ou null se ainda não chegou nenhum quadro. */
    synchronized byte[] jpeg(int quality) {
        if (latest == null) return null;
        Image.Plane plane = latest.getPlanes()[0];
        ByteBuffer buffer = plane.getBuffer();
        buffer.rewind();
        int rowPixels = plane.getRowStride() / plane.getPixelStride();
        Bitmap padded = Bitmap.createBitmap(rowPixels, height, Bitmap.Config.ARGB_8888);
        if (buffer.remaining() < padded.getByteCount()) {
            ByteBuffer full = ByteBuffer.allocate(padded.getByteCount());
            full.put(buffer);
            full.rewind();
            buffer = full;
        }
        padded.copyPixelsFromBuffer(buffer);
        Bitmap cropped = Bitmap.createBitmap(padded, 0, 0, width, height);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        cropped.compress(Bitmap.CompressFormat.JPEG, quality, out);
        if (padded != cropped) padded.recycle();
        cropped.recycle();
        return out.toByteArray();
    }

    synchronized void release() {
        if (display != null) { display.release(); display = null; }
        if (latest != null) { latest.close(); latest = null; }
        reader.close();
    }
}
