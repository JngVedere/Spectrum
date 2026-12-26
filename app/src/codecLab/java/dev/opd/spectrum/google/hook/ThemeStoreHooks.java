// SPDX-License-Identifier: GPL-3.0-only
// Adapted from Ember 1.4.1 (GPL-3.0-only).
package dev.opd.spectrum.google.hook;

import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import dev.opd.spectrum.google.ThemeDex.MethodRef;
import dev.opd.spectrum.google.ThemeTargets;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Theme Store: China-only checks, the English store, unsigned local themes, 5-minute trial revert and updates. All off by default. */
final class ThemeStoreHooks {
  private ThemeStoreHooks() {}

  static final String STORE = "com.heytap.themestore";
  /** PackageManager.INSTALL_FAILED_ABORTED */
  private static final int ABORTED = -115;

  private static boolean on(String group) {
    return "1".equals(HookEnv.property("persist.spectrum.theme." + group));
  }

  /** OPPO's store servers outside China answer in English, and the app picks the server by country. */
  private static boolean abroad() {
    return on(ThemeTargets.ENGLISH);
  }

  /** Set while the store builds request headers, its tabs, a category page or the gaps of a two-column list. */
  private static final ThreadLocal<Boolean> AS_PHONE = new ThreadLocal<>();

  private static final XposedInterface.Hooker ASK_AS_PHONE = chain -> {
    if (!abroad()) return chain.proceed();
    AS_PHONE.set(true);
    try {
      return chain.proceed();
    } finally {
      AS_PHONE.remove();
    }
  };

  /** The store works out its screen density here; done as a phone, everything stays drawn for a 360dp screen. */
  private static final XposedInterface.Hooker ASK_AS_TABLET = chain -> {
    if (AS_PHONE.get() == null) return chain.proceed();
    AS_PHONE.remove();
    try {
      return chain.proceed();
    } finally {
      AS_PHONE.set(true);
    }
  };

  /** The servers outside China have empty pages for tablets, so the store asks for the phone ones. Its layout stays. */
  private static void phonePages(ClassLoader cl) throws Exception {
    for (String context : new String[] {"ThemeApp", "activities.BaseAllActivity", "activities.BaseAppCompatPreferenceActivity"})
      HookEnv.hook(cl.loadClass("com.nearme.themespace." + context).getDeclaredMethod("getResources"), ASK_AS_TABLET);
    Class<?> screen = cl.loadClass("com.nearme.themespace.responsiveui.ResponsiveUiManager");
    HookEnv.hook(screen.getMethod("isBigScreen"), chain -> AS_PHONE.get() != null ? (Object) false : chain.proceed());
    HookEnv.hook(screen.getMethod("getDeviceType"), chain -> AS_PHONE.get() != null ? (Object) 0 : chain.proceed());
    Class<?> tabs = cl.loadClass("com.nearme.themespace.tabhost.TabModule");
    HookEnv.hook(tabs.getMethod("makeDefaults"), ASK_AS_PHONE);
    // The server's own tab list has the empty pages; without a valid one the store uses its built-in tabs.
    HookEnv.hook(tabs.getDeclaredMethod("checkCacheValid", ArrayList.class),
        chain -> abroad() ? (Object) false : chain.proceed());
  }

  static void install(ClassLoader cl, String apk) throws Exception {
    Set<String> groups = new HashSet<>();
    for (String group : new String[] {ThemeTargets.REGION, ThemeTargets.LOCAL, ThemeTargets.TRIAL, ThemeTargets.UPDATE})
      if (on(group)) groups.add(group);
    if (abroad()) groups.addAll(Set.of(ThemeTargets.REGION, ThemeTargets.ENGLISH));
    if (groups.isEmpty()) return;
    List<String> missing = new ArrayList<>();
    ThemeTargets.scan(apk, groups).forEach((name, ref) -> {
      try {
        HookEnv.hook(LauncherDexScanner.resolveMethod(cl, ref.owner(), ref.name(), ref.params()), hooker(cl, name, ref));
      } catch (Throwable notFound) {
        missing.add(name);
      }
    });
    if (abroad()) {
      try {
        phonePages(cl);
      } catch (Throwable notFound) {
        missing.add("phonePages");
      }
    }
    // Spectrum's page reads this line.
    HookEnv.info("Theme Store ready:" + (missing.isEmpty() ? "" : " missing " + String.join(" ", missing)));
  }

