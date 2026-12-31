package local.jarvis.app;

import java.util.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.net.URL;
import java.io.*;
import javax.net.ssl.HttpsURLConnection;
import java.security.cert.Certificate;
import org.json.*;

public class TestAssistant {
    static final Map<String, Integer> map = new LinkedHashMap<>();
    static final List<String> vectors = new ArrayList<>();
    static int checks;
    static void check(boolean b, String message) {
        checks++;
        if (!b)
            throw new AssertionError(message);
    }
    static void pc(String phrase, String kind, String arg) throws Exception {
        Router r = Router.resolve(phrase, "", map);
        check(r.type == Router.Type.PC && r.task.kind.equals(kind) && r.task.arg.equals(arg),
            phrase + " -> " + (r.task == null ? r.type : r.task.kind + " / " + r.task.arg));
        String payload = r.task.wire() + " 2000000000 " + UUID.randomUUID();
        vectors.add(kind + "\t" + arg + "\t" + payload + " " + Link.tag("1234567890ABCDEFFFFF", payload));
    }
    static void negative(String phrase, String alternative) {
        Router r = Router.resolve(phrase, alternative, map);
        check(r.type != Router.Type.PC && r.type != Router.Type.LOCAL, phrase);
    }
    static class Fixture extends HttpsURLConnection {
        int code;
        String reply;
        ByteArrayOutputStream sent = new ByteArrayOutputStream();
        boolean ended;
        Fixture(int code, String response) throws Exception {
            super(new URL(Brain.ENDPOINT));
            this.code = code;
            reply = response;
        }
        public String getCipherSuite() {
            return "fixture";
        }
        public Certificate[] getLocalCertificates() {
            return null;
        }
        public Certificate[] getServerCertificates() {
            return null;
        }
        public void connect() {}
        public void disconnect() {
            ended = true;
        }
        public boolean usingProxy() {
            return false;
        }
        public int getResponseCode() {
            return code;
        }
        public OutputStream getOutputStream() {
            return sent;
        }
        public InputStream getInputStream() {
            return new ByteArrayInputStream(reply.getBytes(StandardCharsets.UTF_8));
        }
    }
    static JSONObject plan(String say, JSONArray actions) throws Exception {
        return new JSONObject().put("say", say).put("actions", actions);
    }
    static JSONObject action(String kind, String arg) throws Exception {
        return new JSONObject().put("kind", kind).put("arg", arg);
    }
    static JSONObject response(JSONObject plan) throws Exception {
        return new JSONObject().put("status", "completed").put("output_text", plan.toString());
    }
    static void fails(JSONObject fixture) throws Exception {
        try {
            Brain.parse(fixture, true, 0);
            throw new AssertionError("Invalid plan accepted");
        } catch (Brain.Failure | JSONException expected) {
            checks++;
        }
    }
    static void api() throws Exception {
        JSONObject plan = plan("Ищу, сэр",
            new JSONArray()
                .put(action("youtube_play", "факты о лифтах"))
                .put(action("youtube_fullscreen", "")));
        JSONObject reply = new JSONObject().put("output",
            new JSONArray()
                .put(new JSONObject().put("type", "reasoning"))
                .put(new JSONObject()
                        .put("type", "message")
                        .put("content",
                            new JSONArray().put(
                                new JSONObject().put("type", "output_text").put("text", plan.toString())))));
        Fixture f = new Fixture(200, reply.toString());
        String demo = "dummy-credential-local-test";
        Brain.Result result = Brain.request(f, demo, "auto", "Открой видео и сделай на весь экран",
            Arrays.asList("Пользователь: лифты"), true);
        check(result.actions.size() == 2 && result.actions.get(1).kind.equals("youtube_fullscreen")
                && result.say.equals("Ищу, сэр"),
            "complex plan");
        check(!f.getInstanceFollowRedirects() && f.ended
                && f.getRequestProperty("Authorization").equals("Bearer " + demo),
            "HTTPS headers");
        String request = f.sent.toString("UTF-8");
        JSONObject packet = new JSONObject(request);
        check(!packet.getBoolean("store") && !request.contains(demo)
                && packet.getString("model").equals("gpt-6.3-astra"),
            "request");
        check(packet.getJSONObject("reasoning").getString("effort").equals("medium"), "compound routing");
        check(new JSONObject(packet.getString("input")).getJSONArray("recent").length() == 1, "context");
        check(Brain.parse(response(plan), false, 2).actions.isEmpty(), "conversation is read-only");
        check(Brain.effort("auto", "Привет").equals("low"), "low");
        check(Brain.effort("auto", "Как думаешь стоит ли обновлять компьютер").equals("high"), "high");
        check(Brain.effort("auto", "Хорошенько подумай над этим вопросом").equals("xhigh"), "xhigh");
        for (String level : new String[] {"low", "medium", "high", "xhigh"})
            check(Brain.effort(level, "привет").equals(level), "manual");
        for (int code : new int[] {301, 400, 401, 402, 403, 429, 500, 503}) {
            Fixture bad = new Fixture(code, "no details allowed");
            try {
                Brain.request(bad, demo, "low", "тест", Collections.emptyList(), false);
                throw new AssertionError();
            } catch (Brain.Failure e) {
                check(!e.getMessage().contains(demo) && bad.ended, "network error");
            }
        }
        for (String kind : new String[] {"OFF", "open", "shell", "delete", "OPEN:steam", "power", "unknown"})
            fails(response(plan("", new JSONArray().put(action("browser", "")).put(action(kind, "")))));
        fails(response(plan("", new JSONArray().put(action("drive", "C:/Windows")))));
        fails(response(plan("", new JSONArray().put(action("folder", "..")))));
        fails(response(plan("", new JSONArray().put(action("youtube_seek", "-4500")))));
        fails(response(plan("", new JSONArray().put(action("youtube_play", "   ")))));
        fails(response(plan("",
            new JSONArray()
                .put(action("drive", "C"))
                .put(action("drive", "D"))
                .put(action("drive", "E"))
                .put(action("drive", "F"))
                .put(action("drive", "G")))));
        fails(new JSONObject().put("status", "incomplete").put("output_text", plan.toString()));
        fails(new JSONObject().put("output_text", plan.toString() + " !!!"));
        fails(new JSONObject().put("output_text", "no structured output"));
        check(!Brain.validKey("fake\nvalue") && !Brain.validKey(""), "credential format");
        check(!PcAction.wantsAction("Как открыть браузер", true)
                && !PcAction.wantsAction("не открывай браузер", true),
            "question read-only");
        check(PcAction.wantsAction("открой мне что-нибудь посмотреть на ютубе", false), "recommendation");
    }
    static void audio() throws Exception {
        Path file = Paths.get("heard.tsv");
        if (!Files.exists(file))
            return;
        List<String> rows = Files.readAllLines(file, StandardCharsets.UTF_8);
        int matched = 0;
        for (String row : rows) {
            String[] col = row.split("\t", -1);
            String input = col[0].toLowerCase(Locale.ROOT).replaceAll("[.,?!]", "");
            Router expected = Router.resolve(input, "", map), actual = Router.resolve(col[1], col[2], map);
            boolean match = expected.type == actual.type;
            if (expected.type == Router.Type.LOCAL)
                match &= expected.phrase.equals(actual.phrase);
            if (expected.task != null) {
                match &= actual.task != null && expected.task.kind.equals(actual.task.kind);
                if (!expected.task.kind.startsWith("youtube_p"))
                    match &= actual.task != null && expected.task.arg.equals(actual.task.arg);
            }
            if (!match)
                System.out.println("Mismatch " + col[0] + " -> " + col[1] + " / " + col[2] + " -> "
                    + actual.type + " (expected " + expected.type + ")");
            else
                matched++;
        }
        System.out.println("Vosk fixtures, matching route and command: " + matched + "/" + rows.size());
        check(matched == rows.size(), "Speech routing");
    }
    public static void main(String[] args) throws Exception {
        for (int i = 0; i < Commands.KEYS.length; i++) map.put(Commands.KEYS[i], Commands.ACTIONS[i]);
        pc("Проводник", "files", "");
        pc("браузер", "browser", "");
        pc("диск си", "drive", "C");
        pc("открой диск D", "drive", "D");
        pc("диск эф", "drive", "F");
        pc("диск С", "drive", "C");
        pc("диск цэ", "drive", "C");
        pc("открой локальный диск дэ", "drive", "D");
        pc("открой папку мои игры", "folder", "мои игры");
        pc("открой папку загрузки", "downloads", "");
        pc("документы", "documents", "");
        pc("назад", "back", "");
        pc("рабочий стол", "desktop", "");
        pc("сверни всё", "show_desktop", "");
        pc("покажи картинки", "pictures", "");
        pc("открой ютуб", "youtube", "");
        pc("найди на ютубе факты о лифтах", "youtube_search", "факты о лифтах");
        pc("открой на Ютубе топ десять интересных фактов о лифтах", "youtube_play",
            "топ десять интересных фактов о лифтах");
        pc("включи видео про космос на ютубе", "youtube_play", "про космос");
        pc("сделай на весь экран", "youtube_fullscreen", "");
        pc("выйди из полноэкранного режима", "youtube_exit_fullscreen", "");
        pc("ладно другое видео", "youtube_next", "");
        pc("перемотай на две минуты вперёд", "youtube_seek", "120");
        pc("перемотай назад на тридцать пять секунд", "youtube_seek", "-35");
        pc("поставь видео на паузу", "youtube_pause", "");
        pc("продолжи видео", "youtube_resume", "");
        pc("пауза", "media_toggle", "");
        pc("следующий трек", "media_next", "");
        pc("предыдущая песня", "media_prev", "");
        pc("громче", "volume_up", "");
        pc("потише", "volume_down", "");
        pc("без звука", "volume_mute", "");
        Files.write(Paths.get("vectors.tsv"), vectors, StandardCharsets.UTF_8);
        for (String s : new String[] {"не открывай браузер", "не включай компьютер", "нет",
                 "не выключай компьютер", "хватит", "отбой", "подтверждаю", "давай не будем",
                 "не ставь видео", "не надо открывать ютуб", "открой проводник и потом открой диск си",
                 "почему не работает компьютер", "как открыть диск си", "диск"})
            negative(s, "открой браузер");
        check(Router.resolve("открой мне что-нибудь посмотреть на ютубе", "", map).type == Router.Type.FREE,
            "delegate vague requests");
        check(Router.resolve("диск", "", map).type == Router.Type.RETRY, "missing drive");
        map.put("первый сценарий", 6);
        check(Router.resolve("первый сценарий", "", map).type == Router.Type.LOCAL, "custom phrase");
        api();
        audio();
        System.out.println(checks + " checks passed, " + vectors.size() + " Java/C# vectors written");
    }
}
