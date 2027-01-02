// SPDX-License-Identifier: GPL-3.0-only
// Adapted from Ember 1.4.1 (GPL-3.0-only).
package dev.opd.spectrum.google.hook;

import android.app.Activity;
import android.content.Context;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import dev.opd.spectrum.google.SearchLabels;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** OPPO's own search app: Korean labels, no Chinese keywords, and Google and Naver among its web engines. */
final class SearchHooks {
  private SearchHooks() {}

  static final String BOX = "persist.spectrum.searchbox";
  /** Whether the Korean switch is on with these hooks: "1", then the letters of the ones left out (KoreanApps.off). */
  static boolean korean(char part) {
    String saved = HookEnv.property(BOX);
    return saved.startsWith("1") && saved.indexOf(part) < 0;
  }

  static final String STOCK = "com.heytap.quicksearchbox";

  /** Verified on 11.67.4.20; checks each entry point before hooking so a changed sub-feature turns off alone. */
  static void install(ClassLoader cl) throws Exception {
    // The app's own keyword switch. Off, it neither shows them nor searches for one on an empty box.
    try {
      Method darkWord =
          cl.loadClass("com.heytap.quicksearchbox.common.manager.SearchSettingSpManager")
              .getMethod("getBoolean", String.class, boolean.class);
      if (Compatibility.darkWordReady(darkWord)) {
        HookEnv.hook(
            darkWord,
            chain -> "dark_word_switch_state".equals(chain.getArg(0)) ? (Object) false : chain.proceed());
      } else {
        HookEnv.info("Search dark-word hook skipped");
      }
    } catch (ReflectiveOperationException unavailable) {
      HookEnv.info("Search dark-word hook skipped");
    }
    // The hints left are Chinese too: one from the server, and one per result tab.
    try {
      Class<?> box = cl.loadClass("com.heytap.quicksearchbox.ui.widget.searchbar.SearchBoxEditText");
      Method setHint = TextView.class.getMethod("setHint", CharSequence.class);
      if (Compatibility.hintReady(box, setHint)) {
        HookEnv.hook(
            setHint,
            chain -> {
              CharSequence hint = (CharSequence) chain.getArg(0);
              return hint != null && box.isInstance(chain.getThisObject()) && hint.codePoints().anyMatch(Character::isIdeographic)
                  ? chain.proceed(new Object[] {"검색어 입력"})
                  : chain.proceed();
            });
      } else {
        HookEnv.info("Search hint hook skipped");
      }
    } catch (ReflectiveOperationException unavailable) {
      HookEnv.info("Search hint hook skipped");
    }
    // The web engines are a list saved from the server. The app reads it as is, so more engines fit in.
    try {
      Method engines =
          cl.loadClass("com.heytap.quicksearchbox.common.manager.MMKVManager")
              .getMethod("getString", String.class, String.class);
      if (Compatibility.enginesReady(engines)) {
        HookEnv.hook(
            engines,
            chain -> "search_engine_config".equals(chain.getArg(0)) ? withEngines((String) chain.proceed()) : chain.proceed());
      } else {
        HookEnv.info("Search web-engine hook skipped");
      }
    } catch (ReflectiveOperationException unavailable) {
      HookEnv.info("Search web-engine hook skipped");
    }
    // Only the shown text changes: the app saves and compares the Chinese names.
    HookEnv.hook(
        TextView.class.getMethod("setText", CharSequence.class, TextView.BufferType.class),
        chain -> {
          CharSequence text = (CharSequence) chain.getArg(0);
          String shown = text == null || chain.getThisObject() instanceof EditText ? null : SearchLabels.label(text.toString());
          return shown == null ? chain.proceed() : chain.proceed(new Object[] {shown, chain.getArg(1)});
        });
    HookEnv.hook(
        Toast.class.getMethod("makeText", Context.class, CharSequence.class, int.class),
        chain -> {
          String shown = SearchLabels.label(String.valueOf(chain.getArg(1)));
          return shown == null
              ? chain.proceed()
              : chain.proceed(new Object[] {chain.getArg(0), shown, chain.getArg(2)});
        });
    // On a tablet the app asks for desktop pages. Google's is wider than the result card; Naver's address is mobile.
    try {
      Method current =
          cl.loadClass("com.heytap.quicksearchbox.common.manager.SearchEngineManager")
              .getMethod("getCurrentEngineName");
      Method settingString =
          cl.loadClass("com.heytap.quicksearchbox.common.manager.SearchSettingSpManager")
              .getMethod("getString", String.class, String.class);
      if (Compatibility.mobileUaReady(current, settingString)) {
        HookEnv.hook(
            settingString,
            chain -> "user_agent".equals(chain.getArg(0)) && "Google搜索".equals(current.invoke(null)) ? "1" : chain.proceed());
      } else {
        HookEnv.info("Search mobile-UA hook skipped");
      }
    } catch (ReflectiveOperationException unavailable) {
      HookEnv.info("Search mobile-UA hook skipped");
    }
    HookEnv.info("Search box ready");
  }

