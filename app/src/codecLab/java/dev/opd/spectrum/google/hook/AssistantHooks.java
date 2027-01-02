// SPDX-License-Identifier: GPL-3.0-only
// Adapted from ColorCTS HotwordPermHooker, PowerKeyAssistHooker and SystemConfig
// (MIT, see THIRD_PARTY_LICENSE_COLORCTS.txt).
package dev.opd.spectrum.google.hook;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.os.*;
import android.provider.Settings;
import dev.opd.spectrum.Firmware;
import dev.opd.spectrum.google.GoogleSettings;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;

/**
 * system_server fixes for a Google app installed as an ordinary app on China ColorOS: "Hey Google"
 * permissions and voice service, and holding the power button for the assistant.
 */
final class AssistantHooks {
  private AssistantHooks() {}

  private static final String GSA = ContextualSearchHooks.GSA;
  private static final int PER_USER_RANGE = 100000;

  // ---- Hey Google ----

  /**
   * Hotword detection needs signature|privileged permissions that Android never grants a /data/app
   * install. Report them as granted to the Google app only.
   */
  private static final Set<String> HOTWORD_PERMISSIONS =
      new HashSet<>(
          Arrays.asList(
              "android.permission.CAPTURE_AUDIO_HOTWORD",
              "android.permission.MANAGE_HOTWORD_DETECTION",
              "android.permission.MANAGE_SOUND_TRIGGER",
              "android.permission.MANAGE_VOICE_KEYPHRASES",
              "android.permission.SOUND_TRIGGER_RUN_IN_BATTERY_SAVER",
              "android.permission.CAPTURE_AUDIO_OUTPUT"));

  private static volatile int gsaAppId = -1;
  private static volatile boolean grantLogged;

  static void installHotword(ClassLoader cl) {
    int count = 0;
    for (String n :
        new String[] {
          "com.android.server.pm.permission.PermissionManagerService",
          "com.android.server.pm.permission.PermissionManagerService$PermissionManagerServiceInternalImpl",
          "com.android.server.pm.permission.PermissionManagerServiceImpl"
        }) {
      Class<?> c = HookEnv.optionalClass(cl, n);
      if (c == null) continue;
      for (Method m : c.getDeclaredMethods()) {
        if (!(m.getName().equals("checkPermission") || m.getName().equals("checkUidPermission"))
            || m.getReturnType() != int.class
            || !Arrays.asList(m.getParameterTypes()).contains(String.class)) continue;
        boolean uidVariant = m.getName().equals("checkUidPermission");
        HookEnv.hook(
            m,
            chain -> {
              List<Object> args = chain.getArgs();
              String perm = null;
              for (Object a : args) if (a instanceof String && HOTWORD_PERMISSIONS.contains(a)) perm = (String) a;
              if (perm == null || !HookEnv.on(GoogleSettings.HOTWORD)) return chain.proceed();
              boolean isGsa = args.contains(GSA);
              if (!isGsa && uidVariant && !args.isEmpty() && args.get(0) instanceof Integer) {
                int uid = (Integer) args.get(0);
                isGsa = uid >= 0 && uid % PER_USER_RANGE == gsaAppId();
              }
              if (!isGsa) return chain.proceed();
              if (!grantLogged) {
                grantLogged = true;
                HookEnv.info("granting hotword permissions to the Google app");
              }
              return 0; // PERMISSION_GRANTED
            });
        count++;
      }
    }
    HookEnv.info("hotword permission hooks: " + count);

    // Keep Google as the voice interactor. findAvailInteractor() only accepts system apps, so at
    // boot Android calls setCurInteractor(null); keep the selected assistant when it's Google's.
    Class<?> stub =
        HookEnv.optionalClass(
            cl,
            "com.android.server.voiceinteraction.VoiceInteractionManagerService$VoiceInteractionManagerServiceStub");
    if (stub != null)
      for (Method m : stub.getDeclaredMethods())
        if (m.getName().equals("setCurInteractor"))
          HookEnv.hook(
              m,
              chain -> {
                if (!HookEnv.on(GoogleSettings.HOTWORD) || chain.getArg(0) != null)
                  return chain.proceed();
                Object user = chain.getArgs().size() > 1 ? chain.getArg(1) : null;
                if (!(user instanceof Integer)) return chain.proceed();
                ComponentName keep = googleAssistant((Integer) user);
                if (keep == null) return chain.proceed();
                HookEnv.info("keeping Google as the voice interactor for user " + user);
                Object[] args = chain.getArgs().toArray();
                args[0] = keep;
                return chain.proceed(args);
              });

    // After boot, restore voice_interaction_service from the selected assistant if Android cleared it.
    Class<?> ams = HookEnv.optionalClass(cl, "com.android.server.am.ActivityManagerService");
    if (ams != null)
      for (Method m : HookEnv.methods(ams, "finishBooting"))
        HookEnv.hook(
            m,
            chain -> {
              Object r = chain.proceed();
              scheduleVoiceServiceRestore();
              return r;
            });
  }

