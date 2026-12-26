package br.coach.deadfront;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import java.io.*;
import org.json.*;

/** Cópia das conversas num arquivo escolhido pelo usuário (ex.: Google Drive). Sem a chave da API. */
class Backup {
    static final String FILE = "backup_uri";
    private static final String[] KEYS = {Conversations.SAVED, Conversations.HISTORY, Memory.LOG,
            Memory.NOTES, Memory.SUMMARIES};

    static synchronized void write(Context c, SharedPreferences p, Uri uri) throws IOException, JSONException {
        JSONObject all = new JSONObject().put("aurora", 1);
        for (String k : KEYS) if (p.contains(k)) all.put(k, p.getString(k, ""));
        OutputStream out = c.getContentResolver().openOutputStream(uri, "wt");
        if (out == null) throw new IOException("arquivo indisponível");
        try { out.write(all.toString().getBytes("UTF-8")); } finally { out.close(); }
    }

    static void restore(Context c, SharedPreferences p, Uri uri) throws IOException, JSONException {
        InputStream in = c.getContentResolver().openInputStream(uri);
        if (in == null) throw new IOException("arquivo indisponível");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) bytes.write(b, 0, n);
        } finally { in.close(); }
        JSONObject all = new JSONObject(bytes.toString("UTF-8"));
        if (all.optInt("aurora") != 1) throw new JSONException("não é um backup da Aurora");
        SharedPreferences.Editor e = p.edit();
        for (String k : KEYS) {
            if (all.has(k)) e.putString(k, all.getString(k));
            else e.remove(k);
        }
        e.remove(Conversations.ID);
        e.putInt(Conversations.CURRENT, Conversations.current(p) + 1).apply();
    }

    /** Atualiza o arquivo ligado, se houver, sem travar a tela. */
    static void auto(Context context, final SharedPreferences p) {
        final String uri = p.getString(FILE, null);
        if (uri == null) return;
        final Context c = context.getApplicationContext();
        new Thread() {
            @Override public void run() {
                try { write(c, p, Uri.parse(uri)); }
                catch (Exception e) { android.util.Log.w("Aurora", "backup falhou", e); }
            }
        }.start();
    }
}
