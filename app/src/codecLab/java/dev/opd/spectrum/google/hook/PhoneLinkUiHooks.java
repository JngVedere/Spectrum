// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.annotation.SuppressLint;
import android.app.Application;
import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.database.Cursor;
import android.icu.text.UnicodeSet;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Telephony;
import android.telephony.SmsManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.CharacterStyle;
import android.view.View;
import dev.opd.spectrum.PhoneLinkPolicy;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.lsposed.hiddenapibypass.HiddenApiBypass;

/**
 * com.android.contacts & com.android.mms: shows the currently linked phone in place of ColorOS's
 * "Communication sharing not connected" banner (while keeping real OPPO Communication Sharing untouched),
 * and routes outbound SMS from stock Messages through Bluetooth MAP Client (profile 18).
 */
final class PhoneLinkUiHooks {
  private PhoneLinkUiHooks() {}

  static final String CONTACTS = "com.android.contacts";
  static final String MMS = "com.android.mms";
  private static final String ACTION_HFP_STATE = "android.bluetooth.headsetclient.profile.action.CONNECTION_STATE_CHANGED";
  private static final String ACTION_MAP_STATE = "android.bluetooth.mapmce.profile.action.CONNECTION_STATE_CHANGED";
  private static final String MAP_SENT_ACTION = "dev.opd.spectrum.MAP_SMS_SENT.";
  private static final long PROXY_WAIT_MS = 2000;
  private static final long RECEIVER_TIMEOUT_MS = 30_000;
  private static final long BANNER_REFRESH_DELAY_MS = 500;
  private static final long SYNC_DELAY_MS = 700; // Texts arrive in bursts when the link starts.

  // Per-process live Bluetooth banner refresh state (weak refs so Activities/Views can GC).
  private static final AtomicBoolean btWatchRegistered = new AtomicBoolean();
  private static volatile WeakReference<Object> activeDialerMgr = new WeakReference<>(null);
  private static volatile WeakReference<Object> activeMmsGuide = new WeakReference<>(null);

  // com.android.mms only.
  private static final Object proxyLock = new Object();
  private static volatile BluetoothProfile mapProxy;
  private static volatile CountDownLatch proxyLatch;
  private static final ExecutorService mapSender = Executors.newSingleThreadExecutor();
  private static final AtomicInteger sentSeq = new AtomicInteger();

  static void installContacts(ClassLoader cl) throws ReflectiveOperationException {
    Class<?> mgr = cl.loadClass("com.android.contacts.dialpad.view.DialerHeaderViewManager");
    Method shouldShow = mgr.getDeclaredMethod("q0", Context.class);
    Method showTips = mgr.getDeclaredMethod("K", CharSequence.class, int.class, CharSequence.class, CharSequence.class);
    Method refreshHeader = mgr.getDeclaredMethod("T0");
    Field fActivity = field(mgr, "a");
    Field fType = field(mgr, "h");
    Field fShownType = field(mgr, "i");
    Method isRealVc = cl.loadClass("com.oplus.aiunit.vision.uz7").getDeclaredMethod("y", Context.class);

    HookEnv.hook(shouldShow, chain -> {
      Object self = chain.getThisObject();
      Context ctx = (Context) chain.getArg(0);
      if (self != null && ctx != null) {
        activeDialerMgr = new WeakReference<>(self);
        watchBluetoothBanner(ctx, () -> {
          Object target = activeDialerMgr.get();
          if (target == null) return;
          try {
            refreshHeader.invoke(target);
          } catch (Throwable t) {
            HookEnv.error("dialer banner refresh", t);
          }
        });
      }
      if (ctx != null && !Boolean.TRUE.equals(isRealVc.invoke(null, ctx))
          && PhoneLinkHooks.connectedPhoneName(ctx) != null) {
        return Boolean.TRUE;
      }
      return chain.proceed();
    });

    HookEnv.hook(showTips, chain -> {
      Object self = chain.getThisObject();
      if (self != null && fType.getInt(self) == 6) {
        // Always refresh type 6 so connecting/disconnecting immediately switches the banner text and buttons.
        fShownType.setInt(self, 0);
        Context ctx = (Context) fActivity.get(self);
        if (ctx != null && !Boolean.TRUE.equals(isRealVc.invoke(null, ctx))) {
          String phone = PhoneLinkHooks.connectedPhoneName(ctx);
          if (phone != null) {
            Object[] args = chain.getArgs().toArray();
            args[0] = PhoneLinkPolicy.connectedBanner(phone, PhoneLinkHooks.isKorean(ctx.getResources()));
            args[2] = null;
            args[3] = null;
            return chain.proceed(args);
          }
        }
      }
      return chain.proceed();
    });

    HookEnv.info("Phone link dialer banner ready");
  }

