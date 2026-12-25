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
    private boolean busy, genresLoaded, genresLoading;
    private TextView genreStatus;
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
        // Messages about genres go here, where they can be seen.
        retry = button(list, "Load all genres and sub-genres", this::loadGenres);
        genreStatus = new TextView(this);
        genreStatus.setTextSize(14);
        genreStatus.setTextIsSelectable(true);
        list.addView(genreStatus);
        genreList = new LinearLayout(this);
        genreList.setOrientation(LinearLayout.VERTICAL);
        list.addView(genreList);
        showGenres(Genres.basic());
        genreStatus.setText("Basic list shown.");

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
        if (!genresLoaded && Api.ready()) loadGenres();
    }

    private final Map<Genres.Node, Genres.Node> parents = new java.util.HashMap<>();
    private final java.util.Set<String> topIds = new java.util.HashSet<>();

    private void remember(Genres.Node genre) {
        for (Genres.Node child : genre.children) {
            parents.put(child, genre);
            remember(child);
        }
    }

    private void showGenres(List<Genres.Node> top) {
        genreList.removeAllViews();
        parents.clear();
        topIds.clear();
        for (Genres.Node g : top) {
            topIds.add(g.id);
            remember(g);
            genreRow(genreList, g, 0);
        }
    }

    private void genreSay(String message) { runOnUiThread(() -> genreStatus.setText(message)); }

    /** Phone's copy first, then the server's. Always says what happened. */
    private void loadGenres() {
        if (genresLoading) {
            genreStatus.setText("Still loading, please wait...");
            return;
        }
        genresLoading = true;
        genreStatus.setText("Loading genres...");
        new Thread(() -> {
            String phone = "none found";
            try {
                List<Genres.Node> saved = Genres.onPhone(this);
                if (!saved.isEmpty()) {
                    phone = saved.size() + " top-level";
                    runOnUiThread(() -> showGenres(saved));
                }
                List<Genres.Node> top = Genres.complete(this, this::genreSay);
                if (top.isEmpty()) {
                    genreSay("Qobuz returned no genres. Copy on phone: " + phone);
                } else {
                    runOnUiThread(() -> {
                        genresLoaded = true;
                        showGenres(top);
                        retry.setVisibility(View.GONE);
                        genreStatus.setText("All genres loaded.");
                    });
                }
            } catch (Throwable e) { // show everything: a silent failure is no use
                genreSay("Could not load the full list.\n" + e
                        + "\nSign-in found: " + (Api.ready() ? "yes" : "no")
                        + "\nCopy on phone: " + phone);
            } finally {
                runOnUiThread(() -> genresLoading = false);
            }
        }).start();
    }

    /** One genre. Those with sub-genres get a button that opens and closes them. */
    private void genreRow(LinearLayout into, Genres.Node genre, int depth) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(depth * 48, 0, 0, 0);
        CheckBox box = new CheckBox(this);
        box.setText(genre.name);
        box.setChecked(ticked.containsKey(genre.name));
        box.setOnCheckedChangeListener((view, on) -> {
            if (on) ticked.put(genre.name, genre.id);
            else ticked.remove(genre.name);
        });
        row.addView(box, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        into.addView(row);
        if (genre.id == null) return; // the basic list has nothing to open

        LinearLayout children = new LinearLayout(this);
        children.setOrientation(LinearLayout.VERTICAL);
        children.setVisibility(View.GONE);
        for (Genres.Node child : genre.children) genreRow(children, child, depth + 1);
        Button more = new Button(this);
        more.setText("+");
        more.setOnClickListener(v -> {
            boolean show = children.getVisibility() != View.VISIBLE;
            children.setVisibility(show ? View.VISIBLE : View.GONE);
            more.setText(show ? "-" : "+");
            if (show && children.getChildCount() == 1 && "failed".equals(children.getChildAt(0).getTag())) {
                children.removeAllViews();
            }
            if (show && children.getChildCount() == 0) openEmpty(genre, children, depth + 1);
        });
        row.addView(more);
        into.addView(children);
    }

    /** Nothing came with the full list, so ask about this genre and say what was found. */
    private void openEmpty(Genres.Node genre, LinearLayout children, int depth) {
        TextView note = new TextView(this);
        note.setPadding(depth * 48, 8, 0, 8);
        note.setText("Checking with Qobuz...");
        children.addView(note);
        java.util.Set<String> above = new java.util.HashSet<>(topIds);
        for (Genres.Node p = genre; p != null; p = parents.get(p)) above.add(p.id);
        new Thread(() -> {
            try {
                List<Genres.Node> found = Genres.childrenOf(genre.id, above);
                runOnUiThread(() -> {
                    if (found.isEmpty()) {
                        note.setText("Qobuz lists no sub-genres for " + genre.name + ".");
                        return;
                    }
                    children.removeAllViews();
                    for (Genres.Node child : found) {
                        genre.children.add(child);
                        parents.put(child, genre);
                        genreRow(children, child, depth);
                    }
                });
            } catch (Throwable e) {
                runOnUiThread(() -> {
                    note.setText("Could not check: " + e.getMessage()
                            + "\nTap - then + to try again.");
                    note.setTag("failed");
                });
            }
        }).start();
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
