package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;
import java.util.function.IntPredicate;

/** The rows of a popup: two columns where the window is wide, under their headings, narrowed by a search. */
final class PopupList extends BaseAdapter {
    /** Fewer rows than this are seen at a glance and need no search. */
    static final int SEARCH = 7;
    private static final int CELLS = 0, HEADING = 1, MORE = 2;

    /** What the ListView shows as one row: up to {@code columns} rows of the popup by index, a heading, or the button for the rest. */
    private record Line(int type, CharSequence text, List<Integer> cells) {}

    private final Activity activity;
    private final OpdStyle style;
    private final List<Popup.Row> rows;
    private final int likely, mode, columns;
    private final IntPredicate on;
    private final IntConsumer tap;
    private final Runnable resized;
    private final List<Line> lines = new ArrayList<>();
    private final Map<String, Drawable> icons = new HashMap<>();
    private boolean all;

    /** Only the first {@code likely} rows at first, the others after a tap below them; 0 shows all. Without {@code tap} the rows only inform. */
    PopupList(Activity activity, OpdStyle style, List<Popup.Row> rows, int likely, int mode, IntPredicate on, IntConsumer tap, Runnable resized) {
        this.activity = activity;
        this.style = style;
        this.rows = rows;
        this.likely = likely;
        this.mode = mode;
        this.on = on;
        this.tap = tap;
        this.resized = resized;
        columns = activity.getResources().getBoolean(R.bool.wide) ? 2 : 1;
        all = likely == 0 || likely >= rows.size();
        filter("");
    }

    boolean searchable() {
        return rows.stream().filter(row -> !row.heading()).count() >= SEARCH;
    }

    /** Every word, in any order, in the name, description, package or heading. Also among the rows not shown yet. */
    void filter(String query) {
        String[] wanted = query.trim().split("[\\s·]+");
        lines.clear();
        Popup.Row group = null;
        boolean named = false; // Whether the heading of this group is there.
        List<Integer> cells = null;
        for (int i = 0; i < (all || !query.isBlank() ? rows.size() : likely); i++) {
            Popup.Row row = rows.get(i);
            if (row.heading()) {
                group = row;
                named = false;
                cells = null;
                continue;
            }
            if (!matches(row, group, wanted)) continue;
            if (group != null && !named) {
                lines.add(new Line(HEADING, group.title(), List.of()));
                named = true;
            }
            if (cells == null || cells.size() == columns) lines.add(new Line(CELLS, null, cells = new ArrayList<>()));
            cells.add(i);
        }
        for (int i = lines.size() - 1, shown = 0; i >= 0; i--) {
            Line line = lines.get(i);
            shown += line.cells.size();
            if (line.type != HEADING) continue;
            lines.set(i, new Line(HEADING, line.text + " " + shown, line.cells));
            shown = 0;
        }
        if (lines.isEmpty()) lines.add(new Line(HEADING, tr("검색 결과가 없습니다."), List.of()));
        else if (!all && query.isBlank()) lines.add(new Line(MORE, tr("다른 기기 %s개 보기", rows.size() - likely), List.of()));
        notifyDataSetChanged();
    }

    private static boolean matches(Popup.Row row, Popup.Row group, String[] wanted) {
        String text = row.title() + "\n" + (row.detail() == null ? "" : row.detail()) + "\n" + (group == null ? "" : group.title());
        for (String word : wanted) if (!DeviceOptions.matchesApp(text, row.app() == null ? "" : row.app(), word, false, false)) return false;
        return true;
    }

    /** The line this row is in. */
    int line(int row) {
        for (int i = 0; i < lines.size(); i++) if (lines.get(i).cells.contains(row)) return i;
        return 0;
    }

    @Override public int getCount() { return lines.size(); }
    @Override public Object getItem(int index) { return lines.get(index); }
    @Override public long getItemId(int index) { return index; }
    @Override public int getViewTypeCount() { return 3; }
    @Override public int getItemViewType(int index) { return lines.get(index).type; }
    @Override public boolean areAllItemsEnabled() { return false; }
    @Override public boolean isEnabled(int index) { return false; } // The cells take the taps.

