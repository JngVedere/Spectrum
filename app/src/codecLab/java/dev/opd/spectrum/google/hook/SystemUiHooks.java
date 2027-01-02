// SPDX-License-Identifier: GPL-3.0-only
// Adapted from ColorCTS ColorOSSystemUIHooker and GenericPressHooker
// (MIT, see THIRD_PARTY_LICENSE_COLORCTS.txt) and zopulus/coogle AssistantSystemUiHooks /
// AssistantFeatureHooks (GPL-3.0, see THIRD_PARTY_NOTICES.md).
package dev.opd.spectrum.google.hook;

import android.app.ActivityManager;
import android.app.Application;
import android.content.Context;
import android.graphics.Point;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import dev.opd.spectrum.google.GoogleSettings;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.*;
import java.util.*;

/**
 * SystemUI:
 *
 * <ul>
 *   <li>Restores ColorOS 17 China visible gesture-bar Circle to Search through
 *       {@link VisibleCircleBridge} without intercepting unrelated app or service launches.
 *   <li>Scopes {@code AssistManager.startAssist$1} + {@code FeatureOption.isExpRegion} so
 *       bottom-left / bottom-right corner inward swipes (invocation type 1) open the default
 *       digital assistant (Google / Gemini) instead of being blocked or hijacked into Circle to
 *       Search, while Circle to Search invocations (types 8 / 1000) route cleanly to
 *       {@link SearchTrigger}.
 * </ul>
 *
 * <p>All hooks pass through to ColorOS while their switches are off.
 */
final class SystemUiHooks {
  private SystemUiHooks() {}

  private static final int INVOCATION_TYPE_CORNER_ASSIST = 1;
  private static final int INVOCATION_TYPE_POWER_BUTTON = 6;
  private static final int INVOCATION_TYPE_CIRCLE_TO_SEARCH = 8;
  private static final int INVOCATION_TYPE_CIRCLE_TO_SEARCH_ALT = 1000;

  private static final String GOOGLE_ASSISTANT_APP_FEATURE =
      "com.android.systemui.google_assistant_supported";
  private static final String SECURE_ASSISTANT_TUTORIAL = "op_assist_started";
  private static final String SECURE_CTS_NAVI = "circle_to_search_enable_navi";
  private static final String SYSTEM_QUICK_TURN_ON_VOICE = "quick_turn_on_voice_assistant";
  private static final float[] NONE = {0, 0};
  private static float[] areaNudge = NONE;
  private static final ThreadLocal<Boolean> DELAY_PASS = new ThreadLocal<>();
  private static volatile Handler delayHandler;
  private static volatile boolean globalCtsInstalled;

  private static final String[] FEATURE_OPTION = {
    "com.oplusos.systemui.common.feature.CustomizeFeatureOption",
    "com.oplus.systemui.common.feature.CustomizeFeatureOption",
    "com.oplus.systemui.feature.CustomizeFeatureOption",
  };
  private static final String[] NAVBAR_UTILS = {
    "com.oplus.systemui.navigationbar.utils.OplusNavBarUtils",
    "com.oplus.systemui.navigationbar.util.OplusNavBarUtils",
    "com.oplusos.systemui.navigationbar.utils.OplusNavBarUtils",
  };
  private static final String[] HANDLE_CONTROLLER = {
    "com.oplus.systemui.navigationbar.gesture.otherbusiness.GestureHomeHandleEventController",
    "com.oplus.systemui.navigationbar.gesture.business.GestureHomeHandleEventController",
    "com.oplus.systemui.navigationbar.gesture.GestureHomeHandleEventController",
  };

  private static volatile boolean installed;
  private static volatile boolean attachHooked;
  private static volatile long lastTrigger;
  private static Field monitorField, innerMonitorField;
  private static Method forcePilfer, pilfer;
  private static volatile Object cachedMonitor, controller;

  @android.annotation.SuppressLint("StaticFieldLeak")
  private static volatile Context systemUiContext;

  private static final ThreadLocal<ArrayDeque<Boolean>> nativeAssistantRouteFrames =
      new ThreadLocal<>();

  private static final XposedInterface.Hooker TRUE_WHEN_ON =
      chain -> HookEnv.on(GoogleSettings.CTS) ? true : chain.proceed();

