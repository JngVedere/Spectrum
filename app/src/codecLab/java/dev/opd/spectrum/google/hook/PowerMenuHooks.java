// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import static dev.opd.spectrum.Lang.tr;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.ComponentName;
import android.content.ContentProviderClient;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.PathInterpolator;
import android.widget.Toast;
import dev.opd.spectrum.CircleTap;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * SystemUI: opens the power menu with soft reboot selected, and a tap on the circle switches between soft reboot and
 * the stock restart. The slide, identity check and animation stay stock; only the last call is replaced when this
 * active menu is really the caller.
 */
final class PowerMenuHooks {
  private PowerMenuHooks() {}

  static final String KEY = "persist.spectrum.power.menu";
  private static String soft() { return tr("소프트 재부팅"); }
  private static final ComponentName SETTINGS_PROVIDER = new ComponentName("dev.opd.spectrum", "dev.opd.spectrum.SettingsProvider");

  // Only used on the main thread except ready, which gates every hook until install() finishes.
  private static volatile boolean ready;
  private static final CircleTap TAP = new CircleTap();
  private static final CircleTap.Menu MENU = new CircleTap.Menu();
  private static final Camera CAMERA = new Camera();
  private static final Matrix MATRIX = new Matrix();
  private static final Paint FLIP_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
  private static final TextPaint TEXT_PAINT = new TextPaint(Paint.ANTI_ALIAS_FLAG);
  private static final PathInterpolator FLIP_EASE = new PathInterpolator(0.4f, 0f, 0.2f, 1f);
  private static final long OPENED_MS = 600; // The menu's opening animation takes 400.
  private static final Uri PROVIDER = Uri.parse("content://dev.opd.spectrum.settings");
  private static float flip;
  private static ValueAnimator flipAnim;

  /** ColorOS lets neither SystemUI nor system_server (UpdateHooks) wake Spectrum's provider unless allowed here. */
  static void installSystem(ClassLoader cl) throws ReflectiveOperationException {
    Class<?> startup = cl.loadClass("com.android.server.am.OplusAppStartupManager");
    Class<?> process = cl.loadClass("com.android.server.am.ProcessRecord");
    Class<?> provider = cl.loadClass("com.android.server.am.ContentProviderRecord");
    Method prevent = startup.getDeclaredMethod("shouldPreventStartProvider", process, provider, ApplicationInfo.class, String.class, int.class);
    Method component = HookEnv.firstMethod(provider, "getComponentName");
    if (prevent.getReturnType() != boolean.class || component == null || component.getReturnType() != ComponentName.class)
      throw new NoSuchMethodException("power menu provider");
    HookEnv.hook(prevent, chain -> {
      Object caller = chain.getArg(3);
      if (("android".equals(caller) || "com.android.systemui".equals(caller) && "1".equals(HookEnv.property(KEY)))
          && chain.getArg(1) != null
          && SETTINGS_PROVIDER.equals(component.invoke(chain.getArg(1))))
        return false;
      return chain.proceed();
    });
    HookEnv.info("Spectrum provider ready");
  }

