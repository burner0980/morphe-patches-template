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
    int fadeSeconds() { return p.getInt("fadeSeconds", 8); }
}
