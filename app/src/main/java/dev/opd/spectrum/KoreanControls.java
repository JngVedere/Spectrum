package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.widget.LinearLayout;
import android.widget.Switch;
import dev.opd.spectrum.google.HookTargets;
import java.io.IOException;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Korean translation switch, app choice and skipped apps for the Globalization page. */
final class KoreanControls {
    private final ToolRunner runner;
    private final Switch toggle;

    KoreanControls(ToolRunner runner, LinearLayout box) {
        this.runner = runner;
        toggle = runner.toggle(box, tr("남은 중국어·영어 번역"),
                on -> korean(() -> runner.root.tool("koreanset " + (on ? 1 : 0))));
        Controls.choice(toggle, tr("앱 선택"), () -> {
            if (!runner.free(R.string.korean_title)) return;
            runner.setCurrent(R.string.korean_title);
            chooseKoreanApps();
        });
    }

    void refresh() {
        korean(null);
    }

    /** Runs the change, if any, then reads the switch back. */
    private void korean(ToolRunner.Step change) {
        runner.runOn(R.string.korean_title, () -> {
            if (change != null) change.run();
            return List.of(runner.root.tool("korean").split("\n"));
        }, lines -> {
            boolean on = lines.contains("on");
            toggle.setChecked(on);
            if (change != null) runner.activity.needsReboot("korean", true);
            runner.message((change == null ? "" : (on ? tr("켰습니다.") : tr("껐습니다.")) + tr(" 알림 서랍과 빠른 설정까지 모두 바꾸려면 소프트 재부팅하세요.\n"))
                    .concat(on && !lines.contains("search") ? tr("OPPO 검색은 아직 바꾸지 못했습니다. Vector가 켜져 있는지 확인한 뒤 껐다 켜세요.") + "\n" : "")
                    .concat(koreanSkipped()).trim());
        });
    }

    private String koreanSkipped() {
        String names = String.join(", ", KoreanApps.skipped(runner.activity).stream().map(this::koreanName).sorted(Collator.getInstance()).toList());
        return names.isEmpty() ? "" : tr("번역하지 않는 앱: %s", names);
    }

    /** Spectrum's own name for an app where it has one, as elsewhere in the app. */
    private String koreanName(String pkg) {
        String name = HookTargets.ALL.get(pkg);
        return name == null ? Packages.label(runner.activity, pkg) : tr(name);
    }

    private void chooseKoreanApps() {
        runner.run(() -> {
            List<Popup.Row> rows = new ArrayList<>();
            KoreanApps.texts(runner.root.script(R.raw.korean)).forEach((pkg, texts) -> {
                if (Packages.present(runner.activity, pkg)) rows.add(new Popup.Row(0, pkg, koreanName(pkg), KoreanApps.detail(pkg, texts)));
            });
            rows.sort(Comparator.comparing((Popup.Row row) -> row.title().toString(), Collator.getInstance()));
            return rows;
        }, rows -> {
            Set<String> before = KoreanApps.skipped(runner.activity), selected = new HashSet<>();
            for (Popup.Row row : rows) if (!before.contains(row.app())) selected.add(row.app());
            new Popup(runner.activity, R.drawable.nav_global, R.color.global_folder, tr("번역할 앱"))
                    .appPicker(rows, selected, null).cancel().primary(tr("적용"), () -> {
                        if (selected.isEmpty()) { // The choice stays for the next time.
                            korean(() -> runner.root.tool("koreanset 0"));
                            return;
                        }
                        Set<String> skipped = new HashSet<>(before); // Also the apps that aren't installed now.
                        for (Popup.Row row : rows) if (selected.contains(row.app())) skipped.remove(row.app()); else skipped.add(row.app());
                        if (toggle.isChecked() && skipped.equals(before)) return;
                        korean(() -> {
                            KoreanApps.skip(runner.activity, skipped);
                            try {
                                runner.root.tool("koreanset 1");
                            } catch (IOException failed) {
                                KoreanApps.skip(runner.activity, before);
                                throw failed;
                            }
                        });
                    }).show();
        });
    }
}
