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
    Class<?> pair = cl.loadClass("kotlin.Pair");
    var opened = pair.getConstructor(Object.class, Object.class).newInstance(0, 0); // As after opening OPPO's scanner.
    HookEnv.hook(
        cl.loadClass("com.heytap.quicksearchbox.common.helper.u2").getMethod("c", Activity.class, String.class),
        chain -> {
          try {
            ((Activity) chain.getArg(0)).startActivity(LENS);
            return opened;
          } catch (ActivityNotFoundException e) {
            return chain.proceed();
          }
        });
    HookEnv.hook(
        cl.loadClass("androidx.appcompat.widget.AppCompatImageView").getMethod("setImageResource", int.class),
        chain -> {
          ImageView view = (ImageView) chain.getThisObject();
          Drawable icon = icon(view.getContext(), (int) chain.getArg(0));
          if (icon == null) return chain.proceed();
          view.setImageDrawable(icon);
          return null;
        });
    HookEnv.info("Google Lens button ready");
  }

  static final String SIDEBAR = "com.coloros.smartsidebar";

  /** The photo app shows its own Lens button when this property names it and two checks don't say "China", as on global ROMs. */
  static void installPhotos(ClassLoader cl) throws Exception {
    // shortcut: "c", its argument order and "g9z" are from photo app 17.24.84, find "isSupportLensPresent=" again after an update.
    for (var page : cl.loadClass("com.oplus.gallery.photo_page.viewmodel.inputarguments.PhotoInputArgumentsViewModel$c").getDeclaredConstructors()) {
      Class<?>[] types = page.getParameterTypes();
      if (types.length < 30 || types[4] != boolean.class || types[5] != Boolean.class || types[7] != boolean.class) continue;
      HookEnv.hook(
          page,
          chain -> {
            Object[] args = chain.getArgs().toArray();
            if (!(boolean) args[4]) args[7] = true; // 4: over the lock screen, where the app never offers Lens.
            return chain.proceed(args);
          });
    }
    // Whether the buttons under a photo leave Lens out, as in China.
    HookEnv.hook(cl.loadClass("com.oplus.aiunit.vision.g9z").getDeclaredMethod("invoke"), chain -> false);
    // The app reads it through OPPO's wrapper, which may hold an inlined copy of Android's method.
    for (String reader : new String[] {"android.os.SystemProperties", "com.oplus.wrapper.os.SystemProperties"})
      for (Method get : HookEnv.methods(Class.forName(reader), "get"))
        HookEnv.hook(
            get,
            chain -> "ro.com.google.lens.oem_image_package".equals(chain.getArg(0)) ? GlobalHooks.PHOTOS : chain.proceed());
    HookEnv.info("Google Lens ready in photos");
  }

  /**
   * Smart sidebar 17: its global edition has a "화면 번역" tool with Google Lens. The part of the screenshot app that
   * runs it is missing from the China build, so the tool opens Circle to Search, which translates the screen too.
   */
  static void installSidebar(ClassLoader cl) throws Exception {
    String tools = "com.oplus.smartsidebar.panelview.edgepanel.data.entrybeans.";
    Class<?> lens = cl.loadClass(tools + "models.tools.GoogleLensTool"), list = cl.loadClass(tools + "ToolEntryHelper");
    var create = lens.getConstructor(Context.class);
    Method put = list.getDeclaredMethod("put", cl.loadClass(tools + "models.tools.AbsTool"));
    put.setAccessible(true);
    HookEnv.hook(
        list.getDeclaredMethod("loadTools"),
        chain -> {
          Object result = chain.proceed();
          put.invoke(chain.getThisObject(), create.newInstance(HookEnv.application()));
          return result;
        });
    // The China list of tools doesn't name it.
    Class<?> shown = cl.loadClass(tools + "proxies.ToolProxy");
    Method add = shown.getDeclaredMethod("lambda$preload$0", String.class);
    add.setAccessible(true);
    HookEnv.hook(
        shown.getMethod("preload"),
        chain -> {
          Object result = chain.proceed();
          add.invoke(chain.getThisObject(), "google_lens");
          return result;
        });
    HookEnv.hook(lens.getMethod("isToolAvailable"), chain -> !missing(HookEnv.application()));
    HookEnv.hook(
        lens.getMethod("handle"),
        chain -> {
          new Handler(Looper.getMainLooper()).postDelayed(SearchTrigger::invoke, 500); // At 300 the closing sidebar was still faintly in the picture.
          return null;
        });
    HookEnv.info("Sidebar screen translation ready");
  }

  static void installPanel(ClassLoader cl) throws Exception {
    Class<?> head = cl.loadClass("com.oplus.card.ui.header.AssistantScreenHeadView");
    HookEnv.hook(cl.loadClass("com.oplus.card.ui.header.AIChatConfigData").getMethod("isAIShow"), chain -> false);
    HookEnv.deoptimize(head.getDeclaredMethod("onFinishInflate")); // Reads it, maybe from an inlined copy.
    Method scan = head.getDeclaredMethod("getScanIcon"), busy = head.getMethod("a"); // Busy: cards are being edited.
    scan.setAccessible(true);
    Method profile = head.getDeclaredMethod("getHeadIcon"), settings = head.getDeclaredMethod("Z", head);
    profile.setAccessible(true);
    settings.setAccessible(true);
    HookEnv.hook(head.getDeclaredMethod("e0", head), chain -> settings.invoke(null, chain.getArg(0))); // Opened the profile page.
    HookEnv.hook(
        head.getDeclaredMethod("a0", head, cl.loadClass("com.oplus.assistantscreen.account.bean.LoginUserInfo")), // Shows the account's picture.
        chain -> null);
    Field dark = head.getDeclaredField("O"); // Dark icons, for a bright wallpaper.
    dark.setAccessible(true);
    HookEnv.hook(
        head.getDeclaredMethod("u0"), // Sets the icons again when the wallpaper's brightness changes.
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
        head.getDeclaredMethod("N", head), // A tap on the scan button.
        chain -> {
          View view = (View) chain.getArg(0);
          if ((boolean) busy.invoke(view)) return chain.proceed();
          try {
            view.getContext().startActivity(LENS);
            return null;
          } catch (ActivityNotFoundException e) {
            return chain.proceed();
          }
        });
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
    return LENS.resolveActivity(context.getPackageManager()) == null;
  }

  private static Drawable lens(Context context) throws Exception {
    Resources ours = context.createPackageContext("dev.opd.spectrum", 0).getResources();
    return ours.getDrawable(ours.getIdentifier("google_lens", "drawable", "dev.opd.spectrum"), null).mutate();
  }
}
