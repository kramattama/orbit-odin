package id.orbit.odin;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.os.Environment;
import android.os.StatFs;
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.text.format.Formatter;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.widget.OverScroller;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * Dynamic, console-grade high-FPS Canvas renderer for Orbit 2.1 (1920x1080 Odin 2).
 * Features:
 * - Spring-physics card focus lift & overshoot + gliding focus ring
 * - Smooth cross-fading blurred backdrops & Hero entrance slide/fade
 * - Glossy diagonal sheen sweep on newly focused covers
 * - Gentle floating ambient orbit particles & orbiting logo satellite
 * - Sliding tab underline indicator & staggered panel row entrance
 * - Favorite heart burst ripple & animated loading shimmer
 * - Full respect for Dynamic / Minimal / Off motion settings
 */
public final class OrbitView extends View {

    public interface Host {
        Prefs prefs();
        ImageStore images();
        List<String> tabs();
        String currentTab();
        List<Models.GameEntry> items();
        int selectedPos();
        boolean isTabFocused();
        Models.Panel activePanel();
        Map<String, Models.SystemDef> systems();
        String bannerText();
        float bannerProgress();
        void onSelectTab(int index);
        void onSelectGame(int index, boolean launchIfSame);
        void onLaunchCurrent();
        void onToggleFav();
        void onOpenDetails();
        void onOpenSettings();
        void onOpenSearch();
        void onOpenSort();
        void onToggleGrid();
        void onPanelPick(int index);
        void onPanelBack();
        void onActionClick(String action);
    }

    private static final class Hit {
        final RectF r;
        final Runnable action;
        Hit(float l, float t, float ri, float b, Runnable a) {
            this.r = new RectF(l, t, ri, b);
            this.action = a;
        }
    }

    // Modular subsystems (Orbit 3.0)
    private final ParticleSystem particles = new ParticleSystem();
    private final ThemeEngine themeEngine = new ThemeEngine();
    private final OverScroller scroller;
    private VelocityTracker velocityTracker = null;
    private boolean flingActive = false;

    // QR Web Manager & Screenshot Gallery overlay state
    private String qrUrl = null;
    private boolean[][] qrMatrix = null;
    private List<java.io.File> galleryFiles = null;
    private int galleryIdx = 0;
    private Bitmap galleryBmp = null;
    private String galleryLoadedPath = "";
    private String customThemeLoaded = "";
    private boolean videoActive = false;

    // Cached screen shaders (eliminates per-frame GC pauses!)
    private Shader cachedScrimH = null;
    private Shader cachedScrimV = null;
    private int cachedShaderW = 0, cachedShaderH = 0, cachedShaderBg = 0;
    private boolean ecoActive = false;

    private final Host host;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint imgPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Rect srcRect = new Rect();
    private final RectF dstRect = new RectF();
    private final RectF tmpRect = new RectF();
    private final RectF clipRect = new RectF();
    private final RectF focusGlideRect = new RectF();
    private final RectF targetFocusRect = new RectF();
    private final Path clipPath = new Path();
    private final Path heartPath = new Path();
    private final List<Hit> hits = new ArrayList<>(64);

