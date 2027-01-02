package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import dev.opd.spectrum.google.HookTargets;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** The actions of tools.sh: which ones the app may ask for, and what their reports look like. */
final class RootActions {
    private RootActions() {}

    /** Switches read with "x" and changed with "xset 0|1" that report exactly on or off. */
    static final Set<String> PLAIN = Set.of("panel", "ota", "dock", "earbuds", "entry", "exmenu", "awake", "aibattery");

    /** Switches read with "x" and changed with "xset 0|1" that only work once a hook runs, with the line the hook adds to the report. */
    static final Map<String, String> HOOKED = Map.of("picker", "File picker ready", "browser", "Browser links ready", "market", "Play links ready",
            "powermenu", "Power menu ready", "holdmenu", "Power hold ready", "split", "Split gesture ready");

    /** Switches read with "x" and changed with "xset 0|1" whose report has more than on or off. */
    static final Set<String> OWN = Set.of("korean", "grid", "installscan", "hideroot");

    private static final String PKG = "[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+";
    private static final String HASH = "[0-9a-f]{12}";

    /** Everything else tools.sh may be asked for, one alternative per line. */
    static final List<String> PATTERNS = List.of(
            "diagnose",
            "bgapps",
            "popups",
            "popupset " + PKG + ":[01](," + PKG + ":[01])*",
            "bar",
            "capsule",
            "capsuleset (clear|" + PKG + ":[12](," + PKG + ":[12])*)",
            "cutout",
            "cutoutset (clear|" + PKG + "(," + PKG + ")*)",
            "saved",
            "codecs",
            "btoptions",
            "btset (ssc|l2hc) [01]",
            "btslots (8|9|1[0-5]),(8|9|1[0-5])",
            "btphone",
            "btphoneset (clear|" + HASH + "(," + HASH + "){0,3})",
            "btrestart",
            "rates",
            "google( services)?",
            "wifi (status|enabled|disabled)",
            "guardretry",
            "rate " + PKG + " [0-4] [0-4]",
            "ofrc",
            "ofrcset (clear|(?=.)[A-X]{0,24}(," + PKG + ")*)",
            "pen",
            "penboost [01]",
            "penswitch [01]",
            "penset( " + PKG + ")*",
            "theme",
            "themeset (english|region|local|trial|update) [01]",
            "volume",
            "volumeset (steps (0|20|50|100|160)|block [01])",
            "leftpage",
            "leftset (stock|google|none)",
            "shelfset (stock|google|none)",
            "battery",
            "away",
            "back",
            "wifiunlock( probe| names " + HASH + "(," + HASH + "){0,5})?",
            "wifiunlockset (clear|" + HASH + "(," + HASH + "){0,5})",
            "uninstall",
            "netflix",
            "nfclear",
            "nfset (0|1|oppo_find_n3|lenovo_p12_pro|galaxy_tab_s9_ultra|xiaomi_pad_6|oneplus_12|pixel_9_pro)",
            "wakeword",
            "wakewordset (train|on|enable|disable|clear|stop|forget)",
            "double",
            "doubleset ([01]|" + PKG + ")",
            "backtap",
            "backtapset (0|shot|media|" + PKG + ")",
            "notices " + PKG + " [0-9]{4,8}",
            "hideset " + PKG + " (0|1|clear)",
            "keep",
            "keepset (push|relax|services|" + PKG + ") [01]");
    private static final Pattern ACTION = Pattern.compile(String.join("|", PATTERNS));

    /** The line that shows the switch's hook is running. */
    static String ready(String action) {
        return action.equals("hideroot") ? "Root hiding ready" : HOOKED.get(action);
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
                case "volume" -> value.matches("steps=(0|20|50|100|160)\nblock=[01](\nVolume keys ready)?");
                case "hideroot" -> value.matches("(on|off)(\nRoot hiding ready)?(\nhide [A-Za-z0-9_.]+ [01])*");
                case "ofrc" -> value.matches("saved=[A-X]*(,[A-Za-z0-9_.,]+)?(\nstale)?(\nColorX apps unavailable(\nColorX apps reboot)?)?(\nColorX ready)?") && GameFrames.valid(DeviceOptions.used(value));
                case "btphone" -> value.matches("saved=([0-9a-f]{12}(,[0-9a-f]{12}){0,3})?(\nPhone link ready)?");
                case "korean" -> value.matches("(on|off)(\nsearch)?");
                case "leftpage" -> value.matches("(stock|google|none)(\n(missing|Left page [a-z]+))?");
                case "grid" -> value.matches("(on|off)(\nTablet grid (ready|missing))?");
                case "theme", "pen", "keep" -> value.equals("off")
                        || value.lines().allMatch(line -> line.matches("(on|off|pen|keep) .+|ready( .+)?|boost|stale|Pen ready|touch_reboot"));
                case "codecs" -> value.contains("saved ssc ") && value.contains("saved l2hc ");
                case "wakeword" -> value.equals("off") || value.equals("off\nlearned") || value.equals("on\nlearned");
                case "saved" -> value.endsWith("\nend");
                case "wifiunlock" -> value.matches("saved=([0-9a-f]{12}(,[0-9a-f]{12})*)?(\n[a-z]+=[a-z]*)*");
                case "installscan" -> value.matches("(on|off)(\nreboot)?");
                default -> switchReport(key, value);
            };
            values.put(key, valid ? value : null);
        }
        return values;
    }

    /** A plain or hooked switch's report, or refuses an unknown key. */
    private static boolean switchReport(String key, String value) throws IOException {
        if (PLAIN.contains(key)) return value.equals("on") || value.equals("off");
        if (HOOKED.containsKey(key)) return value.matches("(on|off)(\n[A-Z][a-z ]+ ready)?");
        throw new IOException(tr("알 수 없는 개요 항목입니다."));
    }

    /** The only commands tools.sh may be asked for. */
    static boolean known(String action) {
        return HookTargets.adds(action) || BarOptions.sets(action) || switchAction(action) || ACTION.matcher(action).matches();
    }

    /** A switch from the data above: x, or xset 0|1. */
    private static boolean switchAction(String action) {
        boolean set = action.endsWith("set 0") || action.endsWith("set 1");
        String name = set ? action.substring(0, action.length() - 5) : action;
        return PLAIN.contains(name) || HOOKED.containsKey(name) || OWN.contains(name);
    }
}
