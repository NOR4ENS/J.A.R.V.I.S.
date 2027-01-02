package local.jarvis.app;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.text.InputFilter;
import android.view.*;
import android.widget.*;
import java.util.*;

public class Main extends Activity {
    static final int BG = 0xff07111b, PANEL = 0xff101f2d, INK = 0xffeff8ff, MINT = 0xff71f4d4,
        SUB = 0xff9cb3c6, EDGE = 0xff223746, ERROR = 0xffffa59f, SKY = 0xff84caff;
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    SharedPreferences p;
    final Handler h = new Handler(Looper.getMainLooper());
    Dashboard screen;
    Updates updates;
    private final Runnable showUpdates = () -> screen.showUpdates();
    private final SharedPreferences.OnSharedPreferenceChangeListener catalogChanged = (prefs, key) -> {
        if ("catalog".equals(key) && this.visible) screen.summaries();
    };
    String picked = "";
    TextView picker, removeSound;
    private AlertDialog activeDialog;
    private java.util.function.Supplier<Bundle> scenarioState;

    int dp(int x) {
        return Math.round(x * getResources().getDisplayMetrics().density);
    }

    LinearLayout col() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    GradientDrawable bg(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    Drawable surface(int color, int radius, int edge) {
        GradientDrawable fill = bg(color, radius);
        if (edge != 0) fill.setStroke(Math.max(1, dp(1)), edge);
        return new RippleDrawable(ColorStateList.valueOf(0x2c89cfe4), fill, bg(Color.WHITE, radius));
    }

    TextView line(LinearLayout l, String s, int size, int color, int padding) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setPadding(0, dp(padding), 0, dp(padding));
        t.setLineSpacing(dp(2), 1);
        l.addView(t, -1, -2);
        return t;
    }

    void space(View v, int top) {
        ((LinearLayout.LayoutParams)v.getLayoutParams()).topMargin = dp(top);
    }

    TextView btn(LinearLayout l, String s, View.OnClickListener listener) {
        TextView v = line(l, s, 15, INK, 0);
        v.setBackground(surface(PANEL, 15, EDGE));
        v.setMinHeight(dp(50));
        v.setPadding(dp(12), dp(13), dp(12), dp(13));
        v.setOnClickListener(listener);
        v.setFocusable(true);
        v.setTypeface(MEDIUM);
        v.setGravity(Gravity.CENTER);
        space(v, 10);
        return v;
    }

