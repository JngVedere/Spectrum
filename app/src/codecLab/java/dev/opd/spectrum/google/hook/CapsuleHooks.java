// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.app.Notification;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.StatusBarNotification;
import dev.opd.spectrum.BarOptions;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

/** ColorOS's capsules in the status bar (Fluid Cloud): which notifications get one, and for how long. */
final class CapsuleHooks {
  private CapsuleHooks() {}

  private static final String ALERT = "com.oplus.systemui.statusbar.notification.livealert.data.repository.";
  /** ColorOS's flag for a capsule in the status bar only: the notification itself stays in the shade and on the lock screen. */
  private static final int STATUS_BAR = 1;
  /** The notifications whose time is over, by key, with the time of the post that was shown. */
  private static final Map<String, Long> over = new LinkedHashMap<>() {
    @Override protected boolean removeEldestEntry(Map.Entry<String, Long> oldest) {
      return size() > 200;
    }
  };

  static void install(ClassLoader cl) throws Exception {
    StatusBarHooks.part("app capsules", () -> apps(cl));
    HookEnv.info("Capsules ready");
  }

  private static void apps(ClassLoader cl) throws Exception {
    Class<?> filter = cl.loadClass(ALERT + "OplusLiveAlertFilterByPlugin"), store = cl.loadClass(ALERT + "OplusLiveAlertNotificationsRepository");
    HookEnv.hook(StatusBarHooks.method(filter, "filterEntry"), chain -> {
      Object stock = chain.proceed();
      // ColorOS asks again after other changes, also about the ones it chose itself.
      if (timeIsUp(sbn(chain.getArg(0)))) return 0;
      return (int) stock == 0 && wanted(chain.getArg(0)) ? STATUS_BAR : stock;
    });
    Method remove = StatusBarHooks.method(store, "access$removeLiveAlert");
    Handler main = new Handler(Looper.getMainLooper());
    HookEnv.hook(StatusBarHooks.method(store, "addLiveAlert"), chain -> {
      Object result = chain.proceed();
      later(main, remove, chain.getThisObject(), chain.getArg(0));
      return result;
    });
    HookEnv.hook(StatusBarHooks.method(store, "access$updateLiveAlert"), chain -> {
      Object result = chain.proceed();
      later(main, remove, chain.getArg(0), chain.getArg(1));
      return result;
    });
  }

  private static StatusBarNotification sbn(Object entry) throws ReflectiveOperationException {
    return (StatusBarNotification) StatusBarHooks.method(entry.getClass(), "getSbn").invoke(entry);
  }

  private static boolean timeIsUp(StatusBarNotification sbn) {
    Long shown = over.get(sbn.getKey());
    return shown != null && shown == sbn.getPostTime();
  }

  /** Whether the user chose a capsule for this app's notification. */
  private static boolean wanted(Object entry) throws ReflectiveOperationException {
    StatusBarNotification sbn = sbn(entry);
    String rule = HookEnv.property(BarOptions.APPS + sbn.getPackageName());
    if (rule.isEmpty() || timeIsUp(sbn)) return false;
    Notification post = sbn.getNotification();
    Bundle extras = post.extras;
    String template = extras.getString(Notification.EXTRA_TEMPLATE, "");
    if ((post.flags & Notification.FLAG_GROUP_SUMMARY) != 0 || template.endsWith("MediaStyle")) return false;
    boolean progress = extras.getInt(Notification.EXTRA_PROGRESS_MAX) > 0 || extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)
        || template.endsWith("ProgressStyle");
    // Silent ones, like "running in the background", would never leave the bar.
    int importance = (int) StatusBarHooks.method(entry.getClass(), "getImportance").invoke(entry);
    return progress || rule.equals("1") && importance >= 3;
  }

  /** Takes the capsule away after the chosen time, if it is Spectrum's and nothing new arrived. */
  private static void later(Handler main, Method remove, Object store, Object entry) throws ReflectiveOperationException {
    int seconds = StatusBarHooks.value("capsule.time");
    if (seconds == 0 || !wanted(entry)) return;
    StatusBarNotification shown = sbn(entry);
    main.postDelayed(() -> StatusBarHooks.part("capsule time", () -> {
      StatusBarNotification now = sbn(entry);
      if (now.getPostTime() != shown.getPostTime() || !wanted(entry)) return;
      over.put(now.getKey(), now.getPostTime());
      remove.invoke(null, store, entry);
    }), seconds * 1000L);
  }
}
