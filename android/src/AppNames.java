package local.jarvis.app;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Resolve a spoken title only against the IDs actually supplied by the PC. */
final class AppNames {
    static final class Match {
        final String id;
        final boolean ambiguous, approximate;
        private Match(String id, boolean ambiguous, boolean approximate) {
            this.id = id;
            this.ambiguous = ambiguous;
            this.approximate = approximate;
        }
    }
    private static final Match NONE = new Match(null, false, false);
    private static final Match AMBIGUOUS = new Match(null, true, false);
    private static final Map<String, String[]> NAMES = new HashMap<>();

    // Include executable stems as well as display names. Aliases never add an ID to the catalog.
    private static void names(String labels, String... spoken) {
        for (String label : labels.split(" ")) NAMES.put(label, spoken);
    }
    static {
        // Some brand names exist in the small Russian model only as separate words.
        names("code vscode visualstudiocode", "vscode", "вижуал студио код", "визуал студио код",
            "вижу ал студио код", "вижуал студия код", "визуал студия код", "ви эс код", "вэ эс код", "вс код", "код");
        names("visualstudio devenv", "вижуал студио", "вижу ал студио", "визуал студио", "вижуал студия");
        names("spotify", "спотифай", "спо ти фай", "споти фай", "спотифи");
        names("robloxstudio robloxstudiobeta", "роблокс студио", "роблокс студия", "роблокс студию");
        names("roblox robloxplayerbeta", "роблокс", "роблокс плеер");
        names("photoshop adobephotoshop", "фотошоп", "фото шоп", "адоб фотошоп", "адоби фотошоп");
        names("obs obs32 obs64 obsstudio", "обс", "о бэ эс", "оу би эс", "обс студио", "обс студия");
        names("vlc vlcmediaplayer", "вэ эл си", "вэ эль си", "ви эл си", "ви эль си", "вэ эл це", "влс");
        names("yandexmusic яндексмузыка", "яндекс музыка", "яндекс музыку", "яндекс мьюзик");
        names("winword word microsoftword", "ворд", "майкрософт ворд");
        names("excel microsoftexcel", "эксель", "эксэл", "майкрософт эксель");
        names("powerpnt powerpoint microsoftpowerpoint", "пауэр поинт", "пауэр пойнт");
        names("zoom zoomworkplace", "зум");
        names("notepad++", "нот пад плюс плюс", "ноут пад плюс плюс", "ноутпэд плюс плюс", "блокнот плюс плюс");
        names("figma", "фиг ма", "фиг му");
        names("skype", "скайп");
        names("pycharm pycharm64", "пайчарм", "пай чарм", "пичарм");
        names("discord", "дискорд", "дис корд");
        names("antigravity googleantigravity", "анти гравити", "энти гравити", "гугл анти гравити", "гравити");
        names("epicgames epicgameslauncher", "эпик геймс", "эпик геймз", "эпик геймс лаунчер");
        names("steam", "стим");
        names("telegram telegramdesktop", "телеграм", "телеграмм", "телеграм десктоп");
        names("chrome googlechrome", "хром", "гугл хром");
        names("firefox mozillafirefox", "файрфокс", "фаерфокс", "мозилла файрфокс");
        names("msedge microsoftedge", "эдж", "майкрософт эдж");
        names("whatsapp", "ватсап", "вотсап");
        names("youtube", "ютуб");
        names("minecraft minecraftlauncher", "майнкрафт", "майн крафт");
    }

