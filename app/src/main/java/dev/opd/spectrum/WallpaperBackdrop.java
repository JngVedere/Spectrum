package dev.opd.spectrum;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.WallpaperColors;
import android.app.WallpaperInfo;
import android.app.WallpaperManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.animation.PathInterpolator;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Renders a pre-blurred, disk- and memory-cached copy of the system wallpaper behind the UI so
 * startup never flashes black waiting for {@code windowShowWallpaper} and cross-window blur.
 */
final class WallpaperBackdrop {
    private static final int MAX_SIDE = 420;
    private static final int BLUR_RADIUS = 4;
    private static final long MORPH_DURATION_MS = 650L;
    private static final float OUTGOING_ZOOM = 0.06f;
    private static final float INCOMING_ZOOM = 0.08f;
    private static final String CACHE_VERSION = "v4";
    private static final String CACHE_FILE = "wallpaper_backdrop.jpg";
    private static final String PREFS = "backdrop";
    private static final String KEY_SIG = "sig";
    // Pick the newest unblurred system wallpaper (custom or ColorOS snapshot), falling back to SystemUI's cache.
    private static final String FETCH_SCRIPT =
            "best=; best_t=0\n"
            + "for p in /data/system/users/0/wallpaper /data/system/users/0/wallpaper_screenshot.png /data/system/users/0/wallpaper_orig; do\n"
            + "  [ -s \"$p\" ] || continue\n"
            + "  t=$(stat -c %Y \"$p\" 2>/dev/null || echo 0)\n"
            + "  if [ -z \"$best\" ] || [ \"$t\" -gt \"$best_t\" ]; then best=$p; best_t=$t; fi\n"
            + "done\n"
            + "[ -n \"$best\" ] || { [ -s /data/user_de/0/com.android.systemui/files/wallpaper/wallpaperCache.dat ] && best=/data/user_de/0/com.android.systemui/files/wallpaper/wallpaperCache.dat; }\n"
            + "[ -n \"$best\" ] && head -c 25165824 \"$best\"\n";

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean REFRESHING = new AtomicBoolean();
    private static volatile Bitmap memoryBitmap;

    private WallpaperBackdrop() {}

    /** Synchronously applies the best immediately available backdrop before the first frame draws. */
    static void attach(Activity activity, View target) {
        Bitmap bmp = memoryBitmap;
        if (bmp == null) {
            File cache = cacheFile(activity);
            if (cache.isFile()) {
                bmp = BitmapFactory.decodeFile(cache.getPath());
                if (bmp != null) memoryBitmap = bmp;
            }
        }
        if (bmp != null) {
            target.setBackground(new BackdropDrawable(bmp));
            return;
        }
        Drawable fallback = colorsFallback(activity);
        if (fallback != null) target.setBackground(fallback);
    }

    /** Refreshes the cached wallpaper in the background only if it is missing or the wallpaper changed. */
    static void refreshIfChanged(Activity activity, View target) {
        Context app = activity.getApplicationContext();
        String sig = signature(app);
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        File cache = cacheFile(app);
        if (sig.equals(prefs.getString(KEY_SIG, null)) && cache.isFile()) {
            if (memoryBitmap != null && target.getTag(R.id.opdPage) == null && !(target.getBackground() instanceof BackdropDrawable)) {
                target.setBackground(new BackdropDrawable(memoryBitmap));
            }
            return;
        }
        if (!REFRESHING.compareAndSet(false, true)) return;
        int wash = app.getColor(R.color.drawer_wash);
        IO.execute(() -> {
            try {
                Bitmap built = buildAndCache(app, cache, wash);
                if (built != null) {
                    memoryBitmap = built;
                    prefs.edit().putString(KEY_SIG, sig).apply();
                    target.post(() -> {
                        if (!activity.isDestroyed() && target.getTag(R.id.opdPage) == null) transition(target, new BackdropDrawable(built));
                    });
                }
            } finally {
                REFRESHING.set(false);
            }
        });
    }

    private static File cacheFile(Context context) {
        return new File(context.getNoBackupFilesDir(), CACHE_FILE);
    }

