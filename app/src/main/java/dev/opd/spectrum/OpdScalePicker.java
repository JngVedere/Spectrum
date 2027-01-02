package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** Read compatibility state only after the user chooses an app. */
final class OpdScalePicker {
    private final Activity activity;
    private final RootControl root;
    private final SharedPreferences prefs;
    private final OpdStyle style;
    private final LinearLayout pick, changed;
    private boolean ready, busy;

    OpdScalePicker(Activity activity, RootControl root, SharedPreferences prefs, OpdStyle style, LinearLayout box) {
        this.activity = activity;
        this.root = root;
        this.prefs = prefs;
        this.style = style;
        pick = style.action(box, activity.getString(R.string.opd_scale_pick), null, () -> apps(false));
        changed = style.action(box, "", null, () -> apps(true));
        TextView help = style.text(activity.getString(R.string.opd_scale_help), 14, style.secondary);
        help.setPadding(0, style.dp(3), 0, style.dp(9));
        box.addView(help);
    }

    private Set<String> managed() {
        return prefs.getAll().keySet().stream().filter(key -> key.startsWith(OpdScale.PREFIX))
                .map(key -> key.substring(OpdScale.PREFIX.length())).collect(Collectors.toSet());
    }

    void enable(boolean on) {
        ready = on;
        int count = managed().size();
        String name = activity.getString(R.string.opd_scale_changed, count);
        changed.<TextView>findViewById(R.id.rowTitle).setText(name);
        changed.setContentDescription(name);
        for (LinearLayout row : List.of(pick, changed)) {
            row.setEnabled(ready && (row == pick || count > 0));
            row.setAlpha(row.isEnabled() ? 1 : .45f);
        }
    }

    private <T> void run(Callable<T> task, Consumer<T> done) {
        if (busy || !ready) return;
        busy = true;
        RootControl.WORK.execute(() -> {
            T result;
            try { result = task.call(); }
            catch (Exception failed) { result = null; }
            T value = result;
            activity.runOnUiThread(() -> {
                if (activity.isDestroyed() || activity.isFinishing()) return;
                busy = false;
                enable(ready);
                if (!ready || activity.findViewById(R.id.opdAdvancedPage).getVisibility() != View.VISIBLE) return;
                if (value != null) done.accept(value);
                else popup(activity.getString(R.string.opd_scale)).message(activity.getString(R.string.opd_scale_failed)).primary(tr("닫기"), () -> {}).show();
            });
        });
    }

    private Popup popup(String title) {
        return new Popup(activity, style, title);
    }

    private void apps(boolean changedOnly) {
        Set<String> saved = managed();
        run(() -> {
            Map<String, String> apps = launchers();
            List<Popup.Row> rows = new ArrayList<>();
            if (changedOnly) {
                apps.keySet().retainAll(saved);
                for (String pkg : saved) apps.putIfAbsent(pkg, pkg); // Also allow cleanup after uninstall.
            }
            apps.entrySet().stream().sorted(Comparator.<Map.Entry<String, String>, Boolean>comparing(e -> !saved.contains(e.getKey()))
                    .thenComparing(Map.Entry::getValue, Collator.getInstance()))
                    .forEach(e -> rows.add(new Popup.Row(0, e.getKey(), e.getValue(), e.getKey())));
            return rows;
        }, rows -> {
            if (rows.isEmpty()) Toast.makeText(activity, R.string.opd_scale_empty, Toast.LENGTH_SHORT).show();
            else popup(activity.getString(R.string.opd_scale)).pick(rows, -1, i -> {
                Popup.Row row = rows.get(i);
                run(() -> root.scaleState(row.app()), state -> new Slider(row.app(), row.title().toString()).show(state));
            }).cancel().show();
        });
    }

