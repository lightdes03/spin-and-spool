package app.clearwalkman;

import android.app.Activity;
import android.app.WallpaperInfo;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Settings: now-playing access, a 3D picker for the lock screen and home screen (vinyl or cassette),
 * and one button to apply the live wallpaper. Choices are saved at once and the wallpaper picks them
 * up the next time it is shown.
 */
public class MainActivity extends Activity {
    private static final int BG = Color.rgb(13, 13, 16), CARD = Color.rgb(27, 28, 34), LINE = Color.rgb(44, 45, 54),
            GOLD = Color.rgb(226, 170, 40), TEXT = Color.rgb(242, 240, 234), MUTED = Color.rgb(150, 152, 162),
            OK = Color.rgb(74, 222, 128), WARN = Color.rgb(245, 184, 61), INK = Color.rgb(28, 20, 4);
    private static final String VINYL = "turntable", TAPE = "cassette";

    private Bitmap heroVinyl, heroTape;
    private TextView accessTitle, accessSub, accessAction, applyBtn, applyNote;
    private View accessDot;
    private final Picker lockPicker = new Picker("lock", VINYL), homePicker = new Picker("home", TAPE);

    private SharedPreferences prefs() { return getSharedPreferences("cw", MODE_PRIVATE); }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private static Typeface font(String family) { return Typeface.create(family, Typeface.NORMAL); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.rgb(22, 21, 24));
        getWindow().setNavigationBarColor(BG);
        try {
            heroVinyl = BitmapFactory.decodeStream(getAssets().open("hero_vinyl.png"));
            heroTape = BitmapFactory.decodeStream(getAssets().open("hero_cassette.png"));
        } catch (Exception ignored) { }

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackground(background());
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(22), dp(30), dp(22), dp(28));
        scroll.addView(col);

        // header
        col.addView(text("RETRO LIVE WALLPAPER", 11, GOLD, font("sans-serif-medium"), 0.22f));
        TextView title = text("Spin & Spool", 32, TEXT, font("sans-serif-medium"), -0.01f);
        title.setPadding(0, dp(6), 0, 0);
        col.addView(title);
        TextView sub = text("Your music on spinning vinyl and turning tape.", 15, MUTED, font("sans-serif"), 0);
        sub.setPadding(0, dp(4), 0, dp(22));
        col.addView(sub);

        col.addView(accessCard());

        col.addView(section("Lock screen", "Before you unlock. Vinyl shows only the record."));
        col.addView(lockPicker.build());
        col.addView(section("Home screen", "Behind your apps. Vinyl adds the song and artist."));
        col.addView(homePicker.build());

        // apply
        applyBtn = text("Apply wallpaper", 17, INK, font("sans-serif-medium"), 0.01f);
        applyBtn.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{Color.rgb(246, 200, 80), GOLD});
        g.setCornerRadius(dp(28));
        applyBtn.setBackground(g);
        applyBtn.setElevation(dp(6));
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        ap.topMargin = dp(30);
        col.addView(applyBtn, ap);
        press(applyBtn, new View.OnClickListener() { @Override public void onClick(View v) { applyWallpaper(); } });
        applyNote = text("", 13, MUTED, font("sans-serif"), 0);
        applyNote.setGravity(Gravity.CENTER);
        applyNote.setPadding(dp(8), dp(12), dp(8), 0);
        col.addView(applyNote);

        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        String on = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        boolean ok = on != null && on.contains(getPackageName());
        tint(accessDot, ok ? OK : WARN);
        accessTitle.setText(ok ? "Now-playing connected" : "Allow now-playing access");
        accessSub.setText(ok ? "Song, artist and cover art will show on your wallpaper."
                : "Needed to read the song, artist and cover from your music player.");
        accessAction.setText(ok ? "Manage" : "Allow");
        accessAction.setTextColor(ok ? MUTED : INK);
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(16));
        if (ok) pill.setStroke(dp(1), LINE); else pill.setColor(WARN);
        accessAction.setBackground(pill);

        WallpaperInfo wi = WallpaperManager.getInstance(this).getWallpaperInfo();
        boolean active = wi != null && getPackageName().equals(wi.getPackageName());
        applyBtn.setText(active ? "Wallpaper is active  ✓" : "Apply wallpaper");
        applyNote.setText(active ? "Changes above apply instantly. Tap to set it again."
                : "When asked, choose “Home screen and lock screen”.");
    }

    private void applyWallpaper() {
        Intent i = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER);
        i.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, new ComponentName(this, WalkmanService.class));
        try { startActivity(i); } catch (Exception e) { startActivity(new Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)); }
    }

    // ---------------------------------------------------------------- pieces

    private View accessCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(16), dp(14), dp(14), dp(14));
        card.setBackground(rounded(CARD, LINE, 20, 1));

        accessDot = new View(this);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(12), dp(12));
        dl.rightMargin = dp(14);
        card.addView(accessDot, dl);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        accessTitle = text("", 15, TEXT, font("sans-serif-medium"), 0);
        accessSub = text("", 12.5f, MUTED, font("sans-serif"), 0);
        accessSub.setPadding(0, dp(2), 0, 0);
        texts.addView(accessTitle);
        texts.addView(accessSub);
        card.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        accessAction = text("", 13, TEXT, font("sans-serif-medium"), 0.02f);
        accessAction.setPadding(dp(14), dp(7), dp(14), dp(7));
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        al.leftMargin = dp(10);
        card.addView(accessAction, al);
        press(card, new View.OnClickListener() { @Override public void onClick(View v) {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        } });
        return card;
    }

    private View section(String name, String hint) {
        LinearLayout s = new LinearLayout(this);
        s.setOrientation(LinearLayout.VERTICAL);
        s.setPadding(dp(2), dp(30), 0, dp(12));
        s.addView(text(name.toUpperCase(), 12, TEXT, font("sans-serif-medium"), 0.16f));
        TextView h = text(hint, 13, MUTED, font("sans-serif"), 0);
        h.setPadding(0, dp(3), 0, 0);
        s.addView(h);
        return s;
    }

    /** Two 3D cards (vinyl / cassette) for one screen; the chosen one glows gold with a check badge. */
    private final class Picker {
        final String key, def;
        final View[] cards = new View[2];
        final ImageView[] images = new ImageView[2];
        final View[] badges = new View[2];
        final String[] values = {VINYL, TAPE};

        Picker(String key, String def) { this.key = key; this.def = def; }

        View build() {
            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            String[][] labels = {{"Vinyl", "Spinning record"}, {"Cassette", "Clear tape"}};
            for (int i = 0; i < 2; i++) {
                final int idx = i;
                FrameLayout card = new FrameLayout(MainActivity.this);
                LinearLayout inner = new LinearLayout(MainActivity.this);
                inner.setOrientation(LinearLayout.VERTICAL);
                inner.setPadding(dp(10), dp(12), dp(10), dp(14));
                ImageView img = new ImageView(MainActivity.this);
                img.setImageBitmap(i == 0 ? heroVinyl : heroTape);
                img.setScaleType(ImageView.ScaleType.FIT_CENTER);
                inner.addView(img, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(150)));
                TextView name = text(labels[i][0], 16, TEXT, font("sans-serif-medium"), 0);
                name.setPadding(dp(6), dp(8), 0, 0);
                inner.addView(name);
                TextView d = text(labels[i][1], 12.5f, MUTED, font("sans-serif"), 0);
                d.setPadding(dp(6), dp(1), 0, 0);
                inner.addView(d);
                card.addView(inner);

                TextView badge = text("✓", 13, INK, Typeface.DEFAULT_BOLD, 0);
                badge.setGravity(Gravity.CENTER);
                GradientDrawable bd = new GradientDrawable();
                bd.setShape(GradientDrawable.OVAL);
                bd.setColor(GOLD);
                badge.setBackground(bd);
                FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP | Gravity.END);
                bl.setMargins(0, dp(10), dp(10), 0);
                card.addView(badge, bl);

                LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                if (i == 0) cl.rightMargin = dp(6); else cl.leftMargin = dp(6);
                row.addView(card, cl);
                cards[i] = card; images[i] = img; badges[i] = badge;
                press(card, new View.OnClickListener() { @Override public void onClick(View v) { choose(idx, true); } });
            }
            choose(VINYL.equals(prefs().getString(key, def)) ? 0 : 1, false);
            return row;
        }

        void choose(int idx, boolean animate) {
            prefs().edit().putString(key, values[idx]).apply();
            for (int i = 0; i < 2; i++) {
                boolean on = i == idx;
                cards[i].setBackground(on ? rounded(Color.rgb(38, 33, 21), GOLD, 22, 2) : rounded(CARD, LINE, 22, 1));
                cards[i].setElevation(on ? dp(8) : 0);
                float a = on ? 1f : 0.45f, s = on ? 1f : 0.86f;
                if (animate) {
                    images[i].animate().alpha(a).scaleX(s).scaleY(s).setDuration(320).setInterpolator(new OvershootInterpolator(1.6f)).start();
                    badges[i].animate().alpha(on ? 1 : 0).scaleX(on ? 1 : 0.4f).scaleY(on ? 1 : 0.4f).setDuration(260).start();
                } else {
                    images[i].setAlpha(a); images[i].setScaleX(s); images[i].setScaleY(s);
                    badges[i].setAlpha(on ? 1 : 0);
                }
            }
        }
    }

    // ---------------------------------------------------------------- helpers

    private TextView text(String s, float sp, int color, Typeface tf, float spacing) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(tf);
        t.setLetterSpacing(spacing);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private GradientDrawable rounded(int fill, int stroke, float radius, int strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radius));
        g.setStroke(dp(strokeDp), stroke);
        return g;
    }

    private void tint(View dot, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        g.setStroke(dp(3), Color.argb(70, Color.red(color), Color.green(color), Color.blue(color)));
        dot.setBackground(g);
    }

    /** Soft gold glow at the top fading into near-black. */
    private LayerDrawable background() {
        GradientDrawable base = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{Color.rgb(22, 21, 24), BG, BG});
        GradientDrawable glow = new GradientDrawable();
        glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glow.setColors(new int[]{Color.argb(60, 226, 170, 40), Color.argb(0, 226, 170, 40)});
        glow.setGradientRadius(dp(340));
        glow.setGradientCenter(0.1f, 0f);
        return new LayerDrawable(new android.graphics.drawable.Drawable[]{base, glow});
    }

    /** Springy press feedback, then the click. */
    private void press(final View v, final View.OnClickListener click) {
        v.setClickable(true);
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).start();
                else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL)
                    view.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(new OvershootInterpolator(2f)).start();
                return false;
            }
        });
        v.setOnClickListener(click);
    }
}
