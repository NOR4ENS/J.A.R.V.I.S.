package local.jarvis.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.HttpsURLConnection;

/** One check per process at a time. The worker never holds an Activity or a view. */
final class Updates {
    static final String SITE = "https://nor4ens.github.io/J.A.R.V.I.S./";
    private static final String FEED = SITE + "version.txt";
    private static final String PART = "(?:0|[1-9][0-9]{0,3})";
    private static Updates shared;
    private final SharedPreferences prefs;
    private final Callable<String> fetch;
    private final Set<Runnable> listeners = new HashSet<>();
    final String installed;
    private String latest;
    private boolean checking;

    // Called from the main thread, including when Android recreates the activity.
    static Updates get(Context context) {
        if (shared == null) {
            String version = null;
            try {
                version = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
            } catch (PackageManager.NameNotFoundException ignored) { }
            shared = new Updates(context.getApplicationContext().getSharedPreferences("updates", 0),
                version, () -> read((HttpsURLConnection)new URL(FEED).openConnection()));
        }
        return shared;
    }

    Updates(SharedPreferences prefs, String installed, Callable<String> fetch) {
        this.prefs = prefs;
        this.installed = installed;
        this.fetch = fetch;
        latest = prefs.getString("version", "");
    }

    static String read(HttpsURLConnection connection) throws IOException {
        try {
            if (!FEED.equals(connection.getURL().toExternalForm())) throw new IOException();
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            connection.setRequestProperty("Accept", "text/plain");
            connection.setRequestProperty("User-Agent", "JARVIS");
            if (connection.getResponseCode() != 200) throw new IOException();
            String s = new String(Brain.read(connection.getInputStream(), 32), StandardCharsets.US_ASCII);
            if (s.endsWith("\n")) s = s.substring(0, s.length() - 1);
            if (number(s) < 0) throw new IOException();
            return s;
        } finally {
            connection.disconnect();
        }
    }

    static long number(String version) {
        if (version == null || !version.matches(PART + "\\." + PART + "\\." + PART)) return -1;
        long value = 0;
        for (String part : version.split("\\.")) value = value * 10000 + Integer.parseInt(part);
        return value;
    }

    boolean automatic() { return prefs.getBoolean("automatic", true); }
    boolean checking() { return checking; }
    boolean supported() { return number(installed) >= 0; }
    String available() { return supported() && number(latest) > number(installed) ? latest : ""; }
    boolean failed() { return prefs.getBoolean("failed", false); }
    boolean checked() { return number(latest) >= 0; }

    void automatic(boolean enabled) {
        prefs.edit().putBoolean("automatic", enabled).apply();
        if (enabled) check(false);
    }

    void subscribe(Runnable listener) {
        listeners.add(listener);
        listener.run();
        check(false);
    }

    void unsubscribe(Runnable listener) { listeners.remove(listener); }

    private void changed() {
        for (Runnable listener : listeners) listener.run();
    }

    static boolean due(long now, long last) {
        return last <= 0 || now < last || now - last >= TimeUnit.DAYS.toMillis(1);
    }

    void check(boolean manual) {
        long now = System.currentTimeMillis();
        if (!supported() || checking || (!manual && (!automatic() || !due(now, prefs.getLong("attempt", 0))))) return;
        checking = true;
        // Throttle failed checks too, even across restarts.
        prefs.edit().putLong("attempt", now).apply();
        changed();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            String result;
            try {
                result = fetch.call();
            } catch (Exception e) {
                result = null;
            }
            final String version = result;
            main.post(() -> {
                checking = false;
                boolean valid = number(version) >= 0;
                SharedPreferences.Editor edit = prefs.edit().putBoolean("failed", !valid);
                if (valid) {
                    latest = version;
                    edit.putString("version", latest);
                }
                edit.apply();
                changed();
            });
        }, "JarvisUpdates").start();
    }
}
