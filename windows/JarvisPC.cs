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
using System.Security.Cryptography;
using System.Threading;

[assembly: System.Reflection.AssemblyTitle("J.A.R.V.I.S. PC")]
[assembly: System.Reflection.AssemblyProduct("J.A.R.V.I.S.")]
[assembly: System.Reflection.AssemblyVersion("0.3.0.0")]
[assembly: System.Reflection.AssemblyFileVersion("0.3.0.0")]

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
             !System.Text.RegularExpressions.Regex.IsMatch(a[0], "^OPEN:[a-z0-9]{1,16}$")) ||
            !long.TryParse(a[1], out t) || t < now - 45 || t > now + 45 ||
            !Guid.TryParseExact(a[2], "D", out g))
            return null;
        string payload = string.Join(" ", a, 0, 3), tag = Tag(key, payload);
        if (a[3].Length != tag.Length)
            return null;
        int diff = 0;
        for (int i = 0; i < tag.Length; i++) diff |= tag[i] ^ a[3][i];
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
    readonly System.Windows.Forms.Timer retry = new System.Windows.Forms.Timer { Interval = 5000 };
    readonly Programs programs;
    readonly ComboBox ips = new ComboBox { DropDownStyle = ComboBoxStyle.DropDownList };
    readonly Button enable = new Button { Text = "Разрешить связь", BackColor = Color.Aquamarine,
                                          ForeColor = Color.Black, FlatStyle = FlatStyle.Flat };
    readonly Button apps = new Button { Text = "Программы для запуска", FlatStyle = FlatStyle.Flat };
    readonly Button showCode =
        new JarvisButton { Text = "Показать QR-код", Enabled = false, FlatStyle = FlatStyle.Flat };
    IPAddress bound;
    static IPAddress MaskFor(IPAddress ip) {
        foreach (var net in NetworkInterface.GetAllNetworkInterfaces())
            if (net.OperationalStatus == OperationalStatus.Up)
                foreach (var ua in net.GetIPProperties().UnicastAddresses)
                    if (ip.Equals(ua.Address))
                        return ua.IPv4Mask;
        throw new InvalidOperationException("Выбранный адаптер недоступен");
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
    static string Adapter(IPAddress ip) {
        foreach (var net in NetworkInterface.GetAllNetworkInterfaces())
            if (net.OperationalStatus == OperationalStatus.Up)
                foreach (var ua in net.GetIPProperties().UnicastAddresses)
                    if (ip.Equals(ua.Address))
                        return net.Id;
        return null;
    }

    void RefreshAddresses() {
        var prev = ips.SelectedItem as string;
        ips.Items.Clear();
        foreach (var net in NetworkInterface.GetAllNetworkInterfaces())
            if (net.OperationalStatus == OperationalStatus.Up)
                foreach (var item in net.GetIPProperties().UnicastAddresses) {
                    if (item.Address.AddressFamily != AddressFamily.InterNetwork ||
                        net.GetPhysicalAddress().GetAddressBytes().Length != 6)
                        continue;
                    var b = item.Address.GetAddressBytes();
                    if (b[0] == 10 || (b[0] == 172 && b[1] >= 16 && b[1] < 32) ||
                        (b[0] == 192 && b[1] == 168))
                        ips.Items.Add(item.Address.ToString());
                }
        if (ips.Items.Count > 0)
            ips.SelectedIndex = Math.Max(0, ips.Items.IndexOf(prev ?? savedAddress ?? ""));
    }

    void Connect(IPAddress ip, bool automatic) {
        if (socket != null)
            return;
        try {
            var adapter = Adapter(ip);
            if (adapter == null || !ips.Items.Contains(ip.ToString()) ||
                (automatic && !String.Equals(adapter, savedAdapter, StringComparison.OrdinalIgnoreCase)))
                return;
            var mask = MaskFor(ip);
            var udp = new UdpClient(AddressFamily.InterNetwork);
            try {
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
            showCode.Enabled = true;
            status.Text = "Связь разрешена. Сканируйте QR-код на телефоне или введите ключ вручную.";
            new Thread(new ThreadStart(() => Serve(ip, mask))) { IsBackground = true }.Start();
            if (!automatic)
                File.WriteAllLines(Path.Combine(folderPath, "network.txt"),
                                   new[] { ip.ToString(), adapter });
        } catch (Exception ex) {
            status.Text = ex.Message;
        }
    }

    void RestoreNetwork() {
        if (closed || socket != null)
            return;
        RefreshAddresses();
        IPAddress ip;
        if (IPAddress.TryParse(savedAddress, out ip))
            Connect(ip, true);
    }

    public JarvisPC(bool startup) {
        Text = "J.A.R.V.I.S. PC";
        Font = new Font("Segoe UI", 11);
        ClientSize = new Size(490, 487);
        BackColor = Color.FromArgb(9, 20, 32);
        ForeColor = Color.White;
        FormBorderStyle = FormBorderStyle.FixedSingle;
        MaximizeBox = false;
        Label title =
            new Label { Text = "J A R V I S     /     К О М П Ь Ю Т Е Р", ForeColor = Color.Aquamarine };
        title.SetBounds(24, 22, 440, 28);
        Controls.Add(title);
        Directory.CreateDirectory(folderPath);
        programs = new Programs(folderPath);
        string file = Path.Combine(folderPath, "network.txt");
        if (File.Exists(file)) {
            string[] rows = File.ReadAllLines(file);
            if (rows.Length == 2) {
                savedAddress = rows[0];
                savedAdapter = rows[1];
            }
        }
        ips.SetBounds(24, 62, 205, 32);
        Controls.Add(ips);
        RefreshAddresses();
        ips.DropDown += (o, e) => RefreshAddresses();
        enable.SetBounds(248, 58, 215, 36);
        Controls.Add(enable);
        var lbl = new Label { Text = "Ключ для телефона" };
        lbl.SetBounds(24, 115, 190, 30);
        Controls.Add(lbl);
        key = Key();
        var keyBox = new TextBox { ReadOnly = true, Text = key, UseSystemPasswordChar = true,
                                   Font = new Font("Consolas", 13) };
        keyBox.SetBounds(24, 146, 275, 32);
        Controls.Add(keyBox);
        var check = new CheckBox { Text = "Показать" };
        check.SetBounds(315, 144, 140, 30);
        check.CheckedChanged += (o, e) => keyBox.UseSystemPasswordChar = !check.Checked;
        Controls.Add(check);
        status.SetBounds(24, 193, 449, 62);
        status.Text =
            "Выберите адрес домашней сети и разрешите связь. Закрытие окна останавливает программу.";
        Controls.Add(status);
        cancel.SetBounds(24, 270, 438, 46);
        cancel.Text = "Отменить выключение";
        cancel.Enabled = false;
        cancel.FlatStyle = FlatStyle.Flat;
        cancel.Click += (o, e) => {
            apps.Enabled = showCode.Enabled = true;
            timer.Stop();
            left = 0;
            cancel.Enabled = false;
            TopMost = false;
            status.Text = "Выключение отменено. Связь разрешена.";
        };
        Controls.Add(cancel);
        timer.Interval = 1000;
        timer.Tick += (o, e) => {
            if (--left <= 0) {
                timer.Stop();
                apps.Enabled = showCode.Enabled = true;
                cancel.Enabled = false;
                TopMost = false;
                status.Text = "Запрошено завершение работы Windows.";
                try {
                    Process.Start(
                        new ProcessStartInfo(Path.Combine(Environment.SystemDirectory, "shutdown.exe"),
                                             "/s /t 0") { UseShellExecute = false, CreateNoWindow = true });
                } catch (Exception err) {
                    status.Text = err.Message;
                }
            } else
                ShowTime();
        };
        var art = new PictureBox { Image = PairCode.Cover(), SizeMode = PictureBoxSizeMode.StretchImage };
        art.SetBounds(24, 340, 116, 116);
        Controls.Add(art);
        showCode.SetBounds(156, 340, 306, 50);
        Controls.Add(showCode);
        showCode.Click += (o, e) => {
            try {
                if (bound != null)
                    PairCode.Show(this, PairCode.ForAddress(bound, key));
            } catch (Exception err) {
                status.Text = err.Message;
            }
        };

        apps.SetBounds(156, 406, 306, 50);
        Controls.Add(apps);
        apps.Click += (o, e) => {
            try {
                programs.Manage(this);
            } catch (Exception err) {
                status.Text = err.Message;
            }
        };
        enable.Click += (o, e) => {
            if (ips.SelectedIndex >= 0)
                Connect(IPAddress.Parse((string)ips.SelectedItem), false);
            else
                status.Text = "Не найден локальный IPv4. Проверьте сеть и откройте список адресов снова.";
        };
        if (startup && savedAddress != null) {
            WindowState = FormWindowState.Minimized;
            status.Text = "Ожидаю домашнюю сеть. При смене IP выберите новый адрес.";
            retry.Tick += (s, e) => RestoreNetwork();
            Shown += (s, e) => {
                retry.Start();
                RestoreNetwork();
            };
        }
        FormClosing += (o, e) => {
            closed = true;
            retry.Stop();
            timer.Stop();
            if (socket != null)
                socket.Close();
            art.Image.Dispose();
        };
    }

    void ShowTime() {
        status.Text =
            "Завершение работы через " + left + " с.\nСохраните документы или отмените выключение.";
    }

    void Serve(IPAddress local, IPAddress mask) {
        while (!closed) {
            try {
                IPEndPoint remote = new IPEndPoint(IPAddress.Any, 0);
                byte[] data = socket.Receive(ref remote);
                if (data.Length > 150)
                    continue;
                if (!SameNetwork(remote.Address, local, mask))
                    continue;
                string msg = Encoding.ASCII.GetString(data);
                string response = auth.Check(msg, key, DateTimeOffset.UtcNow.ToUnixTimeSeconds());
                if (response == null)
                    continue;
                string command = msg.Split(' ')[0];
                Invoke(new Action(() => {
                    if (command == "LIST") {
                        response = Protocol.CatalogReply(key, msg, programs.Catalog());
                        return;
                    }
                    if (command.StartsWith("OPEN:", StringComparison.Ordinal)) {
                        if (left > 0 || !programs.Launch(command.Substring(5))) {
                            response = Protocol.Tag(key, "UNAVAILABLE " + msg);
                            return;
                        }
                        status.Text = "Программа запущена по запросу телефона.";
                        return;
                    }
                    if (left > 0)
                        return;
                    if (command == "PING") {
                        status.Text = "Телефон подключён. Можно свернуть окно.";
                        return;
                    }
                    if (command != "OFF")
                        return;
                    // Keep the cancel button reachable even when the QR or app dialog is open.
                    foreach (Form dialog in OwnedForms)
                        if (dialog.Modal) dialog.Close();
                    apps.Enabled = showCode.Enabled = false;
                    left = 30;
                    WindowState = FormWindowState.Normal;
                    TopMost = true;
                    Activate();
                    cancel.Enabled = true;
                    ShowTime();
                    timer.Start();
                }));
                var bytes = Encoding.ASCII.GetBytes(response);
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
            using (var stream = typeof(JarvisPC).Assembly.GetManifestResourceStream("QRCoder.dll"))
            using (var ms = new MemoryStream()) {
                stream.CopyTo(ms);
                return System.Reflection.Assembly.Load(ms.ToArray());
            }
        };
    }

    [STAThread]
    static void Main(string[] args) {
        bool created;
        using (var mutex = new Mutex(true, @"Local\JarvisPublicPC", out created)) {
            if (!created) {
                if (args.Length == 0)
                    MessageBox.Show("Jarvis уже запущен. Откройте окно на панели задач.",
                                    "J.A.R.V.I.S. PC");
                return;
            }
            Dependencies();
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            try {
                Application.Run(new JarvisPC(args.Length == 1 && args[0] == "--startup"));
            } catch (Exception e) {
                MessageBox.Show(e.Message, "J.A.R.V.I.S. PC");
            }
        }
    }
}
