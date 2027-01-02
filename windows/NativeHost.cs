using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.IO.Pipes;
using System.Management;
using System.Security.AccessControl;
using System.Security.Cryptography;
using System.Security.Principal;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using System.Web.Script.Serialization;
using Microsoft.Win32;

// The browser launches this executable in native-messaging mode. No HTTP listener or page-injected tokens.
static class NativeHost {
    public const string Host = "local.jarvis.app.video", FirefoxId = "youtube@jarvis.local",
                        Origin = "chrome-extension://iepgkomhgglmpndagkingnfcckhpjoal/";
    static readonly string Folder = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "JarvisPublic");
    static readonly string[] RegPaths = { @"Software\Mozilla\NativeMessagingHosts\" + Host,
                                          @"Software\Microsoft\Edge\NativeMessagingHosts\" + Host,
                                          @"Software\Google\Chrome\NativeMessagingHosts\" + Host };
    static string Manifest(int i) {
        return Path.Combine(Folder, i == 0 ? "firefox-host.json" : "chromium-host.json");
    }
    // Native messaging uses the same extension ID across Chromium browsers. Route by
    // executable, so a running extension in another browser cannot take the command.
    internal static string BrowserChannel(string path) {
        if (String.IsNullOrWhiteSpace(path) || !Path.IsPathRooted(path)) return null;
        string full = Path.GetFullPath(path).ToUpperInvariant();
        // Firefox Store starts through a stable alias, but runs in a versioned directory.
        if (full.Contains(@"\WINDOWSAPPS\MOZILLA.FIREFOX_") &&
            full.EndsWith(@"_N80BBVH6B1YT2\FIREFOX.EXE", StringComparison.Ordinal))
            return "firefox-store";
        using (var hash = SHA256.Create())
            return BitConverter.ToString(hash.ComputeHash(Encoding.UTF8.GetBytes(full))).Replace("-", "");
    }
    static string ParentBrowser() {
        int pid;
        using (var self = Process.GetCurrentProcess()) pid = self.Id;
        // Some Chromium versions launch native messaging through cmd.exe.
        for (int i = 0; i < 3; i++) {
            using (var process = new ManagementObject("Win32_Process.Handle=\"" + pid + "\"")) {
                if (i != 0) {
                    string path = process["ExecutablePath"] as string;
                    if (!String.Equals(Path.GetFileName(path), "cmd.exe", StringComparison.OrdinalIgnoreCase))
                        return BrowserChannel(path);
                }
                pid = Convert.ToInt32(process["ParentProcessId"]);
            }
        }
        return null;
    }
    static string Pipe(string channel) {
        return "JarvisPublicVideo05_" + WindowsIdentity.GetCurrent().User.Value + "_" + channel;
    }
    public static bool Registered() {
        try {
            using (var item = Registry.CurrentUser.OpenSubKey(RegPaths[0])) return item != null &&
                String.Equals(item.GetValue("") as string, Manifest(0), StringComparison.OrdinalIgnoreCase) &&
                File.Exists(Manifest(0));
        } catch {
            return false;
        }
    }
    public static void Register(bool enable) {
        Directory.CreateDirectory(Folder);
        for (int i = 0; i < RegPaths.Length; i++) {
            string file = Manifest(i);
            using (var old = Registry.CurrentUser.OpenSubKey(RegPaths[i])) {
                if (old != null &&
                    !String.Equals(old.GetValue("") as string, file, StringComparison.OrdinalIgnoreCase))
                    throw new IOException("Уже зарегистрирован другой модуль. Проверьте его путь.");
            }
            if (!enable) {
                Registry.CurrentUser.DeleteSubKey(RegPaths[i], false);
                if (File.Exists(file))
                    File.Delete(file);
                continue;
            }
            var manifest =
                new Dictionary<string, object> { { "name", Host },
                                                 { "description", "J.A.R.V.I.S. YouTube" },
                                                 { "path", System.Windows.Forms.Application.ExecutablePath },
                                                 { "type", "stdio" } };
            manifest[i == 0 ? "allowed_extensions" : "allowed_origins"] =
                new[] { i == 0 ? FirefoxId : Origin };
            File.WriteAllText(file, new JavaScriptSerializer().Serialize(manifest), new UTF8Encoding(false));
            using (var item = Registry.CurrentUser.CreateSubKey(RegPaths[i]))
                item.SetValue("", file, RegistryValueKind.String);
        }
    }
    public static bool StartIfNative(string[] args) {
        bool firefox = args.Length >= 2 && args[1] == FirefoxId &&
            String.Equals(args[0], Manifest(0), StringComparison.OrdinalIgnoreCase);
        if (!firefox && (args.Length == 0 || args[0] != Origin))
            return false;
        try {
            string channel = ParentBrowser();
            if (channel != null) Serve(channel, Console.OpenStandardInput(), Console.OpenStandardOutput());
        } catch {
        }
        return true;
    }
    static byte[] Read(Stream stream, int count) {
        if (count < 1 || count > 4096)
            throw new IOException();
        byte[] b = new byte[count];
        int pos = 0;
        while (pos < count) {
            int n = stream.Read(b, pos, count - pos);
            if (n == 0)
                throw new EndOfStreamException();
            pos += n;
        }
        return b;
    }
    public static string Receive(Stream stream) {
        return Encoding.UTF8.GetString(Read(stream, BitConverter.ToInt32(Read(stream, 4), 0)));
    }
    public static void Send(Stream stream, string value) {
        byte[] b = Encoding.UTF8.GetBytes(value);
        if (b.Length > 4096)
            throw new IOException();
        stream.Write(BitConverter.GetBytes(b.Length), 0, 4);
        stream.Write(b, 0, b.Length);
        stream.Flush();
    }
    public static bool ValidStatus(string status) {
        return status == "OK" || status == "VIDEO" || status == "PLAYBLOCKED" || status == "FULLBLOCKED" ||
               status == "RESULTS" || status == "UNAVAILABLE";
    }
    static void Serve(string channel, Stream input, Stream output) {
        var sid = WindowsIdentity.GetCurrent().User;
        var security = new PipeSecurity();
        security.SetAccessRuleProtection(true, false);
        security.AddAccessRule(
            new PipeAccessRule(sid, PipeAccessRights.FullControl, AccessControlType.Allow));
        var serializer = new JavaScriptSerializer { MaxJsonLength = 4096, RecursionLimit = 5 };
        // A pending stdio read also detects browser exit when no PC is connected.
        Task<string> read = Task.Run(() => Receive(input));
        using (var pipe =
                   new NamedPipeServerStream(Pipe(channel), PipeDirection.InOut, 1, PipeTransmissionMode.Byte,
                                             PipeOptions.Asynchronous, 4096, 4096, security)) {
            while (true) {
                Task wait = pipe.WaitForConnectionAsync();
                if (Task.WaitAny(wait, read) != 0)
                    return;
                wait.GetAwaiter().GetResult();
                try {
                    Task<string> incoming = Task.Run(() => Receive(pipe));
                    if (Task.WaitAny(new Task[] { incoming, read }, 3000) != 0)
                        return;
                    PcAction action = PcAction.Parse(incoming.Result);
                    if (action == null || !action.Kind.StartsWith("youtube", StringComparison.Ordinal))
                        return;
                    string id = Guid.NewGuid().ToString("N");
                    Send(output, serializer.Serialize(new { id = id, kind = action.Kind, arg = action.Arg }));
                    if (!read.Wait(24000))
                        return;
                    var reply = serializer.Deserialize<Dictionary<string, string>>(read.Result);
                    if (reply["id"] != id || !ValidStatus(reply["status"]))
                        return;
                    Send(pipe, reply["status"]);
                    // Disconnect can discard a reply before a busy client reads it.
                    try {
                        pipe.WaitForPipeDrain();
                    } catch (IOException) {
                        // A client that timed out may already have closed its end.
                    }
                    read = Task.Run(() => Receive(input));
                } finally {
                    if (pipe.IsConnected)
                        pipe.Disconnect();
                }
            }
        }
    }
    public static string Request(PcAction action, string browserPath) {
        string channel = BrowserChannel(browserPath);
        if (channel == null || !Registered())
            return null;
        string request = "DO:" + action.Kind +
                         (action.Arg == "" ? ""
                                           : ":" + Convert.ToBase64String(Encoding.UTF8.GetBytes(action.Arg))
                                                       .TrimEnd('=')
                                                       .Replace('+', '-')
                                                       .Replace('/', '_'));
        using (var pipe =
                   new NamedPipeClientStream(".", Pipe(channel), PipeDirection.InOut, PipeOptions.Asynchronous,
                                             TokenImpersonationLevel.Identification)) {
            try {
                pipe.Connect(230);
            } catch {
                return null;
            }
            try {
                Send(pipe, request);
                var task = Task.Run(() => Receive(pipe));
                if (!task.Wait(25000))
                    return "UNAVAILABLE";
                return ValidStatus(task.Result) ? task.Result : "UNAVAILABLE";
            } catch {
                return "UNAVAILABLE";
            }
        }
    }
}
