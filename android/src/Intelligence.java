package local.jarvis.app;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.*;

final class Intelligence {
    private final Main ui;
    private final SharedPreferences prefs;
    private final CloudPrefs vault;
    private AlertDialog dialog;
    private TextView status, save, test, clear;
    private EditText key;
    private CheckBox enabled, spoken;
    private Spinner level;
    Intelligence(Main ui, SharedPreferences prefs) {
        this.ui = ui;
        this.prefs = prefs;
        vault = new CloudPrefs(ui);
    }
    void show() {
        LinearLayout l = ui.inner();
        ui.line(l, "Keyruo   /   " + Brain.MODEL, 17, Main.MINT, 4);
        ui.line(l,
            "Локальные команды работают без ключа. Если включить ИИ, текст незнакомого запроса и до восьми "
            + "последних реплик диалога уйдут на api.keyruo.com. Аудио остаётся на телефоне. Провайдер может "
            + "списывать средства за запросы, включая проверку.",
            14, Main.SUB, 7);
        enabled = new CheckBox(ui);
        enabled.setText("Обрабатывать свободные запросы");
        enabled.setChecked(prefs.getBoolean(CloudPrefs.ENABLED, false));
        l.addView(enabled);
        key = ui.field(l, "API-ключ Keyruo", "");
        key.setHint(vault.has() ? "Сохранён • заполните для замены" : "Вставьте ключ");
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        key.setSaveEnabled(false);
        key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        key.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            | android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        ui.line(l, "Уровень мышления", 14, Main.SUB, 6);
        level = new Spinner(ui);
        level.setAdapter(new ArrayAdapter<String>(ui, android.R.layout.simple_spinner_dropdown_item,
            new String[] {"Автоматически", "low · быстрый", "medium · обычный", "high · подробный",
                "xhigh · глубокий"}));
        level.setSelection(
            Math.max(0, Arrays.asList(Brain.LEVELS).indexOf(prefs.getString(CloudPrefs.EFFORT, "auto"))));
        l.addView(level, -1, ui.dp(52));
        spoken = new CheckBox(ui);
        spoken.setText("Читать ответы ИИ голосом Android");
        spoken.setChecked(prefs.getBoolean(CloudPrefs.SPEAK, false));
        l.addView(spoken);
        ui.line(l,
            "Нужен установленный русский голос без интернета. Встроенные реплики Джарвиса звучат как прежде.",
            13, Main.SUB, 4);
        status =
            ui.line(l, vault.has() ? "Ключ сохранён на этом телефоне" : "Ключ не задан", 14, Main.MINT, 8);
        test = ui.btn(l, "Проверить подключение", v -> run(1));
        save = ui.btn(l, "Сохранить", v -> run(2));
        clear = ui.btn(l, "Удалить ключ",
            v
            -> new AlertDialog.Builder(ui)
                .setMessage("Удалить ключ с телефона и отключить Keyruo?")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Удалить", (d, i) -> run(3))
                .show());
        clear.setVisibility(vault.has() ? View.VISIBLE : View.GONE);
        dialog = ui.dialog("Интеллект", l);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setOnDismissListener(d -> key.setText(""));
    }
    void busy(boolean b) {
        for (View v : new View[] {test, save, clear, key, level, enabled, spoken}) v.setEnabled(!b);
    }
    void run(int mode) {
        String input = key.getText().toString().trim(),
               effort = Brain.LEVELS[level.getSelectedItemPosition()];
        boolean use = enabled.isChecked(), read = spoken.isChecked();
        if (mode != 3
            && (!input.isEmpty() && !Brain.validKey(input)
                || (mode == 1 || use) && input.isEmpty() && !vault.has())) {
            status.setText("Проверьте API-ключ");
            return;
        }
        busy(true);
        status.setText(mode == 1 ? "Жду ответ Keyruo…" : "Сохраняю…");
        new Thread(() -> {
            String feedback;
            boolean ok = false;
            try {
                if (mode == 1) {
                    Brain.Result reply = Brain.request(input.isEmpty() ? vault.load() : input, effort,
                        "Скажи только «На связи».", Collections.emptyList(), false);
                    feedback = "На связи  ·  " + reply.elapsedMs + " мс  ·  "
                        + Brain.effort(effort, "Скажи только «На связи».");
                } else if (mode == 2) {
                    if (!input.isEmpty())
                        vault.save(input);
                    prefs.edit()
                        .putBoolean(CloudPrefs.ENABLED, use)
                        .putString(CloudPrefs.EFFORT, effort)
                        .putBoolean(CloudPrefs.SPEAK, read)
                        .apply();
                    Ear.changed = true;
                    feedback = use ? "Keyruo включён" : "Локальный режим";
                } else {
                    prefs.edit().putBoolean(CloudPrefs.ENABLED, false).apply();
                    Ear.changed = true;
                    vault.clear();
                    feedback = "Ключ удалён";
                }
                ok = true;
            } catch (Brain.Failure e) {
                feedback = e.getMessage();
            } catch (java.io.IOException e) {
                feedback = "Не удалось завершить запрос. Проверьте подключение.";
            } catch (Exception e) {
                feedback = "Не удалось прочитать или сохранить ключ. Введите ключ заново.";
            }
            final String result = feedback;
            final boolean success = ok;
            ui.runOnUiThread(() -> {
                if (!dialog.isShowing() || ui.isDestroyed() || ui.isFinishing())
                    return;
                busy(false);
                status.setText(result);
                if (success && mode != 1) {
                    ui.toast(result);
                    dialog.dismiss();
                }
            });
        }, "JarvisSettings").start();
    }
}
