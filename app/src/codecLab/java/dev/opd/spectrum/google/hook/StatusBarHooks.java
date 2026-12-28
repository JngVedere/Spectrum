// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import dev.opd.spectrum.BarOptions;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The look of the status bar. Every option is read where it is drawn, and a broadcast from tools.sh draws the views again, so
 * a change shows at once. Only the order of the icons is fixed when SystemUI starts.
 */
final class StatusBarHooks {
  private StatusBarHooks() {}

  private static final String BAR = "com.android.systemui.statusbar.", OPLUS = "com.oplus.systemui.statusbar.";
  /** What the hooks changed, to draw it again after a new choice. */
  private static final Set<View> clocks = views(), timers = views(), batteries = views(), speeds = views(), bluetooth = views(), icons = views(), notices = views();
  private static final Map<TextView, Text> texts = new WeakHashMap<>();
  private static final Map<View, int[]> margins = new WeakHashMap<>();
  /** How many notifications the dot stands for. */
  private static final Map<View, Integer> hidden = new WeakHashMap<>();
  /** The date each clock shows, empty without room, and how much wider the clock is laid out for it. */
  private static final Map<View, String> dates = new WeakHashMap<>();
  private static final Map<View, Integer> grown = new WeakHashMap<>();
  private static List<Rect> capsules = List.of();
  private static Object bluetoothPolicy;
  private static int bluetoothPercent = -1;
  private static boolean listening, styling;

  private static Set<View> views() {
    return Collections.newSetFromMap(new WeakHashMap<>());
  }

  static int value(String key) {
    String saved = HookEnv.property(BarOptions.PREFIX + key);
    if (saved.isEmpty()) return 0; // Most are, and this runs while the bar draws.
    try {
      return Integer.parseInt(saved);
    } catch (NumberFormatException invalid) {
      return 0;
    }
  }

  private static String letters(String key) {
    return HookEnv.property(BarOptions.PREFIX + key);
  }

  /** Nothing of this goes into SystemUI until an option is on as it starts. */
  static boolean wanted() {
    for (String key : BarOptions.keys()) if (!Set.of("", "0").contains(letters(key))) return true;
    return "1".equals(HookEnv.property(BarOptions.ANY_APP));
  }

  static void install(ClassLoader cl) throws Exception {
    part("clock", () -> clock(cl));
    part("date", () -> date(cl));
    part("shade", () -> shade(cl));
    part("battery number", () -> battery(cl));
    part("network speed", () -> speed(cl));
    part("Bluetooth number", () -> bluetooth(cl));
    part("notification count", () -> count(cl));
    part("notification swipe", () -> swipe(cl));
    part("icons", () -> icons(cl));
    HookEnv.info("Status bar ready");
  }

  interface Part {
    void run() throws Exception;
  }

  /** One missing class leaves the other options working. */
  static void part(String name, Part part) {
    try {
      part.run();
    } catch (Throwable t) {
      HookEnv.error("status bar: " + name + " failed", t);
    }
  }

  /** What was found before, by class and not by its name: SystemUI loads some classes more than once. */
  private static final ClassValue<Map<String, Method>> METHODS = new ClassValue<>() {
    @Override protected Map<String, Method> computeValue(Class<?> cls) {
      return new ConcurrentHashMap<>();
    }
  };
  private static final ClassValue<Map<String, Field>> FIELDS = new ClassValue<>() {
    @Override protected Map<String, Field> computeValue(Class<?> cls) {
      return new ConcurrentHashMap<>();
    }
  };

  static Method method(Class<?> cls, String name) throws NoSuchMethodException {
    Method found = METHODS.get(cls).computeIfAbsent(name, missing -> HookEnv.firstMethod(cls, missing));
    if (found == null) throw new NoSuchMethodException(cls.getName() + "." + name);
    return found;
  }

  /** For what runs while the bar draws; null when it is missing, like HookEnv.field. */
  private static Field field(Class<?> cls, String name) {
    return FIELDS.get(cls).computeIfAbsent(name, missing -> HookEnv.field(cls, missing));
  }

  private static int id(View view, String name) {
    return view.getResources().getIdentifier(name, "id", "com.android.systemui");
  }

