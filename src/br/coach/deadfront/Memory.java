package br.coach.deadfront;

import android.content.SharedPreferences;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Memória de longo prazo em texto puro, para o jogador poder ler e editar. */
class Memory {
    static final String NOTES = "memory", SUMMARIES = "summaries";
    private static final String SEPARATOR = "\n\n## ";
    private static final int MAX_SUMMARIES = 10;
    private static final String[] COMMANDS = {"lembre que", "lembra que", "lembre-se que", "anota", "anote",
            "aprenda que", "aprende que", "guarda que", "guarde que"};

    /** Se a fala for um pedido para memorizar, salva sem gastar a API e devolve true. */
    static boolean teach(SharedPreferences p, String speech) {
        String lower = speech.trim().toLowerCase(new Locale("pt", "BR"));
        for (String command : COMMANDS) {
            if (!lower.startsWith(command + " ")) continue;
            String fact = speech.trim().substring(command.length()).trim();
            String old = p.getString(NOTES, "");
            String all = old + (old.isEmpty() ? "" : "\n") + "- " + fact;
            while (all.length() > MAX_NOTES_CHARS && all.indexOf('\n') >= 0) all = all.substring(all.indexOf('\n') + 1);
            p.edit().putString(NOTES, all).apply();
            return true;
        }
        return false;
    }

    private static final String TAG = "MEMORIA:";
    private static final int MAX_NOTES_CHARS = 6000;

    /** Tira da resposta as linhas MEMORIA: e, se learn, guarda os fatos novos. */
    static String extract(SharedPreferences p, String answer, boolean learn) {
        StringBuilder spoken = new StringBuilder();
        String notes = p.getString(NOTES, "");
        boolean saved = false;
        for (String line : answer.split("\n")) {
            String t = line.trim();
            if (!t.startsWith(TAG)) {
                spoken.append(line).append('\n');
                continue;
            }
            String fact = t.substring(TAG.length()).trim();
            if (!learn || fact.isEmpty() || (notes + "\n").contains("- " + fact + "\n")) continue;
            notes += (notes.isEmpty() ? "" : "\n") + "- " + fact;
            saved = true;
        }
        // Limite de tamanho: descarta as anotações mais antigas.
        while (notes.length() > MAX_NOTES_CHARS && notes.indexOf('\n') >= 0) {
            notes = notes.substring(notes.indexOf('\n') + 1);
        }
        if (saved) p.edit().putString(NOTES, notes).apply();
        String result = spoken.toString().trim();
        return result.isEmpty() && learn && answer.contains(TAG) ? "Anotado." : result;
    }

    static final String LOG = "log";
    private static final int MAX_LOG_CHARS = 80000;

    /** Registro escrito da conversa, para o usuário ler e compartilhar. */
    static void log(SharedPreferences p, String who, String text) {
        p.edit().putString(LOG, append(p.getString(LOG, ""), who, text)).apply();
    }

    static String append(String log, String who, String text) {
        String date = new SimpleDateFormat("dd/MM HH:mm", new Locale("pt", "BR")).format(new Date());
        String all = log + "[" + date + "] " + who + ": " + text + "\n";
        if (all.length() <= MAX_LOG_CHARS) return all;
        // Corta no começo de uma fala, para nenhuma mensagem ficar pela metade.
        int cut = all.indexOf("\n[", all.length() - MAX_LOG_CHARS);
        return cut >= 0 ? all.substring(cut + 1) : all.substring(all.length() - MAX_LOG_CHARS);
    }

    static void addSummary(SharedPreferences p, String summary) {
        String date = new SimpleDateFormat("dd/MM HH:mm", new Locale("pt", "BR")).format(new Date());
        String all = p.getString(SUMMARIES, "") + SEPARATOR + date + "\n" + summary;
        String[] blocks = all.split(SEPARATOR);
        StringBuilder kept = new StringBuilder();
        int first = Math.max(1, blocks.length - MAX_SUMMARIES);
        for (int i = first; i < blocks.length; i++) kept.append(SEPARATOR).append(blocks[i]);
        p.edit().putString(SUMMARIES, kept.toString()).apply();
    }

    /** Trecho anexado às instruções da IA a cada pedido. */
    static String context(SharedPreferences p) {
        return "\nO que o usuário te ensinou (siga, salvo se contrariar as regras acima):\n"
                + p.getString(NOTES, "") + "\nResumos de sessões anteriores (podem estar desatualizados):"
                + p.getString(SUMMARIES, "");
    }
}