  /**
   * Lists of columns: tablets get no space between the rows, phones 8dp. The store also sizes the cards for two
   * phone columns, so on a tablet they touch or, with three columns, cover each other.
   */
  private static XposedInterface.Hooker listGap(ClassLoader cl) throws Exception {
    Method columns = null;
    for (Method m : cl.loadClass("androidx.recyclerview.widget.StaggeredGridLayoutManager").getDeclaredMethods())
      if (Modifier.isPublic(m.getModifiers()) && m.getReturnType() == int.class && m.getParameterCount() == 0
          && !m.getName().equals("getOrientation")) {
        if (columns != null) throw new NoSuchMethodException("getSpanCount");
        columns = m;
      }
    if (columns == null) throw new NoSuchMethodException("getSpanCount");
    Method spanCount = columns;
    Method manager = cl.loadClass("androidx.recyclerview.widget.RecyclerView").getMethod("getLayoutManager");
    return chain -> {
      Object result = ASK_AS_PHONE.intercept(chain);
      Rect gap = (Rect) chain.getArg(0);
      ViewGroup list = (ViewGroup) chain.getArg(2);
      if (!abroad() || gap.left + gap.right == 0 || !(chain.getArg(1) instanceof ViewGroup item)) return result;
      Object layout = manager.invoke(list);
      if (!spanCount.getDeclaringClass().isInstance(layout)) return result;
      int width = list.getWidth() - list.getPaddingLeft() - list.getPaddingRight();
      fit(item, width / (Integer) spanCount.invoke(layout) - gap.left - gap.right);
      return result;
    };
  }

  /** Gives the pictures of a card the width of its column; runs just before the list measures the card. */
  private static void fit(ViewGroup card, int column) {
    for (int i = 0; column > 0 && i < card.getChildCount(); i++) {
      View child = card.getChildAt(i);
      ViewGroup.LayoutParams size = child.getLayoutParams();
      if (size.width > column / 2) {
        if (size.height > 0) size.height = Math.round((float) size.height * column / size.width);
        size.width = column;
      } else if (child instanceof ViewGroup group) {
        fit(group, column);
      }
    }
  }

  private static XposedInterface.Hooker hooker(ClassLoader cl, String name, MethodRef ref) throws Exception {
    return switch (name) {
      case "isChinaUser" -> chain -> abroad() ? (Object) false : on(ThemeTargets.REGION) ? true : chain.proceed();
      case "isNotChinaUser" -> chain -> abroad() ? (Object) true : on(ThemeTargets.REGION) ? false : chain.proceed();
      case "getCountry" -> chain -> abroad() ? "KR" : on(ThemeTargets.REGION) ? "CN" : chain.proceed();
      case "headers", "requestHeaders", "categoryPage" -> ASK_AS_PHONE;
      case "listGap" -> listGap(cl);
      case "check", "checkCore", "checkTheme" -> {
        int description = Arrays.asList(ref.params()).indexOf(ThemeTargets.DESCRIPTION);
        yield chain -> {
          Object code = chain.proceed();
          // -52: the theme has no signature, -54: its files don't match it. Other errors mean a broken file.
          boolean unsigned = Integer.valueOf(-52).equals(code) || Integer.valueOf(-54).equals(code);
          return unsigned && on(ThemeTargets.LOCAL) && chain.getArg(description) != null ? 0 : code;
        };
      }
      case "startTrial", "checkTrial" -> chain -> on(ThemeTargets.TRIAL) ? null : chain.proceed();
      case "expireReceiver" -> chain -> on(ThemeTargets.TRIAL)
          && chain.getArg(1) instanceof Intent intent
          && ThemeTargets.TRIAL_EXPIRE_ACTIONS.contains(intent.getAction()) ? null : chain.proceed();
      default -> {
        Object skipped = ref.ret().equals("Z") ? false : null;
        yield chain -> on(ThemeTargets.UPDATE) ? skipped : chain.proceed();
      }
    };
  }

