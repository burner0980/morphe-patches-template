package app.morphe.extension.qobuzplaylists;

import java.util.Locale;
import java.util.regex.Pattern;

/** Radio edits, intros, outros, interludes and skits do not belong in a playlist. */
final class Unwanted {
    private static final Pattern MARKED = Pattern.compile(
            "\\b(radio[ -]?(edit|mix|version|cut)|intro|outro|interlude|skit)\\b");

    /** version is Qobuz's separate label; seconds is 0 when unknown. */
    static boolean is(String title, String version, long seconds) {
        String text = (title + " " + (version == null ? "" : version)).toLowerCase(Locale.ROOT);
        // Under a minute is nearly always a link between songs, whatever it is called.
        return MARKED.matcher(text).find() || (seconds > 0 && seconds < 60);
    }
}
