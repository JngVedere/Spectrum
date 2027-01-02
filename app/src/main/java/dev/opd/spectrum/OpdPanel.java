package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;
import static dev.opd.spectrum.OpdSetting.*;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** OpdCTS shares Spectrum's navigation, worker and root checks, not its feature presets. */
final class OpdPanel {
    static final String BASE_VERSION = "0.6.0";
    final HostActivity activity;
    final RootControl root;
    final SharedPreferences originals;
    final OpdStyle style;
    private final Map<OpdSetting, Switch> switches = new EnumMap<>(OpdSetting.class);
    /** The values to choose from, the line below them, and its note. */
    private record Choice(List<TextView> chips, TextView below, List<String> values, String note, boolean always) {}
    private final Map<OpdSetting, Choice> scales = new EnumMap<>(OpdSetting.class);
    private final Map<OpdSetting, SeekBar> levels = new EnumMap<>(OpdSetting.class);
    OpdStyle.Status access;
    TextView restore;
    View nameAction;
    OpdScalePicker resolution;
    /** A change, or with nothing in {@code shown} a read of everything. The page shows {@code shown} from the tap on, before it is saved. */
    private record Request(Map<OpdSetting, String> shown, Boolean reading, boolean restoring) {}
    private final Deque<Request> waiting = new ArrayDeque<>();
    private Request running;
    private Map<OpdSetting, String> current = Map.of();
    private boolean ready;

    static boolean page(int tab) {
        return tab == R.id.opdTab || tab == R.id.opdToolsTab || tab == R.id.opdGuardTab || tab == R.id.opdAdvancedTab;
    }

    OpdPanel(HostActivity activity, RootControl root) {
        this.activity = activity;
        this.root = root;
        this.originals = activity.getSharedPreferences(OpdStore.ORIGINALS, 0);
        this.style = new OpdStyle(activity);
        new OpdPages(this).build();
    }

    LinearLayout page(int id, int name) {
        LinearLayout page = activity.findViewById(id);
        style.heading(page, activity.getString(name), () -> show(""));
        return page;
    }

    /** A switch of its own with a divider above. */
    LinearLayout switchRow(LinearLayout parent, OpdSetting key, boolean warn) {
        LinearLayout box = style.option(parent);
        switchIn(box, key);
        if (warn) style.warning(box, tr(OpdLink.WARNING));
        return box;
    }

    /** A switch inside an existing option box, such as one with a slider below. */
    void switchIn(LinearLayout box, OpdSetting key) {
        if (key == READING) switches.put(key, style.toggle(box, tr(key.title), on -> queue(new Request(
                on ? Map.of(COLOR, "0", READING, "1") : Map.of(READING, "0"), on, false))));
        else switches.put(key, style.toggle(box, tr(key.title), on -> run(Map.of(key, on ? key.on() : key.off()), false)));
    }

