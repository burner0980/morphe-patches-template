package app.morphe.extension.qobuzdj;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

/** The DJ's memory and taste: what was heard, what was skipped, what fits next. */
final class DjSelector {
    private static final int LIMIT = 10000, RECENT = 8;
    private static final long SESSION_GAP_MS = 6 * 60 * 60 * 1000L;
    private final SharedPreferences store;
    private final LinkedHashSet<String> played = new LinkedHashSet<>(); // oldest first
    private final Set<String> playlist = new LinkedHashSet<>(), pinned = new LinkedHashSet<>();
    private final LinkedList<String> artists = new LinkedList<>(), genres = new LinkedList<>();
    private final java.util.Map<String, String> songs = new java.util.HashMap<>(); // media id to track
    private final Random random = new Random();
    private int pinCount, pinSizeBefore;

    private final DjSettings settings;

    DjSelector(Application app) {
        settings = new DjSettings(app);
        store = app.getSharedPreferences("qobuz_ai_dj", Context.MODE_PRIVATE);
        load(played, "played");
        load(pinned, "pinned");
        // Pick the session back up after a restart, unless it has gone stale.
        if (System.currentTimeMillis() - store.getLong("seen", 0) < SESSION_GAP_MS) {
            load(artists, "artists");
            load(genres, "genres");
        }
    }

    private void load(java.util.Collection<String> into, String key) {
        for (String v : store.getString(key, "").split("\\n")) {
            if (!v.isEmpty()) into.add(v);
        }
    }

    private void save() {
        store.edit()
                .putString("played", String.join("\\n", played))
                .putString("pinned", String.join("\\n", pinned))
                .putString("artists", String.join("\\n", artists))
                .putString("genres", String.join("\\n", genres))
                .putLong("seen", System.currentTimeMillis())
                .apply();
    }

    /** Looks up the song behind a media id, so history survives queue reloads. */
    private String song(String id) {
        String track = songs.get(id);
        return track != null ? track : id;
    }

    private final Set<String> blocked = new java.util.HashSet<>(); // this run only
    private Boolean flagsMean; // whether Qobuz's sample flags really mean "preview only"

    private static boolean flagged(Object item) {
        return "true".equals(Qobuz.extra(item, "SAMPLE"))
                || "false".equals(Qobuz.extra(item, "PLAYABLE"));
    }

    /** Learns from what a track actually did: full length, or cut off at 30 seconds. */
    void observed(Object item, boolean preview) {
        if (preview) blocked.add(note(item));
        else blocked.remove(note(item));
        if (flagged(item)) flagsMean = preview;
    }

    boolean previewOnly(Object item) {
        return blocked.contains(note(item)) || Boolean.TRUE.equals(flagsMean) && flagged(item);
    }

    private String note(Object item) {
        String id = Qobuz.id(item), track = Qobuz.track(item);
        if (Boolean.TRUE.equals(flagsMean) && flagged(item)) blocked.add(track);
        if (id != null) songs.put(id, track);
        return track;
    }

    void add(Object item) {
        String id = Qobuz.id(item);
        if (id == null) return;
        String track = note(item);
        boolean again = played.remove(track);
        played.add(track);
        pinned.remove(id);
        while (played.size() > LIMIT) played.remove(played.iterator().next());
        if (!again) {
            remember(artists, Qobuz.extra(item, "ARTIST_ID"));
            remember(genres, Qobuz.extra(item, "GENRE_ID"));
        }
        save();
    }

    private static void remember(LinkedList<String> list, String value) {
        if (value == null) return;
        list.addFirst(value);
        while (list.size() > RECENT) list.removeLast();
    }

    /** amount is positive for something enjoyed, negative for a skip. */
    void feedback(Object item, float amount) {
        nudge("a:" + Qobuz.extra(item, "ARTIST_ID"), amount);
        nudge("g:" + Qobuz.extra(item, "GENRE_ID"), amount * 0.3f);
    }

    private void nudge(String key, float amount) {
        if (key.endsWith(":null")) return;
        float value = Math.max(-3, Math.min(3, store.getFloat(key, 0) * 0.95f + amount));
        store.edit().putFloat(key, value).apply();
    }

    boolean heard(Object item) { return played.contains(note(item)); }

    boolean contains(String id) { return played.contains(song(id)); }

    /** Beat period in microseconds, or 0 if this track has not been analysed. */
    double period(String id) { return store.getFloat("t:" + song(id), 0); }
    /** Loudness (mean square of the loud parts), or 0 if unknown. */
    float loudness(String id) { return store.getFloat("l:" + song(id), 0); }

    void learn(String id, double periodUs) { store.edit().putFloat("t:" + song(id), (float) periodUs).apply(); }
    void learnLoudness(String id, float value) {
        if (value > 0) store.edit().putFloat("l:" + song(id), value).apply();
    }

    /** Musical key as BeatAnalyzer numbers it, or -1. */
    int key(String id) { return (int) store.getFloat("k:" + song(id), 0) - 1; }
    void learnKey(String id, int key) {
        if (key >= 0) store.edit().putFloat("k:" + song(id), key + 1).apply();
    }

    /** Volume that brings a loud track down to a common level. Quiet ones are not boosted. */
    float gain(String id) {
        float loud = loudness(id);
        return loud <= 0 ? 1 : (float) Math.max(0.5, Math.min(1, Math.sqrt(0.025 / loud)));
    }

    /** The user chose "play next" for this many tracks. */
    void expectPins(int count, int queueSize) {
        pinCount = count;
        pinSizeBefore = queueSize;
    }

