package app.morphe.extension.qobuzdj;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/**
 * Crossfades from each song into the one Qobuz has lined up. A second, silent player
 * checks that song first, then carries the old song's tail while the main player moves on.
 */
final class Mixer implements Runnable {
    private enum State { IDLE, HEAD, TAIL, READY, SYNC, SWAP, FADE, RECOVER, OFF }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final DjSettings settings;
    private final History history;
    private final Object factory, a;
    private Object b, nextItem;
    private State state = State.IDLE;
    private String currentId, nextId;
    private BeatAnalyzer.Grid in; // next song, anchor relative to its start
    private double outPeriod, outAnchor, inPeriod; // media milliseconds
    private float speed = 1, bSpeed = 1, volume = 1, loud;
    private long endMs, leadMs, tailFrom, fadeMs, fadeFor, faded, lastTick, fadeStarted;
    private boolean nudged, stopped;
    private int errors, skips;
    private String skipping;  // id of a repeat waiting to be skipped
    private long skippingSince;
    private float heldVolume; // the volume to restore if it cannot be skipped
    private final AutoFill autoFill = new AutoFill();
    private boolean rescued, retried; // safety net used during this change
    private final Levels levels;
    private boolean levelled;     // we have changed the main player's volume
    private float outVolume = 1;  // the old song's volume during a blend
    private double outPhrase = -1; // media time of a beat that starts a phrase
    private long startLatency = 360, swapStarted; // time for the next song to become audible
    private BassSwap bassOld, bassNew;
    private float speedA = 1; // last tempo sent to the main player
    private long nextLength;  // of the upcoming song, 0 if unknown
    private long outroMs;     // how long this song winds down for, 0 if unknown

    Mixer(Application app, Object factory, Object player) {
        this.settings = new DjSettings(app);
        this.history = new History(app);
        this.levels = new Levels(app);
        this.factory = factory;
        this.a = player;
    }

    void start() { handler.postDelayed(this, 1000); }

    void stop() {
        stopped = true;
        handler.removeCallbacks(this);
        stopSkipping();
        reset();
    }

    @Override public void run() {
        if (stopped) return;
        try {
            tick();
        } catch (Throwable t) {
            DjLog.e("mixing failed", t);
            reset();
            if (++errors >= 3) {
                DjLog.i("three errors: DJ is off until the app restarts");
                return;
            }
        }
        boolean busy = state == State.SYNC || state == State.SWAP || state == State.FADE;
        handler.postDelayed(this, busy ? 40 : 500);
    }

    private void tick() {
        long now = SystemClock.elapsedRealtime(), dt = now - lastTick;
        lastTick = now;
        if (state == State.SWAP) { swap(dt); return; }
        if (state == State.FADE) { fade(dt); return; }
        if (state == State.RECOVER) { recover(dt); return; }

        Object item = Qobuz.currentItem(a);
        String id = Qobuz.id(item);
        if (id == null || !id.equals(currentId)) {
            reset();
            stopSkipping();
            if (id != null && Qobuz.name(item).startsWith("'null'")) return; // still loading
            currentId = id;
            if (id != null) arrived(item);
            return;
        }
        if (skipping != null) {
            skipWhenPossible();
            return;
        }
        // A song counts as played after ten seconds.
        long position = Qobuz.position(a), duration = Qobuz.duration(a);
        boolean playing = Qobuz.state(a) == 3 && Qobuz.playWhenReady(a);
        if (playing && position > 10_000) history.add(Qobuz.track(item));
        if (playing) autoFill.update(a, item, settings.autoFill());
        if (!settings.crossfade() || duration < 90_000) { reset(); currentId = id; return; }
        long remaining = (endMs > 0 ? endMs : duration) - position;
        if (state != State.IDLE && duration - position > startAt(duration) + 40_000) { reset(); currentId = id; return; }
        if (!playing) {
            if (b != null) Qobuz.setPlayWhenReady(b, false);
            return;
        }
        switch (state) {
            case IDLE:
                if (remaining <= startAt(duration) && remaining > 45_000) head();
                break;
            case HEAD:
                Qobuz.setPlayWhenReady(b, true);
                if (Qobuz.position(b) >= 16_000 || remaining < 45_000) tail();
                break;
            case TAIL:
                Qobuz.setPlayWhenReady(b, true);
                if (Qobuz.state(b) == 4 || remaining < 30_000) ready(duration);
                break;
            case READY:
                if (remaining <= longestBlend(duration) + 15_000) arm(position);
                break;
            case SYNC:
                sync(position, remaining);
                break;
            default:
                break;
        }
    }

