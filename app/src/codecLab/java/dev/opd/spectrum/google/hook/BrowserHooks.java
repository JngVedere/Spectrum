// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.app.SearchManager;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Binder;
import dev.opd.spectrum.google.BrowserLinks;
import dev.opd.spectrum.google.PlayLinks;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** {@code system_server}: browser and store preferences share the unresolved launch request. */
final class BrowserHooks {
  private BrowserHooks() {}

  static final String KEY = "persist.spectrum.browser";

  static void install(ClassLoader cl) throws Exception {
    Class<?> starter = cl.loadClass("com.android.server.wm.ActivityStarter");
    Class<?> type = cl.loadClass("com.android.server.wm.ActivityStarter$Request");
    Field request = field(starter, "mRequest"), intent = field(type, "intent");
    Field caller = field(type, "callingPackage"), resolved = field(type, "activityInfo");
    Field user = HookEnv.field(type, "userId");
    Field format = HookEnv.field(type, "resolvedType"); // Worked out from the old intent; a wrong one keeps the new target from matching.
    Method browser = PackageManager.class.getMethod("getDefaultBrowserPackageNameAsUser", int.class);
    // Every launch passes here, from apps and notifications alike, before the target is looked up.
    HookEnv.hook(
        starter.getDeclaredMethod("execute"),
        chain -> {
          Object launch = request.get(chain.getThisObject());
          Intent old = (Intent) intent.get(launch);
          if (old == null || resolved.get(launch) != null) return chain.proceed();
          String source = (String) caller.get(launch);
          if (user != null && user.getInt(launch) != 0) return chain.proceed(); // Another user has its own browser.
          if (user != null && Intent.ACTION_VIEW.equals(old.getAction())
              && old.getComponent() == null && old.getPackage() == null && old.getSelector() == null
              && old.getType() == null && old.getClipData() == null
              && "1".equals(HookEnv.property("persist.spectrum.market"))
              && PlayLinks.accepts(source, old.getDataString())) {
            Intent play = new Intent(old).setPackage(PlayLinks.PLAY);
            if (HookEnv.canOpen(HookEnv.systemContext(), play)) intent.set(launch, play);
          } else if ("1".equals(HookEnv.property(KEY)) && !BrowserLinks.OPPO.equals(source)) {
            String target = old.getComponent() != null ? old.getComponent().getPackageName() : old.getPackage();
            String link = BrowserLinks.find(target, old.getDataString());
            // Marked text is no link: the app hands over the words, mostly to OPPO's own search page.
            String words = link != null ? null : BrowserLinks.words(target, old.getAction(),
                () -> old.getStringExtra(SearchManager.QUERY), () -> old.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT));
            if (words != null && target == null && !undecided(old)) words = null;
            String app = link == null && words == null || HookEnv.application() == null ? null
                : (String) browser.invoke(HookEnv.application().getPackageManager(), 0);
            if (app != null && !app.equals(BrowserLinks.OPPO)) {
              Intent web = (link != null ? new Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(app) : search(app, words))
                  .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
              if (HookEnv.canOpen(HookEnv.systemContext(), web)) {
                intent.set(launch, web);
                if (format != null) format.set(launch, null);
              }
            }
          }
          return chain.proceed();
        });
    HookEnv.info("Browser links ready");
    if (user != null) HookEnv.info("Play links ready");
  }

  /** Whether a search meant for any app would end in OPPO's browser or in a question, so no other app was chosen for it. */
  private static boolean undecided(Intent search) {
    var handler = handler(search);
    return handler == null || handler.packageName.equals(BrowserLinks.OPPO) || handler.packageName.equals("android");
  }

  /** With the browser's own search engine, or Google if it takes no searches. */
  private static Intent search(String app, String words) {
    Intent page = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(words))).setPackage(app);
    var opens = handler(page);
    if (opens == null) return page;
    // A browser can have a second page for searches, such as its widget's.
    Intent search = new Intent(Intent.ACTION_WEB_SEARCH).setPackage(app).putExtra(SearchManager.QUERY, words);
    long caller = Binder.clearCallingIdentity();
    try {
      for (var found : HookEnv.systemContext().getPackageManager().queryIntentActivities(search, PackageManager.MATCH_DEFAULT_ONLY))
        if (found.activityInfo.name.equals(opens.name)) return search.setClassName(app, opens.name);
    } finally {
      Binder.restoreCallingIdentity(caller);
    }
    return page;
  }

  private static ActivityInfo handler(Intent intent) {
    long caller = Binder.clearCallingIdentity();
    try {
      var found = HookEnv.systemContext().getPackageManager().resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
      return found == null ? null : found.activityInfo;
    } finally {
      Binder.restoreCallingIdentity(caller);
    }
  }

  private static Field field(Class<?> type, String name) throws Exception {
    Field field = type.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}
