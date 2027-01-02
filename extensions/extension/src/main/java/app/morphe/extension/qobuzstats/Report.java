package app.morphe.extension.qobuzstats;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Everything computed from the stored lines: kind, time, track, title, artist, album,
 * genre, seconds, and optionally "rate|bits|output". L = listening time, P = a counted
 * play, K = a skip.
 */
final class Report {
    double seconds, previousSeconds, hiRes, knownQuality, lateNight, morning, weekend;
    int plays, previousPlays, skips, streak, sessions, albumRuns, repeatCount;
    double longestSession, biggestDaySeconds;
    int biggestDay; // yyyymmdd
    long first;     // when recording began
    String lastSong = "", lastAlbumName = ""; // the newest play, whatever the period
    String lastId = "";
    /** A Qobuz track id for "song:…", "album:…" and "artist:…", to fetch pictures exactly. */
    final Map<String, String> idOf = new HashMap<>();
    String repeated = "";
    final Set<String> tracks = new HashSet<>(), artists = new HashSet<>(), previousArtists = new HashSet<>();
    final Map<String, Double> byArtist = new HashMap<>(), byAlbum = new HashMap<>(), byGenre = new HashMap<>(),
            byTrack = new HashMap<>(), byQuality = new HashMap<>(), byOutput = new HashMap<>();
    /** For a song, or "artist:name", an album of theirs, to borrow its cover. */
    final Map<String, String> albumOf = new HashMap<>();
    final List<String> newArtists = new ArrayList<>(), newSongs = new ArrayList<>(), rediscover = new ArrayList<>(),
            recent = new ArrayList<>();
    final TreeMap<Integer, Double> calendar = new TreeMap<>(), months = new TreeMap<>(); // all history
    final Map<Integer, Double> periodMonths = new HashMap<>(); // the chosen period only
    final double[] byHour = new double[24], byDay = new double[7]; // Monday first

