package android.content;

import java.util.HashMap;
import java.util.Map;

public final class SharedPreferences {
    private final Map<String,Object> data = new HashMap<>();
    synchronized SharedPreferences snapshot() {
        SharedPreferences restored = new SharedPreferences();
        // Only committed strings and booleans survive, never an open Editor.
        restored.data.putAll(data);
        return restored;
    }
    public synchronized String getString(String key, String missing) {
        return (String)data.getOrDefault(key, missing);
    }
    public synchronized boolean getBoolean(String key, boolean missing) {
        return (Boolean)data.getOrDefault(key, missing);
    }
    public synchronized boolean contains(String key) { return data.containsKey(key); }
    public synchronized Map<String,?> getAll() { return new HashMap<>(data); }
    public Editor edit() { return new Editor(); }
    public final class Editor {
        private final Map<String,Object> changes = new HashMap<>();
        private boolean clear;
        public Editor putString(String key, String value) { changes.put(key, value); return this; }
        public Editor putBoolean(String key, boolean value) { changes.put(key, value); return this; }
        public Editor remove(String key) { return putString(key, null); }
        public Editor clear() { clear = true; return this; }
        public boolean commit() {
            synchronized (SharedPreferences.this) {
                if (clear) data.clear();
                changes.forEach((k,v) -> {
                    if (v == null) data.remove(k);
                    else data.put(k, v);
                });
            }
            return true;
        }
        public void apply() { commit(); }
    }
}
