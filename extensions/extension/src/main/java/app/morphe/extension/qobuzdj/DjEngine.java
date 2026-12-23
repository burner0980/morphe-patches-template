package app.morphe.extension.qobuzdj;

import android.app.Application;
import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/**
 * Deck A is Qobuz's own player, so the queue, notification and UI keep working.
 * Deck B first listens ahead to the next track, then takes over the tail of the
 * current one while A jumps to the next track and fades in.
 */
final class DjEngine implements Runnable {
    private enum State { IDLE, SCOUT, TAIL, SCOUTED, SYNC, SWAP, FADE, RECOVER, SKIP }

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
    static volatile Object queueController;
    private int askedAtSize = -1, tries, bestIndex;
    private java.util.List<Integer> options;
    private BeatAnalyzer.Grid bestGrid;
    private long bestLead;
    private double currentPeriod, bestMiss;
    private float loud; // level of this song's loud parts
    /** How early the next track starts loading, while the old one is still audible. */
    private static final long LOAD_AHEAD_MS = 3000;
    private long fadeFor; // actual length of the fade in progress
    static boolean moving; // true while the DJ itself is reordering
    private static DjEngine active;
    private Object lastItem;
    private long lastPosition, lastDuration;
    private float gain = 1, nextGain = 1, outVolume = 1;
    private BassSwap bassOld, bassNew;
    private double outPhrase = -1; // media time of a beat that starts a phrase
    private final DjSettings settings;
    private int previewSkips;
    private State logged = State.IDLE;
    private int errors, nextIndex = -1, expected = -1;
    private final DjSelector memory;
    private String naturalId;
    private long endMs, leadMs, tailFrom; // where this track's sound ends, next one's starts

    DjEngine(Application app, Object factory, Object player) {
        this.app = app;
        this.settings = new DjSettings(app);
        this.factory = factory;
        this.a = player;
        this.memory = new DjSelector(app);
    }

    void start() {
        active = this;
        handler.postDelayed(this, 1000);
    }

    /** The user chose "play next". */
    static void userPlayNext(int count) {
        DjLog.i("play next used for " + count + " track(s): pinning them");
        if (active != null) active.memory.expectPins(count, Qobuz.count(active.a));
    }

    /** The user dragged a track to a new place. */
    static void userMoved(int from) {
        if (!moving) DjLog.i("track moved by the app or you, from " + from + ": pinning it");
        if (!moving && active != null) active.memory.pin(Qobuz.id(Qobuz.itemAt(active.a, from)));
    }

    void stop() {
        stopped = true;
        handler.removeCallbacks(this);
        reset();
    }

    @Override public void run() {
        if (stopped) return;
        try {
            tick();
            if (state != logged) {
                logged = state;
                DjLog.i("state " + state);
            }
        } catch (Throwable t) {
            DjLog.e("mixing failed", t);
            reset();
            if (++errors >= 3) return; // give up and leave normal playback alone
        }
        boolean busy = state == State.SYNC || state == State.SWAP || state == State.FADE || state == State.RECOVER;
        handler.postDelayed(this, busy ? 40 : 500);
    }

