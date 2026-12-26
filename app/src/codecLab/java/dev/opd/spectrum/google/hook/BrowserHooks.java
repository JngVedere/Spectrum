// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import dev.opd.spectrum.google.BrowserLinks;
import dev.opd.spectrum.google.PlayLinks;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** {@code system_server}: browser and store preferences share the unresolved launch request. */
final class BrowserHooks {
  private BrowserHooks() {}

  static final String KEY = "persist.spectrum.browser";

  static void install(ClassLoader cl) throws Exception {
    Class<?> starter = cl.loadClass("com.android.server.wm.ActivityStarter");
    Class<?> type = cl.loadClass("com.android.server.wm.ActivityStarter$Request");
    Field request = field(starter, "mRequest"), intent = field(type, "intent");
    Field caller = field(type, "callingPackage"), resolved = field(type, "activityInfo");
    Field user = HookEnv.field(type, "userId");
    Method browser = PackageManager.class.getMethod("getDefaultBrowserPackageNameAsUser", int.class);
    // Every launch passes here, from apps and notifications alike, before the target is looked up.
    HookEnv.hook(
        starter.getDeclaredMethod("execute"),
        chain -> {
          Object launch = request.get(chain.getThisObject());
          Intent old = (Intent) intent.get(launch);
          if (old == null || old.getData() == null || resolved.get(launch) != null) return chain.proceed();
          String source = (String) caller.get(launch);
          if (user != null && user.getInt(launch) != 0) return chain.proceed(); // Another user has its own browser.
          if (user != null && Intent.ACTION_VIEW.equals(old.getAction())
              && old.getComponent() == null && old.getPackage() == null && old.getSelector() == null
              && old.getType() == null && old.getClipData() == null
              && "1".equals(HookEnv.property("persist.spectrum.market"))
              && PlayLinks.accepts(source, old.getDataString())) {
            Intent play = new Intent(old).setPackage(PlayLinks.PLAY);
            if (HookEnv.canOpen(HookEnv.systemContext(), play)) intent.set(launch, play);
          } else if ("1".equals(HookEnv.property(KEY)) && !BrowserLinks.OPPO.equals(source)) {
            String target = old.getComponent() != null ? old.getComponent().getPackageName() : old.getPackage();
            String link = BrowserLinks.find(target, old.getDataString());
            String app = link == null || HookEnv.application() == null ? null
                : (String) browser.invoke(HookEnv.application().getPackageManager(), 0);
            if (app != null && !app.equals(BrowserLinks.OPPO)) {
              Intent web = new Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
              if (HookEnv.canOpen(HookEnv.systemContext(), web)) intent.set(launch, web);
            }
          }
          return chain.proceed();
        });
    HookEnv.info("Browser links ready");
    if (user != null) HookEnv.info("Play links ready");
  }

  private static Field field(Class<?> type, String name) throws Exception {
    Field field = type.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}
