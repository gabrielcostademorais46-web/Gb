package br.coach.deadfront;

import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import java.text.Normalizer;
import java.util.*;

/** Modo conversa: responde sozinho um único contato do WhatsApp, com limites. */
class ChatMode {
    private static final int MAX = 10;
    private static final long MINUTES = 10;
    private static final String ID = "com.whatsapp:id/";
    private static final String SENSITIVE = "(?s).*\\b(pix|dinheiro|reais|pagar|pagamento|emprest\\w*|banco|cartao|senha|codigo|cpf|rg|"
            + "endereco|onde (voce )?mora|foto sua|nude\\w*|hospital|acidente|morreu|policia|socorro|parar|para com isso)\\b.*|.*r\\$.*";

    private final CoachService app;
    private final Gemini gemini;
    private String contact;
    private int session, sent;
    private long until;
    private boolean busy, waitOwn;
    private Button stop;

    ChatMode(CoachService app, Gemini gemini) { this.app = app; this.gemini = gemini; }

    private static class Screen {
        String title, last;
        boolean incoming;
        AccessibilityNodeInfo entry, send;
        final StringBuilder talk = new StringBuilder();
    }

    /** Lê somente os elementos do WhatsApp; null se a conversa não está na tela. */
    private Screen read() {
        ScreenControl control = ScreenControl.instance;
        if (control == null) return null;
        Screen s = new Screen();
        int width = app.getResources().getDisplayMetrics().widthPixels, bottom = -1;
        for (AccessibilityNodeInfo n : control.nodes()) {
            String id = n.getViewIdResourceName();
            if (id == null || !id.startsWith(ID)) continue;
            id = id.substring(ID.length());
            if (id.equals("conversation_contact_name")) s.title = String.valueOf(n.getText());
            else if (id.equals("entry")) s.entry = n;
            else if (id.equals("send")) s.send = n;
            else if (id.equals("message_text") && n.getText() != null) {
                Rect r = new Rect();
                n.getBoundsInScreen(r);
                boolean in = r.left < width * 0.12f;
                s.talk.append(in ? "CONTATO: " : "EU: ").append(n.getText()).append('\n');
                if (r.top > bottom) { bottom = r.top; s.last = n.getText().toString(); s.incoming = in; }
            }
        }
        return s.title == null || s.entry == null ? null : s;
    }

    /** O campo vazio expõe a dica "Mensagem" como texto. */
    private static boolean empty(AccessibilityNodeInfo e) {
        CharSequence t = e.getText();
        return t == null || t.length() == 0 || t.toString().equals("Mensagem");
    }

    void start() {
        if (contact != null) { app.reply("O modo conversa já está ligado."); return; }
        Screen s = read();
        if (s == null) { app.reply("Abra a conversa no WhatsApp, ative o controle da tela e peça de novo."); return; }
        if (!empty(s.entry)) { app.reply("Apague o texto do campo e peça de novo."); return; }
        contact = s.title;
        sent = 0;
        busy = false;
        until = System.currentTimeMillis() + MINUTES * 60000;
        session++;
        showStop();
        send("Aviso: agora quem responde é a Aurora, uma assistente de IA, por até 10 minutos. Para encerrar, escreva parar.");
        app.reply("Modo conversa ligado só para " + contact + ".");
        tick(session);
    }

    void stop(String why) {
        if (contact == null) return;
        contact = null;
        session++;
        if (stop != null) { app.windows.removeView(stop); stop = null; }
        app.reply("Modo conversa desligado. " + why);
    }

    private void showStop() {
        stop = new Button(app);
        stop.setText("PARAR conversa");
        stop.setBackgroundColor(0xFFD32F2F);
        stop.setTextColor(0xFFFFFFFF);
        stop.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { stop("Você parou."); } });
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-2, -2, 2038,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.RIGHT;
        lp.y = 260;
        app.windows.addView(stop, lp);
    }

    private void tick(final int mine) {
        app.ui.postDelayed(new Runnable() {
            public void run() {
                if (mine != session) return;
                check(mine);
                if (mine == session) tick(mine);
            }
        }, 3000);
    }

    private void check(final int mine) {
        if (System.currentTimeMillis() > until) { stop("Passaram 10 minutos."); return; }
        if (busy) return;
        Screen s = read();
        if (s == null || !s.title.equals(contact)) { stop("A conversa saiu da tela."); return; }
        if (!empty(s.entry)) { stop("Há texto no campo, então deixei com você."); return; }
        if (s.last == null) return;
        if (!s.incoming) { waitOwn = false; return; }
        if (waitOwn) return;
        if (sensitive(s.last)) { stop("Assunto sensível ou pedido para parar: responda você."); return; }
        if (sent >= MAX) { stop("Cheguei a 10 mensagens."); return; }
        busy = true;
        final String talk = s.talk.toString(), answering = s.last;
        new Thread(new Runnable() {
            public void run() {
                String r;
                try { r = gemini.autoReply(talk).trim(); }
                catch (Exception e) { r = ""; }
                final String text = r;
                app.ui.post(new Runnable() {
                    public void run() {
                        if (mine != session) return;
                        busy = false;
                        Screen now = read();
                        if (text.length() == 0) stop("A IA falhou.");
                        else if (text.startsWith("PARAR") || sensitive(text)) stop("Isso precisa de você.");
                        // Chegou outra mensagem enquanto eu escrevia: responde na próxima volta.
                        else if (now != null && answering.equals(now.last)) { sent++; send(text); }
                    }
                });
            }
        }).start();
    }

    private static boolean sensitive(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).matches(SENSITIVE);
    }

    private void send(final String text) {
        Screen s = read();
        if (s == null || !s.title.equals(contact) || !empty(s.entry)) { stop("Não consegui escrever."); return; }
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        s.entry.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
        busy = true;
        final int mine = session;
        app.ui.postDelayed(new Runnable() {
            public void run() {
                if (mine != session) return;
                Screen now = read();
                if (now != null && now.title.equals(contact) && now.send != null
                        && text.contentEquals(String.valueOf(now.entry.getText()))
                        && now.send.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    waitOwn = true;
                    busy = false;
                } else stop("Não consegui enviar.");
            }
        }, 800);
    }
}
