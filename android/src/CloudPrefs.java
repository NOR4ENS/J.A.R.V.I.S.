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
    String load() throws Exception {
        String value = data.getString(SEALED, null);
        if (value == null)
            return "";
        String[] fields = value.split("[.]", -1);
        if (fields.length != 2)
            throw new GeneralSecurityException("Invalid credential");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(ALIAS, false),
            new GCMParameterSpec(128, Base64.getDecoder().decode(fields[0])));
        return new String(cipher.doFinal(Base64.getDecoder().decode(fields[1])), StandardCharsets.UTF_8);
    }
    void save(String value) throws Exception {
        if (!Brain.validKey(value))
            throw new IllegalArgumentException("Invalid API key");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key(ALIAS, true));
        Base64.Encoder enc = Base64.getEncoder();
        String fields = enc.encodeToString(cipher.getIV()) + "."
            + enc.encodeToString(cipher.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        if (!data.edit().putString(SEALED, fields).commit())
            throw new GeneralSecurityException("Could not save credential");
    }
    void clear() throws Exception {
        if (!data.edit().remove(SEALED).commit())
            throw new GeneralSecurityException("Could not remove credential");
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(ALIAS))
            store.deleteEntry(ALIAS);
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
