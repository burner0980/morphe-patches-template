package app.morphe.extension.qobuzplaylists;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads prompts such as "90s and 00s r&b 50%, hip-hop 30%, uk garage". No AI. */
final class Prompt {
    final TreeSet<Integer> decades = new TreeSet<>();                  // 1990, 2000...
    final Map<String, Double> genres = new LinkedHashMap<>();          // share of the whole, sums to 1

    private static final Pattern DECADE = Pattern.compile("\\b(?:(19|20)(\\d)0|(\\d)0)'?s\\b");
    private static final Pattern SHARE = Pattern.compile("(\\d{1,3})\\s*%");

    static Prompt parse(String text) {
        Prompt p = new Prompt();
        String s = text.toLowerCase(Locale.ROOT);
        Matcher d = DECADE.matcher(s);
        while (d.find()) {
            if (d.group(1) != null) {
                p.decades.add(Integer.parseInt(d.group(1) + d.group(2) + "0"));
            } else {
                int tens = Integer.parseInt(d.group(3));
                p.decades.add((tens >= 3 ? 1900 : 2000) + tens * 10); // "90s" 1990, "00s" 2000
            }
        }
        s = DECADE.matcher(s).replaceAll(" ");
        s = s.replaceAll("\\b(songs?|tracks?|music|playlists?|mix|from|the|some|of)\\b", " ");

        List<String> names = new ArrayList<>();
        List<Double> shares = new ArrayList<>();
        for (String part : s.split(",|\\+|;|\\band\\b")) {
            Matcher m = SHARE.matcher(part);
            double share = m.find() ? Double.parseDouble(m.group(1)) : 0;
            String name = SHARE.matcher(part).replaceAll(" ").replaceAll("\\s+", " ").trim();
            if (name.isEmpty()) continue;
            names.add(name);
            shares.add(share);
        }
        double given = 0;
        int blank = 0;
        for (double v : shares) {
            given += v;
            if (v == 0) blank++;
        }
        double each = blank == 0 ? 0 : given < 100 ? (100 - given) / blank : 100.0 / names.size();
        double total = 0;
        for (int i = 0; i < names.size(); i++) {
            double v = shares.get(i) == 0 ? each : shares.get(i);
            p.genres.merge(names.get(i), v, Double::sum);
            total += v;
        }
        for (Map.Entry<String, Double> e : p.genres.entrySet()) e.setValue(e.getValue() / total);
        return p;
    }

    static String decadeName(int decade) {
        return decade >= 2000 ? decade + "s" : (decade % 100) + "s";
    }

    static String plain(String s) {
        return s.toLowerCase(Locale.ROOT).replace("&", "and").replaceAll("[^\\p{L}\\p{N}]", "");
    }

    /** Same song from a remaster, radio edit or compilation gives the same key. */
    static String songKey(String artist, String title) {
        String t = title.toLowerCase(Locale.ROOT)
                .replaceAll("\\([^)]*\\)|\\[[^\\]]*\\]", " ")
                .replaceAll("\\s-\\s.*(remaster|edit|version|mix|mono|stereo).*$", " ");
        return plain(artist) + "|" + plain(t);
    }
}
