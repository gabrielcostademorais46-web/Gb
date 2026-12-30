package br.coach.deadfront;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.*;

/** Tela de configuração: chave, modelo, contexto do jogo e permissões. */
public class MainActivity extends Activity {
    private static final int REQ_MIC = 1, REQ_SCREEN = 2, REQ_STORAGE = 3, REQ_SAVE = 4, REQ_RESTORE = 5;
    private boolean storageAsked;
    private EditText key, model, modelPro, memory, summaries, cfAccount, cfToken;
    private CheckBox orchestrate;
    private SharedPreferences prefs;
    private String loadedMemory = "", loadedSummaries = "";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("coach", MODE_PRIVATE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(p, p, p, p);

        button(box, "☰  MENU", new View.OnClickListener() {
            public void onClick(View v) { save(); showChats(); }
        });
        label(box, "Aurora", 24);
        label(box, "Chave da API Gemini (crie em aistudio.google.com/apikey)", 14);
        button(box, "ABRIR SITE DAS CHAVES", new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")));
                } catch (android.content.ActivityNotFoundException e) {
                    toast("Nenhum navegador encontrado. Abra aistudio.google.com/apikey");
                }
            }
        });
        key = field(box, prefs.getString("key", ""), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        if (prefs.getString("key", "").length() > 0) {
            key.setVisibility(View.GONE);
            button(box, "MOSTRAR / TROCAR CHAVE", new View.OnClickListener() {
                public void onClick(View v) {
                    key.setVisibility(key.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                }
            });
        }
        label(box, "Fotos (grátis): ID da conta Cloudflare", 14);
        cfAccount = field(box, prefs.getString("cf_account", ""), InputType.TYPE_CLASS_TEXT);
        label(box, "Fotos (grátis): token do Cloudflare com permissão Workers AI", 14);
        cfToken = field(box, prefs.getString("cf_token", ""), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        label(box, "Modelo rápido (dia a dia)", 14);
        model = field(box, prefs.getString("model5", Gemini.DEFAULT_FAST), InputType.TYPE_CLASS_TEXT);
        label(box, "Modelo forte / orquestrador (jogos, código, realismo, diagnóstico e prompts)", 14);
        modelPro = field(box, prefs.getString(Gemini.PREF_STRONG, Gemini.DEFAULT_STRONG), InputType.TYPE_CLASS_TEXT);
        orchestrate = new CheckBox(this);
        orchestrate.setText("Orquestrar multi-modelo (planeja e executa com o modelo forte nas tarefas pesadas)");
        orchestrate.setChecked(prefs.getBoolean(Gemini.PREF_ORCHESTRATE, true));
        box.addView(orchestrate);
        label(box, "Esforço da conversa (tarefas pesadas usam sempre o máximo)", 14);
        final RadioGroup effort = new RadioGroup(this);
        final String[] levels = {"low", "medium", "high"};
        String[] names = {"Rápido (pensa menos)", "Médio", "Máximo em tudo (demora mais)"};
        for (int i = 0; i < levels.length; i++) {
            RadioButton r = new RadioButton(this);
            r.setText(names[i]);
            r.setId(i + 1);
            effort.addView(r);
        }
        effort.check(java.util.Arrays.asList(levels).indexOf(prefs.getString("effort4", "low")) + 1);
        effort.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            public void onCheckedChanged(RadioGroup g, int id) {
                prefs.edit().putString("effort4", levels[id - 1]).apply();
            }
        });
        box.addView(effort);
        button(box, "TESTAR CONEXÃO", new View.OnClickListener() {
            public void onClick(View v) { testConnection(); }
        });
        label(box, "Memória: o que você ensinou (pode editar)", 14);
        memory = field(box, "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        label(box, "Resumos (os 10 últimos)", 14);
        summaries = field(box, "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);

        button(box, "INICIAR AURORA", new View.OnClickListener() {
            public void onClick(View v) { start(); }
        });
        button(box, "SALVAR CONVERSAS NO GOOGLE DRIVE", new View.OnClickListener() {
            public void onClick(View v) {
                save();
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
                        .putExtra(Intent.EXTRA_TITLE, "aurora-conversas.json"), REQ_SAVE);
            }
        });
        button(box, "RESTAURAR CONVERSAS DO DRIVE", new View.OnClickListener() {
            public void onClick(View v) {
                new android.app.AlertDialog.Builder(MainActivity.this)
                        .setMessage("Isso substitui as conversas e a memória deste celular pelas do backup.")
                        .setNegativeButton("Cancelar", null)
                        .setPositiveButton("Continuar", new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface dialog, int which) {
                                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                                        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_RESTORE);
                            }
                        }).show();
            }
        });
        button(box, "COMPARTILHAR CONVERSA ESCRITA", new View.OnClickListener() {
            public void onClick(View v) { share(); }
        });
        button(box, "PARAR", new View.OnClickListener() {
            public void onClick(View v) { stopService(new Intent(MainActivity.this, CoachService.class)); }
        });
        label(box, "Enquanto a Aurora está ligada, imagens da sua tela são enviadas ao Google quando você toca "
                + "em Falar, Analisar ou Resumo (e a cada 45 s no modo Auto). Desligue antes de abrir bancos ou senhas.", 13);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        setContentView(scroll);
        getWindow().setBackgroundDrawableResource(R.drawable.bg);
    }

    // Recarrega ao voltar, pois o serviço pode ter anotado coisas novas.
    @Override protected void onResume() {
        super.onResume();
        loadedMemory = prefs.getString(Memory.NOTES, "");
        loadedSummaries = prefs.getString(Memory.SUMMARIES, "");
        memory.setText(loadedMemory);
        summaries.setText(loadedSummaries);
    }

    @Override protected void onPostResume() {
        super.onPostResume();
        if (getIntent().getBooleanExtra("menu", false)) { getIntent().removeExtra("menu"); showChats(); }
    }

    @Override protected void onPause() {
        save();
        super.onPause();
    }

    /** Memória e resumos só são gravados se o usuário editou, para não apagar o que o serviço anotou. */
    private void save() {
        SharedPreferences.Editor e = prefs.edit()
                .putString("key", key.getText().toString().trim())
                .putString("model5", model.getText().toString().trim())
                .putString(Gemini.PREF_STRONG, modelPro.getText().toString().trim())
                .putBoolean(Gemini.PREF_ORCHESTRATE, orchestrate.isChecked())
                .putString("cf_account", cfAccount.getText().toString().trim())
                .putString("cf_token", cfToken.getText().toString().trim());
        String m = memory.getText().toString(), r = summaries.getText().toString();
        if (!m.equals(loadedMemory)) { e.putString(Memory.NOTES, m); loadedMemory = m; }
        if (!r.equals(loadedSummaries)) { e.putString(Memory.SUMMARIES, r); loadedSummaries = r; }
        e.apply();
    }

    private void testConnection() {
        save();
        final Gemini gemini = new Gemini(key.getText().toString().trim(), model.getText().toString().trim(), prefs);
        toast("Testando...");
        new Thread(new Runnable() {
            public void run() {
                long began = System.currentTimeMillis();
                String result;
                try {
                    gemini.test();
                    result = "Conexão OK em " + (System.currentTimeMillis() - began) / 1000.0 + " segundos.";
                } catch (java.net.UnknownHostException e) {
                    result = "Sem internet ou servidor inacessível.";
                } catch (java.net.SocketTimeoutException e) {
                    result = "A IA não respondeu a tempo.";
                } catch (Exception e) {
                    result = e.getClass() == java.io.IOException.class ? e.getMessage() : "Falha no teste.";
                }
                final String message = result;
                runOnUiThread(new Runnable() {
                    public void run() { toast(message); }
                });
            }
        }).start();
    }

    /** Menu de conversas: Recentes, a atual destacada e o botão Nova conversa. */
    private boolean onlySaved;

    private void showChats() {
        final Dialog menu = new Dialog(this, android.R.style.Theme_Material_NoActionBar);
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setBackgroundColor(0xFF121212);
        screen.setPadding(dp(12), dp(16), dp(12), dp(16));

        menuItem(screen, "💬  Recentes", menu, new Runnable() { public void run() { onlySaved = false; showChats(); } });
        menuItem(screen, "★  Guardadas", menu, new Runnable() { public void run() { onlySaved = true; showChats(); } });
        menuItem(screen, "⚙  Configurações", menu, new Runnable() { public void run() { onlySaved = false; } });

        TextView header = text(onlySaved ? "Guardadas" : "Recentes", 0xFFBDBBB5);
        header.setTypeface(null, android.graphics.Typeface.BOLD);
        screen.addView(header);

        LinearLayout items = new LinearLayout(this);
        items.setOrientation(LinearLayout.VERTICAL);
        if (!Conversations.isEmpty(prefs) && (!onlySaved || Conversations.isStar(prefs, -1))) {
            String title = shortTitle(Conversations.title(prefs.getString(Memory.LOG, "")));
            row(items, title, true, menu, -1);
        }
        String[] titles = Conversations.titles(prefs);
        for (int i = 0; i < titles.length; i++) if (!onlySaved || Conversations.isStar(prefs, i)) row(items, shortTitle(titles[i]), false, menu, i);
        if (items.getChildCount() == 0) items.addView(text(onlySaved ? "Segure uma conversa em Recentes para guardar." : "Ainda não há conversas.", 0xFF8A8883));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(items);
        screen.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        TextView fresh = text("+  Nova conversa", 0xFF121212);
        fresh.setBackground(pill(0xFFFFFFFF, 30));
        fresh.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                stopService(new Intent(MainActivity.this, CoachService.class));
                Conversations.startNew(prefs);
                menu.dismiss();
                finish(); // volta ao chat
            }
        });
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(-2, -2);
        right.gravity = android.view.Gravity.RIGHT;
        screen.addView(fresh, right);

        menu.setContentView(screen);
        menu.show();
    }

    /** index -1 é a conversa aberta. Toque mostra o texto; segurar apaga. */
    private void row(LinearLayout items, final String title, boolean current, final Dialog menu, final int index) {
        TextView t = text("○   " + title, 0xFFF2F1ED);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (current) t.setBackground(pill(0xFF3D3D3D, 14));
        t.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                String log = index < 0 ? prefs.getString(Memory.LOG, "") : Conversations.log(prefs, index);
                new AlertDialog.Builder(MainActivity.this).setTitle(title).setMessage(log)
                        .setPositiveButton("Continuar", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int which) {
                                stopService(new Intent(MainActivity.this, CoachService.class));
                                if (index >= 0) Conversations.open(prefs, index);
                                menu.dismiss();
                                finish();
                            }
                        })
                        .setNegativeButton("Voltar", null).show();
            }
        });
        t.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                final boolean star = Conversations.isStar(prefs, index);
                new AlertDialog.Builder(MainActivity.this).setTitle(title)
                        .setItems(new String[]{star ? "Remover das guardadas" : "Guardar", "Apagar"},
                                new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface choice, int which) {
                        if (which == 0) {
                            Conversations.toggleStar(prefs, index);
                            menu.dismiss();
                            showChats();
                        } else {
                confirm("Apagar esta conversa?", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        stopService(new Intent(MainActivity.this, CoachService.class));
                        if (index < 0) Conversations.deleteCurrent(prefs);
                        else Conversations.delete(prefs, index);
                        menu.dismiss();
                        showChats();
                    }
                });
                        }
                    }
                }).show();
                return true;
            }
        });
        items.addView(t, new LinearLayout.LayoutParams(-1, -2));
    }

    private void menuItem(LinearLayout screen, String label, final Dialog menu, final Runnable action) {
        TextView t = text(label, 0xFFF2F1ED);
        t.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { menu.dismiss(); action.run(); }
        });
        screen.addView(t, new LinearLayout.LayoutParams(-1, -2));
    }

    private static String shortTitle(String title) {
        int at = title.indexOf("  ");
        return at < 0 ? title : title.substring(at + 2);
    }

    private TextView text(String s, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(17);
        t.setTextColor(color);
        t.setPadding(dp(18), dp(16), dp(18), dp(16));
        return t;
    }

    private android.graphics.drawable.GradientDrawable pill(int color, int radius) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private void confirm(String question, DialogInterface.OnClickListener yes) {
        new AlertDialog.Builder(this).setMessage(question)
                .setPositiveButton("Apagar", yes).setNegativeButton("Cancelar", null).show();
    }

    private void share() {
        String log = prefs.getString(Memory.LOG, "");
        if (log.isEmpty()) { toast("Ainda não há conversa registrada."); return; }
        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, log), "Enviar conversa"));
    }

    /** Pede uma permissão por vez; o usuário toca em INICIAR de novo se precisar. */
    private void start() {
        if (key.getText().toString().trim().isEmpty()) { toast("Cole a chave da API primeiro."); return; }
        save();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        if (!storageAsked && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            storageAsked = true;
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            toast("Ative \"sobrepor a outros apps\", volte e toque em INICIAR.");
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        MediaProjectionManager m = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        startActivityForResult(wholeScreenIntent(m), REQ_SCREEN);
    }

    /** Android 14+: pede a tela inteira, sem a opção "um único app" (que fica preta ao trocar de app). */
    private Intent wholeScreenIntent(MediaProjectionManager m) {
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            try { // via reflexão: compilamos com a plataforma 23
                Class<?> config = Class.forName("android.media.projection.MediaProjectionConfig");
                Object whole = config.getMethod("createConfigForDefaultDisplay").invoke(null);
                return (Intent) MediaProjectionManager.class.getMethod("createScreenCaptureIntent", config)
                        .invoke(m, whole);
            } catch (Exception e) {
                android.util.Log.w("Aurora", "captura de tela inteira indisponível", e);
            }
        }
        return m.createScreenCaptureIntent();
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        if (req == REQ_STORAGE) { start(); return; } // sem ele, só print e vídeo falham
        if (req != REQ_MIC) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) start();
        else toast("Sem microfone não há chat de voz. Libere nas configurações do app.");
    }

    @Override protected void onActivityResult(int req, int result, Intent data) {
        if ((req == REQ_SAVE || req == REQ_RESTORE) && result == RESULT_OK && data != null) {
            backup(req == REQ_RESTORE, data);
        }
        if (req != REQ_SCREEN || result != RESULT_OK || data == null) return;
        stopService(new Intent(this, CoachService.class));
        startService(new Intent(this, CoachService.class).putExtra("code", result).putExtra("data", data));
        toast("Aurora ligada. Pode usar o celular.");
        moveTaskToBack(true);
    }

    private void backup(final boolean restore, Intent data) {
        final android.net.Uri uri = data.getData();
        if (uri == null) return;
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (SecurityException e) {
            android.util.Log.w("Aurora", "sem acesso permanente ao backup", e);
        }
        new Thread() { // o Drive pode demorar
            @Override public void run() {
                String message;
                try {
                    if (restore) Backup.restore(MainActivity.this, prefs, uri);
                    else Backup.write(MainActivity.this, prefs, uri);
                    prefs.edit().putString(Backup.FILE, uri.toString()).apply();
                    message = restore ? "Conversas restauradas." : "Conversas salvas.";
                } catch (Exception e) {
                    message = "Não deu certo: " + e.getMessage();
                }
                final String text = message;
                runOnUiThread(new Runnable() {
                    public void run() {
                        toast(text);
                        if (restore) recreate();
                    }
                });
            }
        }.start();
    }

    @Override protected void onStop() {
        super.onStop();
        Backup.auto(this, prefs);
    }

    private void label(LinearLayout box, String text, int sp) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setPadding(0, 18, 0, 4);
        box.addView(t);
    }

    private EditText field(LinearLayout box, String value, int type) {
        EditText e = new EditText(this);
        e.setInputType(type);
        e.setText(value);
        box.addView(e);
        return e;
    }

    private void button(LinearLayout box, String text, View.OnClickListener action) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(0xFF1A100A);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFFF0914A));
        b.setOnClickListener(action);
        box.addView(b);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
