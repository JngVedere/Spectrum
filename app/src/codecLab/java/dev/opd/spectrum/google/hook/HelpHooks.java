// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import java.lang.reflect.Method;
import java.util.Map;

/** "도움말 및 피드백" (com.coloros.operationManual 17.20.27): shows the global edition, which has Korean pages, instead of the China one. */
final class HelpHooks {
  private HelpHooks() {}

  static final String APP = "com.coloros.operationManual";

  /** The app picks its edition, server and web page language from these alone. */
  private static final Map<String, String> GLOBAL =
      Map.of(
          "ro.oplus.image.system_ext.area", "export",
          "ro.oplus.image.my_stock.type", "export",
          "ro.oplus.pipeline.region", "KR");

  private static final String PAGES = "https://static-sg-feedback.heytapmobile.com";
  private static final String API = "https://rest-sg-feedback.heytapmobile.com";

  static void install(ClassLoader cl) throws Exception {
    HookEnv.hook(
        cl.loadClass("com.coloros.operationManual.common.utils.v").getDeclaredMethod("h", String.class, String.class),
        chain -> {
          String value = GLOBAL.get((String) chain.getArg(0));
          return value != null ? value : chain.proceed();
        });

    // Answers and the feedback form come from their own server, fixed to China in this build.
    Class<?> urls = cl.loadClass("com.customer.feedback.sdk.provider.UrlProvider");
    Method set = urls.getMethod("setServerUrl", String.class, String.class);
    HookEnv.hook(urls.getMethod("updateUrls"), chain -> set.invoke(null, PAGES, API));
    set.invoke(null, PAGES, API);
    HookEnv.info("Global help pages ready");
  }
}
