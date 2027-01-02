using System;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Reflection;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;

// CheckPanel exercises real focus loss explicitly. Keep the later network
// scenarios independent of other windows being activated on the host desktop.
partial class JarvisPC {
    public bool SimulatedFocus;
    protected override bool ShowWithoutActivation { get { return true; } }
    protected override void OnDeactivate(EventArgs e) {
        if (!SimulatedFocus) base.OnDeactivate(e);
    }
}

// This harness is compiled only against the isolated transport fixture in tests/loopback.py.
class Loopback {
    sealed class Editor : Form {
        protected override bool ShowWithoutActivation { get { return true; } }
        public Editor() {
            // ShowInTaskbar=false gives the window a hidden owner. We need an
            // ownerless top-level window so it behaves like a standalone editor.
            FormBorderStyle = FormBorderStyle.FixedToolWindow;
            Opacity = 0;
        }
    }
    // Only the private test binary's own windows are ever targeted.
    static void CheckClose() {
        string path = Application.ExecutablePath;
        using (var first = new Editor())
        using (var second = new Editor()) {
            int requests = 0;
            first.FormClosing += (s,e) => { requests++; e.Cancel = requests == 1; };
            if (ProgramWindows.RequestClose(path) != "NOTRUNNING") throw new Exception("no visible editor");
            first.Show();
            second.Show();
            Application.DoEvents();
            if (ProgramWindows.RequestClose(path) != "AMBIGUOUS") throw new Exception("two editor windows");
            second.Hide();
            if (ProgramWindows.RequestClose(Path.Combine(Path.GetDirectoryName(path), "other", Path.GetFileName(path))) != "NOTRUNNING")
                throw new Exception("same file name in a different directory");
            // Simulate a modal Save dialog. It must not receive WM_CLOSE
            // itself and the blocked editor must stay open.
            second.Show(first);
            first.Enabled = false;
            Application.DoEvents();
            if (ProgramWindows.RequestClose(path) != "UNAVAILABLE") throw new Exception("modal editor");
            Application.DoEvents();
            if (!second.Visible || requests != 0) throw new Exception("save dialog dismissed");
            second.Hide();
            first.Enabled = true;
            Application.DoEvents();
            if (requests != 0 || ProgramWindows.RequestClose(path) != "OK") throw new Exception("close request");
            Application.DoEvents();
            if (requests != 1 || !first.Visible) throw new Exception("editor did not get to veto closing");
            if (ProgramWindows.RequestClose(path) != "OK") throw new Exception("second close request");
            Application.DoEvents();
            if (requests != 2 || !first.IsDisposed || ProgramWindows.RequestClose(path) != "NOTRUNNING")
                throw new Exception("confirmed close did not dismiss the editor");
        }
    }
    static int checks, notifications;
    static Task<Version> feed = Task.FromResult(UpdateFeed.Installed);
    static Task<Version> Fetch() {
        checks++;
        return feed;
    }
    static void CheckUpdates(JarvisPC ui) {
        var button = Read<Button>(ui,"checkUpdates");
        var badge = Read<Button>(ui,"updateBadge");
        var download = Read<Button>(ui,"downloadUpdate");
        var enabled = Read<CheckBox>(ui,"autoUpdates");
        var settings = Read<UpdateSettings>(ui,"updates");
        var message = Read<Label>(ui,"updateStatus");
        if (checks != 1 || notifications != 0 || badge.Visible || download.Visible || !enabled.Checked)
            throw new Exception("startup version check");
        Version next = new Version(UpdateFeed.Installed.Major, UpdateFeed.Installed.Minor, UpdateFeed.Installed.Build + 1);
        feed = Task.FromResult(next);
        Action tick = () => typeof(System.Windows.Forms.Timer)
            .GetMethod("OnTick", BindingFlags.Instance | BindingFlags.NonPublic)
            .Invoke(Read<System.Windows.Forms.Timer>(ui,"updateTimer"), new object[] { EventArgs.Empty });
        tick();
        if (checks != 1) throw new Exception("automatic check was not throttled");
        settings.LastAttempt = DateTime.UtcNow.AddDays(-2);
        tick();
        if (checks != 2 || notifications != 1 || !badge.Visible || !download.Visible ||
                !message.Text.Contains(next.ToString())) throw new Exception("missing update notice");
        Capture(ui,"pc-update");
        settings.LastAttempt = DateTime.UtcNow.AddDays(-2);
        tick();
        if (checks != 3 || notifications != 1) throw new Exception("duplicate update notice");
        enabled.Checked = false;
        settings.LastAttempt = DateTime.UtcNow.AddDays(-2);
        tick();
        var pending = new TaskCompletionSource<Version>();
        feed = pending.Task;
        ui.HidePanel();
        ui.ShowUpdates(true);
        ui.ShowUpdates(true);
        if (checks != 4 || !ui.Visible || !message.Visible || button.Enabled) throw new Exception("manual check in flight");
        pending.SetException(new IOException("offline"));
        Application.DoEvents();
        if (!badge.Visible || !download.Visible || !message.Text.Contains("Не удалось") || !button.Enabled)
            throw new Exception("offline update retry");
        feed = Task.FromResult(UpdateFeed.Installed);
        button.PerformClick();
        if (checks != 5 || enabled.Checked || notifications != 1 || badge.Visible || download.Visible)
            throw new Exception("manual update check");
    }
    [System.Runtime.InteropServices.DllImport("kernel32.dll", SetLastError = true)]
    static extern bool GetHandleInformation(IntPtr handle, out uint flags);
    static T Read<T>(JarvisPC form, string name) {
        return (T) typeof(JarvisPC)
            .GetField(name, BindingFlags.Instance | BindingFlags.NonPublic)
            .GetValue(form);
    }
    static void Capture(Form form, string name) {
        using (Bitmap image = new Bitmap(form.ClientSize.Width, form.ClientSize.Height)) {
            foreach (Control c in form.Controls)
                if (c.Visible)
                    c.DrawToBitmap(image, c.Bounds);
            using (Bitmap output = new Bitmap(image.Width, image.Height)) {
                using (var g = Graphics.FromImage(output)) {
                    g.Clear(form.BackColor);
                    g.DrawImageUnscaled(image, 0, 0);
                }
                output.Save(name + ".png", ImageFormat.Png);
            }
        }
    }
    static void CheckPanel(JarvisPC ui) {
        ui.ShowPanel();
        Application.DoEvents();
        var show = Read<Button>(ui, "showCode");
        Capture(ui, "pc-preview");
        show.PerformClick();
        Capture(ui, "pc-open");
        string firstInvite = Read<string>(ui, "key");
        show.PerformClick();
        Capture(ui, "pc-hidden");
        if (Read<int>(ui, "reveal") != 0)
            throw new Exception("not covered");
        show.PerformClick();
        if (firstInvite == Read<string>(ui, "key")) throw new Exception("reused invitation");
        typeof(JarvisPC)
            .GetField("hideAt", BindingFlags.Instance | BindingFlags.NonPublic)
            .SetValue(ui, DateTime.UtcNow.AddSeconds(-1));
        var clock = Read<System.Windows.Forms.Timer>(ui, "hideTimer");
        typeof(System.Windows.Forms.Timer)
            .GetMethod("OnTick", BindingFlags.Instance | BindingFlags.NonPublic)
            .Invoke(clock, new object[] { EventArgs.Empty });
        if (Read<int>(ui, "reveal") != 0)
            throw new Exception("timeout failed");
        show.PerformClick();
        typeof(Form)
            .GetMethod("OnDeactivate", BindingFlags.Instance | BindingFlags.NonPublic)
            .Invoke(ui, new object[] { EventArgs.Empty });
        if (Read<int>(ui, "reveal") != 0)
            throw new Exception("focus lost");
        show.PerformClick();
        Read<CheckBox>(ui, "check").Checked = true;
        ui.Close();
        if (ui.IsDisposed || ui.Visible || Read<int>(ui, "reveal") != 0 ||
            Read<CheckBox>(ui, "check").Checked)
            throw new Exception("close did not hide the panel and cover both secrets");
        // Simulate a cached preview for a different adapter before a hidden reconnect.
        typeof(JarvisPC).GetField("qrData", BindingFlags.Instance | BindingFlags.NonPublic)
            .SetValue(ui, "old-adapter");
        show.Enabled = false;
        ui.ShowPanel();
        if (!show.Enabled || Read<string>(ui, "qrData") == "old-adapter")
            throw new Exception("stale QR after hidden reconnect");
        ui.WindowState = FormWindowState.Minimized;
        Application.DoEvents();
        if (ui.Visible)
            throw new Exception("minimize did not hide the panel");
        ui.ShowPanel();
        if (!ui.Visible || ui.WindowState != FormWindowState.Normal)
            throw new Exception("restore failed: visible=" + ui.Visible + ", state=" + ui.WindowState);
        Button[] pages = Read<JarvisButton[]>(ui, "nav");
        pages[1].PerformClick();
        Application.DoEvents();
        Read<TextBox>(ui,"apiAddress").Text = "https://example.org/v1";
        Read<ComboBox>(ui, "apiModel").Text = "demo-chat";
        Capture(ui, "pc-ai");
        var ledger = Read<System.Collections.Generic.HashSet<string>>(ui, "verified");
        ledger.Add("other/beta");
        bool filtered = false;
        ui.BeginInvoke(new Action(() => {
            var dialog = ui.OwnedForms[0];
            try {
                var controls = new System.Collections.Generic.List<Control>();
                foreach (Control c in dialog.Controls) {
                    controls.Add(c);
                    foreach (Control child in c.Controls) controls.Add(child);
                }
                var query = (TextBox)controls.Find(c => c is TextBox);
                var list = (ListBox)controls.Find(c => c is ListBox);
                var tested = (CheckBox)controls.Find(c => c is CheckBox);
                query.Text = "EtA";
                if (list.Items.Count != 2) return;
                tested.Checked = true;
                filtered = list.Items.Count == 1 && list.Items[0].ToString().Contains("✓");
                ((Button)dialog.AcceptButton).PerformClick();
            } finally { if (dialog.Visible) dialog.Close(); }
        }));
        typeof(JarvisPC).GetMethod("PickModel", BindingFlags.NonPublic | BindingFlags.Instance)
            .Invoke(ui, new object[] {new string[] {"demo/alpha", "demo/beta", "other/beta"}});
        if (!filtered || Read<ComboBox>(ui, "apiModel").Text != "other/beta") throw new Exception("model picker");
        Read<TextBox>(ui,"apiKey").Text = "secret-fixture";
        if (ledger.Count != 0) throw new Exception("stale verification");
        Read<ComboBox>(ui,"apiModel").Text = "demo";
        Read<Button>(ui,"revealApi").PerformClick();
        if (Read<TextBox>(ui,"apiKey").UseSystemPasswordChar) throw new Exception("key not shown");
        typeof(JarvisPC).GetField("maskAt", BindingFlags.Instance | BindingFlags.NonPublic)
            .SetValue(ui, DateTime.UtcNow.AddSeconds(-1));
        typeof(System.Windows.Forms.Timer).GetMethod("OnTick", BindingFlags.Instance | BindingFlags.NonPublic)
            .Invoke(clock, new object[] { EventArgs.Empty });
        if (!Read<TextBox>(ui,"apiKey").UseSystemPasswordChar) throw new Exception("key timeout failed");
        Read<Button>(ui,"revealApi").PerformClick();
        pages[2].PerformClick();
        if (!Read<TextBox>(ui,"apiKey").UseSystemPasswordChar) throw new Exception("key not masked");
        Capture(ui, "pc-system");
        CheckUpdates(ui);
        pages[1].PerformClick();
        Read<TextBox>(ui,"apiAddress").Text = "https://another.example.org";
        if (Read<TextBox>(ui,"apiKey").Text.Length != 0) throw new Exception("leaked draft");
        Read<Button>(ui,"reload").PerformClick();
        pages[3].PerformClick();
        Capture(ui, "pc-voice");
        pages[0].PerformClick();
        Read<Button>(ui, "toTray").PerformClick();
        if (ui.Visible)
            throw new Exception("tray button failed");
    }
    [STAThread]
    static void Main(string[] args) {
        JarvisPC.Dependencies();
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        if (args[0] == "first") CheckClose();
        using (var tray = new Tray())
        using (var ui = new JarvisPC(tray, Fetch, v => notifications++)) {
            ui.ShowInTaskbar = false;
            ui.Opacity = 0;
            ui.Start(true, false);
            var socket = Read<UdpClient>(ui, "socket");
            if (socket == null || ui.Visible || !ui.IsHandleCreated || Read<string>(ui, "qrData") != null ||
                Read<Programs>(ui, "programList") != null)
                throw new Exception("tray startup did not restore network independently of the panel");
            uint flags;
            if (!GetHandleInformation(socket.Client.Handle, out flags) || (flags & 1) != 0)
                throw new Exception("launched programs can inherit the command socket");
            var phones = Read<TrustedPhones>(ui, "phones");
            if (args[0] == "first")
                CheckPanel(ui);
            else {
                Application.DoEvents();
                if (checks != 0 || Read<CheckBox>(ui,"autoUpdates").Checked)
                    throw new Exception("update opt-out not retained");
            }
            ui.SimulatedFocus = true;
            Console.WriteLine(((IPEndPoint)socket.Client.LocalEndPoint).Port);
            Console.Out.Flush();
            var commands = new Thread(() => {
                string input;
                while ((input = Console.ReadLine()) != null) {
                    string arg = input;
                    ui.Invoke(new Action(() => {
                        if (arg == "quit") {
                            ui.Quit();
                            return;
                        }
                        if (arg == "voice") {
                            Read<ProfileSync>(ui, "profiles").Voice.Start();
                            Console.WriteLine("voice");
                        } else if (arg == "show") {
                            ui.ShowPanel();
                            Read<Button>(ui,"showCode").PerformClick();
                            Console.WriteLine(Read<string>(ui,"key"));
                        } else if (arg == "hide") {
                            ui.HidePanel();
                            Console.WriteLine("hidden");
                        } else if (arg == "share") {
                            var store = Read<ProfileSync>(ui, "profiles");
                            store.Save(new ApiProfile { url = "https://example.org/v1", key = "secret-fixture", model = "model-pc", enabled = true },
                                phones.Devices[0].Id, store.Revision);
                            Console.WriteLine("shared");
                        } else if (arg == "resave") {
                            var store = Read<ProfileSync>(ui, "profiles");
                            string revision = store.Revision, phone = store.Phone;
                            // Confirming an old delete dialog must never erase a newer edit.
                            try {
                                store.Save(null, phone, "0");
                                throw new Exception("stale delete allowed");
                            } catch (InvalidDataException) {
                                if (store.Revision != revision || store.Profile == null)
                                    throw new Exception("lost newer profile");
                            }
                            store.Save(store.Profile, phone, revision);
                            if (revision != store.Revision) throw new Exception("no-op changed revision");
                            store.Save(store.Profile, "", revision);
                            if (store.Phone != "" || revision != store.Revision) throw new Exception("unshare changed profile");
                            store.Save(store.Profile, phone, revision);
                            Console.WriteLine(revision == store.Revision && phone == store.Phone ? "unchanged" : "changed");
                        } else if (arg == "empty") {
                            var store = Read<ProfileSync>(ui, "profiles");
                            store.Save(null, store.Phone, store.Revision);
                            Console.WriteLine("empty");
                        } else if (arg == "receipt") {
                            Console.WriteLine(Read<ProfileSync>(ui, "profiles").Confirmed ? "confirmed" : "waiting");
                        } else if (arg == "profile") {
                            var store = Read<ProfileSync>(ui, "profiles");
                            Console.WriteLine(store.Profile == null ? "empty" :
                                store.Profile.model + " " + (store.Profile.key == "secret-fixture"));
                        } else if (arg == "approve" || arg == "deny") {
                            if (phones.Pending == null || !ui.Visible)
                                throw new Exception("missing request");
                            Capture(ui, "pc-pending");
                            string code = phones.Pending.Id.Substring(0, 8);
                            Read<Button>(ui, arg == "approve" ? "trust" : "deny").PerformClick();
                            Console.WriteLine(code);
                        } else if (arg == "hidden") {
                            Console.WriteLine(!ui.Visible && Read<Programs>(ui, "programList") == null &&
                                Read<string>(ui, "qrData") == null ? "hidden" : "unexpected");
                        } else if (arg == "countdown") {
                            if (!ui.Visible || !Read<Button>(ui, "cancel").Visible || ui.CanHide)
                                throw new Exception("countdown must surface from the tray");
                            Read<Button>(ui, "cancel").PerformClick();
                            ui.HidePanel();
                            Console.WriteLine(!ui.Visible && Read<int>(ui, "left") == 0 ? "cancelled" : "failed");
                        } else if (arg == "revoke") {
                            phones.Revoke(phones.Devices[0], DateTime.UtcNow);
                            Console.WriteLine("revoked");
                        } else if (arg == "expire") {
                            phones.Expire(DateTime.UtcNow.AddSeconds(95));
                            Console.WriteLine(phones.Pending == null ? "expired" : "unexpected");
                        } else
                            Console.WriteLine(phones.Devices.Length);
                        Console.Out.Flush();
                    }));
                    if (arg == "quit")
                        return;
                }
            });
            commands.IsBackground = true;
            commands.Start();
            var limit = new System.Windows.Forms.Timer { Interval = 240000 };
            limit.Tick += (s, e) => ui.Quit();
            limit.Start();
            Application.Run();
        }
    }
}
