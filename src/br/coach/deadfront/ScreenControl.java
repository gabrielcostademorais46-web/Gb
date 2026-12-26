package br.coach.deadfront;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.accessibility.*;
import java.text.Normalizer;
import java.util.*;

/** Digita, toca e rola a tela. Precisa ser ligado pelo usuário em Acessibilidade. */
public class ScreenControl extends AccessibilityService {
    static ScreenControl instance;
    private String pending;
    private long pendingAt;

    private static final String RISKY = ".*\\b(pagar|pague|comprar|compre|transferir|pix|enviar|excluir|apagar|deletar|instalar|desinstalar|confirmar|assinar|formatar|redefinir)\\b.*";

    @Override protected void onServiceConnected() { instance = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}
    @Override public void onInterrupt() {}
    @Override public void onDestroy() { instance = null; super.onDestroy(); }

    private static String norm(CharSequence s) {
        if (s == null) return "";
        return Normalizer.normalize(s.toString(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).trim();
    }

    /** Elementos visíveis dos outros apps (ignora as janelas da própria Aurora). */
    List<AccessibilityNodeInfo> nodes() {
        List<AccessibilityNodeInfo> all = new ArrayList<AccessibilityNodeInfo>();
        for (AccessibilityWindowInfo w : getWindows()) {
            AccessibilityNodeInfo root = w.getRoot();
            if (root != null && !getPackageName().contentEquals(String.valueOf(root.getPackageName()))) all.add(root);
        }
        for (int i = 0; i < all.size() && all.size() < 1500; i++) {
            AccessibilityNodeInfo n = all.get(i);
            for (int c = 0; c < n.getChildCount(); c++) {
                AccessibilityNodeInfo child = n.getChild(c);
                if (child != null && child.isVisibleToUser()) all.add(child);
            }
        }
        return all;
    }

    String run(ScreenCommand cmd) {
        if (cmd.type != ScreenCommand.Type.CONFIRM) pending = null;
        switch (cmd.type) {
            case TYPE: return type(cmd.arg);
            case TAP: return tap(cmd.arg, false);
            case CONFIRM:
                String p = pending;
                pending = null;
                if (p == null || System.currentTimeMillis() - pendingAt > 30000) return "Não há nada para confirmar.";
                return tap(p, true);
            case DOWN: return swipe(0.75f, 0.3f);
            case UP: return swipe(0.3f, 0.75f);
            case BACK: return done(performGlobalAction(GLOBAL_ACTION_BACK));
            case HOME: return done(performGlobalAction(GLOBAL_ACTION_HOME));
            case RECENTS: return done(performGlobalAction(GLOBAL_ACTION_RECENTS));
            default: return "Não sei fazer isso.";
        }
    }

    private static String done(boolean ok) { return ok ? "Pronto." : "O Android não deixou fazer isso."; }

    String type(String text) {
        AccessibilityNodeInfo field = null;
        for (AccessibilityNodeInfo n : nodes()) {
            if (!n.isEditable()) continue;
            if (n.isFocused()) { field = n; break; }
            if (field == null) field = n;
        }
        if (field == null) return "Não achei um campo de texto. Toque no campo e peça de novo.";
        if (field.isPassword()) return "Não digito em campo de senha. Digite você mesmo.";
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        return done(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b));
    }

    private String tap(String target, boolean confirmed) {
        String want = norm(target);
        List<AccessibilityNodeInfo> exact = new ArrayList<AccessibilityNodeInfo>();
        List<AccessibilityNodeInfo> partial = new ArrayList<AccessibilityNodeInfo>();
        for (AccessibilityNodeInfo n : nodes()) {
            String a = norm(n.getText()), d = norm(n.getContentDescription());
            if (a.equals(want) || d.equals(want)) exact.add(n);
            else if (a.contains(want) || d.contains(want)) partial.add(n);
        }
        List<AccessibilityNodeInfo> found = exact.isEmpty() ? partial : exact;
        if (found.isEmpty()) return "Não achei " + target + " na tela.";
        if (found.size() > 1) return "Achei " + found.size() + " itens com esse nome. Diga o texto completo ou toque você.";
        AccessibilityNodeInfo n = found.get(0);
        String label = norm(n.getText()) + " " + norm(n.getContentDescription());
        if (!confirmed && (label.matches(RISKY) || want.matches(RISKY))) {
            pending = target;
            pendingAt = System.currentTimeMillis();
            return "Essa ação é sensível. Diga confirmar em até 30 segundos.";
        }
        for (AccessibilityNodeInfo c = n; c != null; c = c.getParent())
            if (c.isClickable()) return done(c.performAction(AccessibilityNodeInfo.ACTION_CLICK));
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        Path path = new Path();
        path.moveTo(r.exactCenterX(), r.exactCenterY());
        return gesture(path, 60);
    }

    private String swipe(float from, float to) {
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        Path path = new Path();
        path.moveTo(m.widthPixels / 2f, m.heightPixels * from);
        path.lineTo(m.widthPixels / 2f, m.heightPixels * to);
        return gesture(path, 300);
    }

    private String gesture(Path path, int ms) {
        return done(dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, ms)).build(), null, null));
    }
}
