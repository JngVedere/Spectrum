package dev.opd.spectrum;

import static dev.opd.spectrum.Features.app;
import static dev.opd.spectrum.Features.kind;
import static dev.opd.spectrum.Lang.tr;

import dev.opd.spectrum.google.HookTargets;
import dev.opd.spectrum.google.NetflixPresets;

import java.io.IOException;
import java.util.*;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Spectrum's saved switches as a file and back. Only the keys listed in {@link Features} leave or enter the device, and a file
 * never reaches setprop: every change goes through the same root action as its switch, which also restarts what it has to.
 */
final class SettingsBackup {
    private SettingsBackup() {}

    /** Runs one root action; "gset key value" is a Google setting. */
    interface Root {
        String tool(String action) throws IOException, InterruptedException;
        /** The settings the next action is for. */
        default void changing(List<String> keys) {}
    }

    /** {@code skipped} are apps that aren't installed; {@code failed} is a label and the reason. */
    record Result(int done, List<String> failed, Set<String> skipped) {}

    static final int MAX_BYTES = 256 * 1024;
    private static final String PREFIX = "persist.spectrum.", FORMAT = "spectrum-settings";
    private static final int VERSION = 1;
    /** Removed keys that older backup files may still carry. */
    private static final Set<String> RETIRED = Set.of("qs.vertical", "gpu.reset");

    /** The saved row for a key on this ROM, or null. */
    private static Features.Saved saved(String key) {
        Features.Feature feature = Features.ALL.get(key);
        return feature == null || feature.saved() == null || (feature.rom() == Features.Rom.GLOBAL && !Features.shows(key)) ? null : feature.saved();
    }

    static boolean valid(String key, String value) {
        if (value.length() > 255) return false;
        // These two also refuse the same icon or place twice, as the root action does.
        if (key.startsWith("bar.")) return BarOptions.valid(key.substring(4), value);
        if (key.equals("bt.slots")) return CodecSlots.valid(value);
        Features.Saved item = saved(key);
        if (item != null) return item.values().matcher(value).matches();
        return app(key) != null && Features.ALL.get(kind(key)).perApp().contains(value);
    }

    /** Every switch, and each kind of app setting as one. A choice, or an app left out of root hiding, is no feature of its own. */
    static Set<String> features() {
        Set<String> keys = new TreeSet<>();
        for (String key : Features.ALL.keySet()) {
            Features.Saved item = saved(key);
            if ((item != null && !item.choice()) || Features.ALL.get(key).perApp() != null) keys.add(key);
        }
        keys.remove("hide");
        return keys;
    }

    private static String featureLabel(String key, Features.Saved item) {
        return !Firmware.china() && key.equals("widgets") ? tr("Shelf에 앱 위젯") : tr(item.label());
    }

    static String title(String feature) {
        if (feature.equals("capsule") || feature.equals("cutout")) return kindLabel(feature); // It has a card of its own.
        Features.Saved item = saved(feature);
        return item != null ? featureLabel(feature, item) : feature.equals("pen") ? kindLabel(feature) : tr("앱별 %s", kindLabel(feature)); // The pen has a card of its own.
    }

    /** Whether Spectrum changes it, on this device or for any app. */
    static boolean on(Map<String, String> values, String feature) {
        Features.Feature row = Features.ALL.get(feature);
        if (row != null && row.perApp() != null) return values.keySet().stream().anyMatch(key -> kind(key).equals(feature));
        return !Objects.equals(values.get(feature), stock(feature, values.get(feature)));
    }

    /** What differs from {@code stock}, for a report anyone can read: keys and values, but only how many apps have a setting of their own. */
    static String brief(Map<String, String> now, Map<String, String> stock) {
        Map<String, Integer> apps = new TreeMap<>();
        List<String> on = new ArrayList<>();
        now.forEach((key, value) -> {
            if (value.equals(stock.get(key))) return;
            if (app(key) != null) apps.merge(kind(key), 1, Integer::sum);
            else on.add(value.equals("1") ? key : key + "=" + (Features.PACKAGE.matcher(value).matches() ? "app" : value));
        });
        apps.forEach((kind, count) -> on.add(kind + " x" + count));
        return String.join(", ", on);
    }