  static Context appContext() {
    Context c = systemUiContext;
    if (c != null) return c;
    c = HookEnv.application();
    if (c != null) {
      systemUiContext = c.getApplicationContext() != null ? c.getApplicationContext() : c;
      return systemUiContext;
    }
    return HookEnv.systemContext();
  }

  // Runs inside SystemUI (platform-signed), where hidden API restrictions don't apply.
  @android.annotation.SuppressLint({
    "BlockedPrivateApi",
    "PrivateApi",
    "SoonBlockedPrivateApi",
    "DiscouragedPrivateApi"
  })
  static synchronized boolean install(ClassLoader cl) {
    installAttachHook();
    // Skip secondary LoadedApk.updateApplicationInfo callbacks whose ClassLoader has no SystemUI dex.
    Class<?> assist = HookEnv.optionalClass(cl, "com.android.systemui.assist.AssistManager");
    if (assist == null || installed) return false;
    installed = true;

    if (HookEnv.assistantGestures()) {
      HookEnv.hookBreenoFeatureOff(cl);
      hookBreenoPowerFeatureOff(cl);
      hookGoogleAssistantAppFeature(cl);
      hookAssistantTutorialState(cl);
    }
    hookNativeAssistantRoute(cl, assist);

    if (!HookEnv.on(GoogleSettings.CTS)) return true;

    HookEnv.hookContextualSearchFeature(cl, "android.app.ApplicationPackageManager");

    // 1. Feature flags (fields set once at startup; getters hooked, and re-applied after init).
    try {
      Class<?> options = HookEnv.firstClass(cl, FEATURE_OPTION);
      if (options != null) {
        List<Field> ctsFields = new ArrayList<>();
        for (Field f : options.getDeclaredFields())
          if (Modifier.isStatic(f.getModifiers())
              && f.getType() == boolean.class
              && f.getName().toLowerCase(Locale.ROOT).contains("circletosearch")) {
            f.setAccessible(true);
            f.setBoolean(null, true);
            ctsFields.add(f);
          }
        for (Method m : options.getDeclaredMethods())
          if (m.getName().toLowerCase(Locale.ROOT).contains("circletosearch")
              && m.getReturnType() == boolean.class) HookEnv.hook(m, TRUE_WHEN_ON);
        Class<?> featureOption =
            HookEnv.optionalClass(cl, "com.oplusos.systemui.common.feature.FeatureOption");
        if (featureOption != null && !ctsFields.isEmpty()) {
          for (Method m : featureOption.getDeclaredMethods()) {
            if (!m.getName().equals("init") || Modifier.isAbstract(m.getModifiers())) continue;
            HookEnv.hook(
                m,
                chain -> {
                  Object r = chain.proceed();
                  if (HookEnv.on(GoogleSettings.CTS)) {
                    for (Field f : ctsFields) {
                      try {
                        f.setBoolean(null, true);
                      } catch (Throwable ignored) {
                      }
                    }
                  }
                  return r;
                });
          }
        }
      }
    } catch (Throwable t) {
      HookEnv.error("SystemUI feature flags", t);
    }

    // 2. ColorOS 17 China visible gesture-bar Circle to Search bridge + domestic business guards.
    VisibleCircleBridge.install(cl, () -> fireWithoutPilfer("visible handle"));
    hookDomesticCircleBusinesses(cl);

    // 3. Leave the user's independent screen-recognition setting alone.
    try {
      Class<?> utils = HookEnv.firstClass(cl, NAVBAR_UTILS);
      if (utils != null) {
        for (Method m : utils.getDeclaredMethods()) {
          String n = m.getName().toLowerCase(Locale.ROOT);
          if (m.getReturnType() == boolean.class
              && !Modifier.isAbstract(m.getModifiers())
              && (n.contains("circletosearch") || n.contains("enablects"))) HookEnv.hook(m, TRUE_WHEN_ON);
        }
      }
    } catch (Throwable t) {
      HookEnv.error("SystemUI long-press gate", t);
    }

    Class<?> handle = HookEnv.firstClass(cl, HANDLE_CONTROLLER);

    // 4. Legacy gesture-handle long-press methods (if present on older builds).
    if (handle != null)
      for (Method m : handle.getDeclaredMethods())
        if (m.getName().equals("onLongClick")
            || m.getName().equals("onLongPress")
            || m.getName().equals("handleLongPress")) HookEnv.hook(m, oemTrigger(m));

    // 5–6. Input monitor, so fallback presses can be pilfered from the app underneath.
    try {
      Class<?> compat = cl.loadClass("com.android.systemui.shared.system.InputMonitorCompat");
      innerMonitorField = HookEnv.field(compat, "mInputMonitor", "inputMonitor");
      forcePilfer = HookEnv.firstMethod(compat, "forcePilferPointers", "pilferPointers");
      pilfer = cl.loadClass("android.view.InputMonitor").getDeclaredMethod("pilferPointers");
      if (handle != null) {
        monitorField = HookEnv.field(handle, "mInputMonitor", "inputMonitor");
        for (Method m : handle.getDeclaredMethods())
          if (m.getParameterCount() == 1 && m.getParameterTypes()[0] == compat)
            HookEnv.hook(
                m,
                chain -> {
                  cachedMonitor = chain.getArg(0);
                  controller = chain.getThisObject();
                  return chain.proceed();
                });
      }
    } catch (Throwable t) {
      HookEnv.error("SystemUI input monitor", t);
    }

    return true;
  }

