// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.accounts.Account;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.database.Cursor;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.provider.Telephony;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import dev.opd.spectrum.PhoneLinkPolicy;
import dev.opd.spectrum.google.GoogleSettings;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

/**
 * com.android.bluetooth: enables standard HFP Client (16), PBAP Client (17), and MAP Client (18)
 * ONLY for user-chosen paired phones, while blocking AOSP MapClientContent's blanket Threads deletion.
 */
final class PhoneLinkHooks {
  private PhoneLinkHooks() {}

  static final String PKG = "com.android.bluetooth";
  static final String INCALLUI = "com.android.incallui";
  private static final String HFP_SERVICE = "com.android.bluetooth.hfpclient.HfpClientConnectionService";
  private static final String[] IPHONE_LABEL_NAMES = {
    "ios_from_iphone", "answered_on_iphone", "can_not_hold_iphone_call", "disconnected_on_iphone"
  };

  // After the link is encrypted, before the stack closes a link without channels (4 s).
  private static final long INCOMING_DELAY_MS = 1000;

  // From call mode until the recording has stopped; measured 0.1 s.
  private static final long MIC_RELEASE_MS = 300;

  // com.android.bluetooth only.
  private static final AtomicInteger routeTurn = new AtomicInteger();
  private static volatile boolean routing;

  // system_server only. inCall changes under the detector's lock.
  private static final long REOPEN_MS = 3000, GAP_MS = 1000;
  private static volatile boolean reopened;
  private static volatile AtomicInteger audioMode;
  private static volatile Object hotword;
  private static volatile boolean inCall;

  // com.android.incallui only.
  private static volatile int[] incallIds;