  static void installMms(ClassLoader cl) throws ReflectiveOperationException {
    // Resolve every class, method, and field first so a signature mismatch leaves Messages stock.
    Method isRealSmsShare = cl.loadClass("com.oplus.mms.framework.api.virtualcomm.b").getDeclaredMethod("o");
    Class<?> guide = cl.loadClass("com.oplus.mms.business.virtualcommbusiness.guide.VirtualCommGuide");
    Method guideShow = guide.getDeclaredMethod("b");
    Class<?> topTips = cl.loadClass("com.coui.appcompat.tips.def.COUIDefaultTopTips");
    Method guideBind = guide.getDeclaredMethod("r", topTips, Context.class);
    guideBind.setAccessible(true);
    Field fGuideRefresh = field(guide, "c");
    Class<?> guideBinder = cl.loadClass("com.oplus.mms.foundation.libui.guide.d");
    Object binderInstance = singleton(guideBinder);
    Method bindInfoOnly = guideBinder.getDeclaredMethod("h", topTips, Context.class, CharSequence.class, int.class);
    int tipsIcon = cl.loadClass("com.oplus.mms.foundation.libui.c").getDeclaredField("c").getInt(null);

    Method simFilter = cl.loadClass("com.oplus.mms.libbusinessutil.n").getDeclaredMethod("e", List.class);
    Method qcomSubActive = cl.loadClass("com.oplus.mms.foundation.libbaseapi.compat.addonsdk.a")
        .getDeclaredMethod("z", Context.class, int.class);
    Method vcPopupCheck = cl.loadClass("com.oplus.mms.business.virtualcommbusiness.message.b")
        .getDeclaredMethod("a", Context.class);
    Method isSmsCapable = TelephonyManager.class.getDeclaredMethod("isSmsCapable");

    List<Method> textSenders = new ArrayList<>();
    List<Method> multipartSenders = new ArrayList<>();
    for (Method m : SmsManager.class.getDeclaredMethods()) {
      if (!Modifier.isPublic(m.getModifiers()) || Modifier.isStatic(m.getModifiers())) continue;
      if ("sendTextMessage".equals(m.getName()) && m.getParameterCount() >= 5) textSenders.add(m);
      else if ("sendMultipartTextMessage".equals(m.getName()) && m.getParameterCount() >= 5) multipartSenders.add(m);
    }
    if (textSenders.isEmpty() || multipartSenders.isEmpty()) throw new NoSuchMethodException("SmsManager.send*");

    // 1. Stock refresh checks both tabs but skips rebinding when the guide type hasn't changed.
    Map<View, WeakReference<Object>> banners = new WeakHashMap<>();
    Runnable refreshMmsBanner = () -> {
      Object g = activeMmsGuide.get();
      try {
        Runnable r = g == null ? null : (Runnable) fGuideRefresh.get(g);
        if (r != null) r.run();
      } catch (Throwable t) {
        HookEnv.error("messages banner refresh", t);
      }
      // Bind and refresh run on the main thread. Each tab keeps its own guide and cached view.
      for (View tips : new ArrayList<>(banners.keySet())) {
        Object owner = banners.get(tips).get();
        if (owner == null) continue;
        try {
          guideBind.invoke(owner, tips, tips.getContext());
        } catch (Throwable t) {
          HookEnv.error("messages banner bind", t);
        }
      }
    };
    if (MMS.equals(Application.getProcessName())) {
      try {
        installMmsTexts(cl, refreshMmsBanner);
      } catch (ReflectiveOperationException e) {
        HookEnv.error("phone link text sync unavailable", e);
      }
      try {
        Class<?> row = cl.loadClass("com.android.mms.ui.conversationlist.ConversationListItemView");
        Method preview = row.getDeclaredMethod("setSnippetViewText", CharSequence.class);
        UnicodeSet emoji = new UnicodeSet("[:RGI_Emoji:]").freeze();
        HookEnv.hook(preview, chain -> {
          CharSequence text = (CharSequence) chain.getArg(0);
          CharSequence styled = previewEmoji(text, emoji);
          return styled == text ? chain.proceed() : chain.proceed(new Object[] {styled});
        });
        HookEnv.deoptimize(HookEnv.firstMethod(row, "setSnippet"));
      } catch (ReflectiveOperationException | IllegalArgumentException e) {
        HookEnv.error("message preview emoji unavailable", e);
      }
    }
    HookEnv.hook(guideShow, chain -> {
      Object self = chain.getThisObject();
      Context app = HookEnv.application();
      if (self != null && app != null) {
        activeMmsGuide = new WeakReference<>(self);
        watchBluetoothBanner(app, refreshMmsBanner);
      }
      if (!Boolean.TRUE.equals(isRealSmsShare.invoke(null))
          && PhoneLinkHooks.connectedPhoneName(app) != null) {
        return Boolean.TRUE;
      }
      return chain.proceed();
    });
    HookEnv.hook(guideBind, chain -> {
      Object self = chain.getThisObject();
      if (self != null && chain.getArg(0) instanceof View v) banners.put(v, new WeakReference<>(self));
      Context ctx = (Context) chain.getArg(1);
      if (ctx != null) watchBluetoothBanner(ctx, refreshMmsBanner);
      if (ctx != null && !Boolean.TRUE.equals(isRealSmsShare.invoke(null))) {
        String phone = PhoneLinkHooks.connectedPhoneName(ctx);
        if (phone != null) {
          bindInfoOnly.invoke(
              binderInstance,
              chain.getArg(0),
              ctx,
              PhoneLinkPolicy.connectedBanner(phone, PhoneLinkHooks.isKorean(ctx.getResources())),
              tipsIcon);
          return null;
        }
      }
      return chain.proceed();
    });

    // 2. Keep the allowed Bluetooth remote SIM visible in ColorOS Messages' SIM filter (which checks physical UICC).
    HookEnv.hook(simFilter, chain -> {
      Object out = chain.proceed();
      Object rawInput = chain.getArg(0);
      if (!(out instanceof List<?> filtered) || !(rawInput instanceof List<?> input)) return out;
      String saved = HookEnv.property(PhoneLinkPolicy.KEY);
      if (PhoneLinkPolicy.parseTokens(saved).isEmpty()) return out;
      List<Object> merged = new ArrayList<>(filtered);
      for (Object item : input) {
        if (item instanceof SubscriptionInfo info
            && info.getSubscriptionType() == SubscriptionManager.SUBSCRIPTION_TYPE_REMOTE_SIM
            && PhoneLinkPolicy.matchesDevice(saved, info.getIccId())
            && !containsSubId(merged, info.getSubscriptionId())) {
          merged.add(info);
        }
      }
      return merged;
    });

    // 3. Report remote SIM slot (-2) as active and skip the OPPO Communication Sharing popup while linked.
    HookEnv.hook(qcomSubActive, chain -> {
      int slotId = (int) chain.getArg(1);
      if (slotId == -2 && PhoneLinkHooks.connectedRemoteSim((Context) chain.getArg(0)) != null) return Boolean.TRUE;
      return chain.proceed();
    });
    HookEnv.hook(vcPopupCheck, chain -> {
      if (PhoneLinkHooks.connectedRemoteSim((Context) chain.getArg(0)) != null) return Boolean.FALSE;
      return chain.proceed();
    });
    HookEnv.hook(isSmsCapable, chain -> {
      if (Boolean.TRUE.equals(chain.proceed())) return Boolean.TRUE;
      return PhoneLinkHooks.connectedRemoteSim(HookEnv.application()) != null;
    });

    // 4. Route SMS sends targeting the allowed remote SIM over Bluetooth MAP Client.
    for (Method m : textSenders) {
      HookEnv.hook(m, chain -> {
        Context ctx = HookEnv.application();
        SubscriptionInfo remote = targetRemoteSim(ctx, (SmsManager) chain.getThisObject());
        if (remote == null) return chain.proceed();
        String dest = (String) chain.getArg(0);
        String text = (String) chain.getArg(2);
        PendingIntent sent = (PendingIntent) chain.getArg(3);
        List<PendingIntent> intents = sent == null ? List.of() : List.of(sent);
        sendViaMapClient(ctx, remote.getIccId(), dest, text == null ? "" : text, intents);
        return null;
      });
    }
    for (Method m : multipartSenders) {
      HookEnv.hook(m, chain -> {
        Context ctx = HookEnv.application();
        SubscriptionInfo remote = targetRemoteSim(ctx, (SmsManager) chain.getThisObject());
        if (remote == null) return chain.proceed();
        String dest = (String) chain.getArg(0);
        @SuppressWarnings("unchecked")
        List<String> parts = (List<String>) chain.getArg(2);
        @SuppressWarnings("unchecked")
        List<PendingIntent> intents = (List<PendingIntent>) chain.getArg(3);
        sendViaMapClient(
            ctx,
            remote.getIccId(),
            dest,
            PhoneLinkPolicy.joinSmsParts(parts),
            intents == null ? List.of() : new ArrayList<>(intents));
        return null;
      });
    }

    HookEnv.info("Phone link messages ready");
  }

