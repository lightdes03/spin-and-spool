package app.clearwalkman;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.wallpaper.WallpaperService;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.SurfaceHolder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.util.List;
import java.util.Random;

/**
 * Live wallpaper: a clear cassette. The tape moves from one reel to the other as the song plays, the reels,
 * hubs and label take colours from the album cover, and the label is hand-written with a taped-on cover.
 */
public class WalkmanService extends WallpaperService {

    @Override
    public Engine onCreateEngine() {
        return new WalkmanEngine();
    }

    class WalkmanEngine extends Engine {
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint hubPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);

        // layers and positions from the 3D render (source pixels, 1080 x 1920)
        private Bitmap base, labelMask, background;
        private final Bitmap[] hubs = new Bitmap[2];
        private final float[][] hubPos = new float[2][2], rollers = new float[2][2];
        private float hubCrop, packMin, packMax, pxcm;
        private final float[] strip = new float[4];
        private int srcW = 1080, srcH = 1920;

        // now playing
        private boolean visible, playing, hasAccess = true;
        private String title = "", artist = "", album = "";
        private long trackNo, durationMs, posMs, posAt;
        private float speed = 1f;
        private Bitmap art;
        private int[] pal = Colors.DEFAULT;    // tape, hub, label, ink
        private float angle0, angle1;
        private long lastFrame;
        private final float[] grooveAlpha = new float[160];