    /** The white point strength slider, inside the WHITE option box. */
    void sliderIn(LinearLayout box) {
        SeekBar bar = new SeekBar(style.context);
        bar.setMinHeight(Controls.size(box, R.dimen.size_touch));
        bar.setContentDescription(tr(WHITE_LEVEL.title));
        bar.setMax(90);
        levels.put(WHITE_LEVEL, bar);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean dragging;

            @Override public void onProgressChanged(SeekBar b, int progress, boolean user) {
                if (!user) return;
                describe(sliderValue(progress));
                if (!dragging) save(progress); // Keyboard or accessibility service.
            }

            @Override public void onStartTrackingTouch(SeekBar b) { dragging = true; }

            @Override public void onStopTrackingTouch(SeekBar b) {
                dragging = false;
                save(b.getProgress());
            }

            private void save(int progress) {
                String value = sliderValue(progress);
                if (!value.equals(stored(WHITE_LEVEL))) run(Map.of(WHITE_LEVEL, value), false);
            }
        });
        box.addView(bar, -1, -2);
    }

    /** Chips of fixed values. */
    void choice(LinearLayout parent, OpdSetting key, List<String> values, String note, boolean always) {
        List<String> labels = values.stream().map(value -> choiceLabel(key, value)).toList();
        TextView below = style.text("", 14, style.secondary);
        List<TextView> chips = style.choices(parent, tr(key.title), below, labels, index -> {
            String value = values.get(index);
            if (!value.equals(stored(key))) run(Map.of(key, value), false);
        });
        scales.put(key, new Choice(chips, below, List.copyOf(values), note, always));
    }

    /** Chips of the display's supported refresh rates, written the widget's way. */
    void rateChoice(LinearLayout parent) {
        int[] rates = OpdWidget.deviceSupportedRates(activity);
        List<String> values = new ArrayList<>(), labels = new ArrayList<>();
        for (int hz : rates) {
            values.add(OpdRefreshRate.modeForHz(hz));
            labels.add(OpdRefreshRate.label(hz));
        }
        TextView below = style.text("", 14, style.secondary);
        List<TextView> chips = style.choices(parent, tr(RATE.title), below, labels, index -> {
            if (rates[index] != currentRate()) run(Map.of(RATE, values.get(index)), false);
        });
        scales.put(RATE, new Choice(chips, below, List.copyOf(values), "", true));
    }

    private static String choiceLabel(OpdSetting key, String value) {
        return switch (key.name() + " " + value) {
            case "STARTUP null" -> tr("기본값");
            case "DARK_BACK 0.0" -> tr("0.0 (순수 블랙)");
            case "DARK_BACK 8.0" -> tr("8.0 (중간)");
            case "DARK_BACK 20.0" -> tr("20.0 (부드러움)");
            case "DARK_TEXT 100.0" -> tr("100 (기본)");
            case "DARK_TEXT 88.0" -> tr("88 (완화)");
            case "DARK_TEXT 80.0" -> tr("80 (저휘도)");
            default -> key.label(value);
        };
    }

    LinearLayout linkRow(LinearLayout parent, String title, Intent intent) {
        return style.action(parent, title, null, () -> open(intent));
    }

    boolean canOpen(OpdLink link) {
        return activity.getPackageManager().resolveActivity(link.intent(), PackageManager.ResolveInfoFlags.of(0)) != null;
    }

    /** A hidden page, only where this firmware has it. */
    void opdLinkRow(LinearLayout parent, OpdLink link) {
        if (!canOpen(link)) return;
        LinearLayout row = style.action(parent, tr(link.title), null, () -> open(link.intent()));
        if (link.risky) style.warning(row, tr(OpdLink.WARNING));
    }

    private void open(Intent intent) {
        try {
            activity.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(activity, tr("이 기기에서 해당 설정을 열 수 없습니다."), Toast.LENGTH_SHORT).show();
        }
    }

    void rename() {
        if (!nameReady()) return;
        String saved = current.get(NAME);
        String global = saved == null || "null".equals(saved) ? current.get(NAME_GLOBAL) : saved;
        final String start = global == null || "null".equals(global) ? "" : global;
        new Popup(activity, style, tr("기기 이름 변경"))
                .field(tr("온라인 인증 없이 바꿉니다. 블루투스와 핫스팟 이름도 함께 바뀝니다."), "", start, tr("변경"), 64, text -> {
                    if (text.isEmpty()) return tr("이름을 입력하세요.");
                    if (text.equals("null") || !OpdSetting.validName(text)) return tr("1~64자, 앞뒤 공백·제어 문자·맨 앞 '-'는 쓸 수 없습니다.");
                    if (!ready) return tr("설정값을 확인하지 못했습니다.");
                    Map<OpdSetting, String> target = new LinkedHashMap<>();
                    for (OpdSetting key : List.of(NAME, NAME_GLOBAL, NAME_BLUETOOTH, NAME_TETHER)) target.put(key, text);
                    run(target, false);
                    return null;
                }).show();
    }

    private boolean nameReady() {
        if (!ready) return false;
        for (OpdSetting key : OpdSetting.parts(NAME)) if (!current.containsKey(key)) return false;
        return true;
    }

    private static String sliderValue(int progress) {
        return String.format(Locale.ROOT, "%.2f", progress / 100.0);
    }

    private static int sliderProgress(String value) {
        return Math.max(0, Math.min(90, Math.round(Float.parseFloat(value) * 100)));
    }

    private void describe(String value) {
        String text = value == null ? tr("미확인") : WHITE_LEVEL.label(value) + (value.equals(WHITE_LEVEL.fallback) ? tr(" (기본)") : "");
        Switch toggle = switches.get(WHITE);
        if (toggle != null) style.label(toggle, tr(WHITE.title), tr("강도: %s", text), 12);
        SeekBar bar = levels.get(WHITE_LEVEL);
        if (bar != null) bar.setStateDescription(text);
    }

    /** Current values with the running and waiting choices drawn over them. */
    private Map<OpdSetting, String> effective() {
        Map<OpdSetting, String> values = new EnumMap<>(OpdSetting.class);
        values.putAll(current);
        if (running != null) values.putAll(running.shown);
        for (Request request : waiting) values.putAll(request.shown);
        return values;
    }

    private static String stored(Map<OpdSetting, String> values, OpdSetting key) {
        String raw = values.get(key);
        return "null".equals(raw) ? key.fallback : raw;
    }

    /** The value in effect, or null while unknown. */
    private String stored(OpdSetting key) {
        return stored(effective(), key);
    }

    private int currentRate() {
        Map<OpdSetting, String> values = effective();
        if (!values.containsKey(RATE)) return OpdRefreshRate.UNKNOWN;
        return OpdRefreshRate.hzForMode(stored(values, RATE));
    }

    /** The changed settings to choose from, all chosen at first. */
    void restore() {
        List<OpdSetting> keys = saved(), chosen = new ArrayList<>(keys);
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        Popup popup = new Popup(activity, style, tr("원복할 옵션 선택")).note(tr("선택한 항목을 처음 변경하기 전의 값으로 되돌립니다.")).view(list).cancel()
                .primary("", () -> {
                    Map<OpdSetting, String> before = new EnumMap<>(OpdSetting.class);
                    for (OpdSetting owner : chosen) before.putAll(originals(OpdSetting.parts(owner).toArray(new OpdSetting[0])));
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
            Map<OpdSetting, String> values = originals(OpdSetting.parts(key).toArray(new OpdSetting[0]));
            style.label(row, tr(key.title), tr("원래 값: %s", label(key, values)), 13);
            rows.put(key, row);
        }
        sync.run();
        popup.show();
    }

    private List<OpdSetting> saved() {
        List<OpdSetting> owners = new ArrayList<>();
        for (OpdSetting key : current.keySet()) {
            OpdSetting owner = key.owner();
            if (owners.contains(owner) || !originals.contains(owner.key)) continue;
            if (!current.keySet().containsAll(OpdSetting.parts(owner))) continue; // A correction we don't know is left alone.
            owners.add(owner);
        }
        return owners;
    }

    /** The values from before the first change, of those that were changed. */
    private Map<OpdSetting, String> originals(OpdSetting... keys) {
        return OpdStore.originals(OpdStore.store(originals), keys);
    }

    private static String label(OpdSetting key, Map<OpdSetting, String> values) {
        return key == READING && READING.on().equals(values.get(key)) && !gray(values) && values.containsKey(COLOR)
                ? tr("다른 색 보정") : key.label(values.get(key));
    }

    void open(boolean supported) {
        ready = supported;
        resolution.enable(supported);
        if (!ready) {
            waiting.clear();
            current = Map.of();
            show("");
        } else run(Map.of(), false);
    }

    /** Writes all of {@code target} or, as far as possible, none of it. Without a target it only reads. */
    private void run(Map<OpdSetting, String> target, boolean restoring) {
        queue(new Request(target, null, restoring));
    }

    private void queue(Request request) {
        if (!ready) return;
        if (!current.keySet().containsAll(request.shown.keySet())) { show(tr("설정값을 확인하지 못했습니다.")); return; }
        waiting.removeIf(earlier -> earlier.shown.keySet().equals(request.shown.keySet())); // Only the last choice counts.
        waiting.add(request);
        next();
        show("");
    }

    private void next() {
        while (running == null && ready && !waiting.isEmpty()) {
            Request request = waiting.removeFirst();
            if (request.reading != null) {
                Map<OpdSetting, String> target = OpdSetting.reading(request.reading, originals(READING, COLOR));
                request = new Request(target, null, !request.reading && target.size() > 1);
            }
            if (!request.shown.isEmpty() && !request.restoring && current.entrySet().containsAll(request.shown.entrySet())) continue;
            if (!current.keySet().containsAll(request.shown.keySet())) { show(tr("설정값을 확인하지 못했습니다.")); continue; }
            Map<OpdSetting, String> before = current;
            running = request;
            start(request, before);
        }
    }

    private void start(Request request, Map<OpdSetting, String> before) {
        Map<OpdSetting, String> target = request.shown;
        RootControl.WORK.execute(() -> {
            String message = "";
            OpdStore.Backend backend = OpdStore.backend(root);
            try {
                if (target.containsKey(RATE) && !request.restoring) {
                    OpdStore.RateResult rate = OpdStore.setRefreshRate(OpdStore.store(originals), OpdStore.widgetStore(activity), backend,
                            OpdRefreshRate.hzForMode(target.get(RATE)));
                    if (rate.change() == OpdRefreshRate.Change.FAILED) throw new IOException(rate.error());
                } else {
                    if (target.containsKey(RATE) && !OpdStore.releaseRefresh(OpdStore.widgetStore(activity), backend))
                        throw new IOException(tr("강제한 주사율을 풀지 못했습니다. 다시 시도하세요."));
                    OpdStore.apply(OpdStore.store(originals), backend, target, before, request.restoring);
                }
            } catch (IOException | InterruptedException error) {
                message = error.getMessage() == null ? tr("설정값을 확인하지 못했습니다.") : error.getMessage();
            }
            Map<OpdSetting, String> read = Map.of();
            try {
                if (target.isEmpty()) read = root.opdAll();
                else {
                    read = new EnumMap<>(before);
                    read.keySet().removeAll(target.keySet());
                    read.putAll(root.opd(List.copyOf(target.keySet())));
                    if (message.isEmpty() && !read.entrySet().containsAll(target.entrySet())) message = tr("변경한 설정이 유지되지 않았습니다.");
                    // A switch or a chip already shows its new value.
                    if (message.isEmpty() && (request.restoring || target.containsKey(NAME))) message = tr("적용했습니다.");
                }
            } catch (IOException | InterruptedException error) {
                message = tr("설정값을 확인하지 못했습니다.");
            }
            if (target.containsKey(RATE)) OpdWidget.refresh(activity);
            if (!target.isEmpty()) OpdWidget.changed(activity, target.containsKey(DIM), target.containsKey(READING) || target.containsKey(COLOR));
            String result = message;
            Map<OpdSetting, String> report = read;
            activity.runOnUiThread(() -> {
                running = null;
                if (activity.isDestroyed() || !ready) return;
                current = report;
                next();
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
        boolean nameOn = nameReady();
        Controls.enable(nameAction, nameOn);
        nameAction.setAlpha(nameOn ? 1 : .45f);
        Map<OpdSetting, String> view = ready ? effective() : current;
        switches.forEach((key, toggle) -> {
            String raw = key == READING && !current.containsKey(COLOR) ? null : current.get(key);
            toggle.setEnabled(ready && raw != null);
            toggle.setChecked(key == READING ? gray(view) : key.on().equals(stored(view, key)));
            String shown = view.get(key);
            if (key == READING) style.label(toggle, tr(key.title), raw == null ? tr("미확인") : tr("화면을 흑백으로 바꿉니다. 끄면 쓰던 색 보정으로 돌아갑니다."), 12);
            else if (key != WHITE) style.label(toggle, tr(key.title), raw == null ? tr("미확인") : style.compact() ? null : key.key + "  ·  " + tr("현재: %s", shown == null ? tr("미확인") : key.label(shown)), 14);
        });
        scales.forEach((key, choice) -> {
            String raw = current.get(key), value = stored(view, key), shown = view.get(key);
            int chosen = value == null ? -1 : choice.values.indexOf(value);
            for (View chip : choice.chips) chip.setEnabled(ready && raw != null);
            style.choose(choice.chips, chosen);
            if (key == RATE) { rateNote(choice, view); return; }
            String now = shown == null ? tr("미확인") : key.label(shown);
            String detail = tr("현재: %s", now);
            choice.below.setText(choice.note.isEmpty() ? detail : choice.note + "  ·  " + detail);
            choice.below.setVisibility(choice.always || !style.compact() || chosen < 0 ? View.VISIBLE : View.GONE);
        });
        levels.forEach((key, bar) -> {
            String raw = current.get(key), value = stored(view, key);
            bar.setEnabled(ready && raw != null);
            describe(raw == null ? null : value);
            if (raw != null && value != null && !bar.isPressed()) bar.setProgress(sliderProgress(value));
        });
    }

    private void rateNote(Choice choice, Map<OpdSetting, String> view) {
        int hz = view.containsKey(RATE) ? OpdRefreshRate.hzForMode(stored(view, RATE)) : OpdRefreshRate.UNKNOWN;
        String text;
        int color = style.secondary;
        if (!current.containsKey(RATE) || !view.containsKey(RATE)) text = tr("현재 선택: %s", tr("미확인"));
        else if (hz == 90) {
            text = tr("⚠ 90Hz를 지원하지 않는 앱에서 부자연스러운 움직임을 보일 수 있습니다.");
            color = style.warning;
        } else if (hz == 144) {
            text = screenMode()
                    ? tr("⚠ 기기의 발열량과 배터리 소모량이 많아집니다.")
                    : tr("⚠ 게임 등 지원 앱에서만 144Hz로 동작하며 발열·배터리 소모가 많아집니다.");
            color = style.warning;
        } else text = tr("현재 선택: %s", OpdRefreshRate.label(hz));
        choice.below.setText(text);
        choice.below.setTextColor(color);
        choice.below.setVisibility(View.VISIBLE);
    }

    private static boolean screenMode() {
        return "OPD2515".equals(android.os.Build.MODEL) && android.os.Build.VERSION.SDK_INT == 37;
    }
}
