// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import static dev.opd.spectrum.Lang.tr;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;
import dev.opd.spectrum.google.PlayStore;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** OPPO's search app 11.67.4: Play Store apps in its own app rows, and a switch for them in its search range. */
final class PlaySearchHooks {
  private PlaySearchHooks() {}

  private static final String QSB = "com.heytap.quicksearchbox.", PLAY = "com.android.vending", TITLE = "Play 스토어";
  /** The switch, in the search app's own settings. */
  private static final String KEY = "play_store";
  /** Only Play's apps have icons from here, which tells their rows from App Market's. */
  private static final String ICONS = "https://play-lh.googleusercontent.com/";
  private static final int RATING_ROW = 3;
  private static final LruCache<String, List<PlayStore.App>> cache = new LruCache<>(8);

  private static Class<?> item;
  private static Method enabled;

  static void install(ClassLoader cl) throws Exception {
    item = cl.loadClass(QSB + "core.localsearch.data.OnlineAppObject");
    Class<?> settings = cl.loadClass(QSB + "common.manager.SearchSettingSpManager");
    Method instance = settings.getMethod("getInstance");
    enabled = settings.getMethod("getBoolean", String.class, boolean.class);

    Class<?> result = cl.loadClass(QSB + "core.localsearch.SearchResult");

    Class<?> results = cl.loadClass(QSB + "core.localsearch.SearchResultList");
    Method addItems = result.getMethod("addItems", List.class);
    // The Apps tab. Its request class is obfuscated; the tab implements that class's callback.
    Class<?> callback = HookEnv.pinned(cl, QSB + "core.net.fetcher.m0$a");
    Class<?> fetcher = HookEnv.pinned(cl, QSB + "core.net.fetcher.m0");
    Method deliver = HookEnv.pinnedMethod(cl, QSB + "core.net.fetcher.m0$a", "a", results);
    if (!callback.isAssignableFrom(cl.loadClass(QSB + "ui.fragment.resultFragment.OnlineAppFragment"))
        || deliver.getReturnType() != void.class) throw new NoSuchMethodException("Apps tab callback");
    Constructor<?> newResult = result.getConstructor(String.class, String.class, String.class);
    Method fetch = HookEnv.pinnedMethod(cl, QSB + "core.net.fetcher.m0", "a", String.class, String.class, fetcher, String.class, callback);
    if (!Modifier.isStatic(fetch.getModifiers()) || fetch.getReturnType() != void.class)
      throw new NoSuchMethodException("Apps tab request");
    clicks(cl);
    row(cl);
    title(cl, result);
    HookEnv.hook(
        fetch,
        chain -> {
          if (!on(instance)) return chain.proceed();
          String query = (String) chain.getArg(0);
          Object tab = chain.getArg(4);
          Object found = newResult.newInstance("appTabAppCard", query, chain.getArg(1));
          set(found, "setCardId", "1600");
          addItems.invoke(found, rows(search(query), (String) chain.getArg(3), Integer.MAX_VALUE));
          Object list = results.getConstructor().newInstance();
          results.getMethod("addResult", result).invoke(list, found);
          new Handler(Looper.getMainLooper()).post(() -> {
            try {
              deliver.invoke(tab, list);
            } catch (Exception e) {
              HookEnv.error("Play results not shown", e);
            }
          });
          return null;
        });
    // The App Market card among all results.
    Method source = result.getMethod("getSourceKey"), query = result.getMethod("getQuery");
    HookEnv.hook(
        addItems,
        chain -> {
          Object card = chain.getThisObject();
          if (!"onlineMarketApp".equals(source.invoke(card)) || !on(instance)) return chain.proceed();
          int size = ((List<?>) chain.getArg(0)).size();
          return chain.proceed(new Object[] {
            Looper.myLooper() == Looper.getMainLooper() ? List.of() : rows(search((String) query.invoke(card)), "", size)
          });
        });
    try {
      related(cl);
    } catch (ReflectiveOperationException otherBuild) {
      HookEnv.info("Similar Play apps skipped");
    }
    range(cl, instance); // Last: no switch unless the rest is in place.
    HookEnv.info("Play search ready");
  }

