// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.content.Intent;
import android.content.pm.ResolveInfo;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Stops ColorOS's {@code OplusDefaultAppPolicyManager.interceptPickerIntent} from hijacking
 * Android's DocumentsUI file/folder pickers to OPPO My Files ({@code com.coloros.filemanager}).
 * Runs in {@code system_server} only; Widevine, Play Integrity and other default-app rules are
 * untouched.
 */
final class FilePickerHooks {
  private FilePickerHooks() {}

  private static final String KEY = "persist.spectrum.filepicker";
  private static final String OPPO_FILES = "com.coloros.filemanager";
  private static final String OPPO_PICKER = "com.oplus.filemanager.picker.PickerActivity";

  static void install(ClassLoader cl) throws Exception {
    Class<?> policy = cl.loadClass("com.android.server.pm.OplusDefaultAppPolicyManager");
    Method intercept = policy.getDeclaredMethod("interceptPickerIntent", Intent.class, List.class);
    intercept.setAccessible(true);
    HookEnv.hook(
        intercept,
        chain -> {
          Object result = chain.proceed();
          if ("1".equals(HookEnv.property(KEY)) && isOppoPicker(result)) return null;
          return result;
        });
    HookEnv.info("File picker ready");
  }

  private static boolean isOppoPicker(Object result) {
    if (!(result instanceof ResolveInfo info) || info.activityInfo == null) return false;
    return OPPO_FILES.equals(info.activityInfo.packageName)
        && OPPO_PICKER.equals(info.activityInfo.name);
  }
}
