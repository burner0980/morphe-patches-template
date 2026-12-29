package app.morphe.extension.qobuzstats;

import android.app.Application;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Notes what is played, in a file private to the app. Names are for Qobuz 10.3.0.2. */
@SuppressWarnings("unused")
public final class Recorder {
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static Application app;
    private static Object player;
    private static long lastPoll, unsaved, listened, lastPosition;
    private static String mediaId;
    private static String[] song; // track, title, artist, album, genre
    private static boolean counted;

    public static void onApp(Application application) { app = application; }

    public static void onPlayer(Object exoPlayer) {
        if (player == null) main.postDelayed(Recorder::poll, 1000);
        player = exoPlayer;
    }

    static File file(Context context) { return new File(context.getFilesDir(), "listening_stats.tsv"); }

    static synchronized List<String> read(Context context) {
        List<String> lines = new ArrayList<>();
        File file = file(context);
        if (!file.exists()) return lines;
        try (BufferedReader in = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null; ) lines.add(line);
        } catch (IOException e) {
            Log.w("QobuzStats", "not read", e);
        }
        return lines;
    }

    private static synchronized void write(String kind, double seconds) {
        if (app == null || song == null) return;
        StringBuilder line = new StringBuilder(kind).append('\t').append(System.currentTimeMillis());
        for (String part : song) line.append('\t').append(part.replace('\t', ' ').replace('\n', ' '));
        line.append('\t').append(seconds).append('\n');
        try (Writer out = new OutputStreamWriter(new FileOutputStream(file(app), true),
                StandardCharsets.UTF_8)) {
            out.write(line.toString());
        } catch (IOException e) {
            Log.w("QobuzStats", "not written", e);
        }
    }

    private static void flush() {
        if (unsaved >= 1000) write("L", unsaved / 1000.0);
        unsaved = 0;
    }

    private static void poll() {
        try {
            step();
        } catch (Throwable t) {
            Log.w("QobuzStats", "poll failed", t);
        }
        main.postDelayed(Recorder::poll, 1000);
    }

    private static void step() throws Exception {
        long now = SystemClock.elapsedRealtime(), elapsed = Math.min(now - lastPoll, 2000);
        lastPoll = now;
        Object item = call(player, "N");
        if (item == null) return;
        String id = (String) field(item, "a");
        long position = (Long) call(player, "getCurrentPosition");
        long duration = (Long) call(player, "getDuration");
        boolean playing = (Integer) call(player, "a") == 3 && (Boolean) call(player, "s");
        boolean again = counted && position < 5_000 && lastPosition > 30_000; // repeat
        lastPosition = position;
        if (!id.equals(mediaId) || again) {
            flush();
            Object metadata = field(item, "d");
            Object title = field(metadata, "a");
            if (title == null) return; // still loading
            mediaId = id;
            android.os.Bundle extras = (android.os.Bundle) field(metadata, "K");
            song = new String[]{
                    text(extras, "com.qobuz.mobile.TRACK_ID", id), title.toString(),
                    String.valueOf(field(metadata, "b")), text(field(metadata, "c")),
                    text(extras, "android.media.metadata.GENRE", "")};
            listened = 0;
            counted = false;
            return;
        }
        if (!playing) {
            flush();
            return;
        }
        unsaved += elapsed;
        listened += elapsed;
        // A play is 30 seconds, or half of a song shorter than a minute.
        if (!counted && duration > 0 && listened >= Math.min(30_000, duration / 2)) {
            counted = true;
            write("P", 0);
        }
        if (unsaved >= 30_000) flush();
    }

    private static String text(Object value) { return value == null ? "" : value.toString(); }

    private static String text(android.os.Bundle bundle, String key, String fallback) {
        Object value = bundle == null ? null : bundle.get(key);
        return value == null ? fallback : value.toString();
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