  @android.annotation.SuppressLint({"BlockedPrivateApi", "PrivateApi", "DiscouragedPrivateApi"})
  private static void installAttachHook() {
    if (attachHooked) return;
    attachHooked = true;
    try {
      Method attach = Application.class.getDeclaredMethod("attach", Context.class);
      HookEnv.hook(
          attach,
          chain -> {
            Object r = chain.proceed();
            Object arg = chain.getArgs().isEmpty() ? null : chain.getArg(0);
            if (arg instanceof Context && systemUiContext == null) {
              Context c = (Context) arg;
              systemUiContext = c.getApplicationContext() != null ? c.getApplicationContext() : c;
            }
            return r;
          });
    } catch (Throwable t) {
      HookEnv.error("SystemUI Application.attach hook failed", t);
    }
  }

  private static void hookBreenoPowerFeatureOff(ClassLoader cl) {
    Class<?> cls =
        HookEnv.optionalClass(cl, "com.oplusos.systemui.common.feature.ShutdownFeatureOption");
    if (cls == null) return;
    for (Method m : cls.getDeclaredMethods()) {
      if (!m.getName().equals("isBreenoAsVoiceAssistant")
          || Modifier.isAbstract(m.getModifiers())
          || !HookEnv.returnsBoolean(m)) continue;
      HookEnv.hook(
          m,
          chain -> HookEnv.assistantGestures() ? Boolean.FALSE : chain.proceed());
    }
  }

  private static void hookGoogleAssistantAppFeature(ClassLoader cl) {
    try {
      Class<?> provider =
          HookEnv.optionalClass(cl, "com.oplus.coreapp.appfeature.AppFeatureProviderUtils");
      if (provider != null) {
        for (Method m : provider.getDeclaredMethods()) {
          if (!(m.getName().equals("getBoolean") || m.getName().equals("isFeatureSupport"))
              || Modifier.isAbstract(m.getModifiers())
              || m.getReturnType() != boolean.class) continue;
          int strIndex = -1;
          Class<?>[] p = m.getParameterTypes();
          for (int i = 0; i < p.length; i++) {
            if (p[i] == String.class) {
              strIndex = i;
              break;
            }
          }
          if (strIndex < 0) continue;
          final int idx = strIndex;
          HookEnv.hook(
              m,
              chain ->
                  GOOGLE_ASSISTANT_APP_FEATURE.equals(chain.getArg(idx)) && HookEnv.assistantGestures()
                      ? Boolean.TRUE
                      : chain.proceed());
        }
      }
      Class<?> qsOption =
          HookEnv.optionalClass(cl, "com.oplusos.systemui.common.feature.QSFeatureOption");
      if (qsOption != null) {
        Field support = HookEnv.field(qsOption, "isGoogleAssistantSupport");
        if (support != null
            && support.getType() == boolean.class
            && Modifier.isStatic(support.getModifiers())) {
          support.setBoolean(null, true);
          for (Method m : qsOption.getDeclaredMethods()) {
            if (!m.getName().equals("loadAppFeature") || Modifier.isAbstract(m.getModifiers()))
              continue;
            HookEnv.hook(
                m,
                chain -> {
                  Object r = chain.proceed();
                  if (HookEnv.assistantGestures()) {
                    try {
                      support.setBoolean(null, true);
                    } catch (Throwable ignored) {
                    }
                  }
                  return r;
                });
          }
        }
      }
    } catch (Throwable t) {
      HookEnv.error("SystemUI Google assistant app feature hooks failed", t);
    }
  }

