package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.ContentResolver;
import android.database.Cursor;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.fonts.Font;
import android.graphics.fonts.FontFamily;
import android.graphics.text.PositionedGlyphs;
import android.graphics.text.TextRunShaper;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

record FontPreview(byte[] data, Typeface typeface, boolean korean, String name) {
    private static final int MAX = 24 * 1024 * 1024;
    static final int MAX_NAME_LENGTH = 64;

    static FontPreview read(ContentResolver resolver, Uri uri) throws IOException {
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) throw new IOException(tr("문서 선택기에서 글꼴을 선택하세요."));
        byte[] bytes;
        try (InputStream stream = resolver.openInputStream(uri)) {
            if (stream == null) throw new IOException(tr("글꼴을 열 수 없습니다."));
            bytes = stream.readNBytes(MAX + 1);
        }
        if (bytes.length < 12 || bytes.length > MAX) throw new IOException(tr("24 MB 이하의 글꼴만 지원합니다."));
        int header = ByteBuffer.wrap(bytes).getInt();
        if (header != 0x00010000 && header != 0x4f54544f) throw new IOException(tr("단일 TTF 또는 OTF 파일이 필요합니다."));
        ByteBuffer buffer = ByteBuffer.allocateDirect(bytes.length);
        buffer.put(bytes).flip();
        Font font = new Font.Builder(buffer).build();
        Typeface face = new Typeface.CustomFallbackBuilder(new FontFamily.Builder(font).build()).build();
        Paint paint = new Paint();
        paint.setTypeface(face);
        if (!contains(font, paint, "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789")) {
            throw new IOException(tr("영문이나 숫자가 빠진 글꼴이라 쓸 수 없습니다. 시스템 글꼴은 바꾸지 않습니다."));
        }
        return new FontPreview(bytes, face, contains(font, paint, "가나다한글힣"), displayName(resolver, uri));
    }

    private static String displayName(ContentResolver resolver, Uri uri) {
        try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) return "";
            int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
            return column < 0 ? "" : sanitizeName(cursor.getString(column));
        } catch (RuntimeException unavailable) {
            return "";
        }
    }

    static String sanitizeName(String raw) {
        if (raw == null) return "";
        StringBuilder clean = new StringBuilder();
        for (int i = 0; i < raw.length() && clean.length() < MAX_NAME_LENGTH * 4; ) {
            int cp = raw.codePointAt(i);
            i += Character.charCount(cp);
            int type = Character.getType(cp);
            if (Character.isISOControl(cp) || type == Character.CONTROL || type == Character.FORMAT
                    || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR
                    || type == Character.SURROGATE) continue;
            if (clean.length() == 0 && Character.isWhitespace(cp)) continue;
            clean.appendCodePoint(cp);
        }
        String text = clean.toString().strip();
        if (text.isEmpty()) return "";
        int points = text.codePointCount(0, text.length());
        if (points <= MAX_NAME_LENGTH) return text;
        return text.substring(0, text.offsetByCodePoints(0, MAX_NAME_LENGTH - 1)).stripTrailing() + "…";
    }

    static String activeLabel(String name) {
        String clean = sanitizeName(name);
        return clean.isEmpty() ? tr("임시 글꼴 사용 중") : tr("임시 글꼴 사용 중 - %s", clean);
    }

    private static boolean contains(Font font, Paint paint, String text) {
        PositionedGlyphs run = TextRunShaper.shapeTextRun(text, 0, text.length(), 0, text.length(), 0, 0, false, paint);
        for (int i = 0; i < run.glyphCount(); i++) {
            if (run.getGlyphId(i) == 0 || run.getFont(i).getSourceIdentifier() != font.getSourceIdentifier()) return false;
        }
        return run.glyphCount() > 0;
    }
}
