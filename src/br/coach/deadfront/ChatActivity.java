package br.coach.deadfront;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.style.BackgroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.util.Linkify;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import android.graphics.BitmapFactory;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

/** Chat por texto: funciona sem ligar o serviço, sem microfone e sem captura de tela. */
public class ChatActivity extends Activity {
    private SharedPreferences prefs;
    private LinearLayout list;
    private ScrollView scroll;
    private EditText input;
    private Button send, cancelEdit;
    private TextView live; // balão da resposta que está chegando
    private String editing; // id da conversa cuja última pergunta está sendo editada

    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static ChatActivity visible;
    private static Job job; // continua mesmo se a tela for fechada
    private static String failure, failureChat;

    /** Uma resposta em andamento. Os campos só mudam na thread principal, menos latest. */
    private static class Job {
        SharedPreferences prefs;
        Gemini gemini;
        String chat, question;
        boolean replace;
        volatile String latest = "";
        volatile String status = "";
        boolean scheduled;

        /** Grava o que chegou; chamado ao terminar, ao parar ou ao falhar. */
        void finish(String answer, String problem) {
            if (job != this) return; // já parada
            job = null;
            if (answer != null && answer.length() > 0) Conversations.answer(prefs, chat, question, answer, replace);
            failure = problem;
            failureChat = chat;
            if (visible != null) visible.show();
        }

