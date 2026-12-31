package local.jarvis.app;
import android.app.*;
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
    static volatile String status = "Микрофон выключен", last = "Скажите «Джарвис» и дождитесь ответа";
    static final String[] labels = {"Включить ПК", "Тихий режим • переключить", "Назвать время",
        "Выключить ПК с подтверждением", "Приветствие и запуск ПК", "Ответить «Как дела?»",
        "Ответить «Выполняю, сэр»", "Только мой звук", "Пожелать спокойной ночи и выключить ПК",
        "Открыть программу на ПК", "Назвать характеристики ПК"};
    static final String[] defaults = Commands.KEYS;
    static String norm(String s) {
        return Commands.norm(s);
    }

    static Map<String, Integer> actions(SharedPreferences p) {
        Map<String, Integer> map = new LinkedHashMap<>();
        int[] a = Commands.ACTIONS;
        for (int i = 0; i < a.length; i++) map.put(defaults[i], a[i]);
        for (String k : p.getAll().keySet())
            if (k.startsWith("cmd/"))
                map.put(k.substring(4), p.getInt(k, 6));
        return map;
    }

    static String supported(Model model, String s) {
        try {
            com.sun.jna.Function find =
                com.sun.jna.NativeLibrary.getInstance("vosk").getFunction("vosk_model_find_word");
            for (String w : s.split(" "))
                if (find.invokeInt(new Object[] {model.getPointer(), w}) < 0)
                    return w;
        } catch (LinkageError | RuntimeException err) {
            return "";
        }
        return "";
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
        status = "Загрузка русского словаря…";
        worker = new Thread(this::runAudio, "JarvisAudio");
        worker.start();
        return START_NOT_STICKY;
    }

    public void onDestroy() {
        done = true;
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
            long until =
                SystemClock.elapsedRealtime() + (length > 0 ? Math.min(30000, length + 550) : 30000);
            while ((!(c instanceof Ear) || !((Ear) c).done) && SystemClock.elapsedRealtime() < until) {
                if (played.await(40, java.util.concurrent.TimeUnit.MILLISECONDS))
                    break;
            }
        } finally {
            mp.release();
        }
    }

    void say(String name) throws Exception {
        if (!done)
            sound(this, name, p.getBoolean("soft", false) ? .17f : 1f);
    }

    void execute(int action, String phrase) throws Exception {
        String custom = p.getString("sound/" + phrase, "");
        if (p.getBoolean("quiet/" + phrase, false) && action != 1)
            p.edit().putBoolean("soft", true).apply();
        if (p.getBoolean("clock/" + phrase, false) && action != 2)
            clock();
        if (done)
            return;
        if (action == 9) {
            String key = p.getString("key", "");
            if (key.length() != 20) {
                say("pair");
                return;
            }
            String app = p.getString("app/" + phrase, Commands.app(phrase));
            if (!app.matches("[a-z0-9]{1,16}")) {
                say("missing");
                return;
            }
            String reply;
            try {
                reply = Link.request(p.getString("ip", ""), key, "OPEN:" + app);
            } catch (Exception e) {
                last = "Нет ответа от Jarvis PC";
                say("offline");
                return;
            }
            if (!"OK".equals(reply)) {
                last = "Проверьте список программ на ПК";
                say("missing");
                return;
            }
            last = "Запрошен запуск программы на ПК";
            if (custom.isEmpty())
                say("ok");
        } else if (action == 10) {
            last = "Описание ПК • свой звук в карточке команды";
            if (custom.isEmpty())
                say("specs");
        } else if (action == 3 || action == 8) {
            if (p.getString("key", "").length() != 20) {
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
                sent = Link.contact(p.getString("ip", ""), p.getString("key", ""), true);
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
    String hear(Recognizer rec, int mode) throws Exception {
        if (done)
            return "";
        rec.reset();
        status = mode == 0 ? "Жду «Джарвис»" : mode == 1 ? "Слушаю команду…" : "Скажите «подтверждаю»";
        long threshold = p.getInt("threshold", 65);
        long until = SystemClock.elapsedRealtime() + 8000;
        short[] audio = new short[1280];
        short[][] prev = new short[4][1280];
        int pos = 0, count = 0, tail = 0;
        mic.startRecording();
        try {
            while (!done && (mode == 0 || SystemClock.elapsedRealtime() < until)) {
                if (changed)
                    return "";
                int n = mic.read(audio, 0, audio.length);
                if (n <= 0)
                    throw new IOException("Микрофон занят");
                if (mode == 0) {
                    long sum = 0;
                    for (int k = 0; k < n; k++) sum += (long) audio[k] * audio[k];
                    if (sum > n * threshold * threshold) {
                        if (tail == 0) {
                            for (int j = count; j > 0; j--)
                                rec.acceptWaveForm(prev[(pos + 4 - j) % 4], 1280);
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
                            if (mode == 2 && value.equals("подтверждаю") && conf >= .84 && duration >= .32)
                                return value;
                        }
                        if (mode == 2)
                            return "отмена";
                        continue;
                    }
                    return value;
                }
            }
            if (mode == 1 && !done && !changed)
                return new JSONObject(rec.getFinalResult()).optString("text").trim();
            return "";
        } finally {
            mic.stop();
        }
    }

    void runAudio() {
        PowerManager.WakeLock wl =
            getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:audio");
        try {
            wl.acquire();
            try (Model model = load(); Recognizer wake = new Recognizer(model, 16000,
                                           new JSONArray(Arrays.asList(Commands.WAKE)).toString());
                Recognizer yes = new Recognizer(
                    model, 16000, new JSONArray(Arrays.asList(Commands.CONFIRM)).toString())) {
                wake.setWords(true);
                yes.setWords(true);
                confirm = yes;
                int size = AudioRecord.getMinBufferSize(16000, 16, 2);
                mic = new AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, 16, 2, Math.max(32000, size * 3));
                if (mic.getState() != AudioRecord.STATE_INITIALIZED)
                    throw new IOException("Микрофон недоступен");
                while (!done) {
                    changed = false;
                    Map<String, Integer> map = actions(p);
                    for (String key : new ArrayList<>(map.keySet())) {
                        String missing = supported(model, key);
                        if (!missing.isEmpty()) {
                            map.remove(key);
                            last = "Нет в словаре • «" + missing + "». Замените фразу.";
                        }
                    }
                    JSONArray grammar = new JSONArray(Commands.grammar(map.keySet()));
                    try (Recognizer command = new Recognizer(model, 16000, grammar.toString())) {
                        while (!done && !changed) {
                            if (hear(wake, 0).isEmpty() || done)
                                continue;
                            status = "Слушаю, сэр";
                            try {
                                say(p.getString("intro", "listen"));
                            } catch (Exception err) {
                                say("listen");
                            }
                            for (int attempt = 0; attempt < 2 && !changed && !done; attempt++) {
                                String heard = hear(command, 1);
                                if (done || changed)
                                    break;
                                last = heard.isEmpty() ? "Команда не прозвучала" : heard;
                                if (heard.isEmpty() || Commands.cancel(heard)) {
                                    if (!heard.isEmpty())
                                        last = "Команда отменена";
                                    break;
                                }
                                String phrase = Commands.match(heard, map.keySet());
                                Integer action = phrase == null ? null : map.get(phrase);
                                if (action != null) {
                                    status = "Обработка команды…";
                                    execute(action, phrase);
                                    break;
                                }
                                if (attempt == 0) {
                                    status = "Повторите, пожалуйста";
                                    say("no");
                                } else
                                    last = "Не разобрал команду. Скажите «Джарвис» ещё раз.";
                            }
                            Thread.sleep(180);
                        }
                    }
                }
            }
        } catch (Throwable e) {
            last = "Ошибка • " + e.getClass().getSimpleName() + "  " + e.getMessage();
        } finally {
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
