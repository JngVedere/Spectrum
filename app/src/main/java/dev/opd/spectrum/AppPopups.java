package dev.opd.spectrum;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ColorOS's own switch for the pop-up notifications of each app. While it is off, every notification of the app counts as
 * one without a pop-up, whatever the app asks for. tools.sh runs main() as root.
 */
public final class AppPopups {
    private AppPopups() {}

    /** "a.b:1,c.d:0" for the apps to switch, empty for none. */
    static Map<String, Boolean> parse(String changes) {
        Map<String, Boolean> parsed = new HashMap<>();
        for (String change : changes.split(",")) if (!change.isEmpty()) parsed.put(change.substring(0, change.length() - 2), change.endsWith(":1"));
        return parsed;
    }

    /** What to change so that of the offered apps exactly the chosen ones have pop-ups; empty if they already do. */
    static String changes(Set<String> offered, Set<String> on, Set<String> chosen) {
        List<String> changes = new TreeSet<>(offered).stream().filter(app -> on.contains(app) != chosen.contains(app))
                .map(app -> app + (chosen.contains(app) ? ":1" : ":0")).toList();
        return String.join(",", changes);
    }

    /** The apps that are on, or null if the report is cut off. */
    static Set<String> read(String report) {
        List<String> lines = report.lines().toList();
        if (lines.isEmpty() || !lines.get(lines.size() - 1).equals("end")) return null;
        return new LinkedHashSet<>(lines.subList(0, lines.size() - 1));
    }

    /** Reads "pm list packages -U", makes the changes and prints the apps that are on. */
    public static void main(String[] args) {
        try {
            List<String> apps = new BufferedReader(new InputStreamReader(System.in)).lines().toList();
            Map<String, Boolean> changes = parse(args.length == 0 ? "" : args[0]);
            android.system.Os.setuid(1000); // ColorOS takes changes from the system user.
            Class<?> type = Class.forName("android.app.OplusNotificationManager");
            Object manager = type.getConstructor().newInstance();
            var get = type.getMethod("getAppBanner", String.class, int.class);
            var set = type.getMethod("setAppBanner", String.class, int.class, boolean.class);
            Pattern line = Pattern.compile("package:(\\S+) uid:(\\d+).*");
            StringBuilder on = new StringBuilder();
            for (String app : apps) {
                Matcher m = line.matcher(app);
                if (!m.matches()) continue;
                int uid = Integer.parseInt(m.group(2));
                Boolean wanted = changes.get(m.group(1));
                if (wanted != null) set.invoke(manager, m.group(1), uid, wanted);
                boolean now = (boolean) get.invoke(manager, m.group(1), uid);
                for (int i = 0; wanted != null && now != wanted; i++) { // The new value can take a moment.
                    if (i == 20) throw new IllegalStateException(m.group(1));
                    Thread.sleep(50);
                    now = (boolean) get.invoke(manager, m.group(1), uid);
                }
                if (now) on.append(m.group(1)).append('\n');
            }
            System.out.println(on + "end");
            System.out.flush();
        } catch (Exception | LinkageError failed) {
            System.exit(1);
        }
    }
}
