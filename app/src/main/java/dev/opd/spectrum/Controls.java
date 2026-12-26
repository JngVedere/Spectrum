package dev.opd.spectrum;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.function.Consumer;

final class Controls {
    private Controls() {}

    static LinearLayout row(LinearLayout box) {
        LinearLayout row = new LinearLayout(box.getContext());
        row.setOrientation(box.getResources().getConfiguration().screenWidthDp >= 600
                ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        row.setBaselineAligned(false); // Hangul and Latin labels have different baselines.
        box.addView(row, -1, -2);
        return row;
    }

    static Button button(LinearLayout row, String title, Runnable action) {
        Context c = row.getContext();
        Button b = new Button(c, null, android.R.attr.borderlessButtonStyle);
        b.setText(title);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setMinHeight(Math.round(48 * c.getResources().getDisplayMetrics().density));
        b.setOnClickListener(v -> action.run());
        highlight(b, false);
        boolean horizontal = row.getOrientation() == LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams p = horizontal ? new LinearLayout.LayoutParams(0, -2, 1)
                : new LinearLayout.LayoutParams(-1, -2);
        int gap = Math.round(4 * c.getResources().getDisplayMetrics().density);
        p.setMargins(gap, gap, gap, gap);
        row.addView(b, p);
        return b;
    }

    static Switch toggle(LinearLayout box, CharSequence title, Consumer<Boolean> action) {
        float density = box.getResources().getDisplayMetrics().density;
        Switch control = new Switch(box.getContext());
        control.setText(title);
        control.setTextSize(16);
        control.setLineBreakWordStyle(android.graphics.text.LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE);
        control.setMinHeight(Math.round(58 * density));
        control.setSwitchPadding(Math.round(12 * density));
        tapOnly(control);
        control.setOnClickListener(v -> {
            boolean target = control.isChecked();
            control.setChecked(!target); // Moves only once the saved value is read back.
            action.accept(target);
        });
        box.addView(control, -1, -2);
        return control;
    }

    /** A small turning ring at the end of a title or before a switch's thumb, while that one option is saved. */
    static void loading(TextView view, boolean on) {
        Drawable[] now = view.getCompoundDrawablesRelative();
        if (on == (now[2] != null)) return;
        if (on && view instanceof Switch && view.getWidth() == 0) { // Its thumb has no size before the first layout.
            view.post(() -> loading(view, true));
            return;
        }
        Drawable ring = null;
        if (on) {
            ring = new ProgressBar(view.getContext(), null, android.R.attr.progressBarStyleSmall).getIndeterminateDrawable().mutate();
            ring.setTint(view.getContext().getColor(R.color.accent));
            // An end drawable sits under the switch's thumb, so it is drawn that much further left.
            int left = view instanceof Switch ? view.getPaddingEnd() - view.getCompoundPaddingEnd() - (view.length() == 0 ? dp(view, 8) : 0) : 0;
            ring.setBounds(left, 0, left + dp(view, 16), dp(view, 16));
            ring.setVisible(true, true); // A ProgressBar that is not on screen hides its ring.
            view.setCompoundDrawablePadding(dp(view, 8));
        }
        view.setCompoundDrawablesRelative(now[0], now[1], ring, now[3]);
        if (ring instanceof Animatable turning) turning.start();
        view.setStateDescription(on ? view.getContext().getString(R.string.loading) : null);
    }

    /** Dragging the thumb flips a Switch without a click, so treat a drag as a tap. */
    static void tapOnly(Switch control) {
        control.setOnTouchListener((v, event) -> event.getActionMasked() == MotionEvent.ACTION_MOVE);
    }

    /** The text, then a caution in yellow on its own line; 0 means no caution. */
    static CharSequence warn(Context c, CharSequence text, int caution) {
        if (caution == 0) return text;
        SpannableStringBuilder all = new SpannableStringBuilder(text);
        if (all.length() > 0) all.append('\n');
        return all.append("⚠\uFE0E " + c.getString(caution), new ForegroundColorSpan(c.getColor(R.color.warning)), 0);
    }

    /** A coloured text on a rounded, faint fill of the same colour. */
    static void pill(TextView view, int color) {
        view.setTextColor(color);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(view, 16));
        shape.setColor(color & 0xFFFFFF | 0x2E000000);
        view.setBackground(shape);
    }

