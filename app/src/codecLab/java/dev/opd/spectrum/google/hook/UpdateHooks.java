// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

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

  private static final ScheduledExecutorService WORKER = Executors.newSingleThreadScheduledExecutor();
  private static int left = TRIES; // WORKER only. Stops asking when there is no root, or once it is done.

  static void install(ClassLoader cl) throws ReflectiveOperationException {
    // Before the shutdown starts: ColorOS's kernel watches how long that takes.
    HookEnv.hook(
        cl.loadClass("com.android.server.power.PowerManagerService$BinderService")
            .getDeclaredMethod("reboot", boolean.class, String.class, boolean.class),
        chain -> {
          if (fromUpdater(Binder.getCallingUid())) {
            toast("시스템 업데이트 전에 Spectrum 기능을 일시 정지합니다. 끝나면 다시 시작합니다.");
            try {
              WORKER.submit(UpdateHooks::pause).get(LIMIT_S, TimeUnit.SECONDS);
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
    if (HookEnv.property(STAGED).isEmpty()) left = TRIES;
    else if (left > 0) left = pause() ? 0 : left - 1;
  }

  /** Must not throw: that would end the watch. */
  private static boolean pause() {
    PowerManager.WakeLock awake = null;
    try {
      Context context = HookEnv.systemContext();
      awake = context.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "spectrum:update");
      awake.acquire(LIMIT_S * 1000L);
      // Unstable: a stable one would take this process down with the app.
      try (ContentProviderClient app = context.getContentResolver().acquireUnstableContentProviderClient("dev.opd.spectrum.settings")) {
        Bundle result = app == null ? null : app.call("pause", null, null);
        String error = result == null ? "no answer" : result.getString("error");
        if (error != null) {
          HookEnv.info("update pause failed: " + error);
          return false;
        }
        int count = result.getInt("count");
        HookEnv.info("paused for a system update: " + count);
        if (count > 0) toast("시스템 업데이트에 대비해 Spectrum 기능을 모두 일시 정지했습니다.");
        return true;
      }
    } catch (Throwable t) {
      HookEnv.error("update pause failed", t);
      return false;
    } finally {
      if (awake != null && awake.isHeld()) awake.release();
    }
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

  private static void toast(String text) {
    new Handler(Looper.getMainLooper()).post(() -> {
      try {
        Toast.makeText(HookEnv.systemContext(), text, Toast.LENGTH_LONG).show();
      } catch (Throwable t) { // Thrown here it would restart Android.
        HookEnv.error("toast failed", t);
      }
    });
  }
}