    /** What the stock system has instead, or null for an app without a setting of its own. */
    static String stock(String key, String now) {
        Features.Feature row = Features.ALL.get(key);
        if ((row != null && row.saved() != null && row.saved().choice()) || kind(key).equals("hide")) return now;
        if (app(key) != null) return null;
        if (key.equals("leftpage") && !Firmware.china() && "none".equals(now)) return now; // ColorOS offers Discover and no page itself there.
        return key.equals("bt.ssc") || key.equals("bt.l2hc") ? "0" : saved(key).unset(); // Unset, Spectrum's codecs are on.
    }

    /** The changes as lines of a question: one for each switch and one for each kind of app setting. */
    static List<StockSettings.Row> rows(Map<String, String> now, Map<String, String> target, UnaryOperator<String> name) {
        List<StockSettings.Row> rows = new ArrayList<>();
        Map<String, List<String>> kinds = new TreeMap<>();
        for (String key : changes(now, target)) {
            if (app(key) != null) kinds.computeIfAbsent(kind(key), kind -> new ArrayList<>()).add(key);
            else rows.add(new StockSettings.Row(featureLabel(key, saved(key)), shown(key, now.get(key), name) + " → " + shown(key, target.get(key), name), List.of(key)));
        }
        kinds.forEach((kind, keys) -> rows.add(new StockSettings.Row(tr("앱별 %s %s개", kindLabel(kind), keys.size()),
                keys.stream().map(key -> name.apply(app(key))).collect(Collectors.joining(", ")), keys)));
        return rows;
    }

    /** Every switch, on or off, and each app's own settings, from the root report. A value nothing would accept is left out. */
    static Map<String, String> read(String report) throws IOException {
        String[] lines = report.split("\n");
        if (!lines[lines.length - 1].equals("end")) throw new IOException(tr("저장된 설정을 모두 읽지 못했습니다. 다시 시도하세요."));
        Map<String, String> raw = new HashMap<>(), values = new TreeMap<>();
        for (String line : lines) {
            int middle = line.indexOf("]: [");
            if (line.startsWith("[" + PREFIX) && middle > 0 && line.endsWith("]"))
                raw.put(line.substring(1 + PREFIX.length(), middle), line.substring(middle + 4, line.length() - 1));
        }
        for (String key : Features.ALL.keySet()) {
            Features.Saved item = saved(key);
            if (item == null) continue;
            String value = raw.getOrDefault(key, "");
            if (value.isEmpty()) value = item.unset();
            if (key.equals("netflix") && value.equals("1")) value = NetflixPresets.DEFAULT;
            if (value != null && valid(key, value)) values.put(key, value);
        }
        raw.forEach((key, value) -> { if (app(key) != null && valid(key, value)) values.put(key, value); });
        // 2 means Spectrum also chose 120 Hz, which goes away with the pen switch. Any other rate was chosen since.
        for (String key : List.copyOf(values.keySet()))
            if (values.get(key).equals("2") && kind(key).equals("pen") && !values.containsKey("rr." + app(key))) values.put(key, "1");
        settle(values);
        return values;
    }

    /** With "2" the rate belongs to the pen switch, so it isn't listed on its own. */
    private static void settle(Map<String, String> values) {
        for (String key : List.copyOf(values.keySet())) {
            if (!kind(key).equals("pen") || !values.get(key).equals("2")) continue;
            String rate = values.get("rr." + app(key));
            if ("3".equals(rate)) values.remove("rr." + app(key));
            else if (rate != null) values.put(key, "1");
        }
    }

