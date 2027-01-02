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

[assembly:System.Reflection.AssemblyTitle("J.A.R.V.I.S. PC")]
[assembly:System.Reflection.AssemblyProduct("J.A.R.V.I.S.")]
[assembly:System.Reflection.AssemblyVersion("0.4.1.0")]
[assembly:System.Reflection.AssemblyFileVersion("0.4.1.0")]

class Protocol {
    public static string Tag(string k, string msg) {
        using (var h = new HMACSHA256(Encoding.ASCII.GetBytes(k))) return Convert.ToBase64String(
            h.ComputeHash(Encoding.ASCII.GetBytes(msg)));
    }

    public static string CatalogReply(string key, string request, string names) {
        string data = Convert.ToBase64String(Encoding.UTF8.GetBytes(names));
        return Tag(key, "DATA " + request + " " + data) + " " + data;
    }

    readonly Dictionary<string, long> seen = new Dictionary<string, long>();
    public string Check(string msg, string key, long now) {
        string[] a = msg.Split(' ');
        long t;
        Guid g;
        if (a.Length != 4 ||
            (a[0] != "PING" && a[0] != "OFF" && a[0] != "LIST" &&
             !System.Text.RegularExpressions.Regex.IsMatch(a[0], @"\AOPEN:[a-z0-9]{1,16}\z") &&
             !a[0].StartsWith("JOIN:", StringComparison.Ordinal) && PcAction.Parse(a[0]) == null) ||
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

// WinForms uses the system gray-text color for disabled buttons, even on a dark surface.
sealed class JarvisButton : Button {
    protected override void OnPaint(PaintEventArgs e) {
        if (Enabled) {
            base.OnPaint(e);
            return;
        }
        e.Graphics.Clear(Color.FromArgb(16, 32, 47));
        ControlPaint.DrawBorder(e.Graphics, ClientRectangle, Color.FromArgb(49, 76, 92),
                                ButtonBorderStyle.Solid);
        TextRenderer.DrawText(e.Graphics, Text, Font, ClientRectangle, Color.FromArgb(151, 177, 193),
                              TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter);
    }
}

class JarvisPC : Form {
    readonly Label status = new Label();
    readonly Button cancel = new JarvisButton();
    readonly System.Windows.Forms.Timer timer = new System.Windows.Forms.Timer();
    readonly Protocol auth = new Protocol();
    UdpClient socket;
    volatile bool closed;
    readonly string key;
    int left;
    static string Key() {
        var folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                                  "JarvisPublic");
        Directory.CreateDirectory(folder);
        string file = Path.Combine(folder, "pair.bin");
        if (File.Exists(file))
            return Encoding.ASCII.GetString(
                ProtectedData.Unprotect(File.ReadAllBytes(file), null, DataProtectionScope.CurrentUser));
        byte[] k = new byte[10];
        using (var rng = RandomNumberGenerator.Create()) rng.GetBytes(k);
        string s = BitConverter.ToString(k).Replace("-", "");
        File.WriteAllBytes(
            file, ProtectedData.Protect(Encoding.ASCII.GetBytes(s), null, DataProtectionScope.CurrentUser));
        return s;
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
    readonly Button apps = new JarvisButton { Text = "Программы для запуска", FlatStyle = FlatStyle.Flat };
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
            enable.Enabled = false;
            ips.Enabled = false;
            enable.Text = "Связь разрешена";
            netState.Text = "●   Приём команд включён";
            netState.ForeColor = Accent;
            status.Text = phones.Devices.Length > 0
                              ? "Сеть сохранена. Доверенные телефоны могут отправлять команды."
                              : "На Android нажмите «Подключить по QR-коду». Затем сверьте код на обоих " +
                                "устройствах и подтвердите телефон здесь.";
            new Thread(new ThreadStart(() => Serve(ip, mask))) { IsBackground = true }.Start();
            tray.Status("Приём команд включён");
            Preview();
            if (!automatic)
                File.WriteAllLines(Path.Combine(folderPath, "network.txt"), new[] { ip.ToString(), adapter });
        } catch (SocketException ex) {
            if (ex.SocketErrorCode == SocketError.AddressAlreadyInUse ||
                ex.SocketErrorCode == SocketError.AccessDenied) {
                tray.Status("Порт связи недоступен");
                status.Text = "Порт связи занят или недоступен. Проверьте, не запущена ли другая копия Jarvis PC.";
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
    int reveal, keySeconds;
    DateTime hideAt, keyHideAt;
    TrustedPhones.Phone displayed;
    static readonly Color Accent = Color.FromArgb(102, 238, 208), Muted = Color.FromArgb(166, 191, 208),
                          PanelColor = Color.FromArgb(17, 38, 55);
    void Place(Control c, int x, int y, int width, int height) {
        c.SetBounds(x, y, width, height);
        Controls.Add(c);
    }
    Label Caption(string text, int x, int y, int w, int h, int size, Color color) {
        var label = new Label { Text = text, Font = new Font("Segoe UI", size), ForeColor = color,
                                TextAlign = ContentAlignment.MiddleLeft };
        Place(label, x, y, w, h);
        return label;
    }
    void Btn(Button b, string text, int x, int y, int width, int height, bool primary) {
        b.FlatStyle = FlatStyle.Flat;
        b.Text = text;
        b.BackColor = primary ? Accent : PanelColor;
        b.ForeColor = primary ? BackColor : ForeColor;
        b.FlatAppearance.BorderColor = primary ? Accent : Color.FromArgb(51, 89, 107);
        b.FlatAppearance.MouseOverBackColor =
            primary ? Color.FromArgb(155, 255, 229) : Color.FromArgb(30, 65, 83);
        b.Cursor = Cursors.Hand;
        Place(b, x, y, width, height);
    }
    void Picture(Image img) {
        var old = art.Image;
        art.Image = img;
        if (old != null)
            old.Dispose();
    }
    void HideCode() {
        if (reveal <= 0)
            return;
        reveal = 0;
        showCode.Text = "Показать QR-код";
        Picture(null);
        if (qrData != null)
            Picture(PairCode.Cover(qrData));
    }
    void Preview() {
        if (!Visible)
            return;
        HideCode();
        check.Checked = false;
        showCode.Enabled = false;
        if (ips.SelectedItem == null) {
            qrData = null;
            Picture(null);
            return;
        }
        try {
            string data = PairCode.ForAddress(IPAddress.Parse((string)ips.SelectedItem), key);
            if (data != qrData) {
                Picture(PairCode.Cover(data));
                qrData = data;
            }
            showCode.Enabled = socket != null && left == 0;
        } catch (Exception err) {
            qrData = null;
            Picture(null);
            status.Text = err.Message;
        }
    }
    void RefreshPhones() {
        displayed = phones.Pending;
        bool waiting = displayed != null;
        devicesButton.Text = "Доверенные телефоны   ·   " + phones.Devices.Length;
        pairing.Text = waiting
                           ? "Сверьте код  ·  " + displayed.Id.Substring(0, 8) + "\n" + displayed.Name
                           : "Телефон запомнит этот ПК. При повторном запуске подтверждение не понадобится.";
        pairing.ForeColor = waiting ? Accent : Muted;
        trust.Visible = deny.Visible = waiting;
        devicesButton.Visible = !waiting;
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
                    phones.Revoke(p, DateTime.UtcNow);
                    refresh();
                    RefreshPhones();
                    status.Text = "Доступ телефона отозван.";
                } catch (Exception err) {
                    info.Text = err.Message;
                }
            };
            refresh();
            d.ShowDialog(this);
        }
    }
    readonly Tray tray;
    readonly Button toTray = new JarvisButton();
    bool quitting, restoring;
    public JarvisPC(Tray tray) {
        this.tray = tray;
        tray.Attach(this);
        Text = "J.A.R.V.I.S. PC";
        Font = new Font("Segoe UI", 10);
        AutoScaleMode = AutoScaleMode.None;
        ClientSize = new Size(688, 570);
        BackColor = Color.FromArgb(9, 20, 32);
        ForeColor = Color.White;
        FormBorderStyle = FormBorderStyle.FixedSingle;
        MaximizeBox = false;
        Directory.CreateDirectory(folderPath);
        phones = new TrustedPhones(folderPath);
        key = Key();
        string file = Path.Combine(folderPath, "network.txt");
        if (File.Exists(file)) {
            string[] rows = File.ReadAllLines(file);
            if (rows.Length == 2) {
                savedAddress = rows[0];
                savedAdapter = rows[1];
            }
        }
        Caption("J.A.R.V.I.S.   /   ПК   0.4.1", 24, 11, 310, 36, 15, Accent);
        netState.Text = "Связь выключена";
        netState.TextAlign = ContentAlignment.MiddleRight;
        netState.ForeColor = Muted;
        Place(netState, 353, 14, 311, 32);
        Caption("IP этого компьютера в домашней сети", 24, 55, 430, 25, 10, Muted);
        ips.Font = new Font("Consolas", 14);
        Place(ips, 24, 87, 316, 36);
        Btn(enable, "Разрешить связь", 358, 82, 306, 40, true);
        Place(art, 24, 145, 238, 238);
        Btn(showCode, "Показать QR-код", 24, 396, 238, 43, false);
        showCode.Click += (s, e) => {
            try {
                if (reveal > 0) {
                    HideCode();
                    return;
                }
                if (qrData == null || bound == null)
                    return;
                Picture(PairCode.Encode(qrData));
                reveal = 45;
                hideAt = DateTime.UtcNow.AddSeconds(45);
                showCode.Text = "Скрыть QR-код   ·   45 с";
            } catch (Exception err) {
                status.Text = err.Message;
            }
        };
        Caption("Постоянный ключ ПК для привязки", 288, 139, 378, 25, 10, Muted);
        var keyBox = new TextBox { ReadOnly = true,
                                   TabStop = false,
                                   Text = key,
                                   BackColor = PanelColor,
                                   ForeColor = Color.White,
                                   BorderStyle = BorderStyle.FixedSingle,
                                   UseSystemPasswordChar = true,
                                   Font = new Font("Consolas", 12) };
        Place(keyBox, 288, 171, 256, 30);
        Place(check, 560, 167, 110, 32);
        check.CheckedChanged += (s, e) => {
            keyBox.UseSystemPasswordChar = !check.Checked;
            keySeconds = check.Checked ? 45 : 0;
            keyHideAt = DateTime.UtcNow.AddSeconds(45);
        };
        Deactivate += (s, e) => {
            HideCode();
            check.Checked = false;
        };
        Place(pairing, 288, 209, 376, 55);
        pairing.TextAlign = ContentAlignment.MiddleLeft;
        pairing.AutoEllipsis = true;
        Btn(trust, "Доверять этому телефону", 288, 272, 248, 44, true);
        Btn(deny, "Отклонить", 546, 272, 118, 44, false);
        Btn(devicesButton, "Доверенные телефоны", 288, 272, 376, 44, false);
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
            phones.Deny(DateTime.UtcNow);
            RefreshPhones();
            status.Text = "Запрос отклонён.";
        };
        RefreshPhones();
        Btn(apps, "Программы для запуска", 288, 334, 376, 44, false);
        apps.Click += (s, e) => {
            try {
                programs.Manage(this);
            } catch (Exception err) {
                status.Text = err.Message;
            }
        };
        Btn(browser, "Браузер и YouTube", 288, 396, 376, 43, false);
        browser.AutoEllipsis = true;
        browser.Click += (s, e) => {
            try {
                programs.Browser.Configure(this);
                browser.Text = "Браузер и YouTube   ·   " + programs.Browser.Label;
            } catch (Exception err) {
                status.Text = err.Message;
            }
        };
        Place(status, 24, 450, 640, 57);
        status.TextAlign = ContentAlignment.MiddleLeft;
        status.Text = "Выберите домашнюю сеть и разрешите связь один раз. После закрытия окна " +
                      "программа продолжит работать в трее.";
        Btn(cancel, "Отменить выключение", 24, 511, 640, 40, false);
        cancel.Enabled = false;
        cancel.Visible = false;
        autoStart.Text = "Запускать в трее при входе в Windows";
        autoStart.ForeColor = Muted;
        Place(autoStart, 24, 516, 380, 30);
        Btn(toTray, "Скрыть в трей", 464, 511, 200, 40, false);
        toTray.Click += (s, e) => HidePanel();
        autoStart.Enabled = false;
        Shown += async (s, e) => {
            try {
                browser.Text = "Браузер и YouTube   ·   " + programs.Browser.Label;
                bool active = await System.Threading.Tasks.Task.Run(() => SignIn.Enabled(StartupName));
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
                bool scheduled = SignIn.Set(StartupName, autoStart.Checked);
                status.Text = !autoStart.Checked ? "Автозапуск этой версии отключён."
                    : scheduled ? "Быстрый запуск в трее при входе в Windows включён."
                                : "Запуск в трее включён через автозагрузку Windows. Возможна задержка.";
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
            if (reveal == 1 || reveal > 0 && DateTime.UtcNow >= hideAt)
                HideCode();
            else if (reveal > 1)
                showCode.Text = "Скрыть QR-код   ·   " + (--reveal) + " с";
            if (keySeconds > 0 && (--keySeconds == 0 || DateTime.UtcNow >= keyHideAt))
                check.Checked = false;
            if (phones.Expire(DateTime.UtcNow)) {
                RefreshPhones();
                if (left == 0)
                    status.Text = "Запрос истёк. Попробуйте ещё раз.";
            }
        };
        hideTimer.Start();
        ips.DropDown += (s, e) => RefreshAddresses();
        ips.SelectedIndexChanged += (s, e) => Preview();
        enable.Click += (s, e) => {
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
    readonly CheckBox autoStart = new CheckBox();
    const string StartupName = "JarvisPublicPC";
    public void Start(bool startup, bool show) {
        // Invoke needs a window handle even when the panel has never been shown.
        var handle = Handle;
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
        check.Checked = false;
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
            retry.Dispose();
            timer.Dispose();
            hideTimer.Dispose();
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
        trust.Enabled = deny.Enabled = devicesButton.Enabled = apps.Enabled = browser.Enabled =
            check.Enabled = showCode.Enabled = !countdown;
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
    void Serve(IPAddress local, IPAddress mask) {
        while (!closed) {
            try {
                IPEndPoint remote = new IPEndPoint(IPAddress.Any, 0);
                byte[] data = socket.Receive(ref remote);
                if (data.Length > 1024 || !SameNetwork(remote.Address, local, mask))
                    continue;
                string msg = Encoding.ASCII.GetString(data), command = msg.Split(' ')[0], response = null;
                PcAction action = PcAction.Parse(command);
                if (command == "OPEN:files" || command == "OPEN:browser")
                    action = PcAction.Parse("DO:" + command.Substring(5));
                string videoKey = null;
                Invoke(new Action(() => {
                    long time = DateTimeOffset.UtcNow.ToUnixTimeSeconds();
                    if (command.StartsWith("JOIN:", StringComparison.Ordinal)) {
                        if (left != 0 || auth.Check(msg, key, time) == null)
                            return;
                        string state = phones.Join(command, DateTime.UtcNow);
                        if (displayed != phones.Pending) {
                            RefreshPhones();
                            if (displayed != null) {
                                ShowPanel();
                                status.Text =
                                    "Новый телефон. Сравните 8 знаков на обоих экранах перед подтверждением.";
                            }
                        }
                        response = Protocol.Tag(key, "JOIN " + msg + " " + state) + " " + state;
                        return;
                    }
                    // A pairing code is never a command key. No fallback for old clients.
                    foreach (var device in phones.Devices) {
                        string secret = device.Secret;
                        response = auth.Check(msg, secret, time);
                        if (response == null)
                            continue;
                        device.Envelope = null;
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
                socket.Send(bytes, bytes.Length, remote);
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
