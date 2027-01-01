package app.morphe.extension.qobuzplaylists;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import app.morphe.extension.qobuzui.Ui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** The "Qobuz Playlists" screen: describe, build, check the counts, then save. */
public final class PlaylistActivity extends Activity {
    private static final String[] SPLITS = {"One playlist", "By decade", "By genre", "By both"};
    private EditText prompt;
    private TextView status;
    private LinearLayout importSlot, buildSlot;
    private String title;
    private int split;
    private boolean genresLoaded, genresLoading;
    private int awake; // actions that need the screen on
    private Switch english;
    private LinearLayout splits;
    private View overApps;
    private EditText discogsToken;
    private final java.util.LinkedHashSet<String> brainz = new java.util.LinkedHashSet<>();
    private List<String> brainzGenres;
    private LinearLayout brainzList;
    private TextView genreStatus;
    private final TreeSet<Integer> decades = new TreeSet<>();
    private final Map<String, String> ticked = new LinkedHashMap<>(); // genre name to Qobuz id
    private LinearLayout genreList;
    private View retry;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setTitle("Qobuz Playlists");
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.addView(Ui.subtitle(this, "Import a playlist, or build one by genre and decade."));

        heading(list, "Import from a file");
        item(list, "ic_file_legal_document", "Choose CSV file", this::chooseCsv);
        item(list, "ic_library_playlist", "Save imported playlist", this::save);
        item(list, "ic_action_share", "Copy not-found list", () -> {
            android.content.ClipboardManager clipboard =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Not found", Work.notFound));
        });
        importSlot = new LinearLayout(this);
        importSlot.setOrientation(LinearLayout.VERTICAL);
        list.addView(importSlot);

        heading(list, "Decades");
        LinearLayout decadeRow = row(list);
        for (int decade = 2020; decade >= 1920; decade -= 10) {
            final int value = decade;
            CheckBox box = new CheckBox(this);
            box.setText(decade + "s");
            box.setOnCheckedChangeListener((view, on) -> {
                if (on) decades.add(value);
                else decades.remove(value);
            });
            decadeRow.addView(box);
        }
        small(list, "Tick none for any decade.");

        heading(list, "Qobuz genres");
        retry = item(list, "ic_file_cloud_download", "Load all genres and sub-genres", this::loadGenres);
        genreStatus = new TextView(this);
        genreStatus.setTextSize(13);
        genreStatus.setTextIsSelectable(true);
        list.addView(genreStatus);
        genreList = new LinearLayout(this);
        genreList.setOrientation(LinearLayout.VERTICAL);
        list.addView(genreList);
        showGenres(Genres.basic());
        genreStatus.setText("Basic list shown.");

        heading(list, "MusicBrainz genres");
        EditText filter = new EditText(this);
        filter.setHint("Search, e.g. garage");
        filter.setSingleLine(true);
        list.addView(filter);
        item(list, "ic_action_search", "Search thousands of styles",
                () -> searchBrainz(filter.getText().toString().trim().toLowerCase(java.util.Locale.ROOT)));
        brainzList = new LinearLayout(this);
        brainzList.setOrientation(LinearLayout.VERTICAL);
        list.addView(brainzList);
        prompt = new EditText(this);
        prompt.setHint("Extra styles, e.g. uk garage 30%");
        list.addView(prompt);

        heading(list, "Discogs");
        small(list, "Optional. Paste a personal token from discogs.com/settings/developers.");
        discogsToken = new EditText(this);
        discogsToken.setHint("Personal token");
        discogsToken.setSingleLine(true);
        discogsToken.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        discogsToken.setText(getSharedPreferences("qobuz_playlists", MODE_PRIVATE).getString("discogs", ""));
        list.addView(discogsToken);

