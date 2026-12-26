package br.coach.deadfront;

import java.util.regex.*;

/** Interpreta comandos de tela e de navegador. Só a fala do usuário gera ações. */
class ScreenCommand {
    enum Type { CHAT_ON, CHAT_OFF, COMPOSE, TYPE, TAP, DOWN, UP, BACK, HOME, RECENTS, SITE, SEARCH, CONFIRM }
    final Type type;
    final String arg;
    private ScreenCommand(Type t, String a) { type = t; arg = a; }

    private static final String START = "^(?:aurora[, ]+)?(?:por favor[, ]+)?";
    private static final String LEAD = "(?:(?:eu|agora|ent[aã]o|a[ií]|quero que|voc[eê]|pode|consegue|vai)[, ]+)*";
    private static final Object[][] RULES = {
        {Type.CHAT_ON, "(?:(?:liga|ligue|ligar|ativa|ative|ativar) (?:o )?)?modo conversa[.!]?"},
        {Type.CHAT_OFF, "(?:desliga|desligue|desligar|para|pare|parar|desativa|desative) (?:o )?(?:modo )?conversa[.!]?"},
        {Type.TYPE, "(?:digite|digita|escreva|escreve) exatamente[: ]+(.+)"},
        // Todo pedido de escrita é redigido pela Aurora; literal só com "exatamente".
        {Type.COMPOSE, LEAD + "((?!.*\\bprom(?:p)?t)(?:(?:digite|digita|digitar|escreva|escreve|escrever)[ :,]+.+"
                + "|(?:manda|mande|mandar) (?:(?:uma|um|a|o|essa|esse) )?(?:(?:mensagem|resposta|recado|texto)(?![\\p{L}]).*|(?:para|pra|pro) .+)"
                + "|(?:responde|responda|responder) (?:ele|ela|(?:(?:o|a|ao|pro|pra) )?(?:meu amigo|minha amiga|kau[aã]))(?![\\p{L}]).*))"},
        {Type.TAP, "(?:(?:toque|toca|clique|clica|aperte|aperta) (?:em|no|na)|clicar em) (.+?)[.!]?"},
        {Type.DOWN, "(?:role|rola|desce|des[cç]a)(?: a tela)?(?: para| pra)?(?: baixo)?[.!]?"},
        {Type.UP, "(?:(?:role|rola) (?:a tela )?(?:para|pra) cima|sobe(?: a tela)?|suba(?: a tela)?)[.!]?"},
        {Type.BACK, "(?:volta|volte|voltar)(?: a tela| uma tela)?[.!]?"},
        {Type.HOME, "(?:vai para a|v[aá] para a|abre a|abra a)? ?tela inicial[.!]?"},
        {Type.RECENTS, "(?:abre|abra|mostra|mostre)(?: os)? (?:apps|aplicativos) recentes[.!]?"},
        {Type.SITE, "(?:abre|abra|abrir|acesse|acessa|entra|entre)(?: n?o)? (?:site )?((?:https?://)?[\\w-]+(?:\\.[\\w-]+)+(?:/\\S*)?)"},
        {Type.SEARCH, "(?:pesquise|pesquisa|procure|procura|busque|busca) (?:no navegador|no google)(?: por| sobre)? (.+?)[.!?]?"},
        {Type.CONFIRM, "confirm(?:ar|a|o)[.!]?"},
    };

    static ScreenCommand parse(String speech) {
        String s = speech.trim();
        for (Object[] r : RULES) {
            Matcher m = Pattern.compile(START + r[1] + "$",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.DOTALL).matcher(s);
            if (m.matches()) return new ScreenCommand((Type) r[0], m.groupCount() > 0 ? m.group(1) : null);
        }
        return null;
    }
}
