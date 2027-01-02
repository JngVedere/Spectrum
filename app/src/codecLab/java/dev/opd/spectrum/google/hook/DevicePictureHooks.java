// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import static dev.opd.spectrum.Lang.tr;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.app.Instrumentation;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;
import android.util.Pair;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import dev.opd.spectrum.google.DevicePictures;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Lets the user pick one of the device app's own pictures for each device: from the menu on a held card in the
 * device app, and from a row on the Bluetooth device's settings page. The device app keeps the choices; the
 * settings page asks it through the provider the assistant panel already uses. The icon in the Bluetooth list is
 * a separate choice, made on a second row there and kept by the Bluetooth settings app itself; the device app gets a
 * copy for the lists where a device is chosen for a card.
 */
final class DevicePictureHooks {
  private DevicePictureHooks() {}

  static final String DEVICES = "com.heytap.mydevices";
  static final String WIRELESS = "com.oplus.wirelesssettings";
  static final String SWITCH = "persist.spectrum.earbuds";
  private static final String PROVIDER = "com.oplus.mydevices.quickapp.provider.DeviceQuickAppCardWidgetProvider";
  private static final String WINDOW = "com.oplus.mydevices.bluetooth.BlueToothCardView";
  private static final String HOME_CARD = "com.oplus.mydevices.deviceui.devicecard.view.homecard.HomeCardView";
  private static final Uri CARDS = Uri.parse("content://com.oplus.mydevices.authority.quickappcards");
  private static final Uri SHARED = Uri.parse("content://com.oplus.mydevices.fileprovider/deviceIcon"); // The same folder.
  private static final String CALL = "dev.opd.spectrum.picture";
  private static final String ROW = "spectrum_picture";
  private static final String ICON_ROW = "spectrum_icon";
  private static final String ICON = ".icon"; // Ends the name of the file with a device's icon.
  private static final int MENU = 0x53500001; // The app's own menu entries are 1, 2 and 4.

  // ---- Choices, one file per device holding the picture's or the icon's name (device app only) ----

  private static volatile Context app;
  private static Map<String, String> choices = new HashMap<>();
  private static long read = -1;

  private static File folder() {
    return new File(app.getFilesDir(), "spectrum_pictures");
  }

  /** The chosen picture, or null. The app runs as two processes, so the folder's time tells when to read again. */
  private static String choice(String id) {
    return choice(id, "");
  }

  private static synchronized String choice(String id, String kind) {
    if (app == null || id == null || id.isEmpty()) return null;
    long time = folder().lastModified();
    if (time != read) {
      Map<String, String> fresh = new HashMap<>();
      File[] files = folder().listFiles();
      if (files != null)
        for (File file : files)
          try {
            String picture = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            if (DevicePictures.ALL.containsKey(picture) || DevicePictures.ICONS.containsKey(picture)) fresh.put(file.getName(), picture);
          } catch (IOException gone) {
            // Removed meanwhile; the folder's time changes with it.
          }
      choices = fresh;
      read = time;
    }
    return choices.get(DevicePictures.fileName(id) + kind);
  }

  /** Saves a picture, or with "" goes back to the app's own. */
  private static void choose(String id, String kind, String picture) throws IOException {
    String before = choice(id, kind);
    if (picture.equals(before == null ? "" : before)) return;
    File file = new File(folder(), DevicePictures.fileName(id) + kind);
    if ((kind.isEmpty() ? DevicePictures.ALL : DevicePictures.ICONS).containsKey(picture)) replace(file, out -> out.write(picture.getBytes(StandardCharsets.UTF_8)));
    else Files.deleteIfExists(file.toPath());
  }

  private interface Writer {
    void write(OutputStream out) throws IOException;
  }

  private static void replace(File file, Writer writer) throws IOException {
    Files.createDirectories(file.getParentFile().toPath());
    File part = File.createTempFile("spectrum", null, app.getCacheDir());
    try (OutputStream out = new FileOutputStream(part)) {
      writer.write(out);
    }
    Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
  }