  private static void hookAssistantTutorialState(ClassLoader cl) {
    try {
      Class<?> observer =
          HookEnv.optionalClass(cl, "com.oplus.systemui.shutdown.observer.AssistSettingObserver");
      if (observer != null) {
        for (Method m : observer.getDeclaredMethods()) {
          if (!m.getName().equals("onChange") || Modifier.isAbstract(m.getModifiers())) continue;
          HookEnv.hook(
              m,
              chain -> HookEnv.assistantGestures() ? null : chain.proceed());
        }
      }
      Class<?> manager = HookEnv.optionalClass(cl, "com.oplus.systemui.shutdown.AssistManagerImpl");
      if (manager != null) {
        for (Constructor<?> ctor : manager.getDeclaredConstructors()) {
          HookEnv.hook(
              ctor,
              chain -> {
                Object r = chain.proceed();
                if (!HookEnv.assistantGestures()) return r;
                Context ctx = null;
                if (!chain.getArgs().isEmpty() && chain.getArg(0) instanceof Context) {
                  ctx = (Context) chain.getArg(0);
                }
                if (ctx == null) ctx = appContext();
                if (ctx != null) {
                  try {
                    String stored =
                        Settings.Secure.getString(
                            ctx.getContentResolver(), SECURE_ASSISTANT_TUTORIAL);
                    int quick =
                        Settings.System.getInt(
                            ctx.getContentResolver(), SYSTEM_QUICK_TURN_ON_VOICE, 1);
                    String asst = Settings.Secure.getString(ctx.getContentResolver(), "assistant");
                    if ("0".equals(stored) && quick != 0 && asst != null && !asst.trim().isEmpty()) {
                      Settings.Secure.putInt(
                          ctx.getContentResolver(), SECURE_ASSISTANT_TUTORIAL, 1);
                    }
                  } catch (Throwable ignored) {
                  }
                }
                return r;
              });
        }
      }
    } catch (Throwable t) {
      HookEnv.error("SystemUI assistant tutorial state hooks failed", t);
    }
  }

  /**
   * ColorOS 17 native assistant route: scopes {@code FeatureOption.isExpRegion()} to true during
   * enabled {@code AssistManager.startAssist$1(Bundle)} calls so corner-swipe (type 1) and
   * power-key (type 6) invoke the default Google assistant natively, while Circle to Search
   * requests (types 8 / 1000) route directly to {@link SearchTrigger}.
   */
  private static void hookNativeAssistantRoute(ClassLoader cl, Class<?> assistManagerClass) {
    try {
      Field activityManagerField = HookEnv.field(assistManagerClass, "mActivityManager");
      List<Method> targets = new ArrayList<>();
      for (Method m : assistManagerClass.getDeclaredMethods()) {
        if (m.getName().equals("startAssist$1") && !Modifier.isAbstract(m.getModifiers()))
          targets.add(m);
      }
      if (targets.isEmpty()) {
        for (Method m : assistManagerClass.getDeclaredMethods()) {
          if (m.getName().equals("startAssist") && !Modifier.isAbstract(m.getModifiers()))
            targets.add(m);
        }
      }
      for (Method m : targets) {
        HookEnv.hook(
            m,
            chain -> {
              Object firstArg = chain.getArgs().isEmpty() ? null : chain.getArg(0);
              Bundle bundle = firstArg instanceof Bundle ? (Bundle) firstArg : null;
              int type = bundle != null ? bundle.getInt("invocation_type", 0) : 0;
              boolean enabled = isEnabledNativeInvocation(type);
              ArrayDeque<Boolean> frames = nativeAssistantRouteFrames.get();
              if (frames == null) {
                frames = new ArrayDeque<>();
                nativeAssistantRouteFrames.set(frames);
              }
              boolean outerEnabled = Boolean.TRUE.equals(frames.peekLast());
              frames.addLast(enabled || outerEnabled);
              try {
                if (enabled
                    && (type == INVOCATION_TYPE_CIRCLE_TO_SEARCH
                        || type == INVOCATION_TYPE_CIRCLE_TO_SEARCH_ALT)) {
                  if (type == INVOCATION_TYPE_CIRCLE_TO_SEARCH
                      && VisibleCircleBridge.usesDomesticBridge()
                      && VisibleCircleBridge.isGestureNavigation()) {
                    Context ctx = appContext();
                    if (ctx == null || !VisibleCircleBridge.permitsNow(ctx)) return null;
                    fireWithoutPilfer("AssistManager type=8");
                    return null;
                  } else {
                    ActivityManager am = null;
                    if (activityManagerField != null && chain.getThisObject() != null) {
                      Object v = activityManagerField.get(chain.getThisObject());
                      if (v instanceof ActivityManager) am = (ActivityManager) v;
                    }
                    if (am == null || am.getLockTaskModeState() == ActivityManager.LOCK_TASK_MODE_NONE) {
                      fireWithoutPilfer("AssistManager type=" + type);
                      return null;
                    }
                  }
                }
                return chain.proceed();
              } finally {
                frames.pollLast();
                if (frames.isEmpty()) nativeAssistantRouteFrames.remove();
              }
            });
      }

      Class<?> featureClass =
          HookEnv.optionalClass(cl, "com.oplusos.systemui.common.feature.FeatureOption");
      int expHooks = 0;
      if (featureClass != null) {
        for (Method m : featureClass.getDeclaredMethods()) {
          if (!m.getName().equals("isExpRegion")
              || Modifier.isAbstract(m.getModifiers())
              || !HookEnv.returnsBoolean(m)) continue;
          HookEnv.hook(
              m,
              chain -> {
                ArrayDeque<Boolean> frames = nativeAssistantRouteFrames.get();
                if (frames != null && Boolean.TRUE.equals(frames.peekLast())) return Boolean.TRUE;
                return chain.proceed();
              });
          expHooks++;
        }
      }
      HookEnv.info(
          "SystemUI native assistant route hooked (assist=" + targets.size() + " exp=" + expHooks + ")");
    } catch (Throwable t) {
      HookEnv.error("SystemUI native assistant route failed", t);
    }
  }