    static String write(Map<String, String> values, String build) throws IOException {
        try {
            return new JSONObject().put("format", FORMAT).put("version", VERSION).put("build", build)
                    .put("settings", new JSONObject(values)).toString(2);
        } catch (JSONException e) {
            throw new IOException(tr("설정 파일을 만들지 못했습니다."), e);
        }
    }

    /** The settings in a file, without those this ROM hides. One unknown key or bad value refuses the whole file. */
    static Map<String, String> parse(String text) throws IOException {
        try {
            JSONObject file = new JSONObject(text);
            if (!FORMAT.equals(file.opt("format"))) throw new IOException(tr("Spectrum 설정 파일이 아닙니다."));
            if (!Integer.valueOf(VERSION).equals(file.opt("version")))
                throw new IOException(tr("이 버전의 Spectrum에서 읽을 수 없는 설정 파일입니다."));
            JSONObject settings = file.getJSONObject("settings");
            Map<String, String> values = new TreeMap<>();
            for (Iterator<String> keys = settings.keys(); keys.hasNext(); ) {
                String key = keys.next();
                if ((RETIRED.contains(key) || (Firmware.china() && !Features.shows(key))) && settings.get(key) instanceof String) continue;
                if (!(settings.get(key) instanceof String value) || !valid(key, value))
                    throw new IOException(tr("허용되지 않는 항목이 있어 아무것도 바꾸지 않았습니다: ") + key.substring(0, Math.min(60, key.length())));
                if (Features.shows(key)) values.put(key, value);
            }
            settle(values);
            return values;
        } catch (JSONException | StackOverflowError e) { // Deeply nested brackets overflow the parser.
            throw new IOException(tr("설정 파일을 읽을 수 없습니다. 파일이 손상됐을 수 있습니다."), e);
        }
    }

    /**
     * What the device should have after the file: its switches, and exactly its apps. A switch the file doesn't name and
     * an app that isn't installed keep what they have now; the latter are added to {@code skipped}.
     */
    static Map<String, String> target(Map<String, String> now, Map<String, String> file, Predicate<String> installed, Set<String> skipped) {
        Map<String, String> target = new TreeMap<>(now);
        target.keySet().removeIf(key -> app(key) != null);
        target.putAll(file);
        String power = file.get("power.app");
        if (power != null && !installed.test(power)) {
            skipped.add(power);
            for (String key : List.of("power.app", "power.double")) keep(now, target, key);
        }
        String knock = file.get("backtap");
        if (knock != null && BackTap.app(knock) && !installed.test(knock)) {
            skipped.add(knock);
            keep(now, target, "backtap");
        }
        for (String key : file.keySet()) {
            String app = app(key);
            if (app == null || installed.test(app)) continue;
            skipped.add(app);
            for (Features.Feature row : Features.ALL.values()) if (row.perApp() != null) keep(now, target, row.key() + "." + app);
        }
        return target;
    }

    static void keep(Map<String, String> now, Map<String, String> target, String key) {
        if (now.containsKey(key)) target.put(key, now.get(key));
        else target.remove(key);
    }

    /** The keys that differ, in the order they are applied. */
    static List<String> changes(Map<String, String> now, Map<String, String> target) {
        List<String> keys = new ArrayList<>();
        for (String key : Features.ALL.keySet()) if (saved(key) != null) keys.add(key);
        Set<String> apps = new TreeSet<>(now.keySet());
        apps.addAll(target.keySet());
        apps.removeIf(key -> app(key) == null);
        keys.addAll(apps);
        keys.removeIf(key -> Objects.equals(now.get(key), target.get(key)) || app(key) == null && !target.containsKey(key));
        return keys;
    }

    /** Every Vector target the changes need. */
    static Set<String> targets(Map<String, String> now, Map<String, String> target) {
        Set<String> targets = new LinkedHashSet<>();
        for (String key : changes(now, target)) {
            Features.Saved item = saved(key);
            if (item != null) targets.addAll(HookTargets.forRom(item.command() + " " + target.get(key)));
        }
        // The other app settings only need the system, which is added without asking.
        String capsules = capsules(now, target);
        if (capsules != null) targets.addAll(HookTargets.of(capsules));
        return targets;
    }

