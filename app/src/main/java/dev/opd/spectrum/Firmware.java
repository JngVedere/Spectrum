package dev.opd.spectrum;

import android.os.Build;

/** Which firmware Spectrum runs on: the one it was made for, or another the user accepted the warning for. device.sh has the same rule. */
public final class Firmware {
    static final String VERIFIED = "OPD2515_17.0.1.201(CN01)";
    static final int SDK = 37;
    /** The build the user accepted. Another one, as after a system update, asks again. */
    public static final String KEY = "persist.spectrum.firmware";

    private Firmware() {}

    public static boolean verified() {
        return VERIFIED.equals(Build.DISPLAY);
    }

    /** {@code accepted} is the value of {@link #KEY}. */
    public static boolean allowed(String accepted) {
        return allowed(Build.DISPLAY, accepted);
    }

    static boolean allowed(String build, String accepted) {
        return build != null && !build.isEmpty() && (build.equals(VERIFIED) || build.equals(accepted));
    }

    /** system_server's restart count is cleared after four healthy minutes, so a high one is a crash loop. */
    public static boolean looping(String starts) {
        return starts.matches("[0-9]{1,9}") && Integer.parseInt(starts) > 3;
    }
}