  static void install(ClassLoader cl) throws ReflectiveOperationException {
    Class<?> menu = cl.loadClass("com.oplus.systemui.shutdown.OplusShutdownView");
    Constructor<?> ctor = menu.getDeclaredConstructor(Context.class, AttributeSet.class, int.class);
    Method touch = menu.getDeclaredMethod("onTouchEvent", MotionEvent.class);
    Method draw = menu.getDeclaredMethod("onDraw", Canvas.class);
    Method reboot = cl.loadClass("com.android.systemui.globalactions.GlobalActionsComponent").getDeclaredMethod("reboot", boolean.class);
    Field circle = menu.getDeclaredField("mHandlerRectF"), offset = menu.getDeclaredField("mHandlerTransition");
    Field label = menu.getDeclaredField("mRebootTextOnBar"), access = menu.getDeclaredField("mAccessContent");
    Field width = menu.getDeclaredField("mHandlerWidth"), scale = menu.getDeclaredField("mHandlerScale");
    Field alpha = menu.getDeclaredField("mHandlerAlpha"), color = menu.getDeclaredField("mHandlerColor");
    Field barRect = menu.getDeclaredField("mBarRectF"), viewWidth = menu.getDeclaredField("mOplusShutdownViewWidth");
    Field textOffset = menu.getDeclaredField("mRebootTextOffset"), textAlpha = menu.getDeclaredField("mRebootTextAlpha");
    Field textPaint = menu.getDeclaredField("mTextOnBarPaint");
    if (circle.getType() != RectF.class || offset.getType() != float.class
        || label.getType() != String.class || access.getType() != String.class
        || width.getType() != int.class || scale.getType() != float.class || alpha.getType() != float.class || color.getType() != int.class
        || barRect.getType() != RectF.class || viewWidth.getType() != int.class || textOffset.getType() != int.class
        || textAlpha.getType() != float.class || textPaint.getType() != TextPaint.class)
      throw new NoSuchFieldException("power menu");
    for (Field field : new Field[] {circle, offset, label, access, width, scale, alpha, color, barRect, viewWidth, textOffset, textAlpha, textPaint})
      field.setAccessible(true);

    // Every hook checks ready so a partial install never leaves a mismatched label or reboot handler.
    HookEnv.hook(reboot, chain -> {
      if (!ready || !MENU.shouldSoftReboot((boolean) chain.getArg(0), Thread.currentThread().getStackTrace())) return chain.proceed();
      // Never throw out of the soft-reboot branch: PROTECTIVE mode would fall through to a full restart.
      try {
        new Thread(PowerMenuHooks::softReboot, "spectrum-reboot").start();
      } catch (Throwable t) {
        HookEnv.error("soft reboot start failed", t);
        showFailure(HookEnv.application(), tr("Spectrum을 부르지 못했습니다."));
      }
      return null;
    });
    HookEnv.hook(ctor, chain -> {
      Object result = chain.proceed();
      if (!ready) return result;
      View view = (View) chain.getThisObject();
      TAP.reset();
      stopFlip();
      String stockLabel = (String) label.get(view);
      String stockAccess = (String) access.get(view);
      if (!"1".equals(HookEnv.property(KEY))) {
        MENU.open(view, false, stockLabel, stockAccess);
        return result;
      }
      try {
        label.set(view, soft());
        access.set(view, CircleTap.Menu.accessLabel(stockAccess, stockLabel, soft()));
        MENU.open(view, true, stockLabel, stockAccess);
        view.postDelayed(() -> new Thread(PowerMenuHooks::wake, "spectrum-wake").start(), OPENED_MS);
      } catch (Throwable t) {
        try { label.set(view, stockLabel); } catch (Throwable ignored) {}
        try { access.set(view, stockAccess); } catch (Throwable ignored) {}
        MENU.reset();
        HookEnv.error("power menu init failed", t);
      }
      return result;
    });
    HookEnv.hook(draw, chain -> {
      View view = (View) chain.getThisObject();
      if (!ready || !MENU.isActive(view)) return chain.proceed();
      float progress = flip;
      boolean flipping = flipAnim != null;
      boolean isSoft = MENU.isSoft();
      if (!flipping && !isSoft) return chain.proceed();
      Canvas canvas = (Canvas) chain.getArg(0);
      float savedAlpha = alpha.getFloat(view), savedTextAlpha = textAlpha.getFloat(view);
      if (flipping) alpha.setFloat(view, 0f);
      textAlpha.setFloat(view, 0f);
      try {
        chain.proceed();
      } finally {
        if (flipping) alpha.setFloat(view, savedAlpha);
        textAlpha.setFloat(view, savedTextAlpha);
      }
      if (savedTextAlpha > 0f) {
        boolean showSoft = CircleTap.Menu.showSoft(isSoft, flipping, progress);
        float fade = flipping ? Math.abs(2f * progress - 1f) : 1f;
        CharSequence shown = showSoft ? soft() : (MENU.stockLabel() != null ? MENU.stockLabel() : (String) label.get(view));
        int vw = viewWidth.getInt(view);
        if (shown != null && vw > 0 && fade > 0f) {
          TextPaint basePaint = (TextPaint) textPaint.get(view);
          TEXT_PAINT.set(basePaint);
          TEXT_PAINT.setTypeface(Typeface.create(basePaint.getTypeface(), showSoft ? Typeface.BOLD : Typeface.NORMAL));
          TEXT_PAINT.setAlpha(Math.round((((int) (savedTextAlpha * 255f)) / 2f) * fade));
          StaticLayout layout = StaticLayout.Builder.obtain(shown, 0, shown.length(), TEXT_PAINT, vw)
              .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(true).build();
          RectF bar = (RectF) barRect.get(view);
          canvas.save();
          canvas.translate(((int) bar.centerX()) - (layout.getWidth() / 2), ((int) bar.top) - textOffset.getInt(view));
          layout.draw(canvas);
          canvas.restore();
        }
      }
      if (flipping && savedAlpha > 0f) {
        RectF rect = (RectF) circle.get(view);
        float cx = rect.centerX(), cy = rect.centerY();
        float radius = (width.getInt(view) / 2f) * scale.getFloat(view);
        float angle = 180f * progress;
        float shade = 0.65f + 0.35f * Math.abs((float) Math.cos(Math.toRadians(angle)));
        int base = color.getInt(view);
        FLIP_PAINT.setColor(Color.argb(
            Math.round(savedAlpha * 255f),
            Math.round(Color.red(base) * shade),
            Math.round(Color.green(base) * shade),
            Math.round(Color.blue(base) * shade)));
        CAMERA.save();
        CAMERA.setLocation(0f, 0f, -12f);
        CAMERA.rotateY(angle);
        CAMERA.getMatrix(MATRIX);
        CAMERA.restore();
        MATRIX.preTranslate(-cx, -cy);
        MATRIX.postTranslate(cx, cy);
        canvas.save();
        canvas.concat(MATRIX);
        canvas.drawCircle(cx, cy, radius, FLIP_PAINT);
        canvas.restore();
      }
      return null;
    });
    HookEnv.hook(touch, chain -> {
      View view = (View) chain.getThisObject();
      if (!ready || !MENU.isActive(view)) return chain.proceed();
      MotionEvent e = (MotionEvent) chain.getArg(0);
      if (e.getActionMasked() == MotionEvent.ACTION_DOWN) stopFlip();
      float x = e.getX(), y = e.getY(), slop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
      boolean resting = e.getActionMasked() == MotionEvent.ACTION_DOWN
          && ((RectF) circle.get(view)).contains(x, y) && Math.abs(offset.getFloat(view)) < slop;
      if (TAP.ends(e.getActionMasked(), x, y, resting, slop)) {
        boolean nextSoft = !MENU.isSoft();
        String stockLabel = MENU.stockLabel(), stockAccess = MENU.stockAccess();
        label.set(view, nextSoft ? soft() : stockLabel);
        access.set(view, nextSoft ? CircleTap.Menu.accessLabel(stockAccess, stockLabel, soft()) : stockAccess);
        MENU.setSoft(view, nextSoft); // After the label: it must never promise a soft reboot that is not chosen, or the other way round.
        startFlip(view);
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        view.announceForAccessibility(nextSoft ? soft() : stockLabel);
      }
      return chain.proceed();
    });
    ready = true;
    HookEnv.info("Power menu ready");
  }

