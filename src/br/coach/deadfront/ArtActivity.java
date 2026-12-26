package br.coach.deadfront;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.media.MediaScannerConnection;
import android.os.Bundle;
import android.os.Environment;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/** Mostra uma foto, desenho ou modelo 3D e salva no celular. */
public class ArtActivity extends Activity {
    static String kind, data; // grande demais para ir no Intent

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (kind == null) { finish(); return; }
        if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
        }
        WebView web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setBlockNetworkLoads(true);
        web.addJavascriptInterface(this, "Aurora");
        web.loadDataWithBaseURL(null, Art.page(kind, data), "text/html", "utf-8", null);
        setContentView(web);
    }

    @JavascriptInterface public void save(String type, String base64) {
        if (!type.matches("jpg|png|svg|obj")) return;
        boolean picture = type.equals("jpg") || type.equals("png");
        try {
            File dir = new File(Environment.getExternalStoragePublicDirectory(
                    picture ? Environment.DIRECTORY_PICTURES : Environment.DIRECTORY_DOWNLOADS), "Aurora");
            if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("pasta");
            File file = new File(dir, "aurora_" + System.currentTimeMillis() + "." + type);
            OutputStream out = new FileOutputStream(file);
            try { out.write(Base64.decode(base64, Base64.DEFAULT)); } finally { out.close(); }
            MediaScannerConnection.scanFile(this, new String[]{file.getPath()}, null, null);
            problem(picture ? "Salvo na galeria, pasta Aurora." : "Salvo em Downloads, pasta Aurora.");
        } catch (Exception e) {
            problem("Não consegui salvar. Libere o armazenamento do app.");
        }
    }

    @JavascriptInterface public void problem(final String message) {
        runOnUiThread(new Runnable() {
            public void run() { Toast.makeText(ArtActivity.this, message, Toast.LENGTH_LONG).show(); }
        });
    }
}
