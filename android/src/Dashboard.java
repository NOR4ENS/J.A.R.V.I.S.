package local.jarvis.app;

import android.graphics.*;
import android.os.Build;
import android.os.Bundle;
import android.text.*;
import android.util.TypedValue;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.*;

import static local.jarvis.app.Main.*;
import static android.view.View.GONE;
import static android.view.View.VISIBLE;

/** Bottom navigation and live status. Microphone and PC work stay in Ear and Main. */
final class Dashboard {
    private static final int HOME = 0, COMMANDS = 1, PC = 2, SETTINGS = 3;
    private static final String[] TABS = {"Главная", "Команды", "ПК", "Настройки"};
    private static final String[] ICONS = {"home", "commands", "pc", "controls"};
    private final Main ui;
    private final CloudPrefs cloud;
    private final ScrollView[] pages = new ScrollView[TABS.length];
    private final TextView[] tabs = new TextView[TABS.length];
    private final int gutter;
    private final boolean sideBySide;
    private int selected = -1, pulseHeight;
    private Pulse pulse;
    private TextView mode, state, hint, mic, result, quietStatus, quickPc;
    private TextView pcState, pcDetail, pair, rescan, programs, ai, voice, sync;
    private TextView updateBanner, updateStatus, checkUpdate, download;
    private CheckBox automatic;
    private LinearLayout quiet, commands, answer;
    private Switch soft;
    private TextView count, noResults;
    private EditText search;
    private ImageButton clear;
    private final Map<View, String> matches = new LinkedHashMap<>();

    Dashboard(Main ui) {
        this.ui = ui;
        cloud = new CloudPrefs(ui);
        int width = ui.getResources().getConfiguration().screenWidthDp;
        int height = ui.getResources().getConfiguration().screenHeightDp;
        sideBySide = width >= 560 && height < 500 && width > height;
        gutter = Math.max(width < 350 ? 16 : 20, (width - 540) / 2);
    }

    private int dp(int n) { return ui.dp(n); }

    void attach(Bundle saved) {
        LinearLayout root = ui.col();
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            } else {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        FrameLayout body = new FrameLayout(ui);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        for (int i = 0; i < pages.length; i++) {
            ScrollView page = pages[i] = new ScrollView(ui);
            page.setFillViewport(true);
            page.setVerticalScrollBarEnabled(false);
            page.setVisibility(GONE);
            LinearLayout content = ui.col();
            content.setPadding(dp(gutter), dp(18), dp(gutter), dp(22));
            content.setFocusableInTouchMode(true);
            page.addView(content, -1, -2);
            body.addView(page, -1, -1);
            switch (i) {
            case HOME: home(content); break;
            case COMMANDS: commands(content); break;
            case PC: computerPage(content); break;
            case SETTINGS: settings(content); break;
            }
        }
        navigation(root);
        refresh();
        ui.setContentView(root);
        if (saved != null) search.setText(saved.getString("filter", ""));
        select(saved == null ? HOME : saved.getInt("tab", HOME));
        if (saved != null) {
            ScrollView page = pages[selected];
            page.post(() -> page.scrollTo(0, saved.getInt("offset", 0)));
        }
    }

    void save(Bundle out) {
        out.putInt("tab", selected);
        out.putString("filter", search.getText().toString());
        out.putInt("offset", pages[selected].getScrollY());
    }

