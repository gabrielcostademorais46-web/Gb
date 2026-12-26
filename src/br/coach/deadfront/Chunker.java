package br.coach.deadfront;

import java.util.ArrayList;
import java.util.List;

/** Divide a resposta em frases à medida que chega, sem falar as linhas de memória. */
class Chunker {
    private final StringBuilder buffer = new StringBuilder();
    private boolean muted;

    List<String> feed(String delta) {
        buffer.append(delta);
        List<String> ready = new ArrayList<String>();
        for (int i = 0; i < buffer.length(); i++) {
            char c = buffer.charAt(i);
            boolean end = c == '\n' || ((c == '.' || c == '!' || c == '?')
                    && i + 1 < buffer.length() && Character.isWhitespace(buffer.charAt(i + 1)));
            if (!end) continue;
            add(ready, buffer.substring(0, i + 1));
            buffer.delete(0, i + 1);
            i = -1;
        }
        return ready;
    }

    /** O que sobrou quando a resposta termina. */
    List<String> flush() {
        List<String> ready = new ArrayList<String>();
        add(ready, buffer.toString());
        buffer.setLength(0);
        return ready;
    }

    private void add(List<String> ready, String piece) {
        if (muted) return;
        int memory = piece.indexOf("MEMORIA:");
        if (memory >= 0) {
            muted = true;
            piece = piece.substring(0, memory);
        }
        if (!piece.trim().isEmpty()) ready.add(piece.trim());
    }
}
