package app.morphe.extension.qobuzdj;

import android.app.Application;
import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

/**
 * Deck A is Qobuz's own player, so the queue, notification and UI keep working.
 * Deck B first listens ahead to the next track, then takes over the tail of the
 * current one while A jumps to the next track and fades in.
 */
final class DjEngine implements Runnable {
    private enum State { IDLE, SCOUT, TAIL, SCOUTED, SYNC, FADE, RECOVER, SKIP }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Application app;
    private final Object factory, a;
    private Object b, nextItem;
    private State state = State.IDLE;
    private String currentId, nextId;
    private BeatAnalyzer.Grid in; // next track, anchorUs relative to its start
    private double outPeriod, outAnchor, inPeriod; // media milliseconds
    private float speed = 1, bSpeed = 1, volume = 1;
    private long fadeMs, faded, lastTick, fadeStarted;
    private boolean nudged, stopped;
    private int errors, nextIndex = -1, expected = -1;
    private final ShuffleMemory memory;
    private String naturalId;
    private long endMs, leadMs, tailFrom; // where this track's sound ends, next one's starts

    DjEngine(Application app, Object factory, Object player) {
        this.app = app;
        this.factory = factory;
        this.a = player;
        this.memory = new ShuffleMemory(app);
    }

    void start() { handler.postDelayed(this, 1000); }

    void stop() {
        stopped = true;
        handler.removeCallbacks(this);
        reset();
    }

    @Override public void run() {
        if (stopped) return;
        try {
            tick();
        } catch (Throwable t) {
            Log.e("QobuzDJ", "mixing failed", t);
            reset();
            if (++errors >= 3) return; // give up and leave normal playback alone
        }
        boolean busy = state == State.SYNC || state == State.FADE || state == State.RECOVER;
        handler.postDelayed(this, busy ? 40 : 500);
    }

    private void tick() {
        long now = SystemClock.elapsedRealtime();
        long dt = now - lastTick;
        lastTick = now;
        if (state == State.FADE) { fade(dt); return; }
        if (state == State.RECOVER) { recover(dt); return; }

        String id = Qobuz.id(Qobuz.currentItem(a));
        if (id == null || !id.equals(currentId)) {
            int arrived = id == null ? -1 : Qobuz.index(a);
            int wanted = expected; // reset() clears it
            reset();
            if (id == null) return;
            // The queue moved on by itself (or Next was pressed) to a track already heard.
            if (arrived == wanted && Qobuz.shuffle(a) && memory.contains(id)) {
                int better = memory.pick(a);
                if (better >= 0 && !memory.contains(Qobuz.id(Qobuz.itemAt(a, better)))) {
                    expected = -1;
                    Qobuz.seekTo(a, better, 0);
                    return;
                }
            }
            currentId = id;
            memory.add(id);
            expected = Qobuz.naturalNext(a);
            return;
        }
        expected = Qobuz.naturalNext(a);
        long duration = Qobuz.duration(a), position = Qobuz.position(a);
        boolean playing = Qobuz.state(a) == 3 && Qobuz.playWhenReady(a);
        if (duration < 90_000) return; // also covers unknown duration
        long remaining = (endMs > 0 ? endMs : duration) - position;

        if (state != State.IDLE && duration - position > 120_000) { reset(); currentId = id; return; }
        if (!playing) {
            if (b != null) Qobuz.setPlayWhenReady(b, false);
            return;
        }

        switch (state) {
            case IDLE:
                if (remaining <= 110_000 && remaining > 50_000) scout();
                break;
            case SCOUT:
                Qobuz.setPlayWhenReady(b, true);
                if (Qobuz.position(b) >= 16_000 || remaining < 55_000) finishScout();
                break;
            case TAIL:
                Qobuz.setPlayWhenReady(b, true);
                if (Qobuz.state(b) == 4 || remaining < 28_000) finishTail(duration);
                break;
            case SCOUTED:
                if (!stillNext()) { reset(); currentId = id; break; }
                if (remaining <= 22_000) arm(position, remaining);
                break;
            case SYNC:
                sync(position, remaining);
                break;
            default:
                break;
        }
    }

    private void scout() {
        nextIndex = memory.pick(a);
        nextItem = Qobuz.itemAt(a, nextIndex);
        naturalId = Qobuz.id(Qobuz.itemAt(a, Qobuz.naturalNext(a)));
        if (nextItem == null || usbOutput() || gaplessAlbum()) { state = State.SKIP; return; }
        nextId = Qobuz.id(nextItem);
        DjBridge.deckTap = null;
        DjBridge.buildingDeck = true;
        try {
            b = Qobuz.newDeck(factory);
        } finally {
            DjBridge.buildingDeck = false;
        }
        Qobuz.noAudioFocus(b, a);
        Qobuz.setVolume(b, 0);
        Qobuz.setItem(b, nextItem);
        Qobuz.prepare(b);
        Qobuz.setPlayWhenReady(b, true);
        state = State.SCOUT;
    }

