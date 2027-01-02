using System;
using System.IO;
using System.Drawing;
using System.Drawing.Imaging;
using System.Net;
using System.Collections.Generic;

// No real pairing data, network traffic, process launches or power actions.
class TestPC {
    [STAThread]
    public static void Main() {
        JarvisPC.Dependencies();
        Check();
    }

    static void Check() {
        if (ServicePointManager.SecurityProtocol != SecurityProtocolType.SystemDefault)
            throw new Exception("Provider connections must follow the OS TLS policy");
        Providers();
        Updates();
        if (!JarvisPC.ListsPort("443,45170-45180",45173) || JarvisPC.ListsPort("45172,45174-45175",45173)
            || !JarvisPC.ListsPort("*",45173) || !JarvisPC.ListsPort("45173",45173))
            throw new Exception("firewall port matching");
        const string key = "1234567890ABCDEFFFFF";
        string data = "JRR1|10.23.45.67|10.23.45.255|02:00:00:00:00:01|" + key;
        using (Bitmap image = PairCode.Encode(data)) image.Save("qr-fixture.png", ImageFormat.Png);
        using (Bitmap image = PairCode.Cover(data)) image.Save("qr-cover.png", ImageFormat.Png);
        var list = new Programs(Directory.GetCurrentDirectory());
        if (!list.Items.Exists(x => x.Id == "files") || list.Launch("no-such-app"))
            throw new Exception("catalog");
        ProgramCatalog();
        Discovery();
        var ip = IPAddress.Parse("10.23.45.67");
        var other = IPAddress.Parse("10.23.44.67");
        if (!JarvisPC.SameNetwork(other, ip, IPAddress.Parse("255.255.254.0")) ||
            JarvisPC.SameNetwork(other, ip, IPAddress.Parse("255.255.255.0")) ||
            JarvisPC.SameNetwork(IPAddress.Parse("10.23.45.240"), ip, IPAddress.Parse("255.255.255.128")))
            throw new Exception("subnet mask");
        var auth = new Protocol();
        foreach (string row in File.ReadAllLines("vectors.txt")) {
            var fields = row.Split('|');
            var request = fields[0];
            var expected = fields[1];
            if (!Protocol.WrongClock(request, key, 2000000090) ||
                Protocol.WrongClock(request, "other", 2000000090) ||
                Protocol.WrongClock(request, key, 2000000045) ||
                auth.Check(request, key, 2000000090) != null ||
                auth.Check(request, "other", 2000000000) != null ||
                auth.Check(request, key, 2000000000) != expected ||
                auth.Check(request, key, 2000000000) != null)
                throw new Exception("protocol check");
            if (request.StartsWith("LIST ", StringComparison.Ordinal)) {
                File.WriteAllLines("catalog.txt", new[] {
                    request, Protocol.CatalogReply(key, request, "files|Проводник;calc|Калькулятор;a0123456789abcde|Blender 5.3"),
                    Protocol.CatalogReply(key, request, "")
                });
            }
        }
        foreach (string verb in new[] { "OTHER", "OPEN:", "OPEN:with/path", "OPEN:12345678901234567",
                     "CLOSE:", "CLOSE:with/path", "CLOSE:12345678901234567", "CLOSE:App", "CLOSE:*",
                     "CLOSE:app.exe", "CLOSE:app:all", "DO:close", "DO:close:YWJj" }) {
            string message = verb + " 2000000000 " + Guid.NewGuid().ToString();
            if (auth.Check(message + " " + Protocol.Tag(key, message), key, 2000000000) != null)
                throw new Exception(verb);
        }
        Console.WriteLine(
            "C# catalog, network masks, Java signatures, timestamps and replay checks passed");
    }

