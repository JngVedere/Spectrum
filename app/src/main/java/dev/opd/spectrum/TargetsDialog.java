package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import dev.opd.spectrum.google.HookTargets;
import java.util.ArrayList;
import java.util.List;

/** Asks for the Vector targets a refused action needs before it can run. */
final class TargetsDialog {
    private TargetsDialog() {}

    /** What the user is asked about: the basic target is left out. */
    static List<String> names(MissingTargets missing, Context context) {
        PackageManager pm = context.getPackageManager();
        List<String> names = new ArrayList<>();
        for (String pkg : missing.targets) {
            if (pkg.equals(HookTargets.SYSTEM)) continue;
            try {
                names.add(pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString());
            } catch (PackageManager.NameNotFoundException hidden) {
                names.add(tr(HookTargets.ALL.getOrDefault(pkg, pkg)));
            }
        }
        return names;
    }

    static String question(MissingTargets missing, Context context) {
        return HookTargets.question(option(missing, context), names(missing, context), missing.reboot());
    }

    private static String option(MissingTargets missing, Context context) {
        String label = SettingsBackup.option(missing.action);
        if (label != null) return label;
        return switch (missing.action.split(" ")[0]) {
            case "koreanset" -> context.getString(R.string.korean_title);
            case "dockset" -> tr("%s 숨기기", context.getString(R.string.dock_title));
            case "btphoneset" -> context.getString(R.string.bt_phone_title);
            case "wifiunlockset" -> context.getString(R.string.wifi_unlock_title);
            case "wakewordset" -> tr("화면 꺼짐 “Hey Google”");
            default -> tr("이 기능");
        };
    }

    /** Leaving the dialog in any other way, or an activity that is going away, means no. */
    static void ask(MissingTargets missing, Activity activity, Runnable yes, Runnable no) {
        if (activity.isFinishing() || activity.isDestroyed()) { no.run(); return; }
        new Popup(activity, R.drawable.nav_links, R.color.system_folder, tr("Vector 대상 추가")).message(question(missing, activity))
                .button(tr("취소"), no).primary(tr("수락"), yes).onCancel(no).show();
    }
}
