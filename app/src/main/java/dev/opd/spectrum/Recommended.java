package dev.opd.spectrum;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;

import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;

/** The options Spectrum suggests turning on together, by the keys of {@link StockSettings}. None needs a choice or a registration first. */
final class Recommended {
    static final Map<String, String> OPTIONS = Map.ofEntries(
            Map.entry("korean", "1"), Map.entry("google.guard", "1"), Map.entry("google.global", "1"), Map.entry("google.homepage", "1"), Map.entry("exmenu", "1"),
            Map.entry("google.cts", "1"), Map.entry("google.hotword", "1"), Map.entry("google.powerkey", "1"),
            Map.entry("filepicker", "1"), Map.entry("browser", "1"), Map.entry("market", "1"),
            Map.entry("widgets", "1"), Map.entry("grid", "1"), Map.entry("dock", "0"), // Takes ColorOS's search icon off the taskbar.
            Map.entry("theme.region", "1"), Map.entry("theme.local", "1"), Map.entry("theme.trial", "1"), Map.entry("theme.update", "1"),
            Map.entry("earbuds", "1"), Map.entry("power.menu", "1"),
            Map.entry("bg.push", "1"), Map.entry("bg.relax", "1"), Map.entry("bg.services", "1"),
            Map.entry("hideroot", "1"), Map.entry("entry", "1"), Map.entry("ota", "1"));

    private Recommended() {}

    /** The settings with the {@code chosen} options added. One that couldn't be read is left alone. */
    static Map<String, String> over(Map<String, String> now, Predicate<String> chosen) {
        Map<String, String> target = new TreeMap<>(now);
        OPTIONS.forEach((key, value) -> { if (now.containsKey(key) && chosen.test(key)) target.put(key, value); });
        return target;
    }

    /** The overview stops offering them; the settings page still does. */
    static void hide(Context context) {
        prefs(context).edit().putBoolean("recommend_hidden", true).apply();
    }

    static boolean hidden(Context context) {
        return prefs(context).getBoolean("recommend_hidden", false);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("overview", Activity.MODE_PRIVATE);
    }
}
