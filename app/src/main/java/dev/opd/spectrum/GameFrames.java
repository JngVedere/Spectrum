// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** ColorX profiles outside the stock OPD2515 OFRC lists. Never reuse a saved letter for another game. */
public final class GameFrames {
    public static final String KEY = "persist.spectrum.ofrc";
    public static final int OFRC_LIB = 2048; // ofrc_1_5_white_list
    private static final int OFRC = 16 | 32 | 1024 | OFRC_LIB;
    private record Game(String pkg, String api) {}
    private static final List<Game> GAMES = List.of(
            new Game("com.tencent.ig", "gles"), // A
            new Game("com.pubg.imobile", "gles"),
            new Game("com.mobile.legends", "gles"),
            new Game("com.dts.freefireth", "gles"),
            new Game("com.dts.freefiremax", "both"),
            new Game("com.levelinfinite.sgameGlobal", "gles"),
            new Game("com.ngame.allstar.eu", "gles"),
            new Game("com.kurogame.mingchao", "both"),
            new Game("com.miHoYo.Nap", "vulkan"),
            new Game("com.netease.aceracer", "gles"),
            new Game("com.netease.aceracer.nearme.gamecenter", "gles"),
            new Game("com.netease.dwrg", "gles"),
            new Game("com.netease.l22", "vulkan"),
            new Game("com.netease.party", "gles"),
            new Game("com.netease.sky.nearme.gamecenter", "vulkan"),
            new Game("com.netease.yyslscn", "vulkan"),
            new Game("com.tencent.jkchess", "gles"),
            new Game("com.tencent.mf.uam", "gles"),
            new Game("com.tencent.nfsonline", "gles"),
            new Game("com.tencent.ngr", "vulkan"),
            new Game("com.tencent.tmgp.speedmobile", "gles"),
            // ColorX recognizes these editions but only another edition has a matching MEMC key.
            new Game("com.pubg.krmobile", "gles"), // V
            new Game("com.kurogame.wutheringwaves.global", "both"),
            new Game("com.riotgames.league.wildrift", "gles"));
    public static final List<String> PACKAGES = GAMES.stream().map(Game::pkg).toList();

    /**
     * COSA's own format: power mode, highest temperature, frame rate of the game. COSA takes 60 fps for a game it doesn't know. 9 doubles
     * every frame up to 60 to 120; the setting for 30 to 60 would hold a faster game at 30.
     */
    public static final String CONFIG;
    static {
        String spec = ":{\"OfrcEnhancer\":{\"spec\":\"9\"}}", rates = "{\"30\"" + spec + ",\"40\"" + spec + ",\"45\"" + spec + ",\"60\"" + spec + "}";
        CONFIG = "{\"custom_fi\":{\"balance_low\":{\"47\":" + rates + "},\"high\":{\"49\":" + rates + "},\"xMode\":{\"49\":" + rates + "}}}";
    }

    /**
     * The engine's own Free Fire settings of 2025-07 without "scenes": it looks for a HUD picture name that newer games no longer have, and then
     * shows every frame twice instead of making new ones. The version must be higher than the built-in one.
     * No "algo" on purpose: OfrcViper keeps buttons and text cleaner but breaks the crosshair three to four times as often as the default.
     */
    static final String FREE_FIRE_FILE = "sys_coolex_gamedata_ff_memc";
    static final String FREE_FIRE = "{\"version\":\"20250704\",\"default\":{\"thread_name\":\"UnityGfx|UnityGfxDeviceW\",\"low_gamerate_threshold\":25,"
            + "\"threshold\":0.02,\"factor_inter_single\":0.5,\"ngrid\":50}}";

