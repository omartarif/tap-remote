package android.graphics;
public class Bitmap { final java.awt.image.BufferedImage i; Bitmap(java.awt.image.BufferedImage i) { this.i = i; }
    public int getWidth() { return i.getWidth(); } public int getHeight() { return i.getHeight(); }
    public void getPixels(int[] p, int o, int s, int x, int y, int w, int h) { i.getRGB(x, y, w, h, p, o, s); } }
