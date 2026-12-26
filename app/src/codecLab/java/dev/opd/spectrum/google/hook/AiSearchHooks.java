// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.text.TextUtils;
import dev.opd.spectrum.google.SearchLabels;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.Map;
import java.util.Set;

/** Search service (com.oplus.dmp 17.21.21): AI Search in any system language, not only English and Simplified Chinese. */
final class AiSearchHooks {
  private AiSearchHooks() {}

  static final String APP = "com.oplus.dmp";

  static void install(ClassLoader cl) throws Exception {
    // Indexing, questions and the state given to the search app all ask c0.c().
    Class<?> locale = cl.loadClass("com.oplus.oss.common.utils.c0");
    Method supported = locale.getDeclaredMethod("c");
    if (supported.getReturnType() != boolean.class || !holdsLanguages(locale))
      throw new NoSuchMethodException("c0.c() is not the language check in this version");
    HookEnv.hook(supported, chain -> true);

    // The settings page has its own check, which turns the switch off and greys it out.
    Class<?> page = cl.loadClass("com.oplus.oss.common.ai.ui.setting.AiAskSettingActivity$AISearchSettingFragment");
    Method enable = page.getDeclaredMethod("setSwitchPreferenceChecked");
    enable.setAccessible(true);
    HookEnv.hook(
        page.getDeclaredMethod("setSwitchPreference"),
        chain -> {
          Object result = chain.proceed();
          enable.invoke(chain.getThisObject());
          return result;
        });

    // Built after the search on the pad is done, so the added words change only what the model reads.
    Class<?> request = cl.loadClass("com.oplus.oss.enginecore.searchengine.aisearch.data.LLMRequestData");
    HookEnv.hook(
        request.getDeclaredConstructor(
            String.class, String.class, String.class, String.class, String.class, Set.class, Map.class,
            String.class, String.class, Map.class, String.class, String.class, String.class),
        chain -> {
          Object[] args = chain.getArgs().toArray();
          args[4] = SearchLabels.question((String) args[4]);
          return chain.proceed(args);
        });
    HookEnv.info("AI Search language ready");
  }

  /** Search app: the one Chinese sentence the service adds to a long answer. The answer's bold parts stay. */
  static void installAnswer(ClassLoader cl) throws Exception {
    Class<?> answer = cl.loadClass("com.heytap.quicksearchbox.aiaskui.widget.AiAnimateTextView");
    for (String name : new String[] {"setAnimateText", "setStaticText"})
      HookEnv.hook(
          answer.getMethod(name, CharSequence.class),
          chain -> {
            CharSequence text = (CharSequence) chain.getArg(0);
            return text == null || !text.toString().contains(SearchLabels.CUT)
                ? chain.proceed()
                : chain.proceed(new Object[] {
                  TextUtils.replace(text, new String[] {SearchLabels.CUT}, new CharSequence[] {SearchLabels.CUT_KO})
                });
          });
  }

  /** The app updates through the store and its short names move; this class is the one with the list "en, hi, id". */
  private static boolean holdsLanguages(Class<?> cls) throws IllegalAccessException {
    for (Field f : cls.getDeclaredFields()) {
      if (!Modifier.isStatic(f.getModifiers())) continue;
      f.setAccessible(true);
      if (f.get(null) instanceof Collection<?> c && c.contains("en") && c.contains("hi")) return true;
    }
    return false;
  }
}
