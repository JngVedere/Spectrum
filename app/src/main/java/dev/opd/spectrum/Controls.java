package dev.opd.spectrum;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Layout;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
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
        row.setOrientation(box.getResources().getBoolean(R.bool.wide)
                ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        row.setBaselineAligned(false); // Hangul and Latin labels have different baselines.
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-1, -2);
        if (box.getChildCount() > 0) place.topMargin = size(box, R.dimen.space_s);
        box.addView(row, place);
        return row;
    }

    static Button button(LinearLayout row, String title, Runnable action) {
        Context c = row.getContext();
        Button b = new Button(c, null, android.R.attr.borderlessButtonStyle);
        b.setText(title);
        b.setAllCaps(false);
        textSize(b, R.dimen.text_body);
        b.setLineBreakWordStyle(android.graphics.text.LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE);
        b.setMinHeight(size(row, R.dimen.size_touch));
        b.setOnClickListener(v -> action.run());
        highlight(b, false);
        boolean horizontal = row.getOrientation() == LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams p = horizontal ? new LinearLayout.LayoutParams(0, -1, 1) // As tall as the one with the most lines.
                : new LinearLayout.LayoutParams(-1, -2);
        // The outer edges line up with the text around them.
        int gap = row.getChildCount() == 0 ? 0 : size(row, R.dimen.space_s);
        if (horizontal) p.setMarginStart(gap);
        else p.topMargin = gap;
        row.addView(b, p);
        return b;
    }

    static Switch toggle(LinearLayout box, CharSequence title, Consumer<Boolean> action) {
        Switch control = new Switch(box.getContext());
        label(control, title);
        textSize(control, R.dimen.text_item);
        control.setLineBreakWordStyle(android.graphics.text.LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE);
        control.setMinHeight(size(box, R.dimen.size_row));
        control.setPadding(0, size(box, R.dimen.space_s), 0, size(box, R.dimen.space_s));
        control.setSwitchPadding(size(box, R.dimen.space_l));
        tapOnly(control);
        control.setOnClickListener(v -> {
            boolean target = control.isChecked();
            control.setChecked(!target); // Moves only once the saved value is read back.
            action.accept(target);
        });
        box.addView(control, -1, -2);
        return control;
    }

    /** Puts a button for what the switch covers between its name and its thumb. */
    static Button choice(Switch control, String title, Runnable action) {
        LinearLayout box = (LinearLayout) control.getParent(), row = new LinearLayout(box.getContext());
        int index = box.indexOfChild(control);
        ViewGroup.LayoutParams place = control.getLayoutParams();
        box.removeView(control);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        TextView name = new TextView(box.getContext());
        name.setText(control.getText());
        name.setTextColor(control.getTextColors());
        textSize(name, R.dimen.text_item);
        name.setLineBreakWordStyle(android.graphics.text.LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE);
        name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); // The switch says it.
        name.setGravity(Gravity.CENTER_VERTICAL);
        name.setMinHeight(size(box, R.dimen.size_row));
        name.setOnClickListener(v -> control.performClick());
        control.setContentDescription(control.getText());
        control.setText(null);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        Button button = button(row, title, action);
        LinearLayout.LayoutParams beside = new LinearLayout.LayoutParams(-2, -2);
        beside.setMarginStart(size(box, R.dimen.space_s));
        button.setLayoutParams(beside);
        LinearLayout.LayoutParams thumb = new LinearLayout.LayoutParams(-2, -2);
        thumb.setMarginStart(size(box, R.dimen.space_l));
        row.addView(control, thumb);
        box.addView(row, index, place);
        return button;
    }

    /** A switch's name. A second line describes it and is smaller. */
    static void label(TextView control, CharSequence text) {
        SpannableString both = new SpannableString(text);
        int name = TextUtils.indexOf(text, '\n');
        if (name >= 0) {
            both.setSpan(new AbsoluteSizeSpan(size(control, R.dimen.text_body)), name + 1, text.length(), 0);
            both.setSpan(new ForegroundColorSpan(control.getContext().getColor(R.color.secondary_text)), name + 1, text.length(), 0);
        }
        control.setText(both);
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
            int left = view instanceof Switch ? view.getPaddingEnd() - view.getCompoundPaddingEnd() - (view.length() == 0 ? size(view, R.dimen.space_s) : 0) : 0;
            ring.setBounds(left, 0, left + size(view, R.dimen.space_l), size(view, R.dimen.space_l));
            ring.setVisible(true, true); // A ProgressBar that is not on screen hides its ring.
            view.setCompoundDrawablePadding(size(view, R.dimen.space_s));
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
        shape.setCornerRadius(size(view, R.dimen.corner_full));
        shape.setColor(ColorStateList.valueOf(color).withAlpha(32));
        view.setBackground(shape);
    }

    /** A row outlined in a colour, on a faint fill of the same colour. */
    static void tint(View view, int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(size(view, R.dimen.corner_inner));
        shape.setColor(ColorStateList.valueOf(color).withAlpha(32));
        shape.setStroke(size(view, R.dimen.stroke), color);
        view.setBackground(new android.graphics.drawable.RippleDrawable(view.getContext().getColorStateList(R.color.ripple), shape, null));
    }

    /** Capsules after the title and its (i), naming the modules the option needs. */
    static void modules(LinearLayout row, String... names) {
        for (String name : names) {
            TextView view = capsule(row);
            view.setText(name);
            pill(view, row.getContext().getColor(R.color.accent));
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-2, -2);
            place.setMarginEnd(size(row, R.dimen.space_xs));
            row.addView(view, place);
        }
    }

    /** One more capsule that opens something; its text and colour come later. The area to tap is larger than what shows. */
    static TextView capsule(LinearLayout row, Runnable open) {
        TextView view = capsule(row);
        FrameLayout hit = new FrameLayout(row.getContext());
        hit.setMinimumWidth(size(row, R.dimen.size_touch));
        hit.addView(view, new FrameLayout.LayoutParams(-2, -2, Gravity.START | Gravity.CENTER_VERTICAL)); // Next to the capsule before it.
        hit.setOnClickListener(v -> open.run());
        row.addView(hit, -2, size(row, R.dimen.size_touch));
        return view;
    }

    private static TextView capsule(LinearLayout row) {
        TextView view = new TextView(row.getContext());
        textSize(view, R.dimen.text_label);
        view.setSingleLine();
        int side = size(row, R.dimen.space_s), edge = size(row, R.dimen.space_xs);
        view.setPadding(side, edge, side, edge);
        return view;
    }

    /** Puts a small (i) right after the title; tapping it shows the details in a bubble. Returns the title's row. */
    static LinearLayout info(TextView title, int details) {
        Context c = title.getContext();
        int color = c.getColor(R.color.secondary_text);
        TextView mark = new TextView(c);
        mark.setText("i");
        mark.setTextSize(TypedValue.COMPLEX_UNIT_PX, size(title, R.dimen.space_m)); // An icon: it stays inside its ring with large text.
        mark.setTextColor(color);
        mark.setTypeface(null, android.graphics.Typeface.BOLD);
        mark.setGravity(Gravity.CENTER);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setStroke(size(title, R.dimen.stroke), color);
        mark.setBackground(ring);
        FrameLayout hit = new FrameLayout(c);
        hit.addView(mark, new FrameLayout.LayoutParams(size(title, R.dimen.size_mark), size(title, R.dimen.size_mark), Gravity.CENTER));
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
        row.addView(hit, size(title, R.dimen.size_touch), size(title, R.dimen.size_touch));
        FrameLayout slot = new FrameLayout(c);
        slot.addView(row, -2, -2);
        parent.addView(slot, index, place);
        return row;
    }

    /** A row for capsules after the title's row from {@link #info}, or under it where both don't fit: a long title would be squeezed. */
    static LinearLayout beside(LinearLayout title) {
        Context c = title.getContext();
        View slot = (View) title.getParent();
        ViewGroup parent = (ViewGroup) slot.getParent();
        int index = parent.indexOfChild(slot);
        ViewGroup.LayoutParams place = slot.getLayoutParams();
        parent.removeView(slot);
        LinearLayout capsules = new LinearLayout(c);
        capsules.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout both = new LinearLayout(c) {
            @Override protected void onMeasure(int width, int height) {
                int any = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
                slot.measure(any, any);
                capsules.measure(any, any);
                boolean fits = slot.getMeasuredWidth() + capsules.getMeasuredWidth() <= MeasureSpec.getSize(width);
                setOrientation(fits ? HORIZONTAL : VERTICAL);
                setGravity(fits ? Gravity.CENTER_VERTICAL : Gravity.START);
                super.onMeasure(width, height);
            }
        };
        both.setBaselineAligned(false);
        both.addView(slot, -2, -2);
        both.addView(capsules, -2, -2);
        parent.addView(both, index, place);
        return capsules;
    }

    /** What the bubble of an (i) shows. */
    static TextView details(Context c, CharSequence details) {
        TextView text = new TextView(c, null, 0, R.style.Copy);
        text.setText(Paragraphs.of(c, details));
        int side = size(text, R.dimen.space_l);
        text.setPadding(side, side, side, side);
        return text;
    }

    /** Stays until the next tap anywhere, which still reaches what it hits. */
    private static void bubble(View anchor, CharSequence details) {
        Context c = anchor.getContext();
        TextView text = details(c, details);
        int side = size(anchor, R.dimen.space_l);
        ScrollView content = new ScrollView(c);
        content.addView(text);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(size(anchor, R.dimen.corner_inner));
        shape.setColor(c.getColor(R.color.surface));
        shape.setStroke(size(anchor, R.dimen.stroke), c.getColor(R.color.rim));
        content.setBackground(shape);
        content.setClipToOutline(true); // PopupWindow does not clip a scrolled text to the bubble.
        content.setAccessibilityPaneTitle(anchor.getContentDescription());

        Rect frame = new Rect();
        anchor.getWindowVisibleDisplayFrame(frame);
        int edge = side, wanted = (int) Math.ceil(Layout.getDesiredWidth(text.getText(), text.getPaint())) + 2 * edge + 1;
        int width = Math.min(wanted, Math.min(size(anchor, R.dimen.popup_max_width), frame.width() - 2 * edge));
        PopupWindow popup = new PopupWindow(content, width, 0, false);
        popup.setOutsideTouchable(true);
        popup.setElevation(size(anchor, R.dimen.elevation));
        content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
        popup.setHeight(Math.min(content.getMeasuredHeight(), popup.getMaxAvailableHeight(anchor) - edge));
        text.setOnClickListener(v -> popup.dismiss());
        int[] at = new int[2];
        anchor.getLocationOnScreen(at);
        int left = Math.max(frame.left + edge, Math.min(at[0], frame.right - edge - width));
        popup.showAsDropDown(anchor, left - at[0], -size(anchor, R.dimen.space_xs));
    }

    /** A size from dimens.xml, never a number of its own. */
    static int size(View view, int dimen) {
        return view.getResources().getDimensionPixelSize(dimen);
    }

    static void textSize(TextView view, int dimen) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, view.getResources().getDimension(dimen));
    }

    static void highlight(Button b, boolean selected) {
        fill(b, selected ? R.color.action_blue : R.color.raised);
        b.setSelected(selected);
    }

    static void fill(Button b, int color) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(size(b, R.dimen.corner_full));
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
