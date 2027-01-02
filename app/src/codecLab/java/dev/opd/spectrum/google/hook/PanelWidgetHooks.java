// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import static dev.opd.spectrum.Lang.tr;

import android.annotation.SuppressLint;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.ContentProviderClient;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.RemoteViews;
import android.widget.TextView;
import dev.opd.spectrum.Firmware;
import dev.opd.spectrum.google.PanelNames;
import dev.opd.spectrum.google.PanelUpdates;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Lets ColorOS's assistant panel (left of the home screen) hold any Android widget. The panel already
 * draws widgets, but only those in the card list it gets from another OPPO app, so this extends that list
 * and answers the panel's questions about the extra widgets. The Korean switch hides the Chinese services in that
 * list and puts Korean on what is left, with or without the extra widgets.
 */
final class PanelWidgetHooks {
  private PanelWidgetHooks() {}

  private static boolean addsWidgets, inKorean; // The two switches, set once when the panel starts.
  private static volatile boolean exPanel, exResize; // EX minimal widget list path is fully installed.
  private static volatile boolean exLow, exWide; // EX low sizes: exLow = layout/picker hooks, exWide = picker conversion installed.
  private static final Object EX_LOCK = new Object();
  private static final Map<Integer, ComponentName> EX_ACTIVE = new HashMap<>();
  private static final AtomicReference<Callable<?>> EX_RELOAD = new AtomicReference<>();
  private static final AtomicBoolean EX_RESIZING = new AtomicBoolean();
  private static final int[] EX_SIZES = {1, 2, 3}; // 2x2, 4x2, 4x4
  private static final String[] EX_FIELDS = {
    "type", "size", "name", "packageName", "componentName", "reservedFlag", "displayArea", "category",
    "groupId", "groupTitle", "groupIcon", "preview", "previewSw480", "desc", "serviceId", "settingUrl",
    "defaultSubscribed", "bizPkgName", "groupOrder", "orderInGroup", "resizable", "operatingIcon",
    "minWidth", "minHeight", "loadingIcon", "loadingBgIcon", "dragonFlyType", "dragonFlySecure",
    "dragonFlyService", "skeletonPicPath", "skeletonDarkPicPath", "loadFailPicPath", "loadFailDp",
    "showTitle", "miniAppIcon", "isDarkStyle", "showWhenLocked", "instantCardUrl", "cardMaintainProto", "extras"
  };

  static final String PANEL = "com.coloros.assistantscreen";
  private static final String DISPLAY = "com.oplus.card.display.domain.model.CardDisplayInfo";
  private static final String CARD_SERVICE = "com.oplus.pantanal.ums"; // Supplies cards for services without an app.
  private static final String OURS = "dev.opd.spectrum";
  private static final int WIDGET = 5; // The panel's card category for Android widgets.
  private static final int PANEL_ONLY = 1; // Display area (2 is the home screen, 0 both); the home screen has its own widget picker.
  private static final int HIDDEN = 3; // Flags that keep a card out of the panel's (1) and the home screen's (2) + list.
  // The panel drops a tab left with only a few cards, so two tabs that lose Chinese cards get more of OPPO's own.
  private static final Map<Integer, List<Integer>> MORE =
      Map.of(
          102, List.of(10000482, 10000491, 100047), // Weather and calendar: current weather, daily weather, schedule
          105, List.of(222220044, 300002, 10000965)); // Life: photo, moments, screen time
  private static final String[] SIZES = {null, "2x2", "4x2", "4x4", null, "2x1", "4x1"}; // By the panel's numbers.
  private static final int LOW = 5; // 2x1, which the panel itself only knows on the home screen.
  private static final int WIDE = 6; // 4x1, our own: the panel takes numbers it doesn't know for a full line.
  private static final int[] OFFERED = {LOW, 1, WIDE, 2, 3};
  // Two weather services that count as one: the first, the panel's usual one, has only a 2x2 card.
  private static final List<String> WEATHER = List.of("536879340", "536878709");
  private static final int RECENT = -3; // The panel's own group number for "자주 사용한 앱".
  private static final int EMPTY_PLACE = -10007; // The panel's own card number for "위젯 추가".
  private static final int LOW_DP = 72; // About the height of a 2x1 or 4x1 card.
  private static final String PICTURES = "spectrum_pictures";
  private static final Set<Object> MIXED = Set.of(10000083, 1000055); // OPPO's groups that hold cards of many apps.
  private static final int BANNER = 28; // The panel's own card number for its advertisements.
  private static final int MINI_APP = 1; // The panel's card category for mini programs.
  private static final int SUGGESTED = 3; // App widgets in the recommended area, if the panel has room for them.
  private static final int RECOMMENDED = 200000; // Card ids from here on belong to the recommended area.
  private static final String STOCK = "stock"; // Before a card number in the saved sizes: the card to recommend instead.
  private static final int SHOW_NOW = 10; // The reason the panel gives after its simple mode was switched.
  private static final int FIRST_TYPE = 0x53500000; // Far above OPPO's own card numbers.

  /** Panel 17.0.54: the quick services page lists the apps used most above the services, which are mostly Chinese. */
  static void installRecent(ClassLoader cl) throws Exception {
    if (!Firmware.china()) return;
    String page = "com.oplus.assistantscreen.card.shortcuts.ui.ShortcutSettingActivity";
    Class<?> popular = cl.loadClass("com.oplus.assistantscreen.card.shortcuts.ui.item.TitleStringItem");
    Class<?> group = cl.loadClass("com.oplus.assistantscreen.card.shortcuts.repository.dbV2.Module");
    Class<?> service = cl.loadClass("com.oplus.assistantscreen.card.shortcuts.repository.dbV2.Shortcut");
    Method id = group.getMethod("getId");
    Field items = HookEnv.pinnedField(cl, page, "S");
    items.setAccessible(true);
    HookEnv.hook(
        HookEnv.pinnedMethod(cl, page, "u"), // Fills the list.
        chain -> {
          Object result = chain.proceed();
          List<?> list = (List<?>) items.get(chain.getThisObject());
          int to = -1, from = -1;
          for (int i = 0; i < list.size(); i++) {
            Object item = list.get(i);
            if (to < 0 && popular.isInstance(item)) to = i;
            if (group.isInstance(item) && (int) id.invoke(item) == RECENT) from = i;
          }
          int end = from + 1;
          while (end < list.size() && service.isInstance(list.get(end))) end++;
          if (to >= 0 && from > to) Collections.rotate(list.subList(to, end), end - from);
          return result;
        });
    // The page spaces its two columns of popular services by counting from the top, so go by the list instead.
    Class<?> spacing = HookEnv.pinned(cl, "Qm.K0"), rows = cl.loadClass("androidx.recyclerview.widget.RecyclerView");
    Method position = rows.getMethod("getChildAdapterPosition", View.class);
    Method gap = HookEnv.pinnedMethod(cl, "Qm.K0", "g", Context.class);
    Field model = HookEnv.pinnedField(cl, "Qm.K0", "a"), listed = HookEnv.pinnedField(cl, "Qm.K0", "b");
    Field count = HookEnv.pinnedField(cl, "Xm.q", "D"); // Popular services shown.
    for (AccessibleObject member : new AccessibleObject[] {gap, model, listed, count}) member.setAccessible(true);
    HookEnv.hook(
        spacing.getDeclaredMethod("getItemOffsets", Rect.class, View.class, rows, HookEnv.pinned(cl, "androidx.recyclerview.widget.Q0")),
        chain -> {
          List<?> list = (List<?>) listed.get(chain.getThisObject());
          Object state = model.get(chain.getThisObject());
          int popularCount = count.getInt(state), first = 0;
          while (first < list.size() && !popular.isInstance(list.get(first))) first++;
          int at = (int) position.invoke(chain.getArg(2), chain.getArg(1)) - first - 1;
          if (at >= 0 && at < popularCount) {
            int space = (int) gap.invoke(null, ((View) chain.getArg(1)).getContext());
            ((Rect) chain.getArg(0)).set(at % 2 == 0 ? 0 : space, 0, at % 2 == 0 ? space : 0, 0);
            return null;
          }
          count.setInt(state, 0); // Nothing else counts as popular.
          try {
            return chain.proceed();
          } finally {
            count.setInt(state, popularCount);
          }
        });
    HookEnv.info("Panel recent apps ready");
  }

  /** Only the shown text changes: the panel saves the Chinese one. */
  static void installServices() throws Exception {
    HookEnv.hook(
        TextView.class.getMethod("setText", CharSequence.class, TextView.BufferType.class),
        chain -> {
          CharSequence text = (CharSequence) chain.getArg(0);
          String shown = text == null || chain.getThisObject() instanceof EditText ? null : PanelNames.service(text.toString());
          return shown == null ? chain.proceed() : chain.proceed(new Object[] {shown, chain.getArg(1)});
        });
    HookEnv.hook(
        View.class.getMethod("setContentDescription", CharSequence.class), // Read aloud by TalkBack.
        chain -> {
          String said = PanelNames.service(String.valueOf(chain.getArg(0)));
          return said == null ? chain.proceed() : chain.proceed(new Object[] {said});
        });
    HookEnv.info("Panel quick services ready");
  }

