package br.coach.deadfront;

import android.content.SharedPreferences;
import org.json.*;

/**
 * Conversas salvas. A conversa aberta continua nas chaves "history" e "log";
 * as outras ficam guardadas, da mais recente para a mais antiga, em "chats".
 */
class Conversations {
    static final String SAVED = "chats", HISTORY = "history", CURRENT = "chat_id", ID = "conv_id";
    static final int MAX_SAVED = 50;
    private static final int TITLE_CHARS = 40;
    static final int HISTORY_TURNS = 40;
    private static final int HISTORY_CHARS = 60000;

    /** Identidade fixa da conversa aberta: acompanha a conversa quando ela vai para a lista. */
    static synchronized String id(SharedPreferences p) {
        String id = p.getString(ID, "");
        if (id.length() == 0) {
            id = java.util.UUID.randomUUID().toString();
            p.edit().putString(ID, id).apply();
        }
        return id;
    }

    /** Fala do usuário gravada na conversa aberta. */
    static synchronized void ask(SharedPreferences p, String question) {
        p.edit().putString(Memory.LOG, Memory.append(p.getString(Memory.LOG, ""), "Você", question)).apply();
    }

    /**
     * Grava a resposta na conversa de onde veio a pergunta, mesmo que outra esteja aberta.
     * replace troca a última troca (refazer/editar). Devolve false se a conversa foi apagada.
     */
    static synchronized boolean answer(SharedPreferences p, String id, String question, String answer, boolean replace) {
        boolean open = id.equals(id(p));
        JSONArray saved = list(p);
        JSONObject target = null;
        for (int i = 0; !open && i < saved.length(); i++) {
            JSONObject c = saved.optJSONObject(i);
            if (c != null && id.equals(c.optString("id"))) target = c;
        }
        if (!open && target == null) return false;
        String log = open ? p.getString(Memory.LOG, "") : target.optString("log");
        String history = open ? p.getString(HISTORY, "[]") : target.optString("history", "[]");
        if (replace) {
            int at = lastQuestion(log);
            if (at >= 0) {
                if (log.indexOf("] Aurora: ", at) >= 0) history = dropTurn(history, text(log.substring(at)));
                log = log.substring(0, at);
            }
            log = Memory.append(log, "Você", question);
        }
        log = Memory.append(log, "Aurora", answer);
        history = addTurn(history, question, answer);
        if (open) p.edit().putString(Memory.LOG, log).putString(HISTORY, history).apply();
        else try {
            target.put("log", log).put("history", history);
            p.edit().putString(SAVED, saved.toString()).apply();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return true;
    }

    /** Troca feita por voz: só o histórico enviado à IA (o registro é escrito pelo serviço). */
    static synchronized void remember(SharedPreferences p, String question, String answer) {
        p.edit().putString(HISTORY, addTurn(p.getString(HISTORY, "[]"), question, answer)).apply();
    }

    /** Posição onde começa a última fala do usuário no registro, ou -1. */
    static int lastQuestion(String log) {
        int said = log.lastIndexOf("] Você: ");
        return said < 0 ? -1 : log.lastIndexOf('[', said);
    }

    /** Texto da primeira fala de um trecho do registro. */
    static String text(String entry) {
        int mark = entry.indexOf("] Você: ");
        if (mark < 0) return "";
        int from = mark + 8;
        java.util.regex.Matcher next = java.util.regex.Pattern.compile("\\n\\[\\d\\d/\\d\\d ").matcher(entry);
        return entry.substring(from, next.find(from) ? next.start() : entry.length()).trim();
    }

    private static String addTurn(String history, String question, String answer) {
        JSONArray all = array(history);
        all.put(new JSONArray().put(question).put(answer.replaceAll("\\[foto:[^\\]]*\\]", "(foto gerada)")));
        int first = Math.max(0, all.length() - HISTORY_TURNS), chars = 0;
        for (int i = all.length() - 1; i >= first; i--) {
            chars += all.optJSONArray(i).optString(0).length() + all.optJSONArray(i).optString(1).length();
            if (chars > HISTORY_CHARS && i < all.length() - 1) { first = i + 1; break; }
        }
        JSONArray kept = new JSONArray();
        for (int i = first; i < all.length(); i++) kept.put(all.optJSONArray(i));
        return kept.toString();
    }

    private static String dropTurn(String history, String question) {
        JSONArray all = array(history), kept = new JSONArray();
        JSONArray last = all.optJSONArray(all.length() - 1);
        if (last == null || !last.optString(0).endsWith(question)) return history;
        for (int i = 0; i < all.length() - 1; i++) kept.put(all.optJSONArray(i));
        return kept.toString();
    }

    private static JSONArray array(String json) {
        try {
            return new JSONArray(json);
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    /** Muda a cada troca de conversa: resposta atrasada não pode cair na conversa errada. */
    static int current(SharedPreferences p) { return p.getInt(CURRENT, 0); }

    static boolean isEmpty(SharedPreferences p) {
        return p.getString(Memory.LOG, "").length() == 0 && p.getString(HISTORY, "[]").length() <= 2;
    }

    /** Guarda a conversa aberta e começa outra. Devolve false se ela já está vazia. */
    static synchronized boolean startNew(SharedPreferences p) {
        if (isEmpty(p)) return false;
        replace(p, withCurrent(p, list(p)), "", "[]", false, "");
        return true;
    }

    /** Guarda a conversa aberta e reabre a da posição index da lista. */
    static synchronized void open(SharedPreferences p, int index) {
        JSONArray saved = list(p);
        JSONObject chosen = saved.optJSONObject(index);
        if (chosen == null) return;
        JSONArray rest = without(saved, index);
        if (!isEmpty(p)) rest = withCurrent(p, rest);
        replace(p, rest, chosen.optString("log"), chosen.optString("history", "[]"), chosen.optBoolean("star"),
                chosen.optString("id"));
    }

    static synchronized void delete(SharedPreferences p, int index) {
        p.edit().putString(SAVED, without(list(p), index).toString()).apply();
    }

    static synchronized void deleteCurrent(SharedPreferences p) {
        replace(p, list(p), "", "[]", false, "");
    }

    static String log(SharedPreferences p, int index) {
        JSONObject chat = list(p).optJSONObject(index);
        return chat == null ? "" : chat.optString("log");
    }

    static String[] titles(SharedPreferences p) {
        JSONArray saved = list(p);
        String[] titles = new String[saved.length()];
        for (int i = 0; i < titles.length; i++) {
            JSONObject chat = saved.optJSONObject(i);
            titles[i] = title(chat == null ? "" : chat.optString("log"));
        }
        return titles;
    }

    /** "dd/MM HH:mm  primeira fala do usuário". */
    static String title(String log) {
        if (log.length() == 0) return "Conversa sem texto";
        int from = log.indexOf("] Você: ");
        boolean user = from >= 0;
        if (!user) from = log.indexOf("] ");
        if (from < 0) return cut(log);
        int open = log.lastIndexOf('[', from);
        String date = open < 0 ? "" : log.substring(open + 1, from);
        String text = log.substring(from + (user ? 8 : 2));
        return date + "  " + cut(text);
    }

    /** index -1 é a conversa aberta. */
    static boolean isStar(SharedPreferences p, int index) {
        if (index < 0) return p.getBoolean("star", false);
        JSONObject c = list(p).optJSONObject(index);
        return c != null && c.optBoolean("star");
    }

    static synchronized void toggleStar(SharedPreferences p, int index) {
        boolean on = !isStar(p, index);
        if (index < 0) { p.edit().putBoolean("star", on).apply(); return; }
        JSONArray all = list(p);
        try { all.getJSONObject(index).put("star", on); } catch (JSONException e) { return; }
        p.edit().putString(SAVED, all.toString()).apply();
    }

    private static String cut(String text) {
        int end = text.indexOf('\n');
        if (end >= 0) text = text.substring(0, end);
        return text.length() > TITLE_CHARS ? text.substring(0, TITLE_CHARS) + "..." : text;
    }

    private static JSONArray list(SharedPreferences p) {
        try {
            return new JSONArray(p.getString(SAVED, "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    private static JSONArray without(JSONArray all, int index) {
        JSONArray kept = new JSONArray();
        for (int i = 0; i < all.length(); i++) {
            if (i != index) kept.put(all.optJSONObject(i));
        }
        return kept;
    }

    private static JSONArray withCurrent(SharedPreferences p, JSONArray others) {
        JSONArray all = new JSONArray();
        try {
            all.put(new JSONObject().put("log", p.getString(Memory.LOG, ""))
                    .put("history", p.getString(HISTORY, "[]")).put("id", id(p)).put("star", p.getBoolean("star", false)));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        for (int i = 0; i < others.length(); i++) {
            JSONObject c = others.optJSONObject(i);
            if (all.length() < MAX_SAVED || (c != null && c.optBoolean("star"))) all.put(c);
        }
        return all;
    }

    /** Grava tudo de uma vez, para não perder conversa se o app for fechado no meio. */
    private static void replace(SharedPreferences p, JSONArray saved, String log, String history, boolean star, String id) {
        p.edit().putString(SAVED, saved.toString()).putString(Memory.LOG, log)
                .putString(HISTORY, history).putBoolean("star", star).putString(ID, id).putInt(CURRENT, current(p) + 1).apply();
    }
}
