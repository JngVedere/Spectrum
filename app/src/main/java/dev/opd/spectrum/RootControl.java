package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import dev.opd.spectrum.google.GoogleSettings;
import dev.opd.spectrum.google.HookTargets;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

final class RootControl {
    /** What has to be done, in this order, before the hooks run. */
    enum Step { INSTALL, REBOOT, ENABLE, NONE }

    /** {@code missing} are the modules the hooks need that don't run, with why. {@code absent} of them are not installed. */
    record State(String modules, Map<String, String> missing, Set<String> absent, Step step, Gpu gpu, String note, int original, boolean supported) {}

    private final Context app;
    private final SharedPreferences backup;
    private static volatile boolean hooked;

    RootControl(Context context) {
        app = context.getApplicationContext();
        backup = app.getSharedPreferences("gpu", Context.MODE_PRIVATE);
    }

    private static String module(String value) {
        return switch (value) {
            case "installed" -> tr("설치됨");
            case "disabled" -> tr("비활성");
            case "waiting" -> tr("재부팅 필요");
            case "off" -> tr("Spectrum 꺼짐");
            default -> tr("미감지");
        };
    }

    private boolean many;
    /** Vector's list while {@link #many} changes run; null if it has to be read again. */
    private String list;
    /** Single serial worker shared by UI, services, tiles, widgets and provider for root reads and writes. */
    static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final ExecutorService READS = Executors.newFixedThreadPool(4);

    /**
     * Runs them side by side and waits for all. Only for reads that don't depend on each other: called on the one worker,
     * so that no change runs meanwhile.
     */
    static <T> List<Future<T>> together(Collection<Callable<T>> reads) throws InterruptedException {
        return READS.invokeAll(reads);
    }

    synchronized State inspect() throws IOException, InterruptedException {
        String output = run("set --\n");
        if (!hooked) try {
            execute("set -- hook\n", R.raw.reboot, null);
            hooked = true;
        } catch (IOException ignored) {
            // Only KernelSU's own button needs the file early; Spectrum's soft reboot writes it again.
        }
        String[] fields = output.split("\\s+", 5);
        if (fields.length < 4 || !fields[0].equals("ROOT")) throw new IOException(tr("루트 응답을 확인할 수 없습니다."));
        String modules = tr("KernelSU 계열  ·  ") + (fields[1].equals("found") ? tr("감지됨") : tr("미확인"))
                + "\nZygisk Next  ·  " + module(fields[2]) + "\nVector  ·  " + module(fields[3]);
        Map<String, String> missing = new TreeMap<>(Map.of("Zygisk Next", module(fields[2]), "Vector", module(fields[3])));
        missing.values().removeIf(module("installed")::equals);
        Set<String> absent = new TreeSet<>(missing.keySet());
        absent.removeIf(name -> !missing.get(name).equals(module("absent")));
        Step step = missing.isEmpty() ? Step.NONE : !absent.isEmpty() || missing.containsValue(module("disabled")) ? Step.INSTALL
                : missing.containsValue(module("waiting")) ? Step.REBOOT : Step.ENABLE;
        String note = tr("GPU 주파수 정보를 확인하지 못해 변경을 잠갔습니다.");
        if (fields.length == 5) {
            if (fields[4].equals("unsupported")) note = tr("Android 17에서만 쓸 수 있습니다.");
            else if (fields[4].startsWith("GPU ")) {
                try {
                    Gpu gpu = Gpu.parse(fields[4]);
                    int original = backup.getInt(gpu.boot().toString(), gpu.floor());
                    if (original != Gpu.AUTO && !gpu.rates().contains(original)) {
                        throw new IOException(tr("저장된 복원 값이 현재 GPU와 맞지 않습니다."));
                    }
                    return new State(modules, missing, absent, step, gpu, "", original, true);
                } catch (IllegalArgumentException invalidTable) {
                    note = tr("지원 주파수와 현재 값이 맞지 않아 변경을 잠갔습니다.");
                }
            }
        }
        return new State(modules, missing, absent, step, null, note, 0, fields.length == 5 && !fields[4].equals("unsupported"));
    }

