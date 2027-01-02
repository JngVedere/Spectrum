package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Bundle;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

public final class NavigationRail extends ScrollView {
    private static final long SLIDE_MS = 250L;
    private static final PathInterpolator SLIDE_EASE = new PathInterpolator(0.2f, 0f, 0f, 1f);
    private final int size, slop;
    private LinearLayout bar;
    private RadioGroup tabs;
    private final List<TextView> items = new ArrayList<>();
    private boolean labels;
    private LinearLayout screen;
    private View pages;
    private ImageView handle;
    private boolean right, inside;
    private float fraction;
    private ValueAnimator slide, preview;
    private ViewTreeObserver.OnPreDrawListener pending;
    private int previewSide = -1;
    private float downX, downY, startX, startY;
    private boolean dragging, downRight, lifted;
    private float liftedZ;
    private int liftedAmbient, liftedSpot;

    public NavigationRail(Context context, AttributeSet attrs) {
        super(context, attrs);
        size = getResources().getDimensionPixelSize(R.dimen.size_touch);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    /** Stands the bar upright: the tabs scroll, the handle above and the buttons below them stay in place. */
    void setupVertical(LinearLayout outer, RadioGroup group, LinearLayout fixed, LinearLayout screen, View pages, boolean savedRight) {
        this.screen = screen;
        this.pages = pages;
        if (getContext() instanceof Activity activity)
            fraction = Math.max(0f, Math.min(1f, activity.getPreferences(Activity.MODE_PRIVATE).getFloat("railHeight", 0f)));
        bar = outer;
        tabs = group;
        bar.setOrientation(LinearLayout.VERTICAL);
        tabs.setOrientation(RadioGroup.VERTICAL);
        tabs.setPadding(tabs.getPaddingLeft(), 0, tabs.getPaddingRight(), tabs.getPaddingBottom());
        for (int i = 0; i < tabs.getChildCount(); i++) items.add((TextView) tabs.getChildAt(i));
        fixed.setOrientation(LinearLayout.VERTICAL);
        fixed.getLayoutParams().width = -1;
        for (int i = 0; i < fixed.getChildCount(); i++) items.add((TextView) fixed.getChildAt(i));
        for (TextView item : items) {
            item.setContentDescription(item.getText());
            item.setOnLongClickListener(v -> {
                showLabels(!labels);
                return true;
            });
        }
        bar.removeView(this);
        LinearLayout top = new LinearLayout(getContext());
        top.setOrientation(LinearLayout.VERTICAL);
        handle = makeHandle();
        top.addView(handle, new LinearLayout.LayoutParams(-1, getResources().getDimensionPixelSize(R.dimen.nav_handle)));
        top.addView(this, new LinearLayout.LayoutParams(-1, 0, 1));
        bar.addView(top, 0, new LinearLayout.LayoutParams(-1, 0, 1));
        showLabels(false);
        right = savedRight;
        screen.bringChildToFront(right ? bar : pages);
        View.OnLayoutChangeListener fit = (v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (!dragging) applyHeight();
        };
        bar.addOnLayoutChangeListener(fit);
        screen.addOnLayoutChangeListener(fit);
        updateState();
        applyHeight();
    }

    /** The shorter bar in the OpdCTS menu can also be moved up and down. */
    void setInside(boolean inside) {
        this.inside = inside;
        applyHeight();
    }

    /** Renames a tab in either mode: icon only, or icon above the text. */
    static void rename(TextView item, String name, android.graphics.drawable.Drawable icon) {
        if (item.getText() == null || item.getText().length() == 0) {
            item.setForeground(icon);
            item.setContentDescription(name);
        } else {
            icon.setBounds(0, 0, icon.getIntrinsicWidth(), icon.getIntrinsicHeight());
            item.setCompoundDrawables(null, icon, null, null);
            item.setText(name);
            if (item.getContentDescription() != null) item.setContentDescription(name);
        }
    }

    /** Centres the icon that was above the text. */
    static void iconOnly(TextView item) {
        var icon = item.getCompoundDrawables()[1];
        item.setCompoundDrawables(null, null, null, null);
        item.setText(null);
        item.setForegroundGravity(Gravity.CENTER);
        item.setForeground(icon);
    }

    private ImageView makeHandle() {
        ImageView view = new ImageView(getContext());
        view.setId(R.id.navHandle);
        view.setImageResource(R.drawable.nav_handle);
        view.setImageTintList(getContext().getColorStateList(R.color.tab_ink));
        view.setScaleType(ImageView.ScaleType.CENTER);
        view.setContentDescription(tr("내비게이션 바 위치"));
        view.setClickable(true);
        view.setFocusable(true);
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.addAction(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, tr("반대쪽으로 옮기기")));
                if (inside) {
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(R.id.navTop, tr("맨 위로 옮기기")));
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(R.id.navBottom, tr("맨 아래로 옮기기")));
                }
            }

            @Override public boolean performAccessibilityAction(View host, int action, Bundle arguments) {
                if (inside && action == R.id.navTop) {
                    moveHeight(0f);
                    return true;
                }
                if (inside && action == R.id.navBottom) {
                    moveHeight(1f);
                    return true;
                }
                return super.performAccessibilityAction(host, action, arguments);
            }
        });
        view.setOnClickListener(v -> moveTo(!right, true));
        view.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    cancelSlide();
                    previewSide = -1;
                    downX = event.getRawX();
                    downY = event.getRawY();
                    startX = bar.getTranslationX();
                    startY = bar.getTranslationY();
                    downRight = right;
                    dragging = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - downX, dy = event.getRawY() - downY;
                    if (!dragging) {
                        boolean over = inside ? Math.hypot(dx, dy) > slop : Math.abs(dx) > slop;
                        if (!over) return true;
                        dragging = true;
                        ViewParent parent = v.getParent();
                        if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
                        lift();
                    }
                    float min = -bar.getLeft();
                    float max = ((View) bar.getParent()).getWidth() - bar.getRight();
                    bar.setTranslationX(Math.max(min, Math.min(max, startX + dx)));
                    if (inside) bar.setTranslationY(Math.max(0f, Math.min(free(), startY + dy)));
                    boolean wantRight = pastMiddle();
                    int side = wantRight ? 1 : 0;
                    if (previewSide != side) {
                        previewSide = side;
                        previewPages(wantRight);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!dragging) {
                        float x = event.getX(), y = event.getY();
                        float moved = (float) Math.hypot(event.getRawX() - downX, event.getRawY() - downY);
                        if (moved <= slop && x >= 0 && y >= 0 && x < v.getWidth() && y < v.getHeight()) v.performClick();
                        else finishDrag(true);
                        return true;
                    }
                    finishDrag(false);
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    finishDrag(true);
                    return true;
            }
            return false;
        });
        view.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (r - l > 0 && b - t > 0) v.setSystemGestureExclusionRects(List.of(new Rect(0, 0, r - l, b - t)));
        });
        return view;
    }

    private void finishDrag(boolean cancelled) {
        boolean was = dragging;
        dragging = false;
        ViewParent parent = handle.getParent();
        if (parent != null) parent.requestDisallowInterceptTouchEvent(false);
        if (!was) {
            if (cancelled) {
                if (inside) applyHeight();
                moveTo(right, true);
            }
            return;
        }
        if (cancelled) {
            if (inside) applyHeight();
            moveTo(downRight, true);
            return;
        }
        if (inside) {
            float free = free();
            if (free > 0) {
                fraction = Math.max(0f, Math.min(1f, bar.getTranslationY() / free));
                saveHeight();
            }
        }
        moveTo(pastMiddle(), true);
    }

    private boolean pastMiddle() {
        float center = bar.getLeft() + bar.getTranslationX() + bar.getWidth() / 2f;
        float middle = ((View) bar.getParent()).getWidth() / 2f;
        return center > middle;
    }

    private void previewPages(boolean wantRight) {
        cancelPreview();
        float room = bar.getWidth();
        if (bar.getLayoutParams() instanceof ViewGroup.MarginLayoutParams margins) room += margins.leftMargin + margins.rightMargin;
        float target = wantRight == right ? 0f : (wantRight ? -room : room);
        float from = pages.getTranslationX();
        if (from == target) return;
        if (!ValueAnimator.areAnimatorsEnabled()) {
            pages.setTranslationX(target);
            return;
        }
        ValueAnimator animation = ValueAnimator.ofFloat(from, target);
        animation.setDuration(SLIDE_MS);
        animation.setInterpolator(SLIDE_EASE);
        animation.addUpdateListener(a -> pages.setTranslationX((float) a.getAnimatedValue()));
        animation.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animator) {
                if (preview == animator) {
                    preview = null;
                    pages.setTranslationX(target);
                }
            }
        });
        preview = animation;
        animation.start();
    }

    private void cancelPreview() {
        if (preview != null) {
            ValueAnimator animation = preview;
            preview = null;
            animation.cancel();
        }
    }

    private void lift() {
        if (lifted) return;
        lifted = true;
        liftedZ = bar.getTranslationZ();
        liftedAmbient = bar.getOutlineAmbientShadowColor();
        liftedSpot = bar.getOutlineSpotShadowColor();
        bar.setTranslationZ(1f);
        bar.setOutlineAmbientShadowColor(Color.TRANSPARENT);
        bar.setOutlineSpotShadowColor(Color.TRANSPARENT);
    }

    private void drop() {
        if (!lifted) return;
        lifted = false;
        bar.setTranslationZ(liftedZ);
        bar.setOutlineAmbientShadowColor(liftedAmbient);
        bar.setOutlineSpotShadowColor(liftedSpot);
    }

    private void moveTo(boolean toRight, boolean animate) {
        cancelSlide();
        if (toRight == right) {
            animateToZero(bar.getTranslationX(), pages.getTranslationX(), animate);
            return;
        }
        float oldBar = bar.getLeft() + bar.getTranslationX();
        float oldPages = pages.getLeft() + pages.getTranslationX();
        right = toRight;
        saveSide();
        updateState();
        screen.bringChildToFront(toRight ? bar : pages);
        if (!animate || !ValueAnimator.areAnimatorsEnabled()) {
            bar.setTranslationX(0);
            pages.setTranslationX(0);
            drop();
            return;
        }
        screen.getViewTreeObserver().addOnPreDrawListener(pending = new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                if (pending != this) return true;
                pending = null;
                screen.getViewTreeObserver().removeOnPreDrawListener(this);
                startSlide(oldBar - bar.getLeft(), oldPages - pages.getLeft());
                return true;
            }
        });
    }

    private void animateToZero(float barFrom, float pagesFrom, boolean animate) {
        if (barFrom == 0 && pagesFrom == 0) {
            drop();
            return;
        }
        if (!animate || !ValueAnimator.areAnimatorsEnabled()) {
            drop();
            bar.setTranslationX(0);
            pages.setTranslationX(0);
            return;
        }
        startSlide(barFrom, pagesFrom);
    }

    private void startSlide(float barFrom, float pagesFrom) {
        lift(); // Stays above the pages on its way.
        bar.setTranslationX(barFrom);
        pages.setTranslationX(pagesFrom);
        ValueAnimator animation = ValueAnimator.ofFloat(1f, 0f);
        animation.setDuration(SLIDE_MS);
        animation.setInterpolator(SLIDE_EASE);
        animation.addUpdateListener(a -> {
            float left = (float) a.getAnimatedValue();
            bar.setTranslationX(barFrom * left);
            pages.setTranslationX(pagesFrom * left);
        });
        animation.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animator) {
                if (slide == animator) {
                    slide = null;
                    drop();
                    bar.setTranslationX(0);
                    pages.setTranslationX(0);
                }
            }
        });
        slide = animation;
        animation.start();
    }

    private void cancelSlide() {
        cancelPreview();
        if (slide != null) {
            ValueAnimator animation = slide;
            slide = null;
            animation.cancel();
        }
        if (pending != null) {
            screen.getViewTreeObserver().removeOnPreDrawListener(pending);
            pending = null;
        }
    }

    private void updateState() {
        if (handle != null) handle.setStateDescription(tr(right ? "오른쪽" : "왼쪽"));
    }

    private void saveSide() {
        if (getContext() instanceof Activity activity)
            activity.getPreferences(Activity.MODE_PRIVATE).edit().putBoolean("railRight", right).apply();
    }

    private float free() {
        if (bar == null || !(bar.getParent() instanceof View parent)) return 0f;
        int margin = bar.getLayoutParams() instanceof ViewGroup.MarginLayoutParams place ? place.bottomMargin : 0;
        return Math.max(0f, parent.getHeight() - parent.getPaddingBottom() - margin - bar.getBottom());
    }

    private void applyHeight() {
        if (bar != null) bar.setTranslationY(inside ? fraction * free() : 0f);
    }

    private void moveHeight(float to) {
        float free = free();
        if (bar == null || free <= 0) return;
        fraction = Math.max(0f, Math.min(1f, to));
        bar.setTranslationY(fraction * free);
        saveHeight();
    }

    private void saveHeight() {
        if (getContext() instanceof Activity activity)
            activity.getPreferences(Activity.MODE_PRIVATE).edit().putFloat("railHeight", fraction).apply();
    }

    private void showLabels(boolean show) {
        labels = show;
        bar.getLayoutParams().width = show ? getResources().getDimensionPixelSize(R.dimen.nav_label_width)
                : size + tabs.getPaddingLeft() + tabs.getPaddingRight();
        for (TextView item : items) {
            if (show) {
                var icon = item.getForeground();
                item.setForeground(null);
                icon.setBounds(0, 0, icon.getIntrinsicWidth(), icon.getIntrinsicHeight()); // The foreground had centered it.
                item.setCompoundDrawables(null, icon, null, null);
                item.setText(item.getContentDescription());
            } else iconOnly(item);
            LinearLayout.LayoutParams place = (LinearLayout.LayoutParams) item.getLayoutParams();
            place.width = -1;
            place.height = show ? -2 : size;
            place.weight = 0;
        }
        bar.requestLayout();
    }
}