    private void tick() {
        long now = SystemClock.elapsedRealtime();
        long dt = now - lastTick;
        lastTick = now;
        if (state == State.SWAP) { swap(dt); return; }
        if (state == State.FADE) { fade(dt); return; }
        if (state == State.RECOVER) { recover(dt); return; }

        if (settings.skipPreviews() && skipPreview()) return;
        if (!settings.enabled()) {
            if (currentId != null || state != State.IDLE) {
                reset();
                lastItem = null;
                gain = 1;
                Qobuz.setVolume(a, 1);
            }
            return;
        }
        memory.collectPins(a);
        String id = Qobuz.id(Qobuz.currentItem(a));
        if (id == null || !id.equals(currentId)) {
            judgeLast(id);
            int arrived = id == null ? -1 : Qobuz.index(a);
            int wanted = expected; // reset() clears it
            reset();
            if (id == null) return;
            // The queue moved on by itself (or Next was pressed) to a track already heard.
            if (arrived == wanted && settings.reorder() && !memory.albumMode(a) && memory.heard(Qobuz.currentItem(a))
                    && !memory.isPinned(id)) {
                java.util.List<Integer> better = memory.candidates(a, memory.period(id));
                if (!better.isEmpty()) {
                    expected = -1;
                    Qobuz.seekTo(a, better.get(0), 0);
                    return;
                }
            }
            currentId = id;
            memory.add(Qobuz.currentItem(a));
            DjLog.i("now playing " + Qobuz.name(Qobuz.currentItem(a)) + " [" + (Qobuz.index(a) + 1) + "/"
                    + Qobuz.count(a) + "] shuffle=" + Qobuz.shuffle(a) + " repeat=" + Qobuz.repeatMode(a));
            DjLog.i("settings: dj=" + settings.enabled() + " chooseOrder=" + settings.reorder()
                    + " beatMatch=" + settings.beatMatch() + " pure=" + settings.pure());
            lastItem = Qobuz.currentItem(a);
            lastPosition = lastDuration = 0;
            gain = memory.albumMode(a) ? 1 : gainFor(id);
            Qobuz.setVolume(a, gain);
            expected = Qobuz.naturalNext(a);
            return;
        }
        expected = Qobuz.naturalNext(a);
        long duration = Qobuz.duration(a), position = Qobuz.position(a);
        boolean playing = Qobuz.state(a) == 3 && Qobuz.playWhenReady(a);
        if (duration > 0) {
            lastPosition = position;
            lastDuration = duration;
        }
        if (duration < 90_000) {
            if (duration > 0) DjLog.i("no mix: track is under 90 s");
            return;
        } // also covers unknown duration
        long remaining = (endMs > 0 ? endMs : duration) - position;

        if (state != State.IDLE && duration - position > 150_000) { reset(); currentId = id; return; }
        if (!playing) {
            if (b != null) Qobuz.setPlayWhenReady(b, false);
            return;
        }

        switch (state) {
            case IDLE:
                if (remaining <= 140_000 && remaining > 50_000) scout();
                break;
            case SCOUT:
                Qobuz.setPlayWhenReady(b, true);
                if (Qobuz.position(b) >= 16_000 || remaining < 55_000) finishScout(remaining);
                break;
            case TAIL:
                Qobuz.setPlayWhenReady(b, true);
                if (Qobuz.state(b) == 4 || remaining < 32_000) finishTail(duration);
                break;
            case SCOUTED:
                if (!stillNext()) {
                    DjLog.i("starting over: the chosen track left the queue or a pinned one is next");
                    reset();
                    currentId = id;
                    break;
                }
                if (remaining <= 28_000) arm(position, remaining);
                break;
            case SYNC:
                sync(position, remaining);
                break;
            default:
                break;
        }
    }

    /** Learns from how the previous track ended when the DJ did not end it. */
    private void judgeLast(String newId) {
        if (lastItem == null || lastDuration <= 0 || Qobuz.id(lastItem).equals(newId)) return;
        if (Qobuz.listedMs(lastItem) > 45_000 && lastPosition >= 28_000 && lastPosition <= 31_500) {
            memory.observed(lastItem, true); // cut off where previews end
            lastItem = null;
            return;
        }
        memory.feedback(lastItem, lastPosition < lastDuration / 2 ? -1f : 0.3f);
        lastItem = null;
    }