    /** Albums played in order (live, classical, concept albums) keep their gapless joins. */
    private boolean gaplessAlbum() {
        String album = Qobuz.album(Qobuz.currentItem(a));
        return !Qobuz.shuffle(a) && album != null && album.equals(Qobuz.album(nextItem));
    }

    private boolean stillNext() {
        String natural = Qobuz.id(Qobuz.itemAt(a, Qobuz.naturalNext(a)));
        return natural != null && natural.equals(naturalId)
                && nextId.equals(Qobuz.id(Qobuz.itemAt(a, nextIndex)));
    }

    private void finishScout() {
        DjBridge.Tap tap = DjBridge.deckTap;
        in = null;
        leadMs = 0;
        if (tap != null && tap.beats.firstPts != Long.MIN_VALUE) {
            long first = tap.beats.firstPts;
            long lead = tap.beats.leadingSilenceUs();
            if (lead > 300_000) leadMs = lead / 1000 - 100;
            BeatAnalyzer.Grid g = tap.beats.analyze(first + 500_000, first + 16_000_000);
            if (g != null) in = new BeatAnalyzer.Grid(g.periodUs, g.anchorUs - first);
        }
        Qobuz.setPlayWhenReady(b, false);
        Qobuz.setItem(b, Qobuz.currentItem(a));
        tailFrom = Qobuz.duration(a) - 30_000;
        Qobuz.seek(b, tailFrom);
        if (tap != null) tap.beats.reset();
        Qobuz.prepare(b);
        state = State.TAIL;
    }

    /** Finds where this track goes quiet, having played its last 30 seconds silently. */
    private void finishTail(long duration) {
        DjBridge.Tap tap = DjBridge.deckTap;
        endMs = 0;
        // Trim only after hearing the whole tail. All silence means leave the track alone.
        if (tap != null && Qobuz.state(b) == 4) {
            long last = tap.beats.lastSoundOffsetUs();
            if (last >= 0) endMs = Math.min(duration, tailFrom + last / 1000 + 200);
        }
        Qobuz.setPlayWhenReady(b, false);
        state = State.SCOUTED;
    }

    private void arm(long position, long remaining) {
        outPeriod = inPeriod = 0;
        speed = 1;
        fadeMs = 6000;
        DjBridge.Tap tap = DjBridge.mainTap();
        if (in != null && tap != null && tap.positionUs != Long.MIN_VALUE) {
            long played = tap.positionUs + (SystemClock.elapsedRealtime() - tap.positionAt) * 1000;
            // Never read past this track's end: the sink may already hold the next one.
            BeatAnalyzer.Grid out = tap.beats.analyze(played - 25_000_000, played + (remaining - 200) * 1000);
            if (out != null) {
                // Allow half and double time, but never stretch more than 8%.
                double chosen = 0;
                for (double multiple : new double[]{0.5, 1, 2}) {
                    double s = in.periodUs * multiple / out.periodUs;
                    if (chosen == 0 || Math.abs(s - 1) < Math.abs(chosen - 1)) chosen = s;
                }
                if (Math.abs(chosen - 1) <= 0.08) {
                    speed = (float) chosen;
                    outPeriod = out.periodUs / 1000;
                    outAnchor = position + (out.anchorUs - played) / 1000.0;
                    inPeriod = in.periodUs / 1000;
                    fadeMs = Math.max(6000, Math.min(12_000, Math.round(16 * outPeriod)));
                }
            }
        }
        Qobuz.seek(b, position + 150);
        Qobuz.setPlayWhenReady(b, true);
        bSpeed = 1;
        state = State.SYNC;
    }