    static void ProgramCatalog() {
        string dir = Directory.CreateDirectory("test-catalog").FullName;
        string app = Path.Combine(dir, "Antigravity.exe"), file = Path.Combine(dir, "programs.txt");
        File.WriteAllText(app, "");
        var defaults = new Programs(dir, app);
        if (!defaults.Catalog().Contains("antigravity|Antigravity") ||
                defaults.Close("unknown") != "MISSING" || defaults.Close("files") != "UNAVAILABLE" ||
                defaults.Close("browser") != "UNAVAILABLE")
            throw new Exception("program controls");
        string copy = Path.Combine(Directory.CreateDirectory(Path.Combine(dir, "other")).FullName,
                                   "AnTiGrAvItY.exe");
        File.WriteAllText(copy, "");
        string before = defaults.Catalog();
        if (defaults.AddCustom(copy) == null || defaults.Catalog() != before)
            throw new Exception("second copy could displace the default Antigravity on restart");
        File.WriteAllText(file, "disable|antigravity\n");
        var disabled = new Programs(dir, app);
        if (disabled.Enabled("antigravity") || disabled.Close("antigravity") != "MISSING")
            throw new Exception("disabled program");
        const string id = "u0123456789ab";
        File.WriteAllText(file, id + "|" + app);
        var custom = new Programs(dir, app);
        if (!custom.Enabled(id) || custom.Enabled("antigravity") || !custom.Catalog().Contains(id + "|Antigravity"))
            throw new Exception("custom ID lost on upgrade");
        const string otherId = "u0123456789ac";
        File.WriteAllLines(file, new[] { id + "|" + app, otherId + "|" + copy });
        var previous = new Programs(dir, app);
        if (previous.Enabled("antigravity") || !previous.Items.Exists(x => x.Id == id && x.FileName == app) ||
            !previous.Items.Exists(x => x.Id == otherId && x.FileName == copy))
            throw new Exception("existing custom Antigravity copies must keep their IDs and paths");
        File.Delete(app);
        if (custom.Close(id) != "MISSING") throw new Exception("deleted program");
        File.WriteAllText(app, "");
        var rows = new List<string>();
        int slots = 16 - disabled.Items.Count;
        for (int i = 0; i < slots; i++) {
            string exe = Path.Combine(dir, "fixture" + i + ".exe");
            File.WriteAllText(exe, "");
            rows.Add("u" + i.ToString("x12") + "|" + exe);
        }
        File.WriteAllLines(file, rows);
        var full = new Programs(dir, app);
        if (full.Items.Count != 16 || full.Enabled("antigravity") || full.Items.FindAll(x => x.Custom).Count != slots)
            throw new Exception("upgrade displaced a custom program");
        if (disabled.AddCustom(copy) != null || !disabled.Items.Exists(x => x.Custom && x.FileName == copy))
            throw new Exception("explicit switch to a custom Antigravity copy was blocked");
        string browser = Path.Combine(dir, "FixtureWeb.exe");
        File.WriteAllText(Path.Combine(dir, "browser.txt"), "exe:" + browser);
        rows.Clear();
        foreach (string path in new[] { browser, Path.Combine(dir, "ChRoMe.exe"), Path.Combine(dir, "explorer.exe") }) {
            File.WriteAllText(path, "");
            rows.Add("u" + rows.Count.ToString("x12") + "|" + path);
        }
        rows.Add(id + "|" + System.Windows.Forms.Application.ExecutablePath);
        File.WriteAllLines(file, rows);
        var protectedApps = new Programs(dir, app);
        foreach (string row in rows) {
            string alias = row.Split('|')[0];
            if (!protectedApps.Enabled(alias) || protectedApps.Close(alias) != "UNAVAILABLE")
                throw new Exception("custom alias bypassed window protection");
        }
        Console.WriteLine("C# Antigravity catalog, disabled entries, custom IDs and full list passed");
    }

