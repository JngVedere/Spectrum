// SPDX-License-Identifier: GPL-3.0-only
// Adapted from Ember's display ModuleEntry.
package dev.opd.spectrum.google.hook;

import dev.opd.spectrum.Firmware;
import java.lang.reflect.Method;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Per-app refresh rate: answers ColorOS's window policy with the rule saved in Spectrum. */
final class RefreshHooks {
  private RefreshHooks() {}

  private static final Pattern PACKAGE =
      Pattern.compile("(?<![A-Za-z0-9_])([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+)(?![A-Za-z0-9_])");

  static void install(ClassLoader cl) throws Exception {
    Class<?> policy =
        Class.forName("com.android.server.wm.OplusRefreshRatePolicyImpl$PickRefreshRateData", false, cl);
    Method revise =
        policy.getDeclaredMethod("reviseWinPreferredIdIfNeeded", int.class, int.class, String.class);
    Method candidate = policy.getDeclaredMethod("candidateWinPkgName");
    candidate.setAccessible(true);
    Method pick = policy.getDeclaredMethod("getPickPreferredId");
    HookEnv.hook(
        revise,
        chain -> {
          int mode = mode((String) chain.getArg(2));
          return mode > 0 ? mode : chain.proceed();
        });
    HookEnv.hook(
        pick,
        chain -> {
          Object original = chain.proceed();
          int mode = mode((String) candidate.invoke(chain.getThisObject()));
          return mode > 0 ? mode : original;
        });
    HookEnv.info("Per-app refresh hook ready");
    if (!Firmware.verified()) {
      // tools.sh asks for a rate by this number, which depends on the build.
      Class<?> service = Class.forName("com.oplus.screenmode.IOplusScreenMode", false, cl);
      service.getMethod("requestGameRefreshRate", String.class, int.class);
      HookEnv.info("Refresh request " + HookEnv.field(Class.forName(service.getName() + "$Stub", false, cl), "TRANSACTION_requestGameRefreshRate").getInt(null));
    }
  }

  private static int mode(String reason) {
    if (reason == null) return 0;
    Matcher m = PACKAGE.matcher(reason);
    while (m.find()) {
      String value = HookEnv.property("persist.spectrum.rr." + m.group(1));
      if (value.length() == 1 && value.charAt(0) >= '1' && value.charAt(0) <= '4') return value.charAt(0) - '0';
    }
    return 0;
  }
}
