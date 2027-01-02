package local.jarvis.app;

import java.io.PrintWriter;
import java.util.UUID;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

public class TestLink {
    public static void main(String[] args) throws Exception {
        byte[] data = Link.magic("02-00-00-00-00-01");
        if (data.length != 102)
            throw new AssertionError();
        for (int i = 0; i < 6; i++)
            if (data[i] != -1)
                throw new AssertionError();
        for (int i = 6; i < 102; i++)
            if (data[i] != new byte[] {2, 0, 0, 0, 0, 1}[i % 6])
                throw new AssertionError();
        String key = "1234567890ABCDEFFFFF";
        if (Link.timeout("LIST") != 8000 || Link.timeout("OPEN:a0123456789abcde") != 8000 ||
            Link.timeout("CLOSE:a0123456789abcde") != 8000 || Link.timeout("PING") != 2400 ||
            Link.timeout("CLOSE:antigravity") != 2400 || Link.timeout("OPEN:u0123456789ab") != 2400 ||
            Link.timeout("DO:browser") != 4000 || Link.timeout("DO:youtube_pause") != 33000)
            throw new AssertionError("Command and discovery timeouts");
        if (args.length > 0 && args[0].equals("catalog")) {
            List<String> rows = Files.readAllLines(Paths.get("catalog.txt"));
            String message = rows.get(0);
            String payload = message.substring(0, message.lastIndexOf(' '));
            String result = Link.parseReply("LIST", key, payload, message, Link.bytes(rows.get(1)));
            if (!result.equals("files|Проводник;calc|Калькулятор;a0123456789abcde|Blender 5.3"))
                throw new AssertionError("Catalog mismatch");
            if (!Link.parseReply("LIST", key, payload, message, Link.bytes(rows.get(2))).isEmpty())
                throw new AssertionError("Expected an empty catalog");
            System.out.println("Signed C# catalog decoded in Java, including Cyrillic and empty list");
            return;
        }
        String code = "JRR1|10.23.45.67|10.23.45.255|02:00:00:00:00:01|" + key;
        Link.pair(code);
        for (String invalid :
            new String[] {code + "|extra", code.replace("JRR1", "OTHER"), code.replace("10.", "192.0."),
                code.replace("10.", "010."), code.replace("02:", "FF:"), code.replace(key, ""), ""}) {
            boolean rejected = false;
            try {
                Link.pair(invalid);
            } catch (Exception expected) {
                rejected = true;
            }
            if (!rejected)
                throw new AssertionError("Malformed pairing code accepted");
        }
        try (PrintWriter out = new PrintWriter("vectors.txt", "US-ASCII")) {
            for (String cmd : new String[] {"PING", "OFF", "LIST", "OPEN:files", "CLOSE:antigravity",
                    "OPEN:a0123456789abcde", "CLOSE:a0123456789abcde"}) {
                String s = cmd + " 2000000000 " + UUID.randomUUID();
                out.println(s + " " + Link.tag(key, s) + "|" + Link.tag(key, "OK " + s));
            }
        }
        System.out.println("Wake-on-LAN bytes, pairing validation and protocol fixtures passed");
    }
}
