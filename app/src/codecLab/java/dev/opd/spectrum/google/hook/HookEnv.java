// SPDX-License-Identifier: GPL-3.0-only
// Reflection helpers adapted from ColorCTS (MIT, see THIRD_PARTY_LICENSE_COLORCTS.txt).
package dev.opd.spectrum.google.hook;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Process;
import android.provider.Settings;
import android.util.Log;
import dev.opd.spectrum.AppBuild;
import dev.opd.spectrum.Firmware;
import dev.opd.spectrum.google.CrashGuard;
import dev.opd.spectrum.google.GoogleSettings;
import dev.opd.spectrum.google.NameFinder;
import io.github.libxposed.api.XposedInterface;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;

/**
 * Shared state for the Google hooks in one process: the framework handle, logging, the settings
 * Ember wrote, and reflection helpers that tolerate class and method renames between ColorOS 16
 * and 17.
 */
public final class HookEnv {
  private HookEnv() {}

  private static final String TAG = "SpectrumGoogle";
  private static volatile XposedInterface framework;
  private static volatile Method getProperty;

  static void init(XposedInterface x) {
    framework = x;
  }

  static String moduleApk() {
    try {
      XposedInterface x = framework;
      return x == null ? null : x.getModuleApplicationInfo().sourceDir;
    } catch (Throwable ignored) {
      return null;
    }
  }

  /** Installs a hook that falls back to the original method if the hooker throws. */
  static void hook(Executable target, XposedInterface.Hooker hooker) {
    if (Modifier.isAbstract(target.getModifiers())) return;
    framework
        .hook(target)
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
        .intercept(hooker);
  }

