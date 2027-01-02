package app.morphe.extension.qobuzui;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.widget.Toast;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.WeakHashMap;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/**
 * Gives the extra screens Qobuz's look. Fonts and icons are read from the app they are
 * patched into, so none of Qobuz's files are copied into this project.
 */
public final class Ui {
    private static final String PACKAGE = "app.morphe.extension.";

    // Qobuz's dark theme, measured from the app's own screens.
    private static final int SURFACE = 0xff121212, CARD = 0xff242424, BORDER = 0xff323232,
            TRACK = 0xff424242, GOLD = 0xffffcb75;

    private final Activity activity;
    private final float dp;
    private final Typeface regular, semi, bold;
    private static final WeakHashMap<View, Boolean> styled = new WeakHashMap<>();

    public static int accent() { return GOLD; }
    public static final int PRIMARY = 0xffffffff, SECONDARY = 0xffbdbdbd;

    /** Text in Qobuz's font and colours, which the automatic styling leaves alone. */
    public static TextView text(Activity activity, String value, float size, int colour, boolean strong) {
        Ui ui = new Ui(activity);
        return ui.words(value, size, colour, strong ? ui.semi : ui.regular);
    }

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
        title.setTextSize(26);
        title.setTypeface(bold);
        title.setPadding(0, px(8), 0, px(4));
        styled.put(title, true);
        ImageView back = icon("ic_arrow_large_left", PRIMARY);
        back.setPadding(px(16), px(16), px(16), px(4));
        back.setOnClickListener(v -> activity.finish());
        styled.put(back, true);
        frame.addView(back, new LinearLayout.LayoutParams(px(56), px(52)));
        // Line the content up with the title, as Qobuz's screens do.
        if (screen instanceof ScrollView && ((ViewGroup) screen).getChildCount() > 0) {
            ((ViewGroup) screen).getChildAt(0).setPadding(px(16), px(8), px(16), px(24));
        }
        if (screen instanceof ScrollView && ((ViewGroup) screen).getChildAt(0) instanceof LinearLayout) {
            LinearLayout page = (LinearLayout) ((ViewGroup) screen).getChildAt(0);
            group(page);
            page.addView(title, 0);
        } else {
            // Pinned headers take room already, so the title shares the arrow's line.
            frame.removeView(back);
            LinearLayout head = new LinearLayout(activity);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            back.setPadding(px(16), px(14), px(16), px(14));
            head.addView(back, new LinearLayout.LayoutParams(px(56), px(52)));
            title.setPadding(0, 0, px(16), 0);
            title.setTextSize(22);
            head.addView(title);
            styled.put(head, true);
            frame.addView(head);
        }
        frame.addView(screen, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        View player = miniPlayer();
        if (player != null) frame.addView(player);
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
        } else if (view instanceof CheckBox) {
            tickRow((CheckBox) view);
        } else if (view instanceof CompoundButton) { // switches
            CompoundButton box = (CompoundButton) view;
            box.setTextColor(PRIMARY);
            box.setTypeface(regular);
            box.setTextSize(15);
            box.setPadding(box.getPaddingLeft(), px(12), box.getPaddingRight(), px(12));
            int[][] states = {{android.R.attr.state_checked}, {}};
            ColorStateList tint = new ColorStateList(states, new int[]{PRIMARY, SECONDARY});
            if (box instanceof Switch) {
                qobuzSwitch((Switch) box);
            } else {
                box.setButtonTintList(new ColorStateList(states, new int[]{GOLD, SECONDARY}));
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
            qobuzSlider((SeekBar) view);
        }
    }

    /** A thick rounded bar filled to its level, over a grey one. */
    private Drawable levelBar(int height, int backColour, int fillColour) {
        GradientDrawable back = round(backColour, height / 2f);
        ClipDrawable fill = new ClipDrawable(round(fillColour, height / 2f), Gravity.LEFT, ClipDrawable.HORIZONTAL);
        LayerDrawable bar = new LayerDrawable(new Drawable[]{back, fill});
        bar.setId(0, android.R.id.background);
        bar.setId(1, android.R.id.progress);
        for (int i = 0; i < 2; i++) {
            bar.setLayerHeight(i, px(height));
            bar.setLayerGravity(i, Gravity.CENTER_VERTICAL | Gravity.FILL_HORIZONTAL);
        }
        return bar;
    }

