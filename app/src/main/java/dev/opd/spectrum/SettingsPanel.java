package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.app.Activity;
import android.app.LocaleManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.LocaleList;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Executor;

/** The two pages below the soft reboot button. They work without root, except for installing. */
final class SettingsPanel {
    private final HostActivity activity;
    private final Executor worker;
    private final TextView title, status;
    private final Button check;
    /** A newer release than this one, or null. It outlives the page, which Android makes again when the tablet turns. */
    private static volatile Updates.Release found;
    /** The same on the overview while it shows, or null. */
    private View notice;
    private int taps;
    private Toast told;

    SettingsPanel(HostActivity activity, Executor worker, Runnable recommend, Runnable uninstall, Runnable feedback) {
        this.activity = activity;
        this.worker = worker;
        language();
        if (activity.findViewById(R.id.globalTab) != null) { // Its options only exist in the codecLab build.
            View options = card(R.id.settingsPage, R.string.recommend_title, tr("추천 옵션 %s개 중 아직 쓰지 않는 것을 목록에서 확인하고 한 번에 적용합니다.", Recommended.options().size()));
            Controls.button(Controls.row(options.findViewById(R.id.toolControls)), activity.getString(R.string.recommend_use), recommend);
        }
        View remove = card(R.id.settingsPage, R.string.uninstall_title, activity.getString(R.string.uninstall_help));
        Controls.button(Controls.row(remove.findViewById(R.id.toolControls)), tr("모두 끄고 삭제"), uninstall);
        View update = card(R.id.licensesPage, R.string.update_title, "");
        TextView version = update.findViewById(R.id.toolHelp);
        version.setTextAppearance(R.style.Copy_Title_Item);
        version.setMinHeight(size(R.dimen.size_touch));
        int gap = size(R.dimen.space_s); // The ripple reaches past the text, which stays in line with the rest of the card.
        version.setPadding(gap, size(R.dimen.space_xs), gap, size(R.dimen.space_xs));
        LinearLayout.LayoutParams place = (LinearLayout.LayoutParams) version.getLayoutParams();
        place.leftMargin = place.rightMargin = -gap;
        ((ViewGroup) update).setClipToPadding(false);
        Controls.label(version, activity.getString(R.string.update_version, BuildConfig.VERSION_NAME, "…"));
        new Thread(() -> {
            String build = build();
            ui(() -> Controls.label(version, activity.getString(R.string.update_version, BuildConfig.VERSION_NAME, build)));
        }, "spectrum-build").start();
        version.setBackgroundResource(R.drawable.tap);
        version.setOnClickListener(v -> tapVersion());
        title = update.findViewById(R.id.toolTitle);
        status = update.findViewById(R.id.toolStatus);
        check = Controls.button(Controls.row(update.findViewById(R.id.toolControls)), tr("업데이트 확인"), this::check);
        View report = card(R.id.licensesPage, R.string.feedback_title, activity.getString(R.string.feedback_help));
        Controls.info(report.findViewById(R.id.toolTitle), R.string.support_report);
        Controls.button(Controls.row(report.findViewById(R.id.toolControls)), tr("GitHub에 제보하기"), feedback);
        LinearLayout list = card(R.id.licensesPage, R.string.open_source_title, activity.getString(R.string.open_source_help)).findViewById(R.id.toolControls);
        row(list, new OpenSource("Spectrum", tr("이 앱"), "GPL-3.0", "https://github.com/" + Updates.REPO, "licenses/GPL-3.0.txt"));
        heading(list, R.string.open_source_used);
        for (OpenSource project : OpenSource.USED) if (asset(activity, project.file()) != null) row(list, project);
        heading(list, R.string.open_source_read);
        for (OpenSource project : OpenSource.READ) row(list, project);
        announce();
    }

    /** Looks for a newer release while the app opens. Without an answer nothing shows: nobody asked for one. */
    void look() {
        new Thread(() -> {
            try {
                find();
            } catch (IOException offline) {
                return;
            }
            ui(this::announce);
        }, "spectrum-update").start();
    }

