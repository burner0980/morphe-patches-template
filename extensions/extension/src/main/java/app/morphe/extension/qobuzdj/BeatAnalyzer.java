package app.morphe.extension.qobuzdj;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Turns PCM into a 100 Hz onset envelope and fits a tempo and beat phase to it. */
public final class BeatAnalyzer {
    private static final int SIZE = 6000; // 60 s
    private final float[] onset = new float[SIZE];
    private final long[] time = new long[SIZE];
    private int count;
    private int inHop;
    private double low, full, bass, lastFull, lastBass;
    private long lastPts = Long.MIN_VALUE;
    public long firstPts = Long.MIN_VALUE;
    private long firstSoundUs = Long.MIN_VALUE, lastSoundUs = Long.MIN_VALUE;
    private static final double AUDIBLE = 1e-5; // mean square, about -50 dBFS

    /** Time from the first buffer to the first audible sound, or -1 if only silence. */
    public synchronized long leadingSilenceUs() {
        return firstSoundUs == Long.MIN_VALUE ? -1 : firstSoundUs - firstPts;
    }

    /** Time from the first buffer to the last audible sound, or -1 if only silence. */
    public synchronized long lastSoundOffsetUs() {
        return lastSoundUs == Long.MIN_VALUE ? -1 : lastSoundUs - firstPts;
    }

    public static final class Grid {
        public final double periodUs;
        public final long anchorUs; // presentation time of one beat
        Grid(double periodUs, long anchorUs) { this.periodUs = periodUs; this.anchorUs = anchorUs; }
        public double bpm() { return 60e6 / periodUs; }
    }

    /** encoding uses AudioFormat values: 2=16 bit, 4=float, 21=24 bit, 22=32 bit. */
    public synchronized void add(ByteBuffer source, long pts, int rate, int channels, int encoding) {
        if (pts == lastPts || rate <= 0 || channels <= 0) return; // the sink retries buffers
        if (lastPts != Long.MIN_VALUE && (pts < lastPts || pts - lastPts > 5_000_000)) reset();
        lastPts = pts;
        if (firstPts == Long.MIN_VALUE) firstPts = pts;
        int bytes = encoding == 2 ? 2 : encoding == 21 ? 3 : encoding == 4 || encoding == 22 ? 4 : 0;
        if (bytes == 0) return;
        ByteBuffer b = source.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        int hop = rate / 100;
        double alpha = 1 - Math.exp(-2 * Math.PI * 150 / rate);
        int start = b.position(), frame = bytes * channels, frames = b.remaining() / frame;
        for (int i = 0; i < frames; i++) {
            int at = start + i * frame;
            double s;
            if (encoding == 2) s = b.getShort(at) / 32768.0;
            else if (encoding == 4) s = b.getFloat(at);
            else if (encoding == 22) s = b.getInt(at) / 2147483648.0;
            else s = ((b.get(at) & 255) | (b.get(at + 1) & 255) << 8 | b.get(at + 2) << 16) / 8388608.0;
            low += alpha * (s - low); // first channel only is enough for onsets
            full += s * s;
            bass += low * low;
            if (++inHop >= hop) {
                double f = Math.log(1e-7 + full / inHop), l = Math.log(1e-7 + bass / inHop);
                int k = count % SIZE;
                onset[k] = (float) (Math.max(0, f - lastFull) + Math.max(0, l - lastBass));
                time[k] = pts + (i + 1 - hop / 2) * 1_000_000L / rate;
                count++;
                if (full / inHop > AUDIBLE) {
                    if (firstSoundUs == Long.MIN_VALUE) firstSoundUs = time[k];
                    lastSoundUs = time[k];
                }
                lastFull = f; lastBass = l; full = bass = 0; inHop = 0;
            }
        }
    }

    public synchronized void reset() {
        lastPts = firstSoundUs = lastSoundUs = Long.MIN_VALUE;
        count = inHop = 0;
        full = bass = low = lastFull = lastBass = 0;
        firstPts = Long.MIN_VALUE;
    }

    /** Returns null when there is too little audio or no steady pulse. */
    public synchronized Grid analyze(long fromPts, long toPts) {
        float[] x = new float[SIZE];
        long[] t = new long[SIZE];
        int n = 0;
        for (int i = Math.max(0, count - SIZE); i < count; i++) {
            long at = time[i % SIZE];
            if (at < fromPts || at > toPts) continue;
            x[n] = onset[i % SIZE];
            t[n++] = at;
        }
        if (n < 800) return null;
        float mean = 0;
        for (int i = 0; i < n; i++) mean += x[i];
        mean /= n;
        for (int i = 0; i < n; i++) x[i] -= mean;

        double energy = 0;
        for (int i = 0; i < n; i++) energy += x[i] * x[i];
        if (energy <= 0) return null;
        int bestLag = 0;
        double best = 0;
        for (int lag = 33; lag <= 86; lag++) { // about 180 to 70 BPM
            double sum = 0;
            for (int i = lag + 1; i < n; i++) {
                sum += x[i] * (x[i - lag] + 0.5 * (x[i - lag + 1] + x[i - lag - 1]));
            }
            double octave = Math.log(lag / 50.0) / Math.log(2);
            double score = sum / energy * Math.exp(-0.5 * octave * octave);
            if (score > best) { best = score; bestLag = lag; }
        }
        if (best < 0.12) return null;

        // Refine the period and find the phase with a comb filter.
        double bestPeriod = bestLag, bestPhase = 0, comb = -1e9;
        for (double p = bestLag - 1; p <= bestLag + 1; p += 0.02) {
            for (double phase = 0; phase < p; phase += 1) {
                double sum = 0;
                int hits = 0;
                for (double at = phase; at < n - 1; at += p, hits++) sum += x[(int) Math.round(at)];
                if (sum / hits > comb) { comb = sum / hits; bestPeriod = p; bestPhase = phase; }
            }
        }
        double hopUs = (t[n - 1] - t[0]) / (double) (n - 1);
        return new Grid(bestPeriod * hopUs, t[(int) Math.round(bestPhase)]);
    }
}
