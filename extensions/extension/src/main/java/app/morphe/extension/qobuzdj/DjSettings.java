package app.morphe.extension.qobuzdj;

import android.content.Context;
import android.content.SharedPreferences;

/** The user's switches. Read live, so changes apply without a restart. */
final class DjSettings {
    static final String FILE = "qobuz_ai_dj_settings";
    private final SharedPreferences p;

    DjSettings(Context context) { p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE); }

    boolean enabled() { return p.getBoolean("enabled", true); }
    boolean reorder() { return p.getBoolean("reorder", true); }
    boolean autoplay() { return p.getBoolean("autoplay", true); }
    boolean pure() { return p.getBoolean("pure", false); }
    boolean beatMatch() { return !pure() && p.getBoolean("beatMatch", true); }
    boolean bassSwap() { return !pure() && p.getBoolean("bassSwap", true); }
    boolean levelling() { return !pure() && p.getBoolean("levelling", true); }
    boolean era() { return p.getBoolean("era", true); }
    boolean usb() { return p.getBoolean("usb", true); }
    boolean skipPreviews() { return p.getBoolean("skipPreviews", true); }
    boolean trim() { return p.getBoolean("trim", true); }
    int fadeSeconds() { return p.getInt("fadeSeconds", 12); }
}