        heading(list, "Options");
        english = new Switch(this);
        english.setChecked(getSharedPreferences("qobuz_playlists", MODE_PRIVATE).getBoolean("english", false));
        english.setOnCheckedChangeListener((view, on) -> getSharedPreferences("qobuz_playlists", MODE_PRIVATE)
                .edit().putBoolean("english", on).apply());
        list.addView(Ui.toggleItem(this, "ic_alert_check", "English only (best guess)", english));
        splits = row(list);
        for (int i = 0; i < SPLITS.length; i++) {
            final int which = i;
            Button chip = button(splits, SPLITS[i], null);
            chip.setOnClickListener(v -> selectSplit(which));
        }
        selectSplit(split);

        heading(list, "Build");
        item(list, "ic_player_shuffle", "Find 1000 songs", this::find);
        item(list, "ic_library_add_to_playlist", "Save to my playlists", this::save);
        item(list, "ic_action_close", "Cancel", Work::cancel);
        overApps = item(list, "ic_display_expand", "Show progress over other apps",
                () -> startActivity(new android.content.Intent(
                        android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        android.net.Uri.parse("package:" + getPackageName()))));
        item(list, "ic_general_history", "Resume last search", this::resume);
        item(list, "ic_action_delete", "Discard saved progress", () -> {
            if (Work.running) return;
            new Cache(getFilesDir()).clear();
            Work.tracks = null;
            Work.say("");
            Work.importing = false;
            placeStatus();
            status.setText("Saved progress removed.");
        });
        status = new TextView(this);
        status.setTextSize(14);
        status.setText(Api.ready() ? "Ready" : "Open Qobuz first, then come back here.");
        buildSlot = new LinearLayout(this);
        buildSlot.setOrientation(LinearLayout.VERTICAL);
        list.addView(buildSlot);
        placeStatus();
        int kept = new Cache(getFilesDir()).songCount();
        if (kept > 0) status.setText(kept + " songs kept from an unfinished job. Resume, save or discard.");

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(list);
        setContentView(scroll);
        Ui.apply(this);
    }

    private View item(LinearLayout list, String icon, String label, Runnable action) {
        View row = Ui.item(this, icon, label, action);
        list.addView(row);
        return row;
    }

    /** A sideways row of chips. */
    private LinearLayout row(LinearLayout list) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.addView(row);
        list.addView(scroll);
        return row;
    }

    private void small(LinearLayout list, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13);
        list.addView(t);
    }

    private void selectSplit(int which) {
        split = which;
        for (int i = 0; i < splits.getChildCount(); i++) splits.getChildAt(i).setSelected(i == which);
    }

    private Button button(LinearLayout list, String text, Runnable action) {
        Button b = new Button(this);
        b.setText(text);
        if (action != null) b.setOnClickListener(v -> action.run());
        list.addView(b);
        return b;
    }

    private void say(String message) { Work.say(message); }

    private void heading(LinearLayout list, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(18);
        t.setPadding(0, 32, 0, 8);
        list.addView(t);
    }

    @Override protected void onResume() {
        super.onResume();
        if (overApps != null) overApps.setVisibility(Overlay.allowed(this) ? View.GONE : View.VISIBLE);
        if (Work.running) Pill.attach(this);
        if (Work.running || following) {
            follow(); // also when it finished while we were away: show the result once
        } else if (!Work.message.isEmpty()) {
            status.setText(Work.message);
        }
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

    private void searchBrainz(String text) {
        if (brainzGenres != null) {
            showBrainz(text);
            return;
        }
        brainzList.removeAllViews();
        note(brainzList, "Loading from MusicBrainz...");
        keepAwake(true);
        new Thread(() -> {
            try {
                List<String> names = MusicBrainz.genres();
                runOnUiThread(() -> {
                    keepAwake(false);
                    brainzGenres = names;
                    showBrainz(text);
                });
            } catch (Throwable e) {
                runOnUiThread(() -> {
                    keepAwake(false);
                    brainzList.removeAllViews();
                    note(brainzList, "Could not load: " + e.getMessage());
                });
            }
        }).start();
    }

    /** Ticked genres stay on show, followed by up to 40 that match the search. */
    private void showBrainz(String text) {
        brainzList.removeAllViews();
        List<String> shown = new ArrayList<>(brainz);
        int matches = 0;
        for (String name : brainzGenres) {
            if (text.isEmpty() || !name.contains(text) || brainz.contains(name)) continue;
            if (++matches <= 40) shown.add(name);
        }
        for (String name : shown) {
            CheckBox box = new CheckBox(this);
            box.setText(name);
            box.setChecked(brainz.contains(name));
            box.setOnCheckedChangeListener((view, on) -> {
                if (on) brainz.add(name);
                else brainz.remove(name);
            });
            brainzList.addView(box);
        }
        note(brainzList, matches > 40 ? (matches - 40) + " more: type more to narrow them."
                : matches == 0 ? brainzGenres.size() + " genres available. Type part of a name." : "");
    }

    private void note(LinearLayout into, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        into.addView(t);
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
        keepAwake(true);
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
                runOnUiThread(() -> {
                    genresLoading = false;
                    keepAwake(false);
                });
            }
        }).start();
    }

    /** One genre. Those with sub-genres get a button that opens and closes them. */
    private void genreRow(LinearLayout into, Genres.Node genre, int depth) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(depth * 48, 0, 0, 0);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        CheckBox box = new CheckBox(this);
        box.setText(genre.name);
        box.setChecked(ticked.containsKey(genre.name));
        box.setOnCheckedChangeListener((view, on) -> {
            if (on) ticked.put(genre.name, genre.id);
            else ticked.remove(genre.name);
        });
        row.addView(box, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        into.addView(row);
        ImageView more = Ui.chevron(this); // at the far edge, so the marks stay in one column
        int size = Math.round(40 * getResources().getDisplayMetrics().density);
        row.addView(more, new LinearLayout.LayoutParams(size, size));
        if (genre.id == null) { // the basic list has nothing to open
            more.setVisibility(View.INVISIBLE);
            return;
        }

        LinearLayout children = new LinearLayout(this);
        children.setOrientation(LinearLayout.VERTICAL);
        children.setVisibility(View.GONE);
        for (Genres.Node child : genre.children) genreRow(children, child, depth + 1);
        more.setContentDescription("Show sub-genres of " + genre.name);
        more.setOnClickListener(v -> {
            boolean show = children.getVisibility() != View.VISIBLE;
            children.setVisibility(show ? View.VISIBLE : View.GONE);
            Ui.setChevron(more, show);
            if (show && children.getChildCount() == 1 && "failed".equals(children.getChildAt(0).getTag())) {
                children.removeAllViews();
            }
            if (show && children.getChildCount() == 0) openEmpty(genre, children, depth + 1);
        });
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
                            + "\nClose and open it to try again.");
                    note.setTag("failed");
                });
            }
        }).start();
    }

    private void find() {
        if (Work.running) return;
        Prompt parsed = Prompt.parse(prompt.getText().toString().trim());
        parsed.decades.addAll(decades);
        // Typed styles and ticked MusicBrainz genres are both looked up there.
        java.util.Set<String> lookUp = new java.util.HashSet<>(parsed.genres.keySet());
        lookUp.addAll(brainz);
        for (String name : brainz) parsed.genres.putIfAbsent(name, 0.0);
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
        // Keep the choices with the songs, so the search can be resumed after a restart.
        Cache cache = new Cache(getFilesDir());
        List<String[]> choices = new ArrayList<>();
        choices.add(new String[]{"T", title});
        choices.add(new String[]{"E", english.isChecked() ? "1" : "0"});
        for (int d : parsed.decades) choices.add(new String[]{"D", String.valueOf(d)});
        for (Map.Entry<String, Double> g : parsed.genres.entrySet()) {
            String id = ticked.get(g.getKey());
            choices.add(new String[]{"G", g.getKey(), String.valueOf(g.getValue()),
                    id == null ? "" : id, lookUp.contains(g.getKey()) ? "1" : "0"});
        }
        if (!sameChoices(cache, choices)) {
            cache.clear();
            for (String[] line : choices) cache.add((Object[]) line);
        }
        start(cache);
    }

    private static boolean sameChoices(Cache cache, List<String[]> choices) {
        List<String[]> old = cache.lines();
        old.removeIf(l -> !"TEDG".contains(l[0]));
        if (old.size() != choices.size()) return false;
        for (int i = 0; i < old.size(); i++) {
            if (!java.util.Arrays.equals(old.get(i), choices.get(i))) return false;
        }
        return true;
    }

    private void resume() {
        if (Work.running) return;
        Cache cache = new Cache(getFilesDir());
        if (cache.lines("G").isEmpty()) {
            status.setText("Nothing to resume.");
        } else if (!cache.lines("P").isEmpty()) {
            status.setText("Saving had started. Tap Save to finish it.");
        } else {
            start(cache);
        }
    }

    /** Runs the search described in the cache, adding to any songs already there. */
    private void start(Cache cache) {
        Work.importing = false;
        Prompt parsed = Prompt.parse("");
        Map<String, String> ids = new LinkedHashMap<>();
        java.util.Set<String> lookUp = new java.util.HashSet<>();
        for (String[] l : cache.lines("D")) parsed.decades.add(Integer.parseInt(l[1]));
        for (String[] l : cache.lines("G")) {
            parsed.genres.put(l[1], Double.parseDouble(l[2]));
            if (!l[3].isEmpty()) ids.put(l[1], l[3]);
            if (l[4].equals("1")) lookUp.add(l[1]);
        }
        title = cache.lines("T").get(0)[1];
        Work.tracks = null;
        PlaylistMaker m = new PlaylistMaker(parsed, ids, 1000, Work::say);
        m.cache = cache;
        m.useMusicBrainz(lookUp);
        m.englishOnly = cache.lines("E").get(0)[1].equals("1");
        m.discogsToken = discogsToken.getText().toString().trim();
        getSharedPreferences("qobuz_playlists", MODE_PRIVATE)
                .edit().putString("discogs", m.discogsToken).apply();
        run(m, () -> {
            List<PlaylistMaker.Track> result = m.collect();
            StringBuilder summary = new StringBuilder();
            if (m.stoppedBy != null) {
                summary.append("Stopped early: ").append(m.stoppedBy)
                        .append("\nThe songs are kept. Resume to carry on, or save them now.\n\n");
            }
            summary.append("Found ").append(result.size()).append(" songs");
            if (m.restored > 0) summary.append(" (").append(m.restored).append(" kept from before)");
            summary.append(".\n").append(m.sources()).append('\n');
            for (Map.Entry<String, List<PlaylistMaker.Track>> g
                    : PlaylistMaker.group(result, 3, title).entrySet()) {
                summary.append('\n').append(g.getKey()).append(": ").append(g.getValue().size());
            }
            Work.tracks = result;
            say(summary.toString());
        });
    }

    private void save() {
        if (Work.running) return;
        Cache cache = new Cache(getFilesDir());
        List<PlaylistMaker.Track> saving = new ArrayList<>();
        // A save already under way is finished with exactly the same list and split.
        List<String[]> frozen = cache.lines("F");
        int chosenSplit = split;
        if (!cache.lines("P").isEmpty()) {
            java.util.Set<String> added = new java.util.HashSet<>(); // an earlier attempt may repeat lines
            for (String[] l : frozen) {
                if (added.add(l[1])) saving.add(new PlaylistMaker.Track(l[1], l[2], Integer.parseInt(l[3])));
                chosenSplit = Integer.parseInt(l[4]);
            }
        } else {
            if (Work.tracks != null) saving.addAll(Work.tracks);
            else for (String[] l : cache.lines("S")) {
                saving.add(new PlaylistMaker.Track(l[1], l[2], Integer.parseInt(l[3])));
                if (saving.size() == 2000) break;
            }
            for (PlaylistMaker.Track t : saving) cache.add("F", t.id, t.genre, t.decade, split);
        }
        if (saving.isEmpty()) {
            status.setText("Find songs first.");
            return;
        }
        String name = cache.lines("T").isEmpty() ? title : cache.lines("T").get(0)[1];
        int how = chosenSplit;
        Work.tracks = null;
        PlaylistMaker m = new PlaylistMaker(Prompt.parse(""), new LinkedHashMap<>(), 1000, Work::say);
        m.cache = cache;
        run(m, () -> {
            m.save(PlaylistMaker.group(saving, how, name));
            say("Saved. Pull to refresh your playlists in Qobuz.");
        });
    }

    private static final int PICK_CSV = 41;

    private void chooseCsv() {
        if (Work.running) return;
        startActivityForResult(new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_CSV);
    }

    @Override protected void onActivityResult(int request, int result, android.content.Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_CSV || result != RESULT_OK || data == null || Work.running) return;
        android.net.Uri file = data.getData();
        String name = displayName(file);
        boolean englishOnly = english.isChecked();
        PlaylistMaker m = new PlaylistMaker(Prompt.parse(""), new LinkedHashMap<>(), 2000, Work::say);
        m.cache = new Cache(getFilesDir());
        m.title = name;
        m.englishOnly = englishOnly;
        title = name;
        selectSplit(0); // an imported playlist stays as one, in its own order
        Work.tracks = null;
        Work.notFound = "";
        Work.importing = true;
        android.content.ContentResolver resolver = getContentResolver();
        run(m, () -> {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            try (java.io.InputStream in = resolver.openInputStream(file)) {
                byte[] buffer = new byte[8192];
                for (int n; (n = in.read(buffer)) > 0; ) {
                    bytes.write(buffer, 0, n);
                    if (bytes.size() > 5_000_000) throw new java.io.IOException("That file is too large.");
                }
            }
            List<Csv.Row> rows = Csv.songs(new String(bytes.toByteArray(),
                    java.nio.charset.StandardCharsets.UTF_8));
            List<PlaylistMaker.Track> found = m.importSongs(rows);
            Work.tracks = found;
            Work.notFound = String.join("\n", m.notFound);
            StringBuilder summary = new StringBuilder();
            if (m.stoppedBy != null) summary.append("Stopped early: ").append(m.stoppedBy).append("\n\n");
            summary.append(name).append(": ").append(found.size()).append(" of ").append(rows.size())
                    .append(" songs matched. Tap Save to create the playlist.");
            if (!m.notFound.isEmpty()) {
                summary.append("\n\nNot found or filtered out (").append(m.notFound.size()).append("):\n")
                        .append(String.join("\n", m.notFound.subList(0, Math.min(50, m.notFound.size()))));
            }
            say(summary.toString());
        });
    }

    /** The file's name without ".csv", used to name the playlist. */
    private String displayName(android.net.Uri file) {
        try (android.database.Cursor c = getContentResolver().query(file,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String name = c.getString(0).replaceAll("(?i)\\.csv$", "").replace('_', ' ').trim();
                if (!name.isEmpty()) return name;
            }
        } catch (RuntimeException e) {
            android.util.Log.w("QobuzPlaylists", "no file name", e);
        }
        return "Imported playlist";
    }

    /** Call on the main thread, with true when an action starts and false when it ends. */
    private void keepAwake(boolean starting) {
        awake = Math.max(0, awake + (starting ? 1 : -1));
        if (awake > 0) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void run(PlaylistMaker job, Work.Task task) {
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
        Work.start(getApplicationContext(), job, task);
        Pill.attach(this);
        follow();
    }

    private final android.os.Handler ticker = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean following;

    /** Mirrors the job's messages here while it runs, then shows its result. */
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            status.setText(Work.message);
            if (Work.running) {
                ticker.postDelayed(this, 500);
            } else if (following) {
                following = false;
                keepAwake(false);
            }
        }
    };

    /** Messages sit under whichever section the current job belongs to. */
    private void placeStatus() {
        LinearLayout target = Work.importing ? importSlot : buildSlot;
        if (target == null || status.getParent() == target) return;
        if (status.getParent() instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) status.getParent()).removeView(status);
        }
        target.addView(status);
    }

    private void follow() {
        placeStatus();
        if (!following) {
            following = true;
            keepAwake(true);
        }
        ticker.removeCallbacks(tick);
        ticker.post(tick);
    }

    @Override protected void onPause() {
        super.onPause();
        ticker.removeCallbacks(tick);
    }
}
