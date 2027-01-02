package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntPredicate;

/** The app's one popup, in the look of its cards: icon and title, then text, a list or a view, then the buttons. */
final class Popup {
    /** {@code symbol} is one of the app's icons and {@code app} a package whose icon is shown; 0 and null show none. */
    /** A row that is {@code off} shows but can't be picked. {@code state} is a capsule at its end in the colour {@code tint}, or null; without it the row itself has the colour. */
    record Row(int symbol, String app, CharSequence title, CharSequence detail, boolean off, String state, int tint) {
        Row(int symbol, String app, CharSequence title, CharSequence detail, boolean off) { this(symbol, app, title, detail, off, null, 0); }
        Row(int symbol, String app, CharSequence title, CharSequence detail) { this(symbol, app, title, detail, false); }
        Row(CharSequence title, CharSequence detail) { this(0, null, title, detail); }

        /** Names the rows below it. How many of them show comes after the name. */
        static Row heading(CharSequence title) { return new Row(-1, null, title, null, true); }
        boolean heading() { return symbol == -1; }
    }

    final Dialog dialog;
    private final Activity activity;
    final View content;
    private final LinearLayout body;
    private final LinearLayout buttons;
    /** The look of the OpdCTS menu, or null for Spectrum's own. */
    private OpdStyle style;
    /** With a list, for its two columns. */
    private boolean wide;
    private boolean searchable;
    private boolean typing;

    Popup(Activity activity, int icon, int color, CharSequence title) {
        this.activity = activity;
        View screen = activity.findViewById(R.id.screen);
        dialog = new Dialog(activity, R.style.SpectrumDialog) {
            // ColorOS says it blurs behind windows but does not, so the app blurs its own screen.
            @Override protected void onStart() { super.onStart(); blur(screen, 1); }
            @Override protected void onStop() { super.onStop(); blur(screen, -1); }
        };
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setTitle(title); // Read aloud when the popup opens.
        content = activity.getLayoutInflater().inflate(R.layout.popup, new FrameLayout(activity), false);
        ImageView image = content.findViewById(R.id.popupIcon);
        image.setImageResource(icon);
        image.setBackgroundTintList(activity.getColorStateList(color));
        ((TextView) content.findViewById(R.id.popupTitle)).setText(title);
        body = content.findViewById(R.id.popupBody);
        buttons = content.findViewById(R.id.popupButtons);
    }

    /** For the OpdCTS menu, in its look. */
    Popup(Activity activity, OpdStyle style, CharSequence title) {
        this(activity, R.drawable.nav_opd, R.color.system_folder, title);
        this.style = style;
        style.popup(content);
        dialog.getWindow().setBackgroundDrawable(new ColorDrawable(0));
    }

    /** A second line under the title. */
    Popup note(CharSequence text) {
        TextView note = content.findViewById(R.id.popupNote);
        note.setText(text);
        note.setVisibility(View.VISIBLE);
        return this;
    }

    /** Sets the text, laid out by {@link Paragraphs}, also while the popup is open. A list after it goes below. */
    Popup message(CharSequence text) {
        return text.length() == 0 ? this : text(Paragraphs.of(activity, text));
    }

    /** Text that keeps its own lines, such as a license. */
    Popup text(CharSequence text) {
        TextView message = body.findViewById(android.R.id.message);
        if (message == null) {
            message = new TextView(activity, null, 0, R.style.Copy);
            message.setId(android.R.id.message);
            if (style != null) style.popupText(message);
            message.setLineBreakWordStyle(android.graphics.text.LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE);
            message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            view(message);
        }
        message.setText(text);
        return this;
    }

    Popup view(View view) {
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(view, -1, -2);
        body.addView(scroll, -1, -2);
        return this;
    }

    /** One line to type in. {@code apply} returns what is wrong with the text, or null to close. */
    Popup field(CharSequence help, String hint, String text, String label, Function<String, String> apply) {
        return field(help, hint, text, label, 0, apply);
    }

