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
    static void program(String phrase, String alternative, int action, String app) {
        Router r = Router.resolve(phrase, alternative, map);
        check(r.type == Router.Type.LOCAL && map.get(r.phrase) == action && Commands.app(r.phrase).equals(app),
            phrase + " / " + alternative + " -> " + r.type + " " + r.phrase);
    }
    static void programs() {
        short[] audio = new short[1280];
        SpeechMatch.Onset cut = new SpeechMatch.Onset(), clean = new SpeechMatch.Onset();
        clean.add(audio, audio.length, 0);
        Arrays.fill(audio, (short)1000);
        cut.add(audio, 128, 128000000L);
        cut.add(audio, audio.length, 1280000000L);
        clean.add(audio, audio.length, 1280000000L);
        check(!cut.clipped(), "steady background level");
        Arrays.fill(audio, (short)0);
        cut.add(audio, audio.length, 0);
        check(cut.clipped() && !clean.clipped(), "detect speech already underway at recording start");
        for (String phrase : new String[] {"открой анти гравити", "закрой анти гравити", "браузер", "проводник"})
            check(Router.resolve(phrase, phrase, map, cut.clipped()).type == Router.Type.RETRY,
                "clipped command must not execute: " + phrase);
        check(Router.resolve("который час", "", map, true).type == Router.Type.LOCAL, "keep time query");
        check(Router.resolve("поищи гравити", "анти гравити", map, true).type == Router.Type.RETRY,
            "clipped command mistaken for search must stay local");
        check(Router.resolve("программе тебя", "кроме гравити", map).type == Router.Type.RETRY,
            "unclear free transcript must not override an exception");
        Set<String> grammar = Commands.grammar(map.keySet());
        check(grammar.contains("закрой анти гравити") && grammar.contains("открой анти гравити")
            && grammar.contains("закрой дис корд") && grammar.contains("кроме гравити")
            && !grammar.contains("закрой антигравити"), "use words in the local Vosk model");
        for (String key : Commands.KEYS)
            if (Commands.program(map.get(key))) {
                check(!Commands.app(key).isEmpty(), "missing default app: " + key);
                program(Commands.spoken(key), Commands.spoken(key), map.get(key), Commands.app(key));
            }
        for (String phrase : new String[] {"Закрой Antigravity!", "закрыть анти гравити", "закрой гравити",
            "закройте Google Antigravity", "закрой пожалуйста антигравити на компьютере",
            "пожалуйста закрой программу анти гравити", "закрой окно антигравити пожалуйста"})
            program(phrase, "", Commands.CLOSE, "antigravity");
        // Actual pairs from the free and grammar-based decoders on the same audio.
        program("закрой анди гравити", "закрой анти гравити", Commands.CLOSE, "antigravity");
        program("закроете гравити", "закрой анти гравити", Commands.CLOSE, "antigravity");
        program("открой ленте гравити", "открой анти гравити", Commands.OPEN, "antigravity");
        program("открой файла", "открой файлы", Commands.OPEN, "files");
        program("запусти с тем", "запусти стим", Commands.OPEN, "steam");
        program("закрой диска рт", "закрой дис корд", Commands.CLOSE, "discord");
        program("открой дискорд", "", Commands.OPEN, "discord");
        program("закрой телеграмм", "", Commands.CLOSE, "telegram");
        for (String[] pair : new String[][] {
            {"кроме гравити", "закрой анти гравити"}, {"кроме анти гравити", "открой анти гравити"},
            {"всё кроме гравити", ""}, {"закрой всё кроме гравити", "закрой гравити"},
            {"крой гравити", "открой гравити"}, {"гравити", "закрой гравити"},
            {"открой анти гравити", "закрой анти гравити"}, {"закрой анти гравити", "открой анти гравити"},
            {"закрой анти гравити", "[unk] открой гравити"}, {"закрой стим", "не закрывай стим"},
            {"открой браузер", "закрой браузер"}, {"проводник", "закрой проводник"},
            {"браузер", "не открывай браузер"}, {"ладно открой стим", "не открывай стим"},
            {"ладно проводник", "все кроме проводника"}, {"открой антигравити", "не открой анти гравити"},
            {"закрой анди гравити", ""}, {"закрой блокнот", "закрой телеграм"},
            {"закрой гравити", "кроме гравити"}, {"закрой антивирус", "закрой анти гравити"},
            {"закрой анти гравити и открой стим", "закрой анти гравити"},
            {"закрой браузер", ""}, {"закрой проводник", ""}, {"закрой программу", ""},
            {"закрой [unk] гравити", "закрой анти гравити"}, {"", "закрой анти гравити"}
        })
            check(Router.resolve(pair[0], pair[1], map).type == Router.Type.RETRY,
                "ambiguous command must stay local: " + Arrays.toString(pair));
        for (String phrase : new String[] {"не закрой гравити", "не закрывай антигравити",
            "не надо закрывать анти гравити", "не открой гравити", "не открывай антигравити"})
            check(Router.resolve(phrase, "открой анти гравити", map).type == Router.Type.END, phrase);
        check(Router.resolve("что такое антигравити", "", map).type == Router.Type.FREE,
            "questions are not program commands");
        Map<String, Integer> custom = new LinkedHashMap<>(map);
        custom.put("закрой игру", Commands.CLOSE);
        custom.put("игра", Commands.OPEN);
        check(Router.resolve("игра", "не запускай", custom).type == Router.Type.RETRY, "custom launch veto");
        custom.put("закрой антигравити", Commands.OPEN);
        custom.put("открой стим", Commands.CLOSE);
        check(Router.resolve("закрой игру", "", custom).type == Router.Type.LOCAL, "exact custom close");
        for (String phrase : new String[] {"закрой антигравити", "закрой гравити", "открой стим", "запусти стим"})
            check(Router.resolve(phrase, "", custom).type == Router.Type.RETRY, "incompatible action: " + phrase);
        String legacy = "u123456789abc";
        Map<String, String> apps = Commands.catalog("bad/id|Other;" + legacy + "|Antigravity;calc|Калькулятор");
        check(apps.size() == 2 && legacy.equals(Commands.target("antigravity", apps))
            && "askantigravity".equals(Commands.prompt(legacy, apps.get(legacy))), "custom Antigravity");
        apps.put("u0123456789ab", "Antigravity");
        check(Commands.target("antigravity", apps).isEmpty() && Commands.target(legacy, apps).equals(legacy),
            "never guess between two custom entries");
        apps.put("antigravity", "Antigravity");
        check("antigravity".equals(Commands.target("antigravity", apps)), "prefer built-in ID");
    }
    static void dynamicPrograms() {
        String blender = "a123456789abcdef";
        Map<String, String> apps = Commands.catalog(blender + "|Blender 5.3;second|NovaDesk;music|Spotify;"
            + "disk|CrystalDiskInfo;vs|Visual Studio Code;calc|Калькулятор;notes|Notepad++");
        for (String phrase : new String[]{"открой блендер", "Джарвис, открой мне Blender!",
            "запусти приложение блендер на компьютере", "включи блендер", "открой блендер 5.3",
            "можешь открыть программу блендер пожалуйста", "закройте окно блендер", "закрыть блендер на пк"}) {
            Router r = Router.resolve(phrase, "", map, false, apps);
            check(r.type == Router.Type.APP && blender.equals(r.app) && !r.approximate
                && r.action == (phrase.startsWith("закр") ? Commands.CLOSE : Commands.OPEN), phrase);
        }
        for (String suffix : new String[]{" на пока", " навыка", " на"})
            check(blender.equals(Router.resolve("открой блендер" + suffix, "открой блендер на пэ ка",
                map, false, apps).app), "spoken PC suffix " + suffix);
        check("second".equals(Router.resolve("запусти нова деск", "", map, false, apps).app), "generic EXE");
        check("disk".equals(Router.resolve("открой кристал диск инфо", "", map, false, apps).app),
            "disk inside an application name");
        check("notes".equals(Router.resolve("открой Notepad++", "открой Notepad++", map, false, apps).app),
            "punctuation in app name");
        Router correction = Router.resolve("открой с пути фай", "открой спо ти фай", map, false, apps);
        check(correction.type == Router.Type.APP && "music".equals(correction.app)
            && correction.approximate, "phonetic suggestion requires confirmation");
        Router miss = Router.resolve("открой блендер", "", map, false, Collections.emptyMap());
        check(miss.type == Router.Type.APP && miss.app.isEmpty() && miss.phrase.equals("блендер"),
            "no cached catalog: ask the PC, never the cloud");
        for (String phrase : new String[]{"открой рендер", "открой тендер", "открой бендер",
            "открой блин", "открой новадеск", "открой блокнот", "закрой блендер", "открой блендер на кухне",
            "открой блендер и спотифай", "открой всё кроме блендера", "открой [unk] блендер"})
            check(Router.resolve(phrase,"открой блендер",map,false,apps).type == Router.Type.RETRY,
                "conflicting application: " + phrase);
        for (String alternative : new String[]{"открой новадеск", "открой блокнот", "закрой блендер",
            "не открывай блендер", "отмена", "кроме блендера", "открой блендер и новадеск",
            "открой блендер или калькулятор", "открой блендер на ютубе", "открой папку блендер",
            "отбой", "закончи диалог", "открой блендер отбой", "открой блендер четыре точка два",
            "открой блендер 4.2"})
            check(Router.resolve("открой блендер",alternative,map,false,apps).type == Router.Type.RETRY,
                "alternative veto: " + alternative);
        check(blender.equals(Router.resolve("открой блендер","открой блендер пять точка три",
            map,false,apps).app), "matching version in the alternative");
        check(Router.resolve("не открывай блендер","открой блендер",map,false,apps).type == Router.Type.END,
            "negation");
        check(Router.resolve("открой блендер","открой блендер",map,true,apps).type == Router.Type.RETRY,
            "clipped program command");
        for (String phrase : new String[]{"открой диск си", "открой диск и", "открой папку мои игры",
                "открой папку игры и музыка", "открой блендер на ютубе", "открой на ютубе том и джерри"})
            check(Router.resolve(phrase,"",map,false,apps).type == Router.Type.PC, "keep PC action " + phrase);
        check(Router.resolve("за крови скот", "закрой ви эс код", map, false, apps).type == Router.Type.RETRY,
            "mangled verb with a known narrow target must stay local");
        check(Router.resolve("что такое блендер", "открой блендер", map, false, apps).type == Router.Type.FREE,
            "an app hint should not intercept a question");
        for (String phrase : new String[]{"включи компьютер", "открой калькулятор", "закрой анти гравити"})
            check(Router.resolve(phrase,"",map,false,apps).type == Router.Type.LOCAL, "keep shortcut " + phrase);
        for (String phrase : new String[]{"что такое блендер", "как открыть блендер",
                "открой мне что-нибудь посмотреть на ютубе"})
            check(Router.resolve(phrase,"",map,false,apps).type == Router.Type.FREE, "keep question " + phrase);
        Map<String, Integer> custom = new LinkedHashMap<>(map);
        custom.put("открой блендер", 7);
        check(Router.resolve("открой блендер","",custom,false,apps).type == Router.Type.LOCAL,
            "custom sound has priority over app");
        apps.put("old", "Blender 4.2");
        check(Router.resolve("открой блендер","открой блендер",map,false,apps).type == Router.Type.RETRY,
            "ambiguous short name");
        check("old".equals(Router.resolve("запусти блендер четыре точка два","",map,false,apps).app),
            "explicit version");
    }

    static void connection() {
        Map<String, Object> saved = new HashMap<>();
        saved.put("cmd/открой стим", 6);
        saved.put("cmd/мой сценарий", 7);
        saved.put("sound/мой сценарий", "custom");
        Map<String, Integer> upgraded = Commands.actions(saved);
        check(upgraded.get("открой стим") == 6 && upgraded.get("мой сценарий") == 7
                && upgraded.get("связь") == Commands.CHECK_PC && saved.size() == 3,
            "new default without overwriting existing scenarios");
        check(Commands.app("связь").isEmpty() && Commands.app("открой голосовой чат").equals("discord"),
            "editing the connection scenario must not select an application");
        for (String phrase : new String[] {"связь", "Связь!", "проверка связи", "проверь связь",
                 "проверить связь", "связь с ПК", "есть ли связь с компом", "проверь связь с пэ ка",
                 "компьютер на связи?", "проверь пожалуйста связь с компьютером", "связь есть?"}) {
            Router r = Router.resolve(phrase, "", upgraded);
            check(r.type == Router.Type.LOCAL && r.phrase.equals("связь")
                    && upgraded.get(r.phrase) == Commands.CHECK_PC, phrase);
        }
        check(Router.resolve("проверь связь вспышка", "проверь связь с пэ ка", upgraded).type
                == Router.Type.LOCAL, "Vosk split ПК");
        check(Router.resolve("связь стыка", "связь с пэ ка", upgraded).type == Router.Type.LOCAL,
            "Vosk split ПК, short form");
        check(Router.resolve("проверка связи с пайка", "проверка связи с пэ ка", upgraded).type
                == Router.Type.LOCAL, "Vosk split ПК, genitive");
        check(Router.resolve("пока на связи", "пк на связи", upgraded).type == Router.Type.LOCAL,
            "Vosk split ПК, prefix");
        negative("проверь связь вспышка", "");
        for (String phrase : new String[] {"не проверяй связь", "сотовая связь", "связи нет",
                 "проверь связь и выключи компьютер", "связь с интернетом"})
            negative(phrase, "связь");
        saved.put("cmd/связь", 0);
        saved.put("cmd/проверка связи", 5);
        Map<String, Integer> overrides = Commands.actions(saved);
        check(overrides.get("связь") == 0
                && Router.resolve("проверка связи", "", overrides).phrase.equals("проверка связи"),
            "respect existing custom phrases");
        check(Router.resolve("проверь связь", "", overrides).type != Router.Type.LOCAL,
            "new aliases cannot activate an old custom action");
        check(Link.checkPC("", "") == Link.Connection.UNPAIRED, "unpaired");
        check(Link.checkPC("", String.join("", Collections.nCopies(64, "A"))) == Link.Connection.NO_REPLY,
            "missing address");
    }
    static class Fixture extends HttpsURLConnection {
        int code;
        String reply;
        ByteArrayOutputStream sent = new ByteArrayOutputStream();
        boolean ended;
        Fixture(int code, String response) throws Exception {
            this(Provider.defaults(), code, response);
        }
        Fixture(Provider provider, int code, String response) throws Exception {
            super(new URL(provider.endpoint));
            this.code = code;
            reply = response;
        }
        Fixture(String url, int code, String response) throws Exception {
            super(new URL(url));
            this.code = code;
            reply = response;
        }
        JSONObject packet() throws Exception {
            return new JSONObject(sent.toString("UTF-8"));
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
    static JSONObject chat(Object content, String finish) throws Exception {
        return new JSONObject().put("choices", new JSONArray().put(new JSONObject()
            .put("finish_reason", finish)
            .put("message", new JSONObject().put("role", "assistant").put("content", content))));
    }
    static JSONObject text(String s) throws Exception {
        return new JSONObject().put("type", "text").put("text", s);
    }
    static void reject(Provider provider, String reply) throws Exception {
        Fixture bad = new Fixture(provider, 200, reply);
        try {
            Brain.request(bad, provider, "test-token", "default", "проводник",
                Collections.emptyList(), true);
            throw new AssertionError("Invalid " + provider.format + " response accepted");
        } catch (Brain.Failure e) {
            check(bad.ended && !e.getMessage().contains("test-token"), "redacted API failure");
        }
    }
    static void invalidProvider(String format, String url, String model, String auth, boolean exact)
        throws Exception {
        try {
            Provider.create(format, url, model, auth, exact);
            throw new AssertionError("Invalid provider accepted: " + format + " " + url);
        } catch (Brain.Failure expected) {
            check(!expected.getMessage().contains("test-token"), "validation error redacts credentials");
        }
    }
    static void providerSettings() throws Exception {
        String host = "https://example.org", root = host + "/v1", model = "voice-1";
        for (String[] route : new String[][] {
            {Provider.CHAT, "/v1/chat/completions", Provider.BEARER},
            {Provider.RESPONSES, "/v1/responses", Provider.BEARER},
            {Provider.ANTHROPIC, "/v1/messages", Provider.X_API_KEY},
            {Provider.GEMINI, "/v1beta/models/voice-1:generateContent", Provider.GOOGLE_KEY}
        }) {
            String format = route[0], endpoint = host + route[1], header = route[2];
            Provider p = Provider.create(format, " HTTPS://EXAMPLE.ORG:443/ ", " voice-1 ", Provider.AUTO);
            check(endpoint.equals(p.endpoint) && header.equals(p.auth) && model.equals(p.model),
                format + " default route and authorization");
            Provider explicit = Provider.create(format, endpoint, model, header);
            check(endpoint.equals(explicit.endpoint), format + " full URL used once");
            Provider exact = Provider.create(format, endpoint, model, header, true);
            check(endpoint.equals(exact.endpoint) && !explicit.scope.equals(exact.scope),
                format + " exact mode has a separate key");
            Provider restored = Provider.create(p.format, p.url, p.model, p.authSetting, p.exact);
            check(restored.endpoint.equals(p.endpoint) && restored.scope.equals(p.scope)
                    && restored.authSetting.equals(Provider.AUTO) && explicit.authSetting.equals(header),
                format + " restored settings retain the key");
            Provider other = Provider.create(format, p.url, "voice-2", header);
            check(p.credentialScope.equals(other.credentialScope), format + " model change keeps the same destination");
            check(!p.scope.equals(Provider.create(format, p.url, model, Provider.NONE).scope),
                format + " changing authorization invalidates the key");
        }
        Provider custom = Provider.create(Provider.CHAT, host + ":8443/inference", "org/model:fast",
            Provider.BEARER, true);
        check(custom.endpoint.equals(host + ":8443/inference") && custom.model.equals("org/model:fast"),
            "custom method, model and port");
        for (String destination : new String[] {"https://other.example.org:8443/inference",
                 host + "/inference", host + ":8443/other", host + ":8443/inference?api-version=2"})
            check(!custom.scope.equals(Provider.create(Provider.CHAT, destination, custom.model,
                custom.auth, true).scope), "key restricted to configured destination");
        check(!custom.scope.equals(Provider.create(Provider.RESPONSES, custom.url, custom.model,
            custom.auth, true).scope), "format change requires a new key");
        check(Provider.create(Provider.CHAT, root + "/?api-version=2025-01-01-preview", model,
            Provider.API_KEY).endpoint.equals(root + "/chat/completions?api-version=2025-01-01-preview"),
            "API version follows method path");
        check(Provider.create(Provider.GEMINI, root + "/models", "models/voice-2", Provider.AUTO)
            .endpoint.equals(root + "/models/voice-2:generateContent"), "Gemini models prefix used once");
        for (String url : new String[] {null, "", "http://example.org", "https:///v1",
                 "https://user:test-token@example.org", host + ":0", host + ":65536", host + "/a b",
                 host + "/a//b", host + "/a/../b", host + "/%2e", host + "/#test-token",
                 root + "?key=test-token", root + "?api-version=1&key=test-token", root + "/responses"})
            invalidProvider(Provider.CHAT, url, model, Provider.AUTO, false);
        for (String id : new String[] {null, " ", "bad\nmodel", "bad\u200bmodel",
                 String.join("", Collections.nCopies(257, "a"))})
            invalidProvider(Provider.CHAT, root, id, Provider.AUTO, false);
        invalidProvider("unknown", root, model, Provider.AUTO, false);
        invalidProvider(Provider.CHAT, root, model, "unknown", false);
        invalidProvider(Provider.GEMINI, root, "../voice", Provider.AUTO, false);
        invalidProvider(Provider.GEMINI, root, model, Provider.AUTO, true);
        invalidProvider(Provider.GEMINI, root + "/messages", model, Provider.AUTO, false);
        invalidProvider(Provider.GEMINI, root + "/models/other:generateContent", model, Provider.AUTO, true);
    }
    static void providers() throws Exception {
        String root = "https://example.org/v1", token = "test-token", phrase = "Покажи рабочий стол";
        String model = "custom/voice-model";
        JSONObject answer = plan("Секунду", new JSONArray().put(action("show_desktop", "")));
        String raw = answer.toString();
        List<String> history = Arrays.asList("old", "1", "2", "3", "4", "5", "6", "7", "8");
        Provider chat = Provider.create(Provider.CHAT, root, model, Provider.BEARER);
        Fixture c = new Fixture(chat, 200, chat(raw, "stop").toString());
        Brain.Result result = Brain.request(c, chat, token, "default", phrase, history, true);
        JSONObject packet = c.packet();
        JSONArray messages = packet.getJSONArray("messages");
        check(result.actions.size() == 1 && result.actions.get(0).kind.equals("show_desktop")
            && result.say.equals("Секунду"), "chat response");
        check(packet.length() == 2 && packet.getString("model").equals(model)
            && messages.length() == 2 && messages.getJSONObject(0).getString("role").equals("system")
            && messages.getJSONObject(1).getString("role").equals("user"), "minimal chat body");
        check(c.ended && !c.getInstanceFollowRedirects() && c.getRequestMethod().equals("POST")
            && ("Bearer " + token).equals(c.getRequestProperty("Authorization"))
            && !c.sent.toString("UTF-8").contains(token), "chat transport");
        JSONObject user = new JSONObject(messages.getJSONObject(1).getString("content"));
        check(user.getString("speech").equals(phrase) && user.getBoolean("allow_actions")
            && user.getJSONArray("recent").length() == 8
            && user.getJSONArray("recent").getString(0).equals("1"), "chat history");
        Provider noKey = Provider.create(Provider.CHAT, root, model, Provider.NONE);
        Fixture plain = new Fixture(noKey, 200,
            chat(new JSONArray().put(text(raw.substring(0, 6))).put(text(raw.substring(6))), "stop")
                .toString());
        check(Brain.request(plain, noKey, "", "high", phrase, history, false).actions.isEmpty()
            && plain.packet().getString("reasoning_effort").equals("high"), "chat read-only");
        for (String header : new String[]{"Authorization", "x-api-key", "api-key", "x-goog-api-key"})
            check(plain.getRequestProperty(header) == null, "no-auth option " + header);
        Provider resp = Provider.create(Provider.RESPONSES, root, model, Provider.API_KEY);
        Fixture r = new Fixture(resp, 200, response(answer).toString());
        Brain.request(r, resp, token, "default", phrase, history, false);
        packet = r.packet();
        check(!packet.has("reasoning") && !packet.has("max_output_tokens") && !packet.getBoolean("store")
            && model.equals(packet.getString("model")) && token.equals(r.getRequestProperty("api-key"))
            && r.getRequestProperty("Authorization") == null, "custom Responses endpoint");
        Provider anthropic = Provider.create(Provider.ANTHROPIC, root, "voice-1", Provider.X_API_KEY);
        JSONObject claude = new JSONObject().put("stop_reason", "end_turn").put("content",
            new JSONArray().put(new JSONObject().put("type", "thinking").put("text", "ignored"))
                .put(text(raw)));
        Fixture a = new Fixture(anthropic, 200, claude.toString());
        check(Brain.request(a, anthropic, token, "high", phrase, history, true).actions.size() == 1,
            "Anthropic Messages response");
        packet = a.packet();
        check(token.equals(a.getRequestProperty("x-api-key"))
            && "2023-06-01".equals(a.getRequestProperty("anthropic-version"))
            && a.getRequestProperty("Authorization") == null && packet.has("system")
            && packet.getJSONArray("messages").length() == 1 && packet.getInt("max_tokens") > 0
            && !packet.has("reasoning_effort") && "voice-1".equals(packet.getString("model")),
            "Anthropic Messages request");
        Provider gemini = Provider.create(Provider.GEMINI, "https://example.org/v1beta",
            "custom-model-1", Provider.GOOGLE_KEY);
        JSONObject candidate = new JSONObject().put("finishReason", "STOP")
            .put("content", new JSONObject().put("parts", new JSONArray()
                .put(new JSONObject().put("thought", true).put("text", "ignored"))
                .put(new JSONObject().put("text", raw))));
        JSONObject google = new JSONObject().put("candidates", new JSONArray().put(candidate));
        Fixture g = new Fixture(gemini, 200, google.toString());
        check(Brain.request(g, gemini, token, "auto", phrase, history, true).say.equals("Секунду"),
            "Gemini response");
        packet = g.packet();
        check(token.equals(g.getRequestProperty("x-goog-api-key")) && g.getRequestProperty("Authorization") == null
            && g.getURL().getPath().endsWith("/models/custom-model-1:generateContent")
            && !packet.has("model") && packet.has("systemInstruction")
            && new JSONObject(packet.getJSONArray("contents").getJSONObject(0).getJSONArray("parts")
                .getJSONObject(0).getString("text")).getString("speech").equals(phrase),
            "Gemini URL, header and contents");

        reject(chat, chat(raw, "length").toString());
        JSONObject refusal = chat(raw, "stop");
        refusal.getJSONArray("choices").getJSONObject(0).getJSONObject("message").put("refusal", "blocked");
        reject(chat, refusal.toString());
        reject(chat, chat(plan("Ошибка", new JSONArray().put(action("OFF", ""))).toString(), "stop").toString());
        reject(chat, chat(raw, "stop").put("error", token).toString());
        reject(chat, response(answer).toString());
        reject(chat, String.join("", Collections.nCopies(131073, "a")));
        reject(anthropic, claude.put("stop_reason", "max_tokens").toString());
        reject(gemini, new JSONObject(google.toString())
            .put("promptFeedback", new JSONObject().put("blockReason", "SAFETY")).toString());
        candidate.put("finishReason", "SAFETY");
        reject(gemini, google.toString());
        for (String invalidKey : new String[] {"", "test-token\nvalue"}) {
            Fixture noAuth = new Fixture(chat, 200, chat(raw, "stop").toString());
            try {
                Brain.request(noAuth, chat, invalidKey, "default", phrase, history, true);
                throw new AssertionError("Invalid key accepted");
            } catch (Brain.Failure expected) {
                check(noAuth.ended && noAuth.sent.size() == 0 && noAuth.getRequestProperty("Authorization") == null,
                    "reject invalid key before sending speech");
            }
        }
        Fixture wrong = new Fixture(chat, 200, chat(raw, "stop").toString());
        try {
            Brain.request(wrong, resp, token, "default", phrase, history, true);
            throw new AssertionError("wrong destination");
        } catch (Brain.Failure expected) {
            check(wrong.ended && wrong.sent.size() == 0 && wrong.getRequestProperty("api-key") == null,
                "never send credentials to a different endpoint");
        }
        check(Brain.validKey("abc") && !Brain.validKey("a b") && !Brain.validKey("abc\r\n"),
            "custom key validation");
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
        map.putAll(Commands.actions(Collections.emptyMap()));
        connection();
        programs();
        dynamicPrograms();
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
        providerSettings();
        providers();
        catalog();
        audio();
        System.out.println(checks + " checks passed, " + vectors.size() + " Java/C# vectors written");
    }

    static void catalog() throws Exception {
        for (String format : Provider.FORMATS) {
            boolean gemini = format.equals(Provider.GEMINI);
            Provider p = Provider.forList(format,"https://example.org",Provider.AUTO,false);
            String url = gemini ? "https://example.org/v1beta/models" : "https://example.org/v1/models";
            check(url.equals(p.modelsUrl),"model path " + format);
            Provider fromList = Provider.create(format, url + "/", "catalog", Provider.AUTO);
            check(url.equals(fromList.modelsUrl) && fromList.endpoint.equals(p.endpoint), "pasted /models URL");
            Fixture c = new Fixture(url,200,gemini
                ? "{\"models\":[{\"name\":\"models/alpha\",\"supportedGenerationMethods\":[\"generateContent\"]},{\"name\":\"models/other\",\"supportedGenerationMethods\":[\"embedContent\"]}]}"
                : "{\"data\":[{\"id\":\"alpha\"},{\"id\":\"alpha\"},{\"id\":\"bad id\"},{\"id\":3},null]}");
            Set<String> ids = new TreeSet<>();
            Brain.modelPage(c,p,"test-only",url,ids);
            check(ids.equals(Collections.singleton("alpha")) && c.ended && c.getRequestMethod().equals("GET")
                && !c.getInstanceFollowRedirects() && c.sent.size()==0, "catalog filtering");
            check(Provider.BEARER.equals(p.auth) ? "Bearer test-only".equals(c.getRequestProperty("Authorization"))
                : "test-only".equals(c.getRequestProperty(p.auth)), "catalog header");
            Fixture bad = new Fixture("https://elsewhere.invalid/v1/models",200,"{}");
            try { Brain.modelPage(bad,p,"test-only",bad.getURL().toString(),ids); throw new AssertionError(); }
            catch (Brain.Failure e) { check(bad.ended && bad.getRequestProperty("Authorization")==null,"destination check"); }
            for (int status : new int[]{302,401,403,404,429,502}) {
                Fixture error = new Fixture(url,status,"test-only");
                try { Brain.modelPage(error,p,"test-only",url,ids); throw new AssertionError(); }
                catch (Brain.Failure e) { check(e.getMessage().contains("HTTP "+status)
                    && !e.getMessage().contains("test-only"),"safe diagnostic"); }
            }
        }
        Provider p = Provider.forList("responses","https://example.org/abc/responses?api-version=1","auto",true);
        check(p.modelsUrl.equals("https://example.org/abc/models?api-version=1"),"catalog preserves API version");
        check(Brain.network(new java.net.UnknownHostException("secret")).getMessage().startsWith("DNS"),"DNS");
        check(Brain.network(new javax.net.ssl.SSLException("secret")).getMessage().startsWith("TLS"),"TLS");
    }
}
