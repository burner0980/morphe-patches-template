package app.morphe.extension.qobuzdj;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/** The "Qobuz DJ" screen, opened from its own launcher icon. */
public final class DjSettingsActivity extends Activity {
    private SharedPreferences prefs;
    private LinearLayout list;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences(DjSettings.FILE, MODE_PRIVATE);
        setTitle("Qobuz DJ");
        DjLog.init(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        list.setPadding(pad, pad, pad, pad);

        toggle("enabled", true, "Auto DJ", "Off leaves Qobuz playing as normal.");
        toggle("reorder", true, "Let the DJ choose the order", "Off mixes your queue as it is.");
        toggle("era", true, "Era matching", "Prefers releases from around the same years.");
        toggle("autoplay", true, "Turn on autoplay when the queue runs low", null);
        toggle("beatMatch", true, "Beat matching", "Nudges tempo by up to 8%.");
        toggle("bassSwap", true, "Bass swap", null);
        toggle("levelling", true, "Volume levelling", "Turns loud tracks down.");
        toggle("trim", true, "Trim silence and reverb tails", null);
        toggle("usb", true, "Mix on USB DACs", "Turn off if your DAC clicks or drops out.");
        toggle("skipPreviews", true, "Skip preview-only tracks", "Songs Qobuz only plays 30 seconds of.");
        toggle("pure", false, "Pure mode", "No tempo, bass or volume changes.");
        fadeSlider();
        logSection();

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(list);
        setContentView(scroll);
    }

    private void toggle(String key, boolean fallback, String title, String note) {
        Switch s = new Switch(this);
        s.setText(note == null ? title : title + "\n" + note);
        s.setTextSize(16);
        s.setPadding(0, 24, 0, 24);
        s.setChecked(prefs.getBoolean(key, fallback));
        s.setOnCheckedChangeListener((view, on) -> prefs.edit().putBoolean(key, on).apply());
        list.addView(s);
    }

    private void logSection() {
        final TextView view = new TextView(this);
        view.setTextSize(11);
        view.setTextIsSelectable(true);
        button("Refresh log", () -> showLog(view));
        button("Copy log", () -> {
            ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(ClipData.newPlainText("Qobuz DJ log", DjLog.read()));
        });
        button("Share log", () -> {
            Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, DjLog.read());
            startActivity(Intent.createChooser(send, "Share DJ log"));
        });
        button("Clear log", () -> {
            DjLog.clear();
            showLog(view);
        });
        list.addView(view);
        showLog(view);
    }

    /** Newest lines first. */
    private void showLog(TextView view) {
        String[] lines = DjLog.read().split("\n");
        StringBuilder text = new StringBuilder();
        for (int i = lines.length - 1; i >= Math.max(0, lines.length - 200); i--) {
            text.append(lines[i]).append('\n');
        }
        view.setText(text.length() > 1 ? text : "Nothing logged yet. Play a few songs, then refresh.");
    }

    private void button(String title, Runnable action) {
        Button b = new Button(this);
        b.setText(title);
        b.setOnClickListener(v -> action.run());
        list.addView(b);
    }

    private void fadeSlider() {
        final TextView label = new TextView(this);
        label.setTextSize(16);
        label.setPadding(0, 24, 0, 8);
        SeekBar bar = new SeekBar(this);
        bar.setMax(10); // 2 to 12 seconds
        int now = prefs.getInt("fadeSeconds", 12);
        bar.setProgress(now - 2);
        label.setText("Longest crossfade: about " + now + " s");
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int value, boolean fromUser) {
                label.setText("Longest crossfade: about " + (value + 2) + " s");
                prefs.edit().putInt("fadeSeconds", value + 2).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        list.addView(label);
        list.addView(bar);
    }
}