    @Override public View getView(int index, View old, ViewGroup parent) {
        Line line = lines.get(index);
        if (line.type == HEADING) {
            TextView heading = old != null ? (TextView) old : new TextView(activity);
            heading.setText(line.text);
            Controls.textSize(heading, R.dimen.text_body);
            heading.setTextColor(activity.getColor(R.color.secondary_text));
            heading.setPaddingRelative(size(R.dimen.space_xs), index == 0 ? 0 : size(R.dimen.space_m), 0, 0);
            if (style != null) style.popupHeading(heading);
            heading.setAccessibilityHeading(true);
            return heading;
        }
        if (line.type == MORE) return old != null ? old : more(line.text.toString());
        LinearLayout row = (LinearLayout) old;
        if (row == null) {
            row = new LinearLayout(activity);
            row.setBaselineAligned(false);
            for (int i = 0; i < columns; i++) {
                LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(0, -1, 1); // As tall as the longer one beside it.
                if (i > 0) place.setMarginStart(size(R.dimen.space_s));
                PopupRow cell = (PopupRow) activity.getLayoutInflater().inflate(R.layout.popup_row, row, false);
                if (style != null) style.popupRow(cell);
                row.addView(cell, place);
            }
        }
        for (int i = 0; i < columns; i++) {
            PopupRow cell = (PopupRow) row.getChildAt(i);
            boolean used = i < line.cells.size();
            cell.setVisibility(used ? View.VISIBLE : View.INVISIBLE); // Keep the column, not the recycled text's height.
            if (used) fill(cell, line.cells.get(i));
            else for (int text : new int[]{R.id.rowTitle, R.id.rowDetail, R.id.rowState}) ((TextView) cell.findViewById(text)).setText(null);
        }
        return row;
    }

    private void fill(PopupRow view, int index) {
        Popup.Row row = rows.get(index);
        view.choice = mode != ListView.CHOICE_MODE_NONE;
        view.many = mode == ListView.CHOICE_MODE_MULTIPLE;
        view.setMinimumHeight(size(row.app() == null ? R.dimen.size_row : R.dimen.size_row_tall));
        ImageView icon = view.findViewById(R.id.rowIcon), mark = view.findViewById(R.id.rowMark);
        icon.setVisibility(row.symbol() == 0 && row.app() == null ? View.GONE : View.VISIBLE);
        int inset = row.app() == null ? size(R.dimen.space_xs) : 0; // An app's icon has its own margin.
        icon.setPadding(inset, inset, inset, inset);
        if (row.app() != null) icon.setImageDrawable(icons.computeIfAbsent(row.app(), this::icon));
        else if (row.symbol() != 0) icon.setImageResource(row.symbol());
        ((TextView) view.findViewById(R.id.rowTitle)).setText(row.title());
        TextView detail = view.findViewById(R.id.rowDetail);
        detail.setText(row.detail());
        detail.setVisibility(row.detail() == null ? View.GONE : View.VISIBLE);
        TextView state = view.findViewById(R.id.rowState);
        state.setText(row.state());
        state.setVisibility(row.state() == null ? View.GONE : View.VISIBLE);
        if (row.state() != null) Controls.pill(state, activity.getColor(row.tint()));
        else if (row.tint() != 0) Controls.tint(view, activity.getColor(row.tint())); // All rows of a popup have a colour or none.
        mark.setVisibility(!view.choice ? View.GONE : row.off() ? View.INVISIBLE : View.VISIBLE);
        mark.setImageResource(view.many ? R.drawable.popup_check : R.drawable.popup_radio);
        view.setEnabled(!row.off());
        view.setAlpha(row.off() ? 0.5f : 1);
        view.setActivated(on.test(index));
        boolean taps = tap != null && !row.off();
        view.setOnClickListener(!taps ? null : v -> {
            tap.accept(index);
            v.setActivated(on.test(index));
        });
        view.setClickable(taps);
        view.setFocusable(taps);
    }

    private View more(String text) {
        LinearLayout line = new LinearLayout(activity);
        line.setGravity(Gravity.CENTER);
        Button expand = Controls.button(line, text, () -> {
            all = true;
            filter("");
            resized.run();
        });
        Controls.fill(expand, android.R.color.transparent);
        expand.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.expand, 0);
        expand.setCompoundDrawablePadding(size(R.dimen.space_xs));
        expand.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        return line;
    }

    private Drawable icon(String pkg) {
        PackageManager pm = activity.getPackageManager();
        try { return pm.getApplicationIcon(pkg); }
        catch (PackageManager.NameNotFoundException removed) { return pm.getDefaultActivityIcon(); }
    }

    private int size(int dimen) {
        return activity.getResources().getDimensionPixelSize(dimen);
    }
}
