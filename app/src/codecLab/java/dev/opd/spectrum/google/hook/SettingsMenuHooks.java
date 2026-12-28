// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;

/**
 * Settings: menus the China edition contains but hides, each behind the same check for the global edition. The check is
 * only answered differently while these menus ask it, so region, update and permission pages stay those of the device.
 */
final class SettingsMenuHooks {
  private SettingsMenuHooks() {}

  static final String KEY = "persist.spectrum.exmenu", NOTICES = "com.oplus.notificationmanager";
  private static final ThreadLocal<Boolean> ASKING = new ThreadLocal<>();

  static void install(ClassLoader cl) throws ReflectiveOperationException {
    Method global = cl.loadClass("com.oplus.settings.utils.CustomizeFeatureUtils").getDeclaredMethod("isExpVersion");
    HookEnv.hook(global, chain -> ASKING.get() != null ? Boolean.TRUE : chain.proceed());
    String status = "getAvailabilityStatus";
    show(cl.loadClass("com.oplus.settings.feature.appmanager.details.controller.OplusAppInstallerInfoPreferenceController").getDeclaredMethod(status));
    show(cl.loadClass("com.oplus.settings.feature.language.applocale.ManageAppLocalePreferenceController").getDeclaredMethod(status));
    Class<?> language = cl.loadClass("com.android.settings.applications.appinfo.AppLocalePreferenceController");
    show(language.getDeclaredConstructor(Context.class, String.class)); // Lists the apps it may offer.
    show(language.getDeclaredMethod(status));
    HookEnv.info("Settings menus ready");
  }

  /** The switch for silent notifications in the status bar. The page sets it up as on a global ROM and only hides it at the end. */
  static void installNotices(ClassLoader cl) throws ReflectiveOperationException {
    Method create = cl.loadClass(NOTICES + ".fragments.main.MoreSettingFragment").getDeclaredMethod("onCreateView", LayoutInflater.class, ViewGroup.class, Bundle.class);
    Method find = cl.loadClass("androidx.preference.PreferenceFragmentCompat").getMethod("findPreference", CharSequence.class);
    Method visible = cl.loadClass("androidx.preference.Preference").getMethod("setVisible", boolean.class);
    HookEnv.hook(create, chain -> {
      Object page = chain.proceed();
      if ("1".equals(HookEnv.property(KEY))) {
        Object row = find.invoke(chain.getThisObject(), "hide_silence_notification_icon_enable");
        if (row != null) visible.invoke(row, true);
      }
      return page;
    });
    HookEnv.info("Settings notices ready");
  }

  private static void show(Executable asks) {
    HookEnv.hook(asks, chain -> {
      if (!"1".equals(HookEnv.property(KEY))) return chain.proceed();
      ASKING.set(true);
      try {
        return chain.proceed();
      } finally {
        ASKING.remove();
      }
    });
    HookEnv.deoptimize(asks); // The check is short enough to be compiled into its callers.
  }
}
