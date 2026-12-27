// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.input.InputManager;
import android.media.AudioManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import dev.opd.spectrum.BackTap;
import dev.opd.spectrum.Knocks;

/**
 * system_server: two knocks on the back of the tablet run the chosen action. The
 * accelerometer is only read while an action is chosen and the screen is on. ColorOS has a tap sensor of
 * its own (top_tap_detect), but it is made for one tap of two phones and never felt both quick knocks.
 */
final class BackTapHooks {
  private BackTapHooks() {}

  private static Knocks knocks;
  /** When a finger last landed on the screen, on the sensor's clock. */
  private static volatile long touched;
  /** Readings arrive in bundles, so that the CPU isn't woken for each one. */
  private static final int BATCH_US = 100_000;
  private static Context context;
  private static SensorManager sensors;
  private static Sensor sensor;
  private static Handler worker;

  private static final SensorEventListener LISTENER =
      new SensorEventListener() {
        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

        @Override public void onSensorChanged(SensorEvent event) {
          if (!knocks.add(event.timestamp, event.values[0], event.values[1], event.values[2], touched)
              || context.getSystemService(KeyguardManager.class).isKeyguardLocked()) return;
          String action = HookEnv.property(BackTap.KEY);
          try {
            run(action);
            HookEnv.info("Back tap ran " + action);
          } catch (Throwable t) {
            HookEnv.error("back tap could not run " + action, t);
          }
        }
      };

  static void install(ClassLoader cl) throws Exception {
    HookEnv.hook(
        cl.loadClass("com.android.server.wm.PointerEventDispatcher").getDeclaredMethod("onInputEvent", InputEvent.class),
        chain -> {
          if (chain.getArg(0) instanceof MotionEvent e
              && (e.getActionMasked() == MotionEvent.ACTION_DOWN || e.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN))
            touched = SystemClock.elapsedRealtimeNanos();
          return chain.proceed();
        });
    new Handler(Looper.getMainLooper()).post(BackTapHooks::start); // Runs once the services are up.
  }

  private static void start() {
    try {
      context = HookEnv.systemContext();
      sensors = context.getSystemService(SensorManager.class);
      sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
      HandlerThread thread = new HandlerThread("SpectrumBackTap");
      thread.start();
      worker = new Handler(thread.getLooper());
      IntentFilter filter = new IntentFilter(BackTap.CHANGED); // From tools.sh; it only makes us read the choice again.
      filter.addAction(Intent.ACTION_SCREEN_ON);
      filter.addAction(Intent.ACTION_SCREEN_OFF);
      context.registerReceiver(
          new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent intent) { listen(); }
          },
          filter, null, worker, Context.RECEIVER_EXPORTED);
      worker.post(BackTapHooks::listen);
      HookEnv.info("Back tap ready");
    } catch (Throwable t) {
      HookEnv.error("back tap", t);
    }
  }

  /** On the worker: starts or stops the sensor, as the choice and the screen want it. */
  private static void listen() {
    sensors.unregisterListener(LISTENER);
    if (HookEnv.property(BackTap.KEY).isEmpty() || !context.getSystemService(PowerManager.class).isInteractive()) return;
    knocks = new Knocks();
    sensors.registerListener(LISTENER, sensor, Knocks.PERIOD_US, BATCH_US, worker);
  }

  private static void run(String action) throws Exception {
    switch (action) {
      case "" -> {}
      case BackTap.SHOT -> {
        InputManager input = context.getSystemService(InputManager.class);
        for (int way : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP})
          InputManager.class.getMethod("injectInputEvent", InputEvent.class, int.class).invoke(input, key(way, KeyEvent.KEYCODE_SYSRQ), 0);
      }
      case BackTap.MEDIA -> {
        AudioManager audio = context.getSystemService(AudioManager.class);
        for (int way : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP})
          audio.dispatchMediaKeyEvent(key(way, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
      }
      default -> {
        Intent app = AssistantHooks.launcher(action);
        if (app != null) AssistantHooks.open(app);
      }
    }
  }

  private static KeyEvent key(int way, int code) {
    long now = SystemClock.uptimeMillis();
    return new KeyEvent(now, now, way, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD);
  }
}
