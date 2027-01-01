package app.morphe.extension.qobuzdj;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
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
        DjLog.init(this);
        setTitle("Auto DJ");
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(48, 48, 48, 48);

        TextView intro = new TextView(this);
        intro.setText("Customise how one song flows into the next.");
        intro.setTextSize(13);
        list.addView(intro);
        toggle("crossfade", "ic_arrow_two_way_in_sides", "Crossfade", "Blend the end of a song into the next.");
        toggle("beatMatch", "ic_arrow_refresh", "Beat matching", "Nudge the tempo so the beats line up.");
        toggle("useBars", "ic_display_split_view", "Blend by bars", "Use 8 or 16 bars for matched songs.");
        toggle("phrases", "ic_player_queue", "Phrase alignment", "Start blends where a musical phrase does.");
        toggle("bassSwap", "ic_player_adjust_volume_low", "Bass swap", "Hand the bass over midway through.");
        toggle("levelling", "ic_player_adjust_volume_default", "Volume levelling", "Turn loud songs down.");
        toggle("trim", "ic_player_volume_off", "Trim silence", "Cut quiet starts and reverb tails.");
        toggle("noRepeats", "ic_player_repeat_one", "No repeats", "Skip songs already played this session.");
        toggle("autoFill", "ic_general_loop_infinity", "Keep playing", "Add similar songs after a single song.");
        heading("Crossfade length");
        fadeSlider();
        heading("Session and log");

        button("Forget played songs", () -> getSharedPreferences("qobuz_dj_session", MODE_PRIVATE)
                .edit().putString("played", "").putString("skipped", "").apply());

        TextView log = new TextView(this);
        log.setTextSize(11);
        log.setTextIsSelectable(true);
        button("Refresh log", () -> log.setText(DjLog.read()));
        button("Copy log", () -> ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                .setPrimaryClip(ClipData.newPlainText("Qobuz DJ log", DjLog.read())));
        button("Clear log", () -> {
            DjLog.clear();
            log.setText("");
        });
        list.addView(log);
        log.setText(DjLog.read());

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(list);
        setContentView(scroll);
        app.morphe.extension.qobuzui.Ui.apply(this);
    }

    private void toggle(String key, String icon, String title, String text) {
        Switch s = new Switch(this);
        s.setChecked(prefs.getBoolean(key, true));
        s.setOnCheckedChangeListener((view, on) -> prefs.edit().putBoolean(key, on).apply());
        list.addView(app.morphe.extension.qobuzui.Ui.row(this, icon, title, text, s));
    }

    private void heading(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(19);
        list.addView(t);
    }

    private void button(String title, Runnable action) {
        Button b = new Button(this);
        b.setText(title);
        b.setOnClickListener(v -> action.run());
        list.addView(b);
    }

    private void fadeSlider() {
        final TextView label = new TextView(this);
        SeekBar bar = new SeekBar(this);
        bar.setMax(10);
        int now = prefs.getInt("fadeSeconds", 8);
        bar.setProgress(now - 2);
        label.setText("Crossfade without bars: " + now + " s");
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int value, boolean fromUser) {
                label.setText("Crossfade without bars: " + (value + 2) + " s");
                prefs.edit().putInt("fadeSeconds", value + 2).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        list.addView(label);
        list.addView(bar);
    }
}