        // lock screen shows the turntable, home screen shows the cassette
        private Turntable tt;
        private KeyguardManager km;
        private boolean locked, armMoving, homeTurntable, lockTurntable = true;
        private long fadeUntil;
        private static final long FADE_MS = 380;
        private final BroadcastReceiver screenEvents = new BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent i) {
                String a = i.getAction();
                if (Intent.ACTION_SCREEN_OFF.equals(a)) setLocked(true);
                else if (Intent.ACTION_USER_PRESENT.equals(a)) setLocked(false);
                else if (Intent.ACTION_SCREEN_ON.equals(a)) setLocked(km.isKeyguardLocked());
            }
        };

        private void setLocked(boolean l) {
            if (l == locked) return;
            locked = l;
            if (!l && homeTurntable != lockTurntable) fadeUntil = SystemClock.uptimeMillis() + FADE_MS;   // lock scene fades into the home scene
            lastFrame = SystemClock.uptimeMillis();
            drawFrame();
            scheduleFrame();
        }

        private MediaSessionManager msm;
        private MediaController controller;
        private boolean listening;

        /**
         * Every active player is watched, not just the one on screen: when any of them starts playing
         * (Poweramp, HiBy Music, ...) the wallpaper switches to it straight away. Android does not always
         * report a change in the session list when playback starts, so watching one session is not enough.
         */
        private final java.util.Map<MediaSession.Token, MediaController.Callback> watched = new java.util.HashMap<>();
        private final java.util.Map<MediaSession.Token, MediaController> watchedCtl = new java.util.HashMap<>();
        private MediaSession.Token lastPlaying;

        private MediaController.Callback callbackFor(final MediaController mc) {
            return new MediaController.Callback() {
                @Override public void onMetadataChanged(MediaMetadata m) {
                    if (isCurrent(mc)) { readMetadata(m); drawFrame(); }
                }
                @Override public void onPlaybackStateChanged(PlaybackState s) {
                    boolean nowPlaying = s != null && s.getState() == PlaybackState.STATE_PLAYING;
                    if (nowPlaying) lastPlaying = mc.getSessionToken();
                    if (isCurrent(mc)) { readState(s); drawFrame(); scheduleFrame(); }
                    else if (nowPlaying) pickController();       // another player just started: follow it
                }
                @Override public void onSessionDestroyed() { pickController(); }
            };
        }

        private boolean isCurrent(MediaController mc) {
            return controller != null && controller.getSessionToken().equals(mc.getSessionToken());
        }
        private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChanged =
                new MediaSessionManager.OnActiveSessionsChangedListener() {
                    @Override public void onActiveSessionsChanged(List<MediaController> list) { pickController(); }
                };
        private final Runnable frame = new Runnable() {
            @Override public void run() { drawFrame(); scheduleFrame(); }
        };

        @Override
        public void onCreate(SurfaceHolder holder) {
            super.onCreate(holder);
            loadAssets();
            Random r = new Random(7);
            for (int i = 0; i < grooveAlpha.length; i++) grooveAlpha[i] = r.nextFloat();
            msm = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
            km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            locked = km.isKeyguardLocked();
            IntentFilter f = new IntentFilter();
            f.addAction(Intent.ACTION_SCREEN_OFF);
            f.addAction(Intent.ACTION_SCREEN_ON);
            f.addAction(Intent.ACTION_USER_PRESENT);
            registerReceiver(screenEvents, f);
            MediaListener.addConnectedListener(reconnect);
            MediaListener.addArtListener(artRefresh);
            // after a restart the now-playing link may not be connected yet: ask Android to (re)bind it
            try {
                android.service.notification.NotificationListenerService.requestRebind(
                        new ComponentName(WalkmanService.this, MediaListener.class));
            } catch (Exception ignored) { }
            startListening();
        }

        /** Runs when the now-playing link connects (or on a retry): start or refresh the session watch. */
        private final Runnable reconnect = new Runnable() {
            @Override public void run() {
                handler.post(new Runnable() { @Override public void run() {
                    if (!listening) startListening(); else pickController();
                } });
            }
        };
        /** A music notification changed (the cover often arrives there a moment after the song info). */
        private final Runnable artRefresh = new Runnable() {
            @Override public void run() {
                handler.post(new Runnable() { @Override public void run() {
                    if (controller != null) { readMetadata(controller.getMetadata()); drawFrame(); }
                } });
            }
        };
        private int retries;
        private final Runnable retry = new Runnable() {
            @Override public void run() {
                if (!listening) startListening();
                else if (controller == null) pickController();
                if ((!listening || controller == null) && retries++ < 24) handler.postDelayed(this, 5000);
            }
        };

        @Override
        public void onDestroy() {
            handler.removeCallbacks(frame);
            stopListening();
            MediaListener.removeConnectedListener(reconnect);
            MediaListener.removeArtListener(artRefresh);
            handler.removeCallbacks(retry);
            try { unregisterReceiver(screenEvents); } catch (Exception ignored) { }
            super.onDestroy();
        }

        @Override
        public void onVisibilityChanged(boolean v) {
            visible = v;
            if (v) {
                android.content.SharedPreferences sp = getSharedPreferences("cw", MODE_PRIVATE);
                homeTurntable = "turntable".equals(sp.getString("home", "cassette"));
                lockTurntable = "turntable".equals(sp.getString("lock", "turntable"));
                if (!listening) startListening(); else pickController();   // refresh: a player may have started meanwhile
                if (!listening || controller == null) { retries = 0; handler.removeCallbacks(retry); handler.postDelayed(retry, 3000); }
                if (km != null && km.isKeyguardLocked() != locked) { locked = km.isKeyguardLocked(); fadeUntil = 0; }
                lastFrame = SystemClock.uptimeMillis();
                drawFrame();
                scheduleFrame();
            } else {
                handler.removeCallbacks(frame);
            }
        }

        @Override
        public void onSurfaceChanged(SurfaceHolder holder, int format, int w, int h) {
            super.onSurfaceChanged(holder, format, w, h);
            background = null;
            drawFrame();
        }

        @Override
        public void onSurfaceDestroyed(SurfaceHolder holder) {
            visible = false;
            handler.removeCallbacks(frame);
            super.onSurfaceDestroyed(holder);
        }

        // ---------------- media ----------------
        private void startListening() {
            ComponentName cn = new ComponentName(WalkmanService.this, MediaListener.class);
            try {
                msm.addOnActiveSessionsChangedListener(sessionsChanged, cn, handler);
                listening = true;
                hasAccess = true;
                pickController();
            } catch (SecurityException e) {
                hasAccess = false;
                listening = false;
                retries = 0;
                handler.removeCallbacks(retry);
                handler.postDelayed(retry, 5000);        // link not ready yet (e.g. just after boot): try again
            }
        }

        private void stopListening() {
            if (listening) msm.removeOnActiveSessionsChangedListener(sessionsChanged);
            unwatchAll();
            controller = null;
            listening = false;
        }

        private void unwatchAll() {
            for (java.util.Map.Entry<MediaSession.Token, MediaController.Callback> e : watched.entrySet()) {
                MediaController mc = watchedCtl.get(e.getKey());
                if (mc != null) try { mc.unregisterCallback(e.getValue()); } catch (Exception ignored) { }
            }
            watched.clear();
            watchedCtl.clear();
        }

        private void pickController() {
            List<MediaController> list;
            try {
                list = msm.getActiveSessions(new ComponentName(WalkmanService.this, MediaListener.class));
            } catch (SecurityException e) {
                hasAccess = false;
                return;
            }
            // watch every session; drop the ones that went away
            java.util.Set<MediaSession.Token> live = new java.util.HashSet<>();
            for (MediaController mc : list) {
                MediaSession.Token t = mc.getSessionToken();
                live.add(t);
                if (!watched.containsKey(t)) {
                    MediaController.Callback cbk = callbackFor(mc);
                    mc.registerCallback(cbk, handler);
                    watched.put(t, cbk);
                    watchedCtl.put(t, mc);
                }
            }
            for (java.util.Iterator<MediaSession.Token> it = watched.keySet().iterator(); it.hasNext(); ) {
                MediaSession.Token t = it.next();
                if (!live.contains(t)) { watchedCtl.remove(t); it.remove(); }
            }

            // choose: a playing player, else the one that played last, else the one already shown, else the first
            MediaController best = null, last = null, same = null;
            for (MediaController mc : list) {
                PlaybackState s = mc.getPlaybackState();
                if (s != null && s.getState() == PlaybackState.STATE_PLAYING) { best = mc; break; }
                if (lastPlaying != null && lastPlaying.equals(mc.getSessionToken())) last = mc;
                if (controller != null && controller.getSessionToken().equals(mc.getSessionToken())) same = mc;
            }
            if (best == null) best = last != null ? last : same != null ? same : (list.isEmpty() ? null : list.get(0));
            if (best != null && best.getPlaybackState() != null
                    && best.getPlaybackState().getState() == PlaybackState.STATE_PLAYING) lastPlaying = best.getSessionToken();

            boolean changed = controller == null || best == null || !controller.getSessionToken().equals(best.getSessionToken());
            controller = best;
            if (controller != null) {
                if (changed) readMetadata(controller.getMetadata());
                readState(controller.getPlaybackState());
            } else {
                playing = false;
            }
            drawFrame();
            scheduleFrame();
        }

        private void readState(PlaybackState s) {
            boolean was = playing;
            playing = s != null && s.getState() == PlaybackState.STATE_PLAYING;
            if (s != null) {
                posMs = s.getPosition();
                posAt = s.getLastPositionUpdateTime();
                speed = s.getPlaybackSpeed() == 0 ? 1f : s.getPlaybackSpeed();
            }
            if (playing && !was) lastFrame = SystemClock.uptimeMillis();
        }

        private void readMetadata(MediaMetadata m) {
            if (m == null) return;
            title = nz(m.getString(MediaMetadata.METADATA_KEY_TITLE));
            artist = nz(m.getString(MediaMetadata.METADATA_KEY_ARTIST));
            if (artist.isEmpty()) artist = nz(m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST));
            album = nz(m.getString(MediaMetadata.METADATA_KEY_ALBUM));
            trackNo = m.getLong(MediaMetadata.METADATA_KEY_TRACK_NUMBER);
            durationMs = m.getLong(MediaMetadata.METADATA_KEY_DURATION);
            Bitmap a = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (a == null) a = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (a == null) a = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            if (a == null) a = loadUri(m.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI));
            if (a == null) a = loadUri(m.getString(MediaMetadata.METADATA_KEY_ART_URI));
            if (a == null) a = loadUri(m.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI));
            // Poweramp and some others leave the cover out of the song info but show it in their notification
            if (a == null && controller != null) a = MediaListener.coverFor(controller.getSessionToken(), controller.getPackageName());
            // same song, art not sent this time (some players send it in a second update): keep the cover
            if (a == null && art != null && title.equals(artTitle)) a = art;
            artTitle = title;
            // the notification hands over a fresh copy each time: keep the current one if it is the same picture
            if (a != null && art != null && a != art && a.getWidth() == art.getWidth()
                    && a.getHeight() == art.getHeight() && a.sameAs(art)) a = art;
            if (a != art) {
                art = a;
                pal = art != null ? Colors.palette(art) : Colors.DEFAULT;
                background = null;
            }
        }

        private String nz(String s) { return s == null ? "" : s; }

        private String artTitle = "";

        /** Reads a cover from a content:// or file:// link, scaled down to about 600 px. */
        private Bitmap loadUri(String uri) {
            if (uri == null || uri.isEmpty() || uri.startsWith("http")) return null;
            try {
                android.net.Uri u = android.net.Uri.parse(uri);
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                java.io.InputStream in = getContentResolver().openInputStream(u);
                BitmapFactory.decodeStream(in, null, o);
                in.close();
                o.inSampleSize = 1;
                while (Math.max(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= 600) o.inSampleSize *= 2;
                o.inJustDecodeBounds = false;
                in = getContentResolver().openInputStream(u);
                Bitmap b = BitmapFactory.decodeStream(in, null, o);
                in.close();
                return b;
            } catch (Exception e) {
                return null;
            }
        }

        /** Song progress 0..1 (a third of the way when the length is unknown). */
        private float progress() {
            if (durationMs <= 0) return 0.33f;
            long pos = posMs;
            if (playing && posAt > 0) pos += (long) ((SystemClock.elapsedRealtime() - posAt) * speed);
            return Math.max(0f, Math.min(1f, pos / (float) durationMs));
        }

        // ---------------- assets ----------------
        private void loadAssets() {
            AssetManager am = getAssets();
            try {
                base = BitmapFactory.decodeStream(am.open("base.png"));
                labelMask = BitmapFactory.decodeStream(am.open("labelmask.png")).extractAlpha();
                hubs[0] = BitmapFactory.decodeStream(am.open("hub0.png"));
                hubs[1] = BitmapFactory.decodeStream(am.open("hub1.png"));
                tt = new Turntable(am);
                InputStream in = am.open("meta.json");
                byte[] buf = new byte[in.available()];
                int n = in.read(buf);
                in.close();
                JSONObject j = new JSONObject(new String(buf, 0, n, "UTF-8"));
                srcW = j.getJSONArray("size").getInt(0);
                srcH = j.getJSONArray("size").getInt(1);
                pt(j.getJSONArray("hubs"), hubPos);
                pt(j.getJSONArray("rollers"), rollers);
                hubCrop = (float) j.getDouble("hub_crop_px");
                packMin = (float) j.getDouble("pack_min_r");
                packMax = (float) j.getDouble("pack_max_r");
                pxcm = (float) j.getDouble("pxcm");
                JSONArray s = j.getJSONArray("strip_head");
                strip[0] = (float) s.getJSONArray(0).getDouble(0);
                strip[1] = (float) s.getJSONArray(0).getDouble(1);
                strip[2] = (float) s.getJSONArray(1).getDouble(0);
                strip[3] = (float) s.getJSONArray(1).getDouble(1);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }

        private void pt(JSONArray a, float[][] out) throws Exception {
            for (int i = 0; i < out.length; i++) {
                out[i][0] = (float) a.getJSONArray(i).getDouble(0);
                out[i][1] = (float) a.getJSONArray(i).getDouble(1);
            }
        }

        // ---------------- frame loop ----------------
        private void scheduleFrame() {
            handler.removeCallbacks(frame);
            if (visible && (playing || armMoving || SystemClock.uptimeMillis() < fadeUntil)) handler.postDelayed(frame, 33);
        }

        private void drawFrame() {
            SurfaceHolder holder = getSurfaceHolder();
            if (holder == null || base == null) return;
            long now = SystemClock.uptimeMillis();
            float dt = Math.min(0.2f, (now - lastFrame) / 1000f);
            lastFrame = now;
            float f = progress();
            float r0 = packRadius(1 - f), r1 = packRadius(f);
            if (playing) {   // constant tape speed: the emptier reel turns faster
                float v = 4.76f * pxcm;
                angle0 -= dt * (float) Math.toDegrees(v / r0);
                angle1 -= dt * (float) Math.toDegrees(v / r1);
            }
            Canvas c = null;
            try {
                c = holder.getSurface().isValid() ? holder.lockHardwareCanvas() : null;
                if (c == null) return;
                armMoving = tt.step(dt, playing, f);
                long left = fadeUntil - now;
                // vinyl shows the song name on the home screen only; the lock screen keeps just the record
                boolean vinyl = locked ? lockTurntable : homeTurntable;
                if (vinyl) tt.draw(c, art, playing, locked ? null : title, artist);
                else render(c, r0, r1);
                if (!locked && left > 0) {      // just unlocked: the lock-screen scene fades away
                    int layer = c.saveLayerAlpha(0, 0, c.getWidth(), c.getHeight(), (int) (255 * left / (float) FADE_MS));
                    if (lockTurntable) tt.draw(c, art, playing); else render(c, r0, r1);
                    c.restoreToCount(layer);
                }
            } catch (Exception e) {
                // surface went away mid-frame
            } finally {
                if (c != null) {
                    try { holder.unlockCanvasAndPost(c); } catch (Exception ignored) { }
                }
            }
        }

        /** Radius of a tape pack holding the given share of the tape (area is what's conserved). */
        private float packRadius(float share) {
            return (float) Math.sqrt(packMin * packMin + (packMax * packMax - packMin * packMin) * share);
        }

        // ---------------- drawing ----------------
        private void render(Canvas c, float r0, float r1) {
            int w = c.getWidth(), h = c.getHeight();
            if (background == null || background.getWidth() != w || background.getHeight() != h) {
                background = Colors.backdrop(art, pal[0], w, h);
            }
            c.drawBitmap(background, 0, 0, null);
            float scale = Math.min(w / (float) srcW, h / (float) srcH);
            c.save();
            c.translate((w - srcW * scale) / 2f, (h - srcH * scale) / 2f);
            c.scale(scale, scale);

            // inside the shell: tape packs, tape running past the head, hubs
            drawPack(c, hubPos[0][0], hubPos[0][1], r0, angle0);
            drawPack(c, hubPos[1][0], hubPos[1][1], r1, angle1);
            drawStrands(c, r0, r1);
            fill.setShader(null);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(Color.argb(235, 8, 8, 10));
            for (int i = 0; i < 2; i++) c.drawCircle(hubPos[i][0], hubPos[i][1], 0.58f * pxcm, fill);
            hubPaint.setColorFilter(new PorterDuffColorFilter(pal[1], PorterDuff.Mode.MULTIPLY));
            for (int i = 0; i < 2; i++) {
                c.save();
                c.rotate(i == 0 ? angle0 : angle1, hubPos[i][0], hubPos[i][1]);
                c.drawBitmap(hubs[i], hubPos[i][0] - hubCrop, hubPos[i][1] - hubCrop, hubPaint);
                c.restore();
            }
            // the clear shell, then colour the label
            c.drawBitmap(base, 0, 0, bmp);
            fill.setColor(pal[2]);
            fill.setBlendMode(BlendMode.MULTIPLY);
            c.drawBitmap(labelMask, 0, 0, fill);
            fill.setBlendMode(null);

            drawLabel(c);
            if (!playing && hasAccess && !title.isEmpty()) drawPaused(c, w, h, scale);
            c.restore();
        }

        private void drawPack(Canvas c, float cx, float cy, float r, float ang) {
            int tape = pal[0];
            fill.setShader(null);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(Colors.scale(tape, 0.82f));
            c.drawCircle(cx, cy, r, fill);
            // wound layers: fine concentric grooves that turn with the reel
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(1.3f);
            c.save();
            c.rotate(ang, cx, cy);
            int i = 0;
            for (float rr = packMin; rr < r - 2; rr += 3.2f, i++) {
                float a = grooveAlpha[i % grooveAlpha.length];
                stroke.setColor(a > 0.5f ? Colors.scale(tape, 0.6f) : Colors.mix(tape, Color.WHITE, 0.35f));
                stroke.setAlpha((int) (40 + a * 70));
                c.drawCircle(cx + (a - 0.5f) * 0.6f, cy, rr, stroke);
            }
            c.restore();
            // glossy bow-tie sheen from the light (stays still while the reel turns)
            int hi = Color.argb(120, 255, 255, 255), lo = Color.argb(0, 255, 255, 255);
            SweepGradient sg = new SweepGradient(cx, cy,
                    new int[]{lo, hi, lo, lo, hi, lo, lo},
                    new float[]{0f, 0.12f, 0.25f, 0.5f, 0.62f, 0.75f, 1f});
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.setRotate(-35, cx, cy);
            sg.setLocalMatrix(m);
            fill.setShader(sg);
            c.drawCircle(cx, cy, r, fill);
            fill.setShader(null);
            // outer edge
            stroke.setStrokeWidth(3f);
            stroke.setColor(Colors.scale(tape, 0.45f));
            stroke.setAlpha(200);
            c.drawCircle(cx, cy, r - 1.5f, stroke);
        }

        /** Tape from each pack's outer edge to its roller, then along the head edge between the rollers. */
        private void drawStrands(Canvas c, float r0, float r1) {
            stroke.setColor(Colors.scale(pal[0], 0.7f));
            stroke.setAlpha(235);
            stroke.setStrokeWidth(3.2f);
            float rollR = 0.3f * pxcm;
            float headX = rollers[0][0] + 2 * rollR + 2;
            float midY = (hubPos[0][1] + hubPos[1][1]) / 2f;
            for (int i = 0; i < 2; i++) {
                float cx = hubPos[i][0], cy = hubPos[i][1], r = i == 0 ? r0 : r1;
                float px = rollers[i][0], py = rollers[i][1];
                float dx = px - cx, dy = py - cy, d = (float) Math.hypot(dx, dy);
                if (d <= r) continue;
                double th = Math.atan2(dy, dx), al = Math.acos(r / d);
                float ax = cx + r * (float) Math.cos(th + al), ay = cy + r * (float) Math.sin(th + al);
                float bx = cx + r * (float) Math.cos(th - al), by = cy + r * (float) Math.sin(th - al);
                boolean useA = Math.abs(ay - midY) > Math.abs(by - midY);
                c.drawLine(useA ? ax : bx, useA ? ay : by, px, py, stroke);
            }
            c.drawLine(headX, rollers[0][1], headX, rollers[1][1], stroke);
        }

        // ---------------- label ----------------
        private void drawLabel(Canvas c) {
            String t1, t2, t3;
            if (!hasAccess) { t1 = "Open Clear Walkman"; t2 = "and allow notification access"; t3 = ""; }
            else if (title.isEmpty()) { t1 = "Nothing playing"; t2 = "Press play in HiBy Music"; t3 = ""; }
            else { t1 = title; t2 = artist; t3 = album; }
            boolean cover = art != null && hasAccess && !title.isEmpty();
            float x0 = strip[0], y0 = strip[1], x1 = strip[2], y1 = strip[3];
            float sw = x1 - x0;
            float badge = trackNo > 0 ? 150 : 0;
            // rotated frame: x runs up the strip from its bottom, y runs across it; text reads bottom-to-top
            c.save();
            c.translate(x0, y1);
            c.rotate(-90);
            float len = (y1 - y0) - (cover ? 420 : 0);           // the cover sits at the far end
            float tStart = badge, tLen = len - badge;
            Typeface hand = Typeface.create("casual", Typeface.BOLD), handN = Typeface.create("casual", Typeface.NORMAL);
            Typeface print = Typeface.create("sans-serif-condensed", Typeface.NORMAL);
            String[] lines = {t1, t2, t3};
            Typeface[] tf = {hand, handN, print};
            float[] size = {50, 36, 26};
            int[] col = {Color.rgb(25, 30, 70), Color.rgb(60, 66, 105), pal[3]};
            float total = 0;
            for (int i = 0; i < 3; i++) {
                text.setTypeface(tf[i]);
                float s = size[i];
                text.setTextSize(s);
                while (s > 16 && text.measureText(lines[i]) > tLen - 50) { s -= 2; text.setTextSize(s); }
                size[i] = s;
                total += s * 1.38f;
            }
            float y = (sw - total) / 2f;
            Random rnd = new Random(title.hashCode());
            float titleStart = 0, titleEnd = 0, titleBase = 0, artistEnd = 0, artistBase = 0;
            stroke.setColor(Color.argb(80, 110, 100, 90));
            stroke.setStrokeWidth(2.5f);
            float ly = y;
            for (int i = 0; i < 3; i++) {                        // ruled lines
                ly += size[i];
                c.drawLine(20, ly + 6, len - 20, ly + 6, stroke);
                ly += size[i] * 0.38f;
            }
            text.clearShadowLayer();
            for (int i = 0; i < 3; i++) {
                y += size[i];
                if (!lines[i].isEmpty()) {
                    text.setTypeface(tf[i]);
                    text.setTextSize(size[i]);
                    text.setColor(col[i]);
                    String s = TextUtils.ellipsize(lines[i], new TextPaint(text), tLen - 50, TextUtils.TruncateAt.END).toString();
                    float tw = text.measureText(s);
                    float tx = tStart + (tLen - tw) / 2f;
                    c.drawText(s, tx, y, text);
                    if (i == 0) { titleStart = tx; titleEnd = tx + tw; titleBase = y; }
                    if (i == 1) { artistEnd = tx + tw; artistBase = y; }
                }
                y += size[i] * 0.38f;
            }
            if (!title.isEmpty() && hasAccess) {
                Doodles.draw(c, rnd, titleStart, titleEnd, titleBase, artistEnd, artistBase, len, pal[3]);
                if (trackNo > 0) Doodles.trackBadge(c, rnd, trackNo, 75, sw / 2f, pal[3]);
            }
            c.restore();
            if (cover) drawTapedCover(c);
        }

        // ---------------- album cover held on with masking tape ----------------
        private static final float COVER = 330;
        private Bitmap coverBmp, coverFor;
        private String coverTitle;
        private float coverTilt;
        private final Path[] tapes = new Path[2];
        private final float[][] tapeSpecks = new float[2][];

        /** Builds the crooked angle and torn tape; seeded by the title so a song always looks the same. */
        private void prepareCover() {
            coverFor = art;
            coverTitle = title;
            coverBmp = Bitmap.createScaledBitmap(art.copy(Bitmap.Config.ARGB_8888, false), (int) COVER, (int) COVER, true);
            Random rnd = new Random(title.hashCode() * 31L + 5);
            coverTilt = -90f + (rnd.nextFloat() * 14f - 7f);
            float[][] corners = {{-COVER / 2, -COVER / 2}, {COVER / 2, COVER / 2}};
            for (int t = 0; t < 2; t++) {
                float len = 150 + rnd.nextFloat() * 35, wid = 46 + rnd.nextFloat() * 10;
                float ang = (float) Math.toRadians(-45 + rnd.nextFloat() * 28 - 14);
                float ca = (float) Math.cos(ang), sa = (float) Math.sin(ang);
                float ox = corners[t][0], oy = corners[t][1];
                Path p = new Path();
                int n = 7;
                for (int i = 0; i <= n; i++) {
                    float x = -len / 2 + rnd.nextFloat() * 14 - 7, yy = -wid / 2 + wid * i / n;
                    if (i == 0) p.moveTo(ox + x * ca - yy * sa, oy + x * sa + yy * ca);
                    else p.lineTo(ox + x * ca - yy * sa, oy + x * sa + yy * ca);
                }
                for (int i = 0; i <= n; i++) {
                    float x = len / 2 + rnd.nextFloat() * 14 - 7, yy = wid / 2 - wid * i / n;
                    p.lineTo(ox + x * ca - yy * sa, oy + x * sa + yy * ca);
                }
                p.close();
                tapes[t] = p;
                int count = (int) (len * wid / 60);
                float[] pts = new float[count * 2];
                for (int i = 0; i < count; i++) {
                    float x = (rnd.nextFloat() - 0.5f) * len * 0.92f, yy = (rnd.nextFloat() - 0.5f) * wid * 0.9f;
                    pts[2 * i] = ox + x * ca - yy * sa;
                    pts[2 * i + 1] = oy + x * sa + yy * ca;
                }
                tapeSpecks[t] = pts;
            }
        }

        private void drawTapedCover(Canvas c) {
            if (coverFor != art || coverBmp == null || !title.equals(coverTitle)) prepareCover();
            float cx = (strip[0] + strip[2]) / 2f + 10, cy = strip[1] + 200;
            c.save();
            c.translate(cx, cy);
            c.rotate(coverTilt);
            fill.setStyle(Paint.Style.FILL);
            fill.setShader(null);
            fill.setColor(Color.BLACK);
            fill.setShadowLayer(14, 6, 10, Color.argb(140, 0, 0, 0));
            c.drawRect(-COVER / 2, -COVER / 2, COVER / 2, COVER / 2, fill);
            fill.clearShadowLayer();
            c.drawBitmap(coverBmp, -COVER / 2, -COVER / 2, bmp);
            fill.setColor(Color.argb(205, 236, 226, 196));
            fill.setShadowLayer(4, 2, 3, Color.argb(60, 0, 0, 0));
            stroke.setColor(Color.argb(120, 205, 192, 155));
            stroke.setStrokeWidth(1.6f);
            for (int t = 0; t < 2; t++) {
                c.drawPath(tapes[t], fill);
                c.drawPoints(tapeSpecks[t], stroke);
            }
            fill.clearShadowLayer();
            c.restore();
        }

        // ---------------- paused ----------------
        private void drawPaused(Canvas c, int w, int h, float scale) {
            fill.setShader(null);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(Color.argb(80, 0, 0, 0));
            c.drawRect(-2000, -2000, srcW + 2000, srcH + 2000, fill);   // dim everything a little
            float cx = (hubPos[0][0] + rollers[0][0]) / 2f + 40, cy = (hubPos[0][1] + hubPos[1][1]) / 2f;
            Random rnd = new Random(42);
            c.save();
            c.translate(cx, cy);
            c.rotate(-90 - 9);
            int ink = Color.argb(215, 214, 40, 48);
            text.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
            text.setTextSize(92);
            text.setLetterSpacing(0.12f);
            text.setColor(ink);
            String s = "PAUSED";
            float tw = text.measureText(s);
            int layer = c.saveLayer(-tw / 2 - 40, -110, tw / 2 + 40, 60, null);
            c.drawText(s, -tw / 2, 0, text);
            stroke.setColor(ink);
            stroke.setStrokeWidth(8);
            c.drawRoundRect(new RectF(-tw / 2 - 26, -96, tw / 2 + 26, 32), 12, 12, stroke);
            // worn rubber stamp: knock out specks of ink
            fill.setBlendMode(BlendMode.DST_OUT);
            fill.setColor(Color.argb(255, 0, 0, 0));
            for (int i = 0; i < 260; i++) {
                c.drawCircle(-tw / 2 - 30 + rnd.nextFloat() * (tw + 60), -100 + rnd.nextFloat() * 136,
                        0.8f + rnd.nextFloat() * 3.2f, fill);
            }
            fill.setBlendMode(null);
            c.restoreToCount(layer);
            text.setLetterSpacing(0f);
            c.restore();
        }
    }
}