    private static String signature(Context context) {
        try {
            WallpaperManager wm = WallpaperManager.getInstance(context);
            int id = wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM);
            WallpaperInfo info = wm.getWallpaperInfo();
            String comp = info == null ? "" : info.getComponent().flattenToShortString();
            WallpaperColors colors = wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
            int c0 = 0, c1 = 0, c2 = 0;
            if (colors != null) {
                c0 = colors.getPrimaryColor().toArgb();
                c1 = colors.getSecondaryColor() == null ? c0 : colors.getSecondaryColor().toArgb();
                c2 = colors.getTertiaryColor() == null ? c1 : colors.getTertiaryColor().toArgb();
            }
            return formatSignature(id, comp, c0, c1, c2);
        } catch (RuntimeException ignored) {
            return CACHE_VERSION + ":unknown";
        }
    }

    static String formatSignature(int id, String component, int c0, int c1, int c2) {
        return CACHE_VERSION + ":" + id + ":" + (component == null ? "" : component)
                + ":" + Integer.toHexString(c0) + ":" + Integer.toHexString(c1) + ":" + Integer.toHexString(c2);
    }

    private static Drawable colorsFallback(Context context) {
        try {
            WallpaperColors colors = WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
            if (colors == null) return null;
            int wash = context.getColor(R.color.drawer_wash);
            int p = blend(colors.getPrimaryColor().toArgb(), wash);
            int s = blend(colors.getSecondaryColor() == null ? colors.getPrimaryColor().toArgb() : colors.getSecondaryColor().toArgb(), wash);
            int t = blend(colors.getTertiaryColor() == null ? colors.getPrimaryColor().toArgb() : colors.getTertiaryColor().toArgb(), wash);
            return new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{s, p, t});
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static Bitmap buildAndCache(Context app, File cache, int wash) {
        File raw = null;
        File staged = null;
        try {
            raw = File.createTempFile("wp_src", ".tmp", app.getCacheDir());
            if (!copyWallpaper(raw) || raw.length() == 0) return null;

            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(raw.getPath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, MAX_SIDE);
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap decoded = BitmapFactory.decodeFile(raw.getPath(), opts);
            if (decoded == null) return null;

            Bitmap small = scaleDown(decoded, MAX_SIDE);
            if (small != decoded) decoded.recycle();

            int w = small.getWidth(), h = small.getHeight();
            int[] pixels = new int[w * h];
            small.getPixels(pixels, 0, w, 0, 0, w, h);
            small.recycle();

            blurAndWash(pixels, w, h, BLUR_RADIUS, wash);
            Bitmap blurred = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888);

            staged = new File(cache.getParentFile(), CACHE_FILE + ".tmp");
            try (FileOutputStream out = new FileOutputStream(staged)) {
                blurred.compress(Bitmap.CompressFormat.JPEG, 90, out);
            }
            if (!staged.renameTo(cache)) {
                // Fallback if rename fails on an existing destination.
                cache.delete();
                staged.renameTo(cache);
            }
            return blurred;
        } catch (IOException | InterruptedException | RuntimeException ignored) {
            return null;
        } finally {
            if (raw != null) raw.delete();
            if (staged != null && staged.exists()) staged.delete();
        }
    }

    private static boolean copyWallpaper(File dst) throws IOException, InterruptedException {
        Process process = null;
        try {
            process = new ProcessBuilder("su", "-c", FETCH_SCRIPT).redirectOutput(dst).start();
            return process.waitFor(10, TimeUnit.SECONDS) && process.exitValue() == 0;
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
        }
    }

    static int computeSampleSize(int width, int height, int targetMax) {
        int longest = Math.max(width, height);
        int sample = 1;
        while (longest / (sample * 2) >= targetMax) sample *= 2;
        return sample;
    }

    private static Bitmap scaleDown(Bitmap src, int maxSide) {
        int w = src.getWidth(), h = src.getHeight();
        int longest = Math.max(w, h);
        if (longest <= maxSide) return src;
        int nw = Math.max(1, Math.round(w * (maxSide / (float) longest)));
        int nh = Math.max(1, Math.round(h * (maxSide / (float) longest)));
        return Bitmap.createScaledBitmap(src, nw, nh, true);
    }

    /** 3-pass separable box blur (Gaussian approximation) followed by a translucent color wash. */
    static void blurAndWash(int[] pixels, int w, int h, int radius, int washArgb) {
        if (w <= 0 || h <= 0 || pixels.length < w * h) return;
        int[] scratch = new int[w * h];
        if (radius > 0) {
            for (int pass = 0; pass < 3; pass++) {
                boxBlurH(pixels, scratch, w, h, radius);
                boxBlurV(scratch, pixels, w, h, radius);
            }
        }
        int a = (washArgb >>> 24) & 0xff;
        if (a == 0) return;
        int wr = (washArgb >>> 16) & 0xff;
        int wg = (washArgb >>> 8) & 0xff;
        int wb = washArgb & 0xff;
        int inv = 255 - a;
        for (int i = 0, n = w * h; i < n; i++) {
            int c = pixels[i];
            int r = (wr * a + ((c >>> 16) & 0xff) * inv + 127) / 255;
            int g = (wg * a + ((c >>> 8) & 0xff) * inv + 127) / 255;
            int b = (wb * a + (c & 0xff) * inv + 127) / 255;
            pixels[i] = 0xff000000 | (r << 16) | (g << 8) | b;
        }
    }

    private static int blend(int baseArgb, int overlayArgb) {
        int a = (overlayArgb >>> 24) & 0xff;
        int inv = 255 - a;
        int r = (((overlayArgb >>> 16) & 0xff) * a + ((baseArgb >>> 16) & 0xff) * inv + 127) / 255;
        int g = (((overlayArgb >>> 8) & 0xff) * a + ((baseArgb >>> 8) & 0xff) * inv + 127) / 255;
        int b = ((overlayArgb & 0xff) * a + (baseArgb & 0xff) * inv + 127) / 255;
        return 0xff000000 | (r << 16) | (g << 8) | b;
    }

    private static void boxBlurH(int[] src, int[] dst, int w, int h, int r) {
        int div = 2 * r + 1;
        int last = w - 1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            int first = src[row];
            int sr = ((first >>> 16) & 0xff) * (r + 1);
            int sg = ((first >>> 8) & 0xff) * (r + 1);
            int sb = (first & 0xff) * (r + 1);
            for (int x = 1; x <= r; x++) {
                int c = src[row + Math.min(x, last)];
                sr += (c >>> 16) & 0xff;
                sg += (c >>> 8) & 0xff;
                sb += c & 0xff;
            }
            for (int x = 0; x < w; x++) {
                dst[row + x] = 0xff000000
                        | (((sr + r) / div) << 16)
                        | (((sg + r) / div) << 8)
                        | ((sb + r) / div);
                int add = src[row + Math.min(x + r + 1, last)];
                int sub = src[row + Math.max(x - r, 0)];
                sr += ((add >>> 16) & 0xff) - ((sub >>> 16) & 0xff);
                sg += ((add >>> 8) & 0xff) - ((sub >>> 8) & 0xff);
                sb += (add & 0xff) - (sub & 0xff);
            }
        }
    }

    private static void boxBlurV(int[] src, int[] dst, int w, int h, int r) {
        int div = 2 * r + 1;
        int last = h - 1;
        for (int x = 0; x < w; x++) {
            int first = src[x];
            int sr = ((first >>> 16) & 0xff) * (r + 1);
            int sg = ((first >>> 8) & 0xff) * (r + 1);
            int sb = (first & 0xff) * (r + 1);
            for (int y = 1; y <= r; y++) {
                int c = src[Math.min(y, last) * w + x];
                sr += (c >>> 16) & 0xff;
                sg += (c >>> 8) & 0xff;
                sb += c & 0xff;
            }
            for (int y = 0; y < h; y++) {
                dst[y * w + x] = 0xff000000
                        | (((sr + r) / div) << 16)
                        | (((sg + r) / div) << 8)
                        | ((sb + r) / div);
                int add = src[Math.min(y + r + 1, last) * w + x];
                int sub = src[Math.max(y - r, 0) * w + x];
                sr += ((add >>> 16) & 0xff) - ((sub >>> 16) & 0xff);
                sg += ((add >>> 8) & 0xff) - ((sub >>> 8) & 0xff);
                sb += (add & 0xff) - (sub & 0xff);
            }
        }
    }

    /** Computes the center-cropped source rectangle (l, t, r, b) fitting {@code dstW x dstH}. */
    static int[] centerCropRect(int srcW, int srcH, int dstW, int dstH) {
        if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0) return new int[]{0, 0, srcW, srcH};
        if ((long) srcW * dstH > (long) dstW * srcH) {
            int cw = Math.max(1, (int) Math.round((double) srcH * dstW / dstH));
            int l = (srcW - cw) / 2;
            return new int[]{l, 0, l + cw, srcH};
        } else {
            int ch = Math.max(1, (int) Math.round((double) srcW * dstH / dstW));
            int t = (srcH - ch) / 2;
            return new int[]{0, t, srcW, t + ch};
        }
    }

    private static void transition(View target, BackdropDrawable next) {
        Drawable prev = target.getBackground();
        if (prev instanceof MorphDrawable running) {
            running.cancel();
            prev = running.to;
        }
        if (prev == null || !ValueAnimator.areAnimatorsEnabled() || !target.isAttachedToWindow()) {
            target.setBackground(next);
            return;
        }
        MorphDrawable morph = new MorphDrawable(prev, next);
        target.setBackground(morph);
        morph.start(target);
    }

    static float outgoingScale(float t) {
        float c = Math.max(0f, Math.min(1f, t));
        return 1f + OUTGOING_ZOOM * c;
    }

    static float incomingScale(float t) {
        float c = Math.max(0f, Math.min(1f, t));
        return 1f + INCOMING_ZOOM * (1f - c);
    }

    static int incomingAlpha(float t) {
        float c = Math.max(0f, Math.min(1f, t));
        return Math.round(255f * c);
    }

    private static final class MorphDrawable extends Drawable {
        private final Drawable from;
        final BackdropDrawable to;
        private ValueAnimator animator;
        private float progress;

        MorphDrawable(Drawable from, BackdropDrawable to) {
            this.from = from;
            this.to = to;
        }

        void start(View target) {
            animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(MORPH_DURATION_MS);
            animator.setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f));
            animator.addUpdateListener(a -> {
                progress = (float) a.getAnimatedValue();
                invalidateSelf();
            });
            animator.addListener(new AnimatorListenerAdapter() {
                private boolean cancelled;
                @Override public void onAnimationCancel(Animator animation) { cancelled = true; }
                @Override public void onAnimationEnd(Animator animation) {
                    if (!cancelled && target.getBackground() == MorphDrawable.this) {
                        to.setAlpha(255);
                        target.setBackground(to);
                    }
                }
            });
            animator.start();
        }

        void cancel() {
            if (animator != null) animator.cancel();
        }

        @Override protected void onBoundsChange(Rect bounds) {
            super.onBoundsChange(bounds);
            from.setBounds(bounds);
            to.setBounds(bounds);
        }

        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            if (b.isEmpty()) return;
            from.setBounds(b);
            to.setBounds(b);
            float cx = b.exactCenterX(), cy = b.exactCenterY();
            // Subtle opposing zoom + drift while crossfading so brightness stays steady with a soft morph feel.
            float drift = b.height() * 0.015f;
            int save = canvas.save();
            canvas.clipRect(b);
            float outScale = outgoingScale(progress);
            canvas.save();
            canvas.translate(0f, -drift * progress);
            canvas.scale(outScale, outScale, cx, cy);
            from.setAlpha(255);
            from.draw(canvas);
            canvas.restore();

            int alpha = incomingAlpha(progress);
            if (alpha > 0) {
                float inScale = incomingScale(progress);
                canvas.save();
                canvas.translate(0f, drift * (1f - progress));
                canvas.scale(inScale, inScale, cx, cy);
                to.setAlpha(alpha);
                to.draw(canvas);
                canvas.restore();
            }
            canvas.restoreToCount(save);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter colorFilter) {}
        @SuppressWarnings("deprecation")
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    private static final class BackdropDrawable extends Drawable {
        private final Bitmap bitmap;
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        private final Rect src = new Rect();

        BackdropDrawable(Bitmap bitmap) {
            this.bitmap = bitmap;
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty() || bitmap.isRecycled()) return;
            int[] r = centerCropRect(bitmap.getWidth(), bitmap.getHeight(), bounds.width(), bounds.height());
            src.set(r[0], r[1], r[2], r[3]);
            canvas.drawBitmap(bitmap, src, bounds, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter colorFilter) { paint.setColorFilter(colorFilter); }
        @SuppressWarnings("deprecation")
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }
}
