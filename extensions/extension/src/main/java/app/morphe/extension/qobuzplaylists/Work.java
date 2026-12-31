package app.morphe.extension.qobuzplaylists;

import android.content.Context;
import android.content.Intent;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The one search or save in progress. It belongs to the app, not to any screen. */
final class Work {
    interface Task { void run() throws Exception; }

    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    static volatile boolean running;
    static volatile String message = "";
    static volatile String notFound = "";
    static volatile boolean importing; // the current job came from a file
    static volatile PlaylistMaker maker;
    static volatile List<PlaylistMaker.Track> tracks; // found, not yet saved

    static void say(String text) { message = text; }

    static void start(Context context, PlaylistMaker job, Task task) {
        if (running) return;
        running = true;
        maker = job;
        message = "Working...";
        try {
            context.startForegroundService(new Intent(context, ProgressService.class));
        } catch (RuntimeException e) {
            // Without the notification it still runs while the app stays open.
            android.util.Log.w("QobuzPlaylists", "no background notification", e);
        }
        worker.execute(() -> {
            try {
                task.run();
            } catch (Exception e) {
                message = "Stopped: " + e.getMessage() + "\nProgress is kept.";
            } finally {
                running = false;
            }
        });
    }

    static int done() { PlaylistMaker m = maker; return m == null ? 0 : m.shown; }
    static int goal() { PlaylistMaker m = maker; return m == null ? 0 : m.goal; }

    static void cancel() {
        PlaylistMaker m = maker;
        if (m != null) m.cancelled = true;
    }
}