    /**
     * Moves past a track Qobuz will only play as a 30 second preview. It does not
     * unlock anything. Stops after ten in a row, for accounts where all are previews.
     */
    private boolean skipPreview() {
        Object item = Qobuz.currentItem(a);
        if (item == null) return false;
        long duration = Qobuz.duration(a);
        boolean longSong = Qobuz.listedMs(item) > 45_000;
        if (duration > 45_000) {
            // The player may report the listed length, so keep what was learned.
            if (!memory.previewOnly(item)) {
                previewSkips = 0;
                return false;
            }
        } else if (longSong && duration >= 29_000 && duration <= 31_500) {
            memory.observed(item, true);
        } else if (!memory.previewOnly(item)) {
            return false;
        }
        if (previewSkips >= 10 || Qobuz.naturalNext(a) < 0) return false;
        DjLog.i("skipping a preview-only track");
        previewSkips++;
        reset();
        lastItem = null; // not the user's skip, so no penalty
        Qobuz.next(a);
        return true;
    }

    private void scout() {
        String why = Qobuz.repeatMode(a) == 1 ? "repeat one is on"
                : !settings.usb() && usbOutput() ? "USB DAC with USB mixing off"
                : memory.albumMode(a) ? "one album queue with shuffle off" : null;
        if (why != null) {
            DjLog.i("no mix: " + why);
            state = State.SKIP;
            return;
        }
        askForMore();
        analyseCurrent();
        int natural = Qobuz.naturalNext(a);
        boolean held = settings.reorder() && memory.holdsNext(a);
        DjLog.i("queue's next is " + Qobuz.name(Qobuz.itemAt(a, natural))
                + (held ? ": keeping it (pinned or same album)" : "")
                + (settings.reorder() ? "" : ": order choosing is off"));
        options = !settings.reorder() || held
                ? java.util.Collections.<Integer>emptyList()
                : memory.candidates(a, currentPeriod);
        // Nothing to choose: mix into whatever the queue plays next.
        if (options.isEmpty() && natural >= 0) options = java.util.Collections.singletonList(natural);
        if (options.isEmpty()) return; // autoplay may still be loading: try again shortly
        StringBuilder choices = new StringBuilder("candidates:");
        for (int i = 0; i < Math.min(5, options.size()); i++) {
            choices.append(" #").append(options.get(i) + 1).append(' ')
                    .append(Qobuz.name(Qobuz.itemAt(a, options.get(i)))).append(';');
        }
        DjLog.i(choices.toString());
        DjBridge.deckTap = null;
        DjBridge.buildingDeck = true;
        try {
            b = Qobuz.newDeck(factory);
        } finally {
            DjBridge.buildingDeck = false;
        }
        Qobuz.noAudioFocus(b, a);
        Qobuz.setVolume(b, 0);
        tries = 0;
        bestMiss = Double.MAX_VALUE;
        audition();
    }

    /** Switches Qobuz autoplay on when the queue is running out of unheard tracks. */
    private void askForMore() {
        Object controller = queueController;
        int size = Qobuz.count(a);
        if (!settings.autoplay() || controller == null || size == askedAtSize || memory.freshCount(a) > 3) return;
        askedAtSize = size;
        Qobuz.call(controller, "C", new Class<?>[]{boolean.class}, true);
    }

    private void analyseCurrent() {
        currentPeriod = memory.period(currentId);
        loud = 0;
        DjBridge.Tap tap = DjBridge.mainTap();
        if (tap == null || tap.positionUs == Long.MIN_VALUE) return;
        long played = tap.positionUs + (SystemClock.elapsedRealtime() - tap.positionAt) * 1000;
        loud = tap.beats.loudness(played);
        memory.learnLoudness(currentId, loud);
        memory.learnKey(currentId, tap.beats.key(played - 55_000_000, played));
        BeatAnalyzer.Grid g = tap.beats.analyze(played - 30_000_000, played);
        if (g != null) {
            currentPeriod = g.periodUs;
            memory.learn(currentId, g.periodUs);
        }
    }