    /** The same, with at most {@code maxLength} characters when it is above 0. */
    Popup field(CharSequence help, String hint, String text, String label, int maxLength, Function<String, String> apply) {
        View box = activity.getLayoutInflater().inflate(R.layout.popup_field, body, false);
        if (style != null) style.popupField(box);
        ((TextView) box.findViewById(R.id.fieldHelp)).setText(help);
        EditText field = box.findViewById(R.id.field);
        if (maxLength > 0) field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(maxLength)});
        field.setHint(hint);
        field.setText(text);
        TextView error = box.findViewById(R.id.fieldError);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        return view(box).cancel().button(label, true, () -> {
            String wrong = apply.apply(field.getText().toString());
            error.setText(wrong);
            error.setVisibility(wrong == null ? View.GONE : View.VISIBLE);
            return wrong == null;
        });
    }

    /** A tap picks a row and closes the popup. {@code checked} is the current one, or -1 for a plain list. */
    Popup pick(List<Row> rows, int checked, IntConsumer picked) {
        return list(rows, 0, checked >= 0 ? ListView.CHOICE_MODE_SINGLE : ListView.CHOICE_MODE_NONE, index -> index == checked, index -> {
            dialog.dismiss();
            picked.accept(index);
        });
    }

    /** Rows that only inform. */
    Popup show(List<Row> rows) {
        return list(rows, 0, ListView.CHOICE_MODE_NONE, index -> false, null);
    }

    /** Several rows can be on; {@code on} follows the taps. */
    Popup choose(List<Row> rows, boolean[] on) {
        return choose(rows, on, 0);
    }

    /** Only the first {@code likely} devices at first, the others after a tap below them. With 0 all of them show. */
    Popup choose(List<Row> rows, boolean[] on, int likely) {
        return list(rows, likely, ListView.CHOICE_MODE_MULTIPLE, index -> on[index], index -> on[index] = !on[index]);
    }

    /** Pick one app immediately, or edit the caller's selection until Apply when picked is null. */
    Popup appPicker(List<Row> apps, Set<String> selected, Consumer<String> picked) {
        boolean many = picked == null;
        if (many) note(tr("선택한 앱 %s개", selected.size()));
        return list(apps, 0, many ? ListView.CHOICE_MODE_MULTIPLE : ListView.CHOICE_MODE_SINGLE, index -> selected.contains(apps.get(index).app), index -> {
            String pkg = apps.get(index).app;
            if (many) {
                if (!selected.remove(pkg)) selected.add(pkg);
                note(tr("선택한 앱 %s개", selected.size()));
            } else {
                dialog.dismiss();
                picked.accept(pkg);
            }
        });
    }

    private Popup list(List<Row> rows, int likely, int mode, IntPredicate on, IntConsumer tap) {
        wide = true;
        ListView list = new ListView(activity);
        PopupList lines = new PopupList(activity, style, rows, likely, mode, on, tap, this::fit);
        list.setDivider(new ColorDrawable(0));
        list.setDividerHeight(size(R.dimen.space_s));
        if (style != null) { // Rows on one card instead of a card each.
            list.setBackground(style.round(style.card, 20));
            list.setDividerHeight(0);
        }
        list.setSelector(new ColorDrawable(0));
        list.setVerticalFadingEdgeEnabled(true);
        list.setItemsCanFocus(true);
        list.setAdapter(lines);
        if (mode == ListView.CHOICE_MODE_SINGLE)
            for (int i = 0; i < rows.size(); i++) if (on.test(i)) list.setSelection(lines.line(i));
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-1, -2, 1); // It scrolls, what is above it stays.
        if (lines.searchable()) search(lines, list);
        if (body.getChildCount() > 0) place.topMargin = size(lines.searchable() ? R.dimen.space_m : R.dimen.space_l);
        // Put the scroll thumb in the dialog's padding, clear of the selected cell's border.
        int gutter = size(R.dimen.space_s) + list.getVerticalScrollbarWidth();
        ((ViewGroup) content).setClipToPadding(false);
        ((ViewGroup) content).setClipChildren(false);
        place.setMarginEnd(-gutter);
        list.setPaddingRelative(0, 0, gutter, 0);
        if (style != null) {
            place.setMarginEnd(0);
            list.setPadding(style.dp(8), style.dp(6), style.dp(8), style.dp(6));
        }
        list.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        body.addView(list, place);
        return this;
    }

    private void search(PopupList lines, ListView list) {
        EditText search = (EditText) activity.getLayoutInflater().inflate(R.layout.popup_search, body, false);
        if (style != null) style.popupSearch(search);
        if (body.getChildCount() > 0) ((LinearLayout.LayoutParams) search.getLayoutParams()).topMargin = size(R.dimen.space_l);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) {
                lines.filter(s.toString());
                list.setSelection(0);
            }
        });
        body.addView(search);
        content.setFocusableInTouchMode(true); // Takes the first focus, so the keyboard waits for a tap on the search.
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        searchable = true;
        // Moving a window this tall away from the keyboard isn't enough, so it stays and the list gives way to keep the buttons in reach.
        WindowManager.LayoutParams window = dialog.getWindow().getAttributes();
        window.setFitInsetsTypes(WindowInsets.Type.systemBars());
        dialog.getWindow().setAttributes(window);
        int edge = content.getPaddingBottom();
        dialog.getWindow().getDecorView().setOnApplyWindowInsetsListener((view, insets) -> {
            int covered = insets.getInsets(WindowInsets.Type.ime()).bottom;
            int above = covered * 2 > view.getHeight() ? View.GONE : View.VISIBLE; // Leaves room for a whole row on a pad held sideways.
            ((ViewGroup) content).getChildAt(0).setVisibility(above);
            for (int i = 0; i < body.indexOfChild(search); i++) body.getChildAt(i).setVisibility(above);
            if (typing) buttons.setVisibility(above); // Picking a row is the only answer, and Back closes it.
            content.setPaddingRelative(content.getPaddingStart(), content.getPaddingTop(), content.getPaddingEnd(), covered == 0 ? edge : covered + size(R.dimen.space_m));
            return view.onApplyWindowInsets(insets);
        });
    }

    /** Opens with the search ready to type in. */
    Popup typing() {
        typing = true;
        content.findViewById(R.id.popupSearch).requestFocus();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        return this;
    }

    Popup cancel() {
        return button(activity.getString(android.R.string.cancel), () -> {});
    }

    /** Closes the popup, then runs. The most likely answer comes last, as {@link #primary}. */
    Popup button(CharSequence label, Runnable action) {
        return button(label, false, () -> run(action));
    }

    Popup primary(CharSequence label, Runnable action) {
        return button(label, true, () -> run(action));
    }

    /** Closed first: the action may open the next popup. */
    private boolean run(Runnable action) {
        dialog.dismiss();
        action.run();
        return false;
    }

    /** {@code done} says whether the popup closes. */
    Popup button(CharSequence label, boolean primary, BooleanSupplier done) {
        Button button = Controls.button(buttons, label.toString(), () -> { if (done.getAsBoolean()) dialog.dismiss(); });
        if (style != null) style.button(button, primary ? OpdStyle.ACTION : style.field);
        else Controls.fill(button, primary ? R.color.action_blue : R.color.raised);
        return this;
    }

    /** Back or a tap outside. */
    Popup onCancel(Runnable action) {
        dialog.setOnCancelListener(d -> action.run());
        return this;
    }

    Popup show() {
        dialog.setContentView(content);
        dialog.getWindow().setDimAmount(0.32f);
        fit();
        dialog.show();
        return this;
    }

    private void fit() {
        Rect screen = activity.getWindowManager().getCurrentWindowMetrics().getBounds();
        int limit = size(wide ? R.dimen.list_max_width : R.dimen.popup_max_width);
        int width = Math.min(limit, screen.width() - 2 * size(R.dimen.space_l));
        int tallest = screen.height() * (wide ? 9 : 8) / 10;
        content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(tallest, View.MeasureSpec.AT_MOST));
        // A long list scrolls inside instead of filling the screen. With a search the height stays while the list shrinks.
        dialog.getWindow().setLayout(width, content.getMeasuredHeight() < tallest && !searchable ? WindowManager.LayoutParams.WRAP_CONTENT : content.getMeasuredHeight());
    }

    /** Popups can overlap, so the screen stays blurred until the last one closes. */
    private static void blur(View screen, int change) {
        int open = (screen.getTag(R.id.popupBody) instanceof Integer count ? count : 0) + change;
        screen.setTag(R.id.popupBody, open);
        screen.jumpDrawablesToCurrentState(); // The tapped button's ripple would leave a square in the blur.
        float radius = 18 * screen.getResources().getDisplayMetrics().density;
        screen.setRenderEffect(open > 0 ? RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP) : null);
    }

    private int size(int dimen) {
        return activity.getResources().getDimensionPixelSize(dimen);
    }
}
