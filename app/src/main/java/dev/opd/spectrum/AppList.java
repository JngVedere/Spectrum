package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Launcher app discovery, localized package labels, and picker row ordering. */
final class AppList {
    private AppList() {}

    /** Packages and names of all apps with a launcher icon, sorted by localized name. */
    static List<Map.Entry<String, String>> installed(Context context) {
        PackageManager pm = context.getPackageManager();
        Map<String, String> labels = new HashMap<>();
        for (ResolveInfo info : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                PackageManager.ResolveInfoFlags.of(0)))
            labels.putIfAbsent(info.activityInfo.packageName, info.activityInfo.applicationInfo.loadLabel(pm).toString());
        List<Map.Entry<String, String>> apps = new ArrayList<>(labels.entrySet());
        apps.sort(Map.Entry.comparingByValue(Collator.getInstance()));
        return apps;
    }

    static List<Popup.Row> rows(List<Map.Entry<String, String>> apps, Set<String> selected) {
        // Stable: keep name order in each group and never move rows while the user is picking.
        return apps.stream().sorted(Comparator.comparing(app -> !selected.contains(app.getKey())))
                .map(app -> new Popup.Row(0, app.getKey(), app.getValue(), null)).toList();
    }

    /** Formats the saved target app and readiness state for the power-button double-press report. */
    static String doubleState(Context context, String report) {
        String pkg = DeviceOptions.doubleApp(report);
        if (pkg.isEmpty()) return tr("열 앱을 선택하세요.");
        if (Packages.problem(context, pkg) != null || context.getPackageManager().getLaunchIntentForPackage(pkg) == null)
            return Packages.label(context, pkg) + "\n" + tr("이 앱을 열 수 없어 순정 동작을 유지합니다. 다른 앱을 선택하세요.");
        return tr("여는 앱  ·  ") + Packages.label(context, pkg) + (!report.startsWith("on") || report.endsWith("ready") ? ""
                : tr("\n소프트 재부팅하면 동작합니다. 그래도 안 되면 껐다가 다시 켜세요."));
    }

    /** Whether doubleState would show its soft reboot note for {@code report}. */
    static boolean doubleNeedsReboot(Context context, String report) {
        String pkg = DeviceOptions.doubleApp(report);
        return !pkg.isEmpty() && Packages.problem(context, pkg) == null
                && context.getPackageManager().getLaunchIntentForPackage(pkg) != null
                && report.startsWith("on") && !report.endsWith("ready");
    }
}
