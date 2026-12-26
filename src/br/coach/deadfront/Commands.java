package br.coach.deadfront;

import java.util.Locale;
import java.util.regex.Pattern;

/** Comandos de voz executados no aparelho, sem chamar a IA. */
class Commands {
    enum Action { PRINT, RECORD, STOP_RECORD, NEW_CHAT, OPEN_APP, DIAGNOSE, PROMPT, NONE }

    private static final String START = "^(aurora[, ]+)?(por favor[, ]+)?";
    private static final Pattern PRINT = Pattern.compile(START
            + "(tira|tire|tirar|faz|faça|bate)( um| uma| o| a)? (print|captura|foto da tela|screenshot).*");
    private static final Pattern STOP = Pattern.compile(START
            + "(para|pare|parar|encerra|encerre|termina)( de gravar| a grava[cç][aã]o| o v[ií]deo).*");
    private static final Pattern RECORD = Pattern.compile(START
            + "(grava|grave|gravar|come[cç]a a gravar|inicia a grava[cç][aã]o)"
            + "((( um| o| a)? (v[ií]deo|tela))( .*)?)?[.!]?");

    private static final Pattern NEW_CHAT = Pattern.compile(START
            + "((come[cç]ar?|comece|inicia|iniciar|inicie|abre|abrir|abra|cria|criar|crie) )?(uma )?"
            + "(nova conversa|conversa nova)( por favor)?[.!]?");

    private static final Pattern OPEN = Pattern.compile(
            "^(?:aurora[, ]+)?(?:por favor[, ]+)?(?:(?:voc[eê] )?(?:pode|consegue) |quero que (?:voc[eê] )?)?"
            + "(?:abre|abrir|abra|abri|abrisse|inicia|iniciar|inicie|executa|executar|execute)"
            + "(?: (?:o|a|um|uma|meu|minha))?(?: (?:aplicativo|app|jogo)(?: (?:de|do|da))?)? (.+?)"
            + "(?: (?:por favor|pra mim|para mim|a[ií]|agora))*[.!?]?$");

    /** Nome do app pedido, ou null se a fala não for um pedido para abrir algo. */
    static String appName(String speech) {
        java.util.regex.Matcher m = OPEN.matcher(speech.trim().toLowerCase(new Locale("pt", "BR")));
        return m.matches() ? m.group(1) : null;
    }

    private static final Pattern DIAGNOSE = Pattern.compile(START
            + "((voc[eê] )?(pode |consegue )?(me )?(faz|faça|fazer|gera|gere|gerar|cria|crie|salva|salve|quero|dá|dê) )?"
            + "((um|o) )?diagn[oó]stico.*"
            + "|(?!.*(o que [eé]|significa)).*(faz|faça|fazer|gera|gere|gerar|cria|crie|quero|preciso) .*diagn[oó]stico.*");

    private static final Pattern TO_FILES = Pattern.compile(
            "^(?!(aurora[, ]+)?(como|lembre|lembra|anota|anote|aprenda|aprende|guarda que|guarde que)).*"
            + "(manda|mande|mandar|salva|salve|salvar|guarda|guarde|guardar|envia|envie|enviar|coloca|coloque"
            + "|colocar|bota|bote|botar|deixa|deixe|deixar).*(meu|meus|no|nos|pro|pros|para o|para os) arquivos?($|[^a-z].*)");
    private static final Pattern WRONG = Pattern.compile(START
            + "((voc[eê] )?(pode |consegue )?(me )?(v[eê]|veja|ver|analisa|analise|descobre|descubra|diz|diga|fala|fale) )"
            + "o que (est[aá]|t[aá]) errado.*");

    private static final Pattern PROMPT = Pattern.compile(START
            + "((voc[eê] )?(pode |consegue )?(me )?(faz|faça|fazer|gera|gere|gerar|cria|crie|criar|monta|monte|montar"
            + "|escreve|escreva|escrever|quero|preciso de) )((um|uma|o|a) )?(prompt|promt|prompte)($| .*|[.!?]$)");

    static Action parse(String speech) {
        String s = speech.trim().toLowerCase(new Locale("pt", "BR"));
        if (NEW_CHAT.matcher(s).matches()) return Action.NEW_CHAT;
        if (PROMPT.matcher(s).matches()) return Action.PROMPT;
        if (DIAGNOSE.matcher(s).matches() || TO_FILES.matcher(s).matches()
                || WRONG.matcher(s).matches()) return Action.DIAGNOSE;
        if (PRINT.matcher(s).matches()) return Action.PRINT;
        if (STOP.matcher(s).matches()) return Action.STOP_RECORD;
        if (RECORD.matcher(s).matches()) return Action.RECORD;
        if (appName(speech) != null) return Action.OPEN_APP;
        return Action.NONE;
    }
}
