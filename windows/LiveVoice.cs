using System;
using System.Diagnostics;
using System.IO;
using System.IO.Pipes;
using System.Security.AccessControl;
using System.Security.Principal;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading.Tasks;
using System.Windows.Forms;

// A local worker is started by the user. The application never runs downloaded scripts.
// The private pipe is scoped to the current Windows account and interactive session.
sealed class LiveVoice : IDisposable {
    readonly object gate = new object();
    readonly MemoryStream audio = new MemoryStream();
    NamedPipeServerStream channel;
    StreamWriter writer;
    bool ready, running, failed;
    string owner, ticket;
    DateTime last;
    public string State {
        get { lock (gate) {
            return channel == null ? "Синтез выключен" : failed ? "Ошибка движка. Проверьте установку Voice Tools."
                : running ? "Озвучиваю ответ…" : ready ? "Голос готов" : "Ожидаю Voice Tools и загрузку модели…";
        } }
    }
    public bool Active { get { lock (gate) return channel != null; } }
    public void Start() {
        var access = new PipeSecurity();
        access.SetAccessRuleProtection(true, false);
        access.AddAccessRule(new PipeAccessRule(new SecurityIdentifier(WellKnownSidType.NetworkSid, null),
            PipeAccessRights.FullControl, AccessControlType.Deny));
        using (var identity = WindowsIdentity.GetCurrent())
            access.AddAccessRule(new PipeAccessRule(identity.User, PipeAccessRights.FullControl, AccessControlType.Allow));
        string name = "JarvisVoice050_" + Process.GetCurrentProcess().SessionId;
        var pipe = new NamedPipeServerStream(name, PipeDirection.InOut, 1, PipeTransmissionMode.Byte,
            PipeOptions.Asynchronous, 32768, 4096, access);
        lock (gate) { channel = pipe; ready = running = failed = false; }
        Task.Run(() => Serve(pipe));
    }
    void Serve(NamedPipeServerStream pipe) {
        try {
            pipe.WaitForConnection();
            var reader = new StreamReader(pipe, Encoding.ASCII);
            var output = new StreamWriter(pipe, Encoding.ASCII) { AutoFlush = true };
            lock (gate) {
                if (channel != pipe) return;
                writer = output;
            }
            while (true) {
                string line = reader.ReadLine();
                lock (gate) {
                    if (channel != pipe) return;
                    if (line == "READY") ready = true;
                    else if (line == "END") running = false;
                    else if (running && line != null && line.StartsWith("DATA ", StringComparison.Ordinal)) {
                        var chunk = Convert.FromBase64String(line.Substring(5));
                        if (audio.Length + chunk.Length > 6000000) throw new InvalidDataException();
                        audio.Write(chunk, 0, chunk.Length);
                    } else if (line == null || line == "ERROR") throw new IOException();
                }
            }
        } catch {
            lock (gate) {
                if (channel == pipe) { failed = true; running = false; }
            }
        }
    }
    public void Stop() {
        NamedPipeServerStream old;
        lock (gate) {
            old = channel;
            channel = null;
            writer = null;
            Clear();
            ready = running = failed = false;
        }
        if (old != null) old.Dispose();
    }
    void Clear() {
        owner = ticket = null;
        Array.Clear(audio.GetBuffer(), 0, (int)audio.Length);
        audio.SetLength(0);
    }
    public void Tick() {
        bool stop;
        lock (gate) {
            stop = running && DateTime.UtcNow - last > TimeSpan.FromSeconds(75);
            if (!running && ticket != null && DateTime.UtcNow - last > TimeSpan.FromSeconds(40)) Clear();
        }
        if (stop) Stop();
    }
    public string Request(string device, string op, string id, string text, int offset, out string data) {
        data = "";
        lock (gate) {
            if (!ready || failed || writer == null || String.IsNullOrEmpty(id) ||
                !Regex.IsMatch(id, @"\A[0-9a-f]{32}\z")) return "OFFLINE";
            if (op == "voice" && ticket != id) {
                if (running) return "BUSY";
                if (String.IsNullOrWhiteSpace(text) || text.Length > 600) return "INVALID";
                Clear();
                owner = device;
                ticket = id;
                running = true;
                last = DateTime.UtcNow;
                var output = writer;
                Task.Run(() => {
                    try { output.WriteLine(Convert.ToBase64String(Encoding.UTF8.GetBytes(text))); }
                    catch { lock (gate) { if (writer == output) { failed = true; running = false; } } }
                });
            }
            if (ticket != id || owner != device || offset < 0 || offset > audio.Length) return "INVALID";
            last = DateTime.UtcNow;
            int count = Math.Min(6144, (int)audio.Length - offset);
            if (count == 0) return running ? "WAIT" : "END";
            data = Convert.ToBase64String(audio.GetBuffer(), offset, count);
            return "AUDIO";
        }
    }
    public void Dispose() { Stop(); audio.Dispose(); }
}

partial class JarvisPC {
    readonly Button voiceToggle = new JarvisButton();
    readonly Label voiceState = new Label();
    void VoicePage() {
        var info = Tile(pages[3], 0, 0, 684, 213);
        Caption(info, "Голос Джарвиса", 24, 16, 630, 36, 21, Ink);
        Caption(info, "ПК создаёт речь из текста ответа с помощью Qwen3-TTS. Звук возвращается на телефон по локальной сети. Распознавание речи остаётся на Android.",
            24, 62, 628, 75, 15, Muted);
        voiceState.ForeColor = Accent;
        voiceState.Font = Face(16,true);
        Add(info,voiceState,24,153,627,40);
        var settings = Tile(pages[3], 0, 229, 684, 221);
        Caption(settings, "Как подключить", 24, 12, 630, 34, 19, Ink);
        Caption(settings, "1. Настройте обмен профилем с телефоном в разделе «Интеллект».\n2. Нажмите «Подключить движок» и запустите live_voice.py из Voice Tools.\n3. На телефоне включите «Голос Джарвиса с ПК» в настройках ИИ.",
            24, 48, 641, 90, 14, Muted);
        Btn(settings, voiceToggle, "Подключить движок", 24, 152, 313, 45, true);
        Btn(settings, new JarvisButton(), "Установка Voice Tools", 353, 152, 303, 45, false).Click += (s,e) => {
            try { Process.Start("https://nor4ens.github.io/J.A.R.V.I.S./#voice"); }
            catch { status.Text = "Инструкция есть также в README.md архива Voice Tools."; }
        };
        voiceToggle.Click += (s,e) => {
            try {
                if (profiles.Voice.Active) profiles.Voice.Stop();
                else profiles.Voice.Start();
                RefreshVoice();
            } catch { status.Text = "Канал Voice Tools недоступен. Закройте вторую копию и повторите попытку."; }
        };
        RefreshVoice();
    }
    void RefreshVoice() {
        profiles.Voice.Tick();
        voiceToggle.Text = profiles.Voice.Active ? "Отключить движок" : "Подключить движок";
        voiceState.Text = profiles.Voice.State;
    }
}
