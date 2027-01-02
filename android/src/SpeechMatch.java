package local.jarvis.app;

import java.util.regex.Pattern;

/** Only use the restricted recognizer to correct short, similar phrases. */
final class SpeechMatch {
    // If recording began in the middle of speech, even two matching decoders may
    // mistake "закрой" for "открой", or miss "не" before a confirmation.
    static final class Onset {
        private long first, quietest = Long.MAX_VALUE, loudest;
        private int samples;
        void add(short[] audio, int length, long energy) {
            // Compare the first 20 ms at 16 kHz with the noise floor and peak of this utterance.
            int n = Math.min(length, 320 - samples);
            for (int i = 0; i < n; i++) first += (long)audio[i] * audio[i];
            samples += n;
            if (length >= 320) {
                long mean = energy / length;
                quietest = Math.min(quietest, mean);
                loudest = Math.max(loudest, mean);
            }
        }
        boolean clipped() {
            if (samples < 320 || quietest == Long.MAX_VALUE) return false;
            long start = first / 320;
            return start > 120 * 120 && start > 9 * quietest && start * 400 > loudest;
        }
    }

    private static final Pattern TITLE = Pattern.compile("[а-яё ]{6,80}");
    private static final Pattern RESERVED = Pattern.compile(
        "(?:^| )(?:и|или|затем|потом|кроме|всё|все|на|отбой|подтверждаю|точка|плюс|минус|"
        + "ноль|один|два|три|четыре|пять|шесть|семь|восемь|девять)(?: |$)");
    private static final Pattern VOWELS = Pattern.compile("[аеёиоуыэюя]");

    // Speech recognition can split a brand into familiar words, e.g. «с пути фай»
    // and «спо ти фай». A near match is only a candidate for a spoken confirmation.
    static boolean nearTitle(String spoken, String alternative) {
        if (spoken == null || alternative == null || !TITLE.matcher(spoken).matches()
            || !TITLE.matcher(alternative).matches() || Commands.cancel(spoken) || Commands.cancel(alternative)
            || RESERVED.matcher(spoken).find() || RESERVED.matcher(alternative).find()) return false;
        String a = spoken.replace(" ", ""), b = alternative.replace(" ", "");
        if (Math.min(a.length(), b.length()) < 6 || Math.abs(a.length() - b.length()) > 2
            || a.startsWith(b) || b.startsWith(a)) return false;
        // Preserve every consonant. In particular, do not repair «бендер» to «блендер».
        String consonants = VOWELS.matcher(a).replaceAll("");
        return consonants.length() >= 3 && consonants.equals(VOWELS.matcher(b).replaceAll(""))
            && within(a, b, 2);
    }

    static boolean similar(String heard, String guess) {
        String a = PcAction.speech(heard), b = PcAction.speech(guess);
        if (a.isEmpty() || b.isEmpty() || Commands.cancel(a) || a.length() > 80 || b.length() > 80
            || Math.abs(a.length() - b.length()) > 2 || a.split(" ").length != b.split(" ").length)
            return false;
        if (a.equals(b))
            return true;
        int limit = Math.min(2, Math.min(a.length(), b.length()) / 5);
        if (limit == 0)
            return false;
        return within(a, b, limit);
    }

    private static boolean within(String a, String b, int limit) {
        int[] dist = new int[b.length() + 1];
        for (int j = 0; j < dist.length; j++) dist[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int previous = dist[0];
            dist[0] = i;
            for (int j = 1; j < dist.length; j++) {
                int old = dist[j];
                dist[j] = Math.min(
                    previous + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1), Math.min(old, dist[j - 1]) + 1);
                previous = old;
            }
        }
        return dist[b.length()] <= limit;
    }
}
