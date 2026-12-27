package app.morphe.extension.qobuzplaylists;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/** Keeps the app working in the background and shows a progress bar notification. */
public final class ProgressService extends Service implements Runnable {
    private static final String CHANNEL = "qobuz_playlists", CANCEL = "cancel";
    private static final int ID = 72310, DONE_ID = 72311;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock lock;
    private Overlay overlay;
    private boolean finished;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && CANCEL.equals(intent.getAction())) {
            Work.cancel();
            return START_NOT_STICKY;
        }
        manager().createNotificationChannel(new NotificationChannel(CHANNEL, "Playlist builder",
                NotificationManager.IMPORTANCE_LOW));
        startForeground(ID, build(true));
        if (lock == null) {
            lock = ((PowerManager) getSystemService(POWER_SERVICE))
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "qobuz:playlists");
            lock.acquire(2 * 60 * 60 * 1000L);
        }
        if (overlay == null) overlay = new Overlay(this);
        finished = false;
        handler.removeCallbacks(this);
        handler.post(this);
        return START_NOT_STICKY;
    }

    @Override public void run() {
        if (Work.running) {
            manager().notify(ID, build(true));
            int goal = Work.goal(), done = Math.min(Work.done(), goal);
            overlay.show("Playlist " + done + " / " + goal
                    + (goal > 0 ? "  " + done * 100 / goal + "%" : ""));
            handler.postDelayed(this, 1000);
            return;
        }
        if (!finished) { // leave the pill up for five seconds
            finished = true;
            stopForeground(true);
            manager().notify(DONE_ID, build(false));
            overlay.show("Playlist job finished");
            handler.postDelayed(this, 5000);
            return;
        }
        overlay.remove();
        stopSelf();
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(this);
        if (overlay != null) overlay.remove();
        if (lock != null && lock.isHeld()) lock.release();
        super.onDestroy();
    }

    private NotificationManager manager() {
        return (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
    }

    private Notification build(boolean running) {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, PlaylistActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(running ? android.R.drawable.stat_sys_download
                        : android.R.drawable.stat_sys_download_done)
                .setContentTitle(running ? "Building playlist" : "Playlist builder finished")
                .setContentText(Work.message.split("\n")[0])
                .setContentIntent(open)
                .setOnlyAlertOnce(true)
                .setOngoing(running)
                .setAutoCancel(!running);
        if (running) {
            int goal = Work.goal();
            b.setProgress(goal, Math.min(Work.done(), goal), goal == 0);
            PendingIntent cancel = PendingIntent.getService(this, 1,
                    new Intent(this, ProgressService.class).setAction(CANCEL),
                    PendingIntent.FLAG_IMMUTABLE);
            b.addAction(new Notification.Action.Builder(null, "Cancel", cancel).build());
        }
        return b.build();
    }
}