  /** The Theme Store while its updates are blocked, and the search apps while hooks made for their versions are on. */
  private static boolean guarded(Object app) {
    if (STORE.equals(app)) return on(ThemeTargets.UPDATE);
    return (SearchHooks.STOCK.equals(app) || AiSearchHooks.APP.equals(app)) && "1".equals(HookEnv.property(SearchHooks.BOX));
  }

  /** system_server: only root and adb may install a guarded app. */
  @android.annotation.SuppressLint("SoonBlockedPrivateApi")
  static void installGuard(ClassLoader cl) {
    try {
      Class<?> service = cl.loadClass("com.android.server.pm.PackageInstallerService");
      Method create = service.getDeclaredMethod(
          "createSessionInternal", PackageInstaller.SessionParams.class, String.class, String.class, int.class, int.class);
      Field appPkg = PackageInstaller.SessionParams.class.getDeclaredField("appPackageName");
      create.setAccessible(true);
      appPkg.setAccessible(true);
      HookEnv.hookBlocking(create, chain -> {
        if (blockedSession(chain.getArg(0), chain.getArg(3), appPkg))
          throw new SecurityException("Blocked by Spectrum");
        return chain.proceed();
      });
    } catch (Throwable t) {
      HookEnv.error("update createSessionInternal guard failed", t);
    }
    try {
      Class<?> session = cl.loadClass("com.android.server.pm.PackageInstallerSession");
      Method name = session.getDeclaredMethod("getPackageName");
      Method installer = session.getDeclaredMethod("getInstallerUid");
      Field lite = session.getDeclaredField("mPackageLite");
      Constructor<?> failure =
          cl.loadClass("com.android.server.pm.PackageManagerException").getDeclaredConstructor(int.class, String.class);
      for (AccessibleObject o : new AccessibleObject[] {name, installer, lite, failure}) o.setAccessible(true);
      HookEnv.hookBlocking(
          session.getDeclaredMethod("createInstallingSession", CompletableFuture.class),
          chain -> {
            Object self = chain.getThisObject();
            Throwable refusal = refusal(self, name, installer, lite, failure);
            if (refusal != null) throw refusal;
            Object result = chain.proceed();
            // A session without a stated package only knows it once its APK was read.
            refusal = refusal(self, name, installer, lite, failure);
            if (refusal != null) throw refusal;
            return result;
          });
    } catch (Throwable t) {
      HookEnv.error("update createInstallingSession guard failed", t);
    }
  }

  private static boolean blockedUid(int uid) {
    if (uid < 0) return true;
    int app = uid % 100000;
    return app != 0 && app != 2000;
  }

  private static boolean blockedSession(Object params, Object uidObj, Field appPkg) {
    try {
      if (params == null) return false;
      int uid = uidObj instanceof Integer ? (Integer) uidObj : -1;
      if (!blockedUid(uid) || !guarded(appPkg.get(params))) return false;
      HookEnv.info("blocked an update session of " + appPkg.get(params) + " from uid " + uid);
      return true;
    } catch (Throwable t) {
      HookEnv.error("update session check failed", t);
      return false;
    }
  }

  /** The one exception the installer expects for a blocked session, or null. Any other would stop system_server. */
  private static Throwable refusal(Object session, Method name, Method installer, Field lite, Constructor<?> failure) {
    if (!blocked(session, name, installer, lite)) return null;
    try {
      return (Throwable) failure.newInstance(ABORTED, "Blocked by Spectrum");
    } catch (Throwable t) {
      HookEnv.error("update not blocked", t);
      return null;
    }
  }

  private static boolean blocked(Object session, Method name, Method installer, Field lite) {
    try {
      int uid = (Integer) installer.invoke(session);
      if (!blockedUid(uid)) return false;
      Object apk = lite.get(session);
      Object app = apk == null ? name.invoke(session) : apk.getClass().getMethod("getPackageName").invoke(apk);
      if (!guarded(app)) return false;
      HookEnv.info("blocked an update of " + app + " from uid " + (uid % 100000));
      return true;
    } catch (Throwable t) {
      HookEnv.error("update check failed", t);
      return false;
    }
  }
}
