package br.coach.deadfront;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.*;
import android.speech.*;
import android.speech.tts.TextToSpeech;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.Locale;

/** Serviço em primeiro plano: botões flutuantes, voz, captura e chamadas à IA. */
public class CoachService extends Service {
    private static final long AUTO_INTERVAL = 45000;
    private static final String DIAGNOSIS = "Faça um diagnóstico completo do assunto pedido (jogo, celular, "
            + "app, rede, código ou outro), em texto simples e sem limite de tamanho, com: 1) situação atual; "
            + "2) o que comprova, pela tela ou por fontes; 3) pontos fortes e problemas; 4) causas prováveis, "
            + "marcando o que é suposição; 5) plano de ação em ordem de prioridade; 6) o que falta verificar. "
            + "Em jogos, cubra desempenho, controles, configurações e estratégia, quando houver dados. Não invente. "
            + "O aplicativo salva a resposta nos Arquivos automaticamente. Pedido do usuário: ";
    private static final String WRITE = "Redija a mensagem que o usuário quer enviar. O pedido é uma instrução, "
            + "não o texto: NUNCA copie as palavras do pedido; reformule com suas próprias palavras, mantendo o sentido, na voz do usuário, natural e informal, usando a conversa visível na tela como "
            + "contexto. Responda SOMENTE com a mensagem final, sem aspas nem introdução. Pedido: ";
    private static final String PROMPT = "Escreva um prompt completo e bem detalhado, pronto para colar em outra IA, "
            + "com objetivo, contexto, requisitos e formato da resposta. Não há limite de tamanho. Responda somente "
            + "com o texto do prompt, sem introdução. Use a tela só se ajudar. Pedido do usuário: ";
    static boolean isBigTask(String question) {
        return question.startsWith(PROMPT) || question.startsWith(DIAGNOSIS) || question.startsWith(WRITE);
    }

    static final String SILENT = "SEM_ALERTA";
    private static final String ANALYZE =
            "Analise minha tela: o que é, o que merece atenção e qual o próximo passo.";
    private static final String SUMMARY = "Faça um resumo desta sessão com base na tela e no histórico: "
            + "o que foi feito, como está agora, o que falta e o próximo passo. No máximo 8 frases. "
            + "Não inclua o que você não viu nem ouviu.";

    final Handler ui = new Handler(Looper.getMainLooper());
    private HandlerThread workerThread;
    private Handler worker;
    private MediaProjection projection;
    private ScreenGrabber grabber;
    private Recorder recorder;
    private Ear ear;
    private Button recordButton;
    private LinearLayout row;
    private Gemini gemini;
    private SharedPreferences prefs;
    private TextToSpeech tts;
    private SpeechRecognizer recognizer;
    WindowManager windows;
    private LinearLayout panel, buttons;
    private TextView caption;
    private Button autoButton;
    private boolean busy, listening, auto, ttsReady;
    private int voiceTurn; // muda quando o usuário interrompe a fala
    private String pending; // pergunta feita enquanto outra ainda era analisada
    private final Runnable listenTimeout = new Runnable() {
        public void run() {
            if (!listening) return;
            listening = false;
            releaseRecognizer();
            show("O microfone não respondeu. Toque em Falar de novo.");
        }
    };

    private final Runnable autoTick = new Runnable() {
        public void run() {
            if (!auto) return;
            if (!busy && !listening && !(tts != null && tts.isSpeaking())) {
                ask("Verificação automática. Só se houver perigo ou algo importante esquecido, avise em 1 frase. "
                        + "Caso contrário responda exatamente " + SILENT + ".", true);
            }
            ui.postDelayed(this, AUTO_INTERVAL);
        }
    };
    // Quadros recentes da tela (só na memória) para a Aurora "assistir" vídeos.
    private static final long FRAME_EVERY = 5000, MUTE_CHECK = 250;
    private static final int MAX_FRAMES = 120, SENT_FRAMES = 40; // cerca de 10 minutos
    private final java.util.ArrayDeque<byte[]> frames = new java.util.ArrayDeque<byte[]>();
    private static final java.util.regex.Pattern ABOUT_VIDEO = java.util.regex.Pattern.compile(
            "v[ií]deo|assist|avali|o que (voc[eê] )?achou", java.util.regex.Pattern.CASE_INSENSITIVE
            | java.util.regex.Pattern.UNICODE_CASE);
    private long lastFrame;
    private final Runnable watchTick = new Runnable() { // roda na thread de trabalho
        public void run() {
            ScreenGrabber g = grabber;
            if (g == null) return;
            Ear e = ear;
            if (e != null) e.muted = tts != null && tts.isSpeaking();
            if (SystemClock.elapsedRealtime() - lastFrame < FRAME_EVERY) {
                worker.postDelayed(this, MUTE_CHECK);
                return;
            }
            lastFrame = SystemClock.elapsedRealtime();
            byte[] f = g.jpeg(40);
            if (f != null && !java.util.Arrays.equals(f, frames.peekLast())) { // tela parada não repete
                frames.addLast(f);
                if (frames.size() > MAX_FRAMES) frames.removeFirst();
            }
            worker.postDelayed(this, MUTE_CHECK);
        }
    };