    /**
     * Apps ColorX doesn't know, one property each. Its loader has a list of names, so these apps get a copy of its libraries whose list has theirs;
     * tools.sh puts it beside the updated ColorX app. They run as Free Fire (36), whose settings in the copy fit any app that draws with OpenGL ES.
     */
    public static final String APP_KEY = "persist.spectrum.ofrc.app.", COLORX = "com.oplus.colorx", COPY = "lib/arm64-v8a", LOADER = "libcolorx-loader.so";
    public static final String SPECTRUM = "dev.opd.spectrum", PRODUCT_APK = "/product/app/Colorx/Colorx.apk",
            PRODUCT_LAYER = PRODUCT_APK + "!/lib/arm64-v8a", PRODUCT_COPY = "lib/spectrum-colorx/arm64-v8a", FINGERPRINT = "fingerprint";
    public static final List<String> PRODUCT_LIBS = List.of("libMotionEngineVk_colorx.so", "libMotionEngine_colorx.so",
            LOADER, "libcolorx.so", "libgisbridge.so", "libtensorflowlite_c.so");
    private static final String APP = "[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+";

    private GameFrames() {}

    /** The loader with these apps in its list instead of ColorX's games. The list is text of a fixed length inside the file. */
    static byte[] loader(byte[] stock, Collection<String> apps) {
        String file = new String(stock, StandardCharsets.ISO_8859_1); // One character per byte.
        int start = file.indexOf("\n[org.renderdoc.renderdoccmd.arm64]\ngame="), end = file.indexOf('\0', Math.max(start, 0));
        if (start < 0 || end < 0 || !file.substring(start, end).matches("(\\s*\\[[^\\]\\s]+]\ngame=\\d+\nenabled=\\d\nruntime_mode=\\d(\n\\w+=\\d+)*)+\\s*"))
            throw new IllegalArgumentException("ColorX list not found");
        StringBuilder list = new StringBuilder();
        for (String app : apps) list.append("\n[").append(app).append("]\ngame=36\nenabled=1\nruntime_mode=3\n");
        if (list.length() > end - start) throw new IllegalArgumentException("Too many apps");
        byte[] changed = stock.clone();
        Arrays.fill(changed, start, end, (byte) '\n');
        System.arraycopy(list.toString().getBytes(StandardCharsets.ISO_8859_1), 0, changed, start, list.length());
        return changed;
    }

    static boolean ready(String report) {
        return report.endsWith("ColorX ready");
    }

    static boolean extraAppsUnavailable(String report) {
        return DeviceOptions.hasLine(report, "ColorX apps unavailable");
    }

    /** Spectrum was installed after system_server started, so its hook still looks beside the old APK. */
    static boolean extraAppsNeedReboot(String report) {
        return ready(report) && DeviceOptions.hasLine(report, "ColorX apps reboot");
    }

    static boolean canChoose(String report, String pkg) {
        return ready(report) && (PACKAGES.contains(pkg) || !extraAppsUnavailable(report));
    }

    static boolean otherEdition(String pkg) {
        return PACKAGES.indexOf(pkg) >= 'V' - 'A';
    }

    /** The letters of the games, then the names of other apps: "AD,com.example.app". */
    static String encode(Set<String> selected) {
        StringBuilder saved = new StringBuilder();
        for (int i = 0; i < GAMES.size(); i++) if (selected.contains(PACKAGES.get(i))) saved.append((char) ('A' + i));
        for (String app : new TreeSet<>(selected)) if (!PACKAGES.contains(app)) saved.append(',').append(app);
        return saved.toString();
    }

    /** The apps outside ColorX's list. */
    static List<String> apps(String saved) {
        int comma = saved.indexOf(',');
        return comma < 0 ? List.of() : List.of(saved.substring(comma + 1).split(",", -1));
    }

    /** Whether {@code next} selects an app outside ColorX's list that {@code saved} does not. */
    static boolean adds(String saved, String next) {
        return !apps(saved).containsAll(apps(next));
    }

    public static boolean valid(String saved) {
        String last = "";
        for (String app : apps(saved)) {
            if (app.length() > 200 || !app.matches(APP) || PACKAGES.contains(app) || app.compareTo(last) <= 0) return false;
            last = app;
        }
        saved = letters(saved);
        char previous = 'A' - 1;
        for (int i = 0; i < saved.length(); i++) {
            char id = saved.charAt(i);
            if (id <= previous || id - 'A' >= GAMES.size()) return false;
            previous = id;
        }
        return true;
    }

    private static String letters(String saved) {
        return saved.split(",", 2)[0];
    }

