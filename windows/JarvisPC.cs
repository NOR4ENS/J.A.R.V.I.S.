using System;
using System.Drawing;
using System.Windows.Forms;
using System.IO;
using System.Text;
using System.Diagnostics;
using System.Collections.Generic;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Threading;
using System.Threading.Tasks;

[assembly:System.Runtime.Versioning.TargetFramework(".NETFramework,Version=v4.8")]
[assembly:System.Reflection.AssemblyTitle("J.A.R.V.I.S. PC")]
[assembly:System.Reflection.AssemblyProduct("J.A.R.V.I.S.")]
[assembly:System.Reflection.AssemblyVersion("0.5.3.0")]
[assembly:System.Reflection.AssemblyFileVersion("0.5.3.0")]

class Protocol {
    public static string Tag(string k, string msg) {
        using (var h = new HMACSHA256(Encoding.ASCII.GetBytes(k))) return Convert.ToBase64String(
            h.ComputeHash(Encoding.ASCII.GetBytes(msg)));
    }

    public static string CatalogReply(string key, string request, string names) {
        string data = Convert.ToBase64String(Encoding.UTF8.GetBytes(names));
        return Tag(key, "DATA " + request + " " + data) + " " + data;
    }

    public static bool WrongClock(string msg, string key, long now) {
        var fields = msg.Split(' ');
        long t;
        if (fields.Length != 4 || !long.TryParse(fields[1], out t) || (t >= now - 45 && t <= now + 45))
            return false;
        var expected = Tag(key, string.Join(" ", fields, 0, 3));
        if (expected.Length != fields[3].Length) return false;
        int diff = 0;
        for (int i = 0; i < expected.Length; i++) diff |= expected[i] ^ fields[3][i];
        return diff == 0;
    }
    readonly Dictionary<string, long> seen = new Dictionary<string, long>();
    public string Check(string msg, string key, long now) {
        string[] a = msg.Split(' ');
        long t;
        Guid g;
        if (a.Length != 4 ||
            (a[0] != "PING" && a[0] != "OFF" && a[0] != "LIST" &&
             !System.Text.RegularExpressions.Regex.IsMatch(a[0], @"\A(?:OPEN|CLOSE):[a-z0-9]{1,16}\z") &&
             !a[0].StartsWith("JOIN:", StringComparison.Ordinal) &&
             !a[0].StartsWith("SYNC:", StringComparison.Ordinal) && PcAction.Parse(a[0]) == null) ||
            !long.TryParse(a[1], out t) || t < now - 45 || t > now + 45 ||
            !Guid.TryParseExact(a[2], "D", out g))
            return null;
        string payload = string.Join(" ", a, 0, 3), tag = Tag(key, payload);
        if (a[3].Length != tag.Length)
            return null;
        int diff = 0;
        for (int i = 0; i < tag.Length; i++)
            diff |= tag[i] ^ a[3][i];
        if (diff != 0)
            return null;
        foreach (string id in new List<string>(seen.Keys))
            if (seen[id] < now)
                seen.Remove(id);
        if (seen.ContainsKey(a[2]))
            return null;
        seen[a[2]] = t + 46;
        return Tag(key, "OK " + payload);
    }
}

partial class JarvisPC : Form {
    readonly Label status = new Label();
    readonly Button cancel = new JarvisButton();
    readonly System.Windows.Forms.Timer timer = new System.Windows.Forms.Timer();
    readonly Protocol auth = new Protocol();
    volatile UdpClient socket;
    volatile bool closed;
    string key, claimKey, claimVerb;
    bool claimDenied;
    DateTime claimUntil;
    int left;
    static string Key() {
        byte[] k = new byte[10];
        using (var rng = RandomNumberGenerator.Create()) rng.GetBytes(k);
        return BitConverter.ToString(k).Replace("-", "");
    }

