package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Status bar, app notification pop-ups, and notification capsule controls. */
final class StatusBarControls {
    private final ToolRunner runner;
    private final Switch date, seconds, btNumber, count, swipe, capsules, media;
    private final Map<String, Button> buttons = new LinkedHashMap<>();
    private final Map<String, String> names = new LinkedHashMap<>();
    private Map<String, String> values = BarOptions.read("");
    /** The chosen apps and their rules, also while the switch is off. */
    private Map<String, String> capsuleApps = Map.of();
    /** The apps ColorOS lets show pop-ups, also those without an icon. */
    private Set<String> popupApps = Set.of();

    StatusBarControls(ToolRunner runner, LinearLayout clock, LinearLayout percent, LinearLayout speed,
            LinearLayout icons, LinearLayout popupsCard, LinearLayout swipeCard, LinearLayout capsule, LinearLayout look) {
        this.runner = runner;
        date = runner.toggle(clock, tr("날짜 표시"), on -> bar("clock.date", on ? "1" : "0"));
        seconds = runner.toggle(clock, tr("초 항상 표시"), on -> bar("clock.seconds", on ? "1" : "0"));
        choices(clock, "clock.size", tr("크기"), "clock.weight", tr("굵기"), "clock.side", tr("위치"));
        choices(percent, "battery.size", tr("크기"), "battery.weight", tr("굵기"), "battery.side", tr("위치"));
        choices(speed, "speed", tr("표시 방식"));
        btNumber = runner.toggle(icons, tr("Bluetooth 배터리를 숫자로 표시"), on -> bar("bt", on ? "1" : "0"));
        count = runner.toggle(icons, tr("가려진 알림 개수 표시"), on -> bar("count", on ? "1" : "0"));
        LinearLayout iconRow = choices(icons, "gap", tr("간격"));
        buttons.put("order", runner.action(iconRow, R.string.icons_title, tr("순서"), this::chooseFirstIcon));
        buttons.put("folded", runner.action(iconRow, R.string.icons_title, tr("숨길 아이콘"), this::chooseFolded));
        runner.action(Controls.row(popupsCard), R.string.app_popups_title, tr("앱 선택"), this::choosePopups);
        swipe = runner.toggle(swipeCard, tr("어느 쪽으로 밀어도 지우기"), on -> bar("swipe", on ? "1" : "0"));
        capsules = runner.toggle(capsule, tr("고른 앱의 알림을 캡슐로 표시"), on -> {
            if (on && capsuleApps.isEmpty()) runner.message(R.string.capsule_title, tr("먼저 앱을 선택하세요."));
            else capsule(() -> KeptList.CAPSULES.set(runner.activity, runner.root, on));
        });
        LinearLayout capsuleRow = Controls.row(capsule);
        runner.action(capsuleRow, R.string.capsule_title, tr("모든 알림을 볼 앱"), () -> chooseCapsules("1"));
        runner.action(capsuleRow, R.string.capsule_title, tr("진행률만 볼 앱"), () -> chooseCapsules("2"));
        choices(capsule, "capsule.time", tr("표시 시간"));
        media = runner.toggle(look, tr("일시정지해도 미디어 캡슐 유지"), on -> bar("capsule.media", on ? "1" : "0"));
        choices(look, "capsule.corner", tr("모서리"), "capsule.border", tr("테두리"), "capsule.width", tr("너비"));
    }

    /** The card a status bar option is on. */
    private static int cardOf(String key) {
        return Features.ALL.get("bar." + key).card();
    }

    void refreshBar() {
        bar(null, null);
    }

    void refreshPopups() {
        popups(null);
    }

    void refreshCapsules() {
        capsule(null);
    }

    /** One row of buttons, each with its name and present value; a tap offers the others. */
    private LinearLayout choices(LinearLayout box, String... keysAndNames) {
        LinearLayout row = Controls.row(box);
        for (int i = 0; i < keysAndNames.length; i += 2) {
            String key = keysAndNames[i], name = keysAndNames[i + 1];
            names.put(key, name);
            buttons.put(key, runner.action(row, cardOf(key), name, () -> {
                List<String> options = List.copyOf(BarOptions.ALL.get(key).values().keySet());
                new Popup(runner.activity, R.drawable.nav_bar, R.color.bar_folder, tr(BarOptions.ALL.get(key).name()))
                        .pick(options.stream().map(value -> new Popup.Row(BarOptions.label(key, value), null)).toList(),
                                options.indexOf(values.get(key)), index -> bar(key, options.get(index))).cancel().show();
            }));
        }
        return row;
    }

