// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.TextView;
import dev.opd.spectrum.google.Rankings;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;

/** OPPO's search app (verified on 11.67.4.20): Korea's rankings in the popular search card, in place of its Chinese ones. */
final class RankHooks {
  private RankHooks() {}

  private static final String QSB = "com.heytap.quicksearchbox.", PROTO = "com.heytap.docksearch.proto.";
  private static final String TRENDS = "https://trends.google.com/", GAME = "market://details?id=", VIDEOS = "https://www.youtube.com/results?search_query=";
  private static final String MORPHE = "app.morphe.android.youtube";
  private static final int TEXT_ROWS = 1, PICTURE_ROWS = 4, OTHER_APP = 2, RESULT_PAGE = 3;
  private static final long MINUTE = 60_000, DAY = 24 * 60 * MINUTE;

  private interface Loader {
    List<Rankings.Row> load() throws Exception;
  }

  /** One tab. Its ID is also its list's, and must not be one that the app treats specially. */
  private static final class Tab {
    final int id;
    final String title;
    final long refresh;
    final Loader loader;
    List<Rankings.Row> rows = List.of();
    long loaded, tried;

    Tab(int id, String title, int minutes, Loader loader) {
      this.id = id;
      this.title = title;
      this.refresh = minutes * MINUTE;
      this.loader = loader;
    }
  }

  private static final List<Tab> tabs = List.of(
      new Tab(9101, "Google", 10, () -> Rankings.google(get(TRENDS + "trending/rss?geo=KR", null))),
      new Tab(9105, "네이버", 10, () -> Rankings.signal(get("https://api.signal.bz/news/realtime", null))),
      new Tab(9103, "Play 게임", 60, () -> Rankings.games(get("https://play.google.com/store/games?hl=ko&gl=KR", null))),
      new Tab(9104, "YouTube", 60, RankHooks::youtube));

  private static ClassLoader loader;
  private static Object last;
  private static boolean restored;

  static void install(ClassLoader cl) throws Exception {
    loader = cl;
    Class<?> entity = cl.loadClass(QSB + "data.rankdata.HotRankEntity");
    Class<?> manager = cl.loadClass(QSB + "common.manager.HomeRankCardManager");
    Method show = manager.getDeclaredMethod("notifyRankCardView", cl.loadClass(QSB + "data.HomeEntity"), long.class, long.class, String.class);
    show.setAccessible(true);
    Field instance = manager.getField("INSTANCE"); // Reading it sets the manager up, which fails before the app has started.
    Runnable refresh = () -> {
      try {
        show.invoke(instance.get(null), last, 0L, 0L, "INIT");
      } catch (Exception e) {
        HookEnv.error("Rankings not shown", e);
      }
    };
    Class<?> builder = HookEnv.pinned(cl, QSB + "common.utils.e1$a");
    HookEnv.pinned(cl, QSB + "common.utils.e1").getConstructor(builder);
    for (String text : new String[] {"i", "g", "j"}) HookEnv.pinnedMethod(cl, QSB + "common.utils.e1$a", text, String.class);
    HookEnv.pinnedMethod(cl, QSB + "common.utils.e1$a", "f", int.class);
    HookEnv.pinnedMethod(cl, QSB + "common.utils.e1$a", "h", boolean.class);
    taps(cl);
    HookEnv.hook(
        cl.loadClass(QSB + "common.manager.RankUserSwitchFilter").getMethod("filter", entity),
        chain -> {
          Object all = chain.getArg(0), shown = chain.proceed();
          if (all == null) return null;
          last = all;
          load(refresh);
          return korean(entity, all, shown);
        });
    // The switches for the tabs, in the card's settings.
    Class<?> item = cl.loadClass(QSB + "common.manager.RankManageItem");
    HookEnv.hook(
        manager.getMethod("getRankManageList"),
        chain -> {
          List<Object> items = new ArrayList<>((List<?>) chain.proceed());
          for (int i = 0; i < items.size() && i < tabs.size(); i++)
            items.set(i, item.getConstructor(String.class, String.class).newInstance(get(items.get(i), "getKey"), tabs.get(i).title));
          return items;
        });
    // "더보기" opens a page with the Chinese lists.
    HookEnv.hook(
        cl.loadClass(QSB + "ui.card.HotRankView").getDeclaredMethod("setHotWordData", entity),
        chain -> {
          Object done = chain.proceed();
          View card = (View) chain.getThisObject();
          View more = card.findViewById(card.getResources().getIdentifier("moreButton", "id", SearchHooks.STOCK));
          if (more != null) more.setVisibility(View.GONE);
          return done;
        });
    engine(cl);
    HookEnv.info("Korean rankings ready");
  }

