// SPDX-License-Identifier: GPL-3.0-only
// Adapted from Ember 1.4.1 (GPL-3.0-only).
package dev.opd.spectrum.google.hook;

import android.os.Handler;
import android.os.HandlerThread;
import android.view.InputEvent;
import android.view.MotionEvent;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Objects;
import java.util.Set;

/**
 * system_server: gives the chosen apps what ColorOS gives its own Notes app, an earlier frame
 * start and, if switched on, a CPU and GPU boost while the pen touches. The apps aren't hooked.
 */
final class PenHooks {
  private PenHooks() {}

  /** ColorOS's "stylus in use" event and how long it lasts when the pen is never lifted. */
  private static final int STYLUS_EVENT = 157, STYLUS_MS = 10_000;

  /** The app in front, when it was chosen in Spectrum. */
  private static volatile String front;
  /** The app the pen touches now. The boost is a call to another process, so it never runs on the input thread. */
  private static volatile String wanted;
  private static Handler worker;
  private static Object client;
  private static Constructor<?> request;
  private static Method acquire, release;
  private static int held;
  private static boolean failed;

  static void install(ClassLoader cl) throws Exception {
    HandlerThread thread = new HandlerThread("SpectrumPen");
    thread.start();
    worker = new Handler(thread.getLooper());
    Class<?> modulator = cl.loadClass("com.oplus.vrr.OPlusVSyncModulator");
    Method offset = modulator.getDeclaredMethod("setVsyncConfig", int.class, float.class, float.class, String.class);
    offset.setAccessible(true);
    HookEnv.hook(
        modulator.getDeclaredMethod("setFrontPackageName", String.class),
        chain -> {
          Object result = chain.proceed();
          String app = (String) chain.getArg(0);
          boolean chosen = app != null && Set.of("1", "2").contains(HookEnv.property("persist.spectrum.pen." + app)); // 0: chosen, but switched off.
          boolean left = !Objects.equals(front, chosen ? app : null);
          front = chosen ? app : null;
          if (left) want(null);
          if (chosen) offset.invoke(chain.getThisObject(), 1, -2f, 2f, app);
          return result;
        });
    HookEnv.hook(
        cl.loadClass("com.android.server.wm.PointerEventDispatcher").getDeclaredMethod("onInputEvent", InputEvent.class),
        chain -> {
          if (front != null && chain.getArg(0) instanceof MotionEvent e) {
            int action = e.getActionMasked(), tool = e.getToolType(0);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) want(null);
            else if (action == MotionEvent.ACTION_DOWN
                && (tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER)
                && "1".equals(HookEnv.property("persist.spectrum.penboost"))) want(front);
          }
          return chain.proceed();
        });
    HookEnv.info("Pen ready");
  }

  private static void want(String app) {
    if (app == null && wanted == null) return;
    wanted = app;
    worker.post(PenHooks::boost);
  }

  /** Ends the running boost, then starts one if the pen still touches the app in front. */
  private static void boost() {
    String app = wanted;
    if (app != null && !app.equals(front)) app = null;
    if (failed || (held <= 0 && app == null)) return;
    try {
      if (client == null) {
        Class<?> uah = Class.forName("com.oplus.uah.UAHResClient");
        Class<?> event = Class.forName("com.oplus.uah.info.UAHEventRequest");
        request = event.getConstructor(int.class, String.class, int.class, ArrayList.class);
        acquire = uah.getMethod("acquireEvent", event);
        release = uah.getMethod("release", int.class);
        client = uah.getMethod("get", Class.class).invoke(null, PenHooks.class);
      }
      int old = held;
      held = 0;
      if (old > 0) release.invoke(client, old);
      if (app != null) held = (Integer) acquire.invoke(client, request.newInstance(STYLUS_EVENT, app, STYLUS_MS, null));
    } catch (Throwable t) {
      failed = client == null; // Not on this ColorOS; anything else may work at the next touch.
      HookEnv.error("Pen boost failed", t);
    }
  }
}