    /** Changes one option, if any, then reads them all back. */
    private void bar(String key, String value) {
        runner.runOn(key == null ? R.string.clock_title : cardOf(key), () -> {
            if (key != null) runner.root.tool("barset " + key + " " + value);
            return runner.root.tool("bar");
        }, report -> {
            values = BarOptions.read(report);
            date.setChecked(values.get("clock.date").equals("1"));
            seconds.setChecked(values.get("clock.seconds").equals("1"));
            btNumber.setChecked(values.get("bt").equals("1"));
            count.setChecked(values.get("count").equals("1"));
            swipe.setChecked(values.get("swipe").equals("1"));
            media.setChecked(values.get("capsule.media").equals("1"));
            names.forEach((option, name) -> buttons.get(option).setText(name + "\n" + BarOptions.label(option, values.get(option))));
            boolean ready = report.endsWith("Status bar ready"), barReboot = false;
            for (int card : List.of(R.string.clock_title, R.string.percent_title, R.string.speed_title, R.string.icons_title, R.string.swipe_title, R.string.capsule_look_title)) {
                boolean on = values.entrySet().stream().anyMatch(option -> cardOf(option.getKey()) == card && !option.getValue().equals("0"));
                if (on && !ready) barReboot = true;
                List<String> lines = new ArrayList<>();
                if (card == R.string.icons_title) for (String list : List.of("order", "folded"))
                    if (!values.get(list).equals("0")) lines.add((list.equals("order") ? tr("맨 왼쪽부터 · ") : tr("숨김 · ")) + BarOptions.label(list, values.get(list)));
                if (on && !ready) lines.add(tr("소프트 재부팅하면 동작합니다. 이후에는 바로 켜고 끌 수 있습니다."));
                else if (key != null && card == cardOf(key)) lines.add(key.equals("order") ? tr("저장했습니다. 순서는 소프트 재부팅하면 바뀝니다.") : tr("적용했습니다."));
                runner.message(card, String.join("\n", lines));
            }
            if (key != null) {
                runner.activity.needsReboot("bar", barReboot);
                if ("order".equals(key)) runner.activity.needsReboot("order", true);
            }
            if ("capsule.time".equals(key)) runner.message(R.string.capsule_title, tr("적용했습니다."));
        });
    }

    /** Sends one icon to the front; doing so for several, last one first, gives any order. */
    private void chooseFirstIcon() {
        List<Character> letters = List.copyOf(BarOptions.slotNames().keySet());
        String order = values.get("order");
        Popup popup = new Popup(runner.activity, R.drawable.nav_bar, R.color.bar_folder, tr("맨 왼쪽으로 보낼 아이콘"))
                .message(order.equals("0") ? tr("고른 아이콘이 맨 왼쪽으로 갑니다.") : tr("지금 순서 · %s", BarOptions.label("order", order)))
                .pick(letters.stream().map(letter -> new Popup.Row(BarOptions.label("order", "" + letter), null)).toList(),
                        order.equals("0") ? letters.size() : letters.indexOf(order.charAt(0)), index -> bar("order", BarOptions.first(order, letters.get(index)))).cancel();
        if (!order.equals("0")) popup.button(tr("기본 순서"), () -> bar("order", "0"));
        popup.show();
    }

    private void chooseFolded() {
        List<Character> letters = List.copyOf(BarOptions.slotNames().keySet());
        boolean[] on = new boolean[letters.size()];
        for (int i = 0; i < on.length; i++) on[i] = values.get("folded").indexOf(letters.get(i)) >= 0;
        new Popup(runner.activity, R.drawable.nav_bar, R.color.bar_folder, tr("상태 표시줄에서 숨길 아이콘"))
                .message(tr("알림창을 내리면 숨긴 아이콘도 보입니다."))
                .choose(letters.stream().map(letter -> new Popup.Row(BarOptions.label("folded", "" + letter), null)).toList(), on).cancel()
                .primary(tr("적용"), () -> {
                    StringBuilder folded = new StringBuilder();
                    for (int i = 0; i < on.length; i++) if (on[i]) folded.append(letters.get(i));
                    bar("folded", folded.length() == 0 ? "0" : folded.toString());
                }).show();
    }

