// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.app.ActivityManager;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.os.Binder;
import dev.opd.spectrum.BackgroundPolicy;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/**
 * Background apps in system_server: no freezing or automatic closing for the apps kept in Spectrum,
 * and fewer cleanups for the rest if asked. Push messages may wake a closed app. Settings are read on every call, so switches apply at
 * once. The kernel's own low-memory killer is untouched.
 */
final class BackgroundHooks {
  private BackgroundHooks() {}

  static final String ATHENA = "com.oplus.athena";
  private static final Set<String> logged = ConcurrentHashMap.newKeySet();
  private static boolean athena;

  static void install(ClassLoader cl) throws Exception {
    String am = "com.android.server.am.", hans = "com.android.server.hans.";
    Class<?> process = cl.loadClass(am + "ProcessRecord");
    Class<?> hansPackage = cl.loadClass(hans + "OplusHansPackage");
    Field info = Objects.requireNonNull(HookEnv.field(process, "info"));
    Method hansName = hansPackage.getMethod("getPkgName");

    // Freezing: ColorOS's Hans, then stock Android's cached-app freezer.
    HookEnv.hook(
        cl.loadClass(hans + "freeze.HansCGroup")
            .getDeclaredMethod("hansFreezeLocked", hansPackage, String.class),
        chain -> kept((String) hansName.invoke(chain.getArg(0))) ? false : chain.proceed());
    for (Method m : HookEnv.methods(cl.loadClass(hans + "OplusHansImportance"), "isImportantPkg"))
      HookEnv.hook(
          m, chain -> kept((String) hansName.invoke(chain.getArg(0))) ? true : chain.proceed());
    HookEnv.hook(
        cl.loadClass(hans + "OplusHansRestriction")
            .getDeclaredMethod(
                "isBlockedForStrictMode",
                int.class, int.class, String.class, int.class, String.class, int.class, int.class, boolean.class),
        chain -> kept((String) chain.getArg(4)) ? false : chain.proceed());
    HookEnv.hook(
        cl.loadClass(am + "CachedAppOptimizer")
            .getDeclaredMethod("freezeAppAsyncInternalLSP", process, long.class, boolean.class),
        chain -> kept(app(info, chain.getArg(0)).packageName) ? null : chain.proceed());

    // Closing: osense's own kills, force stops and too many empty processes. A removed card is left to
    // Android, which already spares apps with a started service.
    HookEnv.hook(
        cl.loadClass(am + "OplusOsenseKillAction")
            .getDeclaredMethod(
                "killLocked",
                process, String.class, String.class, int.class, int.class, boolean.class, boolean.class),
        chain -> {
          ApplicationInfo app = app(info, chain.getArg(0));
          return blocks(BackgroundPolicy.LOW_MEMORY, app.uid, () -> false, app.packageName) ? null : chain.proceed();
        });
    HookEnv.hook(
        cl.loadClass(am + "OplusAthenaAmManager")
            .getDeclaredMethod(
                "forceStopPackage",
                String.class, int.class, int.class, int.class, String.class, String.class),
        chain ->
            // The uid only decides whether "relax" applies, and a force stop is never just for room. It
            // would also end services and push messages, so "clear all" never gets to force stop.
            blocks(BackgroundPolicy.reason((String) chain.getArg(4)), 0, () -> true, (String) chain.getArg(0))
                ? null
                : chain.proceed());
    HookEnv.hook(
        cl.loadClass(am + "OplusAthenaAmManager")
            .getDeclaredMethod("skipCacheEmptyKill", cl.loadClass(am + "psc.ProcessRecordInternal")),
        chain -> kept(app(info, chain.getArg(0)).packageName) ? true : chain.proceed());
    HookEnv.info("Background ready: services");
    installPush(cl);
  }

  /**
   * The Chinese ROM only lets apps on its auto start list be woken by a push message. Let every push
   * through, as the same code does on a global ROM; anything else still needs auto start.
   */
  private static void installPush(ClassLoader cl) throws Exception {
    int hooked = 0;
    for (Method m : HookEnv.methods(cl.loadClass("com.android.server.am.OplusAppStartupManager"), "isAllowStartFromBroadCast")) {
      Class<?>[] types = m.getParameterTypes();
      int last = types.length - 1;
      if (last < 1 || types[last] != ResolveInfo.class || types[last - 1] != Intent.class) continue;
      HookEnv.hook(
          m,
          chain -> {
            Intent intent = (Intent) chain.getArg(last - 1);
            ResolveInfo to = (ResolveInfo) chain.getArg(last);
            // Checking the receiver's own permission is enough: Android then refuses any sender but Google.
            if (!on("push")
                || intent == null
                || to == null
                || to.activityInfo == null
                || !BackgroundPolicy.push(intent.getAction(), to.activityInfo.permission)) return chain.proceed();
            String line = "Push may start: " + to.activityInfo.packageName;
            if (logged.add(line)) HookEnv.info(line);
            return true;
          });
      hooked++;
    }
    if (hooked != 2) throw new NoSuchMethodException("isAllowStartFromBroadCast: " + hooked);
    HookEnv.info("Background ready: push");
  }