  static void install(ClassLoader cl, boolean widgets, boolean korean) throws Exception {
    if (!Firmware.china()) {
      if (widgets) installEx(cl);
      return;
    }
    exPanel = false;
    exLow = false;
    exWide = false;
    addsWidgets = widgets;
    inKorean = korean;
    if (korean) {
      try {
        installKorean(cl);
      } catch (Exception | LinkageError e) {
        HookEnv.error("Panel Korean tabs", e);
      }
    }
    try {
      installOrder(cl);
    } catch (Exception | LinkageError e) {
      HookEnv.error("Panel card order", e);
    }
    Method load = HookEnv.pinnedMethod(cl, "Nq.g", "a", List.class);
    if (load.getReturnType() != void.class) throw new NoSuchMethodException("Panel card list");
    Class<?> config = cl.loadClass("com.oplus.assistantscreen.configuration.CardConfig");
    if (config.getDeclaredField("type").getType() != int.class
        || config.getDeclaredField("size").getType() != int.class
        || config.getDeclaredField("name").getType() != String.class
        || config.getDeclaredField("packageName").getType() != String.class
        || config.getDeclaredField("reservedFlag").getType() != int.class)
      throw new NoSuchFieldException("Panel card config shape");
    load.setAccessible(true);
    AtomicReference<Callable<?>> again = new AtomicReference<>();
    AtomicReference<List<Object>> listed = new AtomicReference<>(List.of());
    AtomicReference<Object> home = new AtomicReference<>();
    HookEnv.hook(
        load,
        chain -> {
          Object panel = chain.getThisObject(), cards = chain.getArg(0);
          again.set(() -> load.invoke(panel, cards));
          home.set(panel);
          List<Object> all = withWidgets((List<?>) cards);
          listed.set(all);
          return chain.proceed(new Object[] {all});
        });
    // Holds the cards the user added.
    AtomicReference<Object> added = new AtomicReference<>();
    HookEnv.hook(
        HookEnv.pinned(cl, "Nv.O").getDeclaredConstructor(),
        chain -> {
          Object result = chain.proceed();
          added.set(chain.getThisObject());
          return result;
        });
    Callable<?> recommendAgain = null;
    try {
      recommendAgain = recommend(cl, home, listed, added);
    } catch (Exception | LinkageError e) {
      HookEnv.error("Panel recommendations", e);
    }
    if (widgets) installWidgets(cl, again, listed, added, recommendAgain);
    HookEnv.info("Panel cards ready: widgets " + widgets + ", Korean " + korean);
  }

  private static void installWidgets(
      ClassLoader cl,
      AtomicReference<Callable<?>> again,
      AtomicReference<List<Object>> listed,
      AtomicReference<Object> added,
      Callable<?> recommendAgain)
      throws Exception {
    // While the recommended area is on screen, the panel puts off changes unless they come for one of a few reasons.
    AtomicLong resized = new AtomicLong();
    HookEnv.hook(
        HookEnv.pinnedMethod(cl, "ix.i", "k", HookEnv.pinned(cl, "ix.a")),
        chain -> {
          if (SystemClock.uptimeMillis() - resized.get() < 2000) mappedField(chain.getArg(0), "ix.a", "d").setInt(chain.getArg(0), SHOW_NOW);
          return chain.proceed();
        });
    // Holding a card offers its other sizes.
    Class<?> card = HookEnv.pinned(cl, "mp.r");
    Method cardInfo = card.getMethod("getCardInfo");
    Constructor<?> entry = HookEnv.pinned(cl, "vz.d").getDeclaredConstructor(
        Drawable.class, String.class, int.class,
        cl.loadClass("com.oplus.mainpage.interfaces.ui.popup.PopupTextEllipsize"), int.class,
        Drawable.class, String.class, String.class, View.OnClickListener.class, int.class);
    entry.setAccessible(true);
    HookEnv.hook(
        HookEnv.pinnedMethod(cl, "mp.r", "x"),
        chain -> {
          List<?> menu = (List<?>) chain.proceed();
          Object shown = cardInfo.invoke(chain.getThisObject());
          if (shown == null) return menu;
          int type = (int) get(shown, "type");
          boolean recommended = (int) get(shown, "cardId") >= RECOMMENDED;
          AppWidgetProviderInfo info = widget(type);
          Map<Integer, Callable<?>> sizes =
              info != null
                  ? widgetSizes(type, info, again.get())
                  : recommended && recommendAgain == null
                      ? Map.of()
                      : stockSizes(shown, recommended ? recommendAgain : null, listed.get(), added.get());
          List<Object> out = new ArrayList<>(menu);
          // "위젯 세부 정보" is a Chinese page on OPPO's server that fails for most cards here. The global panel lacks it.
          View.OnClickListener details = appInfo(type, listed.get());
          Resources texts = HookEnv.application().getResources();
          int named = texts.getIdentifier("service_detail", "string", PANEL);
          for (int i = out.size() - 1; i >= 0 && named != 0; i--) {
            if (!texts.getString(named).equals(mappedField(out.get(i), "vz.d", "b").get(out.get(i)))) continue;
            Object old = out.remove(i);
            if (details != null)
              out.add(i, entry.newInstance(mappedField(old, "vz.d", "a").get(old), tr("앱 정보"), 0, null, 0, null, null, null, details, 252));
          }
          for (int size : OFFERED) {
            Callable<?> change = sizes.get(size);
            if (change == null) continue;
            View.OnClickListener click =
                view ->
                    new Thread(
                            () -> {
                              try {
                                if (recommended) resized.set(SystemClock.uptimeMillis());
                                change.call();
                              } catch (Exception e) {
                                HookEnv.error("Panel card size", e);
                              }
                            })
                        .start();
            // 252 leaves everything but the picture, the text and the action at the panel's defaults.
            out.add(entry.newInstance(icon(size), tr("%s 크기로 변경", SIZES[size]), 0, null, 0, null, null, null, click, 252));
          }
          return out;
        });
    // Turns a saved card into its place in the panel. A low card is laid out as one twice as high, with half the height.
    installLowPlace(cl, false);
    offerEmptyPlace(cl, false);
    arrange(HookEnv.pinnedMethod(cl, "rs.f", "a", List.class), "cardConfig", false);
    arrange(HookEnv.pinnedMethod(cl, "Xr.y", "g", int.class, List.class), "cardConfig", false);
    arrange(HookEnv.pinnedMethod(cl, "fx.j", "a", ArrayList.class), "displayInfo", false);
    // The + list leaves out cards of a size it doesn't know, so it gets 4x1 ones as 4x2. Adding one goes by its number.
    Class<?> update = HookEnv.pinned(cl, "Kq.c"), success = HookEnv.pinned(cl, "Kq.a");
    for (Method fill :
        new Method[] {
          HookEnv.pinnedMethod(cl, "An.o", "p", update), HookEnv.pinnedMethod(cl, "Oj.d", "a", update)
        })
      HookEnv.hook(
          fill,
          chain -> {
            Object got = chain.getArg(0);
            List<?> cards = success.isInstance(got) ? (List<?>) mappedField(got, "Kq.a", "a").get(got) : null;
            if (cards == null) return chain.proceed();
            List<Object> shown = new ArrayList<>(cards);
            for (int i = 0; i < shown.size(); i++)
              if ((int) get(shown.get(i), "size") == WIDE) {
                shown.set(i, copy(shown.get(i)));
                set(shown.get(i), "size", usual(WIDE));
              }
            got = copy(got); // The original goes to other parts of the panel too.
            mappedField(got, "Kq.a", "a").set(got, shown);
            return chain.proceed(new Object[] {got});
          });
    installWidgetProviderCalls(false);
    holdUpdates(cl);
  }

  private static void installLowPlace(ClassLoader cl, boolean exOnly) throws Exception {
    HookEnv.hook(
        HookEnv.pinnedMethod(cl, "wr.b", "a", HookEnv.pinned(cl, DISPLAY), String.class),
        chain -> {
          if (exOnly && !exLow) return chain.proceed();
          Object saved = chain.getArg(0);
          if (!isLowCard(saved)) return chain.proceed();
          Object shown = copy(saved);
          mappedField(shown, DISPLAY, "b").setInt(shown, usual(mappedField(saved, DISPLAY, "b").getInt(saved)));
          Object place = chain.proceed(new Object[] {shown, chain.getArg(1)});
          set(place, "height", lowHeight((int) get(place, "height")));
          return place;
        });
  }

  private static void installWidgetProviderCalls(boolean ex) throws Exception {
    HookEnv.hook(
        ContentProviderClient.class.getMethod("call", String.class, String.class, Bundle.class),
        chain -> {
          if (ex && !exPanel) return chain.proceed();
          Object result = chain.proceed();
          Bundle in = (Bundle) chain.getArg(2);
          String method = String.valueOf(chain.getArg(0));
          if (ex) {
            if ("get_widget_info".equals(method)) {
              if (in == null) return result;
              AppWidgetProviderInfo info = widget(in.getInt("type"));
              if (info == null) return result;
              Object existing = result instanceof Bundle ? ((Bundle) result).get("result") : null;
              if (existing != null) return result;
              Bundle answer = result instanceof Bundle ? new Bundle((Bundle) result) : new Bundle();
              answer.putParcelable("result", info);
              return answer;
            }
            if ("get_installed_widgets".equals(method)) {
              if (in == null) return result;
              String pkg = in.getString("pkgName");
              if (pkg == null || pkg.isEmpty()) return result;
              if (!Process.myUserHandle().equals(in.get("user"))) return result;
              List<AppWidgetProviderInfo> ours = exActiveWidgets(pkg);
              if (ours.isEmpty()) return result;
              Parcelable[] known = result instanceof Bundle ? ((Bundle) result).getParcelableArray("result") : null;
              List<AppWidgetProviderInfo> all = new ArrayList<>();
              Set<String> seen = new HashSet<>();
              if (known != null)
                for (Parcelable p : known)
                  if (p instanceof AppWidgetProviderInfo) {
                    AppWidgetProviderInfo info = (AppWidgetProviderInfo) p;
                    all.add(info);
                    addProviderIdentity(seen, info);
                  }
              boolean added = false;
              for (AppWidgetProviderInfo info : ours)
                if (seen.add(providerIdentity(info))) {
                  all.add(info);
                  added = true;
                }
              if (!added) return result;
              Bundle list = result instanceof Bundle ? new Bundle((Bundle) result) : new Bundle();
              list.putParcelableArray("result", all.toArray(new AppWidgetProviderInfo[0]));
              return list;
            }
            return result;
          }
          if ("get_widget_info".equals(method)) {
            AppWidgetProviderInfo info = in == null ? null : widget(in.getInt("type"));
            if (info == null) return result;
            Bundle answer = new Bundle();
            answer.putParcelable("result", info);
            return answer;
          }
          if ("get_installed_widgets".equals(method)) {
            Parcelable[] known = result instanceof Bundle ? ((Bundle) result).getParcelableArray("result") : null;
            List<Parcelable> all = new ArrayList<>(in == null ? List.of() : widgets(in.getString("pkgName")));
            if (all.isEmpty()) return result;
            if (known != null) all.addAll(0, Arrays.asList(known));
            Bundle list = new Bundle();
            list.putParcelableArray("result", all.toArray(new AppWidgetProviderInfo[0]));
            return list;
          }
          return result;
        });
  }