  /** The app shows pictures by address, from files in this folder; puts the chosen one there and names it. */
  private static String address(String picture) throws IOException {
    String name = DevicePictures.file(picture);
    File file = new File(app.getCacheDir(), "device_image/" + name);
    if (file.length() == 0) {
      Bitmap bitmap = bitmap(picture);
      if (bitmap == null) return null;
      replace(file, out -> bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, out));
    }
    return CARDS.buildUpon().appendPath(name).build().toString();
  }

  private static Bitmap bitmap(String picture) {
    Resources res = app.getResources();
    BitmapFactory.Options whole = new BitmapFactory.Options();
    whole.inScaled = false;
    return BitmapFactory.decodeResource(res, res.getIdentifier(picture, "drawable", DEVICES), whole);
  }

  // ---- Device app ----

  private interface Step {
    void run() throws Exception;
  }

  private static void optional(String label, Step step) {
    try {
      step.run();
    } catch (Exception | LinkageError e) {
      HookEnv.error(label + " hooks unavailable", e);
    }
  }

  static void installDevices(ClassLoader cl) throws Exception {
    HookEnv.hook(
        Instrumentation.class.getDeclaredMethod("callApplicationOnCreate", Application.class),
        chain -> {
          Application application = (Application) chain.getArg(0);
          app = application;
          application.registerActivityLifecycleCallbacks(new Refresh());
          return chain.proceed();
        });

    // The cards on the app's page. Not the getters of DeviceInfo below them: the app saves what those return.
    String entities = "com.oplus.mydevices.domain.entities.";
    Class<?> data = cl.loadClass(entities + "cards.QuickCardDeviceData");
    Method dataId = data.getMethod("getId");
    for (String getter : new String[] {"getOriginalIconUri", "getIcon"})
      HookEnv.hook(
          data.getMethod(getter),
          chain -> {
            String picture = choice((String) dataId.invoke(chain.getThisObject()));
            String address = picture == null ? null : address(picture);
            return address == null ? chain.proceed() : address;
          });

    optional("device window", () -> installWindow(cl));
    optional("device card menu", () -> installHomeCard(cl, entities));

    // Answers the assistant panel's cards, and here also the settings page.
    HookEnv.hook(
        cl.loadClass(PROVIDER).getMethod("call", String.class, String.class, Bundle.class),
        chain -> {
          if (!CALL.equals(chain.getArg(0))) {
            Bundle cards = (Bundle) chain.proceed();
            String list = cards == null ? null : cards.getString("deviceList");
            if (list == null) return cards;
            JSONArray devices = new JSONArray(list);
            draw(devices, "id", "icon", CARDS);
            cards.putString("deviceList", devices.toString());
            return cards;
          }
          // Only the system may ask this, not every app that may read the cards.
          if (Binder.getCallingUid() != Process.SYSTEM_UID) return null;
          String id = (String) chain.getArg(1);
          Bundle change = (Bundle) chain.getArg(2), answer = new Bundle();
          if (change != null) {
            long caller = Binder.clearCallingIdentity();
            try {
              for (String kind : new String[] {"", ICON})
                if (change.containsKey(CALL + kind)) choose(id, kind, change.getString(CALL + kind, ""));
            } finally {
              Binder.restoreCallingIdentity(caller);
            }
          }
          answer.putString(CALL, choice(id));
          return answer;
        });

    // The control center asks for its list, then once for the picture of each address, which it keeps in memory. So an
    // address must always mean the same picture: the asked address decides, not the choice at that moment.
    Class<?> center = cl.loadClass("com.heytap.mydevices.core.controlcenter.ControlCenterManager");
    HookEnv.hook(
        center.getMethod("pullDeviceSpaceInfo", Bundle.class),
        chain -> {
          Bundle answer = (Bundle) chain.proceed();
          JSONObject response = new JSONObject(answer.getString("ipcResponse"));
          JSONObject space = response.optJSONObject("data");
          JSONArray devices = space == null ? null : space.optJSONArray("panelDevices");
          if (devices == null) return answer;
          // The app's own pictures get a marked address too: under the plain one an older picture may be remembered.
          for (int i = 0; i < devices.length(); i++) {
            JSONObject one = devices.getJSONObject(i);
            String icon = one.optString("iconUri");
            if (icon.startsWith("content://")) one.put("iconUri", Uri.parse(icon).buildUpon().appendQueryParameter("spectrum", "1").build().toString());
          }
          draw(devices, "deviceId", "iconUri", SHARED);
          answer.putString("ipcResponse", response.toString());
          return answer;
        });
    ThreadLocal<String> asked = new ThreadLocal<>();
    HookEnv.hook(
        center.getMethod("pullDeviceIcon", Bundle.class),
        chain -> {
          asked.set(DevicePictures.fromFile(Uri.parse(((Bundle) chain.getArg(0)).getString("iconUri", "")).getLastPathSegment()));
          try {
            return chain.proceed();
          } finally {
            asked.remove();
          }
        });
    for (Method draw : cl.loadClass("com.heytap.mydevices.core.converter.product.DeviceIconConverter").getDeclaredMethods())
      if (draw.getName().equals("getDeviceBitmapIcon"))
        HookEnv.hook(
            draw,
            chain -> {
              Bitmap whole = asked.get() == null ? null : bitmap(asked.get());
              if (whole == null) return chain.proceed();
              float scale = (float) (int) chain.getArg(1) / Math.max(whole.getWidth(), whole.getHeight());
              if (scale <= 0 || scale >= 1) return whole;
              return Bitmap.createScaledBitmap(
                  whole, Math.max(1, Math.round(whole.getWidth() * scale)), Math.max(1, Math.round(whole.getHeight() * scale)), true);
            });

    optional("device list icons", () -> installListIcons(cl));
    HookEnv.info("device pictures ready");
  }

  private static void installWindow(ClassLoader cl) throws Exception {
    // The device window has its pictures built in; c (address), g (picture) and k (draw) are resolved via names.txt.
    Class<?> window = HookEnv.pinned(cl, WINDOW);
    Field mac = HookEnv.pinnedField(cl, WINDOW, "c"), view = HookEnv.pinnedField(cl, WINDOW, "g");
    Method draw = HookEnv.pinnedMethod(cl, WINDOW, "k");
    Method setAddress = window.getDeclaredMethod("setBluetoothAddress", String.class);
    if (!Targets.windowReady(window, mac, view, draw, setAddress)) {
      HookEnv.info("device window hooks skipped");
      return;
    }
    for (Method hook : new Method[] {draw, setAddress})
      HookEnv.hook(
          hook,
          chain -> {
            Object result = chain.proceed();
            String address = (String) mac.get(chain.getThisObject());
            ImageView image = (ImageView) view.get(chain.getThisObject());
            String picture = address == null || address.isEmpty() || image == null ? null : choice(DevicePictures.id(address));
            Drawable icon = picture == null ? null : drawable(app, picture);
            if (icon != null) image.setImageDrawable(icon);
            return result;
          });
  }

  private static void installHomeCard(ClassLoader cl, String entities) throws Exception {
    // Holding a card: one more entry on top. The device id field (s on the verified CN build) is resolved via names.txt.
    Class<?> card = HookEnv.pinned(cl, HOME_CARD);
    Class<?> item = cl.loadClass(entities + "cards.CardMenuItem");
    Constructor<?> entry = item.getConstructor(int.class, String.class, Drawable.class, boolean.class);
    Method type = item.getMethod("getType");
    Field device = HookEnv.pinnedField(cl, HOME_CARD, "s");
    Method menu = card.getDeclaredMethod("getCardMenuItemList");
    List<Method> clicks = Targets.cardClicks(card);
    if (!Targets.homeCardReady(card, device, menu, clicks)) {
      HookEnv.info("device card menu hooks skipped");
      return;
    }
    HookEnv.hook(
        menu,
        chain -> {
          List<Object> items = new ArrayList<>((List<?>) chain.proceed());
          Context context = ((View) chain.getThisObject()).getContext();
          String id = (String) device.get(chain.getThisObject());
          if (id != null && !id.isEmpty() && activity(context) != null)
            items.add(0, entry.newInstance(MENU, tr("기기 이미지 변경"), pen(context), false));
          return items;
        });
    for (Method click : clicks)
      HookEnv.hook(
          click,
          chain -> {
            if ((int) type.invoke(((List<?>) chain.getArg(1)).get((int) chain.getArg(5))) != MENU) return chain.proceed();
            ((PopupWindow) chain.getArg(2)).dismiss();
            Activity activity = activity(((View) chain.getArg(0)).getContext());
            String id = (String) device.get(chain.getArg(0));
            if (activity == null || id == null || id.isEmpty()) return null;
            pickPicture(
                activity,
                choice(id),
                picture -> {
                  try {
                    choose(id, "", picture);
                  } catch (IOException e) {
                    HookEnv.error("device picture not saved", e);
                  }
                  activity.recreate();
                });
            return null;
          });
  }

  private static void installListIcons(ClassLoader cl) throws Exception {
    // The lists where a device is chosen for a card or for the page.
    // aa.hF.d gives a device's icon number.
    Class<?> listed = cl.loadClass("com.oplus.mydevices.domain.ports.device.IDevice");
    Method listedId = listed.getMethod("getMyDeviceId");
    Method iconOf = HookEnv.pinnedMethod(cl, "aa.hF", "d", listed);
    if (!Targets.listIconReady(iconOf, listed)) {
      HookEnv.info("device list icons skipped");
      return;
    }
    HookEnv.hook(
        iconOf,
        chain -> {
          String icon = DevicePictures.deviceIcon(choice((String) listedId.invoke(chain.getArg(0)), ICON));
          int number = icon == null ? 0 : app.getResources().getIdentifier(icon, "drawable", DEVICES);
          return number == 0 ? chain.proceed() : number;
        });
  }

  /**
   * Validates resolved My Devices targets before hooking. Nested separately so JVM unit tests can
   * exercise it without loading {@code XposedInterface}.
   */
  static final class Targets {
    private Targets() {}

    static boolean windowReady(Class<?> window, Field mac, Field image, Method draw, Method setAddress) {
      return window != null
          && instanceField(window, mac, String.class, true)
          && instanceField(window, image, ImageView.class, false)
          && instanceMethod(window, draw, void.class)
          && instanceMethod(window, setAddress, void.class, String.class);
    }

    static boolean homeCardReady(Class<?> card, Field deviceId, Method menu, List<Method> clicks) {
      if (card == null
          || !instanceField(card, deviceId, String.class, true)
          || !instanceMethod(card, menu, List.class)
          || clicks == null
          || clicks.isEmpty()) return false;
      for (Method click : clicks) if (!isCardClick(card, click)) return false;
      return true;
    }

    static List<Method> cardClicks(Class<?> card) {
      List<Method> found = new ArrayList<>();
      if (card == null) return found;
      for (Method m : card.getDeclaredMethods()) if (isCardClick(card, m)) found.add(m);
      return found;
    }

    static boolean listIconReady(Method iconOf, Class<?> listed) {
      return iconOf != null
          && listed != null
          && !Modifier.isAbstract(iconOf.getModifiers())
          && iconOf.getReturnType() == int.class
          && Arrays.equals(iconOf.getParameterTypes(), new Class<?>[] {listed});
    }

    private static boolean isCardClick(Class<?> card, Method method) {
      if (method == null || !Modifier.isStatic(method.getModifiers()) || Modifier.isAbstract(method.getModifiers()))
        return false;
      Class<?>[] params = method.getParameterTypes();
      return params.length >= 6
          && params[0] == card
          && List.class.isAssignableFrom(params[1])
          && PopupWindow.class.isAssignableFrom(params[2])
          && params[3] == AdapterView.class
          && params[5] == int.class;
    }

    private static boolean instanceField(Class<?> owner, Field field, Class<?> type, boolean exact) {
      return field != null
          && !Modifier.isStatic(field.getModifiers())
          && field.getDeclaringClass().isAssignableFrom(owner)
          && (exact ? field.getType() == type : type.isAssignableFrom(field.getType()));
    }

    private static boolean instanceMethod(Class<?> owner, Method method, Class<?> returnType, Class<?>... params) {
      return method != null
          && !Modifier.isStatic(method.getModifiers())
          && !Modifier.isAbstract(method.getModifiers())
          && method.getDeclaringClass().isAssignableFrom(owner)
          && returnType.isAssignableFrom(method.getReturnType())
          && Arrays.equals(method.getParameterTypes(), params);
    }
  }

  /** Puts the chosen pictures in a prepared answer; the app makes those long before it is asked. */
  private static void draw(JSONArray devices, String id, String icon, Uri folder) throws Exception {
    for (int i = 0; i < devices.length(); i++) {
      JSONObject device = devices.getJSONObject(i);
      String picture = choice(device.optString(id));
      String address = picture == null ? null : address(picture);
      if (address != null) device.put(icon, folder.buildUpon().appendPath(Uri.parse(address).getLastPathSegment()).build().toString());
    }
  }

  /** Draws a page again when a picture was changed while it was in the background. */
  private static final class Refresh implements Application.ActivityLifecycleCallbacks {
    private final Map<Activity, Long> drawn = new WeakHashMap<>();

    @Override
    public void onActivityCreated(Activity activity, Bundle state) {
      drawn.put(activity, folder().lastModified());
    }

    @Override
    public void onActivityResumed(Activity activity) {
      long now = folder().lastModified();
      Long before = drawn.put(activity, now);
      if (before != null && before != now) activity.recreate();
    }

    @Override public void onActivityStarted(Activity activity) {}
    @Override public void onActivityPaused(Activity activity) {}
    @Override public void onActivityStopped(Activity activity) {}
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
    @Override public void onActivityDestroyed(Activity activity) {}
  }

  // ---- Settings page ----

  static void installSettings(ClassLoader cl) throws Exception {
    String details = "com.oplus.wirelesssettings.bluetooth.B";
    Class<?> page = HookEnv.pinned(cl, details);
    Class<?> preference = cl.loadClass("androidx.preference.Preference");
    Class<?> row = cl.loadClass("com.coui.appcompat.preference.COUIJumpPreference");
    Method find = page.getMethod("findPreference", CharSequence.class);
    Method add = cl.loadClass("androidx.preference.PreferenceGroup").getMethod("addPreference", preference);
    Method key = preference.getMethod("getKey"), value = row.getMethod("setAssignment", CharSequence.class);
    Method context = preference.getMethod("getContext");
    Field device = HookEnv.pinnedField(cl, details, "a0");
    Class<?> cached = cl.loadClass("com.android.settingslib.bluetooth.CachedBluetoothDevice");
    Method address = cached.getMethod("getAddress"), changed = cached.getDeclaredMethod("dispatchAttributesChanged");
    changed.setAccessible(true);
    Field shown = HookEnv.pinnedField(cl, details, "e"); // The same device as the list knows it.
    // Every list in this app takes its icons from here: the Bluetooth page and the quick settings panel.
    HookEnv.hook(
        cl.loadClass("com.android.settingslib.bluetooth.BluetoothUtils")
            .getMethod("getBtClassDrawableWithDescription", Context.class, cached, boolean.class),
        chain -> {
          Context ui = (Context) chain.getArg(0);
          if (ui == null || chain.getArg(1) == null || !"1".equals(HookEnv.property(SWITCH))) return chain.proceed();
          String name = icons(ui).getString((String) address.invoke(chain.getArg(1)), "");
          Drawable icon = name.isEmpty() ? null : icon(ui, name, (boolean) chain.getArg(2));
          return icon == null ? chain.proceed() : new Pair<>(icon, DevicePictures.label(name));
        });
    HookEnv.hook(
        page.getDeclaredMethod("onCreate", Bundle.class),
        chain -> {
          Object result = chain.proceed();
          BluetoothDevice bluetooth = (BluetoothDevice) device.get(chain.getThisObject());
          Object name = find.invoke(chain.getThisObject(), "rename_device");
          Object group = find.invoke(chain.getThisObject(), "category_device_control");
          if (bluetooth == null || name == null || group == null || !"1".equals(HookEnv.property(SWITCH))) return result;
          Context ui = (Context) context.invoke(name);
          Bundle answer = ask(ui, bluetooth, null);
          String[][] rows = {
            {ICON_ROW, tr("기기 아이콘"), icons(ui).getString(bluetooth.getAddress(), "")},
            {ROW, tr("기기 이미지"), answer == null ? null : answer.getString(CALL, "")},
          };
          for (String[] one : rows) {
            if (one[2] == null) continue;
            Object image = row.getConstructor(Context.class).newInstance(ui);
            preference.getMethod("setKey", String.class).invoke(image, one[0]);
            preference.getMethod("setPersistent", boolean.class).invoke(image, false);
            preference.getMethod("setTitle", CharSequence.class).invoke(image, one[1]);
            // Both get the place after the name, where the unpair button is too: rows in the same place go by title.
            preference.getMethod("setOrder", int.class).invoke(image, (int) preference.getMethod("getOrder").invoke(name) + 1);
            value.invoke(image, DevicePictures.label(one[2]));
            add.invoke(group, image);
          }
          return result;
        });
    HookEnv.hook(
        page.getDeclaredMethod("onPreferenceTreeClick", preference),
        chain -> {
          Object image = chain.getArg(0);
          boolean icon = ICON_ROW.equals(key.invoke(image));
          if (!icon && !ROW.equals(key.invoke(image))) return chain.proceed();
          BluetoothDevice bluetooth = (BluetoothDevice) device.get(chain.getThisObject());
          Activity activity = activity((Context) context.invoke(image));
          if (icon) {
            Object listed = shown.get(chain.getThisObject());
            pick(
                activity,
                tr("기기 아이콘"),
                DevicePictures.ICONS,
                name -> icon(activity, name, dark(activity)),
                icons(activity).getString(bluetooth.getAddress(), ""),
                name -> {
                  icons(activity).edit().putString(bluetooth.getAddress(), name).apply();
                  ask(activity, bluetooth, null);
                  try {
                    value.invoke(image, DevicePictures.label(name));
                    if (listed != null) changed.invoke(listed); // Redraws the open lists.
                  } catch (ReflectiveOperationException e) {
                    HookEnv.error("device icon row", e);
                  }
                });
            return true;
          }
          Bundle now = ask(activity, bluetooth, null);
          pickPicture(
              activity,
              now == null ? null : now.getString(CALL),
              picture -> {
                Bundle answer = ask(activity, bluetooth, picture);
                if (answer == null) return;
                try {
                  value.invoke(image, DevicePictures.label(answer.getString(CALL, "")));
                } catch (ReflectiveOperationException e) {
                  HookEnv.error("device picture row", e);
                }
              });
          return true;
        });
  }

  /** The chosen icons of the Bluetooth list, by the device's address (Bluetooth settings app only). */
  private static SharedPreferences icons(Context context) {
    return context.getSharedPreferences("spectrum_icons", Context.MODE_PRIVATE);
  }

  private static Drawable icon(Context context, String name, boolean dark) {
    try {
      if (name.startsWith("bt_")) return drawable(context, name + (dark ? "_dark" : "_light"), WIRELESS);
      Drawable icon = drawable(context.createPackageContext("com.android.settings", 0), name, "com.android.settings");
      if (icon == null) return null;
      icon = icon.mutate();
      icon.setTint(dark ? 0xFFFFFFFF : 0xFF000000);
      return icon;
    } catch (PackageManager.NameNotFoundException e) {
      return null;
    }
  }

  /** Asks the device app for a device's picture, after changing it when one is given; null if it doesn't answer. Tells it the icon too. */
  private static Bundle ask(Context context, BluetoothDevice device, String picture) {
    Bundle change = new Bundle();
    if (picture != null) change.putString(CALL, picture);
    change.putString(CALL + ICON, icons(context).getString(device.getAddress(), ""));
    try {
      return context.getContentResolver().call(CARDS, CALL, DevicePictures.id(device.getAddress()), change);
    } catch (RuntimeException e) {
      HookEnv.error("device pictures don't answer", e);
      return null;
    }
  }

  // ---- Picker ----

  private static Drawable drawable(Context pictures, String picture) {
    return drawable(pictures, picture, DEVICES);
  }

  private static Drawable drawable(Context context, String name, String owner) {
    int number = context.getResources().getIdentifier(name, "drawable", owner);
    return number == 0 ? null : context.getDrawable(number);
  }

  private static Drawable pen(Context context) {
    Drawable pen = drawable(context, "material_ic_edit_black_24dp");
    if (pen == null) return null;
    pen = pen.mutate();
    pen.setTint(ink(context));
    return pen;
  }

  private static boolean dark(Context context) {
    return (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
  }

  private static int ink(Context context) {
    return dark(context) ? 0xE6FFFFFF : 0xE6000000;
  }

  private static Activity activity(Context context) {
    while (context instanceof ContextWrapper) {
      if (context instanceof Activity) return (Activity) context;
      context = ((ContextWrapper) context).getBaseContext();
    }
    return null;
  }

  private static void pickPicture(Activity activity, String current, Consumer<String> done) throws Exception {
    Context pictures = activity.createPackageContext(DEVICES, 0);
    pick(activity, tr("기기 이미지"), DevicePictures.ALL, name -> drawable(pictures, name), current, done);
  }

  /** Shows the pictures or icons; gives the chosen one's name, or "" for the app's own. */
  private static void pick(
      Activity activity, String title, Map<String, String> all, Function<String, Drawable> draw, String current, Consumer<String> done) {
    List<String> names = new ArrayList<>(List.of(""));
    for (String name : all.keySet()) if (draw.apply(name) != null) names.add(name);
    AlertDialog.Builder builder =
        new AlertDialog.Builder(
            activity,
            dark(activity) ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert);
    int dp = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1, activity.getResources().getDisplayMetrics()));
    GridView grid = new GridView(builder.getContext());
    grid.setNumColumns(4);
    grid.setPadding(16 * dp, 12 * dp, 16 * dp, 0);
    grid.setVerticalSpacing(4 * dp);
    grid.setAdapter(
        new BaseAdapter() {
          @Override public int getCount() { return names.size(); }
          @Override public String getItem(int at) { return names.get(at); }
          @Override public long getItemId(int at) { return at; }

          @Override
          public View getView(int at, View old, ViewGroup parent) {
            String name = names.get(at);
            LinearLayout cell = new LinearLayout(parent.getContext());
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setPadding(4 * dp, 8 * dp, 4 * dp, 8 * dp);
            if (name.equals(current == null ? "" : current)) {
              GradientDrawable mark = new GradientDrawable();
              mark.setCornerRadius(14 * dp);
              mark.setColor(0x26007AFF);
              mark.setStroke(2 * dp, 0xFF007AFF);
              cell.setBackground(mark);
              cell.setStateDescription(tr("선택됨"));
            }
            ImageView image = new ImageView(parent.getContext());
            if (!name.isEmpty()) image.setImageDrawable(draw.apply(name));
            cell.addView(image, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 64 * dp));
            TextView label = new TextView(parent.getContext());
            label.setText(DevicePictures.label(name));
            label.setGravity(Gravity.CENTER);
            label.setTextSize(13);
            label.setTextColor(ink(activity));
            cell.addView(label);
            return cell;
          }
        });
    AlertDialog dialog = builder.setTitle(title).setView(grid).setNegativeButton(android.R.string.cancel, null).show();
    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(0xFF007AFF); // The app's theme makes it white on white.
    grid.setOnItemClickListener(
        (parent, cell, at, id) -> {
          dialog.dismiss();
          done.accept(names.get(at));
        });
  }
}