  private static void stopFlip() {
    ValueAnimator anim = flipAnim;
    flipAnim = null;
    flip = 0f;
    if (anim != null) anim.cancel();
  }

  private static void startFlip(View view) {
    stopFlip();
    ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
    anim.setDuration(280L);
    anim.setInterpolator(FLIP_EASE);
    anim.addUpdateListener(a -> {
      flip = (float) a.getAnimatedValue();
      view.invalidate();
    });
    anim.addListener(new AnimatorListenerAdapter() {
      @Override public void onAnimationEnd(Animator animation) {
        if (flipAnim == animation) flipAnim = null;
        flip = 0f;
        view.invalidate();
      }
    });
    flipAnim = anim;
    anim.start();
  }

  /** Starts Spectrum's process ahead of the slide, after which the menu stands still until Android stops. */
  private static void wake() {
    try (ContentProviderClient app = HookEnv.application().getContentResolver().acquireUnstableContentProviderClient(PROVIDER)) {
      if (app == null) HookEnv.info("Spectrum did not start ahead");
    } catch (Throwable t) { // The reboot starts it as well.
      HookEnv.error("waking Spectrum failed", t);
    }
  }

  /** Never falls back to a full restart: that would end a temporary root. */
  private static void softReboot() {
    String error;
    Context context = HookEnv.application();
    try {
      Bundle result = context.getContentResolver().call(PROVIDER, "reboot", null, null);
      error = result == null ? tr("Spectrum이 응답하지 않습니다.") : result.getString("error");
    } catch (Throwable t) {
      HookEnv.error("soft reboot failed", t);
      error = tr("Spectrum을 부르지 못했습니다.");
    }
    if (error == null) return;
    showFailure(context, error);
  }

  private static void showFailure(Context context, String error) {
    if (context == null) return;
    String message = tr("소프트 재부팅하지 못했습니다. ") + error;
    new Handler(Looper.getMainLooper()).post(() -> {
      context.sendBroadcast(new Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS).setPackage(context.getPackageName())); // Closes the menu.
      Toast.makeText(context, message, Toast.LENGTH_LONG).show();
    });
  }
}
