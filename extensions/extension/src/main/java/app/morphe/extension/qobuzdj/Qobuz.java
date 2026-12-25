package app.morphe.extension.qobuzdj;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Every obfuscated name for Qobuz 10.3.0.2. Nothing here edits the queue. */
final class Qobuz {
    static Object call(Object target, String name, Class<?>[] types, Object... args) {
        try {
            Method m = target.getClass().getMethod(name, types);
            m.setAccessible(true);
            return m.invoke(target, args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(name, e);
        }
    }
    static Object call(Object target, String name) { return call(target, name, new Class<?>[0]); }

    static Object field(Object target, String name) {
        try {
            Field f = target.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(target);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(name, e);
        }
    }

    private static Class<?> type(Object any, String name) {
        try {
            return Class.forName(name, false, any.getClass().getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(name, e);
        }
    }

    static Object newDeck(Object factory) { return call(factory, "a"); }
    static int state(Object p) { return (Integer) call(p, "a"); } // 3 ready, 4 ended
    static boolean playWhenReady(Object p) { return (Boolean) call(p, "s"); }
    static void setPlayWhenReady(Object p, boolean v) { call(p, "U", new Class<?>[]{boolean.class}, v); }
    static long position(Object p) { return (Long) call(p, "getCurrentPosition"); }
    static long duration(Object p) { return (Long) call(p, "getDuration"); }
    static float volume(Object p) { return (Float) call(p, "B"); }
    static void setVolume(Object p, float v) { call(p, "h", new Class<?>[]{float.class}, v); }
    static void seek(Object p, long ms) { call(p, "O", new Class<?>[]{long.class}, ms); }
    static void prepare(Object p) { call(p, "g"); }
    static void release(Object p) { call(p, "b"); }
    static int repeatMode(Object p) { return (Integer) call(p, "k"); }
    static Object currentItem(Object p) { return call(p, "N"); }

    /** Next in the player, reported to Qobuz as automatic so that its queue moves on. */
    static void next(Object p) {
        DjBridge.djChangingTrack = true;
        try {
            call(p, "b0");
        } finally {
            DjBridge.djChangingTrack = false;
        }
    }

    static void setItem(Object p, Object item) { call(p, "n0", new Class<?>[]{type(p, "fka")}, item); }

    static void setSpeed(Object p, float speed) {
        try {
            Class<?> params = type(p, "jqc");
            call(p, "d", new Class<?>[]{params}, params.getConstructor(float.class).newInstance(speed));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static void noAudioFocus(Object deck, Object main) {
        call(deck, "g0", new Class<?>[]{type(deck, "sf1"), boolean.class}, call(main, "D"), false);
    }

    /** The item the player already holds after this one, or null. */
    static Object upcoming(Object p) {
        int repeat = repeatMode(p);
        if (repeat == 1) return null;
        Object timeline = call(p, "s0");
        int next = (Integer) call(timeline, "e", new Class<?>[]{int.class, int.class, boolean.class},
                call(p, "j0"), repeat, (Boolean) call(p, "y0"));
        if (next < 0) return null;
        try {
            Class<?> windowType = type(p, "csg");
            Object window = windowType.getConstructor().newInstance();
            for (Class<?> c = timeline.getClass(); c != null; c = c.getSuperclass()) {
                for (Method m : c.getDeclaredMethods()) {
                    if (m.getName().equals("m") && m.getParameterTypes().length == 3
                            && m.getParameterTypes()[1] == windowType) {
                        m.setAccessible(true);
                        m.invoke(timeline, next, window, 0L);
                        return field(window, "c");
                    }
                }
            }
            return null;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static String id(Object item) { return item == null ? null : (String) field(item, "a"); }

    /** The song itself, which stays the same when Qobuz rebuilds its queue. */
    static String track(Object item) {
        Object metadata = item == null ? null : field(item, "d");
        Object bundle = metadata == null ? null : field(metadata, "K");
        Object track = bundle == null ? null : ((android.os.Bundle) bundle).get("com.qobuz.mobile.TRACK_ID");
        return track != null ? track.toString() : id(item);
    }

    /** Qobuz's details on a queue item, e.g. "PLAYLIST_ID". Null if absent. */
    static String extra(Object item, String key) {
        Object metadata = item == null ? null : field(item, "d");
        Object bundle = metadata == null ? null : field(metadata, "K");
        Object value = bundle == null ? null : ((android.os.Bundle) bundle).get("com.qobuz.mobile." + key);
        return value == null ? null : value.toString();
    }

    static String name(Object item) {
        Object metadata = item == null ? null : field(item, "d");
        return metadata == null ? "nothing" : "'" + field(metadata, "a") + "' / " + field(metadata, "b");
    }

    static int sessionId(Object sink) { return (Integer) field(sink, "U"); }

    static int[] format(Object sink) {
        Object config = field(sink, "q");
        if (config == null) config = field(sink, "p");
        if (config == null) return null;
        Object format = field(config, "a");
        if (!"audio/raw".equals(field(format, "p"))) return null;
        return new int[]{(Integer) field(format, "L"), (Integer) field(format, "J"), (Integer) field(format, "M")};
    }

    static long sinkPositionUs(Object sink) {
        return (Long) call(sink, "x", new Class<?>[]{boolean.class}, false);
    }
}
