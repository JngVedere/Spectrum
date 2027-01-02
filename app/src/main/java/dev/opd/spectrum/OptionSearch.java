package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.animation.ObjectAnimator;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Finds an option on any page by the names the pages show, and opens it there. */
final class OptionSearch {
    /** {@code option} is the card or a switch in it. Both are null for the whole page. */
    private record Place(int tab, View card, View option) {}

    private final HostActivity activity;
    private final List<Popup.Row> rows = new ArrayList<>();
    private final List<Place> places = new ArrayList<>(); // One for each row, null for a heading.

    private OptionSearch(HostActivity activity) {
        this.activity = activity;
    }

    static void open(HostActivity activity) {
        OptionSearch search = new OptionSearch(activity);
        OpdStyle look = (OpdStyle) activity.findViewById(R.id.screen).getTag(R.id.opdPage);
        boolean inside = look != null;
        for (int[] page : HostActivity.PAGES) {
            if (inside == OpdPanel.page(page[0])) search.read(page[0], activity.findViewById(page[1]));
            else if (!inside && page[0] == R.id.opdTab) {
                search.rows.add(Popup.Row.heading(activity.getString(R.string.opd)));
                search.places.add(null);
                search.add(R.id.opdTab, null, null, activity.getString(R.string.opd), tr("도구, 보호, 고급 설정"));
            }
        }
        String title = activity.getString(R.string.option_search);
        (inside ? new Popup(activity, look, title) : new Popup(activity, R.drawable.nav_home, R.color.system_folder, title))
                .pick(search.rows, -1, index -> {
                    Place place = search.places.get(index);
                    show(activity, place.tab, place.card, place.option);
                }).typing().cancel().show();
    }

    private void read(int tab, ViewGroup page) {
        TextView name = activity.findViewById(tab);
        if (name == null || name.getVisibility() == View.GONE || tab == R.id.homeTab || tab == R.id.opdTab || tab == R.id.developerTab && !activity.developer()) return;
        int heading = rows.size();
        if (tab == R.id.appsTab) for (String option : List.of(SettingsBackup.title("rr"), activity.getString(R.string.audio_title), SettingsBackup.title("keep"), SettingsBackup.title("hide")))
            add(tab, null, null, option, null);
        else for (int i = 0; i < page.getChildCount(); i++) {
            View card = page.getChildAt(i);
            TextView title = card.findViewById(card.getId() == R.id.gpuCard ? R.id.floorTitle : R.id.toolTitle);
            if (title == null) continue; // The page's own title.
            List<View> controls = new ArrayList<>();
            controls(card, controls);
            boolean named = title.length() > 0;
            List<View> alone = controls.stream().filter(control -> control instanceof Switch).toList();
            if (alone.size() == 1 && named && card.getId() != R.id.gpuCard) alone = List.of(); // The card and its switch are the same option.
            controls.removeAll(alone);
            if (named) add(tab, card, card, title.getText().toString(), String.join(" · ", controls.stream().map(OptionSearch::name).toList()));
            for (View control : alone) add(tab, card, control, name(control), named ? title.getText().toString() : null);
        }
        if (rows.size() == heading) return;
        rows.add(heading, Popup.Row.heading(name(name)));
        places.add(heading, null);
    }

    private void add(int tab, View card, View option, String title, String detail) {
        rows.add(new Popup.Row(title, detail == null || detail.isEmpty() ? null : detail));
        places.add(new Place(tab, card, option));
    }

    /** The clocks to choose from are values, not options. A described group of buttons is one option. */
    private static void controls(View view, List<View> found) {
        if (view.getId() == R.id.actions) return;
        if (view instanceof Button || view instanceof SeekBar || view instanceof LinearLayout && view.getContentDescription() != null) found.add(view);
        else if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) controls(group.getChildAt(i), found);
    }

    /** The first line; a second one explains it. */
    private static String name(View view) {
        CharSequence said = view.getContentDescription();
        return (said != null ? said : ((TextView) view).getText()).toString().split("\n")[0];
    }

    /** Scrolls to the option and lights it up for a moment, as several are on the screen. */
    static void show(HostActivity activity, int tab, View card, View option) {
        activity.<RadioButton>findViewById(tab).setChecked(true);
        if (card == null) return;
        if (OpdPanel.page(tab)) OpdStyle.open(option);
        option.post(() -> {
            if (!card.isShown()) return; // The app list stands for some cards of other pages.
            activity.<PageScroll>findViewById(R.id.content).show(card);
            if (option != card) option.requestRectangleOnScreen(new Rect(0, 0, option.getWidth(), option.getHeight())); // Far down a tall card.
            GradientDrawable light = new GradientDrawable();
            light.setCornerRadius(Controls.size(card, option instanceof Switch ? R.dimen.corner_inner : R.dimen.corner_card));
            light.setColor(activity.getColor(R.color.accent));
            option.setForeground(light);
            ObjectAnimator.ofInt(light, "alpha", 96, 0).setDuration(1600).start();
        });
    }
}