    static void Discovery() {
        // Isolated menu and empty EXEs. Do not inspect the real menu or any live windows.
        string dir = Directory.CreateDirectory("test-discovery").FullName;
        string root = Directory.CreateDirectory(Path.Combine(dir, "Applications")).FullName;
        string menu = Directory.CreateDirectory(Path.Combine(dir, "Menu", "Editors")).FullName;
        string settings = Path.Combine(dir, "program-discovery.txt");
        Func<string,string> fixture = name => {
            string path = Path.Combine(root, name + ".exe");
            Directory.CreateDirectory(Path.GetDirectoryName(path));
            File.WriteAllText(path, "");
            return path;
        };
        string editor = fixture("editor"), notes = fixture("Notes");
        string other = fixture(@"..\Applications2\outside");
        var visible = new List<string> { editor, notes, notes, fixture("chrome"), fixture("Discord"),
            fixture("powershell"), fixture("SetupWizard"), fixture(@"Temp\Scratch"), Path.GetFullPath(other) };
        string linkPath = Path.Combine(menu, "Blender 5.3.lnk");
        dynamic shell = Activator.CreateInstance(Type.GetTypeFromProgID("WScript.Shell", true));
        dynamic shortcut = shell.CreateShortcut(linkPath);
        shortcut.TargetPath = editor;
        shortcut.Save();
        dynamic withArgs = shell.CreateShortcut(Path.Combine(menu, "With Arguments.lnk"));
        withArgs.TargetPath = fixture("withargs");
        withArgs.Arguments = "--example";
        withArgs.Save();
        File.WriteAllText(Path.Combine(menu, "Broken.lnk"), "");
        int scans = 0;
        var scan = new ProgramDiscovery(new[] { root }, new[] { Path.GetDirectoryName(menu) },
                                        () => { scans++; return visible; });
        Func<Programs> load = () => new Programs(dir, null, true, scan);
        string id = ProgramDiscovery.Id(editor);
        var p = load();
        if (p.Automatic || p.Catalog().Contains(id) || p.Enabled(id) || scans != 0)
            throw new Exception("discovery must be opt-in");
        p.SetAutomatic(true);
        p = load();
        string catalog = p.Catalog();
        if (!p.Automatic || !catalog.Contains(id + "|Blender 5.3") || !catalog.Contains("|Notes") ||
            catalog.Contains(root) || catalog.Contains(".exe") || id != ProgramDiscovery.Id(editor.ToUpperInvariant()) ||
            scans != 1 || p.Available().FindAll(x => x.Automatic).Count != 2 || !p.Enabled(id))
            throw new Exception("automatic catalog, shortcut filtering, deduplication or opaque ID");
        string second = fixture("Blender 5.4");
        string secondRow = ProgramDiscovery.Id(second) + "|Blender 5.4";
        visible.Add(second);
        string current = p.Catalog();
        if (!current.Contains(secondRow) || !current.Contains(id + "|Blender 5.3"))
            throw new Exception("LIST hid a second version that needs disambiguation");
        visible.Remove(second);
        if (p.Catalog().Contains(secondRow) || p.Enabled(ProgramDiscovery.Id(second)))
            throw new Exception("stale window remained in LIST");
        p.Remove(p.Available().Find(x => x.Id == id));
        p.SetAutomatic(false);
        p = load();
        if (p.Automatic || p.Catalog().Contains("|Notes")) throw new Exception("opt out");
        p.SetAutomatic(true);
        p = load();
        if (p.Catalog().Contains(id) || p.Enabled(id) || p.Close(id) != "MISSING")
            throw new Exception("a hidden automatic program reappeared");
        p.SetAutomatic(true, true);
        if (!p.Enabled(id) || p.AddCustom(editor) != null || p.Catalog().Contains(id))
            throw new Exception("manual entries must override discovered programs");
        p.Remove(p.Items.Find(x => x.Custom && x.FileName == editor));
        p = load();
        if (p.Enabled(id)) throw new Exception("manual removal must exclude the corresponding automatic entry");
        p.SetAutomatic(true, true);
        visible.Remove(editor);
        if (!p.Enabled(id)) throw new Exception("ordinary shortcut missing");
        File.Delete(linkPath);
        if (p.Enabled(id)) throw new Exception("stale automatic ID");
        for (int i = 0; i < 160; i++) visible.Add(fixture(new string('Ж', 44) + i));
        int count = p.Available().Count;
        if (count < 90 || count > 128 || Protocol.CatalogReply("test", "LIST", p.Catalog()).Length > 16384)
            throw new Exception("catalog does not fit in one Android receive buffer");
        File.WriteAllLines(settings, new[] { "on", "invalid exclusion" });
        if (load().Automatic) throw new Exception("corrupt exclusion list must disable discovery");
        Console.WriteLine("C# opt-in discovery, menu links, filters, exclusions and packet size passed");
    }

