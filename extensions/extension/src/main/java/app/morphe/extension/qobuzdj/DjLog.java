package app.morphe.extension.qobuzdj;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** A small on-device log. It stays in the app's private storage unless the user shares it. */
final class DjLog {
    private static final int KEEP = 100_000; // bytes kept when trimming
    private static File file;
    private static String last;

    static synchronized void init(Context context) {
        file = new File(context.getFilesDir(), "qobuz_dj.log");
    }

    static void i(String message) {
        Log.i("QobuzDJ", message);
        write(message);
    }

    static void e(String message, Throwable t) {
        Log.e("QobuzDJ", message, t);
        Throwable cause = t;
        while (cause.getCause() != null) cause = cause.getCause();
        StackTraceElement[] at = t.getStackTrace();
        write("ERROR " + message + ": " + t + (cause == t ? "" : " <- " + cause)
                + (at.length > 0 ? " at " + at[0] : ""));
    }

    private static synchronized void write(String message) {
        if (file == null || message.equals(last)) return; // no repeats
        last = message;
        String line = new SimpleDateFormat("MM-dd HH:mm:ss ", Locale.US).format(new Date()) + message + "\n";
        try (RandomAccessFile out = new RandomAccessFile(file, "rw")) {
            if (out.length() > 2 * KEEP) {
                byte[] tail = new byte[KEEP];
                out.seek(out.length() - KEEP);
                out.readFully(tail);
                out.setLength(0);
                out.seek(0);
                out.write(tail);
            }
            out.seek(out.length());
            out.write(line.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Log.w("QobuzDJ", "log not written", e);
        }
    }

    /** The newest part of the log. */
    static synchronized String read() {
        if (file == null || !file.exists()) return "";
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            byte[] data = new byte[(int) Math.min(KEEP, in.length())];
            in.seek(in.length() - data.length);
            in.readFully(data);
            return new String(data, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "Could not read the log: " + e;
        }
    }

    static synchronized void clear() {
        last = null;
        if (file != null && file.exists() && !file.delete()) Log.w("QobuzDJ", "log not cleared");
    }
}
