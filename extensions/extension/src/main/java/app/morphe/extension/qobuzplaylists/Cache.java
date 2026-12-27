package app.morphe.extension.qobuzplaylists;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * An unfinished search or save, written line by line so that it survives errors and the
 * app being closed. Removed once every playlist has been saved.
 */
final class Cache {
    private final File file;

    Cache(File folder) { file = new File(folder, "playlist_search.txt"); }

    /** Every stored line as its fields. A line cut short by a crash is ignored. */
    synchronized List<String[]> lines() {
        List<String[]> lines = new ArrayList<>();
        if (!file.exists()) return lines;
        try (BufferedReader in = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null; ) {
                if (line.endsWith("\t.")) lines.add(line.substring(0, line.length() - 2).split("\t", -1));
            }
        } catch (IOException e) {
            lines.clear();
        }
        return lines;
    }

    List<String[]> lines(String type) {
        List<String[]> matching = new ArrayList<>();
        for (String[] line : lines()) if (line[0].equals(type)) matching.add(line);
        return matching;
    }

    synchronized void add(Object... fields) {
        StringBuilder line = new StringBuilder();
        for (Object f : fields) line.append(String.valueOf(f).replace('\t', ' ').replace('\n', ' ')).append('\t');
        try (Writer out = new OutputStreamWriter(new FileOutputStream(file, true), StandardCharsets.UTF_8)) {
            out.write(line.append(".\n").toString());
        } catch (IOException e) {
            // Out of space: the search carries on, it just cannot be resumed.
        }
    }

    synchronized void clear() {
        if (file.exists() && !file.delete()) file.deleteOnExit();
    }

    int songCount() { return lines("S").size(); }

    /** Playlist name to {playlist id, tracks already added}. The latest line wins. */
    Map<String, String[]> saved() {
        Map<String, String[]> saved = new LinkedHashMap<>();
        for (String[] l : lines("P")) saved.put(l[1], new String[]{l[2], l[3]});
        return saved;
    }
}
