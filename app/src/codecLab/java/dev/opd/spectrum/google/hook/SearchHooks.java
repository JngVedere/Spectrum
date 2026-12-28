// SPDX-License-Identifier: GPL-3.0-only
// Adapted from Ember 1.4.1 (GPL-3.0-only).
package dev.opd.spectrum.google.hook;

import android.content.Context;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import dev.opd.spectrum.google.SearchLabels;
import java.lang.reflect.Method;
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

  /** Search app 11.67.4. */
  static void install(ClassLoader cl) throws Exception {
    // The app's own keyword switch. Off, it neither shows them nor searches for one on an empty box.
    HookEnv.hook(
        cl.loadClass("com.heytap.quicksearchbox.common.manager.SearchSettingSpManager")
            .getMethod("getBoolean", String.class, boolean.class),
        chain -> "dark_word_switch_state".equals(chain.getArg(0)) ? (Object) false : chain.proceed());
    // The hints left are Chinese too: one from the server, and one per result tab.
    Class<?> box = cl.loadClass("com.heytap.quicksearchbox.ui.widget.searchbar.SearchBoxEditText");
    HookEnv.hook(
        TextView.class.getMethod("setHint", CharSequence.class),
        chain -> {
          CharSequence hint = (CharSequence) chain.getArg(0);
          return hint != null && box.isInstance(chain.getThisObject()) && hint.codePoints().anyMatch(Character::isIdeographic)
              ? chain.proceed(new Object[] {"검색어 입력"})
              : chain.proceed();
        });
    // The web engines are a list saved from the server. The app reads it as is, so more engines fit in.
    HookEnv.hook(
        cl.loadClass("com.heytap.quicksearchbox.common.manager.MMKVManager")
            .getMethod("getString", String.class, String.class),
        chain -> "search_engine_config".equals(chain.getArg(0)) ? withEngines((String) chain.proceed()) : chain.proceed());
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
    Method current = cl.loadClass("com.heytap.quicksearchbox.common.manager.SearchEngineManager").getMethod("getCurrentEngineName");
    HookEnv.hook(
        cl.loadClass("com.heytap.quicksearchbox.common.manager.SearchSettingSpManager")
            .getMethod("getString", String.class, String.class),
        chain -> "user_agent".equals(chain.getArg(0)) && "Google搜索".equals(current.invoke(null)) ? "1" : chain.proceed());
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
}