  // The preview's #8a text alpha also fades color glyphs. Keep status labels and ordinary text untouched.
  private static CharSequence previewEmoji(CharSequence text, UnicodeSet emoji) {
    if (text == null) return null;
    SpannableString styled = null;
    int start = emoji.span(text, UnicodeSet.SpanCondition.NOT_CONTAINED);
    while (start < text.length()) {
      int end = emoji.span(text, start, UnicodeSet.SpanCondition.SIMPLE);
      if (styled == null) styled = new SpannableString(text);
      styled.setSpan(new CharacterStyle() {
        @Override public void updateDrawState(TextPaint paint) { paint.setAlpha(255); }
      }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      start = emoji.span(text, end, UnicodeSet.SpanCondition.NOT_CONTAINED);
    }
    return styled == null ? text : styled;
  }

  /**
   * Messages takes itself for the only one that stores texts, so what Bluetooth stores and removes shows up late, twice
   * or not at all. Its own sync, notification and SIM choice do the work here; these hooks only start them.
   */
  private static void installMmsTexts(ClassLoader cl, Runnable refreshBanner) throws ReflectiveOperationException {
    String data = "com.android.mms.datamodel.";
    Class<?> db = cl.loadClass(data + "q");
    Class<?> syncManager = cl.loadClass(data + "g0");
    Method syncNow = syncManager.getDeclaredMethod("l");
    Method fullSync = syncManager.getDeclaredMethod("h");
    Method syncing = syncManager.getDeclaredMethod("o");
    Class<?> insert = cl.loadClass(data + "action.InsertNewMessageAction");
    Method getSelf = insert.getDeclaredMethod(
        "getSelf", db, String.class, cl.loadClass(data + "data.MessageData"));
    Method selfSubId = cl.loadClass(data + "data.ParticipantData").getDeclaredMethod("getSubId");
    Method selfFor = cl.loadClass(data + "e").getDeclaredMethod("x0", db, int.class);
    Class<?> compare = cl.loadClass(data + "action.z");
    Method addText = HookEnv.firstMethod(compare, "q");
    Method compareAll = HookEnv.firstMethod(compare, "r");
    Class<?> batch = cl.loadClass(data + "action.a0");
    Method storeBatch = batch.getDeclaredMethod("h");
    Field newSms = field(batch, "d"), newMms = field(batch, "e");
    Method notifyNew = cl.loadClass(data + "BugleNotifications")
        .getDeclaredMethod("y0", boolean.class, String.class, int.class, int.class);
    Method model = cl.loadClass(data + "DataModel").getDeclaredMethod("r");
    Method modelDb = model.getDeclaringClass().getDeclaredMethod("v");
    Method manager = model.getDeclaringClass().getDeclaredMethod("y");
    Method smsWhere = compare.getDeclaredMethod("l"), mmsWhere = compare.getDeclaredMethod("g");
    var scan = compare.getDeclaredConstructor(long.class, long.class);
    Method query = db.getDeclaredMethod(
        "n", String.class, String[].class, String.class, String[].class, String.class, String.class, String.class);
    Class<?> country = cl.loadClass("com.oplus.mms.foundation.libutil.network.c");
    Method defaultCountry = country.getDeclaredMethod("f");
    Class<?> area = cl.loadClass("com.oplus.mms.tool.ContactAreaHelper");
    if (addText == null || compareAll == null) throw new NoSuchMethodException("text sync");

    // Without a SIM card the Chinese app takes every number for a Chinese one.
    HookEnv.hook(defaultCountry, chain -> PhoneLinkPolicy.homeCountry((String) chain.proceed()));
    HookEnv.deoptimize(country.getDeclaredMethod("d"));
    HookEnv.hook(area.getDeclaredMethod("l", String.class, int.class, boolean.class), chain -> {
      String iso = (String) chain.proceed();
      return !(boolean) chain.getArg(2) && PhoneLinkHooks.connectedRemoteSim(HookEnv.application()) != null
          ? PhoneLinkPolicy.homeCountry(iso) : iso;
    });
    for (String name : new String[] {"i", "j"}) HookEnv.deoptimize(HookEnv.firstMethod(area, name));

    // Existing threads reuse the old area JSON without ever asking ContactAreaHelper again.
    Class<?> header = HookEnv.optionalClass(cl, "com.oplus.mms.ui.selection.r");
    Method subtitle = header == null ? null : HookEnv.firstMethod(header, "i3");
    if (subtitle != null && subtitle.getReturnType() == String.class && subtitle.getParameterCount() == 5) {
      HookEnv.hook(subtitle, chain -> {
        String areaLabel = (String) chain.getArg(0);
        String corrected = PhoneLinkPolicy.linkedArea(areaLabel, (String) chain.getArg(1));
        if (Objects.equals(corrected, areaLabel) || PhoneLinkHooks.connectedRemoteSim(HookEnv.application()) == null)
          return chain.proceed();
        Object[] args = chain.getArgs().toArray();
        args[0] = corrected;
        return chain.proceed(args);
      });
      for (Method caller : HookEnv.methods(header, "C3")) HookEnv.deoptimize(caller);
    }

    // Every link gets a new SIM id. The system refuses a text for an id that is gone, and Messages drops it silently.
    HookEnv.hook(getSelf, chain -> {
      Object self = chain.proceed();
      if (self == null) return null;
      SubscriptionInfo remote = linkedSimFor(HookEnv.application(), (int) selfSubId.invoke(self));
      return remote == null ? self : selfFor.invoke(null, chain.getArg(0), remote.getSubscriptionId());
    });
    HookEnv.deoptimize(insert.getDeclaredMethod("executeAction"));

    // Use the same filter for counts and scans. Only Messages' local index is reconciled, not the phone's DB.
    for (Method where : new Method[] {smsWhere, mmsWhere}) {
      HookEnv.hook(where, chain -> {
        String selection = (String) chain.proceed();
        Context ctx = HookEnv.application();
        if (ctx == null || PhoneLinkPolicy.parseTokens(HookEnv.property(PhoneLinkPolicy.KEY)).isEmpty()) return selection;
        return PhoneLinkPolicy.syncSelection(selection, subscriptionIds(ctx));
      });
    }
    HookEnv.deoptimize(scan);

    // The sync marks everything as seen. Bluetooth stores only texts that just arrived as not seen.
    HookEnv.hook(addText, chain -> {
      Object text = chain.getArg(2);
      Field seen = text.getClass().getField("mSeen");
      boolean fresh = !seen.getBoolean(text)
          && !text.getClass().getField("mRead").getBoolean(text)
          && text.getClass().getField("mType").getInt(text) == Telephony.Sms.MESSAGE_TYPE_INBOX;
      Object out = chain.proceed();
      if (fresh) {
        SubscriptionInfo remote = PhoneLinkHooks.connectedRemoteSim(HookEnv.application());
        if (remote != null && remote.getSubscriptionId() == text.getClass().getField("mSubId").getInt(text))
          seen.setBoolean(text, false);
      }
      return out;
    });
    HookEnv.deoptimize(compareAll);

    HookEnv.hook(storeBatch, chain -> {
      Map<String, Integer> fresh = new LinkedHashMap<>();
      for (Field list : new Field[] {newSms, newMms})
        for (Object text : (List<?>) list.get(chain.getThisObject()))
          if (!text.getClass().getField("mSeen").getBoolean(text))
            fresh.put((String) text.getClass().getMethod("getUri").invoke(text),
                text.getClass().getField("mSubId").getInt(text));
      Object out = chain.proceed();
      for (Map.Entry<String, Integer> text : fresh.entrySet())
        try (Cursor c = (Cursor) query.invoke(modelDb.invoke(model.invoke(null)), "messages",
            new String[] {"conversation_id"}, "sms_message_uri = ?", new String[] {text.getKey()}, null, null, null)) {
          if (c != null && c.moveToFirst()) notifyNew.invoke(null, false, c.getString(0), text.getValue(), 1);
        } catch (Throwable t) {
          HookEnv.error("new text notification", t);
        }
      if (!fresh.isEmpty()) HookEnv.info("Phone link new texts: " + fresh.size());
      return out;
    });

    watchTexts(syncNow, fullSync, syncing, model, manager, refreshBanner);
  }

  // A provider wake-up can skip the stock sync observer setup.
  private static void watchTexts(Method syncNow, Method fullSync, Method syncing, Method model, Method manager,
      Runnable refreshBanner) {
    Handler main = new Handler(Looper.getMainLooper());
    main.post(() -> {
      Context ctx = HookEnv.application();
      if (ctx == null) return;
      Runnable sync = new Runnable() {
        private int lastSim = -1;

        @Override public void run() {
          try {
            if (PhoneLinkPolicy.parseTokens(HookEnv.property(PhoneLinkPolicy.KEY)).isEmpty()) return;
            if ((boolean) syncing.invoke(manager.invoke(model.invoke(null)))) {
              main.postDelayed(this, SYNC_DELAY_MS); // That sync may have passed the change already.
              return;
            }
            SubscriptionInfo remote = PhoneLinkHooks.connectedRemoteSim(ctx);
            int id = remote == null ? -1 : remote.getSubscriptionId();
            // Two links can have identical counts and dates but different message URIs.
            if (id != lastSim) refreshBanner.run();
            (id != lastSim ? fullSync : syncNow).invoke(null);
            lastSim = id;
          } catch (Throwable t) {
            HookEnv.error("text sync", t);
          }
        }
      };
      ContentObserver observer = new ContentObserver(main) {
        @Override public void onChange(boolean self) {
          if (!main.hasCallbacks(sync)) main.postDelayed(sync, SYNC_DELAY_MS);
        }
      };
      try {
        ctx.getContentResolver().registerContentObserver(Telephony.MmsSms.CONTENT_URI, true, observer);
        observer.onChange(false);
        SubscriptionManager sm = ctx.getSystemService(SubscriptionManager.class);
        if (sm != null) sm.addOnSubscriptionsChangedListener(ctx.getMainExecutor(),
            new SubscriptionManager.OnSubscriptionsChangedListener() {
              @Override public void onSubscriptionsChanged() { observer.onChange(false); }
            });
      } catch (RuntimeException e) {
        HookEnv.error("watch texts", e);
      }
    });
  }

  @SuppressLint("MissingPermission")
  private static List<Integer> subscriptionIds(Context ctx) {
    SubscriptionManager sm = ctx.getSystemService(SubscriptionManager.class);
    if (sm == null) return null;
    List<Integer> ids = new ArrayList<>();
    for (SubscriptionInfo info : sm.getAllSubscriptionInfoList()) ids.add(info.getSubscriptionId());
    return ids;
  }

  private static SubscriptionInfo targetRemoteSim(Context ctx, SmsManager mgr) {
    return mgr == null ? null : linkedSimFor(ctx, mgr.getSubscriptionId());
  }

  /** The linked phone's SIM if {@code subId} is it, is unset, or belongs to an earlier link; null for a real SIM. */
  @SuppressLint("MissingPermission")
  private static SubscriptionInfo linkedSimFor(Context ctx, int subId) {
    SubscriptionInfo remote = PhoneLinkHooks.connectedRemoteSim(ctx);
    if (remote == null || subId == remote.getSubscriptionId()) return remote;
    return PhoneLinkPolicy.soleSender(remote.getSubscriptionId(), subscriptionIds(ctx), HookEnv.property(PhoneLinkPolicy.KEY))
        ? remote : null;
  }

  private static boolean containsSubId(List<?> list, int subId) {
    for (Object item : list) {
      if (item instanceof SubscriptionInfo info && info.getSubscriptionId() == subId) return true;
    }
    return false;
  }

  @SuppressLint("MissingPermission")
  private static void sendViaMapClient(
      Context ctx, String mac, String dest, String body, List<PendingIntent> sentIntents) {
    if (ctx == null || mac == null || dest == null || dest.isBlank()) {
      finishSentIntents(sentIntents, SmsManager.RESULT_ERROR_GENERIC_FAILURE);
      return;
    }
    Context app = ctx.getApplicationContext();
    mapSender.execute(() -> {
      ProxyTicket ticket = null;
      try {
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null || !adapter.isEnabled()) {
          finishSentIntents(sentIntents, SmsManager.RESULT_ERROR_GENERIC_FAILURE);
          return;
        }
        BluetoothProfile proxy = obtainMapProxy(app, adapter);
        if (proxy == null) {
          HookEnv.info("MAP Client proxy unavailable");
          finishSentIntents(sentIntents, SmsManager.RESULT_ERROR_GENERIC_FAILURE);
          return;
        }
        BluetoothDevice device = adapter.getRemoteDevice(mac);
        Uri[] contacts = {Uri.fromParts("tel", dest, null)};
        ticket = createSentProxy(app, sentIntents);
        boolean queued = invokeMapSend(proxy, device, contacts, body, ticket.intent);
        if (!queued) {
          ticket.cancel();
          finishSentIntents(sentIntents, SmsManager.RESULT_ERROR_GENERIC_FAILURE);
        }
      } catch (Throwable t) {
        HookEnv.error("MAP SMS send", t);
        if (ticket != null) ticket.cancel();
        finishSentIntents(sentIntents, SmsManager.RESULT_ERROR_GENERIC_FAILURE);
      }
    });
  }

