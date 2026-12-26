package android.service.quicksettings;
// Signatures only, for compiling against the Android 6 SDK. The phone supplies the real class (Android 7+).
public final class Tile {
    public static final int STATE_INACTIVE = 1;
    Tile() {}
    public void setState(int s) {}
    public void setSubtitle(CharSequence s) {} // Android 10+
    public void updateTile() {}
}
