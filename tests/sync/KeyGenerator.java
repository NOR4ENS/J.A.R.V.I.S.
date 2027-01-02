package fixture;

import javax.crypto.SecretKey;
import android.security.keystore.KeyGenParameterSpec;

public final class KeyGenerator {
    private final javax.crypto.KeyGenerator generator;
    private String alias;
    private KeyGenerator(String algorithm) throws Exception {
        generator = javax.crypto.KeyGenerator.getInstance(algorithm);
    }
    public static KeyGenerator getInstance(String algorithm, String provider) throws Exception {
        if (!"AndroidKeyStore".equals(provider)) throw new AssertionError("Unexpected provider");
        return new KeyGenerator(algorithm);
    }
    public void init(KeyGenParameterSpec spec) {
        alias = spec.getAlias();
        generator.init(spec.getSize());
    }
    public SecretKey generateKey() {
        SecretKey key = generator.generateKey();
        KeyStore.keys.put(alias,key);
        return key;
    }
}