    void change(State state, int target) throws IOException, InterruptedException {
        Gpu gpu = state.gpu();
        String args = gpu.arguments(target);
        String boot = gpu.boot().toString();
        if (!backup.edit().clear().putInt(boot, state.original()).commit()) {
            throw new IOException(tr("원래 값을 저장하지 못해 변경을 취소했습니다."));
        }
        run(args);
        if (target == state.original()) backup.edit().clear().apply();
    }

    void toggleIfpc(Gpu gpu) throws IOException, InterruptedException {
        run(gpu.toggleIfpc());
    }

    String script(int id) throws IOException {
        try (InputStream in = app.getResources().openRawResource(id)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }

    private String run(String args) throws IOException, InterruptedException {
        return new String(execute(args, R.raw.control, null), StandardCharsets.UTF_8).trim();
    }

    byte[] audio(String operation, byte[] xml) throws IOException, InterruptedException {
        if (!operation.matches("read|save (absent|[a-f0-9]{64}) (absent|[a-f0-9]{64})")) {
            throw new IOException(tr("오디오 작업 값이 올바르지 않습니다."));
        }
        return execute("set -- " + operation + "\n", R.raw.audio, xml);
    }

    /** The named reads in one root call. Failed ones are missing. */
    Map<String, String> dashboard(String... actions) throws IOException, InterruptedException {
        Map<String, String> reports = RootActions.parseDashboard(new String(execute("set -- dashboard " + String.join(" ", actions) + "\n", R.raw.tools, null), StandardCharsets.UTF_8));
        reports.computeIfPresent("google", (key, report) -> googleStatus(report));
        return reports;
    }

    String tool(String action) throws IOException, InterruptedException {
        if (!RootActions.known(action)) throw new IOException(tr("지원하지 않는 작업입니다."));
        return perform(action);
    }

    private String googleStatus(String report) {
        String problem = Packages.problem(app, GoogleSettings.GOOGLE);
        return problem == null ? report : report + "\ngsa=" + problem;
    }

    private String perform(String action) throws IOException, InterruptedException {
        if (action.equals("gset cts 1") || action.equals("gset hotword 1")) {
            String problem = Packages.problem(app, GoogleSettings.GOOGLE);
            if (problem != null) throw new IOException("Google · " + problem);
        }
        byte[] input = null;
        if (action.equals("koreanset 1")) {
            Set<String> skipped = KoreanApps.skipped(app);
            input = KoreanApps.without(script(R.raw.korean), skipped).getBytes(StandardCharsets.UTF_8);
            action += KoreanApps.off(skipped);
        }
        if (action.startsWith("ofrcset ") && action.contains(",")) {
            String requested = action.substring(8);
            String current = new String(execute("set -- ofrc\n", R.raw.tools, null), StandardCharsets.UTF_8);
            if (!GameFrames.extraAppsUnavailable(current) || GameFrames.adds(DeviceOptions.used(current), requested))
                input = loader(GameFrames.apps(requested));
        }
        Set<String> targets = HookTargets.forRom(action);
        if (action.startsWith("btphoneset ")) {
            for (String pkg : targets) {
                if (pkg.equals(HookTargets.SYSTEM)) continue;
                String problem = Packages.problem(app, pkg);
                if (problem != null) throw new IOException(tr(HookTargets.ALL.get(pkg)) + " · " + problem + " (" + pkg + ")");
            }
        }
        String given = many && !targets.isEmpty() ? given() : "";
        if (action.endsWith(" 0")) list = null; // Switching off can take a target out.
        String report = new String(execute(given + needs(targets) + "set -- " + action + "\n", R.raw.tools, input), StandardCharsets.UTF_8).trim();
        return action.equals("google") || action.equals("google services") ? googleStatus(report) : report;
    }

    /** ColorX's loader, changed to accept these apps. */
    private byte[] loader(List<String> apps) throws IOException {
        try (ZipFile colorx = new ZipFile(app.getPackageManager().getApplicationInfo(GameFrames.COLORX, 0).sourceDir);
             InputStream file = colorx.getInputStream(new ZipEntry("lib/arm64-v8a/" + GameFrames.LOADER))) {
            return GameFrames.loader(file.readAllBytes(), apps);
        } catch (PackageManager.NameNotFoundException | IllegalArgumentException | NullPointerException unknown) {
            throw new IOException(tr("설치된 ColorOS 보간 프로그램으로는 이 앱들에 보간을 쓸 수 없습니다."));
        }
    }

    /** From now on Vector's list is read once for the changes that follow, not for each. Only on the one worker. */
    void many(boolean on) {
        many = on;
        list = null;
    }

    private String given() throws IOException, InterruptedException {
        if (list == null) {
            list = new String(execute("set -- scopelist\n", R.raw.tools, null), StandardCharsets.UTF_8).trim();
            if (!list.matches("[\\w\\s.-]+")) list = "";
        }
        return list.isEmpty() ? "" : "given_list='" + list + "'\n";
    }

    /** What tools.sh compares with Vector's list before it does anything. The debug build has no hooks. */
    private static String needs(Set<String> targets) {
        return targets.isEmpty() || !BuildConfig.BUILD_TYPE.equals("codecLab") ? "" : "need='" + String.join(" ", targets) + "'\n";
    }

    /** Throws MissingTargets unless Vector lists all of them; changes nothing the user has to agree to. {@code action} is what they are for. */
    void require(String action, Set<String> targets) throws IOException, InterruptedException {
        try {
            if (!targets.isEmpty()) execute(needs(targets) + "set -- scopecheck\n", R.raw.tools, null);
        } catch (MissingTargets missing) {
            throw new MissingTargets(action, missing.targets);
        }
    }

    /** Only after the user agreed. */
    void addTargets(List<String> targets) throws IOException, InterruptedException {
        tool("scopeadd " + String.join(" ", targets));
    }

    void softReboot() throws IOException, InterruptedException {
        execute("set -- start\n", R.raw.reboot, null);
    }

    String saveGoogle(String key, int value) throws IOException, InterruptedException {
        GoogleSettings.check(key, value);
        perform("gset " + key.substring(GoogleSettings.PREFIX.length()) + " " + value); // Reads the saved value back.
        String result = tool("google services");
        if (!String.valueOf(value).equals(GoogleSettings.parseGetprop(result).get(key))) {
            throw new IOException(tr("Google 설정을 다시 읽은 값이 다릅니다. 새로고침하세요."));
        }
        return result;
    }

    /** An action of SettingsBackup, which compares what was saved once all are done. */
    String setting(String action) throws IOException, InterruptedException {
        if (!action.startsWith("gset ")) return tool(action);
        String[] part = action.split(" ");
        GoogleSettings.check(GoogleSettings.PREFIX + part[1], Integer.parseInt(part[2]));
        return perform(action);
    }

    String overlay(String action, byte[] font) throws IOException, InterruptedException {
        if (font != null && action.equals("font apply") && font.length > 0 && font.length <= 24 * 1024 * 1024) {
            try {
                action += " " + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(font));
            } catch (NoSuchAlgorithmException impossible) {
                throw new AssertionError(impossible);
            }
        } else if (font != null || !action.matches("(font|lhdc) (status|on|off)|lhdc apply [a-f0-9]{2}(:[a-f0-9]{2}){2}(,[a-f0-9]{2}(:[a-f0-9]{2}){2}){0,31}")) {
            throw new IOException(tr("파일 또는 주소 형식이 맞지 않습니다."));
        }
        String result = new String(execute("set -- " + action + "\n", R.raw.overlay, font), StandardCharsets.UTF_8).trim();
        boolean active = result.equals("active") || result.startsWith("active\nAddressBlacklist=");
        // "off" is a file or list that is kept but not in use.
        boolean off = result.equals("stock") || result.equals("off") || result.startsWith("off\nAddressBlacklist=");
        if (!(active || off) || ((action.contains(" apply ") || action.endsWith(" on")) && !active)
                || (action.endsWith(" off") && active)) throw new IOException(tr("임시 파일 상태를 확인하지 못했습니다."));
        return result;
    }

