package local.jarvis.app;
import java.io.*;
import java.net.SocketTimeoutException;
import java.nio.file.*;
import java.util.*;
public class Loopback {
    static final String master = "1234567890ABCDEFFFFF", ip = "127.0.0.1";
    static final BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
    static void expect(boolean value) {
        if (!value)
            throw new AssertionError();
    }
    static void ui(String command, String expected) throws Exception {
        System.out.println(command);
        System.out.flush();
        expect(expected.equals(reader.readLine()));
    }
    static void blocked(String key) throws Exception {
        try {
            Link.request(ip, key, "PING");
            throw new AssertionError("untrusted device");
        } catch (SocketTimeoutException expected) {
        }
    }
    static String enroll(String model) throws Exception {
        Link.Enrollment phone = new Link.Enrollment(model);
        expect(phone.poll(ip, master).equals("WAIT"));
        expect(phone.poll(ip, master).equals("WAIT"));
        expect(new Link.Enrollment("Other").poll(ip, master).equals("BUSY"));
        ui("approve", phone.code);
        String token = phone.poll(ip, master);
        expect(token.length() == 64 && token.equals(phone.poll(ip, master)));
        expect(Link.checkPC(ip, token) == Link.Connection.ONLINE);
        return token;
    }
    public static void main(String[] argv) throws Exception {
        Path file = Paths.get("test-tokens.txt");
        if (argv[0].equals("first")) {
            ui("count", "0");
            blocked(master);
            blocked(String.join("", Collections.nCopies(64, "F")));
            Link.Enrollment rejected = new Link.Enrollment("Android 1");
            expect(rejected.poll(ip, master).equals("WAIT"));
            ui("deny", rejected.code);
            expect(rejected.poll(ip, master).equals("DENIED"));
            Link.Enrollment expired = new Link.Enrollment("Android 2");
            expect(expired.poll(ip, master).equals("WAIT"));
            ui("expire", "expired");
            expect(expired.poll(ip, master).equals("DENIED"));
            String first = enroll("Redmi 8"), second = enroll("Второй телефон");
            expect(!first.equals(second));
            ui("count", "2");
            Files.write(file, Arrays.asList(first, second));
        } else {
            List<String> tokens = Files.readAllLines(file);
            String first = tokens.get(0), second = tokens.get(1);
            if (argv[0].equals("restart")) {
                ui("count", "2");
                expect(Link.checkPC(ip, first) == Link.Connection.ONLINE);
                expect(Link.checkPC(ip, second) == Link.Connection.ONLINE);
                ui("hidden", "hidden");
                String catalog = Link.request(ip, first, "LIST");
                expect(!catalog.contains("browser|") && catalog.contains("notepad|Блокнот"));
                for (String cmd : new String[] {"OPEN:browser", "DO:browser", "DO:youtube",
                         PcAction.make("youtube_play", "факты о лифтах").wire(), "OPEN:unknown"})
                    expect("UNAVAILABLE".equals(Link.request(ip, first, cmd)));
                expect("MISSING".equals(Link.request(ip, first, "DO:back")));
                // The fixture replaces the system shutdown program with a nonexistent path.
                expect(Link.contact(ip, first, true));
                ui("countdown", "cancelled");
                ui("revoke", "revoked");
            }
            ui("count", "1");
            expect(Link.checkPC(ip, first) == Link.Connection.NO_REPLY);
            blocked(master);
            expect(Link.checkPC(ip, second) == Link.Connection.ONLINE);
        }
    }
}
