// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.app.Notification;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.view.ViewGroup;
import dev.opd.spectrum.BarOptions;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** ColorOS's capsules in the status bar (Fluid Cloud): which notifications get one, for how long, and how it looks. */
final class CapsuleHooks {
  private CapsuleHooks() {}

  private static final String ALERT = "com.oplus.systemui.statusbar.notification.livealert.data.repository.",
      VIEW = "com.oplus.systemui.plugins.seedling.capsule.ui.view.CapsuleView";
  /** ColorOS's flag for a capsule in the status bar only: the notification itself stays in the shade and on the lock screen. */
  private static final int STATUS_BAR = 1;
  /** The notifications whose time is over, by key, with the time of the post that was shown. */
  private static final Map<String, Long> over = new LinkedHashMap<>() {
    @Override protected boolean removeEldestEntry(Map.Entry<String, Long> oldest) {
      return size() > 200;
    }
  };
  /** The notifications that only have a capsule because of Spectrum. The time limit leaves ColorOS's own capsules alone. */
  private static final Set<Object> ours = Collections.newSetFromMap(new WeakHashMap<>());
  /** The copy of ColorOS's plugin whose capsule is in the bar; SystemUI loads more than one. */
  private static ClassLoader plugin;

  static void install(ClassLoader cl) throws Exception {
    StatusBarHooks.part("app capsules", () -> apps(cl));
    StatusBarHooks.part("media capsule", () -> media(cl));
    StatusBarHooks.part("capsule view", () -> view(cl));
    HookEnv.info("Capsules ready");
  }

  private static void apps(ClassLoader cl) throws Exception {
    Class<?> filter = cl.loadClass(ALERT + "OplusLiveAlertFilterByPlugin"), store = cl.loadClass(ALERT + "OplusLiveAlertNotificationsRepository");
    HookEnv.hook(StatusBarHooks.method(filter, "filterEntry"), chain -> {
      Object stock = chain.proceed(), entry = chain.getArg(0);
      boolean mine = (int) stock == 0 && wanted(entry);
      if (mine) ours.add(entry); else ours.remove(entry);
      return mine ? STATUS_BAR : stock;
    });
    Method remove = StatusBarHooks.method(store, "access$removeLiveAlert");
    Handler main = new Handler(Looper.getMainLooper());
    HookEnv.hook(StatusBarHooks.method(store, "addLiveAlert"), chain -> {
      Object result = chain.proceed();
      later(main, remove, chain.getThisObject(), chain.getArg(0));
      return result;
    });
    HookEnv.hook(StatusBarHooks.method(store, "access$updateLiveAlert"), chain -> {
      Object result = chain.proceed();
      later(main, remove, chain.getArg(0), chain.getArg(1));
      return result;
    });
  }

  private static StatusBarNotification sbn(Object entry) throws ReflectiveOperationException {
    return (StatusBarNotification) StatusBarHooks.method(entry.getClass(), "getSbn").invoke(entry);
  }

  private static boolean timeIsUp(StatusBarNotification sbn) {
    Long shown = over.get(sbn.getKey());
    return shown != null && shown == sbn.getPostTime();
  }

