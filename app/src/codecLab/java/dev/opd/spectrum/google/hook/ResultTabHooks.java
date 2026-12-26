// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.AttributeSet;
import dev.opd.spectrum.google.ResultTabs;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;

/** OPPO's search app 11.67.4: "검색 결과" in its settings, with a switch for each web tab of the results. */
final class ResultTabHooks {
  private ResultTabHooks() {}

  private static final String QSB = "com.heytap.quicksearchbox.", ROW = "spectrum_result_tabs", TITLE = "검색 결과";
  /** Set while the open result page still has the tabs from before a switch changed. */
  private static volatile boolean changed;

  static void install(ClassLoader cl) throws Exception {
    Class<?> settings = cl.loadClass(QSB + "common.manager.SearchSettingSpManager");
    Method instance = settings.getMethod("getInstance"), on = settings.getMethod("getBoolean", String.class, boolean.class);
    Method reload = cl.loadClass(QSB + "ui.card.searchresults.d").getMethod("K");
    Class<?> results = cl.loadClass(QSB + "ui.fragment.SearchResultFragment");
    Field engine = results.getDeclaredField("H");
    engine.setAccessible(true);
    if (engine.getType() != String.class) throw new NoSuchFieldException("engine of the shown results");

    HookEnv.hook(
        cl.loadClass(QSB + "common.manager.MMKVManager").getMethod("getString", String.class, String.class),
        chain -> {
          Object saved = chain.proceed();
          if (!"key_search_result_tab_config_order".equals(chain.getArg(0))) return saved;
          Set<String> off = new HashSet<>();
          for (String key : ResultTabs.TABS.keySet())
            if (!(Boolean) on.invoke(instance.invoke(null), key, true)) off.add(key);
          return ResultTabs.of((String) saved, off);
        });
    // As in SearchHooks: Google's desktop page is wider than the tab.
    Class<?> agents = cl.loadClass("com.heytap.common.manager.UAConfigManager"), web = cl.loadClass(QSB + "ui.webview.QsWebView");
    Method mobile = agents.getDeclaredMethod("d"), use = agents.getDeclaredMethod("b", web, String.class, String.class);
    mobile.setAccessible(true);
    use.setAccessible(true);
    HookEnv.hook(
        agents.getMethod("c", agents, web, String.class, String.class, boolean.class),
        chain -> ResultTabs.GOOGLE.equals(chain.getArg(2))
            ? use.invoke(null, chain.getArg(1), "", mobile.invoke(chain.getArg(0)))
            : chain.proceed());
    // The page builds its tabs again when the engine isn't the one it last showed.
    HookEnv.hook(
        results.getMethod("f0", cl.loadClass(QSB + "core.localsearch.SearchParams")),
        chain -> {
          if (changed) engine.set(chain.getThisObject(), null);
          changed = false;
          return chain.proceed();
        });
    // Back on the results, search again as after a change of the search range.
    HookEnv.hook(
        cl.loadClass(QSB + "common.manager.WebSearchSettingReturnManager").getMethod("consumePendingCheck"),
        chain -> (Boolean) chain.proceed() || changed);
    settings(cl, reload); // Last: no switches unless the rest is in place.
    HookEnv.info("Result tabs ready");
  }

  /** The row opens the settings page again, in a plain sub-page's window, with only the switches on it. */
  private static void settings(ClassLoader cl, Method reload) throws Exception {
    Class<?> page = cl.loadClass(QSB + "ui.fragment.SearchSettingsFragment");
    Class<?> activity = cl.loadClass(QSB + "ui.activity.SearchPushManagerActivity"); // The page's own window can't open on top of itself.
    Class<?> preference = cl.loadClass("androidx.preference.Preference");
    Class<?> group = cl.loadClass("androidx.preference.PreferenceGroup");
    Class<?> category = cl.loadClass("com.coui.appcompat.preference.COUIPreferenceCategory");
    Class<?> jump = cl.loadClass(QSB + "ui.widget.NxJumpPreference"), toggle = cl.loadClass(QSB + "ui.widget.NxSwitchPreference");
    Method find = page.getMethod("findPreference", CharSequence.class), screen = page.getMethod("getPreferenceScreen");
    Method host = page.getMethod("getActivity"), open = page.getMethod("j", Context.class, Intent.class, Bundle.class);
    Method add = group.getMethod("addPreference", preference), key = preference.getMethod("getKey");
    Method setKey = preference.getMethod("setKey", String.class), setTitle = preference.getMethod("setTitle", CharSequence.class);
    Method getOrder = preference.getMethod("getOrder"), setOrder = preference.getMethod("setOrder", int.class);
    Method setDefault = preference.getMethod("setDefaultValue", Object.class);
    Method click = preference.getMethod("setOnPreferenceClickListener", cl.loadClass(preference.getName() + "$OnPreferenceClickListener"));

    HookEnv.hook(
        activity.getDeclaredMethod("K"),
        chain -> ((Activity) chain.getThisObject()).getIntent().hasExtra(ROW) ? TITLE : chain.proceed());
    HookEnv.hook(
        activity.getDeclaredMethod("L"),
        chain -> ((Activity) chain.getThisObject()).getIntent().hasExtra(ROW) ? page.getConstructor().newInstance() : chain.proceed());
    HookEnv.hook(
        page.getMethod("onCreatePreferences", Bundle.class, String.class),
        chain -> {
          Object done = chain.proceed(), shown = chain.getThisObject();
          Activity ui = (Activity) host.invoke(shown);
          if (ui.getIntent().hasExtra(ROW)) {
            Object all = screen.invoke(shown), card = category.getConstructor(Context.class, AttributeSet.class).newInstance(ui, null);
            group.getMethod("removeAll").invoke(all);
            add.invoke(all, card);
            for (var tab : ResultTabs.TABS.entrySet()) {
              Object one = toggle.getConstructor(Context.class).newInstance(ui);
              setKey.invoke(one, tab.getKey());
              setTitle.invoke(one, tab.getValue());
              setDefault.invoke(one, true);
              add.invoke(card, one);
            }
            return done;
          }
          Object engines = find.invoke(shown, "search_engine"), card = find.invoke(shown, "search_title_and_engine");
          if (engines == null || card == null) return done;
          Object row = jump.getConstructor(Context.class).newInstance(ui);
          setKey.invoke(row, ROW);
          setTitle.invoke(row, TITLE);
          int place = (int) getOrder.invoke(engines);
          setOrder.invoke(row, place);
          setOrder.invoke(engines, place + 1); // The last row of its card.
          click.invoke(row, shown);
          add.invoke(card, row);
          return done;
        });
    HookEnv.hook(
        page.getMethod("onPreferenceClick", preference),
        chain -> {
          if (!ROW.equals(key.invoke(chain.getArg(0)))) return chain.proceed();
          Context ui = (Context) host.invoke(chain.getThisObject());
          open.invoke(chain.getThisObject(), ui, new Intent(ui, activity).putExtra(ROW, true), null);
          return true;
        });
    // The switches save themselves; this is told about every saved setting.
    HookEnv.hook(
        page.getMethod("onSharedPreferenceChanged", SharedPreferences.class, String.class),
        chain -> {
          if (ResultTabs.TABS.containsKey(String.valueOf(chain.getArg(1)))) {
            reload.invoke(null);
            changed = true;
          }
          return chain.proceed();
        });
  }
}
