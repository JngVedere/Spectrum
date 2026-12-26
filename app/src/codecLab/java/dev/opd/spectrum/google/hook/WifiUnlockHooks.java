// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.PowerManager;
import dev.opd.spectrum.google.CrashGuard;
import dev.opd.spectrum.google.WifiUnlockPolicy;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Keeps the device unlocked and skips the lock screen while connected to a user-selected encrypted Wi-Fi.
 * system_server hooks TrustManagerService (never unlocking an already-locked device, BFU, Lockdown or 72h StrongAuth);
 * SystemUI hooks KeyguardViewMediator to skip showing keyguard while trusted and lock immediately if Wi-Fi drops asleep.
 */
final class WifiUnlockHooks {
  private WifiUnlockHooks() {}

  private static final String SYSTEMUI = "com.android.systemui";
  private static final String INVALID_SENTINEL = "";
  private static final String TRUSTED = "sys.spectrum.wifi.trusted";

  // system_server state
  private static final AtomicBoolean watchersStarted = new AtomicBoolean();
  private static final ConcurrentHashMap<Network, String> wifiTokens = new ConcurrentHashMap<>();
  private static volatile Set<String> activeTokens = Set.of();
  private static volatile String lastProp = "";
  private static volatile Object trustService;
  private static volatile Context trustContext;
  private static volatile Handler trustHandler;
  private static volatile Path systemUiGuardPath;
  private static volatile Method updateTrustMethod;
  private static volatile Field ctxFieldRef;
  private static volatile Field handlerFieldRef;
  private static volatile Field strongAuthField;
  private static volatile Method trustAllowedMethod;

  // SystemUI state
  private static volatile boolean uiInstalled;
  private static volatile boolean skippedByWifi;

  static void installSystem(ClassLoader cl) throws Exception {
    setTrustedProperty("0"); // Left over from before a soft reboot.
    if (HookEnv.property(WifiUnlockPolicy.PROP).isEmpty()) return;
    Class<?> tms = cl.loadClass("com.android.server.trust.TrustManagerService");
    Method onBoot = tms.getMethod("onBootPhase", int.class);
    Method aggTrusted = tms.getDeclaredMethod("aggregateIsTrusted", int.class);
    Method schedTimeout = tms.getDeclaredMethod("handleScheduleTrustedTimeout", int.class, boolean.class);
    Method updateTrust = tms.getDeclaredMethod("updateTrust", int.class, int.class);
    Field ctxField = HookEnv.field(tms, "mContext");
    Field handlerField = HookEnv.field(tms, "mHandler");
    Field strongField = HookEnv.field(tms, "mStrongAuthTracker");
    if (ctxField == null || handlerField == null || strongField == null) return;
    updateTrust.setAccessible(true);
    updateTrustMethod = updateTrust;
    ctxFieldRef = ctxField;
    handlerFieldRef = handlerField;
    strongAuthField = strongField;

    HookEnv.hook(onBoot, chain -> {
      Object res = chain.proceed();
      if ((Integer) chain.getArg(0) == 600) ensureWatchers(chain.getThisObject());
      return res;
    });

    HookEnv.hook(aggTrusted, chain -> {
      Object orig = chain.proceed();
      if (Boolean.TRUE.equals(orig)) return orig;
      if ((Integer) chain.getArg(0) != 0) return orig;
      ensureWatchers(chain.getThisObject());
      if (!trustedNow() || !isTrustAllowed(chain.getThisObject(), 0)) return orig;
      return Boolean.TRUE;
    });

    // Suppress only TrustManagerService's 4-hour trust timeout while on trusted Wi-Fi; 72h StrongAuth stays stock.
    HookEnv.hook(schedTimeout, chain -> {
      if ((Integer) chain.getArg(0) == 0 && trustedNow() && isTrustAllowed(chain.getThisObject(), 0)) return null;
      return chain.proceed();
    });

    HookEnv.info("Wifi unlock ready");
  }

  private static void ensureWatchers(Object self) {
    if (self == null || !watchersStarted.compareAndSet(false, true)) return;
    try {
      trustService = self;
      trustContext = (Context) ctxFieldRef.get(self);
      trustHandler = (Handler) handlerFieldRef.get(self);
      if (!registerWatchers(trustContext)) watchersStarted.set(false); // Connectivity isn't up yet: the next check tries again.
    } catch (Throwable t) {
      HookEnv.error("Wifi unlock init failed", t);
      clearAll();
    }
  }

  @SuppressLint("MissingPermission") // Runs as system_server.
  private static boolean registerWatchers(Context ctx) {
    ConnectivityManager cm = ctx == null ? null : ctx.getSystemService(ConnectivityManager.class);
    if (cm == null) return false;
    lastProp = HookEnv.property(WifiUnlockPolicy.PROP);
    try {
      NetworkRequest req = new NetworkRequest.Builder()
          .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
          .build();
      cm.registerNetworkCallback(req, new ConnectivityManager.NetworkCallback(
          ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO) {
        @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
          try {
            updateNetwork(network, caps);
          } catch (Throwable t) {
            clearAll();
          }
        }

        @Override public void onLost(Network network) {
          forget(network);
        }

        @Override public void onUnavailable() {
          clearAll();
        }
      });
    } catch (Throwable t) {
      HookEnv.error("Wifi unlock callback failed", t);
      clearAll();
    }

