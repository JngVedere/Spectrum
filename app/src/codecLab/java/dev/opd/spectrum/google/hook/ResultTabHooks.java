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
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** OPPO's search app (verified on 11.67.4.20): "검색 결과" in its settings, with a switch for each web tab of the results. */
final class ResultTabHooks {
  private ResultTabHooks() {}

  private static final String QSB = "com.heytap.quicksearchbox.", ROW = "spectrum_result_tabs", TITLE = "검색 결과";
  /** Set while the open result page still has the tabs from before a switch changed. */
  private static volatile boolean changed;

  static void install(ClassLoader cl) throws Exception {
    Class<?> settings, results, params;
    Method instance, on, mmkvGet, reload, reset, consume;
    Field engine;
    try {
      settings = cl.loadClass(QSB + "common.manager.SearchSettingSpManager");
      instance = settings.getMethod("getInstance");
      on = settings.getMethod("getBoolean", String.class, boolean.class);
      mmkvGet = cl.loadClass(QSB + "common.manager.MMKVManager").getMethod("getString", String.class, String.class);
      reload = HookEnv.pinnedMethod(cl, QSB + "ui.card.searchresults.d", "K");
      results = cl.loadClass(QSB + "ui.fragment.SearchResultFragment");
      params = cl.loadClass(QSB + "core.localsearch.SearchParams");
      engine = HookEnv.pinnedField(cl, QSB + "ui.fragment.SearchResultFragment", "H");
      reset = HookEnv.pinnedMethod(cl, QSB + "ui.fragment.SearchResultFragment", "f0", params);
      consume = cl.loadClass(QSB + "common.manager.WebSearchSettingReturnManager").getMethod("consumePendingCheck");
    } catch (ReflectiveOperationException otherBuild) {
      HookEnv.info("Result tabs skipped");
      return;
    }
    if (!Compatibility.tabsReady(settings, instance, on, mmkvGet, reload, results, params, engine, reset, consume)) {
      HookEnv.info("Result tabs skipped");
      return;
    }
    engine.setAccessible(true);

    HookEnv.hook(
        mmkvGet,
        chain -> {
          Object saved = chain.proceed();
          if (!"key_search_result_tab_config_order".equals(chain.getArg(0))) return saved;
          Set<String> off = new HashSet<>();
          for (String key : ResultTabs.TABS.keySet())
            if (!(Boolean) on.invoke(instance.invoke(null), key, true)) off.add(key);
          return ResultTabs.of((String) saved, off);
        });
    // The page builds its tabs again when the engine isn't the one it last showed.
    HookEnv.hook(
        reset,
        chain -> {
          if (changed) engine.set(chain.getThisObject(), null);
          changed = false;
          return chain.proceed();
        });
    // Back on the results, search again as after a change of the search range.
    HookEnv.hook(consume, chain -> (Boolean) chain.proceed() || changed);

    // As in SearchHooks: Google's desktop page is wider than the tab.
    installMobileUa(cl);
    try {
      settings(cl, reload); // Last: no switches unless the rest is in place.
    } catch (ReflectiveOperationException otherBuild) {
      HookEnv.info("Result tab settings skipped");
    }
    HookEnv.info("Result tabs ready");
  }

  private static void installMobileUa(ClassLoader cl) {
    try {
      Class<?> agents = cl.loadClass("com.heytap.common.manager.UAConfigManager");
      Class<?> web = cl.loadClass(QSB + "ui.webview.QsWebView");
      Method mobile = HookEnv.pinnedMethod(cl, "com.heytap.common.manager.UAConfigManager", "d");
      Method use = HookEnv.pinnedMethod(cl, "com.heytap.common.manager.UAConfigManager", "b", web, String.class, String.class);
      Method apply = HookEnv.pinnedMethod(
          cl, "com.heytap.common.manager.UAConfigManager", "c", agents, web, String.class, String.class, boolean.class);
      if (!Compatibility.uaReady(agents, web, mobile, use, apply)) {
        HookEnv.info("Result tab mobile UA skipped");
        return;
      }
      mobile.setAccessible(true);
      use.setAccessible(true);
      HookEnv.hook(
          apply,
          chain -> ResultTabs.GOOGLE.equals(chain.getArg(2))
              ? use.invoke(null, chain.getArg(1), "", mobile.invoke(chain.getArg(0)))
              : chain.proceed());
    } catch (ReflectiveOperationException otherBuild) {
      HookEnv.info("Result tab mobile UA skipped");
    }
  }

