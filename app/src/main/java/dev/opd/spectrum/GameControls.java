package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.widget.LinearLayout;
import android.widget.Switch;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Frame interpolation switch, game choice and its apps on the Developer page. */
final class GameControls {
    private final ToolRunner runner;
    private final Switch frames;
    private Set<String> games = Set.of(); // The chosen games, also while the switch is off.

    GameControls(ToolRunner runner, LinearLayout box) {
        this.runner = runner;
        frames = runner.toggle(box, tr("게임 프레임 보간 사용"), on -> {
            if (on && games.isEmpty()) runner.message(R.string.ofrc_title, tr("먼저 게임을 선택하세요."));
            else games(() -> KeptList.GAMES.set(runner.activity, runner.root, on));
        });
        runner.action(Controls.row(box), R.string.ofrc_title, tr("게임 선택"), this::chooseGames);
    }

    Switch frames() {
        return frames;
    }

    void refresh() {
        games(null);
    }

    private void games(ToolRunner.Step change) {
        runner.runOn(R.string.ofrc_title, () -> {
            if (change != null) change.run();
            return runner.root.tool("ofrc");
        }, this::gameStatus);
    }

    private void gameStatus(String report) {
        String used = DeviceOptions.used(report);
        boolean on = !used.isEmpty();
        frames.setChecked(on);
        games = GameFrames.decode(on ? used : KeptList.GAMES.kept(runner.activity));
        String names = String.join(", ", games.stream().map(pkg -> Packages.label(runner.activity, pkg)).toList());
        String status = games.isEmpty() ? tr("선택한 게임 없음") : on ? tr("선택한 게임: %s", names) : tr("꺼짐  ·  저장된 게임: %s", names);
        if (!GameFrames.ready(report)) status += "\n" + (Firmware.verified()
                ? tr("보간 기능 연결을 확인할 수 없습니다. 소프트 재부팅 후 다시 확인하세요.") : tr("이 펌웨어의 보간 기능이 확인된 것과 다르거나, 설치 후 아직 소프트 재부팅을 하지 않았습니다."));
        else if (GameFrames.extraAppsUnavailable(report)) status += "\n" + extraAppsNote(report);
        else if (DeviceOptions.hasLine(report, "stale")) status += "\n" + tr("ColorOS 보간 프로그램이 업데이트되어 일부 앱에서 꺼졌습니다. ‘게임 선택’에서 다시 적용하세요.");
        else if (on) status += "\n" + tr("게임을 다시 열고 게임 지원에서 보간을 확인하세요.");
        runner.message(status);
    }

    private void chooseGames() {
        runner.run(() -> {
            String report = runner.root.tool("ofrc"), used = DeviceOptions.used(report);
            Set<String> saved = GameFrames.decode(used.isEmpty() ? KeptList.GAMES.kept(runner.activity) : used);
            List<Popup.Row> rows = new ArrayList<>();
            Set<String> pkgs = new LinkedHashSet<>(saved);
            if (GameFrames.ready(report)) for (Map.Entry<String, String> app : AppList.installed(runner.activity))
                if (GameFrames.canChoose(report, app.getKey()) && (GameFrames.PACKAGES.contains(app.getKey()) || userApp(app.getKey()))) pkgs.add(app.getKey());
            for (String pkg : pkgs) rows.add(new Popup.Row(0, pkg, Packages.label(runner.activity, pkg), GameFrames.otherEdition(pkg) ? tr("다른 버전에만 보간 정보 있음")
                    : GameFrames.PACKAGES.contains(pkg) ? tr("ColorOS가 인식하는 게임") : null));
            rows.sort(Comparator.comparing((Popup.Row row) -> !saved.contains(row.app())).thenComparing(row -> !GameFrames.PACKAGES.contains(row.app()))
                    .thenComparing(Popup.Row::title, Collator.getInstance()));
            return Map.entry(report, rows);
        }, result -> {
            String report = result.getKey();
            gameStatus(report);
            List<Popup.Row> rows = result.getValue();
            if (rows.isEmpty()) {
                if (GameFrames.extraAppsNeedReboot(report)) runner.activity.askSoftReboot(extraAppsNote(report) + "\n\n");
                if (!GameFrames.ready(report) || GameFrames.extraAppsUnavailable(report)) return;
                runner.message(tr("보간을 요청할 게임이 설치되어 있지 않습니다."));
                return;
            }
            Set<String> saved = games, selected = new LinkedHashSet<>(saved);
            boolean on = !DeviceOptions.used(report).isEmpty();
            Runnable apply = () -> games(() -> {
                String entries = GameFrames.encode(selected);
                boolean onlyRemoves = !selected.equals(saved) && saved.containsAll(selected);
                if (on || !onlyRemoves) KeptList.GAMES.use(runner.activity, runner.root, entries);
                else KeptList.GAMES.keep(runner.activity, entries);
            });
            new Popup(runner.activity, R.drawable.nav_controller, R.color.display_folder, tr("게임 선택"))
                    .message(GameFrames.ready(report) && GameFrames.extraAppsUnavailable(report) ? extraAppsNote(report) : "")
                    .appPicker(rows, selected, null).cancel().primary(tr("적용"), () -> {
                        if (saved.equals(selected) && frames.isChecked() && !report.contains("\nstale")) return;
                        if (saved.containsAll(selected)) apply.run();
                        else new Popup(runner.activity, R.drawable.nav_controller, R.color.display_folder, tr("게임 보간을 요청할까요?"))
                                .message(runner.activity.getString(R.string.ofrc_confirm)).cancel()
                                .primary(tr("동의하고 적용"), apply).show();
                    }).show();
        });
    }

    private static String extraAppsNote(String report) {
        return GameFrames.extraAppsNeedReboot(report) ? tr("Spectrum을 새로 설치했습니다. 소프트 재부팅하면 다른 게임과 앱도 선택할 수 있습니다.") : tr("ColorOS가 인식하는 게임만 새로 선택할 수 있습니다.");
    }

    /** Installed by the user, except Spectrum itself. */
    private boolean userApp(String pkg) {
        try {
            return !pkg.equals(runner.activity.getPackageName())
                    && (runner.activity.getPackageManager().getApplicationInfo(pkg, 0).flags & ApplicationInfo.FLAG_SYSTEM) == 0;
        } catch (PackageManager.NameNotFoundException gone) {
            return false;
        }
    }
}