  private static boolean isEnabledNativeInvocation(int invocationType) {
    switch (invocationType) {
      case INVOCATION_TYPE_CORNER_ASSIST:
        return HookEnv.on(GoogleSettings.CORNER_ASSIST);
      case INVOCATION_TYPE_POWER_BUTTON:
        return HookEnv.on(GoogleSettings.POWER_KEY);
      case INVOCATION_TYPE_CIRCLE_TO_SEARCH:
      case INVOCATION_TYPE_CIRCLE_TO_SEARCH_ALT:
        return HookEnv.on(GoogleSettings.CTS);
      default:
        return false;
    }
  }

  private static void hookDomesticCircleBusinesses(ClassLoader cl) {
    for (String className :
        new String[] {
          "com.oplus.systemui.navigationbar.gesture.otherbusiness.SpeedChassistMainBusiness",
          "com.oplus.systemui.navigationbar.ocrscreen.OplusOcrScreenBusiness"
        }) {
      Class<?> cls = HookEnv.optionalClass(cl, className);
      if (cls == null) continue;
      for (Method m : cls.getDeclaredMethods()) {
        if (!m.getName().equals("onLongPressed") || Modifier.isAbstract(m.getModifiers())) continue;
        // Suppress only the duplicate handler for a handle press owned by our listener.
        HookEnv.hook(
            m,
            chain -> HookEnv.on(GoogleSettings.CTS) && VisibleCircleBridge.isRegistered()
                    && VisibleCircleBridge.isGestureNavigation()
                ? null : chain.proceed());
      }
    }
  }

  private static XposedInterface.Hooker oemTrigger(Method m) {
    boolean bool = HookEnv.returnsBoolean(m);
    String label = m.getName();
    return chain -> {
      if (!HookEnv.on(GoogleSettings.CTS)) return chain.proceed();
      if (chain.getThisObject() != null && controller == null) controller = chain.getThisObject();
      Object consumed = bool ? Boolean.TRUE : null;
      long now = SystemClock.elapsedRealtime();
      if (now - lastTrigger < 500L) return consumed;
      lastTrigger = now;
      trigger("OEM " + label);
      return consumed;
    };
  }

  private static void trigger(String source) {
    pilferPointers();
    SearchTrigger.schedule("SystemUI: " + source);
  }

