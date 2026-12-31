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
import android.view.View;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * High-FPS custom Canvas UI for Orbit 2.0 (tuned for 1920x1080 Odin 2 display).
 * Zero heavy allocations inside onDraw, smooth interpolation, smart cover framing,
 * 2-line wrapped titles, platform/fav/duplicate badges, overflow-aware tabs,
 * live battery%/Wi-Fi/storage header, and animated slide-over panel.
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
        float bannerProgress(); // -1 for indeterminate / plain toast, 0..1 for progress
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

    private final Host host;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint imgPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Rect srcRect = new Rect();
    private final RectF dstRect = new RectF();
    private final RectF tmpRect = new RectF();
    private final RectF clipRect = new RectF();
    private final Path clipPath = new Path();
    private final Path heartPath = new Path();
    private final List<Hit> hits = new ArrayList<>(64);

    private final Typeface bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD);
    private final Typeface normal = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    // Animation state
    private float shelfScroll = 0f;
    private float gridScroll = 0f;
    private float panelAnim = 0f; // 0 closed, 1 open
    private int curAccent = Color.parseColor("#FFD373");
    private int targetAccent = Color.parseColor("#FFD373");
    private long lastFrameMs = 0L;
    private boolean animating = false;

    // Cached header telemetry (refreshed every 15s)
    private long nextSysInfoMs = 0L;
    private String clockText = "12:00";
    private int batteryPct = 100;
    private boolean charging = false;
    private boolean wifiOn = false;
    private String storageText = "";

    // Last rendered geometry
    private int w = 1920, h = 1080;
    private float s = 1f; // density scale relative to 1080p height

    // Cached panel presentation so closing animates smoothly
    private Models.Panel shownPanel = null;

    // Theme palette
    private int bgBase, bgCard, bgPanel, inkMain, inkMuted;

    public OrbitView(Context ctx, Host host) {
        super(ctx);
        this.host = host;
        setFocusable(true);
        setFocusableInTouchMode(true);
        setDefaultFocusHighlightEnabled(false);
    }

    public void triggerRedraw() {
        postInvalidateOnAnimation();
    }

    public void snapScroll() {
        shelfScroll = Math.max(0, host.selectedPos());
        gridScroll = 0f;
        invalidate();
    }

    private void refreshThemeColors() {
        int theme = host.prefs().getTheme();
        if (theme == Prefs.THEME_OLED) {
            bgBase = 0xFF000000;
            bgCard = 0xFF10131A;
            bgPanel = 0xFA080A0E;
            inkMain = 0xFFF5F7FA;
            inkMuted = 0xFF98A3B3;
        } else if (theme == Prefs.THEME_MIDNIGHT) {
            bgBase = 0xFF071021;
            bgCard = 0xFF11203B;
            bgPanel = 0xFA0B162C;
            inkMain = 0xFFF2F6FF;
            inkMuted = 0xFF93A9C9;
        } else {
            bgBase = 0xFF0C1018;
            bgCard = 0xFF182130;
            bgPanel = 0xFA101622;
            inkMain = 0xFFF2F4F8;
            inkMuted = 0xFF99A4B8;
        }

        // Accent color
        String mode = host.prefs().getAccentMode();
        if ("dynamic".equals(mode)) {
            List<Models.GameEntry> items = host.items();
            int pos = host.selectedPos();
            if (pos >= 0 && pos < items.size()) {
                targetAccent = host.images().getDominantColor(items.get(pos), 0xFFFFD373);
            } else {
                targetAccent = 0xFFFFD373;
            }
        } else {
            try {
                targetAccent = Color.parseColor(mode);
            } catch (Exception e) {
                targetAccent = 0xFFFFD373;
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
            long avail = sf.getAvailableBytes();
            storageText = shortBytes(avail);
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
        refreshTelemetryIfNeeded(now);
        refreshThemeColors();

        int motion = host.prefs().getMotionMode();
        float lerpFactor = (motion == Prefs.MOTION_OFF) ? 1f
                : (motion == Prefs.MOTION_MINIMAL ? Math.min(1f, dt * 18f) : Math.min(1f, dt * 11f));
        animating = false;

        // Smooth accent color transition
        if (curAccent != targetAccent) {
            curAccent = lerpColor(curAccent, targetAccent, lerpFactor);
            if (colorDist(curAccent, targetAccent) < 6) curAccent = targetAccent;
            else animating = true;
        }

        // Smooth panel open/close
        Models.Panel targetPanel = host.activePanel();
        if (targetPanel != null) shownPanel = targetPanel;
        float panelGoal = (targetPanel != null) ? 1f : 0f;
        if (Math.abs(panelAnim - panelGoal) > 0.005f) {
            panelAnim += (panelGoal - panelAnim) * lerpFactor * 1.3f;
            animating = true;
        } else {
            panelAnim = panelGoal;
            if (targetPanel == null) shownPanel = null;
        }

        List<Models.GameEntry> items = host.items();
        int pos = Math.max(0, Math.min(Math.max(0, items.size() - 1), host.selectedPos()));
        Models.GameEntry cur = items.isEmpty() ? null : items.get(pos);

        // 1. Background & Blurred Backdrop
        drawBackground(c, cur);

        // 2. Top Header Bar
        drawHeader(c);

        // 3. Body (Grid or Shelf+Hero)
        boolean grid = host.prefs().isGridView();
        if (items.isEmpty()) {
            drawEmptyState(c);
        } else if (grid) {
            drawGrid(c, items, pos, lerpFactor);
        } else {
            drawHero(c, cur, pos, items.size());
            drawShelf(c, items, pos, lerpFactor);
        }

        // 4. Footer hints
        drawFooter(c, grid, cur);

        // 5. Banner / Batch Scrape progress pill
        drawBanner(c);

        // 6. Slide-over Panel
        if (shownPanel != null && panelAnim > 0.01f) {
            drawPanel(c, shownPanel, panelAnim);
        }

        if (animating) {
            postInvalidateOnAnimation();
        }
    }

    private void drawBackground(Canvas c, Models.GameEntry cur) {
        c.drawColor(bgBase);
        if (cur != null && host.prefs().isBackdropEnabled()) {
            Bitmap bg = host.images().getBackdrop(cur);
            if (bg != null && !bg.isRecycled()) {
                imgPaint.setAlpha(115);
                dstRect.set(0, 0, w, h);
                c.drawBitmap(bg, null, dstRect, imgPaint);
                imgPaint.setAlpha(255);
            }
        }
        // Subtle radial accent glow on top-right
        p.setShader(new RadialGradient(w * 0.78f, h * 0.28f, w * 0.55f,
                withAlpha(curAccent, 38), withAlpha(bgBase, 0), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);

        // Dark readability scrim gradient left->right & bottom
        p.setShader(new LinearGradient(0, 0, w, 0,
                withAlpha(bgBase, 232), withAlpha(bgBase, 145), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(new LinearGradient(0, h * 0.35f, 0, h,
                withAlpha(bgBase, 0), withAlpha(bgBase, 240), Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.35f, w, h, p);
        p.setShader(null);
    }

    private void drawHeader(Canvas c) {
        float barH = 104f * s;
        float padX = 56f * s;
        float cy = 54f * s;

        // Orbit Logo icon
        float lr = 19f * s;
        float lx = padX + lr;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(4.5f * s);
        p.setColor(curAccent);
        c.drawCircle(lx, cy, lr, p);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(lx - lr * 1.15f, cy + lr * 0.9f, lx + lr * 1.15f, cy - lr * 0.9f, p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(lx + lr * 0.98f, cy - lr * 0.95f, 4.2f * s, p);

        // Wordmark
        p.setTypeface(bold);
        p.setTextSize(30f * s);
        p.setColor(inkMain);
        float wmX = lx + lr + 20f * s;
        c.drawText("ORBIT", wmX, cy + 10f * s, p);

        // Right-hand controls + status telemetry (measure right-to-left first so tabs never collide!)
        float rx = w - padX;
        // Menu button ≡
        float menuW = 54f * s;
        rx -= menuW * 0.5f;
        drawIconMenu(c, rx, cy, 18f * s, inkMain);
        hits.add(new Hit(rx - 30f * s, 12f * s, rx + 30f * s, barH, host::onOpenSettings));
        rx -= 58f * s;

        // Clock
        p.setTypeface(bold);
        p.setTextSize(26f * s);
        p.setColor(inkMain);
        float clockW = p.measureText(clockText);
        rx -= clockW;
        c.drawText(clockText, rx, cy + 9f * s, p);
        rx -= 28f * s;

        // Battery % + icon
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

        // Wi-Fi dot/arcs
        drawWifiIcon(c, rx - 14f * s, cy + 6f * s, 14f * s, wifiOn ? curAccent : withAlpha(inkMuted, 90));
        rx -= 44f * s;

        // Optional free storage
        if (host.prefs().isShowStorage() && !storageText.isEmpty()) {
            p.setTypeface(normal);
            p.setTextSize(19f * s);
            p.setColor(inkMuted);
            float sw = p.measureText(storageText);
            rx -= sw;
            c.drawText(storageText, rx, cy + 7f * s, p);
            rx -= 26f * s;
        }

        // Search icon
        drawSearchIcon(c, rx - 14f * s, cy, 13f * s, inkMain);
        hits.add(new Hit(rx - 40f * s, 12f * s, rx + 12f * s, barH, host::onOpenSearch));
        rx -= 68f * s;

        // Tabs region between left logo and right status bar
        float tabLeft = wmX + p.measureText("ORBIT") + 78f * s;
        float tabRight = rx - 18f * s;

        // L1 / R1 badges
        drawKeyPill(c, tabLeft, cy, "L1", inkMuted, 20f * s);
        float tabsStart = tabLeft + 62f * s;
        float tabsEnd = tabRight - 64f * s;
        drawKeyPill(c, tabsEnd + 36f * s, cy, "R1", inkMuted, 20f * s);

        List<String> tabs = host.tabs();
        String activeTab = host.currentTab();
        int activeIdx = Math.max(0, tabs.indexOf(activeTab));

        // Build tab widths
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

        // Center-window tabs around activeIdx if overflowing
        float availW = Math.max(120f * s, tabsEnd - tabsStart);
        float offsetX = 0f;
        if (totalW > availW) {
            float activeCenter = 0f;
            for (int i = 0; i < activeIdx; i++) activeCenter += tw[i] + gap;
            activeCenter += tw[activeIdx] * 0.5f;
            offsetX = activeCenter - availW * 0.5f;
            offsetX = Math.max(0f, Math.min(totalW - availW, offsetX));
        }

        c.save();
        c.clipRect(tabsStart, 0, tabsEnd, barH);
        float tx = tabsStart - offsetX;
        for (int i = 0; i < tabs.size(); i++) {
            String lbl = Strings.tabLabel(tabs.get(i));
            boolean isAct = (i == activeIdx);
            p.setTypeface(isAct ? bold : medium);
            p.setTextSize(24f * s);
            p.setColor(isAct ? (host.isTabFocused() ? curAccent : inkMain) : inkMuted);
            if (tx + tw[i] >= tabsStart - 10 && tx <= tabsEnd + 10) {
                c.drawText(lbl, tx, cy + 9f * s, p);
                if (isAct) {
                    p.setColor(curAccent);
                    tmpRect.set(tx, cy + 20f * s, tx + tw[i], cy + 25f * s);
                    c.drawRoundRect(tmpRect, 3f * s, 3f * s, p);
                }
                final int idx = i;
                hits.add(new Hit(Math.max(tabsStart, tx - 14f * s), 12f * s, Math.min(tabsEnd, tx + tw[i] + 14f * s), barH,
                        () -> host.onSelectTab(idx)));
            }
            tx += tw[i] + gap;
        }
        c.restore();

        // Subtle tab overflow chevrons so users KNOW more tabs exist!
        if (totalW > availW) {
            p.setTypeface(bold);
            p.setTextSize(22f * s);
            p.setColor(withAlpha(curAccent, 200));
            if (offsetX > 4f) c.drawText("‹", tabsStart - 16f * s, cy + 8f * s, p);
            if (offsetX < totalW - availW - 4f) c.drawText("›", tabsEnd + 4f * s, cy + 8f * s, p);
        }
    }

    private void drawHero(Canvas c, Models.GameEntry cur, int pos, int total) {
        if (cur == null) return;
        float left = 64f * s;
        float rightArtW = 310f * s;
        float rightArtH = 420f * s;
        float artX = w - 110f * s - rightArtW;
        float artY = 148f * s;

        // Right-side Hero Cover with ambient shadow & smart framing
        drawRoundedShadow(c, artX, artY, rightArtW, rightArtH, 24f * s, withAlpha(curAccent, 65));
        tmpRect.set(artX, artY, artX + rightArtW, artY + rightArtH);
        drawGameArt(c, cur, tmpRect, 22f * s, false);

        // Left-side text area
        float maxTextW = artX - left - 64f * s;
        float y = 212f * s;

        // Platform + metadata source kicker
        String kicker = cur.system.toUpperCase();
        if (cur.metaSource != null && !cur.metaSource.isEmpty()) {
            kicker += "   ·   " + cur.metaSource.toUpperCase();
        }
        p.setTypeface(bold);
        p.setTextSize(21f * s);
        p.setColor(curAccent);
        c.drawText(kicker, left, y, p);
        y += 18f * s;

        // Title (supports 2 lines cleanly!)
        p.setTypeface(bold);
        p.setTextSize(64f * s);
        p.setColor(inkMain);
        List<String> titleLines = wrapText(cur.title, maxTextW, 2, p);
        for (String line : titleLines) {
            y += 66f * s;
            c.drawText(line, left, y, p);
        }

        // Metadata pills row (Size · Plays · Playtime · DUP)
        y += 38f * s;
        float mx = left;
        if (cur.size > 0) mx = drawMetaChip(c, mx, y, Formatter.formatShortFileSize(getContext(), cur.size), 0x26FFFFFF, inkMuted);
        if (cur.plays > 0) {
            String pText = cur.plays == 1 ? Strings.t("play_single") : (cur.plays + Strings.t("plays_suffix"));
            mx = drawMetaChip(c, mx, y, pText, 0x26FFFFFF, inkMuted);
        }
        if (cur.playtimeMs >= 60_000L) {
            mx = drawMetaChip(c, mx, y, Strings.t("total_time") + Strings.formatDuration(cur.playtimeMs), 0x26FFFFFF, curAccent);
        }
        if (cur.isDuplicate) {
            mx = drawMetaChip(c, mx, y, Strings.t("dup_badge"), 0x55FF6B6B, 0xFFFFB4B4);
        }
        if (cur.favorite) {
            mx = drawMetaChip(c, mx, y, "♥ " + Strings.t("tab_fav"), withAlpha(curAccent, 45), curAccent);
        }

        // Description preview (max 2 lines)
        y += 50f * s;
        String desc = (cur.desc != null && !cur.desc.trim().isEmpty()) ? cur.desc.trim() : Strings.t("no_desc");
        p.setTypeface(normal);
        p.setTextSize(23f * s);
        p.setColor(withAlpha(inkMuted, 220));
        for (String dl : wrapText(desc, maxTextW, 2, p)) {
            c.drawText(dl, left, y, p);
            y += 32f * s;
        }

        // Buttons row: [▶ Play]  [♥]  [•••]
        float by = Math.max(y + 18f * s, 468f * s);
        float btnH = 74f * s;
        float playW = 228f * s;
        tmpRect.set(left, by, left + playW, by + btnH);
        p.setStyle(Paint.Style.FILL);
        p.setColor(curAccent);
        c.drawRoundRect(tmpRect, btnH * 0.5f, btnH * 0.5f, p);
        p.setColor(0xFF11151E);
        // Play triangle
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

        // Heart circle button
        float hx = left + playW + 24f * s + btnH * 0.5f;
        float hy = by + btnH * 0.5f;
        p.setColor(cur.favorite ? withAlpha(curAccent, 55) : 0xCC1E2636);
        c.drawCircle(hx, hy, btnH * 0.5f, p);
        drawHeart(c, hx, hy, 15f * s, cur.favorite ? curAccent : inkMain, cur.favorite);
        hits.add(new Hit(hx - btnH * 0.5f, by, hx + btnH * 0.5f, by + btnH, host::onToggleFav));

        // More (...) button
        float ox = hx + btnH + 20f * s;
        p.setColor(0xCC1E2636);
        c.drawCircle(ox, hy, btnH * 0.5f, p);
        p.setColor(inkMain);
        c.drawCircle(ox - 12f * s, hy, 3.6f * s, p);
        c.drawCircle(ox, hy, 3.6f * s, p);
        c.drawCircle(ox + 12f * s, hy, 3.6f * s, p);
        hits.add(new Hit(ox - btnH * 0.5f, by, ox + btnH * 0.5f, by + btnH, host::onOpenDetails));

        // Subtle counter on right of buttons
        p.setTypeface(medium);
        p.setTextSize(21f * s);
        p.setColor(inkMuted);
        String cnt = (pos + 1) + " / " + total;
        c.drawText(cnt, artX + rightArtW - p.measureText(cnt), artY + rightArtH + 34f * s, p);
    }

    private void drawShelf(Canvas c, List<Models.GameEntry> items, int pos, float lerpFactor) {
        int sizePreset = host.prefs().getCardSize();
        float cardW = (sizePreset == 0 ? 196f : sizePreset == 2 ? 252f : 224f) * s;
        float ratio = cardAspectHeightFactor();
        float cardH = Math.min(312f * s, Math.max(150f * s, cardW * ratio));
        float gap = 22f * s;
        float shelfY = h - 102f * s - cardH;

        float leftPad = 64f * s;
        float visibleW = w - leftPad * 2f;
        int visibleCount = Math.max(1, (int) Math.floor((visibleW + gap) / (cardW + gap)));
        float targetScroll = Math.max(0f, Math.min(Math.max(0, items.size() - visibleCount), pos - 1));
        if (Math.abs(shelfScroll - targetScroll) > 0.01f) {
            shelfScroll += (targetScroll - shelfScroll) * lerpFactor * 1.25f;
            animating = true;
        } else {
            shelfScroll = targetScroll;
        }

        int first = Math.max(0, (int) Math.floor(shelfScroll) - 1);
        int last = Math.min(items.size() - 1, first + visibleCount + 3);
        for (int i = first; i <= last; i++) {
            float x = leftPad + (i - shelfScroll) * (cardW + gap);
            if (x + cardW < 0 || x > w) continue;
            boolean focused = (i == pos) && !host.isTabFocused();
            float scale = focused ? 1.04f : 1.0f;
            float cw = cardW * scale;
            float ch = cardH * scale;
            float cx = x - (cw - cardW) * 0.5f;
            float cy = shelfY - (ch - cardH) * 0.5f;
            tmpRect.set(cx, cy, cx + cw, cy + ch);
            drawCard(c, items.get(i), tmpRect, focused, i);
        }

        // Scroll progress bar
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

    private void drawGrid(Canvas c, List<Models.GameEntry> items, int pos, float lerpFactor) {
        int cols = gridCols();
        float leftPad = 64f * s;
        float gap = 22f * s;
        float cardW = (w - leftPad * 2f - gap * (cols - 1)) / cols;
        float cardH = Math.min(318f * s, Math.max(150f * s, cardW * cardAspectHeightFactor()));

        // Title header above grid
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
            gridScroll += (targetScrollY - gridScroll) * lerpFactor * 1.3f;
            animating = true;
        } else {
            gridScroll = targetScrollY;
        }

        c.save();
        c.clipRect(0, topY - 12f * s, w, botY + 8f * s);
        for (int i = 0; i < items.size(); i++) {
            int row = i / cols;
            int col = i % cols;
            float y = topY + row * rowStep - gridScroll;
            if (y + cardH < topY - 20f * s || y > botY + 20f * s) continue;
            float x = leftPad + col * (cardW + gap);
            boolean focused = (i == pos) && !host.isTabFocused();
            float scale = focused ? 1.045f : 1.0f;
            float cw = cardW * scale;
            float ch = cardH * scale;
            tmpRect.set(x - (cw - cardW) * 0.5f, y - (ch - cardH) * 0.5f,
                    x - (cw - cardW) * 0.5f + cw, y - (ch - cardH) * 0.5f + ch);
            drawCard(c, items.get(i), tmpRect, focused, i);
        }
        c.restore();

        // Vertical scrollbar if overflowing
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

    private void drawCard(Canvas c, Models.GameEntry g, RectF r, boolean focused, int index) {
        float rad = 20f * s;
        if (focused) {
            drawRoundedShadow(c, r.left, r.top, r.width(), r.height(), rad + 4f * s, withAlpha(curAccent, 95));
        }

        drawGameArt(c, g, r, rad, true);

        // Focus ring
        if (focused) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(4.5f * s);
            p.setColor(curAccent);
            c.drawRoundRect(r, rad, rad, p);
            p.setStyle(Paint.Style.FILL);
        } else {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f * s);
            p.setColor(0x26FFFFFF);
            c.drawRoundRect(r, rad, rad, p);
            p.setStyle(Paint.Style.FILL);
        }

        // Top-left platform badge (compact & translucent so box-art logos stay legible)
        if (host.prefs().isShowBadges()) {
            String badge = Registry.shortBadge(g.system, host.systems());
            p.setTypeface(bold);
            p.setTextSize(13f * s);
            float bw = p.measureText(badge) + 12f * s;
            float bh = 20f * s;
            float bx = r.left + 8f * s;
            float by = r.top + 8f * s;
            p.setColor(0x9E0C1018);
            clipRect.set(bx, by, bx + bw, by + bh);
            c.drawRoundRect(clipRect, 6f * s, 6f * s, p);
            p.setColor(withAlpha(inkMain, 230));
            c.drawText(badge, bx + 6f * s, by + 14.5f * s, p);
        }

        // Top-right favorite / dup indicators
        float ix = r.right - 22f * s;
        float iy = r.top + 22f * s;
        if (g.favorite) {
            p.setColor(0xBA0C1018);
            c.drawCircle(ix, iy, 14f * s, p);
            drawHeart(c, ix, iy, 8.5f * s, curAccent, true);
            ix -= 32f * s;
        }
        if (g.isDuplicate) {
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

    private void drawGameArt(Canvas c, Models.GameEntry g, RectF r, float rad, boolean showCardTitleFallback) {
        clipPath.reset();
        clipPath.addRoundRect(r, rad, rad, Path.Direction.CW);
        c.save();
        c.clipPath(clipPath);

        int dom = host.images().getDominantColor(g, 0xFF28344B);
        // Base card fill
        p.setShader(new LinearGradient(r.left, r.top, r.left, r.bottom,
                mixColors(bgCard, dom, 0.24f), bgCard, Shader.TileMode.CLAMP));
        c.drawRect(r, p);
        p.setShader(null);

        Bitmap cov = host.images().getCover(g);
        if (cov != null && !cov.isRecycled()) {
            int fitMode = host.prefs().getGameCoverFit(g.id);
            if (fitMode < 0) fitMode = host.prefs().getCoverFit();
            boolean letterboxed = ImageStore.computeRects(cov, r, fitMode, srcRect, dstRect);
            if (letterboxed) {
                // Soft tinted blurred fill behind letterboxed art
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
            // App icon fallback + tasteful centered presentation + 2-line title!
            Bitmap ico = host.images().getAppIcon(g);
            float centerX = r.centerX();
            float icoY = r.top + r.height() * (showCardTitleFallback ? 0.39f : 0.45f);
            float icoSize = Math.min(r.width(), r.height()) * 0.46f;
            if (ico != null && !ico.isRecycled()) {
                p.setShader(new RadialGradient(centerX, icoY, icoSize * 1.1f,
                        withAlpha(dom, 95), withAlpha(bgCard, 0), Shader.TileMode.CLAMP));
                c.drawCircle(centerX, icoY, icoSize * 1.1f, p);
                p.setShader(null);
                dstRect.set(centerX - icoSize * 0.5f, icoY - icoSize * 0.5f,
                        centerX + icoSize * 0.5f, icoY + icoSize * 0.5f);
                c.drawBitmap(ico, null, dstRect, imgPaint);
            } else {
                // Monogram fallback for ROMs without cover yet
                p.setTypeface(bold);
                p.setTextSize(r.width() * 0.24f);
                p.setColor(withAlpha(inkMain, 190));
                String mono = monogram(g.title);
                c.drawText(mono, centerX - p.measureText(mono) * 0.5f, icoY + p.getTextSize() * 0.33f, p);
            }

            if (showCardTitleFallback) {
                // Bottom readability scrim + 2-line wrapped title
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

        // Loading shimmer dot while scraping
        if (g.loading) {
            p.setColor(0x99000000);
            c.drawCircle(r.centerX(), r.centerY(), 20f * s, p);
            p.setColor(curAccent);
            c.drawCircle(r.centerX(), r.centerY(), 7f * s, p);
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

        // Right-aligned action hints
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

    private void drawBanner(Canvas c) {
        String text = host.bannerText();
        if (text == null || text.isEmpty()) return;
        float prog = host.bannerProgress();
        p.setTypeface(medium);
        p.setTextSize(19f * s);
        float tw = p.measureText(text);
        float pw = Math.min(620f * s, tw + 48f * s);
        float ph = prog >= 0f ? 52f * s : 42f * s;
        // Bottom-center floating pill above footer hints — never overlaps header tabs or Grid cards!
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
            p.setColor(curAccent);
            tmpRect.set(barX, barY, barX + barW * Math.max(0f, Math.min(1f, prog)), barY + 4f * s);
            c.drawRoundRect(tmpRect, 2f * s, 2f * s, p);
        }
    }

    private void drawPanel(Canvas c, Models.Panel panel, float t) {
        // Dim scrim behind panel
        p.setColor(withAlpha(0xFF000000, Math.round(160 * t)));
        c.drawRect(0, 0, w, h, p);

        float panelW = 700f * s;
        float pad = 28f * s;
        float px = w - panelW - pad + (1f - t) * (panelW + 80f * s);
        float py = 24f * s;
        float ph = h - 48f * s;

        tmpRect.set(px, py, px + panelW, py + ph);
        p.setColor(bgPanel);
        c.drawRoundRect(tmpRect, 28f * s, 28f * s, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2f * s);
        p.setColor(0x30FFFFFF);
        c.drawRoundRect(tmpRect, 28f * s, 28f * s, p);
        p.setStyle(Paint.Style.FILL);

        // Tap outside panel to close
        hits.add(new Hit(0, 0, px, h, host::onPanelBack));

        // Title + counter
        float innerX = px + 40f * s;
        float innerW = panelW - 80f * s;
        float ty = py + 62f * s;
        p.setTypeface(bold);
        p.setTextSize(34f * s);
        p.setColor(inkMain);
        c.drawText(ellipsize(panel.title, innerW - 90f * s, p), innerX, ty, p);

        if (panel.entries.length > 0) {
            String cnt = (panel.at + 1) + " / " + panel.entries.length;
            p.setTypeface(medium);
            p.setTextSize(21f * s);
            p.setColor(inkMuted);
            c.drawText(cnt, px + panelW - 40f * s - p.measureText(cnt), ty - 4f * s, p);
        }

        if (panel.subtitle != null && !panel.subtitle.isEmpty()) {
            ty += 34f * s;
            p.setTypeface(normal);
            p.setTextSize(19f * s);
            p.setColor(curAccent);
            c.drawText(ellipsize(panel.subtitle, innerW, p), innerX, ty, p);
        }

        float listTop = ty + 32f * s;
        float listBot = py + ph - 88f * s;
        float rowH = 74f * s;
        float rowGap = 10f * s;
        int visibleRows = Math.max(1, (int) ((listBot - listTop) / (rowH + rowGap)));
        panel.scroll(visibleRows);

        for (int i = 0; i < visibleRows && (panel.first + i) < panel.entries.length; i++) {
            int idx = panel.first + i;
            float ry = listTop + i * (rowH + rowGap);
            boolean sel = (idx == panel.at);
            tmpRect.set(innerX - 10f * s, ry, innerX + innerW + 10f * s, ry + rowH);
            if (sel) {
                p.setColor(0xFF202B3F);
                c.drawRoundRect(tmpRect, 16f * s, 16f * s, p);
                p.setColor(curAccent);
                clipRect.set(tmpRect.left, ry + 14f * s, tmpRect.left + 6f * s, ry + rowH - 14f * s);
                c.drawRoundRect(clipRect, 3f * s, 3f * s, p);
            }
            String badge = (panel.badges != null && idx < panel.badges.length) ? panel.badges[idx] : null;
            float textMaxW = innerW - (badge != null ? 130f * s : 24f * s);
            p.setTypeface(sel ? bold : medium);
            p.setTextSize(25f * s);
            p.setColor(sel ? curAccent : inkMain);
            c.drawText(ellipsize(panel.entries[idx], textMaxW, p), innerX + 12f * s, ry + rowH * 0.5f + 8f * s, p);

            if (badge != null && !badge.isEmpty()) {
                p.setTypeface(medium);
                p.setTextSize(19f * s);
                p.setColor(inkMuted);
                c.drawText(badge, innerX + innerW - 8f * s - p.measureText(badge), ry + rowH * 0.5f + 7f * s, p);
            }
            final int pickIdx = idx;
            hits.add(new Hit(tmpRect.left, tmpRect.top, tmpRect.right, tmpRect.bottom, () -> host.onPanelPick(pickIdx)));
        }

        // Scrollbar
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

        // Panel divider + footer hints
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

    public int panelVisibleRows() {
        float rowStep = 84f * s;
        return Math.max(4, (int) ((h - 260f * s) / rowStep));
    }

    private float cardAspectHeightFactor() {
        int ratio = host.prefs().getCardRatio();
        if (ratio == Prefs.RATIO_SQUARE) return 1.0f;
        if (ratio == Prefs.RATIO_WIDE) return 0.60f;
        return 1.33f; // crisp portrait box-art proportion
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_UP) {
            float x = event.getX();
            float y = event.getY();
            // Walk reverse order so top-most overlays/panels capture first
            for (int i = hits.size() - 1; i >= 0; i--) {
                Hit hit = hits.get(i);
                if (hit.r.contains(x, y)) {
                    hit.action.run();
                    return true;
                }
            }
        }
        return true;
    }

    // --- Drawing helpers ---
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
        if (line.length() > 0 && out.size() < maxLines) {
            if (idx < words.length) out.add(ellipsize(line.toString(), maxW, paint));
            else out.add(ellipsize(line.toString(), maxW, paint));
        }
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
