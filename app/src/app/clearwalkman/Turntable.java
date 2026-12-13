package app.clearwalkman;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;

/**
 * Lock-screen scene: a turntable whose record label is the album cover. The label spins at 33 1/3 rpm while
 * music plays; the tonearm swings onto the record, tracks inward with the song, and returns to its rest on pause.
 */
final class Turntable {
    private final Bitmap base, arm, armShadow, spindle, grille;
    private final int srcW, srcH, edgeColor;
    private final float cx, cy, labelR, grooveOut, grooveIn, px, py, sx, sy, armX, armY, shX, shY, spX, spY, ledX, ledY;
    private final float armLen, restDir, grilleBottom;

    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);

    private Bitmap labelFor, labelBmp;
    private float spin;          // label angle, degrees
    private float armAngle;      // degrees away from rest (0 = on the rest)

    Turntable(AssetManager am) throws Exception {
        base = BitmapFactory.decodeStream(am.open("tt_base.png"));
        arm = BitmapFactory.decodeStream(am.open("tt_arm.png"));
        armShadow = BitmapFactory.decodeStream(am.open("tt_armshadow.png"));
        spindle = BitmapFactory.decodeStream(am.open("tt_spindle.png"));
        grille = BitmapFactory.decodeStream(am.open("tt_grille.png"));
        InputStream in = am.open("tt_meta.json");
        byte[] buf = new byte[in.available()];
        int n = in.read(buf);
        in.close();
        JSONObject j = new JSONObject(new String(buf, 0, n, "UTF-8"));
        srcW = j.getJSONArray("size").getInt(0);
        srcH = j.getJSONArray("size").getInt(1);
        float[] c = xy(j, "center"), p = xy(j, "pivot"), s = xy(j, "stylus_rest"), a = xy(j, "arm_at"),
                sh = xy(j, "shadow_at"), sp = xy(j, "spindle_at"), led = xy(j, "led");
        cx = c[0]; cy = c[1]; px = p[0]; py = p[1]; sx = s[0]; sy = s[1];
        armX = a[0]; armY = a[1]; shX = sh[0]; shY = sh[1]; spX = sp[0]; spY = sp[1]; ledX = led[0]; ledY = led[1];
        labelR = (float) j.getDouble("label_r") * 1.2f;     // cover a little larger than the label bed
        grooveOut = (float) j.getDouble("groove_out");
        grooveIn = (float) j.getDouble("groove_in");
        armLen = (float) Math.hypot(sx - px, sy - py);
        restDir = (float) Math.atan2(sy - py, sx - px);
        grilleBottom = cy - 17.25f * (float) j.getDouble("pxcm");   // divider sits 17.25 cm above the platter centre
        edgeColor = base.getPixel(base.getWidth() - 4, base.getHeight() / 2);
    }

    private static float[] xy(JSONObject j, String k) throws Exception {
        JSONArray a = j.getJSONArray(k);
        return new float[]{(float) a.getDouble(0), (float) a.getDouble(1)};
    }

    /** Arm angle (degrees from rest) that puts the stylus at radius r from the spindle. */
    private float angleFor(float r) {
        float lo = 0, hi = 80;
        for (int i = 0; i < 40; i++) {
            float mid = (lo + hi) / 2;
            double d = restDir + Math.toRadians(mid);
            float x = px + armLen * (float) Math.cos(d), y = py + armLen * (float) Math.sin(d);
            if (Math.hypot(x - cx, y - cy) > r) lo = mid; else hi = mid;
        }
        return (lo + hi) / 2;
    }

    /** Advances the animation; returns true while something is still moving. */
    boolean step(float dt, boolean playing, float progress) {
        if (playing) spin += dt * 200f;                       // 33 1/3 rpm
        float target = playing ? angleFor(grooveOut + (grooveIn - grooveOut) * progress) : 0f;
        float diff = target - armAngle, maxStep = dt * 28f;
        armAngle += Math.max(-maxStep, Math.min(maxStep, diff));
        return Math.abs(target - armAngle) > 0.05f;
    }

    void draw(Canvas c, Bitmap art, boolean playing) { draw(c, art, playing, null, null); }

    /** With a title, the song and artist are shown on the lower part of the speaker grille (home screen). */
    void draw(Canvas c, Bitmap art, boolean playing, String title, String artist) {
        int w = c.getWidth(), h = c.getHeight();
        c.drawColor(edgeColor);
        float scale = Math.min(w / (float) srcW, h / (float) srcH);
        c.save();
        float extra = Math.max(0, h - srcH * scale);
        c.translate((w - srcW * scale) / 2f, extra);   // bottom-aligned; extra height is filled with more grille
        c.scale(scale, scale);
        for (float y = 60 - grille.getHeight(); y + grille.getHeight() > -extra / scale; y -= grille.getHeight())
            c.drawBitmap(grille, 0, y, bmp);
        c.drawBitmap(base, 0, 0, bmp);

        // the record label is the album cover, spinning with the record
        if (labelFor != art || labelBmp == null) makeLabel(art);
        c.save();
        c.rotate(spin, cx, cy);
        c.drawBitmap(labelBmp, cx - labelR, cy - labelR, bmp);
        c.restore();
        c.drawBitmap(spindle, spX, spY, bmp);

        if (playing) {      // strobe light glows red while the platter turns
            fill.setShader(new RadialGradient(ledX, ledY, 46, new int[]{Color.argb(230, 255, 70, 50), Color.argb(90, 255, 40, 30), Color.argb(0, 255, 0, 0)},
                    new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(ledX, ledY, 46, fill);
            fill.setShader(null);
        }

        // tonearm and its soft shadow, both turning about the pivot
        c.save();
        c.rotate(armAngle, px + 14, py + 20);
        c.drawBitmap(armShadow, shX, shY, bmp);
        c.restore();
        c.save();
        c.rotate(armAngle, px, py);
        c.drawBitmap(arm, armX, armY, bmp);
        c.restore();
        if (title != null && !title.isEmpty()) drawSong(title, artist, c);
        c.restore();
    }

    private final TextPaint txt = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    private void drawSong(String title, String artist, Canvas c) {
        float maxW = srcW - 120, x = srcW / 2f, base = grilleBottom - 150;
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setShadowLayer(10, 0, 4, Color.argb(220, 0, 0, 0));
        txt.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        txt.setTextSize(68);
        txt.setColor(Color.rgb(246, 242, 232));
        c.drawText(TextUtils.ellipsize(title, txt, maxW, TextUtils.TruncateAt.END).toString(), x, base, txt);
        if (artist != null && !artist.isEmpty()) {
            txt.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            txt.setTextSize(42);
            txt.setColor(Color.rgb(226, 170, 40));     // the deck's mustard
            c.drawText(TextUtils.ellipsize(artist, txt, maxW, TextUtils.TruncateAt.END).toString(), x, base + 64, txt);
        }
    }

    /** Round label from the cover with a printed-paper look: soft edge shading and a centre hole. */
    private void makeLabel(Bitmap art) {
        labelFor = art;
        int d = (int) (labelR * 2);
        labelBmp = Bitmap.createBitmap(d, d, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(labelBmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        if (art != null) {
            Bitmap a = art.copy(Bitmap.Config.ARGB_8888, false);
            BitmapShader bs = new BitmapShader(a, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            float k = d / (float) Math.min(a.getWidth(), a.getHeight());
            Matrix m = new Matrix();
            m.setScale(k, k);
            m.postTranslate((d - a.getWidth() * k) / 2f, (d - a.getHeight() * k) / 2f);
            bs.setLocalMatrix(m);
            p.setShader(bs);
        } else {
            p.setColor(Color.rgb(214, 150, 20));
        }
        c.drawCircle(labelR, labelR, labelR, p);
        p.setShader(new RadialGradient(labelR, labelR, labelR,
                new int[]{Color.argb(0, 0, 0, 0), Color.argb(0, 0, 0, 0), Color.argb(70, 0, 0, 0)},
                new float[]{0f, 0.82f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(labelR, labelR, labelR, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2f);
        p.setColor(Color.argb(60, 0, 0, 0));
        c.drawCircle(labelR, labelR, labelR * 0.93f, p);        // printed ring near the edge
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(255, 10, 10, 12));
        c.drawCircle(labelR, labelR, labelR * 0.075f, p);       // centre hole around the spindle
    }
}
