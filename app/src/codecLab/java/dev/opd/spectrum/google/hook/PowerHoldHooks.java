// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import java.lang.reflect.Method;

/**
 * Keeps a held power button from ending at the assistant: the global ROM gets the very long press too, but opens its power
 * menu there only on devices with a feature this one lacks. Runs in {@code system_server} only.
 */
final class PowerHoldHooks {
  private PowerHoldHooks() {}

  private static final String KEY = "persist.spectrum.power.hold";

  static void install(ClassLoader cl) throws Exception {
    Class<?> shutdown = cl.loadClass("com.android.server.policy.StrategyShutdown");
    Class<?> rule = cl.loadClass("com.android.server.policy.SinglePowerKeyMonitor$OplusPowerKeyRule");
    Method veryLong = cl.loadClass(shutdown.getName() + "$1").getDeclaredMethod("interceptOnVeryLongPress", long.class, rule);
    Method instance = shutdown.getMethod("getInstance"), style = shutdown.getMethod("getShutdownStyle");
    Method open = shutdown.getDeclaredMethod("shutdownByPower", long.class, rule);
    open.setAccessible(true);
    HookEnv.hook(
        veryLong,
        chain -> {
          // True already: ColorOS opened the menu itself, or its security lock forbids it.
          if (Boolean.TRUE.equals(chain.proceed())) return true;
          Object strategy = instance.invoke(null);
          // The style in which a hold opens the assistant. In the others the menu has opened by now.
          if (!"1".equals(HookEnv.property(KEY)) || !"POWER_VOLUMEUP".equals(String.valueOf(style.invoke(strategy)))) return false;
          open.invoke(strategy, chain.getArg(0), chain.getArg(1));
          return true;
        });
    for (Method m : HookEnv.methods(rule, "onVeryLongPress")) HookEnv.deoptimize(m);
    for (Method m : HookEnv.methods(rule, "onKeyGesture")) HookEnv.deoptimize(m);
    HookEnv.info("Power hold ready");
  }
}
