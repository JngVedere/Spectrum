package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.app.NotificationChannel;
import android.app.NotificationChannelGroup;
import android.os.Bundle;
import android.os.IBinder;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Settings of one app that can delay or hide its notifications. Reads only, and never a notification.
 * tools.sh runs main() as root for what an ordinary app can't read; items() turns both parts into text.
 */
public final class NotificationCheck {
    private NotificationCheck() {}

    enum State { FINE, CHECK, UNKNOWN }
    record Item(State state, String title, String detail) {}
    /** Read by the app itself; null means unreadable. */
    record App(boolean enabled, boolean stopped, boolean suspended, boolean system, Boolean allowed, Boolean doze,
            Integer runAny, Integer run, Integer dnd) {}

    /** Settings that can make a notification late or keep it from arriving. */
    static List<Item> delivery(App app, String report) {
        String root = complete(report);
        List<Item> items = new ArrayList<>();
        items.add(!app.enabled ? check(tr("앱 상태"), tr("사용 안 함으로 꺼져 있습니다."))
                : app.stopped ? check(tr("앱 상태"), tr("강제 종료됐거나 설치 후 열지 않았습니다. 한 번 열어야 알림을 받습니다."))
                : fine(tr("앱 상태"), tr("실행할 수 있음")));
        items.add(app.doze == null ? unknown(tr("배터리 최적화")) : app.doze ? fine(tr("배터리 최적화"), tr("제외됨"))
                : check(tr("배터리 최적화"), tr("적용 중(대부분 앱의 기본값). 화면을 끄고 오래 두면 일부 알림이 늦을 수 있습니다.")));
        items.add(bucket(value(root, "bucket", "5|10|20|30|40|45|50")));
        items.add(blocked(app.runAny) || blocked(app.run) ? check(tr("백그라운드 실행"), tr("제한됨"))
                : allowed(app.runAny) && allowed(app.run) ? fine(tr("백그라운드 실행"), tr("허용됨")) : unknown(tr("백그라운드 실행")));
        Integer data = value(root, "data", "[123]");
        items.add(data == null ? unknown(tr("백그라운드 데이터")) : data != 3 ? fine(tr("백그라운드 데이터"), tr("허용됨"))
                : check(tr("백그라운드 데이터"), tr("데이터 사용량이 제한된 네트워크에서 막힙니다.")));
        items.add(start(tr("자동 시작"), value(root, "auto", "[01]"), app.system));
        items.add(start(tr("연계 시작"), value(root, "linked", "[01]"), app.system));
        return items;
    }

    /** Settings that hide or mute a notification that did arrive. */
    static List<Item> display(App app, String report) {
        String root = complete(report);
        List<Item> items = new ArrayList<>();
        items.add(app.allowed == null ? unknown(tr("알림 허용")) : app.allowed ? fine(tr("알림 허용"), tr("허용됨")) : check(tr("알림 허용"), tr("이 앱의 알림이 꺼져 있습니다.")));
        items.add(app.suspended ? check(tr("앱 일시 중지"), tr("일시 중지되어 알림이 숨겨집니다.")) : fine(tr("앱 일시 중지"), tr("아님")));
        Integer channels = value(root, "channels", "[0-9]{1,5}");
        List<String> off = names(root, "off "), quiet = names(root, "quiet ");
        if (channels == null) {
            items.add(unknown(tr("알림 채널")));
        } else if (channels == 0 && off.isEmpty()) {
            items.add(check(tr("알림 채널"), tr("앱이 만든 채널이 아직 없습니다. 앱을 열어 알림을 설정하세요.")));
        } else {
            items.add(off.isEmpty() ? fine(tr("꺼진 채널"), tr("없음")) : check(tr("꺼진 채널"), list(off)));
            items.add(quiet.isEmpty() ? fine(tr("무음 채널"), tr("없음")) : check(tr("무음 채널"), tr("%s (앱의 기본값일 수 있음)", list(quiet))));
        }
        items.add(app.dnd == null || app.dnd < 1 || app.dnd > 4 ? unknown(tr("방해 금지"))
                : app.dnd == 1 ? fine(tr("방해 금지"), tr("꺼짐")) : check(tr("방해 금지"), tr("켜져 있어 소리나 표시가 막힐 수 있습니다.")));
        return items;
    }

    private static Item bucket(Integer bucket) {
        String title = tr("사용 빈도 등급");
        if (bucket == null) return unknown(title);
        return switch (bucket) {
            case 5 -> fine(title, tr("제한 없음"));
            case 10 -> fine(title, tr("활성"));
            case 20 -> fine(title, tr("작업 세트"));
            case 30 -> fine(title, tr("자주"));
            case 40 -> check(title, tr("드물게. 백그라운드 작업이 늦어집니다."));
            case 45 -> check(title, tr("제한됨. 백그라운드 작업이 크게 줄어듭니다."));
            default -> check(title, tr("사용한 적 없음. 백그라운드 작업이 늦어집니다."));
        };
    }

