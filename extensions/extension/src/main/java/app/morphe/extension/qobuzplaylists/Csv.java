package app.morphe.extension.qobuzplaylists;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Reads a playlist export (Exportify and similar): needs a title and an artist column. */
final class Csv {
    static final class Row {
        final String artist, title, isrc;
        final List<String> credits; // full credit first, lead artist last
        Row(String artist, String title, String isrc, List<String> credits) {
            this.artist = artist;
            this.title = title;
            this.isrc = isrc;
            this.credits = credits;
        }
    }

    /** Handles quoted fields, doubled quotes and line breaks inside quotes. */
    static List<List<String>> parse(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        int start = text.startsWith("\uFEFF") ? 1 : 0;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c != '"') field.append(c);
                else if (i + 1 < text.length() && text.charAt(i + 1) == '"') field.append(text.charAt(++i));
                else quoted = false;
            } else if (c == '"' && field.length() == 0) {
                quoted = true;
            } else if (c == ',') {
                row.add(field.toString());
                field.setLength(0);
            } else if (c == '\n') {
                row.add(field.toString());
                field.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
            } else if (c != '\r') {
                field.append(c);
            }
        }
        if (field.length() > 0 || !row.isEmpty()) {
            row.add(field.toString());
            rows.add(row);
        }
        return rows;
    }

    private static int column(List<String> header, String... names) {
        for (String name : names) {
            for (int i = 0; i < header.size(); i++) {
                if (header.get(i).trim().toLowerCase(Locale.ROOT).equals(name)) return i;
            }
        }
        return -1;
    }

    private static String cell(List<String> row, int i) {
        return i >= 0 && i < row.size() ? row.get(i).trim() : "";
    }

    static List<Row> songs(String text) {
        List<List<String>> rows = parse(text);
        if (rows.isEmpty()) throw new IllegalArgumentException("The file is empty.");
        List<String> header = rows.get(0);
        int title = column(header, "track name", "title", "track", "song", "name");
        int artist = column(header, "artist name(s)", "artist name", "artist", "artists");
        int isrc = column(header, "isrc");
        if (title < 0 || artist < 0) {
            throw new IllegalArgumentException("No title and artist columns in the first line.");
        }
        List<Row> songs = new ArrayList<>();
        for (List<String> row : rows.subList(1, rows.size())) {
            String a = cell(row, artist), t = cell(row, title);
            if (a.isEmpty() || t.isEmpty()) continue;
            List<String> credits = new ArrayList<>();
            credits.add(a);
            String lead = a;
            if (a.contains(";")) {
                lead = a.substring(0, a.indexOf(';')).trim();
            } else if (a.contains(",")) {
                // "A, B" lists two artists, but "Tyler, The Creator" is one.
                String rest = a.substring(a.indexOf(',') + 1).trim();
                if (!rest.toLowerCase(Locale.ROOT).startsWith("the ")) lead = a.substring(0, a.indexOf(',')).trim();
            }
            credits.add(lead);
            songs.add(new Row(a, t, cell(row, isrc), credits));
        }
        return songs;
    }
}
