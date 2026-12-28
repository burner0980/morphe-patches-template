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
    static volatile boolean buildingDeck, djChangingTrack;
    static volatile Tap deckTap;
    static volatile long automaticAt = -10_000;
    private static WeakReference<Object> factory = new WeakReference<>(null);
    private static Mixer mixer;

    public static void onFactory(Object f) { factory = new WeakReference<>(f); }

    private static boolean startedFresh;

    /**
     * Once per app process: forget the last session's songs and empty the log. The player
     * can be rebuilt while the app is running, and that must not wipe anything.
     */
    private static void freshStart(Application app) {
        if (startedFresh) return;
        startedFresh = true;
        app.getSharedPreferences("qobuz_dj_session", android.content.Context.MODE_PRIVATE)
                .edit().clear().apply();
        DjLog.clear();
    }

    public static void onPlayer(Object player) {
        try {
            Object f = factory.get();
            if (f == null) return;
            Application app = (Application) Qobuz.field(f, "a");
            DjLog.init(app);
            freshStart(app);
            DjLog.i("--- DJ 2.0 started ---");
            if (mixer != null) mixer.stop();
            mixer = new Mixer(app, f, player);
            mixer.start();
        } catch (Throwable t) {
            DjLog.e("start failed", t);
        }
    }

    /**
     * Qobuz only moves its queue on when a track changes by itself (reason 1), so the
     * DJ's own Next (reason 2) is reported that way.
     */
    public static int transitionReason(int reason) {
        if (djChangingTrack && reason == 2) reason = 1;
        if (reason == 1) automaticAt = SystemClock.elapsedRealtime();
        return reason;
    }

    public static void onQueueController(Object controller) { AutoFill.controller = controller; }

    public static void onPlaybackSettings(Object store) { AutoFill.settings = store; }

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
            DjLog.e("audio tap failed", t);
        }
    }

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
