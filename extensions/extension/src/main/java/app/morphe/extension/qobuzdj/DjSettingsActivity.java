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
        setTitle("Qobuz DJ");
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(48, 48, 48, 48);

        toggle("crossfade", "Crossfade");
        toggle("beatMatch", "Beat matching");
        barsButton();
        toggle("bassSwap", "Bass swap");
        toggle("trim", "Trim silence and reverb tails");
        toggle("noRepeats", "Skip songs already played this session");
        fadeSlider();

        button("Forget played songs", () -> getSharedPreferences("qobuz_dj_session", MODE_PRIVATE)
                .edit().putString("played", "").apply());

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
    }

    private void toggle(String key, String title) {
        Switch s = new Switch(this);
        s.setText(title);
        s.setTextSize(16);
        s.setPadding(0, 24, 0, 24);
        s.setChecked(prefs.getBoolean(key, true));
        s.setOnCheckedChangeListener((view, on) -> prefs.edit().putBoolean(key, on).apply());
        list.addView(s);
    }

    private void button(String title, Runnable action) {
        Button b = new Button(this);
        b.setText(title);
        b.setOnClickListener(v -> action.run());
        list.addView(b);
    }

    /** Cycles 16 bars, 32 bars, off. */
    private void barsButton() {
        Button b = new Button(this);
        b.setText(barsLabel(prefs.getInt("bars", 16)));
        b.setOnClickListener(v -> {
            int now = prefs.getInt("bars", 16), next = now == 16 ? 32 : now == 32 ? 0 : 16;
            prefs.edit().putInt("bars", next).apply();
            b.setText(barsLabel(next));
        });
        list.addView(b);
    }

    private static String barsLabel(int bars) {
        return "Beat-matched blend: " + (bars == 0 ? "off (use seconds)" : bars + " bars");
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
