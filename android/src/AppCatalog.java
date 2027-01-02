package local.jarvis.app;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/** Warm the local speech vocabulary even when the user never opens the programs screen. */
final class AppCatalog {
    private static boolean busy;
    private static long nextRefresh;
    private static String previousPairing = "";

    // Called on the main thread by the activity and microphone service. Each action
    // still resolves its target against a fresh, authenticated LIST response.
    static void refresh(SharedPreferences prefs) {
        String ip = prefs.getString("ip", ""), token = prefs.getString("deviceToken", "");
        if (ip.isEmpty() || token.isEmpty() || busy) return;
        long now = SystemClock.elapsedRealtime();
        if (now < nextRefresh && previousPairing.equals(token)) return;
        busy = true;
        previousPairing = token;
        nextRefresh = now + 25000;
        new Thread(() -> {
            try {
                String key = CloudPrefs.device(prefs);
                if (key.length() == 64)
                    remember(prefs, ip, token, Link.request(ip, key, "LIST"));
            } catch (Exception ignored) {
                // A sleeping PC must not erase previously learned pronunciations.
            } finally {
                new Handler(Looper.getMainLooper()).post(() -> busy = false);
            }
        }, "JarvisCatalog").start();
    }

    // Serialize writes with pairing and "forget PC" in Main. Never let a delayed
    // response restore the list of a computer that is no longer paired.
    static void remember(SharedPreferences prefs, String ip, String token, String data) {
        if (token.isEmpty() || ip.isEmpty() || data == null) return;
        Runnable save = () -> {
            if (token.equals(prefs.getString("deviceToken", "")) && ip.equals(prefs.getString("ip", ""))
                && !data.equals(prefs.getString("catalog", "")))
                prefs.edit().putString("catalog", data).apply();
        };
        if (Looper.myLooper() == Looper.getMainLooper()) save.run();
        else new Handler(Looper.getMainLooper()).post(save);
    }
}
