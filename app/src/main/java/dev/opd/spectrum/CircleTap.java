// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum;

import java.lang.ref.WeakReference;
import java.util.Locale;

/** Tells a tap on the power menu's circle from a slide, also one that comes back to where it began. */
public final class CircleTap {
    // MotionEvent's values.
    private static final int DOWN = 0, UP = 1, MOVE = 2;
    private boolean tapping;
    private float x, y;

    public void reset() {
        tapping = false;
    }

    /** Whether this event ends a tap. {@code resting}: it is on the circle, in its middle place. Only read on DOWN. */
    public boolean ends(int action, float x, float y, boolean resting, float slop) {
        if (action == DOWN) {
            tapping = resting;
            this.x = x;
            this.y = y;
            return false;
        }
        // Anything else is a second finger or a cancelled touch.
        if (action != MOVE && action != UP || Math.hypot(x - this.x, y - this.y) > slop) tapping = false;
        boolean ends = tapping && action == UP;
        if (action == UP) tapping = false;
        return ends;
    }

    /** Tracks one open power menu's soft-reboot choice and verifies that a reboot call really came from it. */
    public static final class Menu {
        private static final String DIALOG = "com.oplus.systemui.shutdown.OplusGlobalActionsDialog";
        private WeakReference<Object> active;
        private boolean soft;
        private String stockLabel, stockAccess;

        public void open(Object view, boolean enabled, String stockLabel, String stockAccess) {
            boolean hook = enabled && view != null;
            this.active = hook ? new WeakReference<>(view) : null;
            this.soft = hook;
            this.stockLabel = stockLabel;
            this.stockAccess = stockAccess;
        }

        public void reset() {
            active = null;
            soft = false;
            stockLabel = null;
            stockAccess = null;
        }

        public boolean isActive(Object view) {
            return view != null && active != null && active.get() == view;
        }

        public boolean isSoft() {
            return soft;
        }

        public void setSoft(Object view, boolean value) {
            if (isActive(view)) soft = value;
        }

        public String stockLabel() {
            return stockLabel;
        }

        public String stockAccess() {
            return stockAccess;
        }

        /**
         * Whether the last menu was left on soft reboot and is the caller. Nothing about its view counts: the identity check may
         * end after the menu has closed, and any doubt there would become a full restart, which ends a temporary root.
         */
        public boolean shouldSoftReboot(boolean safeMode, StackTraceElement[] stack) {
            return !safeMode && soft && fromPowerMenu(stack);
        }

        public static boolean fromPowerMenu(StackTraceElement[] stack) {
            if (stack == null) return false;
            for (StackTraceElement frame : stack) {
                String cls = frame == null ? null : frame.getClassName();
                if (cls != null && (cls.equals(DIALOG) || cls.startsWith(DIALOG + "$"))) return true;
            }
            return false;
        }

        public static boolean showSoft(boolean soft, boolean flipping, float progress) {
            return flipping ? (progress < 0.5f ? !soft : soft) : soft;
        }

        public static String accessLabel(String stockAccess, String stockLabel, String softLabel) {
            if (stockAccess == null || stockAccess.isEmpty()) return softLabel;
            if (stockLabel != null && !stockLabel.isEmpty()) {
                int exact = stockAccess.indexOf(stockLabel);
                if (exact >= 0) return stockAccess.substring(0, exact) + softLabel + stockAccess.substring(exact + stockLabel.length());
                int ci = stockAccess.toLowerCase(Locale.ROOT).indexOf(stockLabel.toLowerCase(Locale.ROOT));
                if (ci >= 0) return stockAccess.substring(0, ci) + softLabel + stockAccess.substring(ci + stockLabel.length());
            }
            return softLabel + ". " + stockAccess;
        }
    }
}
