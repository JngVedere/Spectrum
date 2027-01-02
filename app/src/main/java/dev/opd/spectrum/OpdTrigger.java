package dev.opd.spectrum;

import android.os.Bundle;
import android.os.IBinder;
import android.os.SystemClock;
import java.lang.reflect.Method;

/**
 * Root-side helper invoked via app_process from opd.sh for Circle to Search, Gemini Assistant,
 * and ColorOS global screen-mode refresh requests. Runs as uid 0 so hidden APIs need no bypass library
 * and both debug and codecLab builds work identically.
 */
public final class OpdTrigger {
    private static final String ENTRY_KEY = "omni.entry_point";
    private static final int ENTRY_NAV_HANDLE = 1;
    /** SHOW_WITH_ASSIST | SHOW_WITH_SCREENSHOT | SHOW_SOURCE_ASSIST_GESTURE. */
    private static final int SESSION_FLAGS = 7;
    private static final int RATE_ID_144 = 4;

    private OpdTrigger() {}

    public static void main(String[] args) {
        if (args == null || args.length == 0) System.exit(2);
        try {
            switch (args[0]) {
                case "search" -> System.exit(openSearch() ? 0 : 1);
                case "assist" -> System.exit(openAssistant() ? 0 : 1);
                case "rate" -> {
                    if (args.length != 2 || !args[1].matches("[0-4]")) System.exit(2);
                    System.out.println(requestRefreshRate(Integer.parseInt(args[1])) ? "applied" : "coloros_only");
                    System.exit(0);
                }
                default -> System.exit(2);
            }
        } catch (Throwable failed) {
            System.exit(1);
        }
    }

    private static boolean openSearch() {
        if (startContextualSearch()) {
            System.out.println("ok");
            return true;
        }
        Bundle args = new Bundle();
        args.putLong("invocation_time_ms", SystemClock.elapsedRealtime());
        args.putInt(ENTRY_KEY, ENTRY_NAV_HANDLE);
        if (showVoiceSession(args, SESSION_FLAGS)) {
            System.out.println("ok");
            return true;
        }
        return false;
    }

    private static boolean openAssistant() {
        Bundle args = new Bundle();
        args.putLong("invocation_time_ms", SystemClock.elapsedRealtime());
        if (showVoiceSession(args, SESSION_FLAGS)) {
            System.out.println("ok");
            return true;
        }
        return false;
    }

    private static boolean startContextualSearch() {
        try {
            IBinder binder = service("contextual_search");
            if (binder == null || !binder.isBinderAlive()) return false;
            Class<?> stub = Class.forName("android.app.contextualsearch.IContextualSearchManager$Stub");
            Object proxy = stub.getMethod("asInterface", IBinder.class).invoke(null, binder);
            if (proxy == null) return false;
            Class<?> iface = Class.forName("android.app.contextualsearch.IContextualSearchManager");
            for (Method m : iface.getMethods()) {
                if (!m.getName().equals("startContextualSearch")) continue;
                Class<?>[] params = m.getParameterTypes();
                if (params.length == 1 && params[0] == int.class) {
                    m.invoke(proxy, ENTRY_NAV_HANDLE);
                    return true;
                }
                if (params.length == 2 && params[0] == int.class) {
                    m.invoke(proxy, ENTRY_NAV_HANDLE, null);
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean showVoiceSession(Bundle args, int flags) {
        try {
            IBinder binder = service("voiceinteraction");
            if (binder == null || !binder.isBinderAlive()) return false;
            Class<?> stub = Class.forName("com.android.internal.app.IVoiceInteractionManagerService$Stub");
            Object proxy = stub.getMethod("asInterface", IBinder.class).invoke(null, binder);
            if (proxy == null) return false;
            Class<?> iface = Class.forName("com.android.internal.app.IVoiceInteractionManagerService");
            for (Method m : iface.getMethods()) {
                if (!m.getName().equals("showSessionFromSession")) continue;
                Class<?>[] params = m.getParameterTypes();
                Object res;
                if (params.length == 4) res = m.invoke(proxy, null, args, flags, null);
                else if (params.length == 3) res = m.invoke(proxy, null, args, flags);
                else continue;
                return Boolean.TRUE.equals(res);
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean requestRefreshRate(int mode) {
        boolean enable = mode != 0;
        try {
            IBinder binder = service("oplusscreenmode");
            if (binder == null || !binder.isBinderAlive()) return false;
            Class<?> stub = Class.forName("com.oplus.screenmode.IOplusScreenMode$Stub");
            Object proxy = stub.getMethod("asInterface", IBinder.class).invoke(null, binder);
            if (proxy == null) return false;
            Class<?> iface = Class.forName("com.oplus.screenmode.IOplusScreenMode");
            Method req = iface.getMethod("requestRefreshRate", boolean.class, int.class);
            Object res = req.invoke(proxy, enable, enable ? mode : RATE_ID_144);
            // Releasing an absent vote also returns false on ColorOS 17.
            return Boolean.TRUE.equals(res) || !enable;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static IBinder service(String name) throws Exception {
        return (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, name);
    }
}
