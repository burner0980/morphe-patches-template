package app.morphe.extension.qobuzui;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.WeakHashMap;

/**
 * Gives the extra screens Qobuz's look. Fonts and icons are read from the app they are
 * patched into, so none of Qobuz's files are copied into this project.
 */
public final class Ui {
    private static final String PACKAGE = "app.morphe.extension.";

    // Qobuz's dark theme, measured from the app's own screens.
    private static final int SURFACE = 0xff121212, CARD = 0xff242424, BORDER = 0xff323232,
            PRIMARY = 0xffffffff, SECONDARY = 0xffbdbdbd, TRACK = 0xff424242, GOLD = 0xffffcb75;

    private final Activity activity;
    private final float dp;
    private final Typeface regular, semi, bold;
    private final WeakHashMap<View, Boolean> styled = new WeakHashMap<>();

    public static int accent() { return GOLD; }

    private Ui(Activity activity) {
        this.activity = activity;
        this.dp = activity.getResources().getDisplayMetrics().density;
        regular = font("qobuz_sans_medium", Typeface.DEFAULT);
        semi = font("qobuz_sans_semi_bold", Typeface.DEFAULT_BOLD);
        bold = font("qobuz_sans_bold", semi);
    }

    /** Call at the end of onCreate, after setContentView. A failure leaves the plain screen. */
    public static void apply(Activity activity) {
        try {
            new Ui(activity).build();
        } catch (Throwable t) {
            Log.w("QobuzUi", "theme not applied", t);
        }
    }

    private int resource(String name, String type) {
        return activity.getResources().getIdentifier(name, type, activity.getPackageName());
    }

    private Typeface font(String name, Typeface fallback) {
        try {
            int id = resource(name, "font");
            return id == 0 ? fallback : activity.getResources().getFont(id);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private int px(float value) { return Math.round(value * dp); }

    private GradientDrawable outlined(int fill, float radius) {
        GradientDrawable d = round(fill, radius);
        d.setStroke(px(1), BORDER);
        return d;
    }

    private GradientDrawable round(int fill, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radius * dp);
        return d;
    }

    private void build() {
        if (activity.getActionBar() != null) activity.getActionBar().hide();
        Window window = activity.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(SURFACE));
        window.setStatusBarColor(SURFACE);
        window.setNavigationBarColor(SURFACE);
        window.getDecorView().setSystemUiVisibility(0); // light icons on the dark bars

        ViewGroup content = (ViewGroup) activity.findViewById(android.R.id.content);
        View screen = content.getChildAt(0);
        content.removeView(screen);
        screen.setFitsSystemWindows(false);

        LinearLayout frame = new LinearLayout(activity);
        frame.setOrientation(LinearLayout.VERTICAL);
        frame.setBackgroundColor(SURFACE);
        frame.setFitsSystemWindows(true);

        TextView title = new TextView(activity);
        title.setText(String.valueOf(activity.getTitle()).replace("Qobuz ", ""));
        title.setTextColor(PRIMARY);
        title.setTextSize(28);
        title.setTypeface(bold);
        title.setPadding(px(16), px(20), px(16), px(4));
        styled.put(title, true);
        frame.addView(title);
        // Line the content up with the title, as Qobuz's screens do.
        if (screen instanceof ScrollView && ((ViewGroup) screen).getChildCount() > 0) {
            ((ViewGroup) screen).getChildAt(0).setPadding(px(16), px(8), px(16), px(24));
        }
        frame.addView(screen, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        View divider = new View(activity);
        divider.setBackgroundColor(CARD);
        styled.put(divider, true);
        frame.addView(divider, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(1)));
        frame.addView(navigation());
        content.addView(frame);

        style(screen);
        // Lists that fill in later are styled as they appear.
        screen.getViewTreeObserver().addOnGlobalLayoutListener(() -> style(screen));
    }