    private static Item start(String title, Integer listed, boolean system) {
        if (listed == null) return unknown(title);
        if (listed == 1) return fine(title, tr("허용됨"));
        // ColorOS judges system apps by other rules, so being off this list says nothing about them.
        return system ? new Item(State.UNKNOWN, title, tr("시스템 앱은 다른 규칙을 따라 확인할 수 없습니다."))
                : check(title, tr("허용 목록에 없습니다. 앱이 종료된 뒤에는 알림을 받지 못할 수 있습니다."));
    }

    private static Item fine(String title, String detail) { return new Item(State.FINE, title, detail); }
    private static Item check(String title, String detail) { return new Item(State.CHECK, title, detail); }
    private static Item unknown(String title) { return new Item(State.UNKNOWN, title, tr("값을 읽지 못했습니다.")); }

    // AppOpsManager.MODE_*; any other mode is not something to guess about.
    private static boolean allowed(Integer mode) { return mode != null && mode == 0; }
    private static boolean blocked(Integer mode) { return mode != null && (mode == 1 || mode == 2); }

    /** main() ends with "end"; without it something may be missing, so nothing counts. */
    private static String complete(String report) {
        return report != null && report.endsWith("\nend") ? report : "";
    }

    private static Integer value(String report, String key, String allowed) {
        List<String> found = names(report, key + " ");
        return found.size() == 1 && found.get(0).matches(allowed) ? Integer.valueOf(found.get(0)) : null;
    }

    private static List<String> names(String report, String prefix) {
        return report.lines().filter(line -> line.startsWith(prefix)).map(line -> line.substring(prefix.length())).toList();
    }

    private static String list(List<String> names) {
        return String.join(", ", names.subList(0, Math.min(5, names.size()))) + (names.size() > 5 ? tr(" 외 %s개", names.size() - 5) : "");
    }

    /** "PACKAGE UID". Values that can't be read are left out. */
    public static void main(String[] args) {
        String pkg = args[0];
        int uid = Integer.parseInt(args[1]), user = uid / 100000;
        try {
            android.system.Os.setuid(1000); // ColorOS tells its auto start list to the system user only, not to root.
        } catch (android.system.ErrnoException | RuntimeException kept) {
            // The rest can still be read as root.
        }
        print(() -> "bucket " + call("usagestats", "android.app.usage.IUsageStatsManager", "getAppStandbyBucket", pkg, "android", user));
        print(() -> "data " + call("netpolicy", "android.net.INetworkPolicyManager", "getRestrictBackgroundStatus", uid));
        print(() -> {
            Class<?> manager = Class.forName("android.app.OplusActivityManager");
            Bundle list = (Bundle) manager.getMethod("getStartPermission", List.class)
                    .invoke(manager.getMethod("getInstance").invoke(null), List.of(pkg));
            return start(pkg, list.getStringArrayList("permissionList").get(0));
        });
        print(() -> {
            Object slice = call("notification", "android.app.INotificationManager", "getNotificationChannelGroupsForPackage", pkg, uid, false);
            StringBuilder lines = new StringBuilder();
            int count = 0;
            for (Object item : (List<?>) slice.getClass().getMethod("getList").invoke(slice)) {
                NotificationChannelGroup group = (NotificationChannelGroup) item;
                count += group.getChannels().size();
                if (group.isBlocked()) {
                    lines.append("off ").append(name(group.getName(), group.getId())).append('\n');
                    continue;
                }
                for (NotificationChannel channel : group.getChannels()) {
                    int importance = channel.getImportance(); // 0 off, 1 and 2 silent
                    if (importance >= 0 && importance < 3)
                        lines.append(importance == 0 ? "off " : "quiet ").append(name(channel.getName(), channel.getId())).append('\n');
                }
            }
            return lines + "channels " + count;
        });
        System.out.println("end");
        System.out.flush();
    }

    private static void print(Callable<String> read) {
        try {
            System.out.println(read.call());
        } catch (Exception | LinkageError unreadable) {
            // items() shows a missing line as "could not be read".
        }
    }

    private static Object call(String service, String type, String method, Object... args) throws Exception {
        Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, service);
        Object proxy = Class.forName(type + "$Stub").getMethod("asInterface", IBinder.class).invoke(null, binder);
        for (Method m : Class.forName(type).getMethods())
            if (m.getName().equals(method) && m.getParameterCount() == args.length) return m.invoke(proxy, args);
        throw new NoSuchMethodException(method);
    }

    /** "pkgName:a.b;auto:1;autoByUser:0;ass:0;…" from ColorOS 17.0.1.201's OplusAppStartupConfig. */
    static String start(String pkg, String text) {
        Matcher m = Pattern.compile("pkgName:" + Pattern.quote(pkg) + ";auto:([01]);autoByUser:[01];ass:([01]);.*", Pattern.DOTALL).matcher(text);
        if (!m.matches()) throw new IllegalArgumentException();
        return "auto " + m.group(1) + "\nlinked " + m.group(2);
    }

    /** One line: a name must not look like another line of the report. */
    static String name(CharSequence name, String id) {
        String text = name == null || name.toString().isBlank() ? String.valueOf(id) : name.toString();
        String line = text.replaceAll("[\\p{Cntrl}\\s]+", " ").strip();
        return line.length() > 40 ? line.substring(0, 40) + "…" : line;
    }
}
