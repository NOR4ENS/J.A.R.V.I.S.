using System;
using System.Collections.Generic;
using System.IO;
using System.Text;
using System.Text.RegularExpressions;
using System.Security.Cryptography;

// Owned by the UI thread. The QR secret only authorizes enrollment requests.
sealed class TrustedPhones {
    internal sealed class Phone {
        public string Id, Name, Secret, Envelope;
        public DateTime Until;
        public override string ToString() {
            return Name + "   ·   " + Id.Substring(0, 8);
        }
    }
    readonly string file;
    readonly List<Phone> known = new List<Phone>();
    readonly Dictionary<string, DateTime> refused = new Dictionary<string, DateTime>();
    public Phone Pending { get; private set; }
    public Phone[] Devices {
        get { return known.ToArray(); }
    }
    const int Limit = 16;
    public TrustedPhones(string folder) {
        file = Path.Combine(folder, "devices.bin");
        if (!File.Exists(file))
            return;
        var plain = ProtectedData.Unprotect(File.ReadAllBytes(file), null, DataProtectionScope.CurrentUser);
        foreach (string row in Encoding.UTF8.GetString(plain).Split(new[] { '\n' },
                                                                    StringSplitOptions.RemoveEmptyEntries)) {
            string[] fields = row.Split('|');
            if (fields.Length != 3 || !Regex.IsMatch(fields[0], @"\A[A-F0-9]{64}\z") ||
                !Regex.IsMatch(fields[2], @"\A[A-F0-9]{64}\z") || known.Count >= Limit)
                throw new InvalidDataException("Не удалось прочитать список телефонов.");
            known.Add(new Phone { Id = fields[0], Name = fields[1], Secret = fields[2] });
        }
    }
    void Save(List<Phone> next) {
        var data = new StringBuilder("\n");
        foreach (var item in next)
            data.Append(item.Id + "|" + item.Name + "|" + item.Secret + "\n");
        var encoded = ProtectedData.Protect(Encoding.UTF8.GetBytes(data.ToString()), null,
                                            DataProtectionScope.CurrentUser);
        string tmp = file + ".new";
        File.WriteAllBytes(tmp, encoded);
        if (File.Exists(file))
            File.Replace(tmp, file, null);
        else
            File.Move(tmp, file);
        known.Clear();
        known.AddRange(next);
    }
    public bool Expire(DateTime now) {
        foreach (string id in new List<string>(refused.Keys))
            if (refused[id] <= now)
                refused.Remove(id);
        foreach (var p in known)
            if (p.Until <= now)
                p.Envelope = null;
        if (Pending == null || Pending.Until > now)
            return false;
        Deny(now);
        return true;
    }
    public void Deny(DateTime now) {
        if (Pending == null)
            return;
        refused[Pending.Id] = now.AddMinutes(2);
        Pending = null;
    }
    public bool Approve(Phone expected, DateTime now) {
        Expire(now);
        if (expected == null || Pending != expected || known.Count >= Limit)
            return false;
        Save(new List<Phone>(known) { Pending });
        Pending.Until = now.AddSeconds(90);
        Pending = null;
        return true;
    }
    public void Revoke(Phone p, DateTime now) {
        var next = new List<Phone>(known);
        if (!next.Remove(p))
            return;
        Save(next);
        refused[p.Id] = now.AddMinutes(2);
    }
    static string Hex(byte[] bytes) {
        return BitConverter.ToString(bytes).Replace("-", "");
    }
    // Polling never extends the approval time or replaces a pending request.
    public string Join(string verb, DateTime now) {
        Expire(now);
        string[] parts = verb.Split(':');
        if (parts.Length != 3 || parts[0] != "JOIN" || parts[1].Length != 344 || parts[2].Length > 128)
            return "INVALID";
        byte[] modulus = Convert.FromBase64String(parts[1]);
        if (modulus.Length != 256 || (modulus[0] & 128) == 0 || (modulus[255] & 1) == 0)
            return "INVALID";
        string name = Regex
                          .Replace(Encoding.UTF8.GetString(Convert.FromBase64String(parts[2])),
                                   @"[^\p{L}\p{N} ._()+-]", "")
                          .Trim();
        if (name.Length == 0 || name.Length > 40)
            return "INVALID";
        string id;
        using (var sha = SHA256.Create()) id = Hex(sha.ComputeHash(modulus));
        if (refused.ContainsKey(id))
            return "DENIED";
        var item = known.Find(x => x.Id == id);
        if (item != null)
            return item.Envelope == null ? "EXPIRED" : "GRANTED:" + item.Envelope;
        if (known.Count >= Limit)
            return "FULL";
        if (Pending != null)
            return Pending.Id == id ? "WAIT" : "BUSY";
        byte[] secret = new byte[32];
        using (var rng = RandomNumberGenerator.Create()) rng.GetBytes(secret);
        using (var rsa = new RSACng()) {
            rsa.ImportParameters(new RSAParameters { Modulus = modulus, Exponent = new byte[] { 1, 0, 1 } });
            var wrapped = rsa.Encrypt(secret, RSAEncryptionPadding.OaepSHA256);
            Pending = new Phone { Id = id, Name = name, Secret = Hex(secret),
                                  Envelope = Convert.ToBase64String(wrapped), Until = now.AddSeconds(90) };
        }
        return "WAIT";
    }
}
