package app.clearwalkman;

import android.content.ComponentName;
import android.service.notification.NotificationListenerService;

import java.util.ArrayList;
import java.util.List;

/**
 * Needed only so Android lets the wallpaper see which song is playing (no notifications are read).
 * After a restart Android can start the wallpaper before this listener is connected; the wallpaper
 * registers here to be told when the connection is ready, and asks for a rebind if it drops.
 */
public class MediaListener extends NotificationListenerService {
    private static final List<Runnable> onConnected = new ArrayList<>();

    static synchronized void addConnectedListener(Runnable r) { if (!onConnected.contains(r)) onConnected.add(r); }

    static synchronized void removeConnectedListener(Runnable r) { onConnected.remove(r); }

    private static synchronized List<Runnable> snapshot() { return new ArrayList<>(onConnected); }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        for (Runnable r : snapshot()) r.run();
    }

    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        try { requestRebind(new ComponentName(this, MediaListener.class)); } catch (Exception ignored) { }
    }
}
