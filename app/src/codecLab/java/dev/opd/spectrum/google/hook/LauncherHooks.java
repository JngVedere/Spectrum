// SPDX-License-Identifier: GPL-3.0-only
// Adapted from ColorCTS ColorOSLauncherHooker (MIT, see THIRD_PARTY_LICENSE_COLORCTS.txt) and
// zopulus/coogle AssistantLauncherHooks (GPL-3.0, see THIRD_PARTY_NOTICES.md).
package dev.opd.spectrum.google.hook;

import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Pair;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.ImageView;
import dev.opd.spectrum.google.GoogleSettings;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.*;
import java.util.*;

/**
 * System Launcher (quickstep): restore ColorOS 17 corner-swipe assistant availability on
 * {@code TouchInteractionService}, expose {@code CONTEXTUAL_SEARCH}, and route
 * the gesture-bar long-press to Circle to Search. Every hook passes through to ColorOS while its switch is off.
 */
final class LauncherHooks {
  private LauncherHooks() {}

  private static final String SECURE_CORNER_ASSIST = "circle_to_search_corner_assist_enable_navi";
  private static final String SECURE_CTS_NAVI = "circle_to_search_enable_navi";
  private static final String SECURE_HIDE_BAR = "hide_gesture_bar_enable";

  private static volatile boolean installed;
  private static volatile boolean globalCtsInstalled;
  private static volatile long lastTrigger;
  private static volatile Field detectorField, holdField;
  private static final float[] NONE = {0, 0};
  private static float[] nudge = NONE; // Touches arrive on one thread.

  @android.annotation.SuppressLint("StaticFieldLeak")
  private static volatile Context availabilityContext;

  private static volatile Runnable availabilityCallback;
  private static ContentObserver availabilityObserver;

  private static final XposedInterface.Hooker TRUE_WHEN_ON =
      chain -> HookEnv.on(GoogleSettings.CTS) ? true : chain.proceed();

  static final String GRID = "persist.spectrum.grid";
  private static final int[][] TABLET_GRIDS = {
    {6, 4}, {6, 5}, {7, 5}, {8, 4}, {8, 5}, {8, 6}, {10, 6},
  };

  /** Smallest, usual and largest icon in dp. The stock 48, 60 and 66 do not fit six rows with the largest names. */
  private static final int[] SIX_ROW_ICONS = {46, 48, 50};

  private static volatile boolean starting;
  private static final ThreadLocal<Boolean> BYPASS_MINI_GRID = new ThreadLocal<>();

  /**
   * OPPO Pad Mini's project ID makes ColorOS lock the home-screen layout list to 6x4 and turn off
   * the tablet dual-layout picker. Suppress {@code wjb.q()} only inside the two layout-availability
   * checks so Mini-specific gesture thresholds and drawer sizing stay intact, and expand {@code
   * wjb.d()} with intermediate grid sizes between 6x4 and 10x6.
   */
  static void installGrid(ClassLoader cl) throws Exception {
    Method isMini, tabletList, tabletLayouts, allLayouts, dualLayout, bigSixByFour;
    try {
      isMini = HookEnv.pinnedMethod(cl, "wjb", "q");
      tabletList = HookEnv.pinnedMethod(cl, "wjb", "d");
      tabletLayouts = HookEnv.pinnedMethod(cl, "wjb", "e");
      allLayouts = HookEnv.pinnedMethod(cl, "wjb", "f");
      dualLayout = HookEnv.pinnedMethod(cl, "wa2", "A");
      bigSixByFour = HookEnv.pinnedMethod(cl, "wa2", "x", int.class, int.class);
    } catch (ReflectiveOperationException otherBuild) {
      HookEnv.info("Tablet grid missing");
      return;
    }
    if (!GridCheck.ready(isMini, tabletList, tabletLayouts, allLayouts, dualLayout, bigSixByFour)) {
      HookEnv.info("Tablet grid missing");
      return;
    }
    HookEnv.deoptimize(tabletLayouts);
    HookEnv.deoptimize(dualLayout);
    HookEnv.deoptimize(allLayouts);
    HookEnv.hook(
        isMini,
        chain -> Boolean.TRUE.equals(BYPASS_MINI_GRID.get()) ? false : chain.proceed());
    XposedInterface.Hooker asTablet =
        chain -> {
          Boolean prev = BYPASS_MINI_GRID.get();
          BYPASS_MINI_GRID.set(Boolean.TRUE);
          try {
            return chain.proceed();
          } finally {
            if (prev == null) BYPASS_MINI_GRID.remove();
            else BYPASS_MINI_GRID.set(prev);
          }
        };
    HookEnv.hook(tabletLayouts, asTablet);
    HookEnv.hook(dualLayout, asTablet);
    // 6x4 on large tablets has other margins, icon sizes and a higher search button. The Mini's own 6x4 does not.
    HookEnv.hook(bigSixByFour, chain -> false);
    HookEnv.hook(
        tabletList,
        chain -> {
          Object result = chain.proceed();
          if (!(result instanceof ArrayList<?> list) || list.size() < 2) return result;
          ArrayList<Pair<Integer, Pair<Integer, Integer>>> expanded =
              new ArrayList<>(TABLET_GRIDS.length);
          for (int[] g : TABLET_GRIDS) expanded.add(Pair.create(g[0], Pair.create(g[1], g[1])));
          return expanded;
        });
    HookEnv.info("Tablet grid ready");
    try {
      installGridPreviews(cl);
    } catch (Throwable t) {
      HookEnv.error("tablet grid previews", t); // The sizes themselves still work.
    }
    try {
      installGridHeight(cl);
    } catch (Throwable t) {
      HookEnv.error("tablet grid height", t);
    }
  }