  /** EX 17.0.55: widgets=true only. Keep stock cards untouched and append missing general app widgets. */
  private static void installEx(ClassLoader cl) throws Exception {
    exResize = false;
    exLow = false;
    exWide = false;
    Method load = HookEnv.pinnedMethod(cl, "Nq.g", "a", List.class);
    if (load.getReturnType() != void.class) throw new NoSuchMethodException("EX panel card list");
    Class<?> model = cl.loadClass("pantanal.app.bean.CardConfigInfo");
    checkExModel(model);
    try {
      installWidgetProviderCalls(true);
      HookEnv.hook(
          load,
          chain -> {
            Object arg = chain.getArg(0);
            if (!(arg instanceof List)) return chain.proceed();
            Object panel = chain.getThisObject();
            EX_RELOAD.set(() -> load.invoke(panel, arg));
            if (!exPanel) return chain.proceed();
            List<Object> all = withWidgetsEx((List<?>) arg, model);
            return all == null ? chain.proceed() : chain.proceed(new Object[] {all});
          });
    } catch (Exception | LinkageError e) {
      HookEnv.error("Panel EX widgets", e);
      EX_RELOAD.set(null);
      exResize = false;
      exLow = false;
      exWide = false;
      clearExActive();
      return;
    }
    boolean resizeOk = false, lowOk = false, wideOk = false;
    try {
      installExResize(cl);
      resizeOk = true;
    } catch (Exception | LinkageError e) {
      HookEnv.error("Panel EX resize", e);
    }
    try {
      wideOk = installExLow(cl);
      lowOk = true;
      HookEnv.info("Panel EX low widgets ready");
    } catch (Exception | LinkageError e) {
      HookEnv.error("Panel EX low widgets skipped", e);
    }
    exResize = resizeOk;
    exLow = lowOk;
    exWide = lowOk && wideOk;
    exPanel = true;
    HookEnv.info("Panel EX widget list ready");
  }

  private static boolean installExLow(ClassLoader cl) throws Exception {
    Class<?> from = cl.loadClass("com.oplus.card.display.domain.From");
    Method emptyPlace = emptyPlaceMethod(cl, from);
    if (emptyPlace.getReturnType() != void.class || Modifier.isStatic(emptyPlace.getModifiers()))
      throw new NoSuchMethodException("EX empty place method shape");
    emptyPlaceListIndex(emptyPlace.getParameterTypes(), from);
    installLowPlace(cl, true);
    offerEmptyPlace(cl, true);
    arrange(HookEnv.pinnedMethod(cl, "fx.j", "a", ArrayList.class), "displayInfo", true);
    boolean pickerInstalled = false;
    try {
      Class<?> success = HookEnv.pinned(cl, "Kq.a");
      Class<?> update = HookEnv.pinned(cl, "Kq.c");
      Method fill = HookEnv.pinnedMethod(cl, "An.o", "p", update);
      Field list = HookEnv.pinnedField(cl, "Kq.a", "a"); // DEX: Qa.a.a is Object, holds List<CardConfig> in Ta.g.a.
      if (fill.getReturnType() != void.class || Modifier.isStatic(fill.getModifiers())
          || Modifier.isStatic(list.getModifiers()) || list.getType() != Object.class)
        throw new NoSuchMethodException("EX picker shape");
      list.setAccessible(true);
      HookEnv.hook(
          fill,
          chain -> {
            if (!exLow || !exWide) return chain.proceed();
            Object got = chain.getArg(0);
            if (!success.isInstance(got)) return chain.proceed();
            List<?> cards = (List<?>) list.get(got);
            if (cards == null) return chain.proceed();
            List<Object> shown = new ArrayList<>(cards);
            boolean changed = false;
            for (int i = 0; i < shown.size(); i++) {
              Object card = shown.get(i);
              int type = (int) get(card, "type");
              if ((int) get(card, "size") == WIDE && isExActive(type)) {
                shown.set(i, copy(card));
                set(shown.get(i), "size", usual(WIDE));
                changed = true;
              }
            }
            if (!changed) return chain.proceed();
            got = copy(got);
            list.set(got, shown);
            return chain.proceed(new Object[] {got});
          });
      pickerInstalled = true;
    } catch (ReflectiveOperationException | RuntimeException optionalPicker) {
      HookEnv.info("Panel EX 4x1 picker skipped: " + optionalPicker);
    }
    return pickerInstalled;
  }

  private static void installExResize(ClassLoader cl) throws Exception {
    Class<?> container = HookEnv.pinned(cl, "mp.r");
    Class<?> cardInfo = cl.loadClass("com.oplus.assistantscreen.cardcontainer.model.CardInfo");
    Method getCardInfo = container.getMethod("getCardInfo");
    if (getCardInfo.getReturnType() != cardInfo) throw new NoSuchMethodException("Panel EX getCardInfo");
    Method cardType = cardInfo.getMethod("getType");
    Method cardId = cardInfo.getMethod("getCardId");
    if (cardType.getReturnType() != int.class || cardId.getReturnType() != int.class)
      throw new NoSuchMethodException("Panel EX CardInfo type");
    Class<?> item = HookEnv.pinned(cl, "vz.d");
    Constructor<?> entry =
        item.getDeclaredConstructor(
            Drawable.class, String.class, Drawable.class, String.class, String.class,
            View.OnClickListener.class, int.class);
    entry.setAccessible(true);
    HookEnv.hook(
        HookEnv.pinnedMethod(cl, "mp.r", "x"),
        chain -> {
          List<?> menu = (List<?>) chain.proceed();
          if (!exPanel || !exResize || menu == null || EX_RELOAD.get() == null) return menu;
          try {
            Object info = getCardInfo.invoke(chain.getThisObject());
            if (info == null || (int) cardId.invoke(info) >= RECOMMENDED) return menu;
            int type = (int) cardType.invoke(info);
            AppWidgetProviderInfo widget = widget(type);
            if (widget == null) return menu;
            List<Object> out = new ArrayList<>(menu);
            int current = exSize(type, widget);
            for (int size : exOfferedSizes(current, isLow(widget), exLow, exWide)) {
              final int previous = current;
              View.OnClickListener click =
                  view -> {
                    try {
                      new Thread(
                              () -> {
                                if (!exOffersSize(size, isLow(widget), exLow, exWide)) return;
                                if (!EX_RESIZING.compareAndSet(false, true)) return;
                                try {
                                  String key = String.valueOf(type);
                                  if (!sizes().edit().putInt(key, size).commit()) {
                                    IllegalStateException failed = new IllegalStateException(key);
                                    if (!sizes().edit().putInt(key, previous).commit())
                                      HookEnv.error("Panel EX card size restore", failed);
                                    HookEnv.error("Panel EX card size save", failed);
                                    return;
                                  }
                                  Callable<?> again = EX_RELOAD.get();
                                  if (again == null) {
                                    if (!sizes().edit().putInt(key, previous).commit())
                                      HookEnv.error("Panel EX card size restore", new IllegalStateException(key));
                                    return;
                                  }
                                  try {
                                    again.call();
                                  } catch (Exception e) {
                                    if (!sizes().edit().putInt(key, previous).commit())
                                      HookEnv.error("Panel EX card size restore", e);
                                    try {
                                      again.call();
                                    } catch (Exception restore) {
                                      HookEnv.error("Panel EX card size reload", restore);
                                    }
                                    HookEnv.error("Panel EX card size", e);
                                  }
                                } finally {
                                  EX_RESIZING.set(false);
                                }
                              })
                          .start();
                    } catch (Exception | LinkageError e) {
                      HookEnv.error("Panel EX card size", e);
                    }
                  };
              out.add(entry.newInstance(icon(size), tr("%s 크기로 변경", SIZES[size]), null, null, "", click, 124));
            }
            return out;
          } catch (Exception | LinkageError e) {
            HookEnv.error("Panel EX card size menu", e);
            return menu;
          }
        });
  }

  static void checkExModel(Class<?> model) throws NoSuchFieldException {
    for (String name : EX_FIELDS) {
      Field f = fieldIn(model, name);
      if (f == null) throw new NoSuchFieldException("EX panel card " + name);
    }
    if (model.getDeclaredField("type").getType() != int.class
        || model.getDeclaredField("size").getType() != int.class
        || model.getDeclaredField("name").getType() != String.class
        || model.getDeclaredField("packageName").getType() != String.class
        || model.getDeclaredField("componentName").getType() != String.class
        || model.getDeclaredField("reservedFlag").getType() != int.class
        || model.getDeclaredField("displayArea").getType() != int.class)
      throw new NoSuchFieldException("EX panel card shape");
  }

  private static Field fieldIn(Class<?> type, String name) {
    for (Class<?> c = type; c != null; c = c.getSuperclass())
      try {
        return c.getDeclaredField(name);
      } catch (NoSuchFieldException ignored) {
      }
    return null;
  }

  static int exPanelSize(int minWidthPx, int minHeightPx, float density) {
    if (density <= 0) return 1;
    float width = minWidthPx / density, height = minHeightPx / density;
    return height > 160 ? 3 : width > 180 ? 2 : 1;
  }

  static boolean exOffersSize(int size, boolean lowProvider, boolean low, boolean wide) {
    if (size >= 1 && size <= 3) return true;
    if (!low || !lowProvider) return false;
    if (size == LOW) return true;
    return size == WIDE && wide;
  }

