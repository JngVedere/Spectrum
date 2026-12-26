package dev.opd.spectrum;

import android.os.Build;

/** The firmware Spectrum was made for. Others of the same Android run too; device.sh has the same rule. */
public final class Firmware {
    static final String VERIFIED = "OPD2515_17.0.1.201(CN01)";
    static final int SDK = 37;

    private Firmware() {}

    public static boolean verified() {
        return VERIFIED.equals(Build.DISPLAY);
    }

    public static boolean supported() {
        return Build.VERSION.SDK_INT == SDK;
    }

    /** system_server's restart count is cleared after four healthy minutes, so a high one is a crash loop. */
    public static boolean looping(String starts) {
        return starts.matches("[0-9]{1,9}") && Integer.parseInt(starts) > 3;
    }
}