  /** Whether the view is in the status bar itself, not in the shade or on the lock screen. */
  private static boolean inBar(View view) {
    for (Object parent = view.getParent(); parent instanceof View; parent = ((View) parent).getParent())
      if (parent.getClass().getName().equals(BAR + "phone.PhoneStatusBarView")) return true;
    return false;
  }

  // ---- Changes ----

  @SuppressLint("UnspecifiedRegisterReceiverFlag")
  private static void listen(Context context) {
    if (listening) return;
    listening = true;
    // Only the system and root hold this permission.
    context.getApplicationContext().registerReceiver(new BroadcastReceiver() {
      @Override public void onReceive(Context c, Intent changed) {
        part("refresh", StatusBarHooks::refresh);
      }
    }, new IntentFilter(BarOptions.CHANGED), "android.permission.STATUS_BAR_SERVICE", null, Context.RECEIVER_EXPORTED);
  }

  private static void refresh() throws Exception {
    for (View clock : List.copyOf(clocks)) {
      side(clock);
      method(clock.getClass(), "reloadStatClockDimens").invoke(clock);
      date((TextView) clock);
      clock.requestLayout();
    }
    for (View clock : List.copyOf(timers)) method(clock.getClass(), "applyShowSecondsFromController").invoke(clock, false);
    for (View battery : List.copyOf(batteries)) percent(battery);
    for (View speed : List.copyOf(speeds)) {
      Object state = HookEnv.field(speed.getClass(), "mState").get(speed);
      if (state != null) method(speed.getClass(), "applyNetworkState").invoke(speed, state);
    }
    if (bluetoothPolicy != null) method(bluetoothPolicy.getClass(), "updateBluetooth$1").invoke(bluetoothPolicy);
    redrawBluetooth();
    for (View container : List.copyOf(icons)) container.requestLayout();
    for (View container : List.copyOf(notices)) container.requestLayout();
    CapsuleHooks.refresh();
  }

  /** The text at this share of its stock size and in this weight; 0 is stock. Safe to call again and after the system set its own size or font. */
  private static void style(TextView text, int percent, int weight) {
    Text was = texts.computeIfAbsent(text, t -> new Text());
    if (text.getTextSize() != was.size) was.stockSize = text.getTextSize();
    if (text.getTypeface() != was.face || was.size == 0) was.stockFace = text.getTypeface();
    float size = was.stockSize * (percent == 0 ? 100 : percent) / 100;
    if (text.getTextSize() != size) text.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
    // Not the stock face in another weight: ColorOS makes that of a single weight.
    Typeface face = weight == 0 ? was.stockFace : Typeface.create(Typeface.DEFAULT, weight, false);
    styling = true;
    try {
      if (text.getTypeface() != face) text.setTypeface(face);
    } finally {
      styling = false;
    }
    was.size = text.getTextSize();
    was.face = text.getTypeface();
  }

  /** What the system set, and what Spectrum did after it. */
  private static final class Text {
    float stockSize, size;
    Typeface stockFace, face;
  }

  // ---- Clock ----

