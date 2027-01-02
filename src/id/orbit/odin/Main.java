package id.orbit.odin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.EditText;
import android.widget.Toast;

import java.io.File;
import java.io.InputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Orbit 2.0 Main Activity — full gamepad-first frontend for Odin 2.
 */
public final class Main extends Activity implements OrbitView.Host, Scraper.Callback {

    private static final int REQ_PICK_COVER = 4101;
    private static final int REQ_PICK_WALLPAPER = 4102;
    private static final int QUICK_ALL = 0;
    private static final int QUICK_FAV = 1;
    private static final int QUICK_UNPLAYED = 2;
    private static final int QUICK_NO_COVER = 3;
    private static final int QUICK_DUP = 4;

    private Prefs prefs;
    private ImageStore images;
    private Scanner scanner;
    private Scraper scraper;
    private Sfx sfx;
    private OtaUpdater ota;
    private BgmPlayer bgm;
    private CoverSearch coverSearch;
    private RetroAch retroAch;
    private WebManager webManager;
    private OtaUpdater.ReleaseInfo pendingUpdate = null;
    private final List<String> failedScrapes = new ArrayList<>();
    private OrbitView view;
    private android.widget.FrameLayout rootFrame;
    private android.view.TextureView videoView;
    private android.media.MediaPlayer previewMp;
    private String playingVideoPath = "";
    private boolean rouletteRunning = false;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Random rng = new Random();

    private LinkedHashMap<String, Models.SystemDef> systems = new LinkedHashMap<>();
    private final List<Models.GameEntry> allGames = new ArrayList<>();
    private final List<Models.GameEntry> visibleGames = new ArrayList<>();
    private final List<String> tabs = new ArrayList<>();

    private String currentTab = Models.TAB_ALL;
    private String searchQuery = "";
    private int quickFilter = QUICK_ALL;
    private int pos = 0;
    private boolean tabFocus = false;
    private Models.Panel panel = null;
    private Models.GameEntry coverPickTarget = null;
    private boolean scanning = false;
    private boolean packagesDirty = false;

    // Banner / progress pill
    private String bannerText = null;
    private float bannerProgress = -1f;
    private final Runnable clearBanner = () -> {
        bannerText = null;
        bannerProgress = -1f;
        if (view != null) view.triggerRedraw();
    };

    // Gamepad stick repeat handling
    private int heldAxisKey = 0;
    private long lastLT = 0L, lastRT = 0L;
    private final Runnable axisRepeat = new Runnable() {
        @Override public void run() {
            if (heldAxisKey != 0) {
                handleNavKey(heldAxisKey, false);
                ui.postDelayed(this, repeatIntervalMs());
            }
        }
    };

    private final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            packagesDirty = true;
            if (hasWindowFocus()) rescan();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        systems = prefs.getAllSystems();
        images = new ImageStore(this, prefs, () -> {
            if (view != null) view.triggerRedraw();
        });
        scanner = new Scanner(this, prefs);
        scraper = new Scraper(this, prefs, images, this);
        sfx = new Sfx(this, prefs);
        ota = new OtaUpdater(this);
        bgm = new BgmPlayer(this, prefs);
        coverSearch = new CoverSearch(prefs);
        retroAch = new RetroAch(prefs);
        webManager = new WebManager(this, prefs, images, new WebManager.Host() {
            @Override public List<Models.GameEntry> getAllGames() { return new ArrayList<>(allGames); }
            @Override public void onGameEdited(Models.GameEntry g, boolean coverUpdated) {
                ui.post(() -> { applyFilter(); view.triggerRedraw(); });
            }
        });

