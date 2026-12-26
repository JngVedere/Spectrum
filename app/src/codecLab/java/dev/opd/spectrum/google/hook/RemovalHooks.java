// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import static dev.opd.spectrum.Lang.tr;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.VersionedPackage;
import android.os.Handler;
import android.os.Looper;
import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * system_server: uninstalling Spectrum first returns everything it changed to stock, because the app can't do that once it
 * is gone. Only the last step of an uninstall waits, after Android allowed it; an update or a reinstall never gets there.
 */
final class RemovalHooks {
  private RemovalHooks() {}

  private static final String PKG = "dev.opd.spectrum";
  private static final int LIMIT_S = 60; // Uninstalled then either way.
  private static boolean ready; // The package manager's thread only.

  static void install(ClassLoader cl) throws ReflectiveOperationException {
    Method delete = null;
    for (Method method : cl.loadClass("com.android.server.pm.DeletePackageHelper").getDeclaredMethods()) {
      Class<?>[] types = method.getParameterTypes();
      // (package, caller, instant, every user, version, user, flags, users, name, observer, versioned package)
      if (method.getName().startsWith("lambda$deletePackageVersionedInternal$") && types.length == 11 && types[0] == String.class
          && types[3] == boolean.class && types[5] == int.class && types[10] == VersionedPackage.class) delete = method;
    }
    if (delete == null) throw new NoSuchMethodException("last step of an uninstall");
    delete.setAccessible(true);
    Method last = delete;
    HookEnv.hook(
        last,
        chain -> {
          boolean owner = (boolean) chain.getArg(3) || (int) chain.getArg(5) == 0;
          if (ready || !owner || !PKG.equals(chain.getArg(0))) return chain.proceed();
          Handler packages = new Handler(Looper.myLooper());
          Object self = chain.getThisObject();
          Object[] args = chain.getArgs().toArray();
          String late = tr("시간 안에 모두 끄지 못했습니다.");
          UpdateHooks.toast(tr("Spectrum이 바꾼 설정을 모두 되돌린 뒤 삭제합니다. 1분까지 걸릴 수 있습니다."));
          CompletableFuture.supplyAsync(RemovalHooks::stock, UpdateHooks.WORKER)
              .completeOnTimeout(late, LIMIT_S, TimeUnit.SECONDS)
              .whenComplete((left, failed) -> packages.post(() -> remove(last, self, args, failed == null ? left : late)));
          return null;
        });
    HookEnv.info("Uninstall guard ready");
  }

  /** What is still on, or null. */
  private static String stock() {
    try { // ColorOS's home screen disables an app right before it uninstalls it, and then nothing in it can run.
      HookEnv.systemContext().getPackageManager().setApplicationEnabledSetting(
          PKG, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP);
    } catch (Throwable t) {
      HookEnv.error("could not enable the app", t);
    }
    return UpdateHooks.failure(null) == null ? null : UpdateHooks.failure(null);
  }

  /** Must not throw: that would restart Android. */
  @SuppressLint("NotificationPermission") // Android posts it, not the app.
  private static void remove(Method last, Object self, Object[] args, String left) {
    // Read now: the texts are in the APK.
    String title = tr("Spectrum을 삭제했습니다"), text = left == null
        ? tr("바꾼 설정을 모두 되돌렸습니다. 소프트 재부팅하면 실행 중인 앱에서도 빠집니다.")
        : tr("되돌리지 못한 항목이 있습니다. 소프트 재부팅한 뒤 확인하세요.\n%s", left);
    try {
      ready = true;
      last.invoke(self, args);
    } catch (Throwable t) {
      HookEnv.error("uninstall failed", t);
    } finally {
      ready = false;
    }
    HookEnv.info("uninstall went on: " + (left == null ? "everything off" : left));
    try {
      Context context = HookEnv.systemContext();
      try {
        context.getPackageManager().getPackageInfo(PKG, 0);
        return; // Android kept it.
      } catch (PackageManager.NameNotFoundException gone) {
      }
      NotificationManager manager = context.getSystemService(NotificationManager.class);
      manager.createNotificationChannel(new NotificationChannel(PKG, "Spectrum", NotificationManager.IMPORTANCE_HIGH));
      manager.notify(PKG, 0, new Notification.Builder(context, PKG).setSmallIcon(android.R.drawable.stat_sys_warning)
          .setContentTitle(title).setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).setAutoCancel(true).build());
    } catch (Throwable t) {
      HookEnv.error("uninstall notification failed", t);
    }
  }
}
