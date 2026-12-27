package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds, downloads and installs a newer Spectrum from its GitHub releases. The app looks for one when it opens; it only installs when the user asks. */
final class Updates {
    /** "owner/name" of the repository with the releases. */
    static final String REPO = "JngVedere/Spectrum";
    private static final int LIMIT = 100 * 1024 * 1024;
    private static final String APK = "update";

    record Release(String version, String notes, String apk) {}

    private Updates() {}

    static Release latest() throws IOException {
        HttpURLConnection connection = open("https://api.github.com/repos/" + REPO + "/releases/latest");
        try {
            int code = connection.getResponseCode();
            if (code == 404) throw new IOException(tr("아직 배포된 버전이 없습니다."));
            if (code != 200) throw new IOException(tr("업데이트를 확인하지 못했습니다 (HTTP %s). 잠시 뒤 다시 시도하세요.", code));
            try (InputStream in = connection.getInputStream()) {
                return parse(new String(in.readNBytes(1 << 20), StandardCharsets.UTF_8));
            }
        } finally {
            connection.disconnect();
        }
    }

    static Release parse(String json) throws IOException {
        try {
            JSONObject release = new JSONObject(json);
            JSONArray files = release.getJSONArray("assets");
            for (int i = 0; i < files.length(); i++) {
                String url = files.getJSONObject(i).getString("browser_download_url");
                if (url.startsWith("https://github.com/") && url.endsWith(".apk"))
                    return new Release(release.getString("tag_name").replaceFirst("^v", ""), release.optString("body").replace("**", "").trim(), url);
            }
        } catch (JSONException broken) {
            throw new IOException(tr("업데이트 정보를 읽지 못했습니다."), broken);
        }
        throw new IOException(tr("최신 버전에 설치 파일이 없습니다."));
    }

    /** Compares the leading numbers only: 0.10.0 is newer than 0.9.1, and "-codec-lab" does not count. */
    static boolean newer(String offered, String installed) {
        int[] a = numbers(offered), b = numbers(installed);
        for (int i = 0; i < a.length; i++) if (a[i] != b[i]) return a[i] > b[i];
        return false;
    }

    private static int[] numbers(String version) {
        int[] parts = new int[4];
        Matcher m = Pattern.compile("^(\\d{1,8})(?:\\.(\\d{1,8}))?(?:\\.(\\d{1,8}))?(?:\\.(\\d{1,8}))?").matcher(version);
        if (m.find()) for (int i = 0; i < 4; i++) if (m.group(i + 1) != null) parts[i] = Integer.parseInt(m.group(i + 1));
        return parts;
    }

    static File download(Context app, Release release, IntConsumer percent) throws IOException {
        // One file each: a second download must not change the one that is being installed.
        File apk = File.createTempFile(APK, null, app.getCacheDir());
        boolean complete = false;
        HttpURLConnection connection = open(release.apk());
        try (InputStream in = connection.getInputStream(); OutputStream out = Files.newOutputStream(apk.toPath())) {
            long size = connection.getContentLengthLong(), done = 0;
            byte[] buffer = new byte[1 << 16];
            for (int n; (n = in.read(buffer)) > 0; ) {
                out.write(buffer, 0, n);
                if ((done += n) > LIMIT) throw new IOException(tr("설치 파일이 너무 큽니다."));
                if (size > 0) percent.accept((int) (done * 100 / size));
            }
            if (size > 0 && done != size) throw new IOException(tr("다운로드가 끊겼습니다. 다시 시도하세요."));
            complete = true;
        } finally {
            if (!complete) apk.delete();
            connection.disconnect();
        }
        return apk;
    }

    /** Ends this process when it works. Android checks that the signature is the installed one's. */
    static void install(Context app, File apk) throws IOException, InterruptedException {
        PackageInfo info = app.getPackageManager().getPackageArchiveInfo(apk.getPath(), 0);
        if (info == null || !app.getPackageName().equals(info.packageName)) throw new IOException(tr("Spectrum 설치 파일이 아닙니다."));
        String script;
        try (InputStream in = app.getResources().openRawResource(R.raw.update)) {
            script = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
        app.getSharedPreferences("update", Context.MODE_PRIVATE).edit().putLong("from", installedAt(app)).commit();
        File output = File.createTempFile("result", null, app.getCacheDir());
        String result;
        int code;
        try {
            Process process;
            try {
                process = new ProcessBuilder("su", "-c", "set -- " + apk.length() + "\n" + script)
                        .redirectInput(apk).redirectErrorStream(true).redirectOutput(output).start();
            } catch (IOException unavailable) {
                throw new IOException(tr("su를 실행할 수 없습니다. 루트 환경을 확인하세요."), unavailable);
            }
            // Left running when late: stopping it could cut an install short.
            if (!process.waitFor(3, TimeUnit.MINUTES)) throw new IOException(tr("설치가 아직 끝나지 않았습니다. 잠시 뒤 앱 버전을 확인하세요."));
            result = new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8);
            code = process.exitValue();
        } finally {
            output.delete();
            apk.delete();
        }
        if (code == 0) return;
        throw new IOException(code == 10 ? tr("루트 권한을 확인하지 못했습니다. 권한 관리자에서 Spectrum을 확인하세요.")
                : code == 45 ? tr("지금 앱을 설치하면 기기가 멈출 수 있어 취소했습니다. 전체 재부팅한 뒤 다시 시도하세요.")
                : result.contains("UPDATE_INCOMPATIBLE") ? tr("서명이 달라 설치할 수 없습니다.")
                : result.contains("VERSION_DOWNGRADE") ? tr("설치된 버전보다 낮은 버전입니다.")
                : tr("설치하지 못했습니다. ") + result.trim());
    }

    /** True after an update from here, until {@link #seen}: the screen can open twice right after the install. */
    static boolean finished(Context app) {
        long from = app.getSharedPreferences("update", Context.MODE_PRIVATE).getLong("from", 0);
        if (from == 0 || from == installedAt(app)) return false;
        File[] left = app.getCacheDir().listFiles((dir, name) -> name.startsWith(APK));
        if (left != null) for (File apk : left) apk.delete();
        return true;
    }

    /** The user answered the question about the soft reboot. */
    static void seen(Context app) {
        app.getSharedPreferences("update", Context.MODE_PRIVATE).edit().clear().commit();
    }

    static long installedAt(Context app) {
        try {
            return app.getPackageManager().getPackageInfo(app.getPackageName(), 0).lastUpdateTime;
        } catch (PackageManager.NameNotFoundException impossible) {
            throw new AssertionError(impossible);
        }
    }

    static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(15_000);
        connection.setReadTimeout(30_000);
        return connection;
    }
}