    /** Runs the change, if any, then reads the list back. */
    private void capsule(ToolRunner.Step change) {
        runner.runOn(R.string.capsule_title, () -> {
            if (change != null) change.run();
            return runner.root.tool("capsule");
        }, state -> {
            String used = DeviceOptions.used(state);
            boolean on = !used.isEmpty();
            capsules.setChecked(on);
            capsuleApps = BarOptions.apps(on ? used : KeptList.CAPSULES.kept(runner.activity));
            List<String> lines = new ArrayList<>();
            for (String rule : List.of("1", "2")) {
                String names = capsuleApps.keySet().stream().filter(app -> rule.equals(capsuleApps.get(app)))
                        .map(app -> Packages.label(runner.activity, app)).collect(Collectors.joining(", "));
                if (!names.isEmpty()) lines.add((rule.equals("1") ? tr("모든 알림 · ") : tr("진행률만 · ")) + names);
            }
            boolean reboot = on && !state.endsWith("Status bar ready");
            if (change != null) runner.activity.needsReboot("capsules", reboot);
            if (reboot) lines.add(tr("소프트 재부팅하면 동작합니다. 이후에는 바로 켜고 끌 수 있습니다."));
            runner.message(String.join("\n", lines));
        });
    }

    /** Runs the change, if any. Both ways print the apps that are on. */
    private void popups(String change) {
        runner.runOn(R.string.app_popups_title, () -> {
            Set<String> on = AppPopups.read(runner.root.tool(change == null ? "popups" : "popupset " + change));
            if (on == null) throw new IOException(tr("앱 알림 팝업 설정을 확인하지 못했습니다. 다시 시도하세요."));
            return Map.entry(on, AppList.installed(runner.activity).stream().filter(app -> on.contains(app.getKey())).count());
        }, read -> {
            popupApps = read.getKey();
            runner.message(tr("팝업을 켠 앱 %s개", read.getValue()));
        });
    }

    private void choosePopups() {
        runner.runOn(R.string.app_popups_title, () -> AppList.installed(runner.activity), apps -> {
            Set<String> offered = apps.stream().map(Map.Entry::getKey).collect(Collectors.toSet()), selected = new LinkedHashSet<>(popupApps);
            selected.retainAll(offered);
            new Popup(runner.activity, R.drawable.nav_bar, R.color.bar_folder, tr("알림을 팝업으로 볼 앱"))
                    .appPicker(AppList.rows(apps, selected), selected, null).cancel().primary(tr("적용"), () -> {
                        String changes = AppPopups.changes(offered, popupApps, selected);
                        if (!changes.isEmpty()) popups(changes);
                    }).show();
        });
    }

    /** An app has one rule, so choosing it here takes it out of the other list. */
    private void chooseCapsules(String rule) {
        runner.runOn(R.string.capsule_title, () -> AppList.installed(runner.activity), apps -> {
            Set<String> selected = capsuleApps.keySet().stream().filter(app -> rule.equals(capsuleApps.get(app)))
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            for (String app : selected) if (apps.stream().noneMatch(e -> e.getKey().equals(app))) apps.add(Map.entry(app, Packages.label(runner.activity, app)));
            new Popup(runner.activity, R.drawable.nav_bar, R.color.bar_folder, rule.equals("1") ? tr("모든 알림을 캡슐로 볼 앱") : tr("진행률 알림만 캡슐로 볼 앱"))
                    .appPicker(AppList.rows(apps, selected), selected, null).cancel().primary(tr("적용"), () -> {
                        Map<String, String> next = new TreeMap<>(capsuleApps);
                        next.values().removeIf(rule::equals);
                        selected.forEach(app -> next.put(app, rule));
                        capsule(() -> KeptList.CAPSULES.use(runner.activity, runner.root, BarOptions.apps(next)));
                    }).show();
        });
    }
}