  private static boolean on(Method instance) throws Exception {
    return (Boolean) enabled.invoke(instance.invoke(null), KEY, true);
  }

  /** "Play 스토어" after App Market in the search range settings. */
  private static void range(ClassLoader cl, Method instance) throws Exception {
    Class<?> manager = cl.loadClass(QSB + "common.manager.OnlineSearchItemManager");
    Class<?> entry = cl.loadClass(manager.getName() + "$OnlineSearchItem");
    Method name = entry.getMethod("getNameResId"), icon = entry.getMethod("getDefaultIconResId");
    Constructor<?> create = entry.getConstructor(
        String.class, int.class, Integer.class, Integer.class, boolean.class, String.class, String.class, Integer.class);
    HookEnv.hook(
        manager.getMethod("getAllOnlineSearchItems"),
        chain -> {
          List<Object> list = new ArrayList<>((List<?>) chain.proceed());
          Object market = list.get(0);
          list.add(1, create.newInstance(KEY, name.invoke(market), null, icon.invoke(market), true, "", "", null));
          return list;
        });
    HookEnv.hook(
        manager.getDeclaredMethod("getPackageNameForItem", String.class),
        chain -> KEY.equals(chain.getArg(0)) ? PLAY : chain.proceed());
    // Play's apps go in the App Market card, so with App Market off the server must still send it.
    Method server = entry.getMethod("getServerId");
    HookEnv.hook(
        manager.getDeclaredMethod("getDisabledItemServerIds"),
        chain -> {
          List<Object> off = new ArrayList<>((List<?>) chain.proceed());
          List<?> all = (List<?>) manager.getMethod("getAllOnlineSearchItems").invoke(chain.getThisObject());
          if (on(instance)) off.remove(server.invoke(all.get(0)));
          return off;
        });
    Class<?> preference = cl.loadClass("androidx.preference.Preference");
    Method key = preference.getMethod("getKey");
    HookEnv.hook(
        preference.getMethod("setTitle", CharSequence.class),
        chain -> KEY.equals(key.invoke(chain.getThisObject())) ? chain.proceed(new Object[] {TITLE}) : chain.proceed());
  }

  /** A tap on the row, or on its button while the app isn't installed, opens the app's Play Store page. */
  private static void clicks(ClassLoader cl) throws Exception {
    List<Method> candidates = Compatibility.clicks(HookEnv.pinned(cl, "jg.b"), item);
    if (candidates.size() != 2) throw new NoSuchMethodException("app row clicks");
    for (int i = 0; i < candidates.size(); i++) {
      Method method = candidates.get(i);
      boolean button = i == 0;
      HookEnv.hook(
          method,
          chain -> {
            if (!fromPlay(chain.getArg(0))) return chain.proceed();
            open((String) item.getMethod("getPkgName").invoke(chain.getArg(0)), button);
            return button ? null : false;
          });
    }
  }

  /** Entry-point verification kept in a nested class so JVM tests can run without {@code XposedInterface}. */
  static final class Compatibility {
    private Compatibility() {}

    /** The unique button (4 args) and row (5 args before 17.0.2.300, 3 after it) handlers, or empty. */
    static List<Method> clicks(Class<?> owner, Class<?> item) {
      if (owner == null || item == null) return List.of();
      Method button = null, row = null;
      for (Method method : owner.getDeclaredMethods()) {
        if (!Modifier.isStatic(method.getModifiers())) continue;
        Class<?>[] types = method.getParameterTypes();
        if (types.length == 0 || types[0] != item) continue;
        if (types.length == 4 && types[1] == String.class && types[2] == Context.class
            && method.getReturnType() == void.class) {
          if (button != null) return List.of();
          button = method;
        } else if (method.getReturnType() == boolean.class
            && (types.length == 5 && types[1] == int.class && types[3] == String.class && types[4] == String.class
                || types.length == 3 && types[1] == int.class)) {
          if (row != null) return List.of();
          row = method;
        }
      }
      return button == null || row == null ? List.of() : List.of(button, row);
    }
  }

