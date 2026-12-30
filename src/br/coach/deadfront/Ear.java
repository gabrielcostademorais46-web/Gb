package br.coach.deadfront;

import android.media.*;
import android.media.projection.MediaProjection;
import android.os.Build;
import java.io.ByteArrayOutputStream;

/** Ouve o som interno (Android 10+) e guarda só na memória os últimos 3 minutos com som. */
class Ear extends Thread {
    private static final int RATE = 16000;
    private final byte[] ring = new byte[RATE * 2 * 180];
    private int next, size;
    private AudioRecord record;
    private volatile boolean running = true;
    volatile boolean muted; // enquanto a própria Aurora fala

    /** @return null se o aparelho não permitir. Usa reflexão: compilamos com a plataforma 23. */
    static Ear open(MediaProjection projection) {
        if (Build.VERSION.SDK_INT < 29) return null;
        try {
            Class<?> config = Class.forName("android.media.AudioPlaybackCaptureConfiguration");
            Class<?> builder = Class.forName("android.media.AudioPlaybackCaptureConfiguration$Builder");
            Object b = builder.getConstructor(MediaProjection.class).newInstance(projection);
            for (int usage : new int[]{1 /* mídia */, 14 /* jogo */, 0 /* indefinido */}) {
                builder.getMethod("addMatchingUsage", int.class).invoke(b, usage);
            }
            AudioRecord.Builder r = new AudioRecord.Builder()
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
                    .setBufferSizeInBytes(RATE * 4);
            AudioRecord.Builder.class.getMethod("setAudioPlaybackCaptureConfig", config)
                    .invoke(r, builder.getMethod("build").invoke(b));
            Ear ear = new Ear();
            ear.record = r.build();
            ear.record.startRecording();
            ear.start();
            return ear;
        } catch (Exception e) {
            android.util.Log.w("Aurora", "sem captura de áudio", e);
            return null;
        }
    }

    @Override public void run() {
        byte[] chunk = new byte[RATE]; // meio segundo
        while (running) {
            int n = record.read(chunk, 0, chunk.length);
            if (n < 0) break;
            if (n == 0) continue;
            if (!muted && audible(chunk, n)) add(chunk, n); // silêncio não empurra o vídeo para fora
        }
        record.release();
    }

    private static boolean audible(byte[] b, int n) {
        for (int i = 1; i < n; i += 2) if (b[i] > 0 || b[i] < -1) return true;
        return false;
    }

    private synchronized void add(byte[] b, int n) {
        for (int i = 0; i < n; i++) {
            ring[next] = b[i];
            next = (next + 1) % ring.length;
        }
        size = Math.min(ring.length, size + n);
    }

    /** @return WAV com o que foi ouvido, ou null se não houve som. */
    synchronized byte[] wav() {
        if (size == 0) return null;
        java.nio.ByteBuffer h = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        h.put("RIFF".getBytes()).putInt(36 + size).put("WAVEfmt ".getBytes()).putInt(16)
                .putShort((short) 1).putShort((short) 1).putInt(RATE).putInt(RATE * 2)
                .putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(size);
        ByteArrayOutputStream out = new ByteArrayOutputStream(44 + size);
        out.write(h.array(), 0, 44);
        int start = (next - size + ring.length) % ring.length;
        int first = Math.min(size, ring.length - start);
        out.write(ring, start, first);
        out.write(ring, 0, size - first);
        return out.toByteArray();
    }

    void close() {
        running = false;
        try { record.stop(); } catch (IllegalStateException ignored) {}
    }
}
