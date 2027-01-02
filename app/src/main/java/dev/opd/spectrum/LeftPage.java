// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum;

/**
 * The page left of home, one state for Spectrum and the launcher's own settings: ColorOS's switch, then which page.
 * tools.sh reads and writes the same two Settings.Secure values. The global launcher has a choice of its own, which only tools.sh knows.
 */
public final class LeftPage {
    private LeftPage() {}

    /** The root action that chooses the page. */
    static final String COMMAND = Firmware.china() ? "leftset" : "shelfset";

    /** The name of ColorOS's own page, "stock". */
    static String widgets() {
        return Firmware.china() ? Lang.tr("위젯 모아서 보기") : "Shelf";
    }

    public static final String SWITCH = "disable_assistant_screen", CHOICE = "spectrum_left_page";
    /** Where older versions kept it. Counts until CHOICE exists. */
    public static final String OLD = "persist.spectrum.leftpage";

    /** "google" or "stock"; "none" only from an older version. */
    public static String choice(String saved, String old) {
        if (saved != null) return saved.equals("google") ? "google" : "stock";
        return old.equals("google") || old.equals("none") ? old : "stock";
    }

    /** What both sides show. */
    public static String shown(String disabled, String choice) {
        return disabled == null || disabled.isEmpty() || disabled.equals("0") ? choice : "none";
    }
}
