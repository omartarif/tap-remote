package app.tapremote;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;

/** Draws app buttons as pictures for the home screen, where the app's own page cannot be used. */
final class KeyArt {
    private KeyArt() {}

    /** A wide key with the app's name, for the widget. */
    static Bitmap key(Apps.App a, int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(a.color);
        c.drawRoundRect(new RectF(0, 0, w, h), h * 0.26f, h * 0.26f, p);
        p.setColor(a.ink());
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextAlign(Paint.Align.CENTER);
        // One line if it fits at a readable size, otherwise one line per word.
        String[] lines = {a.name};
        p.setTextSize(h * 0.27f);
        if (p.measureText(a.name) > w * 0.86f && a.name.indexOf(' ') > 0) lines = a.name.split(" ", 2);
        for (String l : lines) while (p.measureText(l) > w * 0.86f && p.getTextSize() > 8) p.setTextSize(p.getTextSize() - 1);
        float step = p.getTextSize() * 1.15f, mid = (p.descent() + p.ascent()) / 2;
        for (int i = 0; i < lines.length; i++) c.drawText(lines[i], w / 2f, h / 2f - mid + step * (i - (lines.length - 1) / 2f), p);
        return b;
    }

    /** A home-screen icon: the app's color with the first letters of its name. */
    static Icon icon(Apps.App a) {
        int s = 324; // Launchers crop to the middle two thirds.
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(a.color);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(a.ink());
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextAlign(Paint.Align.CENTER);
        String t = a.name.length() > 2 ? a.name.substring(0, 2) : a.name;
        p.setTextSize(s * 0.34f);
        c.drawText(t, s / 2f, s / 2f - (p.descent() + p.ascent()) / 2, p);
        try {
            return (Icon) Icon.class.getMethod("createWithAdaptiveBitmap", Bitmap.class).invoke(null, b);
        } catch (Exception olderPhone) {
            return Icon.createWithBitmap(b);
        }
    }
}
