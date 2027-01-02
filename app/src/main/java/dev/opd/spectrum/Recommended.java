package dev.opd.spectrum;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;

import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** The options Spectrum suggests turning on together, by the keys of {@link StockSettings}. None needs a choice or a registration first. */
final class Recommended {
    static final Map<String, String> OPTIONS = Features.ALL.values().stream().filter(feature -> feature.recommended() != null)
            .collect(Collectors.toUnmodifiableMap(Features.Feature::key, Features.Feature::recommended));

    private Recommended() {}

    /** Those this ROM shows. */
    static Map<String, String> options() {
        return OPTIONS.entrySet().stream().filter(option -> Features.shows(option.getKey()))
                .filter(option -> Firmware.china() || !option.getKey().equals("widgets")) // EX opts in manually.
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /** The settings with the {@code chosen} options added. One that couldn't be read is left alone. */
    static Map<String, String> over(Map<String, String> now, Predicate<String> chosen) {
        Map<String, String> target = new TreeMap<>(now);
        options().forEach((key, value) -> { if (now.containsKey(key) && chosen.test(key)) target.put(key, value); });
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
