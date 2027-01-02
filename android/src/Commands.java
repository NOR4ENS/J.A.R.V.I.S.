package local.jarvis.app;
import java.util.*;

/** Pure local command routing. A match returns a saved scenario key, never an executable path. */
final class Commands {
    // Action IDs are persisted in user scenarios. Only append new ones.
    static final int OPEN = 9, CHECK_PC = 11, CLOSE = 12;
    static boolean program(int action) {
        return action == OPEN || action == CLOSE;
    }
    static final String[] KEYS = {"включи компьютер", "включи комп", "тихий режим", "сколько времени",
        "который час", "как дела", "я пришёл", "я спать", "выключи компьютер", "выключи комп",
        "ты знаешь в чём дело", "ночной режим", "спокойной ночи", "открой стим", "открой проводник",
        "какой мой комп", "открой браузер", "открой телеграм", "открой блокнот", "открой калькулятор",
        "открой голосовой чат", "связь", "открой антигравити", "закрой антигравити", "закрой стим",
        "закрой телеграм", "закрой блокнот", "закрой калькулятор", "закрой дискорд"};
    static final int[] ACTIONS = {0, 0, 1, 2, 2, 5, 4, 8, 3, 3, 6, 1, 8, OPEN, OPEN, 10, OPEN, OPEN,
        OPEN, OPEN, OPEN, CHECK_PC, OPEN, CLOSE, CLOSE, CLOSE, CLOSE, CLOSE, CLOSE};
    static String app(String key) {
        switch (key) {
            case "открой стим": case "закрой стим": return "steam";
            case "открой проводник": return "files";
            case "открой браузер": return "browser";
            case "открой телеграм": case "закрой телеграм": return "telegram";
            case "открой блокнот": case "закрой блокнот": return "notepad";
            case "открой калькулятор": case "закрой калькулятор": return "calc";
            case "открой голосовой чат": case "закрой дискорд": return "discord";
            case "открой антигравити": case "закрой антигравити": return "antigravity";
            default: return "";
        }
    }

    static LinkedHashMap<String, String> catalog(String data) {
        LinkedHashMap<String, String> apps = new LinkedHashMap<>();
        for (String entry : data.split(";")) {
            int bar = entry.indexOf('|');
            if (bar > 0 && entry.substring(0, bar).matches("[a-z0-9]{1,16}"))
                apps.put(entry.substring(0, bar), entry.substring(bar + 1));
        }
        return apps;
    }
    // PCs upgraded with a manually added Antigravity keep their original custom ID.
    // Never guess between two copies, or redirect a saved user ID to a different EXE.
    static String target(String id, Map<String, String> apps) {
        if (!"antigravity".equals(id) || apps.containsKey(id)) return id;
        String match = null;
        for (Map.Entry<String, String> item : apps.entrySet()) {
            if (!item.getKey().matches("u[0-9a-f]{12}") || !"Antigravity".equalsIgnoreCase(item.getValue()))
                continue;
            if (match != null) return "";
            match = item.getKey();
        }
        return match == null ? id : match;
    }
    static String prompt(String id, String label) {
        if ("Antigravity".equalsIgnoreCase(label)) return "askantigravity";
        if (id.matches("steam|telegram|discord|notepad|calc|antigravity")) return "ask" + id;
        return "askclose";
    }

    static Map<String, Integer> actions(Map<String, ?> saved) {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (int i = 0; i < KEYS.length; i++) map.put(KEYS[i], ACTIONS[i]);
        for (Map.Entry<String, ?> entry : saved.entrySet())
            if (entry.getKey().startsWith("cmd/") && entry.getValue() instanceof Integer)
                map.put(entry.getKey().substring(4), (Integer) entry.getValue());
        return map;
    }