  private static BluetoothProfile obtainMapProxy(Context app, BluetoothAdapter adapter) {
    BluetoothProfile existing = mapProxy;
    if (existing != null) return existing;
    CountDownLatch latch;
    synchronized (proxyLock) {
      if (mapProxy != null) return mapProxy;
      if (proxyLatch == null) {
        CountDownLatch waiting = new CountDownLatch(1);
        boolean asked = adapter.getProfileProxy(app, new BluetoothProfile.ServiceListener() {
          @Override public void onServiceConnected(int profile, BluetoothProfile proxy) {
            if (profile == PhoneLinkPolicy.MAP_CLIENT) {
              mapProxy = proxy;
              waiting.countDown();
            }
          }

          @Override public void onServiceDisconnected(int profile) {
            if (profile == PhoneLinkPolicy.MAP_CLIENT) {
              synchronized (proxyLock) {
                mapProxy = null;
                proxyLatch = null;
              }
            }
          }
        }, PhoneLinkPolicy.MAP_CLIENT);
        if (!asked) return null; // The next text asks again.
        proxyLatch = waiting;
      }
      latch = proxyLatch;
    }
    try {
      latch.await(PROXY_WAIT_MS, TimeUnit.MILLISECONDS);
    } catch (InterruptedException ignored) {
      Thread.currentThread().interrupt();
    }
    return mapProxy;
  }

