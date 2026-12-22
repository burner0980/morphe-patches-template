package app.morphe.extension.qobuzdj;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Turns PCM into a 100 Hz onset envelope and fits a tempo and beat phase to it. */
public final class BeatAnalyzer {
    private static final int SIZE = 6000; // 60 s
    private final float[] onset = new float[SIZE];
    private final long[] time = new long[SIZE];
    private final float[] level = new float[SIZE]; // mean square per hop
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

    // Pitch classes, collected in blocks of about 0.75 s for key detection.
    private static final int BLOCK = 4096, BLOCKS = 80;
    private final float[][] chroma = new float[BLOCKS][12];
    private final long[] chromaTime = new long[BLOCKS];
    private final float[] slow = new float[BLOCK];
    private int slowCount, blocks, decimated;
    private double sum;

    private void collectPitch(double sample, int factor, double slowRate, long pts) {
        sum += sample;
        if (++decimated < factor) return;
        slow[slowCount++] = (float) (sum / factor);
        sum = 0;
        decimated = 0;
        if (slowCount < BLOCK) return;
        slowCount = 0;
        float[] out = chroma[blocks % BLOCKS];
        java.util.Arrays.fill(out, 0);
        for (int midi = 48; midi < 84; midi++) { // C3 to B5, one Goertzel filter each
            double c = 2 * Math.cos(2 * Math.PI * 440 * Math.pow(2, (midi - 69) / 12.0) / slowRate);
            double s1 = 0, s2 = 0;
            for (int i = 0; i < BLOCK; i++) {
                double s0 = slow[i] + c * s1 - s2;
                s2 = s1;
                s1 = s0;
            }
            out[midi % 12] += (float) Math.sqrt(Math.max(0, s1 * s1 + s2 * s2 - c * s1 * s2));
        }
        chromaTime[blocks++ % BLOCKS] = pts;
    }

    private static final double[] MAJOR = {6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88};
    private static final double[] MINOR = {6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17};

    /** 0-11 major from C, 12-23 minor from C, or -1 when there is no clear key. */
    public synchronized int key(long fromPts, long toPts) {
        double[] total = new double[12];
        int used = 0;
        for (int i = Math.max(0, blocks - BLOCKS); i < blocks; i++) {
            long at = chromaTime[i % BLOCKS];
            if (at < fromPts || at > toPts) continue;
            for (int p = 0; p < 12; p++) total[p] += chroma[i % BLOCKS][p];
            used++;
        }
        if (used < 8) return -1;
        int best = -1;
        double bestScore = 0.6;
        for (int key = 0; key < 24; key++) {
            double r = correlate(total, key < 12 ? MAJOR : MINOR, key % 12);
            if (r > bestScore) { bestScore = r; best = key; }
        }
        return best;
    }

    private static double correlate(double[] heard, double[] profile, int tonic) {
        double mh = 0, mp = 0, num = 0, dh = 0, dp = 0;
        for (int i = 0; i < 12; i++) { mh += heard[i] / 12; mp += profile[i] / 12; }
        for (int i = 0; i < 12; i++) {
            double h = heard[(tonic + i) % 12] - mh, p = profile[i] - mp;
            num += h * p;
            dh += h * h;
            dp += p * p;
        }
        return dh == 0 ? 0 : num / Math.sqrt(dh * dp);
    }

    /** DJ harmonic mixing: same key, relative major or minor, or a fifth apart. */
    public static boolean harmonic(int a, int b) {
        if (a < 0 || b < 0 || a == b) return true; // unknown keys never count against a track
        if (a / 12 == b / 12) {
            int step = (b % 12 - a % 12 + 12) % 12;
            return step == 5 || step == 7;
        }
        int major = a < 12 ? a : b, minor = (a < 12 ? b : a) - 12;
        return minor == (major + 9) % 12;
    }

