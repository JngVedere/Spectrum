// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.content.Context;
import android.os.Handler;
import dev.opd.spectrum.GameFrames;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;

/** OPD2515: offer extra ColorX profiles to Game Assistant, not a forced frame rate. */
final class GameFrameHooks {
  static final String COSA = "com.oplus.cosa";

  private GameFrameHooks() {}

  /** Chosen, but not one of ColorX's own games. */
  private static boolean app(String pkg) {
    return pkg != null && !GameFrames.PACKAGES.contains(pkg) && "1".equals(HookEnv.property(GameFrames.APP_KEY + pkg));
  }

  /** COSA has settings for four games and never starts the engine for others, although Game Assistant shows the switch. */
  static void installCosa(ClassLoader cl) throws Exception {
    Method config = cl.loadClass("com.oplus.feature.hypergraphic.HyperGraphicFeature").getDeclaredMethod("m", String.class); // loadGameConfig
    HookEnv.hook(config, chain -> {
      Object stock = chain.proceed();
      String pkg = (String) chain.getArg(0);
      return stock instanceof JSONObject known && known.length() > 0
          || !GameFrames.selected(pkg, HookEnv.property(GameFrames.KEY)) && !app(pkg) ? stock : new JSONObject(GameFrames.CONFIG);
    });
    HookEnv.info("Game interpolation ready");
  }

  static void install(ClassLoader cl) throws Exception {
    Class<?> game = cl.loadClass("com.android.server.app.features.GameColorx");
    Class<?> config = cl.loadClass("com.android.server.app.rus.GraphicEnhancementRusConfig");
    Method base = config.getDeclaredMethod("getBaseCapability", String.class, String.class);
    Method check = game.getDeclaredMethod("getGameListCapability", List.class);
    Field packages = game.getDeclaredField("mColorxWhiteList");
    packages.setAccessible(true);
    HookEnv.deoptimize(game.getDeclaredMethod("getGraphicCapability", String.class, String.class, JSONObject.class));
    HookEnv.hook(game.getDeclaredMethod("onBootCompleted", Context.class, Handler.class), chain -> {
      Object service = chain.getThisObject();
      // ColorOS populates this list at boot, then clears and refills it on each cloud update.
      if (packages.get(service) instanceof ArrayList<?> list && list.isEmpty()) {
        HookEnv.hook(base, call -> {
          int stock = (int) call.proceed();
          String pkg = (String) call.getArg(0);
          if (!GameFrames.PACKAGES.contains(pkg)) return app(pkg) ? GameFrames.appCapability((String) call.getArg(1), stock) : stock;
          return GameFrames.capability(pkg, (String) call.getArg(1), stock, HookEnv.property(GameFrames.KEY));
        });
        packages.set(service, new ArrayList<String>() {
          @Override public boolean contains(Object item) {
            if (super.contains(item)) return true;
            if (!(item instanceof String pkg) || !GameFrames.selected(pkg, HookEnv.property(GameFrames.KEY)) && !app(pkg)) return false;
            // Ask the original policy before loading ColorX, including its root, crash and cloud checks.
            try {
              Object result = check.invoke(service, List.of(pkg));
              if (result instanceof Map<?, ?> games && games.get(pkg) instanceof Map<?, ?> apis) {
                for (Object value : apis.values()) if (value instanceof Integer bits && (bits & GameFrames.OFRC_LIB) != 0) return true;
              }
            } catch (ReflectiveOperationException | RuntimeException failed) {
              HookEnv.error("ColorX capability check failed", failed);
            }
            return false;
          }
        });
      } else HookEnv.info("ColorX list already in use");
      return chain.proceed();
    });
    HookEnv.hook(game.getDeclaredMethod("getRusFile", String.class, String.class, long.class), chain ->
        GameFrames.engineFile((String) chain.getArg(0), (String) chain.getArg(1), (String) chain.proceed(), HookEnv.property(GameFrames.KEY)));
    // The stock answer is "<ColorX app>/base.apk!/lib/arm64-v8a". Without the copy, as after a ColorX update, the stock loader refuses the app.
    HookEnv.hook(game.getDeclaredMethod("getColorxLayerPath", String.class), chain -> {
      String stock = (String) chain.proceed();
      int apk = stock == null ? -1 : stock.indexOf("/base.apk!/");
      if (apk < 0 || !app((String) chain.getArg(0))) return stock;
      File copy = new File(stock.substring(0, apk), GameFrames.COPY);
      return new File(copy, GameFrames.LOADER).isFile() ? copy.getPath() : stock;
    });
    HookEnv.info("ColorX ready"); // Not at boot completion, when Vector drops lines.
  }
}
