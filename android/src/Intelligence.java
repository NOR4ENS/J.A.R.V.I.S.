package local.jarvis.app;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;

final class Intelligence {
    private final Main ui;
    private final SharedPreferences prefs;
    private final CloudPrefs vault;
    private AlertDialog dialog;
    private TextView status, save, test, clear, destination, more;
    private TextView addressIssue, modelIssue, keyIssue;
    private LinearLayout advanced, keyGroup, effortGroup;
    private EditText key, address, model;
    private CheckBox enabled, spoken, exact, pcVoice;
    private volatile boolean cancelled;
    private Spinner level, format, auth;
    private String displayedScope, originalStamp;
    private int displayedLevel = -1;
    private TextView reveal, list, preview;
    private boolean revealing, loaded, updatingKey;
    private final Runnable hide = this::mask;
    private final Set<String> verified = new HashSet<>();
    private AlertDialog catalog;
    private android.speech.tts.TextToSpeech sample;
    private void previewSpeech() {
        if (Ear.running) {
            showMessage(status, "Остановите микрофон перед пробой голоса.", Main.SUB);
            return;
        }
        if (pcVoice.isChecked() && spoken.isChecked()) {
            preview.setEnabled(false);
            showMessage(status, "Синтез на ПК может занять несколько секунд…", Main.SUB);
            new Thread(() -> {
                boolean played = false;
                try { played = LiveSpeech.play(ui, prefs, "Сэр, я готов озвучивать ответы на ваши вопросы.", () -> cancelled); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                final boolean success = played;
                ui.h.post(() -> {
                    if (cancelled || !dialog.isShowing()) return;
                    preview.setEnabled(true);
                    showMessage(status, success ? "Проба завершена" :
                        "Проверьте синхронизацию API и модуль Voice Tools в разделе «Голос» на ПК.",
                        success ? Main.MINT : Main.ERROR);
                });
            }, "JarvisVoicePreview").start();
            return;
        }
        if (sample != null) sample.shutdown();
        preview.setEnabled(false);
        sample = new android.speech.tts.TextToSpeech(ui, code -> ui.h.post(() -> {
            if (sample == null || !dialog.isShowing()) return;
            preview.setEnabled(true);
            if (code != android.speech.tts.TextToSpeech.SUCCESS || !Ear.selectVoice(sample)
                || sample.speak("Сэр, я готов озвучивать ответы на ваши вопросы.",
                    android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "preview") != android.speech.tts.TextToSpeech.SUCCESS)
                showMessage(status, "В настройках синтеза речи Android скачайте русский голос для работы без интернета.", Main.ERROR);
        }));
    }

    void mask() {
        ui.h.removeCallbacks(hide);
        revealing = false;
        key.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
        reveal.setText("Показать ключ");
        if (loaded) { loaded = false; displayKey(""); }
    }

    private void displayKey(String value) {
        updatingKey = true;
        try { key.setText(value); }
        finally { updatingKey = false; }
    }

    private void toggleKey() {
        if (revealing) { mask(); return; }
        if (key.length() == 0) {
            try {
                Provider p = Provider.create(Provider.FORMATS[format.getSelectedItemPosition()],
                    address.getText().toString(), model.getText().toString(),
                    Provider.AUTH[auth.getSelectedItemPosition()], exact.isChecked());
                String saved = vault.load(p);
                if (saved.isEmpty()) throw new IllegalStateException();
                displayKey(saved);
                loaded = true;
            } catch (Exception e) {
                showMessage(keyIssue, "Для этого адреса нет доступного ключа.", Main.ERROR);
                return;
            }
        }
        revealing = true;
        key.setTransformationMethod(null);
        key.setSelection(key.length());
        reveal.setText("Скрыть ключ");
        ui.h.postDelayed(hide, 30000);
    }

    private static final String[] FORMAT_LABELS = {"Chat Completions", "Responses", "Anthropic Messages",
        "Gemini generateContent"};
    private static final String[] AUTH_LABELS = {"Автоматически", "Bearer", "x-api-key", "api-key",
        "x-goog-api-key", "Без ключа"};
    private static final String[] LEVEL_LABELS = {"Автоматически", "low · быстрый", "medium · обычный",
        "high · подробный", "xhigh · глубокий", "По умолчанию провайдера"};

    Intelligence(Main ui, SharedPreferences prefs) {
        this.ui = ui;
        this.prefs = prefs;
        vault = new CloudPrefs(ui);
    }

    private int index(String[] values, String value) {
        for (int i = 0; i < values.length; i++)
            if (values[i].equals(value)) return i;
        return 0;
    }

    private LinearLayout group(LinearLayout parent) {
        LinearLayout section = ui.col();
        parent.addView(section, -1, -2);
        return section;
    }

    private TextView message(LinearLayout parent) {
        TextView label = ui.line(parent, "", 14, Main.ERROR, 5);
        label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        label.setVisibility(View.GONE);
        return label;
    }

    private void showMessage(TextView label, String text, int color) {
        label.setTextColor(color);
        label.setText(text);
        label.setVisibility(View.VISIBLE);
        // Keep the field and its validation message together, even above the keyboard.
        label.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            public boolean onPreDraw() {
                label.getViewTreeObserver().removeOnPreDrawListener(this);
                if (label.isShown()) {
                    int above = label == status ? ui.dp(4) : ui.dp(82);
                    label.requestRectangleOnScreen(new Rect(0, -above, label.getWidth(),
                        label.getHeight() + ui.dp(8)), false);
                }
                return true;
            }
        });
    }

    private void clearMessages() {
        for (TextView label : new TextView[] {status, addressIssue, modelIssue, keyIssue})
            label.setVisibility(View.GONE);
    }

    private void expand(boolean open) {
        advanced.setVisibility(open ? View.VISIBLE : View.GONE);
        more.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null,
            new Glyph(open ? "up" : "down", Main.MINT, ui.dp(20)), null);
        more.setContentDescription(open ? "Скрыть дополнительные настройки"
                                        : "Показать дополнительные настройки");
    }

    void show() {
        ui.editor = this;
        originalStamp = vault.stamp();
        LinearLayout l = ui.inner();
        Provider current = null;
        try { current = vault.provider(); } catch (Exception ignored) { }
        String oldFormat = current == null ? Provider.CHAT : current.format;
        String oldUrl = current == null ? "" : current.url;
        String oldModel = current == null ? "" : current.model;
        String oldAuth = current == null ? Provider.AUTO : current.authSetting;
        boolean oldExact = current != null && current.exact;

        enabled = ui.toggle(l, "Обрабатывать свободные запросы", current != null && vault.enabled());
        ui.line(l, "При включённом ИИ провайдер получает текст вопроса и до восьми последних реплик. "
            + "Укажите доверенный адрес.", 13, Main.SUB, 4);
        format = ui.choice(l, "Формат API", FORMAT_LABELS, index(Provider.FORMATS, oldFormat));
        address = ui.field(l, "Адрес API", oldUrl);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        address.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        addressIssue = message(l);
        model = ui.field(l, "Модель", oldModel);
        model.setHint("ID модели у провайдера");
        model.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        modelIssue = message(l);
        auth = ui.choice(l, "Авторизация", AUTH_LABELS, index(Provider.AUTH, oldAuth));
        keyGroup = group(l);
        key = ui.field(keyGroup, "API-ключ", "");
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        key.setSaveEnabled(false);
        key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        key.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_ACTION_DONE);
        reveal = ui.btn(keyGroup, "Показать ключ", v -> toggleKey());
        keyIssue = message(keyGroup);
        if (vault.has())
            ui.line(keyGroup, current == null
                ? "Старый ключ доступен только с прежними настройками Keyruo."
                : "Можно менять модель без повторного ввода ключа на том же API.", 13, Main.SUB, 4);

        list = ui.btn(l, "Загрузить модели", v -> run(LIST));
        ui.line(l, "GET /models покажет каталог провайдера. Проверка выбранной модели выполняется отдельно.", 13, Main.SUB, 5);
        spoken = ui.toggle(l, "Озвучивать ответы ИИ", prefs.getBoolean(CloudPrefs.SPEAK, true));
        pcVoice = ui.toggle(l, "Голос Джарвиса с ПК", prefs.getBoolean(LiveSpeech.USE_PC, false));
        pcVoice.setEnabled(spoken.isChecked());
        preview = ui.btn(l, "Проверить голос", v -> previewSpeech());
        preview.setVisibility(spoken.isChecked() ? View.VISIBLE : View.GONE);
        spoken.setOnCheckedChangeListener((v, on) -> {
            pcVoice.setEnabled(on);
            preview.setVisibility(on ? View.VISIBLE : View.GONE);
        });
        ui.line(l, "Быстрый вариант — офлайн-голос Android. С Voice Tools текст ответа передаётся на ваш ПК для синтеза. При недоступности ПК используется голос телефона.", 13, Main.SUB, 4);

        more = ui.btn(l, "Дополнительно", v -> expand(advanced.getVisibility() != View.VISIBLE));
        more.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        advanced = group(l);
        exact = ui.toggle(advanced, "Точный URL метода", oldExact);
        ui.line(advanced, "Использовать адрес целиком, без автоматического добавления пути.",
            13, Main.SUB, 3);
        effortGroup = group(advanced);
        level = ui.choice(effortGroup, "Уровень мышления", LEVEL_LABELS, index(Brain.LEVELS, vault.effort()));
        expand(false);

        destination = ui.line(l, "", 13, Main.INK, 8);
        destination.setTextDirection(View.TEXT_DIRECTION_LTR);
        ui.line(l, "Проверка отправит запрос без истории. Провайдер может списать плату.",
            13, Main.SUB, 7);
        status = message(l);
        test = ui.btn(l, "Проверить подключение", v -> run(TEST));
        save = ui.primary(l, "Сохранить", v -> run(SAVE));
        clear = ui.danger(l, "Удалить ключ", v -> new AlertDialog.Builder(ui)
            .setTitle("Удалить ключ?")
            .setMessage("ИИ отключится. Адрес API и модель останутся на телефоне."
                + (vault.syncing() ? " При следующем обмене ключ удалится и на ПК." : ""))
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Удалить", (d, i) -> run(CLEAR)).show());
        clear.setVisibility(vault.has() ? View.VISIBLE : View.GONE);
        AdapterView.OnItemSelectedListener selection = new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> view, View item, int position, long id) {
                updateFields();
            }
            public void onNothingSelected(AdapterView<?> view) {}
        };
        format.setOnItemSelectedListener(selection);
        auth.setOnItemSelectedListener(selection);
        level.setOnItemSelectedListener(selection);
        exact.setOnCheckedChangeListener((v, checked) -> updateFields());
        TextWatcher edits = new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) {
                if (updatingKey) return;
                if (s == key.getText()) { loaded = false; verified.clear(); clearMessages(); }
                else updateFields();
            }
        };
        address.addTextChangedListener(edits);
        model.addTextChangedListener(edits);
        key.addTextChangedListener(edits);
        updateFields();
        dialog = ui.dialog("Интеллект", l);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setOnDismissListener(d -> {
            cancelled = true;
            if (catalog != null) catalog.dismiss();
            mask(); key.setText("");
            if (ui.editor == this) ui.editor = null;
            if (sample != null) { sample.stop(); sample.shutdown(); sample = null; }
        });
    }

    private void updateFields() {
        if (format.getSelectedItemPosition() < 0 || auth.getSelectedItemPosition() < 0)
            return;
        String type = Provider.FORMATS[format.getSelectedItemPosition()];
        String method = Provider.AUTH[auth.getSelectedItemPosition()];
        boolean needsKey = !Provider.NONE.equals(method);
        keyGroup.setVisibility(needsKey ? View.VISIBLE : View.GONE);
        model.setImeOptions(needsKey ? EditorInfo.IME_ACTION_NEXT : EditorInfo.IME_ACTION_DONE);
        effortGroup.setVisibility(Provider.supportsEffort(type) ? View.VISIBLE : View.GONE);
        address.setHint(Provider.GEMINI.equals(type) ? "https://example.org/v1beta" : "https://example.org/v1");
        Provider target = null;
        try {
            target = Provider.create(type, address.getText().toString(), model.getText().toString(),
                method, exact.isChecked());
        } catch (Brain.Failure ignored) {
            // Partial input is expected. Show the specific validation error on Test or Save.
        }
        // No model in this fingerprint. A provider or authorization change
        // clears even an unsaved key before another HTTP destination can use it.
        String scope = type + "\n" + method + "\n" + address.getText().toString().trim() + "\n" + exact.isChecked();
        if (displayedLevel != level.getSelectedItemPosition()) verified.clear();
        displayedLevel = level.getSelectedItemPosition();
        if (displayedScope != null && !displayedScope.equals(scope)) {
            mask();
            key.setText("");
            verified.clear();
        }
        displayedScope = scope;
        key.setHint(vault.matches(target) ? "Ключ сохранён" : "Ключ без префикса");
        destination.setText(target == null ? "" : "Адрес запроса  ·  "
            + AUTH_LABELS[index(Provider.AUTH, target.auth)] + "\n" + target.endpoint);
        destination.setVisibility(target == null ? View.GONE : View.VISIBLE);
        clearMessages();
    }

    private void busy(boolean b) {
        for (View v : new View[] {test, save, clear, key, address, model, level, format, auth, exact,
            enabled, spoken, more, reveal, list, preview}) v.setEnabled(!b);
        pcVoice.setEnabled(!b && spoken.isChecked());
        if (!b) updateFields();
    }

    private static final int TEST = 1, SAVE = 2, CLEAR = 3, LIST = 4;

    private void run(int mode) {
        clearMessages();
        String input = key.getText().toString().trim();
        String selectedFormat = Provider.FORMATS[format.getSelectedItemPosition()];
        String selectedAuth = Provider.AUTH[auth.getSelectedItemPosition()];
        String effort = Brain.LEVELS[level.getSelectedItemPosition()];
        boolean use = enabled.isChecked(), read = spoken.isChecked(), exactUrl = exact.isChecked();
        Provider provider = null;
        String addressText = address.getText().toString().trim(), modelText = model.getText().toString().trim();
        boolean blankProvider = addressText.isEmpty() && modelText.isEmpty();
        if (mode != CLEAR && (!blankProvider || !input.isEmpty() || use || mode == TEST || mode == LIST)) {
            if (addressText.isEmpty()) {
                address.requestFocus();
                showMessage(addressIssue, "Введите HTTPS-адрес провайдера.", Main.ERROR);
                return;
            }
            if (mode != LIST && modelText.isEmpty()) {
                model.requestFocus();
                showMessage(modelIssue, "Введите ID модели из кабинета провайдера.", Main.ERROR);
                return;
            }
            try {
                provider = mode == LIST ? Provider.forList(selectedFormat, addressText, selectedAuth, exactUrl)
                    : Provider.create(selectedFormat, addressText, modelText, selectedAuth, exactUrl);
            } catch (Brain.Failure e) {
                // Some errors involve multiple fields, e.g. a format and URL mismatch.
                showMessage(status, e.getMessage(), Main.ERROR);
                return;
            }
        }
        String authKey = selectedAuth.equals(Provider.NONE) ? "" : input;
        if (mode != CLEAR && !authKey.isEmpty() && !Brain.validKey(authKey)) {
            key.requestFocus();
            showMessage(keyIssue, "Вставьте ключ без пробелов и префикса.", Main.ERROR);
            return;
        }
        if (mode != CLEAR && !Provider.NONE.equals(selectedAuth) && (mode == TEST || mode == LIST || use)
            && authKey.isEmpty() && !vault.matches(provider)) {
            key.requestFocus();
            showMessage(keyIssue, vault.has() ? "Настройки изменились. Введите ключ заново."
                : "Введите API-ключ или выберите «Без ключа».", Main.ERROR);
            return;
        }
        final Provider chosen = provider;
        if (mode == SAVE && vault.has() && !vault.matches(chosen)) {
            new AlertDialog.Builder(ui)
                .setMessage("Сохранить новые настройки и удалить прежний ключ с телефона?"
                    + (vault.syncing() ? " Изменение передастся и на ПК." : ""))
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", (d, i) -> submit(mode, chosen, authKey, effort, use, read))
                .show();
            return;
        }
        submit(mode, chosen, authKey, effort, use, read);
    }

    private void submit(int mode, Provider chosen, String authKey, String effort, boolean use, boolean read) {
        ui.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(key.getWindowToken(), 0);
        busy(true);
        mask();
        final boolean remoteSpeech = pcVoice.isChecked();
        if (mode == LIST) list.setText("Загружаю…");
        if (mode == TEST) test.setText("Проверяю…");
        showMessage(status, mode == TEST || mode == LIST ? "Жду ответ провайдера…"
            : mode == CLEAR ? "Удаляю ключ…" : "Сохраняю…", Main.SUB);
        new Thread(() -> {
            String feedback;
            boolean ok = false;
            List<String> ids = null;
            try {
                if (mode == LIST) {
                    ids = Brain.models(chosen, authKey.isEmpty() ? vault.load(chosen) : authKey);
                    feedback = "В каталоге моделей · " + ids.size();
                } else if (mode == TEST) {
                    String supplied = authKey.isEmpty() ? vault.load(chosen) : authKey;
                    Brain.Result reply = Brain.request(chosen, supplied, effort,
                        "Скажи только «На связи».", Collections.emptyList(), false);
                    feedback = "Модель проверена · " + reply.elapsedMs + " мс";
                    if (read) feedback += " · Озвучка включится после сохранения.";
                } else {
                    synchronized (CloudPrefs.class) {
                        if (!originalStamp.equals(vault.stamp()))
                            throw new Brain.Failure("Профиль изменился на ПК. Откройте настройки заново.");
                        if (mode == SAVE) {
                            vault.save(chosen, authKey, use, effort);
                            prefs.edit().putBoolean(CloudPrefs.SPEAK, read).putBoolean(LiveSpeech.USE_PC, remoteSpeech).apply();
                            feedback = use ? "ИИ включён" : "Локальный режим";
                        } else {
                            vault.clear();
                            feedback = "Ключ удалён";
                        }
                        Ear.changed = true;
                        ProfileSync.start(ui, ProfileSync.AUTO, msg -> {
                            if (!ui.isDestroyed()) ui.screen.summaries();
                        });
                    }
                }
                ok = true;
            } catch (Brain.Failure e) { feedback = e.getMessage(); }
            catch (java.io.IOException e) { feedback = "Не удалось завершить запрос. Проверьте подключение."; }
            catch (Exception e) { feedback = "Не удалось сохранить настройки. Проверьте поля и ключ."; }
            final List<String> choices = ids;
            final String result = feedback;
            final boolean success = ok;
            ui.runOnUiThread(() -> {
                if (ui.isDestroyed() || ui.isFinishing()) return;
                if (success && mode != TEST && mode != LIST) ui.screen.summaries();
                if (!dialog.isShowing()) return;
                busy(false);
                list.setText("Загрузить модели");
                test.setText("Проверить подключение");
                if (mode == TEST) {
                    if (success) verified.add(chosen.model);
                    else verified.remove(chosen.model);
                }
                if (success && choices != null) { choose(choices); return; }
                if (success && mode != TEST && mode != LIST) {
                    ui.toast(result);
                    dialog.dismiss();
                } else {
                    showMessage(status, result, success ? Main.MINT : Main.ERROR);
                }
            });
        }, "JarvisSettings").start();
    }

    void choose(List<String> ids) {
        LinearLayout box = ui.inner();
        EditText filter = ui.field(box, "Поиск по ID", "");
        filter.setHint("Часть названия");
        CheckBox tested = ui.toggle(box, "Только проверенные в этом окне", false);
        tested.setVisibility(verified.isEmpty() ? View.GONE : View.VISIBLE);
        TextView count = ui.line(box, "", 13, Main.SUB, 6);
        ListView rows = new ListView(ui);
        box.addView(rows, -1, Math.min(ui.dp(330), ui.getResources().getDisplayMetrics().heightPixels / 3));
        List<String> matches = new ArrayList<>();
        Runnable render = () -> {
            String query = filter.getText().toString().toLowerCase(Locale.ROOT).trim();
            matches.clear();
            List<String> names = new ArrayList<>();
            for (String id : ids) if ((!tested.isChecked() || verified.contains(id))
                && id.toLowerCase(Locale.ROOT).contains(query)) {
                matches.add(id);
                names.add((verified.contains(id) ? "✓  " : "") + id);
            }
            count.setText(names.isEmpty() ? "Ничего не найдено. Измените запрос." :
                "Найдено · " + names.size() + (verified.isEmpty() ? "" : "     ✓ Проверены в этом окне"));
            rows.setAdapter(new ArrayAdapter<String>(ui, android.R.layout.simple_list_item_1, names) {
                public View getView(int index, View old, ViewGroup parent) {
                    TextView t = (TextView)super.getView(index, old, parent);
                    t.setTextColor(Main.INK);
                    t.setTextSize(15);
                    t.setSingleLine(false);
                    return t;
                }
            });
        };
        render.run();
        tested.setOnCheckedChangeListener((v, on) -> render.run());
        filter.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence v, int a, int b, int c) {}
            public void onTextChanged(CharSequence v, int a, int b, int c) {}
            public void afterTextChanged(Editable v) { render.run(); }
        });
        AlertDialog picker = new AlertDialog.Builder(ui).setTitle("Модели провайдера").setView(box)
            .setNegativeButton("Закрыть", null).create();
        picker.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        picker.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        rows.setOnItemClickListener((p, v, i, id) -> {
            String name = matches.get(i);
            model.setText(name);
            model.setSelection(name.length());
            if (exact.isChecked() && Provider.GEMINI.equals(Provider.FORMATS[format.getSelectedItemPosition()])) {
                String uri = address.getText().toString().replaceFirst("/models/[^/]+:generateContent", "/models/" + name + ":generateContent");
                displayedScope = null; // same Gemini base, only the validated ID changed
                address.setText(uri);
            }
            picker.dismiss();
            showMessage(status, "Выбрана " + name + ". Нажмите «Проверить подключение».", Main.MINT);
        });
        picker.setOnDismissListener(d -> { if (catalog == picker) catalog = null; });
        catalog = picker;
        picker.show();
    }
}
