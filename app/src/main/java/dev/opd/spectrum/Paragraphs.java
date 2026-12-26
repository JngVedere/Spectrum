package dev.opd.spectrum;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.LineHeightSpan;
import android.text.style.StyleSpan;

/** Long texts are written in lines: "# " starts a heading, "- " a bullet, the rest are paragraphs. Empty lines are optional. */
final class Paragraphs {
    private Paragraphs() {}

    private static final int TEXT = 0, HEADING = 1, BULLET = 2;

    private static int kind(CharSequence line) {
        return TextUtils.indexOf(line, "# ") == 0 ? HEADING : TextUtils.indexOf(line, "- ") == 0 || TextUtils.indexOf(line, "• ") == 0 ? BULLET : TEXT;
    }

    /** With space between the lines, as DESIGN.md describes. Spans in {@code text} stay. */
    static CharSequence of(Context c, CharSequence text) {
        SpannableStringBuilder all = new SpannableStringBuilder();
        int before = -1;
        for (int start = 0, end; start < text.length(); start = end + 1) {
            end = TextUtils.indexOf(text, '\n', start);
            if (end < 0) end = text.length();
            CharSequence line = text.subSequence(start, end);
            if (line.toString().isBlank()) continue;
            int kind = kind(line), from = all.length() + (before < 0 ? 0 : 1);
            if (before >= 0) all.append('\n');
            all.append(kind == TEXT ? line : line.subSequence(2, line.length()));
            if (kind == HEADING) {
                span(all, from, new StyleSpan(Typeface.BOLD));
                span(all, from, new ForegroundColorSpan(c.getColor(R.color.primary_text)));
            }
            if (kind == BULLET) span(all, from, new Bullet(size(c, R.dimen.space_m), size(c, R.dimen.space_xxs)));
            if (before >= 0) span(all, from, new Gap(size(c, kind == HEADING ? R.dimen.space_l
                    : before == HEADING ? R.dimen.space_xxs : before == BULLET && kind == BULLET ? R.dimen.space_xs : R.dimen.space_s)));
            before = kind;
        }
        return all;
    }

    /** For the Settings app, which draws plain text only. */
    static String plain(String text) {
        if (text == null) return null;
        StringBuilder all = new StringBuilder();
        int before = TEXT;
        for (String line : text.split("\n")) {
            int kind = line.startsWith("# ") ? HEADING : line.startsWith("- ") ? BULLET : TEXT;
            if (all.length() > 0) all.append(kind == HEADING || kind == TEXT && before == BULLET ? "\n\n" : "\n");
            before = kind;
            all.append(kind == HEADING ? line.substring(2) : kind == BULLET ? "• " + line.substring(2) : line);
        }
        return all.toString();
    }

    private static void span(SpannableStringBuilder all, int from, Object span) {
        all.setSpan(span, from, all.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static int size(Context c, int dimen) {
        return c.getResources().getDimensionPixelSize(dimen);
    }

    /** Android's own bullet sits in the middle of the line, so the space above the line would lift it. */
    private record Bullet(int width, int radius) implements LeadingMarginSpan {
        @Override public int getLeadingMargin(boolean first) { return width; }

        @Override public void drawLeadingMargin(Canvas canvas, Paint paint, int x, int side, int top, int baseline, int bottom,
                CharSequence text, int start, int end, boolean first, Layout layout) {
            if (start != ((Spanned) text).getSpanStart(this)) return;
            canvas.drawCircle(x + side * radius, baseline - paint.getTextSize() / 3, radius, paint);
        }
    }

    /** Space above the first line of a paragraph. The lines after it get the same metrics object, so it is put back. */
    private static final class Gap implements LineHeightSpan {
        private final int size;
        private int ascent, top;

        Gap(int size) { this.size = size; }

        @Override public void chooseHeight(CharSequence text, int start, int end, int spanTop, int lineTop, Paint.FontMetricsInt line) {
            if (start == ((Spanned) text).getSpanStart(this)) {
                ascent = line.ascent;
                top = line.top;
                line.ascent -= size;
                line.top -= size;
            } else if (line.ascent == ascent - size) {
                line.ascent = ascent;
                line.top = top;
            }
        }
    }
}