    private void style(View view) {
        if (!styled.containsKey(view)) {
            styled.put(view, true);
            styleOne(view);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) style(group.getChildAt(i));
        }
    }

    private void styleOne(View view) {
        if (view instanceof ScrollView || view instanceof HorizontalScrollView) {
            view.setVerticalScrollBarEnabled(false); // Qobuz's screens show none
            view.setHorizontalScrollBarEnabled(false);
        } else if (view instanceof CompoundButton && !(view instanceof Switch) && inRow(view)) {
            chip((CompoundButton) view);
        } else if (view instanceof CompoundButton) { // switches and tick boxes
            CompoundButton box = (CompoundButton) view;
            box.setTextColor(PRIMARY);
            box.setTypeface(regular);
            box.setTextSize(15);
            box.setPadding(box.getPaddingLeft(), px(12), box.getPaddingRight(), px(12));
            int[][] states = {{android.R.attr.state_checked}, {}};
            ColorStateList tint = new ColorStateList(states, new int[]{PRIMARY, SECONDARY});
            if (box instanceof Switch) {
                ((Switch) box).setThumbTintList(tint);
                ((Switch) box).setTrackTintList(new ColorStateList(states, new int[]{SECONDARY, TRACK}));
            } else {
                box.setButtonTintList(tint);
            }
        } else if (view instanceof EditText) {
            EditText field = (EditText) view;
            field.setTextColor(PRIMARY);
            field.setHintTextColor(SECONDARY);
            field.setTypeface(regular);
            field.setTextSize(15);
            field.setBackground(outlined(CARD, 10));
            field.setPadding(px(14), px(13), px(14), px(13));
            margins(field, 6);
        } else if (view instanceof Button) {
            button((Button) view);
        } else if (view instanceof TextView) {
            TextView text = (TextView) view;
            float sp = text.getTextSize() / activity.getResources().getDisplayMetrics().scaledDensity;
            if (sp >= 30) { // headline figures
                text.setTypeface(bold);
                text.setTextColor(PRIMARY);
            } else if (sp >= 17) { // section headings
                text.setTypeface(semi);
                text.setTextColor(PRIMARY);
                text.setTextSize(20);
            } else {
                text.setTypeface(regular);
                text.setTextColor(sp < 14 ? SECONDARY : PRIMARY);
                text.setLineSpacing(0, 1.15f);
            }
        } else if (view instanceof SeekBar) {
            SeekBar bar = (SeekBar) view;
            bar.setProgressTintList(ColorStateList.valueOf(GOLD));
            bar.setThumbTintList(ColorStateList.valueOf(PRIMARY));
        }
    }

    private static boolean inRow(View view) {
        Object row = view.getParent();
        return row instanceof View && ((View) row).getParent() instanceof HorizontalScrollView;
    }

    /** White when ticked, dark outlined when not, like the chips on Discover. */
    private void chip(CompoundButton box) {
        int[][] states = {{android.R.attr.state_checked}, {}};
        StateListDrawable back = new StateListDrawable();
        back.addState(states[0], round(PRIMARY, 100));
        back.addState(states[1], outlined(CARD, 100));
        box.setButtonDrawable((Drawable) null);
        box.setBackground(back);
        box.setTextColor(new ColorStateList(states, new int[]{SURFACE, PRIMARY}));
        box.setTypeface(semi);
        box.setTextSize(14);
        box.setPadding(px(18), px(11), px(18), px(11));
        margins(box, 4);
    }

    /** Chips in a sideways row, white pill for the main action, grey pills for the rest. */
    private void button(Button b) {
        String label = String.valueOf(b.getText());
        b.setAllCaps(false);
        b.setTypeface(semi);
        b.setTextSize(14);
        b.setStateListAnimator(null);
        b.setMinHeight(px(44));
        b.setMinimumHeight(px(44));
        if (inRow(b)) {
            StateListDrawable back = new StateListDrawable();
            back.addState(new int[]{android.R.attr.state_selected}, round(PRIMARY, 100));
            back.addState(new int[]{}, outlined(CARD, 100));
            b.setBackground(back);
            b.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_selected}, {}},
                    new int[]{SURFACE, PRIMARY}));
            margins(b, 4);
        } else if (label.equals("+") || label.equals("-")) {
            b.setBackground(null);
            b.setTextColor(PRIMARY);
            b.setTextSize(22);
        } else {
            b.setBackground(outlined(CARD, 100));
            b.setTextColor(PRIMARY);
            b.setPadding(px(18), px(10), px(18), px(10));
            margins(b, 5);
        }
    }

    private void margins(View view, int vertical) {
        if (view.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams p = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
            p.topMargin = p.bottomMargin = px(vertical);
            p.leftMargin = p.rightMargin = px(2);
            view.setLayoutParams(p);
        }
    }

    /** The bar along the bottom: back to Qobuz, and across to whichever tools are installed. */
    private View navigation() {
        LinearLayout bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(SURFACE);
        bar.setPadding(0, px(10), 0, px(8));
        item(bar, "Qobuz", "ic_general_qobuz", null);
        item(bar, "DJ", "ic_device_speaker", PACKAGE + "qobuzdj.DjSettingsActivity");
        item(bar, "Playlists", "ic_library_user_library", PACKAGE + "qobuzplaylists.PlaylistActivity");
        item(bar, "Stats", "ic_auto_top_charts", PACKAGE + "qobuzstats.StatsActivity");
        return bar;
    }

    private void item(LinearLayout bar, String label, String icon, String target) {
        String app = activity.getPackageName();
        if (target != null) {
            try {
                activity.getPackageManager().getActivityInfo(new ComponentName(app, target), 0);
            } catch (Exception notInstalled) {
                return;
            }
        }
        boolean here = activity.getClass().getName().equals(target);
        int colour = here ? PRIMARY : SECONDARY;
        LinearLayout item = new LinearLayout(activity);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        ImageView image = new ImageView(activity);
        int id = resource(icon, "drawable");
        if (id != 0) {
            Drawable d = activity.getDrawable(id).mutate();
            d.setTint(colour);
            image.setImageDrawable(d);
        }
        item.setGravity(Gravity.CENTER_HORIZONTAL);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        item.addView(image, new LinearLayout.LayoutParams(px(26), px(26)));
        TextView text = new TextView(activity);
        text.setText(label);
        text.setTextColor(colour);
        text.setTextSize(12);
        text.setTypeface(here ? semi : regular);
        text.setGravity(Gravity.CENTER); // the label spans the column, so centre the words in it
        text.setPadding(0, px(4), 0, 0);
        item.addView(text, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        item.setOnClickListener(v -> {
            if (here) return;
            Intent open = target == null
                    ? activity.getPackageManager().getLaunchIntentForPackage(app)
                    : new Intent().setComponent(new ComponentName(app, target));
            if (open == null) return;
            activity.startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            activity.overridePendingTransition(0, 0); // switch like tabs, not like apps
        });
        bar.addView(item, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
    }
}