    TextView primary(LinearLayout l, String s, View.OnClickListener listener) {
        TextView v = btn(l, s, listener);
        v.setBackground(surface(MINT, 15, 0));
        v.setTextColor(BG);
        v.setTextSize(16);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    TextView danger(LinearLayout l, String s, View.OnClickListener listener) {
        TextView v = btn(l, s, listener);
        v.setTextColor(ERROR);
        v.setBackground(surface(0xff281e28, 15, 0xff4e303b));
        return v;
    }

    void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    String pcReport = "";
    Intelligence editor;
    final Runnable syncTick = new Runnable() {
        public void run() {
            if (!visible) return;
            if (linked() && !connecting && editor == null) ProfileSync.start(Main.this, ProfileSync.AUTO, null);
            screen.summaries();
            h.postDelayed(this, 8000);
        }
    };

    void syncOptions() {
        CloudPrefs vault = new CloudPrefs(this);
        LinearLayout l = inner();
        line(l, "В Jarvis PC откройте «Интеллект», выберите этот телефон и сохраните настройки. "
            + "Профиль включает адрес, модель, ключ, уровень мышления и переключатель ИИ.", 14, SUB, 4);
        TextView state = line(l, vault.syncing() ? "Автообмен включён" : "Автообмен выключен", 16, MINT, 8);
        TextView info = line(l, ProfileSync.last, 14, INK, 3);
        line(l, "Выберите, какие сохранённые настройки оставить. Затем изменения будут передаваться в обе стороны, "
            + "пока открыто приложение или включён микрофон. Голос выбирается на этом телефоне.", 14, SUB, 4);
        AlertDialog d = dialog("Синхронизация API", l);
        TextView pull = primary(l, "Использовать настройки ПК", null);
        TextView push = btn(l, "Отправить настройки телефона", null);
        TextView now = btn(l, "Синхронизировать сейчас", null);
        TextView stop = danger(l, "Отключить синхронизацию", v -> {
            ProfileSync.stop(this);
            screen.summaries();
            d.dismiss();
            toast("Обмен отключён. Сохранённые копии остались на устройствах.");
        });
        now.setVisibility(vault.syncing() ? View.VISIBLE : View.GONE);
        stop.setVisibility(now.getVisibility());
        class Exchange {
            void run(int mode, ProfileSync.Deletion confirmed) {
                info.setText("Жду Jarvis PC…");
                pull.setEnabled(false); push.setEnabled(false); now.setEnabled(false);
                ProfileSync.start(Main.this, mode, confirmed, (message, deletion) -> {
                    if (isDestroyed() || isFinishing()) return;
                    screen.summaries();
                    if (!d.isShowing()) return;
                    state.setText(vault.syncing() ? "Автообмен включён" : "Автообмен выключен");
                    info.setText(message);
                    info.setTextColor(message.startsWith("Синхронизировано") ? MINT : ERROR);
                    pull.setEnabled(true); push.setEnabled(true); now.setEnabled(true);
                    now.setVisibility(vault.syncing() ? View.VISIBLE : View.GONE);
                    stop.setVisibility(now.getVisibility());
                    if (deletion != null)
                        new AlertDialog.Builder(Main.this)
                            .setTitle("Удалить профиль ИИ?")
                            .setMessage(deletion.getMessage() + " ИИ будет отключён на обоих устройствах.")
                            .setNegativeButton("Отмена", null)
                            .setPositiveButton("Удалить", (dialog, i) -> run(mode, deletion)).show();
                });
            }
        }
        Exchange exchange = new Exchange();
        View.OnClickListener confirm = v -> {
            if (!linked()) { info.setText("Сначала подключите компьютер на вкладке «ПК»."); return; }
            boolean receive = v == pull;
            new AlertDialog.Builder(this)
                .setTitle(receive ? "Заменить профиль на телефоне?" : "Заменить профиль на ПК?")
                .setMessage((receive ? "Получить настройки ИИ и ключ с ПК " : "Передать сохранённый профиль и API-ключ на ПК ")
                    + address() + " и включить автоматический обмен? Устройство сможет читать ключ и менять провайдера. "
                    + "При включённом ИИ вопросы будут отправляться выбранному провайдеру.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Разрешить", (dialog, i) -> exchange.run(receive ? ProfileSync.PULL : ProfileSync.PUSH, null))
                .show();
        };
        pull.setOnClickListener(confirm);
        push.setOnClickListener(confirm);
        now.setOnClickListener(v -> exchange.run(ProfileSync.AUTO, null));
    }

    final Runnable tick = new Runnable() {
        public void run() {
            screen.update();
            h.postDelayed(this, 400);
        }
    };

    public void onResume() {
        super.onResume();
        visible = true;
        p.registerOnSharedPreferenceChangeListener(catalogChanged);
        screen.resume();
        updates.subscribe(showUpdates);
        tick.run();
        syncTick.run();
        checkPC.run();
    }

    public void onPause() {
        visible = false;
        p.unregisterOnSharedPreferenceChangeListener(catalogChanged);
        updates.unsubscribe(showUpdates);
        if (editor != null) editor.mask();
        h.removeCallbacks(syncTick);
        h.removeCallbacks(checkPC);
        h.removeCallbacks(tick);
        super.onPause();
    }

    public void onCreate(Bundle b) {
        super.onCreate(b);
        p = getSharedPreferences("jarvis", 0);
        if (updates == null) updates = Updates.get(this);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        screen = new Dashboard(this);
        screen.attach(b);
        showComputer();
        Bundle draft = b == null ? null : b.getBundle("scenario");
        if (draft != null) edit(draft.getString("old", ""), draft.getString("preset"), draft);
    }

    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        screen.save(out);
        if (scenarioState != null && activeDialog != null && activeDialog.isShowing())
            out.putBundle("scenario", scenarioState.get());
    }

