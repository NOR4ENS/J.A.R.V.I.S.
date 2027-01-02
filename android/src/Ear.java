package local.jarvis.app;
import android.app.*;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.util.concurrent.*;
import android.content.*;
import android.content.res.AssetFileDescriptor;
import android.media.*;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.json.*;
import org.vosk.*;
public class Ear extends Service {
    static volatile boolean running;
    static volatile float level;
    static volatile String status = "Микрофон выключен", last = "";
    static final String[] labels = {"Включить ПК", "Тихий режим • переключить", "Назвать время",
        "Выключить ПК с подтверждением", "Приветствие и запуск ПК", "Ответить «Как дела?»",
        "Ответить «Выполняю, сэр»", "Только мой звук", "Пожелать спокойной ночи и выключить ПК",
        "Открыть программу на ПК", "Назвать характеристики ПК", "Проверить связь с ПК",
        "Закрыть программу с подтверждением"};
    static final String[] defaults = Commands.KEYS;
    static String norm(String s) {
        return Commands.norm(s);
    }

    static Map<String, Integer> actions(SharedPreferences p) {
        return Commands.actions(p.getAll());
    }

    static String unsupportedWord(Model model, String s, Map<String, Boolean> vocabulary) {
        try {
            com.sun.jna.Function find =
                com.sun.jna.NativeLibrary.getInstance("vosk").getFunction("vosk_model_find_word");
            for (String w : s.split(" ")) {
                if (!vocabulary.containsKey(w))
                    vocabulary.put(w, find.invokeInt(new Object[] {model.getPointer(), w}) >= 0);
                if (!vocabulary.get(w)) return w;
            }
        } catch (LinkageError | RuntimeException err) {
            return null; // Keep configured scenarios, but omit unverified catalog hints.
        }
        return "";
    }

    // Rebuild the small decoder only between commands, and only when the PC list changes.
    // Never restart wake detection or interrupt a confirmation on a background LIST response.
    static final class CommandGrammar implements AutoCloseable {
        private String raw;
        Map<String, String> apps;
        Recognizer decoder;
        void update(Model model, Set<String> configured, String catalog) throws IOException {
            if (catalog.equals(raw)) return;
            Map<String, Boolean> vocabulary = new HashMap<>();
            apps = Commands.catalog(catalog);
            Set<String> hints = AppNames.hints(apps, title -> "".equals(unsupportedWord(model, title, vocabulary)));
            String grammar = new JSONArray(Commands.grammar(configured, hints)).toString();
            close();
            decoder = new Recognizer(model, 16000, grammar);
            raw = catalog;
        }
        public void close() {
            if (decoder != null) decoder.close();
            decoder = null;
        }
    }

    static volatile boolean changed;
    volatile boolean done;
    Thread worker;
    SharedPreferences p;
    public IBinder onBind(Intent i) {
        return null;
    }

