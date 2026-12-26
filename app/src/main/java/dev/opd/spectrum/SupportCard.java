package dev.opd.spectrum;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/** The mark beside the firmware on the overview: whether somebody checked this device, and the versions of the hooked apps. */
final class SupportCard {
    private final MainActivity activity;
    private Support.Device device = new Support.Device(Support.Level.UNTESTED, "", 0);
    private Map<String, List<Support.AppVersion>> apps = Map.of();

    SupportCard(MainActivity activity) {
        this.activity = activity;
        activity.findViewById(R.id.support).setOnClickListener(v -> explain());
        show();
        new Thread(() -> {
            try {
                if (Support.refresh(activity.getApplicationContext())) activity.runOnUiThread(() -> {
                    if (!activity.isDestroyed()) show();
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
        int color = activity.getColor(switch (device.level()) {
            case VERIFIED -> R.color.active;
            case TESTED -> R.color.accent;
            case UNTESTED -> R.color.warning;
        });
        badge.setTextColor(color);
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(16 * activity.getResources().getDisplayMetrics().density);
        pill.setColor(color & 0xFFFFFF | 0x2E000000);
        badge.setBackground(pill);
    }

    private void explain() {
        StringBuilder text = new StringBuilder(activity.getString(switch (device.level()) {
            case VERIFIED -> R.string.support_verified;
            case TESTED -> R.string.support_tested;
            case UNTESTED -> R.string.support_untested;
        }));
        if (!device.date().isEmpty()) text.append("\n확인한 날: ").append(device.date());
        if (device.reports() > 0) text.append("\n제보: ").append(device.reports()).append("건");
        StringBuilder other = new StringBuilder(), versions = new StringBuilder();
        int installed = 0, checked = 0;
        PackageManager pm = activity.getPackageManager();
        for (Map.Entry<String, List<Support.AppVersion>> app : apps.entrySet()) {
            PackageInfo info;
            try {
                info = pm.getPackageInfo(app.getKey(), 0);
            } catch (PackageManager.NameNotFoundException absent) {
                continue;
            }
            installed++;
            versions.append("- ").append(app.getKey()).append(' ').append(info.versionName).append(" (").append(info.getLongVersionCode()).append(")\n");
            if (Support.checked(app.getValue(), info.getLongVersionCode()) != null) {
                checked++;
                continue;
            }
            Support.AppVersion known = app.getValue().get(0);
            other.append("\n• ").append(info.applicationInfo.loadLabel(pm)).append(' ').append(info.versionName)
                    .append(" (확인된 버전 ").append(known.name()).append(')').append(known.pinned() ? " · 기능이 멈추기 쉬움" : "");
        }
        text.append("\n\n기능이 연결되는 앱 ").append(installed).append("개 중 ").append(checked).append("개가 확인된 버전입니다.").append(other);
        text.append("\n\n").append(activity.getString(R.string.support_report));
        new Popup(activity, R.drawable.nav_home, R.color.system_folder, device.level().label)
                .note(Build.MODEL + "  ·  " + Build.DISPLAY).message(text)
                .button("제보하기", () -> report(versions.toString())).primary("닫기", () -> {}).show();
    }

    /** Opens GitHub's form; nothing is posted until the user does it there. */
    private void report(String versions) {
        String body = "- 모델: " + Build.MODEL + "\n- 펌웨어: " + Build.DISPLAY + "\n- Android: " + Build.VERSION.RELEASE
                + "\n- Spectrum: " + BuildConfig.VERSION_NAME + "\n\n### 잘 되는 기능\n\n\n### 안 되는 기능\n\n\n### 앱 버전\n\n" + versions;
        Uri form = Uri.parse("https://github.com/" + Updates.REPO + "/issues/new").buildUpon()
                .appendQueryParameter("title", "[기기 제보] " + Build.MODEL + " / " + Build.DISPLAY).appendQueryParameter("body", body).build();
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, form));
        } catch (ActivityNotFoundException none) {
            Toast.makeText(activity, "웹 브라우저가 없습니다.", Toast.LENGTH_LONG).show();
        }
    }
}
