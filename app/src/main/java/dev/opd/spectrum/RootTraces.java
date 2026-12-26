package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** What "루팅 숨기기" keeps from non-root user apps. No Android types, so the hooks and the JVM tests share it. */
public final class RootTraces {
    private RootTraces() {}

    /** Global switch: when "1", root tools and USB debugging are hidden according to default rules and per-app overrides. */
    public static final String KEY = "persist.spectrum.hideroot";
    /** Per-app override prefix: "1" hides, "0" shows, empty uses {@link #shouldHideFrom}. */
    public static final String PREFIX = "persist.spectrum.hide.";
    public static final String SHIZUKU = "moe.shizuku.manager.permission.API_V23";
    // shortcut: a fixed list, extend it when an app stops at a tool that isn't here.
    private static final Set<String> TOOLS = Set.of(
            "me.weishu.kernelsu", "com.rifsxd.ksunext", "com.sukisu.ultra", "me.bmax.apatch", "com.topjohnwu.magisk",
            "com.shark.kty", "org.lsposed.manager", "org.matrix.vector.manager",
            "moe.shizuku.privileged.api", "io.github.samolego.canta", "gr.nikolasspyr.integritycheck",
            "dev.opd.spectrum", "dev.opd.scrollprobe", "io.github.howard_tse.colorosenhance",
            "dev.mokomis.oppopilot", "dev.mokomis.oppopilot.test");
    // OPPO's own apps that come as updates without the system flag, such as the home search.
    private static final Set<String> OPPO = Set.of("com.oplus.", "com.coloros.", "com.oppo.", "com.heytap.", "andes.oplus.");
    private static final Set<String> DEBUGGING = Set.of("adb_enabled", "adb_wifi_enabled", "development_settings_enabled");

    public static boolean tool(String pkg) {
        return pkg != null && TOOLS.contains(pkg);
    }

    public static boolean oppo(String pkg) {
        if (pkg == null) return false;
        for (String prefix : OPPO) if (pkg.startsWith(prefix)) return true;
        return false;
    }

    public static boolean usesShizuku(Collection<String> permissions) {
        return permissions != null && permissions.contains(SHIZUKU);
    }

    /** Parses a stored per-app override: "1" -> hide, "0" -> show, anything else -> default. */
    public static Boolean parseOverride(String raw) {
        if ("1".equals(raw)) return Boolean.TRUE;
        if ("0".equals(raw)) return Boolean.FALSE;
        return null;
    }

    /** Every user app except root tools, OPPO's own apps and apps that work through Shizuku; permissions are the requested ones. */
    public static boolean shouldHideFrom(String pkg, boolean system, Collection<String> permissions) {
        return !system && pkg != null && !pkg.isEmpty() && !tool(pkg)
                && !oppo(pkg) && !usesShizuku(permissions);
    }

    /** Parses "hide <pkg> <0|1>" lines from the "hideroot" report. */
    public static Map<String, Boolean> parseOverrides(Collection<String> lines) {
        Map<String, Boolean> overrides = new LinkedHashMap<>();
        if (lines == null) return overrides;
        for (String line : lines) {
            if (!line.startsWith("hide ")) continue;
            String[] parts = line.split(" ");
            if (parts.length != 3 || !AudioPolicy.validPackage(parts[1])) continue;
            Boolean chosen = parseOverride(parts[2]);
            if (chosen != null) overrides.put(parts[1], chosen);
        }
        return overrides;
    }

    /** Warning shown before turning hiding ON for sensitive apps, or null when no warning is needed. */
    public static String warning(String pkg, boolean system, boolean home, boolean shizuku, boolean self) {
        StringBuilder message = new StringBuilder();
        if (home) addLine(message, tr("루팅 도구 아이콘이 홈 화면에서 사라질 수 있습니다."));
        else if (system) addLine(message, tr("이 시스템 앱의 일부 기능이 제대로 동작하지 않을 수 있습니다."));
        else if (oppo(pkg)) addLine(message, tr("이 OPPO 앱의 일부 기능이 제대로 동작하지 않을 수 있습니다."));
        if (tool(pkg)) addLine(message, tr("루팅 도구끼리 서로 찾지 못해 제대로 동작하지 않을 수 있습니다.")
                + (self ? tr("\nSpectrum의 앱 목록에서도 다른 루팅 도구가 보이지 않게 됩니다. 이 스위치는 그대로 끌 수 있습니다.") : ""));
        if (shizuku) addLine(message, tr("이 앱에서 Shizuku를 쓸 수 없게 됩니다."));
        return message.length() == 0 ? null : message.toString();
    }

    private static void addLine(StringBuilder out, String text) {
        if (out.length() > 0) out.append("\n\n");
        out.append(text);
    }

    /** SettingsProvider.call() reading a developer setting; writes are never touched. */
    public static boolean debugging(String method, String name) {
        return method != null && method.startsWith("GET_") && name != null && DEBUGGING.contains(name);
    }
}
