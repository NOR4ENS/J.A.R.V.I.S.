using System;
using System.Collections.Generic;
using System.IO;
using System.Text;
using System.Diagnostics;
using System.Net;
using System.Net.NetworkInformation;
using System.Drawing;
using System.Windows.Forms;
using QRCoder;

class Programs {
    public class Entry {
        public readonly string Id, Name, FileName;
        public readonly bool Custom;
        public Entry(string id, string name, string file, bool custom) {
            Id = id;
            Name = name;
            FileName = file;
            Custom = custom;
        }
        public override string ToString() {
            return Name + "    ·    " + FileName;
        }
    }

    public readonly List<Entry> Items = new List<Entry>();
    public readonly BrowserSettings Browser;
    public bool Enabled(string id) {
        return Items.Exists(x => x.Id == id);
    }
    readonly string file;
    static string Local(string path) {
        return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), path);
    }

    static string AntigravityPath() {
        foreach (string root in new[] { Local("Programs"),
                    Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles),
                    Environment.GetFolderPath(Environment.SpecialFolder.ProgramFilesX86) }) {
            if (String.IsNullOrEmpty(root)) continue;
            string candidate = Path.Combine(root, @"Antigravity\Antigravity.exe");
            if (File.Exists(candidate)) return candidate;
        }
        return null;
    }

    public Programs(string directory) : this(directory, AntigravityPath()) { }
    internal Programs(string directory, string antigravity, bool readSettings = true) {
        file = Path.Combine(directory, "programs.txt");
        string x86 = Environment.GetFolderPath(Environment.SpecialFolder.ProgramFilesX86);
        Browser = new BrowserSettings(directory);
        if (!String.IsNullOrEmpty(x86))
            Add("steam", "Steam", Path.Combine(x86, @"Steam\steam.exe"), false);
        Add("files", "Проводник",
            Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Windows), "explorer.exe"),
            false);
        Items.Add(new Entry("browser", "Браузер", "Профиль в разделе «Браузер и YouTube»", false));
        Add("telegram", "Telegram",
            Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
                         @"Telegram Desktop\Telegram.exe"),
            false);
        Add("notepad", "Блокнот", Path.Combine(Environment.SystemDirectory, "notepad.exe"), false);
        Add("calc", "Калькулятор", Path.Combine(Environment.SystemDirectory, "calc.exe"), false);
        string discord = Local("Discord");
        if (Directory.Exists(discord)) {
            var dirs = Directory.GetDirectories(discord, "app-*");
            Array.Sort(dirs, StringComparer.OrdinalIgnoreCase);
            for (int n = dirs.Length - 1; n >= 0; n--)
                if (Add("discord", "Discord", Path.Combine(dirs[n], "Discord.exe"), false))
                    break;
        }
        if (readSettings && File.Exists(file))
            foreach (string row in File.ReadAllLines(file)) {
                string[] pair = row.Split('|');
                if (pair.Length != 2)
                    continue;
                if (pair[0] == "disable") {
                    Items.RemoveAll(x => x.Id == pair[1]);
                    if (pair[1] == "antigravity") antigravity = null;
                } else if (System.Text.RegularExpressions.Regex.IsMatch(pair[0], "^u[0-9a-f]{12}$"))
                    Add(pair[0], Path.GetFileNameWithoutExtension(pair[1]), pair[1], true);
            }
        // Keep previously paired custom IDs and all 16 existing slots on upgrade.
        if (antigravity != null && !Items.Exists(x => x.Custom && IsAntigravity(x.FileName)))
            Add("antigravity", "Antigravity", antigravity, false);
    }
    static bool IsAntigravity(string path) {
        return String.Equals(Path.GetFileName(path), "Antigravity.exe", StringComparison.OrdinalIgnoreCase);
    }

    internal string AddCustom(string path) {
        // Existing custom copies take precedence on load. Never let an interactive
        // addition silently replace the built-in target on the next startup.
        if (IsAntigravity(path) && Enabled("antigravity"))
            return "Чтобы выбрать другую копию Antigravity, сначала уберите стандартную из списка.";
        if (!Add("u" + Guid.NewGuid().ToString("N").Substring(0, 12),
                 Path.GetFileNameWithoutExtension(path), path, true))
            return "Выберите локальную программу, которой ещё нет в списке.";
        return null;
    }

    static readonly string[] builtins = { "steam",   "files", "browser", "telegram",
                                          "notepad", "calc",  "discord", "antigravity" };
    bool Add(string id, string name, string path, bool custom) {
        if (Items.Count >= 16 || !System.Text.RegularExpressions.Regex.IsMatch(path, @"^[a-zA-Z]:\\") ||
            !File.Exists(path) || !path.EndsWith(".exe", StringComparison.OrdinalIgnoreCase) ||
            Items.Exists(x => x.Id == id ||
                              String.Equals(x.FileName, path, StringComparison.OrdinalIgnoreCase)))
            return false;
        name = name.Replace("|", "").Replace(";", "").Replace("\t", " ");
        Items.Add(new Entry(id, name.Substring(0, Math.Min(24, name.Length)), path, custom));
        return true;
    }

    void Save() {
        var rows = new List<string>();
        foreach (string b in builtins)
            if (!Items.Exists(x => x.Id == b))
                rows.Add("disable|" + b);
        foreach (var item in Items)
            if (item.Custom)
                rows.Add(item.Id + "|" + item.FileName);
        File.WriteAllLines(file, rows.ToArray());
    }

    public string Catalog() {
        var names = new List<string>();
        foreach (var item in Items)
            names.Add(item.Id + "|" + item.Name);
        return string.Join(";", names.ToArray());
    }

    public bool Launch(string id) {
        var item = Items.Find(x => x.Id == id);
        if (item != null && id == "browser")
            return Browser.Launch(null);
        if (item == null || !File.Exists(item.FileName))
            return false;
        try {
            using (var proc = Process.Start(new ProcessStartInfo(item.FileName) {
                UseShellExecute = false, WorkingDirectory = Path.GetDirectoryName(item.FileName)
            })) return proc != null;
        } catch {
            return false;
        }
    }

    public string Close(string id) {
        var item = Items.Find(x => x.Id == id);
        if (item == null) return "MISSING";
        if (id == "files" || id == "browser" ||
            String.Equals(Path.GetFileName(item.FileName), "explorer.exe", StringComparison.OrdinalIgnoreCase) ||
            String.Equals(item.FileName, Application.ExecutablePath, StringComparison.OrdinalIgnoreCase) ||
            Browser.IsBrowser(item.FileName))
            return "UNAVAILABLE";
        if (!File.Exists(item.FileName)) return "MISSING";
        return ProgramWindows.RequestClose(item.FileName);
    }

    public void Manage(Form owner) {
        using (var d =
                   new Form { Text = "Голосовое управление программами", ClientSize = new Size(720, 400),
                              StartPosition = FormStartPosition.CenterParent, Font = new Font("Segoe UI", 10),
                              FormBorderStyle = FormBorderStyle.FixedDialog, MaximizeBox = false,
                              MinimizeBox = false }) {
            var info =
                new Label { Text = "На телефоне откройте «Программы на ПК» → «Обновить список с ПК».\n" +
                                   "Закрыть можно одно окно разрешённой программы, кроме браузера и Проводника." };
            info.SetBounds(15, 14, 690, 48);
            d.Controls.Add(info);
            var list = new ListBox { HorizontalScrollbar = true };
            list.SetBounds(15, 65, 690, 255);
            d.Controls.Add(list);
            Action refresh = () => {
                list.Items.Clear();
                foreach (var item in Items)
                    list.Items.Add(item);
            };
            refresh();
            var add = new Button { Text = "Добавить EXE" };
            add.SetBounds(15, 340, 172, 38);
            d.Controls.Add(add);
            var remove = new Button { Text = "Убрать из списка" };
            remove.SetBounds(196, 340, 178, 38);
            d.Controls.Add(remove);
            var reset = new Button { Text = "Вернуть стандартные" };
            reset.SetBounds(382, 340, 200, 38);
            d.Controls.Add(reset);
            var done = new Button { Text = "Готово", DialogResult = DialogResult.OK };
            done.SetBounds(590, 340, 115, 38);
            d.Controls.Add(done);
            add.Click += (s, e) => {
                if (Items.Count >= 16) {
                    MessageBox.Show(d, "В списке уже 16 программ.");
                    return;
                }
                using (var f = new OpenFileDialog { Filter = "Программы Windows|*.exe",
                                                    CheckFileExists = true, Multiselect = false }) {
                    if (f.ShowDialog(d) != DialogResult.OK)
                        return;
                    string error = AddCustom(f.FileName);
                    if (error != null) {
                        MessageBox.Show(d, error);
                        return;
                    }
                    Save();
                    refresh();
                }
            };
            remove.Click += (s, e) => {
                var item = list.SelectedItem as Entry;
                if (item == null)
                    return;
                Items.Remove(item);
                Save();
                refresh();
            };
            reset.Click += (s, e) => {
                var custom = Items.FindAll(x => x.Custom);
                var defaults = new Programs(Path.GetDirectoryName(file), AntigravityPath(), false);
                defaults.Items.RemoveAll(dflt => custom.Exists(x =>
                    String.Equals(x.FileName, dflt.FileName, StringComparison.OrdinalIgnoreCase) ||
                    (dflt.Id == "antigravity" && IsAntigravity(x.FileName))));
                if (custom.Count + defaults.Items.Count > 16) {
                    MessageBox.Show(
                        d, "Для стандартных программ нужно освободить мест в списке: " +
                           (custom.Count + defaults.Items.Count - 16) + ".");
                    return;
                }
                Items.Clear();
                Items.AddRange(defaults.Items);
                Items.AddRange(custom);
                Save();
                refresh();
            };
            JarvisPC.Style(d);
            d.ShowDialog(owner);
        }
    }
}

