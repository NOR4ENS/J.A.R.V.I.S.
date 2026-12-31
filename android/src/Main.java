package local.jarvis.app;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
public class Main extends Activity {
    static final int BG = 0xff08111b, PANEL = 0xff132331, INK = 0xffeef7ff, MINT = 0xff66eed0,
                     SUB = 0xffa3b9c9;
    SharedPreferences p;
    LinearLayout box, commands;
    TextView state, info, button;
    Handler h = new Handler(Looper.getMainLooper());
    String picked = "";
    TextView picker;
    int dp(int x) {
        return Math.round(x * getResources().getDisplayMetrics().density);
    }

    LinearLayout col() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    GradientDrawable bg(int color, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        return g;
    }

    TextView line(LinearLayout l, String s, int size, int color, int padding) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setPadding(0, dp(padding), 0, dp(padding));
        t.setLineSpacing(dp(2), 1);
        l.addView(t, -1, -2);
        return t;
    }

    TextView btn(LinearLayout l, String s, View.OnClickListener c) {
        TextView v = line(l, s, 16, MINT, 0);
        v.setBackground(bg(PANEL, 16));
        v.setPadding(dp(16), dp(15), dp(16), dp(15));
        v.setOnClickListener(c);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setGravity(Gravity.CENTER);
        ((LinearLayout.LayoutParams) v.getLayoutParams()).topMargin = dp(9);
        return v;
    }

    void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    void title(String t) {
        TextView v = line(box, t, 21, INK, 0);
        v.setPadding(0, dp(24), 0, dp(5));
        v.setTypeface(Typeface.DEFAULT_BOLD);
    }

    class Orb extends View {
        Paint pen = new Paint(1);
        Orb() {
            super(Main.this);
        }
        protected void onDraw(Canvas c) {
            float x = getWidth() / 2f, y = getHeight() / 2f, r = dp(65);
            float a = Ear.running ? (float) Math.sin(SystemClock.uptimeMillis() * .003) : 0;
            pen.setShader(new RadialGradient(
                x, y, r * 1.34f, Ear.running ? 0x4666eed0 : 0x2837bce5, BG, Shader.TileMode.CLAMP));
            pen.setStyle(Paint.Style.FILL);
            c.drawCircle(x, y, r * 1.34f, pen);
            pen.setShader(null);
            pen.setStyle(Paint.Style.STROKE);
            for (int j = 0; j < 60; j++) {
                pen.setStrokeWidth(dp(1));
                pen.setColor(j % 5 == 0 ? MINT : 0xff305064);
                c.drawLine(x, y - r, x, y - r + dp(j % 5 == 0 ? 6 : 3), pen);
                c.rotate(6, x, y);
            }
            pen.setColor(Ear.running ? MINT : SUB);
            pen.setStrokeWidth(dp(2));
            c.drawCircle(x, y, r * .8f + a * dp(2), pen);
            pen.setStrokeWidth(dp(4));
            pen.setStrokeCap(Paint.Cap.ROUND);
            for (int j = -3; j <= 3; j++) {
                float len = dp(new int[] {28, 15, 21, 7}[Math.abs(j)]) * (1 + a * .16f);
                c.drawLine(x + j * dp(9), y - len, x + j * dp(9), y + len, pen);
            }
            if (Ear.running)
                postInvalidateDelayed(65);
        }
    }

    Orb orb;
    final Runnable tick = new Runnable() {
        public void run() {
            boolean on = Ear.running;
            String s = Ear.status;
            if (!state.getText().toString().equals(s)) {
                state.setText(s);
                orb.invalidate();
            }
            info.setText(Ear.last + (p.getBoolean("soft", false) ? "\nТихий режим включён" : ""));
            button.setText(on ? "Остановить микрофон" : "Включить микрофон");
            button.setBackground(bg(on ? 0xff233c4b : MINT, 17));
            button.setTextColor(on ? INK : BG);
            h.postDelayed(this, 500);
        }
    };
    public void onResume() {
        super.onResume();
        tick.run();
        visible = true;
        checkPC.run();
    }

    public void onPause() {
        visible = false;
        h.removeCallbacks(checkPC);
        h.removeCallbacks(tick);
        super.onPause();
    }

    public void onCreate(Bundle b) {
        super.onCreate(b);
        p = getSharedPreferences("jarvis", 0);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        box = col();
        box.setPadding(dp(21), dp(20), dp(21), dp(38));
        scroll.addView(box);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((v, i) -> {
            v.setPadding(0, i.getSystemWindowInsetTop(), 0, i.getSystemWindowInsetBottom());
            return i;
        });
        TextView brand = line(box, "J.A.R.V.I.S.  /  0.4", 18, MINT, 5);
        brand.setTypeface(Typeface.MONOSPACE);
        brand.setGravity(Gravity.CENTER);
        orb = new Orb();
        box.addView(orb, -1, dp(162));
        state = line(box, "", 24, INK, 2);
        state.setGravity(Gravity.CENTER);
        state.setTypeface(Typeface.DEFAULT_BOLD);
        info = line(box, "", 14, SUB, 7);
        info.setGravity(Gravity.CENTER);
        button = btn(box, "Включить микрофон", v -> {
            if (Ear.running)
                stopService(new Intent(this, Ear.class));
            else
                startMic();
        });
        btn(box, "▶   Послушать голос", v -> {
            if (Ear.running) {
                toast("Сначала остановите микрофон");
                return;
            }
            new Thread(() -> {
                try {
                    Ear.sound(this, p.getString("intro", "listen"), p.getBoolean("soft", false) ? .17f : 1f);
                } catch (Exception e) {
                    runOnUiThread(() -> toast(e.toString()));
                }
            }).start();
        });
        btn(box, "Голос и чувствительность", v -> voiceOptions());
        line(box,
            "Пока микрофон включён, телефон слушает в фоне и ищет «Джарвис» локально. Аудио не сохраняется и "
            + "не отправляется. Остановить можно здесь или в уведомлении.",
            14, SUB, 6);
        btn(box, "Интеллект  •  Keyruo", v -> new Intelligence(this, p).show());
        line(box,
            "ИИ по желанию. Ключ хранится на телефоне. При включённом ИИ в облако уходит текст незнакомого "
            + "запроса и контекст диалога.",
            14, SUB, 6);
        title("Компьютер");
        computer = line(box, "", 15, MINT, 7);
        showComputer();
        computer.setOnClickListener(v -> {
            if (linked())
                checkPC.run();
            else if (!p.getString("key", "").isEmpty())
                sync(null);
            else
                scan();
        });
        btn(box, "Отправить Wake-on-LAN", v -> testWake());
        btn(box, "Подключить по QR-коду", v -> scan());
        btn(box, "Настроить связь с ПК", v -> settings());
        btn(box, "Программы на ПК", v -> programs());
        line(box, "В команде «Какой мой комп» можно выбрать свой аудиофайл с описанием ПК.", 14, SUB, 6);
        title("Голосовые команды");
        line(box,
            "После «Слушаю, сэр» попробуйте «проводник», «диск си», «загрузки» или «найди на Ютубе факты о "
            + "лифтах». Продолжайте в течение 10 секунд. «Отбой» завершает разговор. Нажмите на фразу для "
            + "настройки.",
            14, SUB, 5);
        btn(box, "＋   Добавить фразу", v -> edit(""));
        commands = col();
        box.addView(commands);
        refresh();
        line(box,
            "После перезагрузки включите "
                + "микрофон вручную. На MIUI разрешите работу без ограничений батареи.",
            14, SUB, 18);
    }

    void voiceOptions() {
        LinearLayout l = inner();
        line(l, "Громкость зависит от звука мультимедиа. Тихий режим снижает только громкость Джарвиса.", 15,
            SUB, 8);
        btn(l, "Заменить «Слушаю, сэр»",
            v
            -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                                          .setType("audio/*")
                                          .addCategory(Intent.CATEGORY_OPENABLE),
                9));
        btn(l, "Вернуть встроенный голос", v -> {
            p.edit().remove("intro").apply();
            toast("Встроенный голос восстановлен");
        });
        btn(l, "Уведомление на экране блокировки", v -> {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName()));
            } catch (Exception e) {
                toast("Откройте уведомления Jarvis в настройках телефона");
            }
        });
        CheckBox dialogMode = new CheckBox(this);
        dialogMode.setText("Продолжать диалог 10 секунд");
        dialogMode.setChecked(p.getBoolean("followUp", true));
        l.addView(dialogMode);
        line(l,
            "Если мешает речь из видео, отключите продолжение диалога. Тогда перед следующей командой нужно "
            + "снова сказать «Джарвис».",
            14, SUB, 3);
        CheckBox strict = new CheckBox(this);
        strict.setText("Строго распознавать «Джарвис»");
        strict.setChecked(p.getBoolean("strictWake", true));
        l.addView(strict);
        line(l,
            "Строгая проверка снижает число случайных ответов. Если не слышит издалека, сначала повысьте "
                + "чувствительность.",
            14, SUB, 3);
        line(l, "Чувствительность микрофона", 16, INK, 14);
        Spinner sp = new Spinner(this);
        sp.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item,
            new String[] {"Высокая • издалека", "Обычная", "Низкая • шумная комната"}));
        l.addView(sp, -1, dp(50));
        int t = p.getInt("threshold", 65);
        sp.setSelection(t == 65 ? 1 : t < 65 ? 0 : 2);
        AlertDialog d = dialog("Голос и микрофон", l);
        btn(l, "Сохранить", v -> {
            p.edit()
                .putBoolean("strictWake", strict.isChecked())
                .putBoolean("followUp", dialogMode.isChecked())
                .putInt("threshold", new int[] {22, 65, 180}[sp.getSelectedItemPosition()])
                .apply();
            Ear.changed = true;
            d.dismiss();
        });
    }

    void startMic() {
        if (checkSelfPermission("android.permission.RECORD_AUDIO") != 0) {
            requestPermissions(Build.VERSION.SDK_INT >= 33 ? new String[] {"android.permission.RECORD_AUDIO",
                                                                 "android.permission.POST_NOTIFICATIONS"}
                                                           : new String[] {"android.permission.RECORD_AUDIO"},
                1);
            return;
        }
        startForegroundService(new Intent(this, Ear.class));
    }

    public void onRequestPermissionsResult(int request, String[] perms, int[] results) {
        super.onRequestPermissionsResult(request, perms, results);
        if (request == 12) {
            if (checkSelfPermission("android.permission.CAMERA") == 0)
                scan();
            else
                toast("Камера нужна для QR-кода. Можно ввести ключ вручную.");
            return;
        }
        if (request == 1
            && checkSelfPermission("android.permission.RECORD_AUDIO") == PackageManager.PERMISSION_GRANTED)
            startMic();
        else
            toast("Разрешите доступ к микрофону в настройках приложения");
    }

    void refresh() {
        commands.removeAllViews();
        for (Map.Entry<String, Integer> e : Ear.actions(p).entrySet()) {
            String s = e.getKey();
            LinearLayout row = col();
            row.setBackground(bg(PANEL, 16));
            row.setPadding(dp(16), dp(10), dp(12), dp(10));
            line(row, "«" + s.substring(0, 1).toUpperCase() + s.substring(1) + "»", 17, INK, 2);
            line(row,
                Ear.labels[e.getValue()] + (e.getValue() == 9 ? "  •  " + appName(s) : "")
                    + (p.contains("sound/" + s) ? "   •   свой звук" : ""),
                13, SUB, 4);
            row.setOnClickListener(v -> edit(s));
            commands.addView(row, -1, -2);
            ((LinearLayout.LayoutParams) row.getLayoutParams()).topMargin = dp(8);
        }
    }

    void testWake() {
        if (p.getString("mac", "").isEmpty()) {
            toast("Сначала настройте Wake-on-LAN или подключите ПК по QR-коду");
            settings();
            return;
        }
        new Thread(() -> {
            String msg;
            try {
                Link.wake(p.getString("mac", ""), p.getString("bc", ""));
                msg = "Пакет отправлен. Проверьте, включился ли ПК.";
            } catch (Exception e) {
                msg = "Нет ответа. Проверьте сеть и параметры ПК.";
            }
            String result = msg;
            runOnUiThread(() -> toast(result));
        }).start();
    }

    EditText field(LinearLayout l, String label, String val) {
        line(l, label, 14, SUB, 3);
        EditText e = new EditText(this);
        e.setSingleLine();
        e.setText(val);
        e.setTextSize(16);
        l.addView(e);
        return e;
    }

    LinearLayout inner() {
        LinearLayout l = col();
        l.setPadding(dp(21), dp(12), dp(21), dp(12));
        return l;
    }

    AlertDialog dialog(String name, LinearLayout l) {
        ScrollView sc = new ScrollView(this);
        sc.addView(l);
        AlertDialog d = new AlertDialog.Builder(this)
                            .setTitle(name)
                            .setView(sc)
                            .setNegativeButton("Закрыть", null)
                            .create();
        d.show();
        return d;
    }

    void scan() {
        if (checkSelfPermission("android.permission.CAMERA") != 0) {
            requestPermissions(new String[] {"android.permission.CAMERA"}, 12);
            return;
        }
        startActivityForResult(new Intent(this, Scan.class), 13);
    }

    TextView computer;
    volatile int operation;
    volatile boolean visible;
    boolean connecting;
    String address() {
        return p.getString("ip", "");
    }
    boolean linked() {
        return p.contains("deviceToken");
    }
    void showComputer() {
        if (computer == null)
            return;
        String ip = address();
        computer.setText(linked()
                ? "ПК сохранён  ·  " + ip + "\nКод телефона  ·  " + p.getString("deviceId", "")
                : p.getString("key", "").length() == 20
                ? "ПК  ·  " + ip + "\nНажмите здесь, чтобы подтвердить телефон после обновления."
                : "Подключите ПК и телефон к одной домашней сети.");
    }
    final Runnable checkPC = new Runnable() {
        public void run() {
            h.removeCallbacks(this);
            if (!visible || connecting || !linked())
                return;
            final String ip = address();
            int id = operation;
            new Thread(() -> {
                boolean ok = false;
                try {
                    ok = Link.contact(ip, CloudPrefs.device(p), false);
                } catch (Exception ignored) {
                }
                final String feedback = ok ? "ПК на связи  ·  " : "ПК сохранён, нет ответа  ·  ";
                runOnUiThread(() -> {
                    if (!visible || id != operation || connecting || !linked())
                        return;
                    computer.setText(feedback + ip + "\nКод телефона  ·  " + p.getString("deviceId", ""));
                    h.removeCallbacks(this);
                    h.postDelayed(this, 30000);
                });
            }, "JarvisPing").start();
        }
    };
    void acceptCode(String data) {
        try {
            String[] parts = Link.pair(data);
            new AlertDialog.Builder(this)
                .setTitle("Подключить Jarvis PC?")
                .setMessage("IP компьютера  ·  " + parts[1]
                    + "\nСверьте код на экране ПК. После подтверждения связь сохранится."
                    + (linked() ? "\nПри смене ПК прежняя привязка на телефоне будет заменена." : ""))
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Подключить", (d, i) -> sync(parts))
                .show();
        } catch (Exception e) {
            toast("Проверьте QR-код и версию приложения на ПК");
        }
    }
    void sync(String[] qr) {
        if (connecting)
            return;
        String ip = qr == null ? address() : qr[1], master = qr == null ? p.getString("key", "") : qr[4];
        if (master.length() != 20 && !linked()) {
            toast("Сначала подключите Jarvis PC");
            return;
        }
        int id = ++operation;
        connecting = true;
        h.removeCallbacks(checkPC);
        LinearLayout body = inner();
        TextView code = line(body, "Проверяю связь…", 20, MINT, 6);
        TextView detail = line(body, "Оставьте это окно открытым.", 15, INK, 6);
        AlertDialog wait = dialog("Подключение к ПК", body);
        wait.setOnDismissListener(d -> {
            if (operation == id) {
                operation++;
                connecting = false;
                showComputer();
                if (visible)
                    checkPC.run();
            }
        });
        new Thread(() -> {
            try {
                String secret = "", deviceId = p.getString("deviceId", ""), data = null;
                if (linked()) {
                    try {
                        secret = CloudPrefs.device(p);
                        data = Link.request(ip, secret, "LIST");
                    } catch (Exception e) {
                        if (master.length() != 20)
                            throw e;
                    }
                }
                if (data == null) {
                    secret = "";
                    Link.Enrollment en = new Link.Enrollment(Build.MODEL);
                    deviceId = en.code;
                    runOnUiThread(() -> {
                        if (id == operation) {
                            code.setText("Код  ·  " + en.code);
                            detail.setText("Сравните с кодом на ПК и нажмите там «Доверять этому телефону». "
                                           + "На подтверждение есть 90 секунд.");
                        }
                    });
                    long deadline = SystemClock.elapsedRealtime() + 92000;
                    int failures = 0;
                    while (id == operation && SystemClock.elapsedRealtime() < deadline) {
                        String reply;
                        try {
                            reply = en.poll(ip, master);
                            failures = 0;
                        } catch (java.net.SocketTimeoutException e) {
                            if (++failures >= 3)
                                throw e;
                            continue;
                        }
                        if (reply.length() == 64) {
                            secret = reply;
                            break;
                        }
                        if (reply.equals("DENIED"))
                            throw new PairError("ПК отклонил запрос или время истекло.");
                        if (reply.equals("FULL"))
                            throw new PairError(
                                "На ПК уже 16 телефонов. Удалите ненужный в списке доверенных.");
                        if (reply.equals("BUSY"))
                            throw new PairError("ПК ждёт подтверждения другого телефона.");
                        if (!reply.equals("WAIT"))
                            throw new PairError("Запрос истёк. Подключитесь заново.");
                        Thread.sleep(850);
                    }
                    if (id != operation)
                        return;
                    if (secret.length() != 64)
                        throw new PairError("Время истекло. Повторите подключение.");
                    for (int i = 0; i < 3; i++) {
                        try {
                            data = Link.request(ip, secret, "LIST");
                            break;
                        } catch (java.net.SocketTimeoutException e) {
                            if (i == 2)
                                throw e;
                        }
                    }
                }
                if (data == null)
                    throw new PairError("Не удалось обновить список программ.");
                final String encoded = CloudPrefs.sealDevice(secret), apps = data, phoneId = deviceId;
                runOnUiThread(() -> {
                    if (id != operation || isDestroyed() || isFinishing())
                        return;
                    SharedPreferences.Editor ed = p.edit()
                                                      .putString("ip", ip)
                                                      .putString("deviceToken", encoded)
                                                      .putString("deviceId", phoneId)
                                                      .remove("key")
                                                      .putString("catalog", apps);
                    if (qr != null)
                        ed.putString("bc", qr[2]).putString("mac", qr[3]);
                    boolean saved = ed.commit();
                    wait.dismiss();
                    refresh();
                    if (!saved) {
                        toast("Не удалось записать настройки телефона");
                        return;
                    }
                    toast(qr != null ? "Компьютер сохранён" : "Связь подтверждена. Список обновлён");
                    programs();
                });
            } catch (Exception e) {
                String error = e instanceof PairError
                    ? e.getMessage()
                    : "Нет подтверждения. Проверьте Wi-Fi, часы и версию 0.4 на ПК. Если доступ отозван, "
                      + "повторите привязку по QR-коду.";
                runOnUiThread(() -> {
                    if (id == operation) {
                        wait.dismiss();
                        toast(error);
                    }
                });
            }
        }, "JarvisPair").start();
    }
    static class PairError extends Exception {
        PairError(String message) {
            super(message);
        }
    }
    protected void onDestroy() {
        operation++;
        h.removeCallbacks(checkPC);
        super.onDestroy();
    }

    LinkedHashMap<String, String> catalog() {
        LinkedHashMap<String, String> apps = new LinkedHashMap<>();
        for (String entry : p.getString("catalog", "").split(";")) {
            int bar = entry.indexOf('|');
            if (bar > 0 && entry.substring(0, bar).matches("[a-z0-9]{1,16}"))
                apps.put(entry.substring(0, bar), entry.substring(bar + 1));
        }
        return apps;
    }

    String appName(String s) {
        String label = catalog().get(p.getString("app/" + s, Commands.app(s)));
        return label == null ? "недоступно" : label;
    }

    void programs() {
        LinearLayout l = inner();
        line(l,
            "В Jarvis PC нажмите «Программы для запуска», чтобы добавить или убрать программу. Здесь "
                + "обновите список, выберите программу и напишите, например, «открой игру».",
            15, SUB, 4);
        if (catalog().isEmpty())
            line(l, "Подключите Jarvis PC и загрузите список разрешённых программ.", 14, MINT, 3);
        AlertDialog d = dialog("Программы на ПК", l);
        btn(l, "Обновить список с ПК", v -> {
            d.dismiss();
            sync(null);
        });
        for (Map.Entry<String, String> item : catalog().entrySet())
            btn(l, item.getValue() + "   ＋", v -> {
                d.dismiss();
                edit("", item.getKey());
            });
    }

    void forget() {
        new AlertDialog.Builder(this)
            .setTitle("Забыть компьютер?")
            .setMessage("Этот телефон забудет ключ и список программ. Сценарии и настройки ИИ останутся. На "
                        + "ПК отзовите доступ отдельно.")
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Забыть",
                (d, i) -> {
                    p.edit()
                        .remove("ip")
                        .remove("deviceId")
                        .remove("deviceToken")
                        .remove("mac")
                        .remove("bc")
                        .remove("key")
                        .remove("catalog")
                        .apply();
                    refresh();
                    operation++;
                    showComputer();
                    toast("Данные подключения удалены. На ПК можно отозвать доступ в списке телефонов.");
                })
            .show();
    }

    void settings() {
        LinearLayout l = inner();
        EditText mac = field(l, "MAC сетевой карты", p.getString("mac", "")),
                 bc = field(l, "Широковещательный адрес", p.getString("bc", "")),
                 ip = field(l, "Локальный IP компьютера", p.getString("ip", "")),
                 key = field(l, "Постоянный ключ ПК", p.getString("key", ""));
        key.setHint(linked() ? "Уже привязан • оставьте пустым" : "20 знаков из окна ПК");
        key.setInputType(129);
        key.setSaveEnabled(false);
        key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        AlertDialog d = dialog("Связь с ПК", l);
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        btn(l, "Сохранить", v -> {
            try {
                String m = mac.getText().toString().trim(), b = bc.getText().toString().trim(),
                       i = ip.getText().toString().trim(),
                       k = key.getText().toString().replace(" ", "").replace("-", "").toUpperCase(
                           Locale.ROOT);
                if (!k.isEmpty()) {
                    Link.local(i);
                    if (!k.matches("[A-F0-9]{20}"))
                        throw new Exception();
                }
                if (!b.isEmpty() || !m.isEmpty() || (k.isEmpty() && !linked())) {
                    Link.local(b);
                    Link.magic(m);
                }
                if (!i.isEmpty())
                    Link.local(i);
                if (!k.isEmpty() || linked()) {
                    Link.local(i);
                    d.dismiss();
                    sync(new String[] {"", i, b, m, k});
                    return;
                }
                p.edit().putString("ip", i).putString("bc", b).putString("mac", m).remove("key").apply();
                refresh();
                showComputer();
                d.dismiss();
                toast("Wake-on-LAN настроен");
            } catch (Exception e) {
                toast("Проверьте адреса и ключ из 20 символов");
            }
        });
        line(l,
            "Для включения ПК нужны MAC и широковещательный адрес. Для команд укажите IP компьютера. Если IP "
            + "изменился, введите новый адрес. Сохранённый ключ подставится автоматически.",
            13, SUB, 10);
        if (p.contains("ip") || linked())
            btn(l, "Забыть компьютер", v -> {
                d.dismiss();
                forget();
            });
    }

    void edit(String old) {
        edit(old, null);
    }

    void edit(String old, String preselected) {
        LinearLayout l = inner();
        EditText phrase = field(l, "Фраза • русские слова без пунктуации", old);
        if (!old.isEmpty())
            phrase.setEnabled(false);
        if (preselected != null) {
            phrase.setHint("Например, открой игру");
            line(l,
                "После «Джарвис» скажите именно эту фразу. Название программы произносить не обязательно.",
                14, MINT, 6);
        }
        Spinner sp = new Spinner(this);
        sp.setAdapter(
            new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, Ear.labels));
        l.addView(sp, -1, dp(58));
        sp.setSelection(preselected != null ? 9 : old.isEmpty() ? 6 : Ear.actions(p).get(old));
        LinkedHashMap<String, String> available = catalog();
        List<String> ids = new ArrayList<>(available.keySet());
        List<String> names = new ArrayList<>(available.values());
        ids.add(0, "");
        names.add(0, "Выберите программу");
        Spinner apps = new Spinner(this);
        apps.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, names));
        l.addView(apps, -1, dp(52));
        String existing = preselected != null ? preselected : p.getString("app/" + old, Commands.app(old));
        apps.setSelection(Math.max(0, ids.indexOf(existing)));
        apps.setVisibility(sp.getSelectedItemPosition() == 9 ? View.VISIBLE : View.GONE);
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> parent, View v, int index, long row) {
                apps.setVisibility(index == 9 ? View.VISIBLE : View.GONE);
            }
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        picked = p.getString("sound/" + old, "");
        CheckBox quiet = new CheckBox(this), clock = new CheckBox(this);
        quiet.setText("Сначала включить тихий режим");
        clock.setText("Перед действием назвать время");
        quiet.setChecked(p.getBoolean("quiet/" + old, false));
        clock.setChecked(p.getBoolean("clock/" + old, false));
        l.addView(quiet);
        l.addView(clock);
        picker = btn(l, picked.isEmpty() ? "Добавить свой звук" : "Заменить звук", v -> {
            Intent f = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                           .setType("audio/*")
                           .addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(f, 7);
        });
        btn(l, "Убрать звук", v -> {
            picked = "";
            picker.setText("Добавить свой звук");
        });
        line(l,
            "Выберите файл до 30 секунд. Для часов и выключения звук сыграет в конце, для остальных "
                + "действий заменит ответ. Выключение требует отдельного подтверждения. Для своих фраз "
                + "используйте слова из словаря Vosk.",
            13, SUB, 8);
        AlertDialog d = dialog("Сценарий", l);
        btn(l, "Сохранить", v -> {
            String s = Ear.norm(phrase.getText().toString());
            int a = sp.getSelectedItemPosition();
            if (s.length() < 2 || s.length() > 80 || s.equals("джарвис") || s.equals("подтверждаю")
                || s.equals("отмена") || (a == 7 && picked.isEmpty())) {
                toast("Проверьте фразу и выбранный звук");
                return;
            }
            if (old.isEmpty() && Ear.actions(p).containsKey(s)) {
                toast("Такая фраза уже есть");
                return;
            }
            if (a == 9 && apps.getSelectedItemPosition() < 1) {
                toast("Выберите программу из списка");
                return;
            }
            if (Commands.cancel(s) || PcAction.end(s)) {
                toast("Слова отмены зарезервированы");
                return;
            }
            SharedPreferences.Editor ed = p.edit().putInt("cmd/" + s, a);
            if (a == 9)
                ed.putString("app/" + s, ids.get(apps.getSelectedItemPosition()));
            else
                ed.remove("app/" + s);
            if (!picked.isEmpty())
                ed.putString("sound/" + s, picked);
            else
                ed.remove("sound/" + s);
            ed.putBoolean("quiet/" + s, quiet.isChecked())
                .putBoolean("clock/" + s, clock.isChecked())
                .apply();
            Ear.changed = true;
            refresh();
            d.dismiss();
        });
        if (!old.isEmpty())
            btn(l, Arrays.asList(Ear.defaults).contains(old) ? "Вернуть исходное действие" : "Удалить фразу",
                v -> {
                    p.edit()
                        .remove("cmd/" + old)
                        .remove("app/" + old)
                        .remove("sound/" + old)
                        .remove("quiet/" + old)
                        .remove("clock/" + old)
                        .apply();
                    Ear.changed = true;
                    refresh();
                    d.dismiss();
                });
    }

    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req == 13 && result == RESULT_OK && data != null) {
            acceptCode(data.getStringExtra("pair"));
            return;
        }
        if (req == 9 && result == RESULT_OK && data != null && data.getData() != null) {
            try {
                getContentResolver().takePersistableUriPermission(
                    data.getData(), Intent.FLAG_GRANT_READ_URI_PERMISSION);
                p.edit().putString("intro", data.getData().toString()).apply();
                toast("Приветствие заменено");
            } catch (Exception e) {
                toast("Не удалось открыть файл");
            }
        }
        if (req == 7 && result == RESULT_OK && data != null && data.getData() != null && picker != null) {
            try {
                getContentResolver().takePersistableUriPermission(
                    data.getData(), Intent.FLAG_GRANT_READ_URI_PERMISSION);
                picked = data.getData().toString();
                picker.setText("Файл выбран");
            } catch (Exception e) {
                toast("Выберите локальный файл через «Файлы»");
            }
        }
    }
}
