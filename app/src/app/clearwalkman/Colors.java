package app.clearwalkman;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;

/** Album-art colour helpers. */
final class Colors {
    private Colors() { }

    /** tape, hub, label, ink: neon green reels, purple hubs, yellow label (used with no cover). */
    static final int[] DEFAULT = {Color.rgb(70, 255, 40), Color.rgb(150, 60, 230), Color.rgb(255, 236, 60), Color.rgb(40, 50, 140)};

    /**
     * Picks up to three distinct hue families from the cover (by how vivid and common they are) and turns them into
     * a bright tape colour, a hub colour and a light label colour, plus a dark ink colour for writing on the label.
     */
    static int[] palette(Bitmap art) {
        Bitmap sm = Bitmap.createScaledBitmap(art.copy(Bitmap.Config.ARGB_8888, false), 32, 32, true);
        float[][] bins = new float[24][4];
        float[] hsv = new float[3];
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 32; x++) {
                int p = sm.getPixel(x, y);
                Color.colorToHSV(p, hsv);
                float w = hsv[1] * hsv[1] * hsv[2];
                float[] b = bins[((int) (hsv[0] / 15f)) % 24];
                b[0] += w; b[1] += Color.red(p) * w; b[2] += Color.green(p) * w; b[3] += Color.blue(p) * w;
            }
        }
        int[] pick = {-1, -1, -1};
        for (int k = 0; k < 3; k++) {
            float best = 1.5f;
            for (int i = 0; i < 24; i++) {
                boolean far = true;
                for (int q = 0; q < k; q++) {
                    int d = Math.abs(i - pick[q]);
                    if (Math.min(d, 24 - d) < 3) far = false;   // at least 45 degrees of hue apart
                }
                if (far && bins[i][0] > best) { best = bins[i][0]; pick[k] = i; }
            }
        }
        if (pick[0] < 0) return DEFAULT;
        float h0 = hue(bins[pick[0]]);
        float h1 = pick[1] >= 0 ? hue(bins[pick[1]]) : (h0 + 150) % 360;   // no second colour: use a contrasting one
        float h2 = pick[2] >= 0 ? hue(bins[pick[2]]) : (h0 + 60) % 360;
        int tape = Color.HSVToColor(new float[]{h0, 0.85f, 1f});
        int hub = Color.HSVToColor(new float[]{h1, 0.7f, 0.9f});
        int label = Color.HSVToColor(new float[]{h2, 0.42f, 1f});
        int ink = Color.HSVToColor(new float[]{h1, 0.75f, 0.45f});
        return new int[]{tape, hub, label, ink};
    }

    private static float hue(float[] bin) {
        int c = Color.rgb((int) (bin[1] / bin[0]), (int) (bin[2] / bin[0]), (int) (bin[3] / bin[0]));
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        return hsv[0];
    }

    static int scale(int c, float k) {
        return Color.rgb((int) (Color.red(c) * k), (int) (Color.green(c) * k), (int) (Color.blue(c) * k));
    }

    static int mix(int a, int b, float t) {
        return Color.rgb((int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t),
                (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t),
                (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }

    /** Near-black, with a faint glow of the blurred cover (or of the tape colour without a cover). */
    static Bitmap backdrop(Bitmap art, int accent, int w, int h) {
        Bitmap out = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawColor(Color.rgb(6, 6, 8));
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        ColorMatrix cm = new ColorMatrix();
        cm.setScale(0.22f, 0.22f, 0.22f, 1f);
        p.setColorFilter(new ColorMatrixColorFilter(cm));
        Bitmap src;
        if (art != null) {
            Bitmap a = art.copy(Bitmap.Config.ARGB_8888, false);
            Bitmap tiny = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(a, 64, 64, true), 10, 10, true);
            src = Bitmap.createScaledBitmap(tiny, 48, 48, true);
        } else {
            src = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
            src.setPixel(0, 0, scale(accent, 0.4f)); src.setPixel(1, 0, scale(accent, 0.2f));
            src.setPixel(0, 1, scale(accent, 0.1f)); src.setPixel(1, 1, scale(accent, 0.05f));
        }
        int side = Math.max(w, h);
        int left = (w - side) / 2, top = (h - side) / 2;
        c.drawBitmap(src, null, new Rect(left, top, left + side, top + side), p);
        return out;
    }
}
