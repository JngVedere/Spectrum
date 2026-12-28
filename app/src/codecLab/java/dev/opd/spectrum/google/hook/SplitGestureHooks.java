// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.content.Context;
import android.content.res.Configuration;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Lets the two-finger Split View gesture work while a tablet is held upright. ColorOS refuses only the gesture there; the
 * menu above each app opens the same split, so the gesture asks as that menu. Runs in {@code system_server} only.
 */
final class SplitGestureHooks {
  private SplitGestureHooks() {}

  private static final String KEY = "persist.spectrum.split";
  /** The second one also has the animation for an upper and a lower half. */
  private static final int GESTURE = 1, MENU = 5;

  static void install(ClassLoader cl) throws Exception {
    Class<?> helper = cl.loadClass("com.android.server.wm.OplusFlexibleWindowMinimizedManagerHelper");
    Method toggle = helper.getDeclaredMethod("toggleFlexibleWindowMode", int.class, boolean.class, String.class);
    Field context = helper.getDeclaredField("mContext");
    context.setAccessible(true);
    HookEnv.hook(
        toggle,
        chain ->
            (int) chain.getArg(0) == GESTURE
                    && "1".equals(HookEnv.property(KEY))
                    && uprightTablet((Context) context.get(chain.getThisObject()))
                ? chain.proceed(new Object[] {MENU, chain.getArg(1), chain.getArg(2)})
                : chain.proceed());
    HookEnv.info("Split gesture ready");
  }

  private static boolean uprightTablet(Context context) {
    return context.getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT
        && context.getPackageManager().hasSystemFeature("oplus.hardware.type.tablet");
  }
}
