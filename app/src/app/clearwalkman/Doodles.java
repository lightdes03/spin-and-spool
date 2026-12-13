package app.clearwalkman;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;

import java.util.Random;

/** Ballpoint-pen scribbles on the label: a few per song, always the same for the same song. */
final class Doodles {
    private Doodles() { }

    private static Paint pen(int ink) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(3.6f);
        p.setColor(ink);
        p.setAlpha(215);
        return p;
    }

    private static float j(Random r, float amount) { return (r.nextFloat() - 0.5f) * 2 * amount; }

    /**
     * Coordinates are the label's reading frame: x along the line (0 = start), y across the strip (0 = top).
     * titleStart/titleEnd/titleBase locate the title; len and width are the free strip's size.
     */
    static void draw(Canvas c, Random r, float titleStart, float titleEnd, float titleBase,
                     float artistEnd, float artistBase, float len, int ink) {
        Paint p = pen(ink);
        // wavy underline under part of the title
        if (r.nextFloat() < 0.75f && titleEnd > titleStart) {
            Path w = new Path();
            float a = titleStart + j(r, 10), b = Math.min(titleEnd, a + (titleEnd - titleStart) * (0.5f + r.nextFloat() * 0.5f));
            float y = titleBase + 12;
            w.moveTo(a, y);
            for (float x = a; x < b; x += 18) w.quadTo(x + 9, y + (((int) ((x - a) / 18)) % 2 == 0 ? -6 : 6) + j(r, 2), x + 18, y + j(r, 1.5f));
            c.drawPath(w, p);
        }
        // one or two little drawings after the title, or after the (shorter) artist line
        float x, y;
        if (titleEnd + 120 < len - 20) { x = titleEnd + 50; y = titleBase - 22; }
        else if (artistEnd + 120 < len - 20) { x = artistEnd + 50; y = artistBase - 16; }
        else return;
        int kinds = 1 + r.nextInt(2);
        for (int k = 0; k < kinds && x + 30 < len - 20; k++, x += 80) {
            switch (r.nextInt(4)) {
                case 0: star(c, r, x, y + j(r, 4), 18, p); break;
                case 1: heart(c, r, x, y + j(r, 4), 16, p); break;
                case 2: note(c, r, x, y + j(r, 4), 20, p); break;
                default: sparkle(c, r, x, y + j(r, 4), 15, p); break;
            }
        }
    }

    static void trackBadge(Canvas c, Random r, long track, float cx, float cy, int ink) {
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setTypeface(Typeface.create("casual", Typeface.BOLD));
        t.setTextSize(46);
        t.setColor(ink);
        t.setAlpha(225);
        String s = String.format(java.util.Locale.US, "%02d", track);
        float tw = t.measureText(s);
        c.save();
        c.rotate(j(r, 6), cx, cy);
        c.drawText(s, cx - tw / 2, cy + 16, t);
        // a hand-drawn circle that overshoots where it closes
        Paint p = pen(ink);
        Path o = new Path();
        float rx = tw / 2 + 22, ry = 40, start = (float) (r.nextFloat() * Math.PI * 2);
        for (int i = 0; i <= 44; i++) {
            double a = start + i * (Math.PI * 2.15) / 44;
            float wob = 1 + j(r, 0.04f);
            float x = cx + (float) Math.cos(a) * rx * wob, y = cy + (float) Math.sin(a) * ry * wob;
            if (i == 0) o.moveTo(x, y); else o.lineTo(x, y);
        }
        c.drawPath(o, p);
        c.restore();
    }

    private static void star(Canvas c, Random r, float cx, float cy, float s, Paint p) {
        Path path = new Path();
        for (int i = 0; i <= 5; i++) {
            double a = -Math.PI / 2 + i * 4 * Math.PI / 5;
            float x = cx + (float) Math.cos(a) * s + j(r, 2), y = cy + (float) Math.sin(a) * s + j(r, 2);
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        c.drawPath(path, p);
    }

    private static void heart(Canvas c, Random r, float cx, float cy, float s, Paint p) {
        Path h = new Path();
        h.moveTo(cx, cy + s);
        h.cubicTo(cx - s * 1.6f, cy - s * 0.1f, cx - s * 0.7f + j(r, 2), cy - s * 1.4f, cx, cy - s * 0.45f);
        h.cubicTo(cx + s * 0.7f + j(r, 2), cy - s * 1.4f, cx + s * 1.6f, cy - s * 0.1f, cx + j(r, 2), cy + s + j(r, 2));
        c.drawPath(h, p);
    }

    private static void note(Canvas c, Random r, float cx, float cy, float s, Paint p) {
        Paint f = new Paint(p);
        f.setStyle(Paint.Style.FILL);
        c.save();
        c.rotate(-20, cx - s * 0.3f, cy + s * 0.6f);
        c.drawOval(cx - s * 0.75f, cy + s * 0.35f, cx + s * 0.05f, cy + s * 0.85f, f);
        c.restore();
        c.drawLine(cx, cy + s * 0.55f, cx + j(r, 1), cy - s, p);
        Path flag = new Path();
        flag.moveTo(cx, cy - s);
        flag.quadTo(cx + s * 0.9f, cy - s * 0.6f, cx + s * 0.55f, cy - s * 0.05f);
        c.drawPath(flag, p);
    }

    private static void sparkle(Canvas c, Random r, float cx, float cy, float s, Paint p) {
        c.drawLine(cx - s, cy + j(r, 2), cx + s, cy + j(r, 2), p);
        c.drawLine(cx + j(r, 2), cy - s, cx + j(r, 2), cy + s, p);
        c.drawLine(cx - s * 0.55f, cy - s * 0.55f, cx + s * 0.55f, cy + s * 0.55f, p);
        c.drawLine(cx - s * 0.55f, cy + s * 0.55f, cx + s * 0.55f, cy - s * 0.55f, p);
    }
}