    private static final Pattern NON_NAME = Pattern.compile(
        "(?:^| )(?:не|нет|нельзя|кроме|и|или|затем|потом|отмена|отмени(?:ть)?|стоп|хватит|все|ничего|"
        + "пожалуйста|открой(?:те)?|закрой(?:те)?|открыть|закрыть|открывай|закрывай|запусти(?:ть)?|"
        + "запускай|включи|выключи|программу|приложение|окно|отбой|подтверждаю|неизвестно|unk)(?: |$)");
    private static final Pattern ID = Pattern.compile("[a-z0-9]{1,16}");
    private static final Pattern TITLE = Pattern.compile("(?=.*[а-яa-z])[а-яa-z0-9+ ]+");
    private static final Pattern RUSSIAN = Pattern.compile("[а-я ]+");
    private static final Pattern LETTER_NAME = Pattern.compile("[а-яa-z ]+");
    private static final Pattern SEPARATORS = Pattern.compile("[ _.()&-]+");
    private static final Pattern CAMEL = Pattern.compile("([a-z])([A-Z])");
    private static final Pattern EXE = Pattern.compile("(?i)\\.exe$");
    private static final Pattern ARCH = Pattern.compile("(?i) +\\((?:x86|x64|arm64|(?:32|64)[ -]?bit)\\)$");
    private static final Pattern VERSION = Pattern.compile(
        "(?i)(.+?)[ _-]+v?([0-9]{1,4}(?:\\.[0-9]{1,4}){0,3})(?:[ _-]+lts)?");
    private static final Pattern DIGIT_BREAK = Pattern.compile("(?<=[0-9]) (?=[0-9])");
    private static final Pattern PART = Pattern.compile("[a-z]+|[а-я]+|[0-9]+|\\+");
    private static final String[] UNITS = {
        "ноль", "один", "два", "три", "четыре", "пять", "шесть", "семь", "восемь", "девять",
        "десять", "одиннадцать", "двенадцать", "тринадцать", "четырнадцать", "пятнадцать",
        "шестнадцать", "семнадцать", "восемнадцать", "девятнадцать"
    };
    private static final String[] TENS = {
        "двадцать", "тридцать", "сорок", "пятьдесят", "шестьдесят", "семьдесят", "восемьдесят", "девяносто"
    };
    private static final Pattern NUMBER_WORD = Pattern.compile(
        "(?:^| )(?:точка|" + String.join("|", UNITS) + "|" + String.join("|", TENS) + ")(?: |$)");
    static boolean numbered(String title) {
        return NUMBER_WORD.matcher(title).find() || title.matches(".*[0-9].*");
    }

    private static String spokenVersion(String number) {
        StringBuilder spoken = new StringBuilder();
        for (String part : number.split("\\.")) {
            if (part.length() > 2 || part.length() > 1 && part.startsWith("0")) return "";
            if (spoken.length() > 0) spoken.append(" точка ");
            int n = Integer.parseInt(part);
            if (n < 20) spoken.append(UNITS[n]);
            else {
                spoken.append(TENS[n / 10 - 2]);
                if (n % 10 != 0) spoken.append(" ").append(UNITS[n % 10]);
            }
        }
        return spoken.toString();
    }

    private static String clean(String raw) {
        if (raw == null || raw.length() > 80) return "";
        String s = SEPARATORS.matcher(raw.toLowerCase(Locale.ROOT).replace('ё', 'е')).replaceAll(" ").trim();
        if (!TITLE.matcher(s).matches() || NON_NAME.matcher(s).find()) return "";
        return s;
    }

    // Join split Vosk words, but keep 5.3 distinct from 53 and 1.23 distinct from 12.3.
    private static String key(String text) {
        return DIGIT_BREAK.matcher(text).replaceAll(".").replace(" ", "").replace("+", "плюс");
    }

    private static final String[] LETTERS = {
        "а","б","к","д","е","ф","г","х","и","дж","к","л","м","н","о","п","к","р","с","т","у","в","в","кс","и","з"
    };