  static void install(ClassLoader cl) throws Exception {
    // Resolve every class, method, and field first so a signature mismatch leaves Bluetooth 100% stock.
    Method hfpEnabled = cl.loadClass("com.android.bluetooth.hfpclient.HeadsetClientService").getDeclaredMethod("isEnabled");
    Method okToConnect = cl.loadClass("com.android.bluetooth.hfpclient.HeadsetClientStateMachine")
        .getDeclaredMethod("okToConnect", BluetoothDevice.class);
    Method pbapEnabled = cl.loadClass("com.android.bluetooth.pbapclient.PbapClientService").getDeclaredMethod("isEnabled");
    Class<?> mapService = cl.loadClass("com.android.bluetooth.mapclient.MapClientService");
    Method mapEnabled = mapService.getDeclaredMethod("isEnabled");
    Method mapConnect = mapService.getDeclaredMethod("connect", BluetoothDevice.class);

    Class<?> config = cl.loadClass("com.android.bluetooth.btservice.Config");
    Method configInit = config.getDeclaredMethod("init", Context.class);
    Method setProfileEnabled = config.getDeclaredMethod("setProfileEnabled", int.class, boolean.class);

    Class<?> pbapStorage = cl.loadClass("com.android.bluetooth.pbapclient.PbapClientContactsStorage");
    Method insertContacts = pbapStorage.getDeclaredMethod("insertContacts", Account.class, String.class, List.class);
    Method insertFavorites = pbapStorage.getDeclaredMethod("insertFavorites", Account.class, List.class);
    Method insertLocal = pbapStorage.getDeclaredMethod("insertLocalContacts", Account.class, List.class);
    Method insertSim = pbapStorage.getDeclaredMethod("insertSimContacts", Account.class, List.class);

    Class<?> mapContent = cl.loadClass("com.android.bluetooth.mapclient.MapClientContent");
    Method clearMessages = mapContent.getDeclaredMethod("clearMessages", Context.class, int.class);
    Class<?> bmessageClass = cl.loadClass("com.android.bluetooth.mapclient.Bmessage");
    Method storeMessage = mapContent.getDeclaredMethod("storeMessage", bmessageClass, String.class, Long.class, boolean.class);
    Method bmsgFolder = bmessageClass.getMethod("getFolder");
    Method bmsgBody = bmessageClass.getMethod("getBodyContent");
    Field contentSubId = field(mapContent, "mSubscriptionId");
    Field contentResolver = field(mapContent, "mResolver");
    Field handleToUri = field(mapContent, "mHandleToUriMap");
    Field uriToHandle = field(mapContent, "mUriToHandleMap");
    Constructor<?> messageStatusCtor = cl.loadClass("com.android.bluetooth.mapclient.MapClientContent$MessageStatus")
        .getConstructor(String.class, int.class);

    Class<?> adapterClass = cl.loadClass("com.android.bluetooth.btservice.AdapterService");
    Method getPolicy = adapterClass.getMethod("getProfileConnectionPolicy", BluetoothDevice.class, int.class);
    Method setPolicy = adapterClass.getMethod("setProfileConnectionPolicy", BluetoothDevice.class, int.class, int.class);
    // Every check ends here. AdapterService.isProfileSupported is so short that its callers hold a copy of it.
    Method isSupported = cl.loadClass("com.android.bluetooth.profile.ConnectableProfile$Companion")
        .getDeclaredMethod("isSupported", adapterClass, BluetoothDevice.class, int.class);
    Method adapterSupports = adapterClass.getMethod("isProfileSupported", BluetoothDevice.class, int.class);

    Class<?> phonePolicy = cl.loadClass("com.android.bluetooth.btservice.PhonePolicy");
    Field policyAdapter = field(phonePolicy, "mAdapterService");
    Method initPriorities = phonePolicy.getDeclaredMethod(
        "processInitProfilePriorities", BluetoothDevice.class, ParcelUuid[].class);

    Method bondState = adapterClass.getMethod("getBondState", BluetoothDevice.class);
    Field policyHandler = field(phonePolicy, "mHandler");
    Method aclConnected = phonePolicy.getDeclaredMethod("handleAclConnected", BluetoothDevice.class, int.class);
    // Its only caller, which may hold a copy of it.
    Method aclCaller = cl.loadClass("com.android.bluetooth.btservice.RemoteDevices$$ExternalSyntheticLambda10")
        .getDeclaredMethod("accept", Object.class);
    Method connectOne = adapterClass.getDeclaredMethod("connectEnabledProfile", int.class, BluetoothDevice.class);
    connectOne.setAccessible(true);

    // Not OPPO's own version of it: that class is added only once the Bluetooth service starts.
    Method connectEnabled = adapterClass.getDeclaredMethod("connectEnabledProfiles", BluetoothDevice.class);

    Class<?> featureCache = cl.loadClass("com.oplus.bluetooth.common.OplusFeatureCache");
    Class<?> ophoneIface = cl.loadClass("com.oplus.bluetooth.common.interfaces.IOplusBluetoothOphoneManager");
    Object ophoneDefault = ophoneIface.getField("DEFAULT").get(null);
    Method featureGet = featureCache.getMethod("get", cl.loadClass("com.oplus.bluetooth.common.IOplusCommonFeature"));
    Method isCommSharing = ophoneIface.getMethod("isCommSharingDevice", BluetoothDevice.class);

    // Install protective and gating hooks FIRST so profiles are never enabled without protection.

    // Keep PBAP call-history sync while skipping duplicate PBAP contact insertion (tablet already syncs Google Contacts).
    HookEnv.hook(insertContacts, chain -> {
      Account account = (Account) chain.getArg(0);
      if (account != null && PhoneLinkPolicy.matchesDevice(HookEnv.property(PhoneLinkPolicy.KEY), account.name)) {
        return Boolean.TRUE;
      }
      return chain.proceed();
    });
    HookEnv.deoptimize(insertFavorites);
    HookEnv.deoptimize(insertLocal);
    HookEnv.deoptimize(insertSim);

    // AOSP MapClientContent.clearMessages() deletes ALL Telephony.Threads regardless of sub_id.
    // Restrict cleanup strictly to rows belonging to this virtual remote sub_id (> 0) and NEVER fall back to original.
    HookEnv.hook(clearMessages, chain -> {
      try {
        Context ctx = (Context) chain.getArg(0);
        int subId = (int) chain.getArg(1);
        if (ctx != null && subId > 0) {
          ContentResolver cr = ctx.getContentResolver();
          String[] arg = {Integer.toString(subId)};
          cr.delete(Telephony.Sms.CONTENT_URI, "sub_id = ?", arg);
          cr.delete(Telephony.Mms.CONTENT_URI, "sub_id = ?", arg);
        }
      } catch (Throwable t) {
        HookEnv.error("MAP clearMessages", t);
      }
      return null;
    });

    // When Messages sends an SMS via MAP Client, Mms inserts a local sent row AND MceStateMachine saves outbound
    // messages too (often as Bmessage.Type.MMS with folder=null). Link the MAP handle to the recent local row instead
    // of inserting a duplicate SMS/MMS entry.
    HookEnv.hook(storeMessage, chain -> {
      Object bmessage = chain.getArg(0);
      String handle = (String) chain.getArg(1);
      if (bmessage == null || handle == null) return chain.proceed();
      String folder = (String) bmsgFolder.invoke(bmessage);
      if ("telecom/msg/inbox".equalsIgnoreCase(folder)) return chain.proceed();
      Object self = chain.getThisObject();
      int subId = contentSubId.getInt(self);
      String body = (String) bmsgBody.invoke(bmessage);
      ContentResolver cr = (ContentResolver) contentResolver.get(self);
      @SuppressWarnings("unchecked")
      Map<String, Uri> h2u = (Map<String, Uri>) handleToUri.get(self);
      @SuppressWarnings("unchecked")
      Map<Uri, Object> u2h = (Map<Uri, Object>) uriToHandle.get(self);
      if (h2u != null && h2u.containsKey(handle)) return null;
      if (subId > 0 && cr != null && h2u != null && u2h != null) {
        Uri existing = findUnlinkedOutboundSms(cr, subId, body, folder == null, u2h);
        if (existing != null) {
          h2u.put(handle, existing);
          u2h.put(existing, messageStatusCtor.newInstance(handle, 1));
          return null;
        }
      }
      return chain.proceed();
    });

    // Gate incoming HFP AG connections (PCs or unselected phones bypass isSupported and hit okToConnect).
    HookEnv.hook(okToConnect, chain -> {
      boolean ok = (boolean) chain.proceed();
      if (!ok) return Boolean.FALSE;
      BluetoothDevice device = (BluetoothDevice) chain.getArg(0);
      return allowed(device) || commSharing(featureGet, ophoneDefault, isCommSharing, device);
    });

    // Gate client profiles (16/17/18) to user-chosen phones only (preserving OPPO's iPhone sharing on 16/17).
    HookEnv.hook(isSupported, chain -> {
      boolean supported = (boolean) chain.proceed();
      int profile = (int) chain.getArg(2);
      if (!supported || !PhoneLinkPolicy.isClientProfile(profile)) return supported;
      BluetoothDevice device = (BluetoothDevice) chain.getArg(1);
      if (allowed(device)) return true;
      return profile != PhoneLinkPolicy.MAP_CLIENT
          && commSharing(featureGet, ophoneDefault, isCommSharing, device);
    });

    // Defense-in-depth: never let non-chosen devices open a MAP Client session directly.
    HookEnv.hook(mapConnect, chain -> {
      BluetoothDevice device = (BluetoothDevice) chain.getArg(0);
      if (!allowed(device)) return Boolean.FALSE;
      return chain.proceed();
    });

    // Promote unset (-1) policies for chosen phones when pairing or updating UUIDs.
    HookEnv.hook(initPriorities, chain -> {
      Object result = chain.proceed();
      BluetoothDevice device = (BluetoothDevice) chain.getArg(0);
      ParcelUuid[] uuids = (ParcelUuid[]) chain.getArg(1);
      Object adapter = policyAdapter.get(chain.getThisObject());
      if (!allowed(device) || uuids == null || adapter == null) return result;
      List<String> names = new ArrayList<>(uuids.length);
      for (ParcelUuid uuid : uuids) if (uuid != null) names.add(uuid.toString());
      for (int profile : PhoneLinkPolicy.profilesForRemoteUuids(names)) {
        int current = (int) getPolicy.invoke(adapter, device, profile);
        if (PhoneLinkPolicy.shouldPromotePolicy(current)) {
          setPolicy.invoke(adapter, device, profile, PhoneLinkPolicy.POLICY_ALLOWED);
        }
      }
      return result;
    });

    // Also promote unset (-1) policies when tapping an already-paired chosen phone in Bluetooth settings.
    HookEnv.hook(connectEnabled, chain -> {
      BluetoothDevice device = (BluetoothDevice) chain.getArg(0);
      if (allowed(device)) promote(chain.getThisObject(), device, adapterSupports, getPolicy, setPolicy);
      return chain.proceed();
    });

    // Stock starts client profiles only from the pad's settings, so a link the phone opens stays empty and is closed.
    // One by one: connectEnabledProfiles would also join the phone's internet sharing.
    HookEnv.hook(aclConnected, chain -> {
      Object result = chain.proceed();
      BluetoothDevice device = (BluetoothDevice) chain.getArg(0);
      if ((int) chain.getArg(1) != BluetoothDevice.TRANSPORT_BREDR || !allowed(device)) return result;
      Object adapter = policyAdapter.get(chain.getThisObject());
      ((Handler) policyHandler.get(chain.getThisObject())).postDelayed(() -> {
        try {
          if (!allowed(device) || (int) bondState.invoke(adapter, device) != BluetoothDevice.BOND_BONDED) return;
          promote(adapter, device, adapterSupports, getPolicy, setPolicy);
          for (int profile : PhoneLinkPolicy.PROFILES) connectOne.invoke(adapter, profile, device);
          HookEnv.info("Phone link started for an incoming connection");
        } catch (Throwable t) {
          HookEnv.error("Phone link on incoming connection", t);
        }
      }, INCOMING_DELAY_MS);
      return result;
    });
    HookEnv.deoptimize(aclCaller);

    // Enable the three profiles LAST, only after every protection and gate above is in place.
    for (Method enabled : new Method[] {hfpEnabled, pbapEnabled, mapEnabled}) {
      HookEnv.hook(enabled, chain -> Boolean.TRUE);
    }

    // Config.<clinit> snapshots isEnabled() into a static array; ensure profiles 16/17/18 stay on in init().
    HookEnv.hook(configInit, chain -> {
      for (int profile : PhoneLinkPolicy.PROFILES) setProfileEnabled.invoke(null, profile, true);
      return chain.proceed();
    });

    HookEnv.info("Phone link ready");
  }