    private static Updates.Release find() throws IOException {
        Updates.Release release = Updates.latest();
        return found = Updates.newer(release.version(), BuildConfig.VERSION_NAME) ? release : null;
    }

    private void announce() {
        if (!check.isEnabled()) return; // It is being installed.
        Updates.Release release = found;
        SharedPreferences prefs = activity.getSharedPreferences("overview", Activity.MODE_PRIVATE);
        activity.<LinearLayout>findViewById(R.id.notice).removeAllViews();
        notice = null;
        if (release == null || release.version().equals(prefs.getString("ignored", ""))) return;
        notice = card(R.id.notice, R.string.update_found, tr("새 버전 %s  ·  현재 버전 %s\n무시하면 다음 버전까지 숨깁니다. 정보 탭에서도 업데이트할 수 있습니다.",
                release.version(), BuildConfig.VERSION_NAME));
        LinearLayout row = Controls.row(notice.findViewById(R.id.toolControls));
        Controls.button(row, tr("무시"), () -> {
            prefs.edit().putString("ignored", release.version()).apply();
            announce();
        });
        Controls.fill(Controls.button(row, tr("업데이트"), () -> offer(release)), R.color.action_blue);
    }

    /** Tells builds of one version apart: the start of the installed APK's SHA-256, so it is also the start of the file's own. */
    private String build() {
        try (InputStream apk = Files.newInputStream(Path.of(activity.getPackageCodePath()))) {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            byte[] part = new byte[1 << 16];
            for (int read; (read = apk.read(part)) > 0; ) hash.update(part, 0, read);
            return HexFormat.of().formatHex(hash.digest(), 0, 4);
        } catch (IOException | NoSuchAlgorithmException unreadable) {
            return "?";
        }
    }

    /** Seven taps open the developer page; the last ones count down. */
    private void tapVersion() {
        if (activity.developer() || activity.findViewById(R.id.developerTab) == null) return; // The tab is only in the codecLab build.
        int left = 7 - ++taps;
        if (left > 3) return;
        if (left == 0) {
            taps = 0;
            activity.developer(true);
        }
        if (told != null) told.cancel(); // Or they would queue up.
        told = Toast.makeText(activity, left == 0 ? tr("개발자 설정을 켰습니다.") : tr("개발자 설정까지 %s번 남았습니다.", left), Toast.LENGTH_SHORT);
        told.show();
    }

    /** Android keeps the choice and makes the page again in that language. */
    private void language() {
        LinearLayout row = Controls.row(card(R.id.settingsPage, R.string.language_title, activity.getString(R.string.language_help)).findViewById(R.id.toolControls));
        language(row, activity.getString(R.string.language_system), "");
        language(row, "한국어", "ko"); // In their own language, for whoever can't read the current one.
        language(row, "English", "en");
    }

    private void language(LinearLayout row, String name, String tag) {
        LocaleManager manager = activity.getSystemService(LocaleManager.class);
        LocaleList now = manager.getApplicationLocales();
        Controls.highlight(Controls.button(row, name, () -> manager.setApplicationLocales(LocaleList.forLanguageTags(tag))),
                tag.equals(now.isEmpty() ? "" : now.get(0).getLanguage()));
    }

    private View card(int pageId, int label, String help) {
        LinearLayout page = activity.findViewById(pageId);
        View card = activity.getLayoutInflater().inflate(R.layout.tool_row, page, false);
        ((TextView) card.findViewById(R.id.toolTitle)).setText(label);
        ((TextView) card.findViewById(R.id.toolHelp)).setText(help);
        card.findViewById(R.id.toolStatus).setVisibility(View.GONE);
        page.addView(card);
        return card;
    }