  /**
   * Verifies the launcher's own Mini check ({@code static boolean ()}) and related tablet-grid
   * targets before installing any hook. Any signature mismatch, {@code false}, or invocation
   * failure aborts safely so the caller logs {@code Tablet grid missing}. Kept in a nested class so
   * JVM unit tests can exercise it without loading {@code XposedInterface}.
   */
  static final class GridCheck {
    private GridCheck() {}

    static boolean ready(
        Method isMini,
        Method tabletList,
        Method tabletLayouts,
        Method allLayouts,
        Method dualLayout,
        Method bigSixByFour) {
      if (isMini == null
          || tabletList == null
          || tabletLayouts == null
          || allLayouts == null
          || dualLayout == null
          || bigSixByFour == null
          || !Modifier.isStatic(isMini.getModifiers())
          || isMini.getParameterCount() != 0
          || isMini.getReturnType() != boolean.class
          || tabletList.getReturnType() != ArrayList.class
          || tabletLayouts.getReturnType() != ArrayList.class
          || allLayouts.getReturnType() != ArrayList.class
          || dualLayout.getReturnType() != boolean.class
          || bigSixByFour.getReturnType() != boolean.class) {
        return false;
      }
      try {
        return Boolean.TRUE.equals(isMini.invoke(null));
      } catch (Throwable ignored) {
        return false;
      }
    }
  }