class PairCode {
    public static string ForAddress(IPAddress ip, string key) {
        foreach (var net in NetworkInterface.GetAllNetworkInterfaces())
            if (net.OperationalStatus == OperationalStatus.Up)
                foreach (var ua in net.GetIPProperties().UnicastAddresses)
                    if (ip.Equals(ua.Address)) {
                        byte[] b = ip.GetAddressBytes(), mask = ua.IPv4Mask.GetAddressBytes();
                        for (int i = 0; i < 4; i++)
                            b[i] = (byte)(b[i] | ~mask[i]);
                        var mac = net.GetPhysicalAddress().GetAddressBytes();
                        if (mac.Length != 6)
                            continue;
                        return "JRR1|" + ip + "|" + new IPAddress(b) + "|" +
                               BitConverter.ToString(mac).Replace('-', ':') + "|" + key;
                    }
        throw new InvalidOperationException("Проверьте подключение Ethernet.");
    }

    public static Bitmap Encode(string text) {
        using (var gen = new QRCodeGenerator()) using (
            var data = gen.CreateQrCode(text, QRCodeGenerator.ECCLevel.M)) using (var qr = new QRCode(data)) {
            return qr.GetGraphic(7);
        }
    }

    // Decorative placeholder contains no pairing data.
    public static Bitmap Cover(string unused) {
        var image = new Bitmap(238, 238) { Tag = "cover" };
        using (var g = Graphics.FromImage(image)) {
            g.Clear(JarvisPC.Card);
            g.SmoothingMode = System.Drawing.Drawing2D.SmoothingMode.AntiAlias;
            g.TranslateTransform(119, 119);
            using (var thin = new Pen(Color.FromArgb(39, 83, 96), 1))
            using (var arc = new Pen(Color.FromArgb(69, 166, 164), 3))
            using (var line = new Pen(JarvisPC.Accent, 4)) {
                line.StartCap = line.EndCap = System.Drawing.Drawing2D.LineCap.Round;
                foreach (int r in new[] { 60, 80, 108 }) g.DrawEllipse(thin, -r,-r, 2*r, 2*r);
                for (int i = 0; i < 72; i++) {
                    g.DrawLine(i % 9 == 0 ? arc : thin, 0, 94, 0, i % 3 == 0 ? 104 : 98);
                    g.RotateTransform(5);
                }
                for (int i = 0; i < 4; i++) {
                    g.DrawArc(arc, -79,-79,158,158,10,48);
                    g.DrawLine(line,-29,-29,-15,-29);
                    g.DrawLine(line,-29,-29,-29,-15);
                    g.RotateTransform(90);
                }
                for (int i = -2; i <= 2; i++) {
                    int n = i == 0 ? 17 : Math.Abs(i) == 1 ? 10 : 4;
                    g.DrawLine(line,i*8,-n,i*8,n);
                }
            }
        }
        return image;
    }
}