    // Similar-sounding alternatives let the recognizer reject near misses. Only one word activates the mic.
    static final String[] WAKE = {"джарвис", "джервис", "джордж", "джип", "джипы", "джо пис", "джо вис",
        "джо па", "джо биз", "жопа", "жопы", "сервис", "бизнес", "дэвис", "запись", "джон", "джеймс",
        "джерри", "джош", "джонс", "джаз", "живы", "держись", "[unk]"};
    static final String[] CONFIRM = {
        "подтверждаю", "отмена", "не подтверждаю", "нет", "отмени", "отменить", "не надо", "стоп", "[unk]"};
    static final String[] EXTRA = {"диск си", "диск цэ", "диск с", "диск ди", "диск дэ", "диск де", "диск е",
        "проверь связь", "проверка связи", "проверить связь", "связь с компьютером", "связь с пк",
        "проверь связь с компом", "проверь связь с пэ ка", "есть ли связь", "компьютер на связи",
        "диск эф", "диск ф", "открой диск си", "открой диск дэ", "открой локальный диск", "браузер",
        "проводник", "загрузки", "рабочий стол", "документы", "назад", "папку", "отбой", "спасибо всё",
        "ютуб", "открой ютуб", "на ютубе", "перемотай", "на весь экран", "другое видео", "продолжи видео",
        "пауза", "громче", "тише", "сверни всё", "вруби комп", "врубай компьютер", "включай комп",
        "включить компьютер", "разбуди компьютер", "запусти комп", "запускай компьютер", "заведи компьютер",
        "включим компьютер", "выруби комп", "вырубить компьютер", "вырубай комп", "отключи компьютер",
        "отключить компьютер", "отключай комп", "выключай компьютер", "выключить компьютер", "погаси комп",
        "заверши работу компьютера", "завершить работу компа", "включи этот компьютер", "включи мой комп",
        "выключи компьютер этот", "выруби этот комп", "выруби комп там", "выключи мой компьютер",
        "пожалуйста выключи компьютер", "выключи пожалуйста компьютер", "выключи комп пожалуйста",
        "не включай компьютер", "не выключай компьютер", "не надо включать комп", "не надо выключать комп",
        "включи свет", "выключи свет", "выключи телевизор", "включи телевизор", "отмена", "отмени выключение",
        "отменить", "нет", "стоп", "хватит", "не надо", "ничего не трогай", "не нужно", "не запускай",
        "подтверждаю", "какой у меня комп", "какой мой компьютер", "что у меня за компьютер", "что за комп",
        "какое у меня железо", "какие у меня характеристики", "покажи характеристики компьютера",
        "расскажи про мой компьютер", "характеристики моего компьютера", "открой файлы", "открывай проводник",
        "открыть стим", "запусти стим", "запусти проводник", "запусти браузер", "открой телеграмм",
        "открой игры", "запусти калькулятор", "открой чат", "открой раздор", "открой файл", "пк",
        "как твои дела", "как у тебя дела", "как дела у тебя", "ты как", "как ты", "как поживаешь",
        "как настроение", "как сам", "как делишки", "привет как дела", "как у тебя", "сколько сейчас времени",
        "сколько время", "который сейчас час", "сколько на часах", "время", "скажи время",
        "что там по времени", "какое время", "подскажи который час", "сколько часов", "я дома", "я вернулся",
        "я уже пришёл", "пора спать", "я пошёл спать", "я иду спать", "режим тишины", "переключи тихий режим",
        "ну", "а", "давай", "можешь", "можно", "ты", "мне", "уже", "там", "пожалуйста", "сейчас", "этот",
        "мой", "просто", "тогда", "да", "так", "ладно", "блин", "будь добр", "скажи", "подскажи", "расскажи",
        "покажи", "привет", "короче", "ещё", "раз", "[unk]"};
    // The small Russian model has the individual words but not the joined brand names.
    static String spoken(String key) {
        return key.replaceAll("\\bантигравити\\b", "анти гравити").replaceAll("\\bдискорд\\b", "дис корд");
    }
    static Set<String> grammar(Set<String> configured) {
        return grammar(configured, Collections.emptySet());
    }
    static Set<String> grammar(Set<String> configured, Collection<String> supportedHints) {
        Set<String> g = new LinkedHashSet<>();
        for (String key : configured) g.add(spoken(key));
        g.addAll(Arrays.asList(EXTRA));
        for (String verb : new String[] {"закрой", "закрыть", "открой", "запусти"})
            for (String name : new String[] {"анти гравити", "гравити", "стим", "хром", "браузер", "блокнот",
                    "проводник", "телеграм", "телеграмм", "дис корд", "калькулятор"})
                g.add(verb + " " + name);
        Collections.addAll(g, "кроме гравити", "кроме анти гравити", "не закрывай анти гравити",
            "не закрой гравити", "не открывай анти гравити", "закрой всё кроме гравити",
            "закрой всё кроме анти гравити", "закрой программу", "закрой окно", "не закрывай программу");
        // Hints affect only the second decoder. They do not register executable scenarios.
        for (String verb : new String[] {"закрой", "закрыть", "открой", "запусти"})
            for (String name : supportedHints) g.add(verb + " " + name);
        return g;
    }

