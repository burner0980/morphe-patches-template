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

    /** kind is "album" (name "Title / Artist") or "artist". Null if none. Not on the main thread. */
    static Bitmap load(Context context, String kind, String name) {
        try {
            File target = file(context, kind, name);
            if (!target.exists()) {
                String url = search(kind, name);
                if (url != null) save(context, url, target);
            }
            return target.exists() ? BitmapFactory.decodeFile(target.getPath()) : null;
        } catch (Throwable t) {
            Log.w("QobuzStats", "picture not loaded", t);
            return null;
        }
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

    /** The picture address from Qobuz's catalogue, only for an exact name match. */
    private static String search(String kind, String name) throws Exception {
        boolean album = kind.equals("album");
        int split = album ? name.lastIndexOf(" / ") : -1;
        String title = split < 0 ? name : name.substring(0, split);
        String artist = split < 0 ? name : name.substring(split + 3);
        JSONObject reply = ask(album ? "albums" : "artists", album ? title + " " + artist : name);
        if (reply == null) return null;
        JSONObject box = reply.optJSONObject(album ? "albums" : "artists");
        JSONArray items = box == null ? null : box.optJSONArray("items");
        for (int i = 0; items != null && i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            if (album) {
                JSONObject by = item.optJSONObject("artist");
                if (by == null || !plain(by.optString("name")).equals(plain(artist))
                        || !plain(item.optString("title")).equals(plain(title))) continue;
            } else if (!plain(item.optString("name")).equals(plain(name))) {
                continue;
            }
            JSONObject image = item.optJSONObject("image");
            if (image == null) continue;
            for (String size : new String[]{"large", "medium", "small", "thumbnail"}) {
                String url = image.optString(size);
                if (url.startsWith("http")) return url;
            }
        }
        return null;
    }

    private static Object field(Object target, String name) throws ReflectiveOperationException {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    /** One catalogue search with the app's own sign-in; the token is never stored. */
    private static JSONObject ask(String type, String query) throws Exception {
        Object s = signer;
        if (s == null) return null;
        URL url = new URL("https://www.qobuz.com/api.json/0.2/catalog/search?app_id="
                + URLEncoder.encode((String) field(s, "b"), "UTF-8") + "&type=" + type + "&limit=10&query="
                + URLEncoder.encode(query, "UTF-8"));
        HttpURLConnection http = (HttpURLConnection) url.openConnection();
        http.setConnectTimeout(15_000);
        http.setReadTimeout(15_000);
        try {
            Object store = field(s, "a");
            String token = (String) field(store, "d");
            if (token != null && !token.isEmpty()) {
                http.setRequestProperty("Authorization", "Bearer " + token);
            } else {
                Method m = store.getClass().getMethod("b");
                m.setAccessible(true);
                String legacy = ((SharedPreferences) m.invoke(store)).getString("user_auth", null);
                if (legacy == null) return null;
                http.setRequestProperty("X-User-Auth-Token", legacy);
            }
            if (http.getResponseCode() != 200) return null;
            try (Scanner in = new Scanner(http.getInputStream(), StandardCharsets.UTF_8.name())
                    .useDelimiter("\\A")) {
                return in.hasNext() ? new JSONObject(in.next()) : null;
            }
        } finally {
            http.disconnect();
        }
    }
}