  static int[] exOfferedSizes(int current, boolean lowProvider, boolean low, boolean wide) {
    return Arrays.stream(low ? OFFERED : EX_SIZES)
        .filter(size -> size != current && exOffersSize(size, lowProvider, low, wide))
        .toArray();
  }

  static int exSavedSize(int saved, int fallback) {
    return exSavedSize(saved, fallback, false, false, false);
  }

  static int exSavedSize(int saved, int fallback, boolean lowProvider, boolean low, boolean wide) {
    return exOffersSize(saved, lowProvider, low, wide) ? saved : fallback;
  }

  private static int exSize(int type, AppWidgetProviderInfo info) {
    float density = HookEnv.application().getResources().getDisplayMetrics().density;
    int own = exPanelSize(info.minWidth, info.minHeight, density);
    return exSavedSize(sizes().getInt(String.valueOf(type), own), own, isLow(info), exLow, exWide);
  }

  static boolean exDuplicate(
      Set<String> packages, Set<String> providers, String pkg, String providerKey, String className) {
    return packages.contains(pkg) || providers.contains(providerKey) || providers.contains(className);
  }

  private static void clearExActive() {
    synchronized (EX_LOCK) {
      EX_ACTIVE.clear();
    }
  }

  static List<Object> withWidgetsEx(List<?> cards, Class<?> model) {
    Context context = HookEnv.application();
    if (cards == null || context == null) {
      clearExActive();
      return null;
    }
    try {
      for (Object card : cards) if (!model.isInstance(card)) {
        clearExActive();
        return null;
      }
      Set<String> packages = new HashSet<>(), providers = new HashSet<>();
      Set<Integer> stockTypes = new HashSet<>();
      for (Object card : cards) {
        addString(packages, get(card, "packageName"));
        addString(packages, get(card, "bizPkgName"));
        Object stockType = get(card, "type");
        if (stockType instanceof Integer) stockTypes.add((Integer) stockType);
        String component = (String) get(card, "componentName");
        if (!TextUtils.isEmpty(component)) {
          providers.add(component);
          int slash = component.indexOf('/');
          if (slash >= 0) providers.add(component.substring(slash + 1));
        }
      }
      List<Object> all = new ArrayList<>(cards.size() + 4);
      all.addAll(cards);
      Map<Integer, ComponentName> active = new HashMap<>();
      appendWidgetsEx(context, all, model, packages, providers, stockTypes, active);
      synchronized (EX_LOCK) {
        EX_ACTIVE.clear();
        EX_ACTIVE.putAll(active);
      }
      return all.size() == cards.size() ? null : all;
    } catch (Exception | LinkageError e) {
      HookEnv.error("Panel EX widget list", e);
      clearExActive();
      return null;
    }
  }

  private static void addString(Set<String> set, Object value) {
    if (value instanceof String && !((String) value).isEmpty()) set.add((String) value);
  }

  private static void appendWidgetsEx(
      Context context, List<Object> all, Class<?> model, Set<String> packages, Set<String> providers,
      Set<Integer> stockTypes, Map<Integer, ComponentName> active)
      throws ReflectiveOperationException {
    PackageManager manager = context.getPackageManager();
    Map<File, Supplier<Drawable>> pictures = new HashMap<>();
    Set<String> seen = new HashSet<>(providers);
    for (AppWidgetProviderInfo info : widgets(null)) {
      ComponentName provider = info == null ? null : info.provider;
      if (provider == null) continue;
      String pkg = provider.getPackageName(), className = provider.getClassName();
      String key = provider.flattenToString();
      if (pkg == null || className == null || exDuplicate(packages, providers, pkg, key, className) || !seen.add(key))
        continue;
      ApplicationInfo app = app(pkg);
      if (app == null || !app.enabled || (app.flags & ApplicationInfo.FLAG_SUSPENDED) != 0) continue;
      try {
        ActivityInfo activity = info.getActivityInfo();
        if (activity != null && !activity.enabled) continue;
        CharSequence label = info.loadLabel(manager);
        String name = label == null ? null : label.toString();
        if (TextUtils.isEmpty(name)) continue;
        int type = type(provider, stockTypes);
        if (stockTypes.contains(type)) continue;
        String[] images = widgetImages(context, manager, app, info, pkg, pictures);
        Object card = blank(model);
        int size = exSize(type, info);
        set(card, "type", type);
        set(card, "groupId", FIRST_TYPE | pkg.hashCode() & 0xFFFFF);
        set(card, "groupTitle", app.loadLabel(manager).toString());
        set(card, "groupIcon", images[0]);
        set(card, "groupOrder", 0);
        set(card, "orderInGroup", 0);
        set(card, "category", WIDGET);
        set(card, "displayArea", PANEL_ONLY);
        set(card, "size", size);
        set(card, "name", name);
        set(card, "packageName", pkg);
        set(card, "componentName", className);
        set(card, "bizPkgName", "");
        set(card, "preview", images[1]);
        set(card, "previewSw480", images[1]);
        set(card, "defaultSubscribed", 0);
        set(card, "reservedFlag", 0);
        set(card, "resizable", false);
        set(card, "operatingIcon", 0);
        set(card, "minWidth", info.minWidth);
        set(card, "minHeight", info.minHeight);
        set(card, "dragonFlyType", 0);
        set(card, "dragonFlySecure", false);
        set(card, "showTitle", 0);
        set(card, "isDarkStyle", false);
        set(card, "showWhenLocked", false);
        set(card, "cardMaintainProto", null);
        for (String text : new String[] {
          "desc", "serviceId", "settingUrl", "loadingIcon", "loadingBgIcon", "dragonFlyService",
          "skeletonPicPath", "skeletonDarkPicPath", "loadFailPicPath", "loadFailDp", "miniAppIcon",
          "instantCardUrl", "extras"
        }) set(card, text, "");
        all.add(card);
        active.put(type, provider);
      } catch (ReflectiveOperationException | RuntimeException e) {
        HookEnv.error("Panel EX widget " + pkg, e);
      }
    }
    if (!pictures.isEmpty()) new Thread(() -> draw(new File(context.getCacheDir(), PICTURES), pictures)).start();
  }

  private static String[] widgetImages(
      Context context, PackageManager packages, ApplicationInfo app, AppWidgetProviderInfo info, String pkg,
      Map<File, Supplier<Drawable>> pictures) {
    // The panel only reads image files, so XML icons and previews are drawn into its cache. The path changes on update.
    String file = pkg + "_" + Integer.toHexString(app.sourceDir.hashCode()) + "_";
    File icon = new File(context.getCacheDir(), PICTURES + "/" + file + "icon.png");
    pictures.put(icon, () -> app.loadIcon(packages));
    String preview = "file://" + icon;
    if (info.previewImage != 0 && !isXml(packages, app, info.previewImage)) {
      preview = "android.resource://" + pkg + "/" + info.previewImage;
    } else if (info.previewImage != 0) {
      File drawn = new File(icon.getParentFile(), file + info.previewImage + ".png");
      pictures.put(drawn, () -> info.loadPreviewImage(context, 0));
      preview = "file://" + drawn;
    }
    return new String[] {"file://" + icon, preview};
  }

  private static Object blank(Class<?> model) throws ReflectiveOperationException {
    try {
      Constructor<?> empty = model.getDeclaredConstructor();
      empty.setAccessible(true);
      return empty.newInstance();
    } catch (NoSuchMethodException missingConstructor) {
      Class<?> unsafe = Class.forName("sun.misc.Unsafe");
      return unsafe.getMethod("allocateInstance", Class.class)
          .invoke(HookEnv.field(unsafe, "theUnsafe").get(null), model);
    }
  }

  private static void addProviderIdentity(Set<String> set, Parcelable p) {
    if (!(p instanceof AppWidgetProviderInfo)) return;
    AppWidgetProviderInfo info = (AppWidgetProviderInfo) p;
    if (info.provider != null) set.add(providerIdentity(info));
  }

  private static String providerIdentity(AppWidgetProviderInfo info) {
    return info.provider == null ? "" : info.provider.flattenToString();
  }

  private static List<AppWidgetProviderInfo> exActiveWidgets(String pkg) {
    List<ComponentName> active;
    synchronized (EX_LOCK) {
      if (EX_ACTIVE.isEmpty()) return List.of();
      active = new ArrayList<>(EX_ACTIVE.values());
    }
    List<AppWidgetProviderInfo> out = new ArrayList<>();
    for (AppWidgetProviderInfo info : widgets(null)) {
      String p = info.provider == null ? null : info.provider.getPackageName();
      if (p == null || (pkg != null && !pkg.equals(p)) || !active.contains(info.provider)) continue;
      ApplicationInfo application = app(p);
      if (application == null || !application.enabled || (application.flags & ApplicationInfo.FLAG_SUSPENDED) != 0) continue;
      out.add(info);
    }
    return out;
  }

  private static void installKorean(ClassLoader cl) throws Exception {
    // The tabs above the list; their names come from OPPO's server.
    HookEnv.hook(
        HookEnv.pinned(cl, "Jn.p").getDeclaredConstructor(int.class, String.class, int.class, List.class, boolean.class),
        chain -> {
          Object[] args = chain.getArgs().toArray();
          String name = PanelNames.korean((String) args[1]);
          if (name != null) args[1] = name;
          return chain.proceed(args);
        });
    // A tab's cards come from OPPO's server as one class and from the panel's saved copy as another.
    String store = "com.oplus.assistantscreen.card.store.";
    Class<?> saved = cl.loadClass(store + "model.HotServiceGroupSpEntity");
    HookEnv.hook(
        saved.getDeclaredMethod("getChildList"),
        chain -> more((int) get(chain.getThisObject(), "templateId"), (List<?>) chain.proceed(), type -> type));
    Constructor<?> service =
        cl.loadClass(store + "network.NetworkResourceHotServiceItem").getDeclaredConstructor(int.class);
    HookEnv.hook(
        cl.loadClass(store + "network.NetworkResourceHotServiceGroup")
            .getDeclaredConstructor(int.class, String.class, int.class, List.class),
        chain -> {
          Object[] args = chain.getArgs().toArray();
          args[3] = more((int) args[0], (List<?>) args[3], service::newInstance);
          return chain.proceed(args);
        });
  }

