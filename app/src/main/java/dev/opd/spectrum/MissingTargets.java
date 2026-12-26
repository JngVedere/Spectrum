package dev.opd.spectrum;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import dev.opd.spectrum.google.HookTargets;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** tools.sh refused an action, before changing anything, because apps it needs are no Vector targets yet. */
final class MissingTargets extends IOException {
    final String action;
    final List<String> targets;

    MissingTargets(String action, List<String> targets) {
        super("필요한 앱이 Vector 대상에 없습니다. 껐다가 다시 켜서 추가하세요.");
        this.action = action;
        this.targets = targets;
    }

    /** Only these load their hooks at the next soft reboot; other apps when they start. */
    boolean reboot() {
        return targets.contains(HookTargets.SYSTEM) || targets.contains("com.android.systemui");
    }

    /** What the user is asked about: the basic target is left out. */
    List<String> names(Context context) {
        PackageManager pm = context.getPackageManager();
        List<String> names = new ArrayList<>();
        for (String pkg : targets) {
            if (pkg.equals(HookTargets.SYSTEM)) continue;
            try {
                names.add(pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString());
            } catch (PackageManager.NameNotFoundException hidden) {
                names.add(HookTargets.ALL.getOrDefault(pkg, pkg));
            }
        }
        return names;
    }

    String question(Context context) {
        return HookTargets.question(option(context), names(context), reboot());
    }

    private String option(Context context) {
        String label = SettingsBackup.option(action);
        if (label != null) return label;
        return switch (action.split(" ")[0]) {
            case "koreanset" -> context.getString(R.string.korean_title);
            case "dockset" -> context.getString(R.string.dock_title) + " 숨기기";
            case "btphoneset" -> context.getString(R.string.bt_phone_title);
            case "wifiunlockset" -> context.getString(R.string.wifi_unlock_title);
            case "wakewordset" -> "화면 꺼짐 “Hey Google”";
            default -> "이";
        };
    }

    /** Leaving the dialog in any other way, or an activity that is going away, means no. */
    void ask(Activity activity, Runnable yes, Runnable no) {
        if (activity.isFinishing() || activity.isDestroyed()) { no.run(); return; }
        new Popup(activity, R.drawable.nav_links, R.color.system_folder, "Vector 대상 추가").message(question(activity))
                .button("취소", no).primary("수락", yes).onCancel(no).show();
    }
}