    try {
      ctx.registerReceiver(new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
          int state = intent.getIntExtra(WifiManager.EXTRA_WIFI_STATE, WifiManager.WIFI_STATE_UNKNOWN);
          if (state == WifiManager.WIFI_STATE_DISABLING || state == WifiManager.WIFI_STATE_DISABLED) clearAll();
        }
      }, new IntentFilter(WifiManager.WIFI_STATE_CHANGED_ACTION));
    } catch (Throwable t) {
      HookEnv.error("Wifi unlock receiver failed", t);
    }

    try {
      Method addCb = Class.forName("android.os.SystemProperties").getMethod("addChangeCallback", Runnable.class);
      addCb.invoke(null, (Runnable) () -> {
        String now = HookEnv.property(WifiUnlockPolicy.PROP);
        if (!now.equals(lastProp)) {
          lastProp = now;
          requestUpdateTrust();
        }
      });
    } catch (Throwable t) {
      HookEnv.error("Wifi unlock property watcher failed", t);
    }
    return true;
  }

  private static synchronized void forget(Network network) {
    wifiTokens.remove(network);
    recomputeActiveTokens();
  }

  private static synchronized void updateNetwork(Network network, NetworkCapabilities caps) {
    if (network == null) return;
    String tok = tokenFrom(caps);
    wifiTokens.put(network, tok == null ? INVALID_SENTINEL : tok);
    recomputeActiveTokens();
  }

  private static String tokenFrom(NetworkCapabilities caps) {
    if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return null;
    Object ti = caps.getTransportInfo();
    if (!(ti instanceof WifiInfo info)) return null;
    return WifiUnlockPolicy.token(info.getSSID(), info.getBSSID(), info.getCurrentSecurityType());
  }

  private static synchronized void clearAll() {
    wifiTokens.clear();
    if (!activeTokens.isEmpty()) {
      activeTokens = Set.of();
      requestUpdateTrust();
    }
  }

  private static synchronized void recomputeActiveTokens() {
    Set<String> next;
    if (wifiTokens.isEmpty()) {
      next = Set.of();
    } else {
      Set<String> valid = new HashSet<>();
      boolean failClosed = false;
      for (String tok : wifiTokens.values()) {
        // Fail closed if any active Wi-Fi interface is open, WEP, OWE, or redacted.
        if (tok.isEmpty()) {
          failClosed = true;
          break;
        }
        valid.add(tok);
      }
      next = failClosed ? Set.of() : Collections.unmodifiableSet(valid);
    }
    Set<String> prev = activeTokens;
    activeTokens = next;
    if (!prev.equals(next)) requestUpdateTrust();
  }

  /** Tells SystemUI that the trust comes from Wi-Fi: Smart Lock and the other trust agents keep their normal lock screen. */
  private static void setTrustedProperty(String value) {
    try {
      Class.forName("android.os.SystemProperties").getMethod("set", String.class, String.class).invoke(null, TRUSTED, value);
    } catch (Throwable t) {
      HookEnv.error("Wifi unlock state not saved", t);
    }
  }

  private static void requestUpdateTrust() {
    Object tms = trustService;
    Handler handler = trustHandler;
    Method update = updateTrustMethod;
    if (tms == null || handler == null || update == null) return;
    handler.post(() -> {
      try {
        setTrustedProperty(trustedNow() ? "1" : "0");
        update.invoke(tms, 0, 0);
      } catch (Throwable t) {
        HookEnv.error("Wifi unlock updateTrust failed", t);
      }
    });
  }

  private static boolean configured() {
    return !WifiUnlockPolicy.parseTokens(HookEnv.property(WifiUnlockPolicy.PROP)).isEmpty();
  }

  private static boolean trustedNow() {
    Set<String> current = activeTokens;
    if (current.isEmpty()) return false;
    List<String> saved = WifiUnlockPolicy.parseTokens(HookEnv.property(WifiUnlockPolicy.PROP));
    if (saved.isEmpty()) return false;
    // Every connected Wi-Fi must be trusted so make-before-break onto an untrusted AP drops trust immediately.
    for (String tok : current) if (!saved.contains(tok)) return false;
    return !systemUiPaused();
  }

  /** If SystemUI hooks were paused by CrashGuard, also revoke Wi-Fi trust so lock screen behavior stays consistent. */
  private static boolean systemUiPaused() {
    Context ctx = trustContext;
    String apk = HookEnv.moduleApk();
    if (ctx == null || apk == null) return false;
    try {
      Path file = systemUiGuardPath;
      if (file == null) {
        String dir = ctx.getPackageManager().getApplicationInfo(SYSTEMUI, 0).deviceProtectedDataDir;
        if (dir == null) return false;
        file = Path.of(dir, CrashGuard.FILE);
        systemUiGuardPath = file;
      }
      if (!Files.exists(file)) return false;
      String stored = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
      return CrashGuard.paused(stored, apk);
    } catch (Throwable t) {
      return true; // Guard file exists or could not be checked safely: fail closed.
    }
  }

  private static boolean isTrustAllowed(Object tms, int userId) {
    try {
      Object tracker = strongAuthField.get(tms);
      if (tracker == null) return false;
      Method m = trustAllowedMethod;
      if (m == null) {
        m = tracker.getClass().getMethod("isTrustAllowedForUser", int.class);
        m.setAccessible(true);
        trustAllowedMethod = m;
      }
      return Boolean.TRUE.equals(m.invoke(tracker, userId));
    } catch (Throwable t) {
      return false;
    }
  }

  // ---- SystemUI (KeyguardViewMediator) ----

  static synchronized boolean installSystemUi(ClassLoader cl) throws Exception {
    if (uiInstalled || HookEnv.property(WifiUnlockPolicy.PROP).isEmpty()) return false;
    Class<?> kvm = HookEnv.optionalClass(cl, "com.android.systemui.keyguard.KeyguardViewMediator");
    if (kvm == null) return false;
    Method doKeyguard = kvm.getDeclaredMethod("doKeyguardLocked", Bundle.class, boolean.class);
    Method notifyTrust = kvm.getDeclaredMethod("notifyTrustedChangedLocked", boolean.class);
    Method notifyLockNow = kvm.getDeclaredMethod("notifyLockNowCallback");
    Method setPendingLock = kvm.getDeclaredMethod("setPendingLock", boolean.class);
    Field userField = HookEnv.field(kvm, "mSelectedUserInteractor");
    Field lpuField = HookEnv.field(kvm, "mLockPatternUtils");
    Field umField = HookEnv.field(kvm, "mUpdateMonitor");
    Field pmField = HookEnv.field(kvm, "mPM");
    Field showingField = HookEnv.field(kvm, "mShowing");
    if (userField == null || lpuField == null || umField == null || pmField == null || showingField == null) return false;
    doKeyguard.setAccessible(true);
    notifyLockNow.setAccessible(true);
    setPendingLock.setAccessible(true);
    uiInstalled = true;

    HookEnv.hook(doKeyguard, chain -> {
      Object self = chain.getThisObject();
      boolean skip = false;
      try {
        // With options (forced lock, user switch, hub) the original must run.
        skip = chain.getArg(0) == null && canSkip(userField.get(self), lpuField.get(self), umField.get(self));
        if (skip) {
          setPendingLock.invoke(self, false);
          notifyLockNow.invoke(self);
        }
      } catch (Throwable t) {
        skip = false;
        HookEnv.error("Wifi unlock check failed", t);
      }
      skippedByWifi = skip;
      return skip ? null : chain.proceed();
    });

    // If trusted Wi-Fi drops while the screen is asleep and keyguard was skipped, lock immediately.
    HookEnv.hook(notifyTrust, chain -> {
      Object res = chain.proceed();
      try {
        boolean trusted = Boolean.TRUE.equals(chain.getArg(0));
        if (!trusted && skippedByWifi) {
          Object self = chain.getThisObject();
          boolean showing = showingField.getBoolean(self);
          PowerManager pm = (PowerManager) pmField.get(self);
          if (!showing && pm != null && !pm.isInteractive()) {
            skippedByWifi = false;
            doKeyguard.invoke(self, null, true);
          }
        }
      } catch (Throwable t) {
        HookEnv.error("Wifi unlock asleep relock failed", t);
      }
      return res;
    });

    HookEnv.info("Wifi unlock SystemUI ready");
    return true;
  }

  private static boolean canSkip(Object users, Object lockPattern, Object monitor) throws ReflectiveOperationException {
    if (!configured() || !"1".equals(HookEnv.property(TRUSTED))) return false;
    if ((Integer) users.getClass().getMethod("getSelectedUserId").invoke(users) != 0) return false;
    // Asked directly: after a remote or manual lockdown the lost trust reaches SystemUI later than the lock itself.
    if ((Integer) lockPattern.getClass().getMethod("getStrongAuthForUser", int.class).invoke(lockPattern, 0) != 0) return false;
    Object strong = monitor.getClass().getMethod("getStrongAuthTracker").invoke(monitor);
    if (!(Boolean) strong.getClass().getMethod("hasUserAuthenticatedSinceBoot").invoke(strong)) return false;
    // Also false while a SIM PIN is asked for.
    return (Boolean) monitor.getClass().getMethod("getUserHasTrust", int.class).invoke(monitor, 0);
  }
}
