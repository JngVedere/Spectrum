package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import java.io.IOException;
import java.util.*;

public final class DeviceOptions {
    private DeviceOptions() {}

    static final List<Integer> HZ = List.of(0, 90, 60, 120, 144);

    /** The session requests, overridden by the saved rules on the following lines. */
    static Map<String, Integer> rates(String report) throws IOException {
        String[] lines = report.split("\n");
        String line = lines[0].trim();
        String prefix = "mOifaceRequestedRates={";
        if (!line.startsWith(prefix) || !line.endsWith("}")) throw new IOException(tr("주사율 정책 형식을 확인할 수 없습니다."));
        String body = line.substring(prefix.length(), line.length() - 1);
        Map<String, Integer> result = new HashMap<>();
        if (!body.isBlank()) for (String item : body.split(",", -1)) {
            String[] pair = item.trim().split("=", -1);
            if (pair.length != 2 || !AudioPolicy.validPackage(pair[0]) || !pair[1].matches("[0-9]{1,2}")
                    || result.put(pair[0], Integer.parseInt(pair[1])) != null) {
                throw new IOException(tr("앱별 주사율 값을 확인할 수 없습니다."));
            }
        }
        for (int i = 1; i < lines.length; i++) {
            String[] pair = lines[i].trim().split("=", -1);
            if (pair.length != 2 || !AudioPolicy.validPackage(pair[0]) || !pair[1].matches("[1-4]")) {
                throw new IOException(tr("앱별 주사율 값을 확인할 수 없습니다."));
            }
            result.put(pair[0], Integer.parseInt(pair[1]));
        }
        return result;
    }

    /** What the background switches still need before they do anything, or "". */
    static String backgroundState(Set<String> report) {
        long ready = java.util.stream.Stream.of("services", "athena", "push", "stop").filter(part -> report.contains("ready " + part)).count();
        if (ready == 4) return "";
        return ready > 0 ? tr("백그라운드 기능이 일부만 연결됐습니다. 소프트 재부팅해도 같으면 Vector 로그를 확인하세요.")
                : tr("백그라운드 기능은 Vector에서 모듈을 켜고 소프트 재부팅하면 동작합니다.");
    }

    /** A background switch is on and the hooks are not all loaded yet. */
    static boolean backgroundNeedsReboot(Set<String> report) {
        return report.stream().anyMatch(line -> line.startsWith("on ")) && !backgroundState(report).isEmpty();
    }

    /** Lines such as "battery_soh 100" from the charging driver. A value it doesn't have is left out. */
    static String battery(String report) {
        Map<String, String> values = new HashMap<>();
        for (String line : report.split("\n")) if (line.matches("[a-z_]+ [0-9]{1,6}")) values.put(line.split(" ")[0], line.split(" ")[1]);
        String health = values.get("battery_soh"), full = values.get("battery_fcc"), design = values.get("design_capacity"), cycles = values.get("battery_cc");
        List<String> lines = new ArrayList<>();
        if (health != null) lines.add(tr("최대 용량: %s%%", health));
        if (full != null) lines.add(tr("가득 충전했을 때: %s mAh", full) + (design == null ? "" : tr(" (설계 %s mAh)", design)));
        if (cycles != null) lines.add(tr("충전 횟수: %s회", cycles));
        return lines.isEmpty() ? tr("이 기기에서 배터리 정보를 읽을 수 없습니다.") : String.join("\n", lines);
    }

    static String doubleApp(String report) {
        return report.lines().filter(line -> line.startsWith("app=")).findFirst().orElse("app=").substring(4);
    }

    static boolean matchesApp(String label, String pkg, String query, boolean onlyCustom, boolean custom) {
        if (onlyCustom && !custom) return false;
        String q = query.trim().toLowerCase(Locale.ROOT);
        return label.toLowerCase(Locale.ROOT).contains(q) || pkg.toLowerCase(Locale.ROOT).contains(q);
    }

    public static int volume(int current, int min, int max, int steps, boolean up) {
        int range = max - min;
        if (range <= 0 || steps <= 0 || steps > range || current < min || current > max) return current;
        int position = Math.round((current - min) * (float) steps / range);
        int target = Math.max(0, Math.min(steps, position + (up ? 1 : -1)));
        return min + Math.round(target * (float) range / steps);
    }

    static int volumeSteps(String report) {
        if (report == null) return 0;
        for (String line : report.split("\n"))
            if (line.startsWith("steps=")) return switch (line.substring(6)) {
                case "20", "50", "100", "160" -> Integer.parseInt(line.substring(6));
                default -> 0;
            };
        return 0;
    }

    static boolean volumeBlock(String report) {
        return hasLine(report, "block=1");
    }

    static boolean volumeReady(String report) {
        return hasLine(report, "Volume keys ready");
    }

    /** Volume steps or blocking are on but their hook is not loaded yet. */
    static boolean volumeNeedsReboot(String report) {
        return (volumeSteps(report) > 0 || volumeBlock(report)) && !volumeReady(report);
    }

    /** A hooked switch is on without its ready line. */
    static boolean hookedNeedsReboot(List<String> lines, String ready) {
        return lines.contains("on") && !lines.contains(ready);
    }

    /** Raw tri-state shared by overview display, counting and pause-resume without comparing translated text. */
    enum Status {
        ON, OFF, UNKNOWN;

