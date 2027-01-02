package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.LinearLayout;
import android.widget.Switch;
import dev.opd.spectrum.google.WifiUnlockPolicy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Trusted Wi-Fi unlock controls and network list dialogs for the System page. */
final class WifiUnlockControls {
    private final ToolRunner runner;
    private final Switch unlock;
    private List<String> tokens = List.of();

    WifiUnlockControls(ToolRunner runner, LinearLayout box) {
        this.runner = runner;
        unlock = runner.toggle(box, tr("신뢰 Wi-Fi에서 잠금 해제"), on -> {
            if (on && tokens.isEmpty()) runner.message(R.string.wifi_unlock_title, tr("먼저 Wi-Fi를 추가하세요."));
            else load(() -> KeptList.WIFI.set(runner.activity, runner.root, on), () -> {});
        });
        LinearLayout row = Controls.row(box);
        runner.action(row, R.string.wifi_unlock_title, tr("현재 Wi-Fi 추가"), this::addCurrent);
        runner.action(row, R.string.wifi_unlock_title, tr("목록 관리"), this::manage);
    }

    void refresh() {
        load(null, () -> {});
    }

    private SharedPreferences names() {
        return runner.activity.getSharedPreferences("wifi_unlock", Context.MODE_PRIVATE);
    }

    private String label(String token, int index) {
        String saved = names().getString(token, "");
        return saved.isEmpty() ? "Wi-Fi " + (index + 1) + " (" + token.substring(0, 4) + ")" : saved;
    }

    /** Runs the change, if any, then reads the list back. */
    private void load(ToolRunner.Step change, Runnable saved) {
        runner.runOn(R.string.wifi_unlock_title, () -> {
            if (change != null) change.run();
            return runner.root.tool("wifiunlock");
        }, report -> {
            saved.run();
            boolean reboot = render(report);
            if (change != null) runner.activity.needsReboot("wifiunlock", reboot);
        });
    }

    private boolean render(String report) {
        String used = DeviceOptions.used(report);
        boolean scopeOk = false, sysReady = false, uiReady = false, paused = false;
        for (String line : report.split("\n")) {
            if (line.equals("scope=ok")) scopeOk = true;
            else if (line.equals("system=ready")) sysReady = true;
            else if (line.equals("systemui=ready")) uiReady = true;
            else if (line.equals("paused=systemui")) paused = true;
        }
        boolean on = !used.isEmpty();
        unlock.setChecked(on);
        tokens = WifiUnlockPolicy.parseTokens(on ? used : KeptList.WIFI.kept(runner.activity));
        if (on && tokens.isEmpty()) {
            runner.message(tr("저장된 Wi-Fi 목록이 손상되어 동작하지 않습니다. 스위치를 끄고 다시 추가하세요."));
            return false;
        }
        if (tokens.isEmpty()) {
            runner.message(tr("등록된 Wi-Fi 없음"));
            return false;
        }
        List<String> shown = new ArrayList<>();
        for (int i = 0; i < tokens.size(); i++) shown.add(label(tokens.get(i), i));
        StringBuilder out = new StringBuilder(on ? tr("등록됨") : tr("꺼짐 · 저장됨"))
                .append(" (" + shown.size() + "/" + WifiUnlockPolicy.MAX_TOKENS + ")  ·  " + String.join(", ", shown));
        if (!on) {
            runner.message(out.toString());
            return false;
        }
        boolean reboot = false;
        if (paused) out.append(tr("\n반복 종료 보호로 시스템 UI 기능이 일시 중지되어 신뢰 해제도 꺼져 있습니다."));
        else if (!scopeOk) out.append(tr("\nVector 대상에 시스템 UI가 없어 동작하지 않습니다. 스위치를 껐다 켜면 추가할 수 있습니다."));
        else if (!sysReady || !uiReady) {
            out.append(tr("\n소프트 재부팅하면 동작합니다. 이후에는 바로 켜고 끌 수 있습니다."));
            reboot = true;
        }
        runner.message(out.toString());
        return reboot;
    }

