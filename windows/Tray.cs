using System;
using System.Drawing;
using System.Windows.Forms;

// Created before loading the saved network or building the settings window.
sealed class Tray : IDisposable {
    readonly NotifyIcon icon;
    readonly Icon small;
    readonly ContextMenuStrip menu = new ContextMenuStrip();
    readonly ToolStripMenuItem state = new ToolStripMenuItem { Enabled = false };
    public Tray() {
        using (var data = typeof(Tray).Assembly.GetManifestResourceStream("Jarvis.ico"))
            small = new Icon(data, SystemInformation.SmallIconSize);
        icon = new NotifyIcon { Icon = small, ContextMenuStrip = menu };
        Status("Запуск…");
        icon.Visible = true;
    }
    public void Status(string text) {
        state.Text = text;
        icon.Text = "J.A.R.V.I.S.  ·  " + text;
    }
    public void Attach(JarvisPC window) {
        window.Icon = small;
        icon.MouseClick += (s, e) => {
            if (e.Button == MouseButtons.Left)
                window.ShowPanel();
        };
        menu.Items.Add(state);
        menu.Items.Add(new ToolStripSeparator());
        menu.Items.Add("Открыть J.A.R.V.I.S.", null, (s, e) => window.ShowPanel());
        var check = menu.Items.Add("Проверить обновления", null, (s, e) => window.ShowUpdates(true));
        icon.BalloonTipClicked += (s, e) => window.ShowUpdates(false);
        var hide = menu.Items.Add("Скрыть в трей", null, (s, e) => window.HidePanel());
        menu.Items.Add(new ToolStripSeparator());
        var exit = menu.Items.Add("Выход", null, (s, e) => window.Quit());
        menu.Opening += (s, e) => {
            hide.Enabled = window.Visible && window.CanHide;
            check.Enabled = window.CanHide;
            exit.Enabled = window.Enabled;
        };
    }
    public void NotifyUpdate(Version version) {
        icon.ShowBalloonTip(10000, "Доступен Jarvis PC " + version,
            "Обновите программу. Нажмите, чтобы открыть раздел «Система».", ToolTipIcon.Info);
    }
    public void Dispose() {
        icon.Visible = false;
        icon.Dispose();
        menu.Dispose();
        small.Dispose();
    }
}
