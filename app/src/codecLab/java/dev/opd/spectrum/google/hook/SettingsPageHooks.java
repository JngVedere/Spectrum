// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import static dev.opd.spectrum.Lang.tr;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import android.os.UserHandle;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.Toast;
import dev.opd.spectrum.Firmware;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Settings: a card at the top of System and updates that opens Spectrum's own pages, drawn with the rows Settings
 * itself uses. The rows, their state and every change come from Spectrum's SettingsProvider; nothing is changed here.
 */
final class SettingsPageHooks {
  private SettingsPageHooks() {}

  private static final String SPECTRUM = "dev.opd.spectrum", CARD = "spectrum_entry", PAGE = "spectrum_page", KEPT = "spectrum_rows";
  private static final Uri ROWS = Uri.parse("content://dev.opd.spectrum.settings");
  /** A stock page with nothing but one list: no controllers, and it reports no clicks to OPPO. */
  private static final String HOST = "com.oplus.settings.feature.othersettings.trackpad.TrackpadPageMotionFragment";
  private static final String ROW = "androidx.preference.Preference", COUI = "com.coui.appcompat.preference.";
  // One at a time, so changes reach Spectrum in the order they were made.
  private static final ExecutorService WORK = Executors.newSingleThreadExecutor();

  static void install(ClassLoader cl) throws ReflectiveOperationException {
    if (!Process.myUserHandle().equals(UserHandle.getUserHandleForUid(0))) return;
    HookEnv.hook(cl.loadClass(HOST).getDeclaredMethod("onCreatePreferences", Bundle.class, String.class), chain -> {
      Bundle args = (Bundle) call(chain.getThisObject(), "getArguments");
      String page = args == null ? null : args.getString(PAGE);
      if (page == null) return chain.proceed();
      new Page(cl, chain.getThisObject(), page, args);
      return null;
    });
    Class<?> system = cl.loadClass("com.oplus.settings.feature.othersettings.MoreSystemSettingsFragment");
    // Runs before the page is first drawn and on every return to it, so one check covers rotation, reopening and the switch.
    HookEnv.hook(system.getDeclaredMethod("onResume"), chain -> {
      Object result = chain.proceed();
      entry(cl, chain.getThisObject());
      return result;
    });
    if (!Firmware.china()) try {
      // Global ROM: OtaUpdateController.onResume returns before setVisible(false) when OTA is disabled while Settings stays alive.
      Class<?> info = cl.loadClass("com.oplus.settings.feature.deviceinfo.aboutphone.DeviceInfoFragment");
      HookEnv.hook(info.getDeclaredMethod("onResume"), chain -> {
        Object result = chain.proceed();
        syncOta(call(chain.getThisObject(), "getPreferenceScreen"), (Activity) call(chain.getThisObject(), "getActivity"), "key_ota_update");
        return result;
      });
    } catch (ReflectiveOperationException ignored) {
      // Non-fatal: tools.sh also sets ota_enable_config_custom and force-stops background Settings.
    }
    HookEnv.info("Settings entry ready");
  }

  private static void entry(ClassLoader cl, Object fragment) throws ReflectiveOperationException {
    Object screen = call(fragment, "getPreferenceScreen");
    Activity activity = (Activity) call(fragment, "getActivity");
    if (screen == null || activity == null) return;
    Object update = find(screen, "pref_software_update");
    if (!Firmware.china()) syncOta(screen, activity, "pref_software_update");
    Object card = find(screen, CARD);
    boolean show = "1".equals(HookEnv.property("persist.spectrum.entry"))
        && activity.getPackageManager().getLaunchIntentForPackage(SPECTRUM) != null;
    if (show == (card != null)) {
      if (card != null && !Firmware.china())
        set(card, "setOrder", int.class, update != null && (boolean) call(update, "isVisible") ? 1 : 49);
      return;
    }
    if (!show) {
      set(screen, "removePreference", cl.loadClass(ROW), card);
      return;
    }
    card = create(cl, "com.oplus.settings.widget.preference.SettingsPreferenceCategory", activity, CARD);
    // OPPO's update card is at 48 and keeps its margin while its row is hidden, so go below it then.
    set(card, "setOrder", int.class, update != null && (boolean) call(update, "isVisible") ? 1 : 49);
    View list = (View) call(fragment, "getListView");
    boolean top = list != null && !list.canScrollVertically(-1);
    add(cl, screen, card);
    Object row = create(cl, "com.oplus.settings.widget.preference.SettingsSimpleJumpPreference", activity, CARD + "_row");
    set(row, "setTitle", CharSequence.class, "Spectrum");
    // Not setIntent: Settings would report the click to OPPO and add the user's search words to the intent.
    listen(cl, row, "Click", (self, value) -> {
      activity.startActivity(page("home", "Spectrum"));
      return true;
    });
    add(cl, card, row);
    // The list otherwise stays at the card that used to be first, with this one behind the title.
    if (top) set(list, "scrollToPosition", int.class, 0);
  }

