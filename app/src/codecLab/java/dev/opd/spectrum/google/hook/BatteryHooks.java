// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.app.Application;
import android.view.View;
import dev.opd.spectrum.google.HookTargets;
import java.lang.reflect.Method;

/**
 * Shows the daily summary of ColorOS's AI battery assistant, which the global ROM has but leaves off. The app picks its sentence
 * from what it records on the device. Its detailed analysis needs a server the global ROM has no address for, so nothing opens it.
 * Only in the process of the pages: the one that watches the battery must not start the assistant's reports.
 */
final class BatteryHooks {
  private BatteryHooks() {}

  private static final String KEY = "persist.spectrum.battery.ai", FEATURE = "oplus.software.power.ai_agent";
  private static final String CARD = "com.oplus.powermanager.fuelgaue.basic.customized.AiBatteryAssistantPreference";

  static void install(ClassLoader cl) throws Exception {
    if (!(HookTargets.BATTERY + ":ui").equals(Application.getProcessName()) || !"1".equals(HookEnv.property(KEY))) return;
    Class<?> page = cl.loadClass("com.oplus.powermanager.fuelgaue.base.BasePreferenceFragment");
    Class<?> preference = cl.loadClass("androidx.preference.Preference");
    Method find = page.getMethod("findPreference", CharSequence.class), parent = preference.getMethod("getParent"),
        visible = preference.getMethod("setVisible", boolean.class), bind = HookEnv.methods(cl.loadClass(CARD), "onBindViewHolder").get(0);
    // The switch for the whole assistant, on the power saving page.
    for (Method m : HookEnv.methods(page, "onCreateAdapter"))
      HookEnv.hook(
          m,
          chain -> {
            Object assistant = find.invoke(chain.getThisObject(), "ai_battery_assistant_switch");
            if (assistant != null) visible.invoke(parent.invoke(assistant), false);
            return chain.proceed();
          });
    for (Method m : HookEnv.methods(page, "bindPreferences")) HookEnv.deoptimize(m);
    HookEnv.hook(
        bind,
        chain -> {
          Object result = chain.proceed();
          View card = (View) chain.getArg(0).getClass().getField("itemView").get(chain.getArg(0));
          card.setOnClickListener(null);
          card.setClickable(false);
          View arrow = card.findViewById(card.getResources().getIdentifier("ai_battery_arrow", "id", HookTargets.BATTERY));
          if (arrow != null) arrow.setVisibility(View.GONE);
          return result;
        });
    // Last, so that the card never shows without the changes above.
    HookEnv.hook(
        Class.forName("com.oplus.content.OplusFeatureConfigManager").getMethod("hasFeature", String.class),
        chain -> FEATURE.equals(chain.getArg(0)) || Boolean.TRUE.equals(chain.proceed()));
    HookEnv.info("AI battery ready");
  }
}
