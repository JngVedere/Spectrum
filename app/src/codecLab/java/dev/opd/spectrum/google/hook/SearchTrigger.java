// SPDX-License-Identifier: GPL-3.0-only
// Adapted from ColorCTS CSMSHooker/TriggerFeedback (MIT, see THIRD_PARTY_LICENSE_COLORCTS.txt).
package dev.opd.spectrum.google.hook;

import android.os.*;
import dev.opd.spectrum.google.GoogleSettings;
import java.lang.reflect.Method;

/** Caller side (SystemUI or the launcher): wait the chosen delay, then open Circle to Search. */
final class SearchTrigger {
  private SearchTrigger() {}

  private static Handler handler;

  /** Schedules the search; the caller has already debounced the gesture. */
  static synchronized void schedule(String source) {
    if (handler == null) handler = new Handler(Looper.getMainLooper());
    HookEnv.info("Circle to Search from " + source);
    handler.removeCallbacksAndMessages(null);
    handler.postDelayed(SearchTrigger::invoke, HookEnv.setting(GoogleSettings.DELAY));
  }

  /** Never send the screen to the default voice assistant if contextual search is unavailable. */
  static void invoke() {
    try {
      int entry = 1;
      try {
        entry =
            Class.forName("android.app.contextualsearch.ContextualSearchManager")
                .getField("ENTRYPOINT_LONG_PRESS_NAV_HANDLE")
                .getInt(null);
      } catch (Throwable ignored) {
      }
      Class<?> icsm = Class.forName("android.app.contextualsearch.IContextualSearchManager");
      IBinder binder = service("contextual_search");
      if (binder == null) throw new IllegalStateException("contextual_search service not running");
      Object proxy =
          Class.forName("android.app.contextualsearch.IContextualSearchManager$Stub")
              .getMethod("asInterface", IBinder.class)
              .invoke(null, binder);
      // Android 16: (int). Android 17: (int, ContextualSearchConfig), config nullable.
      Method m = HookEnv.firstMethod(icsm, "startContextualSearch");
      if (m == null) throw new NoSuchMethodException("startContextualSearch");
      long token = Binder.clearCallingIdentity();
      try {
        HookEnv.invokeFlexible(m, proxy, entry);
      } finally {
        Binder.restoreCallingIdentity(token);
      }
    } catch (Throwable t) {
      HookEnv.error("contextual search service call failed", t.getCause() != null ? t.getCause() : t);
    }
  }

  static IBinder service(String name) throws Exception {
    return (IBinder)
        Class.forName("android.os.ServiceManager")
            .getMethod("getService", String.class)
            .invoke(null, name);
  }
}
