package app.morphe.extension.qobuzglass;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Glass look for Qobuz 10.3.0.2: the palette's surfaces become translucent, and each
 * window shows a blurred copy of the current artwork behind them.
 */
@SuppressWarnings("unused")
public final class GlassTheme {
    /** Palette field and opacity. a-d and f-i are surfaces; X-Z mini player and bars. */
    private static final String[] FIELDS = {"a", "b", "c", "d", "f", "g", "h", "i", "X", "Y", "Z"};
    private static final float[] ALPHA = {.55f, .60f, .65f, .65f, .60f, .65f, .70f, .70f, .72f, .72f, .72f};

    private static final Map<Activity, ArtworkDrawable> windows =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final ExecutorService loader = Executors.newSingleThreadExecutor();
    private static Application app;
    private static Object player;
    private static Uri shown;
    private static Bitmap backdrop;

    public static void onPalettes() {
        try {
            Class<?> holder = Class.forName("me3", false, GlassTheme.class.getClassLoader());
            for (String name : new String[]{"a", "b", "c"}) {
                Field f = holder.getDeclaredField(name);
                f.setAccessible(true);
                translucent(f.get(null));
            }
        } catch (Throwable t) {
            Log.e("QobuzGlass", "palette unchanged", t);
        }
    }

    private static void translucent(Object palette) throws ReflectiveOperationException {
        for (int i = 0; i < FIELDS.length; i++) {
            Field f = palette.getClass().getDeclaredField(FIELDS[i]);
            f.setAccessible(true);
            f.setLong(palette, withAlpha(f.getLong(palette), ALPHA[i]));
        }
    }

    /** Compose keeps an sRGB colour as ARGB in the upper 32 bits, with zero below. */
    static long withAlpha(long colour, float factor) {
        if ((colour & 0xffffffffL) != 0) return colour; // another colour space
        long alpha = colour >>> 56;
        long scaled = Math.round(alpha * factor);
        return colour & 0x00ffffffffffffffL | scaled << 56;
    }

    public static void onApp(Application application) {
        app = application;
        application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityResumed(Activity activity) {
                try {
                    ArtworkDrawable d = windows.get(activity);
                    if (d == null) {
                        d = new ArtworkDrawable();
                        d.set(backdrop);
                        windows.put(activity, d);
                    }
                    activity.getWindow().setBackgroundDrawable(d);
                } catch (Throwable t) {
                    Log.w("QobuzGlass", "no backdrop", t);
                }
            }
            @Override public void onActivityCreated(Activity a, Bundle b) {}
            @Override public void onActivityStarted(Activity a) {}
            @Override public void onActivityPaused(Activity a) {}
            @Override public void onActivityStopped(Activity a) {}
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
            @Override public void onActivityDestroyed(Activity a) { windows.remove(a); }
        });
    }

    public static void onPlayer(Object exoPlayer) {
        // The AI DJ builds a second player through another route, so this is the audible one.
        if (player == null) main.postDelayed(GlassTheme::poll, 1000);
        player = exoPlayer;
    }

    private static void poll() {
        try {
            Uri uri = artwork(player);
            if (uri != null && !uri.equals(shown)) {
                shown = uri;
                loader.execute(() -> load(uri));
            }
        } catch (Throwable t) {
            Log.w("QobuzGlass", "artwork unknown", t);
        }
        main.postDelayed(GlassTheme::poll, 1000);
    }

    private static Uri artwork(Object p) throws ReflectiveOperationException {
        Method current = p.getClass().getMethod("N"); // getCurrentMediaItem
        current.setAccessible(true);
        Object item = current.invoke(p);
        if (item == null) return null;
        Object metadata = field(item, "d");
        return metadata == null ? null : (Uri) field(metadata, "n"); // artworkUri
    }

    private static Object field(Object target, String name) throws ReflectiveOperationException {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    private static InputStream open(Uri uri) throws java.io.IOException {
        String scheme = uri.getScheme();
        if ("http".equals(scheme) || "https".equals(scheme)) return new URL(uri.toString()).openStream();
        return app.getContentResolver().openInputStream(uri);
    }

    private static void load(Uri uri) {
        try (InputStream in = open(uri)) {
            Bitmap art = BitmapFactory.decodeStream(in);
            if (art == null) return;
            Bitmap small = Bitmap.createScaledBitmap(art, 24, 24, true);
            int[] pixels = new int[24 * 24];
            small.getPixels(pixels, 0, 24, 0, 0, 24, 24);
            Bitmap soft = Bitmap.createBitmap(Blur.blur(pixels, 24, 24, 3), 24, 24, Bitmap.Config.ARGB_8888);
            main.post(() -> {
                if (!uri.equals(shown)) return;
                backdrop = soft;
                synchronized (windows) {
                    for (ArtworkDrawable d : windows.values()) d.set(soft);
                }
            });
        } catch (Throwable t) {
            Log.w("QobuzGlass", "artwork not loaded", t);
        }
    }
}
