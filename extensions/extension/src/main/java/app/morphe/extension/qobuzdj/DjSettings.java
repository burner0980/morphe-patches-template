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
    /** Beat-matched blends last 8 or 16 bars rather than a number of seconds. */
    boolean bars() { return p.getBoolean("useBars", true); }
    boolean levelling() { return p.getBoolean("levelling", true); }
    boolean phrases() { return p.getBoolean("phrases", true); }
    boolean autoFill() { return p.getBoolean("autoFill", true); }
    int fadeSeconds() { return p.getInt("fadeSeconds", 8); }
}