  /** Play's results have no privacy, permission, introduction or version to show under the name. */
  private static void row(ClassLoader cl) throws Exception {
    Class<?> holder = cl.loadClass(QSB + "ui.fragment.resultFragment.viewHolder.OnlineMarketAppStyleCViewHolder");
    var view = holder.getField("itemView");
    for (Method method : holder.getDeclaredMethods()) {
      if (method.getParameterCount() != 1 || method.getParameterTypes()[0] != item || method.isSynthetic()) continue;
      HookEnv.hook(
          method,
          chain -> {
            Object done = chain.proceed();
            View row = (View) view.get(chain.getThisObject());
            int shown = fromPlay(chain.getArg(0)) ? View.GONE : View.VISIBLE;
            for (String part : new String[] {
              "tv_single_privacy", "single_privacy_divider", "tv_single_permission", "single_permission_divider",
              "tv_single_desc", "single_desc_divider", "tv_single_version", "single_version_divider"
            }) {
              View found = row.findViewById(row.getResources().getIdentifier(part, "id", SearchHooks.STOCK));
              if (found != null) found.setVisibility(shown);
            }
            return done;
          });
    }
  }

  /** The card's title is always "앱 마켓". */
  private static void title(ClassLoader cl, Class<?> result) throws Exception {
    Class<?> holder = cl.loadClass(QSB + "ui.fragment.resultFragment.viewHolder.CardHeaderViewHolder");
    var view = holder.getField("itemView");
    Method items = result.getMethod("getResultItems");
    for (Method method : holder.getDeclaredMethods()) {
      Class<?>[] types = method.getParameterTypes();
      if (types.length != 3 || types[1] != result || types[2] != String.class || method.getReturnType() != void.class) continue;
      HookEnv.hook(
          method,
          chain -> {
            Object done = chain.proceed();
            List<?> apps = (List<?>) items.invoke(chain.getArg(1));
            if (apps.isEmpty() || !item.isInstance(apps.get(0)) || !fromPlay(apps.get(0))) return done;
            View header = (View) view.get(chain.getThisObject());
            ArrayList<View> found = new ArrayList<>();
            header.findViewsWithText(found, header.getResources().getString(
                header.getResources().getIdentifier("search_result_online_card_text_title_01", "string", SearchHooks.STOCK)),
                View.FIND_VIEWS_WITH_TEXT);
            for (View label : found) if (label instanceof TextView text) text.setText(TITLE);
            return done;
          });
    }
  }

  /** The row of five apps under one whose install button was tapped: App Market's picks, or for Play's apps those on their Play page. */
  private static void related(ClassLoader cl) throws Exception {
    Class<?> request = HookEnv.pinned(cl, QSB + "core.net.fetcher.b");
    Field id = HookEnv.pinnedField(cl, QSB + "core.net.fetcher.b", "e"), waiting = HookEnv.pinnedField(cl, QSB + "core.net.fetcher.b", "g");
    id.setAccessible(true);
    waiting.setAccessible(true);
    Method deliver = HookEnv.pinnedMethod(cl, QSB + "core.net.fetcher.d$a", "a", List.class, List.class, Map.class);
    if (id.getType() != String.class || !WeakReference.class.isAssignableFrom(waiting.getType())
        || deliver.getReturnType() != void.class || Modifier.isStatic(id.getModifiers()) || Modifier.isStatic(waiting.getModifiers()))
      throw new NoSuchMethodException("similar apps request");
    HookEnv.hook(
        request.getMethod("run"),
        chain -> {
          String app = (String) id.get(chain.getThisObject());
          if (app.indexOf('.') < 0) return chain.proceed(); // App Market's IDs are numbers.
          List<Object> rows = rows(apps("apps/details?id=" + URLEncoder.encode(app, "UTF-8")), "", Integer.MAX_VALUE);
          Object card = ((WeakReference<?>) waiting.get(chain.getThisObject())).get();
          if (card != null) new Handler(Looper.getMainLooper()).post(() -> {
            try {
              deliver.invoke(card, rows, List.of(), Map.of());
            } catch (Exception e) {
              HookEnv.error("Similar Play apps not shown", e);
            }
          });
          return null;
        });
    // Play lists similar apps, not what others installed too.
    Class<?> view = cl.loadClass(QSB + "ui.card.searchresults.view.RecommendOnlineView"), data = HookEnv.pinned(cl, "sg.d$a");
    Method apps = HookEnv.pinnedMethod(cl, "sg.d$a", "d"), title = view.getMethod("setTitle", String.class);
    for (Method method : view.getDeclaredMethods()) {
      if (method.getParameterCount() != 4 || method.getParameterTypes()[0] != data || method.getReturnType() != void.class) continue;
      if (!method.equals(HookEnv.pinnedMethod(cl, QSB + "ui.card.searchresults.view.RecommendOnlineView", "l", method.getParameterTypes()))) continue;
      HookEnv.hook(
          method,
          chain -> {
            Object done = chain.proceed();
            List<?> shown = (List<?>) apps.invoke(chain.getArg(0));
            if (!shown.isEmpty() && fromPlay(shown.get(0))) title.invoke(chain.getThisObject(), "비슷한 앱");
            return done;
          });
    }
  }

