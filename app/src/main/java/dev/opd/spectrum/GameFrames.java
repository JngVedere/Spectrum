// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum;

import java.nio.charset.StandardCharsets;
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

    public static int capability(String pkg, String api, int stock, String saved) {
        if ((stock & OFRC) != 0 || !("gles".equals(api) || "vulkan".equals(api)) || !selected(pkg, saved)) return stock;
        String profile = GAMES.get(PACKAGES.indexOf(pkg)).api;
        return profile.equals("both") || profile.equals(api) ? stock | OFRC_LIB : stock;
    }
}
