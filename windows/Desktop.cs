using System;
using System.Collections.Generic;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.IO;
using System.Net;
using System.Windows.Forms;
using System.Threading.Tasks;

sealed class JarvisButton : Button {
    bool hot, down;
    public JarvisButton() {
        SetStyle(ControlStyles.OptimizedDoubleBuffer | ControlStyles.UserPaint, true);
        FlatStyle = FlatStyle.Flat;
        FlatAppearance.BorderSize = 0;
        Cursor = Cursors.Hand;
        UseVisualStyleBackColor = false;
    }
    protected override void OnMouseEnter(EventArgs e) { hot = true; base.OnMouseEnter(e); Invalidate(); }
    protected override void OnMouseLeave(EventArgs e) { hot = down = false; base.OnMouseLeave(e); Invalidate(); }
    protected override void OnMouseDown(MouseEventArgs e) { down = true; base.OnMouseDown(e); Invalidate(); }
    protected override void OnMouseUp(MouseEventArgs e) { down = false; base.OnMouseUp(e); Invalidate(); }
    protected override void OnPaint(PaintEventArgs e) {
        var g = e.Graphics;
        g.Clear(Parent.BackColor);
        g.SmoothingMode = SmoothingMode.AntiAlias;
        using (var path = ShellPanel.Round(Width, Height, 10)) {
            var fill = !Enabled ? Color.FromArgb(22,42,56) : down ? ControlPaint.Dark(BackColor, .08f)
                : hot ? ControlPaint.Light(BackColor, .12f) : BackColor;
            using (var b = new SolidBrush(fill)) g.FillPath(b, path);
            if (Focused && ShowFocusCues) using (var pen = new Pen(Color.White, 2)) g.DrawPath(pen, path);
        }
        var bounds = new Rectangle(10, 0, Width - 20, Height);
        TextRenderer.DrawText(g, Text, Font, bounds, Enabled ? ForeColor : JarvisPC.Muted,
            TextFormatFlags.VerticalCenter | TextFormatFlags.SingleLine | TextFormatFlags.EndEllipsis |
            TextFormatFlags.NoPrefix | (TextAlign == ContentAlignment.MiddleLeft
                ? TextFormatFlags.Left : TextFormatFlags.HorizontalCenter));
    }
}

sealed class ShellPanel : Panel {
    public static GraphicsPath Round(int w, int h, int radius) {
        int d = radius * 2;
        var p = new GraphicsPath();
        p.AddArc(0, 0, d, d, 180, 90);
        p.AddArc(w-d-1, 0, d, d, 270, 90);
        p.AddArc(w-d-1, h-d-1, d, d, 0, 90);
        p.AddArc(0, h-d-1, d, d, 90, 90);
        p.CloseFigure();
        return p;
    }
    protected override void OnPaintBackground(PaintEventArgs e) {
        e.Graphics.Clear(Parent.BackColor);
        e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
        using (var path = Round(Width, Height, 17))
        using (var brush = new SolidBrush(BackColor))
        using (var pen = new Pen(Color.FromArgb(32, 58, 73))) {
            e.Graphics.FillPath(brush, path);
            e.Graphics.DrawPath(pen, path);
        }
    }
}

