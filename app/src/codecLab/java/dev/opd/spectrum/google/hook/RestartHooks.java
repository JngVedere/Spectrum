// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import static dev.opd.spectrum.Lang.tr;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserManager;
import dev.opd.spectrum.google.GoogleSettings;
import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * system_server: a normal restart or turning off ends the hooks, and what ColorOS saved with their help is then changed for good.
 * So the stock home screen is put in place before that, and the user's own comes back after the next start with hooks.
 * "adb reboot" and an empty battery come without notice; the copy made at each start covers them.
 */
final class RestartHooks {
  private RestartHooks() {}

  private static final int LIMIT_S = 8, EVERY_S = 10; // It restarts then either way.
  private static volatile boolean waiting, ready;
  private static int tries = 60; // WORKER only.

  static void install(ClassLoader cl) throws ReflectiveOperationException {
    // Every restart and power-off ends up here: the power menu, apps, the update app and a low battery. A soft reboot doesn't.
    // Before the shutdown starts: ColorOS's kernel watches how long that takes.
    Method begin = cl.loadClass("com.android.server.power.ShutdownThread").getDeclaredMethod("beginShutdownSequence", Context.class);
    begin.setAccessible(true);
    HookEnv.hook(
        begin,
        chain -> {
          Looper looper = Looper.myLooper();
          if (ready || looper == null || !used()) return chain.proceed();
          if (waiting) return null;
          waiting = true;
          Object[] args = chain.getArgs().toArray();
          if (grid()) UpdateHooks.toast(tr("홈 화면을 저장한 뒤 재시작하거나 전원을 끕니다."));
          CompletableFuture.supplyAsync(() -> UpdateHooks.ask("away", null), UpdateHooks.WORKER)
              .completeOnTimeout(null, LIMIT_S, TimeUnit.SECONDS)
              .whenComplete((result, failed) -> new Handler(looper).post(() -> {
                ready = true;
                try {
                  begin.invoke(null, args);
                } catch (Throwable t) { // The next try goes straight through.
                  HookEnv.error("restart failed", t);
                }
              }));
          return null;
        });
    UpdateHooks.WORKER.schedule(RestartHooks::back, 20, TimeUnit.SECONDS);
    HookEnv.info("Restart guard ready");
  }

  private static boolean grid() {
    return "1".equals(HookEnv.property("persist.spectrum.grid"));
  }

  private static boolean used() {
    return grid() || HookEnv.on(GoogleSettings.GLOBAL);
  }

  /** Again until the device is unlocked, which the app needs, and everything is back. */
  private static void back() {
    if (waiting) return;
    boolean again = true;
    try {
      if (HookEnv.systemContext().getSystemService(UserManager.class).isUserUnlocked()) {
        Bundle result = used() ? UpdateHooks.ask("back", null) : Bundle.EMPTY;
        boolean failed = result.getString("error") != null;
        if (failed) tries -= 20; // Three times at most.
        again = (result.getBoolean("wait") || failed) && --tries > 0;
        if (!again) HookEnv.info("Restart guard done");
      }
    } catch (Throwable t) {
      HookEnv.error("restart guard", t);
      again = --tries > 0;
    }
    if (again) UpdateHooks.WORKER.schedule(RestartHooks::back, EVERY_S, TimeUnit.SECONDS);
  }
}
