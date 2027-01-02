package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.app.Activity;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.text.LineBreakConfig;
import android.text.SpannableStringBuilder;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewAnimationUtils;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowInsetsController;
import android.view.animation.PathInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The look of the OpdCTS app, which its menu keeps inside Spectrum on purpose (DESIGN.md): the sizes and colours are that
 * app's own, from its Glass and SetupActivity, and follow the system's day and night. Nothing else may use them.
 */
final class OpdStyle {
    static final int ACTION = 0xFF2165DF, DANGER = 0xFFBB2923; // White text on both, day and night.
    final Context context;
    final boolean night;
    final int page, card, field, secondary, divider, accent, danger, warning;
    final ColorStateList primary;
    private final Activity activity;
    private final SharedPreferences view;
    /** Descriptions, which the compact view hides. */
    private final List<View> details = new ArrayList<>();
    private final List<Runnable> knobs = new ArrayList<>();
    private Animator reveal;
    private Runnable clearReveal;

    OpdStyle(Activity activity) {
        this.activity = activity;
        context = new ContextThemeWrapper(activity, R.style.OpdGlass);
        view = activity.getSharedPreferences("opd-view", 0);
        night = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        page = night ? 0xFF0B0C0F : 0xFFEFF0F2;
        card = night ? 0xFF1C1D21 : 0xFFFFFFFF;
        field = night ? 0xFF2D2F35 : 0xFFF0F2F5;
        secondary = night ? 0xFFB0B3BD : 0xFF656972;
        divider = night ? 0x1FFFFFFF : 0x130E1727;
        accent = night ? 0xFF85B3FF : 0xFF165DDA;
        danger = night ? 0xFFFF938F : 0xFFBB2923;
        warning = night ? 0xFFFFC36D : 0xFF915000;
        var colors = context.obtainStyledAttributes(new int[]{android.R.attr.textColorPrimaryDisableOnly});
        primary = colors.getColorStateList(0);
        colors.recycle();
    }

    int dp(float size) { return Math.round(size * context.getResources().getDisplayMetrics().density); }

