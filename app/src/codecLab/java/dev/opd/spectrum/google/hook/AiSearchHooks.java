// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.text.TextUtils;
import dev.opd.spectrum.google.SearchLabels;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collection;
import java.util.Map;
import java.util.Set;

/** Search service (com.oplus.dmp 17.21.21): AI Search in any system language, not only English and Simplified Chinese. */
final class AiSearchHooks {
  private AiSearchHooks() {}

  static final String APP = "com.oplus.dmp";

  static void install(ClassLoader cl) throws Exception {
    // Indexing, questions and the state given to the search app all ask c0.c(). Keep this gate mandatory:
    // the EX build reuses c0 for an unrelated class and must stay on the stock language check.
    Method supported = HookEnv.pinnedMethod(cl, "com.oplus.oss.common.utils.c0", "c");
    if (!Compatibility.languageCheck(supported))
      throw new NoSuchMethodException("c0.c() is not the language check in this version");
    HookEnv.hook(supported, chain -> true);

    // The settings page and request constructor are optional so one changed shape does not disable the others.
    boolean settings = installSettings(cl);
    boolean request = installRequest(cl);
    HookEnv.info(settings && request ? "AI Search language ready"
        : "AI Search language ready (partial: settings=" + settings + ", request=" + request + ")");
  }

  private static boolean installSettings(ClassLoader cl) {
    try {
      // The settings page has its own check, which turns the switch off and greys it out.
      Class<?> page = cl.loadClass("com.oplus.oss.common.ai.ui.setting.AiAskSettingActivity$AISearchSettingFragment");
      Method setSwitch = page.getDeclaredMethod("setSwitchPreference");
      Method checked = page.getDeclaredMethod("setSwitchPreferenceChecked");
      if (!Compatibility.settingsCheck(setSwitch, checked))
        throw new NoSuchMethodException("AI Search settings shape");
      checked.setAccessible(true);
      HookEnv.hook(
          setSwitch,
          chain -> {
            Object result = chain.proceed();
            checked.invoke(chain.getThisObject());
            return result;
          });
      return true;
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      HookEnv.info("AI Search settings skipped");
      return false;
    }
  }

  private static boolean installRequest(ClassLoader cl) {
    try {
      // Built after the search on the pad is done, so the added words change only what the model reads.
      Class<?> request = cl.loadClass("com.oplus.oss.enginecore.searchengine.aisearch.data.LLMRequestData");
      Constructor<?> create = request.getDeclaredConstructor(Compatibility.REQUEST_PARAMS);
      if (!Compatibility.requestCheck(create)) throw new NoSuchMethodException("AI Search query shape");
      HookEnv.hook(
          create,
          chain -> {
            Object[] args = chain.getArgs().toArray();
            args[4] = SearchLabels.question((String) args[4]);
            return chain.proceed(args);
          });
      return true;
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      HookEnv.info("AI Search query skipped");
      return false;
    }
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

  /** Entry-point verification kept in a nested class so JVM tests can run without {@code XposedInterface}. */
  static final class Compatibility {
    private Compatibility() {}

    static final Class<?>[] REQUEST_PARAMS = {
      String.class, String.class, String.class, String.class, String.class, Set.class, Map.class,
      String.class, String.class, Map.class, String.class, String.class, String.class
    };

    static boolean languageCheck(Method method) {
      if (method == null
          || !Modifier.isStatic(method.getModifiers())
          || method.getParameterCount() != 0
          || method.getReturnType() != boolean.class) return false;
      try {
        return holdsLanguages(method.getDeclaringClass());
      } catch (IllegalAccessException | RuntimeException unavailable) {
        return false;
      }
    }

    static boolean settingsCheck(Method setSwitch, Method checked) {
      return setSwitch != null
          && checked != null
          && !Modifier.isStatic(setSwitch.getModifiers())
          && setSwitch.getParameterCount() == 0
          && setSwitch.getReturnType() == void.class
          && !Modifier.isStatic(checked.getModifiers())
          && checked.getParameterCount() == 0
          && checked.getReturnType() == void.class
          && setSwitch.getDeclaringClass() == checked.getDeclaringClass();
    }

    static boolean requestCheck(Constructor<?> create) {
      return create != null
          && !create.isSynthetic()
          && Arrays.equals(create.getParameterTypes(), REQUEST_PARAMS);
    }
  }
}