  /** Allows the supported client profiles that were never set; one the user turned off stays off. */
  private static void promote(
      Object adapter, BluetoothDevice device, Method supports, Method getPolicy, Method setPolicy)
      throws ReflectiveOperationException {
    for (int profile : PhoneLinkPolicy.PROFILES) {
      if ((boolean) supports.invoke(adapter, device, profile)
          && PhoneLinkPolicy.shouldPromotePolicy((int) getPolicy.invoke(adapter, device, profile))) {
        setPolicy.invoke(adapter, device, profile, PhoneLinkPolicy.POLICY_ALLOWED);
      }
    }
  }

  /**
   * SystemUI: leaves out the virtual SIM that holds a linked phone's texts. Its slot is -2, stock skips only -1, and
   * the home screen then crashes SystemUI. Always on: without a linked phone there is no such SIM.
   */
  static void installSystemUi(ClassLoader cl) throws Exception {
    // The readers may hold a copy of the short list methods.
    for (String[] reader : new String[][] {
        {"com.android.systemui.statusbar.connectivity.NetworkControllerImpl", "doUpdateMobileControllers"},
        {"com.android.keyguard.KeyguardUpdateMonitor", "getSubscriptionInfo"},
        {"com.android.systemui.statusbar.pipeline.mobile.data.repository.prod.MobileConnectionsRepositoryImpl"
            + "$fetchSubscriptionsList$2", "invokeSuspend"}})
      for (Method m : HookEnv.methods(cl.loadClass(reader[0]), reader[1])) HookEnv.deoptimize(m);
    for (String name : new String[] {"getActiveSubscriptionInfoList", "getCompleteActiveSubscriptionInfoList"})
      for (Method m : HookEnv.methods(SubscriptionManager.class, name))
        HookEnv.hook(m, chain -> {
          if (!(chain.proceed() instanceof List<?> all)) return null;
          List<Object> own = new ArrayList<>(all);
          own.removeIf(sim -> ((SubscriptionInfo) sim).getSubscriptionType()
              == SubscriptionManager.SUBSCRIPTION_TYPE_REMOTE_SIM);
          return own;
        });
    HookEnv.info("Phone link SIM hidden from SystemUI");
  }

