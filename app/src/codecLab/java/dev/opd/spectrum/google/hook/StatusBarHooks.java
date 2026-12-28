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
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The look of the status bar. Every option is read where it is drawn, and a broadcast from tools.sh draws the views again, so
 * a change shows at once. Only the order of the icons is fixed when SystemUI starts.
 */
final class StatusBarHooks {
  private StatusBarHooks() {}

  private static final String BAR = "com.android.systemui.statusbar.", OPLUS = "com.oplus.systemui.statusbar.";
  /** What the hooks changed, to draw it again after a new choice. */
  private static final Set<View> clocks = views(), batteries = views(), speeds = views(), bluetooth = views(), icons = views(), notices = views();
  private static final Map<TextView, Text> texts = new WeakHashMap<>();
  private static final Map<View, int[]> margins = new WeakHashMap<>();
  /** How many notifications the dot stands for. */
  private static final Map<View, Integer> hidden = new WeakHashMap<>();
  private static Object bluetoothPolicy;
  private static int bluetoothPercent = -1;
  private static boolean listening, styling;

  private static Set<View> views() {
    return Collections.newSetFromMap(new WeakHashMap<>());
  }

  static int value(String key) {
    try {
      return Integer.parseInt(HookEnv.property(BarOptions.PREFIX + key));
    } catch (NumberFormatException unset) {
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
    part("battery number", () -> battery(cl));
    part("network speed", () -> speed(cl));
    part("Bluetooth number", () -> bluetooth(cl));
    part("notification count", () -> count(cl));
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

  static Method method(Class<?> cls, String name) throws NoSuchMethodException {
    Method found = HookEnv.firstMethod(cls, name);
    if (found == null) throw new NoSuchMethodException(cls.getName() + "." + name);
    return found;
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
      method(clock.getClass(), "applyShowSecondsFromController").invoke(clock, false);
      method(clock.getClass(), "reloadStatClockDimens").invoke(clock);
      clock.requestLayout();
    }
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
    HookEnv.hook(method(clock, "applyShowSecondsFromController"), chain ->
        value("clock.seconds") == 1 && clocks.contains(chain.getThisObject()) ? chain.proceed(new Object[]{true}) : chain.proceed());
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
    @SuppressWarnings("unchecked") Set<String> all = (Set<String>) HookEnv.field(container, "mIgnoredSlots").get(view);
    mine.removeAll(all);
    all.addAll(mine);
    try {
      return call.run();
    } finally {
      mine.forEach(all::remove);
    }
  }
}
