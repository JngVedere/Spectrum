package dev.opd.spectrum;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Immutable, UI-free card display metadata shared by {@link ToolsPanel}, {@link Dashboard},
 * {@link SettingsRows} and {@link AppCheck}. Which ROM shows a feature and where it sits come
 * from {@link Features}; ROM-dependent wording, warnings and module badges are evaluated at
 * lookup time via {@link Firmware}.
 */
final class FeatureMeta {
    private FeatureMeta() {}

    /** Display metadata for one card (identified by its title string resource). */
    record Card(
            int title,
            int tab,
            int help,
            int info,
            int globalInfo,
            int warn,
            boolean chinaOnlyWarn,
            boolean hooked,
            boolean chinaOnlyHook) {

        int infoRes() {
            return !Firmware.china() && globalInfo != 0 ? globalInfo : info;
        }

        int warnRes() {
            return chinaOnlyWarn && !Firmware.china() ? 0 : warn;
        }

        boolean needsModules() {
            return hooked && (!chinaOnlyHook || Firmware.china());
        }
    }

    /** Named tab + card pair for a feature key (replaces raw {@code int[]} pairs). */
    record Placement(int tab, int card) {}

    private static Card plain(int title, int tab, int help, int info, int warn, boolean hooked) {
        return new Card(title, tab, help, info, 0, warn, false, hooked, false);
    }

    private static Card rom(int title, int tab, int help, int info, int globalInfo, int warn,
            boolean chinaOnlyWarn, boolean hooked, boolean chinaOnlyHook) {
        return new Card(title, tab, help, info, globalInfo, warn, chinaOnlyWarn, hooked, chinaOnlyHook);
    }

    /** Every card's display metadata, keyed by its title string resource. */
    private static final Map<Integer, Card> CARDS;
    /** Global-ROM wording overrides for individual string resources. */
    private static final Map<Integer, Integer> GLOBAL_TEXT = Map.of(
            R.string.google_services_info, R.string.google_services_info_global,
            R.string.left_page_info, R.string.left_page_info_global,
            R.string.panel_title, R.string.panel_title_global,
            R.string.panel_help, R.string.panel_help_global);