  private static boolean fromPlay(Object app) throws Exception {
    return app != null && String.valueOf(item.getMethod("getPicUrl").invoke(app)).startsWith(ICONS);
  }

  static void open(String id, boolean button) {
    Context app = HookEnv.application();
    if (button && start(app, app.getPackageManager().getLaunchIntentForPackage(id))) return;
    String details = "details?id=" + Uri.encode(id);
    Intent store = new Intent(Intent.ACTION_VIEW, Uri.parse("market://" + details)).setPackage(PLAY);
    if (HookEnv.canOpen(app, store) && start(app, store)) return;
    if (!start(app, new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/" + details))))
      Toast.makeText(app, tr("웹 브라우저가 없습니다."), Toast.LENGTH_SHORT).show();
  }

  private static boolean start(Context app, Intent intent) {
    if (intent == null) return false;
    try {
      app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      return true;
    } catch (ActivityNotFoundException | SecurityException unavailable) {
      return false;
    }
  }

  /** Empty when Play can't be reached, so nothing from App Market fills in for it. */
  private static List<Object> rows(List<PlayStore.App> apps, String scenes, int max) throws Exception {
    List<Object> rows = new ArrayList<>();
    for (PlayStore.App app : apps) {
      if (rows.size() == max) break;
      Object row = item.getConstructor(String.class).newInstance(app.name());
      set(row, "setPkgName", app.id());
      set(row, "setAppId", app.id());
      set(row, "setPicUrl", app.icon());
      set(row, "setIconUrl", app.icon());
      set(row, "setScore", app.score().isEmpty() ? "-" : app.score());
      set(row, "setInstallTime", app.installs());
      set(row, "setDeveloper", app.developer());
      set(row, "setSearchScenes", scenes);
      item.getMethod("setAppDisplayStyle", int.class).invoke(row, RATING_ROW);
      rows.add(row);
    }
    return rows;
  }

  private static void set(Object target, String setter, String value) throws Exception {
    target.getClass().getMethod(setter, String.class).invoke(target, value);
  }

  private static List<PlayStore.App> search(String query) throws IOException {
    return apps("search?c=apps&q=" + URLEncoder.encode(query, "UTF-8"));
  }

  private static List<PlayStore.App> apps(String page) {
    List<PlayStore.App> known = cache.get(page);
    if (known != null) return known;
    try {
      known = PlayStore.parse(read((HttpURLConnection) new URL("https://play.google.com/store/" + page
          + "&hl=" + Locale.getDefault().getLanguage()).openConnection()));
      cache.put(page, known);
      return known;
    } catch (Exception e) {
      HookEnv.error("Play search failed", e);
      return Collections.emptyList();
    }
  }

  static String read(HttpURLConnection http) throws IOException {
    http.setConnectTimeout(6000);
    http.setReadTimeout(6000);
    try (InputStream in = http.getInputStream()) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } finally {
      http.disconnect();
    }
  }
}
