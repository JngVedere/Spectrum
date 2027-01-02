package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.Context;
import android.content.pm.PackageInfo;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The lists of devices and hooked app versions somebody checked: the app's own copy, or a newer one from GitHub.
 * They are only shown. What Spectrum may do is decided in {@link Firmware}, never by a downloaded file.
 */
final class Support {
    static final String DEVICES = "devices.json", APPS = "apps.json", FEATURES = "features.json";
    private static final String SOURCE = "https://raw.githubusercontent.com/" + Updates.REPO + "/main/app/src/main/assets/";
    private static final Map<String, String> PRINTS = new ConcurrentHashMap<>();
    private static final long DAY = 24 * 60 * 60 * 1000L;

    enum Level {
        VERIFIED("Verified"), TESTED("Tested"), UNTESTED("Not tested");

        final String label;
        Level(String label) { this.label = label; }

        /** Anything unknown is not a promise. */
        static Level of(String status) {
            return status.equals("verified") ? VERIFIED : status.equals("tested") ? TESTED : UNTESTED;
        }
    }

    record Device(Level level, String date, int reports) {}

    /** {@code print}: see {@link AppBuild}, required for pinned hooks. {@code pinned}: the hooks use names that change with every version of the app. */
    record AppVersion(long code, String print, String name, Level level, boolean pinned) {}

    private Support() {}

    static Device device(String json, String model, String firmware) throws IOException {
        try {
            JSONArray devices = new JSONObject(json).getJSONArray("devices");
            for (int i = 0; i < devices.length(); i++) {
                JSONObject device = devices.getJSONObject(i);
                if (device.getString("model").equals(model) && device.getString("firmware").equals(firmware))
                    return new Device(Level.of(device.getString("status")), device.optString("date"), device.optInt("reports"));
            }
            return new Device(Level.UNTESTED, "", 0);
        } catch (JSONException broken) {
            throw new IOException(tr("지원 목록을 읽지 못했습니다."), broken);
        }
    }

    /** By package, newest version first as in the file. */
    static Map<String, List<AppVersion>> apps(String json) throws IOException {
        try {
            Map<String, List<AppVersion>> apps = new LinkedHashMap<>();
            JSONArray list = new JSONObject(json).getJSONArray("apps");
            for (int i = 0; i < list.length(); i++) {
                JSONArray versions = list.getJSONObject(i).getJSONArray("versions");
                List<AppVersion> found = new ArrayList<>();
                for (int j = 0; j < versions.length(); j++) {
                    JSONObject version = versions.getJSONObject(j);
                    found.add(new AppVersion(version.getLong("code"), version.optString("print"), version.getString("name"), Level.of(version.getString("status")),
                            version.optJSONArray("pinned") != null));
                }
                if (!found.isEmpty()) apps.put(list.getJSONObject(i).getString("package"), found);
            }
            return apps;
        } catch (JSONException broken) {
            throw new IOException(tr("앱 버전 목록을 읽지 못했습니다."), broken);
        }
    }

    /** The hooked apps of each option, by the title of its card. Comes with the hooks, so it is never downloaded. */
    static Map<String, List<String>> features(String json) throws IOException {
        try {
            Map<String, List<String>> features = new LinkedHashMap<>();
            JSONObject list = new JSONObject(json).getJSONObject("features");
            for (Iterator<String> names = list.keys(); names.hasNext(); ) {
                String feature = names.next();
                JSONArray apps = list.getJSONArray(feature);
                List<String> packages = new ArrayList<>();
                for (int i = 0; i < apps.length(); i++) packages.add(apps.getString(i));
                features.put(feature, packages);
            }
            return features;
        } catch (JSONException broken) {
            throw new IOException(tr("기능별 앱 목록을 읽지 못했습니다."), broken);
        }
    }

    /** The checked entry of the installed version, or null. Pinned hooks also require a matching APK build print. */
    static AppVersion checked(List<AppVersion> versions, long installed, Supplier<String> print) {
        for (AppVersion version : versions)
            if (version.code == installed && version.level != Level.UNTESTED
                    && (version.print.isEmpty() ? !version.pinned : version.print.equals(print.get()))) return version;
        return null;
    }

    static AppVersion checked(List<AppVersion> versions, PackageInfo installed) {
        return checked(versions, installed.getLongVersionCode(), () -> print(installed));
    }

    /** An app's {@link AppBuild}, or "?" if its APK can't be read. An update moves the APK, so each path is read once. */
    static String print(PackageInfo app) {
        String path = app.applicationInfo.sourceDir;
        return path == null ? "?" : PRINTS.computeIfAbsent(path, apk -> { // An archived app has none.
            try {
                return AppBuild.print(apk);
            } catch (IOException unreadable) {
                return "?";
            }
        });
    }

    /** The last download, unless a newer Spectrum brought its own list since. */
    static String read(Context app, String name) throws IOException {
        File saved = new File(app.getFilesDir(), name);
        if (saved.lastModified() > Updates.installedAt(app)) return new String(Files.readAllBytes(saved.toPath()), StandardCharsets.UTF_8);
        try (InputStream in = app.getAssets().open(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Fetches whole lists, so nothing about this device is sent. At most once a day; true if there are new ones. */
    static boolean refresh(Context app) throws IOException {
        File last = new File(app.getFilesDir(), DEVICES);
        long age = System.currentTimeMillis() - last.lastModified();
        if (age >= 0 && age < DAY && last.lastModified() > Updates.installedAt(app)) return false;
        String apps = fetch(APPS), devices = fetch(DEVICES);
        apps(apps); // Both must be readable before either replaces the old one.
        device(devices, "", "");
        save(app, APPS, apps);
        save(app, DEVICES, devices); // Last: its date is the one checked above.
        return true;
    }

    private static String fetch(String name) throws IOException {
        HttpURLConnection connection = Updates.open(SOURCE + name);
        try {
            if (connection.getResponseCode() != 200) throw new IOException("HTTP " + connection.getResponseCode());
            try (InputStream in = connection.getInputStream()) {
                return new String(in.readNBytes(1 << 20), StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static void save(Context app, String name, String text) throws IOException {
        File next = new File(app.getFilesDir(), name + ".new");
        Files.write(next.toPath(), text.getBytes(StandardCharsets.UTF_8));
        Files.move(next.toPath(), new File(app.getFilesDir(), name).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
