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
    private static volatile boolean playingNow;

    /** {title, artist, album, track id} of the song playing right now, or null. */
    static String[] nowPlaying() {
        String[] s = song;
        return playingNow && s != null ? new String[]{s[1], s[2], s[3], s[0]} : null;
    }
    private static volatile String quality = "0|0|Unknown"; // rate|bits|output
    private static volatile long qualityAt;

    /** Called on the playback thread for each block of audio; looks once every 2 s. */
    public static void onAudio(Object sink) {
        long now = SystemClock.elapsedRealtime();
        if (now - qualityAt < 2000 || app == null) return;
        qualityAt = now;
        try {
            Object config = field(sink, "q");
            if (config == null) config = field(sink, "p");
            if (config == null) return;
            Object format = field(config, "a");
            if (!"audio/raw".equals(field(format, "p"))) return;
            int encoding = (Integer) field(format, "M");
            int bits = encoding == 2 ? 16 : encoding == 21 ? 24 : encoding == 4 || encoding == 22 ? 32 : 0;
            quality = field(format, "L") + "|" + bits + "|" + output();
        } catch (Throwable t) {
            Log.w("QobuzStats", "format unknown", t);
        }
    }

    /** The most specific output connected, which is where Android normally sends music. */
    private static String output() {
        android.media.AudioManager audio =
                (android.media.AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        String found = "Phone speaker";
        for (android.media.AudioDeviceInfo d : audio.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)) {
            int type = d.getType();
            if (type == 11 || type == 22) return "USB DAC or headset";
            if (type == 8) found = "Bluetooth";
            else if (type == 3 || type == 4) found = "Wired headphones";
        }
        return found;
    }

    public static void onApp(Application application) { app = application; }

    /** Qobuz's player, for the other screens' mini player. */
    public static Object player() { return player; }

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
        line.append('\t').append(seconds);
        if (kind.equals("L")) line.append('\t').append(quality);
        line.append('\n');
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
        playingNow = playing;
        boolean again = counted && position < 5_000 && lastPosition > 30_000; // repeat
        lastPosition = position;
        if (!id.equals(mediaId) || again) {
            flush();
            // Left after a few seconds without counting as a play: a skip.
            if (!id.equals(mediaId) && song != null && !counted && listened >= 1000 && listened < 30_000) {
                write("K", 0);
            }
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
            if (!song[3].isEmpty()) { // album: keep its cover for the stats page
                android.net.Uri cover = (android.net.Uri) field(metadata, "n");
                String listed = text(extras, "android.media.metadata.ALBUM_ART_URI", "");
                if (cover == null && !listed.isEmpty()) cover = android.net.Uri.parse(listed);
                Art.keep(app, song[3] + " / " + song[2], cover);
            }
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
