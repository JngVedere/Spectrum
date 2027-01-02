package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.widget.LinearLayout;
import android.widget.Switch;
import java.io.IOException;
import java.util.List;
import java.util.Set;

/** Double press, its app and the power menu controls for the Buttons page. */
final class PowerControls {
    private final ToolRunner runner;
    private final Switch power, powerMenu;
    private String doubleApp = "", doubleStatus = "", powerMenuStatus = "";

    PowerControls(ToolRunner runner, LinearLayout box) {
        this.runner = runner;
        power = runner.toggle(box, runner.activity.getString(R.string.double_title), on -> power("doubleset " + (on ? 1 : 0)));
        runner.action(Controls.row(box), R.string.power_title, tr("앱 선택"), this::choosePowerApp);
        powerMenu = runner.toggle(box, powerMenuLabel(false), on -> powerMenu("powermenuset " + (on ? 1 : 0)));
    }

    void refresh() {
        power(null);
        powerMenu(null);
    }

    void reset() {
        doubleApp = "";
        doubleStatus = "";
        powerMenuStatus = "";
    }

    static String powerMenuLabel(boolean on) {
        return on ? tr("전원 메뉴에서 소프트 재부팅\n원을 누르면 일반 재시작으로 바뀝니다.") : tr("전원 메뉴에서 소프트 재부팅");
    }

    static String joinStatus(String first, String second) {
        if (first == null || first.isEmpty()) return second == null ? "" : second;
        if (second == null || second.isEmpty()) return first;
        return first + "\n" + second;
    }

    private void showPowerStatus() {
        runner.message(R.string.power_title, joinStatus(doubleStatus, powerMenuStatus));
    }

    private void powerMenu(String change) {
        runner.runOn(R.string.power_title, () -> {
            try {
                if (change != null) runner.root.tool(change);
                return new String[]{runner.root.tool("powermenu"), null};
            } catch (MissingTargets missing) {
                throw missing;
            } catch (IOException failed) {
                return new String[]{null, failed.getMessage()};
            }
        }, result -> {
            if (result[0] != null) {
                List<String> lines = List.of(result[0].split("\n"));
                boolean on = lines.contains("on");
                powerMenu.setChecked(on);
                Controls.label(powerMenu, powerMenuLabel(on));
                if (change != null) runner.activity.needsReboot("powermenu", on && !lines.contains(RootActions.ready("powermenu")));
                if (on && !lines.contains(RootActions.ready("powermenu")))
                    powerMenuStatus = tr("전원 메뉴  ·  소프트 재부팅하면 동작합니다. 이후에는 바로 켜고 끌 수 있습니다.");
                else if (change != null)
                    powerMenuStatus = on
                            ? tr("전원 메뉴  ·  켰습니다. 전원 메뉴가 소프트 재부팅으로 열리며 가운데 원을 눌러 바꿀 수 있습니다.")
                            : tr("전원 메뉴  ·  껐습니다. ColorOS 기본 동작으로 돌아갑니다.");
                else powerMenuStatus = "";
            } else {
                powerMenuStatus = result[1] == null ? tr("작업을 완료할 수 없습니다. 권한과 기기 상태를 확인하세요.") : result[1];
            }
            showPowerStatus();
        });
    }

    /** Runs the change, if any, then reads the switch and app back. */
    private void power(String change) {
        runner.runOn(R.string.power_title, () -> {
            try {
                if (change != null) runner.root.tool(change);
                return new String[]{runner.root.tool("double"), null};
            } catch (MissingTargets missing) {
                throw missing;
            } catch (IOException failed) {
                return new String[]{null, failed.getMessage()};
            }
        }, result -> {
            doubleApp = result[0] == null ? "" : DeviceOptions.doubleApp(result[0]);
            if (result[0] != null) {
                power.setChecked(result[0].startsWith("on"));
                doubleStatus = AppList.doubleState(runner.activity, result[0]);
                if (change != null) runner.activity.needsReboot("double", AppList.doubleNeedsReboot(runner.activity, result[0]));
            } else {
                doubleStatus = result[1] == null ? tr("작업을 완료할 수 없습니다. 권한과 기기 상태를 확인하세요.") : result[1];
            }
            showPowerStatus();
        });
    }

    private void choosePowerApp() {
        runner.run(() -> AppList.installed(runner.activity), apps -> {
            showPowerStatus();
            Set<String> selected = Set.of(doubleApp);
            new Popup(runner.activity, R.drawable.nav_apps, R.color.input_folder, tr("두 번 눌러 열 앱"))
                    .appPicker(AppList.rows(apps, selected), selected, pkg -> power("doubleset " + pkg)).cancel().show();
        });
    }
}