  /**
   * The stock launcher makes square cells, so the rows' total height changes with the size: 8x4 in portrait runs off
   * the screen and 6x5 leaves a gap. Every size shares the height of the stock 6x4 instead, which keeps the first row's
   * top and the search button where 6x4 has them, in each orientation. Icons keep their size, except that six rows leave
   * no room for the larger ones.
   */
  private static void installGridHeight(ClassLoader cl) throws Exception {
    Method cellHeight = HookEnv.pinnedMethod(cl, "p02", "h", int.class, int.class, boolean.class, boolean.class);
    Method contentHeight = HookEnv.pinnedMethod(cl, "p02", "q", int.class, int.class);
    Method update = HookEnv.pinnedMethod(cl, "p02", "e", HookEnv.pinned(cl, "ch4"), HookEnv.pinned(cl, "p48"));
    Method iconFactor = method(cl.loadClass("com.android.common.util.IconUtils"), "getIconFactor", HookEnv.pinned(cl, "kc2"), int.class);
    Field configOf = HookEnv.pinnedField(cl, "w", "a"), iconOf = HookEnv.pinnedField(cl, "p02", "c");
    // "g" is a height limit for phones. Tablets never read it, so it marks the profiles done here.
    Field height = HookEnv.pinnedField(cl, "p02", "f"), mark = HookEnv.pinnedField(cl, "p02", "g"), labelRoom = HookEnv.pinnedField(cl, "p02", "m");
    int done = Integer.MAX_VALUE - 1;
    Method labelHeight = HookEnv.pinnedMethod(cl, "ip4", "f", int.class), labelSize = HookEnv.pinnedMethod(cl, "ip4", "h", int.class);
    Field iconSize = HookEnv.pinnedField(cl, "ip4", "d"), nextGap = HookEnv.pinnedField(cl, "ip4", "l");
    Map<Object, Integer> cellOf = Collections.synchronizedMap(new WeakHashMap<>()); // By icon settings, one per profile.
    Field multiWindow = HookEnv.pinnedField(cl, "kc2", "a"), twoPanels = HookEnv.pinnedField(cl, "kc2", "r");
    Field screenWidth = HookEnv.pinnedField(cl, "kc2", "s"), screenHeight = HookEnv.pinnedField(cl, "kc2", "t");
    Field columnsOf = HookEnv.pinnedField(cl, "kc2", "w"), rowsOf = HookEnv.pinnedField(cl, "kc2", "x");
    Field iconGap = HookEnv.pinnedField(cl, "ip4", "k"), previewGap = HookEnv.pinnedField(cl, "ip4", "n");
    // The launcher counts a label without the font's padding, which cuts the tails off large letters.
    LabelRoom label = (icons, columns) -> {
      if ((int) labelHeight.invoke(icons, columns) == 0) return 0; // Names are hidden.
      Paint paint = new Paint();
      paint.setTextSize((int) labelSize.invoke(icons, columns));
      Paint.FontMetricsInt line = paint.getFontMetricsInt();
      return line.bottom - line.top;
    };
    GapFitter fit = (icons, gaps) -> {
      Integer cell = cellOf.get(icons);
      if (cell == null) return;
      // Half above the name and half below, so that it stays nearer to its own icon.
      int room = (cell - iconSize.getInt(icons) - label.of(icons, columnsOf.getInt(configOf.get(icons)))) / 2;
      for (Field gap : gaps) gap.setInt(icons, Math.max(0, Math.min(gap.getInt(icons), room)));
    };
    HookEnv.hook(
        HookEnv.pinnedMethod(cl, "bp5", "g", int.class, int.class),
        chain -> {
          Object sizes = chain.proceed();
          int columns = (int) chain.getArg(0), rows = (int) chain.getArg(1);
          return Math.min(columns, rows) == 6 && Math.max(columns, rows) > 6 ? SIX_ROW_ICONS.clone() : sizes;
        });
    // The launcher works the gaps out again when an icon or text size changes, without a new profile.
    HookEnv.hook(
        HookEnv.pinnedMethod(cl, "ip4", "o"),
        chain -> {
          Object result = chain.proceed();
          fit.fit(chain.getThisObject(), nextGap);
          return result;
        });
    HookEnv.hook(
        HookEnv.pinnedMethod(cl, "ip4", "m"),
        chain -> {
          Object result = chain.proceed();
          fit.fit(chain.getThisObject(), iconGap, previewGap);
          return result;
        });
    HookEnv.hook(
        cellHeight,
        chain -> {
          Object self = chain.getThisObject();
          int columns = (int) chain.getArg(0), rows = (int) chain.getArg(1);
          boolean wide = (boolean) chain.getArg(2);
          if (isSixByFour(columns, rows) || multiWindow.getBoolean(configOf.get(self))) return chain.proceed();
          int stockRows = wide ? 4 : 6;
          int total = stockRows * (int) cellHeight.invoke(self, 10 - stockRows, stockRows, wide, chain.getArg(3));
          // Another display size may need more, even with the label right below the icon.
          Object icons = iconOf.get(self);
          int least = (int) contentHeight.invoke(self, columns, rows) - iconGap.getInt(icons)
              - (int) labelHeight.invoke(icons, columns) + label.of(icons, columns);
          return Math.max(total / rows, least);
        });
    HookEnv.hook(
        update,
        chain -> {
          Object self = chain.getThisObject(), c = configOf.get(self);
          boolean again = mark.getInt(self) == done;
          Object result = chain.proceed();
          int columns = columnsOf.getInt(c), rows = rowsOf.getInt(c);
          if (isSixByFour(columns, rows) || multiWindow.getBoolean(c)) return result;
          mark.setInt(self, done);
          if (again) return result;
          boolean wide = screenWidth.getInt(c) > screenHeight.getInt(c), panels = twoPanels.getBoolean(c);
          int stockRows = wide ? 4 : 6, stockColumns = 10 - stockRows;
          int stockRoom = (int) cellHeight.invoke(self, stockColumns, stockRows, wide, panels)
              - (int) contentHeight.invoke(self, stockColumns, stockRows);
          // Only the search button's place is worked out from this. Five columns have a factor of their own.
          labelRoom.setInt(self, Math.round((1 - (float) iconFactor.invoke(null, c, stockColumns)) * stockRoom));
          int cell = (int) cellHeight.invoke(self, columns, rows, wide, panels);
          height.setInt(self, cell);
          Object icons = iconOf.get(self);
          cellOf.put(icons, cell);
          fit.fit(icons, iconGap, previewGap);
          return result;
        });
    HookEnv.info("Tablet grid height ready");
  }

