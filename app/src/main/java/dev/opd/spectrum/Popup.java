package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.app.Activity;
import android.app.Dialog;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;

/** The app's one popup, in the look of its cards: icon and title, then text, a list or a view, then the buttons. */
final class Popup {
    /** {@code symbol} is one of the app's icons and {@code app} a package whose icon is shown; 0 and null show none. */
    /** A row that is {@code off} shows but can't be picked. {@code state} is a capsule at its end, or null. */
    record Row(int symbol, String app, CharSequence title, CharSequence detail, boolean off, String state, int tint) {
        Row(int symbol, String app, CharSequence title, CharSequence detail, boolean off) { this(symbol, app, title, detail, off, null, 0); }
        Row(int symbol, String app, CharSequence title, CharSequence detail) { this(symbol, app, title, detail, false); }
        Row(CharSequence title, CharSequence detail) { this(0, null, title, detail); }

        /** Names the rows below it. */
        static Row heading(CharSequence title) { return new Row(-1, null, title, null, true); }
        boolean heading() { return symbol == -1; }
    }

    final Dialog dialog;
    private final Activity activity;
    final View content;
    private final LinearLayout body;
    private final LinearLayout buttons;
    private boolean appPicker;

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
        View box = activity.getLayoutInflater().inflate(R.layout.popup_field, body, false);
        ((TextView) box.findViewById(R.id.fieldHelp)).setText(help);
        EditText field = box.findViewById(R.id.field);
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
        ListView list = list(rows, checked >= 0 ? ListView.CHOICE_MODE_SINGLE : ListView.CHOICE_MODE_NONE);
        if (checked >= 0) {
            list.setItemChecked(checked, true);
            list.setSelection(checked);
        }
        list.setOnItemClickListener((parent, row, index, id) -> {
            dialog.dismiss();
            picked.accept(index);
        });
        return this;
    }

    /** Rows that only inform. */
    Popup show(List<Row> rows) {
        list(rows, ListView.CHOICE_MODE_NONE);
        return this;
    }

    /** Several rows can be on; {@code on} follows the taps. */
    Popup choose(List<Row> rows, boolean[] on) {
        return choose(rows, on, 0);
    }

    /** Only the first {@code likely} devices at first, the others after a tap below them. With 0 all of them show. */
    Popup choose(List<Row> rows, boolean[] on, int likely) {
        int shown = likely == 0 ? rows.size() : likely;
        List<Row> visible = new ArrayList<>(rows.subList(0, shown));
        ListView list = list(visible, ListView.CHOICE_MODE_MULTIPLE);
        if (shown < rows.size()) {
            LinearLayout footer = new LinearLayout(activity);
            Button expand = Controls.button(footer, tr("다른 기기 %s개 보기", rows.size() - shown), () -> {
                visible.addAll(rows.subList(shown, rows.size()));
                list.removeFooterView(footer);
                fit();
            });
            Controls.fill(expand, android.R.color.transparent);
            expand.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.expand, 0);
            expand.setCompoundDrawablePadding(size(R.dimen.space_xs));
            ((LinearLayout.LayoutParams) expand.getLayoutParams()).width = LinearLayout.LayoutParams.WRAP_CONTENT;
            ((LinearLayout.LayoutParams) expand.getLayoutParams()).weight = 0;
            footer.setGravity(Gravity.CENTER);
            list.addFooterView(footer, null, false);
        }
        for (int i = 0; i < on.length; i++) list.setItemChecked(i, on[i]);
        list.setOnItemClickListener((parent, row, index, id) -> on[index] = list.isItemChecked(index));
        return this;
    }

    /** Pick one app immediately, or edit the caller's selection until Apply when picked is null. */
    Popup appPicker(List<Row> apps, Set<String> selected, Consumer<String> picked) {
        appPicker = true;
        boolean many = picked == null;
        if (many) note(tr("선택한 앱 %s개", selected.size()));
        int columns = activity.getResources().getBoolean(R.bool.wide) ? 2 : 1;
        BaseAdapter cells = adapter(apps, many ? ListView.CHOICE_MODE_MULTIPLE : ListView.CHOICE_MODE_SINGLE);
        // A row grows to fit its longer app name, including at large font scales.
        ListView list = list(new BaseAdapter() {
            @Override public int getCount() { return (apps.size() + columns - 1) / columns; }
            @Override public Object getItem(int index) { return apps.get(index * columns); }
            @Override public long getItemId(int index) { return index; }

            @Override public View getView(int index, View old, ViewGroup parent) {
                LinearLayout row = old == null ? new LinearLayout(activity) : (LinearLayout) old;
                if (old == null) {
                    row.setBaselineAligned(false);
                    for (int i = 0; i < columns; i++) {
                        LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, -1, 1);
                        if (i > 0) cell.setMarginStart(size(R.dimen.space_s));
                        View app = activity.getLayoutInflater().inflate(R.layout.popup_row, row, false);
                        app.setMinimumHeight(size(R.dimen.size_row_tall));
                        app.setFocusable(true);
                        row.addView(app, cell);
                    }
                }
                for (int i = 0; i < columns; i++) {
                    int at = index * columns + i;
                    View cell = row.getChildAt(i);
                    if (at >= apps.size()) {
                        cell.setVisibility(View.INVISIBLE); // Keep the column, not the recycled name's height.
                        ((TextView) cell.findViewById(R.id.rowTitle)).setText(null);
                        continue;
                    }
                    cell.setVisibility(View.VISIBLE);
                    cells.getView(at, cell, row);
                    String pkg = apps.get(at).app;
                    cell.setActivated(selected.contains(pkg));
                    cell.setOnClickListener(v -> {
                        if (many) {
                            boolean added = selected.add(pkg);
                            if (!added) selected.remove(pkg);
                            v.setActivated(added);
                            note(tr("선택한 앱 %s개", selected.size()));
                        } else {
                            dialog.dismiss();
                            picked.accept(pkg);
                        }
                    });
                }
                return row;
            }
        }, ListView.CHOICE_MODE_NONE);
        list.setItemsCanFocus(true);
        return this;
    }

    private ListView list(List<Row> rows, int mode) {
        return list(adapter(rows, mode), mode);
    }

    private BaseAdapter adapter(List<Row> rows, int mode) {
        Map<String, Drawable> icons = new HashMap<>();
        return new BaseAdapter() {
            @Override public int getCount() { return rows.size(); }
            @Override public Row getItem(int index) { return rows.get(index); }
            @Override public long getItemId(int index) { return index; }
            @Override public boolean areAllItemsEnabled() { return false; }
            @Override public boolean isEnabled(int index) { return !getItem(index).off; }

            @Override public int getViewTypeCount() { return 2; }
            @Override public int getItemViewType(int index) { return getItem(index).heading() ? 1 : 0; }

            @Override public View getView(int index, View old, ViewGroup parent) {
                if (getItem(index).heading()) {
                    TextView heading = old != null ? (TextView) old : new TextView(activity);
                    heading.setText(getItem(index).title);
                    Controls.textSize(heading, R.dimen.text_body);
                    heading.setTextColor(activity.getColor(R.color.secondary_text));
                    heading.setPaddingRelative(size(R.dimen.space_xs), index == 0 ? 0 : size(R.dimen.space_m), 0, 0);
                    heading.setAccessibilityHeading(true);
                    return heading;
                }
                PopupRow view = (PopupRow) (old != null ? old : activity.getLayoutInflater().inflate(R.layout.popup_row, parent, false));
                Row row = getItem(index);
                view.choice = mode != ListView.CHOICE_MODE_NONE;
                view.many = mode == ListView.CHOICE_MODE_MULTIPLE;
                ImageView icon = view.findViewById(R.id.rowIcon), mark = view.findViewById(R.id.rowMark);
                icon.setVisibility(row.symbol == 0 && row.app == null ? View.GONE : View.VISIBLE);
                int inset = row.app == null ? size(R.dimen.space_xs) : 0; // An app's icon has its own margin.
                icon.setPadding(inset, inset, inset, inset);
                if (row.app != null) icon.setImageDrawable(icons.computeIfAbsent(row.app, this::icon));
                else if (row.symbol != 0) icon.setImageResource(row.symbol);
                ((TextView) view.findViewById(R.id.rowTitle)).setText(row.title);
                TextView detail = view.findViewById(R.id.rowDetail);
                detail.setText(row.detail);
                detail.setVisibility(row.detail == null ? View.GONE : View.VISIBLE);
                TextView state = view.findViewById(R.id.rowState);
                state.setText(row.state);
                state.setVisibility(row.state == null ? View.GONE : View.VISIBLE);
                if (row.state != null) Controls.pill(state, activity.getColor(row.tint));
                mark.setVisibility(view.choice ? View.VISIBLE : View.GONE);
                mark.setImageResource(view.many ? R.drawable.popup_check : R.drawable.popup_radio);
                view.setEnabled(!row.off);
                view.setAlpha(row.off ? 0.5f : 1);
                if (row.off) mark.setVisibility(View.INVISIBLE);
                return view;
            }

            private Drawable icon(String pkg) {
                PackageManager pm = activity.getPackageManager();
                try { return pm.getApplicationIcon(pkg); }
                catch (PackageManager.NameNotFoundException removed) { return pm.getDefaultActivityIcon(); }
            }
        };
    }

    private ListView list(BaseAdapter adapter, int mode) {
        ListView list = new ListView(activity);
        list.setDivider(new ColorDrawable(0));
        list.setDividerHeight(size(R.dimen.space_s));
        list.setSelector(new ColorDrawable(0));
        list.setVerticalFadingEdgeEnabled(true);
        list.setAdapter(adapter);
        list.setChoiceMode(mode);
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-1, -2, 1); // It scrolls, a text above it stays.
        if (body.getChildCount() > 0) place.topMargin = size(R.dimen.space_l);
        // Put the scroll thumb in the dialog's padding, clear of the selected cell's border.
        int gutter = size(R.dimen.space_s) + list.getVerticalScrollbarWidth();
        ((ViewGroup) content).setClipToPadding(false);
        ((ViewGroup) content).setClipChildren(false);
        place.setMarginEnd(-gutter);
        list.setPaddingRelative(0, 0, gutter, 0);
        list.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        body.addView(list, place);
        return list;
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

    private Popup button(CharSequence label, boolean primary, BooleanSupplier done) {
        Button button = Controls.button(buttons, label.toString(), () -> { if (done.getAsBoolean()) dialog.dismiss(); });
                Controls.fill(button, primary ? R.color.action_blue : R.color.raised);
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
        int limit = size(appPicker ? R.dimen.app_picker_max_width : R.dimen.popup_max_width);
        int width = Math.min(limit, screen.width() - 2 * size(R.dimen.space_l));
        int tallest = screen.height() * (appPicker ? 9 : 8) / 10;
        content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(tallest, View.MeasureSpec.AT_MOST));
        // A long list scrolls inside instead of filling the screen.
        dialog.getWindow().setLayout(width, content.getMeasuredHeight() < tallest ? WindowManager.LayoutParams.WRAP_CONTENT : tallest);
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