    private void sync(long position, long remaining) {
        if (!stillNext()) { String id = currentId; reset(); currentId = id; return; }
        Qobuz.setPlayWhenReady(b, true);
        boolean ready = Qobuz.state(b) == 3;
        long drift = Qobuz.position(b) - position;
        if (ready && Math.abs(drift) > 250) {
            Qobuz.seek(b, position + 150);
        } else if (ready) {
            setB(1 - clamp(drift / 1000f, 0.05f));
        }
        if (remaining > fadeMs + 500) return;
        if (!ready || Math.abs(drift) > 120) {
            if (remaining < 3000) state = State.SKIP; // could not line up: play through
            return;
        }
        boolean onBeat = outPeriod == 0 || untilBeat(position, outAnchor, outPeriod, 1) < 60;
        if (!onBeat && remaining > fadeMs - outPeriod) return;

        // Hand over: B carries the old track, A starts the new one.
        setB(1);
        volume = Qobuz.volume(a);
        Qobuz.setVolume(b, volume);
        Qobuz.setVolume(a, 0);
        Qobuz.setSpeed(a, speed);
        Qobuz.seekTo(a, nextIndex, leadMs);
        memory.add(nextId);
        fadeMs = Math.min(fadeMs, remaining);
        faded = 0;
        nudged = false;
        fadeStarted = SystemClock.elapsedRealtime();
        state = State.FADE;
    }

    private void fade(long dt) {
        boolean play = Qobuz.playWhenReady(a);
        Qobuz.setPlayWhenReady(b, play);
        String id = Qobuz.id(Qobuz.currentItem(a));
        if (id == null || !id.equals(nextId)) { reset(); return; } // user skipped
        if (!play) return;
        if (Qobuz.state(a) != 3) {
            if (SystemClock.elapsedRealtime() - fadeStarted > 15_000) reset();
            return; // B keeps playing while A buffers
        }
        if (outPeriod > 0) phaseLock();
        faded += dt;
        double t = Math.min(1, faded / (double) fadeMs);
        Qobuz.setVolume(a, (float) (volume * Math.sin(t * Math.PI / 2)));
        Qobuz.setVolume(b, (float) (volume * Math.cos(t * Math.PI / 2)));
        if (t >= 1) {
            releaseDeck();
            faded = 0;
            state = State.RECOVER;
        }
    }

    private void phaseLock() {
        long posA = Qobuz.position(a);
        double wall = outPeriod / Math.max(1, Math.round(outPeriod * speed / inPeriod));
        double nextA = untilBeat(posA, in.anchorUs / 1000.0, inPeriod, speed);
        double nextB = untilBeat(Qobuz.position(b), outAnchor, outPeriod, 1);
        double error = nextA - nextB; // positive: the new track is late
        error -= wall * Math.round(error / wall);
        if (!nudged && faded < 500 && Math.abs(error) > 60) {
            nudged = true; // one jump while the new track is still nearly silent
            Qobuz.seek(a, Math.max(0, posA + Math.round(error * speed)));
            return;
        }
        Qobuz.setSpeed(a, speed * (1 + clamp((float) (error / 2000), 0.02f)));
    }

    /** Eases the new track back to its real tempo over eight seconds. */
    private void recover(long dt) {
        if (!nextId.equals(Qobuz.id(Qobuz.currentItem(a)))) { reset(); return; } // user skipped
        if (speed == 1 && outPeriod == 0) { finish(); return; }
        faded += dt;
        float t = Math.min(1f, faded / 8000f);
        Qobuz.setSpeed(a, speed + (1 - speed) * t);
        if (t >= 1) finish();
    }

    /** Wall-clock milliseconds until the next beat of a track playing at the given rate. */
    private static double untilBeat(long position, double anchor, double period, float rate) {
        double d = (anchor - position) % period;
        return (d < 0 ? d + period : d) / rate;
    }

    private static float clamp(float v, float limit) { return Math.max(-limit, Math.min(limit, v)); }

    private void setB(float value) {
        if (Math.abs(value - bSpeed) < 0.005f && value != 1) return;
        if (value != bSpeed) Qobuz.setSpeed(b, value);
        bSpeed = value;
    }

    /** USB DACs may be opened exclusively, so a second deck is not safe there. */
    private boolean usbOutput() {
        AudioManager audio = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (d.getType() == AudioDeviceInfo.TYPE_USB_DEVICE || d.getType() == AudioDeviceInfo.TYPE_USB_HEADSET) {
                return true;
            }
        }
        return false;
    }

    private void releaseDeck() {
        Object deck = b;
        b = null;
        bSpeed = 1;
        if (deck != null) Qobuz.release(deck);
    }

    private void finish() {
        state = State.IDLE;
        currentId = null;
        expected = -1;
        endMs = 0;
    }

    private void reset() {
        boolean touched = state == State.FADE || state == State.RECOVER;
        finish();
        try {
            if (touched) {
                Qobuz.setVolume(a, volume);
                Qobuz.setSpeed(a, 1);
            }
            releaseDeck();
        } catch (Throwable t) {
            Log.w("QobuzDJ", "cleanup failed", t);
        }
    }
}
