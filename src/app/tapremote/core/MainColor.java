package app.tapremote.core;

/** Picks the color a person would name when looking at an app's icon, made suitable for a button. */
public final class MainColor {
    private static final int HUES = 24;
    public static final int DARK_INK = 0xFF161B26, LIGHT_INK = 0xFFFFFFFF;

    private MainColor() {}

    /** The main color of some ARGB pixels, or 0 if there is nothing to see. */
    public static int of(int[] pixels) {
        double[] weight = new double[HUES], blend = new double[HUES], r = new double[HUES], g = new double[HUES], b = new double[HUES];
        double colorful = 0, seen = 0;
        double[] greyWeight = new double[3], grey = new double[3];
        for (int p : pixels) {
            if ((p >>> 24) < 128) continue;
            seen++;
            int pr = p >> 16 & 255, pg = p >> 8 & 255, pb = p & 255;
            int max = Math.max(pr, Math.max(pg, pb)), min = Math.min(pr, Math.min(pg, pb));
            double chroma = (max - min) / 255.0;
            if (chroma < 0.16) {
                int k = max < 85 ? 0 : max < 170 ? 1 : 2;
                greyWeight[k]++;
                grey[k] += (pr + pg + pb) / 3.0;
                continue;
            }
            double hue = max == pr ? (pg - pb) / (double) (max - min) + 6 : max == pg ? (pb - pr) / (double) (max - min) + 2 : (pr - pg) / (double) (max - min) + 4;
            int h = (int) (hue / 6 * HUES) % HUES;
            // Area and vividness decide which hue wins. Within it vivid pixels count far more, so that a dark
            // background of the same hue does not dull the result.
            double w = chroma * chroma * chroma;
            weight[h] += chroma * chroma;
            blend[h] += w;
            r[h] += pr * w;
            g[h] += pg * w;
            b[h] += pb * w;
            colorful++;
        }
        if (seen == 0) return 0;
        // A black or white background does not count as long as something colorful sits on it.
        if (colorful >= seen * 0.05) {
            int best = 0;
            double most = -1;
            for (int h = 0; h < HUES; h++) {
                double w = weight[(h + HUES - 1) % HUES] + weight[h] + weight[(h + 1) % HUES];
                if (w > most) {
                    most = w;
                    best = h;
                }
            }
            double w = 0, sr = 0, sg = 0, sb = 0;
            for (int d = -1; d <= 1; d++) {
                int h = (best + d + HUES) % HUES;
                w += blend[h];
                sr += r[h];
                sg += g[h];
                sb += b[h];
            }
            return usable(rgb(sr / w, sg / w, sb / w));
        }
        int k = greyWeight[0] >= greyWeight[1] && greyWeight[0] >= greyWeight[2] ? 0 : greyWeight[1] >= greyWeight[2] ? 1 : 2;
        double v = greyWeight[k] > 0 ? grey[k] / greyWeight[k] : 60;
        return usable(rgb(v, v, v));
    }

    /** Lightens colors that would disappear against the dark remote. */
    static int usable(int c) {
        double r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        for (int i = 0; i < 40 && light(rgb(r, g, b)) < 0.055; i++) {
            r += (255 - r) * 0.04 + r * 0.04;
            g += (255 - g) * 0.04 + g * 0.04;
            b += (255 - b) * 0.04 + b * 0.04;
        }
        return rgb(r, g, b);
    }

    /** White or near-black, whichever reads better on this color. */
    public static int ink(int c) {
        double l = light(c);
        return 1.05 / (l + 0.05) >= (l + 0.05) / (light(DARK_INK) + 0.05) ? LIGHT_INK : DARK_INK;
    }

    private static double light(int c) { return 0.2126 * lin(c >> 16 & 255) + 0.7152 * lin(c >> 8 & 255) + 0.0722 * lin(c & 255); }

    private static double lin(int c) {
        double v = c / 255.0;
        return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    private static int rgb(double r, double g, double b) { return 0xFF000000 | byteOf(r) << 16 | byteOf(g) << 8 | byteOf(b); }

    private static int byteOf(double v) { return (int) Math.max(0, Math.min(255, Math.round(v))); }
}
