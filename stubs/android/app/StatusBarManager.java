package android.app;
// Signatures only, for compiling against the Android 6 SDK. The phone supplies the real class (Android 13+).
public class StatusBarManager {
    StatusBarManager() {}
    public void requestAddTileService(android.content.ComponentName tile, CharSequence label, android.graphics.drawable.Icon icon,
            java.util.concurrent.Executor on, java.util.function.Consumer<Integer> result) {}
}
