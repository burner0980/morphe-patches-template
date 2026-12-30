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
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.util.WeakHashMap;

/**
 * Gives the extra screens Qobuz's look. Colours, fonts and icons are read from the app
 * they are patched into, so nothing of Qobuz's is copied into this project.
 */
public final class Ui {
    private static final String PACKAGE = "app.morphe.extension.";

    // Fallbacks, replaced by the app's own palette when it can be read.
    private static int surface = 0xff000000, card = 0xff191919, primary = 0xffffffff,
            secondary = 0xffa3a3a3, accent = 0xff3da8fe, line = 0xff333333,
            buttonBack = 0xffffffff, buttonText = 0xff000000;
    private static boolean loaded;

    private final Activity activity;
    private final float dp;
    private final Typeface regular, semi, heading;
    private final WeakHashMap<View, Boolean> styled = new WeakHashMap<>();

    public static int accent() { return accent; }

    private Ui(Activity activity) {
        this.activity = activity;
        this.dp = activity.getResources().getDisplayMetrics().density;
        regular = font("qobuz_sans_regular", Typeface.DEFAULT);
        semi = font("qobuz_sans_semi_bold", Typeface.DEFAULT_BOLD);
        heading = font("playfair_display_bold", semi);
    }

    /** Call at the end of onCreate, after setContentView. A failure leaves the plain screen. */
    public static void apply(Activity activity) {
        try {
            palette();
            new Ui(activity).build();
        } catch (Throwable t) {
            Log.w("QobuzUi", "theme not applied", t);
        }
    }

    /** Qobuz's dark palette: Compose colours, ARGB in the upper half of a long. */
    private static void palette() {
        if (loaded) return;
        loaded = true;
        try {
            Class<?> holder = Class.forName("me3", true, Ui.class.getClassLoader());
            Object dark = null;
            int darkest = Integer.MAX_VALUE;
            for (String name : new String[]{"a", "b", "c"}) {
                Field f = holder.getDeclaredField(name);
                f.setAccessible(true);
                Object palette = f.get(null);
                int c = colour(palette, "a");
                int light = (c >> 16 & 255) + (c >> 8 & 255) + (c & 255);
                if (light < darkest) {
                    darkest = light;
                    dark = palette;
                }
            }
            surface = colour(dark, "a") | 0xff000000;
            card = colour(dark, "b") | 0xff000000;
            primary = colour(dark, "l");
            secondary = colour(dark, "m");
            accent = colour(dark, "o");
            line = colour(dark, "C");
            buttonBack = colour(dark, "v0");
            buttonText = colour(dark, "y0");
        } catch (Throwable t) {
            Log.w("QobuzUi", "using default colours", t);
        }
    }

    private static int colour(Object palette, String field) throws ReflectiveOperationException {
        Field f = palette.getClass().getDeclaredField(field);
        f.setAccessible(true);
        return (int) (f.getLong(palette) >>> 32);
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

    private GradientDrawable round(int fill, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radius * dp);
        return d;
    }

    private void build() {
        if (activity.getActionBar() != null) activity.getActionBar().hide();
        Window window = activity.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(surface));
        window.setStatusBarColor(surface);
        window.setNavigationBarColor(card);
        window.getDecorView().setSystemUiVisibility(0); // light icons on the dark bars

        ViewGroup content = (ViewGroup) activity.findViewById(android.R.id.content);
        View screen = content.getChildAt(0);
        content.removeView(screen);
        screen.setFitsSystemWindows(false);

        LinearLayout frame = new LinearLayout(activity);
        frame.setOrientation(LinearLayout.VERTICAL);
        frame.setBackgroundColor(surface);
        frame.setFitsSystemWindows(true);

        TextView title = new TextView(activity);
        title.setText(String.valueOf(activity.getTitle()).replace("Qobuz ", ""));
        title.setTextColor(primary);
        title.setTextSize(30);
        title.setTypeface(heading);
        title.setPadding(px(20), px(20), px(20), px(4));
        styled.put(title, true);
        frame.addView(title);
        frame.addView(screen, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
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
        if (view instanceof CompoundButton) { // switches and tick boxes
            CompoundButton box = (CompoundButton) view;
            box.setTextColor(primary);
            box.setTypeface(regular);
            box.setTextSize(15);
            box.setPadding(box.getPaddingLeft(), px(12), box.getPaddingRight(), px(12));
            ColorStateList tint = new ColorStateList(
                    new int[][]{{android.R.attr.state_checked}, {}}, new int[]{accent, secondary});
            if (box instanceof Switch) {
                ((Switch) box).setThumbTintList(tint);
                ((Switch) box).setTrackTintList(tint);
            } else {
                box.setButtonTintList(tint);
            }
        } else if (view instanceof EditText) {
            EditText field = (EditText) view;
            field.setTextColor(primary);
            field.setHintTextColor(secondary);
            field.setTypeface(regular);
            field.setTextSize(15);
            field.setBackground(round(card, 10));
            field.setPadding(px(14), px(13), px(14), px(13));
            margins(field, 6);
        } else if (view instanceof Button) {
            button((Button) view);
        } else if (view instanceof TextView) {
            TextView text = (TextView) view;
            float sp = text.getTextSize() / activity.getResources().getDisplayMetrics().scaledDensity;
            if (sp >= 30) { // headline figures
                text.setTypeface(heading);
                text.setTextColor(primary);
            } else if (sp >= 17) { // section headings
                text.setTypeface(heading);
                text.setTextColor(primary);
                text.setTextSize(20);
            } else {
                text.setTypeface(regular);
                text.setTextColor(sp < 14 ? secondary : primary);
                text.setLineSpacing(0, 1.15f);
            }
        } else if (view instanceof SeekBar) {
            SeekBar bar = (SeekBar) view;
            bar.setProgressTintList(ColorStateList.valueOf(accent));
            bar.setThumbTintList(ColorStateList.valueOf(accent));
        }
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
        Object row = b.getParent();
        boolean chip = row instanceof View && ((View) row).getParent() instanceof HorizontalScrollView;
        if (chip) {
            StateListDrawable back = new StateListDrawable();
            back.addState(new int[]{android.R.attr.state_selected}, round(primary, 100));
            back.addState(new int[]{}, round(card, 100));
            b.setBackground(back);
            b.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_selected}, {}},
                    new int[]{surface, primary}));
            margins(b, 4);
        } else if (label.equals("+") || label.equals("-")) {
            b.setBackground(null);
            b.setTextColor(accent);
            b.setTextSize(22);
        } else {
            boolean main = label.startsWith("1.") || label.startsWith("2.") || label.startsWith("Save");
            b.setBackground(round(main ? buttonBack : card, 100));
            b.setTextColor(main ? buttonText : primary);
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
        bar.setBackgroundColor(card);
        bar.setPadding(0, px(8), 0, px(8));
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
        int colour = here ? primary : secondary;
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
        item.addView(image, new LinearLayout.LayoutParams(px(24), px(24)));
        TextView text = new TextView(activity);
        text.setText(label);
        text.setTextColor(colour);
        text.setTextSize(11);
        text.setTypeface(here ? semi : regular);
        item.addView(text);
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