    /** The longest blend possible: 16 bars at about 70 bpm, or a third of the song. */
    private long longestBlend(long duration) {
        long seconds = settings.fadeSeconds() * 1000L;
        if (!settings.beatMatch() || !settings.bars()) return seconds;
        return Math.max(seconds, Math.min(56_000, duration / 3));
    }

    /** How long before the end to start checking the next song. */
    private long startAt(long duration) { return longestBlend(duration) + 85_000; }

    /**
     * 16 bars when both songs are long enough and this one winds down for at least
     * 8 bars, otherwise 8 bars. Very short songs use the seconds setting.
     */
    private long matchedLength(long outgoingMs) {
        long seconds = settings.fadeSeconds() * 1000L;
        if (!settings.bars()) return seconds;
        long shorter = nextLength > 0 ? Math.min(outgoingMs, nextLength) : outgoingMs;
        long eight = Math.round(32 * outPeriod), sixteen = 2 * eight;
        int bars = sixteen <= shorter / 4 && outroMs >= eight ? 16 : eight <= shorter / 3 ? 8 : 0;
        DjLog.i("outro " + outroMs / 1000 + " s, shorter song " + shorter / 1000 + " s: "
                + (bars == 0 ? "too short for bars" : bars + " bar blend"));
        return bars == 16 ? sixteen : bars == 8 ? eight : seconds;
    }

    /** A new song started. If it came up by itself and was already played, move on. */
    private void arrived(Object item) {
        level(item);
        boolean automatic = SystemClock.elapsedRealtime() - DjBridge.automaticAt < 3000;
        DjLog.i("now playing " + Qobuz.name(item) + (automatic ? "" : " (chosen by you)")
                + " [queue type " + Qobuz.extra(item, "CONTAINER_TYPE") + "]");
        String track = Qobuz.track(item);
        // A song already skipped once is skipped again, however Qobuz brings it back.
        if (!settings.noRepeats() || Qobuz.repeatMode(a) != 0 || !history.contains(track)
                || (!automatic && !history.wasSkipped(track))) {
            skips = 0;
            return;
        }
        if (skips >= 25) {
            DjLog.i("25 repeats in a row: letting this one play");
            return;
        }
        history.markSkipped(track);
        DjLog.i("already played this session: skipping");
        skipping = Qobuz.id(item);
        skippingSince = SystemClock.elapsedRealtime();
        heldVolume = Qobuz.volume(a);
        Qobuz.setVolume(a, 0); // silent while waiting
        skipWhenPossible();
    }

    /** Just after a skip Qobuz may not have loaded the following song, so keep trying. */
    private void skipWhenPossible() {
        if (!skipping.equals(Qobuz.id(Qobuz.currentItem(a)))) {
            stopSkipping();
            return;
        }
        if (Qobuz.upcoming(a) != null) {
            skips++;
            stopSkipping();
            currentId = null;
            Qobuz.next(a);
        } else if (SystemClock.elapsedRealtime() - skippingSince > 15_000) {
            DjLog.i("nothing to skip to after 15 s: playing it");
            stopSkipping();
            Qobuz.seek(a, 0);
        }
    }

    private void stopSkipping() {
        if (skipping == null) return;
        skipping = null;
        Qobuz.setVolume(a, heldVolume);
    }

    private float gainOf(Object item) {
        return settings.levelling() ? levels.gain(Qobuz.track(item)) : 1;
    }

    /** Sets a song's level as it starts, so the volume never jumps part way through. */
    private void level(Object item) {
        float gain = gainOf(item);
        if (gain < 1 || levelled) Qobuz.setVolume(a, gain);
        levelled = gain < 1;
    }