  /** Installs a hook whose exceptions reach the caller, to refuse a call. */
  static void hookBlocking(Executable target, XposedInterface.Hooker hooker) {
    framework.hook(target).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH).intercept(hooker);
  }

  static void deoptimize(Executable target) {
    try {
      framework.deoptimize(target);
    } catch (Throwable ignored) {
    }
  }

  /**
   * Logs through Vector with a null tag (Vector keeps it as VectorContext, with the module name in
   * front), so lines survive logcat's short boot buffer; falls back to logcat.
   */
  static void info(String message) {
    log(Log.INFO, message, null);
  }

  static void error(String message, Throwable t) {
    log(Log.ERROR, message, t);
  }

  private static void log(int priority, String message, Throwable t) {
    String line = "Google: " + message;
    try {
      if (t == null) framework.log(priority, null, line);
      else framework.log(priority, null, line, t);
    } catch (Throwable e) {
      Log.println(priority, TAG, t == null ? line : line + "\n" + Log.getStackTraceString(t));
    }
  }

  // ---- Settings ----

  /** The value Spectrum saved for a key; unset, unreadable or invalid reads as the default. */
  static int setting(String key) {
    return GoogleSettings.value(key, property(key));
  }

  /** A system property's raw value, or "" if unset or unreadable. */
  public static String property(String key) {
    try {
      Method get = getProperty;
      if (get == null) {
        get = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
        getProperty = get;
      }
      return (String) get.invoke(null, key, "");
    } catch (Throwable ignored) {
      return "";
    }
  }

  /** On in Spectrum, unless Ember already does the same thing. */
  static boolean on(String key) {
    return setting(key) == 1
        && !"1".equals(property("persist.ember.google." + key.substring(GoogleSettings.PREFIX.length())));
  }

  // ---- Crash protection ----

  private static Boolean paused;

  /**
   * Whether this process runs without its hooks because it kept crashing. Decided once per process, before any hook.
   * If the check itself fails, the hooks go in as before.
   */
  public static synchronized boolean paused(ApplicationInfo app) {
    if (paused == null)
      try {
        paused = Process.myUid() / 100000 == 0 && crashLoop(app);
        if (paused) info("Paused after repeated crashes");
      } catch (Throwable t) {
        paused = false;
        error("crash guard failed", t);
      }
    return paused;
  }

  private static boolean crashLoop(ApplicationInfo app) throws IOException {
    String apk = framework.getModuleApplicationInfo().sourceDir;
    // Readable before the first unlock too. Latin-1 accepts any damaged content.
    Path file = Path.of(app.deviceProtectedDataDir, CrashGuard.FILE);
    String stored = Files.exists(file) ? new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1) : "";
    if (CrashGuard.paused(stored, apk)) return true;
    List<CrashGuard.Exit> exits = new ArrayList<>();
    for (var exit : systemContext().getSystemService(ActivityManager.class)
        .getHistoricalProcessExitReasons(app.packageName, 0, 0))
      if (app.packageName.equals(exit.getProcessName()))
        exits.add(new CrashGuard.Exit(exit.getPid(), exit.getReason(), exit.getTimestamp()));
    String next = CrashGuard.next(stored, apk, exits, System.currentTimeMillis());
    if (!next.equals(stored))
      try {
        Files.write(file, next.getBytes(StandardCharsets.ISO_8859_1));
      } catch (IOException e) {
        error("crash guard not saved", e); // Still counts for this start.
      }
    return CrashGuard.paused(next, apk);
  }

  // ---- Reflection ----

  private static ApplicationInfo app;
  private static final String NAMES = "spectrum_names";
  private static PinnedNames pinnedNames;

  /** The app this process runs, before its hooks go in. */
  static void app(ApplicationInfo info) {
    app = info;
  }

  /**
   * A class with an obfuscated name. Registered apps use the name as written only when their APK's
   * {@link AppBuild#print} matches {@code assets/names.txt}; otherwise {@link NameFinder} looks for
   * the right one, and without a certain answer this fails and the feature stays stock.
   */
  static Class<?> pinned(ClassLoader cl, String name) throws ClassNotFoundException {
    return cl.loadClass(here(name));
  }

  static Method pinnedMethod(ClassLoader cl, String owner, String name, Class<?>... params) throws ReflectiveOperationException {
    String[] here = here(owner + " " + name).split(" ");
    for (Class<?> c = cl.loadClass(here[0]); c != null; c = c.getSuperclass())
      try {
        Method m = c.getDeclaredMethod(here[1], params);
        m.setAccessible(true);
        return m;
      } catch (NoSuchMethodException inherited) {
      }
    throw new NoSuchMethodException(owner + "." + name);
  }

  static Field pinnedField(ClassLoader cl, String owner, String name) throws ReflectiveOperationException {
    String[] here = here(owner + " " + name).split(" ");
    Field f = field(cl.loadClass(here[0]), here[1]);
    if (f == null) throw new NoSuchFieldException(owner + "." + name);
    return f;
  }

  private static synchronized String here(String key) throws ClassNotFoundException {
    if (pinnedNames == null) {
      pinnedNames = PinnedNames.BLOCKED;
      try {
        pinnedNames = PinnedNames.load(
            app.packageName, app.sourceDir, moduleApk(),
            app.deviceProtectedDataDir == null ? null : Path.of(app.deviceProtectedDataDir),
            Firmware.china(), Process.myPid());
        if (pinnedNames.summary != null) info(pinnedNames.summary);
        if (pinnedNames.saveError != null) error("names not saved", pinnedNames.saveError);
      } catch (IOException | RuntimeException e) {
        error("names unknown", e);
      }
    }
    String found = pinnedNames.resolve(key);
    if (found == null)
      throw new ClassNotFoundException(
          key + " is not known in this build of " + (app == null ? "unknown" : app.packageName));
    return found;
  }

  /**
   * Resolves obfuscated names by the target APK's {@link AppBuild#print}. Nested separately so JVM
   * unit tests can exercise it without loading {@code XposedInterface}.
   */
  static final class PinnedNames {
    static final PinnedNames BLOCKED = new PinnedNames(false, Map.of(), null, null);
    private static final PinnedNames AS_WRITTEN = new PinnedNames(true, Map.of(), null, null);

    final boolean asWritten;
    final Map<String, String> found;
    final String summary;
    final IOException saveError;

    private PinnedNames(boolean asWritten, Map<String, String> found, String summary, IOException saveError) {
      this.asWritten = asWritten;
      this.found = found;
      this.summary = summary;
      this.saveError = saveError;
    }

    String resolve(String key) {
      return asWritten ? key : found.get(key);
    }

    /** The search takes seconds, so its result is kept until the app or the clues change. */
    static PinnedNames load(
        String packageName, String appApk, String moduleApk, Path dataDir, boolean china, int pid)
        throws IOException {
      if (packageName == null || packageName.isEmpty() || moduleApk == null)
        throw new IOException("missing package or module apk");
      List<String> clues = new ArrayList<>();
      boolean anyApp = false, registered = false, inApp = false;
      String expectedPrint = "";
      long entryCrc;
      try (ZipFile module = new ZipFile(moduleApk)) {
        var entry = module.getEntry("assets/names.txt");
        if (entry == null) throw new IOException("assets/names.txt missing");
        entryCrc = entry.getCrc();
        try (var in = new BufferedReader(new InputStreamReader(module.getInputStream(entry), StandardCharsets.UTF_8))) {
          for (String line; (line = in.readLine()) != null; ) {
            if (line.isEmpty()) continue;
            if (line.startsWith(" ")) {
              if (inApp) clues.add(line.substring(1));
            } else {
              String[] header = line.split(" ", 2);
              anyApp = true;
              inApp = header[0].equals(packageName);
              if (inApp) {
                registered = true;
                expectedPrint = header.length > 1 ? header[1].trim() : "";
              }
            }
          }
        }
      }
      if (!anyApp) throw new IOException("assets/names.txt empty");
      // The Chinese ROM's unlisted apps keep trying the names as written; global/EX blocks them.
      if (!registered) return china ? AS_WRITTEN : BLOCKED;
      if (appApk == null) throw new IOException("missing apk for " + packageName);
      String print = AppBuild.print(appApk);
      if (!expectedPrint.isEmpty() && expectedPrint.equals(print)) return AS_WRITTEN;
      if (clues.isEmpty()) return BLOCKED;
      String stamp = print + " " + entryCrc;
      Path file = dataDir == null ? null : dataDir.resolve(NAMES);
      if (file != null) {
        try {
          List<String> kept = Files.readAllLines(file);
          if (!kept.isEmpty() && kept.get(0).equals(stamp)) {
            Map<String, String> cached = new HashMap<>();
            for (String line : kept.subList(1, kept.size())) {
              String[] pair = line.split("=", 2);
              if (pair.length != 2 || pair[0].isEmpty() || pair[1].isEmpty()) throw new IllegalArgumentException();
              cached.put(pair[0], pair[1]);
            }
            return new PinnedNames(false, cached, null, null);
          }
        } catch (IOException | RuntimeException none) {
        }
      }
      long start = System.nanoTime();
      Map<String, String> found = NameFinder.find(appApk, clues);
      List<String> lines = new ArrayList<>(List.of(stamp)), missing = new ArrayList<>();
      for (String clue : clues) {
        String key = clue.split("=", 2)[0];
        if (found.containsKey(key)) lines.add(key + "=" + found.get(key));
        else missing.add(key);
      }
      String summary = packageName + " build " + print + ": " + found.size() + " names found in "
          + (System.nanoTime() - start) / 1_000_000 + " ms, missing: " + String.join(", ", missing);
      IOException saveError = null;
      if (file != null) {
        try {
          Path next = dataDir.resolve(NAMES + pid);
          Files.write(next, lines);
          Files.move(next, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); // The app's other processes read it too.
        } catch (IOException e) {
          saveError = e;
        }
      }
      return new PinnedNames(false, found, summary, saveError);
    }
  }

  static Class<?> firstClass(ClassLoader cl, String... names) {
    for (String n : names)
      try {
        return cl.loadClass(n);
      } catch (Throwable ignored) {
      }
    info("none of these classes found: " + String.join(", ", names));
    return null;
  }

  static Class<?> optionalClass(ClassLoader cl, String name) {
    try {
      return cl.loadClass(name);
    } catch (Throwable t) {
      return null;
    }
  }

  /** All methods with this name declared on the class or its superclasses, made accessible. */
  static List<Method> methods(Class<?> cls, String name) {
    List<Method> out = new ArrayList<>();
    for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass())
      for (Method m : c.getDeclaredMethods())
        if (m.getName().equals(name)) {
          m.setAccessible(true);
          out.add(m);
        }
    return out;
  }

  static Method firstMethod(Class<?> cls, String... names) {
    for (String n : names) {
      List<Method> found = methods(cls, n);
      if (!found.isEmpty()) return found.get(0);
    }
    return null;
  }

  static Field field(Class<?> cls, String... names) {
    for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass())
      for (String n : names)
        try {
          Field f = c.getDeclaredField(n);
          f.setAccessible(true);
          return f;
        } catch (Throwable ignored) {
        }
    return null;
  }

  static boolean returnsBoolean(Method m) {
    return m.getReturnType() == boolean.class || m.getReturnType() == Boolean.class;
  }

  /**
   * Invokes a method filling each parameter from the given values by type, and anything left with
   * the type's default (0, false or null). Lets one call cover signature changes between releases.
   */
  static Object invokeFlexible(Method m, Object receiver, Object... byType) throws Exception {
    List<Object> pool = new ArrayList<>(Arrays.asList(byType));
    Class<?>[] types = m.getParameterTypes();
    Object[] args = new Object[types.length];
    for (int i = 0; i < types.length; i++) {
      Class<?> boxed = boxed(types[i]);
      int found = -1;
      for (int j = 0; j < pool.size(); j++)
        if (pool.get(j) != null && boxed.isInstance(pool.get(j))) {
          found = j;
          break;
        }
      args[i] = found >= 0 ? pool.remove(found) : defaultFor(types[i]);
    }
    m.setAccessible(true);
    return m.invoke(receiver, args);
  }

  private static Class<?> boxed(Class<?> t) {
    if (t == int.class) return Integer.class;
    if (t == long.class) return Long.class;
    if (t == boolean.class) return Boolean.class;
    if (t == float.class) return Float.class;
    if (t == double.class) return Double.class;
    return t;
  }

  private static Object defaultFor(Class<?> t) {
    if (t == int.class) return 0;
    if (t == long.class) return 0L;
    if (t == boolean.class) return false;
    if (t == float.class) return 0f;
    if (t == double.class) return 0.0;
    if (t == short.class) return (short) 0;
    if (t == byte.class) return (byte) 0;
    if (t == char.class) return (char) 0;
    return null;
  }

  /** Only accept a public handler in the requested package, never a chooser. */
  static boolean canOpen(Context context, Intent intent) {
    if (context == null || intent.getPackage() == null) return false;
    // In system_server the app that asked may not see the handler.
    long caller = Binder.clearCallingIdentity();
    try {
      var result = context.getPackageManager().resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
      if (result == null || result.activityInfo == null) return false;
      var handler = result.activityInfo;
      return intent.getPackage().equals(handler.packageName) && handler.exported && handler.permission == null
          && handler.applicationInfo.enabled // Not handler.enabled: that is the manifest's value, and disabled pages are never found.
          && (handler.applicationInfo.flags & ApplicationInfo.FLAG_SUSPENDED) == 0;
    } catch (RuntimeException unavailable) {
      return false;
    } finally {
      Binder.restoreCallingIdentity(caller);
    }
  }

  /** The hooked app's Application, or null this early in startup. */
  static Context application() {
    try {
      return (Context)
          Class.forName("android.app.ActivityThread")
              .getDeclaredMethod("currentApplication")
              .invoke(null);
    } catch (Throwable t) {
      return null;
    }
  }

  /** Exposes the contextual-search and scroll-translation system features while Circle to Search is enabled. */
  static void hookContextualSearchFeature(ClassLoader cl, String... classNames) {
    for (String className : classNames) {
      Class<?> cls = optionalClass(cl, className);
      if (cls == null) continue;
      for (Method m : cls.getDeclaredMethods()) {
        if (!m.getName().equals("hasSystemFeature")
            || Modifier.isAbstract(m.getModifiers())
            || m.getParameterCount() < 1
            || m.getParameterTypes()[0] != String.class
            || !returnsBoolean(m)) continue;
        hook(
            m,
            chain ->
                on(GoogleSettings.CTS)
                        && ("com.android.feature.CONTEXTUAL_SEARCH".equals(chain.getArg(0))
                            || "com.google.android.feature.CONTEXTUAL_SEARCH_LIVE_TRANSLATE"
                                .equals(chain.getArg(0)))
                    ? Boolean.TRUE
                    : chain.proceed());
      }
    }
  }

  static boolean assistantGestures() {
    return on(GoogleSettings.CORNER_ASSIST) || on(GoogleSettings.POWER_KEY);
  }

  /** Whether the default assistant can open. Without one, ColorOS keeps its own action. */
  static boolean hasAssistant(Context c) {
    try {
      var chosen = ComponentName.unflattenFromString(Settings.Secure.getString(c.getContentResolver(), "assistant"));
      var app = c.getPackageManager().getApplicationInfo(chosen.getPackageName(), 0);
      return app.enabled && (app.flags & ApplicationInfo.FLAG_SUSPENDED) == 0;
    } catch (PackageManager.NameNotFoundException | RuntimeException none) {
      return false;
    }
  }

  /** Only the assistant shortcuts replace Breeno. Screen search uses its own service. */
  static void hookBreenoFeatureOff(ClassLoader cl) {
    for (String className :
        new String[] {
          "com.oplus.content.OplusFeatureConfigManager",
          "com.android.server.content.OplusFeatureConfigManagerService"
        }) {
      Class<?> cls = optionalClass(cl, className);
      if (cls == null) continue;
      for (Method m : cls.getDeclaredMethods()) {
        if (!(m.getName().equals("hasFeature") || m.getName().equals("hasFeatureMap"))
            || Modifier.isAbstract(m.getModifiers())
            || m.getParameterCount() < 1
            || m.getParameterTypes()[0] != String.class
            || !returnsBoolean(m)) continue;
        hook(
            m,
            chain ->
                "oplus.software.speech_assist_for_breeno".equals(chain.getArg(0)) && assistantGestures()
                    ? Boolean.FALSE
                    : chain.proceed());
      }
    }
  }

  /** system_server's system context. */
  static Context systemContext() {
    try {
      Class<?> at = Class.forName("android.app.ActivityThread");
      Object cur = at.getMethod("currentActivityThread").invoke(null);
      return (Context) at.getMethod("getSystemContext").invoke(cur);
    } catch (Throwable t) {
      return null;
    }
  }
}