  private static volatile long heardByGoogle = -10_000;

  /**
   * With the screen on, Google's detector and OPPO's engine both hear the phrase, and OPPO's request (0.2 s later) opened
   * the assistant a second time. Drops it if Google has just accepted the phrase; if Google refused the voice, it stays.
   */
  static void installOneAnswer(ClassLoader cl) throws ReflectiveOperationException {
    Class<?> detector = cl.loadClass("com.android.server.voiceinteraction.SoftwareTrustedHotwordDetectorSession");
    Field listening = detector.getDeclaredField("mPerformingSoftwareHotwordDetection");
    listening.setAccessible(true);
    Class<?> callback = cl.loadClass(detector.getName() + "$1");
    Field outer = callback.getDeclaredField("this$0");
    outer.setAccessible(true);
    Method detected =
        callback.getDeclaredMethod("onDetected", Class.forName("android.service.voice.HotwordDetectedResult"));
    Method launch =
        cl.loadClass("com.android.server.search.SearchManagerService")
            .getDeclaredMethod("launchAssist", int.class, Bundle.class);
    HookEnv.hook(detected, chain -> {
      if (listening.getBoolean(outer.get(chain.getThisObject()))) heardByGoogle = SystemClock.elapsedRealtime();
      return chain.proceed();
    });
    HookEnv.hook(launch, chain -> {
      Bundle how = (Bundle) chain.getArg(1);
      if (how == null || !how.getBoolean(WakeWordHooks.ACTION)
          || SystemClock.elapsedRealtime() - heardByGoogle > 2000) return chain.proceed();
      HookEnv.info("wake word already answered by Google");
      return null;
    });
    HookEnv.info("Hey Google single answer ready");
  }

  private static boolean restoreScheduled;

  private static synchronized void scheduleVoiceServiceRestore() {
    if (restoreScheduled) return;
    restoreScheduled = true;
    HandlerThread t = new HandlerThread("SpectrumGoogle-boot");
    t.start();
    new Handler(t.getLooper())
        .postDelayed(
            () -> {
              try {
                if (!HookEnv.on(GoogleSettings.HOTWORD)) return;
                Context c = HookEnv.systemContext();
                if (c == null) return;
                ContentResolver cr = c.getContentResolver();
                String cur = Settings.Secure.getString(cr, "voice_interaction_service");
                String assistant = Settings.Secure.getString(cr, "assistant");
                if ((cur == null || cur.isEmpty())
                    && assistant != null
                    && assistant.startsWith(GSA + "/")) {
                  Settings.Secure.putString(cr, "voice_interaction_service", assistant);
                  HookEnv.info("restored voice_interaction_service to Google's assistant");
                }
              } catch (Throwable e) {
                HookEnv.error("voice service restore failed", e);
              } finally {
                t.quitSafely();
              }
            },
            3000);
  }

  private static ComponentName googleAssistant(int user) {
    try {
      Context c = HookEnv.systemContext();
      if (c == null) return null;
      String assistant =
          (String)
              Settings.Secure.class
                  .getMethod("getStringForUser", ContentResolver.class, String.class, int.class)
                  .invoke(null, c.getContentResolver(), "assistant", user);
      ComponentName cn = assistant == null ? null : ComponentName.unflattenFromString(assistant);
      return cn != null && cn.getPackageName().equals(GSA) ? cn : null;
    } catch (Throwable t) {
      return null;
    }
  }

