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
    private CheckBox enabled, spoken, exact;
    private Spinner level, format, auth;
    private String displayedScope;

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
        keyIssue = message(keyGroup);
        if (vault.has())
            ui.line(keyGroup, current == null
                ? "Старый ключ доступен только с прежними настройками Keyruo."
                : "При смене адреса, модели, формата или авторизации введите ключ заново.", 13, Main.SUB, 4);

        more = ui.btn(l, "Дополнительно", v -> expand(advanced.getVisibility() != View.VISIBLE));
        more.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        advanced = group(l);
        exact = ui.toggle(advanced, "Точный URL метода", oldExact);
        ui.line(advanced, "Использовать адрес целиком, без автоматического добавления пути.",
            13, Main.SUB, 3);
        effortGroup = group(advanced);
        level = ui.choice(effortGroup, "Уровень мышления", LEVEL_LABELS, index(Brain.LEVELS, vault.effort()));
        spoken = ui.toggle(advanced, "Читать ответы ИИ голосом Android",
            prefs.getBoolean(CloudPrefs.SPEAK, false));
        ui.line(advanced, "Для озвучки установите русский голос, работающий без интернета.", 13, Main.SUB, 4);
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
            .setMessage("ИИ отключится. Адрес API и модель останутся на телефоне.")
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
                if (s == key.getText()) clearMessages();
                else updateFields();
            }
        };
        address.addTextChangedListener(edits);
        model.addTextChangedListener(edits);
        key.addTextChangedListener(edits);
        updateFields();
        dialog = ui.dialog("Интеллект", l);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setOnDismissListener(d -> key.setText(""));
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
        String scope = target == null ? null : target.scope;
        // Do not carry a pasted but unsaved key over to another destination after a test.
        if ((!needsKey || displayedScope != null && !displayedScope.equals(scope)) && key.length() > 0)
            key.setText("");
        displayedScope = scope;
        key.setHint(vault.matches(target) ? "Ключ сохранён" : "Ключ без префикса");
        destination.setText(target == null ? "" : "Адрес запроса  ·  "
            + AUTH_LABELS[index(Provider.AUTH, target.auth)] + "\n" + target.endpoint);
        destination.setVisibility(target == null ? View.GONE : View.VISIBLE);
        clearMessages();
    }

    private void busy(boolean b) {
        for (View v : new View[] {test, save, clear, key, address, model, level, format, auth, exact,
            enabled, spoken, more}) v.setEnabled(!b);
        if (!b) updateFields();
    }

    private static final int TEST = 1, SAVE = 2, CLEAR = 3;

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
        if (mode != CLEAR && (!blankProvider || !input.isEmpty() || use || mode == TEST)) {
            if (addressText.isEmpty()) {
                address.requestFocus();
                showMessage(addressIssue, "Введите HTTPS-адрес провайдера.", Main.ERROR);
                return;
            }
            if (modelText.isEmpty()) {
                model.requestFocus();
                showMessage(modelIssue, "Введите ID модели из кабинета провайдера.", Main.ERROR);
                return;
            }
            try {
                provider = Provider.create(selectedFormat, addressText, modelText, selectedAuth, exactUrl);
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
        if (mode != CLEAR && !Provider.NONE.equals(selectedAuth) && (mode == TEST || use)
            && authKey.isEmpty() && !vault.matches(provider)) {
            key.requestFocus();
            showMessage(keyIssue, vault.has() ? "Настройки изменились. Введите ключ заново."
                : "Введите API-ключ или выберите «Без ключа».", Main.ERROR);
            return;
        }
        final Provider chosen = provider;
        if (mode == SAVE && vault.has() && !vault.matches(chosen)) {
            new AlertDialog.Builder(ui)
                .setMessage("Сохранить новые настройки и удалить прежний ключ с телефона?")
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
        if (mode == TEST) test.setText("Проверяю…");
        showMessage(status, mode == TEST ? "Жду ответ провайдера…"
            : mode == CLEAR ? "Удаляю ключ…" : "Сохраняю…", Main.SUB);
        new Thread(() -> {
            String feedback;
            boolean ok = false;
            try {
                if (mode == TEST) {
                    String supplied = authKey.isEmpty() ? vault.load(chosen) : authKey;
                    Brain.Result reply = Brain.request(chosen, supplied, effort,
                        "Скажи только «На связи».", Collections.emptyList(), false);
                    feedback = "На связи  ·  " + reply.elapsedMs + " мс";
                } else {
                    synchronized (CloudPrefs.class) {
                        if (mode == SAVE) {
                            vault.save(chosen, authKey, use, effort);
                            prefs.edit().putBoolean(CloudPrefs.SPEAK, read).apply();
                            feedback = use ? "ИИ включён" : "Локальный режим";
                        } else {
                            vault.clear();
                            feedback = "Ключ удалён";
                        }
                        Ear.changed = true;
                    }
                }
                ok = true;
            } catch (Brain.Failure e) { feedback = e.getMessage(); }
            catch (java.io.IOException e) { feedback = "Не удалось завершить запрос. Проверьте подключение."; }
            catch (Exception e) { feedback = "Не удалось сохранить настройки. Проверьте поля и ключ."; }
            final String result = feedback;
            final boolean success = ok;
            ui.runOnUiThread(() -> {
                if (ui.isDestroyed() || ui.isFinishing()) return;
                if (success && mode != TEST) ui.screen.summaries();
                if (!dialog.isShowing()) return;
                busy(false);
                test.setText("Проверить подключение");
                if (success && mode != TEST) {
                    ui.toast(result);
                    dialog.dismiss();
                } else {
                    showMessage(status, result, success ? Main.MINT : Main.ERROR);
                }
            });
        }, "JarvisSettings").start();
    }
}
