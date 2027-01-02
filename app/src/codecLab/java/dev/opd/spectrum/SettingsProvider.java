package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;
import dev.opd.spectrum.google.GoogleSettings;
import dev.opd.spectrum.google.HookTargets;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;

/** Gives the Settings app the Spectrum page and runs its changes. Settings itself has no root. */
public final class SettingsProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        // The power menu may restart, nothing else. The framework checks this name against the caller's uid.
        if (!method.equals("reboot") || !"com.android.systemui".equals(getCallingPackage())) check();
        String page = method.equals("set") ? extras == null ? "" : extras.getString("page", "") : arg;
        String value = extras == null ? null : extras.getString("value");
        RootControl root = new RootControl(getContext());
        return switch (method) {
            case "page" -> page.equals("home") ? page(page, Map.of()) : work(() -> read(root, page));
            case "set" -> work(() -> set(root, page, SettingsRows.check(page, arg, value), value, extras.getStringArray("accept")));
            case "pause" -> work(() -> { // For UpdateHooks.
                Bundle result = new Bundle();
                try {
                    StockSettings.Paused paused = new StockSettings(getContext(), root).pauseForUpdate(arg, root::setting);
                    result.putInt("count", paused.count());
                    if (!paused.failed().isEmpty()) result.putString("error", String.join(", ", paused.failed()));
                } catch (IOException failed) {
                    result.putString("error", failed.getMessage());
                }
                return result;
            });
            case "away", "back" -> work(() -> { // For RestartHooks.
                Bundle result = new Bundle();
                try {
                    result.putBoolean("wait", root.tool(method).contains("wait"));
                } catch (IOException failed) {
                    result.putString("error", failed.getMessage());
                }
                return result;
            });
            case "reboot" -> work(() -> {
                Bundle result = new Bundle();
                try {
                    root.softReboot();
                } catch (IOException failed) {
                    result.putString("error", failed.getMessage());
                }
                return result;
            });
            default -> throw new IllegalArgumentException("Unknown method");
        };
    }

    /** Waits its turn behind the app's own checks and changes. */
    private static Bundle work(Callable<Bundle> task) {
        try {
            return RootControl.WORK.submit(task).get();
        } catch (ExecutionException failed) {
            throw new IllegalStateException(failed.getCause());
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(stopped);
        }
    }

    private Bundle set(RootControl root, String page, SettingsRows.Row row, String value, String[] accept) throws InterruptedException {
        Context context = getContext();
        String error = null, out = "";
        MissingTargets missing = null;
        try {
            boolean google = row.command.startsWith(GoogleSettings.PREFIX);
            String action = google ? "gset " + row.command.substring(GoogleSettings.PREFIX.length()) + " " + value
                    : row.command.equals("wakewordset") ? "wakewordset " + (value.equals("1") ? "enable" : "disable")
                    : row.command + " " + (row.key.equals("netflix") && value.equals("1") ? NetflixControls.savedNetflix(context) : value);
            // The targets the user accepted in the Settings app, only as far as this row needs them.
            if (accept != null) {
                if (!HookTargets.forRom(action).containsAll(List.of(accept))) throw new IllegalArgumentException("Unknown target");
                root.addTargets(List.of(accept));
            }
            if (google) root.saveGoogle(row.command, Integer.parseInt(value));
            else out = root.tool(action);
            if (row.key.equals("netflix_device")) NetflixControls.saveNetflix(context, value);
        } catch (MissingTargets needed) {
            missing = needed;
            error = tr("Vector 대상을 추가해야 합니다. Spectrum 앱에서 켜세요."); // For a Settings that still runs the previous version's hook.
        } catch (IOException failed) {
            error = failed.getMessage();
        }
        Bundle result = read(root, page);
        result.putBoolean("reopen", error == null && row.reopen);
        if (missing != null) {
            result.putString("consent", Paragraphs.plain(TargetsDialog.question(missing, context)));
            result.putStringArray("targets", missing.targets.toArray(String[]::new));
        }
        boolean reboot = accept != null && new MissingTargets("", List.of(accept)).reboot();
        boolean touchReboot = row.command.equals("penswitch") && out.contains("touch_reboot");
        if (error != null) result.putString("error", error);
        else if (touchReboot) result.putString("message", tr("펜 설정을 저장했습니다. 터치 설정을 적용하려면 소프트 재부팅하세요."));
        else if (!value.equals("0") && (row.done != null || reboot))
            result.putString("message", (row.done == null ? tr("켰습니다.") : row.done) + (reboot ? tr(" 소프트 재부팅하면 동작합니다.") : ""));
        return result;
    }

    private Bundle read(RootControl root, String page) throws InterruptedException {
        String[] reads = SettingsRows.reads(page);
        String error = null;
        Map<String, String> states = Map.of();
        try {
            states = root.dashboard(reads);
            // One failed read keeps its rows off without hiding the others.
            states.values().removeIf(java.util.Objects::isNull);
            if (states.size() < reads.length) error = tr("일부 상태를 확인하지 못했습니다. 잠시 뒤 다시 여세요.");
        } catch (IOException failed) {
            error = failed.getMessage();
        }
        Bundle result = page(page, states);
        if (error != null) result.putString("error", error);
        return result;
    }

    private Bundle page(String id, Map<String, String> states) {
        Context context = getContext();
        SettingsRows page = new SettingsRows(id, states, context::getString, pkg -> Packages.label(context, pkg), NetflixControls.savedNetflix(context));
        ArrayList<Bundle> rows = new ArrayList<>();
        for (SettingsRows.Row row : page.rows) {
            Bundle item = new Bundle();
            item.putString("type", row.type);
            item.putString("key", row.key);
            item.putString("title", row.title);
            item.putString("summary", row.summary);
            item.putString("warn", row.warn);
            item.putString("info", Paragraphs.plain(row.info));
            item.putBoolean("enabled", row.enabled);
            item.putBoolean("on", row.on);
            item.putString("value", row.value);
            item.putStringArray("values", row.values.toArray(String[]::new));
            item.putStringArray("labels", row.labels.toArray(String[]::new));
            item.putString("page", row.page);
            item.putString("tab", row.tab);
            item.putString("confirm", Paragraphs.plain(row.confirm));
            rows.add(item);
        }
        Bundle result = new Bundle();
        result.putString("title", page.title);
        result.putParcelableArrayList("rows", rows);
        return result;
    }

    /** The Settings app runs as the system user; nothing else may read or change the switches. */
    private static void check() {
        if (Binder.getCallingUid() != Process.SYSTEM_UID) throw new SecurityException("Only for the Settings app");
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) { check(); return null; }
    @Override public String getType(Uri uri) { check(); return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { check(); return null; }
    @Override public int delete(Uri uri, String selection, String[] args) { check(); return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { check(); return 0; }
}