    // Keep whole titles. Do not guess from one component such as "Studio" or drop a product edition.
    private static String transliterate(String title, boolean phonetic) {
        if (phonetic)
            title = title.replace("voice", "войс").replace("sch", "ш").replace("sh", "ш").replace("ch", "ч")
                .replace("ph", "ф").replace("ck", "к").replace("th", "т").replace("qu", "кв")
                .replace("ee", "и").replace("oo", "у").replace("ou", "ау").replace("ai", "эй")
                .replaceAll("c(?=[eiy])", "с").replaceAll("y(?=[aeiou])", "й");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < title.length(); i++) {
            char c = title.charAt(i);
            if (c >= 'a' && c <= 'z') out.append(LETTERS[c - 'a']);
            else out.append(c);
        }
        return out.toString();
    }

    // Read complete compound titles, including digits next to letters (e.g. 7-Zip or Vector42).
    // Only replace whole words so «code» in «codec» cannot change its pronunciation.
    private static String pronounce(String title, boolean phonetic) {
        Matcher parts = PART.matcher(title);
        StringBuilder out = new StringBuilder();
        boolean number = false;
        while (parts.find()) {
            String word = parts.group();
            boolean digit = Character.isDigit(word.charAt(0));
            if (digit) {
                if (number) return ""; // A dotted version is pronounced separately in forms().
                word = spokenVersion(word);
                if (word.isEmpty()) return "";
            } else {
                switch (word) {
                    case "+": word = "плюс"; break;
                    case "code": word = "код"; break;
                    case "extreme": word = "экстрим"; break;
                    case "games": word = "геймс"; break;
                    case "hub": word = "хаб"; break;
                    case "launcher": word = "лаунчер"; break;
                    case "music": word = "мьюзик"; break;
                    case "player": word = "плеер"; break;
                    case "studio": word = "студио"; break;
                    case "q": word = "кью"; break;
                    case "web": word = "веб"; break;
                    default: word = transliterate(word, phonetic);
                }
            }
            if (out.length() > 0) out.append(' ');
            out.append(word);
            number = digit;
        }
        return out.toString();
    }

    private static void addTitle(Set<String> result, String title) {
        if (title.isEmpty()) return;
        result.add(title);
        String[] aliases = NAMES.get(title.replace(" ", ""));
        if (aliases != null) {
            for (String alias : aliases) result.add(alias);
        } else if (!RUSSIAN.matcher(title).matches()) {
            String spoken = pronounce(title, true);
            if (!spoken.isEmpty()) {
                result.add(spoken);
                result.add(pronounce(title, false));
            }
            result.add(transliterate(title, true));
            result.add(transliterate(title, false));
        }
    }

    private static Set<String> forms(Map.Entry<String, String> entry) {
        Set<String> result = new LinkedHashSet<>();
        String id = entry.getKey(), label = entry.getValue();
        if (id == null || !ID.matcher(id).matches() || label == null || label.length() > 80) return result;
        label = CAMEL.matcher(EXE.matcher(label.trim()).replaceFirst("")).replaceAll("$1 $2");
        String title = clean(label);
        if (title.isEmpty()) return result;
        String product = ARCH.matcher(label).replaceFirst("");
        Matcher version = VERSION.matcher(product);
        if (version.matches()) {
            // Only strip a distinct version suffix. Keep editions and embedded numbers (e.g. Vector42).
            // If more than one ID shares this short form, find() returns AMBIGUOUS.
            addTitle(result, clean(version.group(1)));
            String number = version.group(2);
            String spoken = spokenVersion(number);
            for (String name : new LinkedHashSet<>(result)) {
                result.add(name + " " + number.replace('.', ' '));
                if (!spoken.isEmpty() && RUSSIAN.matcher(name).matches()) result.add(name + " " + spoken);
            }
        } else addTitle(result, clean(product));
        if (!product.equals(label) || !result.contains(title)) addTitle(result, title);
        return result;
    }

    /** Russian name hints only. Prefer covering more programs to adding every alias of the first few. */
    static Set<String> hints(Map<String, String> catalog) {
        return hints(catalog, name -> true);
    }

    // A name missing from Vosk can still be heard as two real words. Try one balanced
    // split only when there is no usable pronunciation. key() rejoins it exactly.
    private static String splitHint(String form, Predicate<String> supported) {
        if (form.contains(" точка ")) return null;
        int attempts = 0;
        Matcher tokens = PART.matcher(form);
        while (tokens.find()) {
            String word = tokens.group();
            if (word.length() < 6 || supported.test(word)) continue;
            for (int i = 0; i < word.length() - 5 && attempts++ < 8; i++) {
                int cut = tokens.start() + word.length() / 2 + (i % 2 == 0 ? -i / 2 : (i + 1) / 2);
                String split = form.substring(0, cut) + " " + form.substring(cut);
                if (!NON_NAME.matcher(split).find() && supported.test(split)) return split;
            }
        }
        return null;
    }

    static Set<String> hints(Map<String, String> catalog, Predicate<String> supported) {
        Set<String> result = new LinkedHashSet<>();
        if (catalog == null) return result;
        ArrayList<Iterator<String>> titles = new ArrayList<>();
        for (Map.Entry<String, String> entry : catalog.entrySet()) {
            ArrayList<String> names = new ArrayList<>();
            String first = null;
            for (String form : forms(entry)) {
                if (form.length() > 80 || !RUSSIAN.matcher(form).matches() || NON_NAME.matcher(form).find()) continue;
                if (first == null) first = form;
                if (supported.test(form)) names.add(form);
            }
            if (first != null && names.isEmpty()) {
                String split = splitHint(first, supported);
                if (split != null) names.add(split);
            }
            if (!names.isEmpty()) titles.add(names.iterator());
        }
        boolean more;
        do {
            more = false;
            for (Iterator<String> title : titles) {
                while (title.hasNext()) {
                    String form = title.next();
                    if (result.add(form)) {
                        if (result.size() >= 100) return result;
                        more |= title.hasNext();
                        break;
                    }
                }
            }
        } while (more);
        return result;
    }

    static Match find(String spokenName, Map<String, String> catalog) {
        String words = clean(spokenName);
        String query = key(words);
        if (catalog == null || query.isEmpty()) return NONE;
        boolean fuzzy = LETTER_NAME.matcher(words).matches() && !NUMBER_WORD.matcher(words).find();
        String winner = null;
        int best = Integer.MAX_VALUE, second = Integer.MAX_VALUE;
        for (Map.Entry<String, String> entry : catalog.entrySet()) {
            int score = Integer.MAX_VALUE;
            for (String form : forms(entry)) {
                String key = key(form);
                if (query.equals(key)) {
                    score = 0;
                    break;
                }
                // Only long, alphabetic names may be approximated. Preserve version digits and ++.
                if (!fuzzy || !LETTER_NAME.matcher(form).matches() || NUMBER_WORD.matcher(form).find()
                    || Math.min(query.length(), key.length()) < 7 || Math.abs(query.length() - key.length()) > 3
                    || words.length() - query.length() != form.length() - key.length()) continue;
                // Keep word boundaries for fuzzy matching: «а новадеск» is not «нова деск».
                score = Math.min(score, distance(words, form));
            }
            // Rank distinct IDs, not different pronunciations of the same program.
            if (score < best) {
                second = best;
                best = score;
                winner = entry.getKey();
            } else second = Math.min(second, score);
        }
        if (best > (query.length() >= 13 ? 2 : 1)) return NONE;
        if (second == best || best > 0 && second == best + 1) return AMBIGUOUS;
        return new Match(winner, false, best > 0);
    }

    private static int distance(String a, String b) {
        int[] row = new int[b.length() + 1];
        for (int j = 1; j < row.length; j++) row[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int previous = row[0];
            row[0] = i;
            for (int j = 1; j < row.length; j++) {
                int old = row[j];
                row[j] = Math.min(Math.min(old, row[j - 1]) + 1,
                    previous + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
                previous = old;
            }
        }
        return row[b.length()];
    }
}
