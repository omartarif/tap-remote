package android.content.pm;
// Signatures only, for compiling against the Android 6 SDK. The phone supplies the real class (Android 8+).
public class ShortcutManager {
    ShortcutManager() {}
    public boolean setDynamicShortcuts(java.util.List<ShortcutInfo> l) { return false; }
    public boolean updateShortcuts(java.util.List<ShortcutInfo> l) { return false; }
    public int getMaxShortcutCountPerActivity() { return 0; }
    public boolean isRequestPinShortcutSupported() { return false; }
    public boolean requestPinShortcut(ShortcutInfo s, android.content.IntentSender r) { return false; }
}