  /**
   * com.android.bluetooth: opens the call's sound only after "Hey Google" has let go of the microphone. An incoming call
   * brings its ring tone, and with it the microphone path, before Android enters call mode; a path opened while shared
   * stays silent for the whole call.
   */
  static void installCallAudio(ClassLoader cl) throws ReflectiveOperationException {
    Class<?> machine = cl.loadClass("com.android.bluetooth.hfpclient.HeadsetClientStateMachine");
    Method route = machine.getDeclaredMethod("routeHfpAudio", boolean.class);
    route.setAccessible(true);
    Field audio = field(machine, "mAudioManager"), service = field(machine, "mService");
    Method hfVolume = service.getType().getMethod("amToHfVol", int.class);
    Method setVolume = AudioManager.class.getMethod("setHfpVolume", int.class);
    Handler main = new Handler(Looper.getMainLooper());
    HookEnv.hook(route, chain -> {
      if (routing) return chain.proceed();
      int turn = routeTurn.incrementAndGet(); // Also drops a waiting start when the sound is turned off.
      if (!(boolean) chain.getArg(0) || !HookEnv.on(GoogleSettings.HOTWORD)) return chain.proceed();
      Object call = chain.getThisObject();
      main.post(new Runnable() {
        private boolean inCallMode;

        @Override public void run() {
          synchronized (call) { // The stock method holds the same lock.
            if (turn != routeTurn.get()) return;
            try {
              AudioManager manager = (AudioManager) audio.get(call);
              if (!inCallMode) {
                inCallMode = manager.getMode() != AudioManager.MODE_NORMAL;
                main.postDelayed(this, inCallMode ? MIC_RELEASE_MS : 50);
                return;
              }
              routing = true;
              try {
                route.invoke(call, true);
              } finally {
                routing = false;
              }
              // Stock sent it right after its own start, which was held back here.
              setVolume.invoke(manager,
                  hfVolume.invoke(service.get(call), manager.getStreamVolume(AudioManager.STREAM_VOICE_CALL)));
              HookEnv.info("Phone link call sound opened");
            } catch (Throwable t) {
              HookEnv.error("Phone link call sound", t);
            }
          }
        }
      });
      return null;
    });
    HookEnv.info("Phone link call sound ready");
  }