    private void audition() {
        nextIndex = options.get(tries);
        nextItem = Qobuz.itemAt(a, nextIndex);
        nextId = Qobuz.id(nextItem);
        memory.heard(nextItem); // records which song this queue id is
        DjBridge.Tap tap = DjBridge.deckTap;
        Qobuz.setPlayWhenReady(b, false);
        Qobuz.setItem(b, nextItem);
        if (tap != null) tap.beats.reset();
        Qobuz.prepare(b);
        Qobuz.setPlayWhenReady(b, true);
        state = State.SCOUT;
    }

    /** Finds the chosen track again, unless the user has since put another one next. */
    private boolean stillNext() {
        Object next = Qobuz.itemAt(a, Qobuz.naturalNext(a));
        String id = Qobuz.id(next);
        if (id != null && memory.isPinned(id) && !id.equals(nextId)) return false;
        if (nextId.equals(id)) {
            nextIndex = Qobuz.naturalNext(a);
            return true;
        }
        for (int i = 0; i < Qobuz.count(a); i++) {
            if (nextId.equals(Qobuz.id(Qobuz.itemAt(a, i)))) {
                nextIndex = i;
                return true;
            }
        }
        return false;
    }

    /** Puts the choice next in Qobuz's queue, so "up next" is right and it preloads. */
    private void queueNext() {
        Object controller = queueController;
        int current = Qobuz.index(a);
        int target = nextIndex < current ? current : current + 1;
        if (controller == null || nextIndex == target) {
            DjLog.i(controller == null ? "cannot move: no queue controller" : "already next, nothing to move");
            return;
        }
        DjLog.i("moving #" + (nextIndex + 1) + " to #" + (target + 1));
        moving = true;
        try {
            Qobuz.move(controller, nextIndex, target);
            nextIndex = target;
        } finally {
            moving = false;
        }
    }

    private void finishScout(long remaining) {
        DjBridge.Tap tap = DjBridge.deckTap;
        BeatAnalyzer.Grid grid = null;
        long lead = 0;
        if (tap != null && tap.beats.firstPts != Long.MIN_VALUE) {
            long first = tap.beats.firstPts;
            memory.learnLoudness(nextId, tap.beats.loudness(Long.MAX_VALUE));
            memory.learnKey(nextId, tap.beats.key(first, first + 17_000_000));
            long silence = tap.beats.leadingSilenceUs();
            if (settings.trim() && silence > 300_000) lead = silence / 1000 - 100;
            BeatAnalyzer.Grid g = tap.beats.analyze(first + 500_000, first + 16_000_000);
            if (g != null) {
                grid = new BeatAnalyzer.Grid(g.periodUs, g.anchorUs - first);
                memory.learn(nextId, g.periodUs);
            }
        }
        double miss = grid == null || currentPeriod == 0 ? 1
                : Math.abs(BeatAnalyzer.stretch(grid.periodUs, currentPeriod) - 1);
        // A clashing key counts against a track, but less than a tempo mismatch.
        double rank = BeatAnalyzer.harmonic(memory.key(currentId), memory.key(nextId)) ? miss : miss + 0.04;
        if (rank < bestMiss) {
            bestMiss = rank;
            bestIndex = nextIndex;
            bestGrid = grid;
            bestLead = lead;
        }
        // Not mixable: audition another track while there is still time.
        if (miss > 0.08 && currentPeriod > 0 && ++tries < Math.min(3, options.size()) && remaining > 80_000) {
            audition();
            return;
        }
        nextIndex = bestIndex;
        nextItem = Qobuz.itemAt(a, nextIndex);
        nextId = Qobuz.id(nextItem);
        in = bestGrid;
        leadMs = bestLead;
        nextGain = gainFor(nextId);
        DjLog.i("picked " + Qobuz.name(nextItem) + (in == null ? ", no tempo found" : ", bpm " + Math.round(in.bpm())));
        queueNext();

        Qobuz.setPlayWhenReady(b, false);
        Qobuz.setItem(b, Qobuz.currentItem(a));
        tailFrom = Qobuz.duration(a) - 30_000;
        Qobuz.seek(b, tailFrom);
        if (tap != null) tap.beats.reset();
        Qobuz.prepare(b);
        state = State.TAIL;
    }