    public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && "stop".equals(i.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (worker != null)
            return START_NOT_STICKY;
        p = getSharedPreferences("jarvis", 0);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(
            new NotificationChannel("mic", "Микрофон", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open =
            PendingIntent.getActivity(this, 1, new Intent(this, Main.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(
            this, 2, new Intent(this, Ear.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        startForeground(12,
            new Notification.Builder(this, "mic")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("J.A.R.V.I.S.  •  микрофон включён")
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentText("Жду «Джарвис» • распознавание на телефоне")
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Остановить", stop).build())
                .build());
        running = true;
        syncHandler.post(exchange);
        status = "Загрузка русского словаря…";
        worker = new Thread(this::runAudio, "JarvisAudio");
        worker.start();
        return START_NOT_STICKY;
    }

    private final Handler syncHandler = new Handler(Looper.getMainLooper());
    private final Runnable exchange = new Runnable() {
        public void run() {
            if (done) return;
            if (p.contains("deviceToken")) {
                ProfileSync.start(Ear.this, ProfileSync.AUTO, null);
                AppCatalog.refresh(p);
            }
            syncHandler.postDelayed(this, 30000);
        }
    };
    public void onDestroy() {
        syncHandler.removeCallbacks(exchange);
        done = true;
        if (worker != null)
            worker.interrupt();
        TextToSpeech voice = generatedVoice;
        if (voice != null)
            voice.stop();
        super.onDestroy();
    }

    Model load() throws Exception {
        File dir = new File(getFilesDir(), "vosk-model-small-ru-0.22"), marker = new File(dir, "ready");
        if (!marker.exists())
            try (ZipInputStream z = new ZipInputStream(getAssets().open("model.zip"))) {
                ZipEntry e;
                byte[] buf = new byte[65536];
                while ((e = z.getNextEntry()) != null) {
                    if (e.isDirectory())
                        continue;
                    File f = new File(getFilesDir(), e.getName());
                    if (!f.getCanonicalPath().startsWith(dir.getCanonicalPath() + "/"))
                        throw new IOException();
                    f.getParentFile().mkdirs();
                    try (OutputStream out = new FileOutputStream(f)) {
                        int n;
                        while ((n = z.read(buf)) > 0) out.write(buf, 0, n);
                    }
                }
                marker.createNewFile();
            }
        return new Model(dir.getAbsolutePath());
    }

    static void sound(Context c, String id, float vol) throws Exception {
        sound(c, id, vol, null);
    }
    static void sound(Context c, String id, float vol, AudioRecord next) throws Exception {
        MediaPlayer mp = new MediaPlayer();
        try {
            if (id.startsWith("content:"))
                mp.setDataSource(c, Uri.parse(id));
            else
                try (AssetFileDescriptor fd = c.getAssets().openFd(id + ".wav")) {
                    mp.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
                }
            java.util.concurrent.CountDownLatch played = new java.util.concurrent.CountDownLatch(1);
            mp.setOnCompletionListener(player -> played.countDown());
            mp.setOnErrorListener((player, what, extra) -> {
                played.countDown();
                return true;
            });
            mp.setVolume(vol, vol);
            mp.prepare();
            mp.start();
            int length = mp.getDuration();
            long until = SystemClock.elapsedRealtime() + (length > 0 ? Math.min(30000, length + 550) : 30000);
            while ((!(c instanceof Ear) || !((Ear) c).done) && SystemClock.elapsedRealtime() < until) {
                if (played.await(next == null ? 40 : 20, TimeUnit.MILLISECONDS))
                    break;
                // These bundled prompts end with ~80 ms of silence. Start filling the recorder's
                // buffer during that tail so a quick "закрой" keeps its first consonant.
                if (next != null && length > 80 && mp.getCurrentPosition() >= length - 80) {
                    next.startRecording();
                    next = null;
                }
            }
        } finally {
            mp.release();
        }
    }

    void say(String name) throws Exception {
        if (!done)
            sound(this, name, p.getBoolean("soft", false) ? .17f : 1f);
    }
    void promptCommand(String id) throws Exception {
        if (done) return;
        if ("listen".equals(id) || "no".equals(id) || "clarifyapp".equals(id))
            sound(this, id, p.getBoolean("soft", false) ? .17f : 1f, mic);
        else
            say(id);
    }

    static boolean selectVoice(TextToSpeech engine) {
        try {
            Set<android.speech.tts.Voice> voices = engine.getVoices();
            if (voices == null) return false;
            android.speech.tts.Voice selected = null;
            for (android.speech.tts.Voice v : voices) {
                if (v.isNetworkConnectionRequired() || !"ru".equals(v.getLocale().getLanguage())
                    || (v.getFeatures() != null && v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))) continue;
                if (selected == null || v.getQuality() > selected.getQuality()
                    || v.getQuality() == selected.getQuality() && v.getLatency() < selected.getLatency())
                    selected = v;
            }
            if (selected == null || engine.setVoice(selected) != TextToSpeech.SUCCESS) return false;
            engine.setPitch(.86f);
            engine.setSpeechRate(.98f);
            return true;
        } catch (RuntimeException failure) { return false; }
    }

    volatile TextToSpeech generatedVoice;
    volatile boolean generatedReady;
    private static final class Utterance {
        final String id = UUID.randomUUID().toString();
        final CountDownLatch finished = new CountDownLatch(1);
        volatile boolean success;
    }
    private volatile Utterance spoken;
    void initVoice() {
        new Handler(Looper.getMainLooper()).post(() -> {
            if (done || generatedVoice != null)
                return;
            generatedVoice = new TextToSpeech(this, code -> new Handler(Looper.getMainLooper()).post(() -> {
                TextToSpeech engine = generatedVoice;
                if (done || engine == null || code != TextToSpeech.SUCCESS)
                    return;
                if (!selectVoice(engine)) return;
                engine.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    public void onStart(String id) {}
                    public void onDone(String id) {
                        Utterance current = spoken;
                        if (current != null && current.id.equals(id)) {
                            current.success = true;
                            current.finished.countDown();
                        }
                    }
                    public void onError(String id) {
                        Utterance current = spoken;
                        if (current != null && current.id.equals(id)) current.finished.countDown();
                    }
                });
                generatedReady = true;
            }));
        });
    }
    boolean sayGenerated(String text) throws Exception {
        if (done || !p.getBoolean(CloudPrefs.SPEAK, true) || text.isEmpty())
            return false;
        if (generatedVoice == null)
            initVoice();
        for (int n = 0; n < 55 && !generatedReady && !done; n++) Thread.sleep(50);
        TextToSpeech engine = generatedVoice;
        if (!generatedReady || engine == null || done)
            return false;
        Utterance waiter = new Utterance();
        spoken = waiter;
        Bundle options = new Bundle();
        options.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, p.getBoolean("soft", false) ? .17f : 1f);
        try {
            return engine.speak(text, TextToSpeech.QUEUE_FLUSH, options, waiter.id) == TextToSpeech.SUCCESS
                && waiter.finished.await(Math.min(45000, Math.max(6000, text.length() * 115L)), TimeUnit.MILLISECONDS)
                && waiter.success && !done;
        } catch (RuntimeException failed) {
            return false;
        } finally {
            spoken = null;
            if (done || waiter.finished.getCount() > 0)
                engine.stop();
        }
    }
    void remember(ArrayDeque<String> recent, String text) {
        if (text.isEmpty())
            return;
        if (recent.size() >= 8)
            recent.removeFirst();
        recent.addLast(text);
    }
    boolean perform(PcAction action, boolean acknowledge) throws Exception {
        String key = CloudPrefs.device(p);
        if (key.length() != 64) {
            last = "Сначала подключите Jarvis PC";
            say("pair");
            return false;
        }
        String reply;
        try {
            reply = Link.request(p.getString("ip", ""), key, action.wire());
        } catch (Exception e) {
            last = Link.explain(e);
            say("offline");
            return false;
        }
        switch (reply) {
            case "OK":
                last = "Готово на ПК";
                if (acknowledge)
                    say("ok");
                return true;
            case "RESULTS":
                last = "Открыл результаты YouTube. Для выбора видео подключите расширение.";
                if (!p.getBoolean(CloudPrefs.SPEAK, true))
                    say("ok");
                else
                    sayGenerated(last);
                return false;
            case "MISSING":
                last = "Диск или папка не найдены";
                say("missing");
                return false;
            case "BROWSEREXT":
                last = "Подключите расширение J.A.R.V.I.S. к браузеру";
                break;
            case "VIDEO":
                last = "Не нашёл открытое видео на YouTube";
                break;
            case "PLAYBLOCKED":
                last = "Открыл видео. Если оно на паузе, нажмите воспроизведение.";
                break;
            case "FULLBLOCKED":
                last = "Браузер не разрешил полноэкранный режим";
                break;
            default:
                last = "Действие сейчас недоступно на ПК";
                break;
        }
        if (p.getBoolean(CloudPrefs.SPEAK, true) && generatedReady)
            sayGenerated(last);
        else
            say("missing");
        return false;
    }
    boolean askBrain(String heard, ArrayDeque<String> recent) throws Exception {
        String result;
        try {
            String key, level;
            Provider provider;
            try {
                CloudPrefs cloud = new CloudPrefs(this);
                synchronized (CloudPrefs.class) {
                    if (!cloud.enabled() || done || changed)
                        return false;
                    provider = cloud.provider();
                    if (provider == null)
                        return false;
                    key = cloud.load(provider);
                    level = cloud.effort();
                }
            } catch (Exception e) {
                throw new Brain.Failure("Заполните адрес API, модель и ключ в настройках интеллекта.");
            }
            if (done || changed)
                return true;
            String effort = Provider.supportsEffort(provider.format) ? Brain.effort(level, heard) : "default";
            String detail = "default".equals(effort) ? "" : " · " + effort;
            status = "Думаю" + detail;
            Brain.Result answer = Brain.request(
                provider, key, level, heard, new ArrayList<>(recent), PcAction.wantsAction(heard, !recent.isEmpty()));
            if (done || changed)
                return true;
            remember(recent, "Пользователь: " + heard);
            String delay = String.format(Locale.ROOT, "%.1f с", answer.elapsedMs / 1000.0) + detail;
            if (!answer.actions.isEmpty()) {
                status = "Выполняю на ПК…";
                for (PcAction action : answer.actions) {
                    if (done || changed)
                        return true;
                    if (!perform(action, false)) {
                        remember(recent, "Джарвис: " + last);
                        return true;
                    }
                }
            }
            String feedback = answer.say.isEmpty() ? "Готово, сэр." : answer.say;
            remember(recent, "Джарвис: " + feedback);
            last = feedback + "\n" + delay;
            if (answer.say.isEmpty())
                say("ok");
            else if (p.getBoolean(CloudPrefs.SPEAK, true)) {
                status = "Отвечаю…";
                boolean remote = p.getBoolean(LiveSpeech.USE_PC, false);
                if (remote) {
                    status = "Синтезирую голос на ПК…";
                    if (LiveSpeech.play(this, p, answer.say, () -> done || changed)) return true;
                    if (done || changed) return true;
                    last += "\nГолос ПК недоступен. Использую озвучку Android.";
                    status = "Отвечаю…";
                }
                sayGenerated(answer.say);
                if (!generatedReady) {
                    last += "\nДля озвучки нужен русский голос Android без подключения к сети.";
                    if (!answer.actions.isEmpty())
                        say("ok");
                }
            } else if (!answer.actions.isEmpty())
                say("ok");
            return true;
        } catch (Brain.Failure e) {
            result = e.getMessage();
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            result = "Не удалось обработать запрос провайдера.";
        }
        if (!done && !changed) {
            last = result;
            if (generatedReady && p.getBoolean(CloudPrefs.SPEAK, true))
                sayGenerated(result);
            else
                say("no");
        }
        return true;
    }

    String programRequest(String ip, String key, String verb) throws Exception {
        return Link.request(ip, key, verb);
    }
    boolean program(Router route, String key) throws Exception {
        if (route.type != Router.Type.APP || !Commands.program(route.action)) return false;
        return program(route.action, route.phrase, key, route);
    }
    boolean program(int action, String phrase, String key) throws Exception {
        return program(action, phrase, key, null);
    }
    private boolean program(int action, String phrase, String key, Router route) throws Exception {
        if (key.length() != 64) {
            last = "Сначала подключите Jarvis PC";
            say("pair");
            return false;
        }
        boolean close = action == Commands.CLOSE;
        boolean approximate = route != null && route.approximate;
        String ip = p.getString("ip", "");
        String pairing = p.getString("deviceToken", "");
        String app = route == null ? p.getString("app/" + phrase, Commands.app(phrase)) : route.app;
        if (route == null && (!app.matches("[a-z0-9]{1,16}") || close && app.matches("browser|files"))) {
            last = "Выберите разрешённую программу в настройках команды";
            say("clarifyapp");
            return false;
        }
        // Refresh before asking so that the target is the same one the PC actually allows.
        String name = app;
        if (route != null || close || app.equals("antigravity")) {
            Map<String, String> apps;
            try {
                String list = programRequest(ip, key, "LIST");
                apps = Commands.catalog(list);
                AppCatalog.remember(p, ip, pairing, list);
            } catch (Exception e) {
                last = Link.explain(e);
                say("offline");
                return false;
            }
            if (done || changed || !ip.equals(p.getString("ip", ""))
                || !pairing.equals(p.getString("deviceToken", ""))) return false;
            if (route != null) {
                AppNames.Match match = AppNames.find(phrase, apps);
                if (match.ambiguous || !app.isEmpty() && !app.equals(match.id)
                    || app.isEmpty() && match.approximate) {
                    last = match.ambiguous ? "Несколько подходящих программ. Уточните название или версию."
                                           : "Повторите команду с полным названием программы.";
                    say("clarifyapp");
                    return false;
                }
                app = match.id;
                if (app == null) {
                    last = "Не нашёл «" + phrase + "». Проверьте автопоиск и разрешённые программы в Jarvis PC.";
                    say("appmissing");
                    return false;
                }
                if (close && app.matches("browser|files")) {
                    last = "Закрытие браузера и проводника не поддерживается.";
                    say("clarifyapp");
                    return false;
                }
                approximate |= match.approximate;
            } else app = Commands.target(app, apps);
            name = apps.get(app);
            if (name == null || name.isEmpty()) {
                last = app.isEmpty() ? "Несколько копий Antigravity. Выберите программу в карточке команды."
                    : "Проверьте версию Jarvis PC и список «Система → Разрешённые программы»";
                say(app.equals("antigravity") ? "updatepc" : "clarifyapp");
                return false;
            }
        }
        if (close || approximate) {
            last = (close ? "Закрыть" : "Открыть") + " «" + name + "»? Скажите «Подтверждаю» или «Отмена».";
            status = "Жду подтверждения";
            // An approximate match must be named aloud before confirmation. Never send a PC title to AI.
            if (route == null || !sayGenerated(last)) {
                if (approximate) {
                    last = "Не удалось озвучить название. Повторите точное название программы.";
                    if (!done) say("clarifyapp");
                    return false;
                }
                if (!done && !changed) say(Commands.prompt(app, name));
            }
            String answer = done || changed ? "" : hear(confirm, 2);
            if (done || changed || !"подтверждаю".equals(answer)) {
                last = close ? "Закрытие отменено" : "Открытие отменено";
                if (!done) say("cancel");
                return false;
            }
        }
        if (done || changed || !ip.equals(p.getString("ip", ""))
            || !pairing.equals(p.getString("deviceToken", ""))) return false;
        status = "Выполняю на ПК…";
        String reply;
        try {
            reply = programRequest(ip, key, (close ? "CLOSE:" : "OPEN:") + app);
        } catch (Exception e) {
            // Old PCs ignore CLOSE. Never resend a potentially successful request.
            if (close && e instanceof java.net.SocketTimeoutException
                && Link.checkPC(ip, key) == Link.Connection.ONLINE) {
                last = "ПК на связи, но не подтвердил закрытие. Проверьте окно и версию Jarvis PC (нужна 0.5.2 или новее).";
                say("updatepc");
            } else {
                last = Link.explain(e);
                say("offline");
            }
            return false;
        }
        switch (reply) {
            case "OK":
                last = close ? "Запрос на закрытие «" + name + "» отправлен. Проверьте, нужно ли сохранить изменения."
                             : route == null ? "Запрошен запуск программы на ПК" : "Запрошен запуск «" + name + "» на ПК";
                return true;
            case "NOTRUNNING":
                last = "Не вижу открытого окна «" + name + "»";
                say("notrunning");
                break;
            case "AMBIGUOUS":
                last = "У «" + name + "» несколько окон. Выберите нужное на ПК.";
                say("ambiguous");
                break;
            default:
                last = close && reply.equals("UNAVAILABLE") ? "Проверьте окно программы и открытые диалоги на ПК"
                    : "Проверьте список «Система → Разрешённые программы» в Jarvis PC";
                say("missing");
        }
        return false;
    }

    void execute(int action, String phrase) throws Exception {
        String custom = p.getString("sound/" + phrase, "");
        if (p.getBoolean("quiet/" + phrase, false) && action != 1)
            p.edit().putBoolean("soft", true).apply();
        if (p.getBoolean("clock/" + phrase, false) && action != 2)
            clock();
        if (done)
            return;
        if (action == Commands.CHECK_PC) {
            status = "Проверяю связь с ПК…";
            Link.Report report = Link.diagnose(p.getString("ip", ""), CloudPrefs.device(p));
            Link.Connection connection = report.state;
            if (connection == Link.Connection.UNPAIRED) {
                last = "Сначала подключите ПК по QR-коду";
                say("pair");
                return;
            }
            if (connection != Link.Connection.ONLINE) {
                last = report.detail;
                say("offline");
                return;
            }
            last = "ПК на связи · " + report.detail;
            if (custom.isEmpty())
                say("online");
        } else if (Commands.program(action)) {
            if (!program(action, phrase, CloudPrefs.device(p))) return;
            if (custom.isEmpty())
                say(action == Commands.CLOSE ? "closerequest" : "ok");
        } else if (action == 10) {
            last = "Описание ПК • свой звук в карточке команды";
            if (custom.isEmpty())
                say("specs");
        } else if (action == 3 || action == 8) {
            if (CloudPrefs.device(p).length() != 64) {
                say("pair");
                return;
            }
            say("ask");
            String ok = hear(confirm, 2);
            if (done)
                return;
            if (!"подтверждаю".equals(ok)) {
                say("cancel");
                last = "Выключение отменено";
                return;
            }
            boolean sent = false;
            try {
                sent = Link.contact(p.getString("ip", ""), CloudPrefs.device(p), true);
            } catch (Exception ignored) {
            }
            if (!sent) {
                last = "Нет подтверждения от ПК";
                say("offline");
                return;
            }
            last = "На ПК начался отсчёт 30 секунд";
            say(action == 8 ? "sleep" : "off");
        } else if (action == 0 || action == 4) {
            if (p.getString("mac", "").isEmpty() || p.getString("bc", "").isEmpty()) {
                last = "Настройте Wake-on-LAN или подключите ПК по QR-коду";
                say("pair");
                return;
            }
            try {
                Link.wake(p.getString("mac", ""), p.getString("bc", ""));
            } catch (Exception ex) {
                last = "Не удалось отправить пакет";
                say("offline");
                return;
            }
            last = "Пакет Wake-on-LAN отправлен";
            if (custom.isEmpty())
                say(action == 4 ? "hello" : "boot");
        } else if (action == 1) {
            boolean soft = !p.getBoolean("soft", false);
            p.edit().putBoolean("soft", soft).apply();
            if (custom.isEmpty())
                say(soft ? "low" : "high");
        } else if (action == 2) {
            clock();
        } else if (custom.isEmpty())
            say(action == 5 ? "fine" : "ok");
        if (!custom.isEmpty())
            try {
                say(custom);
            } catch (Exception e) {
                last = "Выберите аудиофайл заново";
            }
    }

    void clock() throws Exception {
        Calendar t = Calendar.getInstance();
        int h = t.get(Calendar.HOUR_OF_DAY), m = t.get(Calendar.MINUTE);
        last = String.format(Locale.ROOT, "%02d:%02d", h, m);
        say("time");
        say("n" + h);
        if (m > 0 && m < 10)
            say("n0");
        say(m == 0 ? "exact" : "n" + m);
    }

    AudioRecord mic;
    Recognizer confirm;
    static String text(String json) throws JSONException {
        return new JSONObject(json).optString("text").trim();
    }
    String secondary(Recognizer rec, boolean finalResult) throws JSONException {
        return rec == null ? "" : text(finalResult ? rec.getFinalResult() : rec.getResult());
    }
    String hear(Recognizer rec, int mode) throws Exception {
        return hear(rec, mode, null, 8000);
    }
    String heardAlternative = "";
    boolean clippedStart;
    String hear(Recognizer rec, int mode, Recognizer narrow, long timeout) throws Exception {
        if (done)
            return "";
        heardAlternative = "";
        clippedStart = false;
        SpeechMatch.Onset onset = mode == 0 ? null : new SpeechMatch.Onset();
        long threshold = p.getInt("threshold", 65);
        long until = SystemClock.elapsedRealtime() + timeout;
        short[] audio = new short[1280];
        short[][] prev = new short[4][1280];
        int pos = 0, count = 0, tail = 0;
        // A settings change may have interrupted the invitation before we entered command mode.
        if (mode != 1 && mic.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) mic.stop();
        if (mic.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) mic.startRecording();
        try {
            if (mic.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
                throw new IOException("Микрофон занят");
            status = mode == 0 ? "Жду «Джарвис»" : mode == 1 ? "Слушаю команду…" : "Скажите «подтверждаю»";
            rec.reset();
            if (narrow != null) narrow.reset();
            while (!done && (mode == 0 || SystemClock.elapsedRealtime() < until)) {
                if (changed)
                    return "";
                int n = mic.read(audio, 0, audio.length);
                if (n <= 0)
                    throw new IOException("Микрофон занят");
                long sum = 0;
                for (int k = 0; k < n; k++) sum += (long) audio[k] * audio[k];
                if (onset != null) {
                    onset.add(audio, n, sum);
                    clippedStart = onset.clipped();
                }
                level = Math.min(1f, (float)Math.sqrt(sum / (double)n) / 1400f);
                if (mode == 0) {
                    if (sum > n * threshold * threshold) {
                        if (tail == 0) {
                            for (int j = count; j > 0; j--) rec.acceptWaveForm(prev[(pos + 4 - j) % 4], 1280);
                            count = 0;
                        }
                        tail = 20;
                    }
                    if (tail == 0) {
                        System.arraycopy(audio, 0, prev[pos], 0, n);
                        pos = (pos + 1) % 4;
                        count = Math.min(count + 1, 4);
                        continue;
                    }
                    if (--tail == 0) {
                        rec.reset();
                        continue;
                    }
                }
                if (narrow != null && narrow.acceptWaveForm(audio, n)) {
                    String alt = secondary(narrow, false);
                    if (!alt.isEmpty())
                        heardAlternative = alt;
                }
                if (rec.acceptWaveForm(audio, n)) {
                    JSONObject result = new JSONObject(rec.getResult());
                    String value = result.optString("text").trim();
                    if (value.isEmpty())
                        continue;
                    if (mode == 0 || mode == 2) {
                        JSONArray words = result.optJSONArray("result");
                        JSONObject item =
                            words != null && words.length() == 1 ? words.optJSONObject(0) : null;
                        if (item != null) {
                            double conf = item.optDouble("conf", 0),
                                   duration = item.optDouble("end", 0) - item.optDouble("start", 0);
                            if (mode == 0
                                && Commands.acceptWake(
                                    value, conf, duration, p.getBoolean("strictWake", true)))
                                return value;
                            if (mode == 2 && !clippedStart && value.equals("подтверждаю") && conf >= .84 && duration >= .32)
                                return value;
                        }
                        if (mode == 2)
                            return "отмена";
                        continue;
                    }
                    if (narrow != null && heardAlternative.isEmpty())
                        heardAlternative = secondary(narrow, true);
                    return value;
                }
            }
            if (mode == 1 && !done && !changed) {
                if (narrow != null && heardAlternative.isEmpty())
                    heardAlternative = secondary(narrow, true);
                return text(rec.getFinalResult());
            }
            return "";
        } finally {
            level = 0;
            if (mic.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) mic.stop();
        }
    }
    void runAudio() {
        PowerManager.WakeLock wl =
            getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:audio");
        try {
            wl.acquire();
            try (Model model = load(); Recognizer wake = new Recognizer(model, 16000,
                                           new JSONArray(Arrays.asList(Commands.WAKE)).toString());
                Recognizer yes =
                    new Recognizer(model, 16000, new JSONArray(Arrays.asList(Commands.CONFIRM)).toString())) {
                wake.setWords(true);
                yes.setWords(true);
                if (p.getBoolean(CloudPrefs.SPEAK, true))
                    initVoice();
                confirm = yes;
                int size = AudioRecord.getMinBufferSize(16000, 16, 2);
                mic = new AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, 16, 2, Math.max(32000, size * 3));
                if (mic.getState() != AudioRecord.STATE_INITIALIZED)
                    throw new IOException("Микрофон недоступен");
                while (!done) {
                    changed = false;
                    Map<String, Integer> map = actions(p);
                    Map<String, Boolean> vocabulary = new HashMap<>();
                    for (String key : new ArrayList<>(map.keySet())) {
                        String missing = unsupportedWord(model, Commands.spoken(key), vocabulary);
                        if (missing != null && !missing.isEmpty()) {
                            map.remove(key);
                            last = "Нет в словаре • «" + missing + "». Замените фразу.";
                        }
                    }
                    try (CommandGrammar narrow = new CommandGrammar();
                        Recognizer command = new Recognizer(model, 16000)) {
                        while (!done && !changed) {
                            if (hear(wake, 0).isEmpty() || done || changed)
                                continue;
                            narrow.update(model, map.keySet(), p.getString("catalog", ""));
                            status = "Слушаю, сэр";
                            try {
                                promptCommand(p.getString("intro", "listen"));
                            } catch (Exception err) {
                                if (mic.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) mic.stop();
                                promptCommand("listen");
                            }
                            if (p.getBoolean(CloudPrefs.SPEAK, true) && generatedVoice == null)
                                initVoice();
                            ArrayDeque<String> recent = new ArrayDeque<>();
                            int missed = 0;
                            while (!changed && !done) {
                                narrow.update(model, map.keySet(), p.getString("catalog", ""));
                                String heard = hear(command, 1, narrow.decoder, 10000), alt = heardAlternative;
                                if (done || changed)
                                    break;
                                if (heard.isEmpty() && (alt.isEmpty() || alt.equals("[unk]")))
                                    break;
                                Router route = Router.resolve(heard, alt, map, clippedStart, narrow.apps);
                                if (route.type == Router.Type.END) {
                                    last = "Диалог завершён";
                                    say("cancel");
                                    break;
                                }
                                if (route.type == Router.Type.LOCAL) {
                                    status = "Выполняю команду…";
                                    last = heard;
                                    int action = map.get(route.phrase);
                                    execute(action, route.phrase);
                                    if (action == 3 || action == 8 || action == Commands.CLOSE || !p.getBoolean("followUp", true))
                                        break;
                                    remember(recent, "Пользователь: " + route.phrase);
                                    remember(recent, "Джарвис: " + last);
                                    missed = 0;
                                    continue;
                                }
                                if (route.type == Router.Type.APP) {
                                    status = "Проверяю программу на ПК…";
                                    if (program(route, CloudPrefs.device(p)))
                                        say(route.action == Commands.CLOSE ? "closerequest" : "ok");
                                    if (route.action == Commands.CLOSE || !p.getBoolean("followUp", true))
                                        break;
                                    missed = 0;
                                    continue;
                                }
                                if (route.type == Router.Type.PC) {
                                    status = "Выполняю на ПК…";
                                    perform(route.task, true);
                                    if (!p.getBoolean("followUp", true))
                                        break;
                                    remember(recent, "Пользователь: " + route.phrase);
                                    remember(recent, "Джарвис: " + last);
                                    missed = 0;
                                    continue;
                                }
                                if (route.type == Router.Type.FREE && askBrain(heard, recent)) {
                                    if (!p.getBoolean("followUp", true))
                                        break;
                                    missed = 0;
                                    continue;
                                }
                                if (++missed == 1) {
                                    last = "Не разобрал: " + (heard.isEmpty() ? alt : heard);
                                    status = "Повторите, пожалуйста";
                                    promptCommand(route.type == Router.Type.RETRY && (clippedStart || Router.programFragment(heard, alt))
                                        ? "clarifyapp" : "no");
                                } else {
                                    last = "Не разобрал команду. Скажите «Джарвис» ещё раз.";
                                    break;
                                }
                            }
                        }
                    }
                }
            }
        } catch (Throwable e) {
            if (!done)
                last = "Ошибка • " + e.getClass().getSimpleName()
                    + ". Проверьте доступ к микрофону и свободное место.";
        } finally {
            done = true;
            TextToSpeech engine = generatedVoice;
            if (engine != null)
                engine.shutdown();
            if (mic != null)
                mic.release();
            if (wl.isHeld())
                wl.release();
            running = false;
            status = "Микрофон выключен";
            stopSelf();
        }
    }
}
