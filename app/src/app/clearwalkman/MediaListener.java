package app.clearwalkman;

import android.app.Notification;
import android.content.ComponentName;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.media.session.MediaSession;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
import java.util.List;

/**
 * Lets Android show the wallpaper which song is playing. Only music-player notifications (those
 * that carry a media session) are looked at, and only for their cover picture: some players, such
 * as Poweramp, put the cover in their notification but not in the song info they share.
 * After a restart Android can start the wallpaper before this listener is connected; the wallpaper
 * registers here to be told when the connection is ready, and asks for a rebind if it drops.
 */
public class MediaListener extends NotificationListenerService {
    private static final List<Runnable> onConnected = new ArrayList<>();
    private static final List<Runnable> onMediaNotification = new ArrayList<>();
    private static MediaListener instance;

    static synchronized void addConnectedListener(Runnable r) { if (!onConnected.contains(r)) onConnected.add(r); }
    static synchronized void removeConnectedListener(Runnable r) { onConnected.remove(r); }
    static synchronized void addArtListener(Runnable r) { if (!onMediaNotification.contains(r)) onMediaNotification.add(r); }
    static synchronized void removeArtListener(Runnable r) { onMediaNotification.remove(r); }

    private static synchronized List<Runnable> snapshot(List<Runnable> l) { return new ArrayList<>(l); }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        instance = this;
        for (Runnable r : snapshot(onConnected)) r.run();
    }

    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        instance = null;
        try { requestRebind(new ComponentName(this, MediaListener.class)); } catch (Exception ignored) { }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sessionOf(sbn) == null) return;          // not a music player: ignore
        for (Runnable r : snapshot(onMediaNotification)) r.run();
    }

    private static MediaSession.Token sessionOf(StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        if (n == null || n.extras == null) return null;
        Object t = n.extras.getParcelable(Notification.EXTRA_MEDIA_SESSION);
        return t instanceof MediaSession.Token ? (MediaSession.Token) t : null;
    }

    /** The cover shown in the music notification of this session (or, failing that, this app). */
    static Bitmap coverFor(MediaSession.Token token, String pkg) {
        MediaListener l = instance;
        if (l == null) return null;
        StatusBarNotification[] all;
        try { all = l.getActiveNotifications(); } catch (Exception e) { return null; }
        if (all == null) return null;
        StatusBarNotification byPkg = null;
        for (StatusBarNotification sbn : all) {
            MediaSession.Token t = sessionOf(sbn);
            if (t == null) continue;
            if (token != null && token.equals(t)) return picture(l, sbn.getNotification());
            if (byPkg == null && pkg != null && pkg.equals(sbn.getPackageName())) byPkg = sbn;
        }
        return byPkg != null ? picture(l, byPkg.getNotification()) : null;
    }

    private static Bitmap picture(NotificationListenerService ctx, Notification n) {
        try {
            Icon ic = n.getLargeIcon();
            if (ic != null) {
                Bitmap b = toBitmap(ic.loadDrawable(ctx));
                if (b != null) return b;
            }
            Bundle x = n.extras;
            Object o = x.get(Notification.EXTRA_LARGE_ICON);
            if (o instanceof Bitmap) return (Bitmap) o;
            if (o instanceof Icon) return toBitmap(((Icon) o).loadDrawable(ctx));
            o = x.get(Notification.EXTRA_PICTURE);
            if (o instanceof Bitmap) return (Bitmap) o;
        } catch (Exception ignored) { }
        return null;
    }

    private static Bitmap toBitmap(Drawable d) {
        if (d == null) return null;
        if (d instanceof BitmapDrawable && ((BitmapDrawable) d).getBitmap() != null) return ((BitmapDrawable) d).getBitmap();
        int w = d.getIntrinsicWidth(), h = d.getIntrinsicHeight();
        if (w <= 0 || h <= 0) return null;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        d.setBounds(0, 0, w, h);
        d.draw(c);
        return b;
    }
}
