package app.morphe.extension.qobuzstats;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** An upright bar chart: one gold column per value, on a shared baseline. */
final class Chart extends View {
    private final String[] labels;
    private final double[] values;
    private final boolean figures; // write each value above its bar; only when there is room
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    int slotDp; // fixed column width, for charts that scroll sideways; 0 fills the screen

    Chart(Context context, String[] labels, double[] values, boolean figures) {
        super(context);
        this.labels = labels;
        this.values = values;
        this.figures = figures;
        dp = context.getResources().getDisplayMetrics().density;
        int font = context.getResources().getIdentifier("qobuz_sans_medium", "font", context.getPackageName());
        Typeface face = font == 0 ? Typeface.DEFAULT : context.getResources().getFont(font);
        paint.setTypeface(face);
        paint.setTextAlign(Paint.Align.CENTER);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = slotDp > 0 ? Math.round(values.length * slotDp * dp) : MeasureSpec.getSize(widthSpec);
        setMeasuredDimension(width, Math.round(200 * dp));
    }

    /** "45m" or "3.5h", short enough to sit over a narrow column. */
    static String figure(double seconds) {
        long minutes = Math.round(seconds / 60);
        if (minutes < 1) return "<1m";
        if (minutes < 60) return minutes + "m";
        double hours = Math.round(minutes / 6.0) / 10.0;
        return (hours == Math.floor(hours) || hours >= 10 ? String.valueOf(Math.round(hours)) : String.valueOf(hours)) + "h";
    }

    @Override protected void onDraw(Canvas canvas) {
        if (values.length == 0) return;
        double most = 0;
        for (double v : values) most = Math.max(most, v);
        float slot = getWidth() / (float) values.length;
        float base = getHeight() - 22 * dp, top = 20 * dp;
        float half = Math.min(slot * 0.34f, 18 * dp);
        paint.setColor(0xff424242);
        canvas.drawRect(new RectF(0, base, getWidth(), base + dp), paint);
        for (int i = 0; i < values.length; i++) {
            float centre = slot * (i + 0.5f);
            float height = most <= 0 ? 0 : (float) (values[i] / most) * (base - top);
            if (values[i] > 0) {
                height = Math.max(height, 3 * dp); // a little listening still shows
                paint.setColor(0xffffcb75);
                canvas.drawRoundRect(new RectF(centre - half, base - height, centre + half, base),
                        3 * dp, 3 * dp, paint);
                if (figures) {
                    paint.setColor(0xffffffff);
                    paint.setTextSize((values.length > 8 && slotDp < 30 ? 9 : 12) * dp);
                    canvas.drawText(figure(values[i]), centre, base - height - 5 * dp, paint);
                }
            }
            if (!labels[i].isEmpty()) {
                paint.setColor(0xffbdbdbd);
                paint.setTextSize(11 * dp);
                canvas.drawText(labels[i], centre, getHeight() - 5 * dp, paint);
            }
        }
    }
}
