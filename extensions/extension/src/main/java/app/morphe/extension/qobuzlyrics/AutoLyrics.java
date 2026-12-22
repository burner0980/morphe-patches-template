package app.morphe.extension.qobuzlyrics;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Opens the full player's lyrics tab when a new track starts, and goes back to the
 * artwork if Qobuz says there are no lyrics. Names are for Qobuz 10.3.0.2.
 */
@SuppressWarnings("unused")
public final class AutoLyrics {
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static WeakReference<Object> screen = new WeakReference<>(null);
    private static WeakReference<Object> lyrics = new WeakReference<>(null);
    private static Object player;
    private static String handled; // track already dealt with
    private static boolean opened; // the lyrics tab is showing because of us
    private static int checks;

    public static void onPlayer(Object exoPlayer) {
        if (player == null) main.postDelayed(AutoLyrics::poll, 1000);
        player = exoPlayer;
    }

    public static void onPlayerScreen(Object viewModel) {
        screen = new WeakReference<>(viewModel);
        handled = null;
        opened = false;
    }

    public static void onLyricsModel(Object viewModel) { lyrics = new WeakReference<>(viewModel); }

    private static void poll() {
        try {
            step();
        } catch (Throwable t) {
            Log.w("QobuzLyrics", "auto lyrics failed", t);
        }
        main.postDelayed(AutoLyrics::poll, 500);
    }

    private static void step() throws ReflectiveOperationException {
        Object model = screen.get();
        if (model == null || !(Boolean) field(model, "U0")) { // player not expanded
            handled = null;
            return;
        }
        Object item = call(player, "N");
        if (item == null) return;
        String id = (String) field(item, "a");
        Object state = value(field(model, "M0"));
        Object tab = field(state, "b");
        Class<?> tabs = tab.getClass().isEnum() ? tab.getClass() : tab.getClass().getSuperclass();
        Object artwork = constant(tabs, "a"), words = constant(tabs, "c");

        if (!id.equals(handled)) {
            handled = id;
            checks = 0;
            if (!hasLyricsAccess(model)) return; // Qobuz would show an upgrade offer instead
            Log.i("QobuzLyrics", "new track, tab " + tab);
            // Leave Queue, Credits and Explore alone if the user is reading them.
            if (tab == artwork) {
                select(model, tabs, words);
                opened = true;
            } else if (tab != words) {
                opened = false;
            }
            return;
        }
        if (!opened) return;
        if (tab != words) { // the user moved away
            opened = false;
            return;
        }
        // Give the new track's lyrics time to load before believing "unavailable".
        if (++checks < 4) return;
        Object lyricsModel = lyrics.get();
        if (lyricsModel == null) return;
        Object shown = value(field(lyricsModel, "D0"));
        if (shown != null && hasNoWords(shown)) {
            select(model, tabs, artwork);
            opened = false;
        }
    }

    /**
     * A failed request shows as "unavailable" (ex9). A track without lyrics instead
     * shows as loaded (bx9) holding the empty result rw9, or an empty list of lines.
     */
    private static boolean hasNoWords(Object shown) throws ReflectiveOperationException {
        String type = shown.getClass().getName();
        if (type.equals("ex9")) return true;
        if (!type.equals("bx9")) return false; // still loading
        Object words = field(shown, "a");
        if (words == null || words.getClass().getName().equals("rw9")) return true;
        Object lines = field(words, "a");
        return lines instanceof java.util.List && ((java.util.List<?>) lines).isEmpty();
    }

    /** The same check Qobuz makes before it opens the lyrics tab. */
    private static boolean hasLyricsAccess(Object model) throws ReflectiveOperationException {
        Object allowed = call(field(field(field(model, "F0"), "d"), "u"), "d");
        return Boolean.TRUE.equals(allowed);
    }

    private static void select(Object model, Class<?> tabs, Object tab) throws ReflectiveOperationException {
        Method m = model.getClass().getMethod("O3", tabs);
        m.setAccessible(true);
        m.invoke(model, tab);
    }

    private static Object constant(Class<?> type, String name) throws ReflectiveOperationException {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(null);
    }

    private static Object field(Object target, String name) throws ReflectiveOperationException {
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(target);
            } catch (NoSuchFieldException e) {
                // look in the parent
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static Object call(Object target, String name) throws ReflectiveOperationException {
        Method m = target.getClass().getMethod(name);
        m.setAccessible(true);
        return m.invoke(target);
    }

    private static Object value(Object stateFlow) throws ReflectiveOperationException {
        return call(stateFlow, "getValue");
    }
}
