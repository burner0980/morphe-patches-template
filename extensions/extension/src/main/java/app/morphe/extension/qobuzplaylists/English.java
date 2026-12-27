package app.morphe.extension.qobuzplaylists;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * A guess at whether a song is in English, from its title, artist and store genre.
 * Qobuz gives no lyrics language, so this cannot be certain.
 */
final class English {
    private static final Set<String> ENGLISH = words("the you your i my we our it is are was be to of and in on "
            + "for with not don't can't i'm it's love like baby all that this what when how never just "
            + "one time night day heart girl boy way down up out if so do got get let back want know");
    private static final Set<String> FOREIGN = words("el los las que del corazon corazón quiero contigo por para "
            + "una mi tu yo vida noche amor le les je et des une mon ma mes pas pour avec toi moi amour nuit "
            + "der das und ich nicht ein eine mit liebe mein dein il che sono mio nel della amore você voce "
            + "não nao uma meu minha coração coracao saudade sin como esta este "
            + "du ist wir ja kein keine bist hast auch wenn nur "       // German
            + "het een niet jij ik voor mijn "                         // Dutch
            + "och jag det inte är ikke jeg "                          // Nordic
            + "nie jest się sie że ze "                                // Polish
            + "vous nous sur dans tout rien "                          // French
            + "siempre nada eres más mas");
    private static final String[] OTHER_LANGUAGE_GENRES =
            {"french", "francais", "latin", "german", "deutsch", "italian", "kpop", "jpop", "asia", "brazil"};

    private static Set<String> words(String list) {
        return new HashSet<>(Arrays.asList(list.split(" ")));
    }

    static boolean likely(String title, String artist, String genre) {
        String g = Match.plain(genre == null ? "" : genre);
        for (String other : OTHER_LANGUAGE_GENRES) if (g.contains(other)) return false;
        // Any letter from a non-Latin alphabet rules it out.
        for (char c : (title + artist).toCharArray()) {
            if (Character.isLetter(c) && Character.UnicodeScript.of(c) != Character.UnicodeScript.LATIN) {
                return false;
            }
        }
        int english = 0, foreign = 0;
        boolean accented = false;
        for (String word : title.toLowerCase(Locale.ROOT).replace('’', '\'').split("[^\\p{L}']+")) {
            if (ENGLISH.contains(word)) english++;
            if (FOREIGN.contains(word)) foreign++;
            for (char c : word.toCharArray()) accented |= c > 127;
        }
        return english > 0 ? foreign <= english : foreign == 0 && !accented;
    }
}