  /**
   * Athena's cleaner runs inside system_server from its own APK and signals processes directly.
   * Every one of its kills ends in this method (Athena 7.0.0 on the supported firmware).
   */
  static synchronized void installAthena(ClassLoader cl) throws Exception {
    if (athena) return;
    Method kill =
        cl.loadClass("com.oplus.athena.systemservice.utils.p")
            .getDeclaredMethod(
                "e", // pid, uid, process, adj, adj, detail, reason, ...
                int.class, int.class, String.class, int.class, int.class, int.class, int.class,
                String.class, String.class, Callable.class, Callable.class);
    if (kill.getReturnType() != boolean.class) throw new NoSuchMethodException(kill.toString());
    HookEnv.hook(
        kill,
        chain -> {
          int uid = (int) chain.getArg(1);
          int pid = (int) chain.getArg(0);
          int reason = (int) chain.getArg(6);
          String process = (String) chain.getArg(2);
          if (BackgroundPolicy.voice(reason, process) && AssistantHooks.usesVoice()) {
            if (logged.add(process)) HookEnv.info("Background kept: " + process + " from " + reason);
            return false;
          }
          return blocks(reason, uid, () -> runsService(pid), packages(uid, process))
              ? false
              : chain.proceed();
        });
    athena = true;
    HookEnv.info("Background ready: athena");
    installStopType(cl);
  }

  /**
   * Without auto start, a swiped card means a force stop, and Android sends no push to a stopped app
   * until it is opened again. Apps that receive push are only closed instead.
   */
  private static void installStopType(ClassLoader cl) throws Exception {
    Class<?> process = cl.loadClass("com.oplus.app.athena.ProcDetailInfo");
    Class<?> action = cl.loadClass("r0.a"); // obfuscated; b() is the reason
    Field name = process.getField("pkgName");
    Method reason = action.getMethod("b");
    Method type =
        cl.loadClass("com.oplus.athena.common.parser.athena.FilterHelper")
            .getMethod("getStopTypeInner", process, action);
    if (type.getReturnType() != int.class || reason.getReturnType() != int.class)
      throw new NoSuchMethodException(type.toString());
    HookEnv.hook(
        type,
        chain -> {
          Object result = chain.proceed(), why = chain.getArg(1);
          if ((int) result != BackgroundPolicy.FORCE_STOP || why == null || !on("push")) return result;
          String pkg = (String) name.get(chain.getArg(0));
          if (!BackgroundPolicy.closesOnly((int) reason.invoke(why)) || !receivesPush(pkg)) return result;
          String line = "Push closes only: " + pkg;
          if (logged.add(line)) HookEnv.info(line);
          return BackgroundPolicy.KILL;
        });
    HookEnv.info("Background ready: stop");
  }

  private static boolean receivesPush(String pkg) {
    long caller = Binder.clearCallingIdentity();
    try {
      return !HookEnv.systemContext()
          .getPackageManager()
          .queryBroadcastReceivers(new Intent(BackgroundPolicy.PUSH).setPackage(pkg), 0)
          .isEmpty();
    } finally {
      Binder.restoreCallingIdentity(caller);
    }
  }

  private static boolean blocks(int reason, int uid, BooleanSupplier running, String... packages) {
    boolean keep = false;
    for (String pkg : packages) keep |= kept(pkg);
    if (!BackgroundPolicy.blocks(
        reason, keep, on("services"), uid % 100000 >= 10000 && on("relax"), running, BackgroundHooks::roomy))
      return false;
    String line = "Background kept: " + (packages.length == 0 ? uid : packages[0]) + " from " + reason;
    if (logged.add(line)) HookEnv.info(line); // Once each: ColorOS retries on every app switch.
    return true;
  }

  private static boolean kept(String pkg) {
    return pkg != null && "1".equals(HookEnv.property("persist.spectrum.keep." + pkg));
  }

  private static boolean on(String key) {
    return "1".equals(HookEnv.property("persist.spectrum.bg." + key));
  }

  private static ApplicationInfo app(Field field, Object process) {
    try {
      return (ApplicationInfo) field.get(process);
    } catch (IllegalAccessException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The app's packages; processes sharing a system uid are told apart by name instead. */
  private static String[] packages(int uid, String process) {
    if (uid % 100000 >= 10000) {
      long caller = Binder.clearCallingIdentity();
      try {
        String[] names = HookEnv.systemContext().getPackageManager().getPackagesForUid(uid);
        if (names != null) return names;
      } finally {
        Binder.restoreCallingIdentity(caller);
      }
    }
    return new String[] {process.split(":", 2)[0]};
  }

  /** Started, in the foreground, or bound by Android itself (VPN, keyboard, accessibility). */
  @SuppressWarnings("deprecation") // Still complete for system_server.
  private static boolean runsService(int pid) {
    long caller = Binder.clearCallingIdentity();
    try {
      for (ActivityManager.RunningServiceInfo s :
          HookEnv.systemContext().getSystemService(ActivityManager.class).getRunningServices(Integer.MAX_VALUE))
        if (s.pid == pid && (s.started || s.foreground || s.clientLabel != 0)) return true;
      return false;
    } finally {
      Binder.restoreCallingIdentity(caller);
    }
  }

  private static boolean roomy() {
    try {
      return BackgroundPolicy.roomy(new String(Files.readAllBytes(Paths.get("/proc/meminfo"))));
    } catch (java.io.IOException unreadable) {
      return false;
    }
  }
}
