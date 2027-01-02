package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

/** Installed app labels and availability checks shared by the panels, the root checks and the lists. */
final class Packages {
    private Packages() {}

    static boolean inactive(ApplicationInfo app) {
        return app == null || !app.enabled || (app.flags & ApplicationInfo.FLAG_SUSPENDED) != 0;
    }

    static String problem(Context context, String pkg) {
        try {
            return inactive(context.getPackageManager().getApplicationInfo(pkg, 0)) ? tr("비활성") : null;
        } catch (PackageManager.NameNotFoundException absent) {
            return tr("설치되지 않음");
        }
    }

    static boolean present(Context context, String pkg) {
        try {
            context.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException absent) {
            return false;
        }
    }

    static String label(Context context, String pkg) {
        PackageManager pm = context.getPackageManager();
        try { return pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString(); }
        catch (PackageManager.NameNotFoundException removed) { return tr("%s (설치되지 않음)", pkg); }
    }
}
