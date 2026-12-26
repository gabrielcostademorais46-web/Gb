package br.coach.deadfront;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;

/** Compara o nome falado com os nomes dos apps instalados. */
class AppMatcher {
    static String clean(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(java.util.Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    /** Índices dos apps com a melhor pontuação (vazio se nenhum combina). */
    static ArrayList<Integer> find(String spoken, List<String> labels) {
        String q = clean(spoken);
        if (q.equals("zap") || q.equals("zapzap")) q = "whatsapp";
        ArrayList<Integer> found = new ArrayList<Integer>();
        int best = 1;
        for (int i = 0; i < labels.size() && q.length() > 0; i++) {
            String n = clean(labels.get(i));
            int score = n.equals(q) ? 4
                    : n.replace(" ", "").equals(q.replace(" ", "")) ? 3
                    : (" " + n + " ").startsWith(" " + q + " ") ? 2
                    : (" " + n + " ").contains(" " + q + " ") ? 1 : 0;
            if (score == 0) continue;
            if (score > best) { found.clear(); best = score; }
            if (score == best) found.add(i);
        }
        return found;
    }
}