  private static void syncOta(Object screen, Activity activity, String key) throws ReflectiveOperationException {
    if (screen == null || activity == null) return;
    Object pref = find(screen, key);
    if (pref == null) return;
    boolean visible = otaEnabled(activity);
    if ((boolean) call(pref, "isVisible") != visible) set(pref, "setVisible", boolean.class, visible);
  }

  private static boolean otaEnabled(Context context) {
    if (Settings.Secure.getInt(context.getContentResolver(), "ota_enable_config_custom", 1) == 0) return false;
    try {
      return context.getPackageManager().getApplicationInfo("com.oplus.ota", 0).enabled;
    } catch (PackageManager.NameNotFoundException missing) {
      return false;
    }
  }

  private static Intent page(String page, String title) {
    Bundle args = new Bundle();
    args.putString(PAGE, page);
    return new Intent().setClassName("com.android.settings", "com.android.settings.SubSettings")
        .putExtra(":settings:show_fragment", HOST).putExtra(":settings:show_fragment_args", args)
        .putExtra(":settings:show_fragment_title", title);
  }

  /** Makes every open page again: what Settings shows is read anew, and Android keeps the back stack and scroll places. */
  private static void reopen() throws ReflectiveOperationException {
    Class<?> type = Class.forName("android.app.ActivityThread");
    Object thread = type.getMethod("currentActivityThread").invoke(null);
    for (Object open : List.copyOf(((Map<?, ?>) HookEnv.field(type, "mActivities").get(thread)).values())) {
      Activity activity = (Activity) HookEnv.field(open.getClass(), "activity").get(open);
      if (activity != null && !activity.isFinishing()) activity.recreate();
    }
  }

  /** One open page. Everything except the provider call runs on the main thread. */
  private static final class Page {
    private final ClassLoader cl;
    private final Object fragment, screen;
    private final Activity activity;
    private final String page;
    private final Bundle args;
    private final Map<String, Bundle> rows = new HashMap<>();
    private List<Bundle> shown = List.of();
    private int pending;

    Page(ClassLoader cl, Object fragment, String page, Bundle args) throws ReflectiveOperationException {
      this.cl = cl;
      this.fragment = fragment;
      this.page = page;
      this.args = args;
      activity = (Activity) call(fragment, "getActivity");
      Object manager = call(fragment, "getPreferenceManager");
      screen = manager.getClass().getMethod("createPreferenceScreen", Context.class).invoke(manager, activity);
      set(fragment, "setPreferenceScreen", cl.loadClass("androidx.preference.PreferenceScreen"), screen);
      // Android can only put a page made again back in its place if the rows are there from the start.
      List<Bundle> kept = args.getParcelableArrayList(KEPT, Bundle.class);
      if (kept != null) draw(shown = kept);
      // Also runs when the page first opens, and after a change made in Spectrum itself.
      activity.registerActivityLifecycleCallbacks((Application.ActivityLifecycleCallbacks) Proxy.newProxyInstance(
          Page.class.getClassLoader(), new Class<?>[] {Application.ActivityLifecycleCallbacks.class}, (self, method, given) -> {
            if (method.getName().equals("onActivityResumed")) ask("page", page, null);
            return null;
          }));
    }