  /** The Google app's appId from packages.list (readable by system_server); retried until found. */
  private static int gsaAppId() {
    if (gsaAppId >= 0) return gsaAppId;
    try (BufferedReader r = new BufferedReader(new FileReader("/data/system/packages.list"))) {
      for (String line; (line = r.readLine()) != null; )
        if (line.startsWith(GSA + " ")) {
          String[] p = line.split(" ");
          if (p.length > 1 && p[1].matches("\\d+")) gsaAppId = Integer.parseInt(p[1]) % PER_USER_RANGE;
          break;
        }
    } catch (Throwable ignored) {
    }
    return gsaAppId;
  }

  // ---- Keep the Google app awake ----

  private static volatile boolean keptLogged;
  private static volatile Method packageName;

  /**
   * ColorOS's Hans freezer freezes background apps, and it freezes the Google app's processes too,
   * including :interactor, which hosts the voice interaction and hotword detection services. A
   * frozen interactor can't hear "Hey Google" or open the assistant from the power button. Hans
   * freezes through HansCGroup.hansFreezeLocked(OplusHansPackage, reason), which returns whether the
   * freeze happened and marks nothing frozen when it doesn't, a path Hans already handles. Refuse
   * it for the Google app only, while "Hey Google" or the power-button switch is on. Other apps and
   * Android's own cached-app freezer are untouched.
   */
  static void installKeepAwake(ClassLoader cl) {
    Class<?> cgroup = HookEnv.optionalClass(cl, "com.android.server.hans.freeze.HansCGroup");
    if (cgroup == null) {
      HookEnv.info("Hans freezer not found; Google app freezing not changed");
      return;
    }
    int n = 0;
    for (Method m : cgroup.getDeclaredMethods()) {
      if (!m.getName().equals("hansFreezeLocked")
          || m.getReturnType() != boolean.class
          || m.getParameterCount() < 1) continue;
      HookEnv.hook(
          m,
          chain -> {
            if (!usesVoice()) return chain.proceed();
            if (!GSA.equals(hansPackageName(chain.getArg(0)))) return chain.proceed();
            if (!keptLogged) {
              keptLogged = true;
              HookEnv.info("kept the Google app from being frozen by ColorOS (reason: "
                  + (chain.getArgs().size() > 1 ? chain.getArg(1) : "?") + ")");
            }
            return false;
          });
      n++;
    }
    HookEnv.info("keep-Google-awake hooks: " + n);
  }

  /** A switch that needs Google's voice process is on. */
  static boolean usesVoice() {
    return HookEnv.on(GoogleSettings.HOTWORD)
        || HookEnv.on(GoogleSettings.POWER_KEY)
        || HookEnv.on(GoogleSettings.CORNER_ASSIST);
  }

  private static String hansPackageName(Object hansPackage) {
    if (hansPackage == null) return null;
    try {
      Method m = packageName;
      if (m == null) {
        m = hansPackage.getClass().getMethod("getPkgName");
        packageName = m;
      }
      return (String) m.invoke(hansPackage);
    } catch (Throwable t) {
      return null;
    }
  }

  // ---- Power button ----

  private static Field breenoFlag, hasGoogleFlag;

  /**
   * PhoneWindowManagerExtImpl.startSpeech() opens the system assistant only when the Breeno flag is
   * off and the Google app is a system app. Override both for that call only. ColorOS SystemUI also
   * drops power-button assist requests (invocation type 6), so show the voice session directly.
   */
  static void installPowerKey(ClassLoader cl) {
    Class<?> ext = HookEnv.optionalClass(cl, "com.android.server.policy.PhoneWindowManagerExtImpl");
    if (ext != null) {
      breenoFlag = HookEnv.field(ext, "mSpeechAsssistForBreeno", "mSpeechAssistForBreeno");
      hasGoogleFlag = HookEnv.field(ext, "mhasGoogleAssistant", "mHasGoogleAssistant");
      int n = 0;
      for (Method m : ext.getDeclaredMethods())
        if (m.getName().equals("startSpeech")) {
          HookEnv.hook(m, AssistantHooks::startSpeech);
          n++;
        }
      HookEnv.info(
          "power-key hooks=" + n + " breeno=" + (breenoFlag != null) + " google=" + (hasGoogleFlag != null));
    } else HookEnv.info("PhoneWindowManagerExtImpl not found");

    Class<?> pwm = HookEnv.optionalClass(cl, "com.android.server.policy.PhoneWindowManager");
    if (pwm != null)
      for (Method m : pwm.getDeclaredMethods())
        if (m.getName().equals("launchAssistAction") && m.getParameterCount() == 6)
          HookEnv.hook(m, AssistantHooks::launchAssist);
    try {
      installQuietHold(cl);
    } catch (Throwable t) {
      HookEnv.error("power hold stays visible to other apps", t);
    }
  }

