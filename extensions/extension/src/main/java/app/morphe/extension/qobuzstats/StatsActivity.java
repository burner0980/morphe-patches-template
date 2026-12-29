package app.morphe.extension.qobuzstats;

import android.app.Activity;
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
    private static final int EXPORT = 51;
    private LinearLayout report;
    private Button period, clear;
    private int chosen = 1;
    private boolean confirming;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setTitle("Qobuz Stats");
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(48, 48, 48, 48);

        period = button(list, PERIODS[chosen], () -> {
            chosen = (chosen + 1) % PERIODS.length;
            period.setText(PERIODS[chosen]);
            refresh();
        });
        report = new LinearLayout(this);
        report.setOrientation(LinearLayout.VERTICAL);
        list.addView(report);
        button(list, "Export as CSV", () -> startActivityForResult(
                new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("text/csv").putExtra(Intent.EXTRA_TITLE, "qobuz-listening.csv"), EXPORT));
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

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(list);
        setContentView(scroll);
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        long now = System.currentTimeMillis();
        long since = DAYS[chosen] == 0 ? 0 : now - DAYS[chosen] * 86_400_000L;
        new Thread(() -> {
            Report r = Report.of(Recorder.read(this), since, now);
            runOnUiThread(() -> show(r));
        }).start();
    }

    private void show(Report r) {
        report.removeAllViews();
        if (r.seconds == 0) {
            text("Nothing recorded for this period yet. Play some music, then come back.", 15);
            return;
        }
        text(Report.time(r.seconds), 34);
        text(r.plays + " plays  ·  " + r.tracks.size() + " songs  ·  " + r.artists.size()
                + " artists  ·  " + r.streak + " day streak", 14);
        ranking("Top artists", r.byArtist);
        ranking("Top songs", r.byTrack);
        ranking("Top albums", r.byAlbum);
        ranking("Top genres", r.byGenre);

        text("By day", 19);
        double most = 0;
        for (double v : r.byDay) most = Math.max(most, v);
        for (int i = 0; i < 7; i++) bar(WEEK[i], r.byDay[i], most);

        text("By hour", 19);
        most = 0;
        for (double v : r.byHour) most = Math.max(most, v);
        for (int i = 0; i < 24; i++) {
            if (r.byHour[i] > 0) bar(String.format(Locale.ROOT, "%02d:00", i), r.byHour[i], most);
        }
    }

    private void ranking(String title, Map<String, Double> map) {
        if (map.isEmpty()) return;
        text(title, 19);
        List<Map.Entry<String, Double>> top = Report.top(map, 10);
        double most = top.get(0).getValue();
        for (int i = 0; i < top.size(); i++) {
            bar((i + 1) + ". " + top.get(i).getKey(), top.get(i).getValue(), most);
        }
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
        filled.setBackgroundColor(0xff3ea6ff);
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
        if (request != EXPORT || result != RESULT_OK || data == null) return;
        Uri target = data.getData();
        new Thread(() -> {
            StringBuilder csv = new StringBuilder("Played at,Track Name,Artist Name(s),Album,Genre\n");
            SimpleDateFormat date = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
            for (String line : Recorder.read(this)) {
                String[] f = line.split("\t", -1);
                if (f.length != 8 || !f[0].equals("P")) continue;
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
