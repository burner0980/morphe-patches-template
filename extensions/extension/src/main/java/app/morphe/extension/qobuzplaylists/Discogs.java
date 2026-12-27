package app.morphe.extension.qobuzplaylists;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;
import java.util.Set;

/**
 * Walks Discogs releases of one style, track by track, using the person's own token.
 * It remembers its place, so a second call carries on where the first stopped.
 */
final class Discogs {
    static final class Song {
        final List<String> credits; // full credit first, then the lead artist
        final String title;
        final int year;
        Song(List<String> credits, String title, int year) {
            this.credits = credits;
            this.title = title;
            this.year = year;
        }
    }

    private static final String ROOT = "https://api.discogs.com/";
    private static final String AGENT =
            "BurnerClaudePlaylists/1.0 +https://github.com/burner0980/morphe-patches-template";
    private static long lastRequest;

    private final String token, style;
    private final List<Integer> years = new ArrayList<>(); // 0 means any year
    private final ArrayDeque<Song> songs = new ArrayDeque<>();
    private final ArrayDeque<String> releases = new ArrayDeque<>();
    private String filter = "style";
    private int yearAt, page = 1;
    private boolean anyFound;
    private int emptyInARow;
    boolean englishOnly; // take releases from English-speaking countries only

    private static final Set<String> ENGLISH_COUNTRIES = new java.util.HashSet<>(java.util.Arrays.asList(
            "UK", "US", "Canada", "Australia", "New Zealand", "Ireland", "Jamaica",
            "USA & Canada", "UK & Ireland", "UK & US", "Australia & New Zealand"));

    static boolean englishCountry(String country) { return ENGLISH_COUNTRIES.contains(country); }

    Discogs(String token, String genre, Set<Integer> decades) {
        this.token = token;
        this.style = alias(genre);
        for (int decade : decades) for (int y = decade; y < decade + 10; y++) years.add(y);
        if (years.isEmpty()) years.add(0);
        java.util.Collections.shuffle(years);
    }

    /** Names the two services write differently. */
    static String alias(String genre) {
        switch (genre.toLowerCase(java.util.Locale.ROOT)) {
            case "drum and bass": case "drum & bass": case "dnb": return "Drum n Bass";
            case "r&b": case "rnb": return "RnB/Swing";
            case "hip-hop": return "Hip Hop";
            default: return genre;
        }
    }

    /** Discogs numbers namesakes, "Sade (2)", and marks name variants with a *. */
    static String artistName(String name) {
        return name.replaceAll("\\s*\\(\\d+\\)$", "").replaceAll("\\*$", "").trim();
    }

    private synchronized JSONObject get(String path) throws Exception {
        for (int attempt = 0; ; attempt++) {
            synchronized (Discogs.class) {
                long wait = lastRequest + 1_100 - System.currentTimeMillis();
                if (wait > 0) Thread.sleep(wait);
                lastRequest = System.currentTimeMillis();
            }
            HttpURLConnection http = (HttpURLConnection) new URL(ROOT + path).openConnection();
            http.setConnectTimeout(20_000);
            http.setReadTimeout(30_000);
            http.setRequestProperty("User-Agent", AGENT);
            http.setRequestProperty("Authorization", "Discogs token=" + token);
            try {
                int status = http.getResponseCode();
                if (status == 429 && attempt < 3) {
                    Thread.sleep(30_000);
                    continue;
                }
                if (status == 401) throw new IOException("Discogs rejected the token");
                if (status >= 400) throw new IOException("Discogs refused (HTTP " + status + ")");
                try (InputStream in = http.getInputStream();
                     Scanner s = new Scanner(in, "UTF-8").useDelimiter("\\A")) {
                    return new JSONObject(s.hasNext() ? s.next() : "{}");
                }
            } finally {
                http.disconnect();
            }
        }
    }

    /** The next song, or null when this style is used up. */
    Song next() throws Exception {
        while (songs.isEmpty()) {
            if (!releases.isEmpty()) {
                read(releases.poll());
            } else if (!search()) {
                return null;
            }
        }
        return songs.poll();
    }

    /** Fills the release queue one year at a time, so every year gets a turn. */
    private boolean search() throws Exception {
        while (page <= 20) {
            int year = years.get(yearAt);
            String path = "database/search?type=release&per_page=100&page=" + page + "&" + filter + "="
                    + URLEncoder.encode(style, "UTF-8") + (year == 0 ? "" : "&year=" + year);
            JSONArray results = get(path).optJSONArray("results");
            if (++yearAt == years.size()) {
                yearAt = 0;
                page++;
                if (!anyFound && filter.equals("style")) { // "Hip Hop" is a genre, not a style
                    filter = "genre";
                    page = 1;
                }
            }
            int listed = results == null ? 0 : results.length();
            anyFound |= listed > 0;
            emptyInARow = listed == 0 ? emptyInARow + 1 : 0;
            List<String> wanted = new ArrayList<>();
            for (int i = 0; i < listed; i++) {
                JSONObject result = results.getJSONObject(i);
                if (!englishOnly || englishCountry(result.optString("country"))) {
                    wanted.add(result.optString("id"));
                }
            }
            if (!wanted.isEmpty()) {
                java.util.Collections.shuffle(wanted);
                // A few per year at a time, so one year does not fill the playlist.
                releases.addAll(wanted.subList(0, Math.min(25, wanted.size())));
                return true;
            }
            if (!anyFound && page > 2) return false;
            if (anyFound && emptyInARow >= years.size() * 2) return false;
        }
        return false;
    }

    private void read(String id) throws Exception {
        JSONObject release = get("releases/" + URLEncoder.encode(id, "UTF-8"));
        JSONArray tracks = release.optJSONArray("tracklist");
        int year = (int) release.optLong("year"), taken = 0;
        for (int i = 0; tracks != null && i < tracks.length() && taken < 3; i++) {
            JSONObject track = tracks.getJSONObject(i);
            String kind = track.optString("type_"), title = track.optString("title");
            if ((!kind.isEmpty() && !kind.equals("track")) || title.isEmpty()) continue;
            JSONArray artists = track.optJSONArray("artists");
            if (artists == null || artists.length() == 0) artists = release.optJSONArray("artists");
            if (artists == null || artists.length() == 0) continue;
            StringBuilder full = new StringBuilder();
            String lead = "";
            for (int a = 0; a < artists.length(); a++) {
                JSONObject artist = artists.getJSONObject(a);
                String name = artistName(artist.optString("name"));
                String join = artist.optString("join");
                full.append(name);
                if (a < artists.length() - 1) full.append(join.isEmpty() ? ", " : " " + join + " ");
                if (a == 0) lead = name;
            }
            if (lead.equalsIgnoreCase("Various")) continue;
            List<String> credits = new ArrayList<>();
            credits.add(full.toString());
            credits.add(lead);
            songs.add(new Song(credits, title, year));
            taken++;
        }
    }
}