    /** Finds where this song really ends, having played its last 30 seconds silently. */
    private void finishTail(long duration) {
        DjBridge.Tap tap = DjBridge.deckTap;
        endMs = 0;
        // Trim only after hearing the whole tail. All quiet means leave the track alone.
        if (settings.trim() && tap != null && Qobuz.state(b) == 4) {
            long last = loud > 0 ? tap.beats.lastBodyOffsetUs(loud) : tap.beats.lastSoundOffsetUs();
            if (last >= 0) endMs = Math.min(duration, tailFrom + last / 1000 + 200);
        }
        Qobuz.setPlayWhenReady(b, false);
        DjLog.i("queue's next is now " + Qobuz.name(Qobuz.itemAt(a, Qobuz.naturalNext(a)))
                + "; end trimmed by " + (endMs > 0 ? (duration - endMs) / 1000 : 0) + " s");
        state = State.SCOUTED;
    }

    private void arm(long position, long remaining) {
        outPeriod = inPeriod = 0;
        outPhrase = -1;
        speed = 1;
        fadeMs = 6000;
        DjBridge.Tap tap = DjBridge.mainTap();
        if (settings.beatMatch() && in != null && tap != null && tap.positionUs != Long.MIN_VALUE) {
            long played = tap.positionUs + (SystemClock.elapsedRealtime() - tap.positionAt) * 1000;
            // Never read past this track's end: the sink may already hold the next one.
            BeatAnalyzer.Grid out = tap.beats.analyze(played - 25_000_000, played + (remaining - 200) * 1000);
            if (out != null) {
                // Never stretch more than 8%.
                double chosen = BeatAnalyzer.stretch(in.periodUs, out.periodUs);
                if (Math.abs(chosen - 1) <= 0.08) {
                    speed = (float) chosen;
                    outPeriod = out.periodUs / 1000;
                    outAnchor = position + (out.anchorUs - played) / 1000.0;
                    inPeriod = in.periodUs / 1000;
                    long phrase = tap.beats.phrase(out, played - 50_000_000, played);
                    if (phrase != Long.MIN_VALUE) outPhrase = position + (phrase - played) / 1000.0;
                    fadeMs = Math.max(6000, Math.min(12_000, Math.round(16 * outPeriod)));
                }
            }
        }
        float after = memory.loudness(nextId);
        if (outPeriod == 0 && loud > 0 && after > 0 && Math.abs(Math.log10(after / loud)) > 0.6) {
            fadeMs = 4000;
        }
        // Keys that clash should not overlap for long.
        if (!BeatAnalyzer.harmonic(memory.key(currentId), memory.key(nextId))) {
            fadeMs = Math.min(fadeMs, 6000);
        }
        fadeMs = Math.min(fadeMs, settings.fadeSeconds() * 1000L);
        Qobuz.seek(b, position + 150);
        Qobuz.setPlayWhenReady(b, true);
        bSpeed = 1;
        DjLog.i("armed: fade " + fadeMs + " ms, " + (outPeriod > 0 ? "beat matched, speed " + speed : "plain"));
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
        if (remaining > fadeMs + LOAD_AHEAD_MS + phraseWait() + 500) return;
        // Once the fade is due, a small jump is better than losing the mix.
        long allowed = remaining > fadeMs ? 60 : 300;
        if (!ready || Math.abs(drift) > allowed) {
            if (remaining < 3000) {
                DjLog.i("no mix: ready " + ready + ", drift " + drift + " ms");
                state = State.SKIP; // could not line up: play through
            }
            return;
        }
        boolean onBeat = outPeriod == 0 || untilBeat(position, outAnchor, outPeriod, 1) < 60;
        if (phraseWait() > 0 && remaining > fadeMs) {
            // Wait for the start of a phrase while there is time.
            if (untilBeat(position, outPhrase, 16 * outPeriod, 1) >= 60) return;
        } else if (!onBeat && remaining > fadeMs + LOAD_AHEAD_MS - outPeriod) {
            return;
        }
        DjLog.i("handover: drift " + drift + " ms, " + remaining + " ms left");

        // Hand over: B carries the old track, A starts the new one.
        setB(1);
        volume = Qobuz.volume(a);
        faded = 0;
        state = State.SWAP;
    }

