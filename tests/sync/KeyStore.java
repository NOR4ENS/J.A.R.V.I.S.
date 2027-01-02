package fixture;

import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.SecretKey;
import java.util.concurrent.atomic.AtomicInteger;

public final class KeyStore {
    static final ConcurrentHashMap<String, SecretKey> keys = new ConcurrentHashMap<>();
    public static final AtomicInteger reads = new AtomicInteger();
    public static KeyStore getInstance(String name) {
        if (!"AndroidKeyStore".equals(name)) throw new AssertionError("Unexpected keystore");
        return new KeyStore();
    }
    public void load(Object input) {}
    public boolean containsAlias(String alias) { return keys.containsKey(alias); }
    public SecretKey getKey(String alias, Object password) {
        reads.incrementAndGet();
        return keys.get(alias);
    }
    public void deleteEntry(String alias) { keys.remove(alias); }
}
