// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google;

import android.app.ApplicationExitInfo;
import java.util.*;
import java.util.regex.*;

/**
 * Decides when SystemUI starts without Spectrum's hooks because it keeps crashing. Android already
 * records why each process ended, so force stops, kills and reboots never count. What is stored is one line in the
 * process's own folder, "word time": the module APK that is paused (a new install has another path), "retry" once the
 * user allowed the hooks again, or "-" after they came back. Crashes up to that time are spent.
 */
public final class CrashGuard {
  private CrashGuard() {}

  public static final String FILE = "spectrum_guard"; // Also in tools.sh.
  private static final int CRASHES = 3;
  private static final long WINDOW = 120_000;
  private static final Pattern LINE = Pattern.compile("(-|retry|/\\S+) (\\d{1,15})\\s*");

  public record Exit(int pid, int reason, long time) {}

  public static boolean paused(String stored, String apk) {
    Matcher line = LINE.matcher(stored);
    return line.matches() && line.group(1).equals(apk);
  }

  /** The line to store from now on; the same text when nothing changes. */
  public static String next(String stored, String apk, List<Exit> exits, long now) {
    if (paused(stored, apk)) return stored;
    Matcher line = LINE.matcher(stored);
    boolean valid = line.matches();
    long since = valid ? Long.parseLong(line.group(2)) : 0;
    if (since > now) since = 0; // The clock went back; that must not switch the guard off.
    Set<Integer> crashed = new HashSet<>(); // Android can list one crash twice.
    for (Exit e : exits)
      if (crash(e.reason) && e.time > Math.max(since, now - WINDOW) && e.time <= now) crashed.add(e.pid);
    if (crashed.size() >= CRASHES) return apk + " " + now + "\n";
    return stored.isEmpty() || valid && line.group(1).equals("-") ? stored : "- " + now + "\n";
  }

  private static boolean crash(int reason) {
    return switch (reason) {
      case ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE,
          ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> true;
      default -> false;
    };
  }
}
