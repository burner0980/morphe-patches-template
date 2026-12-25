package app.morphe.extension.qobuzplaylists;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Map;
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
    private boolean busy;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setTitle("Qobuz Playlists");
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(48, 48, 48, 48);
        list.setKeepScreenOn(true);

        prompt = new EditText(this);
        prompt.setHint("90s and 00s r&b 50%, hip-hop 30%, uk garage");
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

    private void find() {
        String text = prompt.getText().toString().trim();
        Prompt parsed = Prompt.parse(text);
        if (busy || parsed.genres.isEmpty()) {
            if (!busy) status.setText("Name at least one genre.");
            return;
        }
        title = text;
        tracks = null;
        PlaylistMaker m = maker = new PlaylistMaker(parsed, 1000, this::say);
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