  private static void clock(ClassLoader cl) throws Exception {
    Class<?> clock = cl.loadClass(OPLUS + "widget.StatClock");
    Field seconds = HookEnv.field(clock, "mShowSeconds"), width = HookEnv.field(clock, "mSecondsFixedWidth"), end = HookEnv.field(clock, "paddingEnd");
    HookEnv.hook(method(clock, "onAttachedToWindow"), chain -> {
      Object result = chain.proceed();
      TextView view = (TextView) chain.getThisObject();
      listen(view.getContext());
      if (!inBar(view)) return result;
      clocks.add(view);
      style(view, value("clock.size"), value("clock.weight"));
      if (value("clock.side") == 1) view.post(() -> side(view));
      if (value("clock.seconds") == 1) method(clock, "applyShowSecondsFromController").invoke(view, true);
      return result;
    });
    HookEnv.hook(method(clock, "setTypeface"), chain -> {
      Object result = chain.proceed();
      TextView view = (TextView) chain.getThisObject();
      if (!styling && clocks.contains(view)) style(view, value("clock.size"), value("clock.weight"));
      return result;
    });
    // The shade's clock comes through here too, as with the seconds of ColorOS.
    HookEnv.hook(method(clock, "applyShowSecondsFromController"), chain -> {
      timers.add((View) chain.getThisObject());
      return value("clock.seconds") == 1 ? chain.proceed(new Object[]{true}) : chain.proceed();
    });
    HookEnv.hook(method(clock, "reloadStatClockDimens"), chain -> {
      Object result = chain.proceed();
      TextView view = (TextView) chain.getThisObject();
      if (!clocks.contains(view)) return result;
      style(view, value("clock.size"), value("clock.weight"));
      method(clock, "refreshWidth").invoke(view);
      return result;
    });
    // Without seconds the stock code sets the stock size on every measure. With them it takes the width as given.
    HookEnv.hook(method(clock, "onMeasure"), chain -> {
      TextView view = (TextView) chain.getThisObject();
      if (value("clock.size") == 0 || !clocks.contains(view) || seconds.getBoolean(view)) return chain.proceed();
      int before = width.getInt(view);
      seconds.setBoolean(view, true);
      width.setInt(view, view.getPaddingStart() + end.getInt(view) + (int) Math.ceil(view.getPaint().measureText(view.getText().toString())));
      try {
        return chain.proceed();
      } finally {
        seconds.setBoolean(view, false);
        width.setInt(view, before);
      }
    });
  }

