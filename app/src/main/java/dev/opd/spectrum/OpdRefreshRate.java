package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import java.util.ArrayList;
import java.util.List;

/** Pure refresh-rate rules for the OpdCTS quick-control widget (ColorOS Secure key + optional global screen-mode vote). */
final class OpdRefreshRate {
    private OpdRefreshRate() {}

    static final String KEY = "oplus_customize_screen_refresh_rate";
    static final int UNKNOWN = -1;
    /** 0 = ColorOS Auto (mode 0); the rest in Hz. */
    static final int[] RATES = {0, 60, 90, 120, 144};
    /** ColorOS Secure mode IDs matching {@link #RATES}. */
    private static final int[] MODES = {0, 2, 1, 3, 4};

    enum Change { APPLIED, COLOROS_ONLY, FAILED }

    /** Maps a raw Secure setting value to Hz, 0 for Auto, or {@link #UNKNOWN}. */
    static int hzForMode(String raw) {
        if (raw == null) return UNKNOWN;
        int mode;
        try {
            mode = Integer.parseInt(raw.trim());
        } catch (NumberFormatException invalid) {
            return UNKNOWN;
        }
        for (int i = 0; i < MODES.length; i++) if (MODES[i] == mode) return RATES[i];
        return UNKNOWN;
    }

    /** Maps a rate in {@link #RATES} to its ColorOS Secure mode string, or null if unsupported. */
    static String modeForHz(int hz) {
        for (int i = 0; i < RATES.length; i++) if (RATES[i] == hz) return String.valueOf(MODES[i]);
        return null;
    }

    static boolean validMode(String value) {
        return value != null && (value.equals("null") || value.matches("[0-4]"));
    }

    /** Filters {@link #RATES} to rates reported by the display modes (always keeping Auto=0). Falls back to all rates if unreadable. */
    static int[] supportedRates(float[] displayRates) {
        if (displayRates == null || displayRates.length == 0) return RATES.clone();
        List<Integer> matched = new ArrayList<>();
        matched.add(0);
        for (int i = 1; i < RATES.length; i++) {
            int hz = RATES[i];
            for (float mode : displayRates) {
                if (Math.abs(mode - hz) <= 1.5f) {
                    matched.add(hz);
                    break;
                }
            }
        }
        if (matched.size() <= 1) return RATES.clone();
        int[] out = new int[matched.size()];
        for (int i = 0; i < matched.size(); i++) out[i] = matched.get(i);
        return out;
    }

    /** Cycles Auto -> 60 -> 90 -> 120 -> 144 -> Auto over {@code supported}; unknown resets to Auto (0). */
    static int nextRate(int currentHz, int[] supported) {
        int[] list = supported == null || supported.length == 0 ? RATES : supported;
        for (int i = 0; i < list.length; i++) {
            if (list[i] == currentHz) return list[(i + 1) % list.length];
        }
        return list[0];
    }

    static String label(int hz) {
        return hz == 0 ? tr("자동") : hz > 0 ? hz + "Hz" : "-";
    }
}