  private static boolean invokeMapSend(
      BluetoothProfile proxy, BluetoothDevice device, Uri[] contacts, String body, PendingIntent sentIntent)
      throws ReflectiveOperationException {
    try {
      HiddenApiBypass.addHiddenApiExemptions("Landroid/bluetooth/BluetoothMapClient;");
    } catch (Throwable ignored) {
    }
    Class<?> cls = proxy.getClass();
    try {
      Method m = cls.getMethod(
          "sendMessage", BluetoothDevice.class, Uri[].class, String.class, PendingIntent.class, PendingIntent.class);
      return Boolean.TRUE.equals(m.invoke(proxy, device, contacts, body, sentIntent, null));
    } catch (NoSuchMethodException fallback) {
      Method m = cls.getMethod(
          "sendMessage", BluetoothDevice.class, Collection.class, String.class, PendingIntent.class, PendingIntent.class);
      return Boolean.TRUE.equals(m.invoke(proxy, device, Collections.singletonList(contacts[0]), body, sentIntent, null));
    }
  }

  private static final class ProxyTicket {
    final PendingIntent intent;
    private final Runnable cleanup;

    ProxyTicket(PendingIntent intent, Runnable cleanup) {
      this.intent = intent;
      this.cleanup = cleanup;
    }

    void cancel() {
      if (cleanup != null) cleanup.run();
    }
  }