    private void ask(String method, String arg, Bundle extras) {
      pending++;
      WORK.execute(() -> {
        Bundle answer = null;
        try {
          answer = activity.getContentResolver().call(ROWS, method, arg, extras);
        } catch (RuntimeException e) {
          HookEnv.error("Spectrum page " + method, e);
        }
        Bundle result = answer;
        activity.runOnUiThread(() -> {
          pending--;
          if (result != null && result.getBoolean("reopen")) try {
            reopen(); // Starts after this block. Also for a page that new texts have already replaced.
          } catch (ReflectiveOperationException | RuntimeException e) {
            HookEnv.error("Settings pages not reopened", e);
          }
          if (activity.isDestroyed()) return;
          String consent = result == null ? null : result.getString("consent");
          String text = consent != null ? null : result == null ? tr("Spectrum에 연결할 수 없습니다. 앱을 한 번 연 뒤 다시 시도하세요.")
              : result.getString("error", result.getString("message"));
          if (text != null) Toast.makeText(activity, text, Toast.LENGTH_LONG).show();
          List<Bundle> list = result == null ? null : result.getParcelableArrayList("rows", Bundle.class);
          if (list != null) shown = list;
          if (consent != null && !activity.isFinishing()) try {
            // Nothing was changed; the same request again, with the targets the user agreed to.
            confirm(tr("Vector 대상 추가"), consent, tr("수락"), tr("취소"), () -> {
              Bundle again = new Bundle(extras);
              again.putStringArray("accept", result.getStringArray("targets"));
              ask(method, arg, again);
            });
          } catch (ReflectiveOperationException | RuntimeException e) {
            HookEnv.error("Spectrum page question", e);
          }
          // A newer change is still on its way: this state is already old.
          if (shown.isEmpty() || pending > 0) return;
          try {
            draw(shown); // Without an answer this moves a changed row back.
          } catch (ReflectiveOperationException | RuntimeException e) {
            HookEnv.error("Spectrum page not drawn", e);
          }
        });
      });
    }

    private void draw(List<Bundle> list) throws ReflectiveOperationException {
      args.putParcelableArrayList(KEPT, new ArrayList<>(list));
      Object group = null;
      for (Bundle row : list) {
        String type = row.getString("type"), key = row.getString("key");
        boolean header = type.equals("group");
        if (header || group == null) {
          String name = header ? key : "spectrum_top";
          group = find(screen, name);
          if (group == null) {
            group = create(cl, "com.oplus.settings.widget.preference.SettingsPreferenceCategory", activity, name);
            add(cl, screen, group);
          }
          if (header) {
            set(group, "setTitle", CharSequence.class, row.getString("title"));
            continue;
          }
        }
        rows.put(key, row);
        Object view = find(screen, key);
        if (view == null) {
          view = create(cl, COUI + switch (type) {
            case "switch" -> "COUISwitchPreference";
            case "choice" -> "COUIMenuPreference";
            default -> "COUIJumpPreference";
          }, activity, key);
          listen(cl, view, "Change", (self, value) -> change(self, key, value));
          // Always handled: an unhandled click is reported to OPPO.
          listen(cl, view, "Click", (self, value) -> click(rows.get(key)));
          add(cl, group, view);
        }
        set(view, "setTitle", CharSequence.class, row.getString("title"));
        set(view, "setSummary", CharSequence.class, summary(row, type));
        set(view, "setEnabled", boolean.class, row.getBoolean("enabled", true));
        if (type.equals("switch")) set(view, "setChecked", boolean.class, row.getBoolean("on"));
        if (type.equals("choice")) {
          String[] labels = row.getStringArray("labels"), values = row.getStringArray("values");
          String now = row.getString("value");
          set(view, "setEntries", CharSequence[].class, labels);
          set(view, "setEntryValues", CharSequence[].class, values);
          set(view, "setValue", String.class, now);
          int index = List.of(values).indexOf(now);
          set(view, "setAssignment", CharSequence.class, index < 0 ? "" : labels[index]);
        }
      }
      set(fragment, "addPreferenceFooter", boolean.class, true); // The stock space below the last card; added once.
    }

