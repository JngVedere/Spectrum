// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Bundle;
import android.util.ArraySet;
import dev.opd.spectrum.RootTraces;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;

/**
 * Global and per-app "루팅 숨기기": hides root tools and USB debugging per {@link RootTraces#shouldHideFrom} and
 * {@code persist.spectrum.hide.<pkg>} overrides. Everything happens in system_server; app processes are left alone.
 */
final class RootHideHooks {
  private RootHideHooks() {}

  static final String SETTINGS = "com.android.providers.settings";

  static void install(ClassLoader cl) throws Exception {
    String pm = "com.android.server.pm.";
    Class<?> state = cl.loadClass(pm + "pkg.PackageStateInternal");
    Class<?> pkgState = cl.loadClass(pm + "pkg.PackageState");
    Class<?> sharedUser = cl.loadClass(pm + "pkg.SharedUserApi");
    Method name = pkgState.getMethod("getPackageName");
    Method appId = pkgState.getMethod("getAppId");
    Method isSystem = pkgState.getMethod("isSystem");
    Method isUpdatedSystem = pkgState.getMethod("isUpdatedSystemApp");
    Method pkg = state.getMethod("getPkg");
    Method permissions = cl.loadClass(pm + "pkg.AndroidPackage").getMethod("getRequestedPermissions");
    Method sharedPackages = sharedUser.getMethod("getPackageStates");
    Method shouldFilter = cl.loadClass(pm + "AppsFilterBase")
        .getDeclaredMethod(
            "shouldFilterApplication",
            cl.loadClass(pm + "snapshot.PackageDataSnapshot"), int.class, Object.class, state, int.class);
    HookEnv.hook(
        shouldFilter,
        chain -> {
          // Asked for every app Android looks at: cheap checks on target, uid, self, and switch come first.
          Object target = chain.getArg(3), caller = chain.getArg(2);
          int callingAppId = (int) chain.getArg(1) % 100000;
          if (target != null
              && caller != null
              && callingAppId >= 10000
              && RootTraces.tool((String) name.invoke(target))
              // 3 of 4 callers rely on AppsFilterBase's own self-check, which runs after our hook.
              && callingAppId != (int) appId.invoke(target)
              && "1".equals(HookEnv.property(RootTraces.KEY))) {
            try {
              if (shouldHideCaller(caller, state, sharedUser, name, isSystem, isUpdatedSystem, pkg, permissions, sharedPackages)) {
                return true;
              }
            } catch (Exception ignored) {
              return chain.proceed();
            }
          }
          return chain.proceed();
        });
    HookEnv.info("Root hiding ready");
  }

  private static boolean shouldHideCaller(
      Object caller, Class<?> state, Class<?> sharedUser, Method name, Method isSystem, Method isUpdatedSystem,
      Method pkg, Method permissions, Method sharedPackages) throws Exception {
    if (state.isInstance(caller)) {
      return shouldHideState(caller, name, isSystem, isUpdatedSystem, pkg, permissions);
    }
    if (sharedUser.isInstance(caller)) {
      ArraySet<?> states = (ArraySet<?>) sharedPackages.invoke(caller);
      if (states == null || states.isEmpty()) return false;
      for (int i = 0; i < states.size(); i++) {
        Object member = states.valueAt(i);
        if (!state.isInstance(member)
            || !shouldHideState(member, name, isSystem, isUpdatedSystem, pkg, permissions)) {
          return false;
        }
      }
      return true;
    }
    return false;
  }

  @SuppressWarnings("unchecked")
  private static boolean shouldHideState(
      Object ps, Method name, Method isSystem, Method isUpdatedSystem, Method pkg, Method permissions) throws Exception {
    String callerPkg = (String) name.invoke(ps);
    if (callerPkg == null || callerPkg.isEmpty()) return false;
    Boolean chosen = RootTraces.parseOverride(HookEnv.property(RootTraces.PREFIX + callerPkg));
    if (chosen != null) return chosen;
    boolean system = (boolean) isSystem.invoke(ps) || (boolean) isUpdatedSystem.invoke(ps);
    Object parsed = pkg.invoke(ps);
    Collection<String> asks = parsed == null ? List.of() : (Collection<String>) permissions.invoke(parsed);
    return RootTraces.shouldHideFrom(callerPkg, system, asks);
  }

  static void installSettings(ClassLoader cl) throws Exception {
    Method call = cl.loadClass(SETTINGS + ".SettingsProvider")
        .getDeclaredMethod("call", String.class, String.class, Bundle.class);
    HookEnv.hook(
        call,
        chain -> {
          Object result = chain.proceed();
          if (!(result instanceof Bundle)
              || !RootTraces.debugging((String) chain.getArg(0), (String) chain.getArg(1))
              || !"1".equals(HookEnv.property(RootTraces.KEY))
              || !shouldHideFrom(Binder.getCallingUid())) return result;
          Bundle off = new Bundle((Bundle) result); // The original may be shared.
          off.putString("value", "0");
          return off;
        });
    HookEnv.info("Root hiding settings ready");
  }

  private static boolean shouldHideFrom(int uid) {
    if (uid % 100000 < 10000) return false;
    PackageManager pm = HookEnv.systemContext().getPackageManager();
    long caller = Binder.clearCallingIdentity();
    try {
      String[] names = pm.getPackagesForUid(uid);
      if (names == null || names.length == 0) return false;
      for (String pkg : names) {
        Boolean chosen = RootTraces.parseOverride(HookEnv.property(RootTraces.PREFIX + pkg));
        if (chosen != null) {
          if (!chosen) return false;
          continue;
        }
        PackageInfo info = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
        boolean system = (info.applicationInfo.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
        String[] asks = info.requestedPermissions;
        if (!RootTraces.shouldHideFrom(pkg, system, asks == null ? List.of() : List.of(asks))) return false;
      }
      return true;
    } catch (Exception ignored) {
      return false;
    } finally {
      Binder.restoreCallingIdentity(caller);
    }
  }
}
