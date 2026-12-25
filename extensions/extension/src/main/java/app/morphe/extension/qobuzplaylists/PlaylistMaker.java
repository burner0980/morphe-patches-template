package app.morphe.extension.qobuzplaylists;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Collects tracks from Qobuz's public catalogue. Your library and history are not read. */
final class PlaylistMaker {
    static final class Track {
        final String id, genre;
        final int decade;
        Track(String id, String genre, int decade) { this.id = id; this.genre = genre; this.decade = decade; }
    }

    interface Progress { void say(String message); }

    volatile boolean cancelled;
    private final Prompt prompt;
    private final Map<String, String> ids; // Qobuz genre ids, by name, for ticked genres
    private final int target, artistLimit;
    private final Progress progress;
    private final Set<String> seen = new HashSet<>();
    private final Map<String, Integer> perArtist = new HashMap<>();
    private final Map<String, List<Track>> found = new LinkedHashMap<>();
    private int total;

    PlaylistMaker(Prompt prompt, Map<String, String> ids, int target, Progress progress) {
        this.prompt = prompt;
        this.ids = ids;
        this.target = target;
        this.artistLimit = Math.max(3, target / 70);
        this.progress = progress;
    }

    List<Track> collect() throws Exception {
        for (String genre : prompt.genres.keySet()) found.put(genre, new ArrayList<>());
        for (Map.Entry<String, Double> g : prompt.genres.entrySet()) {
            // Gather a little over the share, so other genres' shortfalls can be filled.
            int want = (int) Math.ceil(target * g.getValue() * 1.3);
            fromFeatured(g.getKey(), want);
            if (found.get(g.getKey()).size() < want) fromPlaylists(g.getKey(), want);
            if (found.get(g.getKey()).size() < want) fromAlbums(g.getKey(), want);
        }
        List<Track> result = new ArrayList<>(), spare = new ArrayList<>();
        for (Map.Entry<String, List<Track>> e : found.entrySet()) {
            Collections.shuffle(e.getValue());
            int share = (int) Math.round(target * prompt.genres.get(e.getKey()));
            int take = Math.min(share, e.getValue().size());
            result.addAll(e.getValue().subList(0, take));
            spare.addAll(e.getValue().subList(take, e.getValue().size()));
        }
        Collections.shuffle(spare);
        while (result.size() < target && !spare.isEmpty()) result.add(spare.remove(spare.size() - 1));
        Collections.shuffle(result);
        return result.size() > target ? result.subList(0, target) : result;
    }

    /** "Soul/Funk/R&B" is searched as a whole and as each of its parts. */
    private static List<String> parts(String genre) {
        List<String> parts = new ArrayList<>();
        parts.add(genre);
        if (genre.contains("/")) {
            for (String part : genre.split("/")) if (!part.trim().isEmpty()) parts.add(part.trim());
        }
        return parts;
    }

    private List<String> queries(String genre) {
        List<String> queries = new ArrayList<>();
        for (String part : parts(genre)) {
            for (int decade : prompt.decades) queries.add(part + " " + Prompt.decadeName(decade));
            queries.add(part);
            queries.add(part + " hits");
            queries.add(part + " classics");
            queries.add("best of " + part);
        }
        return queries;
    }

    /** Qobuz's own editorial picks for a ticked genre. Skipped if Qobuz refuses the call. */
    private void fromFeatured(String genre, int want) throws InterruptedException {
        String id = ids.get(genre);
        if (id == null) return;
        Set<String> visited = new HashSet<>();
        try {
            JSONObject reply = Api.call(false, "playlist/getFeatured", "type", "editor-picks",
                    "genre_ids", id, "limit", "50");
            JSONArray lists = items(reply, "playlists");
            for (int i = 0; i < lists.length() && !done(genre, want); i++) {
                readPlaylist(genre, lists.getJSONObject(i), visited);
            }
        } catch (InterruptedException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            progress.say("Featured playlists unavailable, searching instead...");
        }
        for (String type : new String[]{"best-sellers", "most-streamed", "press-awards"}) {
            try {
                for (int offset = 0; offset < 200 && !done(genre, want); offset += 50) {
                    JSONObject reply = Api.call(false, "album/getFeatured", "type", type,
                            "genre_ids", id, "limit", "50", "offset", String.valueOf(offset));
                    JSONArray albums = items(reply, "albums");
                    if (albums.length() == 0) break;
                    for (int i = 0; i < albums.length() && !done(genre, want); i++) {
                        readAlbum(genre, albums.getJSONObject(i));
                    }
                }
            } catch (InterruptedException | IllegalStateException e) {
                throw e;
            } catch (Exception e) {
                progress.say("Featured albums unavailable, searching instead...");
            }
        }
    }

    private void readPlaylist(String genre, JSONObject list, Set<String> visited) throws Exception {
        String id = list.optString("id"), name = Prompt.plain(list.optString("name"));
        if (!visited.add(id)) return;
        boolean named = false;
        for (String part : parts(genre)) named |= name.contains(Prompt.plain(part));
        JSONObject full = Api.call(false, "playlist/get", "playlist_id", id,
                "extra", "tracks", "limit", "500");
        JSONArray tracks = items(full, "tracks");
        for (int t = 0; t < tracks.length(); t++) {
            JSONObject track = tracks.getJSONObject(t);
            add(genre, track, track.optJSONObject("album"), named);
        }
        report(genre);
    }

    private void readAlbum(String genre, JSONObject album) throws Exception {
        if (!inDecades(year(album)) || !genreMatches(album, genre)) return;
        JSONObject full = Api.call(false, "album/get", "album_id", album.optString("id"));
        JSONArray tracks = items(full, "tracks");
        for (int t = 0; t < Math.min(6, tracks.length()); t++) {
            add(genre, tracks.getJSONObject(t), full, true);
        }
        report(genre);
    }

