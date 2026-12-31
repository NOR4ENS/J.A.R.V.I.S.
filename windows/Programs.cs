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
    readonly string file;
    static string Local(string path) {
        return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                            path);
    }

    public Programs(string directory) {
        file = Path.Combine(directory, "programs.txt");
        string x86 = Environment.GetFolderPath(Environment.SpecialFolder.ProgramFilesX86);
        string pf = Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles);
        if (!String.IsNullOrEmpty(x86))
            Add("steam", "Steam", Path.Combine(x86, @"Steam\steam.exe"), false);
        Add("files", "Проводник",
            Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Windows), "explorer.exe"),
            false);
        foreach (string root in new[] { pf, x86 })
            if (!String.IsNullOrEmpty(root)) {
                if (Add("browser", "Firefox", Path.Combine(root, @"Mozilla Firefox\firefox.exe"), false))
                    break;
                if (Add("browser", "Chrome", Path.Combine(root, @"Google\Chrome\Application\chrome.exe"),
                        false))
                    break;
                if (Add("browser", "Edge", Path.Combine(root, @"Microsoft\Edge\Application\msedge.exe"),
                        false))
                    break;
            }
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
        if (File.Exists(file))
            foreach (string row in File.ReadAllLines(file)) {
                string[] pair = row.Split('|');
                if (pair.Length != 2)
                    continue;
                if (pair[0] == "disable")
                    Items.RemoveAll(x => x.Id == pair[1]);
                else if (System.Text.RegularExpressions.Regex.IsMatch(pair[0], "^u[0-9a-f]{12}$"))
                    Add(pair[0], Path.GetFileNameWithoutExtension(pair[1]), pair[1], true);
            }
    }

    static readonly string[] builtins = { "steam",   "files", "browser", "telegram",
                                          "notepad", "calc",  "discord" };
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
        foreach (var item in Items) names.Add(item.Id + "|" + item.Name);
        return string.Join(";", names.ToArray());
    }

    public bool Launch(string id) {
        var item = Items.Find(x => x.Id == id);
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

    public void Manage(Form owner) {
        using (var d = new Form {
            Text = "Программы для голосового запуска", ClientSize = new Size(720, 400),
            StartPosition = FormStartPosition.CenterParent, Font = new Font("Segoe UI", 10),
            FormBorderStyle = FormBorderStyle.FixedDialog, MaximizeBox = false, MinimizeBox = false
        }) {
            var info = new Label {
                Text =
                    "Выберите программы, которые можно запускать с телефона. После изменений обновите список в Jarvis на телефоне."
            };
            info.SetBounds(15, 14, 690, 48);
            d.Controls.Add(info);
            var list = new ListBox { HorizontalScrollbar = true };
            list.SetBounds(15, 65, 690, 255);
            d.Controls.Add(list);
            Action refresh = () => {
                list.Items.Clear();
                foreach (var item in Items) list.Items.Add(item);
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
                    if (!Add("u" + Guid.NewGuid().ToString("N").Substring(0, 12),
                             Path.GetFileNameWithoutExtension(f.FileName), f.FileName, true)) {
                        MessageBox.Show(d, "Выберите локальную программу, которой ещё нет в списке.");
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
                if (custom.Count > 9) {
                    MessageBox.Show(
                        d,
                        "Оставьте не более 9 собственных программ, чтобы хватило места для стандартных.");
                    return;
                }
                File.WriteAllText(file, "");
                var defaults = new Programs(Path.GetDirectoryName(file));
                Items.Clear();
                Items.AddRange(defaults.Items);
                foreach (var item in custom)
                    if (Items.Count < 16)
                        Add(item.Id, item.Name, item.FileName, true);
                Save();
                refresh();
            };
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
                        for (int i = 0; i < 4; i++) b[i] = (byte)(b[i] | ~mask[i]);
                        var mac = net.GetPhysicalAddress().GetAddressBytes();
                        if (mac.Length != 6)
                            continue;
                        return "JRR1|" + ip + "|" + new IPAddress(b) + "|" +
                               BitConverter.ToString(mac).Replace('-', ':') + "|" + key;
                    }
        throw new InvalidOperationException("Проверьте подключение Ethernet.");
    }

    public static Bitmap Encode(string text) {
        using (var gen = new QRCodeGenerator())
        using (var data = gen.CreateQrCode(text, QRCodeGenerator.ECCLevel.M))
        using (var qr = new QRCode(data)) {
            return qr.GetGraphic(7);
        }
    }

    public static Bitmap Cover() {
        // Generate a dummy image so the preview cannot reveal pairing data.
        using (var img = Encode("JARVIS PREVIEW ONLY " + Guid.NewGuid().ToString("N")))
        using (var tiny = new Bitmap(img, 21, 21)) {
            return new Bitmap(tiny, 126, 126);
        }
    }

    public static void Show(Form parent, string data) {
        using (var popup = new Form {
            Text = "Подключение телефона", ClientSize = new Size(398, 442),
            StartPosition = FormStartPosition.CenterParent, BackColor = Color.White,
            FormBorderStyle = FormBorderStyle.FixedDialog, MaximizeBox = false, MinimizeBox = false
        })
        using (var code = Encode(data))
        using (var timer = new System.Windows.Forms.Timer { Interval = 1000 }) {
            var pic = new PictureBox { Image = code, SizeMode = PictureBoxSizeMode.CenterImage };
            pic.SetBounds(4, 0, 390, 378);
            popup.Controls.Add(pic);
            var hide = new Button { Text = "Скрыть код   ·   45 с", Font = new Font("Segoe UI", 11) };
            hide.SetBounds(28, 382, 342, 42);
            popup.Controls.Add(hide);
            int left = 45;
            timer.Tick += (s, e) => {
                if (--left <= 0)
                    popup.Close();
                else
                    hide.Text = "Скрыть код   ·   " + left + " с";
            };
            hide.Click += (s, e) => popup.Close();
            popup.Deactivate += (s, e) => popup.Close();
            timer.Start();
            popup.ShowDialog(parent);
        }
    }
}
