package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.widget.TextView;
import android.widget.Toast;
import dev.opd.spectrum.google.HookTargets;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** The mark beside the firmware on the overview: whether somebody checked this device, and the versions of the hooked apps. */
final class SupportCard {
    private final Activity activity;
    /** Asks root what Spectrum changes and what its hooks logged; null without an answer. */
    private final Consumer<Consumer<Map.Entry<String, String>>> diagnosis;
    private Support.Device device = new Support.Device(Support.Level.UNTESTED, "", 0);
    private Map<String, List<Support.AppVersion>> apps = Map.of();

    SupportCard(Activity activity, Runnable onNewList, Consumer<Consumer<Map.Entry<String, String>>> diagnosis) {
        this.activity = activity;
        this.diagnosis = diagnosis;
        activity.findViewById(R.id.support).setOnClickListener(v -> explain());
        show();
        new Thread(() -> {
            try {
                if (Support.refresh(activity.getApplicationContext())) activity.runOnUiThread(() -> {
                    if (activity.isDestroyed()) return;
                    show();
                    onNewList.run();
                });
            } catch (IOException | RuntimeException offline) {
                // The copy that is there stays; the next start tries again.
            }
        }).start();
    }

    private void show() {
        try {
            device = Support.device(Support.read(activity, Support.DEVICES), Build.MODEL, Build.DISPLAY);
            apps = Support.apps(Support.read(activity, Support.APPS));
        } catch (IOException unreadable) {
            // Not tested is the safe answer.
        }
        TextView badge = activity.findViewById(R.id.supportBadge);
        badge.setText(device.level().label);
        Controls.pill(badge, activity.getColor(switch (device.level()) {
            case VERIFIED -> R.color.active;
            case TESTED -> R.color.accent;
            case UNTESTED -> R.color.warning;
        }));
    }

    private void explain() {
        StringBuilder text = new StringBuilder(activity.getString(switch (device.level()) {
            case VERIFIED -> R.string.support_verified;
            case TESTED -> R.string.support_tested;
            case UNTESTED -> R.string.support_untested;
        }));
        if (!device.date().isEmpty()) text.append(tr("\n확인한 날: %s", device.date()));
        if (device.reports() > 0) text.append(tr("\n제보: %s건", device.reports()));
        StringBuilder other = new StringBuilder();
        List<String> unchecked = unchecked(other);
        text.append(other);
        text.append("\n# ").append(tr("제보하기")).append('\n').append(activity.getString(R.string.support_report));
        new Popup(activity, R.drawable.nav_home, R.color.system_folder, device.level().label)
                .note(Build.MODEL + "  ·  " + Build.DISPLAY).message(text)
                .button(tr("GitHub에 제보하기"), () -> diagnosis.accept(found -> report(found, unchecked))).primary(tr("닫기"), () -> {}).show();
    }

    /** Opens the same GitHub issue form from the About page. */
    void report() {
        List<String> unchecked = unchecked(null);
        diagnosis.accept(found -> report(found, unchecked));
    }

    private List<String> unchecked(StringBuilder summary) {
        List<String> unchecked = new ArrayList<>();
        StringBuilder other = new StringBuilder();
        int installed = 0, checked = 0;
        PackageManager pm = activity.getPackageManager();
        for (Map.Entry<String, List<Support.AppVersion>> app : apps.entrySet()) {
            if (Firmware.china() && app.getKey().equals(HookTargets.BATTERY)) continue; // Only hooked on the global ROM.
            PackageInfo info;
            try {
                info = pm.getPackageInfo(app.getKey(), 0);
            } catch (PackageManager.NameNotFoundException absent) {
                continue;
            }
            installed++;
            if (Support.checked(app.getValue(), info) != null) {
                checked++;
                continue;
            }
            unchecked.add("  - " + app.getKey() + " " + info.versionName + " (" + info.getLongVersionCode() + ", build " + Support.print(info) + ")");
            if (summary == null) continue;
            Support.AppVersion known = app.getValue().get(0);
            other.append("\n- ").append(info.applicationInfo.loadLabel(pm)).append(' ').append(info.versionName)
                    .append(app.getValue().stream().anyMatch(v -> v.code() == info.getLongVersionCode())
                            ? tr(" (번호만 같은 다른 빌드)") : tr(" (확인된 버전 %s)", known.name())).append(known.pinned() ? tr(" · 기능이 멈추기 쉬움") : "");
        }
        if (summary != null)
            summary.append(tr("\n# 앱 버전\n기능이 연결되는 앱 %1$s개 중 %2$s개가 확인된 버전입니다.", installed, checked)).append(other);
        unchecked.add(0, "- Hooked apps at a checked version: " + checked + " of " + installed);
        return unchecked;
    }

    /** Opens GitHub's form, in English like the repository; nothing is posted until the user does it there. */
    private void report(Map.Entry<String, String> found, List<String> apps) {
        String body = DeviceReport.body(List.of("Model: " + Build.MODEL, "Firmware: " + Build.DISPLAY, "Android: " + Build.VERSION.RELEASE,
                "Spectrum: " + BuildConfig.VERSION_NAME), found == null ? null : found.getKey(), found == null ? "" : found.getValue(), apps);
        Uri form = Uri.parse("https://github.com/" + Updates.REPO + "/issues/new").buildUpon()
                .appendQueryParameter("title", "[Report] " + Build.MODEL + " / " + Build.DISPLAY).appendQueryParameter("body", body).build();
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, form));
        } catch (ActivityNotFoundException none) {
            Toast.makeText(activity, tr("웹 브라우저가 없습니다."), Toast.LENGTH_LONG).show();
        }
    }
}
