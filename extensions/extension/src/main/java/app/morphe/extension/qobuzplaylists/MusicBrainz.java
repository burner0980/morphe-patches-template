package app.morphe.extension.qobuzplaylists;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

/** The public MusicBrainz web service: one request a second, with an identifying name. */
final class MusicBrainz {
    private static final String ROOT = "https://musicbrainz.org/ws/2/";
    private static final String AGENT =
            "BurnerClaudePlaylists/1.0 ( https://github.com/burner0980/morphe-patches-template )";
    private static long lastRequest;

    private static synchronized String get(String path) throws Exception {
        for (int attempt = 0; ; attempt++) {
            long wait = lastRequest + 1_100 - System.currentTimeMillis();
            if (wait > 0) Thread.sleep(wait);
            lastRequest = System.currentTimeMillis();
            HttpURLConnection http = (HttpURLConnection) new URL(ROOT + path).openConnection();
            http.setConnectTimeout(20_000);
            http.setReadTimeout(30_000);
            http.setRequestProperty("User-Agent", AGENT);
            try {
                int status = http.getResponseCode();
                if (status == 503 && attempt < 4) {
                    Thread.sleep(2_000L * (attempt + 1));
                    continue;
                }
                if (status >= 400) throw new IOException("MusicBrainz refused (HTTP " + status + ")");
                try (InputStream in = http.getInputStream();
                     Scanner s = new Scanner(in, "UTF-8").useDelimiter("\\A")) {
                    return s.hasNext() ? s.next() : "";
                }
            } finally {
                http.disconnect();
            }
        }
    }

    /** Every genre MusicBrainz knows. */
    static List<String> genres() throws Exception {
        List<String> names = new ArrayList<>();
        for (String line : get("genre/all?fmt=txt").split("\n")) {
            if (!line.trim().isEmpty()) names.add(line.trim());
        }
        return names;
    }

    private static String quoted(String tag) {
        return "\"" + tag.replace("\\", " ").replace("\"", " ") + "\"";
    }

    /** kind is "recording" or "artist". years may be null. */
    static JSONObject search(String kind, String tag, int[] years, int offset) throws Exception {
        String query = "tag:" + quoted(tag);
        if (years != null) {
            query += " AND firstreleasedate:[" + years[0] + "-01-01 TO " + years[1] + "-12-31]";
        }
        return new JSONObject(get(kind + "?fmt=json&limit=100&offset=" + offset
                + "&query=" + URLEncoder.encode(query, "UTF-8")));
    }
}
