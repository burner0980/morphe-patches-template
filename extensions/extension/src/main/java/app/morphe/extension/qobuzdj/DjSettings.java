package app.morphe.extension.qobuzdj;

import android.content.Context;
import android.content.SharedPreferences;

final class DjSettings {
    static final String FILE = "qobuz_dj_settings";
    private final SharedPreferences p;

    DjSettings(Context context) { p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE); }

    boolean crossfade() { return p.getBoolean("crossfade", true); }
    boolean beatMatch() { return p.getBoolean("beatMatch", true); }
    boolean trim() { return p.getBoolean("trim", true); }
    boolean noRepeats() { return p.getBoolean("noRepeats", true); }
    boolean bassSwap() { return p.getBoolean("bassSwap", true); }
    /** Length of beat-matched blends: 16 or 32 bars, or 0 to use the seconds slider. */
    int bars() { return p.getInt("bars", 16); }
    int fadeSeconds() { return p.getInt("fadeSeconds", 8); }
}