  /** The app's own four tabs can each be turned off, so ours go by their places. An entity without tabs hides the card. */
  private static Object korean(Class<?> type, Object all, Object shown) throws Exception {
    Method titles = type.getMethod("getShowTitleList"), cards = type.getMethod("getShowCardMap");
    List<?> places = (List<?>) titles.invoke(all), kept = (List<?>) titles.invoke(shown);
    Map<Integer, Object> lists = new LinkedHashMap<>();
    List<Object> names = new ArrayList<>();
    if (!kept.isEmpty()) {
      Object sample = ((Map<?, ?>) cards.invoke(shown)).values().iterator().next();
      Object info = sample.getClass().getMethod("getRankCard").invoke(sample);
      synchronized (tabs) {
        for (int i = 0; i < tabs.size(); i++) {
          Tab tab = tabs.get(i);
          if (i < places.size() && !kept.contains(places.get(i)) || tab.rows.isEmpty()) continue;
          names.add(title(tab, names.isEmpty()));
          lists.put(tab.id, card(tab, info));
        }
      }
    }
    Constructor<?> create = type.getConstructor(int.class, Map.class, List.class, boolean.class, String.class, String.class, String.class, String.class);
    Object made = create.newInstance(
        lists.isEmpty() ? 0 : lists.keySet().iterator().next(), lists, names, get(all, "isSecondPage"),
        get(all, "getStartRankReportStr"), get(all, "getEndRankReportStr"), get(all, "getShowRankReportStr"), get(all, "getClientMixedHasChanged"));
    for (String copied : new String[] {"CardId", "CardName", "RankManageItems", "LoadType", "CacheSource"}) {
      Object value = get(all, "get" + copied);
      for (Method setter : type.getMethods()) if (setter.getName().equals("set" + copied)) setter.invoke(made, value);
    }
    type.getMethod("setSuccess", boolean.class).invoke(made, !lists.isEmpty());
    return made;
  }

  private static Object title(Tab tab, boolean selected) throws Exception {
    Class<?> type = HookEnv.pinned(loader, QSB + "common.utils.e1"), builder = HookEnv.pinned(loader, QSB + "common.utils.e1$a");
    // The builder has no constructor left in the app.
    Class<?> unsafe = Class.forName("sun.misc.Unsafe");
    Field only = unsafe.getDeclaredField("theUnsafe");
    only.setAccessible(true);
    Object made = unsafe.getMethod("allocateInstance", Class.class).invoke(only.get(null), builder);
    for (String text : new String[] {"i", "g"}) HookEnv.pinnedMethod(loader, QSB + "common.utils.e1$a", text, String.class).invoke(made, "");
    HookEnv.pinnedMethod(loader, QSB + "common.utils.e1$a", "j", String.class).invoke(made, tab.title);
    HookEnv.pinnedMethod(loader, QSB + "common.utils.e1$a", "f", int.class).invoke(made, tab.id);
    HookEnv.pinnedMethod(loader, QSB + "common.utils.e1$a", "h", boolean.class).invoke(made, selected);
    return type.getConstructor(builder).newInstance(made);
  }

  private static Object card(Tab tab, Object info) throws Exception {
    boolean games = !tab.rows.get(0).id().isEmpty();
    Object list = message("PbDockRank$ListInfo", "setTitle", tab.title, "setListId", "" + tab.id, "setListStyle", games ? PICTURE_ROWS : TEXT_ROWS, "setNumShowStyle", 1,
        "setImageStyle", 1); // Square pictures
    List<Object> rows = new ArrayList<>();
    for (Rankings.Row row : tab.rows) {
      Object jump = games ? jump(OTHER_APP, GAME + Uri.encode(row.id()), "")
          : tab.title.equals("YouTube") ? jump(OTHER_APP, VIDEOS + Uri.encode(row.name()), "")
          : jump(RESULT_PAGE, row.name(), tab.title.equals("네이버") ? "Naver" : "Google");
      rows.add(games
          ? message("PbDockRank$ListItem", "setId", row.id(), "setName", row.name(), "setDesc", row.detail(), "addTags", row.value(),
              "addPic", row.icon(), "setDisplayType", "button", "setButtonWord", installed(row.id()) ? "열기" : "설치", "addJumpAction", jump)
          : message("PbDockRank$ListItem", "setId", "" + rows.size(), "setName", row.name(), "setHot", row.value(), "addJumpAction", jump));
    }
    return loader.loadClass(QSB + "data.rankdata.model.HotListCardEntity").getConstructors()[0]
        .newInstance(rows, list, message("PbDockRank$ListMoreInfo"), info);
  }

