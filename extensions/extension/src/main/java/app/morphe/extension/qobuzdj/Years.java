package app.morphe.extension.qobuzdj;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Release years of queue items, noted as Qobuz builds them. */
final class Years {
    private static final Map<String, Integer> years = new ConcurrentHashMap<>();

    static void note(String id, String releaseDate) {
        int year = parse(releaseDate);
        if (id != null && year > 0) years.put(id, year);
    }

    /** 0 when unknown. */
    static int of(String id) {
        Integer year = id == null ? null : years.get(id);
        return year == null ? 0 : year;
    }

    /** Accepts "1977-02-04", "1977", or a time stamp in seconds or milliseconds. */
    static int parse(String date) {
        if (date == null) return 0;
        String d = date.trim();
        try {
            if (d.matches("\\d{4}(-.*)?")) return Integer.parseInt(d.substring(0, 4));
            if (d.matches("-?\\d{8,}")) {
                long t = Long.parseLong(d);
                Calendar c = new GregorianCalendar();
                c.setTimeInMillis(Math.abs(t) < 100_000_000_000L ? t * 1000 : t);
                return c.get(Calendar.YEAR);
            }
        } catch (NumberFormatException ignored) {
            // not a date we understand
        }
        return 0;
    }

    /** Up to +1.5 for the same period, down to -1.5 for one far away. */
    static double score(int now, int candidate) {
        if (now == 0 || candidate == 0) return 0;
        return Math.max(-1.5, 1.5 - Math.abs(now - candidate) / 8.0);
    }
}