  /** The row opens the settings page again, in a plain sub-page's window, with only the switches on it. */
  private static void settings(ClassLoader cl, Method reload) throws Exception {
    Class<?> page = cl.loadClass(QSB + "ui.fragment.SearchSettingsFragment");
    Class<?> activity = cl.loadClass(QSB + "ui.activity.SearchPushManagerActivity"); // The page's own window can't open on top of itself.
    Class<?> prefFragment = cl.loadClass("androidx.preference.PreferenceFragmentCompat");
    Class<?> preference = cl.loadClass("androidx.preference.Preference");
    Class<?> group = cl.loadClass("androidx.preference.PreferenceGroup");
    Class<?> category = cl.loadClass("com.coui.appcompat.preference.COUIPreferenceCategory");
    Class<?> jump = cl.loadClass(QSB + "ui.widget.NxJumpPreference"), toggle = cl.loadClass(QSB + "ui.widget.NxSwitchPreference");
    Method find = page.getMethod("findPreference", CharSequence.class), screen = page.getMethod("getPreferenceScreen");
    Method host = page.getMethod("getActivity");
    Method open = HookEnv.pinnedMethod(cl, QSB + "ui.fragment.BasePreferenceFragment", "j", Context.class, Intent.class, Bundle.class);
    Method activityTitle = Compatibility.findActivityTitle(activity);
    Method activityFragment = Compatibility.findActivityFragment(activity, prefFragment);
    if (!Compatibility.settingsReady(page, activityTitle, activityFragment, open)) {
      HookEnv.info("Result tab settings skipped");
      return;
    }
    Method add = group.getMethod("addPreference", preference), key = preference.getMethod("getKey");
    Method setKey = preference.getMethod("setKey", String.class), setTitle = preference.getMethod("setTitle", CharSequence.class);
    Method getOrder = preference.getMethod("getOrder"), setOrder = preference.getMethod("setOrder", int.class);
    Method setDefault = preference.getMethod("setDefaultValue", Object.class);
    Method click = preference.getMethod("setOnPreferenceClickListener", cl.loadClass(preference.getName() + "$OnPreferenceClickListener"));

    HookEnv.hook(
        activityTitle,
        chain -> ((Activity) chain.getThisObject()).getIntent().hasExtra(ROW) ? TITLE : chain.proceed());
    HookEnv.hook(
        activityFragment,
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

  /** Entry-point verification kept in a nested class so JVM tests can run without {@code XposedInterface}. */
  static final class Compatibility {
    private Compatibility() {}

    static boolean tabsReady(
        Class<?> settings,
        Method instance,
        Method on,
        Method mmkvGet,
        Method reload,
        Class<?> results,
        Class<?> params,
        Field engine,
        Method reset,
        Method consume) {
      return settings != null
          && results != null
          && params != null
          && matches(instance, false, true, settings)
          && matches(on, false, false, boolean.class, String.class, boolean.class)
          && on.getDeclaringClass().isAssignableFrom(settings)
          && matches(mmkvGet, true, null, String.class, String.class, String.class)
          && matches(reload, false, true, void.class)
          && engine != null
          && !Modifier.isStatic(engine.getModifiers())
          && engine.getType() == String.class
          && engine.getDeclaringClass().isAssignableFrom(results)
          && matches(reset, true, false, void.class, params)
          && reset.getDeclaringClass().isAssignableFrom(results)
          && matches(consume, true, null, boolean.class);
    }

    static boolean uaReady(Class<?> agents, Class<?> web, Method mobile, Method use, Method apply) {
      return agents != null
          && web != null
          && matches(mobile, false, false, String.class)
          && mobile.getDeclaringClass().isAssignableFrom(agents)
          && matches(use, false, true, void.class, web, String.class, String.class)
          && matches(apply, true, true, void.class, agents, web, String.class, String.class, boolean.class);
    }

    static Method findActivityTitle(Class<?> activity) {
      return uniqueZeroArgDeclared(activity, String.class, true);
    }

    static Method findActivityFragment(Class<?> activity, Class<?> prefFragment) {
      return uniqueZeroArgDeclared(activity, prefFragment, false);
    }

    static boolean settingsReady(Class<?> page, Method activityTitle, Method activityFragment, Method open) {
      return page != null
          && activityTitle != null
          && activityFragment != null
          && !activityTitle.equals(activityFragment)
          && matches(open, false, false, void.class, Context.class, Intent.class, Bundle.class)
          && open.getDeclaringClass().isAssignableFrom(page);
    }

    private static Method uniqueZeroArgDeclared(Class<?> owner, Class<?> returnType, boolean exact) {
      if (owner == null || returnType == null) return null;
      Method found = null;
      for (Method m : owner.getDeclaredMethods()) {
        if (Modifier.isStatic(m.getModifiers())
            || Modifier.isAbstract(m.getModifiers())
            || m.isSynthetic()
            || m.isBridge()
            || m.getParameterCount() != 0
            || "toString".equals(m.getName())) continue;
        boolean ok = exact ? m.getReturnType() == returnType : returnType.isAssignableFrom(m.getReturnType());
        if (!ok) continue;
        if (found != null) return null;
        found = m;
      }
      if (found != null) found.setAccessible(true);
      return found;
    }

    private static boolean matches(
        Method method, boolean hooked, Boolean isStatic, Class<?> returnType, Class<?>... params) {
      return method != null
          && (!hooked || !Modifier.isAbstract(method.getModifiers()))
          && (isStatic == null || Modifier.isStatic(method.getModifiers()) == isStatic)
          && (returnType == null || method.getReturnType() == returnType)
          && Arrays.equals(method.getParameterTypes(), params);
    }
  }
}
