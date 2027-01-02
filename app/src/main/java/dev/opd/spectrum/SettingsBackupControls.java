package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.widget.LinearLayout;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;

/** Settings backup, previewed import, and undo for the System page. */
final class SettingsBackupControls {
    static final int SAVE_REQUEST = 24, LOAD_REQUEST = 25;

    /** {@code missing} are the Vector targets the changes still need, or null. */
    private record Import(Map<String, String> now, Map<String, String> target, Set<String> skipped, MissingTargets missing) {}

    private final ToolRunner runner;
    private final Runnable afterImport;

    SettingsBackupControls(ToolRunner runner, LinearLayout box, Runnable afterImport) {
        this.runner = runner;
        this.afterImport = afterImport;
        LinearLayout row = Controls.row(box);
        runner.action(row, R.string.backup_title, tr("파일로 저장"), () -> runner.pickDocument(
                new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json")
                        .putExtra(Intent.EXTRA_TITLE, "spectrum-settings-" + LocalDate.now() + ".json"),
                SAVE_REQUEST));
        runner.action(row, R.string.backup_title, tr("파일에서 가져오기"),
                () -> runner.pickDocument(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"), LOAD_REQUEST));
        runner.action(row, R.string.backup_title, tr("되돌리기"), this::undo);
    }

    void save(Uri file) {
        runner.whenReady(() -> write(file));
    }

    void load(Uri file) {
        runner.whenReady(() -> preview(() -> {
            try (InputStream in = runner.activity.getContentResolver().openInputStream(file)) {
                byte[] data = in == null ? new byte[0] : in.readNBytes(SettingsBackup.MAX_BYTES + 1);
                if (data.length > SettingsBackup.MAX_BYTES) throw new IOException(tr("파일이 너무 큽니다. Spectrum 설정 파일인지 확인하세요."));
                return new String(data, StandardCharsets.UTF_8);
            }
        }, tr("설정 가져오기"), true));
    }

    private String saved() throws IOException, InterruptedException {
        return SettingsBackup.write(SettingsBackup.read(runner.root.tool("saved")), Build.DISPLAY);
    }

    private void write(Uri file) {
        runner.runPage(R.string.backup_title, () -> {
            byte[] data = saved().getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = runner.activity.getContentResolver().openOutputStream(file, "wt")) {
                if (out == null) throw new IOException(tr("파일에 쓸 수 없습니다. 다른 위치를 고르세요."));
                out.write(data);
            }
            return data.length;
        }, size -> runner.message(tr("설정을 저장했습니다.")));
    }

    private Path undoFile() {
        return runner.activity.getNoBackupFilesDir().toPath().resolve("settings-before-import.json");
    }

    private void undo() {
        if (Files.exists(undoFile())) preview(() -> new String(Files.readAllBytes(undoFile()), StandardCharsets.UTF_8), tr("가져오기 전으로 되돌리기"), false);
        else runner.message(R.string.backup_title, tr("되돌릴 설정이 없습니다. 파일을 가져온 적이 있어야 합니다."));
    }

    /** Shows what would change before anything does. An import keeps the current settings first, for the undo. */
    private void preview(Callable<String> file, String title, boolean keep) {
        runner.runPage(R.string.backup_title, () -> {
            Map<String, String> wanted = SettingsBackup.parse(file.call()), now = SettingsBackup.read(runner.root.tool("saved"));
            Set<String> installed = new HashSet<>(), skipped = new TreeSet<>();
            for (Map.Entry<String, String> app : AppList.installed(runner.activity)) installed.add(app.getKey());
            Map<String, String> target = SettingsBackup.target(now, wanted, installed::contains, skipped);
            if (!runner.activity.developer()) target.put("backtap", now.getOrDefault("backtap", BackTap.OFF)); // Its features stay off with the page.
            if (!runner.activity.developer()) SettingsBackup.keep(now, target, "battery.ai");
            MissingTargets missing = null;
            try {
                runner.root.require("scopecheck", SettingsBackup.targets(now, target));
            } catch (MissingTargets needed) {
                missing = needed;
            }
            return new Import(now, target, skipped, missing);
        }, change -> {
            List<String> keys = SettingsBackup.changes(change.now, change.target);
            String skipped = skipped(change.skipped);
            if (keys.isEmpty()) { runner.message(tr("바뀔 설정이 없습니다.") + skipped); return; }
            StringBuilder text = new StringBuilder();
            for (String key : keys) text.append("- ").append(SettingsBackup.describe(key, change.now, change.target, pkg -> Packages.label(runner.activity, pkg))).append('\n');
            boolean ask = change.missing != null;
            if (ask) text.append(tr("\n이 설정에 필요해 Vector 대상에 추가할 앱: ")).append(String.join(", ", TargetsDialog.names(change.missing, runner.activity))).append('\n');
            new Popup(runner.activity, R.drawable.nav_system, R.color.system_folder, title).note(tr("바뀌는 설정 %s개", keys.size()))
                    .message(text + skipped + tr("\n바꾸는 동안 홈 화면, 설정 앱 등이 다시 시작될 수 있습니다."))
                    .cancel().primary(ask ? tr("수락") : tr("적용"), () -> apply(change, keep)).show();
        });
    }

    private void apply(Import change, boolean keep) {
        runner.runPage(R.string.backup_title, () -> {
            if (change.missing != null) runner.root.addTargets(change.missing.targets); // Without them nothing is imported.
            if (keep) Files.write(undoFile(), SettingsBackup.write(change.now, Build.DISPLAY).getBytes(StandardCharsets.UTF_8));
            runner.root.many(true);
            try {
                return SettingsBackup.apply(change.now, change.target, change.skipped, pkg -> Packages.label(runner.activity, pkg),
                        runner.activity.counting(runner.root, SettingsBackup.changes(change.now, change.target).size()));
            } finally {
                runner.root.many(false);
            }
        }, result -> {
            runner.activity.needsReboot("backup", true);
            runner.message(tr("%s개를 바꿨습니다. 소프트 재부팅하면 모두 반영됩니다.", result.done())
                    + (result.failed().isEmpty() ? "" : tr("\n바꾸지 못함:\n") + String.join("\n", result.failed())) + skipped(result.skipped()));
            runner.activity.reloadApps();
            afterImport.run();
        });
    }

    private static String skipped(Set<String> apps) {
        return apps.isEmpty() ? "" : tr("\n설치되지 않아 건너뛴 앱: ") + String.join(", ", apps);
    }
}
