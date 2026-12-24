package app.morphe.extension.qobuzdj;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

/** Remembers how loud each song is, to turn the loud ones down. Quiet ones are not boosted. */
final class Levels {
    private static final double TARGET = 0.025; // mean square of the loud parts, about -16 dBFS
    private final SharedPreferences store;

    Levels(Application app) {
        store = app.getSharedPreferences("qobuz_dj_levels", Context.MODE_PRIVATE);
    }

    float loudness(String track) { return store.getFloat(track, 0); }

    void learn(String track, float loudness) {
        if (loudness > 0) store.edit().putFloat(track, loudness).apply();
    }

    /** 1 for unknown or quiet songs, never below 0.5 (-6 dB). */
    float gain(String track) { return gainFor(loudness(track)); }

    static float gainFor(float loudness) {
        if (loudness <= 0) return 1;
        return (float) Math.max(0.5, Math.min(1, Math.sqrt(TARGET / loudness)));
    }
}
