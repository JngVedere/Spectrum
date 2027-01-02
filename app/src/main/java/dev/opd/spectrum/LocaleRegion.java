package dev.opd.spectrum;

import android.content.res.Configuration;
import android.os.IBinder;
import android.os.LocaleList;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.text.Collator;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure locale-region transforms + root {@code app_process} helper for changing the primary system locale's
 * ISO 3166-1 region (e.g. {@code ko-US -> ko-KR / ko-JP}) while preserving secondary languages and restoring cleanly.
 */
public final class LocaleRegion {
    private static final Pattern TAG_LIST = Pattern.compile(
            "[A-Za-z]{2,3}(-[A-Za-z0-9]{1,8}){0,8}(,[A-Za-z]{2,3}(-[A-Za-z0-9]{1,8}){0,8})*");
    private static final Pattern COUNTRY = Pattern.compile("[A-Z]{2}");

    private LocaleRegion() {}

    record Entry(String code, String name) {}

    static boolean validTags(String tags) {
        return tags != null && tags.length() <= 240 && TAG_LIST.matcher(tags).matches();
    }

    static boolean validRegion(String code) {
        return code != null && COUNTRY.matcher(code).matches();
    }

    static String primary(String tags) {
        if (tags == null || tags.isBlank()) return "";
        return tags.trim().split(",", 2)[0].trim();
    }

    static String regionOf(String tags) {
        String first = primary(tags);
        if (first.isEmpty()) return "";
        String country = Locale.forLanguageTag(first).getCountry();
        return validRegion(country) ? country : "";
    }

    /** Human-readable display name of the primary locale (e.g. "한국어 (대한민국)"). */
    static String displayPrimary(String tags, Locale uiLocale) {
        String first = primary(tags);
        if (first.isEmpty()) return "";
        Locale parsed = Locale.forLanguageTag(first);
        String name = parsed.getDisplayName(uiLocale);
        return name == null || name.isBlank() ? first : name;
    }

    /**
     * Replaces ONLY the primary locale's region with {@code regionCode} (preserving language, script, extensions,
     * and every non-duplicate secondary language in {@code currentTags}).
     */
    static String withRegion(String currentTags, String regionCode) {
        if (!validRegion(regionCode)) throw new IllegalArgumentException("Invalid region: " + regionCode);
        String first = primary(currentTags);
        Locale base = first.isEmpty() ? Locale.getDefault() : Locale.forLanguageTag(first);
        Locale updated = new Locale.Builder().setLocale(base).setRegion(regionCode).build();
        String head = updated.toLanguageTag();
        Set<String> out = new LinkedHashSet<>();
        out.add(head);
        if (currentTags != null && !currentTags.isBlank()) {
            String[] parts = currentTags.split(",");
            for (int i = 1; i < parts.length; i++) {
                String tag = parts[i].trim();
                if (!tag.isEmpty()) out.add(tag);
            }
        }
        return String.join(",", out);
    }

    /** Lists all Android-supported ISO 3166-1 countries sorted in {@code uiLocale}, with {@code selectedCode} first. */
    static List<Entry> available(Locale uiLocale, String selectedCode) {
        Collator collator = Collator.getInstance(uiLocale);
        List<Entry> list = new ArrayList<>();
        for (String code : Locale.getISOCountries()) {
            if (!validRegion(code)) continue;
            String name = new Locale.Builder().setRegion(code).build().getDisplayCountry(uiLocale);
            if (name == null || name.isBlank()) name = code;
            list.add(new Entry(code, name));
        }
        list.sort((a, b) -> {
            boolean aSel = a.code().equals(selectedCode), bSel = b.code().equals(selectedCode);
            if (aSel != bSel) return aSel ? -1 : 1;
            int byName = collator.compare(a.name(), b.name());
            return byName != 0 ? byName : a.code().compareTo(b.code());
        });
        return list;
    }

    /** Root app_process entry point: {@code read} prints current tags; {@code set <tags>} updates system locales. */
    public static void main(String[] args) throws Exception {
        if (args == null || args.length == 0) System.exit(2);
        if ("read".equals(args[0])) {
            System.out.println(readActiveTags());
            System.exit(0);
        }
        if ("set".equals(args[0]) && args.length == 2 && validTags(args[1])) {
            applyTags(args[1]);
            System.out.println(readActiveTags());
            System.exit(0);
        }
        System.exit(2);
    }

    private static Object activityManager() throws Exception {
        Class<?> sm = Class.forName("android.os.ServiceManager");
        IBinder binder = (IBinder) sm.getMethod("getService", String.class).invoke(null, "activity");
        if (binder == null) throw new IllegalStateException("activity service unavailable");
        Class<?> stub = Class.forName("android.app.IActivityManager$Stub");
        return stub.getMethod("asInterface", IBinder.class).invoke(null, binder);
    }

    private static String readActiveTags() throws Exception {
        Object am = activityManager();
        Configuration config = (Configuration) am.getClass().getMethod("getConfiguration").invoke(am);
        if (config == null) return "";
        LocaleList locales = config.getLocales();
        return locales == null ? "" : locales.toLanguageTags();
    }

    private static void applyTags(String tags) throws Exception {
        LocaleList list = LocaleList.forLanguageTags(tags);
        if (list.isEmpty()) throw new IllegalArgumentException("Empty locale list");
        try {
            Class<?> picker = Class.forName("com.android.internal.app.LocalePicker");
            Method update = picker.getMethod("updateLocales", LocaleList.class);
            update.invoke(null, list);
            return;
        } catch (Throwable ignored) {
        }
        Object am = activityManager();
        Configuration config = (Configuration) am.getClass().getMethod("getConfiguration").invoke(am);
        if (config == null) throw new IllegalStateException("Configuration unavailable");
        config.setLocales(list);
        try {
            Field userSet = Configuration.class.getField("userSetLocale");
            userSet.setBoolean(config, true);
        } catch (Throwable ignored) {
        }
        try {
            Method withAttr = am.getClass().getMethod("updatePersistentConfigurationWithAttribution",
                    Configuration.class, String.class, String.class);
            withAttr.invoke(am, config, "android", null);
            return;
        } catch (NoSuchMethodException ignored) {
        }
        am.getClass().getMethod("updatePersistentConfiguration", Configuration.class).invoke(am, config);
    }
}