    /** Capsules after the title and its (i), naming the modules the option needs. */
    static void modules(LinearLayout row, String... names) {
        for (String name : names) {
            TextView view = new TextView(row.getContext());
            view.setText(name);
            view.setTextSize(12);
            view.setSingleLine();
            view.setPadding(dp(row, 10), dp(row, 3), dp(row, 10), dp(row, 3));
            pill(view, row.getContext().getColor(R.color.accent));
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-2, -2);
            place.setMarginEnd(dp(row, 6));
            row.addView(view, place);
        }
    }

    /** Puts a small (i) right after the title; tapping it shows the details in a bubble. Returns the title's row. */
    static LinearLayout info(TextView title, int details) {
        Context c = title.getContext();
        int color = c.getColor(R.color.secondary_text);
        TextView mark = new TextView(c);
        mark.setText("i");
        mark.setTextSize(12);
        mark.setTextColor(color);
        mark.setTypeface(null, android.graphics.Typeface.BOLD);
        mark.setGravity(Gravity.CENTER);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setStroke(dp(title, 1), color);
        mark.setBackground(ring);
        FrameLayout hit = new FrameLayout(c);
        hit.setPadding(dp(title, 10), dp(title, 10), dp(title, 10), dp(title, 10));
        hit.addView(mark, -1, -1);
        hit.setContentDescription(c.getString(R.string.info_label, title.getText()));
        hit.setOnClickListener(v -> bubble(v, c.getText(details)));

        ViewGroup parent = (ViewGroup) title.getParent();
        int index = parent.indexOfChild(title);
        ViewGroup.LayoutParams place = title.getLayoutParams();
        parent.removeView(title);
        // The row is as wide as its text, so the mark stays beside a short title and a long one wraps before it.
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        row.addView(title, new LinearLayout.LayoutParams(-2, -2, 1));
        row.addView(hit, dp(title, 40), dp(title, 40));
        FrameLayout slot = new FrameLayout(c);
        slot.addView(row, -2, -2);
        parent.addView(slot, index, place);
        return row;
    }

    /** Stays until the next tap anywhere, which still reaches what it hits. */
    private static void bubble(View anchor, CharSequence details) {
        Context c = anchor.getContext();
        TextView text = new TextView(c);
        text.setText(details);
        text.setTextSize(14);
        text.setTextColor(c.getColor(R.color.primary_text));
        text.setLineSpacing(dp(anchor, 3), 1);
        text.setLineBreakWordStyle(android.graphics.text.LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE);
        text.setPadding(dp(anchor, 16), dp(anchor, 12), dp(anchor, 16), dp(anchor, 12));
        ScrollView content = new ScrollView(c);
        content.addView(text);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(anchor, 16));
        shape.setColor(c.getColor(R.color.surface));
        shape.setStroke(dp(anchor, 1), c.getColor(R.color.rim));
        content.setBackground(shape);
        content.setAccessibilityPaneTitle(anchor.getContentDescription());

        Rect frame = new Rect();
        anchor.getWindowVisibleDisplayFrame(frame);
        int edge = dp(anchor, 16), wanted = (int) Math.ceil(Layout.getDesiredWidth(details, text.getPaint())) + 2 * edge + 1;
        int width = Math.min(wanted, Math.min(dp(anchor, 520), frame.width() - 2 * edge));
        PopupWindow popup = new PopupWindow(content, width, 0, false);
        popup.setOutsideTouchable(true);
        popup.setElevation(dp(anchor, 8));
        content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
        popup.setHeight(Math.min(content.getMeasuredHeight(), popup.getMaxAvailableHeight(anchor) - edge));
        text.setOnClickListener(v -> popup.dismiss());
        int[] at = new int[2];
        anchor.getLocationOnScreen(at);
        int left = Math.max(frame.left + edge, Math.min(at[0], frame.right - edge - width));
        popup.showAsDropDown(anchor, left - at[0], -dp(anchor, 4));
    }

    private static int dp(View view, int n) {
        return Math.round(n * view.getResources().getDisplayMetrics().density);
    }

    static void highlight(Button b, boolean selected) {
        fill(b, selected ? R.color.action_blue : R.color.raised);
        b.setSelected(selected);
    }

    static void fill(Button b, int color) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(24 * b.getResources().getDisplayMetrics().density);
        bg.setColor(b.getContext().getColor(color));
        b.setTextColor(b.getContext().getColorStateList(R.color.row_ink));
        b.setBackground(new android.graphics.drawable.RippleDrawable(
                b.getContext().getColorStateList(R.color.ripple), bg, null));
    }

    static void enable(View view, boolean enabled) {
        view.setEnabled(enabled);
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) enable(group.getChildAt(i), enabled);
        }
    }
}
