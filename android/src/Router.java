package local.jarvis.app;

import java.util.Map;

/** The exact local vocabulary wins over free recognition. A second decoder can repair limited homophones. */
final class Router {
    enum Type { END, RETRY, LOCAL, PC, FREE }
    final Type type;
    final String phrase;
    final PcAction task;
    private Router(Type type, String phrase, PcAction task) {
        this.type = type;
        this.phrase = phrase;
        this.task = task;
    }
    static Router resolve(String heard, String restricted, Map<String, Integer> map) {
        String s = PcAction.speech(heard);
        if (PcAction.end(s) || PcAction.negatedAction(s)
            || s.matches("хватит|отмен[аие] выключени[ея]|не подтверждаю|ничего не надо|спасибо хватит|я не "
                         + "хочу (?:ничего )?(?:открывать|запускать|включать|выключать)")
            || (heard.isEmpty() && PcAction.end(restricted)))
            return new Router(Type.END, "", null);
        if (s.isEmpty() || s.equals("подтверждаю"))
            return new Router(Type.RETRY, "", null);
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
                                   .replaceFirst(" ком в там$", " комп там")
                                   .replaceFirst("^(открой|запусти) с тем( |$)", "$1 стим$2");
            if (guess != null) {
                int action = map.get(guess);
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
                && (SpeechMatch.similar(heard, restricted)
                    || fallback.kind.equals("drive") && s.matches("(?:открой )?(?:локальный )?диск(?:ов)?")
                        && restricted.matches("(?:открой )?(?:локальный )?диск (?:си|дэ|де|ди|эф|цэ|ф)")))
                return new Router(Type.PC, restricted, fallback);
        }
        if (s.matches("(?:открой )?(?:локальный )?диск(?:ов)?") || s.equals("джарвис"))
            return new Router(Type.RETRY, s, null);
        return new Router(Type.FREE, heard, null);
    }
}
