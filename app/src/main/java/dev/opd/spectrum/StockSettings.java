package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import dev.opd.spectrum.google.HookTargets;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.function.BinaryOperator;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/** Everything Spectrum changes: what differs from the stock system, back to stock, and from a pause to how it was. */
final class StockSettings {
    private interface Read { String get() throws IOException, InterruptedException; }
    private interface Write { void set(String value) throws IOException, InterruptedException; }

    /** A setting the settings file leaves out. */
    private record Extra(String label, String stock, Read read, Write write) {}

    /** {@code unread} are the settings that didn't answer, with the reason; they are left alone. */
    record Now(Map<String, String> values, List<String> unread) {}

    /** One line of the question: a setting, or one kind of setting for all its apps. */
    record Row(String label, String detail, List<String> keys) {}

    private final Map<String, Extra> extras = new LinkedHashMap<>();
    private final Context context;
    private final RootControl root;
    private final UnaryOperator<String> name;
    /** What the pause turned off, by key. */
    private final SharedPreferences paused;
    /** "build": where a system update did it. "id": the last update everything was paused for. */
    private final SharedPreferences update;
    private final AudioStore audio;
    /** For low-latency audio: some app is on already, and the kept ones have to follow. */
    private static final String REST = "2";
    /** What turning on a setting outside the settings file needs, by key and value. */
    private static final Map<String, String> ACTIONS = Map.of("korean 1", "koreanset 1", "wakeword 1", "wakewordset enable",
            "dock 0", "dockset 0", "phone 1", "btphoneset on", "unlock 1", "wifiunlockset on", "ofrc 1", "ofrcset A");

    StockSettings(Context context, RootControl root) {
        this.context = context;
        this.root = root;
        name = pkg -> ToolsPanel.label(context, pkg);
        paused = context.getSharedPreferences("paused", Context.MODE_PRIVATE);
        update = context.getSharedPreferences("update_pause", Context.MODE_PRIVATE);
        audio = new AudioStore(context, root);
        SharedPreferences volume = context.getSharedPreferences(VolumeKeys.PREFS, Context.MODE_PRIVATE);
        toggle("korean", tr("한국어 보완"), "0", () -> lines("korean").contains("on"), on -> root.tool("koreanset " + (on ? 1 : 0)));
        toggle("wakeword", tr("화면 꺼짐 “Hey Google” 호출"), "0", () -> lines("wakeword").contains("on"),
                on -> root.tool("wakewordset " + (on ? "enable" : "disable")));
        toggle("dock", tr("작업 표시줄 앱 검색 아이콘"), "1", () -> lines("dock").contains("on"), on -> root.tool("dockset " + (on ? 1 : 0)));
        toggle("font", tr("시스템 글꼴"), "0", () -> root.overlay("font status", null).startsWith("active"),
                on -> root.overlay("font " + (on ? "on" : "off"), null));
        toggle("lhdc", tr("LHDC v3 허용 목록"), "0", () -> root.overlay("lhdc status", null).startsWith("active"),
                on -> root.overlay("lhdc " + (on ? "on" : "off"), null));
        toggle("ofrc", context.getString(R.string.ofrc_title), "0", () -> !KeptList.used(root.tool("ofrc")).isEmpty(), on -> KeptList.GAMES.set(context, root, on));
        toggle("phone", tr("전화 문자 연동"), "0", () -> !KeptList.used(root.tool("btphone")).isEmpty(), on -> KeptList.PHONE.set(context, root, on));
        extras.put("audio", new Extra(tr("앱별 저지연 오디오"), "0", () -> audio.load().changes().isEmpty() ? "0" : "1", value -> audio.set(!value.equals("0"))));
        extras.put("steps", new Extra(tr("미세 볼륨"), "0", () -> "" + volume.getInt("steps", 0),
                value -> volume.edit().putInt("steps", Integer.parseInt(value)).apply()));
        toggle("block", tr("볼륨 올림 키 차단"), "0", () -> volume.getBoolean("block", false), on -> volume.edit().putBoolean("block", on).apply());
        extras.put("floor", new Extra(tr("GPU 최소 클럭"), "" + Gpu.AUTO, () -> "" + gpu().gpu().floor(), value -> {
            RootControl.State state = gpu();
            int floor = Integer.parseInt(value);
            if (floor != Gpu.AUTO && !state.gpu().rates().contains(floor)) throw new IOException(tr("이 클럭을 더는 쓸 수 없습니다."));
            root.change(state, floor);
        }));
        extras.put("ifpc", new Extra(tr("프레임 간 절전(IFPC)"), "1", () -> {
            int saved = gpu().gpu().ifpc();
            if (saved < 0) throw new IOException(tr("상태를 확인하지 못했습니다."));
            return "" + saved;
        }, value -> root.toggleIfpc(gpu().gpu()))); // Only asked for when it has to change.
        toggle("wifi", tr("Wi-Fi 저지연 모드"), "0", () -> root.tool("wifi status").equals("4"), on -> root.tool("wifi " + (on ? "enabled" : "disabled")));
        toggle("unlock", tr("신뢰 Wi-Fi 잠금 해제"), "0", () -> !KeptList.used(root.tool("wifiunlock")).isEmpty(), on -> KeptList.WIFI.set(context, root, on));
        toggle("ota", tr("시스템 업데이트 막기"), "0", () -> lines("ota").contains("on"), on -> root.tool("otaset " + (on ? 1 : 0)));
    }

