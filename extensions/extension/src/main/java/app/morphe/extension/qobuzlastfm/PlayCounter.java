package app.morphe.extension.qobuzlastfm;

/**
 * Last.fm's rule: a song over 30 seconds counts once it has been listened to for half
 * its length or four minutes, whichever comes first. Seeking does not count as listening.
 */
final class PlayCounter {
    private String id;
    private long listened, lastPosition;
    private boolean counted;
    long startedAt; // Unix seconds

    /** Returns true when this is a new play (another song, or the same one again). */
    boolean observe(String song, long position, long elapsed, boolean playing, long unixSeconds) {
        boolean again = song.equals(id) && counted && position < 5_000 && lastPosition > 30_000;
        boolean fresh = !song.equals(id) || again;
        if (fresh) {
            id = song;
            listened = 0;
            counted = false;
            startedAt = unixSeconds;
        } else if (playing) {
            listened += Math.min(elapsed, 2_000);
        }
        lastPosition = position;
        return fresh;
    }

    /** True exactly once per play, when it first qualifies. */
    boolean qualifies(long duration) {
        if (counted || duration <= 30_000 || listened < Math.min(duration / 2, 240_000)) return false;
        counted = true;
        return true;
    }
}
