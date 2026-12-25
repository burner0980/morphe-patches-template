package app.morphe.extension.qobuzplaylists;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The "Qobuz Playlists" screen: describe, build, check the counts, then save. */
public final class PlaylistActivity extends Activity {
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final String[] SPLITS = {"One playlist", "Split by decade", "Split by genre", "Split by both"};
    private EditText prompt;
    private TextView status;
    private PlaylistMaker maker;
    private List<PlaylistMaker.Track> tracks;
    private String title;
    private int split;
    private boolean busy, genresLoaded;
    private final TreeSet<Integer> decades = new TreeSet<>();
    private final Map<String, String> ticked = new LinkedHashMap<>(); // genre name to Qobuz id
    private LinearLayout genreList;
    private Button retry;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setTitle("Qobuz Playlists");
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(48, 48, 48, 48);
        list.setKeepScreenOn(true);

        heading(list, "Decades (none ticked means any)");
        for (int decade = 2020; decade >= 1920; decade -= 10) {
            final int value = decade;
            CheckBox box = new CheckBox(this);
            box.setText(decade + "s");
            box.setOnCheckedChangeListener((view, on) -> {
                if (on) decades.add(value);
                else decades.remove(value);
            });
            list.addView(box);
        }

        heading(list, "Genres (+ shows sub-genres)");
        genreList = new LinearLayout(this);
        genreList.setOrientation(LinearLayout.VERTICAL);
        list.addView(genreList);
        retry = button(list, "Load genres", this::loadTopGenres);

        prompt = new EditText(this);
        prompt.setHint("Extra styles, e.g. uk garage 30%");
        list.addView(prompt);
        Button splitButton = button(list, SPLITS[0], null);
        splitButton.setOnClickListener(v -> {
            split = (split + 1) % SPLITS.length;
            splitButton.setText(SPLITS[split]);
        });
        button(list, "1. Find 1000 songs", this::find);
        button(list, "2. Save to my playlists", this::save);
        button(list, "Cancel", () -> {
            if (maker != null) maker.cancelled = true;
        });
        status = new TextView(this);
        status.setTextSize(15);
        status.setText(Api.ready() ? "Ready" : "Open Qobuz first, then come back here.");
        list.addView(status);

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(list);
        setContentView(scroll);
    }

    private Button button(LinearLayout list, String text, Runnable action) {
        Button b = new Button(this);
        b.setText(text);
        if (action != null) b.setOnClickListener(v -> action.run());
        list.addView(b);
        return b;
    }

    private void say(String message) { runOnUiThread(() -> status.setText(message)); }

    private void heading(LinearLayout list, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(18);
        t.setPadding(0, 32, 0, 8);
        list.addView(t);
    }

    @Override protected void onResume() {
        super.onResume();
        if (!genresLoaded && Api.ready()) loadTopGenres();
    }

    private void loadTopGenres() {
        if (busy || genresLoaded) return;
        run(() -> {
            List<String[]> genres = fetchGenres(null);
            runOnUiThread(() -> {
                genresLoaded = !genres.isEmpty();
                if (genresLoaded) retry.setVisibility(View.GONE);
                for (String[] g : genres) genreRow(genreList, g[0], g[1], 0);
            });
            say(genres.isEmpty() ? "Qobuz returned no genres." : "Ready");
        });
    }

    /** {name, id} pairs: the top level, or the sub-genres of one genre. */
    private static List<String[]> fetchGenres(String parent) throws Exception {
        JSONObject reply = parent == null
                ? Api.call(false, "genre/list", "limit", "200")
                : Api.call(false, "genre/list", "parent_id", parent, "limit", "200");
        JSONObject box = reply.optJSONObject("genres");
        JSONArray items = box == null ? null : box.optJSONArray("items");
        List<String[]> genres = new ArrayList<>();
        for (int i = 0; items != null && i < items.length(); i++) {
            JSONObject g = items.getJSONObject(i);
            genres.add(new String[]{g.optString("name"), g.optString("id")});
        }
        return genres;
    }

    private void genreRow(LinearLayout into, String name, String id, int depth) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(depth * 48, 0, 0, 0);
        CheckBox box = new CheckBox(this);
        box.setText(name);
        box.setChecked(ticked.containsKey(name));
        box.setOnCheckedChangeListener((view, on) -> {
            if (on) ticked.put(name, id);
            else ticked.remove(name);
        });
        LinearLayout children = new LinearLayout(this);
        children.setOrientation(LinearLayout.VERTICAL);
        children.setVisibility(View.GONE);
        Button more = new Button(this);
        more.setText("+");
        more.setOnClickListener(v -> {
            if (children.getChildCount() > 0) {
                boolean show = children.getVisibility() != View.VISIBLE;
                children.setVisibility(show ? View.VISIBLE : View.GONE);
                more.setText(show ? "-" : "+");
            } else if (!busy) {
                run(() -> {
                    List<String[]> subs = fetchGenres(id);
                    runOnUiThread(() -> {
                        for (String[] g : subs) genreRow(children, g[0], g[1], depth + 1);
                        children.setVisibility(View.VISIBLE);
                        more.setText("-");
                        if (subs.isEmpty()) more.setVisibility(View.INVISIBLE);
                    });
                    say("Ready");
                });
            }
        });
        row.addView(box, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        row.addView(more);
        into.addView(row);
        into.addView(children);
    }

    private void find() {
        if (busy) return;
        Prompt parsed = Prompt.parse(prompt.getText().toString().trim());
        parsed.decades.addAll(decades);
        for (String name : ticked.keySet()) parsed.genres.putIfAbsent(name, 0.0);
        if (parsed.genres.isEmpty()) {
            status.setText("Tick or type at least one genre.");
            return;
        }
        Prompt.normalise(parsed.genres);
        List<String> label = new ArrayList<>();
        for (int d : parsed.decades) label.add(Prompt.decadeName(d));
        label.add(String.join(", ", parsed.genres.keySet()));
        title = String.join(" ", label);
        if (title.length() > 80) title = title.substring(0, 80);
        tracks = null;
        PlaylistMaker m = maker =
                new PlaylistMaker(parsed, new LinkedHashMap<>(ticked), 1000, this::say);
        run(() -> {
            List<PlaylistMaker.Track> result = m.collect();
            StringBuilder summary = new StringBuilder("Found " + result.size() + " songs.\n");
            for (Map.Entry<String, List<PlaylistMaker.Track>> g
                    : PlaylistMaker.group(result, 3, title).entrySet()) {
                summary.append('\n').append(g.getKey()).append(": ").append(g.getValue().size());
            }
            runOnUiThread(() -> tracks = result);
            say(summary.toString());
        });
    }

    private void save() {
        if (busy || tracks == null || tracks.isEmpty()) {
            if (!busy) status.setText("Find songs first.");
            return;
        }
        List<PlaylistMaker.Track> saving = tracks;
        tracks = null; // tapping twice must not create the playlists twice
        PlaylistMaker m = maker;
        m.cancelled = false;
        run(() -> {
            m.save(PlaylistMaker.group(saving, split, title));
            say("Saved. Pull to refresh your playlists in Qobuz.");
        });
    }

    private interface Job { void run() throws Exception; }

    private void run(Job job) {
        busy = true;
        status.setText("Working... keep this screen open.");
        worker.execute(() -> {
            try {
                job.run();
            } catch (Exception e) {
                say("Stopped: " + e.getMessage());
            } finally {
                runOnUiThread(() -> busy = false);
            }
        });
    }
}
