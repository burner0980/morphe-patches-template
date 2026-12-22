package app.morphe.extension.qobuzglass;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/** Stretches the tiny blurred artwork over the window; filtering keeps it smooth. */
final class ArtworkDrawable extends Drawable {
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private Bitmap art;

    void set(Bitmap bitmap) {
        art = bitmap;
        invalidateSelf();
    }

    @Override public void draw(Canvas canvas) {
        if (art == null) canvas.drawColor(0xff121216);
        else canvas.drawBitmap(art, null, getBounds(), paint);
    }

    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}
