package app.morphe.extension.qobuzplaylists;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Qobuz's whole genre tree, from its server and from the copy the app keeps on the phone. */
final class Genres {
    static final class Node {
        final String id, name;
        String parent; // null at the top level
        final List<Node> children = new ArrayList<>();
        Node(String id, String name, String parent) { this.id = id; this.name = name; this.parent = parent; }
    }

    static void put(Map<String, Node> all, String id, String name, String parent) {
        if (id == null || id.isEmpty() || name == null || name.isEmpty()) return;
        if (parent != null && (parent.isEmpty() || parent.equals("0") || parent.equals(id))) parent = null;
        Node known = all.get(id);
        if (known == null) all.put(id, new Node(id, name, parent));
        else if (known.parent == null) known.parent = parent;
    }

    /** Links children to parents and returns the top level. Orphans are shown at the top. */
    static List<Node> tree(Map<String, Node> all) {
        List<Node> top = new ArrayList<>();
        for (Node n : all.values()) n.children.clear();
        for (Node n : all.values()) {
            Node parent = n.parent == null ? null : all.get(n.parent);
            if (parent == null) top.add(n);
            else parent.children.add(n);
        }
        return top;
    }

    static List<Node> load(Context context, PlaylistMaker.Progress progress) throws Exception {
        Map<String, Node> all = new LinkedHashMap<>();
        Exception refused = null;
        try {
            fromServer(all, null, 0, progress);
        } catch (Exception e) {
            refused = e;
        }
        fromPhone(context, all);
        if (all.isEmpty() && refused != null) throw refused;
        return tree(all);
    }

    private static void fromServer(Map<String, Node> all, String parent, int depth,
            PlaylistMaker.Progress progress) throws Exception {
        JSONObject reply = parent == null
                ? Api.call(false, "genre/list", "limit", "500")
                : Api.call(false, "genre/list", "parent_id", parent, "limit", "500");
        JSONObject box = reply.optJSONObject("genres");
        JSONArray items = box == null ? null : box.optJSONArray("items");
        for (int i = 0; items != null && i < items.length(); i++) {
            JSONObject g = items.getJSONObject(i);
            String id = g.optString("id");
            if (all.containsKey(id)) continue; // never follow a loop
            put(all, id, g.optString("name"), parent);
            progress.say("Loading genres... " + all.size());
            if (depth < 4) fromServer(all, id, depth + 1, progress);
        }
    }

    /** Reads any app database that has a genre table. Read only. */
    private static void fromPhone(Context context, Map<String, Node> all) {
        for (String name : context.databaseList()) {
            if (name.endsWith("-journal") || name.endsWith("-wal") || name.endsWith("-shm")) continue;
            try (SQLiteDatabase db = SQLiteDatabase.openDatabase(
                    context.getDatabasePath(name).getPath(), null, SQLiteDatabase.OPEN_READONLY);
                 Cursor c = db.rawQuery("SELECT id, name, parent_id FROM genre", null)) {
                while (c.moveToNext()) put(all, c.getString(0), c.getString(1), c.getString(2));
            } catch (RuntimeException e) {
                Log.i("QobuzPlaylists", "no genre table in " + name);
            }
        }
    }
}
