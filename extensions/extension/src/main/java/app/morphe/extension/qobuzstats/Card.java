package app.morphe.extension.qobuzstats;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

import java.util.List;
import java.util.Map;

/** The shareable picture, 1080 x 1920, in Qobuz's dark style. Draw off the main thread. */
final class Card {
    private static final int BACK = 0xff121212, TILE = 0xff242424, WHITE = 0xffffffff,
            GREY = 0xffbdbdbd, GOLD = 0xffffcb75;
    private final Context context;
    private final Canvas canvas;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Typeface regular, semi, bold;

    private Card(Context context, Canvas canvas) {
        this.context = context;
        this.canvas = canvas;
        regular = font("qobuz_sans_medium", Typeface.DEFAULT);
        semi = font("qobuz_sans_semi_bold", Typeface.DEFAULT_BOLD);
        bold = font("qobuz_sans_bold", semi);
    }

    static Bitmap draw(Context context, Report r, String period) {
        Bitmap bitmap = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(BACK);
        new Card(context, canvas).fill(r, period);
        return bitmap;
    }

    private Typeface font(String name, Typeface fallback) {
        try {
            int id = context.getResources().getIdentifier(name, "font", context.getPackageName());
            return id == 0 ? fallback : context.getResources().getFont(id);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private void fill(Report r, String period) {
        text("My listening", 72, 150, 76, bold, WHITE, 936, false);
        text(period, 72, 208, 36, regular, GREY, 936, false);
        text(Report.time(r.seconds), 72, 350, 116, bold, GOLD, 936, false);

        String[] figures = {String.valueOf(r.plays), String.valueOf(r.tracks.size()), String.valueOf(r.artists.size())};
        String[] labels = {"plays", "songs", "artists"};
        for (int i = 0; i < 3; i++) {
            float left = 72 + i * 320;
            paint.setColor(TILE);
            canvas.drawRoundRect(new RectF(left, 400, left + 296, 565), 28, 28, paint);
            text(figures[i], left + 148, 490, 64, bold, WHITE, 270, true);
            text(labels[i], left + 148, 538, 32, regular, GREY, 270, true);
        }

        text("Top artists", 72, 665, 48, semi, WHITE, 936, false);
        List<Map.Entry<String, Double>> artists = Report.top(r.byArtist, 3);
        for (int i = 0; i < artists.size(); i++) {
            String name = artists.get(i).getKey();
            float centre = 212 + i * 328;
            Bitmap photo = Art.load(context, "artist", name, r.idOf.get("artist:" + name));
            if (photo == null && r.albumOf.containsKey("artist:" + name)) {
                String theirs = r.albumOf.get("artist:" + name);
                photo = Art.load(context, "album", theirs, r.idOf.get("album:" + theirs));
            }
            picture(photo, name, new RectF(centre - 140, 705, centre + 140, 985), 140);
            text(name, centre, 1045, 36, semi, WHITE, 300, true);
            text(Report.time(artists.get(i).getValue()), centre, 1090, 30, regular, GREY, 300, true);
        }

        text("Top songs", 72, 1185, 48, semi, WHITE, 936, false);
        List<Map.Entry<String, Double>> songs = Report.top(r.byTrack, 5);
        for (int i = 0; i < songs.size(); i++) {
            String key = songs.get(i).getKey(); // "title / artist"
            int split = key.lastIndexOf(" / ");
            String title = split < 0 ? key : key.substring(0, split);
            String artist = split < 0 ? "" : key.substring(split + 3);
            float top = 1225 + i * 122;
            String from = r.albumOf.get(key);
            Bitmap cover = from == null ? null : Art.load(context, "album", from, r.idOf.get("song:" + key));
            picture(cover, title, new RectF(72, top, 172, top + 100), 12);
            text(title, 204, top + 45, 36, semi, WHITE, 804, false);
            text(artist, 204, top + 88, 30, regular, GREY, 804, false);
        }
        text("Qobuz Stats", 540, 1878, 28, regular, GREY, 936, true);
    }

    /** Cropped to a square and clipped to round corners; a lettered tile if there is none. */
    private void picture(Bitmap image, String name, RectF box, float radius) {
        Path shape = new Path();
        shape.addRoundRect(box, radius, radius, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(shape);
        if (image == null) {
            paint.setColor(TILE);
            canvas.drawRect(box, paint);
            String letter = name.isEmpty() ? "?" : name.substring(0, name.offsetByCodePoints(0, 1));
            text(letter.toUpperCase(), box.centerX(), box.centerY() + box.height() * 0.15f,
                    box.height() * 0.42f, bold, GREY, box.width(), true);
        } else {
            float side = Math.min(image.getWidth(), image.getHeight());
            float scale = box.width() / side;
            float width = image.getWidth() * scale, height = image.getHeight() * scale;
            canvas.drawBitmap(image, null, new RectF(box.centerX() - width / 2, box.centerY() - height / 2,
                    box.centerX() + width / 2, box.centerY() + height / 2), paint);
        }
        canvas.restore();
    }

    /** One line, shortened with an ellipsis to fit. y is the baseline. */
    private void text(String value, float x, float y, float size, Typeface face, int colour,
            float width, boolean centred) {
        paint.setTypeface(face);
        paint.setTextSize(size);
        paint.setColor(colour);
        paint.setTextAlign(centred ? Paint.Align.CENTER : Paint.Align.LEFT);
        String fitted = value;
        for (int end = value.length() - 1; end > 0 && paint.measureText(fitted) > width; end--) {
            fitted = value.substring(0, end).trim() + "…";
        }
        canvas.drawText(fitted, x, y, paint);
    }
}
