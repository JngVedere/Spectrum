// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.content.Context;
import android.content.Intent;
import android.os.Binder;
import android.os.Process;
import android.os.UserHandle;
import dev.opd.spectrum.google.GoogleSettings;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * system_server: tells apps this isn't a China device when they ask for "cn.google.services", the flag Google apps go
 * by. The device's name, build and list of features stay as they are, because Play Integrity and Widevine rely on them.
 */
final class GlobalHooks {
  private GlobalHooks() {}

  private static final Map<Integer, Boolean> hidden = new ConcurrentHashMap<>();

  /** Keep the stock launch intent and tablet embedding rules; only change the home row's status. */
  static void installSettings(ClassLoader cl) throws ReflectiveOperationException {
    if (!Process.myUserHandle().equals(UserHandle.getUserHandleForUid(0))) return;
    Class<?> controller = cl.loadClass("com.oplus.settings.feature.homepage.controller.GooglePreferenceController");
    Method target = controller.getDeclaredMethod("getTargetIntent");
    target.setAccessible(true);
    HookEnv.hook(controller.getDeclaredMethod("getAvailabilityStatus"), chain -> {
      int status = (int) chain.proceed();
      if (status != 3 || HookEnv.setting(GoogleSettings.HOMEPAGE) != 1) return status;
      Intent intent = (Intent) target.invoke(chain.getThisObject());
      return intent != null && GoogleSettings.GMS.equals(intent.getPackage())
          && HookEnv.canOpen(HookEnv.application(), intent) ? 0 : status;
    });
  }

  /** Settings search lists the row only outside China. Adds what OPPO's own code would, while the row is shown. */
  static void installSettingsSearch(ClassLoader cl) throws ReflectiveOperationException {
    if (!Process.myUserHandle().equals(UserHandle.getUserHandleForUid(0))) return;
    Class<?> raw = cl.loadClass("com.android.settingslib.search.SearchIndexableRaw");
    Map<String, Field> fields = new HashMap<>();
    for (String name : List.of("key", "title", "screenTitle", "iconResId", "intentAction", "intentTargetPackage")) {
      Field field = HookEnv.field(raw, name);
      if (field == null) throw new NoSuchFieldException("SearchIndexableRaw." + name);
      fields.put(name, field);
    }
    String action = "com.android.settings.action.EXTRA_SETTINGS";
    HookEnv.hook(cl.loadClass("com.oplus.settings.feature.homepage.OplusTopLevelSettings$3")
        .getDeclaredMethod("getRawDataToIndex", Context.class, boolean.class), chain -> {
      List<?> stock = (List<?>) chain.proceed();
      Context context = (Context) chain.getArg(0);
      if (HookEnv.setting(GoogleSettings.HOMEPAGE) != 1
          || !HookEnv.canOpen(context, new Intent(action).setPackage(GoogleSettings.GMS))) return stock;
      var res = context.getResources();
      int title = res.getIdentifier("google_services", "string", "com.android.settings");
      if (title == 0) return stock;
      Object row = raw.getConstructor(Context.class).newInstance(context);
      fields.get("key").set(row, "google_settings_exp");
      fields.get("title").set(row, res.getString(title));
      fields.get("screenTitle").set(row, res.getString(title));
      fields.get("iconResId").setInt(row, res.getIdentifier("settings_google_settings_exp_ic", "drawable", "com.android.settings"));
      fields.get("intentAction").set(row, action);
      fields.get("intentTargetPackage").set(row, GoogleSettings.GMS);
      List<Object> rows = new ArrayList<>(stock);
      rows.add(row);
      return rows;
    });
    HookEnv.info("Google services search ready");
  }

  static final String PHOTOS = "com.coloros.gallery3d";

  /** The photo app's share page has a Quick Share button that it only shows outside China; the button hides itself without Quick Share. */
  static void installPhotos(ClassLoader cl) throws ReflectiveOperationException {
    // shortcut: obfuscated name from photo app 17.24.84, look up the caller of "nearby_sharing_component" again after an update.
    Method shown = cl.loadClass("com.oplus.aiunit.vision.ja70").getDeclaredMethod("a", Context.class);
    if (!HookEnv.returnsBoolean(shown)) throw new NoSuchMethodException("Quick Share button check");
    HookEnv.hook(shown, chain -> HookEnv.on(GoogleSettings.GLOBAL) ? Boolean.TRUE : chain.proceed());
    HookEnv.info("Quick Share button ready in photos");
  }

  static void install(ClassLoader cl) throws Exception {
    int count = 0;
    for (Method m : HookEnv.methods(cl.loadClass("com.android.server.pm.PackageManagerService"), "hasSystemFeature")) {
      if (!HookEnv.returnsBoolean(m) || m.getParameterCount() < 1 || m.getParameterTypes()[0] != String.class) continue;
      count++;
      HookEnv.hook(
          m,
          chain ->
              GoogleSettings.CHINA_FLAG.equals(chain.getArg(0)) && HookEnv.on(GoogleSettings.GLOBAL) && hides(Binder.getCallingUid())
                  ? Boolean.FALSE
                  : chain.proceed());
    }
    if (count == 0) throw new NoSuchMethodException("PackageManagerService.hasSystemFeature");
    askSystem(cl);
  }

  /**
   * ColorOS puts this flag, among others, in memory every app reads by itself, so the hook above is never asked. This is
   * OPPO's own way of switching that memory off; apps then ask once per feature and remember the answer themselves.
   */
  private static void askSystem(ClassLoader cl) throws ReflectiveOperationException {
    Class<?> cache = cl.loadClass("android.content.pm.OplusFeaturesCache");
    Method enable = cache.getMethod("enableState", boolean.class, boolean.class);
    Method has = cache.getMethod("hasInstance", boolean.class);
    if ((boolean) has.invoke(null, true)) {
      enable.invoke(null, true, false);
      HookEnv.info("shared features off");
      return;
    }
    Class<?> ams = cl.loadClass("com.android.server.am.ActivityManagerServiceExtImpl");
    for (Method m : HookEnv.methods(ams, "setSystemInstance"))
      HookEnv.hook(m, chain -> {
        Object result = chain.proceed();
        if ((boolean) has.invoke(null, true)) enable.invoke(null, true, false);
        HookEnv.info("shared features off");
        return result;
      });
  }

  private static boolean hides(int uid) {
    if (uid < Process.FIRST_APPLICATION_UID) return false;
    Boolean known = hidden.get(uid);
    if (known != null) return known;
    long id = Binder.clearCallingIdentity();
    try {
      Context c = HookEnv.systemContext();
      String name = c == null ? null : c.getPackageManager().getNameForUid(uid);
      if (name == null) return false;
      boolean hide = !GoogleSettings.isOppo(name);
      hidden.put(uid, hide);
      if (hide) HookEnv.info("China flag hidden from " + name);
      return hide;
    } finally {
      Binder.restoreCallingIdentity(id);
    }
  }
}
