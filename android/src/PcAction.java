package local.jarvis.app;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The cloud and the microphone share this allowlist. The PC validates it again. */
final class PcAction {
    static final int MAX_TEXT = 160;
    final String kind, arg;
    private PcAction(String kind, String arg) {
        this.kind = kind;
        this.arg = arg;
    }
    static PcAction make(String kind, String arg) {
        arg = arg == null ? "" : arg.trim();
        if (arg.codePoints().anyMatch(
                c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT))
            return null;
        switch (kind) {
            case "drive":
                arg = drive(arg);
                if (arg == null)
                    return null;
                break;
            case "folder":
                if (!arg.matches("[\\p{L}\\p{M}0-9][\\p{L}\\p{M} 0-9_.()'-]{0,79}") || arg.endsWith("."))
                    return null;
                break;
            case "youtube_search":
            case "youtube_play":
                if (arg.isEmpty() || arg.length() > MAX_TEXT)
                    return null;
                break;
            case "youtube_seek":
                if (!arg.matches("-?[1-9][0-9]{0,3}") || Math.abs(Integer.parseInt(arg)) > 3600)
                    return null;
                break;
            case "files":
            case "browser":
            case "back":
            case "desktop":
            case "downloads":
            case "documents":
            case "pictures":
            case "show_desktop":
            case "youtube":
            case "youtube_pause":
            case "youtube_resume":
            case "youtube_next":
            case "youtube_fullscreen":
            case "youtube_exit_fullscreen":
            case "media_toggle":
            case "media_next":
            case "media_prev":
            case "volume_up":
            case "volume_down":
            case "volume_mute":
                if (!arg.isEmpty())
                    return null;
                break;
            default:
                return null;
        }
        return new PcAction(kind, arg);
    }
    String wire() {
        return "DO:" + kind
            + (arg.isEmpty() ? ""
                             : ":"
                        + Base64.getUrlEncoder().withoutPadding().encodeToString(
                            arg.getBytes(StandardCharsets.UTF_8)));
    }
    static String drive(String spoken) {
        String s = spoken.toLowerCase(Locale.ROOT).replaceAll("[ :]+", "");
        if (s.matches("[a-z]"))
            return s.toUpperCase(Locale.ROOT);
        switch (s) {
            case "а":
            case "эй":
                return "A";
            case "б":
            case "бэ":
            case "би":
                return "B";
            case "с":
            case "ц":
            case "цэ":
            case "си":
            case "це":
                return "C";
            case "д":
            case "дэ":
            case "де":
            case "ди":
                return "D";
            case "е":
            case "э":
            case "и":
                return "E";
            case "ф":
            case "эфф":
            case "эф":
                return "F";
            case "г":
            case "гэ":
            case "джи":
                return "G";
            case "х":
            case "аш":
            case "эйч":
                return "H";
            case "ж":
            case "джей":
                return "J";
            case "ка":
            case "к":
            case "кей":
                return "K";
            case "эл":
            case "эль":
                return "L";
            case "эм":
                return "M";
            case "эн":
                return "N";
            case "о":
                return "O";
            case "пи":
            case "пэ":
                return "P";
            case "кью":
                return "Q";
            case "ар":
            case "эр":
            case "р":
                return "R";
            case "эс":
            case "эсс":
                return "S";
            case "ти":
            case "тэ":
                return "T";
            case "ю":
                return "U";
            case "ви":
                return "V";
            case "икс":
                return "X";
            case "игрек":
                return "Y";
            case "зет":
            case "зэд":
                return "Z";
            default:
                return null;
        }
    }
    private static final Pattern DISK =
        Pattern.compile("(?:открой |открыть |перейди на |зайди на )?(?:(?:локальный )?диск|диске) (.+)");
    private static final String YT = "(?:ютубе?|ютьюбе?|ю тубе?|youtube)";
    private static final Pattern FIND =
        Pattern.compile("(?:найди|поищи|покажи|открой поиск) (?:(?:мне )?(?:на |в )?" + YT
            + " (?:видео )?(.+)|(?:видео )?(.+) (?:на|в) " + YT + ")");
    private static final Pattern PLAY =
        Pattern.compile("(?:включи|открой|запусти|поставь) (?:(?:мне )?(?:на |в )?" + YT
            + " (?:видео )?(.+)|(?:видео )?(.+) (?:на|в) " + YT + ")");
    static String speech(String value) {
        return value.toLowerCase(Locale.ROOT)
            .replace('ё', 'е')
            .replaceAll("[^\\p{L}\\p{M}0-9]+", " ")
            .trim()
            .replaceAll(" +", " ");
    }
    static boolean end(String s) {
        return speech(s).matches("(?:отбой|пока хватит|все спасибо|спасибо все|закончи "
                                 + "диалог|стоп|отмена|отмени|отменить|не надо|ничего не трогай|нет)");
    }
    static boolean negatedAction(String s) {
        return speech(s).matches("(?:(?:нет|пожалуйста|джарвис) )?(?:не|не надо|не нужно) "
                                 + "(?:откр.*|закр.*|включ.*|выключ.*|запус.*|постав.*|найд.*|делай.*|трогай.*|"
                                 + "надо.*|нужно.*|перемот.*|показы.*)");
    }
    static boolean compound(String s) {
        return s.matches(".*(?: и (?:потом |сразу |затем )?| потом | затем | после этого "
                         + ")(?:открой|выключи|выруби|включи|сделай|поставь|перемотай|найди|перейди|покажи|"
                         + "закрой|сверни|скажи|верни|запусти|нажми)\\b.*");
    }
    static boolean wantsAction(String s, boolean followUp) {
        s = speech(s);
        if (end(s) || negatedAction(s))
            return false;
        return s.matches("(?:(?:а|ну|и|давай|можешь|можно|пожалуйста|теперь|тогда|ладно) "
                         + ")*(?:открой|откроешь|открыть|запусти|запустить|включи|поставь|поставить|найди|"
                         + "найдешь|поищи|покажи|перейди|сделай|разверни|сверни|перемотай|продолжи|останови|"
                         + "верни|дай|хочу|выбери)(?: .+)?")
            || followUp
            && s.matches("(?:(?:а|ну|и|теперь|давай) )*(?:другое|следующее|похожее|предыдущее|на весь "
                         + "экран|назад|вперед)(?: .+)?");
    }
    static PcAction match(String raw) {
        String s = speech(raw)
                       .replaceFirst("^(?:а |ну |давай |пожалуйста |теперь |тогда |ладно )+", "")
                       .replaceFirst("(?: пожалуйста| будь добр)$", "");
        if (end(s) || negatedAction(s) || compound(s))
            return null;
        Matcher m = DISK.matcher(s);
        if (m.matches())
            return make("drive", m.group(1));
        if (s.matches("(?:открой |запусти |открыть |браузер )?" + YT))
            return make("youtube", "");
        m = FIND.matcher(s);
        if (m.matches())
            return make("youtube_search", m.group(1) == null ? m.group(2) : m.group(1));
        if (s.matches(".*(?:что нибудь|что то|чего нибудь|какое нибудь|посоветуй|на твой выбор).*"))
            return null;
        m = PLAY.matcher(s);
        if (m.matches())
            return make("youtube_play", m.group(1) == null ? m.group(2) : m.group(1));

        if (s.matches("(?:открой |запусти |открыть )?(?:проводник|файлы)"))
            return make("files", "");
        if (s.matches("(?:открой |запусти |открыть )?браузер"))
            return make("browser", "");
        if (s.matches("(?:открой |покажи |перейди в )?(?:папку )?загрузки"))
            return make("downloads", "");
        if (s.matches("(?:открой |покажи |перейди в )?(?:папку )?(?:мои )?документы"))
            return make("documents", "");
        if (s.matches("(?:открой |покажи )?(?:картинки|изображения)"))
            return make("pictures", "");
        if (s.matches("(?:открой |перейди на |покажи )?рабочий стол"))
            return make("desktop", "");
        if (s.matches("(?:открой |открыть |покажи )?папку .+"))
            return make("folder", s.substring(s.indexOf("папку ") + 6));
        if (s.matches("сверни (?:все|окна|все окна)"))
            return make("show_desktop", "");
        if (s.matches("(?:шаг |вернись |верни |перейди )?назад(?: в проводнике)?"))
            return make("back", "");
        if (s.matches("(?:сделай |открой )?(?:видео )?(?:на весь экран|полный экран)|разверни видео"))
            return make("youtube_fullscreen", "");
        if (s.matches("(?:выйди |выход )(?:из )?полноэкранного режима|сверни видео|убери полный экран"))
            return make("youtube_exit_fullscreen", "");
        if (s.matches("(?:включи |открой |поставь |запусти )?(?:следующее|другое) видео"))
            return make("youtube_next", "");
        if (s.matches("(?:сними с паузы|продолжи)(?: видео| виде| воспроизведение)?"))
            return make("youtube_resume", "");
        if (s.matches("пауза видео|приостанови видео|поставь (?:видео )?на паузу|останови видео"))
            return make("youtube_pause", "");
        if (s.matches("(?:пауза|плей пауза|продолжи музыку)"))
            return make("media_toggle", "");
        if (s.matches("(?:следующий трек|следующая песня)"))
            return make("media_next", "");
        if (s.matches("(?:предыдущий трек|предыдущая песня)"))
            return make("media_prev", "");
        if (s.matches("(?:громче|погромче|сделай громче|прибавь громкость)"))
            return make("volume_up", "");
        if (s.matches("(?:потише|тише|сделай тише|убавь громкость)"))
            return make("volume_down", "");
        if (s.matches("(?:выключи звук|без звука|отключи звук|включи звук)"))
            return make("volume_mute", "");
        Matcher seek = Pattern
                           .compile("(?:перемотай|прокрути)(?: видео)?(?: (вперед|назад))? на ([а-я0-9 ]+?) "
                                    + "(секунд[уы]?|минут[уы]?)(?: (вперед|назад))?")
                           .matcher(s);
        if (seek.matches()) {
            int n = number(seek.group(2));
            if (n > 0 && n <= 3600) {
                n *= seek.group(3).startsWith("минут") ? 60 : 1;
                if ("назад".equals(seek.group(1)) || "назад".equals(seek.group(4)))
                    n = -n;
                return make("youtube_seek", Integer.toString(n));
            }
        }
        return null;
    }
    private static int number(String s) {
        if (s.matches("[0-9]{1,4}"))
            return Integer.parseInt(s);
        String[] units = {"один|одна|одну", "два|две", "три", "четыре", "пять", "шесть", "семь", "восемь",
            "девять", "десять", "одиннадцать", "двенадцать", "тринадцать", "четырнадцать", "пятнадцать",
            "шестнадцать", "семнадцать", "восемнадцать", "девятнадцать"};
        String[] tens = {"двадцать", "тридцать", "сорок", "пятьдесят", "шестьдесят", "семьдесят",
            "восемьдесят", "девяносто"};
        for (int i = 0; i < units.length; i++)
            if (s.matches(units[i]))
                return i + 1;
        for (int i = 0; i < tens.length; i++)
            if (s.equals(tens[i]))
                return (i + 2) * 10;
            else if (s.startsWith(tens[i] + " ")) {
                int u = number(s.substring(tens[i].length() + 1));
                return u > 0 && u < 10 ? (i + 2) * 10 + u : 0;
            }
        return 0;
    }
}