    /** Moves the old track from A to B over 160 ms, then starts loading the new one on A. */
    private void swap(long dt) {
        if (!Qobuz.playWhenReady(a) || !currentId.equals(Qobuz.id(Qobuz.currentItem(a)))) {
            Qobuz.setVolume(a, volume);
            String id = currentId;
            reset();
            currentId = id;
            return;
        }
        faded += dt;
        float t = Math.min(1f, faded / 160f);
        Qobuz.setVolume(b, volume * t);
        Qobuz.setVolume(a, volume * (1 - t));
        if (t < 1) return;
        Qobuz.setSpeed(a, speed);
        if (!stillNext()) { Qobuz.setVolume(a, volume); reset(); return; }
        memory.add(nextItem);
        if (lastItem != null) memory.feedback(lastItem, 0.3f);
        lastItem = nextItem;
        lastPosition = lastDuration = 0;
        outVolume = volume;
        volume = Math.min(1, volume / Math.max(0.5f, gain) * nextGain);
        gain = nextGain;
        Qobuz.seekTo(a, nextIndex, leadMs);
        faded = 0;
        fadeFor = 0;
        nudged = false;
        fadeStarted = SystemClock.elapsedRealtime();
        state = State.FADE;
    }

    private float gainFor(String id) { return settings.levelling() ? memory.gain(id) : 1; }

    private long phraseWait() {
        return outPhrase < 0 || outPeriod <= 0 ? 0 : Math.min(8000, Math.round(16 * outPeriod));
    }

    /** Old track keeps the bass for the first 40% of the fade, then hands it over. */
    private void swapBass(float t) {
        if (!settings.bassSwap()) return;
        DjBridge.Tap main = DjBridge.mainTap(), deck = DjBridge.deckTap;
        if (main == null || deck == null || main.session == deck.session) return;
        if (bassOld == null) bassOld = BassSwap.open(deck.session);
        if (bassNew == null) bassNew = BassSwap.open(main.session);
        float over = Math.max(0, Math.min(1, (t - 0.4f) / 0.2f));
        if (bassOld != null) bassOld.cut(over);
        if (bassNew != null) bassNew.cut(1 - over);
    }

    private void closeBass() {
        if (bassOld != null) bassOld.close();
        if (bassNew != null) bassNew.close();
        bassOld = bassNew = null;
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
        if (fadeFor == 0) {
            // Size the fade to what is left of the old track now that the new one is loaded.
            long end = endMs > 0 ? endMs : Qobuz.duration(b);
            long left = end - Qobuz.position(b);
            fadeFor = Math.max(1000, Math.min(left, Math.min(fadeMs + LOAD_AHEAD_MS + phraseWait(),
                    settings.fadeSeconds() * 1000L + LOAD_AHEAD_MS)));
            DjLog.i("next track loaded in "
                    + (SystemClock.elapsedRealtime() - fadeStarted) + " ms, fade " + fadeFor + " ms");
        }
        if (outPeriod > 0) phaseLock();
        faded += dt;
        double t = Math.min(1, faded / (double) fadeFor);
        swapBass((float) t);
        Qobuz.setVolume(a, (float) (volume * Math.sin(t * Math.PI / 2)));
        Qobuz.setVolume(b, (float) (outVolume * Math.cos(t * Math.PI / 2)));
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

    /** Qobuz plays to USB DACs through AudioTrack, so mixing works unless switched off. */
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
        closeBass();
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
        boolean touched = state == State.SWAP || state == State.FADE || state == State.RECOVER;
        finish();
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