    private interface IsOn { boolean get() throws IOException, InterruptedException; }
    private interface TurnOn { void set(boolean on) throws IOException, InterruptedException; }

    private void toggle(String key, String label, String stock, IsOn read, TurnOn write) {
        extras.put(key, new Extra(label, stock, () -> read.get() ? "1" : "0", value -> write.set(value.equals("1"))));
    }

    private List<String> lines(String action) throws IOException, InterruptedException {
        return List.of(root.tool(action).split("\n"));
    }

    private RootControl.State gpu() throws IOException, InterruptedException {
        RootControl.State state = root.inspect();
        if (state.gpu() == null) throw new IOException(state.note());
        return state;
    }

    Now read() throws IOException, InterruptedException {
        Map<String, String> values = new TreeMap<>(SettingsBackup.read(root.tool("saved")));
        List<String> unread = new ArrayList<>();
        List<Callable<String>> reads = new ArrayList<>();
        extras.values().forEach(extra -> reads.add(extra.read::get));
        Iterator<Future<String>> results = RootControl.together(reads).iterator();
        for (Map.Entry<String, Extra> extra : extras.entrySet()) {
            try {
                values.put(extra.getKey(), results.next().get());
            } catch (ExecutionException e) {
                if (!(e.getCause() instanceof IOException)) throw new IllegalStateException(e.getCause());
                unread.add(extra.getValue().label + ": " + e.getCause().getMessage());
            }
        }
        return new Now(values, unread);
    }

    private String stock(String key, String now) {
        Extra extra = extras.get(key);
        return extra != null ? extra.stock : SettingsBackup.stock(key, now);
    }

    /** Stock values for {@code chosen}; everything else as it is. */
    Map<String, String> off(Map<String, String> now, Predicate<String> chosen) {
        return off(now, key -> chosen.test(key) && !idle(key), this::stock);
    }

    /** Saved, but without effect while the accessibility service is off; the overview counts it as off too. */
    boolean idle(String key) {
        return (key.equals("steps") || key.equals("block")) && !VolumeKeys.enabled(context);
    }

    static Map<String, String> off(Map<String, String> now, Predicate<String> chosen, BinaryOperator<String> stock) {
        Map<String, String> target = new TreeMap<>(now);
        now.forEach((key, was) -> {
            if (!chosen.test(key)) return;
            String value = stock.apply(key, was);
            if (value == null) target.remove(key); else target.put(key, value);
        });
        return target;
    }

    /** What the pause turned off and nobody has changed since, as it was. */
    static Map<String, String> back(Map<String, String> now, Map<String, String> stock, Map<String, String> paused) {
        Map<String, String> target = new TreeMap<>(now);
        paused.forEach((key, value) -> { if (Objects.equals(now.get(key), stock.get(key))) target.put(key, value); });
        return target;
    }

    Map<String, String> back(Map<String, String> now) {
        Map<String, String> saved = new TreeMap<>();
        paused.getAll().forEach((key, value) -> saved.put(key, String.valueOf(value)));
        Map<String, String> target = back(now, off(now, key -> true, this::stock), saved);
        // One app switched on by hand since doesn't stand for the others.
        if (saved.containsKey("audio") && "1".equals(now.get("audio")) && audio.kept() > 0) target.put("audio", REST);
        return target;
    }

    /** Every Vector target the changes need. */
    Set<String> targets(Map<String, String> now, Map<String, String> target) {
        return targets(now, target, KoreanApps.off(KoreanApps.skipped(context)));
    }

    /** {@code korean}: the hooks that stay off with the apps left out of the Korean texts. */
    static Set<String> targets(Map<String, String> now, Map<String, String> target, String korean) {
        Set<String> targets = SettingsBackup.targets(now, target);
        ACTIONS.forEach((on, action) -> {
            String key = on.substring(0, on.length() - 2), value = on.substring(on.length() - 1);
            if (value.equals(target.get(key)) && !value.equals(now.get(key))) targets.addAll(HookTargets.of(key.equals("korean") ? action + korean : action));
        });
        return targets;
    }

    /** How many features the pause remembers, counted like the overview does. */
    int remembered() {
        return remembered(key -> false);
    }

    /** The same without those that are {@code on} again. */
    int remembered(Predicate<String> on) {
        return (int) paused.getAll().keySet().stream().map(SettingsBackup::feature).distinct().filter(on.negate()).count();
    }

    String title(String feature) {
        Extra extra = extras.get(feature);
        return extra != null ? extra.label : SettingsBackup.title(feature);
    }