  private interface LabelRoom { int of(Object icons, int columns) throws Exception; }

  private interface GapFitter { void fit(Object icons, Field... gaps) throws Exception; }

  /** Rows and columns swap in portrait. */
  private static boolean isSixByFour(int columns, int rows) {
    return Math.max(columns, rows) == 6 && Math.min(columns, rows) == 4;
  }

  private static Method method(Class<?> cls, String name, Class<?>... params) throws Exception {
    Method m = cls.getDeclaredMethod(name, params);
    m.setAccessible(true);
    return m;
  }

  /** The launcher ships blank pictures for its tablet layouts, so draw one for each size. */
  private static void installGridPreviews(ClassLoader cl) throws Exception {
    Field items = HookEnv.pinnedField(cl, "m8b", "v"), picture = HookEnv.pinnedField(cl, "l8b", "s");
    for (Method m : HookEnv.pinned(cl, "m8b").getDeclaredMethods()) {
      if (!m.getName().equals("onBindViewHolder") || m.getParameterCount() != 2) continue;
      HookEnv.hook(
          m,
          chain -> {
            Object result = chain.proceed();
            // The same list also shows two icon-name choices, which have pictures.
            if (items.get(chain.getThisObject()) instanceof List<?> list
                && list.size() == TABLET_GRIDS.length
                && picture.get(chain.getArg(0)) instanceof ImageView view) {
              int[] grid = TABLET_GRIDS[(int) chain.getArg(1)];
              view.setBackground(gridPreview(view.getResources(), grid[0], grid[1]));
            }
            return result;
          });
    }
  }