    static void Updates() {
        Version v = UpdateFeed.Parse("0.10.0\n");
        if (v <= UpdateFeed.Parse("0.9.99") || UpdateFeed.Parse("9999.0.1").Major != 9999 ||
                UpdateFeed.Installed.Revision != -1) throw new Exception("numeric release ordering");
        foreach (var invalid in new[] { "", "1.2.3.4", "1.1", "01.2.0", "1.2.10000", "1.2.3\r\n", "3.0.1\n\n",
                "١.١.١", "v1.2.3", "1.2.3 ", "2.0.0\nhttps://example.org", "1.2.3-rc", new string('9', 4096) }) {
            try { UpdateFeed.Parse(invalid); throw new Exception("invalid release accepted"); }
            catch (InvalidDataException) { }
        }
        string path = Path.Combine(Directory.GetCurrentDirectory(), "updates.txt");
        var settings = UpdateSettings.Load(path);
        var now = DateTime.UtcNow;
        if (!settings.Due(now) || settings.Available) throw new Exception("first update");
        settings.LastAttempt = now;
        settings.Latest = UpdateFeed.Installed;
        if (settings.Available || !settings.Save(path)) throw new Exception("current version");
        settings = UpdateSettings.Load(path);
        if (settings.Due(now.AddDays(1).AddTicks(-1)) || !settings.Due(now.AddDays(1)) ||
                !settings.Due(now.AddMinutes(-1))) throw new Exception("daily schedule");
        settings.Automatic = false;
        settings.Latest = UpdateFeed.Parse("9999.9999.9999");
        if (!settings.Save(path)) throw new Exception("update preferences");
        settings = UpdateSettings.Load(path);
        if (settings.Due(now.AddDays(3)) || !settings.Available) throw new Exception("offline cache");
        File.WriteAllText(path, "off\n123\nbad-version\n");
        settings = UpdateSettings.Load(path);
        if (settings.Automatic || settings.Available) throw new Exception("corrupt cache");
        Console.WriteLine("C# update feed, cache, automatic interval and opt-out passed");
    }
    static void Providers() {
        foreach (string format in ApiProfile.Formats) {
            var p = new ApiProfile { format = format, url = "https://example.org", model = "test-01",
                                     key = "test-only", enabled = true };
            p.Validate(false, true);
            bool gemini = format == "gemini";
            if (p.Endpoint(true) != "https://example.org/" + (gemini ? "v1beta" : "v1") + "/models")
                throw new Exception("catalog endpoint");
            var fromList = p.Copy();
            fromList.url = p.Endpoint(true) + "/";
            if (fromList.Endpoint(true) != p.Endpoint(true) || fromList.Endpoint(false) != p.Endpoint(false))
                throw new Exception("pasted catalog URL");
            if (gemini) {
                var exact = p.Copy();
                exact.url = p.Endpoint(false) + "?api-version=1";
                exact.exact = true;
                if (exact.ForModel("demo-02") != "https://example.org/v1beta/models/demo-02:generateContent?api-version=1"
                    || exact.ForModel("../demo") != exact.url) throw new Exception("Gemini model update");
            }
            if (!ProviderApi.Http(400, "unsupported_parameter").Contains("Как у провайдера") ||
                ProviderApi.Http(401, "private-fixture").Contains("private-fixture"))
                throw new Exception("unsafe provider message");
            var catalog = ProviderApi.Decode(gemini
                ? @"{""models"":[{""name"":""models/demo"",""supportedGenerationMethods"":[""generateContent""]},{""name"":""models/no"",""supportedGenerationMethods"":[]}]}"
                : @"{""data"":[{""id"":""demo""},{""id"":""demo""},{""id"":""bad id""},null]}");
            var ids = new SortedSet<string>(StringComparer.Ordinal);
            ProviderApi.Collect(p, catalog, ids);
            if (ids.Count != 1 || !ids.Contains("demo") || ProviderApi.Probe(p).Contains(p.key))
                throw new Exception("model list");
            string output = @"{""say"":""Да"",""actions"":[]}";
            object part = new { type = "text", text = output };
            object message = format == "chat" ? (object)new { choices = new[] { new { message = new { content = output } } } }
                : format == "responses" ? (object)new { output_text = output }
                : gemini ? (object)new { candidates = new[] { new { content = new { parts = new[] { part } } } } }
                : (object)new { content = new[] { part } };
            ProviderApi.Check(p, ProviderApi.Decode(new System.Web.Script.Serialization.JavaScriptSerializer().Serialize(message)));
            object partial = format == "chat" ? (object)new { choices = new[] { new { finish_reason = "length", message = new { content = output } } } }
                : format == "responses" ? (object)new { status = "incomplete", output_text = output }
                : gemini ? (object)new { candidates = new[] { new { finishReason = "MAX_TOKENS", content = new { parts = new[] { part } } } } }
                : (object)new { stop_reason = "max_tokens", content = new[] { part } };
            try {
                ProviderApi.Check(p, ProviderApi.Decode(new System.Web.Script.Serialization.JavaScriptSerializer().Serialize(partial)));
                throw new Exception("incomplete response verified: " + format);
            } catch (InvalidDataException) { }
            foreach (string invalid in new[] { "http://example.org", "https://secret@example.org",
                "https://example.org?api-key=key", "https://example.org/api/../fake",
                "https://example.org/a%2fb", "https://example.org:0", "https://example.org/" + "\n" }) {
                p.url = invalid;
                try { p.Validate(false, true); throw new Exception("bad URI accepted: " + invalid); }
                catch (InvalidDataException) { }
            }
        }
        var api = new ApiProfile { url = "https://example.org:8443/v2/responses?api-version=1",
                                   format = "responses", model = "m" };
        if (api.Endpoint(true) != "https://example.org:8443/v2/models?api-version=1") throw new Exception("query");
        string fixture = System.Reflection.Assembly.GetExecutingAssembly().Location;
        if (BrowserSettings.Executable("\"" + fixture + "\" --flag \"%1\"") != fixture ||
            BrowserSettings.Executable(fixture + " --flag") != fixture ||
            BrowserSettings.Executable(@"\\remote\shared\test.exe") != null ||
            BrowserSettings.Executable("unknown.exe") != null)
            throw new Exception("local browser detection");
        string chrome = NativeHost.BrowserChannel(@"C:\Browser\chrome.exe");
        if (String.IsNullOrEmpty(chrome) || NativeHost.BrowserChannel(null) != null ||
            chrome != NativeHost.BrowserChannel(@"c:\BROWSER\Chrome.exe") ||
            chrome == NativeHost.BrowserChannel(@"C:\Browser\msedge.exe") ||
            chrome == NativeHost.BrowserChannel(@"C:\Portable\chrome.exe") ||
            NativeHost.BrowserChannel(@"C:\Local\Microsoft\WindowsApps\Mozilla.Firefox_n80bbvh6b1yt2\firefox.exe") !=
                NativeHost.BrowserChannel(@"C:\Program Files\WindowsApps\Mozilla.Firefox_1.0_x64__n80bbvh6b1yt2\firefox.exe"))
            throw new Exception("browser extension routing");
        Console.WriteLine("C# provider formats, catalogs, responses, URL checks and browser discovery passed");
    }
}
