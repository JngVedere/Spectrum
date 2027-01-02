package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.app.SearchManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Discovers installed Android global-search providers ({@code android.search.action.GLOBAL_SEARCH}) and validates
 * components written to {@code Settings.Secure.search_global_search_activity}, matching coloros-search-switcher.
 */
final class GlobalSearch {
    static final String ACTION = "android.search.action.GLOBAL_SEARCH";
    static final String KEY = "search_global_search_activity";
    static final String DEFAULT = "default";

    static final String PIXEL_SEARCH = "rk.android.app.pixelsearch";
    static final String GOOGLE = "com.google.android.googlequicksearchbox";
    static final String OPPO_GLOBAL = "com.oppo.quicksearchbox";
    static final String OPPO_GLOBAL_ACTIVITY = "com.oppo.quicksearchbox.SearchActivity";
    static final String COLOROS_SEARCH = "com.heytap.quicksearchbox";

    private static final Pattern COMPONENT = Pattern.compile(
            "[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+/[A-Za-z0-9._$-]+");

    private GlobalSearch() {}

    record Provider(String component, String pkg, String label, String detail) {}

    /** Strict allowlist before shell interpolation; forbids quotes, whitespace, shell separators, and path traversal. */
    static boolean validComponent(String component) {
        if (component == null || !COMPONENT.matcher(component).matches()) return false;
        if (component.contains("..")) return false;
        int slash = component.indexOf('/');
        String cls = component.substring(slash + 1);
        return !cls.isEmpty() && !cls.equals(".") && !cls.endsWith(".");
    }

    static boolean validTarget(String target) {
        return DEFAULT.equals(target) || validComponent(target);
    }

    static String normalize(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        return trimmed.isEmpty() || "null".equals(trimmed) ? "" : trimmed;
    }

    static String packageOf(String component) {
        String normalized = normalize(component);
        int slash = normalized.indexOf('/');
        return slash > 0 ? normalized.substring(0, slash) : "";
    }

    static boolean preferredComponent(String pkg, String activityName) {
        return OPPO_GLOBAL.equals(pkg) && OPPO_GLOBAL_ACTIVITY.equals(activityName);
    }

    static int rank(String pkg) {
        if (PIXEL_SEARCH.equals(pkg)) return 0;
        if (GOOGLE.equals(pkg)) return 1;
        if (OPPO_GLOBAL.equals(pkg)) return 2;
        if (COLOROS_SEARCH.equals(pkg)) return 3;
        return 10;
    }

    static String friendlyName(String pkg, String fallback) {
        if (PIXEL_SEARCH.equals(pkg)) return "Pixel Search";
        if (GOOGLE.equals(pkg)) return "Google";
        if (OPPO_GLOBAL.equals(pkg)) return "OPPO Global Search";
        if (COLOROS_SEARCH.equals(pkg)) return tr("ColorOS 검색");
        return fallback == null || fallback.isBlank() ? pkg : fallback;
    }

    static String friendlyDetail(String pkg) {
        if (PIXEL_SEARCH.equals(pkg)) return tr("앱·연락처·파일·웹 통합 검색");
        if (GOOGLE.equals(pkg)) return tr("Google 검색·음성·Lens");
        if (OPPO_GLOBAL.equals(pkg)) return tr("영문 OPPO 전역 검색");
        if (COLOROS_SEARCH.equals(pkg)) return tr("기본 ColorOS 전역 검색");
        return pkg;
    }

    static List<Provider> sort(List<Provider> raw) {
        List<Provider> out = new ArrayList<>(raw);
        out.sort(Comparator.comparingInt((Provider p) -> rank(p.pkg()))
                .thenComparing(p -> p.label().toLowerCase(java.util.Locale.ROOT)));
        return out;
    }

    static List<Provider> discover(Context context) {
        PackageManager pm = context.getPackageManager();
        List<ResolveInfo> matches = pm.queryIntentActivities(new Intent(ACTION), PackageManager.MATCH_DEFAULT_ONLY);
        Map<String, ResolveInfo> chosen = new LinkedHashMap<>();
        for (ResolveInfo match : matches) {
            if (match.activityInfo == null || !match.activityInfo.exported) continue;
            String pkg = match.activityInfo.packageName;
            ResolveInfo prev = chosen.get(pkg);
            if (prev == null || preferredComponent(pkg, match.activityInfo.name)) chosen.put(pkg, match);
        }
        List<Provider> providers = new ArrayList<>();
        for (ResolveInfo match : chosen.values()) {
            String pkg = match.activityInfo.packageName;
            String component = new ComponentName(pkg, match.activityInfo.name).flattenToShortString();
            if (!validComponent(component)) continue;
            CharSequence loaded = match.loadLabel(pm);
            String fallback = loaded == null ? pkg : loaded.toString();
            providers.add(new Provider(component, pkg, friendlyName(pkg, fallback), friendlyDetail(pkg)));
        }
        return sort(providers);
    }

    static String systemDefaultComponent(Context context) {
        SearchManager manager = context.getSystemService(SearchManager.class);
        ComponentName component = manager == null ? null : manager.getGlobalSearchActivity();
        return component == null ? "" : component.flattenToShortString();
    }

    static int selectedIndex(String savedSetting, List<Provider> providers) {
        String saved = normalize(savedSetting);
        if (saved.isEmpty()) return providers.size(); // System default row.
        String pkg = packageOf(saved);
        for (int i = 0; i < providers.size(); i++) {
            if (providers.get(i).pkg().equals(pkg)) return i;
        }
        return -1;
    }

    static String displayName(String component, List<Provider> providers) {
        String normalized = normalize(component);
        if (normalized.isEmpty()) return tr("시스템 기본");
        String pkg = packageOf(normalized);
        for (Provider p : providers) {
            if (p.pkg().equals(pkg)) return p.label();
        }
        return pkg.isEmpty() ? normalized : friendlyName(pkg, pkg);
    }
}