  private static ProxyTicket createSentProxy(Context app, List<PendingIntent> sentIntents) {
    if (sentIntents.isEmpty()) return new ProxyTicket(null, null);
    if (sentIntents.size() == 1) return new ProxyTicket(sentIntents.get(0), null);
    int id = sentSeq.incrementAndGet();
    String action = MAP_SENT_ACTION + id;
    AtomicBoolean done = new AtomicBoolean();
    Handler main = new Handler(Looper.getMainLooper());
    BroadcastReceiver receiver = new BroadcastReceiver() {
      @Override public void onReceive(Context context, Intent intent) {
        if (!done.compareAndSet(false, true)) return;
        try {
          app.unregisterReceiver(this);
        } catch (IllegalArgumentException ignored) {
        }
        finishSentIntents(sentIntents, getResultCode());
      }
    };
    Runnable timeout = () -> {
      if (!done.compareAndSet(false, true)) return;
      try {
        app.unregisterReceiver(receiver);
      } catch (IllegalArgumentException ignored) {
      }
      finishSentIntents(sentIntents, SmsManager.RESULT_ERROR_GENERIC_FAILURE);
    };
    app.registerReceiver(receiver, new IntentFilter(action), Context.RECEIVER_NOT_EXPORTED);
    main.postDelayed(timeout, RECEIVER_TIMEOUT_MS);
    PendingIntent pi = PendingIntent.getBroadcast(
        app,
        id,
        new Intent(action).setPackage(app.getPackageName()),
        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_ONE_SHOT);
    return new ProxyTicket(pi, () -> {
      if (!done.compareAndSet(false, true)) return;
      main.removeCallbacks(timeout);
      try {
        app.unregisterReceiver(receiver);
      } catch (IllegalArgumentException ignored) {
      }
    });
  }