  /** Moves the clock behind the battery, or back into its own frame. */
  private static void side(View clock) {
    View root = clock.getRootView();
    ViewGroup home = root.findViewById(id(clock, "clock_for_fake")), end = root.findViewById(id(clock, "system_icons"));
    if (home == null || end == null) return;
    boolean right = value("clock.side") == 1;
    ViewGroup now = (ViewGroup) clock.getParent(), wanted = right ? end : home;
    if (now == wanted || now != home && now != end) return;
    now.removeView(clock);
    if (right) {
      LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-2, -1);
      place.setMarginStart(Math.round(4 * clock.getResources().getDisplayMetrics().density));
      end.addView(clock, place);
    } else home.addView(clock, 0, new FrameLayout.LayoutParams(-2, -1));
  }

  // ---- Date ----

  /** The clock grows by the date and draws it behind the time. So the icons make room for it, and it moves, fades and changes color with the clock. */
  private static void date(ClassLoader cl) throws Exception {
    Class<?> clock = cl.loadClass(OPLUS + "widget.StatClock");
    Field end = HookEnv.field(clock, "paddingEnd"), shift = HookEnv.field(clock, "transXForCoord");
    HookEnv.hook(method(clock, "onAttachedToWindow"), chain -> {
      Object result = chain.proceed();
      TextView view = (TextView) chain.getThisObject();
      View bar = view.getRootView().findViewById(id(view, "status_bar_contents"));
      if (bar != null && inBar(view) && dates.put(view, "") == null) // Icons that come and go, and rotation, change the room there is.
        bar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> view.post(() -> date(view)));
      return result;
    });
    HookEnv.hook(method(clock.getSuperclass(), "updateClock"), chain -> {
      Object result = chain.proceed();
      if (dates.containsKey(chain.getThisObject())) date((TextView) chain.getThisObject());
      return result;
    });
    // The stock code asks here whether a capsule covers the seconds, each time one comes, goes or changes its size.
    HookEnv.hook(method(cl.loadClass(OPLUS + "pipeline.shared.ui.viewmodel.OplusHomeStatusBarViewModelImpl"), "access$intersectsSeedling"), chain -> {
      @SuppressWarnings("unchecked") List<Rect> now = List.copyOf((List<Rect>) chain.getArg(1));
      if (!now.equals(capsules)) {
        capsules = now;
        for (View view : List.copyOf(dates.keySet())) view.post(() -> date((TextView) view));
      }
      return chain.proceed();
    });
    HookEnv.hook(method(clock, "onMeasure"), chain -> {
      Object result = chain.proceed();
      TextView view = (TextView) chain.getThisObject();
      String date = dates.getOrDefault(view, "");
      int more = date.isEmpty() ? 0 : width(view, date, end);
      if (dates.containsKey(view)) grown.put(view, more);
      if (more > 0) method(View.class, "setMeasuredDimension").invoke(view, view.getMeasuredWidth() + more, view.getMeasuredHeight());
      return result;
    });
    HookEnv.hook(method(clock, "onDraw"), chain -> {
      Object result = chain.proceed();
      TextView view = (TextView) chain.getThisObject();
      String date = dates.getOrDefault(view, "");
      if (!date.isEmpty()) // The clock's own end padding is the gap.
        ((Canvas) chain.getArg(0)).drawText(date, view.getWidth() - grown.getOrDefault(view, 0) + shift.getFloat(view), view.getBaseline(), paint(view));
      return result;
    });
  }

  /**
   * Held upright, the clock turns into the one at the top of the shade as it opens, and the notification icons into its date.
   * With a date in the bar the dates turn into each other, and the icons go behind them.
   */
  private static void shade(ClassLoader cl) throws Exception {
    String name = "com.oplus.systemui.qs.fake.OplusQSFakeStatusController";
    Class<?> owner = cl.loadClass(name), listener = cl.loadClass(name + "$qsPanelExpandFractionListener$1");
    Field controller = HookEnv.field(listener, "this$0"), clock = HookEnv.field(owner, "fakeClock"), footer = HookEnv.field(owner, "oplusQSFooterViewController"),
        time = HookEnv.field(owner, "fakeClockContainer"), icons = HookEnv.field(owner, "fakeNotificationIconContainer"), way = HookEnv.field(owner, "notificationIconTranslationX");
    Method landscape = method(owner, "isTabletLandscape"), settings = method(owner, "isQsexpanded");
    HookEnv.hook(method(listener, "onFractionChanged"), chain -> {
      Object result = chain.proceed(), at = controller.get(chain.getThisObject());
      if ((boolean) landscape.invoke(at) || (boolean) settings.invoke(at)) return result;
      Object frame = method(clock.getType(), "getMView").invoke(clock.get(at)), bottom = footer.get(at);
      // On the right the clock is out of its frame, and the frame has no part in this.
      if (!(frame instanceof ViewGroup box) || !(box.getChildAt(0) instanceof TextView view) || !(method(bottom.getClass(), "getDateView").invoke(bottom) instanceof TextView date)) return result;
      float open = (float) chain.getArg(0), size = date.getTextSize() / view.getTextSize();
      if (time.get(at) instanceof View moving) { // The stock code only knows the stock size.
        moving.setScaleX(1 + (size - 1) * open);
        moving.setScaleY(moving.getScaleX());
      }
      if (dates.getOrDefault(view, "").isEmpty()) return result;
      int wide = grown.getOrDefault(view, 0);
      date.setTranslationX((open - 1) * (way.getFloat(at) + wide));
      if (icons.get(at) instanceof View behind) behind.setTranslationX(open * (way.getFloat(at) + wide * size));
      return result;
    });
  }

  private static int width(TextView clock, String date, Field end) throws IllegalAccessException {
    return (int) Math.ceil(paint(clock).measureText(date)) + end.getInt(clock);
  }

  /** The paint of the clock one weight lighter: Korean letters have more strokes than digits and look bolder than the time in the same weight. Below regular it would be hard to read. */
  private static Paint paint(TextView clock) {
    Paint paint = new Paint(clock.getPaint());
    part("date weight", () -> {
      int weight = value("clock.weight");
      if (weight > 0) paint.setTypeface(Typeface.create(Typeface.DEFAULT, Math.max(400, weight - 100), false));
      else { // The face of ColorOS does not tell its weight, so ask where the clock gets it.
        Object companion = field(clock.getClass().getClassLoader().loadClass("com.oplusos.systemui.common.typeface.SystemTypefaceHelper"), "Companion").get(null);
        Object fonts = method(companion.getClass(), "getInstance").invoke(companion, clock.getContext());
        Object stock = method(fonts.getClass(), "mapStatusCommonTextFontWeight").invoke(fonts, method(fonts.getClass(), "getCurrentFontWeight").invoke(fonts));
        paint.setTypeface((Typeface) method(fonts.getClass(), "getDefaultTypeface").invoke(fonts, Math.max(400, (int) stock - 100)));
      }
    });
    return paint;
  }

  /** Shows today's date, or none while it is off or would touch a capsule or the split screen button. */
  private static void date(TextView clock) {
    part("date", () -> {
      String date = "";
      // shortcut: left to right only, until Spectrum speaks a language written the other way.
      if (value("clock.date") == 1 && clock.isAttachedToWindow() && clock.getLayoutDirection() == View.LAYOUT_DIRECTION_LTR) {
        date = DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEMMMd"), new Date()).toString(); // As at the top of the shade.
        if (!room(clock, width(clock, date, field(clock.getClass(), "paddingEnd")) - grown.getOrDefault(clock, 0))) date = "";
      }
      if (date.equals(dates.put(clock, date))) return;
      clock.requestLayout();
      clock.invalidate();
    });
  }

  /** Whether the clock's side of the bar can get this much wider without losing an icon or touching what is in the middle. */
  private static boolean room(View clock, int more) throws Exception {
    boolean right = value("clock.side") == 1;
    View root = clock.getRootView(), side = root.findViewById(id(clock, right ? "status_bar_end_side_content" : "status_bar_start_side_except_heads_up"));
    if (side == null) return false;
    int[] at = new int[2];
    side.getLocationOnScreen(at);
    if (right) {
      View icons = root.findViewById(id(clock, "statusIcons"));
      more += Math.max(0, field(icons.getClass(), "mRealNeedWidth").getInt(icons) - icons.getWidth()); // Icons it cannot show now.
      View box = (View) side.getParent().getParent();
      if (side.getWidth() + more > box.getWidth() - box.getPaddingLeft() - box.getPaddingRight()) return false;
    }
    int middle = root.getWidth() / 2, button = Math.round(24 * clock.getResources().getDisplayMetrics().density);
    List<int[]> taken = new ArrayList<>(List.of(new int[]{middle - button, middle + button}));
    for (Rect capsule : capsules) taken.add(new int[]{capsule.left, capsule.right});
    return BarOptions.free(at[0] - (right ? more : 0), at[0] + side.getWidth() + (right ? 0 : more), taken);
  }

  // ---- Battery ----

  private static void battery(ClassLoader cl) throws Exception {
    Class<?> battery = cl.loadClass(OPLUS + "pipeline.battery.ui.view.StatBatteryMeterView");
    HookEnv.hook(method(cl.loadClass(OPLUS + "pipeline.battery.ui.binder.BatteryViewBinder"), "bind$updatePercentOutView"), chain -> {
      Object result = chain.proceed();
      if (chain.getArg(1) instanceof View view && inBar(view)) {
        batteries.add(view);
        percent(view);
      }
      return result;
    });
    for (String name : List.of("onAttachedToWindow", "setFontTypeface")) HookEnv.hook(method(battery, name), chain -> {
      Object result = chain.proceed();
      View view = (View) chain.getThisObject();
      if (inBar(view)) {
        batteries.add(view);
        percent(view);
      }
      return result;
    });
  }

  private static void percent(View battery) {
    TextView number = battery.findViewById(id(battery, "battery_percentage_view"));
    if (number == null || !(number.getParent() instanceof LinearLayout box)) return;
    style(number, value("battery.size"), value("battery.weight"));
    int[] stock = margins.computeIfAbsent(number, view -> {
      ViewGroup.MarginLayoutParams place = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
      return new int[]{box.indexOfChild(view), place.getMarginStart(), place.getMarginEnd()};
    });
    boolean left = value("battery.side") == 1;
    if (left == (box.indexOfChild(number) == 0)) return;
    var moving = box.getLayoutTransition();
    box.setLayoutTransition(null);
    ViewGroup.MarginLayoutParams place = (ViewGroup.MarginLayoutParams) number.getLayoutParams();
    place.setMarginStart(left ? 0 : stock[1]);
    place.setMarginEnd(left ? Math.max(stock[1], Math.round(2 * box.getResources().getDisplayMetrics().density)) : stock[2]);
    box.removeView(number);
    box.addView(number, left ? 0 : Math.min(stock[0], box.getChildCount()), place);
    box.setLayoutTransition(moving);
  }

  // ---- Network speed ----

  private static void speed(ClassLoader cl) throws Exception {
    Class<?> speed = cl.loadClass(OPLUS + "phone.netspeed.widget.NetworkSpeedView");
    Field number = HookEnv.field(speed, "mSpeedNumber"), unit = HookEnv.field(speed, "mSpeedUnit"), bytes = HookEnv.field(speed, "mSpeed");
    HookEnv.hook(method(speed, "applyNetworkState"), chain -> {
      Object result = chain.proceed();
      ViewGroup view = (ViewGroup) chain.getThisObject();
      speeds.add(view);
      oneLine(view, (TextView) number.get(view), (TextView) unit.get(view), bytes.getLong(view), value("speed"));
      return result;
    });
  }

  private static void oneLine(ViewGroup view, TextView number, TextView unit, long bytes, int mode) {
    ViewGroup.LayoutParams box = view.getLayoutParams();
    if (number == null || unit == null || box == null || mode == 0 && !margins.containsKey(view)) return;
    ViewGroup.MarginLayoutParams place = (ViewGroup.MarginLayoutParams) number.getLayoutParams();
    int[] stock = margins.computeIfAbsent(view, v -> new int[]{box.width, place.bottomMargin});
    style(number, mode == 0 ? 0 : 125, 0);
    unit.setVisibility(mode == 0 ? View.VISIBLE : View.GONE);
    int bottom = mode == 0 ? stock[1] : 0, wide = stock[0];
    if (mode != 0) {
      number.setText(BarOptions.speed(bytes, mode));
      wide = (int) Math.ceil(number.getPaint().measureText(BarOptions.widest(mode))) + number.getPaddingStart() + number.getPaddingEnd();
    }
    if (place.bottomMargin != bottom) {
      place.bottomMargin = bottom;
      number.setLayoutParams(place);
    }
    if (box.width != wide) {
      box.width = wide;
      view.setLayoutParams(box);
    }
    if (mode == 0) margins.remove(view);
  }

  // ---- Bluetooth ----

  private static void bluetooth(ClassLoader cl) throws Exception {
    Class<?> policy = cl.loadClass(OPLUS + "phone.OplusPhoneStatusBarPolicyExImpl"), icon = cl.loadClass(BAR + "StatusBarIconView");
    Field level = HookEnv.field(policy, "bluetoothBatteryLevel"), connected = HookEnv.field(policy, "bluetoothConnected"), slot = HookEnv.field(icon, "mSlot");
    // The stock icon only knows tenths; the number arrives here.
    HookEnv.hook(method(policy, "access$calculateBatteryLevel"), chain -> {
      bluetoothPolicy = chain.getArg(0);
      bluetoothPercent = (int) chain.getArg(1);
      return chain.proceed();
    });
    HookEnv.hook(method(policy, "updateBluetooth$1"), chain -> {
      bluetoothPolicy = chain.getThisObject();
      Object result = chain.proceed();
      redrawBluetooth();
      return result;
    });
    // With the number the icon is the plain one, without the bar and the red mark.
    for (String name : List.of("getBluetoothIconRes", "getBluetoothIconForeDrawableRes"))
      HookEnv.hook(method(policy, name), chain -> {
        Object owner = chain.getThisObject();
        int now = level.getInt(owner);
        if (value("bt") != 1 || now < 0) return chain.proceed();
        level.setInt(owner, -1);
        try {
          return chain.proceed();
        } finally {
          level.setInt(owner, now);
        }
      });
    HookEnv.hook(method(icon, "getIcon"), chain -> {
      View view = (View) chain.getThisObject();
      if (!"bluetooth".equals(slot.get(view))) return chain.proceed();
      HookEnv.field(chain.getArg(0).getClass(), "preloadedIcon").set(chain.getArg(0), null); // The last picture, number included.
      Object drawn = chain.proceed();
      bluetooth.add(view);
      if (value("bt") != 1 || bluetoothPercent < 0 || bluetoothPercent > 100 || !(drawn instanceof Drawable glyph)
          || bluetoothPolicy == null || !connected.getBoolean(bluetoothPolicy) || level.getInt(bluetoothPolicy) < 0) return drawn;
      return numbered(view.getContext(), glyph, bluetoothPercent + "%");
    });
  }

  private static void redrawBluetooth() throws Exception {
    for (View view : List.copyOf(bluetooth)) {
      method(view.getClass(), "updateDrawable").invoke(view, true);
      view.requestLayout();
    }
  }

  /** The icon with the text behind it as one white picture, which the status bar tints like any icon. */
  private static Drawable numbered(Context context, Drawable glyph, String text) {
    float density = context.getResources().getDisplayMetrics().density;
    TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    paint.setColor(Color.WHITE);
    paint.setTextSize(11 * density);
    paint.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
    int height = Math.max(1, glyph.getIntrinsicHeight()), wide = Math.max(1, glyph.getIntrinsicWidth());
    Bitmap picture = Bitmap.createBitmap(wide + (int) Math.ceil(paint.measureText(text)), height, Bitmap.Config.ARGB_8888);
    picture.setDensity(context.getResources().getDisplayMetrics().densityDpi);
    Canvas canvas = new Canvas(picture);
    glyph.setBounds(0, 0, wide, height);
    glyph.draw(canvas);
    canvas.drawText(text, wide, (height - paint.ascent() - paint.descent()) / 2, paint);
    return new BitmapDrawable(context.getResources(), picture);
  }

  // ---- Notifications ----

  /**
   * Clears a notification swiped either way: the direction with the buttons is answered like the other one, for the cards of
   * capsules too. The buttons are not made either, which SystemUI leaves out by itself where it takes the device for global.
   */
  private static void swipe(ClassLoader cl) throws Exception {
    ThreadLocal<Boolean> asking = new ThreadLocal<>();
    String rows = "notification.row.", oplus = "com.oplus.systemui.";
    HookEnv.hook(method(cl.loadClass(oplus + rows + "swipe.OplusSwipeHelperExImpl"), "shouldNotShowMenuExt"), chain -> value("swipe") == 1 ? Boolean.TRUE : chain.proceed());
    HookEnv.hook(method(cl.loadClass(oplus + "statusbar.notification.stack.NotificationStackScrollLayoutControllerExtImpl"), "canChildBeDismissedInDirectionOverride"),
        chain -> value("swipe") == 1 && chain.getArg(0) instanceof View row ? chain.proceed(new Object[]{row, row.getLayoutDirection() != View.LAYOUT_DIRECTION_RTL}) : chain.proceed());
    HookEnv.hook(cl.loadClass("com.oplusos.systemui.common.feature.FeatureOption").getDeclaredMethod("isExpRegion"),
        chain -> asking.get() != null ? Boolean.TRUE : chain.proceed());
    for (Method asks : new Method[]{method(cl.loadClass(oplus + rows + "NotificationMenuRowExtImpl"), "createMenuViewsExt"), method(cl.loadClass(BAR + rows + "NotificationMenuRow"), "onTouchMove")}) {
      HookEnv.hook(asks, chain -> {
        if (value("swipe") != 1) return chain.proceed();
        asking.set(true);
        try {
          return chain.proceed();
        } finally {
          asking.remove();
        }
      });
      HookEnv.deoptimize(asks); // The question is short enough to be compiled into them.
    }
  }

  private static void count(ClassLoader cl) throws Exception {
    Class<?> box = cl.loadClass(BAR + "phone.NotificationIconContainer"), icon = cl.loadClass(BAR + "StatusBarIconView");
    Field first = HookEnv.field(box, "mFirstOverflowIndex"), dot = HookEnv.field(box, "mIsShowingOverflowDot");
    Field amount = HookEnv.field(icon, "mDotAppearAmount"), color = HookEnv.field(icon, "mDecorColor");
    HookEnv.hook(method(box, "calculateIconXTranslations"), chain -> {
      Object result = chain.proceed();
      ViewGroup view = (ViewGroup) chain.getThisObject();
      notices.add(view);
      int from = first.getInt(view), last = view.getChildCount() - 1;
      for (int i = 0; i <= last; i++) {
        View child = view.getChildAt(i);
        Integer more = i == last && from >= 0 && dot.getBoolean(view) && value("count") == 1 ? last - from + 1 : null;
        if (!java.util.Objects.equals(more == null ? hidden.remove(child) : hidden.put(child, more), more)) child.invalidate();
      }
      return result;
    });
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    paint.setTextAlign(Paint.Align.CENTER);
    HookEnv.hook(method(icon, "onDraw"), chain -> {
      View view = (View) chain.getThisObject();
      Integer more = hidden.get(view);
      float shown = more == null ? 0 : amount.getFloat(view);
      if (shown <= 0) return chain.proceed();
      amount.setFloat(view, 0); // The dot itself.
      Object result;
      try {
        result = chain.proceed();
      } finally {
        amount.setFloat(view, shown);
      }
      String text = "+" + Math.min(more, 99);
      int tint = color.getInt(view);
      paint.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
      paint.setTextSize(11 * view.getResources().getDisplayMetrics().density);
      paint.setTextSize(paint.getTextSize() * Math.min(1, view.getWidth() / paint.measureText(text)));
      paint.setColor(tint);
      // Past 1 the dot grows into the icon that takes its place.
      paint.setAlpha(Math.round(Color.alpha(tint) * Math.max(0, shown <= 1 ? shown : 2 - shown)));
      ((Canvas) chain.getArg(0)).drawText(text, view.getWidth() / 2f, (view.getHeight() - paint.ascent() - paint.descent()) / 2, paint);
      return result;
    });
  }

  // ---- Icons ----

  private static void icons(ClassLoader cl) throws Exception {
    for (Constructor<?> list : cl.loadClass(BAR + "phone.ui.StatusBarIconList").getDeclaredConstructors())
      if (list.getParameterCount() == 1 && list.getParameterTypes()[0] == String[].class)
        HookEnv.hook(list, chain -> chain.proceed(new Object[]{BarOptions.ordered((String[]) chain.getArg(0), letters("order"))}));
    Class<?> container = cl.loadClass(BAR + "phone.StatusIconContainer");
    Field measured = HookEnv.field(container, "mMeasureViews"), padding = HookEnv.field(View.class, "mPaddingRight");
    HookEnv.hook(method(container, "onMeasure"), chain -> folding(container, chain, () -> {
      Object result = chain.proceed();
      View view = (View) chain.getThisObject();
      int extra = gap(view) * ((List<?>) measured.get(view)).size(), spec = (int) chain.getArg(0), mode = View.MeasureSpec.getMode(spec);
      if (extra > 0 && mode != View.MeasureSpec.EXACTLY) {
        int width = view.getMeasuredWidth() + extra;
        if (mode == View.MeasureSpec.AT_MOST) width = Math.min(width, Math.max(view.getMeasuredWidth(), View.MeasureSpec.getSize(spec)));
        method(View.class, "setMeasuredDimension").invoke(view, width, view.getMeasuredHeight());
      }
      return result;
    }));
    // It places each icon by its width and padding. The padding is only there while it counts, or it would cut what the icon draws.
    HookEnv.hook(method(container, "updateStates"), chain -> folding(container, chain, () -> {
      ViewGroup view = (ViewGroup) chain.getThisObject();
      int gap = gap(view);
      if (gap == 0) return chain.proceed();
      List<View> children = new ArrayList<>();
      for (int i = 0; i < view.getChildCount(); i++) children.add(view.getChildAt(i));
      for (View child : children) padding.setInt(child, padding.getInt(child) + gap);
      try {
        return chain.proceed();
      } finally {
        for (View child : children) padding.setInt(child, padding.getInt(child) - gap);
      }
    }));
  }

  private static int gap(View container) {
    return inBar(container) ? Math.round(value("gap") * container.getResources().getDisplayMetrics().density) : 0;
  }

  interface Call {
    Object run() throws Throwable;
  }

  /** The stock list of ignored icons belongs to others too, so it only holds Spectrum's while it is read. */
  private static Object folding(Class<?> container, XposedInterface.Chain chain, Call call) throws Throwable {
    ViewGroup view = (ViewGroup) chain.getThisObject();
    if (!inBar(view)) return call.run();
    icons.add(view);
    List<String> mine = BarOptions.names(letters("folded"));
    @SuppressWarnings("unchecked") Set<String> all = (Set<String>) field(container, "mIgnoredSlots").get(view);
    mine.removeAll(all);
    all.addAll(mine);
    try {
      return call.run();
    } finally {
      mine.forEach(all::remove);
    }
  }
}
