package dev.opd.spectrum;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.ScrollView;

/** The page runs on behind the status bar and fades out there; the bottom keeps the short fade. */
public final class PageScroll extends ScrollView {
    private final int fade = getResources().getDimensionPixelSize(R.dimen.space_xxl);

    public PageScroll(Context context, AttributeSet attrs) {
        super(context, attrs);
        setVerticalFadingEdgeEnabled(true);
        setFadingEdgeLength(fade);
    }

    void setStatusBar(int height) {
        View page = getChildAt(0);
        page.setPadding(page.getPaddingLeft(), height + getResources().getDimensionPixelSize(R.dimen.space_s), page.getPaddingRight(), page.getPaddingBottom());
        setFadingEdgeLength(height + fade); // Ends below the bar, so the clock stays readable over the text.
    }

    @Override protected float getBottomFadingEdgeStrength() {
        return Math.min(super.getBottomFadingEdgeStrength(), (float) fade / getVerticalFadingEdgeLength());
    }
}
