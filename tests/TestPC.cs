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
                    request, Protocol.CatalogReply(key, request, "files|Проводник;calc|Калькулятор"),
                    Protocol.CatalogReply(key, request, "")
                });
            }
        }
        foreach (string verb in new[] { "OTHER", "OPEN:", "OPEN:with/path", "OPEN:12345678901234567" }) {
            string message = verb + " 2000000000 " + Guid.NewGuid().ToString();
            if (auth.Check(message + " " + Protocol.Tag(key, message), key, 2000000000) != null)
                throw new Exception(verb);
        }
        Console.WriteLine(
            "C# catalog, network masks, Java signatures, timestamps and replay checks passed");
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