    static String norm(String s) {
        return s.toLowerCase(Locale.ROOT)
            .replaceAll("\\bantigravity\\b", "антигравити")
            .replaceAll("\\bdiscord\\b", "дискорд")
            .replaceAll("[^а-яё ]", " ")
            .trim()
            .replaceAll(" +", " ")
            .replace("чем ", "чём ")
            .replace("пришел", "пришёл");
    }

    static boolean acceptWake(String value, double confidence, double duration, boolean strict) {
        return "джарвис".equals(value) && confidence >= (strict ? .74 : .60)
            && duration >= (strict ? .32 : .24) && duration <= 1.45;
    }

    static boolean cancel(String s) {
        return s.matches(".*(?:^| )(?:не|нет|отмена|отмени|отменить|стоп|хватит|нельзя|ничего)(?: |$).*");
    }

    static String match(String heard, Set<String> configured) {
        if (heard == null || heard.isEmpty() || cancel(heard))
            return null;
        if (configured.contains(heard))
            return heard;
        if (heard.contains("[unk]"))
            return heard.equals("тихий режим [unk]") && configured.contains("тихий режим") ? "тихий режим"
                                                                                           : null;
        String s = norm(heard);
        if (configured.contains(s))
            return s;
        s = s.replaceAll("\\b(?:ну|а|давай|можешь|можно|мне|уже|там|пожалуйста|сейчас|этот|мой|просто|"
                     + "тогда|ладно|блин|будь добр|скажи|подскажи|расскажи|покажи|привет|короче)\\b",
                 " ")
                .trim()
                .replaceAll(" +", " ");
        if (s.startsWith("ты ") && !s.equals("ты как") && !s.startsWith("ты знаешь"))
            s = s.substring(3);
        if (configured.contains(s))
            return s;
        String result = null;
        if (s.matches("(включи|включай|включить|включим|запусти|запускай|заведи|вруби|врубай|разбуди) "
                + "(комп|компьютер|пк)"))
            result = s.endsWith(" комп") ? KEYS[1] : KEYS[0];
        else if (s.matches("(выключи|выключить|выключай|выруби|вырубить|вырубай|отключи|отключить|отключай|"
                     + "погаси) (комп|компьютер|пк)")
            || s.matches("(заверши|завершить) работу (компа|компьютера)"))
            result = s.endsWith(" комп") ? KEYS[9] : KEYS[8];
        else if (s.matches("как (твои дела|у тебя дела|дела у тебя|ты|поживаешь|сам|настроение|делишки|у "
                     + "тебя)|ты как"))
            result = KEYS[5];
        else if (s.matches("сколько (времени|время|часов|на часах)|время|какое время|что по времени"))
            result = KEYS[3];
        else if (s.matches("я (дома|вернулся)"))
            result = KEYS[6];
        else if (s.matches("(пора|я пошёл|я пошел|я иду) спать"))
            result = KEYS[7];
        else if (s.equals("режим тишины") || s.equals("переключи тихий режим"))
            result = KEYS[2];
        else if (s.matches("(?:(?:проверь |проверить |есть (?:ли )?)?связь|проверка связи)"
                     + "(?: с (?:компьютером|компом|пк|пэ ка))?|связь есть|(?:компьютер|комп|пк|пэ ка) на связи"))
            result = "связь";
        else if (s.matches("(какой|что за|какой у меня|что у меня за|про) (комп|компьютер|пк)|какое у меня "
                     + "железо|железо|(?:какие у меня )?характеристики(?: (?:моего "
                     + ")?(?:компа|компьютера|пк))?"))
            result = KEYS[15];
        else if (s.matches("(открой|открывай|открыть|запусти|запускай|включи) .+")) {
            String arg = s.substring(s.indexOf(' ') + 1);
            if (arg.equals("стим"))
                result = KEYS[13];
            else if (arg.matches("проводник|файлы"))
                result = KEYS[14];
            else if (arg.equals("браузер"))
                result = KEYS[16];
            else if (arg.matches("телеграмм?"))
                result = KEYS[17];
            else if (arg.equals("блокнот"))
                result = KEYS[18];
            else if (arg.equals("калькулятор"))
                result = KEYS[19];
            else if (arg.matches("голосовой чат|раздор|дис ?корд"))
                result = KEYS[20];
            else if (arg.matches("анти ?гравити|гравити"))
                result = "открой антигравити";
        }
        return result != null && configured.contains(result) ? result : null;
    }
}