  private static Object jump(int mode, String value, String extra) throws Exception {
    return message("PbDockCommon$JumpAction", "setJumpModeValue", mode, "setJumpValue", value, "setExtraValue", extra);
  }

  /** A protobuf message from its setters and their values. */
  private static Object message(String name, Object... fields) throws Exception {
    Class<?> type = loader.loadClass(PROTO + name);
    Object builder = type.getMethod("newBuilder").invoke(null);
    for (int i = 0; i < fields.length; i += 2) {
      Object value = fields[i + 1];
      builder.getClass().getMethod((String) fields[i], value instanceof Integer ? int.class : value.getClass()).invoke(builder, value);
    }
    return builder.getClass().getMethod("build").invoke(builder);
  }

  /** Games and videos would open in the app's own browser page. */
  private static void taps(ClassLoader cl) throws Exception {
    Class<?> action = cl.loadClass(PROTO + "PbDockCommon$JumpAction");
    Method value = action.getMethod("getJumpValue"), extra = action.getMethod("getExtraValue");
    Method activity = cl.loadClass(QSB + "common.manager.AppManager").getMethod("getSearchHomeActivity");
    Method method = Compatibility.tap(HookEnv.pinned(cl, QSB + "common.helper.c2"), action);
    if (method == null) throw new NoSuchMethodException("row taps");
    method.setAccessible(true);
    HookEnv.hook(
        method,
        chain -> {
          List<?> actions = (List<?>) chain.getArg(0);
          String target = actions == null || actions.isEmpty() ? "" : (String) value.invoke(actions.get(0));
          if (target.startsWith(GAME)) PlaySearchHooks.open(Uri.decode(target.substring(GAME.length())), true);
          else if (target.startsWith(VIDEOS)) // Android always sends these to the official app, even next to Morphe.
            HookEnv.application().startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(target))
                .setPackage(installed(MORPHE) ? MORPHE : null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
          else {
            if (!target.isEmpty()) searchWith((String) extra.invoke(actions.get(0)), target, (Activity) activity.invoke(null));
            return chain.proceed();
          }
          return actions.get(0);
        });
  }

  static final class Compatibility {
    /** The unique static List -> JumpAction dispatcher: 13 args before 17.0.2.300, 11 after it. */
    static Method tap(Class<?> owner, Class<?> action) {
      if (owner == null || action == null) return null;
      Method found = null;
      for (Method method : owner.getDeclaredMethods()) {
        if (method.getReturnType() != action || !Modifier.isStatic(method.getModifiers())) continue;
        int arity = method.getParameterCount();
        if (arity != 13 && arity != 11) continue;
        if (method.getParameterTypes()[0] != List.class) continue;
        if (found != null) return null;
        found = method;
      }
      return found;
    }
  }

  /** The engine for the tapped word, until the search box holds something else. The user's own choice stays saved. */
  private static volatile String engine;
  private static String word;
  private static final TextWatcher box = new TextWatcher() {
    private boolean entered;

    @Override
    public void beforeTextChanged(CharSequence text, int start, int count, int after) {}

    @Override
    public void onTextChanged(CharSequence text, int start, int before, int count) {}

    @Override
    public void afterTextChanged(Editable text) {
      boolean same = word.contentEquals(text);
      if (!same && (entered || text.length() > 0)) engine = null;
      entered = same;
    }
  };

  private static void searchWith(String name, String tapped, Activity home) {
    if (home == null || !name.equals("Google") && !name.equals("Naver")) return;
    TextView field = home.findViewById(home.getResources().getIdentifier("search_box", "id", SearchHooks.STOCK));
    if (field == null) return;
    word = tapped;
    engine = name;
    field.removeTextChangedListener(box);
    field.addTextChangedListener(box);
  }