    void pin(String id) {
        if (id == null) return;
        pinned.add(id);
        save();
    }

    void collectPins(Object player) {
        if (pinCount == 0 || Qobuz.count(player) < pinSizeBefore + pinCount) return;
        for (int i = 1; i <= pinCount; i++) pin(Qobuz.id(Qobuz.itemAt(player, Qobuz.index(player) + i)));
        pinCount = 0;
    }

    boolean isPinned(String id) { return pinned.contains(id); }

    /** A one-album queue with shuffle off is left exactly as the artist ordered it. */
    boolean albumMode(Object player) {
        if (Qobuz.shuffle(player)) return false;
        String album = Qobuz.album(Qobuz.currentItem(player));
        if (album == null) return false;
        for (int i = 0; i < Qobuz.count(player); i++) {
            if (!album.equals(Qobuz.album(Qobuz.itemAt(player, i)))) return false;
        }
        return true;
    }

    /** True when the queue's next track must stay: pinned, or the album carrying on. */
    boolean holdsNext(Object player) {
        Object next = Qobuz.itemAt(player, Qobuz.naturalNext(player));
        if (next == null) return false;
        if (isPinned(Qobuz.id(next))) return true;
        String album = Qobuz.extra(next, "ALBUM_ID");
        return !Qobuz.shuffle(player) && album != null
                && album.equals(Qobuz.extra(Qobuz.currentItem(player), "ALBUM_ID"));
    }

    /** The songs in the queue, in order. */
    private List<String> queue(Object player) {
        List<String> tracks = new ArrayList<>();
        for (int i = 0; i < Qobuz.count(player); i++) tracks.add(note(Qobuz.itemAt(player, i)));
        // A different first song means a new queue. Autoplay only appends.
        if (!tracks.isEmpty() && !playlist.contains(tracks.get(0))) {
            playlist.clear();
            playlist.addAll(tracks);
        }
        return tracks;
    }

    int freshCount(Object player) {
        return unplayed(queue(player), Qobuz.index(player), Qobuz.index(player) + 1).size();
    }

    /**
     * Unheard queue indexes to try, best first. Only tracks ahead are offered, so the
     * queue always moves forward; going back is for repeat-all. Empty means play on.
     */
    List<Integer> candidates(Object player, double outPeriod) {
        List<String> queue = queue(player);
        int current = Qobuz.index(player);
        List<Integer> fresh = unplayed(queue, current, current + 1);
        if (fresh.isEmpty() && Qobuz.repeatMode(player) == 2) {
            fresh = unplayed(queue, current, 0);
            if (fresh.isEmpty()) {
                // Repeat is on and everything has played: start the playlist again.
                List<String> heard = new ArrayList<>(played);
                heard.retainAll(playlist);
                int keep = Math.min(50, playlist.size() / 2);
                for (int i = 0; i < heard.size() - keep; i++) played.remove(heard.get(i));
                save();
                fresh = unplayed(queue, current, 0);
            }
        }
        Object now = Qobuz.currentItem(player);
        java.util.Map<Integer, Double> scores = new java.util.HashMap<>();
        for (int i : fresh) scores.put(i, score(Qobuz.itemAt(player, i), now, outPeriod));
        fresh.sort((x, y) -> Double.compare(scores.get(y), scores.get(x)));
        return fresh;
    }

    private double score(Object item, Object now, double outPeriod) {
        String id = Qobuz.id(item);
        String artist = Qobuz.extra(item, "ARTIST_ID"), genre = Qobuz.extra(item, "GENRE_ID");
        double score = random.nextDouble();
        if (isPinned(id)) score += 100;
        if (!"true".equals(Qobuz.extra(item, "SUGGESTED"))) score += 20; // added by the user

        double period = period(id);
        if (period > 0 && outPeriod > 0) {
            score += Math.abs(BeatAnalyzer.stretch(period, outPeriod) - 1) <= 0.08 ? 3 : -1;
        }
        int key = key(id), keyNow = key(Qobuz.id(now));
        if (key >= 0 && keyNow >= 0) score += BeatAnalyzer.harmonic(keyNow, key) ? 1.5 : -1;
        if (settings.era()) score += Years.score(Years.of(Qobuz.id(now)), Years.of(id));
        // Energy as a stand-in for mood: prefer a similar loudness.
        float loud = loudness(id), before = loudness(Qobuz.id(now));
        if (loud > 0 && before > 0) score -= Math.min(2, Math.abs(Math.log10(loud / before)) * 2);

        if (genre != null) {
            if (Objects.equals(genre, Qobuz.extra(now, "GENRE_ID"))) score += 2.5;
            else if (genres.contains(genre)) score += 1.5;
            score += store.getFloat("g:" + genre, 0);
        }
        if (artist != null) {
            int ago = artists.indexOf(artist);
            if (ago >= 0) score -= 6.0 / (1 + ago);
            // Now and then favour an artist this app has not seen you play or skip.
            else if (store.getFloat("a:" + artist, 0) == 0 && random.nextInt(5) == 0) score += 2;
            score += store.getFloat("a:" + artist, 0);
        }
        return score;
    }

    private List<Integer> unplayed(List<String> queue, int current, int from) {
        List<Integer> result = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        if (current >= 0 && current < queue.size()) seen.add(queue.get(current));
        for (int i = from; i < queue.size(); i++) {
            String track = queue.get(i);
            if (i != current && !played.contains(track) && !blocked.contains(track) && seen.add(track)) result.add(i);
        }
        return result;
    }
}
