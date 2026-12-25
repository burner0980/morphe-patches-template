package app.morphe.extension.qobuzplaylists;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Decides whether a Qobuz track is the song asked for. Artist and title must both be the
 * same; only case, accents, punctuation, "feat." and remaster-style labels may differ.
 */
final class Match {
    private static final Pattern FEATURING = Pattern.compile(
            "[\\(\\[]\\s*(feat|ft|featuring)\\b[^\\)\\]]*[\\)\\]]|\\s(feat|ft|featuring)\\.?\\s.*$");
    /** Labels that leave it the same recording to a listener. */
    private static final String SAME = "((\\d{4}\\s)?(digital(ly)?\\s)?remaster(ed)?(\\sversion)?(\\s\\d{4})?"
            + "|mono(\\sversion)?|stereo(\\sversion)?|album version|original mix|original version|explicit)";
    private static final Pattern SAME_BRACKET = Pattern.compile("[\\(\\[]\\s*" + SAME + "\\s*[\\)\\]]");
    private static final Pattern SAME_DASH = Pattern.compile("\\s-\\s+" + SAME + "\\s*$");

    static String plain(String s) {
        return Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFKD)
                .replaceAll("\\p{M}", "").replace("&", "and").replaceAll("[^\\p{L}\\p{N}]", "");
    }

    static String title(String title) {
        String t = title.toLowerCase(Locale.ROOT);
        t = FEATURING.matcher(t).replaceAll("");
        t = SAME_BRACKET.matcher(t).replaceAll("");
        t = SAME_DASH.matcher(t).replaceAll("");
        return plain(t);
    }

    /**
     * credits holds the full artist credit first, then the lead artist on its own.
     * version is Qobuz's separate label, such as "Live" or "Remix".
     */
    static boolean same(List<String> credits, String wantedTitle,
                        String artist, String foundTitle, String version) {
        String a = plain(artist);
        if (a.isEmpty()) return false;
        boolean artistMatches = false;
        for (String credit : credits) artistMatches |= a.equals(plain(credit));
        if (!artistMatches) return false;

        String wanted = title(wantedTitle);
        if (wanted.isEmpty()) return false;
        String found = title(foundTitle);
        String extra = version == null ? "" : version.trim();
        if (extra.isEmpty() || extra.equals("null")
                || extra.toLowerCase(Locale.ROOT).matches(SAME)) {
            return found.equals(wanted);
        }
        // A remix, live take or edit is only right if it was the one asked for.
        return title(foundTitle + " (" + extra + ")").equals(wanted);
    }
}