  /**
   * ColorOS writes "PowerKey:onLongPress" to the log before it opens the assistant. Apps such as
   * OpdCTS wait for that line and call Gemini a second time, which can leave it not listening. Take
   * the same step without the line.
   */
  private static void installQuietHold(ClassLoader cl) throws Exception {
    Class<?> monitor = Class.forName("com.android.server.policy.SinglePowerKeyMonitor", false, cl);
    Class<?> rule = Class.forName(monitor.getName() + "$OplusPowerKeyRule", false, cl);
    Method hold = rule.getDeclaredMethod("onLongPress", long.class);
    Field outer = null;
    for (Field f : rule.getDeclaredFields()) if (f.getType() == monitor) outer = f;
    Field others = HookEnv.field(monitor, "mPowerKeyMonitors");
    Field gestures = HookEnv.field(monitor, "mGestureMonitor");
    Field policy = HookEnv.field(monitor, "mInputExt");
    if (outer == null || others == null || gestures == null || policy == null)
      throw new NoSuchFieldException("SinglePowerKeyMonitor");
    outer.setAccessible(true);
    Field owner = outer;
    Class<?> other = Class.forName(monitor.getName() + "$PowerKeyMonitor", false, cl);
    Method intercept = other.getMethod("interceptOnLongPress", long.class, rule);
    Method told = other.getMethod("onLongPress", long.class, rule);
    intercept.setAccessible(true);
    told.setAccessible(true);
    Method underWater = gestures.getType().getMethod("isUnderWaterCamera");
    Method window = policy.getType().getDeclaredMethod("getPhoneWindowManagerExt");
    window.setAccessible(true);
    Method speech = window.getReturnType().getMethod("sendSpeechMessage", Long.class);
    HookEnv.hook(
        hold,
        chain -> {
          if (!HookEnv.on(GoogleSettings.POWER_KEY)) return chain.proceed();
          Object self = owner.get(chain.getThisObject());
          Object camera = gestures.get(self);
          if ((camera != null && Boolean.TRUE.equals(underWater.invoke(camera)))
              || "true".equals(HookEnv.property("persist.sys.custom.enable.powerkeybroadcast")))
            return chain.proceed();
          Object time = chain.getArg(0);
          List<?> list = (List<?>) others.get(self);
          synchronized (list) {
            // Holding the button to power off, and the security lock, come first as in ColorOS.
            boolean taken = false;
            for (Object o : list) taken |= (Boolean) intercept.invoke(o, time, chain.getThisObject());
            if (taken) return null;
            for (Object o : list) told.invoke(o, time, chain.getThisObject());
            speech.invoke(window.invoke(policy.get(self)), time);
          }
          return null;
        });
    for (Method m : HookEnv.methods(rule, "onKeyGesture")) HookEnv.deoptimize(m);
    HookEnv.info("power hold ready");
  }

  /**
   * ColorOS already waits 200 ms for a second press and then opens its wallet, but only while the
   * wallet app says so. Say so while Spectrum's switch is on, and open the chosen app instead.
   */
  static void installDoublePress(ClassLoader cl) throws Exception {
    Class<?> wallet = Class.forName("com.android.server.policy.OplusWalletController", false, cl);
    Method state = wallet.getDeclaredMethod("getWalletSwitchState");
    Method start = wallet.getDeclaredMethod("startWallet", boolean.class);
    HookEnv.hook(state, chain -> doublePressApp() != null ? 1 : chain.proceed());
    HookEnv.hook(
        start,
        chain -> {
          Intent app = doublePressApp();
          if (app == null) return chain.proceed();
          if (Boolean.TRUE.equals(chain.getArg(0))) open(app); // false during setup
          return null;
        });
    // The getter is one field read, so compiled callers may have inlined it.
    Class<?> ext = Class.forName("com.android.server.policy.PhoneWindowManagerExtImpl", false, cl);
    for (String n :
        new String[] {
          "overrideInterceptKeyBeforeQueueing",
          "enqueuePowerKeyDownEvent",
          "sendCheckWalletMessage",
          "sendGoToSleepDelayMessage"
        }) for (Method m : HookEnv.methods(ext, n)) HookEnv.deoptimize(m);
    if (!Firmware.china()) { // The global ROM also asks whether it has that wallet at all.
      HookEnv.hook(
          wallet.getDeclaredMethod("isQuickLaunchSupport"),
          chain -> doublePressApp() != null ? true : chain.proceed());
      for (String n : new String[] {"oplusInterceptPowerKeyUp", "notifyPowerKeyUpForSystemApp"})
        for (Method m : HookEnv.methods(ext, n)) HookEnv.deoptimize(m);
    }
    HookEnv.info("Power double press ready");
  }

