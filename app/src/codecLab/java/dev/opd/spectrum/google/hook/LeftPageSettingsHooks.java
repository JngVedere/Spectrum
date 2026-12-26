// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import static dev.opd.spectrum.Lang.tr;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.provider.Settings;
import android.widget.Toast;
import dev.opd.spectrum.LeftPage;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Launcher 17.5.5's own settings: brings back the hidden stock list for the page left of home, in place of the on/off
 * switch AssistantScreen adds there. If the list can't be shown, that switch stays. Never write assistant_screen_type.
 */
final class LeftPageSettingsHooks {
  private LeftPageSettingsHooks() {}

  private static final String LIST = "assistant_screen_type", STOCK_SWITCH = "key_assistant_screen_switch";
  private static final List<String> VALUES = List.of("stock", "google", "none");
  private static String[] labels() { return new String[] {tr("위젯 모아서 보기"), "Google Discover", tr("사용 안 함")}; }

  /** DiscoverHooks has checked the launcher's version and the user. */
  static void install(ClassLoader cl) throws ReflectiveOperationException {
    Class<?> page = cl.loadClass("com.android.launcher.settings.c"), adder = cl.loadClass("ac5"), source = cl.loadClass("yq5");
    Class<?> menu = cl.loadClass("com.coui.appcompat.preference.COUIMenuPreference"), row = cl.loadClass("androidx.preference.Preference");
    Class<?> group = cl.loadClass("androidx.preference.PreferenceGroup");
    Method changed = page.getDeclaredMethod("a", row, Object.class), fill = page.getDeclaredMethod("m");
    Method context = page.getMethod("getActivity"), key = row.getMethod("getKey");
    Method add = group.getMethod("g", row), find = group.getMethod("h", CharSequence.class), remove = group.getMethod("j", row);
    Method visible = row.getMethod("setVisible", boolean.class);
    Method title = row.getMethod("setTitle", CharSequence.class), persistent = row.getMethod("setPersistent", boolean.class);
    Method entries = menu.getMethod("i", CharSequence[].class), values = menu.getMethod("j", CharSequence[].class);
    Method items = menu.getMethod("k", ArrayList.class), select = menu.getMethod("m", String.class), label = menu.getMethod("g", CharSequence.class);
    Constructor<?> item = cl.loadClass("cg8").getConstructor(String.class, boolean.class, boolean.class);
    Field list = field(page, "X", menu), gestures = field(page, "L", cl.loadClass("androidx.preference.PreferenceCategory"));
    Field kind = field(adder, "c", int.class), from = field(adder, "r", Object.class), what = field(adder, "s", Object.class);
    Field screen = field(source, "c", cl.loadClass("androidx.preference.PreferenceScreen")), name = field(cl.loadClass("tu9"), "a", String.class);
    Restart restart = new Restart(cl);

    // Before the list can appear, so a choice there never reaches the stock code, which would write assistant_screen_type.
    HookEnv.hook(changed, chain -> {
      Object self = chain.getThisObject(), value = chain.getArg(1);
      if (!LIST.equals(key.invoke(chain.getArg(0)))) return chain.proceed();
      Activity activity = null;
      try {
        activity = (Activity) context.invoke(self);
        String problem = choose(activity, String.valueOf(value));
        if (problem == null) {
          label.invoke(list.get(self), value);
          restart.choice(activity);
          return true;
        }
        Toast.makeText(activity, problem, Toast.LENGTH_LONG).show();
      } catch (Throwable t) {
        HookEnv.error("Left page choice", t);
        if (activity != null) Toast.makeText(activity, tr("바꾸지 못했습니다."), Toast.LENGTH_LONG).show();
      }
      return false;
    });
    // AssistantScreen's rows arrive after the page is made, and again on every return to it.
    HookEnv.hook(adder.getDeclaredMethod("run"), chain -> {
      Object self = chain.getThisObject();
      if (kind.getInt(self) == 1 && STOCK_SWITCH.equals(name.get(what.get(self)))) {
        Object shown = screen.get(from.get(self));
        if (shown != null && find.invoke(shown, LIST) != null) return null;
      }
      return chain.proceed();
    });
    HookEnv.hook(fill, chain -> {
      Object result = chain.proceed(), self = chain.getThisObject(), preference = list.get(self), category = gestures.get(self);
      if (preference == null || category == null) return result;
      try {
        Context activity = (Context) context.invoke(self);
        var resolver = activity.getContentResolver();
        String now = labels()[VALUES.indexOf(LeftPage.shown(Settings.Secure.getString(resolver, LeftPage.SWITCH), DiscoverHooks.choice(activity)))];
        ArrayList<Object> popup = new ArrayList<>();
        for (String text : labels()) popup.add(item.newInstance(text, false, true));
        persistent.invoke(preference, false); // Settings.Secure is the only copy.
        title.invoke(preference, tr("홈 화면 왼쪽 패널"));
        entries.invoke(preference, (Object) labels());
        values.invoke(preference, (Object) labels());
        items.invoke(preference, popup);
        select.invoke(preference, now);
        label.invoke(preference, now);
        if (find.invoke(category, LIST) == null) add.invoke(category, preference);
        // Only there if the list failed before. Hidden, not removed: the launcher adds a row only once.
        Object old = find.invoke(category, STOCK_SWITCH);
        if (old != null) visible.invoke(old, false);
      } catch (Throwable t) {
        HookEnv.error("Left page list", t);
        remove.invoke(category, preference); // The stock switch comes back when this is gone.
      }
      return result;
    });
    HookEnv.info("Left page setting ready");
  }

