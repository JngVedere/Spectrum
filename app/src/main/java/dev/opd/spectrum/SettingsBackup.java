package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import dev.opd.spectrum.google.GoogleSettings;
import dev.opd.spectrum.google.HookTargets;
import dev.opd.spectrum.google.NetflixPresets;

import java.io.IOException;
import java.util.*;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Spectrum's saved switches as a file and back. Only the keys listed here leave or enter the device, and a file never
 * reaches setprop: every change goes through the same root action as its switch, which also restarts what it has to.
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

    /** {@code values} are what tools.sh takes, {@code unset} what an unset property means, or null. */
    private record Item(String command, String label, Pattern values, String unset) {
        Item(String command, String label, String values, String unset) { this(command, label, Pattern.compile(values), unset); }
    }

    static final int MAX_BYTES = 256 * 1024;
    private static final String PREFIX = "persist.spectrum.", FORMAT = "spectrum-settings";
    private static final int VERSION = 1;
    private static final String APP = "[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+";
    private static final Pattern PACKAGE = Pattern.compile(APP);
    private static final Map<String, Set<String>> PER_APP = Map.of("rr", Set.of("1", "2", "3", "4"), "pen", Set.of("1", "2"), "keep", Set.of("1"),
            "hide", Set.of("0", "1"), "capsule", Set.of("1", "2"));
    /** Removed keys that older backup files may still carry. */
    private static final Set<String> RETIRED = Set.of("qs.vertical", "gpu.reset");
    /** In the order they are applied; the last two restart the home screen. */
    private static final Map<String, Item> ITEMS = new LinkedHashMap<>();

    private static void item(String key, String command, String label) {
        ITEMS.put(key, new Item(command, label, "[01]", "0"));
    }

    static {
        item("google.cts", "gset cts", "Circle to Search");
        // tools.sh takes less than GoogleSettings.valid does.
        ITEMS.put("google.hold", new Item("gset hold", "길게 누르는 시간", "0|1[5-9]0|[2-9][0-9]0|1000", "0"));
        ITEMS.put("google.delay", new Item("gset delay", "실행 지연", "0|[1-9]0|[1-4][0-9]0|500", "" + GoogleSettings.DEFAULT_DELAY_MS));
        ITEMS.put("google.area", new Item("gset area", "터치 영역", "[0-9]|1[0-6]", "0"));
        item("google.cornerassist", "gset cornerassist", "하단 모서리 스와이프");
        item("google.hotword", "gset hotword", "Hey Google");
        item("google.powerkey", "gset powerkey", "전원 버튼 어시스턴트");
        item("google.indicator", "gset indicator", "페이지 표시기로 Gemini 열기");
        item("google.guard", "gset guard", "Google 앱 보호");
        item("google.global", "gset global", "앱에 글로벌판으로 알리기");
        item("google.homepage", "gset homepage", "설정 첫 화면에 Google 서비스 표시");
        item("exmenu", "exmenuset", "글로벌 시스템 설정");
        item("filepicker", "pickerset", "Android 파일 선택기");
        item("browser", "browserset", "웹 링크를 기본 브라우저로 열기");
        item("market", "marketset", "앱 링크를 Google Play로 열기");
        ITEMS.put("netflix", new Item("nfset", "Netflix HDR",
                "0|" + NetflixPresets.ALL.stream().map(NetflixPresets.Preset::id).collect(Collectors.joining("|")), "0"));
        item("theme.english", "themeset english", "테마 스토어 · 해외 스토어");
        item("theme.region", "themeset region", "테마 스토어 · 중국 지역 제한 풀기");
        item("theme.local", "themeset local", "테마 스토어 · 서명 없는 테마");
        item("theme.trial", "themeset trial", "테마 스토어 · 체험 만료 막기");
        item("theme.update", "themeset update", "테마 스토어 · 업데이트 막기");
        ITEMS.put("bt.ssc", new Item("btset ssc", "SSC 코덱", "[01]", "1"));
        ITEMS.put("bt.l2hc", new Item("btset l2hc", "L2HC 코덱", "[01]", "1"));
        ITEMS.put("bt.slots", new Item("btslots", "SSC·L2HC 위치", CodecSlots.VALUES, CodecSlots.DEFAULT));
        item("earbuds", "earbudsset", "블루투스 기기 이미지 및 아이콘");
        ITEMS.put("power.app", new Item("doubleset", "전원 버튼 두 번 누르기 · 앱", APP, null));
        item("power.double", "doubleset", "전원 버튼 두 번 누르기"); // After the app: picking one switches it on.
        item("power.menu", "powermenuset", "전원 메뉴에서 소프트 재부팅");
        item("split", "splitset", "세로 화면 분할 보기 제스처");
        ITEMS.put("backtap", new Item("backtapset", "뒷면 두 번 두드리기", "0|shot|media|" + APP, BackTap.OFF));
        item("penboost", "penboost", "펜 입력 중 CPU/GPU 부스트 (UAH)");
        BarOptions.ALL.forEach((key, option) -> ITEMS.put("bar." + key, new Item("barset " + key, option.name(),
                option.values().isEmpty() ? "0|[A-N]{1,14}" : String.join("|", option.values().keySet()), "0")));
        item("bg.push", "keepset push", "백그라운드 · 푸시");
        item("bg.relax", "keepset relax", "백그라운드 · 메모리 정리 완화");
        item("bg.services", "keepset services", "백그라운드 · 서비스 유지");
        item("hideroot", "hiderootset", "루팅 숨기기");
        item("entry", "entryset", "설정 앱에 Spectrum 표시");
        item("widgets", "panelset", "위젯 모아보기에 앱 위젯");
        item("grid", "gridset", "태블릿 홈 화면 레이아웃");
        ITEMS.put("leftpage", new Item("leftset", "홈 화면 왼쪽 페이지", "stock|google|none", "stock"));
    }

    /** The package a per-app key is about, or null. */
    private static String app(String key) {
        int dot = key.indexOf('.');
        // The length also keeps a hostile name from exhausting the regex.
        return dot > 0 && key.length() <= 255 && PER_APP.containsKey(key.substring(0, dot))
                && PACKAGE.matcher(key.substring(dot + 1)).matches() ? key.substring(dot + 1) : null;
    }

    /** rr, pen, keep or hide, or "" when the key isn't about an app. */
    private static String kind(String key) {
        return app(key) == null ? "" : key.substring(0, key.indexOf('.'));
    }

    static boolean valid(String key, String value) {
        if (value.length() > 255) return false;
        // These two also refuse the same icon or place twice, as the root action does.
        if (key.startsWith("bar.")) return BarOptions.valid(key.substring(4), value);
        if (key.equals("bt.slots")) return CodecSlots.valid(value);
        Item item = ITEMS.get(key);
        if (item != null) return item.values.matcher(value).matches();
        return app(key) != null && PER_APP.get(kind(key)).contains(value);
    }

    /** The choices of a switch, which do nothing while it is off. */
    private static final Set<String> CHOICES = Set.of("google.hold", "google.delay", "google.area", "bt.slots", "power.app");

    /** Every switch, and each kind of app setting as one. A choice, or an app left out of root hiding, is no feature of its own. */
    static Set<String> features() {
        Set<String> keys = new TreeSet<>(ITEMS.keySet());
        keys.removeAll(CHOICES);
        keys.addAll(PER_APP.keySet());
        keys.remove("hide");
        return keys;
    }

    static String feature(String key) {
        return app(key) == null ? key : kind(key);
    }

    static String title(String feature) {
        if (feature.equals("capsule")) return kindLabel(feature); // It has a card of its own.
        Item item = ITEMS.get(feature);
        return item != null ? tr(item.label) : feature.equals("pen") ? kindLabel(feature) : tr("앱별 %s", kindLabel(feature)); // The pen has a card of its own.
    }

    /** Whether Spectrum changes it, on this device or for any app. */
    static boolean on(Map<String, String> values, String feature) {
        if (PER_APP.containsKey(feature)) return values.keySet().stream().anyMatch(key -> kind(key).equals(feature));
        return !Objects.equals(values.get(feature), stock(feature, null));
    }

    /** What differs from {@code stock}, for a report anyone can read: keys and values, but only how many apps have a setting of their own. */
    static String brief(Map<String, String> now, Map<String, String> stock) {
        Map<String, Integer> apps = new TreeMap<>();
        List<String> on = new ArrayList<>();
        now.forEach((key, value) -> {
            if (value.equals(stock.get(key))) return;
            if (app(key) != null) apps.merge(kind(key), 1, Integer::sum);
            else on.add(value.equals("1") ? key : key + "=" + (PACKAGE.matcher(value).matches() ? "app" : value));
        });
        apps.forEach((kind, count) -> on.add(kind + " x" + count));
        return String.join(", ", on);
    }

    /** What the stock system has instead, or null for an app without a setting of its own. */
    static String stock(String key, String now) {
        if (CHOICES.contains(key) || kind(key).equals("hide")) return now;
        if (app(key) != null) return null;
        return key.equals("bt.ssc") || key.equals("bt.l2hc") ? "0" : ITEMS.get(key).unset; // Unset, Spectrum's codecs are on.
    }

    /** The changes as lines of a question: one for each switch and one for each kind of app setting. */
    static List<StockSettings.Row> rows(Map<String, String> now, Map<String, String> target, UnaryOperator<String> name) {
        List<StockSettings.Row> rows = new ArrayList<>();
        Map<String, List<String>> kinds = new TreeMap<>();
        for (String key : changes(now, target)) {
            if (app(key) != null) kinds.computeIfAbsent(kind(key), kind -> new ArrayList<>()).add(key);
            else rows.add(new StockSettings.Row(tr(ITEMS.get(key).label), shown(key, now.get(key), name) + " → " + shown(key, target.get(key), name), List.of(key)));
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
        ITEMS.forEach((key, item) -> {
            String value = raw.getOrDefault(key, "");
            if (value.isEmpty()) value = item.unset;
            if (key.equals("netflix") && value.equals("1")) value = NetflixPresets.DEFAULT;
            if (value != null && valid(key, value)) values.put(key, value);
        });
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

    /** The settings in a file. One unknown key or bad value refuses the whole file. */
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
                if (RETIRED.contains(key) && settings.get(key) instanceof String) continue;
                if (!(settings.get(key) instanceof String value) || !valid(key, value))
                    throw new IOException(tr("허용되지 않는 항목이 있어 아무것도 바꾸지 않았습니다: ") + key.substring(0, Math.min(60, key.length())));
                values.put(key, value);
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
            for (String kind : PER_APP.keySet()) keep(now, target, kind + "." + app);
        }
        return target;
    }

    private static void keep(Map<String, String> now, Map<String, String> target, String key) {
        if (now.containsKey(key)) target.put(key, now.get(key));
        else target.remove(key);
    }

    /** The keys that differ, in the order they are applied. */
    static List<String> changes(Map<String, String> now, Map<String, String> target) {
        List<String> keys = new ArrayList<>(ITEMS.keySet());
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
        for (String key : changes(now, target)) if (ITEMS.containsKey(key))
            targets.addAll(HookTargets.of(ITEMS.get(key).command + " " + target.get(key)));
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

    /** The name of the switch a root action belongs to, or null if it isn't in the settings file. */
    static String option(String action) {
        for (Item item : ITEMS.values()) if (action.startsWith(item.command + " ")) return tr(item.label);
        return null;
    }

    static String describe(String key, Map<String, String> now, Map<String, String> target, UnaryOperator<String> name) {
        return label(key, name) + ": " + shown(key, now.get(key), name) + " → " + shown(key, target.get(key), name);
    }

    private static String label(String key, UnaryOperator<String> name) {
        String app = app(key);
        if (app == null) return tr(ITEMS.get(key).label);
        return name.apply(app) + " · " + kindLabel(kind(key));
    }

    private static String kindLabel(String kind) {
        return switch (kind) {
            case "rr" -> tr("주사율");
            case "pen" -> tr("펜 저지연");
            case "hide" -> tr("루팅 숨기기");
            case "capsule" -> tr("알림 캡슐");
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
                default -> tr("위젯 모아서 보기");
            };
            case "netflix" -> value.equals("0") ? tr("끔") : NetflixPresets.orDefault(value).label();
            default -> value.equals("0") ? tr("끔") : value.equals("2") ? tr("켬 (120 Hz 포함)") : tr("켬");
        };
    }

    /** Makes each change on its own, so one failure doesn't stop the rest, then compares with what was really saved. */
    static Result apply(Map<String, String> now, Map<String, String> target, Set<String> skipped, UnaryOperator<String> name, Root root)
            throws IOException, InterruptedException {
        List<String> changes = changes(now, target);
        Map<String, String> errors = new HashMap<>();
        for (String key : changes) {
            Item item = ITEMS.get(key);
            if (item != null) attempt(root, item.command + " " + target.get(key), List.of(key), errors);
            if (key.equals("power.app") && "0".equals(target.get("power.double")))
                attempt(root, "doubleset 0", List.of("power.double"), errors); // Picking the app switched it on.
        }
        for (String key : changes) if ("keep".equals(kind(key)))
            attempt(root, "keepset " + app(key) + (target.containsKey(key) ? " 1" : " 0"), List.of(key), errors);
        for (String key : changes) if ("hide".equals(kind(key)))
            attempt(root, "hideset " + app(key) + " " + target.getOrDefault(key, "clear"), List.of(key), errors);
        String capsules = capsules(now, target);
        if (capsules != null) attempt(root, capsules, changes.stream().filter(key -> kind(key).equals("capsule")).toList(), errors);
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