        void stop() {
            gemini.cancel();
            String partial = Markdown.visible(latest);
            finish(partial.length() == 0 ? (replace ? null : "(Resposta interrompida.)")
                    : partial + "\n\n(Resposta interrompida.)", null);
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("coach", MODE_PRIVATE);
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setBackgroundColor(0xFF121212);

        Button menu = button("☰  Aurora");
        menu.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                startActivity(new Intent(ChatActivity.this, MainActivity.class).putExtra("menu", true));
            }
        });
        screen.addView(menu, new LinearLayout.LayoutParams(-2, -2));
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll = new ScrollView(this);
        scroll.addView(list);
        screen.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        cancelEdit = button("Editando a última mensagem  ✕");
        cancelEdit.setVisibility(View.GONE);
        cancelEdit.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { input.setText(""); stopEditing(); }
        });
        screen.addView(cancelEdit, new LinearLayout.LayoutParams(-2, -2));

        LinearLayout bar = new LinearLayout(this);
        input = new EditText(this);
        input.setHint("Converse sobre jogos ou qualquer assunto");
        input.setTextColor(0xFFFFFFFF);
        input.setHintTextColor(0xFF8A8883);
        input.setMaxLines(6);
        bar.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        send = button("Enviar");
        send.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (job != null) { job.stop(); return; }
                String question = input.getText().toString().trim();
                if (question.length() == 0) return;
                boolean replace = editing != null && editing.equals(Conversations.id(prefs));
                if (ask(question, replace)) { input.setText(""); stopEditing(); }
            }
        });
        bar.addView(send);
        screen.addView(bar);
        setContentView(screen);
    }

    private Button button(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        return b;
    }

    @Override protected void onResume() {
        super.onResume();
        visible = this;
        if (editing != null && !editing.equals(Conversations.id(prefs))) { input.setText(""); stopEditing(); }
        show();
    }

    @Override protected void onPause() { if (visible == this) visible = null; super.onPause(); }

    private void stopEditing() {
        editing = null;
        cancelEdit.setVisibility(View.GONE);
    }

    private void show() {
        list.removeAllViews();
        live = null;
        String chat = Conversations.id(prefs);
        String log = prefs.getString(Memory.LOG, "");
        boolean here = job != null && job.chat.equals(chat);
        // Refazendo: a troca antiga sai da tela, mas só é apagada quando a nova chegar.
        if (here && job.replace) {
            int at = Conversations.lastQuestion(log);
            if (at >= 0) log = log.substring(0, at);
        }
        String[] entries = log.length() == 0 ? new String[0] : log.split("\\n(?=\\[\\d\\d/\\d\\d )");
        if (entries.length == 0 && !here) bubble("Fala! Sobre o que vamos conversar?", false);
        int lastMine = -1;
        for (int i = 0; i < entries.length; i++) if (entries[i].contains("] Você: ")) lastMine = i;
        for (int i = 0; i < entries.length; i++) {
            String m = entries[i];
            boolean mine = m.contains("] Você: ");
            int at = m.indexOf(": ", m.indexOf("] ") + 1);
            final String text = at < 0 ? m.trim() : m.substring(at + 2).trim();
            if (mine) bubble(text, true);
            else {
                if (Art.shown(text).length() > 0) bubble(Art.shown(text), false);
                art(text);
            }
            LinearLayout actions = new LinearLayout(this);
            action(actions, "Copiar", new Runnable() { public void run() { copy(text); } });
            final String code = mine ? "" : Markdown.codeBlocks(text);
            if (code.length() > 0) action(actions, "Copiar código", new Runnable() { public void run() { copy(code); } });
            if (job == null && i == lastMine) action(actions, "Editar", new Runnable() {
                public void run() {
                    editing = Conversations.id(prefs);
                    input.setText(text);
                    input.setSelection(input.length());
                    input.requestFocus();
                    cancelEdit.setVisibility(View.VISIBLE);
                }
            });
            if (job == null && i == entries.length - 1 && lastMine >= 0) {
                final String question = Conversations.text(entries[lastMine]);
                action(actions, "Refazer", new Runnable() { public void run() { ask(question, true); } });
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.gravity = mine ? Gravity.RIGHT : Gravity.LEFT;
            list.addView(actions, lp);
        }
        if (here) {
            if (job.replace) bubble(job.question, true);
            String soFar = Art.shown(Markdown.visible(job.latest));
            String fallback = job.status.length() == 0 ? "Pensando..." : job.status;
            live = bubble(soFar.length() == 0 ? fallback : soFar, false);
        }
        if (failure != null && chat.equals(failureChat)) bubble(failure, false);
        send.setText(job == null ? "Enviar" : "Parar");
        toBottom();
    }

    /** Foto, desenho ou modelo 3D que veio na resposta. */
    private void art(String text) {
        final String file = Art.photoFile(text);
        if (file != null) {
            final File photo = new File(getFilesDir(), file);
            BitmapFactory.Options half = new BitmapFactory.Options();
            half.inSampleSize = 2;
            android.graphics.Bitmap bitmap = BitmapFactory.decodeFile(photo.getPath(), half);
            if (bitmap == null) { bubble("(Foto não encontrada neste celular.)", false); return; }
            ImageView view = new ImageView(this);
            view.setImageBitmap(bitmap);
            view.setAdjustViewBounds(true);
            view.setPadding(16, 10, 16, 10);
            view.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { openPhoto(photo); }
            });
            list.addView(view, new LinearLayout.LayoutParams(-1, -2));
        }
        for (final String kind : new String[]{"svg", "obj"}) {
            final String code = Art.block(text, kind);
            if (code == null) continue;
            Button b = button(kind.equals("svg") ? "🎨  Ver desenho" : "🧊  Ver modelo 3D");
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { open(kind, code); }
            });
            list.addView(b, new LinearLayout.LayoutParams(-2, -2));
        }
    }

    private void openPhoto(File photo) {
        try {
            byte[] bytes = new byte[(int) photo.length()];
            java.io.DataInputStream in = new java.io.DataInputStream(new FileInputStream(photo));
            try { in.readFully(bytes); } finally { in.close(); }
            open("img", "data:image/jpeg;base64," + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP));
        } catch (java.io.IOException e) {
            Toast.makeText(this, "Não consegui abrir a foto.", Toast.LENGTH_SHORT).show();
        }
    }

    private void open(String kind, String data) {
        ArtActivity.kind = kind;
        ArtActivity.data = data;
        startActivity(new Intent(this, ArtActivity.class));
    }

    private void action(LinearLayout row, String label, final Runnable run) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(13);
        t.setTextColor(0xFF9A9893);
        t.setPadding(28, 6, 28, 18);
        t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { run.run(); } });
        row.addView(t);
    }

    private void copy(String text) {
        ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE))
                .setPrimaryClip(ClipData.newPlainText("Aurora", text));
        Toast.makeText(this, "Copiado.", Toast.LENGTH_SHORT).show();
    }

    private TextView bubble(String text, boolean mine) {
        TextView t = new TextView(this);
        t.setTextSize(16);
        t.setTextColor(0xFFF2F1ED);
        t.setTextIsSelectable(true);
        t.setPadding(32, 22, 32, 22);
        if (mine) {
            t.setText(text);
            GradientDrawable d = new GradientDrawable();
            d.setColor(0xFF2F2F2F);
            d.setCornerRadius(36);
            t.setBackground(d);
        } else format(t, text);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = mine ? Gravity.RIGHT : Gravity.LEFT;
        lp.setMargins(mine ? 120 : 16, 10, 16, mine ? 2 : 2);
        list.addView(t, lp);
        return t;
    }

    private static void format(TextView t, String source) {
        Markdown m = Markdown.parse(source);
        SpannableString s = new SpannableString(m.text.toString());
        for (Markdown.Span span : m.spans) {
            if (span.type == Markdown.CODE) {
                s.setSpan(new TypefaceSpan("monospace"), span.start, span.end, 33);
                s.setSpan(new BackgroundColorSpan(0xFF262626), span.start, span.end, 33);
            } else {
                s.setSpan(new StyleSpan(span.type == Markdown.ITALIC ? Typeface.ITALIC : Typeface.BOLD),
                        span.start, span.end, 33);
                if (span.type == Markdown.HEADING) s.setSpan(new RelativeSizeSpan(1.15f), span.start, span.end, 33);
            }
        }
        t.setText(s);
        Linkify.addLinks(t, Linkify.WEB_URLS);
    }

    private void toBottom() {
        scroll.post(new Runnable() { public void run() { scroll.fullScroll(View.FOCUS_DOWN); } });
    }

    /** Atualiza só o balão da resposta; não puxa a tela se o usuário subiu para ler. */
    private void update(Job from) {
        if (live == null || !from.chat.equals(Conversations.id(prefs))) return;
        String soFar = Art.shown(Markdown.visible(from.latest));
        if (soFar.length() == 0) soFar = from.status;
        if (soFar.length() == 0) return;
        boolean atBottom = list.getHeight() - scroll.getScrollY() - scroll.getHeight() < 120;
        format(live, soFar);
        if (atBottom) toBottom();
    }

    /** Gera a foto pedida pela IA; uma falha vira aviso dentro da própria resposta. */
    private static String withPhoto(final Job mine, String answer, String prompt, String account, String token,
            File folder) {
        if (account.length() == 0 || token.length() == 0) {
            return answer + "\n\nPara eu gerar fotos, cole o ID da conta e o token do Cloudflare em ☰, Configurações.";
        }
        mine.latest = answer + "\n\nGerando a foto...";
        UI.post(new Runnable() { public void run() { if (job == mine && visible != null) visible.update(mine); } });
        try {
            byte[] jpeg = Art.photo(account, token, prompt);
            if (job != mine) return answer;
            String name = "foto_" + System.currentTimeMillis() + ".jpg";
            FileOutputStream out = new FileOutputStream(new File(folder, name));
            try { out.write(jpeg); } finally { out.close(); }
            return answer + "\n[foto:" + name + "]";
        } catch (java.net.UnknownHostException e) {
            return answer + "\n\n(Sem internet para gerar a foto.)";
        } catch (Exception e) {
            return answer + "\n\n(" + (e.getClass() == java.io.IOException.class ? e.getMessage()
                    : "Não consegui gerar a foto.") + ")";
        }
    }

    /** replace refaz a última troca. Devolve false se não deu para começar. */
    private boolean ask(String question, boolean replace) {
        if (job != null) return false;
        String key = prefs.getString("key", "");
        failure = null;
        if (key.length() == 0) {
            failure = "Primeiro cole sua chave da API em ☰, Configurações.";
            failureChat = Conversations.id(prefs);
            show();
            return false;
        }
        final Job mine = new Job();
        mine.prefs = prefs;
        mine.gemini = new Gemini(key, prefs.getString("model5", Gemini.DEFAULT_FAST), prefs);
        mine.chat = Conversations.id(prefs);
        mine.question = question;
        mine.replace = replace;
        // Só pula a última troca do histórico se ela chegou a ter resposta.
        String log = prefs.getString(Memory.LOG, "");
        int at = Conversations.lastQuestion(log);
        final boolean skipLast = replace && at >= 0 && log.indexOf("] Aurora: ", at) >= 0;
        if (!replace) Conversations.ask(prefs, question);
        final File folder = getFilesDir();
        final String account = prefs.getString("cf_account", ""), token = prefs.getString("cf_token", "");
        job = mine;
        show();
        new Thread(new Runnable() {
            public void run() {
                String answer = null, error = null;
                try {
                    mine.gemini.setStatus(new Gemini.Status() {
                        public void onStatus(final String message) {
                            mine.status = message;
                            UI.post(new Runnable() {
                                public void run() { if (job == mine && visible != null) visible.update(mine); }
                            });
                        }
                    });
                    answer = mine.gemini.chat(mine.question, skipLast, new Gemini.Stream() {
                        public void onText(String soFar) {
                            mine.latest = soFar;
                            synchronized (mine) {
                                if (mine.scheduled) return;
                                mine.scheduled = true;
                            }
                            UI.postDelayed(new Runnable() { // no máximo ~10 atualizações por segundo
                                public void run() {
                                    synchronized (mine) { mine.scheduled = false; }
                                    if (job == mine && visible != null) visible.update(mine);
                                }
                            }, 100);
                        }
                    });
                    String prompt = Art.photoPrompt(answer);
                    if (prompt != null) answer = withPhoto(mine, answer, prompt, account, token, folder);
                } catch (java.net.UnknownHostException e) {
                    error = "Sem internet.";
                } catch (Exception e) {
                    error = e.getClass() == java.io.IOException.class ? e.getMessage() : "Falha ao consultar a IA.";
                }
                final String a = answer, problem = error;
                UI.post(new Runnable() {
                    public void run() {
                        String partial = Markdown.visible(mine.latest);
                        // A conexão caiu no meio: guarda o que já tinha chegado.
                        if (a == null && !mine.replace && partial.length() > 0)
                            mine.finish(partial + "\n\n(Resposta incompleta.)", problem);
                        else mine.finish(a, problem);
                        Backup.auto(getApplicationContext(), mine.prefs);
                    }
                });
            }
        }).start();
        return true;
    }
}
