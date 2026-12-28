// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import static dev.opd.spectrum.Lang.tr;

import android.content.ContentProviderClient;
import android.content.Context;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.widget.Toast;
import java.util.List;
import java.util.concurrent.*;

/**
 * system_server: a system update pauses all of Spectrum before the new system starts. ColorOS installs to the other
 * slot in the background, by hand or at night, and from then on any restart starts it, so this happens once the
 * installation is done. The updater's own restart waits for it. Nothing here touches the update itself.
 */
final class UpdateHooks {
  private UpdateHooks() {}

  /** update_engine sets it when it switches the next start to the updated slot and clears it when the update is dropped. */
  private static final String STAGED = "ota.other.vbmeta_digest";
  private static final String UPDATER = "com.oplus.ota";
  private static final int EVERY_S = 30, LIMIT_S = 120, TRIES = 10;

  static final ScheduledExecutorService WORKER = Executors.newSingleThreadScheduledExecutor();
  // WORKER only.
  private static int left = TRIES; // Stops when it is done, or when something can't be switched off.
  private static int changed;

  static void install(ClassLoader cl) throws ReflectiveOperationException {
    // Before the shutdown starts: ColorOS's kernel watches how long that takes.
    HookEnv.hook(
        cl.loadClass("com.android.server.power.PowerManagerService$BinderService")
            .getDeclaredMethod("reboot", boolean.class, String.class, boolean.class),
        chain -> {
          if (fromUpdater(Binder.getCallingUid())) {
            toast(tr("시스템 업데이트 전에 Spectrum 기능을 일시 정지합니다. 끝나면 다시 시작합니다."));
            try {
              WORKER.submit(() -> pause(null) || pause(null)).get(LIMIT_S, TimeUnit.SECONDS);
            } catch (Exception late) { // The update goes on either way.
              HookEnv.error("restarting for the update before the pause was done", late);
            }
          }
          return chain.proceed();
        });
    WORKER.scheduleWithFixedDelay(UpdateHooks::watch, 60, EVERY_S, TimeUnit.SECONDS);
    HookEnv.info("System update guard ready");
  }

  private static void watch() {
    String update = HookEnv.property(STAGED);
    if (update.isEmpty()) {
      left = TRIES;
      changed = 0;
      return;
    }
    if (left == 0) return;
    boolean done = pause(update);
    left = done ? 0 : left - 1;
    if (done && changed > 0) toast(tr("시스템 업데이트에 대비해 Spectrum 기능을 모두 일시 정지했습니다."));
    else if (left == 0 && !done) toast(tr("시스템 업데이트 전에 끄지 못한 기능이 있습니다. 재시작하기 전에 Spectrum에서 확인하세요."));
  }

  private static boolean pause(String update) {
    return failure(update) == null;
  }

  /** Null once everything is off. On WORKER only. Must not throw: that would end the watch. */
  static String failure(String update) {
    Bundle result = ask("pause", update);
    changed += result.getInt("count");
    if (result.getString("error") == null) HookEnv.info("paused everything: " + result.getInt("count"));
    return result.getString("error");
  }

  /** The app's answer, with "error" if something went wrong. On WORKER only. Doesn't throw. */
  static Bundle ask(String method, String arg) {
    PowerManager.WakeLock awake = null;
    Bundle result = null;
    String error = "no answer";
    try {
      Context context = HookEnv.systemContext();
      awake = context.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "spectrum:" + method);
      awake.acquire(LIMIT_S * 1000L);
      // Unstable: a stable one would take this process down with the app.
      try (ContentProviderClient app = context.getContentResolver().acquireUnstableContentProviderClient("dev.opd.spectrum.settings")) {
        result = app == null ? null : app.call(method, arg, null);
        if (result != null) error = result.getString("error");
      }
    } catch (Throwable t) {
      HookEnv.error(method + " failed", t);
      error = t.toString();
    } finally {
      if (awake != null && awake.isHeld()) awake.release();
    }
    if (result == null) result = new Bundle();
    if (error != null) HookEnv.info(method + " failed: " + error);
    result.putString("error", error);
    return result;
  }

  private static boolean fromUpdater(int uid) {
    long caller = Binder.clearCallingIdentity();
    try {
      String[] names = HookEnv.systemContext().getPackageManager().getPackagesForUid(uid);
      return names != null && List.of(names).contains(UPDATER);
    } finally {
      Binder.restoreCallingIdentity(caller);
    }
  }

  static void toast(String text) {
    new Handler(Looper.getMainLooper()).post(() -> {
      try {
        Toast.makeText(HookEnv.systemContext(), text, Toast.LENGTH_LONG).show();
      } catch (Throwable t) { // Thrown here it would restart Android.
        HookEnv.error("toast failed", t);
      }
    });
  }
}
