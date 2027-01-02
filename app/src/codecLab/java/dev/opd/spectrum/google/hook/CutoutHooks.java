// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.view.WindowManager;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Extends ColorOS's tablet landscape cutout removal ({@code OplusFullScreenDisplayManager}) to
 * user-chosen apps, including preinstalled system apps such as Chrome and YouTube that ColorOS
 * skips by default. Runs in {@code system_server} only.
 */
final class CutoutHooks {
  private CutoutHooks() {}

  private static final String PREFIX = "persist.spectrum.cutout.";
  private static final int ROTATION_90 = 1, ROTATION_270 = 3;
  private static final int TYPE_FIRST_APP = 1, TYPE_LAST_APP = 99;

  static void install(ClassLoader cl) throws Exception {
    Class<?> mgr = cl.loadClass("com.android.server.wm.OplusFullScreenDisplayManager");
    Field isTablet = mgr.getDeclaredField("sIsTablet");
    Field screenRegion = mgr.getDeclaredField("SCREEN_REGION_STR");
    isTablet.setAccessible(true);
    screenRegion.setAccessible(true);

    Class<?> ar = cl.loadClass("com.android.server.wm.ActivityRecord");
    Field arInfo = requireField(ar, "info");
    Method arDisplay = requireMethod(ar, "getDisplayContent");
    Method arTask = requireMethod(ar, "getTask");
    Method arFixedDisplay = requireMethod(ar, "getFixedRotationTransformDisplayInfo");

    Class<?> dc = cl.loadClass("com.android.server.wm.DisplayContent");
    Field dcDefault = requireField(dc, "isDefaultDisplay");
    Method dcRotation = requireMethod(dc, "getRotation");

    Class<?> task = cl.loadClass("com.android.server.wm.Task");
    Method taskWrapper = requireMethod(task, "getWrapper");
    Class<?> iTaskWrapper = cl.loadClass("com.android.server.wm.ITaskWrapper");
    Method taskExt = requireMethod(iTaskWrapper, "getExtImpl");
    Class<?> iTaskExt = cl.loadClass("com.android.server.wm.ITaskExt");
    Method isFlexible = requireMethod(iTaskExt, "isFlexibleWindowScenario", int[].class);

    Class<?> displayInfo = cl.loadClass("android.view.DisplayInfo");
    Field infoRotation = requireField(displayInfo, "rotation");

    Method needAdjust = requireMethod(mgr, "needAdjustCutoutForTablet", ApplicationInfo.class);
    Method needRemove = requireMethod(mgr, "needRemoveCutout", ar);
    Class<?> ws = cl.loadClass("com.android.server.wm.WindowState");
    Method adjustParams = requireMethod(mgr, "adjustWindowParamsLw", ws, WindowManager.LayoutParams.class);

    // Tracks apps whose process flags were forced on by this hook so turning them off reverts immediately.
    Set<String> forced = ConcurrentHashMap.newKeySet();

    HookEnv.hook(
        needAdjust,
        chain -> {
          Object stock = chain.proceed();
          if (Boolean.TRUE.equals(stock)) return true;
          ApplicationInfo app = (ApplicationInfo) chain.getArg(0);
          if (app != null && enabled(app.packageName) && tabletWithCutout(isTablet, screenRegion)) {
            forced.add(app.packageName);
            return true;
          }
          return false;
        });

    HookEnv.hook(
        needRemove,
        chain -> {
          Object activity = chain.getArg(0);
          String pkg = activity == null ? null : packageOf(arInfo, activity);
          if (pkg != null && enabled(pkg) && tabletWithCutout(isTablet, screenRegion)) {
            return landscapeFullscreen(
                activity, arDisplay, arTask, arFixedDisplay, dcDefault, dcRotation,
                taskWrapper, taskExt, isFlexible, infoRotation);
          }
          if (pkg != null && forced.contains(pkg)) return false;
          return chain.proceed();
        });

    HookEnv.hook(
        adjustParams,
        chain -> {
          Object result = chain.proceed();
          WindowManager.LayoutParams attrs = (WindowManager.LayoutParams) chain.getArg(1);
          if (attrs != null
              && attrs.type >= TYPE_FIRST_APP
              && attrs.type <= TYPE_LAST_APP
              && enabled(attrs.packageName)
              && tabletWithCutout(isTablet, screenRegion)) {
            attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
          }
          return result;
        });

    HookEnv.info("Cutout ready");
  }

  private static boolean enabled(String pkg) {
    return pkg != null && !pkg.isEmpty() && "1".equals(HookEnv.property(PREFIX + pkg));
  }

  private static boolean tabletWithCutout(Field isTablet, Field screenRegion) throws Exception {
    if (!isTablet.getBoolean(null)) return false;
    Object region = screenRegion.get(null);
    return region instanceof String s && !s.isEmpty();
  }

  private static String packageOf(Field arInfo, Object activity) throws Exception {
    ActivityInfo info = (ActivityInfo) arInfo.get(activity);
    return info == null ? null : info.packageName;
  }

  private static boolean landscapeFullscreen(
      Object activity,
      Method arDisplay,
      Method arTask,
      Method arFixedDisplay,
      Field dcDefault,
      Method dcRotation,
      Method taskWrapper,
      Method taskExt,
      Method isFlexible,
      Field infoRotation)
      throws Exception {
    Object dc = arDisplay.invoke(activity);
    if (dc == null || !dcDefault.getBoolean(dc)) return false;
    Object task = arTask.invoke(activity);
    if (task == null) return false;
    Object wrapper = taskWrapper.invoke(task);
    if (wrapper != null) {
      Object ext = taskExt.invoke(wrapper);
      if (ext != null && Boolean.TRUE.equals(isFlexible.invoke(ext, new Object[] {new int[0]}))) {
        return false;
      }
    }
    Object fixed = arFixedDisplay.invoke(activity);
    int rotation = fixed != null ? infoRotation.getInt(fixed) : (int) dcRotation.invoke(dc);
    return rotation == ROTATION_90 || rotation == ROTATION_270;
  }

  private static Field requireField(Class<?> cls, String name) throws NoSuchFieldException {
    Field f = HookEnv.field(cls, name);
    if (f == null) throw new NoSuchFieldException(cls.getName() + "." + name);
    return f;
  }

  private static Method requireMethod(Class<?> cls, String name, Class<?>... params) throws NoSuchMethodException {
    for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
      try {
        Method m = c.getDeclaredMethod(name, params);
        m.setAccessible(true);
        return m;
      } catch (NoSuchMethodException ignored) {
      }
    }
    throw new NoSuchMethodException(cls.getName() + "." + name);
  }
}
