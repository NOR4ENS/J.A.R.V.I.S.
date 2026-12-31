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
    [STAThread]
    static void Main() {
        JarvisPC.Dependencies();
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        using (var ui = new JarvisPC(false)) {
            ui.ShowInTaskbar = false;
            ui.Opacity = 0;
            ui.Show();
            Application.DoEvents();
            var socket = Read<UdpClient>(ui, "socket");
            if (socket == null)
                throw new Exception("normal restart did not restore network");
            var phones = Read<TrustedPhones>(ui, "phones");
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
            Console.WriteLine(((IPEndPoint)socket.Client.LocalEndPoint).Port);
            Console.Out.Flush();
            var commands = new Thread(() => {
                string input;
                while ((input = Console.ReadLine()) != null) {
                    string arg = input;
                    ui.Invoke(new Action(() => {
                        if (arg == "quit") {
                            ui.Close();
                            return;
                        }
                        if (arg == "approve" || arg == "deny") {
                            if (phones.Pending == null)
                                throw new Exception("missing request");
                            Capture(ui, "pc-pending");
                            string code = phones.Pending.Id.Substring(0, 8);
                            Read<Button>(ui, arg == "approve" ? "trust" : "deny").PerformClick();
                            Console.WriteLine(code);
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
            limit.Tick += (s, e) => ui.Close();
            limit.Start();
            Application.Run(ui);
        }
    }
}