    private void navigation(LinearLayout root) {
        View border = new View(ui);
        border.setBackgroundColor(EDGE);
        root.addView(border, -1, 1);
        LinearLayout bar = horizontal();
        bar.setBackgroundColor(0xff0b1824);
        int inset = dp(Math.max(6, gutter - 16));
        int vertical = dp(sideBySide ? 3 : 7);
        bar.setPadding(inset, vertical, inset, vertical);
        root.addView(bar, -1, -2);
        for (int i = 0; i < TABS.length; i++) {
            final int tab = i;
            TextView item = tabs[i] = ui.line(bar, TABS[i], 12, SUB, 6);
            item.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            item.setMinHeight(dp(sideBySide ? 48 : 56));
            item.setGravity(Gravity.CENTER);
            item.setTypeface(MEDIUM);
            item.setMaxLines(1);
            item.setCompoundDrawablePadding(dp(4));
            item.setFocusable(true);
            item.setOnClickListener(v -> select(tab));
        }
        // Use the same label size on all four tabs, including on small phones with large text.
        bar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l == or - ol) return;
            Paint p = new Paint(tabs[SETTINGS].getPaint());
            p.setTextSize(dp(12) * ui.getResources().getConfiguration().fontScale);
            float available = (r - l - 2 * inset) / 4f - dp(4);
            float px = p.getTextSize() * Math.min(1, available / p.measureText(TABS[SETTINGS]));
            for (TextView tab : tabs) tab.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.max(dp(9), px));
        });
    }

    private void select(int index) {
        if (selected == COMMANDS) hideKeyboard();
        if (index == selected) {
            pages[index].smoothScrollTo(0, 0);
            return;
        }
        selected = index;
        for (int i = 0; i < pages.length; i++) {
            boolean active = selected == i;
            pages[i].setVisibility(active ? VISIBLE : GONE);
            TextView item = tabs[i];
            int tint = active ? MINT : SUB;
            item.setSelected(active);
            item.setTextColor(tint);
            item.setBackground(ui.surface(active ? 0xff103336 : Color.TRANSPARENT, 16, 0));
            item.setCompoundDrawablesWithIntrinsicBounds(null, new Glyph(ICONS[i], tint, dp(22)), null, null);
        }
        if (index == HOME) pulse.invalidate();
        update();
    }

    private void hideKeyboard() {
        ui.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(search.getWindowToken(), 0);
        search.clearFocus();
    }

    boolean back() {
        if (selected == HOME) return false;
        if (selected == COMMANDS && search.length() > 0) {
            search.setText("");
            hideKeyboard();
        } else select(HOME);
        return true;
    }

    void resume() {
        pulse.invalidate();
        summaries();
    }

    private LinearLayout horizontal() {
        LinearLayout row = new LinearLayout(ui);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private void leading(TextView label, String icon, int color, int size) {
        label.setCompoundDrawablesRelativeWithIntrinsicBounds(new Glyph(icon, color, dp(size)), null, null, null);
        label.setCompoundDrawablePadding(dp(9));
    }

    private ImageView icon(LinearLayout row, String name, int color, int size) {
        ImageView glyph = new ImageView(ui);
        glyph.setImageDrawable(new Glyph(name, color, dp(size)));
        glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(glyph, dp(size), dp(size));
        return glyph;
    }

    private TextView heading(LinearLayout page, String title) {
        TextView h = ui.line(page, title, 28, INK, 4);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        if (Build.VERSION.SDK_INT >= 28) h.setAccessibilityHeading(true);
        return h;
    }

    private TextView group(LinearLayout page, String name) {
        TextView t = ui.line(page, name.toUpperCase(Locale.ROOT), 12, SUB, 0);
        t.setLetterSpacing(.1f);
        t.setTypeface(MEDIUM);
        ui.space(t, 23);
        return t;
    }

    private void gap(LinearLayout layout) {
        layout.addView(new Space(ui), new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void home(LinearLayout page) {
        LinearLayout display = page, controls = page;
        if (sideBySide) {
            int margin = dp(Math.max(14, (ui.getResources().getConfiguration().screenWidthDp - 780) / 2));
            page.setPadding(margin, dp(10), margin, dp(10));
            page.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout split = horizontal();
            page.addView(split, -1, -2);
            display = ui.col();
            controls = ui.col();
            split.addView(display, new LinearLayout.LayoutParams(0, -2, 1));
            split.addView(new Space(ui), dp(20), 1);
            split.addView(controls, new LinearLayout.LayoutParams(0, -2, 1));
        }
        LinearLayout header = horizontal();
        display.addView(header, -1, -2);
        TextView brand = ui.line(header, "J.A.R.V.I.S.", sideBySide ? 16 : 18, INK, 3);
        brand.setTypeface(Typeface.DEFAULT_BOLD);
        brand.setLetterSpacing(.085f);
        leading(brand, "wave", MINT, 24);
        brand.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        mode = ui.line(header, "", 12, MINT, 0);
        mode.setTypeface(MEDIUM);
        mode.setBackground(ui.bg(0xff103033, 18));
        mode.setPadding(dp(10), dp(7), dp(12), dp(7));
        leading(mode, "dot", MINT, 12);
        mode.setCompoundDrawablePadding(dp(5));
        mode.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        updateBanner = ui.btn(display, "", v -> ui.downloadPage());
        updateBanner.setBackground(ui.surface(0xff103033, 15, 0xff236359));
        updateBanner.setTextColor(MINT);
        updateBanner.setTextSize(14);
        updateBanner.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, new Glyph("right", MINT, dp(18)), null);
        updateBanner.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        updateBanner.setVisibility(GONE);
        if (!sideBySide) gap(page);
        pulse = new Pulse(ui);
        int height = ui.getResources().getConfiguration().screenHeightDp;
        int extraText = Math.round(Math.max(0, ui.getResources().getConfiguration().fontScale - 1) * 145);
        pulseHeight = sideBySide ? Math.max(90, Math.min(220, height - 202 - extraText))
            : Math.max(132, Math.min(306, Math.min(height * 36 / 100, height - 390 - extraText)));
        display.addView(pulse, -1, dp(pulseHeight));
        state = ui.line(display, "", sideBySide ? 20 : 23, INK, 0);
        state.setGravity(Gravity.CENTER);
        state.setTypeface(Typeface.DEFAULT_BOLD);
        state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        hint = ui.line(display, "", 14, SUB, 0);
        hint.setGravity(Gravity.CENTER);
        ui.space(hint, 7);
        mic = ui.primary(controls, "", v -> ui.toggleMic());
        mic.setMinHeight(dp(56));
        ui.space(mic, sideBySide ? 0 : 21);
        answer = ui.col();
        answer.setBackground(ui.surface(PANEL, 17, EDGE));
        answer.setPadding(dp(16), dp(12), dp(16), dp(14));
        answer.setFocusable(true);
        controls.addView(answer, -1, -2);
        ui.space(answer, sideBySide ? 10 : 14);
        TextView label = ui.line(answer, "Диалог", 13, MINT, 0);
        label.setTypeface(MEDIUM);
        label.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, new Glyph("right", SUB, dp(18)), null);
        result = ui.line(answer, "", 16, INK, 0);
        ui.space(result, 5);
        result.setMaxLines(sideBySide ? 2 : 3);
        result.setEllipsize(TextUtils.TruncateAt.END);
        result.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        answer.setVisibility(GONE);
        answer.setOnClickListener(v -> {
            LinearLayout body = ui.inner();
            ui.line(body, result.getText().toString(), 16, INK, 6).setTextIsSelectable(true);
            ui.dialog("Диалог", body);
        });
        if (!sideBySide) gap(page);
        LinearLayout shortcuts = horizontal();
        controls.addView(shortcuts, -1, -2);
        ui.space(shortcuts, sideBySide ? 10 : 18);
        quiet = tile(shortcuts, "moon", SKY, v -> {
            ui.p.edit().putBoolean("soft", !ui.p.getBoolean("soft", false)).apply();
            update();
        });
        soft = new Switch(ui);
        soft.setClickable(false);
        soft.setFocusable(false);
        soft.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        quiet.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            public void onInitializeAccessibilityNodeInfo(View v, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(v, info);
                info.setClassName(Switch.class.getName());
                info.setCheckable(true);
                info.setChecked(soft.isChecked());
                info.setContentDescription("Тихий режим");
            }
        });
        soft.setShowText(false);
        soft.setThumbTintList(new android.content.res.ColorStateList(new int[][] {{android.R.attr.state_checked}, {}},
            new int[] {MINT, SUB}));
        soft.setTrackTintList(new android.content.res.ColorStateList(new int[][] {{android.R.attr.state_checked}, {}},
            new int[] {0xff337c77, 0xff334b60}));
        ((LinearLayout)quiet.getChildAt(0)).addView(soft, -2, dp(26));
        quietStatus = tileText(quiet, "Тихий режим");
        shortcuts.addView(new Space(ui), dp(10), -1);
        LinearLayout pc = tile(shortcuts, "pc", SKY, v -> select(PC));
        icon((LinearLayout)pc.getChildAt(0), "right", SUB, 19);
        quickPc = tileText(pc, "Компьютер");
    }

    private LinearLayout tile(LinearLayout row, String glyph, int color, View.OnClickListener tap) {
        LinearLayout tile = ui.col();
        tile.setBackground(ui.surface(PANEL, 19, EDGE));
        tile.setPadding(dp(14), dp(13), dp(13), dp(14));
        tile.setOnClickListener(tap);
        tile.setFocusable(true);
        row.addView(tile, new LinearLayout.LayoutParams(0, -1, 1));
        LinearLayout top = horizontal();
        top.setMinimumHeight(dp(26));
        tile.addView(top, -1, -2);
        icon(top, glyph, color, 23);
        top.addView(new Space(ui), new LinearLayout.LayoutParams(0, 0, 1));
        return tile;
    }

    private TextView tileText(LinearLayout tile, String label) {
        TextView title = ui.line(tile, label, 15, INK, 0);
        title.setTypeface(MEDIUM);
        ui.space(title, 10);
        TextView detail = ui.line(tile, "", 13, SUB, 0);
        ui.space(detail, 3);
        return detail;
    }

    /** A row has one focus target and a second line that can change with saved settings. */
    private TextView row(LinearLayout parent, String glyph, int tint, String title, String detail,
                         View.OnClickListener listener) {
        LinearLayout item = horizontal();
        item.setBackground(ui.surface(PANEL, 17, EDGE));
        item.setPadding(dp(13), dp(13), dp(11), dp(13));
        item.setFocusable(true);
        item.setOnClickListener(listener);
        parent.addView(item, -1, -2);
        ui.space(item, 9);
        ImageView image = icon(item, glyph, tint, 21);
        image.setBackground(ui.bg((tint & 0xffffff) | 0x16000000, 12));
        image.setLayoutParams(new LinearLayout.LayoutParams(dp(38), dp(38)));
        image.setScaleType(ImageView.ScaleType.CENTER);
        LinearLayout text = ui.col();
        item.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        text.setPadding(dp(12), 0, dp(6), 0);
        ui.line(text, title, 16, INK, 0).setTypeface(MEDIUM);
        TextView subtitle = ui.line(text, detail, 13, SUB, 0);
        ui.space(subtitle, 4);
        icon(item, "right", SUB, 18);
        return subtitle;
    }

    private void commands(LinearLayout page) {
        LinearLayout head = horizontal();
        page.addView(head, -1, -2);
        heading(head, "Команды").setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        count = ui.line(head, "", 14, MINT, 0);
        count.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        count.setBackground(ui.bg(0xff103236, 16));
        count.setPadding(dp(12), dp(6), dp(12), dp(6));
        count.setTypeface(MEDIUM);
        LinearLayout field = horizontal();
        field.setBackground(ui.bg(PANEL, 15));
        field.setPadding(dp(14), 0, 0, 0);
        page.addView(field, -1, -2);
        ui.space(field, 18);
        icon(field, "search", SUB, 21);
        search = new EditText(ui);
        search.setBackground(null);
        search.setSingleLine();
        search.setTextSize(16);
        search.setTextColor(INK);
        search.setHintTextColor(SUB);
        search.setHint("Поиск команд");
        search.setContentDescription("Поиск по фразе, действию или программе");
        search.setPadding(dp(10), dp(11), dp(10), dp(11));
        search.setMinHeight(dp(50));
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        search.setOnEditorActionListener((v, action, event) -> {
            hideKeyboard();
            return true;
        });
        field.addView(search, new LinearLayout.LayoutParams(0, -2, 1));
        clear = new ImageButton(ui);
        clear.setBackground(ui.surface(Color.TRANSPARENT, 24, 0));
        clear.setImageDrawable(new Glyph("close", SUB, dp(20)));
        clear.setContentDescription("Очистить поиск");
        clear.setOnClickListener(v -> search.setText(""));
        field.addView(clear, dp(48), dp(48));
        TextView add = ui.primary(page, "Добавить фразу", v -> {
            hideKeyboard();
            ui.addPhrase(noResults.getVisibility() == VISIBLE ? search.getText().toString().trim() : "");
        });
        leading(add, "plus", BG, 20);
        TextView help = ui.line(page, "Ищите по фразе, действию или программе.", 13, SUB, 0);
        ui.space(help, 18);
        commands = ui.col();
        page.addView(commands, -1, -2);
        noResults = ui.line(page, "Ничего не найдено\nИзмените запрос или добавьте фразу.", 15, SUB, 24);
        noResults.setGravity(Gravity.CENTER);
        group(page, "Ещё можно сказать");
        ui.line(page, "«Загрузки», «Диск си», «Найди на Ютубе факты о лифтах». "
            + "Скажите «Отбой», чтобы завершить разговор.", 15, INK, 8);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) {
                filter();
                pages[COMMANDS].scrollTo(0, 0);
            }
        });
    }

    private static String fold(String s) {
        return s.toLowerCase(Locale.ROOT).replace('ё', 'е').replace("«", "").replace("»", "")
            .trim().replaceAll("\\s+", " ");
    }

    private void filter() {
        String q = fold(search.getText().toString());
        int total = 0;
        for (Map.Entry<View, String> item : matches.entrySet()) {
            boolean keep = item.getValue().contains(q);
            item.getKey().setVisibility(keep ? VISIBLE : GONE);
            if (keep) total++;
        }
        clear.setVisibility(search.length() == 0 ? GONE : VISIBLE);
        count.setText(q.isEmpty() ? String.valueOf(total) : total + " / " + matches.size());
        noResults.setVisibility(total == 0 ? VISIBLE : GONE);
    }

    void refresh() {
        refresh(null);
    }

    void refresh(String created) {
        commands.removeAllViews();
        matches.clear();
        View added = null;
        String[] icons = {"power", "moon", "clock", "power", "home", "commands", "commands",
            "wave", "moon", "apps", "pc", "refresh", "close"};
        for (Map.Entry<String, Integer> item : Ear.actions(ui.p).entrySet()) {
            String phrase = item.getKey();
            int action = item.getValue();
            if (phrase.isEmpty() || action < 0 || action >= Ear.labels.length) continue;
            String title = "«" + phrase.substring(0, 1).toUpperCase(Locale.ROOT) + phrase.substring(1) + "»";
            String detail = Ear.labels[action];
            if (Commands.program(action)) detail += " · " + ui.appName(phrase);
            if (ui.p.contains("sound/" + phrase)) detail += " · свой звук";
            int tint = action == 3 || action == 8 || action == Commands.CLOSE ? ERROR
                : action == Commands.OPEN || action == 2 ? SKY : MINT;
            row(commands, icons[action], tint, title, detail, v -> {
                hideKeyboard();
                ui.edit(phrase);
            });
            View card = commands.getChildAt(commands.getChildCount() - 1);
            if (phrase.equals(created)) added = card;
            matches.put(card, fold(phrase + " " + detail));
        }
        filter();
        if (added != null && selected == COMMANDS) {
            if (added.getVisibility() != VISIBLE) search.setText("");
            reveal(added);
        }
        summaries();
    }

    private void reveal(View card) {
        card.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            public boolean onPreDraw() {
                card.getViewTreeObserver().removeOnPreDrawListener(this);
                if (card.isShown()) card.requestRectangleOnScreen(new Rect(0, -dp(6),
                    card.getWidth(), card.getHeight() + dp(8)), true);
                return true;
            }
        });
    }

    private void computerPage(LinearLayout page) {
        heading(page, "Компьютер");
        LinearLayout connection = ui.col();
        connection.setBackground(ui.bg(0xff0e2634, 21));
        connection.setPadding(dp(17), dp(17), dp(17), dp(17));
        page.addView(connection, -1, -2);
        ui.space(connection, 16);
        pcState = ui.line(connection, "", 19, INK, 0);
        pcState.setTypeface(MEDIUM);
        leading(pcState, "pc", SKY, 24);
        pcDetail = ui.line(connection, "", 14, SUB, 0);
        ui.space(pcDetail, 10);
        pair = ui.primary(connection, "Подключить по QR-коду", v -> ui.scan());
        leading(pair, "qr", BG, 21);
        ui.space(pair, 16);
        rescan = ui.btn(connection, "Подключить по QR-коду", v -> ui.scan());
        leading(rescan, "qr", MINT, 20);
        group(page, "Управление");
        programs = row(page, "apps", SKY, "Программы на ПК", "", v -> ui.programs());
        row(page, "power", MINT, "Отправить Wake-on-LAN", "Включить компьютер по сети", v -> ui.testWake());
        row(page, "controls", SKY, "Настроить связь с ПК", "IP, ключ и параметры пробуждения", v -> ui.settings());
        group(page, "Голосовая проверка");
        ui.line(page, "Скажите «Джарвис», дождитесь приветствия и скажите «Связь». "
            + "Проверка не разбудит выключенный компьютер.", 14, SUB, 8);
    }

    void computer(Link.Connection status) {
        boolean linked = ui.linked();
        boolean legacy = !linked && ui.p.getString("key", "").length() == 20;
        boolean online = status == Link.Connection.ONLINE;
        boolean unpaired = status == Link.Connection.UNPAIRED;
        boolean wake = !ui.p.getString("mac", "").isEmpty();
        String summary = !linked ? legacy ? "Нужен QR-код" : wake ? "Wake-on-LAN" : "Не подключён"
            : online ? "На связи" : unpaired ? "Нужен QR-код" : status == null ? "Проверяю…" : "Нет ответа";
        quickPc.setText(summary);
        quickPc.setTextColor(online ? MINT : linked && status != null ? ERROR : SUB);
        pcState.setText(!linked ? legacy ? "Обновите привязку" : wake ? "Пробуждение по сети" : "ПК не подключён"
            : online ? "ПК на связи" : unpaired ? "Нужна привязка" : status == null ? "Проверяю связь…" : "ПК не отвечает");
        String details = !linked ? legacy ? "Адрес ПК  ·  " + ui.address() + "\nВ Jarvis PC покажите новый QR-код и отсканируйте его."
            : "Подключите телефон и ПК к одной сети. В Jarvis PC нажмите «Показать QR-код»."
            : "IP  ·  " + ui.address() + "\nКод телефона  ·  " + ui.p.getString("deviceId", "")
            + (unpaired ? "\nОтсканируйте код заново." : status == Link.Connection.NO_REPLY
                ? "\nПроверьте Wi-Fi и запустите Jarvis PC." : "");
        if (linked && status != null && !ui.pcReport.isEmpty())
            details = "IP  ·  " + ui.address() + "   /   " + ui.p.getString("deviceId", "") + "\n" + ui.pcReport;
        pcDetail.setText(details);
        pair.setText(linked && !unpaired ? "Проверить связь" : "Подключить по QR-коду");
        pair.setEnabled(!linked || status != null);
        pair.setAlpha(pair.isEnabled() ? 1f : .58f);
        leading(pair, linked && !unpaired ? "refresh" : "qr", BG, 21);
        pair.setOnClickListener(v -> {
            if (linked && !unpaired) {
                computer(null);
                ui.checkPC.run();
            } else ui.scan();
        });
        rescan.setVisibility(linked && !unpaired ? VISIBLE : GONE);
    }

    private void settings(LinearLayout page) {
        heading(page, "Настройки");
        group(page, "Голос");
        voice = row(page, "mic", MINT, "Голос и чувствительность", "", v -> ui.voiceOptions());
        row(page, "play", SKY, "Послушать голос", "Воспроизвести приветствие", v -> ui.previewVoice());
        group(page, "Свободные запросы");
        ai = row(page, "spark", MINT, "Интеллект", "", v -> new Intelligence(ui, ui.p).show());
        sync = row(page, "refresh", SKY, "Синхронизация API", "", v -> ui.syncOptions());
        group(page, "Обновления");
        if (ui.updates.supported())
            ui.line(page, "Установлена версия " + ui.updates.installed, 15, INK, 7).setTypeface(MEDIUM);
        updateStatus = ui.line(page, "", 14, SUB, 0);
        updateStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        download = ui.primary(page, "Скачать с сайта", v -> ui.downloadPage());
        download.setVisibility(GONE);
        checkUpdate = ui.btn(page, "Проверить обновления", v -> ui.updates.check(true));
        leading(checkUpdate, "refresh", SKY, 20);
        automatic = ui.toggle(page, "Проверять при запуске", ui.updates.automatic());
        automatic.setOnCheckedChangeListener((v, enabled) -> ui.updates.automatic(enabled));
        ui.line(page, "Запрашивать номер версии с сайта проекта не чаще раза в сутки. Установка вручную.",
            13, SUB, 0);
        TextView privacy = group(page, "Конфиденциальность");
        leading(privacy, "shield", MINT, 18);
        ui.line(page, "Речь распознаётся на телефоне. Звук с микрофона не сохраняется и не отправляется. "
            + "Если включить ИИ, провайдер получит текст вопроса и контекст диалога.", 14, SUB, 8);
        ui.line(page, "Микрофон работает и в фоне. Остановить его можно из уведомления. "
            + "После перезагрузки включите его вручную. На MIUI разрешите работу без ограничений батареи.",
            14, SUB, 8);
    }

    void showUpdates() {
        Updates feed = ui.updates;
        String version = feed.available();
        boolean available = !version.isEmpty();
        updateBanner.setVisibility(available ? VISIBLE : GONE);
        if (available) updateBanner.setText("Доступна версия " + version + " · Обновить");
        resizePulse();
        download.setVisibility(available ? VISIBLE : GONE);
        automatic.setEnabled(feed.supported());
        automatic.setChecked(feed.automatic());
        checkUpdate.setEnabled(feed.supported() && !feed.checking());
        checkUpdate.setAlpha(checkUpdate.isEnabled() ? 1f : .58f);
        String message = !feed.supported() ? "Не удалось определить версию приложения."
            : feed.checking() ? "Проверяю обновления…"
            : feed.failed() ? "Не удалось проверить обновления. Проверьте интернет и повторите попытку."
            : available ? "Доступна версия " + version
            : feed.checked() ? "Установлена последняя версия." : "";
        if (available && feed.failed() && !feed.checking()) message += "\nРанее найдена версия " + version;
        updateStatus.setVisibility(message.isEmpty() ? GONE : VISIBLE);
        updateStatus.setText(message);
        updateStatus.setTextColor(feed.checking() ? SUB : feed.failed() ? ERROR : available ? MINT : SUB);
    }

    private void resizePulse() {
        int height = pulseHeight;
        if (updateBanner.getVisibility() == VISIBLE) height -= 60;
        if (!sideBySide && answer.getVisibility() == VISIBLE) height -= 82;
        height = dp(Math.max(sideBySide ? 74 : 108, height));
        if (pulse.getLayoutParams().height != height) {
            pulse.getLayoutParams().height = height;
            pulse.requestLayout();
        }
    }

    void summaries() {
        boolean enabled = cloud.enabled();
        sync.setText(!cloud.syncing() ? "Передать настройки с ПК или телефона"
            : ProfileSync.last.startsWith("Оба устройства") ? "Конфликт настроек · выберите версию"
            : cloud.pending() ? "Есть несохранённые на ПК изменения"
            : ProfileSync.last.isEmpty() ? "Автообмен включён" : ProfileSync.last);
        mode.setText(enabled ? "ИИ включён" : "Локально");
        ai.setText(enabled ? "ИИ включён · API и модель" : "ИИ выключен · API и модель");
        int threshold = ui.p.getInt("threshold", 65);
        voice.setText((threshold == 65 ? "Обычная" : threshold < 65 ? "Высокая" : "Низкая")
            + " чувствительность");
        int n = ui.catalog().size();
        programs.setText(n == 0 ? "Загрузить список программ" : "Доступно программ  ·  " + n);
    }

    void update() {
        if (selected != HOME) return;
        boolean live = Ear.running;
        String status = Ear.status, last = Ear.last;
        if (!TextUtils.equals(state.getText(), status) || mic.isSelected() != live) {
            state.setText(status);
            state.setTextColor(live ? MINT : INK);
            hint.setText(!live ? "Включите и скажите «Джарвис»"
                : status.startsWith("Жду") ? "После приветствия произнесите команду"
                : status.startsWith("Скажите") ? "Чтобы отменить, скажите «Отмена»"
                : "Распознавание на телефоне");
        }
        if (mic.length() == 0 || mic.isSelected() != live) {
            mic.setSelected(live);
            mic.setText(live ? "Остановить микрофон" : "Включить микрофон");
            mic.setBackground(ui.surface(live ? 0xff162e3e : MINT, 17, live ? 0xff34556b : 0));
            mic.setTextColor(live ? INK : BG);
            leading(mic, live ? "stop" : "mic", live ? ERROR : BG, 23);
            pulse.invalidate();
        }
        boolean low = ui.p.getBoolean("soft", false);
        if (quietStatus.length() == 0 || low != soft.isChecked()) {
            soft.setChecked(low);
            quietStatus.setText(low ? "Включён" : "Выключен");
            quietStatus.setTextColor(low ? MINT : SUB);
            quiet.setBackground(ui.surface(low ? 0xff103033 : PANEL, 19, low ? 0xff236359 : EDGE));
        }
        if (!TextUtils.equals(result.getText(), last)) {
            result.setText(last);
            answer.setVisibility(last.isEmpty() ? GONE : VISIBLE);
            // Make room for the reply without pushing the microphone off a short screen.
            resizePulse();
            if (!last.isEmpty() && pages[HOME].getScrollY() == 0) reveal(answer);
        }
    }
}
