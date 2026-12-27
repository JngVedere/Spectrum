package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.widget.LinearLayout;
import android.widget.TextView;
import dev.opd.spectrum.google.HookTargets;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The capsule beside a hooked option: whether both modules run and all its apps have a version from apps.json. It is only shown and locks nothing. */
final class AppCheck {
    private final Activity activity;
    /** features.json has the Korean titles. */
    private final Context korean;
    private final Map<String, TextView> capsules = new LinkedHashMap<>();
    private Map<String, List<String>> features = Map.of();
    private Map<String, List<Support.AppVersion>> versions = Map.of();
    private Map<String, String> missing = Map.of();

    AppCheck(Activity activity) {
        this.activity = activity;
        Configuration language = new Configuration(activity.getResources().getConfiguration());
        language.setLocale(Locale.KOREAN);
        korean = activity.createConfigurationContext(language);
        try {
            features = Support.features(Support.read(activity, Support.FEATURES));
        } catch (IOException unreadable) {
            // No capsules, then.
        }
    }

    /** None for an option that only depends on the firmware. */
    void add(LinearLayout row, int title) {
        String feature = korean.getString(title);
        if (features.containsKey(feature)) capsules.put(feature, Controls.capsule(row, () -> popup(title).show()));
    }

    /** The ones that are off or not installed, or null if nobody could tell. */
    void modules(Map<String, String> missing) {
        this.missing = missing;
        update();
    }

    /** Apps and the downloaded list change while Spectrum is open. */
    void update() {
        try {
            versions = Support.apps(Support.read(activity, Support.APPS));
        } catch (IOException unreadable) {
            // Nothing checked is the safe answer.
        }
        capsules.forEach((feature, capsule) -> {
            boolean works = missing != null && missing.isEmpty() && checked(feature);
            capsule.setText(works ? tr("정상") : tr("검사 필요"));
            Controls.pill(capsule, activity.getColor(works ? R.color.active : R.color.warning));
        });
    }

    private boolean checked(String feature) {
        for (String pkg : features.get(feature)) {
            PackageInfo app = installed(pkg);
            if (app == null || inactive(app.applicationInfo) || checked(pkg, app) == null) return false;
        }
        return !features.get(feature).isEmpty();
    }

    private static boolean inactive(ApplicationInfo app) {
        return app == null || !app.enabled || (app.flags & ApplicationInfo.FLAG_SUSPENDED) != 0;
    }

    static String problem(Context context, String pkg) {
        try {
            return inactive(context.getPackageManager().getApplicationInfo(pkg, 0)) ? tr("비활성") : null;
        } catch (PackageManager.NameNotFoundException absent) {
            return tr("설치되지 않음");
        }
    }

    Popup popup(int title) {
        String feature = korean.getString(title);
        update();
        List<Popup.Row> rows = new ArrayList<>();
        if (missing != null) missing.forEach((name, state) ->
                rows.add(new Popup.Row(R.drawable.nav_links, null, name, tr("이 기능에 필요한 모듈"), false, state, R.color.warning)));
        for (String pkg : features.get(feature)) {
            String name = tr(HookTargets.ALL.getOrDefault(pkg, pkg));
            PackageInfo app = installed(pkg);
            if (app == null || inactive(app.applicationInfo)) {
                rows.add(new Popup.Row(0, pkg, name, pkg, false, app == null ? tr("설치되지 않음") : tr("비활성"), R.color.warning));
                continue;
            }
            Support.AppVersion checked = checked(pkg, app);
            List<Support.AppVersion> known = versions.getOrDefault(pkg, List.of());
            rows.add(checked != null ? new Popup.Row(0, pkg, name, checked.name(), false, tr("호환됨"), R.color.active)
                    : new Popup.Row(0, pkg, name, app.versionName + (known.isEmpty() ? "" : tr("\n확인된 버전 %s", known.get(0).name())),
                            false, tr("미검증"), R.color.warning));
        }
        String notes = (missing == null ? tr("Zygisk Next와 Vector가 켜져 있는지 확인하지 못했습니다.\n") : "")
                + (checked(feature) ? "" : tr("앱 상태나 버전에 따라 일부 기능이 동작하지 않을 수 있습니다."));
        return new Popup(activity, R.drawable.nav_apps, R.color.system_folder, tr("앱 호환 목록"))
                .note(activity.getString(title)).message(notes).show(rows).primary(tr("닫기"), () -> {});
    }

    private Support.AppVersion checked(String pkg, PackageInfo app) {
        return Support.checked(versions.getOrDefault(pkg, List.of()), app.getLongVersionCode());
    }

    private PackageInfo installed(String pkg) {
        try {
            return activity.getPackageManager().getPackageInfo(pkg, 0);
        } catch (PackageManager.NameNotFoundException absent) {
            return null;
        }
    }
}
