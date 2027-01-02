using System;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Reflection;
using System.Threading;
using System.Windows.Forms;

// This harness is compiled only against the isolated transport fixture in tests/loopback.py.
class Loopback {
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
        show.PerformClick();
        Capture(ui, "pc-hidden");
        if (Read<int>(ui, "reveal") != 0)
            throw new Exception("not covered");
        show.PerformClick();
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
        Read<Button>(ui, "toTray").PerformClick();
        if (ui.Visible)
            throw new Exception("tray button failed");
    }
    [STAThread]
    static void Main(string[] args) {
        JarvisPC.Dependencies();
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        using (var tray = new Tray())
        using (var ui = new JarvisPC(tray)) {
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
                        if (arg == "approve" || arg == "deny") {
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
            var limit = new System.Windows.Forms.Timer { Interval = 45000 };
            limit.Tick += (s, e) => ui.Quit();
            limit.Start();
            Application.Run();
        }
    }
}
