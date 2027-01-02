package dev.opd.spectrum;

import android.os.Build;

/** The firmware Spectrum was made for. Others of the same Android run too; device.sh has the same rule. */
public final class Firmware {
    static final String VERIFIED = "OPD2515_17.0.1.201(CN01)";
    static final int SDK = 37;
    /** Only tests change it. */
    static String rom = Build.DISPLAY;

    private Firmware() {}

    public static boolean verified() {
        return VERIFIED.equals(Build.DISPLAY);
    }

    /** The hooks are written for the Chinese ROM. On any other they only use the names listed for its apps, see {@link AppBuild}. */
    public static boolean china() {
        return rom != null && rom.contains("(CN");
    }

    /** Whether this ROM shows the navigation tab. */
    static boolean showsTab(int tabId) {
        return china() || (tabId != R.id.globalTab && tabId != R.id.linksTab);
    }

    /** Whether this ROM shows the Settings app subpage. */
    static boolean showsPage(String page) {
        return china() || (!"global".equals(page) && !"links".equals(page));
    }

    public static boolean supported() {
        return Build.VERSION.SDK_INT == SDK;
    }

    /** system_server's restart count is cleared after four healthy minutes, so a high one is a crash loop. */
    public static boolean looping(String starts) {
        return starts.matches("[0-9]{1,9}") && Integer.parseInt(starts) > 3;
    }
}