  /**
   * Telecom, inside system_server: a call log entry of a linked phone counts as "iPhone call history", and redialling it
   * always asks for a line, even with the phone as the only one. The tablet has no SIM to choose instead. Also skips
   * the Wi-Fi tablet "no carrier network" toast while an allowed phone is connected via Bluetooth HFP.
   */
  static void installTelecom(ClassLoader cl) throws ReflectiveOperationException {
    // Names of the Telecom in this exact firmware; the module checks for that.
    Method history = cl.loadClass("com.android.server.telecom.oplus.util.d").getDeclaredMethod("F", Bundle.class);
    if (history.getReturnType() != boolean.class) throw new NoSuchMethodException("iPhone call history");
    Method noNetToast = cl.loadClass("com.android.server.telecom.oplus.util.w")
        .getDeclaredMethod("k", Context.class, boolean.class);
    if (noNetToast.getReturnType() != void.class) throw new NoSuchMethodException("no-network toast");
    List<Method> dialCallers = HookEnv.methods(cl.loadClass("com.android.server.telecom.CallsManager"), "g4");
    Method toastCaller = cl.loadClass("com.android.server.telecom.oplus.j1")
        .getDeclaredMethod("b", Intent.class, String.class, boolean.class, boolean.class, boolean.class);

    HookEnv.hook(history, chain -> false);
    for (Method m : dialCallers) HookEnv.deoptimize(m);
    HookEnv.hook(noNetToast, chain -> hasAllowedHfpAccount((Context) chain.getArg(0)) ? null : chain.proceed());
    HookEnv.deoptimize(toastCaller);
    HookEnv.info("Phone link telecom ready");
  }

