package app.morphe.extension.qobuzlastfm;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Watches Qobuz's player and reports to Last.fm. Names are for Qobuz 10.3.0.2. */
@SuppressWarnings("unused")
public final class Scrobbler {
    static final String FILE = "qobuz_lastfm";
    private static final Handler main = new Handler(Looper.getMainLooper());
    static final ExecutorService network = Executors.newSingleThreadExecutor();
    private static final PlayCounter counter = new PlayCounter();
    private static Application app;
    private static Object player;
    private static long lastPoll;
    private static JSONObject current;
    private static boolean announced;

    public static void onApp(Application application) { app = application; }

    public static void onPlayer(Object exoPlayer) {
        if (player == null) main.postDelayed(Scrobbler::poll, 1000);
        player = exoPlayer;
    }

    static SharedPreferences store(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    private static void poll() {
        try {
            step();
        } catch (Throwable t) {
            Log.w("QobuzLastFm", "poll failed", t);
        }
        main.postDelayed(Scrobbler::poll, 1000);
    }

    private static void step() throws Exception {
        long now = SystemClock.elapsedRealtime(), elapsed = now - lastPoll;
        lastPoll = now;
        if (app == null || store(app).getString("session", "").isEmpty()) return;
        Object item = call(player, "N");
        if (item == null) return;
        Object metadata = field(item, "d");
        Object title = field(metadata, "a"), artist = field(metadata, "b"), album = field(metadata, "c");
        if (title == null || artist == null) return;

        boolean playing = (Integer) call(player, "a") == 3 && (Boolean) call(player, "s");
        long position = (Long) call(player, "getCurrentPosition");
        long duration = (Long) call(player, "getDuration");
        if (counter.observe((String) field(item, "a"), position, elapsed, playing,
                System.currentTimeMillis() / 1000)) {
            current = new JSONObject().put("track", title.toString()).put("artist", artist.toString())
                    .put("album", album == null ? "" : album.toString())
                    .put("timestamp", counter.startedAt);
            announced = false;
        }
        if (current == null || !playing || duration <= 0) return;
        current.put("duration", duration / 1000);
        if (!announced && duration > 30_000) {
            announced = true;
            nowPlaying(new JSONObject(current.toString()));
        }
        if (counter.qualifies(duration)) {
            JSONObject play = new JSONObject(current.toString());
            network.execute(() -> {
                enqueue(play);
                flush();
            });
        }
    }

    private static Map<String, String> signedIn(String method) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("method", method);
        params.put("api_key", store(app).getString("key", ""));
        params.put("sk", store(app).getString("session", ""));
        return params;
    }

    private static void add(Map<String, String> params, JSONObject play, String suffix) {
        for (String name : new String[]{"track", "artist", "album", "duration"}) {
            String value = play.optString(name);
            if (!value.isEmpty()) params.put(name + suffix, value);
        }
    }

    private static void nowPlaying(JSONObject play) {
        network.execute(() -> {
            try {
                Map<String, String> params = signedIn("track.updateNowPlaying");
                add(params, play, "");
                LastFm.call(params, store(app).getString("secret", ""));
            } catch (Exception e) {
                Log.w("QobuzLastFm", "now playing not sent", e);
            }
        });
    }

    /** Plays wait on disk until Last.fm takes them, so going offline loses nothing. */
    private static void enqueue(JSONObject play) {
        try {
            JSONArray queue = new JSONArray(store(app).getString("queue", "[]"));
            queue.put(play);
            while (queue.length() > 500) queue.remove(0);
            store(app).edit().putString("queue", queue.toString()).apply();
        } catch (Exception e) {
            Log.w("QobuzLastFm", "play not saved", e);
        }
    }

    private static void flush() {
        try {
            SharedPreferences prefs = store(app);
            JSONArray queue = new JSONArray(prefs.getString("queue", "[]"));
            int count = Math.min(50, queue.length());
            if (count == 0) return;
            Map<String, String> params = signedIn("track.scrobble");
            for (int i = 0; i < count; i++) {
                JSONObject play = queue.getJSONObject(i);
                add(params, play, "[" + i + "]");
                params.put("timestamp[" + i + "]", play.getString("timestamp"));
            }
            JSONObject reply = LastFm.call(params, prefs.getString("secret", ""));
            int error = reply.optInt("error");
            if (error == 9) { // the session was revoked: keep the plays for the next sign-in
                prefs.edit().remove("session").putString("status", "Signed out by Last.fm").apply();
                return;
            }
            if (error == 11 || error == 16 || error == 29) return; // try again later
            for (int i = 0; i < count; i++) queue.remove(0);
            prefs.edit().putString("queue", queue.toString()).putString("status",
                    error == 0 ? "Last scrobble sent" : "Refused: " + reply.optString("message")).apply();
        } catch (Exception e) {
            Log.w("QobuzLastFm", "scrobble kept for later", e);
        }
    }

    private static Object call(Object target, String name) throws Exception {
        Method m = target.getClass().getMethod(name);
        m.setAccessible(true);
        return m.invoke(target);
    }

    private static Object field(Object target, String name) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }
}
