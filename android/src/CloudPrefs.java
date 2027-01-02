package local.jarvis.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.Arrays;
import org.json.JSONObject;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class CloudPrefs {
    static final String ENABLED = "brain/enabled", EFFORT = "brain/effort", SPEAK = "brain/speak";
    static final String FORMAT = "brain/format", URL = "brain/url", MODEL = "brain/model",
        AUTH = "brain/auth", EXACT = "brain/exact", SCOPE = "brain/scope";
    private static final String ALIAS = "Jarvis.Keyruo.v1", SEALED = "credential";
    private final SharedPreferences data;
    CloudPrefs(Context c) {
        data = c.getSharedPreferences("keyruo-private", Context.MODE_PRIVATE);
    }
    private static synchronized SecretKey key(String ALIAS, boolean create) throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(ALIAS))
            return (SecretKey) store.getKey(ALIAS, null);
        if (!create)
            throw new GeneralSecurityException("Missing key");
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec
                .Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return gen.generateKey();
    }
    boolean has() {
        return data.contains(SEALED);
    }

    // The old "jarvis" switch must never opt a user in to a newly configured provider.
    boolean enabled() {
        return data.getBoolean(ENABLED, false) && data.contains(FORMAT);
    }

    String effort() {
        return data.getString(EFFORT, "default");
    }

    Provider provider() throws Brain.Failure {
        synchronized (CloudPrefs.class) {
            if (!data.contains(FORMAT))
                return null;
            return Provider.create(data.getString(FORMAT, ""), data.getString(URL, ""),
                data.getString(MODEL, ""), data.getString(AUTH, Provider.AUTO), data.getBoolean(EXACT, false));
        }
    }

    boolean matches(Provider provider) {
        synchronized (CloudPrefs.class) {
            if (provider == null || Provider.NONE.equals(provider.auth) || !has())
                return false;
            // A pre-0.4.2 key has no scope. Only an explicitly re-entered old profile may use it.
            if (!data.contains(SCOPE))
                return !data.contains(FORMAT) && provider.scope.equals(Provider.defaults().scope);
            try {
                Provider saved = provider();
                return saved != null && saved.scope.equals(data.getString(SCOPE, ""))
                    && saved.credentialScope.equals(provider.credentialScope);
            } catch (Brain.Failure invalid) { return false; }
        }
    }

    String load(Provider provider) throws Exception {
        synchronized (CloudPrefs.class) {
            if (!matches(provider))
                return "";
            String[] fields = data.getString(SEALED, "").split("[.]", -1);
            if (fields.length != 2)
                throw new GeneralSecurityException("Invalid credential");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(ALIAS, false),
                new GCMParameterSpec(128, Base64.getDecoder().decode(fields[0])));
            if (data.contains(SCOPE))
                cipher.updateAAD(data.getString(SCOPE, "").getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(Base64.getDecoder().decode(fields[1])), StandardCharsets.UTF_8);
        }
    }

    private static String seal(Provider provider, String value) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key(ALIAS, true));
        cipher.updateAAD(provider.scope.getBytes(StandardCharsets.UTF_8));
        Base64.Encoder enc = Base64.getEncoder();
        return enc.encodeToString(cipher.getIV()) + "."
            + enc.encodeToString(cipher.doFinal(value.getBytes(StandardCharsets.UTF_8)));
    }

    private static final String STAMP = "change", REV = "pcRevision", BINDING = "pcBinding", DIRTY = "pending";
    String stamp() { return data.getString(STAMP, ""); }
    boolean syncing() { return data.contains(BINDING); }
    boolean pending() { return data.getBoolean(DIRTY, false); }
    String revision() { return data.getString(REV, ""); }
    String binding() { return data.getString(BINDING, ""); }
    void disconnect() {
        synchronized (CloudPrefs.class) {
            data.edit().remove(REV).remove(BINDING).remove(DIRTY).apply();
        }
    }
    private SharedPreferences.Editor edit() {
        return data.edit().putString(STAMP, UUID.randomUUID().toString().replace("-", ""))
            .putBoolean(DIRTY, syncing());
    }
    // Call under the profile lock. Android publishes edits to memory before
    // commit() reports disk failure. A later poll must not acknowledge that copy.
    private void commitProfile(SharedPreferences.Editor next) throws Brain.Failure {
        Map<String, ?> before = data.getAll();
        if (next.commit()) return;
        SharedPreferences.Editor restore = data.edit();
        for (String name : new String[] {STAMP, REV, BINDING, DIRTY, ENABLED, EFFORT,
                FORMAT, URL, MODEL, AUTH, EXACT, SEALED, SCOPE}) {
            Object value = before.get(name);
            if (value instanceof Boolean) restore.putBoolean(name, (Boolean)value);
            else if (value instanceof String) restore.putString(name, (String)value);
            else restore.remove(name);
        }
        // Even if storage is still full, restore the last good in-memory state.
        restore.commit();
        throw new Brain.Failure("Не удалось записать профиль на телефоне. Проверьте свободное место и повторите.");
    }
    void save(Provider provider, String input, boolean enabled, String effort) throws Exception {
        write(provider, input, enabled, effort, null, null);
    }
    private boolean unchanged(Provider target, String input, boolean active, String level) {
        if (target == null) return !data.contains(FORMAT) && !has();
        if (active != enabled() || !level.equals(effort())) return false;
        try {
            Provider saved = provider();
            // scope includes the effective auth header. Also preserve the user's auto/manual choice.
            if (saved == null || !saved.scope.equals(target.scope)
                || !saved.authSetting.equals(target.authSetting)) return false;
            if (!has()) return input.isEmpty();
            return input.isEmpty() ? matches(target) : input.equals(load(target));
        } catch (Exception unreadable) {
            // A replacement profile must still be able to repair an unreadable record.
            return false;
        }
    }
    private void write(Provider provider, String input, boolean enabled, String effort,
        String binding, String revision) throws Exception {
        // The dialog and the microphone service own separate CloudPrefs objects.
        // Commit the profile, activation flag and sealed credential in one transaction.
        synchronized (CloudPrefs.class) {
            SharedPreferences.Editor next = edit().putBoolean(ENABLED, enabled).putString(EFFORT, effort);
            if (binding != null) next.putString(BINDING, binding).putString(REV, revision).putBoolean(DIRTY, false);
            if (provider == null) {
                if (enabled || !input.isEmpty())
                    throw new Brain.Failure("Введите адрес API и модель.");
                next.remove(FORMAT).remove(URL).remove(MODEL).remove(AUTH).remove(EXACT);
            } else {
                next.putString(FORMAT, provider.format).putString(URL, provider.url)
                    .putString(MODEL, provider.model).putString(AUTH, provider.authSetting)
                    .putBoolean(EXACT, provider.exact);
            }
            String value = "";
            if (provider != null && !Provider.NONE.equals(provider.auth)) {
                value = binding == null && input.isEmpty() ? load(provider) : input;
                if ((enabled || !value.isEmpty()) && !Brain.validKey(value))
                    throw new Brain.Failure("Введите ключ для выбранного провайдера и модели.");
            }
            // Local speech options are saved separately. Keep the current stamp and any
            // pending edit when they are the only thing the user changed.
            if (binding == null && unchanged(provider, input, enabled, effort)) return;
            if (value.isEmpty())
                next.remove(SEALED).remove(SCOPE);
            else
                next.putString(SEALED, seal(provider, value)).putString(SCOPE, provider.scope);
            commitProfile(next);
        }
    }

    void clear() throws Exception {
        synchronized (CloudPrefs.class) {
            commitProfile(edit().remove(SEALED).remove(SCOPE).putBoolean(ENABLED, false));
            KeyStore store = KeyStore.getInstance("AndroidKeyStore");
            store.load(null);
            if (store.containsAlias(ALIAS))
                store.deleteEntry(ALIAS);
        }
    }

    JSONObject exportProfile() throws Exception {
        Provider p = provider();
        if (p == null) return null;
        return new JSONObject().put("format", p.format).put("auth", p.authSetting).put("url", p.url)
            .put("model", p.model).put("exact", p.exact).put("enabled", enabled())
            .put("effort", effort()).put("key", load(p));
    }
    void importProfile(JSONObject p, String binding, String revision) throws Exception {
        synchronized (CloudPrefs.class) {
            if (p == null) write(null, "", false, "default", binding, revision);
            else {
                Provider target = Provider.create(p.getString("format"), p.getString("url"),
                    p.getString("model"), p.getString("auth"), p.getBoolean("exact"));
                String level = p.getString("effort");
                if (!Arrays.asList(Brain.LEVELS).contains(level)) throw new GeneralSecurityException();
                write(target, p.getString("key"), p.getBoolean("enabled"), level, binding, revision);
            }
        }
    }
    void acknowledge(String binding, String revision) throws Exception {
        synchronized (CloudPrefs.class) {
            commitProfile(data.edit().putString(BINDING, binding).putString(REV, revision).putBoolean(DIRTY, false));
        }
    }

    private static final String DEVICE = "Jarvis.Device.v1";
    static String sealDevice(String value) throws Exception {
        if (!value.matches("[A-F0-9]{64}"))
            throw new GeneralSecurityException();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key(DEVICE, true));
        Base64.Encoder enc = Base64.getEncoder();
        return enc.encodeToString(cipher.getIV()) + "."
            + enc.encodeToString(cipher.doFinal(Link.bytes(value)));
    }
    static String device(SharedPreferences prefs) {
        try {
            String[] fields = prefs.getString("deviceToken", "").split("[.]", -1);
            if (fields.length != 2)
                return "";
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(DEVICE, false),
                new GCMParameterSpec(128, Base64.getDecoder().decode(fields[0])));
            String token =
                new String(cipher.doFinal(Base64.getDecoder().decode(fields[1])), StandardCharsets.US_ASCII);
            return token.matches("[A-F0-9]{64}") ? token : "";
        } catch (Exception e) {
            return "";
        }
    }
}