  /** A tablet screen with one tile per cell, in the size and colors of ColorOS's own pictures. */
  private static Drawable gridPreview(Resources res, int columns, int rows) {
    float dp = res.getDisplayMetrics().density, w = 98 * dp, h = 68 * dp, edge = dp, pad = 7 * dp;
    Bitmap bitmap = Bitmap.createBitmap(Math.round(w), Math.round(h), Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(bitmap);
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    paint.setShader(new LinearGradient(0, 0, 0, h, 0xFF80B4EA, 0xFF7ACBD2, Shader.TileMode.CLAMP));
    canvas.drawRoundRect(edge, edge, w - edge, h - edge, 5 * dp, 5 * dp, paint);
    paint.setShader(null);
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(1.5f * dp);
    paint.setColor(0xFF4A4A4A);
    canvas.drawRoundRect(edge, edge, w - edge, h - edge, 5 * dp, 5 * dp, paint);
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(0xE6FFFFFF);
    float stepX = (w - 2 * pad) / columns, stepY = (h - 2 * pad) / rows;
    float half = Math.min(stepX, stepY) * 0.35f;
    for (int y = 0; y < rows; y++)
      for (int x = 0; x < columns; x++) {
        float cx = pad + stepX * (x + 0.5f), cy = pad + stepY * (y + 0.5f);
        canvas.drawRoundRect(cx - half, cy - half, cx + half, cy + half, half * 0.5f, half * 0.5f, paint);
      }
    return new BitmapDrawable(res, bitmap);
  }

  /**
   * With Circle to Search on, ColorOS turns the dock's app search icon back on at every launcher
   * start. Only that write is dropped, so the user's own choice stays, on or off.
   */
  static void installDock(ClassLoader cl) throws Exception {
    HookEnv.hook(
        cl.loadClass("com.android.launcher3.taskbar.TaskbarSettingsConfig")
            .getDeclaredMethod("enableSetting", String.class, boolean.class),
        chain ->
            starting && "enable_launcher_tools_allapps_entry".equals(chain.getArg(0)) ? null : chain.proceed());
    HookEnv.hook(
        cl.loadClass("com.android.common.LauncherApplication").getDeclaredMethod("onCreate"),
        chain -> {
          starting = true;
          try {
            return chain.proceed();
          } finally {
            starting = false;
          }
        });
    HookEnv.info("Dock icon ready");
  }

  /** The page indicator is a button for Breeno or for search. Only a tap on the Breeno one opens Gemini. */
  static void installIndicator(ClassLoader cl) throws Exception {
    Class<?> entry = cl.loadClass("com.android.launcher3.search.IndicatorEntry"), companion = cl.loadClass(entry.getName() + "$Companion");
    Method breeno = method(companion, "isUsingBreenoEntry");
    Field launcher = HookEnv.field(entry, "mLauncher");
    HookEnv.hook(
        entry.getDeclaredMethod("startIndicatorApp", Intent.class),
        chain -> {
          // Other callers bring their own intent.
          if (chain.getArg(0) != null || !HookEnv.on(GoogleSettings.INDICATOR) || !(boolean) breeno.invoke(null)) return chain.proceed();
          try {
            Context c = (Context) launcher.get(chain.getThisObject());
            if (HookEnv.assistantGestures() && HookEnv.hasAssistant(c)) {
              WakeWordHooks.launchAssist(c, new Bundle());
              return null;
            }
            // Without the Google app, Gemini's own app only shows an error.
            Intent gemini = AssistantHooks.launcher(c, ContextualSearchHooks.GSA) == null ? null : AssistantHooks.launcher(c, "com.google.android.apps.bard");
            if (gemini == null) return chain.proceed();
            c.startActivity(gemini);
            return null;
          } catch (Throwable t) {
            HookEnv.error("page indicator could not open Gemini", t);
            return chain.proceed();
          }
        });
    HookEnv.info("Page indicator ready");
  }

  static synchronized boolean install(ClassLoader cl) {
    if (installed) return false;
    Class<?> serviceClass =
        HookEnv.optionalClass(cl, "com.android.quickstep.TouchInteractionService");
    if (serviceClass == null) return false;
    installed = true;

    if (HookEnv.on(GoogleSettings.CTS)) {
      HookEnv.hookContextualSearchFeature(cl, "android.app.ApplicationPackageManager");
    }

    if (HookEnv.on(GoogleSettings.CORNER_ASSIST)) {
      installCornerAssistantAvailability(serviceClass);
    }

    if (HookEnv.on(GoogleSettings.CTS)) installObfuscatedC17(cl);
    return true;
  }

  /**
   * ColorOS 17.0.1+ (R8-obfuscated OplusLauncher, including tablet Taskbar stashed handle):
   * resolves the renamed {@code FeatureOption} gates, {@code OplusHideNavHandleController$INSTANCE},
   * {@code OplusCuiInputConsumer} companion starter/support check, and long-press listener via
   * {@link LauncherDexScanner}, hooks them, and deoptimizes all callers so ART inlining doesn't
   * bypass the hooks.
   */
  private static void installObfuscatedC17(ClassLoader cl) {
    LauncherDexScanner.Result r = LauncherDexScanner.resolve(cl);
    if (r == null) {
      HookEnv.info("obfuscated launcher CUI targets not found");
      return;
    }
    try {
      // Deoptimize callers first so boot/odex inlining never skips our gate hooks.
      for (Executable caller : r.callers) HookEnv.deoptimize(caller);

      HookEnv.hook(r.circleGate, TRUE_WHEN_ON);
      HookEnv.hook(r.hiddenGate, TRUE_WHEN_ON);
      if (r.geminiGate != null) {
        HookEnv.hook(
            r.geminiGate,
            chain -> HookEnv.on(GoogleSettings.CORNER_ASSIST) ? true : chain.proceed());
      }
      HookEnv.hook(
          r.handleSupport,
          chain -> {
            if (!HookEnv.on(GoogleSettings.CTS)) return chain.proceed();
            try {
              return r.navEligible();
            } catch (Throwable t) {
              HookEnv.error("launcher navEligible check failed", t);
              return false;
            }
          });
      if (r.cuiSupportGate != null) HookEnv.hook(r.cuiSupportGate, TRUE_WHEN_ON);

      // Route the gesture before ColorOS chooses a provider, regardless of Breeno's state.
      HookEnv.hook(
          r.cuiStarter,
          chain -> {
            if (!HookEnv.on(GoogleSettings.CTS)) return chain.proceed();
            trigger("CUI starter type " + chain.getArg(0));
            return null;
          });
      HookEnv.deoptimize(r.cuiStarter);

      if (r.cuiLongPress != null) {
        HookEnv.hook(
            r.cuiLongPress,
            chain -> {
              if (!HookEnv.on(GoogleSettings.CTS)) return chain.proceed();
              long before = lastTrigger;
              Object res = null;
              try {
                res = chain.proceed();
              } catch (Throwable t) {
                HookEnv.error("obfuscated CUI long-press callback threw", t);
              }
              if (lastTrigger == before) trigger("CUI long-press fallback");
              return res;
            });
        HookEnv.deoptimize(r.cuiLongPress);
      }

      if (r.cuiConsumerClass != null) {
        // R8 inlined the constructor away, so the hold time is set as each touch starts.
        HookEnv.hook(
            r.cuiConsumerClass.getDeclaredMethod("onMotionEvent", MotionEvent.class),
            chain -> {
              if (chain.getArg(0) instanceof MotionEvent e && e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                int hold = HookEnv.setting(GoogleSettings.HOLD);
                if (hold != 0 && HookEnv.on(GoogleSettings.CTS)) setHold(chain.getThisObject(), hold);
              }
              return chain.proceed();
            });
      }

      try {
        installArea(cl);
      } catch (Throwable t) {
        HookEnv.error("gesture bar area", t);
      }

      HookEnv.info(
          "obfuscated C17 launcher CUI hooks installed (callers="
              + r.callers.size()
              + " support="
              + (r.cuiSupportGate != null)
              + " lp="
              + (r.cuiLongPress != null)
              + " consumer="
              + (r.cuiConsumerClass != null)
              + ")");
    } catch (Throwable t) {
      HookEnv.error("obfuscated C17 launcher CUI hook install failed", t);
    }
  }

  /**
   * Global ROM: ColorOS already routes taskbar stashed-handle and hidden-bar long presses natively
   * (following {@code circle_to_search_enable_navi} in Settings) into SystemUI's
   * {@code OplusCircleToSearchManagerExImpl}. Hook only hold time and expanded touch area here.
   */
  static synchronized void installGlobalCts(ClassLoader cl) throws Exception {
    if (globalCtsInstalled) return;
    if (HookEnv.optionalClass(cl, "com.android.quickstep.TouchInteractionService") == null) return;
    globalCtsInstalled = true;

    LauncherDexScanner.Result r = LauncherDexScanner.resolve(cl);
    if (r != null && r.cuiConsumerClass != null) {
      HookEnv.hook(
          r.cuiConsumerClass.getDeclaredMethod("onMotionEvent", MotionEvent.class),
          chain -> {
            if (chain.getArg(0) instanceof MotionEvent e
                && e.getActionMasked() == MotionEvent.ACTION_DOWN) {
              int hold = HookEnv.setting(GoogleSettings.HOLD);
              if (hold != 0 || holdField != null) {
                setHold(chain.getThisObject(), hold == 0 ? GoogleSettings.STOCK_HOLD_MS : hold);
              }
            }
            return chain.proceed();
          });
    } else {
      HookEnv.info("global launcher CUI consumer not found");
    }

    try {
      installGlobalArea(cl);
    } catch (Throwable t) {
      HookEnv.error("global gesture bar area", t);
    }

    HookEnv.info("Circle to Search tuning ready");
  }

  /**
   * Expanded touch area for Launcher's taskbar stashed handle or hidden gesture bar. Skips when
   * the taskbar is off and the gesture bar is visible, since SystemUI owns that path.
   */
  private static void installGlobalArea(ClassLoader cl) throws Exception {
    Method taskbarPresent =
        cl.loadClass("com.android.launcher3.taskbar.TaskbarStateUtils")
            .getDeclaredMethod("isTaskbarPresent");
    Method context =
        cl.loadClass("com.android.launcher3.taskbar.TaskbarUtils")
            .getDeclaredMethod("getTaskbarActivityContext");
    Method handleOf = HookEnv.firstMethod(context.getReturnType(), "getStashedHandleController");
    Method widthOf = HookEnv.firstMethod(handleOf.getReturnType(), "getStashedHandleWidth");
    HookEnv.hook(
        HookEnv.pinnedMethod(cl, "q97", "y", MotionEvent.class),
        chain -> {
          MotionEvent event = (MotionEvent) chain.getArg(0);
          int action = event.getActionMasked();
          if (action == MotionEvent.ACTION_DOWN) {
            nudge = NONE;
            int area = HookEnv.setting(GoogleSettings.AREA);
            if (area > 0) {
              Context ctx = null;
              int bar = 0;
              if (Boolean.TRUE.equals(taskbarPresent.invoke(null))
                  && context.invoke(null) instanceof Context taskbar) {
                ctx = taskbar;
                Object handle = handleOf.invoke(taskbar);
                if (handle != null) bar = (int) widthOf.invoke(handle);
              } else {
                Context app = HookEnv.application();
                if (app != null
                    && Settings.Secure.getInt(app.getContentResolver(), SECURE_HIDE_BAR, 0) == 1) {
                  ctx = app;
                }
              }
              if (ctx != null
                  && Settings.Secure.getInt(ctx.getContentResolver(), SECURE_CTS_NAVI, 1) == 1) {
                Rect screen =
                    ctx.getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
                if (bar <= 0) bar = systemGestureBarWidth(screen.width() > screen.height());
                if (bar > 0) {
                  nudge =
                      GoogleSettings.nudge(
                          event.getX(),
                          event.getY(),
                          screen.width(),
                          screen.height(),
                          bar,
                          ctx.getResources().getDisplayMetrics().density,
                          area);
                }
              }
            }
          }
          float[] by = nudge;
          if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) nudge = NONE;
          if (by[0] == 0 && by[1] == 0) return chain.proceed();
          MotionEvent moved = MotionEvent.obtain(event);
          moved.offsetLocation(by[0], by[1]);
          try {
            return chain.proceed(new Object[] {moved});
          } finally {
            moved.recycle();
          }
        });
    HookEnv.info("Gesture bar area ready");
  }