    static readonly string folderPath = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "JarvisPublic");
    readonly System.Windows.Forms.Timer retry = new System.Windows.Forms.Timer { Interval = 1000 };
    // A background startup and a PING need neither application nor browser discovery.
    Programs programList;
    Programs programs {
        get { return programList ?? (programList = new Programs(folderPath)); }
    }
    DesktopActions desktop;
    DesktopActions actions {
        get { return desktop ?? (desktop = new DesktopActions(programs)); }
    }
    readonly ComboBox ips = new ComboBox { DropDownStyle = ComboBoxStyle.DropDownList };
    readonly Button enable = new JarvisButton { Text = "Разрешить связь", BackColor = Color.Aquamarine,
                                                ForeColor = Color.Black, FlatStyle = FlatStyle.Flat };
    readonly Button apps = new JarvisButton { Text = "Разрешённые программы", FlatStyle = FlatStyle.Flat };
    readonly Button showCode =
        new JarvisButton { Text = "Показать QR-код", Enabled = false, FlatStyle = FlatStyle.Flat };
    IPAddress bound;
    readonly Dictionary<IPAddress, Tuple<string, IPAddress>> networks =
        new Dictionary<IPAddress, Tuple<string, IPAddress>>();
    IPAddress MaskFor(IPAddress ip) {
        return networks[ip].Item2;
    }

    public static bool SameNetwork(IPAddress remote, IPAddress local, IPAddress mask) {
        var r = remote.GetAddressBytes();
        var l = local.GetAddressBytes();
        var m = mask.GetAddressBytes();
        if (r.Length != 4 || l.Length != 4 || m.Length != 4 || mask.Equals(IPAddress.Any))
            return false;
        for (int i = 0; i < 4; i++)
            if ((r[i] & m[i]) != (l[i] & m[i]))
                return false;
        return true;
    }

    string savedAddress, savedAdapter;
    string Adapter(IPAddress ip) {
        return networks.ContainsKey(ip) ? networks[ip].Item1 : null;
    }

    void RefreshAddresses() {
        var prev = ips.SelectedItem as string;
        networks.Clear();
        foreach (var net in NetworkInterface.GetAllNetworkInterfaces())
            if (net.OperationalStatus == OperationalStatus.Up &&
                net.GetPhysicalAddress().GetAddressBytes().Length == 6)
                foreach (var item in net.GetIPProperties().UnicastAddresses) {
                    if (item.Address.AddressFamily != AddressFamily.InterNetwork || item.IPv4Mask == null ||
                        item.IPv4Mask.Equals(IPAddress.Any))
                        continue;
                    var b = item.Address.GetAddressBytes();
                    if (b[0] == 10 || (b[0] == 172 && b[1] >= 16 && b[1] < 32) ||
                        (b[0] == 192 && b[1] == 168))
                        networks[item.Address] = Tuple.Create(net.Id, item.IPv4Mask);
                }
        ips.Items.Clear();
        foreach (var ip in networks.Keys)
            ips.Items.Add(ip.ToString());
        if (ips.Items.Count > 0)
            ips.SelectedIndex = Math.Max(0, ips.Items.IndexOf(prev ?? savedAddress ?? ""));
    }

    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool SetHandleInformation(IntPtr handle, uint mask, uint flags);
    const uint HandleFlagInherit = 1;

    void Connect(IPAddress ip, bool automatic) {
        if (socket != null)
            return;
        try {
            if (!automatic)
                RefreshAddresses();
            var adapter = Adapter(ip);
            if (adapter == null || !ips.Items.Contains(ip.ToString()) ||
                (automatic && !String.Equals(adapter, savedAdapter, StringComparison.OrdinalIgnoreCase))) {
                if (!automatic)
                    status.Text = "Адрес недоступен. Выберите действующую домашнюю сеть.";
                return;
            }
            var mask = MaskFor(ip);
            var udp = new UdpClient(AddressFamily.InterNetwork);
            try {
                // On .NET Framework a launched app can otherwise keep our port bound after we exit.
                if (!SetHandleInformation(udp.Client.Handle, HandleFlagInherit, 0))
                    throw new System.ComponentModel.Win32Exception(Marshal.GetLastWin32Error());
                udp.ExclusiveAddressUse = true;
                udp.Client.Bind(new IPEndPoint(ip, 45173));
            } catch {
                udp.Close();
                throw;
            }
            socket = udp;
            bound = ip;
            retry.Stop();
            ips.SelectedItem = ip.ToString();
            enable.Enabled = true;
            ips.Enabled = false;
            enable.Text = "Остановить приём команд";
            enable.BackColor = PanelColor;
            enable.ForeColor = Ink;
            netState.Text = "●   Приём команд включён";
            netState.ForeColor = Accent;
            status.Text = phones.Devices.Length > 0
                              ? "Сеть сохранена. Доверенные телефоны могут отправлять команды."
                              : "На Android нажмите «Подключить по QR-коду». Затем сверьте код на обоих " +
                                "устройствах и подтвердите телефон здесь.";
            new Thread(new ThreadStart(() => Serve(ip, mask, udp))) { IsBackground = true }.Start();
            tray.Status("Приём команд включён");
            Preview();
            if (!automatic)
                File.WriteAllLines(Path.Combine(folderPath, "network.txt"), new[] { ip.ToString(), adapter });
        } catch (SocketException ex) {
            if (ex.SocketErrorCode == SocketError.AddressAlreadyInUse ||
                ex.SocketErrorCode == SocketError.AccessDenied) {
                tray.Status("Порт связи недоступен");
                status.Text = "UDP 45173 занят или недоступен. Проверьте другую копию Jarvis PC и правила брандмауэра.";
            } else {
                status.Text = ex.Message;
            }
        } catch (Exception ex) {
            status.Text = ex.Message;
        }
    }

    void RestoreNetwork() {
        if (closed || socket != null)
            return;
        try {
            RefreshAddresses();
        } catch (NetworkInformationException) {
            status.Text = "Ожидаю подключения к домашней сети.";
            return;
        }
        IPAddress ip;
        if (IPAddress.TryParse(savedAddress, out ip))
            Connect(ip, true);
    }

    readonly PictureBox art =
        new PictureBox { SizeMode = PictureBoxSizeMode.Zoom, BackColor = Color.FromArgb(16, 32, 47) };
    readonly Label netState = new Label(), pairing = new Label();
    readonly Button trust = new JarvisButton(), deny = new JarvisButton(), devicesButton = new JarvisButton(),
                    browser = new JarvisButton();
    readonly CheckBox check = new CheckBox { Text = "Показать" };
    readonly System.Windows.Forms.Timer hideTimer = new System.Windows.Forms.Timer { Interval = 1000 };
    readonly TrustedPhones phones;
    string qrData;
    int reveal;
    DateTime hideAt;
    TrustedPhones.Phone displayed;
    void Picture(Image img) {
        var old = art.Image;
        art.Image = img;
        if (old != null)
            old.Dispose();
    }
    void HideCode() {
        reveal = 0;
        key = qrData = null;
        check.Checked = check.Enabled = false;
        keyBox.Clear();
        showCode.Text = "Показать QR-код";
        if (art.Image == null || art.Image.Tag == null) Picture(PairCode.Cover(null));
    }
    void Preview() {
        if (!Visible) return;
        HideCode();
        showCode.Enabled = bound != null && left == 0 && displayed == null;
    }
    void RevealCode() {
        if (reveal > 0) { HideCode(); return; }
        if (bound == null || left > 0 || displayed != null) return;
        try {
            key = Key();
            qrData = PairCode.ForAddress(bound, key);
            Picture(PairCode.Encode(qrData));
            reveal = 60;
            hideAt = DateTime.UtcNow.AddSeconds(60);
            keyBox.Text = key;
            check.Enabled = true;
            showCode.Text = "Скрыть QR-код   ·   60 с";
        } catch (Exception err) { HideCode(); status.Text = err.Message; }
    }
    string Enroll(string command, string msg, long time) {
        var now = DateTime.UtcNow;
        if (left != 0) return null;
        // Claim the open invitation on the first valid enrollment. Only that exact
        // public key and device name may poll after hiding, denial or approval.
        string token = command == claimVerb && now < claimUntil ? claimKey :
            (reveal > 0 && now < hideAt ? key : null);
        if (token == null) return null;
        if (auth.Check(msg, token, time) == null) {
            if (Protocol.WrongClock(msg, token, time)) return Protocol.Tag(token, "CLOCK " + msg);
            return null;
        }
        string state = token == claimKey && phones.Pending == null && claimDenied
            ? "DENIED" : phones.Join(command, now);
        if (state == "WAIT" && token == key) {
            claimDenied = false;
            claimVerb = command;
            claimKey = token;
            claimUntil = now.AddSeconds(180);
            HideCode();
        }
        if (displayed != phones.Pending) {
            RefreshPhones();
            if (displayed != null) {
                SelectPage(0);
                ShowPanel();
                status.Text = "Сравните 8 знаков на обоих экранах перед подтверждением.";
            }
        }
        return Protocol.Tag(token, "JOIN " + msg + " " + state) + " " + state;
    }
    void RefreshPhones() {
        displayed = phones.Pending;
        bool waiting = displayed != null;
        devicesButton.Text = "Доверенные телефоны   ·   " + phones.Devices.Length;
        pairing.Text = waiting
                           ? "Сверьте код  ·  " + displayed.Id.Substring(0, 8) + "\n" + displayed.Name
                           : "QR-код действует 60 секунд для одного телефона. При каждом показе код меняется. Привязка сохранится.";
        pairing.ForeColor = waiting ? Accent : Muted;
        trust.Visible = deny.Visible = waiting;
        devicesButton.Visible = !waiting;
        showCode.Enabled = !waiting && bound != null && left == 0;
        PhoneChoices();
        if (waiting) {
            HideCode();
            check.Checked = false;
        }
    }
    void ManagePhones() {
        using (var d =
                   new Form { Text = "Доверенные телефоны", StartPosition = FormStartPosition.CenterParent,
                              ClientSize = new Size(490, 325), Font = new Font("Segoe UI", 10),
                              FormBorderStyle = FormBorderStyle.FixedDialog, MaximizeBox = false,
                              MinimizeBox = false }) {
            var info = new Label();
            info.SetBounds(18, 15, 454, 60);
            d.Controls.Add(info);
            var list = new ListBox { HorizontalScrollbar = true };
            list.SetBounds(18, 80, 454, 174);
            d.Controls.Add(list);
            var remove = new Button { Text = "Отозвать доступ" };
            remove.SetBounds(18, 266, 213, 40);
            d.Controls.Add(remove);
            var close = new Button { Text = "Готово", DialogResult = DialogResult.OK };
            close.SetBounds(250, 266, 222, 40);
            d.Controls.Add(close);
            Action refresh = () => {
                list.Items.Clear();
                foreach (var p in phones.Devices)
                    list.Items.Add(p);
                info.Text = list.Items.Count == 0
                                ? "Пока нет доверенных телефонов. Откройте QR-код и отсканируйте его в " +
                                  "приложении Android."
                                : "Эти телефоны могут управлять ПК без повторного запроса. После отзыва " +
                                  "для команд нужно заново подтвердить телефон.";
                remove.Enabled = list.Items.Count != 0;
                if (remove.Enabled)
                    list.SelectedIndex = 0;
            };
            remove.Click += (s, e) => {
                var p = list.SelectedItem as TrustedPhones.Phone;
                if (p == null)
                    return;
                if (MessageBox.Show(d, "Отключить «" + p + "»?", "Отозвать доступ", MessageBoxButtons.YesNo,
                                    MessageBoxIcon.Question,
                                    MessageBoxDefaultButton.Button2) != DialogResult.Yes)
                    return;
                try {
                    if (profiles.Phone == p.Id) {
                        profiles.Save(profiles.Profile, "", profiles.Revision);
                        ProfileChanged();
                    }
                    phones.Revoke(p, DateTime.UtcNow);
                    refresh();
                    RefreshPhones();
                    status.Text = "Доступ телефона отозван.";
                } catch (Exception err) {
                    info.Text = err.Message;
                }
            };
            refresh();
            Style(d);
            d.ShowDialog(this);
        }
    }
    readonly Tray tray;
    readonly Button toTray = new JarvisButton();
    bool quitting, restoring;
    public JarvisPC(Tray tray) : this(tray, UpdateFeed.Fetch, tray.NotifyUpdate) { }
    internal JarvisPC(Tray tray, Func<Task<Version>> checkVersion, Action<Version> notify) {
        this.tray = tray;
        fetchUpdate = checkVersion;
        notifyUpdate = notify;
        tray.Attach(this);
        Text = "J.A.R.V.I.S. PC";
        Directory.CreateDirectory(folderPath);
        phones = new TrustedPhones(folderPath);
        profiles = new ProfileSync(folderPath);
        string file = Path.Combine(folderPath, "network.txt");
        if (File.Exists(file)) {
            string[] rows = File.ReadAllLines(file);
            if (rows.Length == 2) {
                savedAddress = rows[0];
                savedAdapter = rows[1];
            }
        }
        LayoutShell();
        showCode.Click += (s,e) => RevealCode();
        Deactivate += (s,e) => { HideCode(); MaskApi(); };
        devicesButton.Click += (s, e) => ManagePhones();
        trust.Click += (s, e) => {
            try {
                status.Text = phones.Approve(displayed, DateTime.UtcNow)
                                  ? "Телефон добавлен. Дождитесь подтверждения на Android."
                                  : "Запрос истёк. Подключитесь ещё раз.";
                RefreshPhones();
            } catch (Exception err) {
                status.Text = err.Message;
            }
        };
        deny.Click += (s, e) => {
            claimDenied = true;
            phones.Deny(DateTime.UtcNow);
            RefreshPhones();
            status.Text = "Запрос отклонён.";
        };
        RefreshPhones();
        apps.Click += (s, e) => {
            try {
                programs.Manage(this);
            } catch (Exception err) {
                status.Text = err.Message;
            }
        };
        browser.AutoEllipsis = true;
        browser.Click += (s, e) => {
            try {
                programs.Browser.Configure(this);
                browser.Text = "Браузер и YouTube   ·   " + programs.Browser.Label;
            } catch (Exception err) {
                status.Text = err.Message;
            }
        };
        toTray.Click += (s, e) => HidePanel();
        autoStart.Enabled = false;
        Shown += (s,e) => {
            try { browser.Text = "Браузер и YouTube   ·   " + programs.Browser.Label; }
            catch { status.Text = "Не удалось прочитать настройки браузера. Проверьте папку JarvisPublic."; }
        };
        startupCheck = async () => {
            try {
                bool active = await System.Threading.Tasks.Task.Run(() => SignIn.Migrate(StartupName));
                if (!closed) {
                    autoStart.Checked = active;
                    autoStart.Enabled = true;
                }
            } catch (Exception err) {
                if (!closed && left == 0 && displayed == null)
                    status.Text = err.Message;
            }
        };
        autoStart.Click += (s, e) => {
            try {
                SignIn.Set(StartupName, autoStart.Checked);
                status.Text = !autoStart.Checked ? "Автозапуск этой версии отключён."
                    : SignIn.DisabledByWindows(StartupName) ? "Запись создана, но отключена в Windows. Включите её в диспетчере задач."
                    : "Добавлено в «Автозагрузка приложений» диспетчера задач. Запуск в трее при входе.";
            } catch (Exception ex) {
                autoStart.Checked = !autoStart.Checked;
                status.Text = ex.Message;
            }
        };
        cancel.Click += (s, e) => {
            timer.Stop();
            left = 0;
            LockControls(false);
            status.Text = "Выключение отменено. Связь разрешена.";
        };
        timer.Interval = 1000;
        timer.Tick += (s, e) => {
            if (--left > 0) {
                ShowTime();
                return;
            }
            timer.Stop();
            LockControls(false);
            status.Text = "Запрошено завершение работы Windows.";
            try {
                Process.Start(
                    new ProcessStartInfo(Path.Combine(Environment.SystemDirectory, "shutdown.exe"),
                                         "/s /t 0") { UseShellExecute = false, CreateNoWindow = true });
            } catch (Exception err) {
                status.Text = err.Message;
            }
        };
        hideTimer.Tick += (s, e) => {
            RefreshVoice();
            if (reveal == 1 || reveal > 0 && DateTime.UtcNow >= hideAt)
                HideCode();
            else if (reveal > 1)
                showCode.Text = "Скрыть QR-код   ·   " + (--reveal) + " с";
            if (!apiKey.UseSystemPasswordChar && DateTime.UtcNow >= maskAt) MaskApi();
            if (claimVerb != null && DateTime.UtcNow >= claimUntil) claimVerb = claimKey = null;
            if (phones.Expire(DateTime.UtcNow)) {
                claimDenied = true;
                RefreshPhones();
                if (left == 0)
                    status.Text = "Запрос истёк. Попробуйте ещё раз.";
            }
        };
        hideTimer.Start();
        ips.DropDown += (s, e) => RefreshAddresses();
        ips.SelectedIndexChanged += (s, e) => Preview();
        enable.Click += (s, e) => {
            if (left > 0) return;
            if (socket != null) {
                try {
                    File.Delete(Path.Combine(folderPath, "network.txt"));
                    retry.Stop();
                    var old = socket;
                    socket = null;
                    old.Close();
                    bound = null;
                    lastContact = default(DateTime);
                    claimVerb = claimKey = savedAddress = savedAdapter = null;
                    phones.Deny(DateTime.UtcNow);
                    HideCode();
                    RefreshPhones();
                    enable.Text = "Разрешить связь";
                    enable.BackColor = Accent;
                    enable.ForeColor = BG;
                    ips.Enabled = true;
                    netState.Text = "●   Связь выключена";
                    netState.ForeColor = Muted;
                    tray.Status("Связь выключена");
                    status.Text = "Приём остановлен. Выберите другую сеть или разрешите связь заново. Привязки сохранены.";
                    RefreshAddresses();
                } catch (Exception err) { status.Text = err.Message; }
                return;
            }
            if (ips.SelectedIndex >= 0)
                Connect(IPAddress.Parse((string)ips.SelectedItem), false);
            else
                status.Text = "Нет локального IPv4. Проверьте подключение и откройте список ещё раз.";
        };
        VisibleChanged += (s, e) => {
            // The saved adapter may have come online while the panel was hidden.
            if (Visible)
                Preview();
        };
        Resize += (s, e) => {
            if (!restoring && WindowState == FormWindowState.Minimized && CanHide)
                HidePanel();
        };
        FormClosing += (s, e) => {
            if (!quitting && e.CloseReason == CloseReason.UserClosing) {
                e.Cancel = true;
                HidePanel();
            }
        };
        FormClosed += (s, e) => Application.ExitThread();
    }
    readonly Action startupCheck;
    readonly CheckBox autoStart = new CheckBox();
    const string StartupName = "JarvisPublicPC";
    public void Start(bool startup, bool show) {
        // Invoke needs a window handle even when the panel has never been shown.
        var handle = Handle;
        BeginInvoke(startupCheck);
        BeginInvoke(new Action(StartUpdateChecks));
        if (savedAddress != null) {
            tray.Status("Ожидаю домашнюю сеть");
            status.Text = "Ожидаю сохранённую сеть. При смене IP выберите новый адрес.";
            int tries = 0;
            retry.Tick += (s, e) => {
                if (++tries == 30)
                    retry.Interval = 5000;
                RestoreNetwork();
            };
            retry.Start();
            RestoreNetwork();
        } else {
            tray.Status("Нужна настройка связи");
            RefreshAddresses();
        }
        if (show || (!startup && savedAddress == null))
            ShowPanel();
    }
    public bool CanHide {
        get { return Enabled && left == 0 && !quitting; }
    }
    public void HidePanel() {
        if (!CanHide)
            return;
        HideCode();
        MaskApi();
        Hide();
    }
    public void ShowPanel() {
        if (closed || quitting)
            return;
        foreach (Form d in OwnedForms)
            if (d.Modal && d.Visible) {
                d.Activate();
                return;
            }
        // Show() can briefly restore the previous minimized state and dispatch Resize.
        restoring = true;
        try {
            if (!Visible)
                Show();
            if (WindowState == FormWindowState.Minimized)
                WindowState = FormWindowState.Normal;
            Activate();
        } finally {
            restoring = false;
        }
    }
    public void Quit() {
        quitting = true;
        Close();
    }
    protected override void Dispose(bool disposing) {
        if (disposing && !closed) {
            closed = true;
            profiles.Voice.Dispose();
            retry.Dispose();
            timer.Dispose();
            hideTimer.Dispose();
            updateTimer.Dispose();
            if (socket != null)
                socket.Close();
            Picture(null);
        }
        base.Dispose(disposing);
    }
    void LockControls(bool countdown) {
        if (countdown) {
            HideCode();
            check.Checked = false;
            foreach (Form d in OwnedForms)
                if (d.Modal)
                    d.Close();
        }
        diagnosis.Enabled = enable.Enabled = trust.Enabled = deny.Enabled = devicesButton.Enabled = apps.Enabled = browser.Enabled =
            !countdown;
        showCode.Enabled = !countdown && displayed == null && bound != null;
        if (countdown) SelectPage(0);
        foreach (Button button in nav) button.Enabled = !countdown;
        updateBadge.Enabled = !countdown;
        status.Width = countdown ? 409 : 648;
        MinimizeBox = autoStart.Visible = toTray.Visible = !countdown;
        cancel.Visible = countdown;
        TopMost = cancel.Enabled = countdown;
    }

    void ShowTime() {
        status.Text = "Завершение работы через " + left + " с.\nСохраните документы или отмените выключение.";
    }

    static string Describe(string result) {
        switch (result) {
        case "OK":
            return "Команда телефона выполнена.";
        case "MISSING":
            return "Диск или папка недоступны.";
        case "RESULTS":
            return "Открыты результаты поиска. Для выбора видео подключите расширение.";
        case "BROWSEREXT":
            return "Проверьте расширение в разделе «Браузер и YouTube».";
        case "VIDEO":
            return "Нет подходящего видео для этой команды.";
        case "PLAYBLOCKED":
            return "Нажмите воспроизведение в браузере.";
        case "FULLBLOCKED":
            return "Браузер не разрешил полноэкранный режим.";
        default:
            return "Эта команда пока недоступна.";
        }
    }
    void Serve(IPAddress local, IPAddress mask, UdpClient active) {
        while (!closed && active == socket) {
            try {
                IPEndPoint remote = new IPEndPoint(IPAddress.Any, 0);
                byte[] data = active.Receive(ref remote);
                if (data.Length > 16384 || !SameNetwork(remote.Address, local, mask))
                    continue;
                string msg = Encoding.ASCII.GetString(data), command = msg.Split(' ')[0], response = null;
                bool syncing = command.StartsWith("SYNC:", StringComparison.Ordinal);
                if (!syncing && data.Length > 1024) continue;
                PcAction action = syncing ? null : PcAction.Parse(command);
                if (command == "OPEN:files" || command == "OPEN:browser")
                    action = PcAction.Parse("DO:" + command.Substring(5));
                string videoKey = null;
                Invoke(new Action(() => {
                    if (active != socket) return;
                    long time = DateTimeOffset.UtcNow.ToUnixTimeSeconds();
                    if (command.StartsWith("JOIN:", StringComparison.Ordinal)) {
                        response = Enroll(command, msg, time);
                        return;
                    }
                    // A pairing code is never a command key. No fallback for old clients.
                    foreach (var device in phones.Devices) {
                        string secret = device.Secret;
                        response = auth.Check(msg, secret, time);
                        if (response == null) {
                            if (Protocol.WrongClock(msg, secret, time)) {
                                response = Protocol.Tag(secret, "CLOCK " + msg);
                                if (left == 0) status.Text = "Часы телефона и ПК расходятся более чем на 45 с. Включите автоматическое время.";
                                return;
                            }
                            continue;
                        }
                        device.Envelope = null;
                        lastContact = DateTime.Now;
                        if (syncing) {
                            var before = profiles.Revision;
                            bool confirmed = profiles.Confirmed;
                            response = profiles.Reply(device, msg, command.Substring(5));
                            if (before != profiles.Revision) ProfileChanged();
                            else if (confirmed != profiles.Confirmed) {
                                RefreshReceipt();
                                if (tab == 1 && left == 0 && !edited && status.Text.EndsWith(SyncInstructions()))
                                    status.Text = "Телефон подтвердил сохранение профиля. Дальше обмен выполняется автоматически.";
                            }
                            return;
                        }
                        if (command == "PING") {
                            if (left == 0 && displayed == null) {
                                string ping = "Последняя связь в " + DateTime.Now.ToString("HH:mm:ss");
                                netState.Text = "●   " + ping;
                                tray.Status(ping);
                            }
                            return;
                        }
                        if (command == "LIST") {
                            response = Protocol.CatalogReply(secret, msg, programs.Catalog());
                            if (left == 0 && displayed == null)
                                status.Text = "Список программ отправлен  ·  " + device;
                            return;
                        }
                        if (left > 0) {
                            response = Protocol.Tag(secret, "UNAVAILABLE " + msg);
                            return;
                        }
                        if (action != null) {
                            if (action.Kind.StartsWith("youtube", StringComparison.Ordinal) &&
                                programs.Enabled("browser")) {
                                videoKey = secret;
                                return;
                            }
                            string state = action.Kind.StartsWith("youtube", StringComparison.Ordinal)
                                               ? "UNAVAILABLE"
                                               : actions.Run(action);
                            if (state != "OK")
                                response = Protocol.Tag(secret, state + " " + msg);
                            status.Text = Describe(state);
                            return;
                        }
                        if (command.StartsWith("CLOSE:", StringComparison.Ordinal)) {
                            string state = programs.Close(command.Substring(6));
                            if (state != "OK")
                                response = Protocol.Tag(secret, state + " " + msg);
                            status.Text = state == "OK" ? "Запрос на закрытие отправлен. Проверьте, нужно ли сохранить изменения."
                                : state == "NOTRUNNING" ? "Открытого окна программы нет."
                                : state == "AMBIGUOUS" ? "У программы несколько окон. Выберите нужное на ПК."
                                : state == "MISSING" ? "Проверьте список разрешённых программ."
                                : "Не удалось отправить запрос на закрытие окна.";
                            return;
                        }
                        if (command.StartsWith("OPEN:", StringComparison.Ordinal)) {
                            if (!programs.Launch(command.Substring(5)))
                                response = Protocol.Tag(secret, "UNAVAILABLE " + msg);
                            else
                                status.Text = "Программа запущена по запросу телефона.";
                            return;
                        }
                        if (command != "OFF") {
                            response = null;
                            return;
                        }
                        left = 30;
                        LockControls(true);
                        ShowPanel();
                        ShowTime();
                        timer.Start();
                        return;
                    }
                }));
                if (response == null)
                    continue;
                if (videoKey != null) {
                    string state;
                    try {
                        state = programs.Browser.Youtube(action);
                    } catch {
                        state = "UNAVAILABLE";
                    }
                    if (state != "OK")
                        response = Protocol.Tag(videoKey, state + " " + msg);
                    Invoke(new Action(() => {
                        if (left == 0)
                            status.Text = Describe(state);
                    }));
                }
                byte[] bytes = Encoding.ASCII.GetBytes(response);
                active.Send(bytes, bytes.Length, remote);
            } catch (SocketException) {
                if (!closed)
                    Thread.Sleep(80);
            } catch (Exception) {
                if (!closed)
                    Thread.Sleep(100);
            }
        }
    }

    public static void Dependencies() {
        AppDomain.CurrentDomain.AssemblyResolve += (s, e) => {
            if (new System.Reflection.AssemblyName(e.Name).Name != "QRCoder")
                return null;
            using (var stream = typeof(JarvisPC).Assembly.GetManifestResourceStream("QRCoder.dll")) using (
                var ms = new MemoryStream()) {
                stream.CopyTo(ms);
                return System.Reflection.Assembly.Load(ms.ToArray());
            }
        };
    }

    [STAThread]
    static void Main(string[] args) {
        if (NativeHost.StartIfNative(args))
            return;
        bool startup = Array.IndexOf(args, "--startup") >= 0;
        bool created;
        const string instance = @"Local\" + StartupName;
        using (var open = new EventWaitHandle(false, EventResetMode.AutoReset, instance + ".Open"))
        using (var mutex = new Mutex(true, instance, out created)) {
            if (!created) {
                if (!startup)
                    open.Set();
                return;
            }
            Dependencies();
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            try {
                using (var tray = new Tray())
                using (var window = new JarvisPC(tray)) {
                    window.Start(startup, Array.IndexOf(args, "--show") >= 0);
                    var listener = ThreadPool.RegisterWaitForSingleObject(open, (state, timedOut) => {
                        try {
                            window.BeginInvoke(new Action(window.ShowPanel));
                        } catch (InvalidOperationException) {
                            // The user exited while a second launch was being processed.
                        }
                    }, null, Timeout.Infinite, false);
                    try {
                        // Passing a Form here would force a visible window at sign-in.
                        Application.Run();
                    } finally {
                        listener.Unregister(null);
                    }
                }
            } catch (Exception e) {
                MessageBox.Show(e.Message, "J.A.R.V.I.S. PC");
            }
        }
    }
}
