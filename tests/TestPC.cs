using System;
using System.IO;
using System.Drawing;
using System.Drawing.Imaging;
using System.Net;

// No real pairing data, network traffic, process launches or power actions.
class TestPC {
    [STAThread]
    public static void Main() {
        JarvisPC.Dependencies();
        Check();
    }

    static void Check() {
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
            if (auth.Check(request, key, 2000000090) != null ||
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
}
