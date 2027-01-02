package android.security.keystore;

public final class KeyGenParameterSpec {
    private final String alias;
    private int size;
    private KeyGenParameterSpec(String alias) { this.alias = alias; }
    public static final class Builder {
        private final KeyGenParameterSpec spec;
        public Builder(String alias, int purposes) {
            if (purposes != 3) throw new AssertionError("Unexpected purpose");
            spec = new KeyGenParameterSpec(alias);
        }
        public Builder setBlockModes(String mode) {
            if (!"GCM".equals(mode)) throw new AssertionError("Unexpected mode");
            return this;
        }
        public Builder setEncryptionPaddings(String padding) {
            if (!"NoPadding".equals(padding)) throw new AssertionError("Unexpected padding");
            return this;
        }
        public Builder setKeySize(int bits) { spec.size = bits; return this; }
        public KeyGenParameterSpec build() { return spec; }
    }
    public String getAlias() { return alias; }
    public int getSize() { return size; }
}