  private static Intent doublePressApp() {
    if (!"1".equals(HookEnv.property("persist.spectrum.power.double"))) return null;
    return launcher(HookEnv.property("persist.spectrum.power.app"));
  }

  /** What opens an app, or null if it can't be opened now. */
  static Intent launcher(String pkg) {
    return launcher(HookEnv.systemContext(), pkg);
  }

  static Intent launcher(Context context, String pkg) {
    if (context == null || pkg.isEmpty()) return null;
    Intent intent = context.getPackageManager().getLaunchIntentForPackage(pkg);
    return intent != null && HookEnv.canOpen(context, intent.setPackage(pkg)) ? intent : null;
  }

  static void open(Intent intent) {
    try {
      Context c = HookEnv.systemContext();
      Object bar = c.getSystemService(android.app.StatusBarManager.class);
      bar.getClass().getMethod("collapsePanels").invoke(bar);
      Context.class
          .getMethod("startActivityAsUser", android.content.Intent.class, UserHandle.class)
          .invoke(c, intent, UserHandle.class.getField("CURRENT").get(null));
    } catch (Throwable t) {
      HookEnv.error("could not open " + intent.getPackage(), t);
    }
  }

  private static Object startSpeech(io.github.libxposed.api.XposedInterface.Chain chain)
      throws Throwable {
    Object self = chain.getThisObject();
    if (!HookEnv.on(GoogleSettings.POWER_KEY) || self == null || !HookEnv.hasAssistant(HookEnv.systemContext()))
      return chain.proceed();
    Field b = breenoFlag, g = hasGoogleFlag;
    Boolean oldB = b == null ? null : b.getBoolean(self);
    Boolean oldG = g == null ? null : g.getBoolean(self);
    if (b != null) b.setBoolean(self, false);
    if (g != null) g.setBoolean(self, true);
    try {
      return chain.proceed();
    } finally {
      if (oldB != null) b.setBoolean(self, oldB);
      if (oldG != null) g.setBoolean(self, oldG);
    }
  }

  /** launchAssistAction(hint, deviceId, displayId, eventTime, invocationType, launchMode). */
  private static Object launchAssist(io.github.libxposed.api.XposedInterface.Chain chain)
      throws Throwable {
    Object type = chain.getArg(4);
    if (!HookEnv.on(GoogleSettings.POWER_KEY) || !Integer.valueOf(6).equals(type))
      return chain.proceed();
    boolean shown = false;
    try {
      Object vims =
          Class.forName("com.android.internal.app.IVoiceInteractionManagerService$Stub")
              .getMethod("asInterface", IBinder.class)
              .invoke(null, SearchTrigger.service("voiceinteraction"));
      Method show = null;
      for (Method m : vims.getClass().getMethods())
        if (m.getName().equals("showSessionForActiveService")) show = m;
      if (show == null) throw new NoSuchMethodException("showSessionForActiveService");
      Bundle args = new Bundle();
      args.putInt("invocation_type", 6);
      Object time = chain.getArg(3);
      args.putLong("android.intent.extra.TIME", time instanceof Long ? (Long) time : 0L);
      Object hint = chain.getArg(0);
      if (hint instanceof String) args.putBoolean((String) hint, true);
      long token = Binder.clearCallingIdentity();
      try {
        // sourceFlags 4 = VoiceInteractionSession.SHOW_SOURCE_ASSIST_GESTURE
        shown = Boolean.TRUE.equals(HookEnv.invokeFlexible(show, vims, args, 4));
      } finally {
        Binder.restoreCallingIdentity(token);
      }
    } catch (Throwable t) {
      HookEnv.error("power-key assistant session failed", t);
    }
    return shown ? null : chain.proceed();
  }
}