  private static void installOrder(ClassLoader cl) throws Exception {
    // Outside China the panel sorts every alphabet (here it keeps only one group of all that start in Hangul), and its
    // home screen list shows apps that only have ordinary widgets instead of one "home screen widgets" row. The check
    // for that changes more than this, so it says yes only inside these methods.
    ThreadLocal<Method> abroad = new ThreadLocal<>();
    List<Method> parts = new ArrayList<>();
    parts.add(HookEnv.pinnedMethod(cl, "An.v", "b",
        cl.loadClass("com.oplus.assistantscreen.card.store.network.model.OpenSource"),
        HookEnv.pinned(cl, "kotlin.coroutines.jvm.internal.ContinuationImpl")));
    String all = "com.oplus.assistantscreen.card.store.ui.fragment.CardStoreAllTabFragment";
    parts.add(HookEnv.pinnedMethod(cl, all, "s", List.class));
    parts.add(HookEnv.pinnedMethod(cl, all, "p", Map.class));
    Method widgets = HookEnv.pinned(cl, "fo.n").getDeclaredMethod("invokeSuspend", Object.class); // One app's widgets.
    parts.add(widgets);
    for (Method part : parts) {
      HookEnv.deoptimize(part); // The check is small enough to be compiled into it.
      HookEnv.hook(
          part,
          chain -> {
            abroad.set(part);
            try {
              return chain.proceed();
            } finally {
              abroad.remove();
            }
          });
    }
    HookEnv.hook(
        HookEnv.pinnedMethod(cl, "tn.h", "b"), chain -> abroad.get() != null ? true : chain.proceed());
    // The page of one app asks another method, whose answer the panel would keep if it changed while the list loads.
    HookEnv.hook(
        HookEnv.pinnedMethod(cl, "b3.b", "i"), chain -> widgets.equals(abroad.get()) ? true : chain.proceed());
  }

  /** The panel resizes a widget by itself when its size in the list changes. */
  private static Map<Integer, Callable<?>> widgetSizes(int type, AppWidgetProviderInfo info, Callable<?> reload) {
    Map<Integer, Callable<?>> out = new HashMap<>();
    int now = size(type, info);
    for (int size : OFFERED)
      if (size != now && (size < LOW || isLow(info)))
        out.put(
            size,
            () -> {
              sizes().edit().putInt(String.valueOf(type), size).apply();
              return reload.call();
            });
    return out;
  }

