package app.morphe.extension.qobuzstats;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Scanner;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Small pictures for the stats page, kept in the app's own storage. Covers are saved as
 * music plays; artist photos and older covers are asked of Qobuz when first shown.
 */
@SuppressWarnings("unused")
public final class Art {
    static final ExecutorService worker = Executors.newFixedThreadPool(2);
    private static volatile Object signer; // Qobuz's request signer, names for 10.3.0.2

    public static void onAuth(Object qobuzInterceptor) { signer = qobuzInterceptor; }

    private static File file(Context context, String kind, String name) {
        File folder = new File(context.getFilesDir(), "stats_art");
        folder.mkdirs();
        return new File(folder, kind + Integer.toHexString(name.hashCode()) + "_l.jpg");
    }

    /** Saves the cover of the song now playing, if it is not there already. */
    static void keep(Context context, String albumKey, Uri source) {
        if (source == null) return;
        worker.execute(() -> {
            try {
                File target = file(context, "album", albumKey);
                if (!target.exists()) save(context, source.toString(), target);
            } catch (Throwable t) {
                Log.w("QobuzStats", "cover not saved", t);
            }
        });
    }

    static volatile String problem = ""; // why the last lookup failed, shown on the page

    /**
     * kind is "album" (name "Title / Artist") or "artist". trackId is any song by them, or
     * empty. Null if there is no picture. Not for the main thread.
     */
    static Bitmap load(Context context, String kind, String name, String trackId) {
        try {
            File target = file(context, kind, name);
            if (!target.exists()) {
                String url = byTrack(kind, name, trackId);
                if (url == null) url = search(kind, name);
                if (url != null) save(context, url, target);
            }
            return target.exists() ? BitmapFactory.decodeFile(target.getPath()) : null;
        } catch (Throwable t) {
            Log.w("QobuzStats", "picture not loaded", t);
            problem = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
            return null;
        }
    }

    /** Exact, because it follows the played track's own id to its album and artist. */
    private static String byTrack(String kind, String name, String trackId) throws Exception {
        if (trackId == null || !trackId.matches("\\d+")) return null;
        JSONObject track = ask("track/get", "track_id", trackId);
        if (track == null) return null;
        JSONObject album = track.optJSONObject("album");
        if (kind.equals("album")) return picture(album);
        JSONObject artist = track.optJSONObject("performer");
        // The performer may be a guest; prefer whichever carries the wanted name.
        JSONObject main = album == null ? null : album.optJSONObject("artist");
        if (main != null && plain(main.optString("name")).equals(plain(name))) artist = main;
        if (artist == null || !plain(artist.optString("name")).equals(plain(name))) return null;
        return picture(ask("artist/get", "artist_id", artist.optString("id")));
    }

    private static String picture(JSONObject item) {
        if (item == null) return null;
        JSONObject image = item.optJSONObject("image");
        for (String size : new String[]{"large", "medium", "extralarge", "small", "thumbnail"}) {
            String url = image == null ? "" : image.optString(size);
            if (url.startsWith("http")) return url;
        }
        String picture = item.optString("picture");
        return picture.startsWith("http") ? picture : null;
    }

    private static void save(Context context, String source, File target) throws Exception {
        InputStream in = source.startsWith("http") ? new URL(source).openStream()
                : context.getContentResolver().openInputStream(Uri.parse(source));
        Bitmap full;
        try (InputStream stream = in) {
            full = BitmapFactory.decodeStream(stream);
        }
        if (full == null) return;
        try (OutputStream out = new FileOutputStream(target)) {
            Bitmap.createScaledBitmap(full, 400, 400, true).compress(Bitmap.CompressFormat.JPEG, 85, out);
        }
    }

