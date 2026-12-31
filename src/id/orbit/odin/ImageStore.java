package id.orbit.odin;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.LruCache;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * High-FPS image cache: decodes covers off the UI thread at target resolution,
 * caches downsampled blurred backdrops, extracts dominant accent colors,
 * and computes smart top-biased cover crop Rects so box-art logos stay intact.
 */
public final class ImageStore {

    public interface ReadyListener {
        void onImageReady();
    }

    private final Context ctx;
    private final Prefs prefs;
    private final PackageManager pm;
    private final ReadyListener listener;
    private final ExecutorService pool = Executors.newFixedThreadPool(3);

    private final LruCache<String, Bitmap> coverCache;
    private final LruCache<String, Bitmap> iconCache;
    private final LruCache<String, Bitmap> backdropCache;
    private final Map<String, Integer> colorCache = new ConcurrentHashMap<>();
    private final Set<String> inflight = ConcurrentHashMap.newKeySet();

    public ImageStore(Context ctx, Prefs prefs, ReadyListener listener) {
        this.ctx = ctx.getApplicationContext();
        this.prefs = prefs;
        this.pm = ctx.getPackageManager();
        this.listener = listener;

        int maxMemKb = (int) (Runtime.getRuntime().maxMemory() / 1024L);
        int covBudget = Math.min(48 * 1024, Math.max(16 * 1024, maxMemKb / 4));
        coverCache = new LruCache<String, Bitmap>(covBudget) {
            @Override protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount() / 1024;
            }
        };
        iconCache = new LruCache<String, Bitmap>(8 * 1024) {
            @Override protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount() / 1024;
            }
        };
        backdropCache = new LruCache<String, Bitmap>(12 * 1024) {
            @Override protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount() / 1024;
            }
        };
    }

    public File coverFileFor(Models.GameEntry g) {
        return new File(prefs.coversDir(), g.coverKey() + ".jpg");
    }

    public void evict(Models.GameEntry g) {
        String k = g.coverKey();
        coverCache.remove(k);
        backdropCache.remove(k);
        colorCache.remove(k);
    }

    public void clearAll() {
        coverCache.evictAll();
        backdropCache.evictAll();
        colorCache.clear();
    }

    public void shutdown() {
        pool.shutdownNow();
    }

    /** Returns cached cover bitmap, or null and queues background decode if file exists. */
    public Bitmap getCover(Models.GameEntry g) {
        String k = g.coverKey();
        Bitmap b = coverCache.get(k);
        if (b != null && !b.isRecycled()) return b;
        File f = coverFileFor(g);
        if (!f.exists() || f.length() < 500) {
            g.hasCover = false;
            return null;
        }
        g.hasCover = true;
        String token = "cov:" + k;
        if (inflight.add(token)) {
            pool.submit(() -> {
                try {
                    Bitmap decoded = decodeSampled(f, 520, 720);
                    if (decoded != null) {
                        coverCache.put(k, decoded);
                        colorCache.put(k, extractDominantColor(decoded));
                        if (listener != null) listener.onImageReady();
                    }
                } finally {
                    inflight.remove(token);
                }
            });
        }
        return null;
    }

    /** Fast downscaled blurred backdrop (computed once off-thread for 60 FPS rendering!). */
    public Bitmap getBackdrop(Models.GameEntry g) {
        String k = g.coverKey();
        Bitmap b = backdropCache.get(k);
        if (b != null && !b.isRecycled()) return b;
        Bitmap cov = getCover(g);
        if (cov == null) return null;
        String token = "bg:" + k;
        if (inflight.add(token)) {
            pool.submit(() -> {
                try {
                    Bitmap small = Bitmap.createScaledBitmap(cov, 64, 36, true);
                    Bitmap blurred = fastBoxBlur(small, 3);
                    if (blurred != small) small.recycle();
                    backdropCache.put(k, blurred);
                    if (listener != null) listener.onImageReady();
                } catch (Exception ignored) {
                } finally {
                    inflight.remove(token);
                }
            });
        }
        return null;
    }

    /** Returns cached Android app icon, or loads off-thread. */
    public Bitmap getAppIcon(Models.GameEntry g) {
        if (g.pkg == null || g.pkg.isEmpty()) return null;
        Bitmap b = iconCache.get(g.pkg);
        if (b != null && !b.isRecycled()) return b;
        String token = "ico:" + g.pkg;
        if (inflight.add(token)) {
            pool.submit(() -> {
                try {
                    Drawable d = pm.getApplicationIcon(g.pkg);
                    Bitmap bmp = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(bmp);
                    d.setBounds(0, 0, 160, 160);
                    d.draw(c);
                    iconCache.put(g.pkg, bmp);
                    if (!colorCache.containsKey(g.coverKey())) {
                        colorCache.put(g.coverKey(), extractDominantColor(bmp));
                    }
                    if (listener != null) listener.onImageReady();
                } catch (Exception ignored) {
                } finally {
                    inflight.remove(token);
                }
            });
        }
        return null;
    }

    public int getDominantColor(Models.GameEntry g, int fallback) {
        Integer c = colorCache.get(g.coverKey());
        return c != null ? c : fallback;
    }

    /**
     * Computes source & destination rects according to Cover Fit mode:
     * - FIT_SMART: top-biased crop so game titles/logos near the top aren't cut off;
     *              if aspect ratio differs massively (e.g. wide banner in portrait card), gently letterboxes inside blurred bg.
     * - FIT_CONTAIN: full cover visible, centered with aspect preserved.
     * - FIT_FILL: classic center crop.
     */
    public static boolean computeRects(Bitmap bmp, RectF dest, int fitMode, Rect outSrc, RectF outDst) {
        int bw = bmp.getWidth();
        int bh = bmp.getHeight();
        float dw = dest.width();
        float dh = dest.height();
        if (bw <= 0 || bh <= 0 || dw <= 0 || dh <= 0) return false;

        float srcAspect = (float) bw / bh;
        float dstAspect = dw / dh;

        // If Smart mode & image is extremely mismatched (e.g. wide screenshot in tall portrait card), use Contain!
        boolean useContain = (fitMode == Prefs.FIT_CONTAIN)
                || (fitMode == Prefs.FIT_SMART && (srcAspect / dstAspect > 1.75f || dstAspect / srcAspect > 1.75f));

        if (useContain) {
            outSrc.set(0, 0, bw, bh);
            float scale = Math.min(dw / bw, dh / bh);
            float w = bw * scale;
            float h = bh * scale;
            float left = dest.left + (dw - w) * 0.5f;
            float top = dest.top + (dh - h) * 0.5f;
            outDst.set(left, top, left + w, top + h);
            return true; // caller may fill subtle backing behind letterboxed image
        }

        // Crop modes
        outDst.set(dest);
        if (srcAspect > dstAspect) {
            // Wider than card -> crop sides evenly
            int cropW = Math.round(bh * dstAspect);
            int left = Math.max(0, (bw - cropW) / 2);
            outSrc.set(left, 0, Math.min(bw, left + cropW), bh);
        } else {
            // Taller than card -> in SMART mode, bias toward top (18% from top instead of 50%) so titles aren't clipped
            int cropH = Math.round(bw / dstAspect);
            float bias = (fitMode == Prefs.FIT_SMART) ? 0.18f : 0.5f;
            int top = Math.max(0, Math.round((bh - cropH) * bias));
            if (top + cropH > bh) top = Math.max(0, bh - cropH);
            outSrc.set(0, top, bw, Math.min(bh, top + cropH));
        }
        return false;
    }

    public static Bitmap decodeSampled(File f, int reqW, int reqH) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            int sample = 1;
            int w = o.outWidth;
            int h = o.outHeight;
            if (w <= 0 || h <= 0) return null;
            while ((w / (sample * 2)) >= reqW && (h / (sample * 2)) >= reqH) {
                sample *= 2;
            }
            BitmapFactory.Options d = new BitmapFactory.Options();
            d.inSampleSize = sample;
            d.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), d);
        } catch (Exception e) {
            return null;
        }
    }

    private static int extractDominantColor(Bitmap bmp) {
        try {
            int w = bmp.getWidth();
            int h = bmp.getHeight();
            long rSum = 0, gSum = 0, bSum = 0, count = 0;
            float[] hsv = new float[3];
            int stepX = Math.max(1, w / 16);
            int stepY = Math.max(1, h / 16);
            for (int y = 0; y < h; y += stepY) {
                for (int x = 0; x < w; x += stepX) {
                    int px = bmp.getPixel(x, y);
                    if (Color.alpha(px) < 128) continue;
                    Color.colorToHSV(px, hsv);
                    // Prefer vibrant mid-brightness colors for accent harmony
                    if (hsv[2] < 0.2f || hsv[2] > 0.96f || hsv[1] < 0.15f) continue;
                    rSum += Color.red(px);
                    gSum += Color.green(px);
                    bSum += Color.blue(px);
                    count++;
                }
            }
            if (count == 0) return Color.parseColor("#FFD373");
            int col = Color.rgb((int) (rSum / count), (int) (gSum / count), (int) (bSum / count));
            Color.colorToHSV(col, hsv);
            // Boost slightly for crisp dark-UI contrast
            hsv[1] = Math.min(0.65f, Math.max(0.32f, hsv[1]));
            hsv[2] = Math.max(0.78f, Math.min(0.98f, hsv[2]));
            return Color.HSVToColor(hsv);
        } catch (Exception e) {
            return Color.parseColor("#FFD373");
        }
    }

    /** Tiny fast 2-pass box blur for downsampled backdrop bitmaps. */
    private static Bitmap fastBoxBlur(Bitmap src, int radius) {
        int w = src.getWidth();
        int h = src.getHeight();
        int[] pix = new int[w * h];
        int[] tmp = new int[w * h];
        src.getPixels(pix, 0, w, 0, 0, w, h);

        for (int pass = 0; pass < 2; pass++) {
            // Horizontal
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int r = 0, g = 0, b = 0, cnt = 0;
                    for (int k = -radius; k <= radius; k++) {
                        int nx = Math.max(0, Math.min(w - 1, x + k));
                        int c = pix[y * w + nx];
                        r += (c >> 16) & 255;
                        g += (c >> 8) & 255;
                        b += c & 255;
                        cnt++;
                    }
                    tmp[y * w + x] = 0xFF000000 | ((r / cnt) << 16) | ((g / cnt) << 8) | (b / cnt);
                }
            }
            // Vertical
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int r = 0, g = 0, b = 0, cnt = 0;
                    for (int k = -radius; k <= radius; k++) {
                        int ny = Math.max(0, Math.min(h - 1, y + k));
                        int c = tmp[ny * w + x];
                        r += (c >> 16) & 255;
                        g += (c >> 8) & 255;
                        b += c & 255;
                        cnt++;
                    }
                    pix[y * w + x] = 0xFF000000 | ((r / cnt) << 16) | ((g / cnt) << 8) | (b / cnt);
                }
            }
        }
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(pix, 0, w, 0, 0, w, h);
        return out;
    }
}
