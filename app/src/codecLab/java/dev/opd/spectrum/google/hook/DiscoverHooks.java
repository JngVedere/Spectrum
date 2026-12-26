// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.net.Uri;
import android.os.Process;
import android.os.UserHandle;
import android.provider.Settings;
import dev.opd.spectrum.LeftPage;
import java.lang.reflect.Method;

/** ColorOS 17.5.5: use the launcher's own Google overlay and swipe callbacks, not a new activity. */
final class DiscoverHooks {
  private DiscoverHooks() {}

  private static final String CLIENT = "com.google.android.libraries.gsa.launcherclient.";
  private static volatile boolean google;
  /** The page's owner this process started with. It can only change with a new process. */
  static volatile String started = "stock";

  static void install(ClassLoader cl) throws Exception {
    if (!Process.myUserHandle().equals(UserHandle.getUserHandleForUid(0))) return;
    Method init = cl.loadClass("com.android.common.OplusMainProcessInitializer").getDeclaredMethod("init", Context.class);
    HookEnv.hook(init, chain -> {
      try {
        configure(cl, (Context) chain.getArg(0));
      } catch (Exception | LinkageError failure) {
        HookEnv.error("Left page unavailable", failure);
        HookEnv.info("Left page stock");
      }
      return chain.proceed();
    });
  }

  static String choice(Context context) {
    return LeftPage.choice(Settings.Secure.getString(context.getContentResolver(), LeftPage.CHOICE), HookEnv.property(LeftPage.OLD));
  }

  /** What the launcher binds to for Google's page, or null if that can't work now. */
  static Intent overlay(Context context) {
    Intent overlay = new Intent("com.android.launcher3.WINDOW_OVERLAY",
        Uri.parse("app://com.android.launcher:" + Process.myUid() + "?v=7&cv=9"))
        .setPackage(ContextualSearchHooks.GSA);
    var result = context.getPackageManager().resolveService(overlay, 0);
    var service = result == null ? null : result.serviceInfo;
    return service == null || !ContextualSearchHooks.GSA.equals(service.packageName)
        || !service.exported || !service.enabled || service.permission != null
        || !service.applicationInfo.enabled || (service.applicationInfo.flags & ApplicationInfo.FLAG_SUSPENDED) != 0 ? null : overlay;
  }

  private static void configure(ClassLoader cl, Context context) throws Exception {
    if (context.getPackageManager().getPackageInfo("com.android.launcher", 0).getLongVersionCode() != 170050005L) {
      HookEnv.info("Left page stock");
      return;
    }
    try {
      LeftPageSettingsHooks.install(cl);
    } catch (Throwable t) {
      HookEnv.error("Left page setting hooks failed", t); // The page itself still works.
    }
    String choice = choice(context);
    if (choice.equals("none")) { // An older version hid the page with a hook. ColorOS's switch does the same.
      var resolver = context.getContentResolver();
      if (Settings.Secure.putInt(resolver, LeftPage.SWITCH, 1)) Settings.Secure.putString(resolver, LeftPage.CHOICE, "stock");
      return;
    }
    started = choice;
    if (!choice.equals("google")) return;
    Class<?> client = cl.loadClass(CLIENT + "LauncherClient");
    Method enabled = client.getDeclaredMethod("isAssistScreenSwitchEnabled", Context.class, boolean.class);
    Intent overlay = overlay(context);
    if (overlay == null) {
      HookEnv.info("Left page stock");
      return;
    }

    Class<?> features = cl.loadClass("up3"), connection = cl.loadClass(CLIENT + "OverlayService");
    Method connected = connection.getDeclaredMethod("isConnected");
    Method reload = client.getDeclaredMethod("loadApiVersion", Context.class);
    connected.setAccessible(true);
    reload.setAccessible(true);
    // The stock 10 s timeout retries the bind. Switch both sides of the protocol before that retry.
    HookEnv.hook(connection.getDeclaredMethod("lambda$new$0"), chain -> {
      if (google && !(boolean) connected.invoke(chain.getThisObject())) {
        google = false;
        HookEnv.info("Left page stock");
        reload.invoke(null, context);
      }
      return chain.proceed();
    });
    HookEnv.hook(client.getDeclaredMethod("setServiceState", int.class), chain -> {
      if (google && ((int) chain.getArg(0) & 1) != 0) HookEnv.info("Left page attached");
      return chain.proceed();
    });
    // ColorOS sends a velocity on release, but GoogleOverlay.endScrollWithVelocity is a no-op.
    Method endScroll = client.getDeclaredMethod("endScroll");
    HookEnv.hook(client.getDeclaredMethod("endScrollWithVelocity", float.class), chain ->
        google ? endScroll.invoke(chain.getThisObject()) : chain.proceed());
    // Keep ColorOS's master switch, child mode and gesture checks. Never write assistant_screen_type.
    HookEnv.hook(enabled, chain -> google ? chain.proceed(new Object[] {chain.getArg(0), false}) : chain.proceed());
    HookEnv.hook(features.getDeclaredMethod("K"), chain -> google ? true : chain.proceed());
    HookEnv.hook(cl.loadClass("y18").getDeclaredMethod("s"), chain -> google ? true : chain.proceed());
    HookEnv.hook(cl.loadClass("p18").getDeclaredMethod("a"), chain -> google ? ContextualSearchHooks.GSA : chain.proceed());
    HookEnv.hook(client.getDeclaredMethod("getIntent", Context.class), chain -> google ? new Intent(overlay) : chain.proceed());
    // Do not redirect anything if only a subset of the hooks installed.
    google = true;
    HookEnv.info("Left page google");
  }
}
