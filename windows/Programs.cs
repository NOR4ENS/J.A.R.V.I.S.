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
        public readonly string Id, Name, FileName, WindowFile;
        public readonly bool Custom;
        public bool Automatic { get { return Id.Length == 16 && Id[0] == 'a'; } }
        public Entry(string id, string name, string file, bool custom, string windowFile = null) {
            Id = id;
            Name = name;
            FileName = file;
            WindowFile = windowFile ?? file;
            Custom = custom;
        }
        public override string ToString() {
            return Name + (Automatic ? "    ·    автопоиск" : "") + "    ·    " + FileName;
        }
    }

    public readonly List<Entry> Items = new List<Entry>();
    public readonly BrowserSettings Browser;
    public bool Enabled(string id) {
        return Find(id) != null;
    }
    readonly string file;
    readonly string discoveryFile;
    readonly ProgramDiscovery discovery;
    readonly HashSet<string> excluded = new HashSet<string>();
    internal bool Automatic { get; private set; }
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
    internal Programs(string directory, string antigravity, bool readSettings = true,
                      ProgramDiscovery discovery = null) {
        file = Path.Combine(directory, "programs.txt");
        discoveryFile = Path.Combine(directory, "program-discovery.txt");
        this.discovery = discovery ?? new ProgramDiscovery();
        if (readSettings) LoadDiscovery();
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

    static void WriteSettings(string path, List<string> rows) {
        string tmp = path + ".new";
        File.WriteAllLines(tmp, rows.ToArray());
        if (File.Exists(path)) File.Replace(tmp, path, null);
        else File.Move(tmp, path);
    }
    void Save() {
        var rows = new List<string>();
        foreach (string b in builtins)
            if (!Items.Exists(x => x.Id == b))
                rows.Add("disable|" + b);
        foreach (var item in Items)
            if (item.Custom)
                rows.Add(item.Id + "|" + item.FileName);
        WriteSettings(file, rows);
    }

    void LoadDiscovery() {
        try {
            string[] rows = File.ReadAllLines(discoveryFile);
            for (int i = 1; i < rows.Length; i++) {
                if (!System.Text.RegularExpressions.Regex.IsMatch(rows[i], @"\Aa[0-9a-f]{15}\z")) return;
                excluded.Add(rows[i]);
            }
            Automatic = rows.Length > 0 && rows[0] == "on";
        } catch (IOException) { }
        catch (UnauthorizedAccessException) { }
    }
    internal void SetAutomatic(bool enabled, bool clearExclusions = false) {
        var rows = new List<string> { enabled ? "on" : "off" };
        if (!clearExclusions) rows.AddRange(excluded);
        WriteSettings(discoveryFile, rows);
        if (clearExclusions) excluded.Clear();
        Automatic = enabled;
    }
    internal void Remove(Entry item) {
        // A manual EXE must not reappear under an automatic ID after removal.
        if (item.Automatic || item.Custom) {
            string id = item.Automatic ? item.Id : ProgramDiscovery.Id(
                discovery.Allowed(item.FileName) ? discovery.WindowImage(item.FileName) : item.FileName);
            if (excluded.Add(id)) {
                try { SetAutomatic(Automatic); }
                catch { excluded.Remove(id); throw; }
            }
        }
        int index = Items.IndexOf(item);
        if (index < 0) return;
        Items.RemoveAt(index);
        try { Save(); }
        catch { Items.Insert(index, item); throw; }
    }

    // Keep all original slots and IDs. A removed standard application or a
    // browser must never become available through a newly discovered alias.
    bool Reserved(string path) {
        string stem = Path.GetFileNameWithoutExtension(path);
        return Array.Exists(builtins, id => String.Equals(stem, id, StringComparison.OrdinalIgnoreCase)) ||
            Browser.IsBrowser(path) ||
            Items.Exists(x => String.Equals(x.FileName, path, StringComparison.OrdinalIgnoreCase));
    }
    static string Row(Entry item) { return item.Id + "|" + item.Name; }
    internal List<Entry> Available() {
        var list = new List<Entry>(Items);
        if (!Automatic) return list;
        // Android checks for ambiguous names with a new LIST before each action.
        // A second version may have appeared since the background vocabulary refresh.
        var detected = discovery.Scan();
        // LIST is one authenticated UDP packet. Allow for base64 and the tag
        // inside Android's 16 KiB receive buffer, including Cyrillic labels.
        int bytes = 0;
        foreach (var item in Items) bytes += Encoding.UTF8.GetByteCount(Row(item)) + 1;
        foreach (var item in detected) {
            if (list.Count >= 128) break;
            if (excluded.Contains(item.Id) || Reserved(item.FileName) ||
                (item.WindowFile != item.FileName && Reserved(item.WindowFile))) continue;
            int size = Encoding.UTF8.GetByteCount(Row(item)) + 1;
            if (bytes + size > 12000) break;
            bytes += size;
            list.Add(item);
        }
        return list;
    }
    Entry Find(string id) {
        if (!Automatic || id == null || id.Length != 16 || id[0] != 'a')
            return Items.Find(x => x.Id == id);
        // A removed shortcut or a closed window must immediately lose access,
        // even if the phone has the ID from an earlier LIST.
        Entry item = Available().Find(x => x.Id == id);
        if (item == null || !discovery.Allowed(item.FileName) ||
            (item.FileName != item.WindowFile && !discovery.Allowed(item.WindowFile))) return null;
        return item;
    }
    public string Catalog() {
        return string.Join(";", Available().ConvertAll(Row).ToArray());
    }

    public bool Launch(string id) {
        var item = Find(id);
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
        var item = Find(id);
        if (item == null) return "MISSING";
        if (id == "files" || id == "browser" ||
            String.Equals(Path.GetFileName(item.FileName), "explorer.exe", StringComparison.OrdinalIgnoreCase) ||
            String.Equals(item.FileName, Application.ExecutablePath, StringComparison.OrdinalIgnoreCase) ||
            Browser.IsBrowser(item.FileName))
            return "UNAVAILABLE";
        if (!File.Exists(item.FileName)) return "MISSING";
        return ProgramWindows.RequestClose(item.WindowFile);
    }

    public void Manage(Form owner) {
        using (var d =
                   new Form { Text = "Голосовое управление программами", ClientSize = new Size(720, 466),
                              StartPosition = FormStartPosition.CenterParent, Font = new Font("Segoe UI", 10),
                              FormBorderStyle = FormBorderStyle.FixedDialog, MaximizeBox = false,
                              MinimizeBox = false }) {
            var automatic = new CheckBox { Text = "Автопоиск программ в меню «Пуск» и открытых окнах",
                                           Checked = Automatic };
            automatic.SetBounds(15, 10, 504, 32);
            d.Controls.Add(automatic);
            var scan = new Button { Text = "Обновить список" };
            scan.SetBounds(525, 10, 180, 34);
            d.Controls.Add(scan);
            var info = new Label { Text = "Доверенные телефоны увидят названия программ и смогут запускать их и запрашивать\n" +
                                         "закрытие одного окна. Уберите из списка то, к чему не хотите давать доступ." };
            info.SetBounds(15, 54, 690, 48);
            d.Controls.Add(info);
            var list = new ListBox { HorizontalScrollbar = true };
            list.SetBounds(15, 105, 690, 250);
            d.Controls.Add(list);
            var summary = new Label { TextAlign = ContentAlignment.MiddleLeft };
            summary.SetBounds(15, 360, 475, 32);
            d.Controls.Add(summary);
            var restore = new Button { Text = "Вернуть скрытые" };
            restore.SetBounds(525, 358, 180, 34);
            d.Controls.Add(restore);
            Action refresh = () => {
                var entries = Available();
                scan.Enabled = Automatic;
                restore.Enabled = Automatic && excluded.Count > 0;
                summary.Text = "Стандартные и свои: " + Items.Count + " из 16    ·    Автопоиск: " +
                    (Automatic ? (entries.Count - Items.Count).ToString() : "выключен");
                list.BeginUpdate();
                list.Items.Clear();
                foreach (var item in entries)
                    list.Items.Add(item);
                list.EndUpdate();
            };
            refresh();
            Action<Action> change = edit => {
                try { edit(); }
                catch (Exception) {
                    MessageBox.Show(d, "Не удалось сохранить список. Проверьте доступ к папке JarvisPublic.");
                }
                automatic.Checked = Automatic;
                refresh();
            };
            automatic.Click += (s, e) => change(() => SetAutomatic(automatic.Checked));
            scan.Click += (s, e) => refresh();
            restore.Click += (s, e) => {
                if (MessageBox.Show(d, "Снова разрешить все найденные программы, которые вы скрыли?",
                                    "Автопоиск", MessageBoxButtons.YesNo) == DialogResult.Yes)
                    change(() => SetAutomatic(true, true));
            };
            var add = new Button { Text = "Добавить EXE" };
            add.SetBounds(15, 410, 172, 38);
            d.Controls.Add(add);
            var remove = new Button { Text = "Убрать из списка" };
            remove.SetBounds(196, 410, 178, 38);
            d.Controls.Add(remove);
            var reset = new Button { Text = "Вернуть стандартные" };
            reset.SetBounds(382, 410, 200, 38);
            d.Controls.Add(reset);
            var done = new Button { Text = "Готово", DialogResult = DialogResult.OK };
            done.SetBounds(590, 410, 115, 38);
            d.Controls.Add(done);
            add.Click += (s, e) => {
                if (Items.Count >= 16) {
                    MessageBox.Show(d, "Все 16 мест для стандартных и своих программ заняты.");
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
                    change(() => {
                        try { Save(); }
                        catch { Items.RemoveAt(Items.Count - 1); throw; }
                    });
                }
            };
            remove.Click += (s, e) => {
                var item = list.SelectedItem as Entry;
                if (item == null)
                    return;
                change(() => Remove(item));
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
                change(() => {
                    var old = new List<Entry>(Items);
                    Items.Clear();
                    Items.AddRange(defaults.Items);
                    Items.AddRange(custom);
                    try { Save(); }
                    catch { Items.Clear(); Items.AddRange(old); throw; }
                });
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
