package dev.opd.spectrum;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import java.util.HashSet;
import java.util.Set;

/** Options changed since the last soft reboot; a new BOOT_COUNT clears every key at once. */
final class RebootNeeded {
    private static final String PREFS = "reboot", BOOT = "boot", KEYS = "keys";

    private RebootNeeded() {}

    private static int bootCount(Context context) {
        try {
            return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT);
        } catch (Settings.SettingNotFoundException | RuntimeException unreadable) {
            return -1;
        }
    }

    static void set(Context context, String key, boolean needed) {
        int boot = bootCount(context);
        if (boot < 0) return; // Without a boot count a mark could never clear itself.
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> keys = new HashSet<>(prefs.getStringSet(KEYS, Set.of()));
        if (prefs.getInt(BOOT, -1) != boot) keys.clear();
        if (needed) keys.add(key);
        else keys.remove(key);
        prefs.edit().putInt(BOOT, boot).putStringSet(KEYS, keys).apply();
    }

    static boolean any(Context context) {
        int boot = bootCount(context);
        if (boot < 0) return false;
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getInt(BOOT, -1) == boot && !prefs.getStringSet(KEYS, Set.of()).isEmpty();
    }
}