  /**
   * com.android.incallui: ColorOS treats every HfpClientConnectionService call as an iPhone call. Keep isIphoneCall()
   * intact (for SIM-less call UI and hold safety) and rewrite only the four hardcoded "iPhone" labels for chosen phones.
   */
  static void installInCallUi(ClassLoader cl) throws ReflectiveOperationException {
    Method appCtx = cl.loadClass("com.android.incallui.OplusInCallApp").getMethod("getAppContext");
    Class<?> callListClass = cl.loadClass("com.android.incallui.CallList");
    Method getCallList = callListClass.getMethod("getInstance");
    Method getFirstCall = callListClass.getMethod("getFirstCall");
    Method getAccountHandle = cl.loadClass("com.android.incallui.Call").getMethod("getAccountHandle");
    Method getString = Resources.class.getDeclaredMethod("getString", int.class);
    Method getStringFmt = Resources.class.getDeclaredMethod("getString", int.class, Object[].class);
    Method ctxGetString = Context.class.getDeclaredMethod("getString", int.class);
    Method ctxGetStringFmt = Context.class.getDeclaredMethod("getString", int.class, Object[].class);

    XposedInterface.Hooker rewrite = chain -> {
      Object result = chain.proceed();
      if (!(result instanceof String text) || !text.contains("iPhone")) return result;
      int id = (int) chain.getArg(0);
      if (id == 0) return result;
      Context ctx = (Context) appCtx.invoke(null);
      if (ctx == null || !isIphoneLabelId(ctx, id)) return result;
      if (!isAllowedInCall(getCallList, getFirstCall, getAccountHandle, ctx)) return result;
      return PhoneLinkPolicy.replaceIphoneLabel(text, isKorean((Resources) chain.getThisObject()));
    };
    HookEnv.hook(getString, rewrite);
    HookEnv.hook(getStringFmt, rewrite);
    HookEnv.deoptimize(ctxGetString);
    HookEnv.deoptimize(ctxGetStringFmt);
    HookEnv.info("Phone link call label ready");
  }

  /**
   * system_server: rests Google's screen-on "Hey Google" recording while a call rings or runs. It shares the microphone
   * path with the call, and the other side then hears nothing. Android enters call mode about a second before the sound.
   * Also rests the first recording after a boot for a second: it can open with a loud hiss (-36 dBFS instead of -70)
   * that hides the phrase and stays until nobody uses the microphone. OPPO's wake-word engine takes it 8 s after Google.
   */
  static void installSystem(ClassLoader cl) throws ReflectiveOperationException {
    Class<?> detector = cl.loadClass("com.android.server.voiceinteraction.SoftwareTrustedHotwordDetectorSession");
    Method listen = detector.getDeclaredMethod("startListeningFromMicLocked");
    Method stop = detector.getDeclaredMethod("stopListeningFromMicLocked");
    listen.setAccessible(true);
    stop.setAccessible(true);
    Field wanted = field(detector, "mPerformingSoftwareHotwordDetection");
    Field lock = field(detector.getSuperclass(), "mLock"), destroyed = field(detector.getSuperclass(), "mDestroyed");
    Class<?> audio = cl.loadClass("com.android.server.audio.AudioService");
    Field mode = field(audio, "mMode");
    if (mode.getType() != AtomicInteger.class) throw new NoSuchFieldException("mMode");
    Method update = audio.getDeclaredMethod(
        "onUpdateAudioMode", int.class, int.class, String.class, boolean.class, boolean.class);

    Handler main = new Handler(Looper.getMainLooper());
    BiConsumer<Boolean, String> rest = (call, why) -> {
      Object session = hotword;
      if (call == inCall) return;
      if (session == null) {
        inCall = call;
        return;
      }
      try {
        synchronized (lock.get(session)) {
          inCall = call;
          if (destroyed.getBoolean(session) || !wanted.getBoolean(session)) return;
          if (call) {
            stop.invoke(session);
            wanted.setBoolean(session, true);
          } else listen.invoke(session);
        }
        HookEnv.info(call ? "Hey Google rests " + why : "Hey Google listens again");
      } catch (Throwable t) {
        inCall = false; // Never leave Hey Google deaf.
        HookEnv.error("Hey Google " + why, t);
      }
    };

    // Google's own starts and stops only change "wanted" during a call; the end of the call follows it.
    HookEnv.hook(listen, chain -> {
      hotword = chain.getThisObject();
      if (!reopened) {
        reopened = true;
        main.postDelayed(() -> {
          if (inCall) return; // The call closes the microphone itself.
          rest.accept(true, "once after boot");
          main.postDelayed(() -> rest.accept(linkedCall(), "once after boot"), GAP_MS);
        }, REOPEN_MS);
      }
      return inCall ? null : chain.proceed();
    });
    // They may hold a copy of the short method above.
    for (Method m : HookEnv.methods(detector, "startListeningFromMicLocked")) if (!m.equals(listen)) HookEnv.deoptimize(m);
    HookEnv.deoptimize(detector.getDeclaredMethod("informRestartProcessLocked"));

    // Posted: the audio service holds its own locks here.
    HookEnv.hook(update, chain -> {
      Object result = chain.proceed();
      audioMode = (AtomicInteger) mode.get(chain.getThisObject());
      main.post(() -> rest.accept(linkedCall(), "during a call"));
      return result;
    });
    HookEnv.info("Phone link call microphone ready");
  }

