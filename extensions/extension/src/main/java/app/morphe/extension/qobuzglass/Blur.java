package app.morphe.extension.qobuzglass;

/** Box blur with a saturation lift, so the backdrop takes on the artwork's colours. */
public final class Blur {
    public static int[] blur(int[] source, int w, int h, int passes) {
        int[] in = source.clone(), out = new int[in.length];
        for (int pass = 0; pass < passes; pass++) {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int r = 0, g = 0, b = 0, n = 0;
                    for (int dy = -2; dy <= 2; dy++) {
                        for (int dx = -2; dx <= 2; dx++) {
                            int c = in[Math.max(0, Math.min(h - 1, y + dy)) * w
                                    + Math.max(0, Math.min(w - 1, x + dx))];
                            r += c >> 16 & 255;
                            g += c >> 8 & 255;
                            b += c & 255;
                            n++;
                        }
                    }
                    out[y * w + x] = 0xff000000 | r / n << 16 | g / n << 8 | b / n;
                }
            }
            int[] swap = in;
            in = out;
            out = swap;
        }
        for (int i = 0; i < in.length; i++) {
            int r = in[i] >> 16 & 255, g = in[i] >> 8 & 255, b = in[i] & 255;
            int grey = (r + g + b) / 3;
            in[i] = 0xff000000 | lift(r, grey) << 16 | lift(g, grey) << 8 | lift(b, grey);
        }
        return in;
    }

    private static int lift(int value, int grey) {
        return Math.max(0, Math.min(255, grey + (value - grey) * 3 / 2));
    }
}