    private final Typeface bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD);
    private final Typeface normal = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    // Core animation clocks & state
    private float shelfScroll = 0f;
    private float gridScroll = 0f;
    private float scrollVel = 0f;
    private float panelAnim = 0f;
    private long panelOpenMs = 0L;
    private float viewModeAnim = 1f;
    private boolean lastGridMode = false;

    // Accent color smooth blend
    private int curAccent = Color.parseColor("#FFD373");
    private int targetAccent = Color.parseColor("#FFD373");

    // Backdrop & Hero transition state
    private String lastHeroId = null;
    private long heroChangeMs = 0L;
    private Bitmap prevBackdrop = null;
    private Bitmap curBackdropRef = null;
    private float backdropBlend = 1f;
    private float sheenProgress = 1f; // 0..1 diagonal sheen sweep

    // Tab indicator smooth glide
    private float tabIndX = -1f;
    private float tabIndW = 0f;

    // Focus spring & heart burst state
    private int lastSelPos = -1;
    private boolean hasFocusGlide = false;
    private float focusPop = 0f;     // damped spring impulse on selection change
    private float focusPopVel = 0f;
    private float favBurst = 1f;     // 0..1 expanding ring on favorite toggle
    private boolean lastFavState = false;
    private String lastFavId = null;

    private long lastFrameMs = 0L;
    private long bootMs = SystemClock.uptimeMillis();
    private boolean animating = false;

    // Cached header telemetry
    private long nextSysInfoMs = 0L;
    private String clockText = "12:00";
    private int batteryPct = 100;
    private boolean charging = false;
    private boolean wifiOn = false;
    private String storageText = "";

    private float touchDownX = 0f, touchDownY = 0f, lastDragY = 0f, lastDragX = 0f;
    private boolean touchDragged = false;
    private long lastInputMs = SystemClock.uptimeMillis();
    private Bitmap customWallpaper = null;
    private String loadedWallpaperPath = "";
    private boolean showInsights = false;
    private List<CoverSearch.Candidate> pickerItems = null;
    private int pickerAt = 0;
    private Models.Pick pickerSelect = null;
    private Runnable pickerClose = null;
    private Runnable pickerSearchAction = null;
    private int w = 1920, h = 1080;
    private float s = 1f;
    private Models.Panel shownPanel = null;
    private int bgBase, bgCard, bgPanel, inkMain, inkMuted;

    public OrbitView(Context ctx, Host host) {
        super(ctx);
        this.host = host;
        this.scroller = new OverScroller(ctx);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setDefaultFocusHighlightEnabled(false);
    }

    public boolean isGalleryOpen() { return galleryFiles != null && !galleryFiles.isEmpty(); }
    public void showGallery(List<java.io.File> files) {
        this.galleryFiles = files;
        this.galleryIdx = 0;
        this.galleryBmp = null;
        this.galleryLoadedPath = "";
        markUserActivity();
    }
    public void stepGallery(int dir) {
        if (galleryFiles == null || galleryFiles.isEmpty()) return;
        galleryIdx = (galleryIdx + dir + galleryFiles.size()) % galleryFiles.size();
        galleryLoadedPath = "";
        markUserActivity();
    }
    public void closeGallery() {
        galleryFiles = null;
        galleryBmp = null;
        galleryLoadedPath = "";
        markUserActivity();
    }
    public void setVideoActive(boolean active) {
        if (this.videoActive != active) {
            this.videoActive = active;
            invalidate();
        }
    }
    public void reloadCustomTheme() {
        customThemeLoaded = "__reload__";
        invalidate();
    }

    public boolean isQrOpen() { return qrUrl != null; }
    public void showQrOverlay(String url) {
        this.qrUrl = url;
        this.qrMatrix = (url != null && !url.isEmpty()) ? QrCode.encode(url) : null;
        markUserActivity();
    }
    public void hideQrOverlay() {
        this.qrUrl = null;
        this.qrMatrix = null;
        markUserActivity();
    }

    public void triggerRedraw() {
        postInvalidateOnAnimation();
    }

    public void markUserActivity() {
        lastInputMs = SystemClock.uptimeMillis();
        postInvalidateOnAnimation();
    }

    public void reloadWallpaper() {
        loadedWallpaperPath = "";
        customWallpaper = null;
        invalidate();
    }

    public boolean isInsightsOpen() { return showInsights; }
    public void setInsightsOpen(boolean open) {
        showInsights = open;
        markUserActivity();
    }

    public boolean isPickerOpen() { return pickerItems != null; }
    public int pickerAt() { return pickerAt; }
    public void setPickerAt(int i) {
        if (pickerItems == null || pickerItems.isEmpty()) return;
        pickerAt = Math.max(0, Math.min(pickerItems.size() - 1, i));
        markUserActivity();
    }
    public void setPickerSearchAction(Runnable r) { this.pickerSearchAction = r; }
    public void triggerPickerSearch() { if (pickerSearchAction != null) pickerSearchAction.run(); }
    public void showCoverPicker(List<CoverSearch.Candidate> items, Models.Pick onPick, Runnable onClose) {
        this.pickerItems = items;
        this.pickerAt = 0;
        this.pickerSelect = onPick;
        this.pickerClose = onClose;
        markUserActivity();
    }
    public void closeCoverPicker() {
        this.pickerItems = null;
        this.pickerSelect = null;
        if (pickerClose != null) { Runnable r = pickerClose; pickerClose = null; r.run(); }
        markUserActivity();
    }
    public void confirmCoverPicker() {
        if (pickerItems != null && pickerSelect != null && pickerAt >= 0 && pickerAt < pickerItems.size()) {
            Models.Pick pCb = pickerSelect;
            int idx = pickerAt;
            pickerItems = null;
            pickerSelect = null;
            pickerClose = null;
            pCb.pick(idx);
            markUserActivity();
        }
    }

    public void snapScroll() {
        shelfScroll = Math.max(0, host.selectedPos());
        gridScroll = 0f;
        hasFocusGlide = false;
        invalidate();
    }

    private void refreshThemeColors() {
        themeEngine.apply(host.prefs().getTheme());
        String ctPath = host.prefs().getCustomThemePath();
        if (ctPath != null && !ctPath.isEmpty()) {
            ThemeLoader.applyJson(new java.io.File(ctPath), themeEngine);
        }
        bgBase = themeEngine.bgBase;
        bgCard = themeEngine.bgCard;
        bgPanel = themeEngine.bgPanel;
        inkMain = themeEngine.inkMain;
        inkMuted = themeEngine.inkMuted;

        String mode = host.prefs().getAccentMode();
        if ("dynamic".equals(mode)) {
            List<Models.GameEntry> items = host.items();
            int pos = host.selectedPos();
            if (pos >= 0 && pos < items.size()) {
                targetAccent = host.images().getDominantColor(items.get(pos), themeEngine.defaultAccent);
            } else {
                targetAccent = themeEngine.defaultAccent;
            }
        } else {
            try {
                targetAccent = Color.parseColor(mode);
            } catch (Exception e) {
                targetAccent = themeEngine.defaultAccent;
            }
        }
    }

    private void refreshTelemetryIfNeeded(long nowMs) {
        if (nowMs < nextSysInfoMs) return;
        nextSysInfoMs = nowMs + 15_000L;
        try {
            String fmt = DateFormat.is24HourFormat(getContext()) ? "HH:mm" : "h:mm";
            clockText = DateFormat.format(fmt, new Date()).toString();
        } catch (Exception ignored) {}
        try {
            BatteryManager bm = (BatteryManager) getContext().getSystemService(Context.BATTERY_SERVICE);
            if (bm != null) {
                int cap = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                if (cap >= 0 && cap <= 100) batteryPct = cap;
                charging = bm.isCharging();
            }
        } catch (Exception ignored) {}
        try {
            ConnectivityManager cm = (ConnectivityManager) getContext().getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null && cm.getActiveNetwork() != null) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
                wifiOn = nc != null && (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                        || nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
            } else {
                wifiOn = false;
            }
        } catch (Exception ignored) {}
        try {
            StatFs sf = new StatFs(Environment.getExternalStorageDirectory().getPath());
            storageText = shortBytes(sf.getAvailableBytes());
        } catch (Exception ignored) {
            storageText = "";
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        w = getWidth();
        h = getHeight();
        if (w <= 0 || h <= 0) return;
        s = Math.min(w / 1920f, h / 1080f);
        hits.clear();

        long now = SystemClock.uptimeMillis();
        float dt = (lastFrameMs == 0L) ? 0.016f : Math.min(0.05f, (now - lastFrameMs) / 1000f);
        lastFrameMs = now;
        float timeSec = (now - bootMs) / 1000f;

        refreshTelemetryIfNeeded(now);
        refreshThemeColors();

        int motion = host.prefs().getMotionMode();
        int ecoPref = host.prefs().getEcoMode(); // 0 auto <=20%, 1 always on, 2 off
        ecoActive = (ecoPref == 1) || (ecoPref == 0 && batteryPct <= 20 && !charging);
        boolean idleSleeping = host.prefs().isIdleSaver() && (now - lastInputMs > 25_000L);
        boolean dynamic = !ecoActive && (motion == Prefs.MOTION_DYNAMIC) && !idleSleeping;
        boolean animate = (motion != Prefs.MOTION_OFF);
        // Snappier, lighter lerp curves (zero sluggish trailing!)
        float lerp = !animate ? 1f
                : (ecoActive || motion == Prefs.MOTION_MINIMAL ? Math.min(1f, dt * 24f) : Math.min(1f, dt * 18f));
        animating = dynamic;

        // Smooth accent color transition
        if (curAccent != targetAccent) {
            curAccent = lerpColor(curAccent, targetAccent, lerp);
            if (colorDist(curAccent, targetAccent) < 5) curAccent = targetAccent;
            else animating = true;
        }

        List<Models.GameEntry> items = host.items();
        int pos = Math.max(0, Math.min(Math.max(0, items.size() - 1), host.selectedPos()));
        Models.GameEntry cur = items.isEmpty() ? null : items.get(pos);

        // Detect game change -> fire spring pop, Hero slide/fade, and sheen sweep!
        String curId = cur != null ? cur.id : null;
        if ((curId != null && !curId.equals(lastHeroId)) || pos != lastSelPos) {
            lastHeroId = curId;
            lastSelPos = pos;
            heroChangeMs = now;
            if (animate) {
                focusPopVel = 2.6f; // snappy spring kick
                sheenProgress = 0f;
                animating = true;
            }
        }

        // Detect favorite toggle -> heart burst ripple!
        if (cur != null) {
            if (cur.id.equals(lastFavId) && cur.favorite != lastFavState && cur.favorite && animate) {
                favBurst = 0f;
                animating = true;
            }
            lastFavId = cur.id;
            lastFavState = cur.favorite;
        }

        // Advance damped spring impulse (snappy & crisp!)
        if (animate && !ecoActive && (Math.abs(focusPop) > 0.002f || Math.abs(focusPopVel) > 0.01f)) {
            float k = 380f, damp = 27f;
            float acc = -k * focusPop - damp * focusPopVel;
            focusPopVel += acc * dt;
            focusPop += focusPopVel * dt;
            animating = true;
        } else {
            focusPop = 0f;
            focusPopVel = 0f;
        }

        // Advance sheen sweep (fast crisp flash 0 -> 1 in ~0.36s)
        if (dynamic && sheenProgress < 1f) {
            sheenProgress = Math.min(1f, sheenProgress + dt * 2.8f);
            animating = true;
        } else if (!dynamic) {
            sheenProgress = 1f;
        }

        // Advance favorite burst (0 -> 1 in ~0.32s)
        if (animate && favBurst < 1f) {
            favBurst = Math.min(1f, favBurst + dt * 3.1f);
            animating = true;
        }

        // Detect grid/shelf toggle -> crisp snappy fade/scale transition
        boolean grid = host.prefs().isGridView();
        if (grid != lastGridMode) {
            lastGridMode = grid;
            viewModeAnim = animate ? 0f : 1f;
            hasFocusGlide = false;
        }
        if (viewModeAnim < 1f) {
            viewModeAnim = Math.min(1f, viewModeAnim + dt * 7.8f);
            animating = true;
        }

        // Snappy panel slide
        Models.Panel targetPanel = host.activePanel();
        if (targetPanel != null && shownPanel != targetPanel) {
            if (shownPanel == null) panelOpenMs = now;
            shownPanel = targetPanel;
        }
        float panelGoal = (targetPanel != null) ? 1f : 0f;
        if (Math.abs(panelAnim - panelGoal) > 0.005f) {
            panelAnim += (panelGoal - panelAnim) * Math.min(1f, dt * 19f);
            animating = true;
        } else {
            panelAnim = panelGoal;
            if (targetPanel == null) shownPanel = null;
        }

        // Ultra-snappy Hero entrance (190ms!)
        float heroT = !animate ? 1f : easeOutCubic(Math.min(1f, (now - heroChangeMs) / 190f));
        if (heroT < 1f) animating = true;

        // 1. Background, Cross-Fading Blurred Backdrop, & Ambient Orbit Particles
        drawBackground(c, cur, dt, timeSec, dynamic, animate);

        // 2. Top Header Bar with Orbiting Logo & Gliding Tab Indicator
        drawHeader(c, timeSec, dynamic, lerp);

        // 3. Body (Grid or Shelf+Hero) with view switch transition
        float vmE = easeOutCubic(viewModeAnim);
        c.save();
        if (vmE < 1f) {
            float sc = 0.965f + 0.035f * vmE;
            c.scale(sc, sc, w * 0.5f, h * 0.55f);
        }
        if (items.isEmpty()) {
            drawEmptyState(c);
        } else if (grid) {
            drawGrid(c, items, pos, lerp, timeSec, dynamic, now);
        } else {
            drawHero(c, cur, pos, items.size(), heroT, timeSec, dynamic);
            drawShelf(c, items, pos, lerp, timeSec, dynamic, now);
        }
        c.restore();

        // 4. Footer hints
        drawFooter(c, grid, cur);

        // 5. Banner / Batch Scrape progress pill
        drawBanner(c, timeSec);

        // 6. Slide-over Panel with staggered row slide-in
        if (shownPanel != null && panelAnim > 0.01f) {
            drawPanel(c, shownPanel, easeOutCubic(panelAnim), now, animate);
        }

        // 7. Playtime Insights overlay
        if (showInsights) {
            drawInsightsOverlay(c);
        }

        // 8. In-App Cover Picker overlay
        if (pickerItems != null) {
            drawCoverPickerOverlay(c);
        }

        // 9. Scannable Wi-Fi Web Manager QR overlay
        if (qrUrl != null && qrMatrix != null) {
            drawQrOverlay(c);
        }

        // 10. Screenshot Gallery slideshow overlay
        if (galleryFiles != null && !galleryFiles.isEmpty()) {
            drawGalleryOverlay(c);
        }

        // Advance OverScroller touch momentum fling
        if (flingActive && scroller.computeScrollOffset()) {
            if (host.prefs().isGridView()) {
                gridScroll = Math.max(0f, scroller.getCurrY());
            } else {
                shelfScroll = Math.max(0f, Math.min(Math.max(0, items.size() - 1), scroller.getCurrX() / (220f * s)));
            }
            animating = true;
        } else {
            flingActive = false;
        }

        if (animating) {
            postInvalidateOnAnimation();
        }
    }

    private void drawBackground(Canvas c, Models.GameEntry cur, float dt, float timeSec, boolean dynamic, boolean animate) {
        if (videoActive) {
            // Keep center transparent so underlying muted .mp4 TextureView shines through!
            c.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR);
        } else {
            c.drawColor(bgBase);
        }

        // Custom wallpaper (if configured) takes priority behind dim scrim
        String wpPath = host.prefs().getWallpaperPath();
        if (!videoActive && !wpPath.equals(loadedWallpaperPath)) {
            loadedWallpaperPath = wpPath;
            customWallpaper = null;
            if (!wpPath.isEmpty()) {
                customWallpaper = ImageStore.decodeSampled(new java.io.File(wpPath), 1280, 720);
            }
        }
        if (!videoActive && customWallpaper != null && !customWallpaper.isRecycled()) {
            imgPaint.setAlpha(Math.max(40, 255 - host.prefs().getWallpaperDim()));
            dstRect.set(0, 0, w, h);
            c.drawBitmap(customWallpaper, null, dstRect, imgPaint);
            imgPaint.setAlpha(255);
        } else if (!videoActive && cur != null && host.prefs().isBackdropEnabled()) {
            Bitmap bg = host.images().getBackdrop(cur);
            if (bg != curBackdropRef && bg != null && !bg.isRecycled()) {
                prevBackdrop = curBackdropRef;
                curBackdropRef = bg;
                backdropBlend = animate ? 0f : 1f;
            }
            if (backdropBlend < 1f) {
                backdropBlend = Math.min(1f, backdropBlend + dt * 2.8f);
                animating = true;
            }
            dstRect.set(-20f * s, -20f * s, w + 20f * s, h + 20f * s);
            if (dynamic) {
                // Subtle parallax breathe on backdrop
                float px = (float) Math.sin(timeSec * 0.35f) * 14f * s;
                float py = (float) Math.cos(timeSec * 0.27f) * 9f * s;
                dstRect.offset(px, py);
            }
            if (prevBackdrop != null && !prevBackdrop.isRecycled() && backdropBlend < 1f) {
                imgPaint.setAlpha(Math.round(122 * (1f - backdropBlend)));
                c.drawBitmap(prevBackdrop, null, dstRect, imgPaint);
            }
            if (curBackdropRef != null && !curBackdropRef.isRecycled()) {
                imgPaint.setAlpha(Math.round(122 * backdropBlend));
                c.drawBitmap(curBackdropRef, null, dstRect, imgPaint);
            }
            imgPaint.setAlpha(255);
        }

        // Dynamic breathing radial glow on hero art corner
        float pulse = dynamic ? (0.85f + 0.15f * (float) Math.sin(timeSec * 1.4f)) : 1f;
        float glowX = w * 0.78f + (dynamic ? (float) Math.sin(timeSec * 0.45f) * 40f * s : 0f);
        float glowY = h * 0.29f + (dynamic ? (float) Math.cos(timeSec * 0.38f) * 28f * s : 0f);
        p.setShader(new RadialGradient(glowX, glowY, w * 0.56f,
                withAlpha(curAccent, Math.round(52 * pulse)), withAlpha(bgBase, 0), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);

        // Cached readability scrims (zero per-frame allocation!)
        if (cachedScrimH == null || cachedShaderW != w || cachedShaderH != h || cachedShaderBg != bgBase) {
            cachedShaderW = w;
            cachedShaderH = h;
            cachedShaderBg = bgBase;
            cachedScrimH = new LinearGradient(0, 0, w, 0,
                    withAlpha(bgBase, themeEngine.scrimLeftAlpha),
                    withAlpha(bgBase, themeEngine.scrimRightAlpha), Shader.TileMode.CLAMP);
            cachedScrimV = new LinearGradient(0, h * 0.35f, 0, h,
                    withAlpha(bgBase, 0), withAlpha(bgBase, 240), Shader.TileMode.CLAMP);
        }
        p.setShader(cachedScrimH);
        c.drawRect(0, 0, w, h, p);
        p.setShader(cachedScrimV);
        c.drawRect(0, h * 0.35f, w, h, p);
        p.setShader(null);

        if (dynamic) {
            particles.updateAndDraw(c, p, w, h, s, dt, timeSec, scrollVel, curAccent, themeEngine.isLight);
            scrollVel *= 0.85f;
        }
    }

    private void drawHeader(Canvas c, float timeSec, boolean dynamic, float lerp) {
        float barH = 104f * s;
        float padX = 56f * s;
        float cy = 54f * s;

        // Animated Orbit Logo icon (satellite orbits around the ring!)
        float lr = 19f * s;
        float lx = padX + lr;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(4.5f * s);
        p.setColor(curAccent);
        c.drawCircle(lx, cy, lr, p);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(lx - lr * 1.15f, cy + lr * 0.9f, lx + lr * 1.15f, cy - lr * 0.9f, p);
        p.setStyle(Paint.Style.FILL);
        float satAngle = dynamic ? (timeSec * 0.72f - 0.75f) : -0.75f;
        float sx = lx + (float) Math.cos(satAngle) * (lr * 1.32f);
        float sy = cy + (float) Math.sin(satAngle) * (lr * 0.78f);
        // Subtle glow halo behind satellite
        p.setColor(withAlpha(curAccent, 90));
        c.drawCircle(sx, sy, 8.2f * s, p);
        p.setColor(0xFFFFF6DC);
        c.drawCircle(sx, sy, 4.2f * s, p);

        // Wordmark
        p.setTypeface(bold);
        p.setTextSize(30f * s);
        p.setColor(inkMain);
        float wmX = lx + lr + 20f * s;
        c.drawText("ORBIT", wmX, cy + 10f * s, p);

        // Right-hand telemetry
        float rx = w - padX;
        float menuW = 54f * s;
        rx -= menuW * 0.5f;
        drawIconMenu(c, rx, cy, 18f * s, inkMain);
        hits.add(new Hit(rx - 30f * s, 12f * s, rx + 30f * s, barH, host::onOpenSettings));
        rx -= 58f * s;

        p.setTypeface(bold);
        p.setTextSize(26f * s);
        p.setColor(inkMain);
        float clockW = p.measureText(clockText);
        rx -= clockW;
        c.drawText(clockText, rx, cy + 9f * s, p);
        rx -= 28f * s;

        p.setTypeface(medium);
        p.setTextSize(21f * s);
        p.setColor(batteryPct <= 15 && !charging ? 0xFFFF7A70 : inkMuted);
        String bStr = batteryPct + "%";
        float bStrW = p.measureText(bStr);
        rx -= bStrW;
        c.drawText(bStr, rx, cy + 7f * s, p);
        rx -= 12f * s;
        float bw = 38f * s, bh = 19f * s;
        rx -= bw;
        drawBattery(c, rx, cy - bh * 0.5f, bw, bh, batteryPct, charging);
        rx -= 24f * s;

        if (ecoActive) {
            p.setTypeface(bold);
            p.setTextSize(15f * s);
            float ew = p.measureText("ECO") + 14f * s;
            rx -= ew;
            p.setColor(0x5578FFD2);
            tmpRect.set(rx, cy - 13f * s, rx + ew, cy + 13f * s);
            c.drawRoundRect(tmpRect, 8f * s, 8f * s, p);
            p.setColor(0xFF78FFD2);
            c.drawText("ECO", rx + 7f * s, cy + 5.5f * s, p);
            rx -= 16f * s;
        }

        drawWifiIcon(c, rx - 14f * s, cy + 6f * s, 14f * s, wifiOn ? curAccent : withAlpha(inkMuted, 90));
        rx -= 44f * s;

        if (host.prefs().isShowStorage() && !storageText.isEmpty()) {
            p.setTypeface(normal);
            p.setTextSize(19f * s);
            p.setColor(inkMuted);
            float sw = p.measureText(storageText);
            rx -= sw;
            c.drawText(storageText, rx, cy + 7f * s, p);
            rx -= 26f * s;
        }

        drawSearchIcon(c, rx - 14f * s, cy, 13f * s, inkMain);
        hits.add(new Hit(rx - 40f * s, 12f * s, rx + 12f * s, barH, host::onOpenSearch));
        rx -= 68f * s;

        // Tabs bar
        float tabLeft = wmX + p.measureText("ORBIT") + 78f * s;
        float tabRight = rx - 18f * s;
        drawKeyPill(c, tabLeft, cy, "L1", inkMuted, 20f * s);
        float tabsStart = tabLeft + 62f * s;
        float tabsEnd = tabRight - 64f * s;
        drawKeyPill(c, tabsEnd + 36f * s, cy, "R1", inkMuted, 20f * s);

        List<String> tabs = host.tabs();
        String activeTab = host.currentTab();
        int activeIdx = Math.max(0, tabs.indexOf(activeTab));

        float[] tw = new float[tabs.size()];
        float gap = 28f * s;
        float totalW = 0f;
        p.setTextSize(24f * s);
        for (int i = 0; i < tabs.size(); i++) {
            String lbl = Strings.tabLabel(tabs.get(i));
            p.setTypeface(i == activeIdx ? bold : medium);
            tw[i] = p.measureText(lbl);
            totalW += tw[i] + (i == 0 ? 0 : gap);
        }

        float availW = Math.max(120f * s, tabsEnd - tabsStart);
        float offsetX = 0f;
        if (totalW > availW) {
            float activeCenter = 0f;
            for (int i = 0; i < activeIdx; i++) activeCenter += tw[i] + gap;
            activeCenter += tw[activeIdx] * 0.5f;
            offsetX = Math.max(0f, Math.min(totalW - availW, activeCenter - availW * 0.5f));
        }

        c.save();
        c.clipRect(tabsStart, 0, tabsEnd, barH);
        float tx = tabsStart - offsetX;
        float targetIndX = tabsStart;
        float targetIndW = 40f * s;
        for (int i = 0; i < tabs.size(); i++) {
            String lbl = Strings.tabLabel(tabs.get(i));
            boolean isAct = (i == activeIdx);
            p.setTypeface(isAct ? bold : medium);
            p.setTextSize(24f * s);
            p.setColor(isAct ? (host.isTabFocused() ? curAccent : inkMain) : inkMuted);
            if (isAct) {
                targetIndX = tx;
                targetIndW = tw[i];
            }
            if (tx + tw[i] >= tabsStart - 10 && tx <= tabsEnd + 10) {
                c.drawText(lbl, tx, cy + 9f * s, p);
                final int idx = i;
                hits.add(new Hit(Math.max(tabsStart, tx - 14f * s), 12f * s, Math.min(tabsEnd, tx + tw[i] + 14f * s), barH,
                        () -> host.onSelectTab(idx)));
            }
            tx += tw[i] + gap;
        }

        // Gliding animated tab underline (ultra-snappy!)
        if (tabIndX < 0f) {
            tabIndX = targetIndX;
            tabIndW = targetIndW;
        } else {
            tabIndX += (targetIndX - tabIndX) * Math.min(1f, lerp * 2.1f);
            tabIndW += (targetIndW - tabIndW) * Math.min(1f, lerp * 2.1f);
            if (Math.abs(tabIndX - targetIndX) > 0.5f) animating = true;
        }
        p.setColor(curAccent);
        tmpRect.set(tabIndX, cy + 20f * s, tabIndX + tabIndW, cy + 25f * s);
        c.drawRoundRect(tmpRect, 3f * s, 3f * s, p);
        c.restore();

        if (totalW > availW) {
            p.setTypeface(bold);
            p.setTextSize(22f * s);
            p.setColor(withAlpha(curAccent, 210));
            if (offsetX > 4f) c.drawText("‹", tabsStart - 16f * s, cy + 8f * s, p);
            if (offsetX < totalW - availW - 4f) c.drawText("›", tabsEnd + 4f * s, cy + 8f * s, p);
        }
    }

    private void drawHero(Canvas c, Models.GameEntry cur, int pos, int total, float heroT, float timeSec, boolean dynamic) {
        if (cur == null) return;
        float fs = host.prefs().getFontScale();
        int layout = host.prefs().getHeroLayout();
        float left = 64f * s;
        float floatY = dynamic ? (float) Math.sin(timeSec * 1.65f) * 6.5f * s : 0f;
        float slideY = (1f - heroT) * 26f * s;

        float rightArtW, rightArtH, artX, artY, maxTextW, y;
        if (layout == ThemeEngine.LAYOUT_COMPACT) {
            // Compact Split: large vertical cover on LEFT, rich info stack on RIGHT!
            rightArtW = 290f * s;
            rightArtH = 395f * s;
            artX = left;
            artY = 148f * s + floatY + (1f - heroT) * 16f * s;
            left = artX + rightArtW + 58f * s;
            maxTextW = w - left - 76f * s;
            y = 208f * s + slideY;
        } else if (layout == ThemeEngine.LAYOUT_CINEMATIC) {
            // Cinematic: oversized right art blended wide, sleek lower-left title!
            rightArtW = 540f * s;
            rightArtH = 440f * s;
            artX = w - 70f * s - rightArtW;
            artY = 130f * s + floatY * 0.7f;
            maxTextW = Math.max(420f * s, artX - left - 36f * s);
            y = 250f * s + slideY;
        } else {
            // Classic Shelf
            rightArtW = 310f * s;
            rightArtH = 420f * s;
            artX = w - 110f * s - rightArtW;
            artY = 148f * s + floatY + (1f - heroT) * 20f * s;
            maxTextW = artX - left - 64f * s;
            y = 212f * s + slideY;
        }

        // Hero Cover with breathing glow + scale pop + glossy sheen sweep!
        float heroScale = 0.96f + 0.04f * heroT + (dynamic ? focusPop * 0.03f : 0f);
        float hw = rightArtW * heroScale;
        float hh = rightArtH * heroScale;
        float hx = artX - (hw - rightArtW) * 0.5f;
        float hy = artY - (hh - rightArtH) * 0.5f;
        float glowAlpha = dynamic ? (58 + 26 * (float) Math.sin(timeSec * 1.8f)) : 62;
        drawRoundedShadow(c, hx, hy, hw, hh, 24f * s, withAlpha(curAccent, Math.round(glowAlpha)));
        tmpRect.set(hx, hy, hx + hw, hy + hh);
        drawGameArt(c, cur, tmpRect, 22f * s, false, dynamic ? sheenProgress : 1f, timeSec);

        // Text area with larger, crisp typography
        int tAlpha = Math.round(255 * Math.max(0.15f, heroT));

        String kicker = cur.system.toUpperCase();
        if (cur.metaSource != null && !cur.metaSource.isEmpty()) {
            kicker += "   ·   " + cur.metaSource.toUpperCase();
        }
        p.setTypeface(bold);
        p.setTextSize(21f * s);
        p.setColor(withAlpha(curAccent, tAlpha));
        c.drawText(kicker, left, y, p);
        y += 18f * s;

        p.setTypeface(bold);
        p.setTextSize(64f * s);
        p.setColor(withAlpha(inkMain, tAlpha));
        List<String> titleLines = wrapText(cur.title, maxTextW, 2, p);
        for (String line : titleLines) {
            y += 66f * s;
            c.drawText(line, left, y, p);
        }

        // Metadata pills
        y += 38f * s;
        float mx = left;
        if (cur.size > 0) mx = drawMetaChip(c, mx, y, Formatter.formatShortFileSize(getContext(), cur.size), withAlpha(themeEngine.isLight ? 0xFF000000 : 0xFFFFFFFF, Math.round(32 * heroT)), withAlpha(inkMuted, tAlpha));
        if (cur.year != null && !cur.year.isEmpty()) mx = drawMetaChip(c, mx, y, cur.year, withAlpha(themeEngine.isLight ? 0xFF000000 : 0xFFFFFFFF, Math.round(32 * heroT)), withAlpha(inkMuted, tAlpha));
        if (cur.genre != null && !cur.genre.isEmpty()) mx = drawMetaChip(c, mx, y, cur.genre, withAlpha(themeEngine.isLight ? 0xFF000000 : 0xFFFFFFFF, Math.round(32 * heroT)), withAlpha(inkMuted, tAlpha));
        if (cur.versions != null && cur.versions.size() > 1) mx = drawMetaChip(c, mx, y, cur.versions.size() + "v", withAlpha(curAccent, Math.round(52 * heroT)), withAlpha(curAccent, tAlpha));
        if (cur.plays > 0) {
            String pText = cur.plays == 1 ? Strings.t("play_single") : (cur.plays + Strings.t("plays_suffix"));
            mx = drawMetaChip(c, mx, y, pText, withAlpha(0xFFFFFFFF, Math.round(36 * heroT)), withAlpha(inkMuted, tAlpha));
        }
        if (cur.playtimeMs >= 60_000L) {
            mx = drawMetaChip(c, mx, y, Strings.t("total_time") + Strings.formatDuration(cur.playtimeMs), withAlpha(0xFFFFFFFF, Math.round(36 * heroT)), withAlpha(curAccent, tAlpha));
        }
        if (cur.isDuplicate) {
            mx = drawMetaChip(c, mx, y, Strings.t("dup_badge"), withAlpha(0xFFFF6B6B, Math.round(85 * heroT)), withAlpha(0xFFFFB4B4, tAlpha));
        }
        if (cur.missingRom) {
            mx = drawMetaChip(c, mx, y, "! ROM", withAlpha(0xFFFF9F43, Math.round(95 * heroT)), withAlpha(0xFFFFE0B2, tAlpha));
        }
        if (cur.raBadge != null && !cur.raBadge.isEmpty()) {
            mx = drawMetaChip(c, mx, y, "★ " + cur.raBadge, withAlpha(curAccent, Math.round(52 * heroT)), withAlpha(curAccent, tAlpha));
        }
        if (cur.favorite) {
            mx = drawMetaChip(c, mx, y, "♥ " + Strings.t("tab_fav"), withAlpha(curAccent, Math.round(45 * heroT)), withAlpha(curAccent, tAlpha));
        }

        // Description (larger & easier to read!)
        y += 52f * s;
        String desc = (cur.desc != null && !cur.desc.trim().isEmpty()) ? cur.desc.trim() : Strings.t("no_desc");
        p.setTypeface(normal);
        p.setTextSize(26f * s * fs);
        p.setColor(withAlpha(inkMuted, Math.round(235 * heroT)));
        for (String dl : wrapText(desc, maxTextW, 2, p)) {
            c.drawText(dl, left, y, p);
            y += 35f * s * fs;
        }

        // Buttons row
        float by = Math.max(y + 18f * s, 468f * s);
        float btnH = 74f * s;
        float playW = 228f * s;
        // Subtle glow under Play pill
        drawRoundedShadow(c, left, by, playW, btnH, btnH * 0.5f, withAlpha(curAccent, dynamic ? 65 : 40));
        tmpRect.set(left, by, left + playW, by + btnH);
        p.setStyle(Paint.Style.FILL);
        p.setColor(curAccent);
        c.drawRoundRect(tmpRect, btnH * 0.5f, btnH * 0.5f, p);
        p.setColor(0xFF11151E);
        heartPath.reset();
        float triX = left + 42f * s;
        float triY = by + btnH * 0.5f;
        heartPath.moveTo(triX, triY - 12f * s);
        heartPath.lineTo(triX + 20f * s, triY);
        heartPath.lineTo(triX, triY + 12f * s);
        heartPath.close();
        c.drawPath(heartPath, p);
        p.setTypeface(bold);
        p.setTextSize(27f * s);
        c.drawText(Strings.t("play"), triX + 38f * s, triY + 9f * s, p);
        hits.add(new Hit(tmpRect.left, tmpRect.top, tmpRect.right, tmpRect.bottom, host::onLaunchCurrent));

        // Heart circle with burst ripple animation!
        float hxBtn = left + playW + 24f * s + btnH * 0.5f;
        float hyBtn = by + btnH * 0.5f;
        p.setColor(cur.favorite ? withAlpha(curAccent, 55) : 0xCC1E2636);
        c.drawCircle(hxBtn, hyBtn, btnH * 0.5f, p);
        if (favBurst < 1f) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth((4f * (1f - favBurst)) * s);
            p.setColor(withAlpha(curAccent, Math.round(210 * (1f - favBurst))));
            c.drawCircle(hxBtn, hyBtn, btnH * (0.5f + favBurst * 0.55f), p);
            p.setStyle(Paint.Style.FILL);
        }
        float heartScale = favBurst < 1f ? (1f + 0.35f * (float) Math.sin(favBurst * Math.PI)) : 1f;
        drawHeart(c, hxBtn, hyBtn, 15f * s * heartScale, cur.favorite ? curAccent : inkMain, cur.favorite);
        hits.add(new Hit(hxBtn - btnH * 0.5f, by, hxBtn + btnH * 0.5f, by + btnH, host::onToggleFav));

        // More (...) button
        float ox = hxBtn + btnH + 20f * s;
        p.setColor(0xCC1E2636);
        c.drawCircle(ox, hyBtn, btnH * 0.5f, p);
        p.setColor(inkMain);
        c.drawCircle(ox - 12f * s, hyBtn, 3.6f * s, p);
        c.drawCircle(ox, hyBtn, 3.6f * s, p);
        c.drawCircle(ox + 12f * s, hyBtn, 3.6f * s, p);
        hits.add(new Hit(ox - btnH * 0.5f, by, ox + btnH * 0.5f, by + btnH, host::onOpenDetails));

        p.setTypeface(medium);
        p.setTextSize(21f * s);
        p.setColor(inkMuted);
        String cnt = (pos + 1) + " / " + total;
        c.drawText(cnt, artX + rightArtW - p.measureText(cnt), 148f * s + rightArtH + 38f * s, p);
    }

    private void drawShelf(Canvas c, List<Models.GameEntry> items, int pos, float lerp, float timeSec, boolean dynamic, long now) {
        int sizePreset = host.prefs().getCardSize();
        float cardW = (sizePreset == 0 ? 196f : sizePreset == 2 ? 252f : 224f) * s;
        float cardH = Math.min(312f * s, Math.max(150f * s, cardW * cardAspectHeightFactor()));
        float gap = 22f * s;
        float shelfY = h - 102f * s - cardH;

        float leftPad = 64f * s;
        float visibleW = w - leftPad * 2f;
        int visibleCount = Math.max(1, (int) Math.floor((visibleW + gap) / (cardW + gap)));
        float targetScroll = Math.max(0f, Math.min(Math.max(0, items.size() - visibleCount), pos - 1));
        float prevScroll = shelfScroll;
        if (Math.abs(shelfScroll - targetScroll) > 0.008f) {
            shelfScroll += (targetScroll - shelfScroll) * lerp * 1.15f;
            scrollVel = (shelfScroll - prevScroll) * 60f;
            animating = true;
        } else {
            shelfScroll = targetScroll;
        }

        int first = Math.max(0, (int) Math.floor(shelfScroll) - 1);
        int last = Math.min(items.size() - 1, first + visibleCount + 3);
        RectF focusedRect = null;
        for (int i = first; i <= last; i++) {
            float x = leftPad + (i - shelfScroll) * (cardW + gap);
            if (x + cardW < 0 || x > w) continue;
            boolean focused = (i == pos) && !host.isTabFocused();
            float scale = focused ? (1.06f + focusPop * 0.055f) : 1.0f;
            float lift = focused ? (-10f * s - focusPop * 8f * s) : 0f;
            float cw = cardW * scale;
            float ch = cardH * scale;
            float cx = x - (cw - cardW) * 0.5f;
            float cy = shelfY - (ch - cardH) * 0.5f + lift;
            tmpRect.set(cx, cy, cx + cw, cy + ch);
            drawCard(c, items.get(i), tmpRect, focused, i, dynamic ? sheenProgress : 1f, timeSec);
            if (focused) {
                targetFocusRect.set(tmpRect);
                focusedRect = targetFocusRect;
            }
        }

        // Gliding luminous focus ring!
        if (focusedRect != null) drawGlidingFocusRing(c, focusedRect, lerp, timeSec, dynamic);

        // Progress bar
        float barY = h - 78f * s;
        float barW = w - leftPad * 2f;
        p.setColor(0x28FFFFFF);
        tmpRect.set(leftPad, barY, leftPad + barW, barY + 5f * s);
        c.drawRoundRect(tmpRect, 3f * s, 3f * s, p);
        float frac = items.size() <= 1 ? 1f : (float) pos / (items.size() - 1);
        float thumbW = Math.max(60f * s, barW / Math.max(1f, items.size() / (float) visibleCount));
        float thumbX = leftPad + frac * (barW - thumbW);
        p.setColor(curAccent);
        tmpRect.set(thumbX, barY, thumbX + thumbW, barY + 5f * s);
        c.drawRoundRect(tmpRect, 3f * s, 3f * s, p);
    }

    private void drawGrid(Canvas c, List<Models.GameEntry> items, int pos, float lerp, float timeSec, boolean dynamic, long now) {
        int cols = gridCols();
        float leftPad = 64f * s;
        float gap = 22f * s;
        float cardW = (w - leftPad * 2f - gap * (cols - 1)) / cols;
        float cardH = Math.min(318f * s, Math.max(150f * s, cardW * cardAspectHeightFactor()));

        Models.GameEntry cur = items.get(pos);
        float hdrY = 160f * s;
        p.setTypeface(bold);
        p.setTextSize(34f * s);
        p.setColor(inkMain);
        c.drawText(ellipsize(cur.title, w * 0.58f, p), leftPad, hdrY, p);

        String rightMeta = cur.system + "   ·   " + (pos + 1) + " / " + items.size();
        p.setTypeface(bold);
        p.setTextSize(22f * s);
        p.setColor(curAccent);
        c.drawText(rightMeta, w - leftPad - p.measureText(rightMeta), hdrY - 4f * s, p);

        float topY = 192f * s;
        float botY = h - 86f * s;
        float areaH = botY - topY;
        int curRow = pos / cols;
        int totalRows = (items.size() + cols - 1) / cols;
        float rowStep = cardH + gap;
        float targetScrollY = Math.max(0f, Math.min(Math.max(0f, totalRows * rowStep - areaH), curRow * rowStep - rowStep * 0.35f));

        if (Math.abs(gridScroll - targetScrollY) > 0.5f) {
            gridScroll += (targetScrollY - gridScroll) * lerp * 1.25f;
            animating = true;
        } else {
            gridScroll = targetScrollY;
        }

        c.save();
        c.clipRect(0, topY - 18f * s, w, botY + 8f * s);
        RectF focusedRect = null;
        // Draw non-focused first, then focused on top for clean depth lift!
        int focusedIdx = -1;
        for (int i = 0; i < items.size(); i++) {
            int row = i / cols;
            int col = i % cols;
            float y = topY + row * rowStep - gridScroll;
            if (y + cardH < topY - 24f * s || y > botY + 24f * s) continue;
            float x = leftPad + col * (cardW + gap);
            boolean focused = (i == pos) && !host.isTabFocused();
            if (focused) { focusedIdx = i; continue; }
            tmpRect.set(x, y, x + cardW, y + cardH);
            drawCard(c, items.get(i), tmpRect, false, i, 1f, timeSec);
        }
        if (focusedIdx >= 0) {
            int row = focusedIdx / cols;
            int col = focusedIdx % cols;
            float y = topY + row * rowStep - gridScroll;
            float x = leftPad + col * (cardW + gap);
            float scale = 1.055f + focusPop * 0.048f;
            float cw = cardW * scale;
            float ch = cardH * scale;
            tmpRect.set(x - (cw - cardW) * 0.5f, y - (ch - cardH) * 0.5f - 4f * s,
                    x - (cw - cardW) * 0.5f + cw, y - (ch - cardH) * 0.5f - 4f * s + ch);
            drawCard(c, items.get(focusedIdx), tmpRect, true, focusedIdx, dynamic ? sheenProgress : 1f, timeSec);
            targetFocusRect.set(tmpRect);
            focusedRect = targetFocusRect;
        }
        if (focusedRect != null) drawGlidingFocusRing(c, focusedRect, lerp, timeSec, dynamic);
        c.restore();

        if (totalRows * rowStep > areaH) {
            float sbX = w - 30f * s;
            float sbH = areaH;
            p.setColor(0x28FFFFFF);
            tmpRect.set(sbX, topY, sbX + 6f * s, topY + sbH);
            c.drawRoundRect(tmpRect, 3f * s, 3f * s, p);
            float thumbH = Math.max(48f * s, sbH * (areaH / (totalRows * rowStep)));
            float frac = gridScroll / Math.max(1f, totalRows * rowStep - areaH);
            p.setColor(curAccent);
            tmpRect.set(sbX, topY + frac * (sbH - thumbH), sbX + 6f * s, topY + frac * (sbH - thumbH) + thumbH);
            c.drawRoundRect(tmpRect, 3f * s, 3f * s, p);
        }
    }

    private void drawGlidingFocusRing(Canvas c, RectF target, float lerp, float timeSec, boolean dynamic) {
        if (!hasFocusGlide) {
            focusGlideRect.set(target);
            hasFocusGlide = true;
        } else {
            float f = Math.min(1f, lerp * 2.15f);
            focusGlideRect.left += (target.left - focusGlideRect.left) * f;
            focusGlideRect.top += (target.top - focusGlideRect.top) * f;
            focusGlideRect.right += (target.right - focusGlideRect.right) * f;
            focusGlideRect.bottom += (target.bottom - focusGlideRect.bottom) * f;
            if (Math.abs(focusGlideRect.left - target.left) > 0.6f
                    || Math.abs(focusGlideRect.top - target.top) > 0.6f) {
                animating = true;
            }
        }
        float rad = 20f * s;
        float glowPulse = dynamic ? (0.7f + 0.3f * (float) Math.sin(timeSec * 3.0f)) : 0.85f;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(10f * s);
        p.setColor(withAlpha(curAccent, Math.round(72 * glowPulse)));
        c.drawRoundRect(focusGlideRect, rad + 2f * s, rad + 2f * s, p);
        p.setStrokeWidth(4.2f * s);
        p.setColor(curAccent);
        c.drawRoundRect(focusGlideRect, rad, rad, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void drawCard(Canvas c, Models.GameEntry g, RectF r, boolean focused, int index, float sheenT, float timeSec) {
        float rad = 20f * s;
        if (focused) {
            drawRoundedShadow(c, r.left, r.top, r.width(), r.height(), rad + 4f * s, withAlpha(curAccent, 90));
        }

        drawGameArt(c, g, r, rad, true, focused ? sheenT : 1f, timeSec);

        if (!focused) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f * s);
            p.setColor(0x28FFFFFF);
            c.drawRoundRect(r, rad, rad, p);
            p.setStyle(Paint.Style.FILL);
        }

        if (host.prefs().isShowBadges()) {
            String badge = Registry.shortBadge(g.system, host.systems());
            p.setTypeface(bold);
            p.setTextSize(15f * s);
            float bw = p.measureText(badge) + 16f * s;
            float bh = 24f * s;
            float bx = r.left + 8f * s;
            float by = r.top + 8f * s;
            p.setColor(0xBC0C1018);
            clipRect.set(bx, by, bx + bw, by + bh);
            c.drawRoundRect(clipRect, 7f * s, 7f * s, p);
            p.setColor(0xFFFFFFFF);
            c.drawText(badge, bx + 8f * s, by + 17.5f * s, p);
            if (g.isNew) {
                float nx = bx + bw + 6f * s;
                float nw = p.measureText("NEW") + 12f * s;
                p.setColor(0xEE1FA67A);
                clipRect.set(nx, by, nx + nw, by + bh);
                c.drawRoundRect(clipRect, 7f * s, 7f * s, p);
                p.setColor(0xFFFFFFFF);
                c.drawText("NEW", nx + 6f * s, by + 17.5f * s, p);
            }
        }

        float ix = r.right - 22f * s;
        float iy = r.top + 22f * s;
        if (g.favorite) {
            p.setColor(0xBA0C1018);
            c.drawCircle(ix, iy, 14f * s, p);
            drawHeart(c, ix, iy, 8.5f * s, curAccent, true);
            ix -= 32f * s;
        }
        if (g.missingRom) {
            p.setTypeface(bold);
            p.setTextSize(13f * s);
            float mw = p.measureText("!") + 14f * s;
            p.setColor(0xDDF07C00);
            clipRect.set(ix - mw + 12f * s, iy - 11f * s, ix + 12f * s, iy + 11f * s);
            c.drawRoundRect(clipRect, 6f * s, 6f * s, p);
            p.setColor(0xFFFFFFFF);
            c.drawText("!", clipRect.left + 7f * s, clipRect.top + 15.5f * s, p);
        } else if (g.versions != null && g.versions.size() > 1) {
            p.setTypeface(bold);
            p.setTextSize(13f * s);
            String vLbl = g.versions.size() + "v";
            float vw = p.measureText(vLbl) + 12f * s;
            p.setColor(0xDD1A2A44);
            clipRect.set(ix - vw + 12f * s, iy - 11f * s, ix + 12f * s, iy + 11f * s);
            c.drawRoundRect(clipRect, 6f * s, 6f * s, p);
            p.setColor(curAccent);
            c.drawText(vLbl, clipRect.left + 6f * s, clipRect.top + 15.5f * s, p);
        } else if (g.isDuplicate) {
            p.setTypeface(bold);
            p.setTextSize(13f * s);
            float dw = p.measureText("DUP") + 10f * s;
            p.setColor(0xCC992222);
            clipRect.set(ix - dw + 12f * s, iy - 11f * s, ix + 12f * s, iy + 11f * s);
            c.drawRoundRect(clipRect, 6f * s, 6f * s, p);
            p.setColor(0xFFFFE5E5);
            c.drawText("DUP", clipRect.left + 5f * s, clipRect.top + 15.5f * s, p);
        }

        hits.add(new Hit(r.left, r.top, r.right, r.bottom, () -> host.onSelectGame(index, focused)));
    }

    private void drawGameArt(Canvas c, Models.GameEntry g, RectF r, float rad, boolean showCardTitleFallback, float sheenT, float timeSec) {
        clipPath.reset();
        clipPath.addRoundRect(r, rad, rad, Path.Direction.CW);
        c.save();
        c.clipPath(clipPath);

        Bitmap cov = host.images().getCover(g);
        if (cov != null && !cov.isRecycled()) {
            // Fast solid base only (skips expensive per-card LinearGradient allocation!)
            p.setColor(bgCard);
            c.drawRect(r, p);
            int fitMode = host.prefs().getGameCoverFit(g.id);
            if (fitMode < 0) fitMode = host.prefs().getCoverFit();
            boolean letterboxed = ImageStore.computeRects(cov, r, fitMode, srcRect, dstRect);
            if (letterboxed) {
                Bitmap bg = host.images().getBackdrop(g);
                if (bg != null && !bg.isRecycled()) {
                    imgPaint.setAlpha(150);
                    c.drawBitmap(bg, null, r, imgPaint);
                    imgPaint.setAlpha(255);
                }
                p.setColor(0x55000000);
                c.drawRect(r, p);
            }
            c.drawBitmap(cov, srcRect, dstRect, imgPaint);
        } else {
            int dom = host.images().getDominantColor(g, 0xFF28344B);
            p.setColor(mixColors(bgCard, dom, 0.18f));
            c.drawRect(r, p);
            Bitmap ico = host.images().getAppIcon(g);
            float centerX = r.centerX();
            float icoY = r.top + r.height() * (showCardTitleFallback ? 0.39f : 0.45f);
            float icoSize = Math.min(r.width(), r.height()) * 0.46f;
            if (ico != null && !ico.isRecycled()) {
                p.setShader(new RadialGradient(centerX, icoY, icoSize * 1.15f,
                        withAlpha(dom, 105), withAlpha(bgCard, 0), Shader.TileMode.CLAMP));
                c.drawCircle(centerX, icoY, icoSize * 1.15f, p);
                p.setShader(null);
                dstRect.set(centerX - icoSize * 0.5f, icoY - icoSize * 0.5f,
                        centerX + icoSize * 0.5f, icoY + icoSize * 0.5f);
                c.drawBitmap(ico, null, dstRect, imgPaint);
            } else {
                p.setTypeface(bold);
                p.setTextSize(r.width() * 0.24f);
                p.setColor(withAlpha(inkMain, 190));
                String mono = monogram(g.title);
                c.drawText(mono, centerX - p.measureText(mono) * 0.5f, icoY + p.getTextSize() * 0.33f, p);
            }

            if (showCardTitleFallback) {
                p.setShader(new LinearGradient(r.left, r.bottom - r.height() * 0.42f, r.left, r.bottom,
                        0x00000000, 0xCC0A0E16, Shader.TileMode.CLAMP));
                c.drawRect(r.left, r.bottom - r.height() * 0.42f, r.right, r.bottom, p);
                p.setShader(null);

                p.setTypeface(medium);
                p.setTextSize(Math.max(17f * s, r.width() * 0.088f));
                p.setColor(inkMain);
                List<String> lines = wrapText(g.title, r.width() - 24f * s, 2, p);
                float lineH = p.getTextSize() * 1.18f;
                float ty = r.bottom - 16f * s - (lines.size() - 1) * lineH;
                for (String ln : lines) {
                    c.drawText(ln, r.left + 12f * s, ty, p);
                    ty += lineH;
                }
            }
        }

        // Glossy diagonal sheen sweep when newly focused!
        if (sheenT > 0f && sheenT < 1f) {
            float sx = r.left - r.width() * 0.5f + sheenT * (r.width() * 2.1f);
            p.setShader(new LinearGradient(sx - r.width() * 0.28f, r.top, sx + r.width() * 0.28f, r.bottom,
                    new int[]{0x00FFFFFF, 0x42FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
            c.drawRect(r, p);
            p.setShader(null);
        }

        // Animated shimmer sweep while actively scraping metadata/cover
        if (g.loading) {
            float sh = (timeSec * 1.6f) % 1f;
            float sx = r.left - r.width() * 0.4f + sh * r.width() * 1.8f;
            p.setShader(new LinearGradient(sx - 50f * s, r.top, sx + 50f * s, r.bottom,
                    new int[]{0x00FFFFFF, 0x55FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
            c.drawRect(r, p);
            p.setShader(null);
            animating = true;
        }

        c.restore();
    }

    private void drawEmptyState(Canvas c) {
        String tab = host.currentTab();
        String msg;
        if (Models.TAB_FAV.equals(tab)) msg = Strings.t("empty_fav");
        else if (Models.TAB_RECENT.equals(tab) || Models.TAB_CONTINUE.equals(tab)) msg = Strings.t("empty_recent");
        else if (Models.TAB_ALL.equals(tab)) msg = Strings.t("empty_all");
        else msg = Strings.t("empty_cat") + Strings.tabLabel(tab);

        p.setTypeface(bold);
        p.setTextSize(34f * s);
        p.setColor(inkMuted);
        c.drawText(msg, (w - p.measureText(msg)) * 0.5f, h * 0.5f, p);
    }

    private void drawFooter(Canvas c, boolean grid, Models.GameEntry cur) {
        float fy = h - 38f * s;
        float lx = 56f * s;
        lx = drawHint(c, lx, fy, "SELECT", grid ? Strings.t("shelf") : Strings.t("grid"), false, host::onToggleGrid);
        lx = drawHint(c, lx + 28f * s, fy, "START", Strings.t("settings"), false, host::onOpenSettings);
        lx = drawHint(c, lx + 28f * s, fy, "L2", Strings.t("sort"), false, host::onOpenSort);
        drawHint(c, lx + 28f * s, fy, "R2", Strings.t("search"), false, host::onOpenSearch);

        float rx = w - 56f * s;
        boolean swap = host.prefs().isSwapAB();
        String playKey = swap ? "B" : "A";
        rx = drawHintRight(c, rx, fy, playKey, Strings.t("play"), true, host::onLaunchCurrent);
        rx = drawHintRight(c, rx - 30f * s, fy, "Y", Strings.t("details"), false, host::onOpenDetails);
        String favLbl = (cur != null && cur.favorite) ? Strings.t("unfavorite") : Strings.t("favorite");
        drawHintRight(c, rx - 30f * s, fy, "X", favLbl, false, host::onToggleFav);
    }

    private float drawHint(Canvas c, float x, float y, String key, String label, boolean accentKey, Runnable onClick) {
        float pillW = drawKeyPill(c, x, y - 6f * s, key, accentKey ? curAccent : inkMuted, 17f * s);
        p.setTypeface(medium);
        p.setTextSize(21f * s);
        p.setColor(inkMuted);
        c.drawText(label, x + pillW + 10f * s, y + 1f * s, p);
        float end = x + pillW + 10f * s + p.measureText(label);
        if (onClick != null) hits.add(new Hit(x - 10f * s, y - 34f * s, end + 10f * s, h, onClick));
        return end;
    }

    private float drawHintRight(Canvas c, float rightX, float y, String key, String label, boolean accentKey, Runnable onClick) {
        p.setTypeface(medium);
        p.setTextSize(21f * s);
        float lw = p.measureText(label);
        p.setTextSize(17f * s);
        float kw = Math.max(30f * s, p.measureText(key) + 18f * s);
        float startX = rightX - lw - 10f * s - kw;
        drawHint(c, startX, y, key, label, accentKey, onClick);
        return startX;
    }

    private void drawBanner(Canvas c, float timeSec) {
        String text = host.bannerText();
        if (text == null || text.isEmpty()) return;
        float prog = host.bannerProgress();
        p.setTypeface(medium);
        p.setTextSize(19f * s);
        float tw = p.measureText(text);
        float pw = Math.min(620f * s, tw + 48f * s);
        float ph = prog >= 0f ? 52f * s : 42f * s;
        float px = (w - pw) * 0.5f;
        float py = h - 78f * s - ph - 10f * s;

        tmpRect.set(px, py, px + pw, py + ph);
        p.setColor(0xEC121926);
        c.drawRoundRect(tmpRect, 22f * s, 22f * s, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.8f * s);
        p.setColor(withAlpha(curAccent, 185));
        c.drawRoundRect(tmpRect, 22f * s, 22f * s, p);
        p.setStyle(Paint.Style.FILL);

        p.setColor(inkMain);
        c.drawText(ellipsize(text, pw - 36f * s, p), px + 24f * s, py + 27f * s, p);
        if (prog >= 0f) {
            float barX = px + 24f * s;
            float barW = pw - 48f * s;
            float barY = py + ph - 11f * s;
            p.setColor(0x33FFFFFF);
            tmpRect.set(barX, barY, barX + barW, barY + 4f * s);
            c.drawRoundRect(tmpRect, 2f * s, 2f * s, p);
            float fillW = barW * Math.max(0f, Math.min(1f, prog));
            p.setColor(curAccent);
            tmpRect.set(barX, barY, barX + fillW, barY + 4f * s);
            c.drawRoundRect(tmpRect, 2f * s, 2f * s, p);
        }
    }

    private void drawPanel(Canvas c, Models.Panel panel, float t, long now, boolean animate) {
        p.setColor(withAlpha(0xFF000000, Math.round(165 * t)));
        c.drawRect(0, 0, w, h, p);

        float fs = host.prefs().getFontScale();
        float panelW = 790f * s;
        float pad = 28f * s;
        float px = w - panelW - pad + (1f - t) * (panelW + 80f * s);
        float py = 24f * s;
        float ph = h - 48f * s;

        tmpRect.set(px, py, px + panelW, py + ph);
        p.setColor(bgPanel);
        c.drawRoundRect(tmpRect, 28f * s, 28f * s, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2f * s);
        p.setColor(0x36FFFFFF);
        c.drawRoundRect(tmpRect, 28f * s, 28f * s, p);
        p.setStyle(Paint.Style.FILL);

        hits.add(new Hit(0, 0, px, h, host::onPanelBack));

        float innerX = px + 44f * s;
        float innerW = panelW - 88f * s;
        float ty = py + 66f * s;
        p.setTypeface(bold);
        p.setTextSize(38f * s * fs);
        p.setColor(inkMain);
        c.drawText(ellipsize(panel.title, innerW - 100f * s, p), innerX, ty, p);

        if (panel.entries.length > 0) {
            String cnt = (panel.at + 1) + " / " + panel.entries.length;
            p.setTypeface(medium);
            p.setTextSize(23f * s * fs);
            p.setColor(inkMuted);
            c.drawText(cnt, px + panelW - 44f * s - p.measureText(cnt), ty - 4f * s, p);
        }

        if (panel.subtitle != null && !panel.subtitle.isEmpty()) {
            ty += 38f * s;
            p.setTypeface(normal);
            p.setTextSize(22f * s * fs);
            p.setColor(curAccent);
            c.drawText(ellipsize(panel.subtitle, innerW, p), innerX, ty, p);
        }

        float listTop = ty + 32f * s;
        float listBot = py + ph - 92f * s;
        float rowH = 88f * s;
        float rowGap = 10f * s;
        int visibleRows = Math.max(1, (int) ((listBot - listTop) / (rowH + rowGap)));
        panel.scroll(visibleRows);

        long ageMs = now - panelOpenMs;
        for (int i = 0; i < visibleRows && (panel.first + i) < panel.entries.length; i++) {
            int idx = panel.first + i;
            float rowT = !animate || ecoActive ? 1f : easeOutCubic(Math.max(0f, Math.min(1f, (ageMs - i * 16L) / 145f)));
            if (rowT < 1f) animating = true;
            float rowOffset = (1f - rowT) * 28f * s;
            int rowAlpha = Math.round(255 * rowT);
            float ry = listTop + i * (rowH + rowGap);
            boolean sel = (idx == panel.at);
            tmpRect.set(innerX - 10f * s + rowOffset, ry, innerX + innerW + 10f * s + rowOffset, ry + rowH);
            if (sel) {
                p.setColor(withAlpha(themeEngine.isLight ? 0xFFE3EAF6 : 0xFF202B3F, rowAlpha));
                c.drawRoundRect(tmpRect, 18f * s, 18f * s, p);
                p.setColor(withAlpha(curAccent, rowAlpha));
                clipRect.set(tmpRect.left, ry + 16f * s, tmpRect.left + 7f * s, ry + rowH - 16f * s);
                c.drawRoundRect(clipRect, 4f * s, 4f * s, p);
            }
            String rawEntry = panel.entries[idx];
            // Support "Title\nSubtitle" two-line panel rows for super intuitive Settings Hub!
            String mainText = rawEntry;
            String subText = null;
            int nl = rawEntry.indexOf('\n');
            if (nl > 0) {
                mainText = rawEntry.substring(0, nl);
                subText = rawEntry.substring(nl + 1);
            }

            String badge = (panel.badges != null && idx < panel.badges.length) ? panel.badges[idx] : null;
            float textMaxW = innerW - (badge != null && !badge.isEmpty() ? 160f * s : 32f * s);
            p.setTypeface(sel ? bold : medium);
            p.setTextSize(29f * s * fs);
            p.setColor(withAlpha(sel ? curAccent : inkMain, rowAlpha));
            if (subText != null) {
                c.drawText(ellipsize(mainText, textMaxW, p), innerX + 16f * s + rowOffset, ry + 38f * s, p);
                p.setTypeface(normal);
                p.setTextSize(21f * s * fs);
                p.setColor(withAlpha(inkMuted, rowAlpha));
                c.drawText(ellipsize(subText, textMaxW, p), innerX + 16f * s + rowOffset, ry + 68f * s, p);
            } else {
                c.drawText(ellipsize(mainText, textMaxW, p), innerX + 16f * s + rowOffset, ry + rowH * 0.5f + 10f * s, p);
            }

            if (badge != null && !badge.isEmpty()) {
                p.setTypeface(bold);
                p.setTextSize(22f * s * fs);
                p.setColor(withAlpha(sel ? curAccent : inkMuted, rowAlpha));
                c.drawText(badge, innerX + innerW - 10f * s - p.measureText(badge) + rowOffset, ry + rowH * 0.5f + 8f * s, p);
            }
            final int pickIdx = idx;
            hits.add(new Hit(tmpRect.left, tmpRect.top, tmpRect.right, tmpRect.bottom, () -> host.onPanelPick(pickIdx)));
        }

        if (panel.entries.length > visibleRows) {
            float sbX = px + panelW - 18f * s;
            float sbH = listBot - listTop;
            p.setColor(0x28FFFFFF);
            tmpRect.set(sbX, listTop, sbX + 5f * s, listBot);
            c.drawRoundRect(tmpRect, 3f * s, 3f * s, p);
            float th = Math.max(40f * s, sbH * visibleRows / (float) panel.entries.length);
            float frac = panel.first / (float) Math.max(1, panel.entries.length - visibleRows);
            p.setColor(curAccent);
            tmpRect.set(sbX, listTop + frac * (sbH - th), sbX + 5f * s, listTop + frac * (sbH - th) + th);
            c.drawRoundRect(tmpRect, 3f * s, 3f * s, p);
        }

        p.setColor(0x22FFFFFF);
        c.drawLine(innerX, listBot + 10f * s, innerX + innerW, listBot + 10f * s, p);
        float pfy = py + ph - 34f * s;
        boolean swap = host.prefs().isSwapAB();
        drawHint(c, innerX, pfy, swap ? "A" : "B", Strings.t("back"), false, host::onPanelBack);
        drawHintRight(c, innerX + innerW, pfy, swap ? "B" : "A", Strings.t("select"), true, () -> host.onPanelPick(panel.at));
    }

    public int gridCols() {
        int sz = host.prefs().getCardSize();
        return sz == 0 ? 8 : (sz == 2 ? 5 : 6);
    }

    private float cardAspectHeightFactor() {
        int ratio = host.prefs().getCardRatio();
        if (ratio == Prefs.RATIO_SQUARE) return 1.0f;
        if (ratio == Prefs.RATIO_WIDE) return 0.60f;
        return 1.33f;
    }

    private void drawQrOverlay(Canvas c) {
        p.setColor(0xDA080B12);
        c.drawRect(0, 0, w, h, p);
        hits.add(new Hit(0, 0, w, h, this::hideQrOverlay));
        float boxW = 460f * s, boxH = 520f * s;
        float bx = (w - boxW) * 0.5f, by = (h - boxH) * 0.5f;
        tmpRect.set(bx, by, bx + boxW, by + boxH);
        p.setColor(bgPanel);
        c.drawRoundRect(tmpRect, 28f * s, 28f * s, p);
        p.setColor(0xFFFFFFFF);
        float qrSize = 310f * s;
        float qx = (w - qrSize) * 0.5f, qy = by + 56f * s;
        clipRect.set(qx - 18f * s, qy - 18f * s, qx + qrSize + 18f * s, qy + qrSize + 18f * s);
        c.drawRoundRect(clipRect, 14f * s, 14f * s, p);

        int n = qrMatrix.length;
        float cell = qrSize / n;
        p.setColor(0xFF000000);
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                if (qrMatrix[y][x]) {
                    c.drawRect(qx + x * cell, qy + y * cell, qx + (x + 1) * cell + 0.5f, qy + (y + 1) * cell + 0.5f, p);
                }
            }
        }
        p.setTypeface(bold);
        p.setTextSize(22f * s);
        p.setColor(curAccent);
        c.drawText(qrUrl, (w - p.measureText(qrUrl)) * 0.5f, by + boxH - 82f * s, p);
        p.setTypeface(normal);
        p.setTextSize(17f * s);
        p.setColor(inkMuted);
        String hint = Strings.t("s_web_qr");
        c.drawText(hint, (w - p.measureText(hint)) * 0.5f, by + boxH - 44f * s, p);
    }

    private void drawGalleryOverlay(Canvas c) {
        p.setColor(0xEB05070C);
        c.drawRect(0, 0, w, h, p);
        java.io.File curF = galleryFiles.get(galleryIdx);
        if (!curF.getAbsolutePath().equals(galleryLoadedPath)) {
            galleryLoadedPath = curF.getAbsolutePath();
            galleryBmp = ImageStore.decodeSampled(curF, 1440, 810);
        }
        if (galleryBmp != null && !galleryBmp.isRecycled()) {
            tmpRect.set(80f * s, 90f * s, w - 80f * s, h - 100f * s);
            ImageStore.computeRects(galleryBmp, tmpRect, Prefs.FIT_CONTAIN, srcRect, dstRect);
            c.drawBitmap(galleryBmp, srcRect, dstRect, imgPaint);
        }
        p.setTypeface(bold);
        p.setTextSize(26f * s);
        p.setColor(inkMain);
        String cap = curF.getName() + "  (" + (galleryIdx + 1) + "/" + galleryFiles.size() + ")";
        c.drawText(cap, (w - p.measureText(cap)) * 0.5f, 58f * s, p);
        drawHint(c, 80f * s, h - 38f * s, "B", Strings.t("close"), false, this::closeGallery);
        drawHintRight(c, w - 80f * s, h - 38f * s, "L1/R1", "Prev / Next", false, () -> stepGallery(1));
        hits.add(new Hit(0, 0, w * 0.35f, h, () -> stepGallery(-1)));
        hits.add(new Hit(w * 0.65f, 0, w, h, () -> stepGallery(1)));
        hits.add(new Hit(w * 0.35f, 0, w * 0.65f, h, this::closeGallery));
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        markUserActivity();
        if (velocityTracker == null) velocityTracker = VelocityTracker.obtain();
        velocityTracker.addMovement(event);
        int act = event.getAction();
        float x = event.getX();
        float y = event.getY();
        if (act == MotionEvent.ACTION_DOWN) {
            scroller.forceFinished(true);
            flingActive = false;
            touchDownX = x;
            touchDownY = y;
            lastDragX = x;
            lastDragY = y;
            touchDragged = false;
            return true;
        }
        if (act == MotionEvent.ACTION_MOVE) {
            float dyTotal = Math.abs(y - touchDownY);
            float dxTotal = Math.abs(x - touchDownX);
            if (dyTotal > 18f * s || dxTotal > 18f * s) touchDragged = true;
            Models.Panel pan = host.activePanel();
            if (pan != null && touchDragged) {
                float step = 84f * s;
                float deltaY = lastDragY - y;
                if (Math.abs(deltaY) >= step * 0.7f) {
                    int rows = deltaY > 0 ? 1 : -1;
                    pan.first = Math.max(0, Math.min(Math.max(0, pan.entries.length - 6), pan.first + rows));
                    pan.at = Math.max(pan.first, Math.min(pan.entries.length - 1, pan.at + rows));
                    lastDragY = y;
                    invalidate();
                }
            } else if (pan == null && !showInsights && pickerItems == null && qrUrl == null && touchDragged) {
                if (!host.prefs().isGridView() && Math.abs(x - lastDragX) > 105f * s) {
                    int dir = (x < lastDragX) ? 1 : -1;
                    int next = Math.max(0, Math.min(Math.max(0, host.items().size() - 1), host.selectedPos() + dir));
                    host.onSelectGame(next, false);
                    lastDragX = x;
                } else if (host.prefs().isGridView() && Math.abs(y - lastDragY) > 120f * s) {
                    int cols = gridCols();
                    int dir = (y < lastDragY) ? cols : -cols;
                    int next = Math.max(0, Math.min(Math.max(0, host.items().size() - 1), host.selectedPos() + dir));
                    host.onSelectGame(next, false);
                    lastDragY = y;
                }
            }
            return true;
        }
        if (act == MotionEvent.ACTION_UP) {
            if (touchDragged && host.activePanel() == null && !showInsights && pickerItems == null && qrUrl == null) {
                velocityTracker.computeCurrentVelocity(1000);
                float vx = velocityTracker.getXVelocity();
                float vy = velocityTracker.getYVelocity();
                if (host.prefs().isGridView() && Math.abs(vy) > 400f) {
                    scroller.fling(0, Math.round(gridScroll), 0, Math.round(-vy), 0, 0, 0, 8000);
                    flingActive = true;
                    invalidate();
                } else if (!host.prefs().isGridView() && Math.abs(vx) > 400f) {
                    int maxPx = Math.round(Math.max(0, host.items().size() - 1) * 220f * s);
                    scroller.fling(Math.round(shelfScroll * 220f * s), 0, Math.round(-vx), 0, 0, maxPx, 0, 0);
                    flingActive = true;
                    invalidate();
                }
            } else if (!touchDragged) {
                for (int i = hits.size() - 1; i >= 0; i--) {
                    Hit hit = hits.get(i);
                    if (hit.r.contains(x, y)) {
                        hit.action.run();
                        break;
                    }
                }
            }
            velocityTracker.recycle();
            velocityTracker = null;
        }
        return true;
    }

    private void drawInsightsOverlay(Canvas c) {
        p.setColor(0xD9080B12);
        c.drawRect(0, 0, w, h, p);
        float px = 140f * s, py = 80f * s, pw = w - 280f * s, ph = h - 160f * s;
        tmpRect.set(px, py, px + pw, py + ph);
        p.setColor(bgPanel);
        c.drawRoundRect(tmpRect, 28f * s, 28f * s, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2f * s);
        p.setColor(withAlpha(curAccent, 120));
        c.drawRoundRect(tmpRect, 28f * s, 28f * s, p);
        p.setStyle(Paint.Style.FILL);
        hits.add(new Hit(0, 0, w, h, () -> setInsightsOpen(false)));

        p.setTypeface(bold);
        p.setTextSize(38f * s);
        p.setColor(inkMain);
        c.drawText(Strings.t("s_insights"), px + 48f * s, py + 72f * s, p);

        // Aggregate playtime by system & top games
        java.util.Map<String, Long> bySys = new java.util.HashMap<>();
        long totalMs = 0L;
        List<Models.GameEntry> sorted = new ArrayList<>(host.items());
        for (Models.GameEntry g : sorted) {
            if (g.playtimeMs > 0) {
                bySys.put(g.system, bySys.getOrDefault(g.system, 0L) + g.playtimeMs);
                totalMs += g.playtimeMs;
            }
        }
        sorted.sort((a, b) -> Long.compare(b.playtimeMs, a.playtimeMs));

        p.setTypeface(medium);
        p.setTextSize(22f * s);
        p.setColor(curAccent);
        MediaHelper.HardwareStats hw = MediaHelper.readHardware(getContext());
        String hwText = (hw.batteryTempC > 0 ? String.format("%.1f°C", hw.batteryTempC) : "")
                + (hw.powerWatts > 0.2f ? String.format(" · %.1fW", hw.powerWatts) : "")
                + (!hw.cpuTemp.isEmpty() ? (" · CPU " + hw.cpuTemp) : "");
        String totStr = (totalMs > 0 ? Strings.formatDuration(totalMs) : Strings.t("never_played"))
                + (!hwText.isEmpty() ? ("   |   " + hwText) : "");
        c.drawText(totStr, px + pw - 48f * s - p.measureText(totStr), py + 68f * s, p);

        // Left column: Top 5 Games
        float lx = px + 48f * s, ly = py + 150f * s;
        float colW = pw * 0.48f;
        long maxG = (!sorted.isEmpty() && sorted.get(0).playtimeMs > 0) ? sorted.get(0).playtimeMs : 1L;
        for (int i = 0; i < Math.min(6, sorted.size()); i++) {
            Models.GameEntry g = sorted.get(i);
            p.setTypeface(medium);
            p.setTextSize(22f * s);
            p.setColor(inkMain);
            c.drawText((i + 1) + ". " + ellipsize(g.title, colW - 100f * s, p), lx, ly, p);
            String dur = g.playtimeMs > 0 ? Strings.formatDuration(g.playtimeMs) : (g.plays + "x");
            p.setColor(inkMuted);
            c.drawText(dur, lx + colW - p.measureText(dur), ly, p);
            float frac = g.playtimeMs > 0 ? (float) g.playtimeMs / maxG : (g.plays > 0 ? 0.08f : 0f);
            tmpRect.set(lx, ly + 12f * s, lx + colW, ly + 22f * s);
            p.setColor(0x28FFFFFF);
            c.drawRoundRect(tmpRect, 5f * s, 5f * s, p);
            if (frac > 0f) {
                tmpRect.set(lx, ly + 12f * s, lx + Math.max(12f * s, colW * frac), ly + 22f * s);
                p.setColor(curAccent);
                c.drawRoundRect(tmpRect, 5f * s, 5f * s, p);
            }
            ly += 90f * s;
        }

        // Right column: Platform Breakdown
        float rx = px + pw * 0.56f, ry = py + 150f * s;
        float rColW = pw * 0.39f;
        List<Map.Entry<String, Long>> sysEntries = new ArrayList<>(bySys.entrySet());
        sysEntries.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        long maxS = !sysEntries.isEmpty() ? sysEntries.get(0).getValue() : 1L;
        for (int i = 0; i < Math.min(6, sysEntries.size()); i++) {
            Map.Entry<String, Long> e = sysEntries.get(i);
            p.setTypeface(bold);
            p.setTextSize(21f * s);
            p.setColor(inkMain);
            c.drawText(e.getKey(), rx, ry, p);
            String d = Strings.formatDuration(e.getValue());
            p.setColor(curAccent);
            c.drawText(d, rx + rColW - p.measureText(d), ry, p);
            float frac = (float) e.getValue() / maxS;
            tmpRect.set(rx, ry + 12f * s, rx + rColW, ry + 22f * s);
            p.setColor(0x28FFFFFF);
            c.drawRoundRect(tmpRect, 5f * s, 5f * s, p);
            tmpRect.set(rx, ry + 12f * s, rx + Math.max(12f * s, rColW * frac), ry + 22f * s);
            p.setColor(0xFF78FFD2);
            c.drawRoundRect(tmpRect, 5f * s, 5f * s, p);
            ry += 90f * s;
        }
        drawHint(c, px + 48f * s, py + ph - 36f * s, "B", Strings.t("close"), false, () -> setInsightsOpen(false));
    }

    private void drawCoverPickerOverlay(Canvas c) {
        p.setColor(0xE0080B12);
        c.drawRect(0, 0, w, h, p);
        float px = 110f * s, py = 64f * s, pw = w - 220f * s, ph = h - 128f * s;
        tmpRect.set(px, py, px + pw, py + ph);
        p.setColor(bgPanel);
        c.drawRoundRect(tmpRect, 28f * s, 28f * s, p);
        hits.add(new Hit(0, 0, px, h, this::closeCoverPicker));

        p.setTypeface(bold);
        p.setTextSize(34f * s);
        p.setColor(inkMain);
        c.drawText(Strings.t("d_cover_picker"), px + 44f * s, py + 66f * s, p);

        if (pickerItems.isEmpty()) {
            p.setTypeface(medium);
            p.setTextSize(26f * s);
            p.setColor(inkMuted);
            c.drawText(Strings.t("picker_none"), px + 44f * s, py + 160f * s, p);
        } else {
            int cols = 4;
            float gap = 24f * s;
            float cw = (pw - 88f * s - gap * (cols - 1)) / cols;
            float ch = cw * 1.15f;
            float startY = py + 110f * s;
            for (int i = 0; i < Math.min(8, pickerItems.size()); i++) {
                CoverSearch.Candidate cand = pickerItems.get(i);
                int r = i / cols, col = i % cols;
                float cx = px + 44f * s + col * (cw + gap);
                float cy = startY + r * (ch + 52f * s);
                if (cy + ch > py + ph - 70f * s) break;
                tmpRect.set(cx, cy, cx + cw, cy + ch);
                p.setColor(bgCard);
                c.drawRoundRect(tmpRect, 14f * s, 14f * s, p);
                if (cand.preview != null && !cand.preview.isRecycled()) {
                    ImageStore.computeRects(cand.preview, tmpRect, Prefs.FIT_SMART, srcRect, dstRect);
                    clipPath.reset();
                    clipPath.addRoundRect(tmpRect, 14f * s, 14f * s, Path.Direction.CW);
                    c.save();
                    c.clipPath(clipPath);
                    c.drawBitmap(cand.preview, srcRect, dstRect, imgPaint);
                    c.restore();
                }
                if (i == pickerAt) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(4.5f * s);
                    p.setColor(curAccent);
                    c.drawRoundRect(tmpRect, 14f * s, 14f * s, p);
                    p.setStyle(Paint.Style.FILL);
                }
                p.setTypeface(medium);
                p.setTextSize(17f * s);
                p.setColor(i == pickerAt ? curAccent : inkMuted);
                c.drawText(ellipsize(cand.source + " · " + cand.label, cw, p), cx, cy + ch + 26f * s, p);
                final int pickI = i;
                hits.add(new Hit(tmpRect.left, tmpRect.top, tmpRect.right, tmpRect.bottom, () -> {
                    pickerAt = pickI;
                    confirmCoverPicker();
                }));
            }
        }
        drawHint(c, px + 44f * s, py + ph - 32f * s, "B", Strings.t("cancel"), false, this::closeCoverPicker);
        drawHint(c, px + 230f * s, py + ph - 32f * s, "X", Strings.t("search"), false, () -> {
            if (pickerSearchAction != null) pickerSearchAction.run();
        });
        if (!pickerItems.isEmpty()) {
            drawHintRight(c, px + pw - 44f * s, py + ph - 32f * s, "A", Strings.t("select"), true, this::confirmCoverPicker);
        }
    }

    private float drawMetaChip(Canvas c, float x, float y, String text, int bg, int fg) {
        p.setTypeface(medium);
        p.setTextSize(18f * s);
        float tw = p.measureText(text);
        float cw = tw + 24f * s;
        float ch = 32f * s;
        p.setColor(bg);
        tmpRect.set(x, y - 23f * s, x + cw, y - 23f * s + ch);
        c.drawRoundRect(tmpRect, 16f * s, 16f * s, p);
        p.setColor(fg);
        c.drawText(text, x + 12f * s, y, p);
        return x + cw + 12f * s;
    }

    private float drawKeyPill(Canvas c, float x, float cy, String text, int color, float textSize) {
        p.setTypeface(bold);
        p.setTextSize(textSize);
        float tw = p.measureText(text);
        float pw = Math.max(32f * s, tw + 20f * s);
        float ph = textSize + 14f * s;
        tmpRect.set(x, cy - ph * 0.5f, x + pw, cy + ph * 0.5f);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2f * s);
        p.setColor(withAlpha(color, 185));
        c.drawRoundRect(tmpRect, 8f * s, 8f * s, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawText(text, x + (pw - tw) * 0.5f, cy + textSize * 0.34f, p);
        return pw;
    }

    private void drawRoundedShadow(Canvas c, float x, float y, float w, float h, float rad, int color) {
        p.setColor(withAlpha(color, Color.alpha(color) / 2));
        tmpRect.set(x - 10f * s, y - 6f * s, x + w + 10f * s, y + h + 14f * s);
        c.drawRoundRect(tmpRect, rad + 6f * s, rad + 6f * s, p);
    }

    private void drawHeart(Canvas c, float cx, float cy, float size, int color, boolean filled) {
        heartPath.reset();
        heartPath.moveTo(cx, cy + size * 0.85f);
        heartPath.cubicTo(cx - size * 1.4f, cy + size * 0.1f, cx - size * 1.3f, cy - size * 1.0f, cx, cy - size * 0.3f);
        heartPath.cubicTo(cx + size * 1.3f, cy - size * 1.0f, cx + size * 1.4f, cy + size * 0.1f, cx, cy + size * 0.85f);
        heartPath.close();
        p.setColor(color);
        p.setStyle(filled ? Paint.Style.FILL : Paint.Style.STROKE);
        p.setStrokeWidth(2.6f * s);
        c.drawPath(heartPath, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void drawBattery(Canvas c, float x, float y, float w, float h, int pct, boolean chg) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.2f * s);
        p.setColor(inkMuted);
        tmpRect.set(x, y, x + w, y + h);
        c.drawRoundRect(tmpRect, 4f * s, 4f * s, p);
        p.setStyle(Paint.Style.FILL);
        c.drawRect(x + w + 1f * s, y + h * 0.28f, x + w + 4f * s, y + h * 0.72f, p);
        float fillW = Math.max(2f * s, (w - 6f * s) * (pct / 100f));
        p.setColor(chg ? 0xFF78FFD2 : (pct <= 15 ? 0xFFFF7A70 : curAccent));
        tmpRect.set(x + 3f * s, y + 3f * s, x + 3f * s + fillW, y + h - 3f * s);
        c.drawRoundRect(tmpRect, 2f * s, 2f * s, p);
    }

    private void drawWifiIcon(Canvas c, float cx, float cy, float r, int color) {
        p.setColor(color);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(cx, cy + 2f * s, 2.8f * s, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.5f * s);
        p.setStrokeCap(Paint.Cap.ROUND);
        tmpRect.set(cx - r * 0.6f, cy - r * 0.45f, cx + r * 0.6f, cy + r * 0.75f);
        c.drawArc(tmpRect, 225, 90, false, p);
        tmpRect.set(cx - r, cy - r * 0.9f, cx + r, cy + r * 1.1f);
        c.drawArc(tmpRect, 225, 90, false, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void drawSearchIcon(Canvas c, float cx, float cy, float r, int color) {
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3.2f * s);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawCircle(cx - 2f * s, cy - 2f * s, r * 0.78f, p);
        c.drawLine(cx + r * 0.45f, cy + r * 0.45f, cx + r * 1.05f, cy + r * 1.05f, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void drawIconMenu(Canvas c, float cx, float cy, float r, int color) {
        p.setColor(color);
        p.setStrokeWidth(3.2f * s);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(cx - r, cy - 9f * s, cx + r, cy - 9f * s, p);
        c.drawLine(cx - r, cy, cx + r, cy, p);
        c.drawLine(cx - r, cy + 9f * s, cx + r, cy + 9f * s, p);
    }

    private static float easeOutCubic(float t) {
        float u = 1f - Math.max(0f, Math.min(1f, t));
        return 1f - u * u * u;
    }

    private static float wrap01(float v) {
        v %= 1f;
        return v < 0f ? v + 1f : v;
    }

    private static String shortBytes(long b) {
        if (b >= 1024L * 1024L * 1024L) return Math.round(b / (1024.0 * 1024.0 * 1024.0)) + "GB";
        return Math.round(b / (1024.0 * 1024.0)) + "MB";
    }

    private static String monogram(String title) {
        if (title == null || title.isEmpty()) return "?";
        String[] parts = title.trim().split("\\s+");
        if (parts.length >= 2) {
            return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase();
        }
        return title.substring(0, Math.min(2, title.length())).toUpperCase();
    }

    private static List<String> wrapText(String text, float maxW, int maxLines, Paint paint) {
        List<String> out = new ArrayList<>(maxLines);
        if (text == null || text.isEmpty()) return out;
        String[] words = text.split("\\s+");
        StringBuilder line = new StringBuilder();
        int idx = 0;
        while (idx < words.length && out.size() < maxLines) {
            String w = words[idx];
            String cand = line.length() == 0 ? w : (line + " " + w);
            if (paint.measureText(cand) <= maxW || line.length() == 0) {
                line.setLength(0);
                line.append(cand);
                idx++;
            } else {
                if (out.size() == maxLines - 1) {
                    out.add(ellipsize(line + " " + w, maxW, paint));
                    return out;
                }
                out.add(line.toString());
                line.setLength(0);
            }
        }
        if (line.length() > 0 && out.size() < maxLines) out.add(ellipsize(line.toString(), maxW, paint));
        return out;
    }

    private static String ellipsize(String s, float maxW, Paint paint) {
        if (s == null) return "";
        if (paint.measureText(s) <= maxW) return s;
        String ell = "…";
        int n = paint.breakText(s, true, Math.max(10f, maxW - paint.measureText(ell)), null);
        return s.substring(0, Math.max(1, n)).trim() + ell;
    }

    private static int withAlpha(int color, int a) {
        return (Math.max(0, Math.min(255, a)) << 24) | (color & 0x00FFFFFF);
    }

    private static int mixColors(int c1, int c2, float f) {
        int r = Math.round(Color.red(c1) * (1 - f) + Color.red(c2) * f);
        int g = Math.round(Color.green(c1) * (1 - f) + Color.green(c2) * f);
        int b = Math.round(Color.blue(c1) * (1 - f) + Color.blue(c2) * f);
        return Color.rgb(r, g, b);
    }

    private static int lerpColor(int c1, int c2, float f) {
        return mixColors(c1, c2, Math.max(0f, Math.min(1f, f)));
    }

    private static int colorDist(int c1, int c2) {
        return Math.abs(Color.red(c1) - Color.red(c2))
                + Math.abs(Color.green(c1) - Color.green(c2))
                + Math.abs(Color.blue(c1) - Color.blue(c2));
    }
}
