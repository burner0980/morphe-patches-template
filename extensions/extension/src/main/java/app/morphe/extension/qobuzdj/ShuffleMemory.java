package app.morphe.extension.qobuzdj;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;

/** Remembers played tracks, so shuffle gets through everything before repeating. */
final class ShuffleMemory {
    private static final int LIMIT = 2000;
    private final SharedPreferences prefs;
    private final LinkedHashSet<String> played = new LinkedHashSet<>(); // oldest first
    private final Random random = new Random();
    private boolean secondRound;

    ShuffleMemory(Application app) {
        prefs = app.getSharedPreferences("qobuz_ai_dj", Context.MODE_PRIVATE);
        for (String id : prefs.getString("played", "").split("\n")) {
            if (!id.isEmpty()) played.add(id);
        }
    }

    void add(String id) {
        played.remove(id);
        played.add(id);
        while (played.size() > LIMIT) played.remove(played.iterator().next());
        prefs.edit().putString("played", String.join("\n", played)).apply();
    }

    boolean contains(String id) { return played.contains(id); }

    /** The queue index to play next: the queue's own choice unless that was heard already. */
    int pick(Object player) {
        int natural = Qobuz.naturalNext(player);
        if (natural < 0 || !Qobuz.shuffle(player)) return natural;
        // After a full round, choose at random so the same order does not come back.
        if (!secondRound && !contains(Qobuz.id(Qobuz.itemAt(player, natural)))) return natural;

        List<String> queue = new ArrayList<>();
        for (int i = 0; i < Qobuz.count(player); i++) queue.add(Qobuz.id(Qobuz.itemAt(player, i)));
        List<Integer> fresh = unplayed(queue, Qobuz.index(player));
        if (fresh.isEmpty()) {
            // New round. Keep the latest few so they cannot come straight back.
            List<String> heard = new ArrayList<>(played);
            heard.retainAll(queue);
            int keep = Math.min(10, queue.size() / 2);
            for (int i = 0; i < heard.size() - keep; i++) played.remove(heard.get(i));
            secondRound = true;
            fresh = unplayed(queue, Qobuz.index(player));
        }
        return fresh.isEmpty() ? natural : fresh.get(random.nextInt(fresh.size()));
    }

    private List<Integer> unplayed(List<String> queue, int current) {
        List<Integer> result = new ArrayList<>();
        for (int i = 0; i < queue.size(); i++) {
            if (i != current && !contains(queue.get(i))) result.add(i);
        }
        return result;
    }
}
