package dev.opd.spectrum;

import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Which ColorOS cleanups to turn away. No Android types, so the hooks and the JVM tests share it. */
public final class BackgroundPolicy {
    private BackgroundPolicy() {}

    /** Athena's reason codes: "clear all" in recents, one card swiped away, low memory. */
    public static final int CLEAR_ALL = 2, SWIPED = 40, LOW_MEMORY = 32;
    /**
     * Cleanups that only make room: screen on/off, low memory, periodic deep clean, memory guard.
     * Power saving (5, 6, 12, 17, 37, 38), deep clean (3) and the one after boot (35) stay ColorOS's.
     */
    private static final Set<Integer> ROOM = IntStream.concat(IntStream.of(1, 24, 32, 33, 322, 392),
            IntStream.concat(IntStream.rangeClosed(2000, 2010), IntStream.rangeClosed(4001, 4014)))
            .boxed().collect(Collectors.toUnmodifiableSet());
    /** Athena's ways to end an app: its processes, or a force stop, after which it gets no push until opened. */
    public static final int KILL = 1, FORCE_STOP = 2;
    public static final String PUSH = "com.google.android.c2dm.intent.RECEIVE";
    private static final String GOOGLE = "com.google.android.googlequicksearchbox";
    private static final Pattern REASON = Pattern.compile("^o-(?:kill|stop)\\((\\d{1,6})\\)");

    private static final Pattern AVAILABLE = kb("MemAvailable"), SWAP = kb("SwapFree");

    /**
     * @param keep the user chose to keep this app
     * @param services "clear all" should leave running services alone; always so for kept apps
     * @param relax skip cleanups that only make room, as long as there is room
     * @param running whether it is running a service; without one, "clear all" closes even a kept app
     */
    public static boolean blocks(int reason, boolean keep, boolean services, boolean relax,
            BooleanSupplier running, BooleanSupplier roomy) {
        if (reason == SWIPED) return false;
        if (reason == CLEAR_ALL) return (keep || services) && running.getAsBoolean();
        return keep || (relax && ROOM.contains(reason) && roomy.getAsBoolean());
    }

    /**
     * "Clear all" hitting the Google app's voice processes: Android takes 30-40 s to bring them back, and
     * the power button and Hey Google are dead until then. Its own screen (:googleapp) still closes.
     */
    public static boolean voice(int reason, String process) {
        return reason == CLEAR_ALL && process != null && process.startsWith(GOOGLE + ":")
                && !process.startsWith(GOOGLE + ":googleapp");
    }

    /** A push message for a receiver that only Google may send to. */
    public static boolean push(String action, String permission) {
        return PUSH.equals(action) && "com.google.android.c2dm.permission.SEND".equals(permission);
    }

    /** Everyday cleanups, where closing an app is enough. Any other force stop has its own reason. */
    public static boolean closesOnly(int reason) {
        return reason == SWIPED || reason == CLEAR_ALL || ROOM.contains(reason);
    }

    /** Whether "clear all" leaves a service running: started, in the foreground, or bound by Android itself (VPN, keyboard, accessibility). */
    public static boolean serves(boolean started, boolean foreground, int clientLabel) {
        return started || foreground || clientLabel != 0;
    }

    /** The code in "o-stop(40)", or 0. */
    public static int reason(String text) {
        Matcher m = REASON.matcher(text == null ? "" : text);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** 1.5 GB available and 2 GB of swap left; below either, ColorOS cleans up as usual. */
    public static boolean roomy(String meminfo) {
        return kb(AVAILABLE, meminfo) >= 1536 * 1024 && kb(SWAP, meminfo) >= 2048 * 1024;
    }

    private static Pattern kb(String key) {
        return Pattern.compile("(?m)^" + key + ":\\s+(\\d{1,12}) kB$");
    }

    private static long kb(Pattern line, String meminfo) {
        Matcher m = line.matcher(meminfo);
        return m.find() ? Long.parseLong(m.group(1)) : 0;
    }
}