  /** Whether the user chose a capsule for this app's notification. */
  private static boolean wanted(Object entry) throws ReflectiveOperationException {
    StatusBarNotification sbn = sbn(entry);
    String rule = HookEnv.property(BarOptions.APPS + sbn.getPackageName());
    if (rule.isEmpty() || timeIsUp(sbn)) return false;
    Notification post = sbn.getNotification();
    Bundle extras = post.extras;
    String template = extras.getString(Notification.EXTRA_TEMPLATE, "");
    if ((post.flags & Notification.FLAG_GROUP_SUMMARY) != 0 || template.endsWith("MediaStyle")) return false;
    boolean progress = extras.getInt(Notification.EXTRA_PROGRESS_MAX) > 0 || extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)
        || template.endsWith("ProgressStyle");
    // Silent ones, like "running in the background", would never leave the bar. Most downloads are silent too, so progress is enough.
    int importance = (int) StatusBarHooks.method(entry.getClass(), "getImportance").invoke(entry);
    return progress || rule.equals("1") && importance >= 3;
  }

  /** Takes the capsule away after the chosen time, if it is Spectrum's and nothing new arrived. */
  private static void later(Handler main, Method remove, Object store, Object entry) throws ReflectiveOperationException {
    int seconds = StatusBarHooks.value("capsule.time");
    if (seconds == 0 || !ours.contains(entry) || !wanted(entry)) return;
    StatusBarNotification shown = sbn(entry);
    main.postDelayed(() -> StatusBarHooks.part("capsule time", () -> {
      StatusBarNotification now = sbn(entry);
      if (now.getPostTime() != shown.getPostTime() || StatusBarHooks.value("capsule.time") == 0 || !ours.contains(entry) || !wanted(entry)) return;
      over.put(now.getKey(), now.getPostTime());
      remove.invoke(null, store, entry);
    }), seconds * 1000L);
  }

  /** Five seconds after a pause ColorOS takes the capsule away; the card in the shade stays anyway. */
  private static void media(ClassLoader cl) throws Exception {
    Class<?> media = cl.loadClass("com.oplus.systemui.media.seedling.livealert.MediaLiveAlertController");
    Field timeout = HookEnv.field(media, "statusBarTimeoutRunnable");
    // Its class also does other work, so only the instance made for this counts.
    Set<Object> timeouts = Collections.newSetFromMap(new WeakHashMap<>());
    for (Constructor<?> made : media.getDeclaredConstructors())
      HookEnv.hook(made, chain -> {
        Object result = chain.proceed();
        Object run = timeout.get(chain.getThisObject());
        if (timeouts.isEmpty())
          HookEnv.hook(StatusBarHooks.method(run.getClass(), "run"), call ->
              StatusBarHooks.value("capsule.media") == 1 && timeouts.contains(call.getThisObject()) ? null : call.proceed());
        timeouts.add(run);
        return result;
      });
  }

  // ---- Look ----

  /** The capsules Spectrum has seen, with how dark the bar was when ColorOS last drew the border. */
  private static final Map<View, Float> capsules = new WeakHashMap<>();
  private static Method stockBorder;
  private static Integer stockSmooth;

  private static void view(ClassLoader cl) throws Exception {
    Class<?> bar = cl.loadClass("com.oplus.systemui.statusbar.seeding.CapsulePluginContainerController");
    Field holder = HookEnv.field(bar, "capsulePluginContainer");
    for (String moment : new String[]{"onViewAttached", "onPluginAdded"})
      HookEnv.hook(StatusBarHooks.method(bar, moment), chain -> {
        Object result = chain.proceed();
        View made = ((ViewGroup) holder.get(chain.getThisObject())).getChildAt(0);
        if (made != null && plugin != made.getClass().getClassLoader()) {
          plugin = made.getClass().getClassLoader();
          StatusBarHooks.part("capsule look", CapsuleHooks::look);
        }
        return result;
      });
  }

  private static void look() throws Exception {
    Class<?> capsule = plugin.loadClass(VIEW);
    stockBorder = capsule.getDeclaredMethod("b", float.class);
    // Measured before it is first drawn, so this also reaches the ones made before this hook.
    HookEnv.hook(StatusBarHooks.method(capsule, "onMeasure"), chain -> {
      View view = (View) chain.getThisObject();
      if (capsules.putIfAbsent(view, 0f) == null) dress(view, false);
      if (StatusBarHooks.value("capsule.width") != 1) return chain.proceed();
      int most = Math.round(180 * view.getResources().getDisplayMetrics().density), spec = (int) chain.getArg(0);
      return chain.proceed(new Object[]{View.MeasureSpec.makeMeasureSpec(Math.min(most, View.MeasureSpec.getSize(spec)), View.MeasureSpec.getMode(spec)), chain.getArg(1)});
    });
    // The stock border depends on how dark the wallpaper is.
    HookEnv.hook(stockBorder, chain -> {
      Object result = chain.proceed();
      View view = (View) chain.getThisObject();
      capsules.put(view, (float) chain.getArg(0));
      dress(view, false);
      return result;
    });
    HookEnv.info("Capsule look ready");
  }

  static void refresh() throws ReflectiveOperationException {
    for (View view : List.copyOf(capsules.keySet())) dress(view, true);
  }

  private static void dress(View capsule, boolean changed) throws ReflectiveOperationException {
    int corner = StatusBarHooks.value("capsule.corner");
    if (changed || corner > 0) for (var layer : new Drawable[]{capsule.getBackground(), capsule.getForeground()})
      if (layer instanceof GradientDrawable shape) {
        // ColorOS's smooth corners draw a full pill whatever the radius is.
        Object state = HookEnv.field(GradientDrawable.class, "mGradientState").get(shape.mutate());
        Field smooth = HookEnv.field(state.getClass(), "mSmoothType");
        if (stockSmooth == null) stockSmooth = smooth.getInt(state);
        smooth.setInt(state, corner > 0 ? -1 : stockSmooth);
        // 20 is the stock one.
        shape.setCornerRadius((corner > 0 ? corner : 20) * capsule.getResources().getDisplayMetrics().density);
      }
    if (changed) stockBorder.invoke(capsule, capsules.get(capsule));
    else border(capsule);
    if (changed) capsule.requestLayout();
  }

  private static void border(View capsule) {
    int border = StatusBarHooks.value("capsule.border");
    if (border > 0 && capsule.getForeground() instanceof GradientDrawable line)
      ((GradientDrawable) line.mutate()).setStroke(border == 1 ? 0 : Math.round(1.3f * capsule.getResources().getDisplayMetrics().density), 0x997A7A7A);
  }
}