    private void addCurrent() {
        runner.runOn(R.string.wifi_unlock_title, () -> runner.root.tool("wifiunlock probe"), report -> {
            render(report);
            WifiUnlockPolicy.Probe probe = WifiUnlockPolicy.parseProbe(report);
            if (probe.token() == null) {
                String why = switch (probe.reason()) {
                    case "disconnected" -> tr("먼저 신뢰할 Wi-Fi에 연결하세요.");
                    case "redacted" -> tr("Wi-Fi 이름이나 주소를 읽을 수 없습니다. 위치 설정과 연결 상태를 확인하세요.");
                    case "insecure" -> tr("보안이 없는 Wi-Fi(%s)는 등록할 수 없습니다.", WifiUnlockPolicy.securityLabel(probe.securityType()));
                    default -> tr("현재 Wi-Fi 정보를 확인하지 못했습니다.");
                };
                runner.message(why);
                return;
            }
            if (tokens.contains(probe.token())) {
                runner.message(tr("현재 연결된 Wi-Fi는 이미 등록되어 있습니다."));
                return;
            }
            if (tokens.size() >= WifiUnlockPolicy.MAX_TOKENS) {
                runner.message(tr("최대 %s개 Wi-Fi까지 등록할 수 있습니다. 먼저 목록에서 하나를 지우세요.", WifiUnlockPolicy.MAX_TOKENS));
                return;
            }
            new Popup(runner.activity, R.drawable.nav_system, R.color.system_folder, tr("현재 Wi-Fi 추가"))
                    .note(tr("보안 방식: ") + WifiUnlockPolicy.securityLabel(probe.securityType()))
                    .field(Controls.warn(runner.activity, "", R.string.wifi_unlock_warn), tr("별명 (선택, 예: 집 5G)"), "", tr("추가"), text -> {
                        String nextCsv;
                        try {
                            nextCsv = WifiUnlockPolicy.addToken(String.join(",", tokens), probe.token());
                        } catch (IllegalArgumentException e) {
                            return e.getMessage();
                        }
                        String alias = text.trim();
                        load(() -> KeptList.WIFI.use(runner.activity, runner.root, nextCsv), () -> {
                            if (!alias.isEmpty()) names().edit().putString(probe.token(), alias.length() > 24 ? alias.substring(0, 24) : alias).apply();
                        });
                        return null;
                    }).show();
        });
    }

    private void manage() {
        if (tokens.isEmpty()) {
            runner.message(R.string.wifi_unlock_title, tr("등록된 Wi-Fi가 없습니다."));
            return;
        }
        runner.runOn(R.string.wifi_unlock_title, () -> runner.root.tool("wifiunlock names " + String.join(",", tokens)), report -> {
            render(report);
            show(WifiUnlockPolicy.parseNames(report));
        });
    }

    /** {@code found} has the network names that could be read now; they are shown and never saved. */
    private void show(Map<String, String> found) {
        List<Popup.Row> rows = new ArrayList<>();
        List<String> list = tokens; // A read replaces the list while the popup is open.
        for (int i = 0; i < list.size(); i++) {
            String token = list.get(i), name = found.get(token), alias = names().getString(token, "");
            rows.add(new Popup.Row(alias.isEmpty() ? tr("Wi-Fi %s (별명 없음)", i + 1) : alias,
                    tr("이름: ") + (name == null ? tr("지금 주변에 없어 확인 불가") : name) + "  ·  ID: " + token.substring(0, 4)));
        }
        new Popup(runner.activity, R.drawable.nav_system, R.color.system_folder, tr("등록된 Wi-Fi"))
                .note(tr("삭제할 Wi-Fi를 고르세요. Wi-Fi 이름은 보여 주기만 하고 저장하지 않습니다."))
                .pick(rows, -1, i -> confirmRemove(list.get(i), rows.get(i).title())).cancel().show();
    }

    private void confirmRemove(String token, CharSequence name) {
        new Popup(runner.activity, R.drawable.nav_system, R.color.system_folder, tr("Wi-Fi 삭제")).note(name)
                .message(tr("- 이 Wi-Fi에서 더는 잠금이 풀리지 않습니다.\n- 다시 추가하려면 이 Wi-Fi에 연결해야 합니다."))
                .cancel().primary(tr("삭제"), () -> remove(token)).show();
    }

    private void remove(String removed) {
        String nextCsv = WifiUnlockPolicy.removeToken(String.join(",", tokens), removed);
        boolean on = unlock.isChecked();
        load(() -> {
            if (on) KeptList.WIFI.use(runner.activity, runner.root, nextCsv);
            else KeptList.WIFI.keep(runner.activity, nextCsv);
        }, () -> names().edit().remove(removed).apply());
    }
}
