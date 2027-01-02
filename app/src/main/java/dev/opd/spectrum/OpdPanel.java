package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;
import static dev.opd.spectrum.OpdSetting.*;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** OpdCTS shares Spectrum's navigation, worker and root checks, not its feature presets. */
final class OpdPanel {
    final OpdStyle style;
    private final HostActivity activity;
    private final RootControl root;
    private final SharedPreferences originals;
    private final Map<OpdSetting, Switch> switches = new EnumMap<>(OpdSetting.class);
    /** The values to choose from and the line above them. */
    private record Choice(List<TextView> chips, TextView below) {}
    private final Map<OpdSetting, Choice> scales = new EnumMap<>(OpdSetting.class);
    private final OpdStyle.Status access;
    private final SeekBar level;
    private final TextView restore;
    private final View refresh;
    private final OpdScalePicker resolution;
    private Map<OpdSetting, String> current = Map.of();
    private boolean ready, busy;

    static boolean page(int tab) {
        return tab == R.id.opdTab || tab == R.id.opdAdvancedTab || tab == R.id.opdLinksTab;
    }

    OpdPanel(HostActivity activity, RootControl root) {
        this.activity = activity;
        this.root = root;
        originals = activity.getSharedPreferences(OpdStore.ORIGINALS, 0);
        style = new OpdStyle(activity);
        LinearLayout home = page(R.id.opdPage, R.string.opd), advanced = page(R.id.opdAdvancedPage, R.string.opd_advanced), links = page(R.id.opdLinksPage, R.string.opd_links);

        LinearLayout state = style.section(home, tr("권한 및 원복"));
        access = style.new Status(state, R.drawable.opd_shield, tr("루트 권한"), tr("루트 권한으로 설정을 변경합니다."), () -> activity.findViewById(R.id.check).performClick());
        restore = style.restoreRow(state, tr("변경한 설정"), tr("처음 바꾸기 전 값을 이 기기에 보관합니다. Spectrum의 설정 백업과 모두 끄기에는 포함되지 않습니다."), this::restore);

        LinearLayout screen = style.section(home, tr("화면 조절")), dim = style.option(screen);
        switches(dim, DIM);
        level = level(dim);
        switches.put(READING, style.toggle(style.option(screen), tr(READING.title), on -> {
            Map<OpdSetting, String> target = OpdSetting.reading(on, originals(READING, COLOR));
            run(target, !on && target.size() > 1);
        }));
        switches(style.option(screen), ROTATE);

        LinearLayout speed = style.section(home, tr("애니메이션 배율"));
        for (OpdSetting key : List.of(WINDOW, TRANSITION, DURATION)) {
            TextView below = style.text("", 14, style.secondary);
            scales.put(key, new Choice(style.choices(speed, tr(key.title), below, SCALES.stream().map(key::label).toList(), index -> {
                if (!SCALES.get(index).equals(stored(key))) run(Map.of(key, SCALES.get(index)), false);
            }), below));
        }

        LinearLayout manage = style.section(home, tr("OpdCTS 설정"));
        style.action(manage, tr("OpdCTS 옵션 검색"), null, () -> OptionSearch.open(activity));
        refresh = style.action(manage, tr("설정 새로고침"), null, () -> run(Map.of(), false));

        LinearLayout detailed = style.section(advanced, tr("ColorOS 17 상세 설정"));
        LinearLayout windows = style.fold(detailed, tr("레이아웃 · 창 관리"), tr("자유형 창 · 멀티 윈도우 · 플로팅 창"));
        style.warning(windows, tr("일부 앱은 화면이 깨질 수 있습니다. 문제가 생기면 OpdCTS에서 변경 전 값으로 복원하세요."));
        for (OpdSetting key : List.of(FREEFORM, RESIZE, MULTI, SHRINK)) switches(style.option(windows), key);
        LinearLayout launcher = style.fold(detailed, tr("홈 화면 · 런처 · 태스크바"), tr("최근 앱 메모리 정보 · 위젯 여백 · 작업 표시줄 버튼"));
        style.warning(launcher, tr("ColorOS 버전에 따라 값이 저장되어도 적용되지 않을 수 있습니다.")).setTextColor(style.secondary);
        for (OpdSetting key : List.of(RAM, BLUR, ADD, WIDGET, FILES, SEARCH)) switches(style.option(launcher), key);

        resolution = new OpdScalePicker(activity, root, originals, style, style.section(advanced, activity.getString(R.string.opd_scale)));

        LinearLayout apps = style.section(links, tr("앱과 권한"));
        link(apps, tr("앱 관리"), Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS);
        link(apps, tr("기본 앱"), Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS);
        link(apps, tr("알림 접근 권한"), Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
        link(apps, tr("다른 앱 위에 표시"), Settings.ACTION_MANAGE_OVERLAY_PERMISSION);
        LinearLayout device = style.section(links, tr("기기 설정"));
        link(device, tr("언어 설정"), Settings.ACTION_LOCALE_SETTINGS);
        link(device, tr("접근성"), Settings.ACTION_ACCESSIBILITY_SETTINGS);
        link(device, tr("보안"), Settings.ACTION_SECURITY_SETTINGS);
        link(device, tr("기기 정보"), Settings.ACTION_DEVICE_INFO_SETTINGS);
        link(device, tr("음성 입력"), Settings.ACTION_VOICE_INPUT_SETTINGS);
        link(device, tr("개발자 옵션"), Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS);
    }

    private LinearLayout page(int id, int name) {
        LinearLayout page = activity.findViewById(id);
        style.heading(page, activity.getString(name), () -> show(""));
        return page;
    }

    private void link(LinearLayout box, String title, String action) {
        style.action(box, title, null, () -> {
            try {
                activity.startActivity(new Intent(action).setPackage("com.android.settings"));
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                Toast.makeText(activity, tr("이 기기에서 해당 설정을 열 수 없습니다."), Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void switches(LinearLayout box, OpdSetting key) {
        switches.put(key, style.toggle(box, tr(key.title), on -> run(Map.of(key, on ? "1" : "0"), false)));
    }

    private SeekBar level(LinearLayout box) {
        SeekBar bar = new SeekBar(style.context);
        bar.setMinHeight(Controls.size(box, R.dimen.size_touch));
        bar.setContentDescription(tr(LEVEL.title));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean dragging;

            @Override public void onProgressChanged(SeekBar b, int progress, boolean user) {
                if (!user) return;
                describe("" + progress);
                if (!dragging) save(progress); // Keyboard or accessibility service.
            }

            @Override public void onStartTrackingTouch(SeekBar b) { dragging = true; }

            @Override public void onStopTrackingTouch(SeekBar b) {
                dragging = false;
                save(b.getProgress());
            }

            private void save(int progress) {
                String value = "" + progress;
                if (!value.equals(stored(LEVEL))) run(Map.of(LEVEL, value), false);
            }
        });
        box.addView(bar, -1, -2);
        return bar;
    }

    private void describe(String value) {
        String text = value == null ? tr("미확인") : LEVEL.label(value) + (value.equals(LEVEL.fallback) ? tr(" (기본)") : "");
        style.label(switches.get(DIM), tr(DIM.title), tr("강도: %s", text), 12);
        level.setStateDescription(text);
    }

    /** The value in effect, or null while unknown. */
    private String stored(OpdSetting key) {
        String raw = current.get(key);
        return "null".equals(raw) ? key.fallback : raw;
    }

    /** The changed settings to choose from, all chosen at first. */
    private void restore() {
        List<OpdSetting> keys = saved(), chosen = new ArrayList<>(keys);
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        Popup popup = new Popup(activity, style, tr("원복할 옵션 선택")).note(tr("선택한 항목을 처음 변경하기 전의 값으로 되돌립니다.")).view(list).cancel()
                .primary("", () -> {
                    Map<OpdSetting, String> before = originals(chosen.toArray(new OpdSetting[0]));
                    if (before.containsKey(READING)) before.putAll(originals(COLOR));
                    run(before, true);
                });
        LinearLayout header = style.dialogLine(list), card = style.dialogCard(list);
        TextView count = style.text(tr("변경한 설정") + " (" + keys.size() + ")", 14, style.secondary);
        header.addView(count, new LinearLayout.LayoutParams(0, -2, 1));
        Map<OpdSetting, Switch> rows = new EnumMap<>(OpdSetting.class);
        TextView confirm = (TextView) popup.content.<ViewGroup>findViewById(R.id.popupButtons).getChildAt(1), all;
        style.button(confirm, OpdStyle.DANGER);
        all = style.pill(header, "", () -> {});
        Runnable sync = () -> {
            rows.forEach((key, row) -> row.setChecked(chosen.contains(key)));
            all.setText(chosen.size() == keys.size() ? tr("전체 해제") : tr("전체 선택"));
            confirm.setText(tr("선택 원복 (%s)", chosen.size()));
            confirm.setEnabled(!chosen.isEmpty());
            confirm.setAlpha(chosen.isEmpty() ? .45f : 1);
        };
        all.setOnClickListener(v -> {
            boolean none = chosen.size() == keys.size();
            chosen.clear();
            if (!none) chosen.addAll(keys);
            sync.run();
        });
        for (OpdSetting key : keys) {
            Switch row = style.toggle(style.option(card), "", on -> {
                if (on) chosen.add(key); else chosen.remove(key);
                sync.run();
            });
            style.label(row, tr(key.title), tr("원래 값: %s", label(key, originals(key, COLOR))), 13);
            rows.put(key, row);
        }
        sync.run();
        popup.show();
    }

    private List<OpdSetting> saved() {
        return current.keySet().stream().filter(k -> k != COLOR && originals.contains(k.key)
                && (k != READING || current.containsKey(COLOR))).toList(); // A correction we don't know is left alone.
    }

    /** The values from before the first change, of those that were changed. */
    private Map<OpdSetting, String> originals(OpdSetting... keys) {
        return OpdStore.originals(OpdStore.store(originals), keys);
    }

    private static String label(OpdSetting key, Map<OpdSetting, String> values) {
        return key == READING && "1".equals(values.get(key)) && !gray(values) && values.containsKey(COLOR) ? tr("다른 색 보정") : key.label(values.get(key));
    }

    void open(boolean supported) {
        ready = supported;
        resolution.enable(supported);
        if (!ready) {
            current = Map.of();
            show("");
        } else run(Map.of(), false);
    }

    /** Writes all of {@code target} or, as far as possible, none of it. Without a target it only reads. */
    private void run(Map<OpdSetting, String> target, boolean restoring) {
        if (busy || !ready) return;
        if (!current.keySet().containsAll(target.keySet())) { show(tr("설정값을 확인하지 못했습니다.")); return; }
        Map<OpdSetting, String> before = current;
        busy = true;
        RootControl.WORK.execute(() -> {
            String message = "";
            OpdStore.Backend backend = OpdStore.backend(root);
            try {
                if (target.containsKey(RATE) && !OpdStore.releaseRefresh(OpdStore.widgetStore(activity), backend))
                    throw new IOException(tr("강제한 주사율을 풀지 못했습니다. 다시 시도하세요."));
                OpdStore.apply(OpdStore.store(originals), backend, target, before, restoring);
            } catch (IOException | InterruptedException error) {
                message = error.getMessage() == null ? tr("설정값을 확인하지 못했습니다.") : error.getMessage();
            }
            Map<OpdSetting, String> read = Map.of();
            try {
                if (target.isEmpty()) read = root.opd(List.of(values()));
                else {
                    read = new EnumMap<>(before);
                    read.keySet().removeAll(target.keySet());
                    read.putAll(root.opd(List.copyOf(target.keySet())));
                    if (message.isEmpty()) message = read.entrySet().containsAll(target.entrySet()) ? tr("적용했습니다.") : tr("변경한 설정이 유지되지 않았습니다.");
                }
            } catch (IOException | InterruptedException error) {
                message = tr("설정값을 확인하지 못했습니다.");
            }
            if (target.containsKey(RATE)) OpdWidget.refresh(activity);
            if (!target.isEmpty()) OpdWidget.changed(activity, target.containsKey(DIM), target.containsKey(READING) || target.containsKey(COLOR));
            String result = message;
            Map<OpdSetting, String> report = read;
            activity.runOnUiThread(() -> {
                busy = false;
                if (activity.isDestroyed() || !ready) return;
                current = report;
                show(result);
            });
        });
    }

    private void show(String message) {
        if (!message.isEmpty()) Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
        int changed = saved().size();
        access.set(ready, ready ? tr("허용됨") : tr("확인 필요"), tr("루트와 기기 상태를 다시 확인하세요."));
        restore.setText(changed > 0 ? tr("원복 (%s)", changed) : tr("원복"));
        restore.setEnabled(ready && changed > 0);
        restore.setAlpha(restore.isEnabled() ? 1 : .45f);
        Controls.enable(refresh, ready);
        level.setEnabled(ready && current.containsKey(LEVEL));
        switches.forEach((key, toggle) -> {
            String raw = key == READING && !current.containsKey(COLOR) ? null : current.get(key);
            toggle.setEnabled(ready && raw != null);
            toggle.setChecked(key == READING ? gray(current) : "1".equals(stored(key)));
            if (key == READING) style.label(toggle, tr(key.title), raw == null ? tr("미확인") : tr("화면을 흑백으로 바꿉니다. 끄면 쓰던 색 보정으로 돌아갑니다."), 12);
            else if (key != DIM) style.label(toggle, tr(key.title), raw == null ? tr("미확인") : style.compact() ? null : key.key + "  ·  " + tr("현재: %s", key.label(raw)), 14);
        });
        describe(stored(LEVEL));
        if (stored(LEVEL) != null) level.setProgress(Integer.parseInt(stored(LEVEL)));
        scales.forEach((key, choice) -> {
            String raw = current.get(key), value = stored(key);
            int chosen = value == null ? -1 : SCALES.indexOf(value);
            for (View chip : choice.chips) chip.setEnabled(ready && raw != null);
            style.choose(choice.chips, chosen);
            choice.below.setText(tr("1×가 기본 속도입니다. 값이 작을수록 빠릅니다.") + "  ·  " + tr("현재: %s", raw == null ? tr("미확인") : key.label(raw)));
            choice.below.setVisibility(style.compact() && chosen >= 0 ? View.GONE : View.VISIBLE); // A value of its own has no chip.
        });
    }
}
