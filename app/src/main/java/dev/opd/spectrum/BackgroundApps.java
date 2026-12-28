package dev.opd.spectrum;

import android.app.ActivityManager;
import android.os.Bundle;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** What decides which apps the background switches change. Reads only. tools.sh runs main() as root. */
public final class BackgroundApps {
    private BackgroundApps() {}

    /** The apps after "auto " or "service ", or null if the report is cut off. */
    static Set<String> read(String report, String kind) {
        if (!report.equals("end") && !report.endsWith("\nend")) return null;
        return report.lines().filter(line -> line.startsWith(kind + " ")).map(line -> line.substring(kind.length() + 1)).collect(Collectors.toSet());
    }

    /** Reads "pm list packages" and prints the apps with auto start and those that run a service right now. */
    public static void main(String[] args) {
        try {
            List<String> apps = new BufferedReader(new InputStreamReader(System.in)).lines().map(line -> line.replaceFirst("^package:", "")).toList();
            android.system.Os.setuid(1000); // ColorOS tells its auto start list to the system user only.
            Set<String> lines = new TreeSet<>();
            Class<?> type = Class.forName("android.app.OplusActivityManager");
            Object manager = type.getMethod("getInstance").invoke(null);
            for (String app : apps) {
                Bundle list = (Bundle) type.getMethod("getStartPermission", List.class).invoke(manager, List.of(app));
                if (NotificationCheck.start(app, list.getStringArrayList("permissionList").get(0)).startsWith("auto 1")) lines.add("auto " + app);
            }
            for (Object item : (List<?>) NotificationCheck.call("activity", "android.app.IActivityManager", "getServices", Integer.MAX_VALUE, 0)) {
                ActivityManager.RunningServiceInfo s = (ActivityManager.RunningServiceInfo) item;
                if (s.pid != 0 && BackgroundPolicy.serves(s.started, s.foreground, s.clientLabel)) lines.add("service " + s.service.getPackageName());
            }
            lines.forEach(System.out::println);
            System.out.println("end");
            System.out.flush();
        } catch (Exception | LinkageError failed) {
            System.exit(1);
        }
    }
}
