package app.morphe.extension.qobuzdj;

import android.media.audiofx.Equalizer;
import android.util.Log;

/** Turns down one player's low end, so two basslines never play at full strength. */
final class BassSwap {
    private final Equalizer eq;
    private int last = -1;

    private BassSwap(Equalizer eq) { this.eq = eq; }

    /** Null if the phone will not give this audio session an equalizer. */
    static BassSwap open(int session) {
        if (session <= 0) return null;
        try {
            Equalizer eq = new Equalizer(0, session);
            eq.setEnabled(true);
            return new BassSwap(eq);
        } catch (RuntimeException e) {
            Log.w("QobuzDJ", "no equalizer", e);
            return null;
        }
    }

    /** 0 leaves the bass alone, 1 cuts it fully. */
    void cut(float amount) {
        int step = Math.round(amount * 20);
        if (step == last) return;
        last = step;
        try {
            short floor = eq.getBandLevelRange()[0];
            for (short band = 0; band < eq.getNumberOfBands(); band++) {
                int hz = eq.getCenterFreq(band) / 1000;
                float weight = hz < 120 ? 1 : hz < 300 ? 0.5f : 0;
                eq.setBandLevel(band, (short) (floor * weight * step / 20));
            }
        } catch (RuntimeException e) {
            Log.w("QobuzDJ", "equalizer failed", e);
        }
    }

    void close() {
        try {
            eq.release();
        } catch (RuntimeException e) {
            Log.w("QobuzDJ", "equalizer release failed", e);
        }
    }
}