  private static void finishSentIntents(List<PendingIntent> intents, int code) {
    for (PendingIntent pi : intents) {
      if (pi == null) continue;
      try {
        pi.send(code);
      } catch (PendingIntent.CanceledException ignored) {
      }
    }
  }

  private static Object singleton(Class<?> cls) throws ReflectiveOperationException {
    for (Field f : cls.getDeclaredFields()) {
      if (Modifier.isStatic(f.getModifiers()) && f.getType() == cls) {
        f.setAccessible(true);
        Object val = f.get(null);
        if (val != null) return val;
      }
    }
    throw new NoSuchFieldException("singleton in " + cls.getName());
  }

  private static void watchBluetoothBanner(Context ctx, Runnable onChange) {
    if (ctx == null || !btWatchRegistered.compareAndSet(false, true)) return;
    Context app = ctx.getApplicationContext();
    if (app == null) {
      btWatchRegistered.set(false);
      return;
    }
    Handler main = new Handler(Looper.getMainLooper());
    IntentFilter filter = new IntentFilter();
    filter.addAction(ACTION_HFP_STATE);
    filter.addAction(ACTION_MAP_STATE);
    filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
    app.registerReceiver(new BroadcastReceiver() {
      @Override public void onReceive(Context context, Intent intent) {
        main.removeCallbacks(onChange);
        main.postDelayed(onChange, BANNER_REFRESH_DELAY_MS);
      }
    }, filter, Context.RECEIVER_EXPORTED);
  }

  private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
    Field f = owner.getDeclaredField(name);
    f.setAccessible(true);
    return f;
  }
}