    /** The action for the apps with a capsule, which always takes the whole list, or null while it stays the same. */
    private static String capsules(Map<String, String> now, Map<String, String> target) {
        if (changes(now, target).stream().noneMatch(key -> kind(key).equals("capsule"))) return null;
        Map<String, String> apps = new TreeMap<>();
        target.forEach((key, value) -> { if (kind(key).equals("capsule")) apps.put(app(key), value); });
        return "capsuleset " + (apps.isEmpty() ? "clear" : BarOptions.apps(apps));
    }

    /** The action for the apps with cutout hiding, which always takes the whole list, or null while it stays the same. */
    private static String cutouts(Map<String, String> now, Map<String, String> target) {
        if (changes(now, target).stream().noneMatch(key -> kind(key).equals("cutout"))) return null;
        List<String> apps = new ArrayList<>();
        target.forEach((key, value) -> { if (kind(key).equals("cutout")) apps.add(app(key)); });
        Collections.sort(apps);
        return "cutoutset " + (apps.isEmpty() ? "clear" : String.join(",", apps));
    }

    /** The name of the switch a root action belongs to, or null if it isn't in the settings file. */
    static String option(String action) {
        for (String key : Features.ALL.keySet()) {
            Features.Saved item = saved(key);
            if (item != null && action.startsWith(item.command() + " ")) return featureLabel(key, item);
        }
        return null;
    }

    static String describe(String key, Map<String, String> now, Map<String, String> target, UnaryOperator<String> name) {
        return label(key, name) + ": " + shown(key, now.get(key), name) + " → " + shown(key, target.get(key), name);
    }

    private static String label(String key, UnaryOperator<String> name) {
        String app = app(key);
        if (app == null) return featureLabel(key, saved(key));
        return name.apply(app) + " · " + kindLabel(kind(key));
    }

    private static String kindLabel(String kind) {
        return switch (kind) {
            case "rr" -> tr("주사율");
            case "pen" -> tr("펜 저지연");
            case "hide" -> tr("루팅 숨기기");
            case "capsule" -> tr("알림 캡슐");
            case "cutout" -> tr("컷아웃 숨기기");
            default -> tr("백그라운드 유지");
        };
    }

    private static String shown(String key, String value, UnaryOperator<String> name) {
        if (value == null) return app(key) == null ? tr("없음") : key.startsWith("rr.") ? tr("자동") : key.startsWith("hide.") ? tr("기본") : tr("끔");
        if (key.startsWith("capsule.")) return value.equals("1") ? tr("모든 알림") : tr("진행 중인 알림");
        if (key.startsWith("bar.")) return BarOptions.label(key.substring(4), value);
        if (key.startsWith("rr.")) return DeviceOptions.HZ.get(Integer.parseInt(value)) + " Hz";
        return switch (key) {
            case "google.hold" -> value.equals("0") ? tr("기본") : value + " ms";
            case "google.delay" -> value + " ms";
            case "google.area" -> value.equals("0") ? tr("기본") : value + " dp";
            case "power.app" -> name.apply(value);
            case "backtap" -> BackTap.label(value, name);
            case "leftpage" -> switch (value) {
                case "google" -> "Google Discover";
                case "none" -> tr("사용 안 함");
                default -> LeftPage.widgets();
            };
            case "netflix" -> value.equals("0") ? tr("끔") : NetflixPresets.orDefault(value).label();
            case "volume.steps" -> value.equals("0") ? tr("끔") : tr("%s단계", value);
            default -> value.equals("0") ? tr("끔") : value.equals("2") ? tr("켬 (120 Hz 포함)") : tr("켬");
        };
    }

