package android.content;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class Context {
    public static final int MODE_PRIVATE = 0;
    private final Map<String,SharedPreferences> files = new ConcurrentHashMap<>();
    public Context restart() {
        Context restored = new Context();
        files.forEach((name, prefs) -> restored.files.put(name, prefs.snapshot()));
        return restored;
    }
    public Context getApplicationContext() {
        return this;
    }
    public SharedPreferences getSharedPreferences(String name, int permissions) {
        if (permissions != MODE_PRIVATE) throw new AssertionError("wrong permissions");
        return files.computeIfAbsent(name, n -> new SharedPreferences());
    }
}
