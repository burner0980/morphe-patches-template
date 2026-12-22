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
    private static final int LIMIT = 3000, RECENT = 8;
    private static final long SESSION_GAP_MS = 6 * 60 * 60 * 1000L;
    private final SharedPreferences store;
    private final LinkedHashSet<String> played = new LinkedHashSet<>(); // oldest first
    private final Set<String> playlist = new LinkedHashSet<>(), pinned = new LinkedHashSet<>();
    private final LinkedList<String> artists = new LinkedList<>(), genres = new LinkedList<>();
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

    void add(Object item) {
        String id = Qobuz.id(item);
        if (id == null) return;
        boolean again = played.remove(id);
        played.add(id);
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

    boolean contains(String id) { return played.contains(id); }

    /** Beat period in microseconds, or 0 if this track has not been analysed. */
    double period(String id) { return store.getFloat("t:" + id, 0); }
    /** Loudness (mean square of the loud parts), or 0 if unknown. */
    float loudness(String id) { return store.getFloat("l:" + id, 0); }

    void learn(String id, double periodUs) { store.edit().putFloat("t:" + id, (float) periodUs).apply(); }
    void learnLoudness(String id, float value) {
        if (value > 0) store.edit().putFloat("l:" + id, value).apply();
    }

    /** Musical key as BeatAnalyzer numbers it, or -1. */
    int key(String id) { return (int) store.getFloat("k:" + id, 0) - 1; }
    void learnKey(String id, int key) {
        if (key >= 0) store.edit().putFloat("k:" + id, key + 1).apply();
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

    private List<String> queue(Object player) {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < Qobuz.count(player); i++) ids.add(Qobuz.id(Qobuz.itemAt(player, i)));
        // A different first track means a new queue. Autoplay only appends.
        if (!ids.isEmpty() && !playlist.contains(ids.get(0))) {
            playlist.clear();
            playlist.addAll(ids);
        }
        return ids;
    }

    int freshCount(Object player) { return unplayed(queue(player), Qobuz.index(player)).size(); }

    /** Queue indexes to try, best first. The user's own tracks outrank autoplay's. */
    List<Integer> candidates(Object player, double outPeriod) {
        List<String> queue = queue(player);
        int current = Qobuz.index(player);
        List<Integer> fresh = unplayed(queue, current);
        if (fresh.isEmpty()) {
            // The whole playlist has played: start it again. Autoplay extras stay heard.
            List<String> heard = new ArrayList<>(played);
            heard.retainAll(playlist);
            int keep = Math.min(5, playlist.size() / 2);
            for (int i = 0; i < heard.size() - keep; i++) played.remove(heard.get(i));
            save();
            fresh = unplayed(queue, current);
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

    private List<Integer> unplayed(List<String> queue, int current) {
        List<Integer> result = new ArrayList<>();
        for (int i = 0; i < queue.size(); i++) {
            if (i != current && !contains(queue.get(i))) result.add(i);
        }
        return result;
    }
}
