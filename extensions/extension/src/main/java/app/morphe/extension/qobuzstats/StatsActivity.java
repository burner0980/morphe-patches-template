package app.morphe.extension.qobuzstats;

import android.app.Activity;
import java.util.Calendar;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.view.Gravity;
import android.graphics.Bitmap;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The "Qobuz Stats" page. Everything shown comes from the file on this phone. */
public final class StatsActivity extends Activity {
    private static final String[] PERIODS = {"Last 7 days", "Last 30 days", "Last year", "All time"};
    private static final long[] DAYS = {7, 30, 365, 0};
    private static final String[] WEEK = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
    private static final String[] PAGES = {"Overview", "Charts", "Calendar", "History", "Audio", "Discover", "For you"};
    private static final int EXPORT = 51, CARD = 52;
    private LinearLayout report;
    private HorizontalScrollView period;
    private Button clear;
    private int chosen = 1, page, monthsBack;
    private boolean confirming;
    private Report last;
    private ScrollView scroll;
    private int request;          // newest refresh asked for
    private long shownLength = -1; // size of the file when last read
    private final android.os.Handler ticker = new android.os.Handler(android.os.Looper.getMainLooper());

    /** Picks up new listening while the page is open. */
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            // Not on "For you", where it would throw away a card on screen.
            if (page != 6 && Recorder.file(StatsActivity.this).length() != shownLength) refresh();
            ticker.postDelayed(this, 15_000);
        }
    };

    private LinearLayout nowCard;
    private String cardShows; // what the card holds, so it is only rebuilt on a change

    private final Runnable watch = new Runnable() {
        @Override public void run() {
            updateNow();
            ticker.postDelayed(this, 3_000);
        }
    };

    /** The song playing, or else the last one heard. */
    private void updateNow() {
        if (page != 0 || nowCard == null || last == null) return;
        String[] now = Recorder.nowPlaying();
        String heading, title, artist, album, id;
        if (now != null) {
            heading = "Now playing";
            title = now[0];
            artist = now[1];
            album = now[2].isEmpty() ? "" : now[2] + " / " + now[1];
            id = now[3];
        } else {
            int split = last.lastSong.lastIndexOf(" / ");
            if (split < 0) return; // nothing has ever been played
            heading = "Recently played";
            title = last.lastSong.substring(0, split);
            artist = last.lastSong.substring(split + 3);
            album = last.lastAlbumName;
            id = last.lastId;
        }
        String key = heading + title + artist;
        if (key.equals(cardShows)) return;
        cardShows = key;

        float dp = getResources().getDisplayMetrics().density;
        nowCard.removeAllViews();
        nowCard.setOrientation(LinearLayout.HORIZONTAL);
        nowCard.setPadding((int) (12 * dp), (int) (12 * dp), (int) (12 * dp), (int) (12 * dp));
        android.graphics.drawable.GradientDrawable back = new android.graphics.drawable.GradientDrawable();
        back.setColor(0xff242424);
        back.setStroke((int) dp, 0xff323232);
        back.setCornerRadius(12 * dp);
        nowCard.setBackground(back);
        ImageView cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        clip(cover, false);
        nowCard.addView(cover, new LinearLayout.LayoutParams((int) (72 * dp), (int) (72 * dp), 0));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding((int) (14 * dp), 0, 0, 0);
        String[] lines = {heading, title, artist};
        int[] sizes = {12, 16, 14};
        for (int i = 0; i < lines.length; i++) {
            TextView t = new TextView(this);
            t.setText(lines[i]);
            t.setTextSize(sizes[i]);
            t.setMaxLines(1);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            words.addView(t);
        }
        nowCard.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        if (!album.isEmpty()) {
            Art.worker.execute(() -> {
                Bitmap found = Art.load(this, "album", album, id);
                if (found != null) runOnUiThread(() -> cover.setImageBitmap(found));
            });
        }
    }

    @Override protected void onPause() {
        super.onPause();
        ticker.removeCallbacks(tick);
        ticker.removeCallbacks(watch);
    }
    private LinearLayout tabs;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setTitle("Qobuz Stats");
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);

        tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < PAGES.length; i++) {
            final int which = i;
            button(tabs, PAGES[i], () -> {
                page = which;
                scroll.scrollTo(0, 0);
                if (last != null) show(last);
            });
        }
        HorizontalScrollView across = new HorizontalScrollView(this);
        across.addView(tabs);
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout pinned = new LinearLayout(this);
        pinned.setOrientation(LinearLayout.VERTICAL);
        pinned.setPadding((int) (16 * dp), (int) (8 * dp), (int) (16 * dp), (int) (4 * dp));
        pinned.addView(across);
        tabs.getChildAt(0).setSelected(true);
        // Periods as a row of chips, the chosen one white.
        LinearLayout choices = new LinearLayout(this);
        choices.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < PERIODS.length; i++) {
            final int which = i;
            button(choices, PERIODS[i], () -> {
                chosen = which;
                for (int j = 0; j < choices.getChildCount(); j++) {
                    choices.getChildAt(j).setSelected(j == which);
                }
                refresh();
            });
        }
        choices.getChildAt(chosen).setSelected(true);
        period = new HorizontalScrollView(this);
        period.addView(choices);
        pinned.addView(period);
        report = new LinearLayout(this);
        report.setOrientation(LinearLayout.VERTICAL);
        list.addView(report);
        button(list, "Export as CSV", () -> create("text/csv", "qobuz-listening.csv", EXPORT));
        clear = button(list, "Delete all statistics", () -> {
            if (!confirming) {
                confirming = true;
                clear.setText("Tap again to delete everything");
                return;
            }
            confirming = false;
            clear.setText("Delete all statistics");
            Recorder.file(this).delete();
            refresh();
        });

        list.setPadding((int) (16 * dp), 0, (int) (16 * dp), (int) (24 * dp));
        scroll = new ScrollView(this);
        scroll.addView(list);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.addView(pinned);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
        app.morphe.extension.qobuzui.Ui.apply(this);
    }

    private void create(String type, String name, int request) {
        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(type).putExtra(Intent.EXTRA_TITLE, name), request);
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
        ticker.removeCallbacks(tick);
        ticker.postDelayed(tick, 15_000);
        ticker.removeCallbacks(watch);
        ticker.postDelayed(watch, 1_000);
    }

    private void refresh() {
        long now = System.currentTimeMillis();
        long since = DAYS[chosen] == 0 ? 0 : now - DAYS[chosen] * 86_400_000L;
        int mine = ++request;
        new Thread(() -> {
            long length = Recorder.file(this).length();
            Report r = Report.of(Recorder.read(this), since, now);
            runOnUiThread(() -> {
                if (mine != request) return; // an older, slower read must not win
                shownLength = length;
                int at = scroll.getScrollY();
                show(r);
                scroll.post(() -> scroll.scrollTo(0, at));
            });
        }).start();
    }

    private void show(Report r) {
        last = r;
        for (int i = 0; i < tabs.getChildCount(); i++) tabs.getChildAt(i).setSelected(i == page);
        report.removeAllViews();
        // The calendar always shows whole months, so a period means nothing there.
        period.setVisibility(page == 2 ? View.GONE : View.VISIBLE);
        if (page == 0) {
            nowCard = new LinearLayout(this);
            cardShows = null;
            report.addView(nowCard);
            updateNow();
        }
        if (r.calendar.isEmpty()) {
            text("Nothing recorded yet. Play some music, then come back.", 15);
            return;
        }
        long days = DAYS[chosen];
        if (page != 2 && days > 7 && r.first > System.currentTimeMillis() - days * 86_400_000L) {
            // Otherwise the longer periods look stuck: they all hold the same listening.
            text("Recording began " + new SimpleDateFormat("d MMM yyyy", Locale.getDefault())
                    .format(new Date(r.first)) + ", so this is everything so far.", 13);
        }
        switch (page) {
            case 0: overview(r); break;
            case 1: charts(r); break;
            case 2: calendar(r); break;
            case 3: history(r); break;
            case 4: audio(r); break;
            case 5: discover(r); break;
            default: forYou(r);
        }
        app.morphe.extension.qobuzui.Ui.cards(this, report);
    }

    private void overview(Report r) {
        text(Report.time(r.seconds), 34);
        text(r.plays + " plays  ·  " + r.tracks.size() + " songs  ·  " + r.artists.size()
                + " artists  ·  " + r.streak + " day streak", 14);
        if (chosen != 3) comparison(r);
        text("Insights", 19);
        String insights = r.sessions + " sessions, longest " + Report.time(r.longestSession)
                + "\nSkips: " + r.skips
                + "\nAlbum runs (3+ songs in a row): " + r.albumRuns;
        if (r.biggestDay > 0) insights += "\nBiggest day: " + date(r.biggestDay) + ", " + Report.time(r.biggestDaySeconds);
        if (r.repeatCount > 1) insights += "\nMost repeated in a day: " + r.repeated + " (" + r.repeatCount + " times)";
        text(insights, 14);
        ranking("Top artists", r.byArtist);
        ranking("Top songs", r.byTrack);
        ranking("Top albums", r.byAlbum);
        ranking("Top genres", r.byGenre);
        if (!Art.problem.isEmpty()) text("Some pictures are missing: " + Art.problem, 13);
    }

    /** Both figures side by side, or why there is nothing to set them against. */
    private void comparison(Report r) {
        long span = DAYS[chosen] * 86_400_000L, start = System.currentTimeMillis() - span;
        String days = DAYS[chosen] == 365 ? "year" : DAYS[chosen] + " days";
        text("Against the " + days + " before", 19);
        if (r.previousPlays == 0 && r.previousSeconds == 0) {
            SimpleDateFormat format = new SimpleDateFormat("d MMM yyyy", Locale.getDefault());
            // Comparison needs listening from before this period began.
            text("Nothing to compare yet. Statistics began on " + format.format(new Date(r.first))
                    + ", and this compares with " + format.format(new Date(start - span)) + " to "
                    + format.format(new Date(start)) + ".", 14);
            return;
        }
        String note = r.first > start - span ? "\nThe earlier period is only partly recorded." : "";
        text("Time: " + Report.time(r.seconds) + " against " + Report.time(r.previousSeconds)
                + " (" + Report.change(r.seconds, r.previousSeconds) + ")\nPlays: " + r.plays + " against "
                + r.previousPlays + " (" + Report.change(r.plays, r.previousPlays) + ")\nArtists: "
                + r.artists.size() + " against " + r.previousArtists.size() + " ("
                + Report.change(r.artists.size(), r.previousArtists.size()) + ")" + note, 14);
    }

    private static String date(int day) {
        return String.format(Locale.ROOT, "%04d-%02d-%02d", day / 10000, day / 100 % 100, day % 100);
    }

    private void charts(Report r) {
        text("By day of the week", 19);
        report.addView(new Chart(this, WEEK, r.byDay, true));

        text("By hour", 19);
        String[] hours = new String[24];
        for (int i = 0; i < 24; i++) hours[i] = String.format(Locale.ROOT, "%02d", i);
        // Wider columns than the screen holds, so every hour has room for its time: swipe across.
        Chart byHour = new Chart(this, hours, r.byHour, true);
        byHour.slotDp = 36;
        HorizontalScrollView swipe = new HorizontalScrollView(this);
        swipe.addView(byHour);
        report.addView(swipe);
        int peak = 0;
        for (int i = 1; i < 24; i++) if (r.byHour[i] > r.byHour[peak]) peak = i;
        if (r.byHour[peak] > 0) {
            text(String.format(Locale.ROOT, "Busiest at %02d:00, %s", peak, Report.time(r.byHour[peak])), 13);
        }

        text("By month", 19);
        // The last twelve months, oldest on the left, with empty ones kept in place.
        String[] names = new String[12];
        double[] totals = new double[12];
        Calendar c = Calendar.getInstance();
        c.set(Calendar.DAY_OF_MONTH, 1);
        c.add(Calendar.MONTH, -11);
        SimpleDateFormat month = new SimpleDateFormat("MMM", Locale.getDefault());
        for (int i = 0; i < 12; i++) {
            names[i] = month.format(c.getTime());
            Double total = r.periodMonths.get(Report.day(c) / 100);
            totals[i] = total == null ? 0 : total;
            c.add(Calendar.MONTH, 1);
        }
        report.addView(new Chart(this, names, totals, true));
    }

    /** A month grid; the brighter the square, the longer that day's listening. */
    private void calendar(Report r) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.DAY_OF_MONTH, 1);
        c.add(Calendar.MONTH, -monthsBack);
        text(new SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(c.getTime()), 22);
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        button(nav, "< Earlier", () -> { monthsBack++; show(last); });
        button(nav, "Later >", () -> { if (monthsBack > 0) monthsBack--; show(last); });
        report.addView(nav);
        double most = 1, total = 0;
        int month = Report.day(c) / 100;
        for (Map.Entry<Integer, Double> d : r.calendar.entrySet()) {
            if (d.getKey() / 100 != month) continue;
            most = Math.max(most, d.getValue());
            total += d.getValue();
        }
        int blank = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7, days = c.getActualMaximum(Calendar.DAY_OF_MONTH);
        week(WEEK, null);
        for (int cell = 0; cell < blank + days; cell += 7) {
            String[] labels = new String[7];
            float[] strength = new float[7];
            for (int i = 0; i < 7; i++) {
                int number = cell + i - blank + 1;
                if (number < 1 || number > days) {
                    labels[i] = "";
                    continue;
                }
                labels[i] = String.valueOf(number);
                Double v = r.calendar.get(month * 100 + number);
                strength[i] = v == null ? 0 : (float) (0.25 + 0.75 * v / most);
            }
            week(labels, strength);
        }
        text("This month: " + Report.time(total), 15);
    }

    private void week(String[] labels, float[] strength) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 7; i++) {
            TextView t = new TextView(this);
            t.setText(labels[i]);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, 20, 0, 20);
            if (strength != null && strength[i] > 0) {
                t.setBackgroundColor(app.morphe.extension.qobuzui.Ui.accent() & 0x00ffffff | (int) (255 * strength[i]) << 24);
            }
            row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        }
        report.addView(row);
    }

    private void history(Report r) {
        text("Latest plays (up to 100)", 19);
        SimpleDateFormat format = new SimpleDateFormat("d MMM HH:mm", Locale.getDefault());
        StringBuilder all = new StringBuilder();
        for (String line : r.recent) {
            int tab = line.indexOf('\t');
            all.append(format.format(new Date(Long.parseLong(line.substring(0, tab))))).append("  ")
                    .append(line.substring(tab + 1)).append("\n\n");
        }
        text(all.length() == 0 ? "No plays in this period." : all.toString(), 14);
    }

    private void audio(Report r) {
        if (r.knownQuality == 0) {
            text("No audio format recorded in this period yet.", 15);
        } else {
            text(Math.round(r.hiRes * 100 / r.knownQuality) + "% hi-res", 34);
            text("Above 48 kHz or 16-bit, as decoded on the phone. Android may still resample it.", 13);
            ranking("Formats", r.byQuality);
        }
        ranking("Outputs", r.byOutput);
    }

    private void discover(Report r) {
        text(r.newArtists.size() + " new artists, " + r.newSongs.size() + " new songs", 22);
        text("New means first seen since statistics began.", 13);
        listed("New artists", r.newArtists);
        listed("New songs", r.newSongs);
    }

    private void forYou(Report r) {
        text("Your listening personality", 19);
        text(String.join("\n\n", r.personality()), 15);
        listed("Rediscover: loved, but not played for a month", r.rediscover);
        if (!r.byArtist.isEmpty()) {
            List<Map.Entry<String, Double>> artists = Report.top(r.byArtist, 3);
            StringBuilder ideas = new StringBuilder("Play more from: ");
            for (Map.Entry<String, Double> a : artists) ideas.append(a.getKey()).append(", ");
            ideas.setLength(ideas.length() - 2);
            if (!r.byGenre.isEmpty()) {
                ideas.append("\n\nIn the playlist builder, try: ");
                for (Map.Entry<String, Double> g : Report.top(r.byGenre, 3)) ideas.append(g.getKey()).append(", ");
                ideas.setLength(ideas.length() - 2);
            }
            text("Ideas", 19);
            text(ideas.toString(), 15);
        }
        button(report, "Share as text", () -> startActivity(Intent.createChooser(
                new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, summary(last)),
                "Share statistics")));
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        button(report, "Create share card", () -> preview(holder));
        report.addView(holder);
    }

    private void listed(String title, List<String> items) {
        if (items.isEmpty()) return;
        text(title, 19);
        text(String.join("\n", items.subList(0, Math.min(25, items.size()))), 14);
    }

    private String summary(Report r) {
        StringBuilder s = new StringBuilder("My listening, " + PERIODS[chosen].toLowerCase(Locale.ROOT) + "\n\n")
                .append(Report.time(r.seconds)).append(", ").append(r.plays).append(" plays\n");
        int i = 0;
        for (Map.Entry<String, Double> a : Report.top(r.byArtist, 5)) s.append('\n').append(++i).append(". ").append(a.getKey());
        return s.toString();
    }

    private Bitmap card; // the one on screen, ready to save

    /** Builds the picture off the main thread, since photos may need fetching. */
    private void preview(LinearLayout holder) {
        Report report = last;
        String name = PERIODS[chosen];
        holder.removeAllViews();
        TextView wait = new TextView(this);
        wait.setText("Drawing your card...");
        holder.addView(wait);
        new Thread(() -> {
            try {
                Bitmap drawn = Card.draw(this, report, name);
                runOnUiThread(() -> {
                    card = drawn;
                    holder.removeAllViews();
                    ImageView image = new ImageView(this);
                    image.setImageBitmap(drawn);
                    image.setAdjustViewBounds(true);
                    holder.addView(image);
                    button(holder, "Save and share image", () -> create("image/png", "qobuz-stats.png", CARD));
                });
            } catch (Throwable e) {
                runOnUiThread(() -> wait.setText("Could not draw the card: " + e.getMessage()));
            }
        }).start();
    }

    private void ranking(String title, Map<String, Double> map) {
        if (map.isEmpty()) return;
        text(title, 19);
        List<Map.Entry<String, Double>> top = Report.top(map, 10);
        double most = top.get(0).getValue();
        for (int i = 0; i < top.size(); i++) {
            String name = top.get(i).getKey(), label = (i + 1) + ". " + name;
            double value = top.get(i).getValue();
            if (map == last.byArtist) {
                pictureBar(label, value, most, "artist", name, last.albumOf.get("artist:" + name));
            } else if (map == last.byAlbum) {
                pictureBar(label, value, most, "album", name, null);
            } else if (map == last.byTrack && last.albumOf.containsKey(name)) {
                pictureBar(label, value, most, "album", last.albumOf.get(name), null);
            } else {
                bar(label, value, most);
            }
        }
    }

    /** Artists are circles and covers have soft corners, as in Qobuz. */
    private void clip(ImageView picture, boolean circle) {
        android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
        shape.setColor(0xff323232);
        if (circle) shape.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        else shape.setCornerRadius(6 * getResources().getDisplayMetrics().density);
        picture.setBackground(shape); // also the outline the picture is cut to
        picture.setClipToOutline(true);
    }

    /** A bar with a picture beside it. fallback is an album to borrow if there is no other. */
    private void pictureBar(String label, double value, double most, String kind, String name,
            String fallback) {
        ImageView picture = new ImageView(this);
        picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
        clip(picture, kind.equals("artist"));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, 16, 0, 0);
        int size = Math.round(52 * getResources().getDisplayMetrics().density);
        row.addView(picture, new LinearLayout.LayoutParams(size, size, 0));
        LinearLayout beside = new LinearLayout(this);
        beside.setOrientation(LinearLayout.VERTICAL);
        beside.setPadding(24, 0, 0, 0);
        row.addView(beside, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        report.addView(row);
        LinearLayout outer = report;
        report = beside; // draw the label and bar next to the picture
        bar(label, value, most);
        report = outer;
        Report report0 = last;
        Art.worker.execute(() -> {
            Bitmap found = Art.load(this, kind, name, report0.idOf.get(kind + ":" + name));
            if (found == null && fallback != null) {
                found = Art.load(this, "album", fallback, report0.idOf.get("album:" + fallback));
            }
            Bitmap result = found;
            if (result != null) runOnUiThread(() -> picture.setImageBitmap(result));
        });
    }

    /** A label over a bar whose length is its share of the largest. */
    private void bar(String label, double value, double most) {
        TextView t = new TextView(this);
        t.setText(label + "  —  " + Report.time(value));
        t.setTextSize(14);
        t.setPadding(0, 16, 0, 4);
        report.addView(t);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        float share = most <= 0 ? 0 : (float) (value / most);
        View filled = new View(this);
        filled.setBackgroundColor(app.morphe.extension.qobuzui.Ui.accent());
        row.addView(filled, new LinearLayout.LayoutParams(0, 14, share));
        row.addView(new View(this), new LinearLayout.LayoutParams(0, 14, 1 - share));
        report.addView(row);
    }

    private void text(String value, int size) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setPadding(0, 32, 0, 0);
        report.addView(t);
    }

    private Button button(LinearLayout list, String title, Runnable action) {
        Button b = new Button(this);
        b.setText(title);
        b.setOnClickListener(v -> action.run());
        list.addView(b);
        return b;
    }

    /** One row per counted play. */
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) return;
        Uri target = data.getData();
        if (request == CARD && card != null) {
            try (OutputStream out = getContentResolver().openOutputStream(target)) {
                card.compress(Bitmap.CompressFormat.PNG, 100, out);
            } catch (IOException e) {
                text("Could not save the card: " + e.getMessage(), 14);
                return;
            }
            // The saved file can be handed to another app with read access to just that file.
            startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("image/png")
                    .putExtra(Intent.EXTRA_STREAM, target)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share your card"));
            return;
        }
        if (request != EXPORT) return;
        new Thread(() -> {
            StringBuilder csv = new StringBuilder("Played at,Track Name,Artist Name(s),Album,Genre\n");
            SimpleDateFormat date = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
            for (String line : Recorder.read(this)) {
                String[] f = line.split("\t", -1);
                if (f.length < 8 || !f[0].equals("P")) continue;
                csv.append(date.format(new Date(Long.parseLong(f[1]))));
                for (int i = 3; i <= 6; i++) csv.append(",\"").append(f[i].replace("\"", "\"\"")).append('"');
                csv.append('\n');
            }
            try (OutputStream out = getContentResolver().openOutputStream(target)) {
                out.write(csv.toString().getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                android.util.Log.w("QobuzStats", "export failed", e);
                runOnUiThread(() -> text("Export failed: " + e.getMessage(), 14));
            }
        }).start();
    }
}
