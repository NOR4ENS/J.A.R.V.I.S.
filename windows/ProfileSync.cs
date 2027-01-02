using System;
using System.IO;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using System.Web.Script.Serialization;

// All calls run on the UI thread, after Protocol.Check authenticates the entire
// request (including its IV, ciphertext, timestamp and unique request ID).
sealed class ProfileSync {
    sealed class Record {
        public string revision = "0", phone = "";
        public ApiProfile profile = null;
    }
    sealed class Update {
        public string op = "", revision = "", change = "", text = "";
        public bool saved = false;
        public int offset = 0;
        public ApiProfile profile = null;
    }
    public readonly LiveVoice Voice = new LiveVoice();
    readonly JavaScriptSerializer json = new JavaScriptSerializer { MaxJsonLength = 12000, RecursionLimit = 5 };
    readonly string file;
    Record current = new Record();
    public ApiProfile Profile { get { return current.profile == null ? null : current.profile.Copy(); } }
    public string Revision { get { return current.revision; } }
    public string Phone { get { return current.phone; } }
    public bool Damaged { get; private set; }
    // A read request alone is not proof that Android committed the received profile.
    public bool Confirmed { get; private set; }
    public ProfileSync(string directory) {
        file = Path.Combine(directory, "provider.bin");
        if (!File.Exists(file)) return;
        try {
            byte[] plain = ProtectedData.Unprotect(File.ReadAllBytes(file), null, DataProtectionScope.CurrentUser);
            var saved = json.Deserialize<Record>(Encoding.UTF8.GetString(plain));
            if (saved == null || saved.phone == null || !Regex.IsMatch(saved.revision, @"\A[0-9a-f]{32}\z"))
                throw new InvalidDataException();
            if (saved.profile != null) saved.profile.Validate(false, false);
            current = saved;
        } catch {
            // Do not break local controls if DPAPI cannot open an old profile.
            Damaged = true;
        }
    }
    void Commit(Record record) {
        byte[] plain = Encoding.UTF8.GetBytes(json.Serialize(record));
        var box = ProtectedData.Protect(plain, null, DataProtectionScope.CurrentUser);
        string tmp = file + ".new";
        File.WriteAllBytes(tmp, box);
        if (File.Exists(file)) File.Replace(tmp, file, null);
        else File.Move(tmp, file);
        current = record;
        Confirmed = false;
        Damaged = false;
    }
    static bool SameProfile(ApiProfile a, ApiProfile b) {
        if (a == null || b == null) return a == b;
        return a.format == b.format && a.auth == b.auth && a.url == b.url && a.model == b.model
            && a.exact == b.exact && a.enabled == b.enabled && a.effort == b.effort && a.key == b.key;
    }
    public void Save(ApiProfile profile, string phone, string expected) {
        if (expected != current.revision)
            throw new InvalidDataException("Телефон обновил профиль. Сначала загрузите свежие настройки.");
        if (profile != null) profile.Validate(false, false);
        // Sharing permissions are local. Changing them must not conflict with a pending phone edit.
        bool same = !Damaged && SameProfile(profile, current.profile);
        if (same && phone == current.phone) return;
        Commit(new Record { profile = profile == null ? null : profile.Copy(), phone = phone,
                            revision = same && current.revision != "0" ? current.revision : Guid.NewGuid().ToString("N") });
    }
    internal static byte[] Key(string secret, string direction) {
        using (var h = new HMACSHA256(Encoding.ASCII.GetBytes(secret)))
            return h.ComputeHash(Encoding.ASCII.GetBytes("JARVIS/1/" + direction));
    }
    // Encrypt then MAC. The MAC is over the full wire representation, not the JSON.
    static string Encrypt(string secret, string text) {
        using (var a = Aes.Create()) {
            a.Key = Key(secret, "download");
            a.GenerateIV();
            byte[] input = Encoding.UTF8.GetBytes(text);
            using (var enc = a.CreateEncryptor())
                return Convert.ToBase64String(a.IV) + "." +
                    Convert.ToBase64String(enc.TransformFinalBlock(input, 0, input.Length));
        }
    }
    internal static string DecryptAuthenticated(string secret, string box) {
        var parts = box.Split('.');
        if (parts.Length != 2) throw new InvalidDataException();
        using (var a = Aes.Create()) {
            a.Key = Key(secret, "upload");
            a.IV = Convert.FromBase64String(parts[0]);
            byte[] input = Convert.FromBase64String(parts[1]);
            using (var dec = a.CreateDecryptor())
                return Encoding.UTF8.GetString(dec.TransformFinalBlock(input, 0, input.Length));
        }
    }
    string Apply(string phone, string payload, out string audio) {
        audio = "";
        if (phone != Phone || phone.Length == 0) return "DENIED";
        var u = json.Deserialize<Update>(payload);
        if (u.op == "voice" || u.op == "audio")
            return Voice.Request(phone, u.op, u.change, u.text, u.offset, out audio);
        if (u.op == "get") {
            if (u.revision != Revision) return "PROFILE";
            if (u.saved) Confirmed = true;
            return "SAME";
        }
        if (u.op != "put" || !Regex.IsMatch(u.change, @"\A[a-f0-9]{32}\z")) return "INVALID";
        if (u.change == Revision) return "SAME"; // Lost ACK.
        if (u.revision != Revision) return "CONFLICT";
        if (u.profile != null) u.profile.Validate(false, false);
        Commit(new Record { phone = phone, revision = u.change, profile = u.profile });
        Confirmed = true; // The phone only uploads its saved copy.
        return "SAVED";
    }
    public string Reply(TrustedPhones.Phone device, string request, string box) {
        string state, audio = "";
        try {
            state = device.Id != Phone ? "DENIED" : Apply(device.Id, DecryptAuthenticated(device.Secret, box), out audio);
        } catch (IOException) {
            state = "STORAGE";
        } catch (UnauthorizedAccessException) {
            state = "STORAGE";
        } catch {
            state = "INVALID";
        }
        string data = Encrypt(device.Secret, json.Serialize(new {
            state = state, revision = state == "DENIED" ? "" : Revision,
            audio = audio, profile = state == "PROFILE" ? current.profile : null
        }));
        return Protocol.Tag(device.Secret, "SYNC " + request + " " + data) + " " + data;
    }
}
