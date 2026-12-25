package app.morphe.extension.qobuzdj;

import android.os.SystemClock;

/**
 * When a single-song queue runs out, switches on Qobuz's own autoplay, which adds songs
 * based on what is playing. Playlists and albums are left to end as usual. It never
 * edits the queue itself, and leaves your autoplay setting alone.
 */
final class AutoFill {
    static volatile Object controller; // Qobuz's MediaQueueController
    static volatile Object settings;   // Qobuz's playback settings store

    private boolean switchedOn; // autoplay is on because of us
    private String waitingFor;
    private long since;
    private boolean reported;

    /** Only queues started from a lone song qualify; anything unrecognised is left alone. */
    static boolean singleSong(String containerType, String playlistId) {
        if (playlistId != null && !playlistId.isEmpty() && !playlistId.equals("0")) return false;
        if (containerType == null) return false;
        String type = containerType.trim().toUpperCase(java.util.Locale.ROOT).replace(' ', '_');
        return type.isEmpty() || type.equals("TRACK") || type.equals("SEARCH_RESULT")
                || type.equals("PLAY_HISTORY") || type.equals("RADIO_TRACK")
                || type.equals("AUTOPLAY") || type.equals("NONE");
    }

    void update(Object player, Object item, boolean enabled) {
        if (controller == null || settings == null) return;
        String type = Qobuz.extra(item, "CONTAINER_TYPE");
        boolean single = singleSong(type, Qobuz.extra(item, "PLAYLIST_ID"));
        if (switchedOn && (!single || !enabled)) {
            switchedOn = false;
            if (!userAutoplay()) {
                DjLog.i("auto-add off: " + (enabled ? "this is a " + type + " queue" : "disabled"));
                set(false);
            }
        }
        if (!enabled || !single || Qobuz.repeatMode(player) != 0 || Qobuz.upcoming(player) != null) {
            waitingFor = null;
            return;
        }
        if (userAutoplay()) return; // Qobuz is already doing this
        String id = Qobuz.id(item);
        long now = SystemClock.elapsedRealtime();
        if (!id.equals(waitingFor)) {
            waitingFor = id;
            since = now;
            reported = false;
        } else if (since > 0 && now - since > 8_000) {
            // The queue has stayed empty, so this is not just a slow load.
            DjLog.i("queue is empty (" + type + "): switching on Qobuz autoplay");
            since = -now;
            switchedOn = true;
            set(true);
        } else if (since < 0 && !reported && now + since > 30_000) {
            reported = true;
            DjLog.i("autoplay has not added anything after 30 s");
        }
    }

    private boolean userAutoplay() {
        return Boolean.TRUE.equals(Qobuz.call(Qobuz.field(settings, "f"), "getValue"));
    }

    private void set(boolean on) {
        Qobuz.call(controller, "C", new Class<?>[]{boolean.class}, on);
    }
}
