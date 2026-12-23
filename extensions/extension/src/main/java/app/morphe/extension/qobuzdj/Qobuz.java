package app.morphe.extension.qobuzdj;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Every obfuscated name for Qobuz 10.3.0.2 lives here. */
final class Qobuz {
    static Object call(Object target, String name, Class<?>[] types, Object... args) {
        try {
            Method m = target.getClass().getMethod(name, types);
            m.setAccessible(true); // some implementations are not public classes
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
    static int state(Object p) { return (Integer) call(p, "a"); }          // 3 = ready
    static boolean playWhenReady(Object p) { return (Boolean) call(p, "s"); }
    static void setPlayWhenReady(Object p, boolean v) { call(p, "U", new Class<?>[]{boolean.class}, v); }
    static long position(Object p) { return (Long) call(p, "getCurrentPosition"); }
    static long duration(Object p) { return (Long) call(p, "getDuration"); }
    static float volume(Object p) { return (Float) call(p, "B"); }
    static void setVolume(Object p, float v) { call(p, "h", new Class<?>[]{float.class}, v); }
    static void seek(Object p, long ms) { call(p, "O", new Class<?>[]{long.class}, ms); }
    static void next(Object p) {
        DjBridge.djChangingTrack = true;
        try {
            call(p, "b0");
        } finally {
            DjBridge.djChangingTrack = false;
        }
    }
    static void prepare(Object p) { call(p, "g"); }
    static void release(Object p) { call(p, "b"); }
    static boolean shuffle(Object p) { return (Boolean) call(p, "y0"); }
    static Object currentItem(Object p) { return call(p, "N"); }

    static void setItem(Object p, Object item) {
        call(p, "n0", new Class<?>[]{type(p, "fka")}, item);
    }

    static void setSpeed(Object p, float speed) {
        try {
            Class<?> params = type(p, "jqc");
            call(p, "d", new Class<?>[]{params}, params.getConstructor(float.class).newInstance(speed));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Stops the second deck taking audio focus, which would pause the main one. */
    static void noAudioFocus(Object deck, Object main) {
        call(deck, "g0", new Class<?>[]{type(deck, "sf1"), boolean.class}, call(main, "D"), false);
    }

    static int repeatMode(Object p) { return (Integer) call(p, "k"); }   // 1 = one, 2 = all
    static int index(Object p) { return (Integer) call(p, "j0"); }
    static void seekTo(Object p, int index, long ms) {
        DjBridge.djChangingTrack = true;
        try {
            call(p, "p", new Class<?>[]{int.class, long.class}, index, ms);
        } finally {
            DjBridge.djChangingTrack = false;
        }
    }
    static int count(Object p) { return (Integer) call(call(p, "s0"), "o"); }

    /** The index the queue itself would play next, or -1. */
    static int naturalNext(Object p) {
        int repeat = repeatMode(p);
        if (repeat == 1) return -1;
        return (Integer) call(call(p, "s0"), "e",
                new Class<?>[]{int.class, int.class, boolean.class}, index(p), repeat, shuffle(p));
    }

    static Object itemAt(Object p, int index) {
        if (index < 0 || index >= count(p)) return null;
        Object timeline = call(p, "s0");
        try {
            Class<?> windowType = type(p, "csg");
            Object window = windowType.getConstructor().newInstance();
            Method get = null;
            for (Class<?> c = timeline.getClass(); c != null && get == null; c = c.getSuperclass()) {
                for (Method m : c.getDeclaredMethods()) {
                    if (m.getName().equals("m") && m.getParameterTypes().length == 3
                            && m.getParameterTypes()[1] == windowType) get = m;
                }
            }
            if (get == null) return null;
            get.setAccessible(true);
            get.invoke(timeline, index, window, 0L);
            return field(window, "c");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static String id(Object item) { return item == null ? null : (String) field(item, "a"); }

    /** Qobuz's own details on a queue item, e.g. "ARTIST_ID". Null if absent. */
    static String extra(Object item, String key) {
        Object metadata = item == null ? null : field(item, "d");
        Object bundle = metadata == null ? null : field(metadata, "K");
        Object value = bundle == null ? null : ((android.os.Bundle) bundle).get("com.qobuz.mobile." + key);
        return value == null ? null : value.toString();
    }

    static void move(Object controller, int from, int to) {
        call(controller, "w", new Class<?>[]{int.class, int.class}, from, to);
    }

    /** The song itself. The media id changes whenever Qobuz rebuilds the queue. */
    static String track(Object item) {
        String track = extra(item, "TRACK_ID");
        return track != null ? track : id(item);
    }

    /** The song's full length as listed in the catalogue, 0 if unknown. */
    static long listedMs(Object item) {
        Object metadata = item == null ? null : field(item, "d");
        Object bundle = metadata == null ? null : field(metadata, "K");
        Object value = bundle == null ? null
                : ((android.os.Bundle) bundle).get("android.media.metadata.DURATION");
        return value instanceof Long ? (Long) value : 0;
    }

    /** "Title / Artist" for the log. */
    static String name(Object item) {
        Object metadata = item == null ? null : field(item, "d");
        if (metadata == null) return "nothing";
        return "'" + field(metadata, "a") + "' / " + field(metadata, "b");
    }

    static String album(Object item) {
        Object metadata = item == null ? null : field(item, "d");
        Object title = metadata == null ? null : field(metadata, "c");
        return title == null ? null : title.toString();
    }

    static int sessionId(Object sink) { return (Integer) field(sink, "U"); }

    /** {sampleRate, channels, pcmEncoding}, or null if the sink is not receiving PCM. */
    static int[] format(Object sink) {
        Object config = field(sink, "q");
        if (config == null) config = field(sink, "p");
        if (config == null) return null;
        Object format = field(config, "a");
        if (!"audio/raw".equals(field(format, "p"))) return null;
        return new int[]{(Integer) field(format, "L"), (Integer) field(format, "J"), (Integer) field(format, "M")};
    }

    /** Playback position on the same clock as the buffer timestamps. */
    static long sinkPositionUs(Object sink) {
        return (Long) call(sink, "x", new Class<?>[]{boolean.class}, false);
    }
}