        view = new OrbitView(this, this);
        // Layer muted .mp4 video preview TextureView underneath OrbitView
        rootFrame = new android.widget.FrameLayout(this);
        videoView = new android.view.TextureView(this);
        videoView.setSurfaceTextureListener(new android.view.TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(android.graphics.SurfaceTexture st, int w, int h) { updateHeroVideo(); }
            @Override public void onSurfaceTextureSizeChanged(android.graphics.SurfaceTexture st, int w, int h) {}
            @Override public boolean onSurfaceTextureDestroyed(android.graphics.SurfaceTexture st) { stopHeroVideo(); return true; }
            @Override public void onSurfaceTextureUpdated(android.graphics.SurfaceTexture st) {}
        });
        rootFrame.addView(videoView, new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        rootFrame.addView(view, new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(rootFrame);
        applyImmersive();

        // One-time "What's New" dialog after upgrading to a new version
        String curVer = ota.currentVersion();
        if (!curVer.equals(prefs.getLastSeenVersion())) {
            prefs.setLastSeenVersion(curVer);
            ui.postDelayed(() -> showInfoDialog(Strings.t("s_whats_new"), Strings.t("whats_new_body")), 900L);
        }

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_REPLACED);
        f.addDataScheme("package");
        registerReceiver(pkgReceiver, f);

        rescan();

        // Optional daily auto-backup snapshot
        if (prefs.isAutoBackup() && (System.currentTimeMillis() - prefs.getLastAutoBackup()) > 24 * 3600_000L) {
            bg.submit(() -> prefs.exportDatedBackup());
        }

        // Silent background OTA check at most once every 12 hours
        if (prefs.isOtaAutoCheck() && (System.currentTimeMillis() - prefs.getLastOtaCheck()) > 12 * 3600_000L) {
            prefs.setLastOtaCheck(System.currentTimeMillis());
            ota.checkForUpdates((latest, newer, err) -> {
                if (newer && latest != null) {
                    ui.post(() -> {
                        pendingUpdate = latest;
                        showBanner(Strings.t("ota_available") + latest.version, -1f, 3800);
                    });
                }
            });
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // Pressing HOME button while inside Orbit cleanly closes overlays & returns to home screen
        if (intent != null && intent.hasCategory(Intent.CATEGORY_HOME)) {
            panel = null;
            if (view != null) {
                view.setInsightsOpen(false);
                if (view.isPickerOpen()) view.closeCoverPicker();
                view.markUserActivity();
            }
            if (!searchQuery.isEmpty() || quickFilter != QUICK_ALL) {
                searchQuery = "";
                quickFilter = QUICK_ALL;
                applyFilter();
            }
        }
    }

    private boolean isDefaultHome() {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            return ri != null && ri.activityInfo != null && getPackageName().equals(ri.activityInfo.packageName);
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void onBackPressed() {
        handleKeyDown(KeyEvent.KEYCODE_BACK, 0);
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyImmersive();
        long playedDelta = prefs.finishActiveSession();
        if (playedDelta > 0L) {
            for (Models.GameEntry g : allGames) {
                g.playtimeMs = prefs.getPlaytimeMs(g.id);
                g.plays = prefs.getPlays(g.id);
                g.lastPlayed = prefs.getLastPlayed(g.id);
            }
            applyFilter();
        }
        if (packagesDirty) {
            packagesDirty = false;
            rescan();
        }
        if (bgm != null) bgm.onResume();
        if (view != null) view.triggerRedraw();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (bgm != null) bgm.onPause();
        stopHeroVideo();
        Models.GameEntry cur = currentGame();
        if (cur != null) prefs.setLastGameId(cur.id);
        prefs.setLastTab(currentTab);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(pkgReceiver); } catch (Exception ignored) {}
        ui.removeCallbacksAndMessages(null);
        scraper.shutdown();
        images.shutdown();
        if (sfx != null) sfx.shutdown();
        if (ota != null) ota.shutdown();
        if (bgm != null) bgm.stop();
        if (coverSearch != null) coverSearch.shutdown();
        if (retroAch != null) retroAch.shutdown();
        if (webManager != null) webManager.stop();
        stopHeroVideo();
        bg.shutdownNow();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyImmersive();
    }

    private void applyImmersive() {
        try {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } catch (Exception ignored) {}
    }

    private void showBanner(String msg, float progress, long autoClearMs) {
        ui.removeCallbacks(clearBanner);
        bannerText = msg;
        bannerProgress = progress;
        view.triggerRedraw();
        if (autoClearMs > 0) ui.postDelayed(clearBanner, autoClearMs);
    }

    private void feedback(boolean click) {
        if (prefs.isHaptics()) {
            view.performHapticFeedback(click ? HapticFeedbackConstants.VIRTUAL_KEY : HapticFeedbackConstants.CLOCK_TICK);
        }
        if (sfx != null) {
            sfx.play(click ? Sfx.SELECT : Sfx.NAV);
        }
    }

    private void sfxPlay(int id) {
        if (sfx != null) sfx.play(id);
    }

    private long repeatIntervalMs() {
        int sp = prefs.getRepeatSpeed();
        return sp == 0 ? 190L : (sp == 2 ? 75L : 120L);
    }

    // --- Scanning & Filtering ---
    private void rescan() {
        if (scanning) return;
        scanning = true;
        showBanner(Strings.t("scanning"), -1f, 0);
        systems = prefs.getAllSystems();
        final Map<String, Models.SystemDef> sysSnap = new LinkedHashMap<>(systems);
        bg.submit(() -> {
            List<Models.GameEntry> scanned;
            try {
                scanned = scanner.scanAll(sysSnap);
            } catch (Exception e) {
                ui.post(() -> {
                    scanning = false;
                    showBanner(Strings.t("scan_failed"), -1f, 2500);
                });
                return;
            }
            ui.post(() -> {
                scanning = false;
                allGames.clear();
                allGames.addAll(scanned);
                rebuildTabs();
                applyFilter();
                showBanner(Strings.t("scan_done") + allGames.size(), -1f, 2200);
                if (prefs.isAutoFetch() && !scraper.isBatchRunning()) {
                    // Auto-fetch missing covers for real games (capped at 30 on startup)
                    List<Models.GameEntry> missing = new ArrayList<>();
                    for (Models.GameEntry g : allGames) {
                        if (!g.hidden && !g.hasCover && !Models.SYS_APP.equals(g.system) && !Models.SYS_EMULATOR.equals(g.system)) {
                            missing.add(g);
                            if (missing.size() >= 30) break;
                        }
                    }
                    if (!missing.isEmpty()) scraper.fetchBatch(missing, systems, true);
                }
            });
        });
    }

    private void rebuildTabs() {
        tabs.clear();
        tabs.add(Models.TAB_ALL);
        tabs.add(Models.TAB_FAV);
        tabs.add(Models.TAB_RECENT);

        boolean hasContinue = false;
        Set<String> presentSystems = new LinkedHashSet<>();
        boolean hasUnknown = false;
        for (Models.GameEntry g : allGames) {
            if (g.hidden) continue;
            if (g.playtimeMs >= 60_000L || g.plays > 0) hasContinue = true;
            if (Models.SYS_UNKNOWN.equals(g.system)) hasUnknown = true;
            else presentSystems.add(g.system);
        }
        if (hasContinue) tabs.add(Models.TAB_CONTINUE);

        // Add user collections right after built-ins
        for (String colName : prefs.getCollections().keySet()) {
            tabs.add(Models.COL_PREFIX + colName);
        }

        // Add systems in registry order
        for (String sysName : systems.keySet()) {
            if (presentSystems.contains(sysName)) tabs.add(sysName);
        }
        if (hasUnknown) tabs.add(Models.TAB_UNKNOWN);

        // Apply hidden tabs (never hide All!)
        Set<String> hiddenTabs = prefs.getHiddenTabs();
        tabs.removeIf(t -> !Models.TAB_ALL.equals(t) && hiddenTabs.contains(t));

        // Apply custom tab order if configured
        List<String> order = prefs.getTabOrder();
        if (!order.isEmpty()) {
            List<String> ordered = new ArrayList<>();
            for (String o : order) if (tabs.contains(o)) ordered.add(o);
            for (String t : tabs) if (!ordered.contains(t)) ordered.add(t);
            tabs.clear();
            tabs.addAll(ordered);
        }

        // Restore last active tab on first scan
        if (allGames.size() > 0 && Models.TAB_ALL.equals(currentTab)) {
            String lt = prefs.getLastTab();
            if (tabs.contains(lt)) currentTab = lt;
        }

        if (!tabs.contains(currentTab)) currentTab = Models.TAB_ALL;
    }

    private void applyFilter() {
        visibleGames.clear();
        LinkedHashMap<String, Set<String>> cols = prefs.getCollections();
        String q = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.US);

        for (Models.GameEntry g : allGames) {
            if (g.hidden) continue;

            // Tab filter
            if (Models.TAB_FAV.equals(currentTab) && !g.favorite) continue;
            else if (Models.TAB_RECENT.equals(currentTab) && g.lastPlayed <= 0) continue;
            else if (Models.TAB_CONTINUE.equals(currentTab) && (g.plays <= 0 && g.playtimeMs < 60_000L)) continue;
            else if (Models.TAB_UNKNOWN.equals(currentTab) && !Models.SYS_UNKNOWN.equals(g.system)) continue;
            else if (currentTab.startsWith(Models.COL_PREFIX)) {
                Set<String> set = cols.get(currentTab.substring(4));
                if (set == null || !set.contains(g.id)) continue;
            } else if (!Models.TAB_ALL.equals(currentTab) && !Models.TAB_FAV.equals(currentTab)
                    && !Models.TAB_RECENT.equals(currentTab) && !Models.TAB_CONTINUE.equals(currentTab)) {
                if (!currentTab.equals(g.system)) continue;
            }

            // Games Only mode: hide Emulators & Apps on the All tab (still visible in their own tabs or search!)
            if (Models.TAB_ALL.equals(currentTab) && q.isEmpty() && prefs.isGamesOnlyAll() && isUtility(g)) continue;

            // Quick filter
            if (quickFilter == QUICK_FAV && !g.favorite) continue;
            if (quickFilter == QUICK_UNPLAYED && g.plays > 0) continue;
            if (quickFilter == QUICK_NO_COVER && g.hasCover) continue;
            if (quickFilter == QUICK_DUP && !g.isDuplicate) continue;

            // Search query
            if (!q.isEmpty()) {
                boolean match = (g.title != null && g.title.toLowerCase(Locale.US).contains(q))
                        || (g.raw != null && g.raw.toLowerCase(Locale.US).contains(q))
                        || (g.system != null && g.system.toLowerCase(Locale.US).contains(q));
                if (!match) continue;
            }

            // Hide Emulators/Apps inside "All" unless searched, OR show games cleanly first?
            // Keep them visible if in their tab or "All" so nothing ever feels missing — sort pushes App/Emu after games!
            visibleGames.add(g);
        }

        // Merge duplicate versions into 1 clean card (Version Picker!) when enabled
        if (prefs.isMergeDuplicates() && !Models.TAB_UNKNOWN.equals(currentTab) && q.isEmpty()) {
            LinkedHashMap<String, Models.GameEntry> merged = new LinkedHashMap<>();
            for (Models.GameEntry g : visibleGames) {
                if (isUtility(g)) {
                    merged.put(g.id, g);
                    continue;
                }
                String k = Registry.norm(g.title);
                if (k.length() < 3) { merged.put(g.id, g); continue; }
                Models.GameEntry existing = merged.get("m:" + k);
                if (existing == null) {
                    g.versions = new ArrayList<>();
                    g.versions.add(g);
                    merged.put("m:" + k, g);
                } else {
                    existing.versions.add(g);
                }
            }
            visibleGames.clear();
            visibleGames.addAll(merged.values());
        } else {
            for (Models.GameEntry g : visibleGames) g.versions = null;
        }

        // Sorting
        int sort = Models.TAB_RECENT.equals(currentTab) ? Prefs.SORT_RECENT
                : (Models.TAB_CONTINUE.equals(currentTab) ? Prefs.SORT_PLAYTIME : prefs.getSortMode());
        Collections.sort(visibleGames, comparatorFor(sort));

        // Restore last selected game once if present
        String lastGid = prefs.getLastGameId();
        if (!lastGid.isEmpty() && pos == 0) {
            for (int i = 0; i < visibleGames.size(); i++) {
                if (lastGid.equals(visibleGames.get(i).id)) { pos = i; break; }
            }
        }
        if (pos >= visibleGames.size()) pos = Math.max(0, visibleGames.size() - 1);
        view.triggerRedraw();
    }

    private Comparator<Models.GameEntry> comparatorFor(int sort) {
        return (a, b) -> {
            // Keep Apps/Emulators at end when viewing All tab sorted by title
            if (Models.TAB_ALL.equals(currentTab) && sort == Prefs.SORT_TITLE) {
                int ra = isUtility(a) ? 1 : 0;
                int rb = isUtility(b) ? 1 : 0;
                if (ra != rb) return Integer.compare(ra, rb);
            }
            switch (sort) {
                case Prefs.SORT_RECENT:
                    return Long.compare(b.lastPlayed, a.lastPlayed);
                case Prefs.SORT_PLAYS:
                    int c = Integer.compare(b.plays, a.plays);
                    return c != 0 ? c : a.title.compareToIgnoreCase(b.title);
                case Prefs.SORT_PLAYTIME:
                    int pt = Long.compare(b.playtimeMs, a.playtimeMs);
                    return pt != 0 ? pt : Long.compare(b.lastPlayed, a.lastPlayed);
                case Prefs.SORT_SIZE:
                    return Long.compare(b.size, a.size);
                case Prefs.SORT_FAV:
                    int fv = Boolean.compare(b.favorite, a.favorite);
                    return fv != 0 ? fv : a.title.compareToIgnoreCase(b.title);
                case Prefs.SORT_SYSTEM:
                    int sy = a.system.compareToIgnoreCase(b.system);
                    return sy != 0 ? sy : a.title.compareToIgnoreCase(b.title);
                case Prefs.SORT_TITLE:
                default:
                    return a.title.compareToIgnoreCase(b.title);
            }
        };
    }

    private static boolean isUtility(Models.GameEntry g) {
        return Models.SYS_APP.equals(g.system) || Models.SYS_EMULATOR.equals(g.system);
    }

    // --- OrbitView.Host ---
    @Override public Prefs prefs() { return prefs; }
    @Override public ImageStore images() { return images; }
    @Override public List<String> tabs() { return tabs; }
    @Override public String currentTab() { return currentTab; }
    @Override public List<Models.GameEntry> items() { return visibleGames; }
    @Override public int selectedPos() { return pos; }
    @Override public boolean isTabFocused() { return tabFocus; }
    @Override public Models.Panel activePanel() { return panel; }
    @Override public Map<String, Models.SystemDef> systems() { return systems; }
    @Override public String bannerText() { return bannerText; }
    @Override public float bannerProgress() { return bannerProgress; }

    @Override public void onSelectTab(int index) {
        if (index < 0 || index >= tabs.size()) return;
        currentTab = tabs.get(index);
        pos = 0;
        tabFocus = false;
        applyFilter();
        view.snapScroll();
        updateHeroVideo();
        sfxPlay(Sfx.TAB);
        if (prefs.isHaptics()) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }

    @Override public void onSelectGame(int index, boolean launchIfSame) {
        if (index < 0 || index >= visibleGames.size()) return;
        if (launchIfSame && pos == index && panel == null) {
            onLaunchCurrent();
        } else {
            pos = index;
            tabFocus = false;
            feedback(false);
            updateHeroVideo();
            view.triggerRedraw();
        }
    }

    @Override public void onLaunchCurrent() {
        Models.GameEntry g = currentGame();
        if (g == null) return;
        if (g.versions != null && g.versions.size() > 1) {
            String[] labels = new String[g.versions.size()];
            String[] badges = new String[g.versions.size()];
            for (int i = 0; i < g.versions.size(); i++) {
                Models.GameEntry v = g.versions.get(i);
                labels[i] = v.system + (v.source != null ? " (ROM)" : " (Android)");
                badges[i] = v.size > 0 ? android.text.format.Formatter.formatShortFileSize(this, v.size) : "";
            }
            panel = new Models.Panel(Strings.t("d_choose_version"), g.title, labels, badges, i -> {
                panel = null;
                sfxPlay(Sfx.LAUNCH);
                Launcher.launch(this, prefs, g.versions.get(i), systems);
            }, null);
            view.triggerRedraw();
            return;
        }
        sfxPlay(Sfx.LAUNCH);
        if (prefs.isHaptics()) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        Launcher.launch(this, prefs, g, systems);
    }

    @Override public void onToggleFav() {
        Models.GameEntry g = currentGame();
        if (g == null) return;
        g.favorite = !g.favorite;
        prefs.setFavorite(g.id, g.favorite);
        showBanner(Strings.t(g.favorite ? "fav_added" : "fav_removed"), -1f, 1500);
        sfxPlay(g.favorite ? Sfx.FAV_ON : Sfx.FAV_OFF);
        if (prefs.isHaptics()) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        if (Models.TAB_FAV.equals(currentTab) || quickFilter == QUICK_FAV) applyFilter();
        else view.triggerRedraw();
    }

    @Override public void onToggleGrid() {
        prefs.setGridView(!prefs.isGridView());
        updateHeroVideo();
        sfxPlay(Sfx.TOGGLE);
        if (prefs.isHaptics()) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        view.triggerRedraw();
    }

    @Override public void onPanelPick(int index) {
        if (panel == null || index < 0 || index >= panel.entries.length) return;
        panel.at = index;
        feedback(true);
        if (panel.action != null) panel.action.pick(index);
        view.triggerRedraw();
    }

    @Override public void onPanelBack() {
        if (panel != null) {
            panel = panel.parent;
            sfxPlay(Sfx.BACK);
            if (prefs.isHaptics()) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            view.triggerRedraw();
        }
    }

    @Override public void onActionClick(String action) {}

    private Models.GameEntry currentGame() {
        if (visibleGames.isEmpty()) return null;
        return visibleGames.get(Math.max(0, Math.min(visibleGames.size() - 1, pos)));
    }

    // --- Scraper.Callback ---
    @Override public void onGameUpdated(Models.GameEntry g, boolean coverUpdated) {
        if (!coverUpdated && !g.hasCover && !failedScrapes.contains(g.title)) {
            failedScrapes.add(g.title);
        } else if (coverUpdated) {
            failedScrapes.remove(g.title);
        }
        ui.post(() -> view.triggerRedraw());
    }

    @Override public void onBatchProgress(int done, int total, String currentTitle) {
        ui.post(() -> showBanner(Strings.t("sc_batch_running") + done + "/" + total + " · " + currentTitle,
                total <= 0 ? 0f : (float) done / total, 0));
    }

    @Override public void onBatchFinished(int updated, int total) {
        ui.post(() -> {
            if (total == 0) showBanner(Strings.t("sc_batch_none"), -1f, 2200);
            else showBanner(Strings.t("sc_batch_done") + updated + "/" + total, 1f, 2800);
            view.triggerRedraw();
        });
    }

    @Override public void onRateLimited() {
        ui.post(() -> showBanner(Strings.t("sc_rate_limit"), -1f, 2000));
    }

    // --- Gamepad & Keyboard Handling ---
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        int act = e.getAction();
        if (act == KeyEvent.ACTION_DOWN) {
            if (handleKeyDown(code, e.getRepeatCount())) return true;
        } else if (act == KeyEvent.ACTION_UP) {
            if (code == KeyEvent.KEYCODE_BUTTON_L2 || code == KeyEvent.KEYCODE_BUTTON_R2) return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private boolean handleKeyDown(int code, int repeat) {
        if (view != null) view.markUserActivity();
        boolean swap = prefs.isSwapAB();
        int confirmCode = swap ? KeyEvent.KEYCODE_BUTTON_B : KeyEvent.KEYCODE_BUTTON_A;
        int backCode = swap ? KeyEvent.KEYCODE_BUTTON_A : KeyEvent.KEYCODE_BUTTON_B;

        // Overlay intercepts: Insights & In-App Cover Picker
        if (view != null && view.isPickerOpen()) {
            if (code == KeyEvent.KEYCODE_BACK || code == backCode) { view.closeCoverPicker(); sfxPlay(Sfx.BACK); }
            else if (code == KeyEvent.KEYCODE_BUTTON_X) { view.triggerPickerSearch(); sfxPlay(Sfx.SELECT); }
            else if (code == confirmCode || code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) { view.confirmCoverPicker(); sfxPlay(Sfx.SELECT); }
            else if (code == KeyEvent.KEYCODE_DPAD_LEFT) { view.setPickerAt(view.pickerAt() - 1); sfxPlay(Sfx.NAV); }
            else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) { view.setPickerAt(view.pickerAt() + 1); sfxPlay(Sfx.NAV); }
            else if (code == KeyEvent.KEYCODE_DPAD_UP) { view.setPickerAt(view.pickerAt() - 4); sfxPlay(Sfx.NAV); }
            else if (code == KeyEvent.KEYCODE_DPAD_DOWN) { view.setPickerAt(view.pickerAt() + 4); sfxPlay(Sfx.NAV); }
            return true;
        }
        if (view != null && view.isGalleryOpen()) {
            if (code == KeyEvent.KEYCODE_BACK || code == backCode || code == confirmCode) { view.closeGallery(); sfxPlay(Sfx.BACK); }
            else if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_BUTTON_L1) { view.stepGallery(-1); sfxPlay(Sfx.NAV); }
            else if (code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_BUTTON_R1) { view.stepGallery(1); sfxPlay(Sfx.NAV); }
            return true;
        }
        if (view != null && view.isQrOpen()) {
            if (code == KeyEvent.KEYCODE_BACK || code == backCode || code == confirmCode) {
                view.hideQrOverlay();
                sfxPlay(Sfx.BACK);
            }
            return true;
        }
        if (view != null && view.isInsightsOpen()) {
            if (code == KeyEvent.KEYCODE_BACK || code == backCode || code == confirmCode) {
                view.setInsightsOpen(false);
                sfxPlay(Sfx.BACK);
            }
            return true;
        }

        if (code == KeyEvent.KEYCODE_BACK || code == backCode) {
            if (panel != null) onPanelBack();
            else if (!searchQuery.isEmpty()) { searchQuery = ""; applyFilter(); }
            else if (quickFilter != QUICK_ALL) { quickFilter = QUICK_ALL; applyFilter(); }
            else if (isDefaultHome()) {
                // Stay locked inside Orbit when set as default Home launcher!
                if (!Models.TAB_ALL.equals(currentTab)) {
                    onSelectTab(0);
                } else {
                    sfxPlay(Sfx.BACK);
                }
            } else {
                moveTaskToBack(true);
            }
            return true;
        }

        if (code == confirmCode || code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
            if (panel != null) onPanelPick(panel.at);
            else if (tabFocus) { tabFocus = false; view.triggerRedraw(); }
            else onLaunchCurrent();
            return true;
        }

        if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
                || code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) {
            return handleNavKey(code, repeat == 0);
        }

        if (code == KeyEvent.KEYCODE_BUTTON_L1) { cycleTab(-1); return true; }
        if (code == KeyEvent.KEYCODE_BUTTON_R1) { cycleTab(1); return true; }
        if (code == KeyEvent.KEYCODE_BUTTON_L2) { runMappedAction(prefs.getButtonAction("L2", "sort")); return true; }
        if (code == KeyEvent.KEYCODE_BUTTON_R2) { runMappedAction(prefs.getButtonAction("R2", "search")); return true; }
        if (code == KeyEvent.KEYCODE_BUTTON_THUMBL) { runMappedAction(prefs.getButtonAction("L3", "cats")); return true; }
        if (code == KeyEvent.KEYCODE_BUTTON_THUMBR) { runMappedAction(prefs.getButtonAction("R3", "random")); return true; }
        if (code == KeyEvent.KEYCODE_BUTTON_SELECT) { onToggleGrid(); return true; }
        if (code == KeyEvent.KEYCODE_BUTTON_START || code == KeyEvent.KEYCODE_MENU) { onOpenSettings(); return true; }
        if (code == KeyEvent.KEYCODE_BUTTON_X) { if (panel == null) runMappedAction(prefs.getButtonAction("X", "fav")); return true; }
        if (code == KeyEvent.KEYCODE_BUTTON_Y) { if (panel == null) runMappedAction(prefs.getButtonAction("Y", "details")); return true; }
        return false;
    }

    private void runMappedAction(String act) {
        switch (act) {
            case "fav": onToggleFav(); break;
            case "details": onOpenDetails(); break;
            case "sort": onOpenSort(); break;
            case "search": onOpenSearch(); break;
            case "cats": openCategoryPicker(); break;
            case "random": pickRandomGame(); break;
            case "grid": onToggleGrid(); break;
            case "insights": view.setInsightsOpen(true); break;
        }
    }

    private boolean handleNavKey(int code, boolean first) {
        if (panel != null) {
            if (code == KeyEvent.KEYCODE_DPAD_UP) {
                panel.at = Math.max(0, panel.at - 1);
                feedback(false);
            } else if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
                panel.at = Math.min(panel.entries.length - 1, panel.at + 1);
                feedback(false);
            } else if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                onPanelBack();
            }
            view.triggerRedraw();
            return true;
        }

        if (tabFocus) {
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) cycleTab(-1);
            else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) cycleTab(1);
            else if (code == KeyEvent.KEYCODE_DPAD_DOWN) { tabFocus = false; feedback(false); view.triggerRedraw(); }
            return true;
        }

        int n = visibleGames.size();
        if (n == 0) {
            if (code == KeyEvent.KEYCODE_DPAD_UP) { tabFocus = true; view.triggerRedraw(); }
            return true;
        }

        boolean grid = prefs.isGridView();
        int cols = view.gridCols();
        int next = pos;
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
            next = (pos > 0) ? pos - 1 : (first ? n - 1 : 0);
        } else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            next = (pos < n - 1) ? pos + 1 : (first ? 0 : n - 1);
        } else if (code == KeyEvent.KEYCODE_DPAD_UP) {
            if (!grid || pos < cols) {
                tabFocus = true;
                feedback(false);
                view.triggerRedraw();
                return true;
            }
            next = Math.max(0, pos - cols);
        } else if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (grid) next = Math.min(n - 1, pos + cols);
        }
        if (next != pos) {
            pos = next;
            feedback(false);
            view.triggerRedraw();
        }
        return true;
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent ev) {
        if ((ev.getSource() & InputDevice.SOURCE_JOYSTICK) != 0 && ev.getAction() == MotionEvent.ACTION_MOVE) {
            // Left stick navigation
            float x = ev.getAxisValue(MotionEvent.AXIS_X);
            float y = ev.getAxisValue(MotionEvent.AXIS_Y);
            float hx = ev.getAxisValue(MotionEvent.AXIS_HAT_X);
            float hy = ev.getAxisValue(MotionEvent.AXIS_HAT_Y);
            int key = 0;
            if (hx < -0.5f || x < -0.6f) key = KeyEvent.KEYCODE_DPAD_LEFT;
            else if (hx > 0.5f || x > 0.6f) key = KeyEvent.KEYCODE_DPAD_RIGHT;
            else if (hy < -0.5f || y < -0.6f) key = KeyEvent.KEYCODE_DPAD_UP;
            else if (hy > 0.5f || y > 0.6f) key = KeyEvent.KEYCODE_DPAD_DOWN;

            if (key != heldAxisKey) {
                ui.removeCallbacks(axisRepeat);
                heldAxisKey = key;
                if (key != 0) {
                    handleNavKey(key, true);
                    ui.postDelayed(axisRepeat, 260L);
                }
            }

            // Right stick page jump
            float rx = ev.getAxisValue(MotionEvent.AXIS_Z);
            if (panel == null && !visibleGames.isEmpty()) {
                long now = System.currentTimeMillis();
                if (rx > 0.7f && now - lastRT > 260) {
                    lastRT = now;
                    pos = Math.min(visibleGames.size() - 1, pos + view.gridCols());
                    feedback(false);
                    view.triggerRedraw();
                } else if (rx < -0.7f && now - lastLT > 260) {
                    lastLT = now;
                    pos = Math.max(0, pos - view.gridCols());
                    feedback(false);
                    view.triggerRedraw();
                }
            }

            // Analog triggers L2/R2
            long now = System.currentTimeMillis();
            if (ev.getAxisValue(MotionEvent.AXIS_LTRIGGER) > 0.7f && now - lastLT > 450) {
                lastLT = now;
                onOpenSort();
            } else if (ev.getAxisValue(MotionEvent.AXIS_RTRIGGER) > 0.7f && now - lastRT > 450) {
                lastRT = now;
                onOpenSearch();
            }
            return true;
        }
        return super.dispatchGenericMotionEvent(ev);
    }

    private void cycleTab(int dir) {
        if (tabs.isEmpty()) return;
        int idx = Math.max(0, tabs.indexOf(currentTab));
        idx = (idx + dir + tabs.size()) % tabs.size();
        onSelectTab(idx);
    }

    private void updateHeroVideo() {
        Models.GameEntry cur = currentGame();
        if (cur == null || prefs.isGridView() || videoView == null || !videoView.isAvailable()) {
            stopHeroVideo();
            return;
        }
        File mp4 = MediaHelper.videoPreviewFor(cur);
        if (mp4 == null || !mp4.exists()) {
            stopHeroVideo();
            return;
        }
        String path = mp4.getAbsolutePath();
        if (path.equals(playingVideoPath)) return;
        stopHeroVideo();
        try {
            previewMp = new android.media.MediaPlayer();
            previewMp.setSurface(new android.view.Surface(videoView.getSurfaceTexture()));
            previewMp.setDataSource(path);
            previewMp.setVolume(0f, 0f);
            previewMp.setLooping(true);
            previewMp.setOnPreparedListener(mp -> {
                mp.start();
                if (view != null) view.setVideoActive(true);
            });
            previewMp.prepareAsync();
            playingVideoPath = path;
        } catch (Exception e) {
            stopHeroVideo();
        }
    }

    private void stopHeroVideo() {
        playingVideoPath = "";
        if (previewMp != null) {
            try { previewMp.stop(); } catch (Exception ignored) {}
            try { previewMp.release(); } catch (Exception ignored) {}
            previewMp = null;
        }
        if (view != null) view.setVideoActive(false);
    }

    private void pickRandomGame() {
        if (visibleGames.isEmpty() || rouletteRunning) return;
        rouletteRunning = true;
        tabFocus = false;
        final int steps = 10 + rng.nextInt(6);
        final int[] curStep = {0};
        final Runnable spin = new Runnable() {
            @Override public void run() {
                pos = rng.nextInt(visibleGames.size());
                sfxPlay(Sfx.NAV);
                view.triggerRedraw();
                curStep[0]++;
                if (curStep[0] < steps) {
                    ui.postDelayed(this, 45L + curStep[0] * 18L);
                } else {
                    rouletteRunning = false;
                    sfxPlay(Sfx.FAV_ON);
                    updateHeroVideo();
                }
            }
        };
        ui.post(spin);
    }

    private void openCategoryPicker() {
        String[] entries = new String[tabs.size()];
        for (int i = 0; i < tabs.size(); i++) entries[i] = Strings.tabLabel(tabs.get(i));
        panel = new Models.Panel(Strings.t("select"), entries, i -> {
            panel = null;
            onSelectTab(i);
        }, panel);
        panel.at = Math.max(0, tabs.indexOf(currentTab));
        view.triggerRedraw();
    }

    // --- Menus ---
    @Override
    public void onOpenSettings() {
        if (panel != null) { panel = null; view.triggerRedraw(); return; }
        if (prefs.isKioskEnabled()) {
            promptText(Strings.t("kiosk_enter"), "", pin -> {
                if (prefs.getKioskPin().equals(pin.trim())) {
                    openSettingsInternal();
                } else {
                    showBanner(Strings.t("kiosk_wrong"), -1f, 1800);
                }
            });
            return;
        }
        openSettingsInternal();
    }

    private void openSettingsInternal() {
        String langLabel = Strings.getLanguage().toUpperCase(Locale.US);
        Models.FocusAudit fa = Focus.audit(this, allGames);
        OdinSetup.Status os = OdinSetup.inspect(this, allGames);
        boolean odinOk = os.hideNavBar && os.policyHasOrbit && os.missingFocusCount == 0;

        String[] entries = {
                Strings.t("cat_visual") + "\n" + Strings.t("cat_visual_sub"),
                Strings.t("cat_library") + "\n" + Strings.t("cat_library_sub"),
                Strings.t("cat_audio") + "\n" + Strings.t("cat_audio_sub"),
                Strings.t("cat_media") + "\n" + Strings.t("cat_media_sub"),
                Strings.t("cat_odin") + "\n" + Strings.t("cat_odin_sub"),
                Strings.t("cat_data") + "\n" + Strings.t("cat_data_sub"),
                Strings.t("cat_about") + "\n" + Strings.t("cat_about_sub")
        };
        String[] badges = {
                langLabel,
                String.valueOf(allGames.size()),
                prefs.isSfx() ? Strings.t("on") : Strings.t("off"),
                failedScrapes.isEmpty() ? "" : ("!" + failedScrapes.size()),
                odinOk ? "OK" : "!",
                prefs.getActiveProfile(),
                pendingUpdate != null ? ("v" + pendingUpdate.version) : ("v" + ota.currentVersion())
        };
        sfxPlay(Sfx.PANEL_OPEN);
        panel = new Models.Panel(Strings.t("settings"), "Orbit v" + ota.currentVersion(), entries, badges, idx -> {
            switch (idx) {
                case 0: openVisualCategory(); break;
                case 1: openLibraryCategory(); break;
                case 2: openAudioCategory(); break;
                case 3: openMediaCategory(); break;
                case 4: openOdinCategory(); break;
                case 5: openDataCategory(); break;
                case 6: openAboutCategory(); break;
            }
        }, null);
        view.triggerRedraw();
    }

    private void openVisualCategory() {
        Models.Panel parent = panel;
        String[] fontNames = { Strings.t("font_small"), Strings.t("font_normal"), Strings.t("font_large") };
        float fs = prefs.getFontScale();
        int fi = fs < 0.96f ? 0 : (fs > 1.06f ? 2 : 1);
        String[] entries = {
                Strings.t("s_language"),
                Strings.t("s_appearance"),
                Strings.t("s_font_scale"),
                Strings.t("s_custom_themes"),
                Strings.t("s_gpu_blur")
        };
        String[] badges = {
                Strings.getLanguage().toUpperCase(Locale.US),
                "",
                fontNames[fi],
                prefs.getCustomThemePath().isEmpty() ? Strings.t("off") : Strings.t("on"),
                prefs.isGpuBlur() ? Strings.t("on") : Strings.t("off")
        };
        panel = new Models.Panel(Strings.t("cat_visual"), Strings.t("cat_visual_sub"), entries, badges, i -> {
            if (i == 0) openLanguagePanel();
            else if (i == 1) openAppearancePanel();
            else if (i == 2) {
                float next = fi == 0 ? 1.0f : (fi == 1 ? 1.12f : 0.92f);
                prefs.setFontScale(next);
                panel = parent;
                openVisualCategory();
            } else if (i == 3) openCustomThemePicker();
            else { prefs.setGpuBlur(!prefs.isGpuBlur()); panel = parent; openVisualCategory(); }
        }, parent);
    }

    private void openCustomThemePicker() {
        List<File> themes = ThemeLoader.listThemes();
        String[] entries = new String[themes.size() + 1];
        entries[0] = Strings.t("none");
        for (int i = 0; i < themes.size(); i++) entries[i + 1] = themes.get(i).getName();
        Models.Panel parent = panel;
        panel = new Models.Panel(Strings.t("s_custom_themes"), ThemeLoader.themesDir().getAbsolutePath(), entries, null, i -> {
            prefs.setCustomThemePath(i == 0 ? "" : themes.get(i - 1).getAbsolutePath());
            view.reloadCustomTheme();
            panel = parent;
        }, parent);
    }

    private void openLibraryCategory() {
        Models.Panel parent = panel;
        String[] entries = {
                Strings.t("s_rescan"),
                Strings.t("quick_filter"),
                Strings.t("s_tabs"),
                Strings.t("s_collections"),
                Strings.t("s_duplicates"),
                Strings.t("s_hidden"),
                Strings.t("s_sys_apps"),
                Strings.t("s_systems"),
                Strings.t("s_add_system"),
                Strings.t("s_add_folder"),
                Strings.t("s_manage_folders")
        };
        String[] badges = {
                "", "", "",
                String.valueOf(prefs.getCollections().size()),
                String.valueOf(countDuplicates()),
                String.valueOf(prefs.getHiddenIds().size()),
                prefs.isShowSystemApps() ? Strings.t("on") : Strings.t("off"),
                String.valueOf(systems.size()), "", "",
                String.valueOf(prefs.getExtraRoots().size())
        };
        panel = new Models.Panel(Strings.t("cat_library"), Strings.t("cat_library_sub"), entries, badges, i -> {
            switch (i) {
                case 0: panel = null; rescan(); break;
                case 1: openQuickFilterPanel(); break;
                case 2: openTabsPanel(); break;
                case 3: openCollectionsPanel(); break;
                case 4: openDuplicatesPanel(); break;
                case 5: openHiddenPanel(); break;
                case 6: prefs.setShowSystemApps(!prefs.isShowSystemApps()); panel = null; rescan(); break;
                case 7: openSystemsPanel(""); break;
                case 8: promptAddSystem(); break;
                case 9: openFolderBrowser(null); break;
                case 10: openManageFoldersPanel(); break;
            }
        }, parent);
    }

    private void openAudioCategory() {
        Models.Panel parent = panel;
        String[] entries = { Strings.t("s_controls"), Strings.t("s_bgm"), Strings.t("s_remap") };
        String[] badges = { "", prefs.isBgmEnabled() ? Strings.t("on") : Strings.t("off"), "" };
        panel = new Models.Panel(Strings.t("cat_audio"), Strings.t("cat_audio_sub"), entries, badges, i -> {
            if (i == 0) openControlsPanel();
            else if (i == 1) openBgmPanel();
            else openRemapPanel();
        }, parent);
    }

    private void openMediaCategory() {
        Models.Panel parent = panel;
        String[] entries = {
                Strings.t("s_scrape_batch"),
                Strings.t("s_scrape_settings"),
                Strings.t("s_ra")
        };
        String[] badges = {
                scraper.isBatchRunning() ? "…" : (failedScrapes.isEmpty() ? "" : ("!" + failedScrapes.size())),
                "",
                retroAch.configured() ? Strings.t("on") : Strings.t("off")
        };
        panel = new Models.Panel(Strings.t("cat_media"), Strings.t("cat_media_sub"), entries, badges, i -> {
            if (i == 0) openBatchScrapePanel();
            else if (i == 1) openScraperSettingsPanel();
            else openRaPanel();
        }, parent);
    }

    private void openOdinCategory() {
        Models.Panel parent = panel;
        OdinSetup.Status st = OdinSetup.inspect(this, allGames);
        String[] entries = {
                Strings.t("s_setup_wizard"),
                Strings.t("s_focus"),
                Strings.t("s_launcher"),
                Strings.t("s_kiosk"),
                Strings.t("s_permission")
        };
        String[] badges = {
                (st.hideNavBar && st.policyHasOrbit) ? "OK" : "!",
                st.focusSupported ? (st.missingFocusCount == 0 ? "OK" : ("+" + st.missingFocusCount)) : "—",
                isDefaultHome() ? "OK" : "—",
                prefs.isKioskEnabled() ? Strings.t("on") : Strings.t("off"),
                Environment.isExternalStorageManager() ? "OK" : "!"
        };
        panel = new Models.Panel(Strings.t("cat_odin"), Strings.t("cat_odin_sub"), entries, badges, i -> {
            if (i == 0) openSetupWizardPanel();
            else if (i == 1) openFocusPanel();
            else if (i == 2) openHomeChooser();
            else if (i == 3) promptText(Strings.t("kiosk_set"), prefs.getKioskPin(), v -> {
                prefs.setKioskPin(v == null ? "" : v.trim());
                showBanner(Strings.t("kiosk_saved"), -1f, 1800);
            });
            else requestAllFilesPermission();
        }, parent);
    }

    private void openSetupWizardPanel() {
        Models.Panel parent = panel;
        OdinSetup.Status st = OdinSetup.inspect(this, allGames);
        String sub = "NavBar: " + (st.hideNavBar ? "Hidden" : "Shown")
                + " · Policy: " + (st.policyHasOrbit ? "OK" : "!")
                + " · Focus: " + (st.missingFocusCount == 0 ? "OK" : ("+" + st.missingFocusCount));
        String[] entries = { Strings.t("s_setup_apply"), Strings.t("s_setup_export") };
        panel = new Models.Panel(Strings.t("s_setup_wizard"), sub, entries, null, i -> {
            if (i == 0) {
                if (OdinSetup.applyAll(this, allGames)) showBanner(Strings.t("s_setup_ok"), -1f, 2200);
                else { OdinSetup.exportAdbSetupScript(); showBanner(Strings.t("s_setup_adb_hint"), -1f, 3400); }
                panel = parent;
                openSetupWizardPanel();
            } else {
                OdinSetup.exportAdbSetupScript();
                showBanner(Strings.t("s_setup_adb_hint"), -1f, 3000);
            }
        }, parent);
    }

    private void openDataCategory() {
        Models.Panel parent = panel;
        String[] entries = {
                Strings.t("s_insights"),
                Strings.t("s_profiles"),
                Strings.t("s_backup"),
                Strings.t("s_sync_dir"),
                Strings.t("s_web")
        };
        String[] badges = {
                "",
                prefs.getActiveProfile(),
                String.valueOf(prefs.listBackups().size()),
                prefs.getCustomBackupDir().isEmpty() ? Strings.t("auto") : Strings.t("custom"),
                webManager.isRunning() ? "ON" : "OFF"
        };
        panel = new Models.Panel(Strings.t("cat_data"), Strings.t("cat_data_sub"), entries, badges, i -> {
            if (i == 0) { panel = null; view.setInsightsOpen(true); }
            else if (i == 1) openProfilesPanel();
            else if (i == 2) openBackupPanel();
            else if (i == 3) promptText(Strings.t("s_sync_dir_hint"), prefs.getCustomBackupDir(), v -> {
                prefs.setCustomBackupDir(v);
                showBanner(Strings.t("save"), -1f, 1500);
            });
            else toggleWebManager();
        }, parent);
    }

    private void openProfilesPanel() {
        List<String> list = new ArrayList<>(prefs.getProfiles());
        String[] entries = new String[list.size() + 1];
        String[] badges = new String[list.size() + 1];
        entries[0] = Strings.t("s_profile_new");
        badges[0] = "";
        for (int i = 0; i < list.size(); i++) {
            entries[i + 1] = list.get(i);
            badges[i + 1] = list.get(i).equals(prefs.getActiveProfile()) ? "✓" : "";
        }
        Models.Panel parent = panel;
        panel = new Models.Panel(Strings.t("s_profiles"), prefs.getActiveProfile(), entries, badges, i -> {
            if (i == 0) {
                promptText(Strings.t("s_profile_new"), "", v -> {
                    if (v != null && !v.trim().isEmpty()) {
                        prefs.setActiveProfile(v.trim());
                        showBanner(Strings.t("s_profile_switched") + v.trim(), -1f, 2000);
                        panel = null;
                        rescan();
                    }
                });
            } else {
                String pName = list.get(i - 1);
                prefs.setActiveProfile(pName);
                showBanner(Strings.t("s_profile_switched") + pName, -1f, 2000);
                panel = null;
                rescan();
            }
        }, parent);
    }

    private void openAboutCategory() {
        Models.Panel parent = panel;
        String[] entries = { Strings.t("s_ota"), Strings.t("s_whats_new"), Strings.t("s_about") };
        String[] badges = { pendingUpdate != null ? ("v" + pendingUpdate.version) : ("v" + ota.currentVersion()), "", "" };
        panel = new Models.Panel(Strings.t("cat_about"), "Orbit v" + ota.currentVersion(), entries, badges, i -> {
            if (i == 0) openOtaPanel();
            else if (i == 1) showInfoDialog(Strings.t("s_whats_new"), Strings.t("whats_new_body"));
            else showInfoDialog(Strings.t("s_about"), Strings.t("about_body"));
        }, parent);
    }

    private void openBgmPanel() {
        String[] vols = { Strings.t("vol_low"), Strings.t("vol_med"), Strings.t("vol_high") };
        Models.Panel parent = panel;
        String sub = bgm.trackCount() > 0 ? bgm.currentTrackName() : Strings.t("s_bgm_hint");
        String[] entries = { Strings.t("s_bgm"), Strings.t("s_bgm_vol"), Strings.t("s_bgm_next") };
        String[] badges = {
                prefs.isBgmEnabled() ? Strings.t("on") : Strings.t("off"),
                vols[Math.max(0, Math.min(2, prefs.getBgmVolume()))],
                String.valueOf(bgm.trackCount())
        };
        panel = new Models.Panel(Strings.t("s_bgm"), sub, entries, badges, i -> {
            if (i == 0) { prefs.setBgmEnabled(!prefs.isBgmEnabled()); bgm.refreshVolume(); panel = parent; openBgmPanel(); }
            else if (i == 1) { prefs.setBgmVolume((prefs.getBgmVolume() + 1) % 3); bgm.refreshVolume(); panel = parent; openBgmPanel(); }
            else { bgm.reloadTracks(); bgm.nextTrack(); panel = parent; openBgmPanel(); }
        }, parent);
    }

    private void openTabsPanel() {
        List<String> allTabs = new ArrayList<>();
        allTabs.add(Models.TAB_ALL);
        allTabs.add(Models.TAB_FAV);
        allTabs.add(Models.TAB_RECENT);
        allTabs.add(Models.TAB_CONTINUE);
        for (String col : prefs.getCollections().keySet()) allTabs.add(Models.COL_PREFIX + col);
        Set<String> seen = new LinkedHashSet<>();
        for (Models.GameEntry g : allGames) if (!g.hidden) seen.add(g.system);
        for (String sName : systems.keySet()) if (seen.contains(sName)) allTabs.add(sName);

        Set<String> hidden = prefs.getHiddenTabs();
        String[] entries = new String[allTabs.size()];
        String[] badges = new String[allTabs.size()];
        for (int i = 0; i < allTabs.size(); i++) {
            String tk = allTabs.get(i);
            entries[i] = Strings.tabLabel(tk);
            badges[i] = hidden.contains(tk) ? Strings.t("off") : Strings.t("on");
        }
        Models.Panel parent = panel;
        panel = new Models.Panel(Strings.t("s_tabs"), Strings.t("tab_toggle_vis"), entries, badges, i -> {
            String tk = allTabs.get(i);
            if (Models.TAB_ALL.equals(tk)) return;
            String[] opts = { Strings.t("tab_toggle_vis"), Strings.t("tab_move_up") };
            panel = new Models.Panel(Strings.tabLabel(tk), opts, opt -> {
                if (opt == 0) {
                    prefs.toggleHiddenTab(tk);
                } else {
                    List<String> ord = new ArrayList<>(tabs);
                    ord.remove(tk);
                    ord.add(Math.min(1, ord.size()), tk);
                    prefs.setTabOrder(ord);
                }
                rebuildTabs();
                applyFilter();
                panel = parent;
                openTabsPanel();
            }, panel);
        }, parent);
    }

    private void openRaPanel() {
        Models.Panel parent = panel;
        String[] entries = { Strings.t("s_ra_user"), Strings.t("s_ra_key"), Strings.t("s_ra_sync") };
        String[] badges = {
                prefs.getRaUser().isEmpty() ? "—" : prefs.getRaUser(),
                prefs.getRaKey().isEmpty() ? "—" : "••••",
                ""
        };
        panel = new Models.Panel(Strings.t("s_ra"), null, entries, badges, i -> {
            if (i == 0) promptText(Strings.t("s_ra_user"), prefs.getRaUser(), v -> prefs.setRaUser(v));
            else if (i == 1) promptText(Strings.t("s_ra_key"), prefs.getRaKey(), v -> prefs.setRaKey(v));
            else {
                panel = null;
                showBanner(Strings.t("s_ra_sync") + "…", -1f, 0);
                retroAch.sync(allGames, (cnt, sum) -> ui.post(() -> {
                    showBanner(Strings.t("s_ra_synced") + sum, -1f, 2600);
                    view.triggerRedraw();
                }));
            }
        }, parent);
    }

    private void toggleWebManager() {
        if (webManager.isRunning()) {
            webManager.stop();
            view.hideQrOverlay();
            showBanner(Strings.t("s_web_off"), -1f, 1800);
        } else if (webManager.start()) {
            String url = webManager.getUrl();
            showBanner(Strings.t("s_web_running") + url, -1f, 4000);
            view.showQrOverlay(url);
        }
        panel = null;
        view.triggerRedraw();
    }

    private void openLanguagePanel() {
        String[] entries = {
                Strings.t("lang_en"), Strings.t("lang_id"),
                Strings.t("lang_ms"), Strings.t("lang_es"), Strings.t("lang_ja")
        };
        String[] codes = { Strings.LANG_EN, Strings.LANG_ID, Strings.LANG_MS, Strings.LANG_ES, Strings.LANG_JA };
        panel = new Models.Panel(Strings.t("s_language"), entries, i -> {
            prefs.setLanguage(codes[i]);
            rebuildTabs();
            applyFilter();
            panel = null;
            showBanner(Strings.t("lang_changed"), -1f, 1800);
            onOpenSettings();
        }, panel);
        String cur = Strings.getLanguage();
        for (int i = 0; i < codes.length; i++) if (codes[i].equals(cur)) panel.at = i;
    }

    private void openAppearancePanel() {
        String[] fitNames = { Strings.t("fit_smart"), Strings.t("fit_contain"), Strings.t("fit_fill") };
        String[] ratioNames = { Strings.t("ratio_portrait"), Strings.t("ratio_square"), Strings.t("ratio_wide") };
        String[] sizeNames = { Strings.t("size_compact"), Strings.t("size_normal"), Strings.t("size_large") };
        String[] themeNames = { Strings.t("theme_orbit"), Strings.t("theme_oled"), Strings.t("theme_midnight"), Strings.t("theme_light"), Strings.t("theme_hc") };
        String[] layoutNames = { Strings.t("layout_classic"), Strings.t("layout_cinematic"), Strings.t("layout_compact") };
        String[] motionNames = { Strings.t("motion_dynamic"), Strings.t("motion_minimal"), Strings.t("motion_off") };

        String[] entries = {
                Strings.t("a_cover_fit"),
                Strings.t("a_card_ratio"),
                Strings.t("a_card_size"),
                Strings.t("a_theme"),
                Strings.t("s_hero_layout"),
                Strings.t("a_accent"),
                Strings.t("a_backdrop"),
                Strings.t("a_badges"),
                Strings.t("a_show_storage"),
                Strings.t("s_games_only"),
                Strings.t("s_merge_dup"),
                Strings.t("a_motion"),
                Strings.t("s_idle_saver"),
                Strings.t("s_eco_mode"),
                Strings.t("s_wallpaper"),
                Strings.t("s_wallpaper_clear")
        };
        String[] ecoNames = { Strings.t("eco_auto"), Strings.t("eco_on"), Strings.t("eco_off") };
        String[] badges = {
                fitNames[prefs.getCoverFit()],
                ratioNames[prefs.getCardRatio()],
                sizeNames[prefs.getCardSize()],
                themeNames[Math.max(0, Math.min(themeNames.length - 1, prefs.getTheme()))],
                layoutNames[Math.max(0, Math.min(2, prefs.getHeroLayout()))],
                "dynamic".equals(prefs.getAccentMode()) ? Strings.t("accent_dynamic") : prefs.getAccentMode(),
                prefs.isBackdropEnabled() ? Strings.t("on") : Strings.t("off"),
                prefs.isShowBadges() ? Strings.t("on") : Strings.t("off"),
                prefs.isShowStorage() ? Strings.t("on") : Strings.t("off"),
                prefs.isGamesOnlyAll() ? Strings.t("on") : Strings.t("off"),
                prefs.isMergeDuplicates() ? Strings.t("on") : Strings.t("off"),
                motionNames[prefs.getMotionMode()],
                prefs.isIdleSaver() ? Strings.t("on") : Strings.t("off"),
                ecoNames[Math.max(0, Math.min(2, prefs.getEcoMode()))],
                prefs.getWallpaperPath().isEmpty() ? Strings.t("off") : Strings.t("on"),
                ""
        };
        Models.Panel parent = panel;
        panel = new Models.Panel(Strings.t("s_appearance"), null, entries, badges, i -> {
            switch (i) {
                case 0: prefs.setCoverFit((prefs.getCoverFit() + 1) % 3); panel = parent; openAppearancePanel(); break;
                case 1: prefs.setCardRatio((prefs.getCardRatio() + 1) % 3); panel = parent; openAppearancePanel(); break;
                case 2: prefs.setCardSize((prefs.getCardSize() + 1) % 3); panel = parent; openAppearancePanel(); break;
                case 3: prefs.setTheme((prefs.getTheme() + 1) % themeNames.length); panel = parent; openAppearancePanel(); break;
                case 4: prefs.setHeroLayout((prefs.getHeroLayout() + 1) % 3); panel = parent; openAppearancePanel(); break;
                case 5: openAccentPanel(); break;
                case 6: prefs.setBackdropEnabled(!prefs.isBackdropEnabled()); panel = parent; openAppearancePanel(); break;
                case 7: prefs.setShowBadges(!prefs.isShowBadges()); panel = parent; openAppearancePanel(); break;
                case 8: prefs.setShowStorage(!prefs.isShowStorage()); panel = parent; openAppearancePanel(); break;
                case 9: prefs.setGamesOnlyAll(!prefs.isGamesOnlyAll()); applyFilter(); panel = parent; openAppearancePanel(); break;
                case 10: prefs.setMergeDuplicates(!prefs.isMergeDuplicates()); applyFilter(); panel = parent; openAppearancePanel(); break;
                case 11: prefs.setMotionMode((prefs.getMotionMode() + 1) % 3); panel = parent; openAppearancePanel(); break;
                case 12: prefs.setIdleSaver(!prefs.isIdleSaver()); panel = parent; openAppearancePanel(); break;
                case 13: prefs.setEcoMode((prefs.getEcoMode() + 1) % 3); panel = parent; openAppearancePanel(); break;
                case 14: pickWallpaper(); break;
                case 15: prefs.setWallpaperPath(""); view.reloadWallpaper(); panel = parent; openAppearancePanel(); break;
            }
        }, parent);
    }

    private void openAccentPanel() {
        String[] labels = {
                Strings.t("accent_dynamic"), Strings.t("accent_amber"), Strings.t("accent_mint"),
                Strings.t("accent_sky"), Strings.t("accent_lavender"), Strings.t("accent_coral"), Strings.t("accent_hex")
        };
        String[] vals = { "dynamic", "#FFD373", "#78FFD2", "#79CAFF", "#BAA4FF", "#FF887F", null };
        Models.Panel parent = panel;
        panel = new Models.Panel(Strings.t("a_accent"), labels, i -> {
            if (vals[i] == null) {
                promptText(Strings.t("accent_hex"), "#FFD373", v -> {
                    if (v != null && v.matches("#[0-9a-fA-F]{6}")) prefs.setAccentMode(v);
                    view.triggerRedraw();
                });
            } else {
                prefs.setAccentMode(vals[i]);
                panel = parent;
                view.triggerRedraw();
            }
        }, parent);
    }

    private void openControlsPanel() {
        String[] sp = { Strings.t("speed_relaxed"), Strings.t("speed_normal"), Strings.t("speed_fast") };
        String[] vols = { Strings.t("vol_low"), Strings.t("vol_med"), Strings.t("vol_high") };
        Models.Panel parent = panel;
        String[] entries = {
                Strings.t("c_swap_ab"),
                Strings.t("c_haptics"),
                Strings.t("c_sfx"),
                Strings.t("c_sfx_vol"),
                Strings.t("c_repeat"),
                Strings.t("s_remap"),
                Strings.t("c_guide")
        };
        String[] badges = {
                prefs.isSwapAB() ? Strings.t("on") : Strings.t("off"),
                prefs.isHaptics() ? Strings.t("on") : Strings.t("off"),
                prefs.isSfx() ? Strings.t("on") : Strings.t("off"),
                vols[Math.max(0, Math.min(2, prefs.getSfxVolume()))],
                sp[prefs.getRepeatSpeed()],
                "", ""
        };
        panel = new Models.Panel(Strings.t("s_controls"), null, entries, badges, i -> {
            if (i == 0) { prefs.setSwapAB(!prefs.isSwapAB()); sfxPlay(Sfx.TOGGLE); panel = parent; openControlsPanel(); }
            else if (i == 1) { prefs.setHaptics(!prefs.isHaptics()); sfxPlay(Sfx.TOGGLE); panel = parent; openControlsPanel(); }
            else if (i == 2) { prefs.setSfx(!prefs.isSfx()); if (prefs.isSfx()) sfxPlay(Sfx.TOGGLE); panel = parent; openControlsPanel(); }
            else if (i == 3) { prefs.setSfxVolume((prefs.getSfxVolume() + 1) % 3); sfxPlay(Sfx.SELECT); panel = parent; openControlsPanel(); }
            else if (i == 4) { prefs.setRepeatSpeed((prefs.getRepeatSpeed() + 1) % 3); sfxPlay(Sfx.TOGGLE); panel = parent; openControlsPanel(); }
            else if (i == 5) openRemapPanel();
            else showInfoDialog(Strings.t("c_guide"), Strings.t("guide_body"));
        }, parent);
    }

    private void openRemapPanel() {
        String[] btns = { "X", "Y", "L2", "R2", "L3", "R3" };
        String[] defs = { "fav", "details", "sort", "search", "cats", "random" };
        String[] acts = { "fav", "details", "sort", "search", "cats", "random", "grid", "insights" };
        String[] entries = new String[btns.length];
        String[] badges = new String[btns.length];
        for (int i = 0; i < btns.length; i++) {
            entries[i] = btns[i];
            badges[i] = prefs.getButtonAction(btns[i], defs[i]);
        }
        Models.Panel parent = panel;
        panel = new Models.Panel(Strings.t("s_remap"), null, entries, badges, i -> {
            String cur = prefs.getButtonAction(btns[i], defs[i]);
            int at = 0;
            for (int k = 0; k < acts.length; k++) if (acts[k].equals(cur)) at = k;
            prefs.setButtonAction(btns[i], acts[(at + 1) % acts.length]);
            panel = parent;
            openRemapPanel();
        }, parent);
    }

    private void openOtaPanel() {
        Models.Panel parent = panel;
        String curVer = ota.currentVersion();
        String sub = "github.com/" + OtaUpdater.REPO + " · v" + curVer;
        String[] entries = {
                Strings.t("s_ota"),
                Strings.t("s_ota_auto")
        };
        String[] badges = {
                pendingUpdate != null ? ("v" + pendingUpdate.version) : "",
                prefs.isOtaAutoCheck() ? Strings.t("on") : Strings.t("off")
        };
        panel = new Models.Panel(Strings.t("s_ota"), sub, entries, badges, i -> {
            if (i == 0) {
                panel = null;
                showBanner(Strings.t("ota_checking"), -1f, 0);
                ota.checkForUpdates((latest, newer, err) -> ui.post(() -> {
                    prefs.setLastOtaCheck(System.currentTimeMillis());
                    if (err != null) {
                        showBanner(Strings.t("ota_failed") + " (" + err + ")", -1f, 2800);
                        return;
                    }
                    if (!newer || latest == null) {
                        pendingUpdate = null;
                        sfxPlay(Sfx.SELECT);
                        showBanner(Strings.t("ota_uptodate") + curVer, -1f, 2400);
                        return;
                    }
                    pendingUpdate = latest;
                    sfxPlay(Sfx.FAV_ON);
                    showOtaDialog(latest);
                }));
            } else {
                prefs.setOtaAutoCheck(!prefs.isOtaAutoCheck());
                sfxPlay(Sfx.TOGGLE);
                panel = parent;
                openOtaPanel();
            }
        }, parent);
    }

    private void showOtaDialog(OtaUpdater.ReleaseInfo info) {
        String msg = (info.notes == null || info.notes.isEmpty())
                ? (Strings.t("ota_available") + info.version)
                : info.notes;
        new AlertDialog.Builder(this)
                .setTitle(Strings.t("ota_available") + info.version)
                .setMessage(msg)
                .setPositiveButton(Strings.t("ota_install_now"), (d, w) -> startOtaInstall(info))
                .setNegativeButton(Strings.t("ota_later"), null)
                .show();
    }

    private void startOtaInstall(OtaUpdater.ReleaseInfo info) {
        if (!ota.canInstallPackages()) {
            showBanner(Strings.t("ota_need_perm"), -1f, 3200);
            ota.openInstallPermission(this);
            return;
        }
        showBanner(Strings.t("ota_downloading") + " 0%", 0f, 0);
        ota.downloadApk(info, new OtaUpdater.DownloadCallback() {
            @Override public void onProgress(float progress, String label) {
                ui.post(() -> showBanner(label, progress, 0));
            }
            @Override public void onDone(File apkFile, String error) {
                ui.post(() -> {
                    if (apkFile == null) {
                        showBanner(Strings.t("ota_failed") + (error != null ? " (" + error + ")" : ""), -1f, 2800);
                        return;
                    }
                    showBanner(null, -1f, 0);
                    ota.installApk(Main.this, apkFile);
                });
            }
        });
    }

    private void openBatchScrapePanel() {
        List<String> list = new ArrayList<>();
        if (scraper.isBatchRunning()) {
            list.add(Strings.t("sc_batch_cancel"));
        } else {
            list.add(Strings.t("sc_batch_missing"));
            list.add(Strings.t("sc_batch_all"));
        }
        panel = new Models.Panel(Strings.t("s_scrape_batch"), Strings.t("sc_sources_desc"),
                list.toArray(new String[0]), null, i -> {
            if (scraper.isBatchRunning()) {
                scraper.cancelBatch();
            } else {
                scraper.fetchBatch(allGames, systems, i == 0);
            }
            panel = null;
        }, panel);
    }

    private void openScraperSettingsPanel() {
        Models.Panel parent = panel;
        String[] entries = { Strings.t("sc_auto"), Strings.t("sc_sgdb_key") };
        String[] badges = {
                prefs.isAutoFetch() ? Strings.t("on") : Strings.t("off"),
                prefs.getSgdbKey().isEmpty() ? Strings.t("off") : Strings.t("on")
        };
        panel = new Models.Panel(Strings.t("s_scrape_settings"), Strings.t("sc_sources_desc"), entries, badges, i -> {
            if (i == 0) {
                prefs.setAutoFetch(!prefs.isAutoFetch());
                panel = parent;
                openScraperSettingsPanel();
            } else {
                promptText(Strings.t("sc_sgdb_hint"), prefs.getSgdbKey(), v -> {
                    prefs.setSgdbKey(v);
                    showBanner(Strings.t("sc_sgdb_saved"), -1f, 1800);
                });
            }
        }, parent);
    }

    @Override
    public void onOpenSort() {
        String[] entries = {
                Strings.t("sort_title"), Strings.t("sort_recent"), Strings.t("sort_plays"),
                Strings.t("sort_playtime"), Strings.t("sort_size"), Strings.t("sort_fav"), Strings.t("sort_system")
        };
        panel = new Models.Panel(Strings.t("sort"), entries, i -> {
            prefs.setSortMode(i);
            panel = null;
            applyFilter();
        }, null);
        panel.at = prefs.getSortMode();
        view.triggerRedraw();
    }

    private void openQuickFilterPanel() {
        String[] entries = {
                Strings.t("filter_all"), Strings.t("filter_fav"), Strings.t("filter_unplayed"),
                Strings.t("filter_no_cover"), Strings.t("filter_duplicates")
        };
        panel = new Models.Panel(Strings.t("quick_filter"), entries, i -> {
            quickFilter = i;
            pos = 0;
            panel = null;
            applyFilter();
        }, panel);
        panel.at = quickFilter;
    }

    @Override
    public void onOpenSearch() {
        promptText(Strings.t("search"), searchQuery, v -> {
            searchQuery = v == null ? "" : v.trim();
            pos = 0;
            applyFilter();
        });
    }

    private void openCollectionsPanel() {
        LinkedHashMap<String, Set<String>> cols = prefs.getCollections();
        List<String> names = new ArrayList<>(cols.keySet());
        String[] entries = new String[names.size() + 1];
        entries[0] = "+ " + Strings.t("new_collection");
        for (int i = 0; i < names.size(); i++) {
            entries[i + 1] = names.get(i) + "  (" + cols.get(names.get(i)).size() + ")";
        }
        Models.Panel parent = panel;
        panel = new Models.Panel(Strings.t("s_collections"), entries, i -> {
            if (i == 0) {
                promptText(Strings.t("collection_name"), "", v -> {
                    if (v != null && !v.trim().isEmpty()) {
                        LinkedHashMap<String, Set<String>> c2 = prefs.getCollections();
                        c2.putIfAbsent(v.trim(), new LinkedHashSet<>());
                        prefs.saveCollections(c2);
                        rebuildTabs();
                        showBanner(Strings.t("collection_created"), -1f, 1600);
                        panel = parent;
                        openCollectionsPanel();
                    }
                });
            } else {
                String colName = names.get(i - 1);
                new AlertDialog.Builder(this)
                        .setTitle(colName)
                        .setMessage(Strings.t("delete_collection_q"))
                        .setPositiveButton(Strings.t("delete"), (d, w) -> {
                            LinkedHashMap<String, Set<String>> c2 = prefs.getCollections();
                            c2.remove(colName);
                            prefs.saveCollections(c2);
                            rebuildTabs();
                            applyFilter();
                            panel = parent;
                            openCollectionsPanel();
                        })
                        .setNegativeButton(Strings.t("cancel"), null)
                        .show();
            }
        }, parent);
    }

    private void openDuplicatesPanel() {
        List<Models.GameEntry> dups = new ArrayList<>();
        for (Models.GameEntry g : allGames) {
            if (g.isDuplicate && !g.hidden) dups.add(g);
        }
        if (dups.isEmpty()) {
            showInfoDialog(Strings.t("s_duplicates"), Strings.t("dup_none"));
            return;
        }
        String[] entries = new String[dups.size()];
        String[] badges = new String[dups.size()];
        for (int i = 0; i < dups.size(); i++) {
            Models.GameEntry g = dups.get(i);
            entries[i] = g.title;
            badges[i] = g.source != null ? Registry.shortBadge(g.system, systems) : (g.pkg != null && g.pkg.length() > 14 ? g.pkg.substring(0, 14) : g.system);
        }
        panel = new Models.Panel(Strings.t("dup_header"), Strings.t("dup_tap_hide"), entries, badges, i -> {
            Models.GameEntry g = dups.get(i);
            g.hidden = true;
            prefs.setHidden(g.id, true);
            for (Models.GameEntry x : allGames) x.isDuplicate = false;
            panel = null;
            rescan();
        }, panel);
    }

    private void openFocusPanel() {
        Models.FocusAudit fa = Focus.audit(this, allGames);
        String sub = fa.supported
                ? ((fa.companionAlive ? Strings.t("f_connected") : Strings.t("f_waiting"))
                    + " · " + (fa.missingGames.isEmpty() ? Strings.t("f_all_covered") : (Strings.t("f_missing_count") + fa.missingGames.size())))
                : Strings.t("f_not_supported");
        String[] entries = {
                Strings.t("f_apply_direct"),
                Strings.t("f_view_missing"),
                Strings.t("f_export_script"),
                Strings.t("f_toggle_auto")
        };
        Models.Panel parent = panel;
        panel = new Models.Panel(Strings.t("s_focus"), sub, entries, null, i -> {
            if (i == 0) {
                if (!fa.supported) { showBanner(Strings.t("f_not_supported"), -1f, 2200); return; }
                if (!Settings.System.canWrite(this)) {
                    showBanner(Strings.t("f_apply_need_perm"), -1f, 2400);
                    try {
                        Intent intent = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                Uri.parse("package:" + getPackageName()));
                        startActivity(intent);
                    } catch (Exception ignored) {}
                    return;
                }
                if (Focus.applyDirectly(this, allGames)) {
                    showBanner(Strings.t("f_apply_ok"), -1f, 2200);
                    panel = parent;
                    openFocusPanel();
                }
            } else if (i == 1) {
                String body = fa.missingGames.isEmpty() ? Strings.t("f_all_covered") : String.join("\n", fa.missingGames);
                showInfoDialog(Strings.t("f_view_missing"), body);
            } else if (i == 2) {
                File f = Focus.exportCompanionScript(fa.missingGames);
                if (f != null) showBanner(Strings.t("f_script_saved"), -1f, 2600);
            } else {
                prefs.setFocusAutoSync(!prefs.isFocusAutoSync());
                if (prefs.isFocusAutoSync()) Focus.signal(this);
                panel = parent;
                openFocusPanel();
            }
        }, parent);
    }

    private void openSystemsPanel(String filter) {
        List<String> keys = new ArrayList<>();
        String q = filter == null ? "" : filter.trim().toLowerCase(Locale.US);
        for (String k : systems.keySet()) {
            if (q.isEmpty() || k.toLowerCase(Locale.US).contains(q)) keys.add(k);
        }
        String[] entries = new String[keys.size() + 1];
        entries[0] = "⌕ " + Strings.t("sys_search");
        for (int i = 0; i < keys.size(); i++) {
            Models.SystemDef sd = systems.get(keys.get(i));
            entries[i + 1] = sd.name + (sd.exts.isEmpty() ? "" : "  (" + String.join(" ", sd.exts) + ")");
        }
        Models.Panel parent = panel;
        panel = new Models.Panel(Strings.t("s_systems"), String.valueOf(keys.size()), entries, null, i -> {
            if (i == 0) {
                promptText(Strings.t("sys_search"), filter, v -> {
                    panel = parent;
                    openSystemsPanel(v);
                });
            } else {
                String sysName = keys.get(i - 1);
                chooseEmulatorFor(null, sysName);
            }
        }, parent);
    }

    private void promptAddSystem() {
        promptText(Strings.t("sys_name_hint"), "", name -> {
            if (name == null || name.trim().isEmpty()) return;
            promptText(Strings.t("sys_ext_hint"), "", exts -> {
                prefs.saveCustomSystem(name.trim(), exts, "");
                systems = prefs.getAllSystems();
                showBanner(Strings.t("sys_saved"), -1f, 2000);
                rescan();
            });
        });
    }

    private void openFolderBrowser(File dir) {
        if (dir == null) {
            List<File> vols = new ArrayList<>();
            try {
                StorageManager sm = (StorageManager) getSystemService(Context.STORAGE_SERVICE);
                if (sm != null) {
                    for (StorageVolume v : sm.getStorageVolumes()) {
                        if (v.getDirectory() != null && v.getDirectory().exists()) vols.add(v.getDirectory());
                    }
                }
            } catch (Exception ignored) {}
            if (vols.isEmpty()) vols.add(Environment.getExternalStorageDirectory());
            String[] names = new String[vols.size()];
            for (int i = 0; i < vols.size(); i++) names[i] = vols.get(i).getAbsolutePath();
            panel = new Models.Panel(Strings.t("s_add_folder"), names, i -> openFolderBrowser(vols.get(i)), panel);
            return;
        }
        List<File> subDirs = new ArrayList<>();
        File[] list = dir.listFiles();
        if (list != null) {
            for (File f : list) if (f.isDirectory() && !f.isHidden()) subDirs.add(f);
            Collections.sort(subDirs, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        }
        String[] entries = new String[subDirs.size() + 1];
        entries[0] = Strings.t("folder_use");
        for (int i = 0; i < subDirs.size(); i++) entries[i + 1] = subDirs.get(i).getName();
        panel = new Models.Panel(dir.getName().isEmpty() ? dir.getAbsolutePath() : dir.getName(),
                dir.getAbsolutePath(), entries, null, i -> {
            if (i == 0) {
                prefs.addExtraRoot(dir.getAbsolutePath());
                showBanner(Strings.t("folder_added"), -1f, 1800);
                panel = null;
                rescan();
            } else {
                openFolderBrowser(subDirs.get(i - 1));
            }
        }, panel);
    }

    private void openManageFoldersPanel() {
        List<String> roots = new ArrayList<>(prefs.getExtraRoots());
        if (roots.isEmpty()) { showInfoDialog(Strings.t("s_manage_folders"), Strings.t("folder_none")); return; }
        Models.Panel parent = panel;
        panel = new Models.Panel(Strings.t("s_manage_folders"), roots.toArray(new String[0]), i -> {
            prefs.removeExtraRoot(roots.get(i));
            panel = null;
            rescan();
        }, parent);
    }

    private void openHiddenPanel() {
        List<Models.GameEntry> hidden = new ArrayList<>();
        for (Models.GameEntry g : allGames) if (g.hidden) hidden.add(g);
        if (hidden.isEmpty()) { showInfoDialog(Strings.t("s_hidden"), Strings.t("hidden_none")); return; }
        String[] entries = new String[hidden.size() + 1];
        entries[0] = Strings.t("hidden_unhide_all");
        for (int i = 0; i < hidden.size(); i++) entries[i + 1] = hidden.get(i).title;
        panel = new Models.Panel(Strings.t("s_hidden"), entries, i -> {
            if (i == 0) prefs.unhideAll();
            else prefs.setHidden(hidden.get(i - 1).id, false);
            panel = null;
            rescan();
        }, panel);
    }

    private void openBackupPanel() {
        List<File> backups = prefs.listBackups();
        String[] entries = {
                Strings.t("b_export"),
                Strings.t("b_import"),
                Strings.t("s_backup_history"),
                Strings.t("s_auto_backup")
        };
        String[] badges = {
                "", "",
                String.valueOf(backups.size()),
                prefs.isAutoBackup() ? Strings.t("on") : Strings.t("off")
        };
        Models.Panel parent = panel;
        panel = new Models.Panel(Strings.t("s_backup"), Prefs.backupDir().getAbsolutePath(), entries, badges, i -> {
            if (i == 0) {
                int n = prefs.exportDatedBackup();
                if (n >= 0) showBanner(Strings.t("b_export_ok") + n + Strings.t("b_covers_suffix"), -1f, 2600);
                else showBanner(Strings.t("b_export_fail"), -1f, 2200);
            } else if (i == 1) {
                int n = prefs.importBackup();
                if (n >= 0) {
                    images.clearAll();
                    showBanner(Strings.t("b_import_ok") + n + Strings.t("b_covers_suffix"), -1f, 2600);
                    panel = null;
                    rescan();
                } else showBanner(Strings.t("b_import_fail"), -1f, 2200);
            } else if (i == 2) {
                if (backups.isEmpty()) { showBanner(Strings.t("b_import_fail"), -1f, 2000); return; }
                String[] names = new String[backups.size()];
                for (int k = 0; k < backups.size(); k++) names[k] = backups.get(k).getName();
                panel = new Models.Panel(Strings.t("s_backup_history"), names, idx -> {
                    int n = prefs.importBackupFile(backups.get(idx));
                    if (n >= 0) { images.clearAll(); showBanner(Strings.t("b_import_ok") + n + Strings.t("b_covers_suffix"), -1f, 2600); panel = null; rescan(); }
                }, panel);
            } else {
                prefs.setAutoBackup(!prefs.isAutoBackup());
                panel = parent;
                openBackupPanel();
            }
        }, parent);
    }

    private void openHomeChooser() {
        try {
            showBanner(Strings.t("launcher_desc"), -1f, 2200);
            Intent i = new Intent(Settings.ACTION_HOME_SETTINGS);
            startActivity(i);
        } catch (Exception e) {
            try {
                Intent i = new Intent(Intent.ACTION_MAIN);
                i.addCategory(Intent.CATEGORY_HOME);
                startActivity(Intent.createChooser(i, "Orbit"));
            } catch (Exception ignored) {}
        }
    }

    private void requestAllFilesPermission() {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            } catch (Exception ignored) {}
        }
    }

    // --- Game Details Panel (Y button) ---
    @Override
    public void onOpenDetails() {
        Models.GameEntry g = currentGame();
        if (g == null) return;
        String sub = g.system + (g.size > 0 ? " · " + android.text.format.Formatter.formatShortFileSize(this, g.size) : "")
                + (g.playtimeMs >= 60_000L ? " · " + Strings.formatDuration(g.playtimeMs) : "");

        List<String> list = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();

        list.add(Strings.t("d_play")); acts.add(() -> { panel = null; onLaunchCurrent(); });
        list.add(Strings.t("d_media_open")); acts.add(() -> {
            List<File> shots = MediaHelper.screenshotsFor(g);
            if (shots.isEmpty()) showBanner(Strings.t("d_media_none_short"), -1f, 2400);
            else { panel = null; view.showGallery(shots); }
        });
        if (SaveBackup.detectSaveDir(g) != null) {
            list.add(Strings.t("d_backup_save")); acts.add(() -> {
                int n = SaveBackup.backupGameSave(g);
                if (n >= 0) showBanner(Strings.t("d_save_ok") + n, -1f, 2200);
                else showBanner(Strings.t("d_save_none"), -1f, 2000);
            });
        }
        list.add(Strings.t("d_cover_picker")); acts.add(() -> openCoverPickerFor(g));
        list.add(Strings.t("d_fetch_online")); acts.add(() -> { panel = null; scraper.fetchOne(g, systems, true); showBanner(g.title + "…", -1f, 1500); });
        list.add(Strings.t("d_wiki_query")); acts.add(() -> promptText(Strings.t("d_wiki_query"), Registry.wikiQueryFor(g), v -> {
            prefs.setWikiOverride(g.id, v);
            g.wikiTitle = v;
            scraper.fetchOne(g, systems, true);
        }));
        list.add(Strings.t("d_local_cover")); acts.add(() -> pickLocalCover(g));
        list.add(Strings.t("d_reset_cover")); acts.add(() -> {
            File f = images.coverFileFor(g);
            if (f.exists()) f.delete();
            g.hasCover = false;
            images.evict(g);
            view.triggerRedraw();
        });
        list.add(Strings.t("d_framing")); acts.add(() -> {
            String[] opts = { Strings.t("auto"), Strings.t("fit_smart"), Strings.t("fit_contain"), Strings.t("fit_fill") };
            panel = new Models.Panel(Strings.t("d_framing"), opts, idx -> {
                prefs.setGameCoverFit(g.id, idx - 1);
                panel = null;
                view.triggerRedraw();
            }, panel);
        });
        list.add(Strings.t("d_collection")); acts.add(() -> openGameCollectionsPanel(g));
        list.add(Strings.t("d_edit_title")); acts.add(() -> promptText(Strings.t("d_edit_title"), g.title, v -> {
            if (v != null && !v.trim().isEmpty()) {
                prefs.setTitleOverride(g.id, v.trim());
                g.title = v.trim();
                applyFilter();
            }
        }));
        list.add(Strings.t("d_edit_desc")); acts.add(() -> promptText(Strings.t("d_edit_desc"), g.desc, v -> {
            prefs.setDescOverride(g.id, v);
            g.desc = v;
            view.triggerRedraw();
        }));
        list.add(Strings.t("d_change_system")); acts.add(() -> chooseSystemFor(g));
        if (g.source != null) {
            list.add(Strings.t("d_emulator")); acts.add(() -> chooseEmulatorFor(g, g.system));
            list.add(Strings.t("d_launch_args")); acts.add(() -> promptText(Strings.t("d_launch_args_hint"), prefs.getLaunchArgs(g.id), v -> prefs.setLaunchArgs(g.id, v)));
            list.add(Strings.t("d_verify_rom")); acts.add(() -> {
                boolean ok = new File(g.source).exists();
                g.missingRom = !ok;
                showBanner(Strings.t(ok ? "d_rom_ok" : "d_rom_missing"), -1f, 2200);
                view.triggerRedraw();
            });
            list.add(Strings.t("d_delete_rom")); acts.add(() -> {
                new AlertDialog.Builder(this)
                        .setTitle(g.title)
                        .setMessage(Strings.t("d_delete_rom_q") + "\n" + g.source)
                        .setPositiveButton(Strings.t("delete"), (d, w) -> {
                            File f = new File(g.source);
                            if (f.exists() && f.delete()) {
                                showBanner(Strings.t("d_rom_deleted"), -1f, 1800);
                                panel = null;
                                rescan();
                            }
                        })
                        .setNegativeButton(Strings.t("cancel"), null)
                        .show();
            });
        } else {
            list.add(Strings.t("d_custom_activity")); acts.add(() -> promptText(Strings.t("d_activity_hint"), prefs.getCustomActivity(g.id), v -> prefs.setCustomActivity(g.id, v)));
        }
        if (Models.SYS_NUP.equals(g.system) || Registry.PEANUTS_PKG.equals(g.pkg)) {
            list.add(Strings.t("d_peanuts")); acts.add(() -> openPeanutsPanel(g));
        }
        if (g.plays > 0 || g.playtimeMs > 0) {
            list.add(Strings.t("d_reset_stats")); acts.add(() -> {
                prefs.resetStats(g.id);
                g.plays = 0; g.lastPlayed = 0; g.playtimeMs = 0;
                view.triggerRedraw();
            });
        }
        list.add(g.hidden ? Strings.t("d_unhide") : Strings.t("d_hide"));
        acts.add(() -> {
            g.hidden = !g.hidden;
            prefs.setHidden(g.id, g.hidden);
            panel = null;
            applyFilter();
        });

        panel = new Models.Panel(g.title, sub, list.toArray(new String[0]), null, i -> acts.get(i).run(), null);
        view.triggerRedraw();
    }

    private void openGameCollectionsPanel(Models.GameEntry g) {
        LinkedHashMap<String, Set<String>> cols = prefs.getCollections();
        List<String> names = new ArrayList<>(cols.keySet());
        String[] entries = new String[names.size() + 1];
        String[] badges = new String[names.size() + 1];
        entries[0] = "+ " + Strings.t("new_collection");
        badges[0] = "";
        for (int i = 0; i < names.size(); i++) {
            entries[i + 1] = names.get(i);
            badges[i + 1] = cols.get(names.get(i)).contains(g.id) ? "✓" : "";
        }
        Models.Panel parent = panel;
        panel = new Models.Panel(Strings.t("d_collection"), null, entries, badges, i -> {
            if (i == 0) {
                promptText(Strings.t("collection_name"), "", v -> {
                    if (v != null && !v.trim().isEmpty()) {
                        LinkedHashMap<String, Set<String>> c2 = prefs.getCollections();
                        Set<String> set = c2.computeIfAbsent(v.trim(), k -> new LinkedHashSet<>());
                        set.add(g.id);
                        prefs.saveCollections(c2);
                        rebuildTabs();
                        panel = parent;
                        openGameCollectionsPanel(g);
                    }
                });
            } else {
                String n = names.get(i - 1);
                Set<String> set = cols.get(n);
                if (set.contains(g.id)) set.remove(g.id);
                else set.add(g.id);
                prefs.saveCollections(cols);
                panel = parent;
                openGameCollectionsPanel(g);
            }
        }, parent);
    }

    private void openPeanutsPanel(Models.GameEntry g) {
        Models.Panel parent = panel;
        String[] entries = {
                Strings.t("d_peanut_id"),
                Strings.t("d_peanut_mode")
        };
        String[] badges = {
                g.titleId != null ? g.titleId : "—",
                prefs.isPeanutAppOnly(g.id) ? Strings.t("d_peanut_app") : Strings.t("d_peanut_auto")
        };
        panel = new Models.Panel(Strings.t("d_peanuts"), null, entries, badges, i -> {
            if (i == 0) {
                promptText(Strings.t("d_peanut_id"), g.titleId, v -> {
                    prefs.setPeanutId(g.id, v);
                    g.titleId = v;
                    view.triggerRedraw();
                });
            } else {
                prefs.setPeanutAppOnly(g.id, !prefs.isPeanutAppOnly(g.id));
                panel = parent;
                openPeanutsPanel(g);
            }
        }, parent);
    }

    private void chooseSystemFor(Models.GameEntry g) {
        List<String> keys = new ArrayList<>(systems.keySet());
        panel = new Models.Panel(Strings.t("d_change_system"), keys.toArray(new String[0]), i -> {
            String sys = keys.get(i);
            prefs.setSystemOverride(g.id, sys);
            g.system = sys;
            rebuildTabs();
            applyFilter();
            panel = null;
        }, panel);
    }

    private void chooseEmulatorFor(Models.GameEntry g, String sysName) {
        PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = pm.queryIntentActivities(main, 0);
        Collections.sort(apps, new ResolveInfo.DisplayNameComparator(pm));
        List<String> labels = new ArrayList<>();
        List<String> pkgs = new ArrayList<>();
        for (ResolveInfo ri : apps) {
            String pkg = ri.activityInfo.packageName;
            if (getPackageName().equals(pkg)) continue;
            String lbl = String.valueOf(ri.loadLabel(pm));
            labels.add(lbl);
            pkgs.add(pkg);
        }
        panel = new Models.Panel(g != null ? Strings.t("d_emulator") : (Strings.t("d_sys_emulator") + sysName),
                labels.toArray(new String[0]), i -> {
            String p = pkgs.get(i);
            if (g != null) {
                prefs.setGameEmulator(g.id, p);
                g.pkg = p;
            } else {
                prefs.setSystemEmulator(sysName, p);
            }
            panel = null;
            showBanner(labels.get(i), -1f, 1600);
        }, panel);
    }

    private void openCoverPickerFor(Models.GameEntry g) {
        openCoverPickerWithQuery(g, Registry.wikiQueryFor(g));
    }

    private void openCoverPickerWithQuery(Models.GameEntry g, String initialQuery) {
        panel = null;
        showBanner(Strings.t("picker_searching"), -1f, 0);
        view.setPickerSearchAction(() -> promptText(Strings.t("search"), initialQuery, q -> {
            if (q != null && !q.trim().isEmpty()) {
                prefs.setWikiOverride(g.id, q.trim());
                g.wikiTitle = q.trim();
                openCoverPickerWithQuery(g, q.trim());
            }
        }));
        coverSearch.searchWithQuery(g, initialQuery, systems, new CoverSearch.SearchCallback() {
            @Override public void onResults(List<CoverSearch.Candidate> cands) {
                ui.post(() -> {
                    showBanner(null, -1f, 0);
                    view.showCoverPicker(cands, idx -> {
                        CoverSearch.Candidate chosen = cands.get(idx);
                        coverSearch.applyCandidate(chosen, images.coverFileFor(g), (ok, src) -> ui.post(() -> {
                            if (ok) {
                                g.hasCover = true;
                                g.metaSource = src;
                                prefs.setMetaSource(g.id, src);
                                images.evict(g);
                                showBanner(Strings.t("d_cover_saved"), -1f, 1600);
                                view.triggerRedraw();
                            }
                        }));
                    }, null);
                });
            }
            @Override public void onPreviewLoaded() {
                ui.post(() -> view.triggerRedraw());
            }
        });
    }

    private void pickWallpaper() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(Intent.createChooser(i, Strings.t("s_wallpaper")), REQ_PICK_WALLPAPER); }
        catch (Exception ignored) {}
    }

    private void pickLocalCover(Models.GameEntry g) {
        coverPickTarget = g;
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(i, Strings.t("d_local_cover")), REQ_PICK_COVER);
        } catch (Exception e) {
            showBanner(Strings.t("d_cover_failed"), -1f, 1800);
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_PICK_WALLPAPER && res == RESULT_OK && data != null && data.getData() != null) {
            try {
                File wp = new File(Prefs.publicOrbitDir(), "wallpaper.jpg");
                try (InputStream in = getContentResolver().openInputStream(data.getData());
                     FileOutputStream out = new FileOutputStream(wp)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                prefs.setWallpaperPath(wp.getAbsolutePath());
                view.reloadWallpaper();
                showBanner(Strings.t("s_wallpaper"), -1f, 1600);
            } catch (Exception ignored) {}
            return;
        }
        if (req == REQ_PICK_COVER && res == RESULT_OK && data != null && data.getData() != null && coverPickTarget != null) {
            Uri uri = data.getData();
            Models.GameEntry g = coverPickTarget;
            File dst = images.coverFileFor(g);
            try (InputStream in = getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(dst)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                g.hasCover = true;
                g.metaSource = "Local";
                prefs.setMetaSource(g.id, "Local");
                images.evict(g);
                showBanner(Strings.t("d_cover_saved"), -1f, 1600);
                view.triggerRedraw();
            } catch (Exception e) {
                showBanner(Strings.t("d_cover_failed"), -1f, 1800);
            }
        }
    }

    private int countDuplicates() {
        int c = 0;
        for (Models.GameEntry g : allGames) if (g.isDuplicate && !g.hidden) c++;
        return c;
    }

    private void promptText(String title, String initial, Models.Edit cb) {
        EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setText(initial == null ? "" : initial);
        et.selectAll();
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(et)
                .setPositiveButton(Strings.t("save"), (d, w) -> cb.edit(et.getText().toString()))
                .setNegativeButton(Strings.t("cancel"), null)
                .show();
    }

    private void showInfoDialog(String title, String body) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(body)
                .setPositiveButton(Strings.t("close"), null)
                .show();
    }
}