    /** Makes each change on its own, so one failure doesn't stop the rest, then compares with what was really saved. */
    static Result apply(Map<String, String> now, Map<String, String> target, Set<String> skipped, UnaryOperator<String> name, Root root)
            throws IOException, InterruptedException {
        List<String> changes = changes(now, target);
        Map<String, String> errors = new HashMap<>();
        for (String key : changes) {
            Features.Saved item = saved(key);
            if (item != null) attempt(root, item.command() + " " + target.get(key), List.of(key), errors);
            if (key.equals("power.app") && "0".equals(target.get("power.double")))
                attempt(root, "doubleset 0", List.of("power.double"), errors); // Picking the app switched it on.
        }
        for (String key : changes) if ("keep".equals(kind(key)))
            attempt(root, "keepset " + app(key) + (target.containsKey(key) ? " 1" : " 0"), List.of(key), errors);
        for (String key : changes) if ("hide".equals(kind(key)))
            attempt(root, "hideset " + app(key) + " " + target.getOrDefault(key, "clear"), List.of(key), errors);
        String capsules = capsules(now, target);
        if (capsules != null) attempt(root, capsules, changes.stream().filter(key -> kind(key).equals("capsule")).toList(), errors);
        String cutouts = cutouts(now, target);
        if (cutouts != null) attempt(root, cutouts, changes.stream().filter(key -> kind(key).equals("cutout")).toList(), errors);
        List<String> pens = changes.stream().filter(key -> kind(key).equals("pen")).toList();
        List<String> rates = changes.stream().filter(key -> kind(key).equals("rr")).toList();
        // A pen app only gets a rate of its own while none is set, so changed ones leave first and return after the rates.
        if (pens.stream().anyMatch(now::containsKey)) attempt(root, penset(now, pens), pens, errors);
        if (!rates.isEmpty()) try {
            Map<String, Integer> running = DeviceOptions.rates(root.tool("rates"));
            for (String key : rates)
                attempt(root, "rate " + app(key) + " " + running.getOrDefault(app(key), 0) + " " + target.getOrDefault(key, "0"), List.of(key), errors);
        } catch (IOException e) {
            for (String key : rates) errors.put(key, e.getMessage());
        }
        if (pens.stream().anyMatch(target::containsKey)) attempt(root, penset(target, List.of()), pens, errors);
        // An app without a rate just got 120 Hz; "1" means it had none.
        List<String> automatic = pens.stream().filter(key -> "1".equals(target.get(key)) && !target.containsKey("rr." + app(key))).toList();
        if (!automatic.isEmpty()) try {
            Map<String, Integer> running = DeviceOptions.rates(root.tool("rates"));
            for (String key : automatic) if (running.getOrDefault(app(key), 0) == 3) attempt(root, "rate " + app(key) + " 3 0", List.of(key), errors);
        } catch (IOException e) {
            for (String key : automatic) errors.put(key, e.getMessage());
        }
        Map<String, String> after = read(root.tool("saved"));
        List<String> failed = new ArrayList<>();
        for (String key : changes) if (!Objects.equals(after.get(key), target.get(key)))
            failed.add(label(key, name) + ": " + errors.getOrDefault(key, tr("저장된 값이 다릅니다.")));
            else if (errors.containsKey(key)) failed.add(label(key, name) + ": " + tr("저장했지만 확인이 필요합니다.") + " " + errors.get(key));
        return new Result(changes.size() - failed.size(), failed, skipped);
    }

    private static String penset(Map<String, String> values, List<String> without) {
        StringBuilder action = new StringBuilder("penset");
        for (String key : values.keySet()) if (kind(key).equals("pen") && !without.contains(key)) action.append(' ').append(app(key));
        return action.toString();
    }

    private static void attempt(Root root, String action, List<String> keys, Map<String, String> errors) throws InterruptedException {
        root.changing(keys);
        try {
            root.tool(action);
        } catch (IOException e) {
            for (String key : keys) errors.put(key, e.getMessage());
        }
    }
}
