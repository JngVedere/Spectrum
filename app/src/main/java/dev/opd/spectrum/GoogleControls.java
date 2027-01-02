package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.app.Activity;
import android.widget.*;
import dev.opd.spectrum.google.GoogleSettings;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.IntConsumer;
import java.util.function.Predicate;

final class GoogleControls {
    private final HostActivity activity;
    private final BiConsumer<String, Integer> save;
    private final Map<String, String> titles = new HashMap<>();
    private final Map<String, Switch> toggles = new LinkedHashMap<>();
    private final Map<String, IntConsumer> sliders = new HashMap<>();
    private final Map<String, SeekBar> bars = new HashMap<>();
    private final TextView notice;
    private Map<String, Integer> values = Map.of();

    GoogleControls(HostActivity activity, LinearLayout cts, LinearLayout assist, LinearLayout box, BiConsumer<String, Integer> save) {
        this.activity = activity;
        this.save = save;
        notice = new TextView(activity);
        notice.setTextColor(activity.getColor(R.color.accent));
        box.addView(notice);
        toggle(cts, GoogleSettings.CTS, tr("제스처 바 길게 누르기"));
        slider(cts, GoogleSettings.HOLD, tr("길게 누르는 시간"), 150, 1000, 10);
        slider(cts, GoogleSettings.DELAY, tr("검색 실행 지연"), 0, 500, 10);
        slider(cts, GoogleSettings.AREA, tr("터치 영역 넓히기"), 0, 16, 1);
        toggle(assist, GoogleSettings.CORNER_ASSIST, SettingsRows.googleTitle(GoogleSettings.CORNER_ASSIST));
        toggle(assist, GoogleSettings.HOTWORD, SettingsRows.googleTitle(GoogleSettings.HOTWORD));
        toggle(assist, GoogleSettings.POWER_KEY, SettingsRows.googleTitle(GoogleSettings.POWER_KEY));
        toggle(assist, GoogleSettings.INDICATOR, SettingsRows.googleTitle(GoogleSettings.INDICATOR));
        toggle(box, GoogleSettings.GUARD, SettingsRows.googleTitle(GoogleSettings.GUARD));
        toggle(box, GoogleSettings.GLOBAL, SettingsRows.googleTitle(GoogleSettings.GLOBAL));
        toggle(box, GoogleSettings.HOMEPAGE, SettingsRows.googleTitle(GoogleSettings.HOMEPAGE));
    }

    /** The card that holds a setting. */
    static int card(String key) {
        return switch (key) {
            case GoogleSettings.CTS, GoogleSettings.HOLD, GoogleSettings.DELAY, GoogleSettings.AREA -> R.string.cts_title;
            case GoogleSettings.GUARD, GoogleSettings.GLOBAL, GoogleSettings.HOMEPAGE -> R.string.integrations;
            default -> R.string.assist_title;
        };
    }

    private void toggle(LinearLayout box, String key, String title) {
        titles.put(key, title);
        toggles.put(key, Controls.toggle(box, title, on -> change(key, on ? 1 : 0)));
    }

    private void slider(LinearLayout box, String key, String title, int min, int max, int step) {
        TextView caption = new TextView(activity);
        caption.setTextColor(activity.getColor(R.color.secondary_text));
        box.addView(caption);
        SeekBar bar = new SeekBar(activity);
        bar.setMin(min / step);
        bar.setMax(max / step);
        bar.setMinHeight(Controls.size(box, R.dimen.size_touch));
        IntConsumer describe = progress -> {
            caption.setText(title + ": " + label(key, progress * step));
            bar.setStateDescription(label(key, progress * step));
        };
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean dragging;

            @Override public void onProgressChanged(SeekBar b, int progress, boolean user) {
                describe.accept(progress);
                if (user && !dragging) save(progress); // Keyboard or accessibility service.
            }

            @Override public void onStartTrackingTouch(SeekBar b) { dragging = true; }

            @Override public void onStopTrackingTouch(SeekBar b) {
                dragging = false;
                save(b.getProgress());
            }

            private void save(int progress) {
                int value = progress * step;
                change(key, key.equals(GoogleSettings.HOLD) && value == GoogleSettings.STOCK_HOLD_MS ? 0 : value);
            }
        });
        bar.setContentDescription(title);
        box.addView(bar, -1, -2);
        sliders.put(key, value -> {
            if (bar.isPressed()) return; // Another option was saved while this one is dragged.
            bar.setProgress((key.equals(GoogleSettings.HOLD) && value == 0 ? GoogleSettings.STOCK_HOLD_MS : value) / step);
            describe.accept(bar.getProgress()); // No change event comes for the value it already has.
        });
        bars.put(key, bar);
    }

    private static String label(String key, int value) {
        if (key.equals(GoogleSettings.AREA)) return value == 0 ? tr("기본") : tr("위로 %s dp, 양옆 %s dp", value, 5 * value);
        return value + " ms" + (key.equals(GoogleSettings.HOLD) && value == GoogleSettings.STOCK_HOLD_MS ? tr(" (기본)") : "");
    }

    private void change(String key, int target) {
        if (!values.isEmpty() && values.get(key) != target) save.accept(key, target);
    }

    boolean render(String report) {
        Map<String, String> raw = GoogleSettings.parseGetprop(report);
        if (!raw.keySet().containsAll(GoogleSettings.KEYS)) {
            values = Map.of();
            notice.setText(tr("저장된 설정을 확인하지 못했습니다. 새로고침하세요."));
            return false;
        }
        values = GoogleSettings.effective(raw);
        notice.setText(tr("끄면 바로, 켜면 소프트 재부팅한 뒤 적용됩니다."));
        toggles.forEach((key, control) -> {
            String working = GoogleSettings.state(key, report, raw);
            Controls.label(control, titles.get(key) + (working == null ? "" : "\n" + working));
            control.setChecked(values.get(key) == 1);
        });
        sliders.forEach((key, show) -> show.accept(values.get(key)));
        return true;
    }

    /** SystemUI only lets the screen-off wake word open the assistant with one of these on. */
    boolean opensAssistant() {
        return values.isEmpty() || values.get(GoogleSettings.POWER_KEY) == 1 || values.get(GoogleSettings.CORNER_ASSIST) == 1;
    }

    /** Marks the setting whose status the main page just showed after a change. */
    void markReboot(String key, String report) {
        Map<String, String> raw = GoogleSettings.parseGetprop(report);
        if (!raw.keySet().containsAll(GoogleSettings.KEYS)) return;
        activity.needsReboot("google." + key.substring(GoogleSettings.PREFIX.length()), GoogleSettings.status(key, report, raw).reboot());
    }

    /** The switch of a setting, or null for a slider. */
    Switch control(String key) {
        return toggles.get(key);
    }

    void enable(Predicate<Integer> free) {
        toggles.forEach((key, control) -> control.setEnabled(!values.isEmpty() && free.test(card(key))));
        bars.forEach((key, bar) -> bar.setEnabled(!values.isEmpty() && free.test(card(key))));
    }
}
