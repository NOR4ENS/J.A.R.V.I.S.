using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Runtime.InteropServices;
using System.Text.RegularExpressions;
using System.Windows.Forms;
using Microsoft.Win32;

sealed class BrowserSettings {
    sealed class Choice {
        public readonly string Id, Name, Path, Profile;
        public Choice(string id, string name, string path, string profile) {
            Id = id;
            Name = name;
            Path = path;
            Profile = profile;
        }
        public override string ToString() {
            return Name;
        }
    }
    readonly string settings;
    readonly List<Choice> options = new List<Choice>();
    volatile Choice choice;
    public string Label {
        get { return choice.Name; }
    }
    // Registry commands contain switches and URL placeholders. Only retain
    // a local executable. Never pass the registered arguments to a shell.
    internal static string Executable(string command) {
        if (String.IsNullOrWhiteSpace(command) || command.Length > 4096) return null;
        string full = Environment.ExpandEnvironmentVariables(command).Trim();
        var pair = Regex.Match(full, @"\A(?:""([^""]+\.exe)""|([a-z]:\\[^""]*?\.exe))(?:\s|\z)",
            RegexOptions.IgnoreCase | RegexOptions.CultureInvariant);
        if (!pair.Success) return null;
        string path = pair.Groups[1].Success ? pair.Groups[1].Value : pair.Groups[2].Value;
        if (!Regex.IsMatch(path, @"\A[a-zA-Z]:\\") || path.Substring(2).Contains(":") ||
            path.IndexOfAny(Path.GetInvalidPathChars()) >= 0 || path.Contains("\\..\\")) return null;
        try {
            path = Path.GetFullPath(path);
            if (new DriveInfo(path.Substring(0, 3)).DriveType == DriveType.Network) return null;
            return File.Exists(path) ? path : null;
        } catch { return null; }
    }
    internal static string Value(RegistryKey root, string sub, string name) {
        try {
            using (var key = root.OpenSubKey(sub))
                return key == null ? null : key.GetValue(name) as string;
        } catch (Exception) { return null; }
    }
    static string Handler(string progId) {
        if (String.IsNullOrEmpty(progId) || progId.Contains("\\") || progId.Length > 250) return null;
        return Executable(Value(Registry.ClassesRoot, progId + @"\shell\open\command", ""));
    }
    static string DefaultPath() {
        return Handler(Value(Registry.CurrentUser,
            @"Software\Microsoft\Windows\Shell\Associations\UrlAssociations\https\UserChoice", "ProgId"));
    }
    Choice AddBrowser(string path, string label, bool manual) {
        if (path == null || !File.Exists(path)) return null;
        var old = options.Find(c => String.Equals(c.Path, path, StringComparison.OrdinalIgnoreCase));
        if (old != null) return old;
        string exe = Path.GetFileNameWithoutExtension(path);
        if (String.Equals(exe, "iexplore", StringComparison.OrdinalIgnoreCase)) return null;
        if (String.IsNullOrWhiteSpace(label) || label.StartsWith("@", StringComparison.Ordinal)) label = exe;
        label = Regex.Replace(label, @"[\p{Cc}\p{Cf}]", "").Trim();
        if (label.Length > 65) label = exe;
        var item = new Choice("exe:" + path, label + (manual ? " · вручную" : ""), path, null);
        options.Add(item);
        return item;
    }
    void Discover(RegistryHive hive, RegistryView view) {
        try {
            using (var root = RegistryKey.OpenBaseKey(hive, view)) {
                const string clients = @"Software\Clients\StartMenuInternet";
                using (var browserKeys = root.OpenSubKey(clients)) {
                    if (browserKeys != null) foreach (string name in browserKeys.GetSubKeyNames()) {
                        string sub = clients + "\\" + name;
                        AddBrowser(Executable(Value(root, sub + @"\shell\open\command", "")),
                            Value(root, sub, ""), false);
                    }
                }
                using (var registered = root.OpenSubKey(@"Software\RegisteredApplications")) {
                    if (registered == null) return;
                    foreach (string label in registered.GetValueNames()) {
                        string sub = registered.GetValue(label) as string;
                        if (String.IsNullOrEmpty(sub)) continue;
                        string id = Value(root, sub + @"\URLAssociations", "https");
                        if (String.IsNullOrEmpty(id) || String.IsNullOrEmpty(Value(root, sub + @"\URLAssociations", "http"))) continue;
                        AddBrowser(Handler(id), label, false);
                    }
                }
            }
        } catch (Exception) {
            // Some vendors protect their Capabilities key. Keep the remaining sources.
        }
    }
    public int Count { get { return options.Count; } }
    internal bool IsBrowser(string path) {
        // Portable copies may be added as custom EXEs without registering
        // themselves as URL handlers in Windows.
        return options.Exists(c => String.Equals(c.Path, path, StringComparison.OrdinalIgnoreCase)) ||
            Regex.IsMatch(Path.GetFileName(path),
                @"\A(?:chrome|msedge|firefox|brave|vivaldi|opera|browser|iexplore|chromium)\.exe\z",
                RegexOptions.IgnoreCase | RegexOptions.CultureInvariant);
    }
    static string Program(string relative) {
        foreach (Environment.SpecialFolder known in new[] {
                     Environment.SpecialFolder.ProgramFiles, Environment.SpecialFolder.ProgramFilesX86,
                     Environment.SpecialFolder.LocalApplicationData
                 }) {
            string test = System.IO.Path.Combine(Environment.GetFolderPath(known), relative);
            if (File.Exists(test))
                return test;
        }
        return null;
    }
    public BrowserSettings(string dir) {
        settings = Path.Combine(dir, "browser.txt");
        Refresh();
    }
    void Refresh() {
        options.Clear();
        options.Add(new Choice("default", "По умолчанию в Windows", null, null));
        // Keep existing profile IDs. Registry discovery below is independent of vendor.
        foreach (string vendor in new[] { @"Microsoft\Edge", @"Google\Chrome" }) {
            string name = vendor.Contains("Edge") ? "Edge" : "Chrome";
            string path = Program(vendor + @"\Application\" + (name == "Edge" ? "msedge.exe" : "chrome.exe"));
            if (path == null)
                continue;
            options.Add(new Choice(name, name + " · последний профиль", path, null));
            string data =
                Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                             vendor, "User Data");
            try {
                foreach (string folder in Directory.GetDirectories(data)) {
                    string profile = Path.GetFileName(folder);
                    if (Regex.IsMatch(profile, @"\A(Default|Profile [0-9]+)\z"))
                        options.Add(new Choice(name + "/" + profile, name + " · " + profile, path, profile));
                }
            } catch (IOException) {
            } catch (UnauthorizedAccessException) {
            }
        }
        string appData = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
        string store =
            Path.Combine(appData, @"Microsoft\WindowsApps\Mozilla.Firefox_n80bbvh6b1yt2\firefox.exe");
        AddFirefox("FirefoxStore", "Firefox · Microsoft Store", store,
                   Path.Combine(appData, @"Packages\Mozilla.Firefox_n80bbvh6b1yt2\LocalCache\Roaming"));
        AddFirefox("Firefox", "Firefox · Windows", Program(@"Mozilla Firefox\firefox.exe"),
                   Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData));
        foreach (var hive in new[] { RegistryHive.CurrentUser, RegistryHive.LocalMachine })
            foreach (var view in new[] { RegistryView.Registry64, RegistryView.Registry32 }) Discover(hive, view);
        AddBrowser(DefaultPath(), null, false);
        Choice preferred = options[0];
        string saved = File.Exists(settings) ? File.ReadAllText(settings) : preferred.Id;
        if (saved.StartsWith("exe:", StringComparison.Ordinal))
            choice = AddBrowser(Executable("\"" + saved.Substring(4) + "\""), null, true) ?? preferred;
        else choice = options.Find(x => x.Id == saved) ?? preferred;
    }
    void AddFirefox(string id, string label, string executable, string roaming) {
        if (String.IsNullOrEmpty(executable) || !File.Exists(executable))
            return;
        options.Add(new Choice(id, label, executable, null));
        string ini = Path.Combine(roaming, @"Mozilla\Firefox\profiles.ini");
        try {
            if (File.Exists(ini))
                foreach (string row in File.ReadAllLines(ini)) {
                    if (!Regex.IsMatch(row, @"\AName=[\p{L}\p{N} _.-]{1,64}\z"))
                        continue;
                    string name = row.Substring(5);
                    options.Add(new Choice(id + "/" + name, label + " · " + name, executable, name));
                }
        } catch (IOException) {
        } catch (UnauthorizedAccessException) {
        }
    }
    [DllImport("user32.dll")]
    static extern bool SetForegroundWindow(IntPtr handle);
    [DllImport("user32.dll")]
    static extern bool ShowWindowAsync(IntPtr handle, int show);
    [DllImport("user32.dll")]
    static extern bool IsIconic(IntPtr handle);
    static string DefaultProcess() {
        string path = DefaultPath();
        return path == null ? "" : Path.GetFileNameWithoutExtension(path).ToLowerInvariant();
    }
    public bool Launch(string url) {
        Choice selected = choice;
        if (url != null && !url.StartsWith("https://www.youtube.com/", StringComparison.Ordinal))
            return false;
        try {
            if (selected.Profile == null && url == null) {
                string processName = selected.Path == null ? DefaultProcess()
                                                           : Path.GetFileNameWithoutExtension(selected.Path);
                if (processName.Length > 0)
                    foreach (Process process in Process.GetProcessesByName(processName))
                        using (process) {
                            IntPtr window = process.MainWindowHandle;
                            if (window == IntPtr.Zero)
                                continue;
                            if (selected.Path != null && !selected.Id.StartsWith("Firefox", StringComparison.Ordinal)) {
                                try {
                                    if (!String.Equals(process.MainModule.FileName, selected.Path, StringComparison.OrdinalIgnoreCase)) continue;
                                } catch { continue; }
                            }
                            if (selected.Id.StartsWith("Firefox", StringComparison.Ordinal)) {
                                try {
                                    bool packaged = process.MainModule.FileName.IndexOf(
                                                        @"\WindowsApps\Mozilla.Firefox_",
                                                        StringComparison.OrdinalIgnoreCase) >= 0;
                                    if (packaged !=
                                        selected.Id.StartsWith("FirefoxStore", StringComparison.Ordinal))
                                        continue;
                                } catch {
                                    continue;
                                }
                            }
                            if (IsIconic(window))
                                ShowWindowAsync(window, 9);
                            SetForegroundWindow(window);
                            return true;
                        }
            }
            if (selected.Path == null && url == null) {
                string name = DefaultProcess();
                Choice known = options.Find(x => x.Profile == null && x.Path != null &&
                                                 Path.GetFileNameWithoutExtension(x.Path) == name);
                if (known != null)
                    selected = known;
            }
            if (selected.Path == null) {
                using (Process p = Process.Start(new ProcessStartInfo(
                           url ?? "https://www.google.com/") { UseShellExecute = true })) return true;
            }
            string argument =
                selected.Profile == null
                    ? ""
                    : (selected.Id.StartsWith("Firefox", StringComparison.Ordinal) ? "-P "
                                                                                   : "--profile-directory=") +
                          "\"" + selected.Profile + "\" ";
            if (url != null)
                argument += "\"" + url + "\"";
            using (Process p = Process.Start(new ProcessStartInfo(selected.Path, argument) {
                UseShellExecute = false, WorkingDirectory = Path.GetDirectoryName(selected.Path)
            })) return p != null;
        } catch {
            return false;
        }
    }
    public string Youtube(PcAction action) {
        string browserPath = choice.Path ?? DefaultPath();
        string processName = Path.GetFileNameWithoutExtension(browserPath) ?? "";
        string result = NativeHost.Request(action, browserPath);
        if (result != null)
            return result;
        string url = action.YoutubeUrl();
        if (url == null)
            return "BROWSEREXT";
        if (action.Kind == "youtube_play" && NativeHost.Registered() && processName.Length != 0 &&
            Process.GetProcessesByName(processName).Length == 0) {
            if (!Launch(null))
                return "UNAVAILABLE";
            for (int i = 0; i < 12; i++) {
                System.Threading.Thread.Sleep(150);
                result = NativeHost.Request(action, browserPath);
                if (result != null)
                    return result;
            }
        }
        if (!Launch(url))
            return "UNAVAILABLE";
        return action.Kind == "youtube_play" ? "RESULTS" : "OK";
    }
    public void Configure(Form owner) {
        using (var dialog =
                   new Form { Text = "Браузер и YouTube", ClientSize = new Size(532, 445),
                              StartPosition = FormStartPosition.CenterParent, Font = new Font("Segoe UI", 10),
                              FormBorderStyle = FormBorderStyle.FixedDialog, MaximizeBox = false,
                              MinimizeBox = false }) {
            Label help = new Label { Text = "Для команды «Браузер» и ссылок YouTube. Чтобы использовать " +
                                            "привычный профиль, выберите его в списке." };
            help.SetBounds(18, 15, 495, 49);
            dialog.Controls.Add(help);
            var list = new ComboBox { DropDownStyle = ComboBoxStyle.DropDownList };
            list.SetBounds(18, 68, 492, 30);
            dialog.Controls.Add(list);
            var pathHint = new Label { AutoEllipsis = true, UseMnemonic = false };
            pathHint.SetBounds(18,103,495,33);
            dialog.Controls.Add(pathHint);
            list.SelectedIndexChanged += (s,e) => {
                var current = list.SelectedItem as Choice;
                if (current != null) pathHint.Text = current.Path ?? DefaultPath() ?? "Системная ассоциация HTTPS";
            };
            Action populate = () => {
                list.Items.Clear();
                foreach (var option in options) list.Items.Add(option);
                list.SelectedItem = choice;
            };
            Refresh();
            populate();
            var refresh = new Button { Text = "Искать заново" };
            refresh.SetBounds(18, 142, 235, 38);
            dialog.Controls.Add(refresh);
            refresh.Click += (s,e) => { Refresh(); populate(); };
            var manual = new Button { Text = "Выбрать EXE…" };
            manual.SetBounds(270, 142, 240, 38);
            dialog.Controls.Add(manual);
            manual.Click += (s,e) => {
                using (var f = new OpenFileDialog { Title = "Выберите исполняемый файл браузера",
                    Filter = "Браузер Windows|*.exe", CheckFileExists = true, Multiselect = false }) {
                    if (f.ShowDialog(dialog) != DialogResult.OK) return;
                    Choice item = AddBrowser(Executable("\"" + f.FileName + "\""), null, true);
                    if (item == null) { pathHint.Text = "Выберите локальный EXE браузера."; return; }
                    if (!list.Items.Contains(item)) list.Items.Add(item);
                    list.SelectedItem = item;
                }
            };
            var note = new Label { Text = "Для выбора роликов и управления плеером подключите расширение в " +
                                          "одном профиле. Кнопка ниже зарегистрирует локальный модуль в " +
                                          "Windows для текущего пользователя. Поиск работает и без него." };
            note.SetBounds(18, 196, 495, 90);
            dialog.Controls.Add(note);
            var connect = new Button { Text = "Подключить модуль" };
            connect.SetBounds(18, 292, 235, 38);
            dialog.Controls.Add(connect);
            var remove = new Button { Text = "Отключить модуль" };
            remove.SetBounds(270, 292, 240, 38);
            dialog.Controls.Add(remove);
            var status = new Label { Text = NativeHost.Registered()
                                                ? "Модуль зарегистрирован. Установите расширение в браузере."
                                                : "Модуль не зарегистрирован." };
            status.SetBounds(18, 340, 495, 42);
            dialog.Controls.Add(status);
            connect.Click += (s, e) => {
                try {
                    NativeHost.Register(true);
                    status.Text = "Готово. Загрузите расширение из папки Browser в браузере.";
                } catch (Exception ex) {
                    status.Text = ex.Message;
                }
            };
            remove.Click += (s, e) => {
                try {
                    NativeHost.Register(false);
                    status.Text = "Регистрация удалена. Отключите расширение в браузере.";
                } catch (Exception ex) {
                    status.Text = ex.Message;
                }
            };
            var save = new Button { Text = "Сохранить выбор" };
            save.SetBounds(270, 390, 240, 38);
            dialog.Controls.Add(save);
            save.Click += (s, e) => {
                try {
                    Choice next = (Choice)list.SelectedItem;
                    File.WriteAllText(settings, next.Id);
                    choice = next;
                    dialog.Close();
                } catch (Exception ex) {
                    status.Text = ex.Message;
                }
            };
            JarvisPC.Style(dialog);
            dialog.ShowDialog(owner);
        }
    }
}
