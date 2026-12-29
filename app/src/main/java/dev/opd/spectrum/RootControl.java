package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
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
import java.util.HashMap;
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
        Map<String, String> reports = parseDashboard(new String(execute("set -- dashboard " + String.join(" ", actions) + "\n", R.raw.tools, null), StandardCharsets.UTF_8));
        reports.computeIfPresent("google", (key, report) -> googleStatus(report));
        return reports;
    }

    // Reports contain newlines. NUL separates fields and cannot occur in a shell variable.
    static Map<String, String> parseDashboard(String report) throws IOException {
        String[] fields = report.split("\0", -1);
        Map<String, String> values = new HashMap<>();
        if (fields.length % 2 == 0 || !fields[fields.length - 1].isEmpty())
            throw new IOException(tr("개요 조회 결과가 잘렸습니다."));
        for (int i = 0; i < fields.length - 1; i += 2) {
            String key = fields[i], value = fields[i + 1].trim();
            if (value.isEmpty() || values.containsKey(key)) throw new IOException(tr("개요 조회 결과를 확인하지 못했습니다."));
            boolean valid = switch (key) {
                case "google" -> (value.startsWith("google\n") || value.startsWith("other\n")
                        || value.startsWith("unknown\n")) && value.contains("\nmissing=");
                case "netflix" -> value.matches("(off|on [a-z0-9_]+)(\nember)?");
                case "double" -> value.matches("(on|off)\napp=[A-Za-z0-9_.]*(\nready)?");
                case "backtap" -> value.matches("(0|shot|media|[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+)(\nBack tap ready)?");
                case "picker", "browser", "market", "powermenu", "split" -> value.matches("(on|off)(\n[A-Z][a-z ]+ ready)?");
                case "hideroot" -> value.matches("(on|off)(\nRoot hiding ready)?(\nhide [A-Za-z0-9_.]+ [01])*");
                case "ofrc" -> value.matches("saved=[A-X]*(,[A-Za-z0-9_.,]+)?(\nstale)?(\nColorX ready)?") && GameFrames.valid(KeptList.used(value));
                case "btphone" -> value.matches("saved=([0-9a-f]{12}(,[0-9a-f]{12}){0,3})?(\nPhone link ready)?");
                case "korean" -> value.matches("(on|off)(\nsearch)?");
                case "leftpage" -> value.matches("(stock|google|none)(\n(missing|Left page [a-z]+))?");
                case "grid" -> value.matches("(on|off)(\nTablet grid (ready|missing))?");
                case "theme", "pen", "keep" -> value.equals("off")
                        || value.lines().allMatch(line -> line.matches("(on|off|pen|keep) .+|ready( .+)?|boost|stale|Pen ready"));
                case "codecs" -> value.contains("saved ssc ") && value.contains("saved l2hc ");
                case "wakeword" -> value.equals("off") || value.equals("off\nlearned") || value.equals("on\nlearned");
                case "saved" -> value.endsWith("\nend");
                case "wifiunlock" -> value.matches("saved=([0-9a-f]{12}(,[0-9a-f]{12})*)?(\n[a-z]+=[a-z]*)*");
                case "panel", "ota", "dock", "earbuds", "entry", "exmenu" -> value.equals("on") || value.equals("off");
                default -> throw new IOException(tr("알 수 없는 개요 항목입니다."));
            };
            values.put(key, valid ? value : null);
        }
        return values;
    }

    /** The only commands tools.sh may be asked for. */
    static boolean known(String action) {
        return HookTargets.adds(action) || BarOptions.sets(action) || action.matches("diagnose|bgapps|popups|popupset [A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+:[01](,[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+:[01])*|bar|capsule|capsuleset (clear|[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+:[12](,[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+:[12])*)|saved|codecs|btoptions|btset (ssc|l2hc) [01]|btslots (8|9|1[0-5]),(8|9|1[0-5])|btphone|btphoneset (clear|[0-9a-f]{12}(,[0-9a-f]{12}){0,3})|btrestart|rates|google( services)?|wifi (status|enabled|disabled)|guardretry|rate [A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+ [0-4] [0-4]"
                + "|ofrc|ofrcset (clear|(?=.)[A-X]{0,24}(,[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+)*)|pen|penboost [01]|penswitch [01]|penset( [A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+)*|theme|themeset (english|region|local|trial|update) [01]"
                + "|dock|dockset [01]|powermenu|powermenuset [01]|picker|pickerset [01]|browser|browserset [01]|market|marketset [01]|split|splitset [01]|leftpage|leftset (stock|google|none)|grid|gridset [01]|away|back|korean|koreanset [01]|ota|otaset [01]|entry|entryset [01]|exmenu|exmenuset [01]|wifiunlock( probe| names [0-9a-f]{12}(,[0-9a-f]{12}){0,5})?|wifiunlockset (clear|[0-9a-f]{12}(,[0-9a-f]{12}){0,5})|uninstall|netflix|nfclear|nfset (0|1|oppo_find_n3|lenovo_p12_pro|galaxy_tab_s9_ultra|xiaomi_pad_6|oneplus_12|pixel_9_pro)|panel|panelset [01]|earbuds|earbudsset [01]|wakeword|wakewordset (train|on|enable|disable|clear|stop|forget)|double|doubleset ([01]|[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+)|backtap|backtapset (0|shot|media|[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+)|notices [A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+ [0-9]{4,8}|hideroot|hiderootset [01]|hideset [A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+ (0|1|clear)|keep|keepset (push|relax|services|[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+) [01]");
    }

    String tool(String action) throws IOException, InterruptedException {
        if (!known(action)) throw new IOException(tr("지원하지 않는 작업입니다."));
        return perform(action);
    }

    private String googleStatus(String report) {
        String problem = AppCheck.problem(app, GoogleSettings.GOOGLE);
        return problem == null ? report : report + "\ngsa=" + problem;
    }

    private String perform(String action) throws IOException, InterruptedException {
        if (action.equals("gset cts 1") || action.equals("gset hotword 1")) {
            String problem = AppCheck.problem(app, GoogleSettings.GOOGLE);
            if (problem != null) throw new IOException("Google · " + problem);
        }
        byte[] input = null;
        if (action.equals("koreanset 1")) {
            Set<String> skipped = KoreanApps.skipped(app);
            input = KoreanApps.without(script(R.raw.korean), skipped).getBytes(StandardCharsets.UTF_8);
            action += KoreanApps.off(skipped);
        }
        if (action.startsWith("ofrcset ") && action.contains(",")) input = loader(GameFrames.apps(action));
        Set<String> targets = HookTargets.of(action);
        if (action.startsWith("btphoneset ")) {
            for (String pkg : targets) {
                if (pkg.equals(HookTargets.SYSTEM)) continue;
                String problem = AppCheck.problem(app, pkg);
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
            throw new IOException(switch (code) {
                case 11 -> tr("Android 17에서만 쓸 수 있습니다.");
                case 12 -> tr("GPU 상태가 지원 조건과 다릅니다.");
                case 13 -> tr("그사이 재부팅했거나 GPU 설정이 바뀌었습니다. 다시 확인하세요.");
                case 14 -> tr("변경이 반영되지 않아 이전 값으로 복구했습니다.");
                case 15 -> tr("복구를 확인하지 못했습니다. GPU 상태를 확인하거나 재부팅하세요.");
                case 20 -> tr("오디오 정책 파일을 읽을 수 없습니다.");
                case 21 -> tr("다른 도구에서 오디오 정책을 바꿨습니다. 덮어쓰지 않습니다.");
                case 22 -> tr("오디오 파일 검증에 실패해 적용을 취소했습니다.");
                case 23 -> tr("오디오 변경을 확인하지 못해 이전 값으로 복구했습니다.");
                case 24 -> tr("오디오 복구 실패. 앱 데이터를 지우지 말고 백업을 보존하세요.");
                case 25 -> tr("정책은 저장했지만 오디오 서비스가 다시 시작됐는지 확인하지 못했습니다.");
                case 30 -> tr("이 빌드에서 제조사 주사율 서비스를 사용할 수 없습니다.");
                case 31 -> tr("주사율이 다른 곳에서 변경됐습니다. 다시 확인하세요.");
                case 32 -> tr("요청한 주사율을 확인하지 못했습니다. 설정을 다시 조회하세요.");
                case 33 -> tr("Wi-Fi 서비스에서 저지연 모드 변경을 확인할 수 없습니다.");
                case 34 -> tr("원본 파일 또는 장착 조건이 맞지 않아 적용하지 않았습니다.");
                case 35 -> tr("이미 적용된 설정이 있습니다. 적용한 도구에서 먼저 끄세요.");
                case 36 -> tr("파일 복원 상태를 확인할 수 없습니다. 완전 재부팅 시 임시 적용이 해제됩니다.");
                case 10 -> tr("루트 권한을 확인하지 못했습니다. 권한 관리자에서 Spectrum을 확인하세요.");
                case 37 -> tr("Google 설정을 저장하지 못했습니다. Google 메뉴를 다시 열어 상태를 확인하세요.");
                case 38 -> tr("Vector 대상을 추가하지 못했습니다. Vector가 실행 중인지 확인하세요.");
                case 39 -> tr("KernelSU에서 소프트 재부팅을 실행할 수 없습니다.");
                case 40 -> tr("코덱 설정을 저장하지 못했습니다. 새로고침 후 다시 시도하세요.");
                case 41 -> tr("Bluetooth가 꺼져 있습니다. 켜면 저장한 설정이 적용됩니다.");
                case 42 -> tr("Bluetooth를 다시 켜지 못했습니다. 빠른 설정에서 직접 켜세요.");
                case 43 -> tr("Bluetooth가 완전히 다시 시작되지 않았습니다. 소프트 재부팅하면 적용됩니다.");
                case 44 -> tr("백그라운드 설정을 저장하거나 읽지 못했습니다. 새로고침 후 다시 시도하세요.");
                case 45 -> tr("Vector가 쓰던 파일을 정리하지 못해 소프트 재부팅을 취소했습니다. 지금 앱을 설치하면 기기가 멈출 수 있으니 먼저 완전히 재부팅하세요.");
                case 46 -> tr("Netflix HDR 설정을 저장하지 못했습니다. Netflix가 설치돼 있는지 확인하세요.");
                case 47 -> tr("두 번 누르기로 열 앱을 먼저 선택하세요. 지운 앱이면 다시 선택하세요.");
                case 49 -> tr("위젯 모아보기 설정을 저장하지 못했습니다. 다시 시도하세요.");
                case 50 -> tr("블루투스 기기 이미지 및 아이콘 설정을 저장하지 못했습니다. 다시 시도하세요.");
                case 80 -> tr("먼저 앱을 선택하세요.");
                case 51 -> tr("펜 설정을 저장하지 못했습니다. 새로고침 후 다시 시도하세요.");
                case 83 -> tr("펜 설정에 필요한 OPPO 제스처 앱(com.oplus.gesture)이 없거나 꺼져 있습니다.");
                case 84 -> tr("펜 설정은 저장했지만 OPPO 제스처 서비스를 다시 시작하지 못했습니다.");
                case 52 -> tr("테마 스토어 설정을 저장하지 못했습니다. 테마 스토어가 설치돼 있는지 확인하세요.");
                case 54 -> tr("작업 표시줄 앱 검색 아이콘 설정을 저장하지 못했습니다. 다시 시도하세요.");
                case 55 -> tr("파일 선택기 설정을 저장하지 못했습니다. 다시 시도하세요.");
                case 56 -> tr("태블릿 홈 화면 레이아웃 설정을 저장하지 못했습니다. 다시 시도하세요.");
                case 58 -> tr("한국어 보완 설정을 저장하지 못했습니다. 다시 시도하세요.");
                case 59 -> tr("시스템 업데이트 설정을 바꾸지 못했습니다. 다시 시도하세요.");
                case 60 -> tr("기본 브라우저 설정을 저장하지 못했습니다. 다시 시도하세요.");
                case 61 -> tr("Google Play 링크 설정을 저장하지 못했습니다. 다시 시도하세요.");
                case 62 -> tr("호출어 앱에 Spectrum을 연결하지 못했습니다. 다시 시도하세요.");
                case 63 -> tr("왼쪽 페이지를 적용하지 못했습니다. 홈 화면 탭을 다시 열어 확인하세요.");
                case 64 -> tr("Google 앱이 없거나 꺼져 있어 Google Discover를 쓸 수 없습니다.");
                case 65 -> tr("설정 앱 항목을 저장하지 못했습니다. 다시 시도하세요.");
                case 67 -> tr("신뢰 Wi-Fi 설정을 저장하지 못했습니다. 다시 시도하세요.");
                case 68 -> tr("앱 알림 팝업 설정을 확인하지 못했습니다. 다시 시도하세요.");
                case 89 -> tr("Vector가 실행되고 있지 않아 켤 수 없습니다. 개요에서 먼저 할 일을 확인하세요.");
                case 90 -> tr("분할 보기 제스처 설정을 저장하지 못했습니다. 다시 시도하세요.");
                case 88 -> tr("앱 목록을 확인하지 못했습니다. 다시 시도하세요.");
                case 69 -> tr("보호 상태를 해제하지 못했습니다. 다시 시도하세요.");
                case 70 -> tr("전화 문자 연동 설정을 저장하지 못했습니다. 다시 시도하세요.");
                case 76 -> tr("상태 표시줄 설정을 저장하지 못했습니다. 다시 시도하세요.");
                case 71 -> tr("전원 메뉴 설정을 저장하지 못했습니다. 다시 시도하세요.");
                case 72 -> tr("루팅 숨기기 설정을 저장하지 못했습니다. 다시 시도하세요.");
                case 73 -> tr("먼저 목소리를 등록하세요.");
                case 74 -> tr("저장된 글꼴이나 주소가 없습니다. 먼저 고르세요.");
                case 75 -> tr("Netflix 데이터를 지우지 못했습니다. Netflix가 설치돼 있는지 확인하세요.");
                case 82 -> tr("게임 보간 설정을 확인하지 못했습니다. 다시 시도하세요.");
                case 85 -> tr("설치된 ColorOS 보간 프로그램으로는 이 앱들에 보간을 쓸 수 없습니다.");
                case 86 -> tr("뒷면 두드리기 설정을 저장하지 못했습니다. 다시 시도하세요.");
                case 87 -> tr("고른 앱이 설치되어 있지 않습니다. 다른 앱을 선택하세요.");
                case 48 -> tr("전원 버튼 설정을 저장하거나 읽지 못했습니다. 다시 시도하세요.");
                default -> tr("명령 실행 실패 (코드 %s). 루트 승인과 서비스 상태를 확인하세요.", code);
            });
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
            output.delete();
            if (payload != null) payload.delete();
        }
    }
}