    private void head() {
        nextItem = Qobuz.upcoming(a);
        if (nextItem == null) return; // Qobuz may not have lined it up yet
        if (settings.noRepeats() && Qobuz.repeatMode(a) == 0 && history.contains(Qobuz.track(nextItem))) {
            DjLog.i("no crossfade: " + Qobuz.name(nextItem) + " was already played");
            state = State.OFF;
            return;
        }
        nextId = Qobuz.id(nextItem);
        DjLog.i("checking " + Qobuz.name(nextItem));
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
        state = State.HEAD;
    }

    private void tail() {
        DjBridge.Tap tap = DjBridge.deckTap;
        long length = Qobuz.duration(b);
        nextLength = length > 0 ? length : 0;
        in = null;
        leadMs = 0;
        if (tap != null && tap.beats.firstPts != Long.MIN_VALUE) {
            long first = tap.beats.firstPts, silence = tap.beats.leadingSilenceUs();
            if (settings.trim() && silence > 300_000) leadMs = silence / 1000 - 100;
            BeatAnalyzer.Grid g = tap.beats.analyze(first + 500_000, first + 16_000_000);
            if (g != null) in = new BeatAnalyzer.Grid(g.periodUs, g.anchorUs - first);
            // An intro can be quiet, so only use it for songs not heard in full yet.
            String next = Qobuz.track(nextItem);
            if (levels.loudness(next) == 0) levels.learn(next, tap.beats.loudness(Long.MAX_VALUE));
        } else {
            // Do not blend into a song that would not play here: Qobuz changes over itself.
            DjLog.i("no audio from the next song: no crossfade");
            releaseDeck();
            state = State.OFF;
            return;
        }
        if (in == null) DjLog.i("no clear tempo in the next song: plain fade");
        DjBridge.Tap main = DjBridge.mainTap();
        loud = 0;
        if (main != null && main.positionUs != Long.MIN_VALUE) loud = main.beats.loudness(main.positionUs);
        levels.learn(Qobuz.track(Qobuz.currentItem(a)), loud);
        Qobuz.setPlayWhenReady(b, false);
        Qobuz.setItem(b, Qobuz.currentItem(a));
        tailFrom = Qobuz.duration(a) - 40_000;
        Qobuz.seek(b, tailFrom);
        if (tap != null) tap.beats.reset();
        Qobuz.prepare(b);
        state = State.TAIL;
    }

    private void ready(long duration) {
        DjBridge.Tap tap = DjBridge.deckTap;
        endMs = 0;
        outroMs = 0;
        if (tap != null && Qobuz.state(b) == 4 && loud > 0) {
            long start = tap.beats.outroOffsetUs(loud);
            long end = tap.beats.lastBodyOffsetUs(loud);
            // No full-level audio in the whole window means the outro is at least that long.
            outroMs = start < 0 ? Math.max(0, end / 1000) : Math.max(0, (end - start) / 1000);
        }
        if (settings.trim() && tap != null && Qobuz.state(b) == 4) {
            long last = loud > 0 ? tap.beats.lastBodyOffsetUs(loud) : tap.beats.lastSoundOffsetUs();
            if (last >= 0) endMs = Math.min(duration, tailFrom + last / 1000 + 200);
        }
        Qobuz.setPlayWhenReady(b, false);
        DjLog.i("ready: end trimmed by " + (endMs > 0 ? (duration - endMs) / 1000 : 0) + " s");
        state = State.READY;
    }

    private void arm(long position) {
        outPeriod = inPeriod = 0;
        outPhrase = -1;
        speed = 1;
        fadeMs = settings.fadeSeconds() * 1000L;
        String why = match(position);
        if (why == null) fadeMs = matchedLength(Qobuz.duration(a));
        DjLog.i(why == null ? "beat matched, speed " + speed : "plain fade: " + why);
        Qobuz.seek(b, position + 150);
        Qobuz.setPlayWhenReady(b, true);
        bSpeed = 1;
        state = State.SYNC;
    }

    /** Extra time allowed for waiting on a 16-beat phrase. */
    private long phraseMs() {
        return outPhrase < 0 || outPeriod <= 0 ? 0 : Math.min(10_000, Math.round(16 * outPeriod));
    }

