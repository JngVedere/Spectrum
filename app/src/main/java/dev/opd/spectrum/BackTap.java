// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import java.util.List;
import java.util.function.UnaryOperator;

/** What two knocks on the back of the tablet do. {@link Knocks} finds them. */
public final class BackTap {
    public static final String KEY = "persist.spectrum.backtap", CHANGED = "dev.opd.spectrum.BACK_TAP";
    public static final String OFF = "0", SHOT = "shot", MEDIA = "media";
    /** In the order they are offered; the last choice is an app's package. */
    static final List<String> ACTIONS = List.of(SHOT, MEDIA);

    static String value(String report) {
        return report.lines().findFirst().orElse(OFF);
    }

    static boolean app(String value) {
        return value.contains(".");
    }

    static String label(String value, UnaryOperator<String> name) {
        return switch (value) {
            case OFF -> tr("사용 안 함"); // In the preview of a settings file.
            case SHOT -> tr("화면 캡처");
            case MEDIA -> tr("재생 / 일시정지");
            default -> tr("앱 열기  ·  %s", name.apply(value));
        };
    }
}