    static Set<String> decode(String saved) {
        Set<String> selected = new LinkedHashSet<>();
        if (!valid(saved)) return selected;
        for (char id : letters(saved).toCharArray()) selected.add(PACKAGES.get(id - 'A'));
        selected.addAll(apps(saved));
        return selected;
    }

    public static boolean selected(String pkg, String saved) {
        int index = PACKAGES.indexOf(pkg);
        return index >= 0 && saved.indexOf('A' + index) >= 0 && valid(saved);
    }

    /** A newer file from ColorOS always wins. The engine reads these files as Base64 written backwards. */
    public static String engineFile(String pkg, String file, String stock, String saved) {
        return (stock == null || stock.isEmpty()) && FREE_FIRE_FILE.equals(file) && selected(pkg, saved)
                ? new StringBuilder(Base64.getEncoder().encodeToString(FREE_FIRE.getBytes(StandardCharsets.UTF_8))).reverse().toString() : stock;
    }

    /** Free Fire has no Vulkan code in ColorX. */
    public static int appCapability(String api, int stock) {
        return (stock & OFRC) == 0 && "gles".equals(api) ? stock | OFRC_LIB : stock;
    }

    private static final int MAX_FINGERPRINT = 256;

    /** The copy beside the installed Spectrum APK, or null when its path is not the installed module layout. */
    public static String productCopy(String moduleApk) {
        String prefix = "/data/app/";
        if (moduleApk == null || !moduleApk.startsWith(prefix)) return null;
        String[] parts = moduleApk.substring(prefix.length()).split("/", -1);
        if (parts.length != 3 || !parts[1].startsWith(SPECTRUM + "-") || !parts[2].equals("base.apk")) return null;
        for (String part : parts) if (part.isEmpty() || part.equals(".") || part.equals("..") || part.indexOf('\\') >= 0 || part.indexOf('\0') >= 0) return null;
        return moduleApk.substring(0, moduleApk.length() - "/base.apk".length()) + "/" + PRODUCT_COPY;
    }

    static boolean fingerprintMatches(String saved, String fingerprint) {
        return saved != null && fingerprint != null && !fingerprint.isEmpty() && fingerprint.length() <= MAX_FINGERPRINT
                && saved.length() <= MAX_FINGERPRINT + 1
                && (saved.equals(fingerprint) || saved.equals(fingerprint + "\n"));
    }

    private static boolean completeFile(Path file) {
        try {
            return !Files.isSymbolicLink(file) && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && Files.size(file) > 0;
        } catch (IOException failed) {
            return false;
        }
    }

    /**
     * The copy for an app outside ColorX's list. Only the unchanged product layer (checked by its
     * fingerprint and complete libraries) uses the copy beside Spectrum; anything else stays stock.
     */
    public static String productLayer(String stock, boolean extraApp, String copyDir, String fingerprint) {
        if (!extraApp || !PRODUCT_LAYER.equals(stock) || copyDir == null) return stock;
        try {
            Path copy = Path.of(copyDir);
            if (Files.isSymbolicLink(copy) || !Files.isDirectory(copy, LinkOption.NOFOLLOW_LINKS)) return stock;
            if (!completeFile(copy.resolve(FINGERPRINT))) return stock;
            Path print = copy.resolve(FINGERPRINT);
            if (Files.size(print) > MAX_FINGERPRINT + 1) return stock;
            String saved = new String(Files.readAllBytes(print), StandardCharsets.ISO_8859_1);
            if (!fingerprintMatches(saved, fingerprint)) return stock;
            for (String lib : PRODUCT_LIBS) if (!completeFile(copy.resolve(lib))) return stock;
            return copyDir;
        } catch (IOException | RuntimeException failed) {
            return stock;
        }
    }

    public static int capability(String pkg, String api, int stock, String saved) {
        if ((stock & OFRC) != 0 || !("gles".equals(api) || "vulkan".equals(api)) || !selected(pkg, saved)) return stock;
        String profile = GAMES.get(PACKAGES.indexOf(pkg)).api;
        return profile.equals("both") || profile.equals(api) ? stock | OFRC_LIB : stock;
    }
}