  private static int systemGestureBarWidth(boolean landscape) {
    Resources system = Resources.getSystem();
    String name = landscape ? "navigation_gesture_view_landscape_width" : "navigation_gesture_view_width";
    int id = system.getIdentifier(name, "dimen", "oplus");
    return id > 0 ? system.getDimensionPixelSize(id) : 0;
  }

  /**
   * ColorOS takes a long press only on the bar itself. Touches that start just around it are moved
   * onto it for the whole gesture, before the launcher decides what they are.
   */
  private static void installArea(ClassLoader cl) throws Exception {
    Method context = cl.loadClass("com.android.launcher3.taskbar.TaskbarUtils").getDeclaredMethod("getTaskbarActivityContext");
    Method handleOf = HookEnv.firstMethod(context.getReturnType(), "getStashedHandleController");
    Method widthOf = HookEnv.firstMethod(handleOf.getReturnType(), "getStashedHandleWidth");
    HookEnv.hook(
        HookEnv.pinnedMethod(cl, "q97", "y", MotionEvent.class),
        chain -> {
          MotionEvent event = (MotionEvent) chain.getArg(0);
          if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            nudge = NONE;
            int area = HookEnv.setting(GoogleSettings.AREA);
            if (area != 0 && HookEnv.on(GoogleSettings.CTS) && context.invoke(null) instanceof Context taskbar) {
              int bar = (int) widthOf.invoke(handleOf.invoke(taskbar));
              Rect screen = taskbar.getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
              nudge = GoogleSettings.nudge(event.getX(), event.getY(), screen.width(), screen.height(), bar,
                  taskbar.getResources().getDisplayMetrics().density, area);
            }
          }
          float[] by = nudge;
          if (by[0] == 0 && by[1] == 0) return chain.proceed();
          MotionEvent moved = MotionEvent.obtain(event);
          moved.offsetLocation(by[0], by[1]);
          try {
            return chain.proceed(new Object[] {moved});
          } finally {
            moved.recycle();
          }
        });
    HookEnv.info("Gesture bar area ready");
  }

  /**
   * Restores ColorOS 17's launcher corner-assistant availability signal on
   * {@code TouchInteractionService} (and its inner / Binder-proxy classes, which remain discoverable
   * through non-static fields even when R8 renames the proxy class).
   */
  private static void installCornerAssistantAvailability(Class<?> serviceClass) {
    try {
      Set<Class<?>> candidates = new LinkedHashSet<>();
      candidates.add(serviceClass);
      candidates.addAll(Arrays.asList(serviceClass.getDeclaredClasses()));
      for (Field f : serviceClass.getDeclaredFields()) {
        if (!Modifier.isStatic(f.getModifiers())) candidates.add(f.getType());
      }
      int hooked = 0;
      for (Class<?> candidate : candidates) {
        for (Method m : candidate.getDeclaredMethods()) {
          if (!m.getName().equals("onAssistantAvailable")
              || m.getReturnType() != void.class
              || Modifier.isStatic(m.getModifiers())
              || Modifier.isAbstract(m.getModifiers())
              || Modifier.isNative(m.getModifiers())) continue;
          Class<?>[] p = m.getParameterTypes();
          if (p.length != 2 || p[0] != boolean.class || p[1] != boolean.class) continue;
          m.setAccessible(true);
          HookEnv.hook(
              m,
              chain -> {
                if (!HookEnv.on(GoogleSettings.CORNER_ASSIST)) return chain.proceed();
                Object receiver = chain.getThisObject();
                if (receiver == null) return chain.proceed();
                Context ctx = availabilityContext;
                if (ctx == null) ctx = findContext(receiver, 0);
                if (ctx == null) ctx = HookEnv.application();
                if (ctx == null) return chain.proceed();
                availabilityContext =
                    ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
                boolean longPressAvailable = Boolean.TRUE.equals(chain.getArg(1));
                boolean cornerAvailable =
                    isCornerSettingEnabled(availabilityContext)
                        && HookEnv.hasAssistant(availabilityContext);
                observeCornerAvailability(availabilityContext, receiver, m, longPressAvailable);
                return chain.proceed(new Object[] {cornerAvailable, longPressAvailable});
              });
          hooked++;
        }
      }
      HookEnv.info("corner-assistant availability hooks: " + hooked);
    } catch (Throwable t) {
      HookEnv.error("corner-assistant availability hooks failed", t);
    }
  }

  private static synchronized void observeCornerAvailability(
      Context context, Object receiver, Method method, boolean longPressAvailable) {
    availabilityCallback =
        () -> {
          try {
            method.invoke(receiver, false, longPressAvailable);
          } catch (Throwable t) {
            HookEnv.error("refreshing launcher corner-assistant availability failed", t);
          }
        };
    if (availabilityObserver != null) return;
    ContentObserver observer =
        new ContentObserver(new Handler(Looper.getMainLooper())) {
          @Override
          public void onChange(boolean selfChange) {
            Runnable cb = availabilityCallback;
            if (cb != null) cb.run();
          }
        };
    try {
      context
          .getContentResolver()
          .registerContentObserver(
              Settings.Secure.getUriFor(SECURE_CORNER_ASSIST), false, observer);
      availabilityObserver = observer;
    } catch (Throwable t) {
      HookEnv.error("registering corner-assistant observer failed", t);
    }
  }

  private static boolean isCornerSettingEnabled(Context context) {
    try {
      return Settings.Secure.getInt(context.getContentResolver(), SECURE_CORNER_ASSIST, 1) == 1;
    } catch (Throwable ignored) {
      return true;
    }
  }


  private static Context findContext(Object source, int depth) {
    if (source == null || depth > 2) return null;
    if (source instanceof Context) return (Context) source;
    for (Class<?> c = source.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
      for (Field f : c.getDeclaredFields()) {
        try {
          f.setAccessible(true);
          Object v = f.get(source);
          if (v instanceof Context) return (Context) v;
          if ("this$0".equals(f.getName())) {
            Context nested = findContext(v, depth + 1);
            if (nested != null) return nested;
          }
        } catch (Throwable ignored) {
        }
      }
    }
    return null;
  }

  /** Debounced: open Circle to Search after the configured delay. */
  private static void trigger(String source) {
    long now = SystemClock.elapsedRealtime();
    if (now - lastTrigger < 500L) return;
    lastTrigger = now;
    SearchTrigger.schedule("launcher: " + source);
  }

  /** Finds (once) the detector field and its 800 ms int field, then writes the chosen hold time. */
  private static void setHold(Object consumer, int hold) {
    try {
      if (consumer == null) return;
      if (detectorField == null || holdField == null) {
        for (Field f : consumer.getClass().getDeclaredFields()) {
          String type = f.getType().getName();
          if (f.getType().isPrimitive() || type.startsWith("java.") || type.startsWith("android.")
              || Context.class.isAssignableFrom(f.getType()))
            continue;
          f.setAccessible(true);
          Object detector = f.get(consumer);
          if (detector == null) continue;
          for (Field inner : detector.getClass().getDeclaredFields()) {
            if (inner.getType() != int.class) continue;
            inner.setAccessible(true);
            if (inner.getInt(detector) == GoogleSettings.STOCK_HOLD_MS) {
              detectorField = f;
              holdField = inner;
              HookEnv.info("hold-time field " + detector.getClass().getName() + "." + inner.getName());
              break;
            }
          }
          if (holdField != null) break;
        }
        if (holdField == null) return;
      }
      Object detector = detectorField.get(consumer);
      if (detector != null) holdField.setInt(detector, hold);
    } catch (Throwable t) {
      HookEnv.error("setting hold time failed", t);
    }
  }
}