    private void heading(LinearLayout list, int text) {
        TextView heading = new TextView(activity, null, 0, R.style.Copy);
        heading.setText(text);
        heading.setAccessibilityHeading(true);
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-1, -2);
        place.topMargin = size(R.dimen.space_l);
        list.addView(heading, place);
    }

    private void row(LinearLayout list, OpenSource project) {
        View row = activity.getLayoutInflater().inflate(R.layout.popup_row, list, false);
        row.findViewById(R.id.rowIcon).setVisibility(View.GONE);
        row.findViewById(R.id.rowMark).setVisibility(View.GONE);
        ((TextView) row.findViewById(R.id.rowTitle)).setText(project.name());
        ((TextView) row.findViewById(R.id.rowDetail)).setText(tr(project.license()) + "  ·  " + tr(project.use()));
        row.setOnClickListener(v -> open(project));
        ((LinearLayout.LayoutParams) row.getLayoutParams()).topMargin = size(R.dimen.space_s);
        list.addView(row);
    }

    private void open(OpenSource project) {
        if (project.file() == null) {
            browse(activity, project.url());
            return;
        }
        Popup popup = new Popup(activity, R.drawable.nav_licenses, R.color.system_folder, project.name())
                .note(tr(project.license())).text(OpenSource.reflow(asset(activity, project.file())));
        if (project.url() != null) popup.button(tr("프로젝트 열기"), () -> browse(activity, project.url()));
        popup.primary(tr("닫기"), () -> {}).show();
    }

    static void browse(android.app.Activity activity, String url) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException none) {
            android.widget.Toast.makeText(activity, url, android.widget.Toast.LENGTH_LONG).show();
        }
    }

    static String asset(android.content.Context context, String file) {
        try (InputStream in = context.getAssets().open(file)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException missing) {
            return null;
        }
    }

    private interface Task { void run() throws IOException, InterruptedException; }

    /** Not on the root thread: a download would hold every other card. */
    private void work(Task task) {
        busy(true);
        new Thread(() -> attempt(task), "spectrum-update").start();
    }

    private void attempt(Task task) {
        String message = null;
        try {
            task.run();
        } catch (IOException | InterruptedException failure) {
            message = failure instanceof java.net.UnknownHostException || failure instanceof java.net.SocketException
                    || failure instanceof java.net.SocketTimeoutException || failure.getMessage() == null
                    ? tr("인터넷에 연결하지 못했습니다. 연결을 확인하고 다시 시도하세요.") : failure.getMessage();
        }
        String wrong = message;
        if (wrong != null) ui(() -> {
            busy(false);
            say(wrong);
        });
    }

    private void check() {
        say("");
        work(() -> {
            Updates.Release release = find();
            ui(() -> {
                busy(false);
                announce();
                if (release != null) offer(release);
                else say(tr("최신 버전입니다."));
            });
        });
    }

    private void offer(Updates.Release release) {
        new Popup(activity, R.drawable.nav_settings, R.color.system_folder, "Spectrum " + release.version())
                .note(tr("현재 %s", BuildConfig.VERSION_NAME))
                .message(release.notes().isEmpty() ? tr("새 버전이 있습니다.") : release.notes())
                .cancel().primary(tr("설치"), () -> install(release)).show();
    }

    private void install(Updates.Release release) {
        int[] shown = {-1};
        work(() -> {
            File apk = Updates.download(activity.getApplicationContext(), release, percent -> {
                if (percent / 10 == shown[0]) return; // The status is read aloud, so not every step.
                shown[0] = percent / 10;
                ui(() -> say(tr("내려받는 중 %s%%", percent)));
            });
            if (activity.isDestroyed()) {
                apk.delete();
                return;
            }
            ui(() -> say(tr("설치하는 중입니다. 끝나면 앱이 다시 열립니다.")));
            // In turn with the root changes: the app ends with the install.
            worker.execute(() -> attempt(() -> Updates.install(activity.getApplicationContext(), apk)));
        });
    }

    private void ui(Runnable update) {
        activity.runOnUiThread(() -> { if (!activity.isDestroyed()) update.run(); });
    }

    private void busy(boolean on) {
        check.setEnabled(!on);
        Controls.loading(title, on);
        if (notice == null) return;
        Controls.enable(notice.findViewById(R.id.toolControls), !on);
        Controls.loading(notice.findViewById(R.id.toolTitle), on);
    }

    private void say(String text) {
        for (TextView line : notice == null ? List.of(status) : List.of(status, notice.<TextView>findViewById(R.id.toolStatus))) {
            line.setText(text);
            line.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    private int size(int dimen) {
        return activity.getResources().getDimensionPixelSize(dimen);
    }
}