    static {
        Map<Integer, Card> cards = new LinkedHashMap<>();
        Card[] all = {
                // Global
                plain(R.string.korean_title, R.id.globalTab, R.string.korean_help, R.string.korean_info, R.string.korean_warn, true),
                plain(R.string.integrations, R.id.globalTab, R.string.integrations_help, R.string.integrations_info, 0, true),
                plain(R.string.exmenu_title, R.id.globalTab, R.string.exmenu_help, R.string.exmenu_info, 0, true),
                // Google
                plain(R.string.cts_title, R.id.googleTab, R.string.cts_help, R.string.cts_info, 0, true),
                plain(R.string.assist_title, R.id.googleTab, R.string.assist_help, R.string.assist_info, 0, true),
                plain(R.string.google_assist_title, R.id.googleTab, R.string.google_assist_help, R.string.google_assist_info, 0, false),
                plain(R.string.google_search_title, R.id.googleTab, R.string.google_search_help, R.string.google_search_info, 0, false),
                rom(R.string.google_services_title, R.id.googleTab, R.string.google_services_help, R.string.google_services_info,
                        R.string.google_services_info_global, 0, false, false, false),
                // Default links
                plain(R.string.picker_title, R.id.linksTab, R.string.picker_help, R.string.picker_info, 0, true),
                plain(R.string.browser_title, R.id.linksTab, R.string.browser_help, R.string.browser_info, 0, true),
                plain(R.string.market_title, R.id.linksTab, R.string.market_help, R.string.market_info, 0, true),
                // Launcher
                rom(R.string.left_page_title, R.id.launcherTab, R.string.left_page_help, R.string.left_page_info,
                        R.string.left_page_info_global, R.string.left_page_warn, true, true, true),
                plain(R.string.global_search_title, R.id.launcherTab, R.string.global_search_help, R.string.global_search_info, 0, false),
                rom(R.string.panel_title, R.id.launcherTab, R.string.panel_help, R.string.panel_info, R.string.panel_info_global, R.string.panel_warn, false, true, false),
                plain(R.string.grid_title, R.id.launcherTab, R.string.grid_help, R.string.grid_info, R.string.grid_warn, true),
                plain(R.string.dock_title, R.id.launcherTab, R.string.dock_help, R.string.dock_info, R.string.dock_warn, true),
                // Display & theme
                plain(R.string.display_rates, R.id.displayTab, R.string.rates_help, R.string.rates_info, 0, true),
                plain(R.string.cutout_title, R.id.displayTab, R.string.cutout_help, R.string.cutout_info, 0, true),
                plain(R.string.font_title, R.id.displayTab, R.string.font_help, R.string.font_info, R.string.font_warn, false),
                plain(R.string.awake_title, R.id.displayTab, R.string.awake_help, R.string.awake_info, R.string.awake_warn, false),
                plain(R.string.netflix_title, R.id.displayTab, R.string.netflix_help, R.string.netflix_info, R.string.netflix_warn, true),
                plain(R.string.theme_title, R.id.displayTab, R.string.theme_help, R.string.theme_info, R.string.theme_warn, true),
                // Status bar
                plain(R.string.clock_title, R.id.barTab, R.string.clock_help, R.string.clock_info, 0, true),
                plain(R.string.percent_title, R.id.barTab, R.string.percent_help, R.string.percent_info, 0, true),
                plain(R.string.speed_title, R.id.barTab, R.string.speed_help, R.string.speed_info, 0, true),
                plain(R.string.icons_title, R.id.barTab, R.string.icons_help, R.string.icons_info, 0, true),
                plain(R.string.app_popups_title, R.id.barTab, R.string.app_popups_help, R.string.app_popups_info, 0, false),
                plain(R.string.swipe_title, R.id.barTab, R.string.swipe_help, R.string.swipe_info, 0, true),
                plain(R.string.capsule_title, R.id.barTab, R.string.capsule_help, R.string.capsule_info, 0, true),
                plain(R.string.capsule_look_title, R.id.barTab, R.string.capsule_look_help, R.string.capsule_look_info, 0, true),
                // Audio
                plain(R.string.audio_title, R.id.audioTab, R.string.audio_help, R.string.audio_info, R.string.audio_ready, false),
                plain(R.string.key_title, R.id.audioTab, R.string.keys_help, R.string.key_info, 0, true),
                plain(R.string.codecs, R.id.audioTab, 0, R.string.codecs_info, R.string.codecs_warn, true),
                plain(R.string.lhdc, R.id.audioTab, R.string.lhdc_help, R.string.lhdc_info, 0, false),
                plain(R.string.earbuds_title, R.id.audioTab, R.string.earbuds_help, R.string.earbuds_info, R.string.earbuds_warn, true),
                // Buttons & input
                plain(R.string.power_title, R.id.inputTab, R.string.power_help, R.string.power_info, 0, true),
                plain(R.string.double_title, R.id.inputTab, R.string.double_help, R.string.double_info, 0, false),
                plain(R.string.power_menu_title, R.id.inputTab, R.string.power_menu_help, R.string.power_menu_info, 0, false),
                plain(R.string.hold_menu_title, R.id.inputTab, R.string.hold_menu_help, R.string.hold_menu_info, 0, true),
                plain(R.string.split_title, R.id.inputTab, R.string.split_help, R.string.split_info, 0, true),
                plain(R.string.pen_title, R.id.inputTab, 0, R.string.pen_info, 0, true),
                plain(R.string.pad_title, R.id.inputTab, R.string.pad_help, R.string.pad_info, 0, false),
                // Performance
                plain(R.string.floor, R.id.performanceTab, 0, R.string.gpu_info, R.string.notice, false),
                plain(R.string.ifpc, R.id.performanceTab, 0, R.string.gpu_info, R.string.ifpc_warn, false),
                plain(R.string.background_title, R.id.performanceTab, R.string.background_help, R.string.background_info, 0, true),
                plain(R.string.wifi_title, R.id.performanceTab, R.string.wifi_help, R.string.wifi_info, R.string.wifi_warn, false),
                // System
                plain(R.string.battery_title, R.id.systemTab, R.string.battery_help, R.string.battery_info, 0, false),
                plain(R.string.locale_region_title, R.id.systemTab, R.string.locale_region_help, R.string.locale_region_info, 0, false),
                plain(R.string.install_scan_title, R.id.systemTab, R.string.install_scan_help, R.string.install_scan_info, R.string.install_scan_warn, false),
                plain(R.string.hide_root_title, R.id.systemTab, R.string.hide_root_help, R.string.hide_root_info, 0, true),
                plain(R.string.ota_title, R.id.systemTab, R.string.ota_help, R.string.ota_info, R.string.ota_warn, false),
                plain(R.string.entry_title, R.id.systemTab, R.string.entry_help, R.string.entry_info, 0, true),
                plain(R.string.wifi_unlock_title, R.id.systemTab, R.string.wifi_unlock_help, R.string.wifi_unlock_info, R.string.wifi_unlock_warn, true),
                plain(R.string.backup_title, R.id.systemTab, R.string.backup_help, R.string.backup_info, R.string.backup_warn, false),
                // Developer
                plain(R.string.ofrc_title, R.id.developerTab, R.string.ofrc_help, R.string.ofrc_info, R.string.ofrc_warn, true),
                plain(R.string.back_tap_title, R.id.developerTab, R.string.back_tap_help, R.string.back_tap_info, 0, true),
                plain(R.string.ai_battery_title, R.id.developerTab, R.string.ai_battery_help, R.string.ai_battery_info, 0, true),
                plain(R.string.bt_phone_title, R.id.developerTab, R.string.bt_phone_help, R.string.bt_phone_info, R.string.bt_phone_warn, true),
                // CrashGuard banner
                plain(R.string.guard_title, 0, 0, R.string.guard_info, 0, false)
        };
        for (Card c : all) cards.put(c.title, c);
        CARDS = Collections.unmodifiableMap(cards);
    }

    static Card card(int title) {
        Card found = CARDS.get(title);
        if (found == null) throw new IllegalArgumentException("No metadata for card " + title);
        return found;
    }

    static int wording(int text) {
        return Firmware.china() ? text : GLOBAL_TEXT.getOrDefault(text, text);
    }

    static int help(int title) {
        return wording(card(title).help());
    }

    static int details(int title) {
        return card(title).infoRes();
    }

    static int caution(int title) {
        return card(title).warnRes();
    }

    static boolean needsModules(int title) {
        return card(title).needsModules();
    }

    /** Placement for any listed feature key on the current ROM, including dynamic {@code bar.*}. */
    static Map<String, Placement> overviewExtras() {
        Map<String, Placement> out = new LinkedHashMap<>();
        Features.ALL.forEach((key, feature) -> {
            if (feature.isListed() && Features.shows(key)) out.put(key, new Placement(tabOf(key), feature.card()));
        });
        return Collections.unmodifiableMap(out);
    }

    /** Tab ID for any setting or feature key (independent of current ROM so restore/backup pages resolve); 0 for a key without a row. */
    static int tabOf(String key) {
        Features.Feature feature = Features.ALL.get(Features.feature(key));
        return feature == null ? 0 : feature.tab() != null ? feature.tab() : card(feature.card()).tab();
    }
}
