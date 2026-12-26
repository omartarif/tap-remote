package android.graphics;
public class Color {
    public static int parseColor(String s) { return 0xFF000000 | Integer.parseInt(s.substring(1), 16); }
    public static int red(int c) { return c >> 16 & 255; } public static int green(int c) { return c >> 8 & 255; } public static int blue(int c) { return c & 255; }
}