    OpdScale.State scaleState(String pkg) throws IOException, InterruptedException {
        return OpdScale.parse(new String(execute("set -- opdscale\n", R.raw.opd, null), StandardCharsets.UTF_8), pkg);
    }

    void scaleEdit(String pkg, OpdScale.Edit edit, boolean last) throws IOException, InterruptedException {
        if (!AudioPolicy.validPackage(pkg) || pkg.equals(app.getPackageName()) || !OpdScale.writable(edit.flag()))
            throw new IOException(tr("지원하지 않는 작업입니다."));
        String action = (edit.enable() ? "enable " : "reset ") + (last ? "" : "--no-kill ");
        execute("set -- opdscaleedit " + action + edit.flag() + " " + pkg + "\n", R.raw.opd, null);
    }

    Map<OpdSetting, String> opd(List<OpdSetting> keys) throws IOException, InterruptedException {
        StringBuilder args = new StringBuilder("set -- opd");
        for (OpdSetting key : keys) args.append(' ').append(key.table).append(' ').append(key.key);
        return OpdSetting.parse(keys, new String(execute(args + "\n", R.raw.opd, null), StandardCharsets.UTF_8).trim());
    }

    Map<OpdSetting, String> opdAll() throws IOException, InterruptedException {
        String report = new String(execute("set -- opdall\n", R.raw.opd, null), StandardCharsets.UTF_8);
        return OpdSetting.parseAll(report.stripTrailing());
    }

