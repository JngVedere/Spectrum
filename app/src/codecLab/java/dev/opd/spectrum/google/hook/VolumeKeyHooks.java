// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import static android.media.AudioManager.ADJUST_LOWER;
import static android.media.AudioManager.ADJUST_RAISE;
import static android.media.AudioManager.ADJUST_SAME;
import static android.media.AudioManager.FLAG_SHOW_UI;
import static android.media.AudioManager.MODE_NORMAL;
import static android.media.AudioManager.STREAM_MUSIC;

import android.os.Binder;
import dev.opd.spectrum.DeviceOptions;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Fine media volume steps and blocking Volume Up, without an accessibility service.
 * Hooks {@code AudioService.adjustStreamVolume} in {@code system_server} so hardware volume keys
 * targeting media work whether playback is active or paused, with screen on or off, without
 * disturbing calls, ringtones, alarms, remote cast sessions, or key chords.
 */
final class VolumeKeyHooks {
  private VolumeKeyHooks() {}

  private static final String STEPS = "persist.spectrum.volume.steps";
  private static final String BLOCK = "persist.spectrum.volume.block";
  private static final int FLAG_FROM_KEY = 1 << 12; // AudioManager.FLAG_FROM_KEY (0x1000)
  private static final int KEY_EVENT_MODE_UP = 2;
  private static final AtomicBoolean BLOCKED_UP = new AtomicBoolean();

  private static Method getMode;
  private static Method getVolume;
  private static Method getMax;
  private static Method getMin;
  private static Method setVolume;
  private static Field fixedVolume;

  static void install(ClassLoader cl) throws Exception {
    Class<?> audio = cl.loadClass("com.android.server.audio.AudioService");
    Method adjust = null;
    for (Method m : HookEnv.methods(audio, "adjustStreamVolume")) {
      Class<?>[] p = m.getParameterTypes();
      if (p.length >= 10 && p[0] == int.class && p[1] == int.class && p[2] == int.class) {
        adjust = m;
        break;
      }
    }
    if (adjust == null) throw new NoSuchMethodException("AudioService.adjustStreamVolume");
    getMode = audio.getMethod("getMode");
    getVolume = audio.getMethod("getStreamVolume", int.class);
    getMax = audio.getMethod("getStreamMaxVolume", int.class);
    getMin = audio.getMethod("getStreamMinVolume", int.class);
    setVolume =
        audio.getMethod(
            "setStreamVolumeWithAttribution",
            int.class,
            int.class,
            int.class,
            String.class,
            String.class);
    fixedVolume = HookEnv.field(audio, "mUseFixedVolume");
    for (Method m : HookEnv.methods(audio, "adjustSuggestedStreamVolume")) HookEnv.deoptimize(m);
    for (Method m : HookEnv.methods(audio, "adjustStreamVolumeWithAttributionInternal"))
      HookEnv.deoptimize(m);
    HookEnv.hook(adjust, VolumeKeyHooks::adjust);
    HookEnv.info("Volume keys ready");
  }

  private static Object adjust(io.github.libxposed.api.XposedInterface.Chain chain)
      throws Throwable {
    int stream = (int) chain.getArg(0);
    int direction = (int) chain.getArg(1);
    int flags = (int) chain.getArg(2);
    if (stream != STREAM_MUSIC || (flags & FLAG_FROM_KEY) == 0) return chain.proceed();
    if (direction == ADJUST_SAME) {
      return BLOCKED_UP.getAndSet(false) ? null : chain.proceed();
    }
    if (direction != ADJUST_RAISE && direction != ADJUST_LOWER) return chain.proceed();
    if (chain.getArgs().size() > 10 && (int) chain.getArg(10) == KEY_EVENT_MODE_UP)
      return chain.proceed();

    boolean block = "1".equals(HookEnv.property(BLOCK));
    int steps = parseSteps(HookEnv.property(STEPS));
    if (!block && steps <= 0) {
      BLOCKED_UP.set(false);
      return chain.proceed();
    }

    Object self = chain.getThisObject();
    if (self == null) return chain.proceed();
    boolean handled = false;
    long token = Binder.clearCallingIdentity();
    try {
      if ((int) getMode.invoke(self) == MODE_NORMAL
          && (fixedVolume == null || !fixedVolume.getBoolean(self))) {
        boolean up = direction == ADJUST_RAISE;
        if (up && block) {
          BLOCKED_UP.set(true);
          handled = true;
        } else {
          BLOCKED_UP.set(false);
          if (steps > 0) {
            int max = (int) getMax.invoke(self, STREAM_MUSIC);
            int min = (int) getMin.invoke(self, STREAM_MUSIC);
            if (steps <= max - min) {
              int current = (int) getVolume.invoke(self, STREAM_MUSIC);
              int next = DeviceOptions.volume(current, min, max, steps, up);
              setVolume.invoke(self, STREAM_MUSIC, next, flags & FLAG_SHOW_UI, "android", null);
              handled = true;
            }
          }
        }
      } else {
        BLOCKED_UP.set(false);
      }
    } catch (Throwable t) {
      HookEnv.error("volume key hook failed", t);
    } finally {
      Binder.restoreCallingIdentity(token);
    }
    return handled ? null : chain.proceed();
  }

  private static int parseSteps(String raw) {
    return switch (raw) {
      case "20", "50", "100", "160" -> Integer.parseInt(raw);
      default -> 0;
    };
  }
}
