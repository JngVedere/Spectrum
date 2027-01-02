package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.widget.LinearLayout;
import android.widget.Switch;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Back tap switch and action choice on the Developer page. */
final class BackTapControls {
    private final ToolRunner runner;
    private final Switch backTap;

    BackTapControls(ToolRunner runner, LinearLayout box) {
        this.runner = runner;
        backTap = runner.toggle(box, tr("뒷면 두드리기 사용"), on -> backTap(() -> KeptList.TAP.set(runner.activity, runner.root, on)));
        runner.action(Controls.row(box), R.string.back_tap_title, tr("동작 선택"), this::chooseBackTap);
    }

    Switch backTap() {
        return backTap;
    }

    void refresh() {
        backTap(null);
    }

    /** Picking an action also switches it on. */
    private void useBackTap(String choice) {
        backTap(() -> {
            runner.root.tool("backtapset " + choice);
            KeptList.TAP.keep(runner.activity, choice);
        });
    }

    /** Runs the change, if any, then reads the choice back. */
    private void backTap(ToolRunner.Step change) {
        runner.runOn(R.string.back_tap_title, () -> {
            if (change != null) change.run();
            return runner.root.tool("backtap");
        }, report -> {
            backTapStatus(report);
            if (change != null) runner.activity.needsReboot("backtap", !BackTap.value(report).equals(BackTap.OFF) && !report.endsWith("ready"));
        });
    }

    private void backTapStatus(String report) {
        boolean on = !BackTap.value(report).equals(BackTap.OFF);
        backTap.setChecked(on);
        String action = BackTap.label(tapAction(report), pkg -> Packages.label(runner.activity, pkg));
        runner.message((on ? tr("동작  ·  %s", action) : tr("꺼짐  ·  동작: %s", action)) + (!on || report.endsWith("ready") ? ""
                : tr("\n소프트 재부팅하면 동작합니다. 그래도 안 되면 껐다가 다시 켜세요.")));
    }

    /** The action, also while the switch is off. */
    private String tapAction(String report) {
        String value = BackTap.value(report);
        return value.equals(BackTap.OFF) ? KeptList.TAP.kept(runner.activity) : value;
    }

    private void chooseBackTap() {
        runner.runOn(R.string.back_tap_title, () -> Map.entry(runner.root.tool("backtap"), AppList.installed(runner.activity)), read -> {
            backTapStatus(read.getKey());
            String value = tapAction(read.getKey());
            boolean app = BackTap.app(value);
            List<Popup.Row> rows = new ArrayList<>();
            for (String action : BackTap.ACTIONS) rows.add(new Popup.Row(BackTap.label(action, pkg -> pkg), null));
            rows.add(new Popup.Row(tr("앱 열기"), app ? Packages.label(runner.activity, value) : tr("열 앱을 고릅니다.")));
            new Popup(runner.activity, R.drawable.nav_controller, R.color.input_folder, tr("두 번 두드렸을 때 할 동작"))
                    .pick(rows, app ? BackTap.ACTIONS.size() : BackTap.ACTIONS.indexOf(value), which -> {
                        if (which < BackTap.ACTIONS.size()) useBackTap(BackTap.ACTIONS.get(which));
                        else {
                            Set<String> selected = app ? Set.of(value) : Set.of();
                            new Popup(runner.activity, R.drawable.nav_apps, R.color.input_folder, tr("두드려서 열 앱"))
                                    .appPicker(AppList.rows(read.getValue(), selected), selected, this::useBackTap).cancel().show();
                        }
                    }).cancel().show();
        });
    }
}
