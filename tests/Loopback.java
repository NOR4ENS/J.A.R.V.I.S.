package local.jarvis.app;
import java.io.*;
import java.net.SocketTimeoutException;
import java.nio.file.*;
import java.util.*;
import org.json.*;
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
    static String show() throws Exception {
        System.out.println("show");
        System.out.flush();
        String key = reader.readLine();
        expect(key.matches("[A-F0-9]{20}"));
        return key;
    }
    static void expired(Link.Enrollment phone, String key) throws Exception {
        try {
            phone.poll(ip, key);
            throw new AssertionError("inactive invitation");
        } catch (SocketTimeoutException expected) {}
    }
    static void profile(String first, String second) throws Exception {
        String read = "{\"op\":\"get\"}";
        expect(new JSONObject(Link.secure(ip, first, read)).getString("state").equals("DENIED"));
        ui("share","shared");
        expect(new JSONObject(Link.secure(ip, second, read)).getString("state").equals("DENIED"));
        JSONObject data = new JSONObject(Link.secure(ip, first, read));
        JSONObject p = data.getJSONObject("profile");
        expect(p.getString("model").equals("model-pc") && p.getString("key").equals("secret-fixture"));
        p.put("model","model-phone");
        String id = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        JSONObject write = new JSONObject().put("op","put").put("profile",p).put("change",id)
            .put("revision",data.getString("revision"));
        expect(new JSONObject(Link.secure(ip, first, write.toString())).getString("state").equals("SAVED"));
        expect(new JSONObject(Link.secure(ip, first, write.toString())).getString("state").equals("SAME"));
        write.put("change","bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb");
        expect(new JSONObject(Link.secure(ip, first, write.toString())).getString("state").equals("CONFLICT"));
        ui("profile","model-phone True");
    }
    static String exchange(android.content.Context app, int mode) throws Exception {
        return exchange(app, mode, null, null);
    }
    static String exchange(android.content.Context app, int mode, ProfileSync.Deletion confirmed,
                           ProfileSync.Deletion[] prompt) throws Exception {
        java.util.concurrent.ArrayBlockingQueue<String> replies = new java.util.concurrent.ArrayBlockingQueue<>(1);
        ProfileSync.start(app,mode,confirmed,(message, deletion) -> {
            if (prompt != null) prompt[0] = deletion;
            replies.add(message);
        });
        String result = replies.poll(12,java.util.concurrent.TimeUnit.SECONDS);
        if (result == null) throw new AssertionError("sync timeout");
        return result;
    }
    static void syncProfile(String first) throws Exception {
        android.content.Context app = new android.content.Context();
        android.content.SharedPreferences settings = app.getSharedPreferences("jarvis",0);
        settings.edit().putString("ip",ip).putString("deviceToken",CloudPrefs.sealDevice(first)).commit();
        CloudPrefs vault = new CloudPrefs(app);
        expect(!vault.syncing());
        expect(exchange(app,ProfileSync.PUSH).contains("Сначала сохраните"));
        ui("profile","model-phone True");
        ui("resave","unchanged");
        ui("receipt","waiting");
        app.getSharedPreferences("keyruo-private",0).failNextCommit();
        expect(exchange(app,ProfileSync.PULL).contains("свободное место"));
        ui("receipt","waiting");
        expect(!vault.syncing() && !vault.has() && vault.provider() == null);
        expect(exchange(app,ProfileSync.PULL).startsWith("Синхронизировано"));
        ui("receipt","confirmed");
        expect(vault.syncing() && vault.enabled() && vault.has() && !vault.pending());
        // Read the saved PC profile from fresh preferences before another exchange
        // can repair a missing field. The simulated device keystore survives.
        String revision = vault.revision();
        app = app.restart();
        vault = new CloudPrefs(app);
        expect(vault.enabled() && vault.has() && vault.syncing() && !vault.pending());
        expect(!revision.isEmpty() && revision.equals(vault.revision()));
        expect(first.equals(CloudPrefs.device(app.getSharedPreferences("jarvis",0))));
        Provider saved = vault.provider();
        expect(saved != null && "model-phone".equals(saved.model));
        expect("secret-fixture".equals(vault.load(saved)));
        for (String file : new String[]{"jarvis", "keyruo-private"}) {
            String stored = app.getSharedPreferences(file,0).getAll().toString();
            expect(!stored.contains("secret-fixture") && !stored.contains(first));
        }
        String stamp = vault.stamp();
        vault.save(saved,"",true,vault.effort());
        vault.save(saved,"secret-fixture",true,vault.effort());
        expect(!vault.pending() && stamp.equals(vault.stamp()));
        Provider same = Provider.create(saved.format,saved.url,"model-next",saved.authSetting);
        expect(vault.load(same).equals("secret-fixture"));
        expect(vault.load(Provider.create(saved.format,"https://elsewhere.invalid","model-next",saved.authSetting)).isEmpty());
        expect(!app.getSharedPreferences("keyruo-private",0).getAll().toString().contains("secret-fixture"));
        vault.save(same,"",true,"medium");
        expect(vault.pending());
        String pending = vault.stamp();
        expect(!stamp.equals(pending));
        vault.save(same,"",true,"medium");
        expect(vault.pending() && pending.equals(vault.stamp()));
        ui("resave","unchanged");
        expect(exchange(app,ProfileSync.AUTO).startsWith("Синхронизировано"));
        ui("profile","model-next True");
        expect(!vault.pending());
        ui("share","shared");
        ui("receipt","waiting");
        vault.save(saved,"",true,"low");
        expect(exchange(app,ProfileSync.AUTO).contains("Оба устройства"));
        ui("profile","model-pc True");
        expect(vault.pending() && vault.provider().model.equals("model-phone"));
        String conflictEdit = vault.stamp();
        expect(exchange(app,ProfileSync.PUSH).startsWith("Синхронизировано"));
        expect(conflictEdit.equals(vault.revision()));
        // Simulate an interrupted phone after the PC accepted the conflict resolution.
        app.getSharedPreferences("keyruo-private",0).edit()
            .putString("pcRevision",pending).putBoolean("pending",true).commit();
        expect(exchange(app,ProfileSync.AUTO).startsWith("Синхронизировано"));
        expect(!vault.pending() && conflictEdit.equals(vault.revision()));
        ui("profile","model-phone True");
        vault.clear();
        expect(exchange(app,ProfileSync.AUTO).startsWith("Синхронизировано"));
        ui("profile","model-phone False");
        ui("share","shared");
        ui("receipt","waiting");
        String previous = vault.revision();
        app.getSharedPreferences("keyruo-private",0).failNextCommit();
        expect(exchange(app,ProfileSync.AUTO).contains("свободное место"));
        ui("receipt","waiting");
        expect(previous.equals(vault.revision()) && !vault.has() && !vault.pending());
        expect("model-phone".equals(new CloudPrefs(app.restart()).provider().model));
        expect(exchange(app,ProfileSync.AUTO).startsWith("Синхронизировано"));
        ui("receipt","confirmed");
        expect(vault.provider().model.equals("model-pc") && vault.load(saved).equals("secret-fixture"));
        app.getSharedPreferences("keyruo-private",0).failNextCommit();
        try {
            vault.clear();
            throw new AssertionError("Failed deletion reported success");
        } catch (Brain.Failure expected) {
            expect(vault.enabled() && !vault.pending() && vault.load(saved).equals("secret-fixture"));
        }
        ProfileSync.Deletion[] prompt = new ProfileSync.Deletion[1];
        ui("empty","empty");
        vault.save(same,"",true,"medium");
        expect(exchange(app,ProfileSync.AUTO).contains("Оба устройства"));
        exchange(app,ProfileSync.PULL,null,prompt);
        expect(prompt[0] != null && vault.has() && vault.pending());
        // A new edit invalidates the outstanding confirmation.
        vault.save(saved,"",true,"medium");
        expect(exchange(app,ProfileSync.PULL,prompt[0],null).contains("Оба устройства"));
        expect(vault.has() && vault.pending());
        exchange(app,ProfileSync.PULL,null,prompt);
        expect(exchange(app,ProfileSync.PULL,prompt[0],null).startsWith("Синхронизировано"));
        expect(!vault.has() && !vault.pending() && vault.provider() == null);
        ui("share","shared");
        expect(exchange(app,ProfileSync.AUTO).startsWith("Синхронизировано"));
        vault.save(same,"",true,"low");
        expect(exchange(app,ProfileSync.AUTO).startsWith("Синхронизировано"));
        ui("share","shared");
        vault.save(null,"",false,"default");
        expect(exchange(app,ProfileSync.AUTO).contains("Оба устройства"));
        exchange(app,ProfileSync.PUSH,null,prompt);
        expect(prompt[0] != null && vault.pending());
        ui("profile","model-pc True");
        expect(exchange(app,ProfileSync.PUSH,prompt[0],null).startsWith("Синхронизировано"));
        ui("profile","empty");
        ui("share","shared");
        expect(exchange(app,ProfileSync.AUTO).startsWith("Синхронизировано"));
        vault.save(saved,"",true,"default");
        expect(exchange(app,ProfileSync.AUTO).startsWith("Синхронизировано"));
        ui("profile","model-phone True");
        ProfileSync.stop(app);
        expect(!vault.syncing() && vault.has());
    }
    static void live(String first, String second) throws Exception {
        String id = UUID.randomUUID().toString().replace("-", "");
        JSONObject query = new JSONObject().put("op","voice").put("change",id)
            .put("text","Сэр, свет от Солнца доходит до Земли примерно за восемь минут.");
        expect(new JSONObject(Link.secure(ip, first, query.toString())).getString("state").equals("OFFLINE"));
        ui("voice","voice");
        ByteArrayOutputStream sound = new ByteArrayOutputStream();
        expect(new JSONObject(Link.secure(ip, second, query.toString())).getString("state").equals("DENIED"));
        long until = System.currentTimeMillis() + 175000;
        while (System.currentTimeMillis() < until) {
            JSONObject reply = new JSONObject(Link.secure(ip,first,query.put("offset",sound.size()).toString()));
            String state = reply.getString("state");
            if ("OFFLINE".equals(state)) { Thread.sleep(500); continue; }
            query.put("op","audio").remove("text");
            if ("WAIT".equals(state)) { Thread.sleep(250); continue; }
            if ("END".equals(state)) {
                expect(sound.size() > 48000 && sound.size() < 2000000);
                Files.write(Paths.get("live.pcm"),sound.toByteArray());
                return;
            }
            expect("AUDIO".equals(state));
            sound.write(Base64.getDecoder().decode(reply.getString("audio")));
        }
        throw new AssertionError("no voice received");
    }
    static String enroll(String model) throws Exception {
        String master = show();
        Link.Enrollment phone = new Link.Enrollment(model);
        expect(phone.poll(ip, master).equals("WAIT"));
        expect(phone.poll(ip, master).equals("WAIT"));
        expired(new Link.Enrollment("Other"), master);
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
            String old = show();
            ui("hide", "hidden");
            expired(rejected,old);
            String invite = show();
            expect(!invite.equals(old));
            expired(rejected,old);
            expect(rejected.poll(ip, invite).equals("WAIT"));
            ui("deny", rejected.code);
            expect(rejected.poll(ip, invite).equals("DENIED"));
            Link.Enrollment expired = new Link.Enrollment("Android 2");
            invite = show();
            expect(expired.poll(ip, invite).equals("WAIT"));
            ui("expire", "expired");
            expect(expired.poll(ip, invite).equals("DENIED"));
            String first = enroll("Redmi 8"), second = enroll("Второй телефон");
            expect(!first.equals(second));
            ui("count", "2");
            profile(first, second);
            syncProfile(first);
            if (Boolean.getBoolean("voice")) live(first, second);
            Files.write(file, Arrays.asList(first, second));
        } else {
            List<String> tokens = Files.readAllLines(file);
            String first = tokens.get(0), second = tokens.get(1);
            if (argv[0].equals("restart")) {
                ui("count", "2");
                expect(Link.checkPC(ip, first) == Link.Connection.ONLINE);
                expect(Link.checkPC(ip, second) == Link.Connection.ONLINE);
                ui("hidden", "hidden");
                ui("profile", "model-phone True");
                String catalog = Link.request(ip, first, "LIST");
                expect(!catalog.contains("browser|") && catalog.contains("notepad|Блокнот"));
                expect("UNAVAILABLE".equals(Link.request(ip, first, "CLOSE:files")));
                expect("MISSING".equals(Link.request(ip, first, "CLOSE:unknown")));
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
