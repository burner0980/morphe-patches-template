package app.morphe.extension.qobuzplaylists;

import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

/** The progress pill drawn over other apps. Drag to move it, tap to open the builder. */
final class Overlay implements View.OnTouchListener {
    private final Context context;
    private final WindowManager windows;
    private TextView view;
    private WindowManager.LayoutParams where;
    private float downX, downY;
    private int startX, startY;
    private boolean dragged;

    Overlay(Context context) {
        this.context = context;
        this.windows = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
    }

    static boolean allowed(Context context) { return Settings.canDrawOverlays(context); }

    /** Does nothing without the permission. */
    void show(String text) {
        if (!allowed(context)) {
            remove();
            return;
        }
        if (view == null) create();
        if (view != null) view.setText(text);
    }

    private void create() {
        float dp = context.getResources().getDisplayMetrics().density;
        TextView pill = new TextView(context);
        pill.setTextColor(0xffffffff);
        pill.setTextSize(13);
        pill.setPadding((int) (16 * dp), (int) (8 * dp), (int) (16 * dp), (int) (8 * dp));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(0xff242424); // Qobuz's card colour
        shape.setStroke((int) dp, 0xff323232);
        shape.setCornerRadius(100 * dp);
        pill.setBackground(shape);
        pill.setOnTouchListener(this);

        where = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                // Touches outside the pill go to whatever is underneath.
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        where.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        where.y = (int) (40 * dp);
        try {
            windows.addView(pill, where);
            view = pill;
        } catch (RuntimeException e) {
            android.util.Log.w("QobuzPlaylists", "overlay refused", e);
        }
    }

    @Override public boolean onTouch(View v, MotionEvent event) {
        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getRawX();
                downY = event.getRawY();
                startX = where.x;
                startY = where.y;
                dragged = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = event.getRawX() - downX, dy = event.getRawY() - downY;
                dragged |= Math.abs(dx) + Math.abs(dy) > 24;
                if (dragged && view != null) {
                    where.x = startX + (int) dx;
                    where.y = startY + (int) dy;
                    windows.updateViewLayout(view, where);
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragged) {
                    context.startActivity(new Intent(context, PlaylistActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                }
                return true;
            default:
                return false;
        }
    }

    void remove() {
        if (view != null) windows.removeView(view);
        view = null;
    }
}
