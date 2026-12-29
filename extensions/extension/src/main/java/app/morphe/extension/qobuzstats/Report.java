package app.morphe.extension.qobuzstats;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Totals from the stored lines: kind, time, track, title, artist, album, genre, seconds.
 * "L" lines carry listening time; "P" lines mark a counted play.
 */
final class Report {
    double seconds;
    int plays, streak;
    final Set<String> tracks = new HashSet<>(), artists = new HashSet<>();
    final Map<String, Double> byArtist = new HashMap<>(), byAlbum = new HashMap<>(),
            byGenre = new HashMap<>(), byTrack = new HashMap<>();
    final double[] byHour = new double[24], byDay = new double[7]; // Monday first

    static Report of(Iterable<String> lines, long since, long now) {
        Report r = new Report();
        Set<Integer> days = new HashSet<>();
        Calendar c = Calendar.getInstance();
        for (String line : lines) {
            String[] f = line.split("\t", -1);
            if (f.length != 8) continue; // a line cut short by a crash
            long time;
            double value;
            try {
                time = Long.parseLong(f[1]);
                value = Double.parseDouble(f[7]);
            } catch (NumberFormatException e) {
                continue;
            }
            c.setTimeInMillis(time);
            if (f[0].equals("L")) days.add(day(c)); // the streak looks at all history
            if (time < since) continue;
            if (f[0].equals("P")) {
                r.plays++;
                r.tracks.add(f[2]);
                r.artists.add(f[4]);
            } else if (f[0].equals("L")) {
                r.seconds += value;
                add(r.byArtist, f[4], value);
                add(r.byAlbum, f[5].isEmpty() ? "" : f[5] + " / " + f[4], value);
                add(r.byGenre, f[6], value);
                add(r.byTrack, f[3] + " / " + f[4], value);
                r.byHour[c.get(Calendar.HOUR_OF_DAY)] += value;
                r.byDay[(c.get(Calendar.DAY_OF_WEEK) + 5) % 7] += value;
            }
        }
        // Days in a row up to today, or up to yesterday if nothing has played yet today.
        c.setTimeInMillis(now);
        if (!days.contains(day(c))) c.add(Calendar.DAY_OF_MONTH, -1);
        while (days.contains(day(c))) {
            r.streak++;
            c.add(Calendar.DAY_OF_MONTH, -1);
        }
        return r;
    }

    private static int day(Calendar c) { return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR); }

    private static void add(Map<String, Double> map, String key, double value) {
        if (!key.isEmpty()) map.merge(key, value, Double::sum);
    }

    static List<Map.Entry<String, Double>> top(Map<String, Double> map, int count) {
        List<Map.Entry<String, Double>> list = new ArrayList<>(map.entrySet());
        list.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        return list.subList(0, Math.min(count, list.size()));
    }

    static String time(double seconds) {
        long minutes = Math.round(seconds / 60);
        return minutes < 60 ? minutes + " min" : minutes / 60 + " h " + minutes % 60 + " min";
    }
}
