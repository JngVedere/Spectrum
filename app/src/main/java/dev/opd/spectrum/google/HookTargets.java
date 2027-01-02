package dev.opd.spectrum.google;

import static dev.opd.spectrum.Lang.tr;

import dev.opd.spectrum.Firmware;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Which Vector targets a root action needs, from what the hooks do (GoogleModuleEntry, BtCodecs). tools.sh compares them
 * with Vector's list before it changes anything. An action without a row, such as switching something off, needs none.
 */
public final class HookTargets {
    private HookTargets() {}

    /** The basic target: added without asking. */
    public static final String SYSTEM = "system";
    private static final String SYSTEMUI = "com.android.systemui", LAUNCHER = "com.android.launcher", SETTINGS = "com.android.settings",
            GOOGLE = "com.google.android.googlequicksearchbox", BLUETOOTH = "com.android.bluetooth", WIRELESS = "com.oplus.wirelesssettings",
            PANEL = "com.coloros.assistantscreen";
    public static final String BATTERY = "com.oplus.battery";

    /** Every target in META-INF/xposed/scope.list, with a name for the ones whose label Spectrum can't see. */
    public static final Map<String, String> ALL = new LinkedHashMap<>();
    private static final Map<Pattern, List<String>> ROWS = new LinkedHashMap<>();

    private static void row(String action, String... targets) {
        ROWS.put(Pattern.compile(action), List.of(targets));
    }

    static {
        ALL.put(SYSTEM, "시스템");
        ALL.put(BLUETOOTH, "Bluetooth");
        ALL.put("com.android.incallui", "통화 화면");
        ALL.put("com.android.contacts", "전화");
        ALL.put("com.android.mms", "메시지");
        ALL.put(SETTINGS, "설정");
        ALL.put(WIRELESS, "Bluetooth 설정");
        ALL.put("com.oplus.notificationmanager", "알림 관리");
        ALL.put(SYSTEMUI, "시스템 UI");
        ALL.put(LAUNCHER, "홈 화면");
        ALL.put(GOOGLE, "Google");
        ALL.put("com.netflix.mediaclient", "Netflix");
        ALL.put(PANEL, "위젯 모아보기");
        ALL.put("com.heytap.mydevices", "내 기기");
        ALL.put("com.heytap.themestore", "테마 스토어");
        ALL.put("com.heytap.quicksearchbox", "OPPO 검색");
        ALL.put("com.oplus.dmp", "AI 검색");
        ALL.put("com.oplus.ovoicemanager.wakeup", "OPPO 호출어");
        ALL.put("com.oplus.aimemory", "Breeno Memory");
        ALL.put("com.coloros.operationManual", "도움말");
        ALL.put("com.coloros.gallery3d", "사진");
        ALL.put("com.coloros.smartsidebar", "스마트 사이드바");
        ALL.put("com.oplus.cosa", "게임 관리");
        ALL.put(BATTERY, "배터리");

        // The whole action as a regular expression, then its targets. The first match counts.
        row("gset cts 1", SYSTEM, SYSTEMUI, LAUNCHER, GOOGLE);
        row("gset cornerassist 1", SYSTEM, SYSTEMUI, LAUNCHER);
        row("gset powerkey 1", SYSTEM, SYSTEMUI);
        row("gset indicator 1", SYSTEM, LAUNCHER);
        row("gset (hotword|guard) 1", SYSTEM);
        // The photo app, the sidebar and Breeno Memory only get entries of the global edition or for Gemini.
        row("gset global 1", SYSTEM, GOOGLE, "com.coloros.gallery3d", "com.coloros.smartsidebar", "com.oplus.aimemory");
        row("gset homepage 1|entryset 1", SETTINGS);
        row("exmenuset 1", SETTINGS, "com.oplus.notificationmanager", SYSTEMUI);
        row("koreanset 1", SYSTEM, "com.heytap.quicksearchbox", "com.oplus.dmp", PANEL, "com.coloros.operationManual", GOOGLE);
        // The same without the widget page (w), or only that page (s): KoreanApps.off.
        row("koreanset 1w", SYSTEM, "com.heytap.quicksearchbox", "com.oplus.dmp", "com.coloros.operationManual", GOOGLE);
        row("koreanset 1s", PANEL, GOOGLE);
        row("panelset 1", PANEL);
        row("aibatteryset 1", BATTERY);
        row("leftset google|gridset 1|dockset 0", LAUNCHER); // 0 hides the icon, which takes the hook.
        row("powermenuset 1|wifiunlockset (?!clear).+", SYSTEM, SYSTEMUI);
        row("barset \\S+ (?!0$).+|capsuleset (?!clear).+", SYSTEMUI);
        row("ofrcset (?!clear).+", SYSTEM, "com.oplus.cosa");
        row("nfset (?!0).+", "com.netflix.mediaclient");
        row("themeset update 1", SYSTEM, "com.heytap.themestore");
        row("themeset \\S+ 1", "com.heytap.themestore");
        row("btset \\S+ 1", BLUETOOTH, SETTINGS, WIRELESS);
        // Without its hook SystemUI crashes on a linked phone's texts.
        row("btphoneset (?!clear).+", SYSTEM, BLUETOOTH, SYSTEMUI, "com.android.incallui", "com.android.contacts", "com.android.mms");
        row("earbudsset 1", "com.heytap.mydevices", WIRELESS);
        // SystemUI's hook lets the assistant open. "on" only ends a lesson that was checked before.
        row("wakewordset (train|enable)", SYSTEM, "com.oplus.ovoicemanager.wakeup", SYSTEMUI);
        row("rate \\S+ [0-4] [1-4]|keepset \\S+ 1|hideset \\S+ 1|cutoutset (?!clear).+|penset .+|pen(boost|switch) 1|(doubleset|backtapset) (?!0).+|(picker|browser|market|hideroot|split|holdmenu)set 1|volumeset (steps (?!0$)\\d+|block 1)", SYSTEM);
    }

    public static Set<String> of(String action) {
        for (Map.Entry<Pattern, List<String>> row : ROWS.entrySet())
            if (row.getKey().matcher(action).matches()) return new LinkedHashSet<>(row.getValue());
        return Set.of();
    }

    /** Targets for this ROM: global ROM runs Circle to Search natively and only needs SystemUI and launcher for tuning. */
    public static Set<String> forRom(String action) {
        if (!Firmware.china()
                && (action.equals("gset cts 1") || action.matches("gset (hold|delay|area) (?!0$)\\d+")))
            return new LinkedHashSet<>(List.of(SYSTEMUI, LAUNCHER));
        return of(action);
    }

    /** Whether the action adds targets, and only listed ones. */
    public static boolean adds(String action) {
        return action.startsWith("scopeadd ") && ALL.keySet().containsAll(List.of(action.substring(9).split(" ", -1)));
    }

    /** The targets tools.sh names when it refuses an action, or none if it failed for another reason. */
    public static List<String> missing(String report) {
        String line = report.trim();
        if (!line.startsWith("missing ")) return List.of();
        List<String> targets = List.of(line.substring(8).split(" "));
        return ALL.keySet().containsAll(targets) ? targets : List.of();
    }

    public static String question(String option, List<String> names, boolean reboot) {
        return tr("‘%s’ 옵션을 켜려면 다음 앱을 Vector 대상에 추가해야 합니다.\n- ", option) + String.join("\n- ", names)
                + (reboot ? tr("\n동작하려면 소프트 재부팅이 필요합니다.") : "");
    }
}
