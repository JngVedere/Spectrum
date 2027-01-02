package dev.opd.spectrum;

import android.content.Context;
import android.util.AttributeSet;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

public final class NavigationRail extends ScrollView {
    private final int size;
    private LinearLayout bar;
    private RadioGroup tabs;
    private final List<TextView> items = new ArrayList<>();
    private boolean labels;

    public NavigationRail(Context context, AttributeSet attrs) {
        super(context, attrs);
        size = getResources().getDimensionPixelSize(R.dimen.size_touch);
    }

    /** Stands the bar upright: the tabs scroll, the buttons below them stay in place. */
    void setupVertical(LinearLayout outer, RadioGroup group, LinearLayout fixed) {
        bar = outer;
        tabs = group;
        bar.setOrientation(LinearLayout.VERTICAL);
        setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1));
        tabs.setOrientation(RadioGroup.VERTICAL);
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
        showLabels(false);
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
