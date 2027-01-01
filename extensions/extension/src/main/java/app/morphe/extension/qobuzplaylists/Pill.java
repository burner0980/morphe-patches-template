package app.morphe.extension.qobuzplaylists;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/**
 * A small progress pill over the app's own screens, Qobuz's included. It needs no
 * overlay permission, so it does not appear over other apps.
 */
final class Pill implements Application.ActivityLifecycleCallbacks, Runnable {
    private static Pill instance;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WeakReference<Activity> front = new WeakReference<>(null);
    private TextView view;
    private int finishedTicks;

    /** Call from the main thread whenever work starts, or a screen of ours appears. */
    static void attach(Activity activity) {
        if (instance == null) {
            instance = new Pill();
            activity.getApplication().registerActivityLifecycleCallbacks(instance);
        }
        instance.front = new WeakReference<>(activity);
        instance.handler.removeCallbacks(instance);
        instance.handler.post(instance);
    }

    @Override public void run() {
        finishedTicks = Work.running ? 0 : finishedTicks + 1;
        Activity activity = front.get();
        // Stays for five seconds after finishing, then goes.
        if (activity == null || Work.maker == null || finishedTicks > 10
                || Overlay.allowed(activity)) { // the over-all-apps pill replaces this one
            remove();
            return;
        }
        if (view == null || view.getContext() != activity) add(activity);
        int goal = Work.goal(), done = Math.min(Work.done(), goal);
        view.setText(Work.running
                ? "Playlist " + done + " / " + goal + (goal > 0 ? "  " + done * 100 / goal + "%" : "")
                : "Playlist job finished");
        handler.postDelayed(this, 500);
    }

    private void add(Activity activity) {
        remove();
        float dp = activity.getResources().getDisplayMetrics().density;
        view = new TextView(activity);
        view.setTextColor(0xffffffff);
        view.setTextSize(13);
        view.setPadding((int) (16 * dp), (int) (8 * dp), (int) (16 * dp), (int) (8 * dp));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(0xff242424); // Qobuz's card colour
        shape.setStroke((int) dp, 0xff323232);
        shape.setCornerRadius(100 * dp);
        view.setBackground(shape);
        view.setElevation(12 * dp);
        view.setOnClickListener(v -> activity.startActivity(
                new Intent(activity, PlaylistActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        FrameLayout.LayoutParams where = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        where.topMargin = (int) (56 * dp);
        activity.addContentView(view, where);
    }

    private void remove() {
        if (view != null && view.getParent() instanceof ViewGroup) {
            ((ViewGroup) view.getParent()).removeView(view);
        }
        view = null;
    }

    @Override public void onActivityResumed(Activity a) {
        front = new WeakReference<>(a);
        handler.removeCallbacks(this);
        handler.post(this);
    }
    @Override public void onActivityPaused(Activity a) {
        if (front.get() == a) {
            handler.removeCallbacks(this);
            remove();
            front.clear();
        }
    }
    @Override public void onActivityCreated(Activity a, Bundle b) {}
    @Override public void onActivityStarted(Activity a) {}
    @Override public void onActivityStopped(Activity a) {}
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
    @Override public void onActivityDestroyed(Activity a) {}
}