    private CharSequence summary(Bundle row, String type) {
      SpannableStringBuilder text = new SpannableStringBuilder(row.getString("summary", ""));
      String warn = row.getString("warn");
      if (warn != null) {
        boolean night = (activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
            == Configuration.UI_MODE_NIGHT_YES;
        if (text.length() > 0) text.append('\n');
        text.append("⚠\uFE0E " + warn, new ForegroundColorSpan(night ? 0xFFFFC36D : 0xFF9A5B00), 0);
      }
      // The stock menu row runs its summary through String.format.
      return text.length() == 0 ? null
          : type.equals("choice") && text.toString().contains("%") ? text.toString().replace("%", "%%") : text;
    }

    /** Whether the row may show the new value at once; Spectrum's answer corrects it if the change failed. */
    private boolean change(Object view, String key, Object target) throws ReflectiveOperationException {
      Bundle row = rows.get(key);
      boolean isSwitch = target instanceof Boolean;
      String value = isSwitch ? ((boolean) target ? "1" : "0") : (String) target;
      if (!isSwitch && value.equals(row.getString("value"))) return false;
      String confirm = row.getString("confirm");
      if (confirm == null) {
        save(key, value);
        return true;
      }
      confirm(row.getString("title"), confirm, () -> {
        set(view, isSwitch ? "setChecked" : "setValue", isSwitch ? boolean.class : String.class, target);
        save(key, value);
      });
      return false;
    }

    private void save(String key, String value) {
      Bundle extras = new Bundle();
      extras.putString("page", page);
      extras.putString("value", value);
      ask("set", key, extras);
    }

    private boolean click(Bundle row) throws ReflectiveOperationException {
      switch (row.getString("type")) {
        case "jump" -> activity.startActivity(page(row.getString("page"), row.getString("title")));
        case "open" -> activity.startActivity(new Intent(Intent.ACTION_MAIN).setClassName(SPECTRUM, SPECTRUM + ".MainActivity")
            .putExtra("tab", row.getString("tab"))
            // An open Spectrum then switches to the tab instead of only coming to the front.
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        case "reboot" -> confirm(row.getString("title"), row.getString("confirm", row.getString("summary")),
            () -> ask("reboot", null, null));
        default -> {} // Switches and menus act through their change listener.
      }
      return true;
    }

    private void confirm(String title, String message, Action yes) throws ReflectiveOperationException {
      confirm(title, message, activity.getString(android.R.string.ok), activity.getString(android.R.string.cancel), yes);
    }

    private void confirm(String title, String message, String accept, String cancel, Action yes) throws ReflectiveOperationException {
      Object dialog = cl.loadClass("com.coui.appcompat.dialog.COUIAlertDialogBuilder").getConstructor(Context.class).newInstance(activity);
      set(dialog, "setTitle", CharSequence.class, title);
      set(dialog, "setMessage", CharSequence.class, message);
      DialogInterface.OnClickListener run = (d, which) -> {
        try {
          yes.run();
        } catch (ReflectiveOperationException | RuntimeException e) {
          HookEnv.error("Spectrum page change", e);
        }
      };
      button(dialog, "setPositiveButton", accept, run);
      button(dialog, "setNegativeButton", cancel, null);
      call(dialog, "show");
    }

    private void button(Object dialog, String method, String text, DialogInterface.OnClickListener listener) throws ReflectiveOperationException {
      dialog.getClass().getMethod(method, CharSequence.class, DialogInterface.OnClickListener.class)
          .invoke(dialog, text, listener);
    }
  }

  private interface Action {
    void run() throws ReflectiveOperationException;
  }

  private interface Listener {
    boolean on(Object row, Object value) throws ReflectiveOperationException;
  }

  private static Object create(ClassLoader cl, String name, Context context, String key) throws ReflectiveOperationException {
    Object row = cl.loadClass(name).getConstructor(Context.class).newInstance(context);
    set(row, "setKey", String.class, key);
    set(row, "setPersistent", boolean.class, false); // Never in Settings' own preferences.
    return row;
  }

  /** The group must already be on the page before it gets rows. */
  private static void add(ClassLoader cl, Object group, Object row) throws ReflectiveOperationException {
    set(group, "addPreference", cl.loadClass(ROW), row);
  }

  private static Object find(Object group, String key) throws ReflectiveOperationException {
    return group.getClass().getMethod("findPreference", CharSequence.class).invoke(group, key);
  }

  private static Object call(Object target, String method) throws ReflectiveOperationException {
    return target.getClass().getMethod(method).invoke(target);
  }

  private static void set(Object target, String method, Class<?> type, Object value) throws ReflectiveOperationException {
    target.getClass().getMethod(method, type).invoke(target, value);
  }

  /** Runs for "Click" or "Change"; a failure is logged and counts as handled, never as a crash of Settings. */
  private static void listen(ClassLoader cl, Object row, String event, Listener listener) throws ReflectiveOperationException {
    Class<?> type = cl.loadClass(ROW + "$OnPreference" + event + "Listener");
    set(row, "setOnPreference" + event + "Listener", type, Proxy.newProxyInstance(cl, new Class<?>[] {type}, (self, method, args) -> {
      try {
        return listener.on(args[0], args.length > 1 ? args[1] : null);
      } catch (ReflectiveOperationException | RuntimeException e) {
        HookEnv.error("Spectrum page " + event, e);
        return event.equals("Click");
      }
    }));
  }
}