  private static void pilferPointers() {
    try {
      Object monitor = cachedMonitor;
      if (monitor == null && monitorField != null) {
        boolean isStatic = Modifier.isStatic(monitorField.getModifiers());
        if (isStatic || controller != null) monitor = monitorField.get(isStatic ? null : controller);
      }
      if (monitor == null) return;
      try {
        if (forcePilfer != null) forcePilfer.invoke(monitor);
      } catch (Throwable ignored) {
      }
      Object inner = innerMonitorField == null ? null : innerMonitorField.get(monitor);
      if (inner != null && pilfer != null) pilfer.invoke(inner);
    } catch (Throwable t) {
      HookEnv.error("pilfer failed", t);
    }
  }

  /**
   * Global ROM: Circle to Search itself is native and follows {@code circle_to_search_enable_navi}
   * in Settings. Hook SystemUI's visible gesture bar for hold time and expanded touch area, plus
   * {@code OplusCircleToSearchManagerExImpl.startCircleToSearchWithNavHandle()} (reached by both
   * SystemUI's handle and Launcher's taskbar/hidden handle) for the launch delay.
   */
  @android.annotation.SuppressLint({
    "BlockedPrivateApi",
    "PrivateApi",
    "SoonBlockedPrivateApi",
    "DiscouragedPrivateApi"
  })
  static synchronized void installGlobalCts(ClassLoader cl) throws Exception {
    if (globalCtsInstalled) return;
    Class<?> handleClass =
        HookEnv.optionalClass(
            cl, "com.oplus.systemui.navigationbar.gesture.sidegesture.OplusNavigationHandle");
    if (handleClass == null) return;
    globalCtsInstalled = true;

    // 1. Hold time on SystemUI's visible gesture bar (used when the taskbar is off).
    Field detector = HookEnv.field(handleClass, "mGestureDetector");
    Field detectorOld = HookEnv.field(handleClass, "mGestureDetectorOld");
    Class<?> detectorClass =
        cl.loadClass("com.oplus.systemui.navigationbar.gesture.sidegesture.NavigationGestureDetector");
    Field longPress = HookEnv.field(detectorClass, "mLongPressThreshold");
    Field showPress = HookEnv.field(detectorClass, "mShowPressThresholds");
    if ((detector != null || detectorOld != null) && longPress != null) {
      HookEnv.hook(
          handleClass.getDeclaredMethod("handleValidTouchEvent", MotionEvent.class),
          chain -> {
            if (chain.getArg(0) instanceof MotionEvent e
                && e.getActionMasked() == MotionEvent.ACTION_DOWN) {
              int hold = HookEnv.setting(GoogleSettings.HOLD);
              int target = hold == 0 ? GoogleSettings.STOCK_HOLD_MS : hold;
              int show = Math.min(200, Math.max(50, target - 50));
              Object self = chain.getThisObject();
              for (Field f : new Field[] {detector, detectorOld}) {
                if (f == null) continue;
                Object d = f.get(self);
                if (d == null) continue;
                longPress.setInt(d, target);
                if (showPress != null) showPress.setInt(d, show);
              }
            }
            return chain.proceed();
          });
    }

    // 2. Launch delay for every gesture-bar entry point (SystemUI handle + Launcher taskbar/hidden handle).
    Class<?> manager =
        HookEnv.optionalClass(
            cl,
            "com.oplus.systemui.navigationbar.gesture.otherbusiness.circlesearch.OplusCircleToSearchManagerExImpl");
    if (manager != null) {
      Method startWithNavHandle = manager.getDeclaredMethod("startCircleToSearchWithNavHandle");
      startWithNavHandle.setAccessible(true);
      for (Method m : manager.getDeclaredMethods()) {
        if (m.getName().equals("onLongPressed")
            || m.getName().equals("interceptStartAssistInternal")) {
          HookEnv.deoptimize(m);
        }
      }
      Class<?> recentsCb =
          HookEnv.optionalClass(cl, manager.getName() + "$onLongPressed$2");
      if (recentsCb != null) {
        for (Method m : recentsCb.getDeclaredMethods()) {
          if (!Modifier.isAbstract(m.getModifiers()) && !Modifier.isNative(m.getModifiers()))
            HookEnv.deoptimize(m);
        }
      }
      HookEnv.hook(
          startWithNavHandle,
          chain -> {
            if (Boolean.TRUE.equals(DELAY_PASS.get())) return chain.proceed();
            int delay = HookEnv.setting(GoogleSettings.DELAY);
            if (delay <= 0) return chain.proceed();
            Object self = chain.getThisObject();
            if (self == null) return chain.proceed();
            Handler h = delayHandler;
            if (h == null) {
              h = new Handler(Looper.getMainLooper());
              delayHandler = h;
            }
            h.removeCallbacksAndMessages(null);
            h.postDelayed(
                () -> {
                  DELAY_PASS.set(Boolean.TRUE);
                  try {
                    startWithNavHandle.invoke(self);
                  } catch (Throwable t) {
                    HookEnv.error("delayed Circle to Search failed", t);
                  } finally {
                    DELAY_PASS.remove();
                  }
                },
                delay);
            return null;
          });
    }

    // 3. Expanded touch area on SystemUI's visible gesture bar.
    Class<?> sideDetector =
        HookEnv.optionalClass(
            cl, "com.oplus.systemui.navigationbar.gesture.sidegesture.SideGestureDetector");
    if (sideDetector != null) {
      Field mainHandlerField = HookEnv.field(sideDetector, "mMainHandler");
      Field animField = HookEnv.field(sideDetector, "mSideGestureHomeHandleAnimation");
      Method onMotion = sideDetector.getDeclaredMethod("onMotionEventImpl", MotionEvent.class, Map.class);
      if (animField != null) {
        Class<?> animClass = animField.getType();
        Field homeField = HookEnv.field(animClass, "mHome");
        Field sizeField = HookEnv.field(animClass, "mDisplaySize");
        Field cfgField = HookEnv.field(animClass, "mSideGestureConfiguration");
        Method bottomHeight =
            cfgField == null
                ? null
                : HookEnv.firstMethod(cfgField.getType(), "getBottomGestureAreaHeight");
        HookEnv.hook(
            onMotion,
            chain -> {
              if (!(chain.getArg(0) instanceof MotionEvent event)) return chain.proceed();
              int action = event.getActionMasked();
              if (action == MotionEvent.ACTION_DOWN) {
                areaNudge = NONE;
                int area = HookEnv.setting(GoogleSettings.AREA);
                Object anim = area > 0 ? animField.get(chain.getThisObject()) : null;
                Object home = anim != null && homeField != null ? homeField.get(anim) : null;
                Object size = anim != null && sizeField != null ? sizeField.get(anim) : null;
                if (home instanceof View view
                    && size instanceof Point p
                    && view.getWidth() > 0
                    && p.x > 0
                    && p.y > 0
                    && Settings.Secure.getInt(
                            view.getContext().getContentResolver(), SECURE_CTS_NAVI, 1)
                        == 1) {
                  float density = view.getResources().getDisplayMetrics().density;
                  float[] shift =
                      GoogleSettings.nudge(
                          event.getX(), event.getY(), p.x, p.y, view.getWidth(), density, area);
                  if (shift[0] != 0 || shift[1] != 0) {
                    // SideGestureDetector truncates y to int before comparing with bottom area height.
                    int bottom = 0;
                    Object cfg = cfgField != null ? cfgField.get(anim) : null;
                    if (cfg != null && bottomHeight != null) bottom = (int) bottomHeight.invoke(cfg);
                    if (bottom > 0 && (int) (event.getY() + shift[1]) < p.y - bottom)
                      shift[1] = (p.y - bottom + 1) - event.getY();
                    areaNudge = shift;
                  }
                }
              }
              float[] by = areaNudge;
              if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)
                areaNudge = NONE;
              if (by[0] == 0 && by[1] == 0) return chain.proceed();
              MotionEvent moved = MotionEvent.obtain(event);
              moved.offsetLocation(by[0], by[1]);
              try {
                return chain.proceed(new Object[] {moved, chain.getArg(1)});
              } finally {
                // onMotionEventImpl posts a lambda holding this MotionEvent to mMainHandler; recycle after it runs.
                Handler h =
                    mainHandlerField != null && mainHandlerField.get(chain.getThisObject()) instanceof Handler mh
                        ? mh
                        : null;
                if (h != null) h.post(moved::recycle);
                else moved.recycle();
              }
            });
      }
    }

    HookEnv.info("Circle to Search tuning ready");
  }

  private static void fireWithoutPilfer(String source) {
    long now = SystemClock.elapsedRealtime();
    if (now - lastTrigger < 800L) return;
    lastTrigger = now;
    SearchTrigger.schedule("SystemUI: " + source);
  }
}