    void opdSet(OpdSetting key, String before, String value) throws IOException, InterruptedException {
        if (!key.valid(before) || !key.valid(value)) throw new IOException(tr("지원하지 않는 작업입니다."));
        execute("set -- opdset " + key.table + " " + key.key + " " + quote(before) + " " + quote(value) + "\n", R.raw.opd, null);
    }

    /** One shell word; free text such as a device name is single-quoted. */
    static String quote(String value) {
        return value.matches("[A-Za-z0-9_.-]+") ? value : "'" + value.replace("'", "'\\''") + "'";
    }

    void opdTrigger(String action) throws IOException, InterruptedException {
        if (!"search".equals(action) && !"assist".equals(action)) throw new IOException(tr("지원하지 않는 작업입니다."));
        String out = new String(execute("set -- opdtrigger " + action + "\n", R.raw.opd, null), StandardCharsets.UTF_8).trim();
        if (!"ok".equals(out)) throw new IOException(tr("요청을 실행하지 못했습니다."));
    }

    String opdRate() throws IOException, InterruptedException {
        String[] lines = new String(execute("set -- opdrate\n", R.raw.opd, null), StandardCharsets.UTF_8).trim().split("\n", -1);
        if (lines.length != 2 || !lines[1].equals("end") || lines[0].equals("unknown")) throw new IOException(tr("설정값을 확인하지 못했습니다."));
        return lines[0];
    }

    OpdRefreshRate.Change opdRateSet(String mode) throws IOException, InterruptedException {
        if (!OpdRefreshRate.validMode(mode) && !"release".equals(mode)) throw new IOException(tr("지원하지 않는 작업입니다."));
        String out = new String(execute("set -- opdrateset " + mode + "\n", R.raw.opd, null), StandardCharsets.UTF_8).trim();
        return "applied".equals(out) ? OpdRefreshRate.Change.APPLIED : OpdRefreshRate.Change.COLOROS_ONLY;
    }