    GradientDrawable round(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    // Everything around the pages.

    /** Changes the window's background, the bar's look and the status bar's icons, not where anything is. */
    void frame(View screen, boolean inside) {
        View bar = activity.findViewById(R.id.navigation);
        screen.setTag(R.id.opdPage, inside ? this : null); // Keeps the wallpaper from coming back meanwhile.
        if (inside) {
            screen.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    night ? new int[]{0xFF111318, page, 0xFF101114} : new int[]{0xFFEBEEF3, page, 0xFFEDEEF1}));
            floating(bar, 32, 6);
        } else {
            screen.setBackgroundResource(R.drawable.drawer_mist);
            WallpaperBackdrop.attach(activity, screen);
            bar.setBackgroundResource(R.drawable.card);
            bar.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
            bar.setElevation(0);
        }
        GradientDrawable line = round(divider, 0);
        line.setSize(1, 1);
        ((LinearLayout) bar).setDividerDrawable(inside ? line : activity.getDrawable(R.drawable.nav_divider));
        ColorStateList ink = inside ? new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{accent, secondary})
                : activity.getColorStateList(R.color.tab_ink);
        for (int id : new int[]{R.id.opdTab, R.id.opdToolsTab, R.id.opdGuardTab, R.id.opdAdvancedTab, R.id.opdExit}) {
            TextView item = activity.findViewById(id);
            item.setTextColor(ink);
            item.setCompoundDrawableTintList(ink);
            if (item.getForeground() != null) item.getForeground().setTintList(ink); // Where the bar shows no names.
            item.setBackground(inside ? well() : activity.getDrawable(R.drawable.tab));
        }
        int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        var controller = activity.getWindow().getInsetsController();
        if (controller != null) controller.setSystemBarsAppearance(inside && !night ? light : 0, light);
    }

    /** Where the reveal circle starts: {@code at} in window coordinates, or the origin's centre when null. */
    static int[] revealCenter(int width, int height, int[] screenAt, int[] originAt, int originWidth, int originHeight, float[] at) {
        int x, y;
        if (at != null && Float.isFinite(at[0]) && Float.isFinite(at[1])) {
            x = Math.round(at[0] - screenAt[0]);
            y = Math.round(at[1] - screenAt[1]);
        } else {
            x = originAt[0] - screenAt[0] + originWidth / 2;
            y = originAt[1] - screenAt[1] + originHeight / 2;
        }
        return new int[]{Math.max(0, Math.min(width, x)), Math.max(0, Math.min(height, y))};
    }

    /**
     * Freezes the current screen behind {@code screen} and returns a starter that expands the new
     * screen in a circle from {@code origin}, or from {@code at} when it is not null. Returns null when the view is not ready to animate.
     */
    Runnable prepareReveal(View screen, View origin, float[] at) {
        cancelReveal();
        if (!ValueAnimator.areAnimatorsEnabled() || !screen.isAttachedToWindow() || !screen.isLaidOut()) return null;
        if (!(screen.getParent() instanceof ViewGroup parent)) return null;
        int w = screen.getWidth(), h = screen.getHeight();
        if (w <= 0 || h <= 0) return null;
        View anchor = origin != null && origin.getVisibility() == View.VISIBLE && origin.getWidth() > 0
                ? origin : activity.findViewById(R.id.navigation);
        int[] sLoc = new int[2], aLoc = new int[2];
        screen.getLocationInWindow(sLoc);
        anchor.getLocationInWindow(aLoc);
        int[] center = revealCenter(w, h, sLoc, aLoc, anchor.getWidth(), anchor.getHeight(), at);
        int cx = center[0], cy = center[1];
        Bitmap snapshot = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        screen.draw(new Canvas(snapshot));
        ImageView backdrop = new ImageView(activity);
        backdrop.setScaleType(ImageView.ScaleType.MATRIX);
        backdrop.setImageBitmap(snapshot);
        parent.addView(backdrop, Math.max(0, parent.indexOfChild(screen)), new ViewGroup.LayoutParams(w, h));
        clearReveal = () -> {
            clearReveal = null;
            reveal = null;
            parent.removeView(backdrop);
            backdrop.setImageDrawable(null);
            snapshot.recycle();
        };
        float radius = (float) Math.hypot(Math.max(cx, w - cx), Math.max(cy, h - cy));
        return () -> {
            if (clearReveal == null || !screen.isAttachedToWindow()) {
                cancelReveal();
                return;
            }
            try {
                Animator anim = ViewAnimationUtils.createCircularReveal(screen, cx, cy, 0f, radius);
                anim.setDuration(420L);
                anim.setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f));
                anim.addListener(new AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(Animator animation) { finishReveal(); }
                    @Override public void onAnimationCancel(Animator animation) { finishReveal(); }
                });
                reveal = anim;
                anim.start();
            } catch (RuntimeException unavailable) {
                cancelReveal();
            }
        };
    }

    private void finishReveal() {
        Runnable clear = clearReveal;
        if (clear != null) clear.run();
    }

    void cancelReveal() {
        Animator running = reveal;
        if (running != null) {
            reveal = null;
            running.cancel();
        }
        finishReveal();
    }

    private void floating(View view, int radius, int elevation) {
        GradientDrawable surface = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                night ? new int[]{0xFA3C414B, 0xF12A2E36, 0xFA242730} : new int[]{0xFCFFFFFF, 0xF1F9FBFF, 0xFAEDF1F8});
        surface.setCornerRadius(dp(radius));
        surface.setStroke(Math.max(1, dp(.7f)), night ? 0x42FFFFFF : 0xFFFFFFFF);
        view.setBackground(surface);
        view.setOutlineProvider(new ViewOutlineProvider() { // A translucent shape casts no shadow on ColorOS.
            @Override public void getOutline(View on, Outline outline) {
                outline.setRoundRect(0, 0, on.getWidth(), on.getHeight(), dp(radius));
                outline.setAlpha(.8f);
            }
        });
        view.setElevation(dp(elevation));
        view.setOutlineAmbientShadowColor(0xFF273854);
        view.setOutlineSpotShadowColor(0xFF344665);
    }

    /** The open tab looks pressed into the bar. */
    private Drawable well() {
        GradientDrawable shade = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{night ? 0x44000000 : 0x1524539A, 0x00000000, 0x33FFFFFF});
        shade.setCornerRadius(dp(24));
        StateListDrawable tab = new StateListDrawable();
        tab.addState(new int[]{android.R.attr.state_checked}, new LayerDrawable(new Drawable[]{round(night ? 0xFF243D63 : 0xFFDDEBFF, 24), shade}));
        tab.addState(new int[]{android.R.attr.state_focused}, round(field, 24));
        return tab;
    }

    // Parts of a page.

    TextView text(CharSequence text, int size, int color) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setLineBreakWordStyle(LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE);
        return view;
    }

    private TextView title(CharSequence text) {
        TextView view = text(text, 16, 0);
        view.setTextColor(primary);
        return view;
    }

    private static Typeface medium() { return Typeface.create("sans-serif-medium", Typeface.NORMAL); }

    private LinearLayout column() {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    private LinearLayout line(LinearLayout parent) {
        LinearLayout line = new LinearLayout(context);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setMinimumHeight(dp(52));
        parent.addView(line, -1, -2);
        return line;
    }

    boolean compact() { return view.getBoolean("compact", true); }

    /** Shown in the detailed view only. */
    <T extends View> T detail(T view) {
        details.add(view);
        view.setVisibility(compact() ? View.GONE : View.VISIBLE);
        return view;
    }

    /** The page's name and the switch between the compact and the detailed view. {@code changed} runs after a tap on it. */
    void heading(LinearLayout parent, String name, Runnable changed) {
        LinearLayout header = new LinearLayout(context);
        header.setPadding(dp(4), dp(1), 0, 0); // With the 5 dp the switch's touch area adds above it, the original's 6.
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(name, 28, night ? 0xFFF2F2F2 : 0xFF1C1C1E);
        title.setPadding(0, dp(4), dp(8), dp(4));
        title.setTypeface(null, Typeface.BOLD);
        title.setAccessibilityHeading(true);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));

        FrameLayout touch = new FrameLayout(context), track = new FrameLayout(context);
        touch.setClipToPadding(false);
        floating(track, 20, 2);
        track.setPadding(dp(4), dp(4), dp(4), dp(4));
        TextView knob = text("", 12, Color.WHITE);
        knob.setTypeface(null, Typeface.BOLD);
        knob.setGravity(Gravity.CENTER);
        knob.setMaxLines(1);
        knob.setAutoSizeTextTypeUniformWithConfiguration(10, 13, 1, TypedValue.COMPLEX_UNIT_SP);
        track.addView(knob, dp(72), dp(30));
        touch.addView(track, new FrameLayout.LayoutParams(-1, dp(38), Gravity.CENTER));
        knobs.add(() -> {
            boolean compact = compact();
            knob.setText(compact ? "Compact" : "Detail");
            knob.setTextColor(compact ? accent : Color.WHITE);
            knob.setBackground(round(!compact ? ACTION : night ? 0xFF233B61 : 0xFFDDEBFF, 16));
            ((FrameLayout.LayoutParams) knob.getLayoutParams()).gravity = (compact ? Gravity.START : Gravity.END) | Gravity.CENTER_VERTICAL;
            knob.requestLayout();
            touch.setContentDescription(compact ? tr("간단히 보기 켜짐, 눌러서 설명 모두 보기") : tr("설명 모두 보기 켜짐, 눌러서 간단히 보기"));
        });
        knobs.get(knobs.size() - 1).run();
        touch.setOnClickListener(v -> {
            view.edit().putBoolean("compact", !compact()).apply();
            for (View detail : details) detail.setVisibility(compact() ? View.GONE : View.VISIBLE);
            knobs.forEach(Runnable::run);
            changed.run();
        });
        header.addView(touch, dp(108), dp(48));
        parent.addView(header, -1, -2);
    }

    /** A card under its name. The option search reads the name by its id and lists what the card holds. */
    LinearLayout section(LinearLayout parent, String name) {
        LinearLayout box = column(), card = column();
        TextView label = text(name, 14, secondary);
        label.setId(R.id.toolTitle);
        label.setTypeface(medium());
        label.setPadding(dp(16), dp(22), dp(16), dp(8));
        label.setAccessibilityHeading(true);
        box.addView(label, -1, -2);
        card.setBackground(round(this.card, 20));
        card.setPadding(dp(16), dp(3), dp(16), dp(5));
        card.setClipToPadding(false);
        box.addView(card, -1, -2);
        parent.addView(box, -1, -2);
        return card;
    }

    /** A note on a card, visible in both views unless {@code compactHidden}. */
    TextView note(LinearLayout parent, CharSequence note, boolean compactHidden) {
        TextView view = text(note, 14, secondary);
        view.setPadding(0, dp(6), 0, dp(10));
        if (compactHidden) detail(view);
        parent.addView(view, -1, -2);
        return view;
    }

    /** An app icon and its name, with a line below that stays visible in the compact view. */
    LinearLayout appRow(LinearLayout parent, int icon, String name, String below) {
        return appRow(parent, icon, 44, false, name, below, null);
    }

    /** A quick settings tile row: small tinted icon, name, description and Add pill. */
    LinearLayout tileRow(LinearLayout parent, int icon, String name, String below, Runnable action) {
        return appRow(parent, icon, 28, true, name, below, line -> {
            TextView add = pill(line, tr("바로 추가"), action);
            add.setContentDescription(name + " " + tr("바로 추가"));
        });
    }

    /** A row with a name and a line below, without an icon or button. */
    LinearLayout textRow(LinearLayout parent, String name, String below) {
        return appRow(parent, 0, 0, false, name, below, null);
    }

    private LinearLayout appRow(LinearLayout parent, int icon, int size, boolean tint, String name, String below, Consumer<LinearLayout> trailing) {
        LinearLayout box = option(parent), line = new LinearLayout(context);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setMinimumHeight(dp(52));
        if (icon != 0) {
            ImageView mark = new ImageView(context);
            mark.setImageResource(icon);
            if (tint) mark.setColorFilter(accent);
            mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            line.addView(mark, dp(size), dp(size));
        }
        LinearLayout labels = column();
        labels.setPadding(dp(icon == 0 ? 0 : 12), 0, dp(trailing == null ? 0 : 10), 0);
        labels.addView(title(name));
        labels.addView(text(below, 14, secondary));
        line.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        if (trailing != null) trailing.accept(line);
        box.addView(line, -1, -2);
        return box;
    }

    /** A small heading above a group inside a card. */
    TextView subHeading(LinearLayout parent, String text) {
        TextView view = text(text, 14, secondary);
        view.setTypeface(medium());
        view.setPadding(0, dp(16), 0, dp(8));
        view.setAccessibilityHeading(true);
        parent.addView(view, -1, -2);
        return view;
    }

    /** Room for one more option, with a line above it unless it is the first. */
    LinearLayout option(LinearLayout parent) {
        divider(parent);
        LinearLayout box = column();
        box.setPadding(0, dp(5), 0, dp(5));
        parent.addView(box, -1, -2);
        return box;
    }

    private void divider(LinearLayout parent) {
        if (parent.getChildCount() == 0) return;
        View line = new View(context);
        line.setBackgroundColor(divider);
        parent.addView(line, -1, Math.max(1, dp(1) / 2));
    }

    /** Reports the wanted state and moves only once {@link Switch#setChecked} says it holds. */
    Switch toggle(LinearLayout parent, String name, Consumer<Boolean> action) {
        Switch control = new Switch(context);
        control.setTextSize(16);
        control.setLineBreakWordStyle(LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE);
        control.setMinHeight(dp(52));
        label(control, name, null, 0);
        Controls.tapOnly(control);
        control.setOnClickListener(v -> {
            boolean target = control.isChecked();
            control.setChecked(!target);
            action.accept(target);
        });
        parent.addView(control, -1, -2);
        return control;
    }

    /** A switch's name and, in gray below it, what describes it. */
    void label(Switch control, String name, String below, int size) {
        SpannableStringBuilder text = new SpannableStringBuilder(name);
        if (below != null) {
            text.append('\n').append(below);
            float px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, context.getResources().getDisplayMetrics());
            text.setSpan(new AbsoluteSizeSpan(Math.round(px)), name.length() + 1, text.length(), 0);
            text.setSpan(new ForegroundColorSpan(secondary), name.length() + 1, text.length(), 0);
        }
        control.setText(text);
    }

    /** Opens something. {@code below} may be null. */
    LinearLayout action(LinearLayout parent, String name, String below, Runnable action) {
        LinearLayout box = option(parent), line = line(box), labels = column();
        TextView title = title(name);
        title.setId(R.id.rowTitle);
        labels.addView(title);
        if (below != null) labels.addView(text(below, 13, secondary));
        line.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        line.addView(text("›", 22, secondary));
        tappable(box, action);
        box.setContentDescription(below == null ? name : name + "\n" + below);
        return box;
    }

    private void tappable(View line, Runnable action) {
        TypedValue ripple = new TypedValue();
        context.getTheme().resolveAttribute(android.R.attr.colorControlHighlight, ripple, true);
        line.setBackground(new RippleDrawable(ripple.resourceId != 0 ? context.getColorStateList(ripple.resourceId) : ColorStateList.valueOf(ripple.data),
                null, round(Color.WHITE, 16)));
        line.setOnClickListener(v -> action.run());
    }

    /** Values to choose from, side by side. The returned list has one chip each, for {@link #choose}. */
    List<TextView> choices(LinearLayout parent, String name, TextView below, List<String> values, Consumer<Integer> picked) {
        LinearLayout box = option(parent), row = new LinearLayout(context);
        box.setContentDescription(name);
        box.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); // Only the option search reads the box.
        TextView title = title(name);
        title.setPadding(0, dp(5), 0, 0);
        box.addView(title);
        below.setPadding(0, dp(3), 0, dp(4));
        box.addView(below);
        row.setBaselineAligned(false); // Chips of one and two lines are equally tall.
        row.setPadding(0, dp(8), 0, dp(4));
        List<TextView> chips = new ArrayList<>();
        for (int i = 0; i < values.size(); i++) {
            int index = i;
            TextView chip = title(values.get(i));
            chip.setTextSize(13);
            chip.setGravity(Gravity.CENTER);
            chip.setMinHeight(dp(48));
            chip.setPadding(dp(6), dp(9), dp(6), dp(9));
            chip.setContentDescription(name + " " + values.get(i));
            chip.setTag(parent.getTag() == null ? field : card); // A fold already has the field color.
            chip.setOnClickListener(v -> picked.accept(index));
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(0, -1, 1);
            if (i < values.size() - 1) place.setMarginEnd(dp(6));
            row.addView(chip, place);
            chips.add(chip);
        }
        box.addView(row, -1, -2);
        choose(chips, -1);
        return chips;
    }

    void choose(List<TextView> chips, int chosen) {
        for (int i = 0; i < chips.size(); i++) {
            TextView chip = chips.get(i);
            boolean on = i == chosen;
            chip.setBackground(round(on ? ACTION : (int) chip.getTag(), 18));
            chip.setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
            if (on) chip.setTextColor(Color.WHITE); else chip.setTextColor(primary);
            chip.setSelected(on);
        }
    }

    /** A line that opens a box of options below it. Returns the box. */
    LinearLayout fold(LinearLayout parent, String name, String below, boolean bold) {
        divider(parent);
        LinearLayout line = line(parent), labels = column(), box = column();
        labels.setPadding(0, dp(10), dp(8), dp(10));
        TextView title = title(name);
        if (bold) title.setTypeface(null, Typeface.BOLD);
        labels.addView(title);
        TextView hint = text(below, 14, secondary);
        hint.setPadding(0, dp(3), 0, 0);
        labels.addView(detail(hint));
        line.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        TextView arrow = text("›", 22, secondary);
        arrow.setGravity(Gravity.CENTER);
        arrow.setMinWidth(dp(28));
        arrow.setMinHeight(dp(28));
        arrow.setRotation(90);
        line.addView(arrow, -2, -2);
        box.setBackground(round(field, 16));
        box.setPadding(dp(12), dp(6), dp(12), dp(6));
        box.setVisibility(View.GONE);
        box.setTag(line); // For open().
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-1, -2);
        place.bottomMargin = dp(10);
        parent.addView(box, place);
        line.setStateDescription(tr("접힘"));
        tappable(line, () -> {
            boolean open = box.getVisibility() != View.VISIBLE;
            box.setVisibility(open ? View.VISIBLE : View.GONE);
            arrow.setRotation(open ? 270 : 90);
            line.setStateDescription(open ? tr("펼쳐짐") : tr("접힘"));
        });
        return box;
    }

    /** Opens the fold the option is in, if it is in a closed one. */
    static void open(View option) {
        for (var at = option.getParent(); at instanceof View box; at = box.getParent())
            if (box.getVisibility() == View.GONE && box.getTag() instanceof View line) line.performClick();
    }

    /** Small and tinted. The touch area is taller than what shows. */
    TextView pill(LinearLayout line, String name, Runnable action) {
        TextView pill = text(name, 14, accent);
        pill.setGravity(Gravity.CENTER);
        pill.setMinHeight(dp(48));
        pill.setMinWidth(dp(48));
        int faint = accent & 0xFFFFFF;
        pill.setBackground(new InsetDrawable(new RippleDrawable(ColorStateList.valueOf(faint | 0x40000000), round(faint | 0x26000000, 16), null), 0, dp(8), 0, dp(8)));
        pill.setPadding(dp(14), 0, dp(14), 0); // After the background, which brings its own.
        pill.setOnClickListener(v -> action.run());
        line.addView(pill);
        return pill;
    }

    /** An icon, a name and a badge with the state. */
    final class Status {
        final LinearLayout line;
        private final TextView detail = text("", 13, secondary), badge = text("", 13, secondary);
        private final String about;

        Status(LinearLayout parent, int icon, String name, String about, Runnable action) {
            this.about = about;
            line = line(parent);
            line.setPadding(0, dp(11), 0, dp(11));
            ImageView mark = new ImageView(context);
            mark.setImageResource(icon);
            mark.setColorFilter(accent);
            mark.setBackground(round(night ? 0xFF203451 : 0xFFEAF2FF, 18));
            mark.setPadding(dp(7), dp(7), dp(7), dp(7));
            line.addView(mark, dp(34), dp(34));
            LinearLayout labels = column();
            labels.setPadding(dp(12), 0, dp(10), 0);
            labels.addView(title(name));
            detail.setPadding(0, dp(2), 0, 0);
            labels.addView(detail);
            line.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
            badge.setTypeface(medium());
            badge.setPadding(dp(11), dp(4), dp(11), dp(4));
            line.addView(badge);
            tappable(line, action);
        }

        void set(boolean good, String state, String problem) {
            badge.setText(state);
            badge.setTextColor(!good ? danger : night ? 0xFF76E5AE : 0xFF087047);
            badge.setBackground(round(good ? night ? 0xFF173E35 : 0xFFE1F6EC : night ? 0xFF512725 : 0xFFFFEBE9, 15));
            detail.setText(good ? about : problem);
            detail.setVisibility(good && compact() ? View.GONE : View.VISIBLE);
        }
    }

    /** What was changed, a button for it, and a note. Returns the button. */
    TextView restoreRow(LinearLayout parent, String name, String note, Runnable action) {
        divider(parent);
        LinearLayout line = line(parent);
        line.addView(title(name), new LinearLayout.LayoutParams(0, -2, 1));
        TextView pill = pill(line, "", action), guide = text(note, 14, secondary);
        guide.setPadding(0, 0, 0, dp(9));
        parent.addView(detail(guide));
        return pill;
    }

    TextView warning(LinearLayout parent, String text) {
        TextView view = text(text, 13, danger);
        view.setPadding(0, dp(8), 0, dp(4));
        parent.addView(view);
        return view;
    }

    // Popups, see Popup.

    /** The switches of a popup, in a card of their own. */
    LinearLayout dialogCard(LinearLayout parent) {
        LinearLayout box = column();
        box.setBackground(round(card, 18));
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        parent.addView(box, -1, -2);
        return box;
    }

    LinearLayout dialogLine(LinearLayout parent) { return line(parent); }

    void button(TextView button, int color) {
        button.setTextSize(14);
        button.setTypeface(null, Typeface.BOLD);
        button.setPadding(dp(12), dp(12), dp(12), dp(12));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22808080), round(color, 24), null));
        if (color == field) button.setTextColor(primary); else button.setTextColor(Color.WHITE);
    }

    void popup(View content) {
        content.setBackground(round(page, 26));
        content.setPadding(dp(16), dp(18), dp(16), dp(16));
        content.findViewById(R.id.popupIcon).setVisibility(View.GONE);
        TextView title = plain(content.findViewById(R.id.popupTitle), 18), note = plain(content.findViewById(R.id.popupNote), 12);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(primary);
        note.setTextColor(secondary);
        for (int id : new int[]{R.id.popupBody, R.id.popupButtons}) ((LinearLayout.LayoutParams) content.findViewById(id).getLayoutParams()).topMargin = dp(12);
    }

    /** Without the shadow Spectrum's texts have. */
    private static TextView plain(TextView view, int size) {
        view.setTextSize(size);
        view.setShadowLayer(0, 0, 0, 0);
        return view;
    }

    void popupText(TextView text) { plain(text, 14).setTextColor(primary); }

    void popupField(View box) {
        TextView help = box.findViewById(R.id.fieldHelp);
        plain(help, 14).setTextColor(secondary);
        EditText field = box.findViewById(R.id.field);
        plain(field, 16).setTextColor(primary);
        field.setHintTextColor(secondary);
        field.setBackground(round(card, 18));
        field.setPadding(dp(14), dp(12), dp(14), dp(12));
        field.setMinHeight(dp(52));
        TextView error = box.findViewById(R.id.fieldError);
        plain(error, 14).setTextColor(danger);
        error.setPadding(0, dp(6), 0, 0);
    }

    void popupSearch(TextView search) {
        plain(search, 16).setTextColor(primary);
        search.setHintTextColor(secondary);
        search.setBackground(round(card, 28));
        search.setPadding(dp(16), dp(10), dp(16), dp(10));
        Drawable glass = context.getDrawable(R.drawable.search).mutate();
        glass.setTint(secondary);
        glass.setBounds(0, 0, dp(24), dp(24));
        search.setCompoundDrawablesRelative(glass, null, null, null);
        search.setCompoundDrawablePadding(dp(10));
    }

    void popupHeading(TextView heading) {
        heading.setTextSize(14);
        heading.setTypeface(medium());
        heading.setTextColor(secondary);
        heading.setPadding(dp(12), dp(14), dp(12), dp(6));
    }

    void popupRow(PopupRow row) {
        TypedValue ripple = new TypedValue();
        context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
        row.setBackground(context.getDrawable(ripple.resourceId));
        row.setPadding(dp(12), dp(6), dp(12), dp(6));
        plain(row.findViewById(R.id.rowTitle), 16).setTextColor(primary);
        plain(row.findViewById(R.id.rowDetail), 13).setTextColor(secondary);
    }
}
