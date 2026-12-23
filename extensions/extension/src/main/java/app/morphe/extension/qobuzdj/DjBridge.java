package app.morphe.extension.qobuzdj;

import android.app.Application;
import android.os.SystemClock;

import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/** Entry points called from the patched bytecode. None of them may throw. */
@SuppressWarnings("unused")
public final class DjBridge {
    static final class Tap {
        final BeatAnalyzer beats = new BeatAnalyzer();
        boolean deck;
        volatile int session;
        volatile long fedAt, positionUs = Long.MIN_VALUE, positionAt;
    }

    private static final Map<Object, Tap> taps = Collections.synchronizedMap(new WeakHashMap<>());
    static volatile boolean buildingDeck;
    static volatile Tap deckTap;
    private static WeakReference<Object> factory = new WeakReference<>(null);
    private static DjEngine engine;

    public static void onFactory(Object f) {
        factory = new WeakReference<>(f);
    }

    public static void onPlayer(Object player) {
        try {
            Object f = factory.get();
            if (f == null) return;
            if (engine != null) engine.stop();
            DjLog.init((Application) Qobuz.field(f, "a"));
            DjLog.i("--- DJ started ---");
            engine = new DjEngine((Application) Qobuz.field(f, "a"), f, player);
            engine.start();
        } catch (Throwable t) {
            DjLog.e("start failed", t);
        }
    }

    public static void onQueueController(Object controller) {
        DjEngine.queueController = controller;
    }

    public static void onPlayNext(java.util.List<?> items) {
        try {
            DjEngine.userPlayNext(items.size());
        } catch (Throwable t) {
            DjLog.e("pin failed", t);
        }
    }

    public static void onQueueMove(int from, int to) {
        try {
            DjEngine.userMoved(from);
        } catch (Throwable t) {
            DjLog.e("pin failed", t);
        }
    }

    /** Qobuz is turning a queue item into player metadata. */
    public static void onQueueItem(Object item) {
        try {
            // a = queue id (the player's media id), w = release date
            Years.note((String) Qobuz.field(item, "a"), (String) Qobuz.field(item, "w"));
        } catch (Throwable t) {
            DjLog.e("no release date", t);
        }
    }

    static volatile boolean djChangingTrack;

    /**
     * Qobuz only moves its queue on when a track changes by itself (reason 1). The DJ
     * changes tracks with a seek (reason 2), so report its own seeks as automatic.
     */
    public static int transitionReason(int reason) {
        if (djChangingTrack && reason == 2) {
            DjLog.i("song change passed to Qobuz as automatic");
            return 1;
        }
        return reason;
    }

    public static void onSink(Object sink) {
        Tap tap = new Tap();
        tap.deck = buildingDeck;
        if (tap.deck) deckTap = tap;
        taps.put(sink, tap);
    }

    public static void onBuffer(Object sink, int units, long pts, ByteBuffer buffer) {
        try {
            Tap tap = taps.get(sink);
            if (tap == null) return;
            long now = SystemClock.elapsedRealtime();
            tap.fedAt = now;
            tap.session = Qobuz.sessionId(sink);
            if (now - tap.positionAt > 100) {
                long position = Qobuz.sinkPositionUs(sink);
                if (position != Long.MIN_VALUE) {
                    tap.positionUs = position;
                    tap.positionAt = now;
                }
            }
            int[] f = Qobuz.format(sink);
            if (f != null) tap.beats.add(buffer, pts, f[0], f[1], f[2]);
        } catch (Throwable t) {
            DjLog.e("tap failed", t);
        }
    }

    /** The tap of the audible player: the most recently fed one that is not the second deck. */
    static Tap mainTap() {
        Tap best = null;
        synchronized (taps) {
            for (Tap t : taps.values()) {
                if (!t.deck && (best == null || t.fedAt > best.fedAt)) best = t;
            }
        }
        return best;
    }
}
