// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;
import dev.opd.spectrum.google.GoogleSettings;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Google app 17.84: Lens links from other apps work. OPPO's search app 11.67.4: the scan button of the search box opens Google Lens instead of OPPO's scanner. Panel 17.0.54: so does the one left of the home screen. As in the global ROM, its Breeno button goes and its profile button, whose page lists Chinese services, opens the panel's settings. Photo app 17.24.84 and the smart sidebar: Lens entries of the global ROM. */
final class LensHooks {
  private LensHooks() {}

  private static final Intent LENS = new Intent(Intent.ACTION_VIEW, Uri.parse("google://lens"))
      .setPackage(ContextualSearchHooks.GSA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

  /** The Google app opens Lens from its own button, but closes the link's page at once on this tablet. */
  static void installLinks() throws Exception {
    HookEnv.hook(
        Activity.class.getMethod("finish"),
        chain -> {
          Activity page = (Activity) chain.getThisObject();
          Uri link = page.getIntent().getData();
          if (page.getComponentName().getClassName().equals("com.google.android.apps.lens.MainActivity") // An alias.
              && !String.valueOf(link).contains("image_uri=")) // Links with a picture stay open until the user leaves.
            page.startActivity(new Intent().setClassName(page, "com.google.android.apps.search.lens.LensActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK)); // As its own button does.
          return chain.proceed();
        });
    HookEnv.info("Google Lens links ready");
  }

  static void install(ClassLoader cl) throws Exception {
    Class<?> pair;
    Method scan, setImage;
    try {
      pair = cl.loadClass("kotlin.Pair");
      scan = HookEnv.pinnedMethod(cl, "com.heytap.quicksearchbox.common.helper.u2", "c", Activity.class, String.class);
      setImage = cl.loadClass("androidx.appcompat.widget.AppCompatImageView").getMethod("setImageResource", int.class);
    } catch (ReflectiveOperationException otherBuild) {
      HookEnv.info("Google Lens button skipped");
      return;
    }
    if (!SearchHooks.Compatibility.lensTapReady(pair, scan, setImage)) {
      HookEnv.info("Google Lens button skipped");
      return;
    }
    var opened = pair.getConstructor(Object.class, Object.class).newInstance(0, 0); // As after opening OPPO's scanner.
    HookEnv.hook(
        scan,
        chain -> {
          return open((Activity) chain.getArg(0)) ? opened : chain.proceed();
        });
    HookEnv.hook(
        setImage,
        chain -> {
          ImageView view = (ImageView) chain.getThisObject();
          Drawable icon = icon(view.getContext(), (int) chain.getArg(0));
          if (icon == null) return chain.proceed();
          view.setImageDrawable(icon);
          return null;
        });
    // Read the live capability instead of changing OPPO's persistent isScanSupport cache.
    try {
      String qsb = "com.heytap.quicksearchbox.";
      Method scene = HookEnv.pinnedMethod(cl, qsb + "common.utils.e3", "c");
      Method supported = HookEnv.pinnedMethod(cl, qsb + "common.utils.e3", "i");
      Class<?> dialog = cl.loadClass(qsb + "common.manager.StatementDialogManager");
      Method accepted = dialog.getMethod("hasPermissionWithoutView"), consent = dialog.getMethod("getInstance");
      Class<?> settings = cl.loadClass(qsb + "common.manager.SearchSettingSpManager");
      Method instance = settings.getMethod("getInstance"), enabled = settings.getMethod("getBoolean", String.class, boolean.class);
      Class<?> source = cl.loadClass(qsb + "core.constant.EnterSource");
      Field sourceInstance = source.getField("INSTANCE");
      Method drawer = source.getMethod("isFromDrawer");
      Class<?> preference = cl.loadClass("androidx.preference.Preference");
      Method key = preference.getMethod("getKey"), setVisible = preference.getMethod("setVisible", boolean.class);
      if (SearchHooks.Compatibility.lensVisibilityReady(
          scene, supported, consent, accepted, instance, enabled, sourceInstance, drawer, key, setVisible)) {
        HookEnv.hook(supported, chain -> {
          if (missing(HookEnv.application())) return chain.proceed();
          return (boolean) accepted.invoke(consent.invoke(null)) && (boolean) scene.invoke(null)
              && (boolean) enabled.invoke(instance.invoke(null), "scanning", true);
        });
        HookEnv.hook(setVisible, chain -> {
          if (!(boolean) chain.getArg(0) && "scanning".equals(key.invoke(chain.getThisObject()))
              && !(boolean) drawer.invoke(sourceInstance.get(null)) && (boolean) scene.invoke(null)
              && !missing(HookEnv.application())) return chain.proceed(new Object[] {true});
          return chain.proceed();
        });
      } else {
        HookEnv.info("Google Lens visibility skipped");
      }
    } catch (ReflectiveOperationException otherBuild) {
      HookEnv.info("Google Lens visibility skipped");
    }
    HookEnv.info("Google Lens button ready");
  }

  static final String SIDEBAR = "com.coloros.smartsidebar";

  private static boolean globalLens() {
    return HookEnv.on(GoogleSettings.GLOBAL) && !missing(HookEnv.application());
  }

  /** The photo app shows its own Lens button when this property names it and two checks don't say "China", as on global ROMs. */
  static void installPhotos(ClassLoader cl) throws Exception {
    // shortcut: "c", its argument order and "g9z" are from photo app 17.24.84, find "isSupportLensPresent=" again after an update.
    for (var page : HookEnv.pinned(cl, "com.oplus.gallery.photo_page.viewmodel.inputarguments.PhotoInputArgumentsViewModel$c").getDeclaredConstructors()) {
      Class<?>[] types = page.getParameterTypes();
      if (types.length < 30 || types[4] != boolean.class || types[5] != Boolean.class || types[7] != boolean.class) continue;
      HookEnv.hook(
          page,
          chain -> {
            Object[] args = chain.getArgs().toArray();
            if (!(boolean) args[4] && globalLens()) args[7] = true; // 4: over the lock screen, where the app never offers Lens.
            return chain.proceed(args);
          });
    }
    // Whether the buttons under a photo leave Lens out, as in China.
    HookEnv.hook(HookEnv.pinned(cl, "com.oplus.aiunit.vision.g9z").getDeclaredMethod("invoke"), chain -> globalLens() ? false : chain.proceed());
    // The app reads it through OPPO's wrapper, which may hold an inlined copy of Android's method.
    for (String reader : new String[] {"android.os.SystemProperties", "com.oplus.wrapper.os.SystemProperties"})
      for (Method get : HookEnv.methods(Class.forName(reader), "get"))
        HookEnv.hook(
            get,
            chain -> "ro.com.google.lens.oem_image_package".equals(chain.getArg(0)) && globalLens() ? GlobalHooks.PHOTOS : chain.proceed());
    HookEnv.info("Google Lens ready in photos");
  }

  /**
   * Smart sidebar 17: its global edition has a "화면 번역" tool with Google Lens. The part of the screenshot app that
   * runs it is missing from the China build, so the tool opens Circle to Search, which translates the screen too.
   */
  static void installSidebar(ClassLoader cl) throws Exception {
    String tools = "com.oplus.smartsidebar.panelview.edgepanel.data.entrybeans.";
    Class<?> lens = cl.loadClass(tools + "models.tools.GoogleLensTool"), helper = cl.loadClass(tools + "ToolEntryHelper");
    Class<?> proxy = cl.loadClass(tools + "proxies.ToolProxy"), absTool = cl.loadClass(tools + "models.tools.AbsTool");
    LegacySidebar plan;
    try {
      plan = Compatibility.legacySidebar(lens, helper, proxy, absTool);
    } catch (ReflectiveOperationException unsupported) {
      HookEnv.info("Sidebar screen translation skipped: " + unsupported);
      return;
    }
    plan.put.setAccessible(true);
    plan.loadTools.setAccessible(true);
    plan.preloadAdd.setAccessible(true);
    HookEnv.hook(
        plan.loadTools,
        chain -> {
          Object result = chain.proceed();
          plan.put.invoke(chain.getThisObject(), plan.create.newInstance(HookEnv.application()));
          return result;
        });
    // The China list of tools doesn't name it.
    HookEnv.hook(
        plan.preload,
        chain -> {
          Object result = chain.proceed();
          plan.preloadAdd.invoke(chain.getThisObject(), "google_lens");
          return result;
        });
    HookEnv.hook(plan.available, chain -> HookEnv.on(GoogleSettings.CTS) && globalLens());
    HookEnv.hook(
        plan.handle,
        chain -> {
          new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (HookEnv.on(GoogleSettings.CTS) && globalLens()) SearchTrigger.invoke();
          }, 500); // At 300 the closing sidebar was still faintly in the picture.
          return null;
        });
    HookEnv.info("Sidebar screen translation ready");
  }

  static final class Compatibility {
    private Compatibility() {}

    static LegacySidebar legacySidebar(Class<?> lens, Class<?> helper, Class<?> proxy, Class<?> absTool)
        throws ReflectiveOperationException {
      LegacySidebar plan = new LegacySidebar();
      plan.create = lens.getConstructor(Context.class);
      plan.put = helper.getDeclaredMethod("put", absTool);
      plan.loadTools = helper.getDeclaredMethod("loadTools");
      plan.preload = proxy.getMethod("preload");
      plan.preloadAdd = proxy.getDeclaredMethod("lambda$preload$0", String.class);
      plan.available = lens.getMethod("isToolAvailable");
      plan.handle = lens.getMethod("handle");
      if (plan.put.getReturnType() != void.class || plan.loadTools.getReturnType() != void.class
          || plan.preload.getReturnType() != void.class || plan.preloadAdd.getReturnType() != void.class
          || plan.available.getReturnType() != boolean.class || plan.handle.getReturnType() != void.class)
        throw new NoSuchMethodException("Sidebar .201 return type shape");
      return plan;
    }
  }

  static final class LegacySidebar {
    Constructor<?> create;
    Method put, loadTools, preload, preloadAdd, available, handle;
  }

  static void installPanel(ClassLoader cl) throws Exception {
    if (!dev.opd.spectrum.Firmware.china()) return;
    String owner = "com.oplus.card.ui.header.AssistantScreenHeadView";
    Class<?> head = HookEnv.pinned(cl, owner);
    Method ai = cl.loadClass("com.oplus.card.ui.header.AIChatConfigData").getMethod("isAIShow");
    Method inflate = head.getDeclaredMethod("onFinishInflate");
    Method scan = HookEnv.pinnedMethod(cl, owner, "getScanIcon"), busy = HookEnv.pinnedMethod(cl, owner, "a");
    Method profile = HookEnv.pinnedMethod(cl, owner, "getHeadIcon"), settings = HookEnv.pinnedMethod(cl, owner, "Z", head);
    Method profileTap = HookEnv.pinnedMethod(cl, owner, "e0", head);
    Method avatar = HookEnv.pinnedMethod(cl, owner, "a0", head, cl.loadClass("com.oplus.assistantscreen.account.bean.LoginUserInfo"));
    Method refresh = HookEnv.pinnedMethod(cl, owner, "u0"), scanTap = HookEnv.pinnedMethod(cl, owner, "N", head);
    Method wire = HookEnv.pinnedMethod(cl, owner, "l0"), scanner = HookEnv.pinnedMethod(cl, "fx.x", "b", Context.class);
    Field dark = HookEnv.pinnedField(cl, owner, "O");
    Class<?> pair = cl.loadClass("kotlin.Pair");
    if (busy.getReturnType() != boolean.class || dark.getType() != boolean.class || scanner.getReturnType() != pair
        || !ImageView.class.isAssignableFrom(scan.getReturnType()) || !ImageView.class.isAssignableFrom(profile.getReturnType())) {
      throw new NoSuchMethodException("Panel header shape");
    }
    Object available = pair.getConstructor(Object.class, Object.class).newInstance(true, "");
    HookEnv.hook(ai, chain -> false);
    HookEnv.deoptimize(inflate); // Reads it, maybe from an inlined copy.
    scan.setAccessible(true);
    profile.setAccessible(true);
    settings.setAccessible(true);
    HookEnv.hook(profileTap, chain -> settings.invoke(null, chain.getArg(0))); // Opened the profile page.
    HookEnv.hook(
        avatar, // Shows the account's picture.
        chain -> null);
    dark.setAccessible(true);
    HookEnv.hook(
        refresh, // Sets the icons again when the wallpaper's brightness changes.
        chain -> {
          Object result = chain.proceed();
          boolean black = dark.getBoolean(chain.getThisObject());
          showSettings((ImageView) profile.invoke(chain.getThisObject()), black);
          ImageView view = (ImageView) scan.invoke(chain.getThisObject());
          if (missing(view.getContext())) return result;
          Drawable icon = lens(view.getContext());
          if (black) icon.setTint(Color.BLACK);
          icon.setAlpha(138); // As see-through as the image it replaces.
          view.setImageDrawable(new InsetDrawable(icon, 0.1f)); // And as small.
          return result;
        });
    HookEnv.hook(
        scanTap, // A tap on the scan button.
        chain -> {
          View view = (View) chain.getArg(0);
          if ((boolean) busy.invoke(view)) return chain.proceed();
          return open(view.getContext()) ? null : chain.proceed();
        });
    // The header checks for the enabled OPPO scanner before wiring the button. Keep scanSwitch and edit mode.
    HookEnv.hook(scanner, chain ->
        missing((Context) chain.getArg(0)) ? chain.proceed() : available);
    HookEnv.deoptimize(wire);
    HookEnv.info("Panel Google Lens button ready");
  }

  /** The panel's own gear, sized as its global version does. */
  private static void showSettings(ImageView view, boolean black) {
    Resources panel = view.getResources();
    Drawable gear = view.getContext().getDrawable(panel.getIdentifier("icon_setting", "drawable", PanelWidgetHooks.PANEL)).mutate();
    if (black) gear.setTint(Color.BLACK);
    int inset = panel.getDimensionPixelOffset(panel.getIdentifier("DP7", "dimen", PanelWidgetHooks.PANEL));
    view.setPadding(inset, inset, inset, inset);
    view.setImageDrawable(gear);
    view.setContentDescription(panel.getText(panel.getIdentifier("settings", "string", PanelWidgetHooks.PANEL)));
  }

  /** Null for other images, and without Lens, so the button keeps its own icon. */
  private static Drawable icon(Context context, int id) throws Exception {
    if (id >>> 24 != 0x7f) return null;
    String name = context.getResources().getResourceEntryName(id);
    boolean faint = name.equals("icon_scan_single");
    if (!faint && !name.equals("search_bar_scan_icon_white") || missing(context)) return null;
    Drawable icon = lens(context);
    if (faint) icon.setAlpha(138); // As see-through as the image it replaces.
    return icon;
  }

  private static boolean missing(Context context) {
    return !HookEnv.canOpen(context, LENS);
  }

  private static boolean open(Context context) {
    if (missing(context)) return false;
    try {
      context.startActivity(new Intent(LENS));
      return true;
    } catch (ActivityNotFoundException | SecurityException unavailable) {
      return false;
    }
  }

  private static Drawable lens(Context context) throws Exception {
    Resources ours = context.createPackageContext("dev.opd.spectrum", 0).getResources();
    return ours.getDrawable(ours.getIdentifier("google_lens", "drawable", "dev.opd.spectrum"), null).mutate();
  }
}