  /** Google and Naver after the server's own engines; an empty or unknown list stays as it is. */
  static String withEngines(String saved) {
    try {
      JSONArray list = new JSONArray(saved);
      if (list.length() == 0) return saved;
      for (String[] engine : new String[][] {
        {"Google", "https://www.google.com/search?q="}, {"Naver", "https://m.search.naver.com/search.naver?query="}
      }) if (!saved.contains(engine[1])) list.put(new JSONObject().put("name", engine[0]).put("url", engine[1]));
      return list.toString();
    } catch (JSONException e) {
      return saved;
    }
  }

  /**
   * Entry-point checks for {@link SearchHooks} and {@link LensHooks#install(ClassLoader)}. Kept in a nested class so
   * JVM unit tests can exercise them without loading {@code XposedInterface}.
   */
  static final class Compatibility {
    private Compatibility() {}

    static boolean darkWordReady(Method getBoolean) {
      return matches(getBoolean, true, null, boolean.class, String.class, boolean.class);
    }

    static boolean hintReady(Class<?> box, Method setHint) {
      return box != null
          && TextView.class.isAssignableFrom(box)
          && matches(setHint, true, false, void.class, CharSequence.class);
    }

    static boolean enginesReady(Method getString) {
      return matches(getString, true, null, String.class, String.class, String.class);
    }

    static boolean mobileUaReady(Method currentEngine, Method getString) {
      return matches(currentEngine, false, true, String.class)
          && matches(getString, true, null, String.class, String.class, String.class);
    }

    static boolean lensTapReady(Class<?> pair, Method scan, Method setImage) {
      return pair != null
          && matches(scan, true, true, pair, Activity.class, String.class)
          && matches(setImage, true, false, void.class, int.class);
    }

    static boolean lensVisibilityReady(
        Method scene,
        Method supported,
        Method consent,
        Method accepted,
        Method settingsInstance,
        Method settingEnabled,
        Field sourceInstance,
        Method fromDrawer,
        Method prefKey,
        Method prefSetVisible) {
      return matches(scene, false, true, boolean.class)
          && matches(supported, true, true, boolean.class)
          && !scene.equals(supported)
          && scene.getDeclaringClass() == supported.getDeclaringClass()
          && matches(consent, false, true, null)
          && matches(accepted, false, false, boolean.class)
          && accepted.getDeclaringClass().isAssignableFrom(consent.getReturnType())
          && matches(settingsInstance, false, true, null)
          && matches(settingEnabled, false, false, boolean.class, String.class, boolean.class)
          && settingEnabled.getDeclaringClass().isAssignableFrom(settingsInstance.getReturnType())
          && sourceInstance != null
          && Modifier.isStatic(sourceInstance.getModifiers())
          && matches(fromDrawer, false, false, boolean.class)
          && fromDrawer.getDeclaringClass().isAssignableFrom(sourceInstance.getType())
          && matches(prefKey, false, false, String.class)
          && matches(prefSetVisible, true, false, void.class, boolean.class);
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
