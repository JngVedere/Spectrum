package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The status bar options in persist.spectrum.bar.*: the app offers the choices, SystemUI's hooks read them. "0" or unset is the stock look. */
public final class BarOptions {
    private BarOptions() {}

    public static final String PREFIX = "persist.spectrum.bar.", APPS = "persist.spectrum.capsule.", ANY_APP = "persist.spectrum.capsules", CHANGED = "dev.opd.spectrum.BAR";
    /** An option's name for lists and backups, and its values with their labels, the stock one first. */
    record Option(String name, Map<String, String> values) {}

    /** The status bar's slots that show on this tablet, by the letter that stands for them in a property. The ones that warn about the microphone or camera stay put. */
    public static final Map<Character, String> SLOTS = new LinkedHashMap<>();
    private static final Map<Character, String> SLOT_NAMES = new LinkedHashMap<>();
    static final Map<String, Option> ALL = new LinkedHashMap<>();

    private static void slot(char letter, String slot, String name) {
        SLOTS.put(letter, slot);
        SLOT_NAMES.put(letter, name);
    }

    private static void option(String key, String name, String... values) {
        Map<String, String> labels = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i += 2) labels.put(values[i], values[i + 1]);
        ALL.put(key, new Option(name, labels));
    }

    static {
        slot('A', "alarm_clock", "알람");
        slot('B', "bluetooth", "Bluetooth");
        slot('C', "network_speed", "네트워크 속도");
        slot('D', "wifi", "Wi-Fi");
        slot('E', "vpn", "VPN");
        slot('F', "nfc", "NFC");
        slot('G', "headset", "이어폰");
        slot('H', "hotspot", "핫스팟");
        slot('I', "volume", "진동·무음");
        slot('J', "zen", "방해 금지");
        slot('K', "cast", "화면 전송");
        slot('L', "rotate", "화면 회전");
        slot('M', "data_saver", "데이터 절약");
        slot('N', "airplane", "비행기 모드");
        String[] sizes = {"0", "기본", "85", "작게", "115", "크게", "130", "더 크게"}, weights = {"0", "기본", "400", "보통", "700", "굵게"};
        option("clock.size", "시계 · 크기", sizes);
        option("clock.weight", "시계 · 굵기", weights);
        option("clock.side", "시계 · 위치", "0", "왼쪽 (기본)", "1", "오른쪽 끝");
        option("clock.date", "시계 · 날짜 표시", "0", "끔", "1", "켬");
        option("clock.seconds", "시계 · 초 항상 표시", "0", "끔", "1", "켬");
        option("battery.size", "배터리 숫자 · 크기", sizes);
        option("battery.weight", "배터리 숫자 · 굵기", weights);
        option("battery.side", "배터리 숫자 · 위치", "0", "아이콘 오른쪽 (기본)", "1", "아이콘 왼쪽");
        option("speed", "네트워크 속도 · 표시 방식", "0", "두 줄 (기본)", "1", "한 줄 · 1.5 MB/s", "2", "한 줄 · 2 MB/s", "3", "한 줄 · 12 Mbps");
        option("bt", "Bluetooth 배터리 숫자", "0", "끔", "1", "켬");
        option("count", "가려진 알림 개수", "0", "끔", "1", "켬");
        option("gap", "상태 표시줄 아이콘 · 간격", "0", "기본", "2", "넓게", "4", "더 넓게");
        option("order", "상태 표시줄 아이콘 · 순서");
        option("folded", "상태 표시줄 아이콘 · 숨길 아이콘");
        option("swipe", "알림 · 어느 쪽으로 밀어도 지우기", "0", "끔", "1", "켬");
        option("capsule.time", "알림 캡슐 · 표시 시간", "0", "알림이 있는 동안 (기본)", "5", "5초", "10", "10초", "30", "30초");
        option("capsule.media", "미디어 캡슐 유지", "0", "끔", "1", "켬");
        option("capsule.corner", "캡슐 · 모서리", "0", "둥글게 (기본)", "8", "조금 둥글게", "4", "각지게");
        option("capsule.border", "캡슐 · 테두리", "0", "자동 (기본)", "1", "없음", "2", "항상");
        option("capsule.width", "캡슐 · 너비", "0", "기본", "1", "좁게");
    }

    public static Set<String> keys() {
        return ALL.keySet();
    }

    static boolean valid(String key, String value) {
        Option option = ALL.get(key);
        if (option == null) return false;
        if (option.values.isEmpty()) return value.equals("0") || value.matches("[A-N]{1,14}") && value.chars().distinct().count() == value.length();
        return option.values.containsKey(value);
    }

    /** Whether tools.sh may be asked for this change. */
    static boolean sets(String action) {
        String[] part = action.split(" ", -1);
        return part.length == 3 && part[0].equals("barset") && valid(part[1], part[2]);
    }

    /** The choice's own name, or the icons a list stands for. */
    static String label(String key, String value) {
        String label = ALL.get(key).values.get(value);
        if (label != null) return tr(label);
        List<String> names = new ArrayList<>();
        for (char letter : value.toCharArray()) if (SLOT_NAMES.containsKey(letter)) names.add(tr(SLOT_NAMES.get(letter)));
        return names.isEmpty() ? tr("기본") : String.join(", ", names);
    }

    static Map<Character, String> slotNames() {
        return SLOT_NAMES;
    }

    /** The root report's "key=value" lines; what isn't there or isn't valid is stock. */
    static Map<String, String> read(String report) {
        Map<String, String> values = new LinkedHashMap<>();
        ALL.keySet().forEach(key -> values.put(key, "0"));
        report.lines().forEach(line -> {
            int middle = line.indexOf('=');
            if (middle > 0 && valid(line.substring(0, middle), line.substring(middle + 1))) values.put(line.substring(0, middle), line.substring(middle + 1));
        });
        return values;
    }

    /** The icon before all others; the ones moved earlier follow it. */
    static String first(String order, char letter) {
        return letter + order.replace("0", "").replace("" + letter, "");
    }

    /** The slots with the chosen ones first, each once. */
    public static String[] ordered(String[] slots, String order) {
        List<String> all = new ArrayList<>(Arrays.asList(slots)), first = names(order);
        first.retainAll(all);
        all.removeAll(first);
        first.addAll(all);
        return first.toArray(new String[0]);
    }

    public static List<String> names(String letters) {
        List<String> names = new ArrayList<>();
        for (char letter : letters.toCharArray()) if (SLOTS.containsKey(letter) && !names.contains(SLOTS.get(letter))) names.add(SLOTS.get(letter));
        return names;
    }

    /** Whether none of the taken areas, given by their edges, reaches between the two. An empty area takes nothing. */
    public static boolean free(int from, int to, List<int[]> taken) {
        return taken.stream().noneMatch(area -> area[0] < area[1] && area[0] < to && area[1] > from);
    }

    /** Bytes a second on one line: 1 with one decimal, 2 without, 3 in bits. Never longer than {@link #widest}. */
    public static String speed(long bytes, int mode) {
        double value = mode == 3 ? bytes * 8 / 1000.0 : bytes / 1024.0;
        int step = mode == 3 ? 1000 : 1024;
        String[] units = mode == 3 ? new String[]{"Kbps", "Mbps", "Gbps"} : new String[]{"KB/s", "MB/s", "GB/s"};
        int unit = 0;
        while (value >= 999.5 && unit < 2) {
            value /= step;
            unit++;
        }
        value = Math.min(value, 999);
        boolean decimal = mode == 1 && unit > 0 && value < 99.95; // A tenth of a KB says nothing.
        return String.format(Locale.ROOT, decimal ? "%.1f %s" : "%.0f %s", value, units[unit]);
    }

    /** The widest text speed() gives, so the icons beside it stay where they are. */
    public static String widest(int mode) {
        return mode == 3 ? "888 Mbps" : mode == 1 ? "88.8 MB/s" : "888 MB/s";
    }

    /** The app choices as "package:1" (every notification) or "package:2" (only running ones). */
    static Map<String, String> apps(String list) {
        Map<String, String> apps = new LinkedHashMap<>();
        for (String item : list.split(",")) {
            int middle = item.indexOf(':');
            if (middle > 0) apps.put(item.substring(0, middle), item.substring(middle + 1));
        }
        return apps;
    }

    static String apps(Map<String, String> apps) {
        List<String> items = new ArrayList<>();
        apps.forEach((app, rule) -> items.add(app + ":" + rule));
        return String.join(",", items);
    }
}