    /** ColorOS has it on, so off is what Spectrum changes. */
    boolean reversed(String feature) {
        return extras.containsKey(feature) && extras.get(feature).stock.equals("1");
    }

    boolean audioOn() throws IOException, InterruptedException {
        return extras.get("audio").read.get().equals("1");
    }

    boolean paused() {
        return remembered() > 0;
    }

    boolean pausedByUpdate() {
        return paused() && update.contains("build");
    }

    /** The update is installed, but the old system is still running. */
    boolean updateWaits() {
        return pausedByUpdate() && Build.DISPLAY.equals(update.getString("build", ""));
    }

    void byUser() {
        update.edit().remove("build").apply();
    }

    /** {@code failed} is what may still be on, with the reason. */
    record Paused(int count, List<String> failed) {}

    /**
     * Pauses everything without asking, on top of what is paused already. {@code id} is the installed update: once that is
     * done for it, what the user turns on again stays on. Null pauses in any case.
     */
    Paused pauseForUpdate(String id, SettingsBackup.Root device) throws IOException, InterruptedException {
        if (id != null && id.equals(update.getString("id", ""))) return new Paused(0, List.of());
        Now read = read();
        Map<String, String> now = read.values(), target = off(now, key -> true);
        List<String> failed = new ArrayList<>(read.unread());
        int count = count(now, target);
        if (count > 0) {
            remember(back(now), target);
            update.edit().putString("build", Build.DISPLAY).apply();
            failed.addAll(apply(now, target, device));
            settle();
        }
        if (id != null && failed.isEmpty()) update.edit().putString("id", id).apply();
        return new Paused(count, failed);
    }

    /** What {@code features} had before the pause, so that it doesn't come back with the rest. */
    static void forget(Context context, String... features) {
        SharedPreferences.Editor edit = context.getSharedPreferences("paused", Context.MODE_PRIVATE).edit();
        for (String feature : features) edit.remove(feature);
        edit.apply();
    }

    /** Only what is still off and was on before. */
    void settle() throws IOException, InterruptedException {
        if (!paused()) return;
        Map<String, String> after = read().values();
        remember(back(after), after);
    }

    /** Saved before anything changes, so nothing is forgotten if the app ends halfway. With the same map twice it only forgets. */
    void remember(Map<String, String> now, Map<String, String> target) throws IOException {
        SharedPreferences.Editor edit = paused.edit().clear();
        now.forEach((key, value) -> { if (!value.equals(target.getOrDefault(key, ""))) edit.putString(key, value); });
        if (!edit.commit()) throw new IOException(tr("지금 상태를 저장하지 못해 바꾸지 않았습니다."));
    }

    List<Row> rows(Map<String, String> now, Map<String, String> target) {
        List<Row> rows = SettingsBackup.rows(now, target, name);
        extras.forEach((key, extra) -> {
            String from = now.get(key), to = target.get(key);
            if (!Objects.equals(from, to)) rows.add(new Row(extra.label, (from == null ? "" : shown(key, from) + " → ") + shown(key, to), List.of(key)));
        });
        return rows;
    }

    private static String shown(String key, String value) {
        return switch (key) {
            case "floor" -> MainActivity.label(Integer.parseInt(value));
            case "steps" -> value.equals("0") ? tr("끔") : tr("%s단계", value);
            case "audio" -> value.equals(REST) ? tr("꺼 둔 앱까지 켬") : value.equals("1") ? tr("켬") : tr("끔");
            default -> value.equals("1") ? tr("켬") : tr("끔");
        };
    }

    /** One after another; returns what failed and why. */
    int count(Map<String, String> now, Map<String, String> target) {
        return SettingsBackup.changes(now, target).size()
                + (int) extras.keySet().stream().filter(key -> !Objects.equals(now.get(key), target.get(key))).count();
    }

    List<String> apply(Map<String, String> now, Map<String, String> target, SettingsBackup.Root device) throws IOException, InterruptedException {
        root.many(true);
        try {
            return applyAll(now, target, device);
        } finally {
            root.many(false);
        }
    }

    private List<String> applyAll(Map<String, String> now, Map<String, String> target, SettingsBackup.Root device) throws IOException, InterruptedException {
        List<String> failed = new ArrayList<>(SettingsBackup.apply(now, target, Set.of(), name, device).failed());
        for (Map.Entry<String, Extra> entry : extras.entrySet()) {
            String value = target.get(entry.getKey());
            Extra extra = entry.getValue();
            if (Objects.equals(now.get(entry.getKey()), value)) continue;
            device.changing(List.of(entry.getKey()));
            try {
                extra.write.set(value);
                if (!(value.equals(REST) ? "1" : value).equals(extra.read.get())) throw new IOException(tr("바꾼 값이 유지되지 않았습니다."));
            } catch (IOException e) {
                failed.add(extra.label + ": " + e.getMessage());
            }
        }
        return failed;
    }
}
