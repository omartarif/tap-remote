package android.graphics;
public class BitmapFactory { public static Bitmap decodeByteArray(byte[] b, int o, int n) { try { java.awt.image.BufferedImage i = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(b, o, n)); return i == null ? null : new Bitmap(i); } catch (java.io.IOException e) { return null; } } }
