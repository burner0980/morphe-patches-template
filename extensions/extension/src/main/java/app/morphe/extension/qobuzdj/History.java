package app.morphe.extension.qobuzdj;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import java.util.LinkedHashSet;

/** Songs played in this listening session. A session ends after six idle hours. */
final class History {
    private static final long SESSION_GAP_MS = 6 * 60 * 60 * 1000L;
    private final SharedPreferences store;
    private final LinkedHashSet<String> played = new LinkedHashSet<>();

    History(Application app) {
        store = app.getSharedPreferences("qobuz_dj_session", Context.MODE_PRIVATE);
    }

    private void load() {
        played.clear();
        if (System.currentTimeMillis() - store.getLong("seen", 0) > SESSION_GAP_MS) return;
        for (String track : store.getString("played", "").split("\n")) {
            if (!track.isEmpty()) played.add(track);
        }
    }

    /** Songs the DJ has already had to skip: skipped again however they come back. */
    boolean wasSkipped(String track) {
        load();
        return ("\n" + store.getString("skipped", "") + "\n").contains("\n" + track + "\n");
    }

    void markSkipped(String track) {
        if (!wasSkipped(track)) {
            String old = System.currentTimeMillis() - store.getLong("seen", 0) > SESSION_GAP_MS
                    ? "" : store.getString("skipped", "");
            store.edit().putString("skipped", old + "\n" + track).apply();
        }
    }

    boolean contains(String track) {
        load(); // the settings screen can clear it
        return played.contains(track);
    }

    void add(String track) {
        load();
        played.add(track);
        store.edit().putString("played", String.join("\n", played))
                .putLong("seen", System.currentTimeMillis()).apply();
    }
}