    static int day(Calendar c) {
        return c.get(Calendar.YEAR) * 10000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH);
    }

    /** since is 0 for all time. Lines must be oldest first, as they are written. */
    static Report of(Iterable<String> lines, long since, long now) {
        Report r = new Report();
        long before = since == 0 ? Long.MAX_VALUE : since - (now - since); // previous period
        Set<String> heardArtists = new HashSet<>(), heardSongs = new HashSet<>();
        Map<String, Integer> playsPerSong = new HashMap<>(), perDay = new HashMap<>();
        Map<String, Long> lastPlayed = new HashMap<>();
        Map<String, String> names = new HashMap<>();
        long lastListen = 0;
        double session = 0;
        String lastAlbum = "", lastSong = "";
        int run = 0;
        Calendar c = Calendar.getInstance();
        for (String line : lines) {
            String[] f = line.split("\t", -1);
            if (f.length < 8) continue; // a line cut short by a crash
            long time;
            double value;
            try {
                time = Long.parseLong(f[1]);
                value = Double.parseDouble(f[7]);
            } catch (NumberFormatException e) {
                continue;
            }
            if (r.first == 0 || time < r.first) r.first = time;
            c.setTimeInMillis(time);
            String kind = f[0], song = f[3] + " / " + f[4], artist = f[4];
            r.idOf.put("song:" + song, f[2]);
            r.idOf.put("artist:" + artist, f[2]);
            if (!f[5].isEmpty()) r.idOf.put("album:" + f[5] + " / " + artist, f[2]);
            if (kind.equals("L") || kind.equals("P")) {
                r.lastSong = song;
                r.lastAlbumName = f[5].isEmpty() ? "" : f[5] + " / " + artist;
                r.lastId = f[2];
            }
            boolean in = time >= since, earlier = since != 0 && time >= before && time < since;
            if (kind.equals("L")) {
                r.calendar.merge(day(c), value, Double::sum);
                r.months.merge(day(c) / 100, value, Double::sum);
                if (earlier) r.previousSeconds += value;
                if (!in) continue;
                r.seconds += value;
                r.periodMonths.merge(day(c) / 100, value, Double::sum);
                add(r.byArtist, artist, value);
                add(r.byAlbum, f[5].isEmpty() ? "" : f[5] + " / " + artist, value);
                add(r.byGenre, f[6], value);
                add(r.byTrack, song, value);
                if (!f[5].isEmpty()) {
                    r.albumOf.put(song, f[5] + " / " + artist);
                    r.albumOf.put("artist:" + artist, f[5] + " / " + artist);
                }
                int hour = c.get(Calendar.HOUR_OF_DAY), weekday = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7;
                r.byHour[hour] += value;
                r.byDay[weekday] += value;
                if (hour >= 22 || hour < 4) r.lateNight += value;
                if (hour >= 5 && hour < 10) r.morning += value;
                if (weekday >= 5) r.weekend += value;
                if (f.length > 8) quality(r, f[8], value);
                if (lastListen == 0 || time - lastListen > 30 * 60_000L) {
                    r.sessions++;
                    session = 0;
                }
                lastListen = time;
                session += value;
                r.longestSession = Math.max(r.longestSession, session);
            } else if (kind.equals("P")) {
                boolean newArtist = heardArtists.add(artist), newSong = heardSongs.add(f[2]);
                playsPerSong.merge(f[2], 1, Integer::sum);
                lastPlayed.put(f[2], time);
                names.put(f[2], song);
                if (earlier) {
                    r.previousPlays++;
                    r.previousArtists.add(artist);
                }
                if (!in) continue;
                r.plays++;
                r.tracks.add(f[2]);
                r.artists.add(artist);
                if (newArtist) r.newArtists.add(artist);
                if (newSong) r.newSongs.add(song);
                r.recent.add(0, time + "\t" + song);
                if (r.recent.size() > 100) r.recent.remove(100);
                int today = perDay.merge(day(c) + "\t" + f[2], 1, Integer::sum);
                if (today > r.repeatCount) {
                    r.repeatCount = today;
                    r.repeated = song;
                }
                // Three or more songs running from one album counts as album listening.
                run = !f[5].isEmpty() && f[5].equals(lastAlbum) && !f[2].equals(lastSong) ? run + 1 : 1;
                if (run == 3) r.albumRuns++;
                lastAlbum = f[5];
                lastSong = f[2];
            } else if (kind.equals("K") && in) {
                r.skips++;
            }
        }
        for (Map.Entry<Integer, Double> d : r.calendar.entrySet()) {
            boolean inPeriod = since == 0 || d.getKey() >= dayOf(since);
            if (inPeriod && d.getValue() > r.biggestDaySeconds) {
                r.biggestDaySeconds = d.getValue();
                r.biggestDay = d.getKey();
            }
        }
        // Played at least three times, but not for a month.
        for (Map.Entry<String, Integer> e : playsPerSong.entrySet()) {
            if (e.getValue() >= 3 && now - lastPlayed.get(e.getKey()) > 30 * 86_400_000L) {
                r.rediscover.add(names.get(e.getKey()));
            }
        }
        // Days in a row up to today, or yesterday if nothing has played yet today.
        c.setTimeInMillis(now);
        if (!r.calendar.containsKey(day(c))) c.add(Calendar.DAY_OF_MONTH, -1);
        while (r.calendar.containsKey(day(c))) {
            r.streak++;
            c.add(Calendar.DAY_OF_MONTH, -1);
        }
        return r;
    }

    private static int dayOf(long time) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(time);
        return day(c);
    }

    private static void quality(Report r, String text, double value) {
        String[] q = text.split("\\|");
        if (q.length != 3) return;
        add(r.byOutput, q[2], value);
        try {
            int rate = Integer.parseInt(q[0]), bits = Integer.parseInt(q[1]);
            if (rate <= 0) return;
            r.knownQuality += value;
            if (rate > 48_000 || bits > 16 && bits != 32) r.hiRes += value;
            add(r.byQuality, (bits == 32 ? "32-bit float" : bits + "-bit") + " / " + rate / 1000.0 + " kHz", value);
        } catch (NumberFormatException ignored) {
            // unknown format
        }
    }

    private static void add(Map<String, Double> map, String key, double value) {
        if (!key.isEmpty()) map.merge(key, value, Double::sum);
    }

    /** Plain rules over your own numbers; nothing psychological about it. */
    List<String> personality() {
        List<String> traits = new ArrayList<>();
        if (seconds < 3600 || plays < 15) {
            traits.add("Still getting to know you: listen for a little longer.");
            return traits;
        }
        if (lateNight / seconds > 0.3) traits.add("Night Owl: much of your listening is after 10 pm.");
        if (morning / seconds > 0.3) traits.add("Early Riser: you start the day with music.");
        if (weekend / seconds > 0.45) traits.add("Weekender: you save your listening for Saturday and Sunday.");
        if (!byArtist.isEmpty() && top(byArtist, 1).get(0).getValue() / seconds > 0.3) {
            traits.add("Loyalist: one artist has a big share of your time.");
        }
        if (newArtists.size() > artists.size() * 0.5 && artists.size() >= 10) {
            traits.add("Explorer: most artists this period are new to your history.");
        }
        if (albumRuns >= 2) traits.add("Album Listener: you often stay with one record.");
        if (byGenre.size() >= 6 && top(byGenre, 1).get(0).getValue() / seconds < 0.35) {
            traits.add("Genre Hopper: no single style dominates.");
        }
        if (skips > plays * 0.4) traits.add("Curator: you skip until it is just right.");
        if (repeatCount >= 4) traits.add("Repeater: a favourite can go round all day.");
        if (traits.isEmpty()) traits.add("All-Rounder: a bit of everything, evenly.");
        return traits;
    }

    static List<Map.Entry<String, Double>> top(Map<String, Double> map, int count) {
        List<Map.Entry<String, Double>> list = new ArrayList<>(map.entrySet());
        list.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        return list.subList(0, Math.min(count, list.size()));
    }

    static String time(double seconds) {
        long minutes = Math.round(seconds / 60);
        if (minutes < 1 && seconds > 0) return "<1 min";
        return minutes < 60 ? minutes + " min" : minutes / 60 + " h " + minutes % 60 + " min";
    }

    static String change(double now, double before) {
        if (before <= 0) return "nothing to compare";
        long percent = Math.round((now - before) * 100 / before);
        return (percent >= 0 ? "up " : "down ") + Math.abs(percent) + "%";
    }
}