    static String plain(String s) {
        return Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFKD)
                .replaceAll("\\p{M}", "").replaceAll("[^\\p{L}\\p{N}]", "");
    }

    /** "Album (Deluxe Edition)" and "Album" are the same record as far as a cover goes. */
    private static String bare(String title) {
        return plain(title.replaceAll("\\s*[\\(\\[][^\\)\\]]*[\\)\\]]\\s*$", ""));
    }

    /** By name, for plays with no usable id. The artist must still match exactly. */
    private static String search(String kind, String name) throws Exception {
        boolean album = kind.equals("album");
        int split = album ? name.lastIndexOf(" / ") : -1;
        String title = split < 0 ? name : name.substring(0, split);
        String artist = split < 0 ? name : name.substring(split + 3);
        JSONObject reply = ask("catalog/search", "type", album ? "albums" : "artists",
                "limit", "15", "query", album ? title + " " + artist : name);
        if (reply == null) return null;
        JSONObject box = reply.optJSONObject(album ? "albums" : "artists");
        JSONArray items = box == null ? null : box.optJSONArray("items");
        for (int i = 0; items != null && i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            if (album) {
                JSONObject by = item.optJSONObject("artist");
                if (by == null || !plain(by.optString("name")).equals(plain(artist))
                        || !bare(item.optString("title")).equals(bare(title))) continue;
            } else if (!plain(item.optString("name")).equals(plain(name))) {
                continue;
            }
            String url = picture(item);
            if (url != null) return url;
        }
        return null;
    }

    private static Object field(Object target, String name) throws ReflectiveOperationException {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    /** Whether a track is among the account's favourites. Not for the main thread. */
    public static Boolean isFavourite(String trackId) {
        try {
            JSONObject reply = ask("favorite/getUserFavoriteIds", "limit", "5000");
            if (reply == null) return null;
            JSONArray ids = reply.optJSONArray("tracks");
            for (int i = 0; ids != null && i < ids.length(); i++) {
                if (trackId.equals(ids.optString(i))) return true;
            }
            return false;
        } catch (Exception e) {
            Log.w("QobuzStats", "favourites not read", e);
            return null;
        }
    }

    /** Adds or removes a favourite on the account. True if Qobuz accepted it. */
    public static Boolean setFavourite(String trackId, boolean liked) {
        try {
            return ask(liked ? "favorite/create" : "favorite/delete", "track_ids", trackId) != null;
        } catch (Exception e) {
            Log.w("QobuzStats", "favourite not changed", e);
            return false;
        }
    }

    /** A call with the app's own sign-in; the token is never stored. pairs: name, value. */
    private static JSONObject ask(String endpoint, String... pairs) throws Exception {
        Object s = signer;
        if (s == null) {
            problem = "sign-in not found: open Qobuz and load a page first";
            return null;
        }
        StringBuilder address = new StringBuilder("https://www.qobuz.com/api.json/0.2/").append(endpoint)
                .append("?app_id=").append(URLEncoder.encode((String) field(s, "b"), "UTF-8"));
        for (int i = 0; i < pairs.length; i += 2) {
            address.append('&').append(pairs[i]).append('=').append(URLEncoder.encode(pairs[i + 1], "UTF-8"));
        }
        HttpURLConnection http = (HttpURLConnection) new URL(address.toString()).openConnection();
        http.setConnectTimeout(15_000);
        http.setReadTimeout(15_000);
        http.setRequestProperty("X-Device-Platform", "android");
        try {
            Object store = field(s, "a");
            String token = (String) field(store, "d");
            if (token != null && !token.isEmpty()) {
                http.setRequestProperty("Authorization", "Bearer " + token);
            } else {
                Method m = store.getClass().getMethod("b");
                m.setAccessible(true);
                String legacy = ((SharedPreferences) m.invoke(store)).getString("user_auth", null);
                if (legacy == null) {
                    problem = "not signed in";
                    return null;
                }
                http.setRequestProperty("X-User-Auth-Token", legacy);
            }
            int status = http.getResponseCode();
            if (status != 200) {
                problem = endpoint + " answered HTTP " + status;
                return null;
            }
            try (Scanner in = new Scanner(http.getInputStream(), StandardCharsets.UTF_8.name())
                    .useDelimiter("\\A")) {
                return in.hasNext() ? new JSONObject(in.next()) : null;
            }
        } finally {
            http.disconnect();
        }
    }
}
