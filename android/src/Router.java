package local.jarvis.app;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The exact local vocabulary wins over free recognition. A second decoder can repair limited homophones. */
final class Router {
    enum Type { END, RETRY, LOCAL, PC, APP, FREE }
    final Type type;
    final String phrase;
    final PcAction task;
    final int action;
    final String app;
    final boolean approximate;
    private Router(Type type, String phrase, PcAction task) {
        this.type = type;
        this.phrase = phrase;
        this.task = task;
        action = -1;
        app = "";
        approximate = false;
    }
    private Router(String title, boolean close, AppNames.Match match, boolean corrected) {
        type = Type.APP;
        phrase = title;
        task = null;
        action = close ? Commands.CLOSE : Commands.OPEN;
        app = match.id == null ? "" : match.id;
        approximate = corrected || match.approximate;
    }
    private static final String CLOSE = "закрой(?:те)?|закрыть|закрывай|закроете|закрою";
    private static final String OPEN = "открой(?:те)?|открыть|открывай|запусти(?:ть)?|запускай|включи";
    private static final Pattern PROGRAM = Pattern.compile(
        "(?:джарвис |ну |а |давай |можешь |можно |ты |пожалуйста |теперь |тогда |сейчас |мне |ладно |будь добр )*"
        + "(" + CLOSE + "|" + OPEN + ") (?:пожалуйста |мне |программу |приложение |окно )*"
        + "(.+?)(?: на (?:компьютер[еа]?|компе|пк|пэ ка))?(?: пожалуйста| будь добр)?");
    private static final Pattern CLOSING = Pattern.compile("(?:^| )(?:" + CLOSE + ")(?: |$)");
    private static final Pattern OPENING = Pattern.compile("(?:^| )(?:" + OPEN + ")(?: |$)");
    private static final Pattern EXTRA_TARGET = Pattern.compile(
        "\\b(?:или|и|затем|потом|открой|закрой|запусти|включи|выключи|отбой)\\b");
    static boolean conflictingAction(String phrase, int action) {
        Matcher m = PROGRAM.matcher(PcAction.speech(phrase));
        return m.matches() && m.group(1).matches(CLOSE) != (action == Commands.CLOSE);
    }
    private boolean opensOrCloses(Map<String, Integer> map) {
        return type == Type.APP || type == Type.LOCAL && Commands.program(map.get(phrase))
            || type == Type.PC && task.kind.matches("browser|files");
    }
    private static Router retry(String heard) {
        return new Router(Type.RETRY, heard, null);
    }
    static boolean programFragment(String heard, String alternative) {
        String s = PcAction.speech(heard + " " + alternative);
        return CLOSING.matcher(s).find() || OPENING.matcher(s).find()
            || s.contains("гравити") || s.contains("antigravity");
    }
    private static String title(String name, boolean repair) {
        if (name.matches("(?:(?:гугл|google) )?(?:анти ?гравити|гравити|antigravity|энти ?гравити)"))
            return "антигравити";
        if (name.matches("дис ?корд|discord|голосовой чат|раздор")) return "дискорд";
        if (name.matches("телеграмм?|telegram")) return "телеграм";
        if (name.matches("стим|steam")) return "стим";
        if (name.equals("файлы")) return "проводник";
        if (name.matches("калькулятор|блокнот|браузер|проводник")) return name;
        if (repair) {
            if (name.matches("(?:гугл )?(?:антик|анди|анде|энди|инте|индии|ленте|антей|ти|тенты) гравити"))
                return "антигравити";
            if (name.equals("файла")) return "проводник";
            if (name.matches("с тим|с тем|стив|тим")) return "стим";
            if (name.matches("диска рт|дис канд|диск корт|диск орт|ди из корт")) return "дискорд";
        }
        return null;
    }
    // A noisy program name can be repaired only with agreement on both the action and the target.
    // Never let edit distance turn "закрой" into "открой" or hand an unclear close request to the cloud.
    private static Router program(String s, String heard, String restricted, Map<String, Integer> map,
                                  Map<String, String> catalog) {
        String alt = PcAction.speech(restricted.replace("+", " плюс "));
        // Vosk can merge the spoken suffix «на пэ ка». Both decoders must agree
        // on the entire preceding command. Never trim arbitrary trailing words.
        if (!restricted.contains("[unk]") && alt.matches(".+ на (?:пэ ка|пк)")
            && s.matches(".+ (?:на(?: пока)?|навыка)")
            && s.replaceFirst(" (?:на(?: пока)?|навыка)$", "").equals(alt.replaceFirst(" на (?:пэ ка|пк)$", "")))
            s = alt;
        Matcher full = PROGRAM.matcher(s), narrow = PROGRAM.matcher(alt);
        boolean parsed = full.matches(), second = narrow.matches();
        boolean close = CLOSING.matcher(s).find(), altClose = CLOSING.matcher(alt).find();
        boolean fragment = s.matches("(?:(?:крой|крои|крою|кроет|кроете) )?(?:анти ?|энди |анди )?гравити"
            + "|(?:все |пожалуйста )?кроме .+|antigravity");
        Router retry = new Router(Type.RETRY, s, null);
        if (fragment || close && (OPENING.matcher(s).find() || OPENING.matcher(alt).find()
                || s.contains("кроме") || PcAction.compound(s) || Commands.cancel(s)))
            return retry;
        if (!parsed && !close) {
            // A clipped verb may leave a bare application name. Do not let another
            // local shortcut (including the browser or Explorer) execute it.
            if ((altClose || alt.contains("кроме") || alt.endsWith("гравити") || Commands.cancel(alt))
                && (OPENING.matcher(s).find() || title(s, false) != null || s.endsWith("гравити"))
                && !s.matches("(?:что|как|почему|расскажи|объясни|зачем|поищи|найди) .*")) return retry;
            return null;
        }
        if (!parsed || !close && altClose) return retry;
        String name = title(full.group(2), false);
        if (Commands.cancel(alt) || alt.contains("кроме") || heard.contains("[unk]") || Commands.cancel(s))
            return retry;
        String other = second && !restricted.contains("[unk]") ? title(narrow.group(2), false) : null;
        if (name != null && other != null && !name.equals(other)) return retry;
        String spoken = full.group(2);
        boolean uncertainVerb = full.group(1).matches("закроете|закрою");
        // A constrained decoder can turn an unknown word into a familiar app name.
        // Never execute its guess without agreement or a separate confirmation.
        AppNames.Match alternative = second && !restricted.contains("[unk]")
            ? AppNames.find(narrow.group(2), catalog) : null;
        if (name != null && other == null && alternative != null && alternative.id != null) return retry;
        String exact = Commands.norm(heard);
        if (map.containsKey(exact) && !Commands.cancel(s) && PcAction.speech(exact).equals(s)) {
            int action = map.get(exact);
            if (close && action != Commands.CLOSE || !close && action == Commands.CLOSE) return retry;
            return new Router(Type.LOCAL, exact, null);
        }
        if (name == null && !uncertainVerb && catalog != null && title(spoken, true) == null) {
            // «и» may be drive E or part of a folder name or YouTube query.
            if (!close && PcAction.match(heard) != null) return null;
            if (PcAction.compound(s) || PcAction.compound(alt) || s.contains("кроме")
                || EXTRA_TARGET.matcher(spoken).find()
                || spoken.matches("программу|приложение|окно|все|что то|что нибудь")) return retry;
            AppNames.Match match = AppNames.find(spoken, catalog);
            // Preserve configured aliases, power controls and free-form media requests.
            if (!close && (Commands.match(heard, map.keySet()) != null && PcAction.speech(exact).equals(s)
                    || match.id == null && !match.ambiguous
                    && spoken.matches(".*\\b(?:ютубе?|ютьюбе?|youtube|видео|диск|сайт|ссылку|папку)\\b.*")))
                return null;
            if (match.ambiguous || alternative != null && alternative.ambiguous
                || other != null && (match.id != null || close)) return retry;
            // Don't silently drop a second target or an unavailable version heard
            // only by the constrained decoder, even if the first title is exact.
            if (second && (EXTRA_TARGET.matcher(narrow.group(2)).find() || PcAction.match(alt) != null
                || alternative != null && alternative.id == null && !spoken.equals(narrow.group(2))
                    && AppNames.numbered(narrow.group(2)))) return retry;
            if (alternative != null && alternative.id != null && !alternative.id.equals(match.id)) {
                if (match.id == null && !alternative.approximate && other == null
                    && full.group(1).equals(narrow.group(1))
                    && SpeechMatch.nearTitle(spoken, narrow.group(2)))
                    return new Router(narrow.group(2), close, alternative, true);
                return retry;
            }
            if (match.id == null && full.group(1).equals("включи")) return null;
            // Empty ID means a lookup against a fresh LIST, never an executable path.
            return new Router(spoken, close, match, false);
        }
        if (name == null || uncertainVerb) {
            name = title(full.group(2), true);
            if (name == null || !name.equals(other))
                return close || name != null ? retry : null;
        }
        String key = close ? "закрой " + name : "открой " + (name.equals("дискорд") ? "голосовой чат" : name);
        Integer action = map.get(key);
        if (action == null || action != (close ? Commands.CLOSE : Commands.OPEN)) return retry;
        return new Router(Type.LOCAL, key, null);
    }
    static Router resolve(String heard, String restricted, Map<String, Integer> map) {
        return resolve(heard, restricted, map, false);
    }
    static Router resolve(String heard, String restricted, Map<String, Integer> map, boolean clipped) {
        return resolve(heard, restricted, map, clipped, null);
    }
    static Router resolve(String heard, String restricted, Map<String, Integer> map, boolean clipped,
                          Map<String, String> catalog) {
        Router route = classify(heard, restricted, map, catalog);
        if (route.type == Type.FREE && (clipped && programFragment(heard, restricted)
                || PcAction.speech(restricted).matches("(?:все )?кроме (?:анти ?)?гравити")))
            return retry(heard);
        // Also guard shortcuts such as "браузер" and custom phrases without an explicit verb.
        if (route.opensOrCloses(map)) {
            String alt = PcAction.speech(restricted);
            boolean closing = route.type == Type.APP ? route.action == Commands.CLOSE
                : route.type == Type.LOCAL && map.get(route.phrase) == Commands.CLOSE;
            Pattern opposite = closing ? OPENING : CLOSING;
            if (clipped || PcAction.end(alt) || Commands.cancel(alt) || alt.contains("кроме") || opposite.matcher(alt).find()
                || opposite.matcher(PcAction.speech(heard)).find()) return retry(heard);
        }
        return route;
    }
    private static Router classify(String heard, String restricted, Map<String, Integer> map,
                                   Map<String, String> catalog) {
        String s = PcAction.speech(heard.replace("+", " плюс "));
        if (PcAction.end(s) || PcAction.negatedAction(s)
            || s.matches("хватит|отмен[аие] выключени[ея]|не подтверждаю|ничего не надо|спасибо хватит|я не "
                         + "хочу (?:ничего )?(?:открывать|запускать|включать|выключать)")
            || (heard.isEmpty() && PcAction.end(restricted)))
            return new Router(Type.END, "", null);
        if (s.isEmpty() || s.equals("подтверждаю"))
            return new Router(Type.RETRY, "", null);
        Router program = program(s, heard, restricted, map, catalog);
        if (program != null) return program;
        String phrase = Commands.match(heard, map.keySet());
        // A pre-existing custom “связь” must never run in response to a new alias.
        if ("связь".equals(phrase) && map.get(phrase) != Commands.CHECK_PC && !s.equals(phrase))
            return new Router(Type.RETRY, s, null);
        if (phrase != null)
            return new Router(Type.LOCAL, phrase, null);
        PcAction task = PcAction.match(heard);
        if (task != null)
            return new Router(Type.PC, s, task);
        if (!restricted.contains("[unk]") && !Commands.cancel(s) && !PcAction.compound(s)) {
            String guess = Commands.match(restricted, map.keySet());
            String corrected = s.replaceFirst("^но ", "ну ")
                                   .replaceFirst("^включи и компы$", "включи комп")
                                   .replaceFirst("компы$", "комп")
                                   .replaceFirst(" ком в там$", " комп там");
            if (guess != null) {
                int action = map.get(guess);
                if (Commands.program(action)) return new Router(Type.RETRY, s, null);
                if ("связь".equals(guess) && action != Commands.CHECK_PC)
                    return new Router(Type.RETRY, s, null);
                // Free Vosk sometimes merges “с ПК”. Correct only when both decoders agree on the rest.
                if (action == Commands.CHECK_PC && "связь".equals(guess)) {
                    String full = s.replaceFirst(" (?:стыка|вспышка|с пайка)$", " с пк")
                                   .replaceFirst("^пока на связи$", "пк на связи");
                    if (full.equals(restricted.replace("пэ ка", "пк")))
                        return new Router(Type.LOCAL, guess, null);
                }
                boolean power = action == 0 || action == 3 || action == 4 || action == 8;
                if ((!corrected.equals(s) && guess.equals(Commands.match(corrected, map.keySet())))
                    || (!power && SpeechMatch.similar(heard, restricted)))
                    return new Router(Type.LOCAL, guess, null);
            }
            PcAction fallback = PcAction.match(restricted);
            if (fallback != null
                && !fallback.kind.matches("browser|files")
                && (SpeechMatch.similar(heard, restricted)
                    || fallback.kind.equals("drive") && s.matches("(?:открой )?(?:локальный )?диск(?:ов)?")
                        && restricted.matches("(?:открой )?(?:локальный )?диск (?:си|дэ|де|ди|эф|цэ|ф)")))
                return new Router(Type.PC, restricted, fallback);
        }
        if (s.matches("(?:открой )?(?:локальный )?диск(?:ов)?") || s.equals("джарвис"))
            return new Router(Type.RETRY, s, null);
        // Vosk can split an entire verb into unrelated words. A catalog command
        // heard only by the second decoder can request a repeat, never execution.
        if (catalog != null && !restricted.contains("[unk]")
            && !s.matches("(?:что|как|почему|зачем|кто|где|когда|расскажи|объясни|поищи|найди) .*")) {
            Matcher candidate = PROGRAM.matcher(PcAction.speech(restricted));
            if (candidate.matches()) {
                AppNames.Match match = AppNames.find(candidate.group(2), catalog);
                if (match.id != null || match.ambiguous) return retry(heard);
            }
        }
        return new Router(Type.FREE, heard, null);
    }
}