  private static boolean linkedCall() {
    AtomicInteger mode = audioMode;
    return mode != null && PhoneLinkPolicy.isCallMode(mode.get())
        && !PhoneLinkPolicy.parseTokens(HookEnv.property(PhoneLinkPolicy.KEY)).isEmpty();
  }

  private static boolean isIphoneLabelId(Context ctx, int id) {
    int[] ids = incallIds;
    if (ids == null) {
      Resources res = ctx.getResources();
      int[] resolved = new int[IPHONE_LABEL_NAMES.length];
      for (int i = 0; i < IPHONE_LABEL_NAMES.length; i++) {
        resolved[i] = res.getIdentifier(IPHONE_LABEL_NAMES[i], "string", INCALLUI);
      }
      incallIds = resolved;
      ids = resolved;
    }
    for (int target : ids) if (target != 0 && target == id) return true;
    return false;
  }

  private static boolean isAllowedInCall(
      Method getCallList, Method getFirstCall, Method getAccountHandle, Context ctx)
      throws ReflectiveOperationException {
    String saved = HookEnv.property(PhoneLinkPolicy.KEY);
    if (PhoneLinkPolicy.parseTokens(saved).isEmpty()) return false;
    Object list = getCallList.invoke(null);
    Object call = list == null ? null : getFirstCall.invoke(list);
    if (call != null) return isAllowedHfpHandle((PhoneAccountHandle) getAccountHandle.invoke(call), saved);
    return hasAllowedHfpAccount(ctx);
  }

  // Runs inside system_server (Telecom), com.android.incallui, or com.android.contacts.
  @SuppressLint("MissingPermission")
  private static boolean hasAllowedHfpAccount(Context ctx) {
    String saved = HookEnv.property(PhoneLinkPolicy.KEY);
    if (ctx == null || PhoneLinkPolicy.parseTokens(saved).isEmpty()) return false;
    if (!isProfileConnected(PhoneLinkPolicy.HFP_CLIENT)) return false;
    TelecomManager tm = ctx.getSystemService(TelecomManager.class);
    if (tm == null) return false;
    long caller = Binder.clearCallingIdentity();
    try {
      List<PhoneAccountHandle> accounts = tm.getCallCapablePhoneAccounts();
      if (accounts == null) return false;
      for (PhoneAccountHandle handle : accounts) {
        if (isAllowedHfpHandle(handle, saved)) return true;
      }
      return false;
    } catch (Throwable t) {
      HookEnv.error("HFP account lookup", t);
      return false;
    } finally {
      Binder.restoreCallingIdentity(caller);
    }
  }

  private static boolean isAllowedHfpHandle(PhoneAccountHandle handle, String saved) {
    return handle != null
        && handle.getComponentName() != null
        && HFP_SERVICE.equals(handle.getComponentName().getClassName())
        && PhoneLinkPolicy.matchesDevice(saved, handle.getId());
  }

  static boolean isKorean(Resources res) {
    Locale locale = res != null && !res.getConfiguration().getLocales().isEmpty()
        ? res.getConfiguration().getLocales().get(0)
        : Locale.getDefault();
    return locale != null && "ko".equals(locale.getLanguage());
  }

