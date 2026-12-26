// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google;

/** Decides which app widget updates the assistant panel shows late. */
public final class PanelUpdates {
  private PanelUpdates() {}

  /** Spotify stops its idle player every ten minutes and shows another layout for the four seconds until it is back. */
  public static final long WAIT_MS = 6000;

  private static final long TOUCH_MS = 10000;

  /**
   * Whether an update waits, so that it never shows if the old layout comes back first. An answer to a touch never
   * waits. A layout is null for a view without one or, as the next one, for a reset to the app's loading screen.
   */
  public static boolean waits(Integer shown, Integer next, long sinceTouchMs) {
    return shown != null && !shown.equals(next) && sinceTouchMs > TOUCH_MS;
  }
}