  private static void engine(ClassLoader cl) throws Exception {
    Class<?> engines = cl.loadClass(QSB + "common.manager.SearchEngineManager");
    Method all = engines.getMethod("getWebEngineInfoList");
    HookEnv.hook(
        engines.getMethod("getCurrentSearchEngineInfo"),
        chain -> {
          String name = engine;
          if (name != null) for (Object known : (List<?>) all.invoke(null)) if (known != null && name.equals(get(known, "getName"))) return known;
          return chain.proceed();
        });
  }

  private static boolean installed(String id) {
    return HookEnv.application().getPackageManager().getLaunchIntentForPackage(id) != null;
  }

  /** Reads old lists again, and shows the card again if one changed. A list that can't be read is kept for a day. */
  private static void load(Runnable changed) {
    SharedPreferences saved = HookEnv.application().getSharedPreferences("spectrum_rankings", Context.MODE_PRIVATE);
    List<Tab> old = new ArrayList<>();
    long now = System.currentTimeMillis();
    synchronized (tabs) {
      for (Tab tab : tabs) {
        if (!restored) restore(tab, saved);
        if (now - tab.loaded > DAY) tab.rows = List.of();
        if (Math.abs(now - tab.loaded) < tab.refresh || Math.abs(now - tab.tried) < MINUTE) continue;
        tab.tried = now;
        old.add(tab);
      }
      restored = true;
    }
    for (Tab tab : old) {
      new Thread(() -> {
        try {
          List<Rankings.Row> rows = tab.loader.load();
          if (rows.isEmpty()) throw new JSONException("nothing in the page");
          boolean same;
          synchronized (tabs) {
            same = rows.equals(tab.rows);
            tab.rows = rows;
            tab.loaded = System.currentTimeMillis();
          }
          save(tab, saved);
          if (!same) changed.run();
        } catch (Exception e) {
          HookEnv.error(tab.title + " not read", e);
        }
      }, "spectrum-rank").start();
    }
  }

  private static void save(Tab tab, SharedPreferences saved) {
    JSONArray all = new JSONArray();
    for (Rankings.Row row : tab.rows) all.put(new JSONArray(List.of(row.name(), row.value(), row.detail(), row.icon(), row.id())));
    saved.edit().putString("rows" + tab.id, all.toString()).putLong("time" + tab.id, tab.loaded).apply();
  }

  private static void restore(Tab tab, SharedPreferences saved) {
    try {
      JSONArray all = new JSONArray(saved.getString("rows" + tab.id, "[]"));
      List<Rankings.Row> rows = new ArrayList<>();
      for (int i = 0; i < all.length(); i++) {
        JSONArray row = all.getJSONArray(i);
        rows.add(new Rankings.Row(row.getString(0), row.getString(1), row.getString(2), row.getString(3), row.getString(4)));
      }
      tab.rows = rows;
      tab.loaded = saved.getLong("time" + tab.id, 0);
    } catch (JSONException e) {
      HookEnv.error(tab.title + " not restored", e);
    }
  }

  /** YouTube shows no ranking of its own since 2025; Google Trends has its searches, but only answers with its cookie. */
  private static List<Rankings.Row> youtube() throws Exception {
    String ask = TRENDS + "trends/api/explore?hl=ko&tz=-540&req=" + Uri.encode(
        "{\"comparisonItem\":[{\"keyword\":\"\",\"geo\":\"KR\",\"time\":\"now 7-d\"}],\"category\":0,\"property\":\"youtube\"}");
    HttpURLConnection first = open(ask, null);
    first.setConnectTimeout(6000);
    first.setReadTimeout(6000);
    String cookie = first.getHeaderField("Set-Cookie");
    first.disconnect();
    String[] allowed = Rankings.youtubeRequest(get(ask, cookie == null ? null : cookie.split(";")[0]));
    return Rankings.youtube(get(TRENDS + "trends/api/widgetdata/relatedsearches?hl=ko&tz=-540&req="
        + Uri.encode(allowed[0]) + "&token=" + Uri.encode(allowed[1]), null));
  }

  private static String get(String url, String cookie) throws Exception {
    return PlaySearchHooks.read(open(url, cookie));
  }

  private static HttpURLConnection open(String url, String cookie) throws Exception {
    HttpURLConnection http = (HttpURLConnection) new URL(url).openConnection();
    // Sites can answer differently to anything that isn't a browser.
    http.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36");
    if (cookie != null) http.setRequestProperty("Cookie", cookie);
    return http;
  }

  private static Object get(Object target, String getter) throws Exception {
    return target.getClass().getMethod(getter).invoke(target);
  }
}