    /** Qobuz's slider: a 6 high gold track and a large white thumb. */
    private void qobuzSlider(SeekBar bar) {
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(PRIMARY);
        thumb.setSize(px(23), px(23));
        bar.setProgressTintList(null);
        bar.setThumbTintList(null);
        bar.setProgressDrawable(levelBar(6, BORDER, GOLD));
        bar.setThumb(thumb);
        bar.setSplitTrack(false);
        bar.setBackground(null);
        bar.setPadding(px(12), px(12), px(12), px(12));
        bar.setThumbOffset(px(11.5f));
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

    /**
     * Draws only the round thumb. It is 26 wide so that Android makes the switch exactly
     * 52; the circle is nudged inwards to sit where Qobuz puts it.
     */
    private final class Thumb extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean on;

        Thumb() { paint.setColor(PRIMARY); }

        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            canvas.drawCircle(b.exactCenterX() + (on ? -3 : 3) * dp, b.exactCenterY(),
                    (on ? 12 : 8) * dp, paint);
        }

        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] state) {
            boolean checked = false;
            for (int s : state) checked |= s == android.R.attr.state_checked;
            if (checked == on) return false;
            on = checked;
            invalidateSelf();
            return true;
        }

        @Override public int getIntrinsicWidth() { return px(26); }
        @Override public int getIntrinsicHeight() { return px(32); }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private void qobuzSwitch(Switch s) {
        StateListDrawable track = new StateListDrawable();
        GradientDrawable gold = round(GOLD, 16), grey = round(TRACK, 16);
        gold.setSize(px(52), px(32));
        grey.setSize(px(52), px(32));
        track.addState(new int[]{android.R.attr.state_checked}, gold);
        track.addState(new int[]{}, grey);
        s.setThumbTintList(null);
        s.setTrackTintList(null);
        s.setThumbDrawable(new Thumb());
        s.setTrackDrawable(track);
        s.setShowText(false);
        s.setThumbTextPadding(0);
        s.setSwitchPadding(0);
        s.setSwitchMinWidth(px(52));
        s.setBackground(null);
        s.setPadding(0, 0, 0, 0);
    }

    private ImageView icon(String name, int colour) {
        ImageView image = new ImageView(activity);
        int id = resource(name, "drawable");
        if (id != 0) {
            Drawable d = activity.getDrawable(id).mutate();
            d.setTint(colour);
            image.setImageDrawable(d);
        }
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return image;
    }

    private TextView words(String value, float size, int colour, Typeface face) {
        TextView t = new TextView(activity);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(colour);
        t.setTypeface(face);
        styled.put(t, true);
        return t;
    }

    /** A setting as on Qobuz's Playback page: round icon, title, explanation, switch. */
    public static View row(Activity activity, String iconName, String title, String text, Switch toggle) {
        Ui ui = new Ui(activity);
        LinearLayout row = ui.setting(iconName, title, ui.words(text, 14, SECONDARY, ui.regular));
        row.addView(toggle);
        ui.styled.put(toggle, true);
        ui.qobuzSwitch(toggle);
        row.setOnClickListener(v -> toggle.toggle());
        return row;
    }

    /** Round icon, bold title and an explanation, 88 high like Qobuz's rows. */
    private LinearLayout setting(String iconName, String title, TextView explanation) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, px(14), 0, px(14));
        row.setMinimumHeight(px(90));
        ImageView image = icon(iconName, PRIMARY);
        image.setPadding(px(11), px(11), px(11), px(11));
        image.setBackground(round(CARD, 100));
        row.addView(image, new LinearLayout.LayoutParams(px(44), px(44)));
        LinearLayout middle = new LinearLayout(activity);
        middle.setOrientation(LinearLayout.VERTICAL);
        middle.setPadding(px(16), 0, px(20), 0);
        middle.addView(words(title, 16, PRIMARY, bold));
        explanation.setLineSpacing(px(2), 1f);
        explanation.setPadding(0, px(2), 0, 0);
        middle.addView(explanation);
        row.addView(middle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        return row;
    }

    /** The grey line under a page's title. */
    public static View subtitle(Activity activity, String text) {
        Ui ui = new Ui(activity);
        TextView t = ui.words(text, 15, SECONDARY, ui.regular);
        t.setPadding(0, ui.px(2), 0, ui.px(22));
        return t;
    }

    /** As Qobuz's "Max cache size": title with the value at the right, text, full-width slider. */
    public static View slider(Activity activity, String title, String text, int max, int start,
            IntFunction<String> value, IntConsumer changed) {
        Ui ui = new Ui(activity);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, ui.px(20), 0, ui.px(12));
        LinearLayout head = new LinearLayout(activity);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.addView(ui.words(title, 17, PRIMARY, ui.bold),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView shown = ui.words(value.apply(start), 14, PRIMARY, ui.regular);
        head.addView(shown);
        box.addView(head);
        TextView explanation = ui.words(text, 14, SECONDARY, ui.regular);
        explanation.setPadding(0, ui.px(4), 0, ui.px(16));
        box.addView(explanation);
        SeekBar bar = new SeekBar(activity);
        bar.setMax(max);
        bar.setProgress(start);
        ui.qobuzSlider(bar);
        ui.styled.put(bar, true);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int now, boolean fromUser) {
                shown.setText(value.apply(now));
                changed.accept(now);
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        box.addView(bar);
        return box;
    }

    /** A line as on Qobuz's Settings page: icon, label, chevron. */
    public static View item(Activity activity, String iconName, String label, Runnable action) {
        Ui ui = new Ui(activity);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(ui.px(48));
        row.addView(ui.icon(iconName, PRIMARY), new LinearLayout.LayoutParams(ui.px(22), ui.px(22)));
        TextView t = ui.words(label, 15, PRIMARY, ui.semi);
        t.setPadding(ui.px(16), 0, ui.px(8), 0);
        row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        row.addView(ui.icon("ic_arrow_small_right", SECONDARY),
                new LinearLayout.LayoutParams(ui.px(20), ui.px(20)));
        row.setOnClickListener(v -> action.run());
        return row;
    }

    /** Puts each heading and what follows it into a rounded card, as on Qobuz's Settings page. */
    public static void cards(Activity activity, LinearLayout list) {
        try {
            new Ui(activity).group(list);
        } catch (Throwable t) {
            Log.w("QobuzUi", "not grouped", t);
        }
    }

    private boolean isHeading(View view) {
        if (!(view instanceof TextView) || view instanceof Button || view instanceof EditText) return false;
        float sp = ((TextView) view).getTextSize() / activity.getResources().getDisplayMetrics().scaledDensity;
        return sp >= 17 && sp < 30;
    }

    private void group(LinearLayout list) {
        View[] children = new View[list.getChildCount()];
        for (int i = 0; i < children.length; i++) children[i] = list.getChildAt(i);
        list.removeAllViews();
        LinearLayout card = null;
        for (View child : children) {
            if (isHeading(child)) {
                card = new LinearLayout(activity);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(round(CARD, 12));
                card.setPadding(px(16), px(16), px(16), px(12));
                styled.put(card, true);
                LinearLayout.LayoutParams where = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                where.topMargin = px(16);
                list.addView(card, where);
                TextView header = (TextView) child;
                header.setAllCaps(true);
                header.setTextSize(12);
                header.setTextColor(SECONDARY);
                header.setTypeface(semi);
                header.setLetterSpacing(0.04f);
                header.setPadding(0, 0, 0, px(12));
                styled.put(header, true);
                card.addView(header);
            } else if (card != null) {
                card.addView(child);
            } else {
                list.addView(child);
            }
        }
    }

    /** The song in Qobuz's player. Needs the statistics patch, which keeps hold of the player. */
    private View miniPlayer() {
        Object found;
        try {
            found = Class.forName("app.morphe.extension.qobuzstats.Recorder").getMethod("player").invoke(null);
        } catch (Throwable notInstalled) {
            return null;
        }
        if (found == null) return null;
        final Object player = found;

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(outlined(CARD, 12));
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(8), px(8), px(4), px(8));
        ImageView cover = new ImageView(activity);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackground(round(BORDER, 6));
        cover.setClipToOutline(true);
        row.addView(cover, new LinearLayout.LayoutParams(px(40), px(40)));
        LinearLayout middle = new LinearLayout(activity);
        middle.setOrientation(LinearLayout.VERTICAL);
        middle.setPadding(px(10), 0, px(8), 0);
        TextView title = words("", 14, PRIMARY, semi), artist = words("", 12, SECONDARY, regular);
        title.setSingleLine(true);
        artist.setSingleLine(true);
        middle.addView(title);
        middle.addView(artist);
        row.addView(middle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        ImageView heart = icon("ic_social_favorite", PRIMARY);
        heart.setPadding(px(10), px(10), px(10), px(10));
        row.addView(heart, new LinearLayout.LayoutParams(px(44), px(40)));
        ImageView button = icon("ic_player_play", PRIMARY);
        button.setPadding(px(5), px(4), px(5), px(4));
        row.addView(button, new LinearLayout.LayoutParams(px(46), px(40)));
        box.addView(row);
        ProgressBar progress = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        progress.setProgressDrawable(levelBar(2, TRACK, GOLD));
        progress.setMinimumHeight(px(2));
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, px(2));
        line.setMargins(px(8), 0, px(8), 0);
        box.addView(progress, line);
        Favourite favourite = new Favourite(heart);
        heart.setOnClickListener(v -> favourite.toggle());
        box.setOnClickListener(v -> {
            Intent open = activity.getPackageManager().getLaunchIntentForPackage(activity.getPackageName());
            if (open != null) activity.startActivity(open);
        });
        button.setOnClickListener(v -> {
            try {
                boolean playing = (Boolean) call(player, "s");
                java.lang.reflect.Method set = player.getClass().getMethod("U", boolean.class);
                set.setAccessible(true);
                set.invoke(player, !playing);
            } catch (Exception e) {
                Log.w("QobuzUi", "play or pause failed", e);
            }
        });
        styled.put(box, true);
        box.setVisibility(View.GONE);
        LinearLayout.LayoutParams outer = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        outer.setMargins(px(8), px(4), px(8), px(1));
        box.setLayoutParams(outer);
        new Follow(player, box, title, artist, cover, button, progress, favourite).run();
        return box;
    }

    private static Object call(Object target, String name) throws Exception {
        java.lang.reflect.Method m = target.getClass().getMethod(name);
        m.setAccessible(true);
        return m.invoke(target);
    }

    private static Object member(Object target, String name) throws Exception {
        java.lang.reflect.Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    /** The heart: whether the song is a favourite, and changing that, through Qobuz. */
    private final class Favourite {
        private final ImageView heart;
        private String track;
        private boolean liked;

        Favourite(ImageView heart) { this.heart = heart; }

        void show(String id) {
            track = id;
            paint(false);
            if (id == null) return;
            new Thread(() -> {
                Boolean found = ask("isFavourite", id, false);
                activity.runOnUiThread(() -> {
                    if (id.equals(track) && found != null) paint(found);
                });
            }).start();
        }

        void toggle() {
            String id = track;
            if (id == null) return;
            boolean wanted = !liked;
            paint(wanted); // at once, and put back if Qobuz refuses
            new Thread(() -> {
                Boolean done = ask("setFavourite", id, wanted);
                if (done == null || !done) {
                    activity.runOnUiThread(() -> {
                        if (id.equals(track)) paint(!wanted);
                        Toast.makeText(activity, "Could not update favourites", Toast.LENGTH_SHORT).show();
                    });
                }
            }).start();
        }

        private void paint(boolean on) {
            liked = on;
            int id = resource(on ? "ic_social_favorite_filled" : "ic_social_favorite", "drawable");
            if (id == 0) return;
            Drawable d = activity.getDrawable(id).mutate();
            d.setTint(PRIMARY);
            heart.setImageDrawable(d);
        }

        /** The statistics patch holds the signed-in connection. Null if it cannot say. */
        private Boolean ask(String method, String id, boolean value) {
            try {
                Class<?> art = Class.forName("app.morphe.extension.qobuzstats.Art");
                if (method.equals("isFavourite")) {
                    return (Boolean) art.getMethod(method, String.class).invoke(null, id);
                }
                return (Boolean) art.getMethod(method, String.class, boolean.class).invoke(null, id, value);
            } catch (Exception e) {
                Log.w("QobuzUi", "favourites unavailable", e);
                return null;
            }
        }
    }

    /** Keeps the mini player up to date while its screen is showing. */
    private final class Follow implements Runnable {
        private final Object player;
        private final View box;
        private final TextView title, artist;
        private final ImageView cover, button;
        private final ProgressBar progress;
        private final Favourite favourite;
        private String shown;
        private Boolean wasPlaying;

        Follow(Object player, View box, TextView title, TextView artist, ImageView cover,
                ImageView button, ProgressBar progress, Favourite favourite) {
            this.favourite = favourite;
            this.player = player;
            this.box = box;
            this.title = title;
            this.artist = artist;
            this.cover = cover;
            this.button = button;
            this.progress = progress;
        }

        @Override public void run() {
            if (activity.isDestroyed()) return;
            try {
                update();
            } catch (Exception e) {
                Log.w("QobuzUi", "mini player", e);
            }
            box.postDelayed(this, 1000);
        }

        private void update() throws Exception {
            Object item = call(player, "N");
            if (item == null) {
                box.setVisibility(View.GONE);
                return;
            }
            Object metadata = member(item, "d");
            Object name = member(metadata, "a");
            if (name == null) return;
            box.setVisibility(View.VISIBLE);
            boolean playing = (Boolean) call(player, "s");
            if (wasPlaying == null || wasPlaying != playing) {
                wasPlaying = playing;
                int id = resource(playing ? "ic_player_pause" : "ic_player_play", "drawable");
                if (id != 0) {
                    Drawable d = activity.getDrawable(id).mutate();
                    d.setTint(PRIMARY);
                    button.setImageDrawable(d);
                }
            }
            long duration = (Long) call(player, "getDuration");
            long position = (Long) call(player, "getCurrentPosition");
            progress.setProgress(duration > 0 ? (int) (position * 1000 / duration) : 0);
            String key = String.valueOf(member(item, "a"));
            if (key.equals(shown)) return;
            shown = key;
            Object extras = member(metadata, "K");
            Object track = extras == null ? null
                    : ((android.os.Bundle) extras).get("com.qobuz.mobile.TRACK_ID");
            favourite.show(track == null ? null : track.toString());
            title.setText(name.toString());
            artist.setText(String.valueOf(member(metadata, "b")));
            cover.setImageDrawable(null);
            android.net.Uri art = (android.net.Uri) member(metadata, "n");
            if (art == null) return;
            new Thread(() -> {
                try (java.io.InputStream in = art.toString().startsWith("http")
                        ? new java.net.URL(art.toString()).openStream()
                        : activity.getContentResolver().openInputStream(art)) {
                    android.graphics.Bitmap picture = android.graphics.BitmapFactory.decodeStream(in);
                    activity.runOnUiThread(() -> {
                        if (key.equals(shown)) cover.setImageBitmap(picture);
                    });
                } catch (Exception e) {
                    Log.w("QobuzUi", "no cover", e);
                }
            }).start();
        }
    }

    /** The round mark at the end of a row: an empty ring, or gold with a tick. */
    private final class Tick extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean on;

        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            float x = b.exactCenterX(), y = b.exactCenterY();
            if (on) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(GOLD);
                canvas.drawCircle(x, y, 11 * dp, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2 * dp);
                paint.setColor(SURFACE);
                canvas.drawLine(x - 5 * dp, y, x - 1.5f * dp, y + 3.5f * dp, paint);
                canvas.drawLine(x - 1.5f * dp, y + 3.5f * dp, x + 5 * dp, y - 3.5f * dp, paint);
            } else {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.5f * dp);
                paint.setColor(0xff6e6e6e);
                canvas.drawCircle(x, y, 10 * dp, paint);
            }
        }

        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] state) {
            boolean checked = false;
            for (int s : state) checked |= s == android.R.attr.state_checked;
            if (checked == on) return false;
            on = checked;
            invalidateSelf();
            return true;
        }

        @Override public int getIntrinsicWidth() { return px(24); }
        @Override public int getIntrinsicHeight() { return px(24); }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** A choice in a list: the name on the left, the mark on the right. */
    private void tickRow(CheckBox box) {
        box.setButtonDrawable((Drawable) null);
        box.setCompoundDrawablesWithIntrinsicBounds(null, null, new Tick(), null);
        box.setTextColor(PRIMARY);
        box.setTypeface(semi);
        box.setTextSize(15);
        box.setBackground(null);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(0, px(6), 0, px(6));
        box.setMinHeight(px(48));
        box.setMinimumHeight(px(48));
    }

    /** A small grey arrow for opening a list, pointing down until opened. */
    public static ImageView chevron(Activity activity) {
        Ui ui = new Ui(activity);
        ImageView arrow = ui.icon("ic_arrow_small_down", SECONDARY);
        int pad = ui.px(10);
        arrow.setPadding(pad, pad, pad, pad);
        ui.styled.put(arrow, true);
        return arrow;
    }

    public static void setChevron(ImageView arrow, boolean open) {
        arrow.setRotation(open ? 180 : 0);
    }

    /** A Settings line with a switch at its end. */
    public static View toggleItem(Activity activity, String iconName, String label, Switch toggle) {
        Ui ui = new Ui(activity);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(ui.px(52));
        row.addView(ui.icon(iconName, PRIMARY), new LinearLayout.LayoutParams(ui.px(22), ui.px(22)));
        TextView t = ui.words(label, 15, PRIMARY, ui.semi);
        t.setPadding(ui.px(16), 0, ui.px(8), 0);
        row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        ui.styled.put(toggle, true);
        ui.qobuzSwitch(toggle);
        row.addView(toggle);
        row.setOnClickListener(v -> toggle.toggle());
        return row;
    }

    /** Chips in a sideways row, white pill for the main action, grey pills for the rest. */
    private void button(Button b) {
        String label = String.valueOf(b.getText());
        b.setAllCaps(false);
        b.setTypeface(semi);
        b.setTextSize(14);
        b.setStateListAnimator(null);
        int height = inRow(b) ? 40 : 44;
        b.setMinHeight(px(height));
        b.setMinimumHeight(px(height));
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
