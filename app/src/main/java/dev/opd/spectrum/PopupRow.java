package dev.opd.spectrum;

import android.content.Context;
import android.util.AttributeSet;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;

/** A row of a popup's list. The list marks its choice as activated, which only sighted users would notice. */
public final class PopupRow extends LinearLayout {
    boolean choice, many;

    public PopupRow(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (!choice) return;
        info.setClassName((many ? CheckBox.class : RadioButton.class).getName());
        info.setCheckable(true);
        info.setChecked(isActivated());
    }
}
