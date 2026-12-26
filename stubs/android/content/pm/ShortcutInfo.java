package android.content.pm;
// Signatures only, for compiling against the Android 6 SDK. The phone supplies the real class (Android 8+).
public final class ShortcutInfo {
    ShortcutInfo() {}
    public static class Builder {
        public Builder(android.content.Context c, String id) {}
        public Builder setShortLabel(CharSequence s) { return this; }
        public Builder setLongLabel(CharSequence s) { return this; }
        public Builder setIcon(android.graphics.drawable.Icon i) { return this; }
        public Builder setIntent(android.content.Intent i) { return this; }
        public Builder setRank(int r) { return this; }
        public ShortcutInfo build() { return null; }
    }
}