partial class JarvisPC {
    internal static readonly Color Accent = Color.FromArgb(113,244,212), Muted = Color.FromArgb(158,185,202),
        Card = Color.FromArgb(15,32,46), PanelColor = Color.FromArgb(27,54,71), Ink = Color.FromArgb(235,246,255),
        BG = Color.FromArgb(7,17,27), Sky = Color.FromArgb(132,202,255), Red = Color.FromArgb(255,158,153);
    readonly Panel[] pages = new Panel[4];
    readonly JarvisButton[] nav = new JarvisButton[4];
    readonly Label heading = new Label();
    readonly string[] titles = { "Подключение", "Интеллект", "Система", "Голос" };
    readonly TextBox keyBox = new TextBox { ReadOnly = true, TabStop = false, UseSystemPasswordChar = true };
    int tab = -1;
    static Font Face(int px, bool strong) {
        return new Font(strong ? "Segoe UI Semibold" : "Segoe UI", px, FontStyle.Regular, GraphicsUnit.Pixel);
    }
    static T Add<T>(Control owner, T c, int x, int y, int w, int h) where T : Control {
        c.SetBounds(x,y,w,h);
        owner.Controls.Add(c);
        return c;
    }
    static ShellPanel Tile(Control owner, int x, int y, int w, int h) {
        return Add(owner, new ShellPanel { BackColor = Card }, x, y, w, h);
    }
    static Label Caption(Control owner, string text, int x, int y, int w, int h, int size, Color color) {
        return Add(owner, new Label { Text = text, Font = Face(size, size >= 17), ForeColor = color,
            TextAlign = ContentAlignment.MiddleLeft, UseMnemonic = false }, x, y, w, h);
    }
    static Button Btn(Control owner, Button b, string text, int x, int y, int w, int h, bool primary) {
        b.Text = text;
        b.Font = Face(14, true);
        b.BackColor = primary ? Accent : PanelColor;
        b.ForeColor = primary ? BG : Ink;
        return Add(owner,b,x,y,w,h);
    }
    internal static void Style(Form form) {
        form.BackColor = BG;
        form.ForeColor = Ink;
        foreach (Control c in form.Controls) {
            var btn = c as Button;
            if (btn != null) {
                btn.FlatStyle = FlatStyle.Flat;
                btn.FlatAppearance.BorderSize = 0;
                btn.Cursor = Cursors.Hand;
            }
            if (c is ListBox || c is ComboBox || btn != null) { c.BackColor = PanelColor; c.ForeColor = Ink; }
        }
    }
    static void Field(Control owner, Control c, int x, int y, int w) {
        var input = c as TextBox;
        var combo = c as ComboBox;
        c.Font = Face(15, false);
        c.ForeColor = Ink;
        c.BackColor = PanelColor;
        if (input != null) {
            input.BorderStyle = BorderStyle.None;
            var wrap = Add(owner, new Panel { BackColor = PanelColor }, x, y, w, 32);
            Add(wrap, c, 9, 5, w - 18, 23);
        } else {
            combo.FlatStyle = FlatStyle.Flat;
            combo.IntegralHeight = false;
            combo.DropDownHeight = 230;
            Add(owner, c, x, y + 2, w, 32);
        }
    }
    void SelectPage(int index) {
        if (left > 0) index = 0;
        if (index != 0) HideCode();
        MaskApi();
        heading.Text = titles[index];
        tab = index;
        for (int i = 0; i < nav.Length; i++) {
            pages[i].Visible = i == index;
            nav[i].BackColor = i == index ? Color.FromArgb(19,58,63) : nav[i].Parent.BackColor;
            nav[i].ForeColor = i == index ? Accent : Muted;
        }
        if (index == 1) {
            PhoneChoices();
            if (!edited) LoadProfile();
            status.Text = profiles.Damaged ? "Не удалось расшифровать профиль. Сохраните заново после проверки."
                : "Ключ хранится в Windows. Для автообмена выберите телефон и откройте на нём «Настройки → Синхронизация API».";
        } else if (index == 2) {
            status.Text = autoStart.Checked && SignIn.DisabledByWindows(StartupName)
                ? "Запуск отключён Windows. Включите JarvisPublicPC в диспетчере задач."
                : "Проверьте разрешённые программы. Крестик скрывает Jarvis PC в трей. Полный выход — через меню значка.";
        } else if (index == 3) {
            status.Text = "Модуль необязателен. Для быстрых ответов доступен офлайн-голос Android. Время синтеза на ПК зависит от процессора.";
        } else if (left == 0) {
            status.Text = displayed != null ? "Новый телефон. Подтверждайте только свой запрос."
                : bound != null ? "Приём команд на " + bound + " · UDP 45173. Привязанные телефоны сохраняют доступ при смене QR-кода."
                : "Подключите ПК и телефон к одной домашней сети. Выберите IPv4, затем разрешите связь.";
        }
    }
    void LayoutShell() {
        Font = Face(14, false);
        AutoScaleMode = AutoScaleMode.None;
        ClientSize = new Size(928, 628);
        BackColor = BG;
        ForeColor = Ink;
        StartPosition = FormStartPosition.CenterScreen;
        FormBorderStyle = FormBorderStyle.FixedSingle;
        MaximizeBox = false;
        var rail = Add(this, new Panel { BackColor = Color.FromArgb(11,25,37) }, 0, 0, 196, 628);
        using (var stream = typeof(JarvisPC).Assembly.GetManifestResourceStream("Jarvis.ico"))
        using (var icon = new Icon(stream, new Size(64,64)))
            Add(rail, new PictureBox { Image = icon.ToBitmap(), SizeMode = PictureBoxSizeMode.Zoom }, 19, 25, 40, 40);
        Caption(rail, "J.A.R.V.I.S.", 67, 24, 126, 28, 21, Ink);
        Caption(rail, "PC    /    0.5.0", 68, 51, 111, 19, 12, Muted);
        Caption(rail, "УПРАВЛЕНИЕ", 23, 105, 150, 22, 12, Muted);
        for (int i = 0; i < pages.Length; i++) {
            int index = i;
            nav[i] = new JarvisButton { TextAlign = ContentAlignment.MiddleLeft };
            Btn(rail, nav[i], "0" + (i + 1) + "    " + titles[i], 12, 141 + 55 * i, 172, 46, false);
            nav[i].Click += (s,e) => SelectPage(index);
            pages[i] = Add(this, new Panel { Visible = false }, 220, 88, 684, 450);
        }
        Btn(rail, diagnosis, "Диагностика связи", 16, 429, 164, 44, false).Click += (s,e) => DiagnoseNetwork();
        Caption(rail, "Локальная сеть", 24, 491, 156, 24, 14, Ink);
        Caption(rail, "UDP   /   45173", 24, 515, 155, 23, 13, Muted);
        Btn(rail, toTray, "Скрыть в трей", 16, 558, 164, 44, false);
        heading.Font = Face(29, true);
        heading.TextAlign = ContentAlignment.MiddleLeft;
        Add(this, heading, 220, 17, 358, 56);
        netState.Text = "●   Связь выключена";
        netState.TextAlign = ContentAlignment.MiddleRight;
        netState.ForeColor = Muted;
        Add(this, netState, 565, 25, 335, 43);
        var foot = Tile(this, 220, 550, 684, 62);
        status.ForeColor = Muted;
        status.UseMnemonic = false;
        status.TextAlign = ContentAlignment.MiddleLeft;
        Add(foot, status, 18, 4, 648, 54);
        Btn(foot, cancel, "Отменить выключение", 432, 9, 232, 44, true);
        cancel.BackColor = Red;
        cancel.Enabled = cancel.Visible = false;
        cancel.BringToFront();
        var code = Tile(pages[0], 0, 0, 286, 450);
        Caption(code, "Новый телефон", 20, 13, 250, 32, 19, Ink);
        art.BackColor = Card;
        Add(code, art, 24, 56, 238, 238);
        Btn(code, showCode, "Показать QR-код", 22, 308, 242, 42, true);
        Caption(code, "Код для ручного ввода", 22, 359, 232, 23, 13, Muted);
        Field(code, keyBox, 22, 388, 200);
        keyBox.Font = new Font("Consolas", 14, FontStyle.Regular, GraphicsUnit.Pixel);
        check.Text = "";
        check.AccessibleName = "Показать код для ручного ввода";
        Add(code, check, 238, 387, 23, 32);
        check.CheckedChanged += (s,e) => keyBox.UseSystemPasswordChar = !check.Checked;
        var net = Tile(pages[0], 302, 0, 382, 216);
        Caption(net, "Домашняя сеть", 20, 15, 335, 30, 19, Ink);
        Caption(net, "IPv4 этого компьютера", 20, 53, 335, 24, 14, Muted);
        Field(net, ips, 20, 82, 342);
        ips.Font = Face(18, true);
        Btn(net, enable, "Разрешить связь", 20, 143, 342, 47, true);
        var pair = Tile(pages[0], 302, 232, 382, 218);
        Caption(pair, "Доступ к компьютеру", 20, 15, 340, 30, 19, Ink);
        pairing.TextAlign = ContentAlignment.MiddleLeft;
        pairing.AutoEllipsis = true;
        Add(pair, pairing, 20, 48, 343, 84);
        Btn(pair, trust, "Доверять этому телефону", 20, 147, 224, 45, true);
        Btn(pair, deny, "Отклонить", 252, 147, 110, 45, false);
        Btn(pair, devicesButton, "Доверенные телефоны", 20, 147, 342, 45, false);
        var tools = Tile(pages[2], 0, 0, 684, 208);
        Caption(tools, "Голосовые команды", 24, 18, 620, 34, 20, Ink);
        Caption(tools, "Выберите приложения для запуска и браузер, в котором будут открываться ссылки YouTube.",
                24, 58, 630, 54, 15, Muted);
        Btn(tools, apps, "Программы для запуска", 24, 128, 276, 48, false);
        Btn(tools, browser, "Браузер и YouTube", 312, 128, 348, 48, false);
        var boot = Tile(pages[2], 0, 224, 684, 226);
        Caption(boot, "Запуск Windows", 24, 17, 635, 35, 20, Ink);
        autoStart.Text = "Запускать Jarvis PC в трее при входе в Windows";
        autoStart.ForeColor = Ink;
        Add(boot, autoStart, 24, 61, 635, 36);
        Caption(boot, "Запись JarvisPublicPC видна в диспетчере задач в разделе «Автозагрузка».",
                24, 99, 635, 36, 14, Muted);
        Btn(boot, new JarvisButton(), "Открыть автозагрузку Windows", 24, 152, 312, 45, false).Click += (s,e) => {
            try { System.Diagnostics.Process.Start("ms-settings:startupapps"); }
            catch { status.Text = "Нажмите Ctrl + Shift + Esc и откройте «Автозагрузка». "; }
        };
        VoicePage();
        BuildApiPage();
        SelectPage(0);
        var area = Screen.FromControl(this).WorkingArea;
        if (Width > area.Width || Height > area.Height) {
            AutoScroll = true;
            AutoScrollMinSize = ClientSize;
            Size = new Size(Math.Min(Width, area.Width), Math.Min(Height, area.Height));
        }
    }
}
