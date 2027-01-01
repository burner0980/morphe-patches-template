package app.morphe.extension.qobuzdj;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import app.morphe.extension.qobuzui.Ui;

/** The "Auto DJ" screen, laid out like Qobuz's Playback and Settings pages. */
public final class DjSettingsActivity extends Activity {
    private SharedPreferences prefs;
    private LinearLayout list;
    private TextView log;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences(DjSettings.FILE, MODE_PRIVATE);
        DjLog.init(this);
        setTitle("Auto DJ");
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);

        list.addView(Ui.subtitle(this, "Customise how one song flows into the next."));
        toggle("crossfade", "ic_arrow_two_way_in_sides", "Crossfade", "Blend the end of a song into the next.");
        toggle("beatMatch", "ic_arrow_refresh", "Beat matching", "Nudge the tempo so the beats line up.");
        toggle("useBars", "ic_display_split_view", "Blend by bars", "Use 8 or 16 bars for matched songs.");
        toggle("phrases", "ic_player_queue", "Phrase alignment", "Start blends where a musical phrase does.");
        toggle("bassSwap", "ic_player_adjust_volume_low", "Bass swap", "Hand the bass over midway through.");
        toggle("levelling", "ic_player_adjust_volume_default", "Volume levelling", "Turn loud songs down.");
        toggle("trim", "ic_player_volume_off", "Trim silence", "Cut quiet starts and reverb tails.");
        toggle("noRepeats", "ic_player_repeat_one", "No repeats", "Skip songs already played this session.");
        toggle("autoFill", "ic_general_loop_infinity", "Keep playing", "Add similar songs after a single song.");
        list.addView(Ui.slider(this, "ic_player_bedtime", "Crossfade length", 10,
                prefs.getInt("fadeSeconds", 8) - 2,
                value -> (value + 2) + " seconds when songs are not blended by bars.",
                value -> prefs.edit().putInt("fadeSeconds", value + 2).apply()));

        TextView heading = new TextView(this);
        heading.setText("Session and log");
        heading.setTextSize(19);
        list.addView(heading);
        item("ic_action_delete", "Forget played songs", () -> {
            getSharedPreferences("qobuz_dj_session", MODE_PRIVATE)
                    .edit().putString("played", "").putString("skipped", "").apply();
            say("Played songs forgotten");
        });
        item("ic_arrow_refresh", "Refresh log", this::showLog);
        item("ic_library_add_to_playlist", "Copy log", () -> {
            ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                    .setPrimaryClip(ClipData.newPlainText("Qobuz DJ log", DjLog.read()));
            say("Log copied");
        });
        item("ic_action_delete", "Clear log", () -> {
            DjLog.clear();
            showLog();
        });
        log = new TextView(this);
        log.setTextSize(11);
        log.setTextIsSelectable(true);
        list.addView(log);
        showLog();

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(list);
        setContentView(scroll);
        Ui.apply(this);
    }

    private void showLog() { log.setText(DjLog.read()); }

    private void say(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }

    private void toggle(String key, String icon, String title, String text) {
        Switch s = new Switch(this);
        s.setChecked(prefs.getBoolean(key, true));
        s.setOnCheckedChangeListener((view, on) -> prefs.edit().putBoolean(key, on).apply());
        list.addView(Ui.row(this, icon, title, text, s));
    }

    private void item(String icon, String label, Runnable action) {
        list.addView(Ui.item(this, icon, label, action));
    }
}