    /** Sets up beat matching, or says why it cannot. */
    private String match(long position) {
        if (!settings.beatMatch()) return "beat matching is off";
        if (in == null) return "no clear tempo in the next song";
        DjBridge.Tap tap = DjBridge.mainTap();
        if (tap == null || tap.positionUs == Long.MIN_VALUE) return "this song's audio was not captured";
        long played = tap.positionUs + (SystemClock.elapsedRealtime() - tap.positionAt) * 1000;
        BeatAnalyzer.Grid out = tap.beats.analyze(played - 25_000_000, played);
        if (out == null) return "no clear tempo in this song";
        double s = BeatAnalyzer.stretch(in.periodUs, out.periodUs);
        if (Math.abs(s - 1) > 0.08) {
            return "tempos too far apart, " + Math.round(out.bpm()) + " and " + Math.round(in.bpm()) + " bpm";
        }
        speed = (float) s;
        outPeriod = out.periodUs / 1000;
        outAnchor = position + (out.anchorUs - played) / 1000.0;
        inPeriod = in.periodUs / 1000;
        if (settings.phrases()) {
            long phrase = tap.beats.phrase(out, played - 55_000_000, played);
            if (phrase != Long.MIN_VALUE) outPhrase = position + (phrase - played) / 1000.0;
            DjLog.i(outPhrase < 0 ? "no clear phrase: starting on any beat" : "phrase found");
        }
        return null;
    }

    private void sync(long position, long remaining) {
        if (!nextId.equals(Qobuz.id(Qobuz.upcoming(a)))) {
            DjLog.i("the next song changed: starting over");
            String id = currentId;
            reset();
            currentId = id;
            return;
        }
        Qobuz.setPlayWhenReady(b, true);
        boolean ready = Qobuz.state(b) == 3;
        long drift = Qobuz.position(b) - position;
        if (ready && Math.abs(drift) > 250) {
            Qobuz.seek(b, position + 150);
        } else if (ready) {
            setB(1 - clamp(drift / 1000f, 0.05f));
        }
        if (remaining > fadeMs + 1500 + phraseMs()) return;
        if (!ready || Math.abs(drift) > (remaining > fadeMs ? 60 : 300)) {
            if (remaining < 3000) {
                DjLog.i("no crossfade: second player not lined up, drift " + drift + " ms");
                state = State.OFF;
            }
            return;
        }
        if (outPeriod > 0 && remaining > fadeMs) {
            // Start early by the loading time, so the new song lands on the beat or phrase.
            double anchor = outPhrase >= 0 ? outPhrase : outAnchor;
            double period = outPhrase >= 0 ? 16 * outPeriod : outPeriod;
            double wait = untilBeat(position + startLatency, anchor, period, 1);
            if (wait >= 60) return;
        }
        setB(1);
        outVolume = volume = Qobuz.volume(a);
        faded = 0;
        swapStarted = SystemClock.elapsedRealtime();
        state = State.SWAP;
    }

    private void swap(long dt) {
        if (!Qobuz.playWhenReady(a) || !currentId.equals(Qobuz.id(Qobuz.currentItem(a)))) {
            String id = currentId;
            reset();
            currentId = id;
            return;
        }
        faded += dt;
        float t = Math.min(1f, faded / 160f);
        Qobuz.setVolume(b, outVolume * t);
        Qobuz.setVolume(a, outVolume * (1 - t));
        if (t < 1) return;
        Qobuz.setSpeed(a, speed);
        speedA = speed;
        Qobuz.next(a);
        volume = gainOf(nextItem); // A is silent here; the fade brings it up to this
        levelled = volume < 1;
        DjBridge.automaticAt = -10_000; // already checked against history in head()
        if (leadMs > 0) Qobuz.seek(a, leadMs);
        faded = fadeFor = 0;
        nudged = rescued = retried = false;
        fadeStarted = SystemClock.elapsedRealtime();
        state = State.FADE;
    }

