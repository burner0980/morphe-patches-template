package app.morphe.extension.qobuzdj;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Chooses what plays next: unheard tracks first, closest tempo first. */
final class DjSelector {
    private static final int LIMIT = 3000;
    private final SharedPreferences history, tempos;
    private final LinkedHashSet<String> played = new LinkedHashSet<>(); // oldest first
    private final Set<String> playlist = new LinkedHashSet<>();         // queue before autoplay
    private final Random random = new Random();
    private String head;

    DjSelector(Application app) {
        history = app.getSharedPreferences("qobuz_ai_dj", Context.MODE_PRIVATE);
        tempos = app.getSharedPreferences("qobuz_ai_dj_tempo", Context.MODE_PRIVATE);
        for (String id : history.getString("played", "").split("\\n")) {
            if (!id.isEmpty()) played.add(id);
        }
    }

    void add(String id) {
        played.remove(id);
        played.add(id);
        while (played.size() > LIMIT) played.remove(played.iterator().next());
        save();
    }

    private void save() {
        history.edit().putString("played", String.join("\\n", played)).apply();
    }

    boolean contains(String id) { return played.contains(id); }

    /** Beat period in microseconds, or 0 if this track has not been analysed. */
    double period(String id) { return tempos.getFloat(id, 0); }

    void learn(String id, double periodUs) {
        tempos.edit().putFloat(id, (float) periodUs).apply();
    }

    private List<String> queue(Object player) {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < Qobuz.count(player); i++) ids.add(Qobuz.id(Qobuz.itemAt(player, i)));
        // A different first track means a new queue. Autoplay only appends.
        if (!ids.isEmpty() && !ids.get(0).equals(head)) {
            head = ids.get(0);
            playlist.clear();
            playlist.addAll(ids);
        }
        return ids;
    }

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

    /** How many tracks in the queue have not been heard. */
    int freshCount(Object player) { return unplayed(queue(player), Qobuz.index(player)).size(); }

    /**
     * Queue indexes to try, best first. Known matching tempos come first, then
     * unanalysed tracks, then the rest.
     */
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
        Collections.shuffle(fresh, random);
        List<Integer> matching = new ArrayList<>(), unknown = new ArrayList<>(), other = new ArrayList<>();
        for (int i : fresh) {
            double p = period(queue.get(i));
            if (p == 0) unknown.add(i);
            else if (outPeriod > 0 && Math.abs(BeatAnalyzer.stretch(p, outPeriod) - 1) <= 0.08) matching.add(i);
            else other.add(i);
        }
        matching.addAll(unknown);
        matching.addAll(other);
        return matching;
    }

    private List<Integer> unplayed(List<String> queue, int current) {
        List<Integer> result = new ArrayList<>();
        for (int i = 0; i < queue.size(); i++) {
            if (i != current && !contains(queue.get(i))) result.add(i);
        }
        return result;
    }
}