  /** Null for a card that belongs to the panel itself. */
  private static View.OnClickListener appInfo(int type, List<Object> cards) throws ReflectiveOperationException {
    Object shown = null;
    for (Object card : cards) if ((int) get(card, "type") == type) shown = card;
    if (shown == null) return null;
    // The mini program version of an app's card names the panel as its owner, but shares the app's group.
    List<Object> owners = new ArrayList<>(List.of(shown));
    Object group = get(shown, "groupId");
    if (!MIXED.contains(group)) for (Object card : cards) if (group.equals(get(card, "groupId"))) owners.add(card);
    for (Object card : owners)
      for (String field : new String[] {"bizPkgName", "packageName"}) {
        String pkg = (String) get(card, field);
        if (PANEL.equals(pkg) || CARD_SERVICE.equals(pkg) || app(pkg) == null) continue;
        return view ->
            view.getContext()
                .startActivity(
                    new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      }
    return null;
  }

  /**
   * Changes the recommended cards ("추천") before the panel's own filters drop added cards and limit their number.
   * The result repeats that with the last cards the panel got.
   */
  private static Callable<?> recommend(
      ClassLoader cl, AtomicReference<Object> panel, AtomicReference<List<Object>> listed, AtomicReference<Object> added)
      throws Exception {
    Method config = HookEnv.pinnedMethod(cl, "Nq.g", "g", int.class);
    config.setAccessible(true);
    String model = "com.oplus.assistantscreen.operation.recommend.data.model.Recommend";
    Class<?> data = cl.loadClass(model + "Data");
    Constructor<?> entry =
        Arrays.stream(cl.loadClass(model + "CardInfo").getDeclaredConstructors())
            .filter(c -> c.getParameterCount() == 21)
            .findFirst()
            .orElseThrow();
    Method all = HookEnv.pinnedMethod(cl, "Xr.g", "c");
    Method run =
        HookEnv.pinnedMethod(cl, "Xr.g", "b", List.class, data,
            HookEnv.pinned(cl, "kotlin.coroutines.jvm.internal.ContinuationImpl"));
    Method arrive = HookEnv.pinned(cl, "Tr.n").getDeclaredMethod("invoke", Object.class);
    for (AccessibleObject member : new AccessibleObject[] {entry, all, run, arrive}) member.setAccessible(true);
    AtomicReference<Callable<?>> again = new AtomicReference<>(() -> null);
    HookEnv.hook(
        arrive,
        chain -> {
          Object listener = chain.getThisObject(), got = chain.getArg(0);
          if (data.isInstance(got) && get(got, "dataList") != null) {
            List<Object> cards = new ArrayList<>((List<?>) get(got, "dataList")); // The filters change the list.
            again.set(
                () -> {
                  set(got, "dataList", new ArrayList<>(cards));
                  return arrive.invoke(listener, got);
                });
          }
          return chain.proceed();
        });
    HookEnv.hook(
        run,
        chain -> {
          List<?> steps = (List<?>) chain.getArg(0);
          Object shown = chain.getArg(1);
          // Without data this only resumes; with fewer steps it repeats the end of a run that already has our cards.
          if (steps != null && shown != null && steps.size() == ((List<?>) all.invoke(chain.getThisObject())).size()) {
            List<Object> cards = new ArrayList<>();
            for (Object info : (List<?>) get(shown, "dataList")) {
              int type = (int) get(get(info, "cardConfig"), "type"), picked = sizes().getInt(STOCK + type, type);
              Object other = picked == type || panel.get() == null ? null : config.invoke(panel.get(), picked);
              if (other != null) {
                set(info, "cardConfig", other);
                set(info, "typeNo", picked);
              }
              if (isUseful(get(info, "cardConfig"))) cards.add(info);
            }
            int limit = cards.isEmpty() ? -1 : (int) get(cards.get(0), "cardLimitNum");
            for (Object card : suggested(listed.get(), added.get())) {
              Object known = config.invoke(panel.get(), get(card, "type"));
              if (known == null) continue;
              cards.add(
                  entry.newInstance(
                      known, null, get(card, "type"), null, get(card, "name"), "", "1", 0, 3, RECOMMENDED, null, null, null,
                      -1, limit, null, null, null, null, null, null));
            }
            set(shown, "dataList", cards);
          }
          return chain.proceed();
        });
    // It fills an odd place with cards from a list of its own, which skips those it finds no entry for.
    ThreadLocal<Boolean> filling = new ThreadLocal<>();
    for (Method fill :
        new Method[] {
          HookEnv.pinnedMethod(cl, "qs.b", "a", List.class),
          HookEnv.pinnedMethod(cl, "qs.e", "a", List.class, List.class)
        }) {
      HookEnv.deoptimize(fill); // The lookup may be compiled into it.
      HookEnv.hook(
          fill,
          chain -> {
            filling.set(true);
            try {
              return chain.proceed();
            } finally {
              filling.remove();
            }
          });
    }
    HookEnv.hook(
        config,
        chain -> {
          Object card = chain.proceed();
          return card != null && filling.get() != null && !isUseful(card) ? null : card;
        });
    // The panel binds a new widget each time it shows a recommended one and never drops it, so an earlier one is reused.
    try {
      Method host = HookEnv.pinnedMethod(cl, "Lo.x", "f");
      host.setAccessible(true);
      HookEnv.hook(
          HookEnv.pinned(cl, "Lo.x").getDeclaredConstructor(
              cl.loadClass("com.oplus.assistantscreen.cardcontainer.model.CardInfo"), HookEnv.pinned(cl, "Hn.a")),
          chain -> {
            Object result = chain.proceed(), info = mappedField(chain.getThisObject(), "Lo.x", "a").get(chain.getThisObject());
            if ((int) get(info, "cardId") < RECOMMENDED || (int) get(info, "appWidgetId") >= 0) return result;
            AppWidgetProviderInfo widget = widget((int) get(info, "type"));
            if (widget == null || added.get() == null) return result;
            Set<Object> own = new HashSet<>();
            for (Object saved : (List<?>) mappedField(added.get(), "Nv.O", "g").get(added.get())) own.add(displayValue(savedDisplay(saved), "k"));
            AppWidgetManager manager = AppWidgetManager.getInstance(HookEnv.application());
            for (int id : ((AppWidgetHost) host.invoke(chain.getThisObject())).getAppWidgetIds()) {
              AppWidgetProviderInfo bound = own.contains(id) ? null : manager.getAppWidgetInfo(id);
              if (bound != null && bound.provider.equals(widget.provider)) {
                set(info, "appWidgetId", id);
                break;
              }
            }
            return result;
          });
    } catch (Exception | LinkageError missingReuse) {
      HookEnv.info("Panel widget reuse skipped");
    }
    // The panel enlarges a widget lower than its place until it fills the height, which cuts off its sides.
    try {
      HookEnv.hook(
          HookEnv.pinnedMethod(cl, "J4.a", "c"),
          chain -> {
            Object result = chain.proceed();
            ViewGroup host = (ViewGroup) mappedField(chain.getThisObject(), "J4.a", "b").get(chain.getThisObject());
            View child = host.getChildAt(0);
            if (child == null || child.getScaleX() <= 1 || child.getWidth() == 0 || child.getHeight() == 0) return result;
            float fit =
                Math.max(1, Math.min(1f * host.getWidth() / child.getWidth(), 1f * host.getHeight() / child.getHeight()));
            child.setScaleX(fit);
            child.setScaleY(fit);
            return result;
          });
    } catch (Exception | LinkageError missingFit) {
      HookEnv.info("Panel widget fit skipped");
    }
    return () -> again.get().call();
  }

  /** Advertisements, Chinese services, mini programs, whose contents arrive in Chinese, and cards of paused apps are not. */
  private static boolean isUseful(Object card) throws ReflectiveOperationException {
    return (int) get(card, "type") != BANNER
        && !(PANEL.equals(get(card, "packageName")) && (int) get(card, "category") == MINI_APP)
        && !isChinese(card)
        && !isPaused((String) get(card, "packageName"));
  }

  /** Never while the Korean switch is off, which leaves the Chinese cards in place. */
  private static boolean isChinese(Object card) throws ReflectiveOperationException {
    return inKorean && PanelNames.korean((String) get(card, "name")) == null;
  }

  /** Null when the app is not on the pad. */
  private static ApplicationInfo app(String pkg) {
    Context context = HookEnv.application();
    if (context == null || pkg == null) return null;
    try {
      return context.getPackageManager().getApplicationInfo(pkg, 0);
    } catch (PackageManager.NameNotFoundException e) {
      return null;
    }
  }

  /** Suspended or disabled: its cards only lead to "앱을 사용할 수 없음". */
  private static boolean isPaused(String pkg) {
    ApplicationInfo app = app(pkg);
    return app != null && (!app.enabled || (app.flags & ApplicationInfo.FLAG_SUSPENDED) != 0);
  }

  /** Apps that came with the pad are not. */
  private static boolean isInstalled(String pkg) {
    ApplicationInfo app = app(pkg);
    return app != null && (app.flags & ApplicationInfo.FLAG_SYSTEM) == 0;
  }

  /** One widget for each of the most used apps that have none in the panel yet and none the user turned down. */
  @SuppressLint("MissingPermission") // This runs inside the panel, which may read how long apps were used.
  private static List<Object> suggested(List<Object> cards, Object added) throws ReflectiveOperationException {
    Map<Object, Object> widgets = new HashMap<>();
    Set<Object> types = new HashSet<>(), placed = new HashSet<>();
    if (added != null) for (Object saved : (List<?>) mappedField(added, "Nv.O", "g").get(added)) types.add(displayValue(savedDisplay(saved), "d"));
    // The panel's own list of cards the user removed or doesn't want recommended.
    String refused =
        HookEnv.application()
            .getSharedPreferences("NegativeFeedbackRecord_pref", Context.MODE_PRIVATE)
            .getString("storage_name_recorder", "");
    for (Object card : cards)
      if ((int) get(card, "type") >= FIRST_TYPE) {
        String pkg = (String) get(card, "packageName");
        if (isChinese(card) || !isInstalled(pkg) || isPaused(pkg)) continue;
        widgets.putIfAbsent(pkg, card);
        if (types.contains(get(card, "type")) || refused.contains("\"b\":" + get(card, "type") + ",")) placed.add(pkg);
      }
    widgets.keySet().removeAll(placed);
    if (widgets.isEmpty()) return List.of();
    long now = System.currentTimeMillis();
    return HookEnv.application()
        .getSystemService(UsageStatsManager.class)
        .queryAndAggregateUsageStats(now - 7 * 86_400_000L, now)
        .values()
        .stream()
        .filter(app -> widgets.containsKey(app.getPackageName()) && app.getTotalTimeInForeground() > 0)
        .sorted(Comparator.comparingLong(UsageStats::getTotalTimeInForeground).reversed())
        .limit(SUGGESTED)
        .map(app -> widgets.get(app.getPackageName()))
        .collect(Collectors.toList());
  }

  /** OPPO makes one card per size, so another size means another card in the same place. */
  private static Map<Integer, Callable<?>> stockSizes(
      Object shown, Callable<?> recommendAgain, List<Object> cards, Object added) throws ReflectiveOperationException {
    Map<Integer, Callable<?>> out = new HashMap<>();
    int type = (int) get(shown, "type"), id = (int) get(shown, "cardId"), host = (int) get(shown, "hostId");
    Object now = null;
    for (Object card : cards) if ((int) get(card, "type") == type) now = card;
    if (now == null || added == null) return out;
    Class<?> from = added.getClass().getClassLoader().loadClass("com.oplus.card.display.domain.From");
    Object idle = from.getField("FROM_IDLE").get(null);
    Method add, remove;
    try {
      add = HookEnv.pinnedMethod(added.getClass().getClassLoader(), "Nv.O", "c", int.class, int.class, int.class, int.class, from, Integer.class, Bundle.class);
      remove = HookEnv.pinnedMethod(added.getClass().getClassLoader(), "Nv.O", "m", int.class, int.class, int.class, from);
    } catch (Exception | LinkageError missingSwap) {
      HookEnv.info("Panel card size swap skipped");
      return out;
    }
    List<Object> alike = alike(now, cards);
    for (Object card : alike) {
      int size = (int) get(card, "size");
      if (size == (int) get(now, "size") || ((int) get(card, "reservedFlag") & 1) != 0) continue;
      out.putIfAbsent(
          size,
          () -> {
            if (recommendAgain != null) { // The panel picks these again and again, so the size is remembered for all of them.
              SharedPreferences.Editor saved = sizes().edit();
              for (Object one : alike) saved.putInt(STOCK + get(one, "type"), (int) get(card, "type"));
              saved.apply();
              return recommendAgain.call();
            }
            int place = 0;
            for (Object saved : (List<?>) mappedField(added, "Nv.O", "g").get(added)) {
              Object old = savedDisplay(saved);
              if (displayValue(old, "d") == type && displayValue(old, "e") == id && displayValue(old, "i") == host) {
                // Added first, so a refusal (the panel is full) leaves the old card alone.
                Object refused = add.invoke(added, (int) get(card, "type"), place, -1, 0, idle, null, null);
                if ((int) refused == 0) remove.invoke(added, type, id, host, idle);
                else HookEnv.info("Panel card size refused: " + refused);
                return null;
              }
              place++;
            }
            return null;
          });
    }
    return out;
  }

  /** The cards that show the same thing: first those with the same service, then those with the same name. */
  private static List<Object> alike(Object now, List<Object> cards) throws ReflectiveOperationException {
    String service = String.valueOf(get(now, "serviceId"));
    List<Object> same = new ArrayList<>(), named = new ArrayList<>();
    if (!service.isEmpty())
      for (String one : WEATHER.contains(service) ? WEATHER : List.of(service))
        for (Object card : cards) if (one.equals(get(card, "serviceId"))) same.add(card);
    for (Object card : cards)
      if (get(now, "groupId").equals(get(card, "groupId")) && Objects.equals(get(now, "name"), get(card, "name")))
        named.add(card);
    same.addAll(named);
    return same;
  }

  /**
   * The panel moves 2x2 cards up to fill its lines, and when their number is odd, it puts a "위젯 추가" place after the
   * last one. This makes 2x1 cards count as 2x2 and 4x1 as 4x2, and gives the place the height of the card before it.
   */
  private static void offerEmptyPlace(ClassLoader cl, boolean exOnly) throws Exception {
    AtomicBoolean low = new AtomicBoolean();
    AtomicReference<Runnable> fit = new AtomicReference<>(() -> {});
    ThreadLocal<Map<Object, Object>> filling = new ThreadLocal<>();
    // Fills the lines, then calls the next one, which puts the original cards back.
    Class<?> from = cl.loadClass("com.oplus.card.display.domain.From");
    Method emptyPlace = emptyPlaceMethod(cl, from);
    int listIndex = emptyPlaceListIndex(emptyPlace.getParameterTypes(), from);
    if (emptyPlace.getReturnType() != void.class || Modifier.isStatic(emptyPlace.getModifiers()))
      throw new NoSuchMethodException("kx.f.c");
    HookEnv.hook(
        emptyPlace,
        chain -> {
          if (exOnly && !exLow) return chain.proceed();
          Map<Object, Object> originals = new IdentityHashMap<>();
          List<Object> counted = usual((List<?>) chain.getArg(listIndex), null, originals);
          filling.set(originals);
          try {
            Object[] args = chain.getArgs().toArray();
            args[listIndex] = counted;
            return chain.proceed(args);
          } finally {
            filling.remove();
          }
        });
    HookEnv.hook(
        HookEnv.pinnedMethod(cl, "kx.f", "a", ArrayList.class),
        chain -> {
          if (exOnly && !exLow) return chain.proceed();
          @SuppressWarnings("unchecked")
          List<Object> cards = (List<Object>) chain.getArg(0);
          Map<Object, Object> originals = filling.get() == null ? new IdentityHashMap<>() : filling.get();
          ArrayList<Object> counted = usual(cards, null, originals);
          Object result = chain.proceed(new Object[] {counted});
          counted.replaceAll(card -> originals.getOrDefault(card, card));
          cards.clear();
          cards.addAll(counted);
          for (int i = 1; i < cards.size(); i++)
            if (displayValue(cards.get(i), "d") == EMPTY_PLACE) low.set(isLowCard(cards.get(i - 1)));
          new Handler(Looper.getMainLooper()).post(() -> fit.get().run());
          return result;
        });
    HookEnv.hook(
        HookEnv.pinned(cl, "Yw.h").getDeclaredConstructor(Context.class),
        chain -> {
          Object result = chain.proceed();
          if (exOnly && !exLow) return result;
          View view = (View) chain.getThisObject();
          int[] full = {0};
          Runnable size =
              () -> {
                ViewGroup.LayoutParams place = view.getLayoutParams();
                if (place == null) return;
                if (full[0] == 0) full[0] = place.height;
                int height = low.get() ? lowHeight(full[0]) : full[0];
                if (place.height == height) return;
                place.height = height;
                view.setLayoutParams(place);
              };
          view.addOnAttachStateChangeListener(
              new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                  fit.set(size);
                  size.run();
                }

                @Override
                public void onViewDetachedFromWindow(View v) {}
              });
          return result;
        });
  }

  /** CN takes (From, List); EX reversed them to (List, From). */
  private static Method emptyPlaceMethod(ClassLoader cl, Class<?> from) throws ReflectiveOperationException {
    try {
      return HookEnv.pinnedMethod(cl, "kx.f", "c", from, List.class);
    } catch (NoSuchMethodException oldOrder) {
      try {
        return HookEnv.pinnedMethod(cl, "kx.f", "c", List.class, from);
      } catch (NoSuchMethodException swapped) {
        swapped.addSuppressed(oldOrder);
        throw swapped;
      }
    }
  }

  static int emptyPlaceListIndex(Class<?>[] parameters, Class<?> from) throws NoSuchMethodException {
    if (parameters.length == 2) {
      if (parameters[0] == from && parameters[1] == List.class) return 1;
      if (parameters[0] == List.class && parameters[1] == from) return 0;
    }
    throw new NoSuchMethodException("kx.f.c parameters");
  }

  /** The recommended area sorts and cuts its cards by size too, with their sizes in this part of them. */
  private static void arrange(Method sort, String part, boolean exOnly) {
    int list = sort.getParameterCount() - 1;
    HookEnv.hook(
        sort,
        chain -> {
          if (exOnly && !exLow) return chain.proceed();
          Map<Object, Object> originals = new IdentityHashMap<>();
          Object[] args = chain.getArgs().toArray();
          args[list] = usual((List<?>) args[list], part, originals);
          List<Object> sorted = new ArrayList<>((List<?>) chain.proceed(args));
          sorted.replaceAll(card -> originals.getOrDefault(card, card));
          return sorted;
        });
  }

  /** The cards with copies of the usual size in place of low ones, and which card each copy stands for. */
  private static ArrayList<Object> usual(List<?> cards, String part, Map<Object, Object> originals)
      throws ReflectiveOperationException {
    ArrayList<Object> out = new ArrayList<>();
    for (Object card : cards) {
      Object shown = card, sized = part == null ? card : get(card, part);
      if (isLowCard(sized)) {
        shown = sized = copy(sized);
        size(sized).set(sized, usual((int) size(sized).get(sized)));
        if (part != null) {
          shown = copy(card);
          set(shown, part, sized);
        }
        originals.put(shown, card);
      }
      out.add(shown);
    }
    return out;
  }

  /** The size of the same width and twice the height. */
  private static int usual(int low) {
    return low == WIDE ? 2 : 1;
  }

  /** In a saved card, or in an entry of the card list. */
  private static Field size(Object card) throws ReflectiveOperationException {
    return HookEnv.pinned(card.getClass().getClassLoader(), DISPLAY).isInstance(card)
        ? mappedField(card, DISPLAY, "b") : HookEnv.field(card.getClass(), "size");
  }

  private static boolean isLowCard(Object card) throws ReflectiveOperationException {
    int cardSize = (int) size(card).get(card);
    int type = HookEnv.pinned(card.getClass().getClassLoader(), DISPLAY).isInstance(card)
        ? displayValue(card, "d") : HookEnv.field(card.getClass(), "type").getInt(card);
    if (exPanel) return exLowSelected(type, cardSize, exLow, isExActive(type));
    return cardSize >= LOW && type >= FIRST_TYPE;
  }

  static boolean exLowSelected(int type, int cardSize, boolean lowOn, boolean active) {
    return lowOn && active && cardSize >= LOW && type >= FIRST_TYPE;
  }

  private static boolean isExActive(int type) {
    if (!exPanel) return false;
    synchronized (EX_LOCK) {
      return EX_ACTIVE.containsKey(type);
    }
  }

  /** Two 2x1 cards and the gap fill a 2x2 card. */
  private static int lowHeight(int full) {
    return full * 46 / 100;
  }

  /** Some widgets switch to another layout for a few seconds while nobody uses them, which looks like flicker. */
  private static void holdUpdates(ClassLoader cl) throws Exception {
    Map<View, Integer> layouts = new WeakHashMap<>();
    Map<View, Long> touches = new WeakHashMap<>();
    Map<View, RemoteViews[]> waiting = new WeakHashMap<>();
    HookEnv.hook(
        HookEnv.pinned(cl, "Qo.g").getDeclaredMethod("dispatchTouchEvent", MotionEvent.class),
        chain -> {
          // Scrolling over a widget ends in a cancel instead.
          if (((MotionEvent) chain.getArg(0)).getActionMasked() == MotionEvent.ACTION_UP)
            touches.put((View) chain.getThisObject(), SystemClock.uptimeMillis());
          return chain.proceed();
        });
    // What changed while the panel was closed arrives right after this and must not wait.
    long[] opened = {0};
    HookEnv.hook(
        HookEnv.pinned(cl, "Qo.b").getDeclaredMethod("startListening"),
        chain -> {
          opened[0] = SystemClock.uptimeMillis();
          return chain.proceed();
        });
    HookEnv.hook(
        HookEnv.pinned(cl, "Qo.a").getDeclaredMethod("updateAppWidget", RemoteViews.class),
        chain -> {
          AppWidgetHostView view = (AppWidgetHostView) chain.getThisObject();
          RemoteViews next = (RemoteViews) chain.getArg(0);
          Integer layout = next == null ? null : next.getLayoutId();
          long now = SystemClock.uptimeMillis();
          if (now - opened[0] > 1000
              && PanelUpdates.waits(layouts.get(view), layout, now - touches.getOrDefault(view, 0L))) {
            RemoteViews[] last = waiting.get(view);
            if (last == null) {
              RemoteViews[] mine = {next};
              waiting.put(view, mine);
              view.postDelayed(
                  () -> {
                    if (waiting.get(view) != mine) return;
                    layouts.remove(view); // Lets it through.
                    view.updateAppWidget(mine[0]);
                  },
                  PanelUpdates.WAIT_MS);
            } else {
              last[0] = next;
            }
            return null;
          }
          waiting.remove(view);
          touches.putIfAbsent(view, now); // A new view may still be getting its real content.
          layouts.put(view, layout);
          return chain.proceed();
        });
  }

  private static SharedPreferences sizes() {
    return HookEnv.application().getSharedPreferences("spectrum_sizes", Context.MODE_PRIVATE);
  }

  private static boolean isLow(AppWidgetProviderInfo info) {
    return info.minHeight <= LOW_DP * HookEnv.application().getResources().getDisplayMetrics().density;
  }

  /** The panel's number for the size the user picked, or else for the one closest to what the app asks for. */
  private static int size(int type, AppWidgetProviderInfo info) {
    float density = HookEnv.application().getResources().getDisplayMetrics().density;
    float width = info.minWidth / density;
    int own = info.minHeight / density > 160 ? 3 : width > 180 ? 2 : width > LOW_DP && isLow(info) ? LOW : 1;
    return sizes().getInt(String.valueOf(type), own);
  }

  /** An outline with the shape of that size. */
  private static Drawable icon(int size) {
    Configuration now = HookEnv.application().getResources().getConfiguration();
    boolean dark = (now.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    float dp = HookEnv.application().getResources().getDisplayMetrics().density;
    GradientDrawable box = new GradientDrawable();
    box.setStroke(Math.round(1.7f * dp), dark ? Color.WHITE : Color.BLACK);
    box.setColor(Color.TRANSPARENT);
    box.setCornerRadius(3 * dp);
    int side = Math.round((size == 1 || size == LOW ? 6 : 3) * dp);
    int top = Math.round((size >= LOW ? 9 : size == 3 ? 3 : size == 2 ? 7 : 6) * dp);
    LayerDrawable icon = new LayerDrawable(new Drawable[] {box});
    icon.setLayerSize(0, Math.round(24 * dp) - 2 * side, Math.round(24 * dp) - 2 * top);
    icon.setLayerInset(0, side, top, side, top);
    return icon;
  }

  private interface Maker {
    Object of(int type) throws ReflectiveOperationException;
  }

  private static List<?> more(int tab, List<?> cards, Maker maker) throws ReflectiveOperationException {
    if (cards == null || !MORE.containsKey(tab)) return cards;
    Set<Object> all = new LinkedHashSet<>(cards);
    for (int type : MORE.get(tab)) all.add(maker.of(type));
    return new ArrayList<>(all);
  }

  /** The widgets offered to the panel, all of them or one app's. Those that need a setup screen are left out. */
  private static List<AppWidgetProviderInfo> widgets(String pkg) {
    List<AppWidgetProviderInfo> out = new ArrayList<>();
    Context context = HookEnv.application();
    if (context == null) return out;
    AppWidgetManager manager = AppWidgetManager.getInstance(context);
    for (AppWidgetProviderInfo info :
        pkg == null
            ? manager.getInstalledProvidersForProfile(Process.myUserHandle())
            : manager.getInstalledProvidersForPackage(pkg, Process.myUserHandle())) {
      boolean setup =
          info.configure != null
              && (info.widgetFeatures & AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL) == 0;
      boolean hidden = (info.widgetFeatures & AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER) != 0;
      boolean home = (info.widgetCategory & AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN) != 0;
      if (home && !setup && !hidden) out.add(info);
    }
    return out;
  }

  private static AppWidgetProviderInfo widget(int type) {
    if (type < FIRST_TYPE) return null;
    ComponentName target = null;
    if (exPanel) {
      synchronized (EX_LOCK) {
        target = EX_ACTIVE.get(type);
      }
      if (target == null) return null;
    } else {
      SharedPreferences saved = HookEnv.application().getSharedPreferences("spectrum_widgets", Context.MODE_PRIVATE);
      for (Map.Entry<String, ?> entry : saved.getAll().entrySet())
        if (entry.getValue() instanceof Integer && (Integer) entry.getValue() == type) {
          target = ComponentName.unflattenFromString(entry.getKey());
          break;
        }
      if (target == null) return null;
    }
    for (AppWidgetProviderInfo info : widgets(null)) if (target.equals(info.provider)) return info;
    return null;
  }

  /** The panel saves cards by number, so a widget keeps the number it got first. */
  private static int type(ComponentName widget) {
    return type(widget, Set.of());
  }

  private static synchronized int type(ComponentName widget, Set<Integer> reserved) {
    SharedPreferences saved =
        HookEnv.application().getSharedPreferences("spectrum_widgets", Context.MODE_PRIVATE);
    String key = widget.flattenToString();
    int type = saved.getInt(key, 0);
    if (type >= FIRST_TYPE) return type;
    Set<Integer> used = new HashSet<>(reserved);
    for (Object value : saved.getAll().values()) if (value instanceof Integer) used.add((Integer) value);
    int next = FIRST_TYPE;
    while (used.contains(next)) next++;
    saved.edit().putInt(key, next).apply();
    return next;
  }

  private static List<Object> withWidgets(List<?> cards) throws ReflectiveOperationException {
    List<Object> all = new ArrayList<>();
    // Apps that already have panel cards keep only those.
    Set<Object> known = new HashSet<>();
    Context context = HookEnv.application();
    Set<Object> owners = new HashSet<>();
    if (context != null) {
      try {
        for (AppWidgetProviderInfo info : AppWidgetManager.getInstance(context).getInstalledProviders())
          owners.add(info.provider.getPackageName());
      } catch (RuntimeException e) {
        HookEnv.error("Panel widget owners", e);
      }
    }
    // The mini program version of an app's card names the panel as its owner, but shares the app's group.
    Set<Object> paused = new HashSet<>();
    for (Object card : cards) if (isPaused((String) get(card, "packageName"))) paused.add(get(card, "groupId"));
    paused.removeAll(MIXED);
    for (Object card : cards) {
      boolean hide =
          isPaused((String) get(card, "packageName"))
              || PANEL.equals(get(card, "packageName")) && paused.contains(get(card, "groupId"));
      try {
        card = inKorean ? korean(card) : copy(card);
      } catch (ReflectiveOperationException | RuntimeException e) {
        HookEnv.error("Panel card translation", e);
        card = copy(card);
      }
      if (hide) set(card, "reservedFlag", (int) get(card, "reservedFlag") | HIDDEN);
      // OPPO leaves this empty, and then the home screen list has one row for an app's cards and one for its widgets.
      Object pkg = get(card, "packageName");
      if (owners.contains(pkg) && TextUtils.isEmpty((String) get(card, "bizPkgName"))) set(card, "bizPkgName", pkg);
      all.add(card);
      if (((int) get(card, "reservedFlag") & HIDDEN) != HIDDEN) known.add(pkg);
    }
    if (!addsWidgets || cards.isEmpty() || context == null) return all;
    try {
      return appendWidgets(context, cards, new ArrayList<>(all), known);
    } catch (ReflectiveOperationException | RuntimeException e) {
      HookEnv.error("Panel widget list", e);
      return all;
    }
  }

  private static List<Object> appendWidgets(Context context, List<?> cards, List<Object> all, Set<Object> known)
      throws ReflectiveOperationException {
    PackageManager packages = context.getPackageManager();
    Map<File, Supplier<Drawable>> pictures = new HashMap<>();
    for (AppWidgetProviderInfo info : widgets(null)) {
      String pkg = info.provider.getPackageName();
      if (known.contains(pkg) || isPaused(pkg)) continue;
      ApplicationInfo app = info.getActivityInfo().applicationInfo;
      String[] images = widgetImages(context, packages, app, info, pkg, pictures);
      Object card = copy(cards.get(0));
      int type = type(info.provider);
      set(card, "type", type);
      set(card, "groupId", FIRST_TYPE | pkg.hashCode() & 0xFFFFF);
      set(card, "groupTitle", app.loadLabel(packages).toString());
      set(card, "groupIcon", images[0]);
      set(card, "category", WIDGET);
      set(card, "displayArea", PANEL_ONLY);
      set(card, "size", size(type, info));
      set(card, "name", info.loadLabel(packages));
      set(card, "packageName", pkg);
      set(card, "componentName", info.provider.getClassName());
      set(card, "preview", images[1]);
      set(card, "previewSw480", images[1]);
      set(card, "defaultSubscribed", 0);
      set(card, "reservedFlag", 0);
      for (String text : new String[] {"desc", "serviceId", "settingUrl"}) set(card, text, "");
      all.add(card);
    }
    new Thread(() -> draw(new File(context.getCacheDir(), PICTURES), pictures)).start();
    // shortcut: read when the panel starts, so an app installed later shows up after its next start.
    HookEnv.info("panel cards: " + cards.size() + " + " + (all.size() - cards.size()));
    return all;
  }

  /** OPPO's own cards arrive in Korean where they work outside China, so a Chinese name marks a Chinese service. */
  private static Object korean(Object card) throws ReflectiveOperationException {
    int flags = (int) get(card, "reservedFlag");
    if ((flags & HIDDEN) == HIDDEN) return copy(card);
    String name = PanelNames.korean((String) get(card, "name"));
    String group = PanelNames.korean((String) get(card, "groupTitle"));
    card = copy(card);
    if (name == null) {
      set(card, "reservedFlag", flags | HIDDEN);
      return card;
    }
    set(card, "name", name);
    set(card, "groupTitle", group == null ? name : group);
    if (PanelNames.korean((String) get(card, "desc")) == null) set(card, "desc", "");
    String picture = picture((String) get(card, "packageName"), (String) get(card, "preview"));
    if (picture != null) for (String field : new String[] {"preview", "previewSw480"}) set(card, field, picture);
    return card;
  }

  /** Our copy of a preview with Korean drawn over its Chinese, made by build/locale-ko/pictures/draw.py. */
  private static String picture(String pkg, String url) {
    Context context = HookEnv.application();
    if (context == null) return null;
    PackageManager packages = context.getPackageManager();
    try {
      int inside = PanelNames.resource(url); // A picture in the card's own app.
      String name =
          inside == 0
              ? PanelNames.picture(url)
              : "panel_" + packages.getResourcesForApplication(pkg).getResourceEntryName(inside);
      if (name == null) return null;
      int id = packages.getResourcesForApplication(OURS).getIdentifier(name, "drawable", OURS);
      // By name: numbers change with our updates, and the panel keeps loaded pictures by address.
      return id == 0 ? null : "android.resource://" + OURS + "/drawable/" + name;
    } catch (PackageManager.NameNotFoundException | Resources.NotFoundException e) {
      return null;
    }
  }

  private static boolean isXml(PackageManager packages, ApplicationInfo app, int id) {
    try {
      TypedValue value = new TypedValue();
      packages.getResourcesForApplication(app).getValue(id, value, true);
      return String.valueOf(value.string).endsWith(".xml");
    } catch (Exception e) {
      return false;
    }
  }

  /** Draws the pictures that are missing and drops those of removed or updated apps. */
  private static synchronized void draw(File dir, Map<File, Supplier<Drawable>> pictures) {
    dir.mkdirs();
    File[] old = dir.listFiles();
    if (old != null) for (File file : old) if (!pictures.containsKey(file)) file.delete();
    pictures.forEach(
        (file, source) -> {
          if (file.exists()) return;
          try {
            Drawable drawable = source.get();
            if (drawable == null) return;
            int width = drawable.getIntrinsicWidth(), height = drawable.getIntrinsicHeight();
            if (width <= 0 || height <= 0) width = height = 192;
            float scale = Math.min(1, 800f / Math.max(width, height));
            Bitmap bitmap =
                Bitmap.createBitmap(
                    Math.max(1, (int) (width * scale)), Math.max(1, (int) (height * scale)), Bitmap.Config.ARGB_8888);
            drawable.setBounds(0, 0, bitmap.getWidth(), bitmap.getHeight());
            drawable.draw(new Canvas(bitmap));
            File part = new File(dir, "part");
            try (FileOutputStream out = new FileOutputStream(part)) {
              bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
            part.renameTo(file);
          } catch (Exception | OutOfMemoryError e) {
            HookEnv.error("Panel picture " + file.getName(), e);
          }
        });
  }

  /** A field-by-field copy, so fields this code doesn't know keep a value the panel accepts. */
  private static Object copy(Object card) throws ReflectiveOperationException {
    Class<?> unsafe = Class.forName("sun.misc.Unsafe");
    Object copy =
        unsafe.getMethod("allocateInstance", Class.class).invoke(HookEnv.field(unsafe, "theUnsafe").get(null), card.getClass());
    for (Field f : card.getClass().getDeclaredFields())
      if (!Modifier.isStatic(f.getModifiers())) {
        f.setAccessible(true);
        f.set(copy, f.get(card));
      }
    return copy;
  }

  private static Field mappedField(Object card, String owner, String name) throws ReflectiveOperationException {
    Field field = HookEnv.pinnedField(card.getClass().getClassLoader(), owner, name);
    if (!field.getDeclaringClass().isInstance(card)) throw new NoSuchFieldException(owner + "." + name);
    return field;
  }

  private static int displayValue(Object display, String name) throws ReflectiveOperationException {
    return mappedField(display, DISPLAY, name).getInt(display);
  }

  private static Object savedDisplay(Object saved) throws ReflectiveOperationException {
    return uniqueField(saved.getClass(), HookEnv.pinned(saved.getClass().getClassLoader(), DISPLAY)).get(saved);
  }

  static Field uniqueField(Class<?> owner, Class<?> type) throws NoSuchFieldException {
    Field found = null;
    for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
      for (Field field : c.getDeclaredFields()) {
        if (Modifier.isStatic(field.getModifiers()) || field.getType() != type) continue;
        if (found != null) throw new NoSuchFieldException("Ambiguous " + type.getName());
        found = field;
      }
    }
    if (found == null) throw new NoSuchFieldException(type.getName());
    found.setAccessible(true);
    return found;
  }

  private static Object get(Object card, String name) throws ReflectiveOperationException {
    return HookEnv.field(card.getClass(), name).get(card);
  }

  private static void set(Object card, String name, Object value) throws ReflectiveOperationException {
    HookEnv.field(card.getClass(), name).set(card, value);
  }
}