    /**
     * The time of a beat that starts a 16-beat phrase, found from where the level
     * tends to change. Long.MIN_VALUE when nothing stands out.
     */
    public synchronized long phrase(Grid grid, long fromPts, long toPts) {
        double[] score = new double[16];
        int first = Math.max(0, count - SIZE), span = (int) Math.round(4 * grid.periodUs / 10_000);
        for (int i = first + span; i + span < count; i++) {
            long at = time[i % SIZE];
            if (at < fromPts || time[(i + span) % SIZE] > toPts) continue;
            double beat = (at - grid.anchorUs) / grid.periodUs;
            if (Math.abs(beat - Math.rint(beat)) * grid.periodUs > 5_000) continue; // on beats only
            double before = 0, after = 0;
            for (int j = 0; j < span; j++) {
                before += level[(i - 1 - j) % SIZE];
                after += level[(i + j) % SIZE];
            }
            int slot = (int) Math.floorMod((long) Math.rint(beat), 16L);
            score[slot] += Math.abs(Math.log((after + 1e-6) / (before + 1e-6)));
        }
        int best = 0;
        double total = 0;
        for (int i = 0; i < 16; i++) {
            total += score[i];
            if (score[i] > score[best]) best = i;
        }
        if (total <= 0 || score[best] < 2 * total / 16) return Long.MIN_VALUE;
        return grid.anchorUs + Math.round(best * grid.periodUs);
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
        int factor = Math.max(1, rate / 5500);
        int start = b.position(), frame = bytes * channels, frames = b.remaining() / frame;
        for (int i = 0; i < frames; i++) {
            int at = start + i * frame;
            double s;
            if (encoding == 2) s = b.getShort(at) / 32768.0;
            else if (encoding == 4) s = b.getFloat(at);
            else if (encoding == 22) s = b.getInt(at) / 2147483648.0;
            else s = ((b.get(at) & 255) | (b.get(at + 1) & 255) << 8 | b.get(at + 2) << 16) / 8388608.0;
            low += alpha * (s - low); // first channel only is enough for onsets
            collectPitch(s, factor, rate / (double) factor, pts + i * 1_000_000L / rate);
            full += s * s;
            bass += low * low;
            if (++inHop >= hop) {
                double f = Math.log(1e-7 + full / inHop), l = Math.log(1e-7 + bass / inHop);
                int k = count % SIZE;
                onset[k] = (float) (Math.max(0, f - lastFull) + Math.max(0, l - lastBass));
                time[k] = pts + (i + 1 - hop / 2) * 1_000_000L / rate;
                level[k] = (float) (full / inHop);
                count++;
                if (full / inHop > AUDIBLE) {
                    if (firstSoundUs == Long.MIN_VALUE) firstSoundUs = time[k];
                    lastSoundUs = time[k];
                }
                lastFull = f; lastBass = l; full = bass = 0; inHop = 0;
            }
        }
    }

    /** Level of the loud parts (90th percentile) up to the given time, 0 if unknown. */
    public synchronized float loudness(long toPts) {
        float[] values = new float[SIZE];
        int n = 0;
        for (int i = Math.max(0, count - SIZE); i < count; i++) {
            if (time[i % SIZE] <= toPts) values[n++] = level[i % SIZE];
        }
        if (n < 500) return 0;
        java.util.Arrays.sort(values, 0, n);
        return values[n * 9 / 10];
    }

    /**
     * Like lastSoundOffsetUs, but a reverb tail 26 dB under the song's loud parts
     * counts as silence.
     */
    public synchronized long lastBodyOffsetUs(float loud) {
        double floor = Math.max(AUDIBLE, loud * 0.0025);
        for (int i = count - 1; i >= Math.max(0, count - SIZE); i--) {
            if (level[i % SIZE] > floor) return time[i % SIZE] - firstPts;
        }
        return -1;
    }

    /** Speed for a track of period in to match period out, allowing half and double time. */
    public static double stretch(double in, double out) {
        double chosen = 0;
        for (double multiple : new double[]{0.5, 1, 2}) {
            double s = in * multiple / out;
            if (chosen == 0 || Math.abs(s - 1) < Math.abs(chosen - 1)) chosen = s;
        }
        return chosen;
    }

    public synchronized void reset() {
        lastPts = firstSoundUs = lastSoundUs = Long.MIN_VALUE;
        count = inHop = 0;
        slowCount = blocks = decimated = 0;
        sum = 0;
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