  /** Saves the choice, or returns why it could not. */
  private static String choose(Context context, String text) {
    int index = List.of(labels()).indexOf(text);
    if (index < 0) return tr("바꾸지 못했습니다.");
    String value = VALUES.get(index);
    if (value.equals("google") && DiscoverHooks.overlay(context) == null)
      return tr("Google 앱이 없거나 꺼져 있어 Google Discover를 쓸 수 없습니다.");
    var resolver = context.getContentResolver();
    boolean off = value.equals("none");
    // The choice first, as in tools.sh: the launcher acts on the switch at once. Off keeps the choice for later.
    if (!off && !Settings.Secure.putString(resolver, LeftPage.CHOICE, value)
        || !Settings.Secure.putInt(resolver, LeftPage.SWITCH, off ? 1 : 0)) return tr("바꾸지 못했습니다.");
    return null;
  }

  /**
   * Google's page and the stock one can only change places in a new process. Waits until no launcher page other than home
   * is on screen, and home isn't in a drag, the edit mode, recent apps or a change between them. Main thread only.
   */
  private static final class Restart implements Runnable {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Class<?> home;
    private final Method launcher, visible, state, drag, dragging, manager, moving;
    private final Field normal;
    /** Launcher pages on screen, from the first choice on. */
    private final Set<Object> pages = new HashSet<>();
    private boolean watching;
    /** Needs a choice made in this process, so a new one can never end itself again. */
    private boolean wanted;

    Restart(ClassLoader cl) throws ReflectiveOperationException {
      home = cl.loadClass("com.android.launcher3.Launcher");
      launcher = cl.loadClass("com.android.launcher3.stack.utils.CommonUtils").getMethod("getLauncher");
      visible = home.getMethod("isStarted");
      state = home.getMethod("isInState", cl.loadClass("com.android.launcher3.statemanager.BaseState"));
      normal = cl.loadClass("com.android.launcher3.LauncherState").getField("NORMAL");
      drag = home.getMethod("getDragController");
      dragging = drag.getReturnType().getMethod("isDragging");
      manager = home.getMethod("getStateManager");
      moving = manager.getReturnType().getMethod("isInTransition");
    }

    void choice(Activity page) {
      wanted = !DiscoverHooks.choice(page).equals(DiscoverHooks.started);
      if (!wanted) return;
      Toast.makeText(page, tr("이 화면을 나가면 홈 화면이 다시 시작됩니다."), Toast.LENGTH_LONG).show();
      if (watching) return;
      watching = true;
      pages.add(page);
      page.getApplication().registerActivityLifecycleCallbacks((Application.ActivityLifecycleCallbacks) Proxy.newProxyInstance(
          Restart.class.getClassLoader(), new Class<?>[] {Application.ActivityLifecycleCallbacks.class}, (self, method, args) -> {
            if (method.getName().equals("onActivityStarted") && !home.isInstance(args[0])) pages.add(args[0]);
            if (method.getName().equals("onActivityStopped") && pages.remove(args[0])) {
              main.removeCallbacks(this);
              main.postDelayed(this, 500); // Android has saved the page by then and can show it again.
            }
            return null;
          }));
    }

    @Override public void run() {
      if (!wanted || !pages.isEmpty()) return;
      try {
        Object shown = launcher.invoke(null);
        if (shown != null && (boolean) visible.invoke(shown) && (!(boolean) state.invoke(shown, normal.get(null))
            || (boolean) moving.invoke(manager.invoke(shown)) || (boolean) dragging.invoke(drag.invoke(shown)))) {
          main.postDelayed(this, 1000);
          return;
        }
      } catch (ReflectiveOperationException e) {
        HookEnv.error("Left page restart", e); // The choice then applies at the launcher's next start.
        return;
      }
      Process.killProcess(Process.myPid()); // Android starts the home app again, through Vector as always.
    }
  }

  private static Field field(Class<?> cls, String name, Class<?> type) throws ReflectiveOperationException {
    Field field = cls.getDeclaredField(name);
    if (field.getType() != type) throw new NoSuchFieldException(cls.getName() + "." + name);
    field.setAccessible(true);
    return field;
  }
}