  // Runs inside com.android.contacts or com.android.mms (both hold READ_PHONE_STATE + BLUETOOTH_CONNECT).
  @SuppressLint("MissingPermission")
  static SubscriptionInfo connectedRemoteSim(Context ctx) {
    String saved = HookEnv.property(PhoneLinkPolicy.KEY);
    if (ctx == null || PhoneLinkPolicy.parseTokens(saved).isEmpty()) return null;
    // SubscriptionManagerService can keep a stale REMOTE_SIM across BT/system restarts; require live MAP connection.
    if (!isProfileConnected(PhoneLinkPolicy.MAP_CLIENT)) return null;
    SubscriptionManager sm = ctx.getSystemService(SubscriptionManager.class);
    if (sm == null) return null;
    try {
      List<SubscriptionInfo> list = sm.getActiveSubscriptionInfoList();
      if (list == null) return null;
      for (SubscriptionInfo info : list) {
        if (info != null
            && info.getSubscriptionType() == SubscriptionManager.SUBSCRIPTION_TYPE_REMOTE_SIM
            && PhoneLinkPolicy.matchesDevice(saved, info.getIccId())) {
          return info;
        }
      }
      return null;
    } catch (Throwable t) {
      HookEnv.error("remote SIM lookup", t);
      return null;
    }
  }

  /** Friendly Bluetooth name of the connected chosen phone, or null when disconnected. */
  static String connectedPhoneName(Context ctx) {
    if (ctx == null) return null;
    SubscriptionInfo remote = connectedRemoteSim(ctx);
    if (remote != null) {
      CharSequence label = remote.getDisplayName();
      String text = label == null ? "" : label.toString().trim();
      return text.isEmpty() ? (isKorean(ctx.getResources()) ? "휴대전화" : "phone") : text;
    }
    if (hasAllowedHfpAccount(ctx)) return isKorean(ctx.getResources()) ? "휴대전화" : "phone";
    return null;
  }

  @SuppressLint("MissingPermission")
  private static boolean isProfileConnected(int profile) {
    BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
    if (adapter == null || !adapter.isEnabled()) return false;
    try {
      return adapter.getProfileConnectionState(profile) == BluetoothAdapter.STATE_CONNECTED;
    } catch (Throwable ignored) {
      return false;
    }
  }

  private static Uri findUnlinkedOutboundSms(
      ContentResolver cr, int subId, String body, boolean localPush, Map<Uri, ?> linked) {
    long now = System.currentTimeMillis();
    long cutoff = now - 120_000L;
    String[] cols = {"_id", "body", "date"};
    String[] args = {Integer.toString(subId), Long.toString(cutoff)};
    Uri fallback = null;
    try (Cursor c = cr.query(
        Telephony.Sms.CONTENT_URI,
        cols,
        "sub_id = ? AND type IN (2, 4, 6) AND date >= ?",
        args,
        "_id DESC")) {
      if (c == null) return null;
      while (c.moveToNext()) {
        Uri candidate = Uri.withAppendedPath(Telephony.Sms.CONTENT_URI, c.getString(0));
        if (linked.containsKey(candidate)) continue;
        String rowBody = c.getString(1);
        if (body != null && body.equals(rowBody)) return candidate;
        if (localPush && fallback == null) {
          long date = c.getLong(2);
          if ((body != null && rowBody != null && !rowBody.isEmpty() && body.contains(rowBody))
              || Math.abs(now - date) <= 15_000L) {
            fallback = candidate;
          }
        }
      }
    } catch (Throwable t) {
      HookEnv.error("MAP outbound dedup", t);
    }
    return fallback;
  }

  private static boolean allowed(BluetoothDevice device) {
    return device != null
        && PhoneLinkPolicy.matchesDevice(HookEnv.property(PhoneLinkPolicy.KEY), device.getAddress());
  }

  private static boolean commSharing(
      Method featureGet, Object ophoneDefault, Method isCommSharing, BluetoothDevice device)
      throws ReflectiveOperationException {
    if (device == null) return false;
    Object ophone = featureGet.invoke(null, ophoneDefault);
    return ophone != null && (boolean) isCommSharing.invoke(ophone, device);
  }

  private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
    Field f = owner.getDeclaredField(name);
    f.setAccessible(true);
    return f;
  }
}