    public void onBackPressed() {
        if (!screen.back()) super.onBackPressed();
    }

    void downloadPage() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Updates.SITE)));
        } catch (ActivityNotFoundException | SecurityException e) {
            toast("Откройте в браузере " + Updates.SITE);
        }
    }

    void toggleMic() {
        if (Ear.running)
            stopService(new Intent(this, Ear.class));
        else
            startMic();
    }

    void previewVoice() {
        if (Ear.running) {
            toast("Сначала остановите микрофон");
            return;
        }
        new Thread(() -> {
            try {
                Ear.sound(this, p.getString("intro", "listen"), p.getBoolean("soft", false) ? .17f : 1f);
            } catch (Exception e) {
                runOnUiThread(() -> toast("Не удалось воспроизвести приветствие. Проверьте аудиофайл."));
            }
        }, "JarvisPreview").start();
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
        CheckBox dialogMode = toggle(l, "Продолжать диалог 10 секунд", p.getBoolean("followUp", true));
        line(l, "Отключите, если Джарвис отвечает на речь из видео.", 14, SUB, 3);
        CheckBox strict = toggle(l, "Строго распознавать «Джарвис»", p.getBoolean("strictWake", true));
        line(l, "Строгая проверка снижает число случайных ответов.", 14, SUB, 3);
        int t = p.getInt("threshold", 65);
        Spinner sp = choice(l, "Чувствительность микрофона",
            new String[] {"Высокая • издалека", "Обычная", "Низкая • шумная комната"},
            t == 65 ? 1 : t < 65 ? 0 : 2);
        AlertDialog d = dialog("Голос и микрофон", l);
        primary(l, "Сохранить", v -> {
            p.edit()
                .putBoolean("strictWake", strict.isChecked())
                .putBoolean("followUp", dialogMode.isChecked())
                .putInt("threshold", new int[] {22, 65, 180}[sp.getSelectedItemPosition()])
                .apply();
            Ear.changed = true;
            screen.summaries();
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
        screen.refresh();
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
        TextView name = line(l, label, 14, SUB, 0);
        space(name, 14);
        EditText e = new EditText(this);
        e.setId(View.generateViewId());
        name.setLabelFor(e.getId());
        e.setSingleLine();
        e.setTextSize(16);
        e.setTextColor(INK);
        e.setHintTextColor(0xff8ea7bb);
        e.setHighlightColor(0x5549e6c6);
        e.setText(val);
        e.setMinHeight(dp(50));
        StateListDrawable states = new StateListDrawable();
        GradientDrawable active = bg(0xff0c242e, 13);
        active.setStroke(dp(1), MINT);
        states.addState(new int[] {android.R.attr.state_focused}, active);
        GradientDrawable idle = bg(0xff0a1621, 13);
        idle.setStroke(dp(1), EDGE);
        states.addState(new int[] {}, idle);
        e.setBackground(states);
        e.setPadding(dp(13), dp(11), dp(13), dp(11));
        l.addView(e, -1, -2);
        space(e, 6);
        return e;
    }

    CheckBox toggle(LinearLayout l, String text, boolean checked) {
        CheckBox box = new CheckBox(this);
        box.setText(text);
        box.setTextSize(15);
        box.setTextColor(INK);
        box.setChecked(checked);
        box.setMinHeight(dp(48));
        box.setPadding(dp(8), dp(5), dp(4), dp(5));
        box.setButtonTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
            new int[]{MINT, SUB}));
        l.addView(box, -1, -2);
        return box;
    }

    Spinner choice(LinearLayout l, String label, String[] labels, int selected) {
        TextView name = label.isEmpty() ? null : line(l, label, 14, SUB, 0);
        if (name != null) space(name, 14);
        Spinner sp = new Spinner(this, Spinner.MODE_DROPDOWN);
        sp.setPadding(0, 0, 0, 0);
        sp.setId(View.generateViewId());
        if (name != null) name.setLabelFor(sp.getId());
        sp.setBackground(surface(PANEL, 13, EDGE));
        sp.setPopupBackgroundDrawable(bg(PANEL, 13));
        sp.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, labels) {
            private View item(int position, boolean menu) {
                TextView v = new TextView(Main.this);
                v.setText(getItem(position));
                v.setTextSize(15);
                v.setTextColor(menu && position == sp.getSelectedItemPosition() ? MINT : INK);
                v.setPadding(dp(13), dp(11), dp(13), dp(11));
                v.setGravity(Gravity.CENTER_VERTICAL);
                v.setMinHeight(dp(48));
                if (!menu) {
                    v.setCompoundDrawablePadding(dp(5));
                    v.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, new Glyph("down", SUB, dp(19)), null);
                }
                v.setLayoutParams(new AbsListView.LayoutParams(-1, -2));
                return v;
            }
            public View getView(int pos, View convert, ViewGroup parent) { return item(pos, false); }
            public View getDropDownView(int pos, View convert, ViewGroup parent) { return item(pos, true); }
        });
        sp.setSelection(Math.max(0, Math.min(selected, labels.length - 1)));
        l.addView(sp, -1, -2);
        sp.setMinimumHeight(dp(50));
        space(sp, 6);
        return sp;
    }

    LinearLayout inner() {
        LinearLayout l = col();
        l.setPadding(dp(20), dp(4), dp(20), dp(24));
        l.setFocusableInTouchMode(true);
        return l;
    }

    AlertDialog dialog(String name, LinearLayout content) {
        LinearLayout shell = col();
        shell.setBackground(bg(0xff0b1723, 24));
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(9), dp(9), dp(8));
        TextView title = line(header, name, 21, INK, 4);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        ImageButton close = new ImageButton(this);
        close.setContentDescription("Закрыть");
        close.setImageDrawable(new Glyph("close", SUB, dp(22)));
        close.setBackground(surface(Color.TRANSPARENT, 24, 0));
        header.addView(close, dp(48), dp(48));
        shell.addView(header, -1, -2);
        ScrollView body = new ScrollView(this);
        body.addView(content);
        shell.addView(body, new LinearLayout.LayoutParams(-1, -2, 1));
        AlertDialog d = new AlertDialog.Builder(this).setView(shell).create();
        close.setOnClickListener(v -> d.dismiss());
        Window window = d.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        window.setDimAmount(.72f);
        d.show();
        activeDialog = d;
        int width = Math.min(dp(520), getResources().getDisplayMetrics().widthPixels - dp(24));
        window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
        return d;
    }

    void scan() {
        if (checkSelfPermission("android.permission.CAMERA") != 0) {
            requestPermissions(new String[] {"android.permission.CAMERA"}, 12);
            return;
        }
        startActivityForResult(new Intent(this, Scan.class), 13);
    }

    volatile int operation;
    volatile boolean visible;
    boolean connecting, checking;
    String address() {
        return p.getString("ip", "");
    }
    boolean linked() {
        return p.contains("deviceToken");
    }
    void showComputer() {
        checking = false;
        screen.computer(null);
    }

    final Runnable checkPC = new Runnable() {
        public void run() {
            h.removeCallbacks(this);
            if (!visible || connecting || checking || !linked())
                return;
            checking = true;
            final String ip = address();
            int id = operation;
            new Thread(() -> {
                Link.Report report = Link.diagnose(ip, CloudPrefs.device(p));
                runOnUiThread(() -> {
                    if (id != operation) return;
                    checking = false;
                    if (!visible || connecting || !linked())
                        return;
                    pcReport = report.detail;
                    screen.computer(report.state);
                    if (report.state == Link.Connection.ONLINE) AppCatalog.refresh(p);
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
        String ip = qr == null ? address() : qr[1], master = qr == null ? "" : qr[4];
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
                    if (!phoneId.equals(p.getString("deviceId", ""))) ProfileSync.stop(this);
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
                    : Link.explain(e) + (master.length() == 20 && e instanceof java.net.SocketTimeoutException
                        ? "\nПриглашение могло истечь. Покажите новый QR-код и повторите сканирование." : "");
                runOnUiThread(() -> {
                    if (id == operation) {
                        wait.dismiss();
                        new AlertDialog.Builder(this).setTitle("Не удалось подключиться")
                            .setMessage(error).setPositiveButton("Закрыть", null).show();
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
        if (activeDialog != null && activeDialog.isShowing()) activeDialog.dismiss();
        super.onDestroy();
    }

    LinkedHashMap<String, String> catalog() {
        return Commands.catalog(p.getString("catalog", ""));
    }

    String appName(String s) {
        Map<String, String> apps = catalog();
        String id = Commands.target(p.getString("app/" + s, Commands.app(s)), apps);
        return apps.getOrDefault(id, "обновите список с ПК");
    }

    void programs() {
        LinearLayout l = inner();
        line(l,
            "Скажите «Открой Блендер» или «Закрой Блендер». Подойдёт и другое название из списка. "
                + "Закрытие нужно подтвердить. Чтобы добавить свою фразу, нажмите на программу.\n\n"
                + "Автопоиск включается в Jarvis PC в разделе «Система → Разрешённые программы».",
            15, SUB, 4);
        if (catalog().isEmpty())
            line(l, "Подключите Jarvis PC и загрузите список разрешённых программ.", 14, MINT, 3);
        AlertDialog d = dialog("Программы на ПК", l);
        btn(l, "Обновить список с ПК", v -> {
            d.dismiss();
            sync(null);
        });
        for (Map.Entry<String, String> item : catalog().entrySet())
            btn(l, item.getValue(), v -> {
                d.dismiss();
                edit("", item.getKey());
            }).setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, new Glyph("plus", MINT, dp(19)), null);
    }

    void forget() {
        new AlertDialog.Builder(this)
            .setTitle("Забыть компьютер?")
            .setMessage("Этот телефон забудет ключ и список программ. Сценарии и настройки ИИ останутся. На "
                        + "ПК отзовите доступ отдельно.")
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Забыть",
                (d, i) -> {
                    ProfileSync.stop(this);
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
                 key = field(l, "Временный код привязки", "");
        key.setHint(linked() ? "Уже привязан • оставьте пустым" : "20 знаков из окна ПК");
        key.setInputType(129);
        key.setSaveEnabled(false);
        key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        TextView showPair = btn(l, "Показать код", null);
        showPair.setOnClickListener(v -> {
            boolean mask = key.getTransformationMethod() == null;
            key.setTransformationMethod(mask ? android.text.method.PasswordTransformationMethod.getInstance() : null);
            key.setSelection(key.length());
            showPair.setText(mask ? "Показать код" : "Скрыть код");
        });
        AlertDialog d = dialog("Связь с ПК", l);
        d.setOnDismissListener(ignored -> key.setText(""));
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        primary(l, "Сохранить", v -> {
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
            danger(l, "Забыть компьютер", v -> {
                d.dismiss();
                forget();
            });
    }

    void edit(String old) {
        edit(old, null);
    }

    void addPhrase(String query) {
        Bundle initial = new Bundle();
        initial.putString("phrase", query);
        edit("", null, initial);
    }

    void edit(String old, String preselected) {
        edit(old, preselected, new Bundle());
    }

    private void edit(String old, String preselected, Bundle draft) {
        LinearLayout l = inner();
        EditText phrase = field(l, "Фраза • русские слова без пунктуации", "");
        phrase.setFilters(new InputFilter[]{new InputFilter.LengthFilter(160)});
        phrase.setText(old.isEmpty() ? draft.getString("phrase", "") : old);
        phrase.setSelection(phrase.length());
        if (!old.isEmpty())
            phrase.setEnabled(false);
        if (preselected != null) {
            phrase.setHint("Например, открой игру");
            line(l,
                "После «Джарвис» скажите именно эту фразу. Название программы произносить не обязательно.",
                14, MINT, 6);
        }
        int initialAction = preselected != null ? Commands.OPEN : Ear.actions(p).getOrDefault(old, 6);
        Spinner sp = choice(l, "Действие", Ear.labels, draft.getInt("action", initialAction));
        LinkedHashMap<String, String> available = catalog();
        List<String> ids = new ArrayList<>(available.keySet());
        List<String> names = new ArrayList<>(available.values());
        ids.add(0, "");
        names.add(0, "Выберите программу");
        String existing = preselected != null ? preselected : p.getString("app/" + old, Commands.app(old));
        Spinner apps = choice(l, "", names.toArray(new String[0]),
            Math.max(0, ids.indexOf(Commands.target(draft.getString("app", existing), available))));
        apps.setContentDescription("Программа на ПК");
        apps.setVisibility(Commands.program(sp.getSelectedItemPosition()) ? View.VISIBLE : View.GONE);
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> parent, View v, int index, long row) {
                apps.setVisibility(Commands.program(index) ? View.VISIBLE : View.GONE);
            }
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        picked = draft.getString("sound", p.getString("sound/" + old, ""));
        CheckBox quiet = toggle(l, "Сначала включить тихий режим",
            draft.getBoolean("quiet", p.getBoolean("quiet/" + old, false)));
        CheckBox clock = toggle(l, "Перед действием назвать время",
            draft.getBoolean("clock", p.getBoolean("clock/" + old, false)));
        picker = btn(l, picked.isEmpty() ? "Добавить свой звук" : "Заменить звук", v -> {
            Intent f = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                           .setType("audio/*")
                           .addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(f, 7);
        });
        removeSound = btn(l, "Убрать звук", v -> {
            picked = "";
            picker.setText("Добавить свой звук");
            v.setVisibility(View.GONE);
        });
        removeSound.setVisibility(picked.isEmpty() ? View.GONE : View.VISIBLE);
        line(l,
            "Выберите файл до 30 секунд. Для часов и выключения звук сыграет в конце, для остальных "
                + "действий заменит ответ. Для закрытия окна и выключения ПК скажите «Подтверждаю». Для своих фраз "
                + "используйте слова из словаря Vosk.",
            13, SUB, 8);
        AlertDialog d = dialog("Сценарий", l);
        // Restore this editor even when Android rebuilds the activity while the file picker is open.
        scenarioState = () -> {
            Bundle state = new Bundle();
            state.putString("old", old);
            state.putString("preset", preselected);
            state.putString("phrase", phrase.getText().toString());
            state.putInt("action", sp.getSelectedItemPosition());
            state.putString("app", ids.get(Math.max(0, apps.getSelectedItemPosition())));
            state.putBoolean("quiet", quiet.isChecked());
            state.putBoolean("clock", clock.isChecked());
            state.putString("sound", picked);
            return state;
        };
        d.setOnDismissListener(closed -> {
            if (activeDialog == d) {
                scenarioState = null;
                picker = removeSound = null;
                picked = "";
            }
        });
        primary(l, "Сохранить", v -> {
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
            if (Commands.program(a) && apps.getSelectedItemPosition() < 1) {
                toast("Выберите программу из списка");
                return;
            }
            if (a == Commands.CLOSE && ids.get(apps.getSelectedItemPosition()).matches("browser|files")) {
                toast("Закрытие браузера и Проводника недоступно");
                return;
            }
            if (Router.conflictingAction(s, a)) {
                toast("Проверьте, что действие совпадает с фразой");
                return;
            }
            if (Commands.cancel(s) || PcAction.end(s)) {
                toast("Слова отмены зарезервированы");
                return;
            }
            SharedPreferences.Editor ed = p.edit().putInt("cmd/" + s, a);
            if (Commands.program(a))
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
            screen.refresh(old.isEmpty() ? s : null);
            d.dismiss();
        });
        if (!old.isEmpty())
            danger(l, Arrays.asList(Ear.defaults).contains(old) ? "Вернуть исходное действие" : "Удалить фразу",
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
                removeSound.setVisibility(View.VISIBLE);
            } catch (Exception e) {
                toast("Выберите локальный файл через «Файлы»");
            }
        }
    }
}
