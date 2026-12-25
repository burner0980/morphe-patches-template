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

    /** Shown at once, so there is always something to tick. These are matched by name. */
    private static final String[] BASIC = {"Pop/Rock", "Jazz", "Classical", "Electronic",
            "Hip-Hop/Rap", "Soul/Funk/R&B", "Blues/Country/Folk", "World", "Soundtracks"};

    static List<Node> basic() {
        List<Node> top = new ArrayList<>();
        for (String name : BASIC) top.add(new Node(null, name, null));
        return top;
    }

    /** The genre table Qobuz keeps on the phone. Needs no sign-in or network. */
    static List<Node> onPhone(Context context) {
        Map<String, Node> all = new LinkedHashMap<>();
        fromPhone(context, all);
        return tree(all);
    }

    /** The server's tree, merged with the phone's. */
    static List<Node> complete(Context context, PlaylistMaker.Progress progress) throws Exception {
        Map<String, Node> all = new LinkedHashMap<>();
        fromServer(all, null, 0, progress);
        fromPhone(context, all);
        return tree(all);
    }

    /** Asks Qobuz about one genre, leaving out itself and anything above it. */
    static List<Node> childrenOf(String id, java.util.Set<String> above) throws Exception {
        JSONObject reply = Api.call(false, "genre/list", "parent_id", id, "limit", "500");
        JSONObject box = reply.optJSONObject("genres");
        JSONArray items = box == null ? null : box.optJSONArray("items");
        List<Node> children = new ArrayList<>();
        for (int i = 0; items != null && i < items.length(); i++) {
            JSONObject g = items.getJSONObject(i);
            String child = g.optString("id");
            if (!child.equals(id) && !above.contains(child)) {
                children.add(new Node(child, g.optString("name"), id));
            }
        }
        return children;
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
            boolean known = all.containsKey(id);
            Node old = all.get(id);
            // Never move a genre the server listed at the top, or follow a loop.
            if (known && (parent == null || old.parent != null || depth == 0)) continue;
            put(all, id, g.optString("name"), parent);
            if (known) continue;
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
            } catch (Exception e) {
                Log.i("QobuzPlaylists", "no genre table in " + name);
            }
        }
    }
}
