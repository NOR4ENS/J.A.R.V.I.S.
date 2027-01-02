package local.jarvis.app;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

public final class TestAppNames {
    private static int checks;
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private static void exact(String label, String... variants) {
        Map<String, String> catalog = Collections.singletonMap("u0123456789ab", label);
        for (String query : variants) {
            AppNames.Match m = AppNames.find(query, catalog);
            check("u0123456789ab".equals(m.id) && !m.ambiguous && !m.approximate, label + " / " + query);
        }
    }

    private static void ambiguous(String query, String one, String two) {
        Map<String, String> catalog = new LinkedHashMap<>();
        for (int i = 0; i < 2; i++) {
            catalog.put("a", i == 0 ? one : two);
            catalog.put("b", i == 0 ? two : one);
            AppNames.Match m = AppNames.find(query, catalog);
            check(m.id == null && m.ambiguous, "tie: " + query);
        }
    }

    private static void noMatch(Map<String, String> catalog, String... queries) {
        for (String s : queries) {
            AppNames.Match m = AppNames.find(s, catalog);
            check(m.id == null && !m.ambiguous && !m.approximate, "must reject: " + s);
        }
    }

    public static void main(String[] args) {
        exact("Visual Studio Code", "вижуал студио код", "ви эс код", "VSCode", "Визуал студио код",
            "вижу ал студио код", "визуал студия код");
        exact("Code.exe", "вижуал студио код", "код");
        exact("Spotify", "Спотифай", "споти фай", "спо ти фай", "spotify");
        exact("RobloxStudioBeta", "роблокс студио", "роблокс студию");
        exact("Adobe Photoshop", "фотошоп", "фото шоп");
        exact("obs64", "обс", "о бэ эс", "обс студио");
        exact("VLC media player", "вэ эл си", "ви эль си");
        exact("Яндекс.Музыка", "яндекс музыка", "яндекс музыку");
        exact("YandexMusic", "яндекс музыка");
        exact("WINWORD", "ворд");
        exact("Zoom", "зум");
        exact("notepad++", "ноутпад плюс плюс", "нот пад плюс плюс", "notepad++");
        exact("Figma", "фигму", "фиг ма", "фиг му");
        exact("Skype", "скайп");
        exact("pycharm64", "пайчарм", "пай чарм");
        exact("Discord", "дискорд", "дис корд");
        exact("Antigravity", "анти гравити", "антигравити", "Antigravity");
        exact("EpicGamesLauncher", "эпик геймс");
        exact("NovaDesk", "нова деск", "новадеск", "NOVA-DESK");
        exact("Rocket_Shop.exe", "рокет шоп", "рокетшоп");
        exact("Rocket & Shop (ARM64)", "рокет шоп", "rocket shop");
        exact("Cursor", "курсор");
        exact("Codex", "кодекс");
        exact("Ёжик-студия", "ежик студия", "ёжикстудия");
        exact("Vector42", "вектор 42", "вектор сорок два");
        exact("7-Zip", "семь зип");
        exact("AIDA64 Extreme", "аида шестьдесят четыре экстрим");
        exact("OpenCode", "опен код", "опенкод");
        exact("StarVoice Studio", "стар войс студио");
        exact("Voicemod", "войс мод");
        exact("qBittorrent", "кью бит торрент");
        exact("Nova Player", "нова плеер");
        exact("Тест 99", "тест девяносто девять");
        exact("CrystalDiskMark 9", "кристал диск марк девять", "кристал диск марк");
        exact("Rocket++", "рокет плюс плюс");
        exact("Blender", "блендер", "Blender");
        exact("Blender 4.5", "блендер", "блендер 4.5", "блендер четыре точка пять");
        exact("Blender 5.0", "БЛЕНДЕР", "blender 5.0", "блендер пять точка ноль");
        exact("Blender 5.3", "блендер", "Блендер 5 3", "блендер пять точка три");
        exact("Blender 4.5 LTS", "блендер", "блендер 4.5", "Blender 4.5 LTS");
        exact("NovaDesk v3.1.4 (x64)", "нова деск", "новадеск 3.1.4", "нова деск три точка один точка четыре");
        exact("OBS Studio (64bit)", "обс", "обс студио");
        exact("Adobe Photoshop 2026", "фотошоп", "адоб фотошоп 2026");
        exact("Rocket Shop Pro 2.12 (32-bit)", "рокет шоп про", "рокет шоп про 2.12",
            "рокет шоп про два точка двенадцать");
        exact("Диспетчер 21.30", "диспетчер двадцать один точка тридцать");

        ambiguous("блендер", "Blender 4.5 LTS", "Blender 5.3");
        ambiguous("блендер", "Blender", "Blender 5.3");
        ambiguous("блендер", "Blender", "Блендер");
        ambiguous("блендер 5 3", "Blender 5.3", "Blender 5.3 LTS");
        ambiguous("обс", "OBS Studio (32bit)", "OBS Studio (64bit)");
        ambiguous("вектор сорок два", "Vector42", "Vector 42");
        noMatch(Collections.singletonMap("a", "Vector42"), "вектор", "вектор сорок три", "вектор сорок дво");
        noMatch(Collections.singletonMap("a", "Tool 1.2"), "тул двенадцать", "тул один два");
        noMatch(Collections.singletonMap("a", "Tool 01"), "тул один");
        noMatch(Collections.singletonMap("a", "OpenCodec"), "опен код");

        Map<String, String> installed = new LinkedHashMap<>();
        installed.put("a123456789abcdef", "Blender 5.3");
        installed.put("b", "Rocket Shop Pro 2.12");
        installed.put("c", "Blender Launcher");
        installed.put("d", "NovaDesk");
        installed.put("e", "Vector42");
        installed.put("f", "Music 1.23");
        installed.put("g", "Music 12.3");
        check("a123456789abcdef".equals(AppNames.find("блендер", installed).id), "one matching release");
        check("f".equals(AppNames.find("мусик 1.23", installed).id), "distinct version components");
        check("g".equals(AppNames.find("мусик 12.3", installed).id), "different version components");
        check("f".equals(AppNames.find("мусик один точка двадцать три", installed).id), "spoken minor version");
        check("g".equals(AppNames.find("мусик двенадцать точка три", installed).id), "spoken major version");
        check(AppNames.hints(installed).contains("блендер"), "versionless ASR hint");
        installed.put("h", "Blender 4.5");
        check("a123456789abcdef".equals(AppNames.find("блендер пять точка три", installed).id),
            "explicit spoken release");
        check("h".equals(AppNames.find("блендер 4.5", installed).id), "explicit numeric release");
        noMatch(installed, "блендер 53", "блендер 5.0", "блендер 4", "блендер четыре", "блендер на",
            "блендер пять точка две", "рокет шоп", "вектор", "блендер и", "не блендер",
            "открой блендер", "блендер или новадеск", "блендер а", "а новадеск", "блендер пожалуйста",
            "блендер [unk]", "блендер|а", "блендер;а", "блендер в", "блендер\u0000новадеск",
            "блендер отменить", "отмена блендер", "отбой блендер", "нет блендер", "блендер стоп",
            "как открыть блендер", "что такое блендер", "блендер на кухне", "блендер для смузи",
            "бендер", "рендер", "тендер", "блин", "блендер и фотошоп");

        Map<String, String> apps = new LinkedHashMap<>();
        apps.put("a", "Spotify");
        apps.put("b", "Zoom");
        apps.put("c", "OBS");
        apps.put("d", "Яндекс Музыка");
        apps.put("e", "Vector42");
        apps.put("f", "RobloxStudioBeta");
        apps.put("bad:id", "Антигравити");
        apps.put("g", null);
        apps.put("h", "открой");
        apps.put("i", "   ");
        noMatch(apps, null, "", " ", "!", "антигравити", "программа", "открой", "кроме",
                "студия", "роблокс", "зуб", "абс", "спот", "не спотифай", "и спотифай", "спотифай и зум",
                "спотифай [unk]", "спотифай;зум", "яндекс музыка и", "вектор 43", "путь/Spotify.exe");
        check(AppNames.find("спотифай", null).id == null, "missing catalog");
        AppNames.Match m = AppNames.find("спатифай", apps);
        check("a".equals(m.id) && m.approximate && !m.ambiguous, "long name with one error");
        ambiguous("фотошоп", "Photoshop", "Фото Шоп");
        ambiguous("эпик геймс", "EpicGamesLauncher", "Epic Games");
        ambiguous("нова деск", "NovaDesk", "nova-desk");
        ambiguous("спатифай", "Spotify", "Спатифой");
        ambiguous("спатифай", "Spotify", "Спатифон");
        apps.put("j", "Спатифай");
        check("j".equals(AppNames.find("спатифай", apps).id), "exact name beats approximate one");

        Set<String> hints = AppNames.hints(apps);
        check(hints.contains("спотифай") && hints.contains("яндекс музыка") && hints.contains("роблокс студио"),
            "Russian hints");
        for (String hint : hints)
            check(hint.matches("[а-я ]+") && !hint.equals("открой") && !hint.equals("антигравити"),
                "unexpected hint: " + hint);
        check(AppNames.hints(null).isEmpty(), "no catalog hints");
        Map<String, String> compound = Collections.singletonMap("abc", "Starship");
        Set<String> split = AppNames.hints(compound, word -> word.equals("стар шип"));
        check(split.size() == 1 && split.contains("стар шип"), "unknown title split into real words");
        check("abc".equals(AppNames.find("стар шип", compound).id), "split hint resolves original ID");
        check(AppNames.hints(Collections.singletonMap("a", "Суперзвезда Звезда"),
            s -> s.equals("суперзвезда") || s.equals("суперзвезда зве зда"))
            .contains("суперзвезда зве зда"), "split the unsupported word, not its first occurrence");
        check(AppNames.hints(Collections.singletonMap("a", "Закройблендер"),
            s -> s.equals("закрой блендер")).isEmpty(), "split cannot add a command");
        check(AppNames.hints(Collections.singletonMap("s", "Spotify"),
            s -> s.equals("спо ти фай") || s.equals("споти фай")).size() == 2, "filter model vocabulary");
        for (int i = 0; i < 120; i++) apps.put("test" + i, "Тест" + (char)('а' + i / 20) + (char)('а' + i % 20));
        apps.put("last", "Blender 5.3");
        check(AppNames.hints(apps, name -> name.equals("блендер")).contains("блендер"),
            "unsupported names do not exhaust the hint budget");
        check(AppNames.hints(apps).size() == 100, "bounded grammar");
        apps.clear();
        for (int i = 0; i < 60; i++) apps.put("test" + i, "Тест " + i / 10 + "." + i % 10);
        apps.put("last", "Blender 5.3");
        check(AppNames.hints(apps).contains("блендер"), "cover titles before adding version hints");
        System.out.println("App name matching: " + checks + " checks passed");
    }
}
