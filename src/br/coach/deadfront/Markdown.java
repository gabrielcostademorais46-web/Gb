package br.coach.deadfront;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Formatação simples das respostas: texto limpo mais os trechos a destacar. Sem classes do Android. */
class Markdown {
    static final int BOLD = 1, ITALIC = 2, CODE = 3, HEADING = 4;

    static class Span {
        final int type, start, end;
        Span(int type, int start, int end) { this.type = type; this.start = start; this.end = end; }
    }

    final StringBuilder text = new StringBuilder();
    final List<Span> spans = new ArrayList<Span>();

    private static final Pattern INLINE = Pattern.compile(
            "`([^`\n]+)`"
            + "|\\*\\*(?=\\S)([^\n]+?)(?<=\\S)\\*\\*"
            + "|(?<![\\p{L}\\p{N}*])\\*(?=[^\\s*])([^*\n]+?)(?<=[^\\s*])\\*(?![\\p{L}\\p{N}*])"
            + "|\\[([^\\]\n]+)\\]\\((https?://[^)\\s]+)\\)");

    static Markdown parse(String source) {
        Markdown m = new Markdown();
        boolean code = false;
        int codeStart = 0;
        for (String line : source.split("\n", -1)) {
            if (line.trim().startsWith("```")) {
                if (code && m.text.length() > codeStart) m.spans.add(new Span(CODE, codeStart, m.text.length() - 1));
                code = !code;
                codeStart = m.text.length();
                continue;
            }
            if (code) m.text.append(line);
            else {
                Matcher heading = Pattern.compile("^#{1,6}\\s+(.*)").matcher(line);
                if (heading.matches()) {
                    int from = m.text.length();
                    m.inline(heading.group(1));
                    m.spans.add(new Span(HEADING, from, m.text.length()));
                } else m.inline(line.replaceFirst("^(\\s*)[*-]\\s+", "$1• "));
            }
            m.text.append('\n');
        }
        // Bloco ainda aberto: a resposta está chegando.
        if (code && m.text.length() > codeStart) m.spans.add(new Span(CODE, codeStart, m.text.length() - 1));
        if (m.text.length() > 0 && m.text.charAt(m.text.length() - 1) == '\n') m.text.setLength(m.text.length() - 1);
        return m;
    }

    private void inline(String line) {
        Matcher m = INLINE.matcher(line);
        int done = 0;
        while (m.find()) {
            text.append(line, done, m.start());
            int from = text.length();
            if (m.group(1) != null) { text.append(m.group(1)); spans.add(new Span(CODE, from, text.length())); }
            else if (m.group(2) != null) { inline(m.group(2)); spans.add(new Span(BOLD, from, text.length())); }
            else if (m.group(3) != null) { inline(m.group(3)); spans.add(new Span(ITALIC, from, text.length())); }
            else text.append(m.group(4)).append(" (").append(m.group(5)).append(')');
            done = m.end();
        }
        text.append(line.substring(done));
    }

    /** Só o conteúdo dos blocos de código, para o botão "Copiar código". */
    static String codeBlocks(String source) {
        StringBuilder all = new StringBuilder();
        boolean code = false;
        for (String line : source.split("\n", -1)) {
            if (line.trim().startsWith("```")) {
                if (code) all.append('\n');
                code = !code;
            } else if (code) all.append(line).append('\n');
        }
        return all.toString().trim();
    }

    /** Esconde as linhas MEMORIA:, inclusive uma que ainda está chegando. */
    static String visible(String soFar) {
        StringBuilder out = new StringBuilder();
        String[] lines = soFar.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.startsWith("MEMORIA:")) continue;
            if (i == lines.length - 1 && t.length() > 0 && "MEMORIA:".startsWith(t)) continue;
            out.append(lines[i]).append('\n');
        }
        return out.toString().trim();
    }
}
