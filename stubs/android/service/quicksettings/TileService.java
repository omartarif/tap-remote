package android.service.quicksettings;
// Signatures only, for compiling against the Android 6 SDK. The phone supplies the real class (Android 7+).
public class TileService extends android.app.Service {
    public void onTileAdded() {}
    public void onTileRemoved() {}
    public void onStartListening() {}
    public void onClick() {}
    public final Tile getQsTile() { return null; }
    public final void startActivityAndCollapse(android.content.Intent i) {}
    public final void startActivityAndCollapse(android.app.PendingIntent i) {} // Android 14+
    @Override public android.os.IBinder onBind(android.content.Intent i) { return null; }
}