    private Map<String, String> launchers() {
        PackageManager pm = activity.getPackageManager();
        var flags = PackageManager.ResolveInfoFlags.of(0);
        Set<String> excluded = new HashSet<>(Set.of(activity.getPackageName()));
        for (var home : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), flags))
            excluded.add(home.activityInfo.packageName);
        Map<String, String> apps = new HashMap<>();
        for (var info : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), flags)) {
            ApplicationInfo app = info.activityInfo.applicationInfo;
            if ((app.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
                    || excluded.contains(app.packageName) || !AudioPolicy.validPackage(app.packageName)) continue;
            apps.computeIfAbsent(app.packageName, pkg -> app.loadLabel(pm).toString());
        }
        return apps;
    }

    /** One app's resolution. A value applies as soon as the slider is let go. */
    private final class Slider implements SeekBar.OnSeekBarChangeListener {
        private final String pkg;
        private final Popup popup;
        private final TextView value, note, reset;
        private final SeekBar bar;
        private OpdScale.State state;
        private boolean dragging;

        Slider(String pkg, String name) {
            this.pkg = pkg;
            LinearLayout panel = new LinearLayout(activity);
            panel.setOrientation(LinearLayout.VERTICAL);
            value = style.text("", 28, style.accent);
            value.setTextColor(style.primary);
            value.setTypeface(null, Typeface.BOLD);
            value.setGravity(Gravity.CENTER);
            value.setPadding(0, style.dp(8), 0, 0);
            panel.addView(value, -1, -2);
            bar = new SeekBar(style.context);
            bar.setMax(OpdScale.PERCENT.size() - 1);
            bar.setKeyProgressIncrement(1);
            bar.setMinHeight(style.dp(48));
            bar.setContentDescription(activity.getString(R.string.opd_scale));
            panel.addView(bar, -1, -2);
            note = style.text("", 14, style.secondary);
            note.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            note.setPadding(0, style.dp(8), 0, style.dp(4));
            panel.addView(note, -1, -2);
            popup = popup(name).note(pkg).view(panel).button(activity.getString(R.string.opd_scale_default), false, () -> {
                apply(100);
                return false;
            }).primary(tr("닫기"), () -> {});
            reset = (TextView) popup.content.<ViewGroup>findViewById(R.id.popupButtons).getChildAt(0);
            bar.setOnSeekBarChangeListener(this);
        }

        void show(OpdScale.State read) {
            refresh(read, null);
            popup.show();
        }

        private void refresh(OpdScale.State read, String problem) {
            state = read;
            Set<String> owned = prefs.getStringSet(OpdScale.PREFIX + pkg, Set.of());
            boolean editable = read != null && read.editable(owned);
            bar.setEnabled(editable);
            enable(reset, read != null && !owned.isEmpty());
            if (read != null) {
                bar.setProgress(bar.getMax() - OpdScale.PERCENT.indexOf(read.percent()));
                describe(read.percent());
            }
            note.setText(problem != null ? problem : activity.getString(editable ? R.string.opd_scale_note : owned.isEmpty() ? R.string.opd_scale_external : R.string.opd_scale_repair));
        }

        private void enable(TextView button, boolean on) {
            button.setEnabled(on);
            button.setAlpha(on ? 1 : .45f);
        }

        private void describe(int percent) {
            value.setText(percent + "%");
            bar.setStateDescription(percent + "%");
        }

        private int percent(int step) { return OpdScale.PERCENT.get(bar.getMax() - step); }

        private void apply(int percent) {
            if (busy || state == null || percent == state.percent() && (percent != 100 || !prefs.contains(OpdScale.PREFIX + pkg))) return;
            OpdScale.State shown = state;
            busy = true;
            bar.setEnabled(false);
            enable(reset, false);
            note.setText(R.string.opd_scale_applying);
            RootControl.WORK.execute(() -> {
                String problem = null;
                OpdScale.State after = null;
                try {
                    if (percent != 100 && !launchers().containsKey(pkg)) throw new IOException();
                    OpdScalePicker.change(root, prefs, pkg, shown, percent);
                } catch (IOException | InterruptedException failed) { problem = activity.getString(R.string.opd_scale_failed); }
                try { after = root.scaleState(pkg); }
                catch (IOException | InterruptedException failed) { problem = activity.getString(R.string.opd_scale_failed); }
                String said = problem;
                OpdScale.State read = after;
                activity.runOnUiThread(() -> {
                    busy = false;
                    if (activity.isDestroyed()) return;
                    OpdScalePicker.this.enable(ready);
                    refresh(read, said);
                });
            });
        }

        @Override public void onProgressChanged(SeekBar bar, int step, boolean user) {
            if (!user) return;
            describe(percent(step));
            if (!dragging) apply(percent(step)); // Keyboard or accessibility service.
        }

        @Override public void onStartTrackingTouch(SeekBar bar) { dragging = true; }

        @Override public void onStopTrackingTouch(SeekBar bar) {
            dragging = false;
            apply(percent(bar.getProgress()));
        }
    }

    /** Commit ownership before writing. On interruption, retain enough to reset only our flags. */
    static void change(RootControl root, SharedPreferences prefs, String pkg, OpdScale.State shown, int percent) throws IOException, InterruptedException {
        String key = OpdScale.PREFIX + pkg;
        Set<String> owned = new HashSet<>(prefs.getStringSet(key, Set.of()));
        OpdScale.State before = root.scaleState(pkg);
        if (!before.equals(shown)) throw new IOException();
        List<OpdScale.Edit> edits = OpdScale.plan(before, owned, percent);
        for (int i = 0; i < edits.size(); i++) {
            OpdScale.Edit edit = edits.get(i);
            if (edit.enable()) {
                owned.add(edit.flag());
                if (!prefs.edit().putStringSet(key, owned).commit()) throw new IOException();
            }
            root.scaleEdit(pkg, edit, i == edits.size() - 1);
            OpdScale.State next = root.scaleState(pkg);
            Set<String> raw = new HashSet<>(before.raw()), active = new HashSet<>(before.active());
            for (Set<String> flags : List.of(raw, active)) {
                if (edit.enable()) flags.add(edit.flag()); else flags.remove(edit.flag());
            }
            if (!next.equals(new OpdScale.State(raw, active, before.blocked()))) throw new IOException();
            before = next;
        }
        OpdScale.State after = before;
        Set<String> desired = percent == 100 ? Set.of() : Set.of(OpdScale.GATE, "DOWNSCALE_" + percent);
        if (percent != 100 && (!after.editable(desired) || after.percent() != percent)) throw new IOException();
        for (String flag : owned) {
            if (after.blocked().contains(flag) || after.raw().contains(flag) != desired.contains(flag)
                    || after.active().contains(flag) != desired.contains(flag)) throw new IOException();
        }
        SharedPreferences.Editor result = prefs.edit();
        if (desired.isEmpty()) result.remove(key); else result.putStringSet(key, desired);
        if (!result.commit()) throw new IOException();
    }
}
