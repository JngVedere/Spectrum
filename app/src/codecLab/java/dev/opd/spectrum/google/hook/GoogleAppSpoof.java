// SPDX-License-Identifier: GPL-3.0-only
// Adapted from ColorCTS ModuleMain.spoofDevice (MIT, see THIRD_PARTY_LICENSE_COLORCTS.txt).
package dev.opd.spectrum.google.hook;

import android.content.res.Resources;
import android.os.Build;
import dev.opd.spectrum.google.NetflixPresets;
import java.lang.reflect.*;
import java.util.*;
import org.lsposed.hiddenapibypass.HiddenApiBypass;

/**
 * Inside one app only: report another device. The Google app sees a Pixel, so it offers Circle to
 * Search; Netflix sees a OnePlus 12, so its server offers HDR. Widevine and other apps are untouched.
 */
final class GoogleAppSpoof {
  private GoogleAppSpoof() {}

  static void install(ClassLoader cl) {
    boolean tablet = Resources.getSystem().getConfiguration().smallestScreenWidthDp >= 600;
    String model = tablet ? "Pixel Tablet" : "Pixel 9 Pro";
    String device = tablet ? "tangorpro" : "caiman";
    install(cl, "Google", "google", model, device, device);
  }

  static void netflix(ClassLoader cl, NetflixPresets.Preset preset) {
    install(cl, preset.manufacturer(), preset.brand(), preset.model(), preset.device(), preset.product());
  }

  private static void install(
      ClassLoader cl, String manufacturer, String brand, String model, String device, String product) {

    // 1. android.os.Build fields. Android 17's Field.set() refuses static finals, so write the
    //    static slot directly: on ART a static field's base object is its Class, and
    //    java.lang.reflect.Field holds the slot offset in its `offset` field.
    try {
      HiddenApiBypass.addHiddenApiExemptions("");
      Field offset = null;
      for (Field f : HiddenApiBypass.getInstanceFields(Field.class))
        if (f.getName().equals("offset")) offset = f;
      if (offset == null) throw new NoSuchFieldException("Field.offset");
      offset.setAccessible(true);
      Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
      Object unsafe = null;
      for (Field f : unsafeClass.getDeclaredFields())
        if (f.getType() == unsafeClass && Modifier.isStatic(f.getModifiers())) {
          f.setAccessible(true);
          unsafe = f.get(null);
        }
      if (unsafe == null) throw new NoSuchFieldException("Unsafe instance");
      Method put = unsafeClass.getMethod("putObjectVolatile", Object.class, long.class, Object.class);
      Map<String, String> values = new LinkedHashMap<>();
      values.put("MANUFACTURER", manufacturer);
      values.put("BRAND", brand);
      values.put("MODEL", model);
      values.put("DEVICE", device);
      values.put("PRODUCT", product);
      for (Map.Entry<String, String> e : values.entrySet()) {
        Field f = Build.class.getDeclaredField(e.getKey());
        int slot = (Integer) offset.get(f);
        // A wrong slot would overwrite other memory.
        if (slot <= 0 || slot > 65536) throw new IllegalStateException("Build field offset " + slot);
        put.invoke(unsafe, Build.class, (long) slot, e.getValue());
      }
    } catch (Throwable t) {
      HookEnv.error("app identity (Build) failed", t);
    }

    // 2. Direct SystemProperties reads of ro.product.* in this process.
    try {
      Map<String, String> props = new HashMap<>();
      for (String part :
          new String[] {"", "system.", "vendor.", "product.", "odm.", "system_ext.", "bootimage."}) {
        props.put("ro.product." + part + "manufacturer", manufacturer);
        props.put("ro.product." + part + "brand", brand);
        props.put("ro.product." + part + "model", model);
        props.put("ro.product." + part + "device", device);
        props.put("ro.product." + part + "name", product);
      }
      props.put("ro.build.product", device);
      for (Method m : cl.loadClass("android.os.SystemProperties").getDeclaredMethods())
        if (m.getName().equals("get")
            && m.getParameterCount() > 0
            && m.getParameterTypes()[0] == String.class)
          HookEnv.hook(
              m,
              chain -> {
                String v = props.get(chain.getArg(0));
                return v != null ? v : chain.proceed();
              });
    } catch (Throwable t) {
      HookEnv.error("app identity (properties) failed", t);
    }
  }
}