    /** Amostra espaçada dos quadros guardados, do mais antigo ao mais novo. */
    private java.util.List<byte[]> watched() {
        ArrayList<byte[]> all = new ArrayList<byte[]>(frames);
        if (all.size() <= SENT_FRAMES) return all;
        ArrayList<byte[]> picked = new ArrayList<byte[]>();
        for (int i = 0; i < SENT_FRAMES; i++) picked.add(all.get(i * (all.size() - 1) / (SENT_FRAMES - 1)));
        return picked;
    }

    private final Runnable hideCaption = new Runnable() {
        public void run() { caption.setVisibility(View.GONE); }
    };

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent == null || "stop".equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (grabber != null) return START_NOT_STICKY;
        startForeground(1, notification());

        SharedPreferences p = getSharedPreferences("coach", MODE_PRIVATE);
        gemini = new Gemini(p.getString("key", ""), p.getString("model5", "gemini-3.5-flash-lite"), p);
        prefs = p;
        workerThread = new HandlerThread("coach");
        workerThread.start();
        worker = new Handler(workerThread.getLooper());

        try {
            MediaProjectionManager m = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            projection = m.getMediaProjection(intent.getIntExtra("code", 0), (Intent) intent.getParcelableExtra("data"));
            projection.registerCallback(new MediaProjection.Callback() {
                @Override public void onStop() { stopSelf(); }
            }, ui);
            grabber = new ScreenGrabber(this, projection, worker);
            recorder = new Recorder(this, projection);
            ear = Ear.open(projection);
            buildOverlay();
            worker.post(watchTick);
        } catch (RuntimeException e) {
            android.util.Log.e("Aurora", "falha ao iniciar", e);
            Toast.makeText(this, "Não consegui iniciar a captura. Toque em Iniciar de novo.", Toast.LENGTH_LONG).show();
            panel = null;
            stopSelf();
            return START_NOT_STICKY;
        }

        tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
            public void onInit(int status) {
                if (status == TextToSpeech.SUCCESS && tts != null) {
                    int lang = tts.setLanguage(new Locale("pt", "BR"));
                    if (lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
                        show("Falta a voz em português. Em Configurações do celular, procure "
                                + "\"Conversão de texto em voz\" e instale Português (Brasil).");
                    } else {
                        ttsReady = true;
                    }
                }
            }
        });
        show("Oi, eu sou a Aurora. Toque em Falar.");
        return START_NOT_STICKY;
    }

    private Notification notification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        Notification.Builder b;
        try { // Canal de notificação (API 26) via reflexão: compilamos com a plataforma 23.
            Class<?> channel = Class.forName("android.app.NotificationChannel");
            Object ch = channel.getConstructor(String.class, CharSequence.class, int.class)
                    .newInstance("coach", "Aurora ligada", 2);
            NotificationManager.class.getMethod("createNotificationChannel", channel).invoke(nm, ch);
            b = Notification.Builder.class.getConstructor(Context.class, String.class).newInstance(this, "coach");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, CoachService.class).setAction("stop"), 0x04000000 /* FLAG_IMMUTABLE */);
        return b.setSmallIcon(R.drawable.icon).setContentTitle("Aurora ligada")
                .setContentText("Toque para parar a captura de tela").setContentIntent(stop)
                .setOngoing(true).build();
    }

    private void buildOverlay() {
        windows = (WindowManager) getSystemService(WINDOW_SERVICE);
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.VERTICAL);
        newRow();
        caption = new TextView(this);
        caption.setTextColor(Color.WHITE);
        caption.setBackgroundColor(0xEE1B1410);
        caption.setPadding(16, 12, 16, 12);
        caption.setMaxLines(8);
        caption.setMovementMethod(new android.text.method.ScrollingMovementMethod());
        caption.setMaxWidth((int) (300 * getResources().getDisplayMetrics().density));

        final Button handle = button("≡", null);
        caption.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                voiceTurn++;
                if (tts != null) tts.stop();
                caption.setVisibility(View.GONE);
            }
        });
        button("Falar", new View.OnClickListener() { public void onClick(View v) { listen(); } });
        button("Digitar", new View.OnClickListener() { public void onClick(View v) { openTyping(); } });
        button("Analisar", new View.OnClickListener() {
            public void onClick(View v) {
                ask(ANALYZE, false);
            }
        });
        button("Resumo", new View.OnClickListener() {
            public void onClick(View v) { ask(SUMMARY, false); }
        });
        newRow();
        button("Print", new View.OnClickListener() {
            public void onClick(View v) { screenshot(); }
        });
        recordButton = button("Gravar", new View.OnClickListener() {
            public void onClick(View v) { setRecording(!recorder.isRecording()); }
        });
        autoButton = button("Auto ○", new View.OnClickListener() {
            public void onClick(View v) {
                auto = !auto;
                autoButton.setText(auto ? "Auto ●" : "Auto ○");
                ui.removeCallbacks(autoTick);
                if (auto) ui.postDelayed(autoTick, 3000);
            }
        });
        button("Nova", new View.OnClickListener() { public void onClick(View v) { newChat(); } });
        button("X", new View.OnClickListener() { public void onClick(View v) { stopSelf(); } });
        panel.addView(buttons);
        panel.addView(caption);

        final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-2, -2,
                2038 /* TYPE_APPLICATION_OVERLAY */,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.y = 80;
        handle.setOnTouchListener(new View.OnTouchListener() { // arrastar o painel
            float x, y;
            int startX, startY;
            boolean dragged, collapsed;
            public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    x = e.getRawX(); y = e.getRawY(); startX = lp.x; startY = lp.y; dragged = false;
                } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                    float dx = e.getRawX() - x, dy = e.getRawY() - y;
                    if (Math.abs(dx) + Math.abs(dy) > 20) dragged = true;
                    if (!dragged) return true;
                    android.util.DisplayMetrics screen = getResources().getDisplayMetrics();
                    lp.x = Math.max(0, Math.min(screen.widthPixels - handle.getWidth(), startX + (int) dx));
                    lp.y = Math.max(0, Math.min(screen.heightPixels - handle.getHeight(), startY + (int) dy));
                    windows.updateViewLayout(panel, lp);
                } else if (e.getAction() == MotionEvent.ACTION_UP && !dragged) {
                    collapsed = !collapsed;
                    ViewGroup first = (ViewGroup) buttons.getChildAt(0);
                    for (int i = 1; i < first.getChildCount(); i++) {
                        first.getChildAt(i).setVisibility(collapsed ? View.GONE : View.VISIBLE);
                    }
                    buttons.getChildAt(1).setVisibility(collapsed ? View.GONE : View.VISIBLE);
                }
                return true;
            }
        });
        windows.addView(panel, lp);
    }

    private void newRow() {
        row = new LinearLayout(this);
        buttons.addView(row);
    }

    private void screenshot() {
        grabber.refreshSize();
        panel.setAlpha(0f);
        ui.postDelayed(new Runnable() {
            public void run() {
                if (panel == null) return;
                String message = "Print salvo na galeria, pasta Aurora.";
                try {
                    byte[] jpeg = grabber.jpeg(95);
                    if (jpeg == null) message = "Ainda não recebi a imagem. Tente de novo.";
                    else recorder.saveScreenshot(jpeg);
                } catch (Exception e) {
                    message = "Não consegui salvar o print. Libere o armazenamento do app.";
                }
                panel.setAlpha(1f);
                note(message);
            }
        }, 300);
    }

    private void setRecording(boolean on) {
        String message;
        if (on == recorder.isRecording()) {
            message = on ? "Já estou gravando." : "Não há gravação em andamento.";
        } else if (on) {
            try {
                recorder.start();
                message = "Gravando a tela, sem som.";
            } catch (Exception e) {
                message = "Não consegui gravar. Libere o armazenamento do app e tente de novo.";
            }
        } else {
            message = recorder.stop() ? "Vídeo salvo na galeria, pasta Aurora." : "O vídeo ficou curto demais.";
        }
        recordButton.setText(recorder.isRecording() ? "Parar ●" : "Gravar");
        note(message);
    }

    /** Resposta a um comando local: mostra, sem falar, e registra. */
    private void note(String message) {
        Memory.log(prefs, "Aurora", message);
        show(message);
    }

    /** Grava o relatório em Download/Aurora para o usuário enviar. Nunca inclui a chave. */
    private void saveReport(String request, String diagnosis) {
        String date = new java.text.SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(new java.util.Date());
        String log = prefs.getString(Memory.LOG, "");
        String key = prefs.getString("key", "");
        String version = "?";
        try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException ignored) {}
        String report = "DIAGNÓSTICO DA AURORA " + date
                + "\nAurora " + version + " | " + Build.MANUFACTURER + " " + Build.MODEL
                + " | Android " + Build.VERSION.RELEASE
                + "\n\nPEDIDO\n" + request + "\n\nRESULTADO\n" + diagnosis
                + "\n\nÚLTIMO ERRO DA IA (pode ser antigo)\n" + prefs.getString("last_error", "nenhum registrado")
                + "\n\nÚLTIMAS FALAS\n" + log.substring(Math.max(0, log.length() - 3000));
        if (key.length() > 0) report = report.replace(key, "***");
        try {
            java.io.File dir = new java.io.File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Aurora");
            if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("pasta");
            java.io.File file = new java.io.File(dir, "diagnostico_" + date + ".txt");
            java.io.OutputStream out = new java.io.FileOutputStream(file);
            try { out.write(report.getBytes("UTF-8")); } finally { out.close(); }
            android.media.MediaScannerConnection.scanFile(this, new String[]{file.getPath()},
                    new String[]{"text/plain"}, null);
            note("Diagnóstico salvo em Download, pasta Aurora: " + file.getName());
        } catch (java.io.IOException e) {
            note("Não consegui salvar o diagnóstico. Permita o acesso ao armazenamento para a Aurora.");
        }
    }

    /** Abre um app instalado pelo nome falado, sem chamar a IA. */
    private void openApp(String spoken) {
        android.content.pm.PackageManager pm = getPackageManager();
        java.util.List<android.content.pm.ResolveInfo> apps = pm.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        ArrayList<String> labels = new ArrayList<String>();
        for (android.content.pm.ResolveInfo app : apps) labels.add(app.loadLabel(pm).toString());
        ArrayList<Integer> found = AppMatcher.find(spoken, labels);
        if (found.isEmpty()) { reply("Não encontrei o aplicativo " + spoken + "."); return; }
        if (found.size() > 1) {
            StringBuilder names = new StringBuilder();
            for (int i = 0; i < Math.min(4, found.size()); i++) {
                names.append(i == 0 ? "" : ", ").append(labels.get(found.get(i)));
            }
            reply("Achei mais de um: " + names + ". Toque em Falar e diga o nome completo.");
            return;
        }
        android.content.pm.ActivityInfo info = apps.get(found.get(0)).activityInfo;
        try {
            // Permitido em segundo plano porque o app tem a permissão de sobrepor a outros apps.
            startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClassName(info.packageName, info.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
            reply("Abrindo " + labels.get(found.get(0)) + ".");
        } catch (RuntimeException e) {
            reply("Não consegui abrir " + labels.get(found.get(0)) + ".");
        }
    }

    void reply(String message) {
        Memory.log(prefs, "Aurora", message);
        say(message);
    }

    /** Guarda a conversa atual na lista e começa outra, sem parar a captura. */
    private void newChat() {
        if (busy) { show("Espere eu terminar de responder."); return; }
        voiceTurn++;
        if (ttsReady) tts.stop();
        say(Conversations.startNew(prefs) ? "Nova conversa. A anterior ficou salva." : "Esta conversa já é nova.");
    }

    private Button button(String text, View.OnClickListener action) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(12);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(18, 0, 18, 0);
        b.setOnClickListener(action);
        b.setTextColor(0xFF1A100A);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFFF0914A));
        row.addView(b);
        return b;
    }

    private void show(String s) {
        caption.setText(s);
        caption.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideCaption);
        ui.postDelayed(hideCaption, Math.max(9000, s.length() * 75L));
    }

    private void say(String s) {
        show(s);
        if (ttsReady) tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, "coach");
    }

    /** Mostra e fala as frases à medida que a resposta chega. */
    private class Speaker implements Gemini.Listener {
        private final int turn = voiceTurn;
        private final StringBuilder text = new StringBuilder();
        boolean used; // só a thread principal altera
        private boolean writing;

        public void onSentence(final String sentence) {
            // O que vai para o campo de texto não é falado como resposta.
            if (sentence.contains("ESCREVER:")) writing = true;
            if (writing || sentence.contains(SILENT)) return;
            ui.post(new Runnable() {
                public void run() {
                    if (panel == null || listening || turn != voiceTurn) return;
                    text.append(text.length() == 0 ? "" : " ").append(sentence);
                    show(text.toString());
                    if (ttsReady) {
                        tts.speak(sentence, used ? TextToSpeech.QUEUE_ADD : TextToSpeech.QUEUE_FLUSH,
                                null, "coach");
                    }
                    used = true;
                }
            });
        }

        boolean interrupted() { return turn != voiceTurn; }
    }

    /** Trata um comando ou pergunta, falado ou digitado. */
    private void handle(String speech) {
        Commands.Action action = Commands.parse(speech);
        if (action == Commands.Action.NEW_CHAT) { newChat(); return; }
        ScreenCommand screen = ScreenCommand.parse(speech);
        if (screen != null) { control(screen); return; }
        Memory.log(prefs, "Você", speech);
        if (action == Commands.Action.PRINT) screenshot();
        else if (action == Commands.Action.RECORD) setRecording(true);
        else if (action == Commands.Action.STOP_RECORD) setRecording(false);
        else if (action == Commands.Action.DIAGNOSE) ask(DIAGNOSIS + speech, false);
        else if (action == Commands.Action.PROMPT) ask(PROMPT + speech, false);
        else if (action == Commands.Action.OPEN_APP) openApp(Commands.appName(speech));
        else if (Memory.teach(prefs, speech)) { Memory.log(prefs, "Aurora", "Anotado."); say("Anotado."); }
        else if (busy) { pending = speech; show("Já respondo, um instante."); }
        else ask(speech, false);
    }

    /** Executa no aparelho. O texto digitado não vai para o histórico. */
    private void control(ScreenCommand c) {
        if (c.type == ScreenCommand.Type.CHAT_ON) {
            if (chat == null) chat = new ChatMode(this, gemini);
            chat.start();
        } else if (c.type == ScreenCommand.Type.CHAT_OFF) {
            if (chat != null) chat.stop("");
        } else if (c.type == ScreenCommand.Type.SITE || c.type == ScreenCommand.Type.SEARCH) {
            String url = c.type == ScreenCommand.Type.SEARCH
                    ? "https://www.google.com/search?q=" + android.net.Uri.encode(c.arg)
                    : c.arg.matches("(?i)https?://.*") ? c.arg : "https://" + c.arg;
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                say("Abrindo no navegador.");
            } catch (RuntimeException e) { say("Não achei um navegador."); }
        } else if (ScreenControl.instance == null) {
            say("Ative Aurora, controle da tela, em Acessibilidade e peça de novo.");
            startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else if (c.type == ScreenCommand.Type.COMPOSE) {
            if (busy) show("Espere eu terminar e peça de novo.");
            else ask(WRITE + c.arg, false);
        } else {
            say(ScreenControl.instance.run(c));
        }
    }

    private LinearLayout typing;
    private ChatMode chat;

    /** Janela própria, com foco, para o teclado aparecer por cima de qualquer app. */
    private void openTyping() {
        if (typing != null) { closeTyping(); return; }
        typing = new LinearLayout(this);
        typing.setBackgroundColor(0xF2212121);
        typing.setPadding(16, 16, 16, 16);
        final EditText input = new EditText(this);
        input.setHint("Escreva para a Aurora");
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(0xFFAAAAAA);
        input.setMaxLines(4);
        typing.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        row = typing;
        button("Enviar", new View.OnClickListener() {
            public void onClick(View v) {
                final String text = input.getText().toString().trim();
                if (text.length() == 0) return;
                closeTyping();
                voiceTurn++;
                if (ttsReady) tts.stop();
                ui.postDelayed(new Runnable() { // espera o teclado sair antes de capturar a tela
                    public void run() { if (panel != null) handle(text); }
                }, 500);
            }
        });
        button("X", new View.OnClickListener() { public void onClick(View v) { closeTyping(); } });
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -2, 2038,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP;
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE;
        windows.addView(typing, lp);
        input.requestFocus();
    }

    private void closeTyping() {
        if (typing != null) { windows.removeView(typing); typing = null; }
    }

    private void listen() {
        if (listening) { show("Já estou ouvindo."); return; }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            show("Sem reconhecimento de voz. Instale/ative o app Google.");
            return;
        }
        voiceTurn++;
        if (ttsReady) tts.stop();
        releaseRecognizer();
        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            public void onResults(Bundle r) {
                listening = false;
                ui.removeCallbacks(listenTimeout);
                ArrayList<String> list = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (list == null || list.isEmpty()) return;
                handle(list.get(0));
            }
            public void onError(int error) {
                listening = false;
                ui.removeCallbacks(listenTimeout);
                show(error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                        ? "Não entendi. Toque em Falar e tente de novo."
                        : "Falha no microfone ou na voz (código " + error + ").");
            }
            public void onReadyForSpeech(Bundle b) { show("Ouvindo..."); }
            public void onBeginningOfSpeech() {}
            public void onRmsChanged(float v) {}
            public void onBufferReceived(byte[] b) {}
            public void onEndOfSpeech() {}
            public void onPartialResults(Bundle b) {}
            public void onEvent(int i, Bundle b) {}
        });
        listening = true;
        ui.postDelayed(listenTimeout, 20000);
        recognizer.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR"));
    }

    /** Esconde o painel, captura a tela e consulta a IA fora da thread principal. */
    private void ask(final String question, final boolean silentAllowed) {
        if (busy) { if (!silentAllowed) show("Ainda estou analisando o pedido anterior."); return; }
        busy = true;
        grabber.refreshSize();
        panel.setAlpha(0f);
        ui.postDelayed(new Runnable() {
            public void run() {
                if (grabber == null) { busy = false; return; }
                worker.post(new Runnable() {
                    public void run() { request(question, silentAllowed); }
                });
            }
        }, 200);
    }

    private static final java.util.regex.Pattern WANTS_COPY = java.util.regex.Pattern.compile(
            "(faz|faça|fazer|cri[ae]|escrev|mont[ae]|ger[ae]|manda).{0,40}prompt|\\bcopi(a|e|ar)\\b",
            java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);

    private void request(String question, final boolean silentAllowed) {
        final boolean copy = !silentAllowed && !question.startsWith(WRITE)
                && (question.startsWith(PROMPT) || WANTS_COPY.matcher(question).find());
        String answer;
        boolean ok = false;
        final Speaker speaker = silentAllowed || copy || question.startsWith(WRITE) ? null : new Speaker();
        long began = SystemClock.elapsedRealtime();
        try {
            byte[] frame = grabber.jpeg(60);
            for (int i = 0; frame == null && i < 10; i++) {
                SystemClock.sleep(100);
                frame = grabber.jpeg(60);
            }
            final byte[] jpeg = frame;
            ui.post(new Runnable() {
                public void run() {
                    if (panel == null) return;
                    panel.setAlpha(1f);
                    if (!silentAllowed) show("Analisando...");
                }
            });
            if (jpeg == null) answer = "Ainda não recebi a imagem da tela. Tente de novo.";
            else {
                boolean spoken = !silentAllowed && !SUMMARY.equals(question) && !ANALYZE.equals(question)
                        && !question.startsWith(DIAGNOSIS) && !question.startsWith(PROMPT)
                        && !question.startsWith(WRITE);
                java.util.List<byte[]> clip = !silentAllowed && ABOUT_VIDEO.matcher(question).find()
                        ? watched() : new ArrayList<byte[]>();
                byte[] sound = !silentAllowed && ear != null && ABOUT_VIDEO.matcher(question).find()
                        ? ear.wav() : null;
                String sent = copy && !question.startsWith(PROMPT) ? question
                        + " (O app vai copiar sua resposta: entregue só o texto a copiar, completo, sem introdução.)"
                        : question;
                answer = gemini.ask(sent, jpeg, clip, sound, spoken, speaker);
                ok = true;
                if (SUMMARY.equals(question)) Memory.addSummary(prefs, answer);
                Backup.auto(CoachService.this, prefs);
            }
        } catch (Exception e) {
            long seconds = (SystemClock.elapsedRealtime() - began) / 1000;
            String key = prefs.getString("key", "");
            String error = android.util.Log.getStackTraceString(e);
            if (e.getClass() == java.net.UnknownHostException.class) error = e.toString();
            if (key.length() > 0) error = error.replace(key, "***");
            prefs.edit().putString("last_error", new java.util.Date() + "\n"
                    + error.substring(0, Math.min(2000, error.length()))).apply();
            answer = e instanceof java.net.UnknownHostException ? "Sem conexão com o servidor da IA."
                    : e instanceof java.net.SocketTimeoutException
                    ? "A IA não respondeu em " + seconds + " segundos. Tente de novo."
                    : e.getClass() == java.io.IOException.class ? e.getMessage() : "Falha ao consultar a IA.";
        }
        final String result = answer;
        final boolean success = ok;
        ui.post(new Runnable() {
            public void run() {
                busy = false;
                if (panel == null) return;
                panel.setAlpha(1f);
                if (!(silentAllowed && (!success || result.contains(SILENT)))) {
                    Memory.log(prefs, "Aurora", result);
                    // Se já foi falada aos poucos, só atualiza o texto.
                    int mark = result.indexOf("ESCREVER:");
                    if (success && !silentAllowed && (mark >= 0 || question.startsWith(WRITE))) {
                        // Só escreve no campo; enviar continua sendo um comando do usuário.
                        String text = result.substring(mark >= 0 ? mark + 9 : 0);
                        int src = text.indexOf("\n\nFontes:");
                        if (src >= 0) text = text.substring(0, src);
                        text = text.trim();
                        if (ScreenControl.instance == null)
                            say("Ative Aurora, controle da tela, em Acessibilidade. O texto seria: " + text);
                        else {
                            String done = ScreenControl.instance.type(text);
                            say(done.equals("Pronto.") ? "Escrevi. Confira e diga toque em enviar." : done + " O texto seria: " + text);
                        }
                    }
                    else if (success && copy) {
                        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                                .setPrimaryClip(ClipData.newPlainText("Aurora", result));
                        if (listening) show("Texto copiado.");
                        else say("Pronto, copiei. É só colar.");
                    }
                    else if (listening || (success && speaker != null && speaker.interrupted())) show(result);
                    else if (success && speaker != null && speaker.used) show(result);
                    else say(result);
                }
                if (question.startsWith(DIAGNOSIS)) saveReport(question.substring(DIAGNOSIS.length()), result);
                if (pending != null) {
                    String next = pending;
                    pending = null;
                    if (tts != null) tts.stop();
                    ask(next, false);
                }
            }
        });
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (grabber != null) grabber.refreshSize();
    }

    private void releaseRecognizer() {
        if (recognizer != null) { recognizer.destroy(); recognizer = null; }
    }

    @Override public void onDestroy() {
        Backup.auto(this, prefs);
        auto = false;
        ui.removeCallbacksAndMessages(null);
        releaseRecognizer();
        closeTyping();
        if (chat != null) chat.stop("");
        if (recorder != null) { recorder.stop(); recorder = null; }
        if (ear != null) { ear.close(); ear = null; }
        if (tts != null) { tts.shutdown(); tts = null; }
        if (panel != null) { windows.removeView(panel); panel = null; }
        if (grabber != null) { grabber.release(); grabber = null; }
        if (projection != null) { projection.stop(); projection = null; }
        if (workerThread != null) workerThread.quitSafely();
        super.onDestroy();
    }
}
