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
    private final Set<String> musicBrainz = new HashSet<>(); // genres to look up there
    private int total, matched, unmatched, fromDiscogsCount;
    String discogsToken = "";
    Cache cache;
    String stoppedBy; // why a search ended early, or null
    int restored;
    private final Map<String, Integer> decadeQuota = new HashMap<>(), decadeCount = new HashMap<>();
    private boolean anyDecade; // set once short decades have to be made up from others
    volatile int shown, goal; // for the progress bar
    boolean englishOnly;
    private final Map<String, Integer> quota = new LinkedHashMap<>(); // exact share per genre
    private final List<Track> spare = new ArrayList<>(); // already downloaded, past a genre's share

    PlaylistMaker(Prompt prompt, Map<String, String> ids, int target, Progress progress) {
        this.prompt = prompt;
        this.ids = ids;
        this.target = target;
        this.artistLimit = Math.max(3, target / 70);
        this.progress = progress;
    }

    /** These genres are found through MusicBrainz tags first. */
    void useMusicBrainz(Set<String> genres) { musicBrainz.addAll(genres); }

    String sources() {
        return musicBrainz.isEmpty() ? "" : matched + " songs matched through MusicBrainz, "
                + fromDiscogsCount + " through Discogs, "
                + (total - matched - fromDiscogsCount) + " from Qobuz. " + unmatched + " had no exact match.";
    }

    /** Splits the target exactly by share, so the parts always add up to it. */
    static Map<String, Integer> quotas(Map<String, Double> shares, int target) {
        Map<String, Integer> result = new LinkedHashMap<>();
        double running = 0;
        int given = 0;
        for (Map.Entry<String, Double> e : shares.entrySet()) {
            running += e.getValue() * target;
            int upTo = (int) Math.round(running);
            result.put(e.getKey(), Math.min(target, upTo) - given);
            given = Math.min(target, upTo);
        }
        return result;
    }

    /**
     * Divides each genre's share evenly between the decades, keyed "genre|decade".
     * Dealing them out in turn keeps both the genres and the decades even overall.
     */
    static Map<String, Integer> buckets(Map<String, Integer> genres, java.util.Collection<Integer> decades) {
        Map<String, Integer> result = new HashMap<>();
        if (decades.size() < 2) return result; // nothing to balance
        List<Integer> order = new ArrayList<>(decades);
        int next = 0;
        for (Map.Entry<String, Integer> g : genres.entrySet()) {
            for (int i = 0; i < g.getValue(); i++) {
                result.merge(g.getKey() + "|" + order.get(next++ % order.size()), 1, Integer::sum);
            }
        }
        return result;
    }

    private void put(Track t) {
        found.get(t.genre).add(t);
        decadeCount.merge(String.valueOf(t.decade), 1, Integer::sum);
        decadeCount.merge(t.genre + "|" + t.decade, 1, Integer::sum);
    }

    private boolean decadeFull(Track t) {
        if (anyDecade || decadeQuota.isEmpty()) return false;
        String key = t.genre + "|" + t.decade;
        return decadeCount.getOrDefault(key, 0) >= decadeQuota.getOrDefault(key, 0);
    }

    /** The spare that best evens things up: a genre still short, then the thinnest decade. */
    private Track takeSpare() {
        int best = 0;
        long bestRank = Long.MAX_VALUE;
        for (int i = 0; i < spare.size(); i++) {
            Track t = spare.get(i);
            boolean genreShort = found.get(t.genre).size() < quota.get(t.genre);
            long rank = (genreShort ? 0 : 1_000_000)
                    + decadeCount.getOrDefault(String.valueOf(t.decade), 0);
            if (rank < bestRank) {
                bestRank = rank;
                best = i;
            }
        }
        return spare.remove(best);
    }

    /** Never returns more than the target. */
    List<Track> collect() throws Exception {
        quota.putAll(quotas(prompt.genres, target));
        for (String genre : quota.keySet()) found.put(genre, new ArrayList<>());
        decadeQuota.putAll(buckets(quota, prompt.decades));
        goal = target;
        restore();
        shown = total;
        try {
            search();
        } catch (Exception e) {
            stoppedBy = e.getMessage() == null ? e.toString() : e.getMessage();
        }
        return assemble();
    }

    /** Puts back the songs an earlier, unfinished run had found. */
    private void restore() {
        if (cache == null) return;
        for (String[] l : cache.lines("S")) { // S, id, genre, decade, artist, song, isrc
            List<Track> list = found.get(l[2]);
            if (list == null || list.size() >= quota.get(l[2]) || !seen.add(l[1])) continue;
            seen.add(l[5]);
            if (!l[6].isEmpty()) seen.add(l[6]);
            perArtist.merge(l[4], 1, Integer::sum);
            put(new Track(l[1], l[2], Integer.parseInt(l[3])));
            total++;
            restored++;
        }
    }

    private void search() throws Exception {
        for (String genre : quota.keySet()) {
            int want = quota.get(genre);
            if (musicBrainz.contains(genre)) {
                if (discogsToken.isEmpty()) {
                    fromMusicBrainz(genre, want);
                } else {
                    // Half each, then whichever still has songs makes up the rest.
                    Discogs discogs = new Discogs(discogsToken, genre, prompt.decades);
                    discogs.englishOnly = englishOnly;
                    fromDiscogs(discogs, genre, (want + 1) / 2);
                    fromMusicBrainz(genre, want);
                    if (found.get(genre).size() < want) fromDiscogs(discogs, genre, want);
                }
            }
            if (found.get(genre).size() < want) fromFeatured(genre, want);
            if (found.get(genre).size() < want) fromPlaylists(genre, want);
            if (found.get(genre).size() < want) fromAlbums(genre, want);
        }
        // A genre that ran short: make up the total from those with more to give.
        Collections.shuffle(spare);
        List<String> full = new ArrayList<>();
        for (String genre : quota.keySet()) {
            if (found.get(genre).size() >= quota.get(genre)) full.add(genre);
        }
        while (count() < target && !spare.isEmpty()) {
            Track t = takeSpare();
            put(t);
            remember(t, "", "", "");
        }
        anyDecade = true; // fill the total even if a decade has run dry
        for (int i = 0; i < full.size() && count() < target; i++) {
            String genre = full.get(i);
            int have = found.get(genre).size();
            int extra = (int) Math.ceil((target - count()) / (double) (full.size() - i));
            quota.put(genre, have + extra);
            fromPlaylists(genre, have + extra);
        }
    }

    private int count() {
        int count = 0;
        for (List<Track> list : found.values()) count += list.size();
        return count;
    }

    private List<Track> assemble() {
        List<Track> result = new ArrayList<>();
        for (List<Track> list : found.values()) result.addAll(list);
        Collections.shuffle(result);
        return result.size() > target ? new ArrayList<>(result.subList(0, target)) : result;
    }

    private void remember(Track t, String artist, String song, String isrc) {
        if (cache != null) cache.add("S", t.id, t.genre, t.decade, artist, song, isrc);
    }

    /** Tagged recordings first, then tagged artists. Failures fall back to Qobuz alone. */
    private void fromMusicBrainz(String genre, int want) throws InterruptedException {
        String tag = genre.toLowerCase(java.util.Locale.ROOT);
        try {
            List<int[]> ranges = new ArrayList<>();
            for (int decade : prompt.decades) ranges.add(new int[]{decade, decade + 9});
            if (ranges.isEmpty()) ranges.add(null);
            for (int offset = 0; offset < 1500 && !done(genre, want); offset += 100) {
                int seenNow = 0;
                for (int[] years : ranges) {
                    JSONObject reply = MusicBrainz.search("recording", tag, years, offset);
                    JSONArray recordings = reply.optJSONArray("recordings");
                    for (int i = 0; recordings != null && i < recordings.length() && !done(genre, want); i++) {
                        seenNow++;
                        matchRecording(genre, recordings.getJSONObject(i));
                    }
                }
                if (seenNow == 0) break;
            }
            for (int offset = 0; offset < 300 && !done(genre, want); offset += 100) {
                JSONArray artists = MusicBrainz.search("artist", tag, null, offset).optJSONArray("artists");
                if (artists == null || artists.length() == 0) break;
                for (int i = 0; i < artists.length() && !done(genre, want); i++) {
                    matchArtist(genre, artists.getJSONObject(i).optString("name"));
                }
            }
        } catch (InterruptedException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            progress.say("MusicBrainz unavailable (" + e.getMessage() + "), using Qobuz...");
        }
    }

    private void matchRecording(String genre, JSONObject recording) throws Exception {
        String title = recording.optString("title"), date = recording.optString("first-release-date");
        JSONArray credit = recording.optJSONArray("artist-credit");
        if (recording.optBoolean("video", false) || credit == null || credit.length() == 0) return;
        StringBuilder full = new StringBuilder();
        String lead = "";
        for (int i = 0; i < credit.length(); i++) {
            JSONObject part = credit.getJSONObject(i);
            full.append(part.optString("name")).append(part.optString("joinphrase"));
            if (i == 0) lead = part.optString("name");
        }
        int year = 0;
        if (date.length() >= 4 && date.substring(0, 4).matches("\\d{4}")) {
            year = Integer.parseInt(date.substring(0, 4));
        }
        if (!inDecades(year)) return;
        List<String> credits = new ArrayList<>();
        credits.add(full.toString());
        credits.add(lead);
        if (matchOnQobuz(genre, credits, title, year)) matched++;
    }

    private void fromDiscogs(Discogs discogs, String genre, int want) throws InterruptedException {
        try {
            // A cap on lookups, so a style Qobuz barely carries cannot run for hours.
            for (int tried = 0; tried < want * 4 && !done(genre, want); tried++) {
                Discogs.Song song = discogs.next();
                if (song == null) return;
                if (inDecades(song.year) && matchOnQobuz(genre, song.credits, song.title, song.year)) {
                    fromDiscogsCount++;
                }
            }
        } catch (InterruptedException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            progress.say("Discogs unavailable (" + e.getMessage() + "), carrying on...");
            Thread.sleep(2_000);
        }
    }

    private static boolean unwanted(JSONObject track) {
        return Unwanted.is(track.optString("title"), track.optString("version"), track.optLong("duration"));
    }

    final List<String> notFound = new ArrayList<>();

    /** Matches an exported playlist song by song, keeping its order. */
    List<Track> importSongs(List<Csv.Row> rows) {
        List<Track> result = new ArrayList<>();
        int limit = Math.min(rows.size(), 2000); // Qobuz's playlist limit
        goal = limit;
        cache.clear();
        cache.add("T", title);
        try {
            for (int i = 0; i < limit; i++) {
                if (cancelled) throw new IllegalStateException("Cancelled");
                Csv.Row row = rows.get(i);
                JSONObject track = find(row);
                if (track == null) {
                    notFound.add(row.artist + " - " + row.title);
                } else if (seen.add(track.optString("id"))) {
                    Track made = new Track(track.optString("id"), "Imported", 0);
                    result.add(made);
                    cache.add("S", made.id, made.genre, 0, "", "", "");
                }
                shown = i + 1;
                progress.say("Matching " + (i + 1) + " of " + limit + ": " + result.size() + " found");
            }
        } catch (Exception e) {
            stoppedBy = e.getMessage() == null ? e.toString() : e.getMessage();
        }
        return result;
    }

    /** By recording code if the file has one, otherwise exact artist and title. */
    private JSONObject find(Csv.Row row) throws Exception {
        if (!row.isrc.isEmpty()) {
            JSONArray tracks = items(Api.call(false, "catalog/search", "query", row.isrc,
                    "type", "tracks", "limit", "10"), "tracks");
            for (int i = 0; i < tracks.length(); i++) {
                JSONObject track = tracks.getJSONObject(i);
                if (row.isrc.equalsIgnoreCase(track.optString("isrc")) && usable(track)) return track;
            }
        }
        String lead = row.credits.get(row.credits.size() - 1);
        JSONArray tracks = items(Api.call(false, "catalog/search", "query", lead + " " + row.title,
                "type", "tracks", "limit", "15"), "tracks");
        for (int i = 0; i < tracks.length(); i++) {
            JSONObject track = tracks.getJSONObject(i);
            if (usable(track) && Match.same(row.credits, row.title,
                    artistOf(track, track.optJSONObject("album")),
                    track.optString("title"), track.optString("version"))) return track;
        }
        return null;
    }

    /** Streamable, and allowed by the same filters as a search. */
    private boolean usable(JSONObject track) {
        if (!track.optBoolean("streamable", true) || unwanted(track)) return false;
        if (!englishOnly) return true;
        JSONObject album = track.optJSONObject("album");
        JSONObject g = album == null ? null : album.optJSONObject("genre");
        return English.likely(track.optString("title"), artistOf(track, album),
                g == null ? "" : g.optString("name"));
    }

    String title = "Imported playlist";

    /** True if Qobuz has exactly this artist and title, and it was added. */
    private boolean matchOnQobuz(String genre, List<String> credits, String title, int year)
            throws Exception {
        String lead = credits.get(credits.size() - 1);
        JSONArray tracks = items(Api.call(false, "catalog/search", "query", lead + " " + title,
                "type", "tracks", "limit", "15"), "tracks");
        for (int t = 0; t < tracks.length(); t++) {
            JSONObject track = tracks.getJSONObject(t);
            String artist = artistOf(track, track.optJSONObject("album"));
            if (unwanted(track) || !track.optBoolean("streamable", true) || !Match.same(credits, title, artist,
                    track.optString("title"), track.optString("version"))) continue;
            // The catalogue's original date beats a reissue's date on Qobuz.
            boolean added = accept(genre, track, track.optJSONObject("album"), artist,
                    year > 0 ? year : year(track.optJSONObject("album")));
            if (added) report(genre);
            return added;
        }
        unmatched++;
        return false;
    }

    /** A tagged artist's songs: only tracks credited to exactly that name. */
    private void matchArtist(String genre, String name) throws Exception {
        String wanted = Match.plain(name);
        if (wanted.isEmpty()) return;
        JSONArray tracks = items(Api.call(false, "catalog/search", "query", name,
                "type", "tracks", "limit", "50"), "tracks");
        for (int t = 0, added = 0; t < tracks.length() && added < 5
                && found.get(genre).size() < quota.get(genre); t++) {
            JSONObject track = tracks.getJSONObject(t);
            JSONObject album = track.optJSONObject("album");
            String artist = artistOf(track, album);
            if (!track.optBoolean("streamable", true) || !wanted.equals(Match.plain(artist))
                    || !inDecades(year(album))) continue;
            if (accept(genre, track, album, artist, year(album))) {
                added++;
                matched++;
            }
        }
        report(genre);
    }

    private static String artistOf(JSONObject track, JSONObject album) {
        JSONObject performer = track.optJSONObject("performer");
        if (performer == null && album != null) performer = album.optJSONObject("artist");
        return performer == null ? "" : performer.optString("name");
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
        progress.say("Searching " + genre + "... " + found.get(genre).size() + " of " + quota.get(genre)
                + " (" + Math.min(total, target) + " of " + target + " overall)");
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
        if (inDecades(year)) accept(genre, track, album, artistOf(track, album), year);
    }

    /** Adds unless it is a duplicate or that artist already has enough. */
    private boolean accept(String genre, JSONObject track, JSONObject album, String artist, int year) {
        if (unwanted(track)) return false;
        if (englishOnly) {
            JSONObject g = album == null ? null : album.optJSONObject("genre");
            if (!English.likely(track.optString("title"), artist, g == null ? "" : g.optString("name"))) {
                return false;
            }
        }
        String id = track.optString("id"), isrc = track.optString("isrc");
        String song = Prompt.songKey(artist, track.optString("title"));
        if (id.isEmpty() || seen.contains(id) || seen.contains(song)
                || (!isrc.isEmpty() && seen.contains(isrc))) return false;
        String artistKey = Prompt.plain(artist);
        int count = perArtist.containsKey(artistKey) ? perArtist.get(artistKey) : 0;
        if (count >= artistLimit) return false;
        perArtist.put(artistKey, count + 1);
        seen.add(id);
        seen.add(song);
        if (!isrc.isEmpty()) seen.add(isrc);
        Track made = new Track(id, genre, year / 10 * 10);
        if (found.get(genre).size() >= quota.get(genre) || decadeFull(made)) {
            if (spare.size() < 3 * target) spare.add(made); // used if a genre or decade runs short
            return false;
        }
        put(made);
        remember(made, artistKey, song, isrc);
        shown = Math.min(total, target);
        total++;
        return true;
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

    /** Picks up where an interrupted save stopped, without making playlists twice. */
    void save(Map<String, List<Track>> groups) throws Exception {
        Map<String, String[]> earlier = cache.saved();
        int all = 0, before0 = 0;
        for (List<Track> list : groups.values()) all += list.size();
        goal = all;
        for (Map.Entry<String, List<Track>> g : groups.entrySet()) {
            String playlist;
            int done = 0;
            String[] before = earlier.get(g.getKey());
            if (before != null) {
                playlist = before[0];
                done = Integer.parseInt(before[1]);
            } else {
                JSONObject made = Api.call(true, "playlist/create", "name", g.getKey(),
                        "description", "Made by Burner + Claude", "is_public", "false",
                        "is_collaborative", "false");
                playlist = made.getString("id");
                cache.add("P", g.getKey(), playlist, 0);
            }
            List<Track> tracks = g.getValue();
            shown = before0 + done;
            for (int from = done; from < tracks.size(); from += 50) {
                if (cancelled) throw new IllegalStateException("Cancelled");
                StringBuilder ids = new StringBuilder();
                for (int i = from; i < Math.min(from + 50, tracks.size()); i++) {
                    if (ids.length() > 0) ids.append(',');
                    ids.append(tracks.get(i).id);
                }
                Api.call(true, "playlist/addTracks", "playlist_id", playlist,
                        "track_ids", ids.toString(), "no_duplicate", "true");
                cache.add("P", g.getKey(), playlist, Math.min(from + 50, tracks.size()));
                shown = before0 + Math.min(from + 50, tracks.size());
                progress.say("Saving " + g.getKey() + ": " + Math.min(from + 50, tracks.size())
                        + " of " + tracks.size());
            }
            before0 += tracks.size();
        }
        cache.clear(); // everything is in Qobuz now
    }
}