    private void fromPlaylists(String genre, int want) throws Exception {
        Set<String> visited = new HashSet<>();
        for (String query : queries(genre)) {
            if (done(genre, want)) return;
            JSONObject reply = Api.call(false, "playlist/search", "query", query, "limit", "25");
            JSONArray lists = items(reply, "playlists");
            for (int i = 0; i < lists.length() && !done(genre, want); i++) {
                readPlaylist(genre, lists.getJSONObject(i), visited);
            }
        }
    }

    private void fromAlbums(String genre, int want) throws Exception {
        for (String query : queries(genre)) {
            for (int offset = 0; offset < 100 && !done(genre, want); offset += 50) {
                JSONObject reply = Api.call(false, "album/search", "query", query,
                        "limit", "50", "offset", String.valueOf(offset));
                JSONArray albums = items(reply, "albums");
                if (albums.length() == 0) break;
                for (int i = 0; i < albums.length() && !done(genre, want); i++) {
                    readAlbum(genre, albums.getJSONObject(i));
                }
            }
        }
    }

    private boolean done(String genre, int want) {
        if (cancelled) throw new IllegalStateException("Cancelled");
        return found.get(genre).size() >= want;
    }

    private void report(String genre) {
        progress.say("Searching " + genre + "... " + total + " songs found");
    }

    private static JSONArray items(JSONObject reply, String name) {
        JSONObject box = reply.optJSONObject(name);
        JSONArray items = box == null ? null : box.optJSONArray("items");
        return items == null ? new JSONArray() : items;
    }

    private static int year(JSONObject album) {
        if (album == null) return 0;
        String date = album.optString("release_date_original");
        if (date.length() >= 4) {
            try {
                return Integer.parseInt(date.substring(0, 4));
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        long seconds = album.optLong("released_at");
        if (seconds == 0) return 0;
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(seconds * 1000);
        return c.get(Calendar.YEAR);
    }

    private boolean inDecades(int year) {
        return prompt.decades.isEmpty() || prompt.decades.contains(year / 10 * 10);
    }

    /** A ticked genre matches by Qobuz id, including its sub-genres; typed ones by name. */
    private boolean genreMatches(JSONObject album, String genre) {
        JSONObject g = album == null ? null : album.optJSONObject("genre");
        if (g == null) return false;
        String id = ids.get(genre);
        if (id == null) return Prompt.plain(g.optString("name")).contains(Prompt.plain(genre));
        if (id.equals(g.optString("id"))) return true;
        JSONArray path = g.optJSONArray("path");
        for (int i = 0; path != null && i < path.length(); i++) {
            if (id.equals(path.optString(i))) return true;
        }
        return false;
    }

    /** trusted means the playlist's name or the album's genre already vouches for it. */
    private void add(String genre, JSONObject track, JSONObject album, boolean trusted) {
        if (!track.optBoolean("streamable", true) || (!trusted && !genreMatches(album, genre))) return;
        int year = year(album);
        if (!inDecades(year)) return;
        JSONObject performer = track.optJSONObject("performer");
        if (performer == null && album != null) performer = album.optJSONObject("artist");
        String artist = performer == null ? "" : performer.optString("name");
        String id = track.optString("id"), isrc = track.optString("isrc");
        String song = Prompt.songKey(artist, track.optString("title"));
        if (id.isEmpty() || seen.contains(id) || seen.contains(song)
                || (!isrc.isEmpty() && seen.contains(isrc))) return;
        String artistKey = Prompt.plain(artist);
        int count = perArtist.containsKey(artistKey) ? perArtist.get(artistKey) : 0;
        if (count >= artistLimit) return;
        perArtist.put(artistKey, count + 1);
        seen.add(id);
        seen.add(song);
        if (!isrc.isEmpty()) seen.add(isrc);
        found.get(genre).add(new Track(id, genre, year / 10 * 10));
        total++;
    }

    /** split: 0 one playlist, 1 by decade, 2 by genre, 3 both. */
    static Map<String, List<Track>> group(List<Track> tracks, int split, String title) {
        Map<String, List<Track>> groups = new LinkedHashMap<>();
        for (Track t : tracks) {
            String decade = t.decade > 0 ? Prompt.decadeName(t.decade) : "Undated";
            String name = split == 1 ? decade : split == 2 ? t.genre : split == 3 ? decade + " " + t.genre : title;
            groups.computeIfAbsent(name, k -> new ArrayList<>()).add(t);
        }
        return groups;
    }

    void save(Map<String, List<Track>> groups) throws Exception {
        for (Map.Entry<String, List<Track>> g : groups.entrySet()) {
            JSONObject made = Api.call(true, "playlist/create", "name", g.getKey(),
                    "description", "Made by Burner + Claude", "is_public", "false",
                    "is_collaborative", "false");
            String playlist = made.getString("id");
            List<Track> tracks = g.getValue();
            for (int from = 0; from < tracks.size(); from += 50) {
                if (cancelled) throw new IllegalStateException("Cancelled");
                StringBuilder ids = new StringBuilder();
                for (int i = from; i < Math.min(from + 50, tracks.size()); i++) {
                    if (ids.length() > 0) ids.append(',');
                    ids.append(tracks.get(i).id);
                }
                Api.call(true, "playlist/addTracks", "playlist_id", playlist,
                        "track_ids", ids.toString(), "no_duplicate", "true");
                progress.say("Saving " + g.getKey() + ": " + Math.min(from + 50, tracks.size())
                        + " of " + tracks.size());
            }
        }
    }
}