    private void fade(long dt) {
        boolean play = Qobuz.playWhenReady(a);
        Qobuz.setPlayWhenReady(b, play);
        if (!nextId.equals(Qobuz.id(Qobuz.currentItem(a)))) {
            DjLog.i("crossfade stopped: a different song is playing");
            reset();
            return;
        }
        long since = SystemClock.elapsedRealtime() - fadeStarted;
        // A pause this soon after the change is Qobuz's doing, not yours.
        if (!play && since < 2000 && !rescued) {
            rescued = true;
            DjLog.i("safety net: playback was paused by the song change, resuming");
            Qobuz.setPlayWhenReady(a, true);
            return;
        }
        if (!play) return;
        int status = Qobuz.state(a);
        if (status != 3) {
            if (!retried && (status == 1 || since > 6000)) {
                retried = true;
                DjLog.i("safety net: next song stuck in state " + status + ", preparing it again");
                Qobuz.prepare(a);
            } else if (since > 15_000) {
                DjLog.i("safety net: gave up on the fade, state " + status);
                reset();
                Qobuz.prepare(a);
                Qobuz.setPlayWhenReady(a, true);
            }
            return;
        }
        if (fadeFor == 0) {
            long latency = SystemClock.elapsedRealtime() - swapStarted;
            if (latency < 1500) startLatency = (startLatency + latency) / 2;
            long end = endMs > 0 ? endMs : Qobuz.duration(b);
            fadeFor = Math.max(1000, Math.min(end - Qobuz.position(b), fadeMs + 1500 + phraseMs()));
            DjLog.i("crossfading over " + fadeFor + " ms");
        }
        if (outPeriod > 0) phaseLock();
        faded += dt;
        double t = Math.min(1, faded / (double) fadeFor);
        Qobuz.setVolume(a, (float) (volume * Math.sin(t * Math.PI / 2)));
        Qobuz.setVolume(b, (float) (outVolume * Math.cos(t * Math.PI / 2)));
        swapBass((float) t);
        if (t >= 1) {
            releaseDeck();
            faded = 0;
            state = State.RECOVER;
        }
    }

    /** The old song keeps the bass until near the middle, then hands it over. */
    private void swapBass(float t) {
        if (!settings.bassSwap()) return;
        DjBridge.Tap main = DjBridge.mainTap(), deck = DjBridge.deckTap;
        if (main == null || deck == null || main.session == deck.session) return;
        if (bassOld == null) bassOld = BassSwap.open(deck.session);
        if (bassNew == null) bassNew = BassSwap.open(main.session);
        float over = Math.max(0, Math.min(1, (t - 0.45f) / 0.1f));
        if (bassOld != null) bassOld.cut(over);
        if (bassNew != null) bassNew.cut(1 - over);
    }

    private void phaseLock() {
        long posA = Qobuz.position(a);
        double wall = outPeriod / Math.max(1, Math.round(outPeriod * speed / inPeriod));
        double error = untilBeat(posA, in.anchorUs / 1000.0, inPeriod, speed)
                - untilBeat(Qobuz.position(b), outAnchor, outPeriod, 1);
        error -= wall * Math.round(error / wall);
        if (!nudged && faded < 500 && Math.abs(error) > 60) {
            nudged = true;
            Qobuz.seek(a, Math.max(0, posA + Math.round(error * speed)));
            return;
        }
        float wanted = speed * (1 + clamp((float) (error / 2000), 0.02f));
        if (Math.abs(wanted - speedA) >= 0.003f) { // retuning every tick can be audible
            speedA = wanted;
            Qobuz.setSpeed(a, wanted);
        }
    }

    private void recover(long dt) {
        if (outPeriod == 0 || !nextId.equals(Qobuz.id(Qobuz.currentItem(a)))) { reset(); return; }
        faded += dt;
        float t = Math.min(1f, faded / 8000f);
        Qobuz.setSpeed(a, speed + (1 - speed) * t);
        if (t >= 1) reset();
    }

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

    private void releaseDeck() {
        if (bassOld != null) bassOld.close();
        if (bassNew != null) bassNew.close();
        bassOld = bassNew = null;
        Object deck = b;
        b = null;
        bSpeed = 1;
        if (deck != null) Qobuz.release(deck);
    }

    /** Back to idle, leaving the main player at normal volume and speed. */
    private void reset() {
        boolean touched = state == State.SWAP || state == State.FADE || state == State.RECOVER;
        state = State.IDLE;
        currentId = null;
        endMs = 0;
        try {
            if (touched) {
                Qobuz.setVolume(a, volume);
                Qobuz.setSpeed(a, 1);
            }
            releaseDeck();
        } catch (Throwable t) {
            DjLog.e("cleanup failed", t);
        }
    }
}
