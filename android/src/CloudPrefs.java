package local.jarvis.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.GeneralSecurityException;
import java.util.Base64;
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
            return provider.scope.equals(data.getString(SCOPE, ""));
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
                cipher.updateAAD(provider.scope.getBytes(StandardCharsets.UTF_8));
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

    void save(Provider provider, String input, boolean enabled, String effort) throws Exception {
        // The dialog and the microphone service own separate CloudPrefs objects.
        // Commit the profile, activation flag and sealed credential in one transaction.
        synchronized (CloudPrefs.class) {
            SharedPreferences.Editor next = data.edit().putBoolean(ENABLED, enabled).putString(EFFORT, effort);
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
                value = input.isEmpty() ? load(provider) : input;
                if ((enabled || !value.isEmpty()) && !Brain.validKey(value))
                    throw new Brain.Failure("Введите ключ для выбранного провайдера и модели.");
            }
            if (value.isEmpty())
                next.remove(SEALED).remove(SCOPE);
            else
                next.putString(SEALED, seal(provider, value)).putString(SCOPE, provider.scope);
            if (!next.commit())
                throw new GeneralSecurityException("Could not save provider");
        }
    }

    void clear() throws Exception {
        synchronized (CloudPrefs.class) {
            if (!data.edit().remove(SEALED).remove(SCOPE).putBoolean(ENABLED, false).commit())
                throw new GeneralSecurityException("Could not remove credential");
            KeyStore store = KeyStore.getInstance("AndroidKeyStore");
            store.load(null);
            if (store.containsAlias(ALIAS))
                store.deleteEntry(ALIAS);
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