    String globalSearch() throws IOException, InterruptedException {
        return new String(execute("set -- globalsearch\n", R.raw.tools, null), StandardCharsets.UTF_8).trim();
    }

    void globalSearchSet(String target) throws IOException, InterruptedException {
        if (!GlobalSearch.validTarget(target)) throw new IOException(tr("지원하지 않는 작업입니다."));
        // Single-quoted so an inner-class Activity name containing '$' is never expanded by sh.
        execute("set -- globalsearchset '" + target + "'\n", R.raw.tools, null);
    }

    String[] localeRegion() throws IOException, InterruptedException {
        String out = new String(execute("set -- localeregion\n", R.raw.tools, null), StandardCharsets.UTF_8);
        String[] lines = out.split("\n", -1);
        if (lines.length < 2 || lines[0].trim().isEmpty()) throw new IOException(tr("설정값을 확인하지 못했습니다."));
        return new String[] {lines[0].trim(), lines[1].trim()};
    }

    void localeRegionSet(boolean restore, String targetTags, String saveOriginal) throws IOException, InterruptedException {
        String region = LocaleRegion.regionOf(targetTags);
        if (!LocaleRegion.validTags(targetTags)
                || (!restore && !LocaleRegion.validRegion(region))
                || (saveOriginal != null && !saveOriginal.isEmpty() && !LocaleRegion.validTags(saveOriginal))) {
            throw new IOException(tr("지원하지 않는 작업입니다."));
        }
        String save = !restore && saveOriginal != null && !saveOriginal.isEmpty() ? " '" + saveOriginal + "'" : "";
        execute("set -- localeregionset " + (restore ? "restore" : "set") + " '" + targetTags + "' '" + region + "'" + save + "\n", R.raw.tools, null);
    }

    private byte[] execute(String args, int resource, byte[] input) throws IOException, InterruptedException {
        String body = script(resource);
        if (resource == R.raw.overlay) {
            // Only the two stock resource paths are shared system-wide, never executable files.
            body = "exec /system/bin/nsenter -t 1 -m -- /system/bin/sh -c '"
                    + body.replace("'", "'\\''") + "' spectrum \"$@\"";
        }
        String command = args + script(R.raw.device) + "\n" + body;
        // Audio policies exceed pipe and command-line limits. Keep the XML out of the shell text.
        File output = File.createTempFile("result", null, app.getCacheDir());
        File payload = null;
        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder("su", "-c", command).redirectOutput(output);
            if (input != null) {
                payload = File.createTempFile("policy", null, app.getCacheDir());
                Files.write(payload.toPath(), input);
                builder.redirectInput(payload);
            }
            try {
                process = builder.start();
            } catch (IOException unavailable) {
                throw new IOException(tr("KernelSU의 ‘슈퍼유저’에서 Spectrum을 허용하세요. 승인 창은 따로 뜨지 않습니다."), unavailable);
            }
            if (!process.waitFor(25, TimeUnit.SECONDS)) {
                throw new IOException(tr("응답 시간이 초과되었습니다. 상태를 다시 확인하세요."));
            }
            if (output.length() > 1048583) throw new IOException(tr("정책 파일이 너무 큽니다."));
            byte[] result = Files.readAllBytes(output.toPath());
            int code = process.exitValue();
            if (code == 0) return result;
            if (args.equals("set --\n") && (code == 11 || code == 12)) {
                String header = new String(result, StandardCharsets.UTF_8).trim();
                return (header + (code == 11 ? " unsupported" : " unavailable")).getBytes(StandardCharsets.UTF_8);
            }
            if (code == 38 && resource == R.raw.tools) {
                List<String> missing = HookTargets.missing(new String(result, StandardCharsets.UTF_8));
                if (!missing.isEmpty()) throw new MissingTargets(args.substring(args.indexOf("set -- ") + 7).trim(), missing);
            }
            throw new IOException(RootErrors.text(code));
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
            output.delete();
            if (payload != null) payload.delete();
        }
    }
}