        Status effective(boolean reversed) {
            return !reversed ? this : this == ON ? OFF : this == OFF ? ON : UNKNOWN;
        }
    }

    /** True when the multi-line root report contains {@code line} verbatim. */
    static boolean hasLine(String report, String line) {
        return report != null && report.lines().anyMatch(line::equals);
    }

    /** True when a standard "on"/"off" tool report is on. */
    static boolean isOn(String report) {
        return hasLine(report, "on");
    }

    /** True when an overlay status report ("active..." / "off..." / "stock") is active. */
    static boolean overlayActive(String report) {
        return report != null && report.startsWith("active");
    }

    static Status boolStatus(Boolean on) {
        return on == null ? Status.UNKNOWN : on ? Status.ON : Status.OFF;
    }

    static Status toggleStatus(String report) {
        return report == null ? Status.UNKNOWN : isOn(report) ? Status.ON : Status.OFF;
    }

    static Status overlayStatus(String report) {
        return report == null ? Status.UNKNOWN : overlayActive(report) ? Status.ON : Status.OFF;
    }

    /** The entries in use, from the root report; empty while the list is off. */
    static String used(String report) {
        return report.lines().filter(line -> line.startsWith("saved=")).findFirst().orElse("saved=").substring(6).trim();
    }

    static Status keptStatus(String report) {
        return report == null ? Status.UNKNOWN : !used(report).isEmpty() ? Status.ON : Status.OFF;
    }

    /** Wi-Fi low-latency mode report ("4" = low latency, "0" = default, other/null = unknown). */
    static Status wifiStatus(String report) {
        return "4".equals(report) ? Status.ON : "0".equals(report) ? Status.OFF : Status.UNKNOWN;
    }

    /** Whether a feature differs from stock after applying any reversed-default flag (e.g. dock, IFPC). */
    static boolean active(Status raw, boolean reversed) {
        return raw.effective(reversed) == Status.ON;
    }

    /** Display-only translation of {@link Status}, called strictly at presentation time. */
    static String badge(Status status) {
        return switch (status) {
            case ON -> tr("켜짐");
            case OFF -> tr("꺼짐");
            case UNKNOWN -> tr("미확인");
        };
    }

    /** Earphones or headphones by the Bluetooth class; speakers, cars and hands-free kits are not. */
    static boolean earphones(int deviceClass) {
        int type = deviceClass & 0x1FFC;
        return type == 0x404 || type == 0x418; // Wearable headset; headphones.
    }

    static String prefixes(String input) {
        Set<String> values = new TreeSet<>();
        for (String value : input.trim().toLowerCase(Locale.ROOT).split("[,\\s]+")) {
            if (!value.matches("[a-f0-9]{2}(:[a-f0-9]{2}){2}") || value.equals("00:00:00") || value.equals("ff:ff:ff")) {
                throw new IllegalArgumentException(tr("주소의 앞 세 칸만 입력하세요. 예: 40:ed:98"));
            }
            values.add(value);
        }
        if (values.size() > 32) throw new IllegalArgumentException(tr("최대 32개까지 가능합니다."));
        return String.join(",", values);
    }

    static boolean codecOn(String key, String report) {
        return report.lines().anyMatch(("saved " + key + " 1")::equals);
    }

    /** What restarting Bluetooth will change for SSC or L2HC, or "" when it already runs as saved. */
    static String codecState(String key, String report) {
        boolean on = codecOn(key, report);
        int slot = CodecSlots.saved(report)[key.equals("ssc") ? 0 : 1], running = -1;
        List<String> loaded = List.of(report.lines().filter(line -> line.startsWith("loaded")).findFirst().orElse("").split(" "));
        int at = loaded.indexOf(key.toUpperCase(Locale.ROOT));
        if (at >= 0) running = Integer.parseInt(loaded.get(at + 1));
        if (on ? running == slot : running < 0) return "";
        if (on && loaded.contains("unknown")) return tr("이 펌웨어의 Bluetooth 구조가 확인된 것과 달라 켤 수 없습니다.");
        if (on && loaded.contains("paused")) return tr("Bluetooth가 반복해서 종료되어 꺼 두었습니다. 껐다 켜면 다시 시도합니다.");
        return !on ? tr("Bluetooth를 다시 켜면 꺼집니다.") : running < 0 ? tr("Bluetooth를 다시 켜면 켜집니다.") : tr("Bluetooth를 다시 켜면 %s번으로 옮깁니다.", slot);
    }

    static String lhdc(String report) {
        boolean disconnected = report.lines().anyMatch("devices 0"::equals);
        Set<String> found = new HashSet<>();
        for (String line : report.split("\n")) {
            String[] fields = line.trim().split(" ", 2);
            if (fields.length == 2 && fields[1].toUpperCase(Locale.ROOT).startsWith("LHDC")) found.add(fields[0]);
        }
        return "LHDC  ·  " + (!disconnected && found.contains("current") ? tr("사용 중")
                : !disconnected && found.contains("pair") ? tr("연결 기기에서 선택 가능")
                : found.contains("local") ? tr("시스템 목록에 있음")
                : disconnected ? tr("이어폰을 연결하면 확인") : tr("지원 미확인"));
    }
}
