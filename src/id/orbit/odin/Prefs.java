package id.orbit.odin;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Typed SharedPreferences wrapper with full JSON Backup/Export/Import
 * (including cover files) stored in /sdcard/Orbit/backup/.
 */
public final class Prefs {
    public static final String PREF_NAME = "orbit";
    public static final String BACKUP_DIR_NAME = "Orbit/backup";
    public static final String BACKUP_FILE = "orbit_backup.json";

    public static final int SORT_TITLE = 0;
    public static final int SORT_RECENT = 1;
    public static final int SORT_PLAYS = 2;
    public static final int SORT_PLAYTIME = 3;
    public static final int SORT_SIZE = 4;
    public static final int SORT_FAV = 5;
    public static final int SORT_SYSTEM = 6;

    public static final int FIT_SMART = 0;
    public static final int FIT_CONTAIN = 1;
    public static final int FIT_FILL = 2;

    public static final int RATIO_PORTRAIT = 0;
    public static final int RATIO_SQUARE = 1;
    public static final int RATIO_WIDE = 2;

    public static final int THEME_ORBIT = 0;
    public static final int THEME_OLED = 1;
    public static final int THEME_MIDNIGHT = 2;

    public static final int MOTION_DYNAMIC = 0;
    public static final int MOTION_MINIMAL = 1;
    public static final int MOTION_OFF = 2;

    private final SharedPreferences sp;
    private final Context ctx;

    public Prefs(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.sp = this.ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        Strings.setLanguage(getLanguage());
    }

    public SharedPreferences raw() { return sp; }

    // Language (default English! Supports en, id, ms, es, ja)
    public String getLanguage() { return sp.getString("lang", Strings.LANG_EN); }
    public void setLanguage(String code) {
        sp.edit().putString("lang", Strings.normalizeLang(code)).apply();
        Strings.setLanguage(code);
    }

    // Appearance & Layout
    public int getCoverFit() { return sp.getInt("coverFit", FIT_SMART); }
    public void setCoverFit(int v) { sp.edit().putInt("coverFit", v).apply(); }
    public int getGameCoverFit(String id) { return sp.getInt("fit@" + id, -1); }
    public void setGameCoverFit(String id, int v) {
        if (v < 0) sp.edit().remove("fit@" + id).apply();
        else sp.edit().putInt("fit@" + id, v).apply();
    }

    public int getCardRatio() { return sp.getInt("cardRatio", RATIO_PORTRAIT); }
    public void setCardRatio(int v) { sp.edit().putInt("cardRatio", v).apply(); }

    public int getCardSize() { return sp.getInt("cardSize", 1); } // 0 compact, 1 normal, 2 large
    public void setCardSize(int v) { sp.edit().putInt("cardSize", v).apply(); }

    public int getTheme() { return sp.getInt("theme", THEME_ORBIT); }
    public void setTheme(int v) { sp.edit().putInt("theme", v).apply(); }

    public String getAccentMode() { return sp.getString("accentMode", "dynamic"); }
    public void setAccentMode(String hexOrDynamic) { sp.edit().putString("accentMode", hexOrDynamic).apply(); }

    public boolean isBackdropEnabled() { return sp.getBoolean("backdrop", true); }
    public void setBackdropEnabled(boolean b) { sp.edit().putBoolean("backdrop", b).apply(); }

    public boolean isShowBadges() { return sp.getBoolean("showBadges", true); }
    public void setShowBadges(boolean b) { sp.edit().putBoolean("showBadges", b).apply(); }

    public boolean isShowStorage() { return sp.getBoolean("showStorage", true); }
    public void setShowStorage(boolean b) { sp.edit().putBoolean("showStorage", b).apply(); }

    public int getMotionMode() { return sp.getInt("motion", MOTION_DYNAMIC); }
    public void setMotionMode(int v) { sp.edit().putInt("motion", v).apply(); }

    public boolean isGridView() { return sp.getBoolean("gridView", false); }
    public void setGridView(boolean b) { sp.edit().putBoolean("gridView", b).apply(); }

    public int getSortMode() { return sp.getInt("sortMode", SORT_TITLE); }
    public void setSortMode(int v) { sp.edit().putInt("sortMode", v).apply(); }

    // Controls
    public boolean isSwapAB() { return sp.getBoolean("swapAB", false); }
    public void setSwapAB(boolean b) { sp.edit().putBoolean("swapAB", b).apply(); }

    public boolean isHaptics() { return sp.getBoolean("haptics", true); }
    public void setHaptics(boolean b) { sp.edit().putBoolean("haptics", b).apply(); }

    public boolean isSfx() { return sp.getBoolean("sfx", true); }
    public void setSfx(boolean b) { sp.edit().putBoolean("sfx", b).apply(); }

    public int getSfxVolume() { return sp.getInt("sfxVol", 1); } // 0 low, 1 medium, 2 high
    public void setSfxVolume(int v) { sp.edit().putInt("sfxVol", v).apply(); }

    public int getRepeatSpeed() { return sp.getInt("repeatSpeed", 1); } // 0 relaxed, 1 normal, 2 fast
    public void setRepeatSpeed(int v) { sp.edit().putInt("repeatSpeed", v).apply(); }

    // Scraper
    public boolean isAutoFetch() { return sp.getBoolean("autoFetch", true); }
    public void setAutoFetch(boolean b) { sp.edit().putBoolean("autoFetch", b).apply(); }

    public String getSgdbKey() { return sp.getString("sgdbKey", ""); }
    public void setSgdbKey(String k) { sp.edit().putString("sgdbKey", k == null ? "" : k.trim()).apply(); }

    // Library toggles
    public boolean isShowSystemApps() { return sp.getBoolean("showSystemApps", false); }
    public void setShowSystemApps(boolean b) { sp.edit().putBoolean("showSystemApps", b).apply(); }

    // Per-game overrides
    public String getTitleOverride(String id) { return sp.getString("title@" + id, null); }
    public void setTitleOverride(String id, String v) { putOrRemove("title@" + id, v); }

    public String getDescOverride(String id) { return sp.getString("desc@" + id, null); }
    public void setDescOverride(String id, String v) { putOrRemove("desc@" + id, v); }

    public String getMetaSource(String id) { return sp.getString("msrc@" + id, null); }
    public void setMetaSource(String id, String v) { putOrRemove("msrc@" + id, v); }

    public String getWikiOverride(String id) { return sp.getString("wiki@" + id, null); }
    public void setWikiOverride(String id, String v) { putOrRemove("wiki@" + id, v); }

    public String getSystemOverride(String id) { return sp.getString("sysov@" + id, null); }
    public void setSystemOverride(String id, String v) { putOrRemove("sysov@" + id, v); }

    public String getGameEmulator(String id) { return sp.getString("emu@" + id, null); }
    public void setGameEmulator(String id, String v) { putOrRemove("emu@" + id, v); }

    public String getSystemEmulator(String sys) { return sp.getString("semu@" + sys, null); }
    public void setSystemEmulator(String sys, String v) { putOrRemove("semu@" + sys, v); }

    public String getCustomActivity(String id) { return sp.getString("act@" + id, null); }
    public void setCustomActivity(String id, String v) { putOrRemove("act@" + id, v); }

    public String getPeanutId(String id) { return sp.getString("pid@" + id, null); }
    public void setPeanutId(String id, String v) { putOrRemove("pid@" + id, v); }

    public boolean isPeanutAppOnly(String id) { return sp.getBoolean("papp@" + id, false); }
    public void setPeanutAppOnly(String id, boolean b) { sp.edit().putBoolean("papp@" + id, b).apply(); }

    // User profile prefix for favorites, collections & stats
    public String getActiveProfile() { return sp.getString("activeProfile", "Default"); }
    public void setActiveProfile(String name) {
        String clean = (name == null || name.trim().isEmpty()) ? "Default" : name.trim();
        Set<String> all = getProfiles();
        all.add(clean);
        sp.edit().putString("activeProfile", clean).putStringSet("profiles", all).apply();
    }
    public Set<String> getProfiles() {
        Set<String> s = new LinkedHashSet<>(sp.getStringSet("profiles", Collections.emptySet()));
        s.add("Default");
        return s;
    }
    private String profKey(String base) {
        String prof = getActiveProfile();
        return "Default".equals(prof) ? base : (prof + ":" + base);
    }

    public boolean isFavorite(String id) { return sp.getBoolean(profKey("fav@" + id), false); }
    public void setFavorite(String id, boolean b) { sp.edit().putBoolean(profKey("fav@" + id), b).apply(); }

    public boolean isHidden(String id) { return sp.getBoolean("hide@" + id, false); }
    public void setHidden(String id, boolean b) { sp.edit().putBoolean("hide@" + id, b).apply(); }

    public Set<String> getHiddenIds() {
        Set<String> out = new LinkedHashSet<>();
        for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
            if (e.getKey().startsWith("hide@") && Boolean.TRUE.equals(e.getValue())) {
                out.add(e.getKey().substring(5));
            }
        }
        return out;
    }

    public void unhideAll() {
        SharedPreferences.Editor ed = sp.edit();
        for (String k : new ArrayList<>(sp.getAll().keySet())) {
            if (k.startsWith("hide@")) ed.remove(k);
        }
        ed.apply();
    }

    public long getFirstSeen(String id) { return sp.getLong("seen@" + id, 0L); }
    public void setFirstSeen(String id, long t) { sp.edit().putLong("seen@" + id, t).apply(); }

    public String getCustomThemePath() { return sp.getString("customThemePath", ""); }
    public void setCustomThemePath(String p) { putOrRemove("customThemePath", p); }

    public String getCustomBackupDir() { return sp.getString("customBackupDir", ""); }
    public void setCustomBackupDir(String p) { putOrRemove("customBackupDir", p); }

    public String getLastSeenVersion() { return sp.getString("lastSeenVersion", ""); }
    public void setLastSeenVersion(String v) { sp.edit().putString("lastSeenVersion", v).apply(); }

    // Play stats & playtime tracking (per active profile!)
    public int getPlays(String id) { return sp.getInt(profKey("plays@" + id), 0); }
    public long getLastPlayed(String id) { return sp.getLong(profKey("last@" + id), 0L); }
    public long getPlaytimeMs(String id) { return sp.getLong(profKey("ptime@" + id), 0L); }

    public void recordLaunch(String id) {
        long now = System.currentTimeMillis();
        sp.edit()
                .putInt(profKey("plays@" + id), getPlays(id) + 1)
                .putLong(profKey("last@" + id), now)
                .putString("activeGame", id)
                .putLong("activeStart", now)
                .apply();
    }

    public long finishActiveSession() {
        String activeId = sp.getString("activeGame", null);
        long start = sp.getLong("activeStart", 0L);
        if (activeId == null || start <= 0L) return 0L;
        long delta = System.currentTimeMillis() - start;
        SharedPreferences.Editor ed = sp.edit().remove("activeGame").remove("activeStart");
        // Clamp reasonable session duration: >10s and <12h
        if (delta >= 10_000L && delta <= 12 * 3600_000L) {
            ed.putLong(profKey("ptime@" + activeId), getPlaytimeMs(activeId) + delta);
        } else {
            delta = 0L;
        }
        ed.apply();
        return delta;
    }

    public void resetStats(String id) {
        sp.edit().remove(profKey("plays@" + id)).remove(profKey("last@" + id)).remove(profKey("ptime@" + id)).apply();
    }

    // Extra ROM folders
    public Set<String> getExtraRoots() {
        return new LinkedHashSet<>(sp.getStringSet("roots", Collections.emptySet()));
    }

    public void addExtraRoot(String path) {
        Set<String> s = getExtraRoots();
        s.add(path);
        sp.edit().putStringSet("roots", s).apply();
    }

    public void removeExtraRoot(String path) {
        Set<String> s = getExtraRoots();
        s.remove(path);
        sp.edit().putStringSet("roots", s).apply();
    }

    // Custom systems (JSON map: name -> "exts|emus")
    public LinkedHashMap<String, Models.SystemDef> getAllSystems() {
        LinkedHashMap<String, Models.SystemDef> out = Registry.defaultSystems();
        String json = sp.getString("customSystems", null);
        if (json != null && !json.isEmpty()) {
            try {
                JSONObject o = new JSONObject(json);
                Iterator<String> it = o.keys();
                while (it.hasNext()) {
                    String name = it.next();
                    String val = o.optString(name, "");
                    String[] parts = val.split("\\|", -1);
                    String exts = parts.length > 0 ? parts[0] : "";
                    String emus = parts.length > 1 ? parts[1] : "";
                    String code = name.length() <= 4 ? name.toUpperCase() : name.substring(0, 3).toUpperCase();
                    out.put(name, new Models.SystemDef(name, code, exts, emus, null, null, true));
                }
            } catch (Exception ignored) {}
        }
        return out;
    }

    public void saveCustomSystem(String name, String exts, String emus) {
        try {
            JSONObject o = new JSONObject(sp.getString("customSystems", "{}"));
            o.put(name, (exts == null ? "" : exts) + "|" + (emus == null ? "" : emus));
            sp.edit().putString("customSystems", o.toString()).apply();
        } catch (Exception ignored) {}
    }

    // Collections (JSON map: collectionName -> JSONArray of game IDs)
    public LinkedHashMap<String, Set<String>> getCollections() {
        LinkedHashMap<String, Set<String>> out = new LinkedHashMap<>();
        String json = sp.getString("collections", null);
        if (json == null || json.isEmpty()) return out;
        try {
            JSONObject o = new JSONObject(json);
            Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String name = it.next();
                JSONArray arr = o.optJSONArray(name);
                Set<String> ids = new LinkedHashSet<>();
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        String id = arr.optString(i, "");
                        if (!id.isEmpty()) ids.add(id);
                    }
                }
                out.put(name, ids);
            }
        } catch (Exception ignored) {}
        return out;
    }

    public void saveCollections(LinkedHashMap<String, Set<String>> cols) {
        try {
            JSONObject o = new JSONObject();
            for (Map.Entry<String, Set<String>> e : cols.entrySet()) {
                JSONArray arr = new JSONArray();
                for (String id : e.getValue()) arr.put(id);
                o.put(e.getKey(), arr);
            }
            sp.edit().putString("collections", o.toString()).apply();
        } catch (Exception ignored) {}
    }

    // Focus helper & OTA update prefs
    public boolean isFocusAutoSync() { return sp.getBoolean("focusAutoSync", true); }
    public void setFocusAutoSync(boolean b) { sp.edit().putBoolean("focusAutoSync", b).apply(); }

    public boolean isOtaAutoCheck() { return sp.getBoolean("otaAutoCheck", true); }
    public void setOtaAutoCheck(boolean b) { sp.edit().putBoolean("otaAutoCheck", b).apply(); }
    public long getLastOtaCheck() { return sp.getLong("lastOtaCheck", 0L); }
    public void setLastOtaCheck(long t) { sp.edit().putLong("lastOtaCheck", t).apply(); }

    // BGM Menu Audio
    public boolean isBgmEnabled() { return sp.getBoolean("bgmEnabled", true); }
    public void setBgmEnabled(boolean b) { sp.edit().putBoolean("bgmEnabled", b).apply(); }
    public int getBgmVolume() { return sp.getInt("bgmVol", 1); } // 0 soft, 1 medium, 2 loud
    public void setBgmVolume(int v) { sp.edit().putInt("bgmVol", v).apply(); }

    // Custom Wallpaper & Accessibility Font Scale & Idle Battery Saver
    public String getWallpaperPath() { return sp.getString("wallpaperPath", ""); }
    public void setWallpaperPath(String p) { putOrRemove("wallpaperPath", p); }
    public int getWallpaperDim() { return sp.getInt("wallpaperDim", 160); } // 80..220
    public void setWallpaperDim(int v) { sp.edit().putInt("wallpaperDim", v).apply(); }
    public float getFontScale() { return sp.getFloat("fontScale", 1.0f); } // 0.9, 1.0, 1.15
    public void setFontScale(float v) { sp.edit().putFloat("fontScale", v).apply(); }
    public boolean isIdleSaver() { return sp.getBoolean("idleSaver", true); }
    public void setIdleSaver(boolean b) { sp.edit().putBoolean("idleSaver", b).apply(); }
    public int getEcoMode() { return sp.getInt("ecoMode", 0); } // 0 auto (<=20%), 1 always on, 2 off
    public void setEcoMode(int v) { sp.edit().putInt("ecoMode", v).apply(); }

    // Last tab & selected game persistence
    public String getLastTab() { return sp.getString("lastTab", Models.TAB_ALL); }
    public void setLastTab(String t) { sp.edit().putString("lastTab", t).apply(); }
    public String getLastGameId() { return sp.getString("lastGameId", ""); }
    public void setLastGameId(String id) { sp.edit().putString("lastGameId", id).apply(); }

    // Tab visibility & custom order
    public Set<String> getHiddenTabs() {
        return new LinkedHashSet<>(sp.getStringSet("hiddenTabs", Collections.emptySet()));
    }
    public void toggleHiddenTab(String tab) {
        Set<String> s = getHiddenTabs();
        if (s.contains(tab)) s.remove(tab); else s.add(tab);
        sp.edit().putStringSet("hiddenTabs", s).apply();
    }
    public List<String> getTabOrder() {
        String raw = sp.getString("tabOrder", "");
        List<String> out = new ArrayList<>();
        if (!raw.isEmpty()) {
            for (String s : raw.split("\\|")) if (!s.isEmpty()) out.add(s);
        }
        return out;
    }
    public void setTabOrder(List<String> order) {
        sp.edit().putString("tabOrder", String.join("|", order)).apply();
    }

    // Kiosk / Parental PIN lock
    public String getKioskPin() { return sp.getString("kioskPin", ""); }
    public void setKioskPin(String pin) { putOrRemove("kioskPin", pin); }
    public boolean isKioskEnabled() { return !getKioskPin().isEmpty(); }

    // RetroAchievements (optional)
    public String getRaUser() { return sp.getString("raUser", ""); }
    public void setRaUser(String u) { putOrRemove("raUser", u); }
    public String getRaKey() { return sp.getString("raKey", ""); }
    public void setRaKey(String k) { putOrRemove("raKey", k); }
    public String getRaBadge(String id) { return sp.getString("ra@" + id, null); }
    public void setRaBadge(String id, String badge) { putOrRemove("ra@" + id, badge); }

    // v3.0 Smart Library, Layout, Backup, Metadata & Remap
    public boolean isMergeDuplicates() { return sp.getBoolean("mergeDup", true); }
    public void setMergeDuplicates(boolean b) { sp.edit().putBoolean("mergeDup", b).apply(); }
    public boolean isGamesOnlyAll() { return sp.getBoolean("gamesOnlyAll", true); }
    public void setGamesOnlyAll(boolean b) { sp.edit().putBoolean("gamesOnlyAll", b).apply(); }
    public int getHeroLayout() { return sp.getInt("heroLayout", ThemeEngine.LAYOUT_CLASSIC); }
    public void setHeroLayout(int v) { sp.edit().putInt("heroLayout", v).apply(); }
    public boolean isAutoBackup() { return sp.getBoolean("autoBackup", true); }
    public void setAutoBackup(boolean b) { sp.edit().putBoolean("autoBackup", b).apply(); }
    public long getLastAutoBackup() { return sp.getLong("lastAutoBackup", 0L); }
    public void setLastAutoBackup(long t) { sp.edit().putLong("lastAutoBackup", t).apply(); }
    public boolean isGpuBlur() { return sp.getBoolean("gpuBlur", false); }
    public void setGpuBlur(boolean b) { sp.edit().putBoolean("gpuBlur", b).apply(); }

    public String getGameYear(String id) { return sp.getString("yr@" + id, null); }
    public void setGameYear(String id, String v) { putOrRemove("yr@" + id, v); }
    public String getGameGenre(String id) { return sp.getString("gn@" + id, null); }
    public void setGameGenre(String id, String v) { putOrRemove("gn@" + id, v); }
    public String getGameDev(String id) { return sp.getString("dv@" + id, null); }
    public void setGameDev(String id, String v) { putOrRemove("dv@" + id, v); }
    public String getLaunchArgs(String id) { return sp.getString("args@" + id, null); }
    public void setLaunchArgs(String id, String v) { putOrRemove("args@" + id, v); }

    // Button remap: key = "X", "Y", "L2", "R2", "L3", "R3" -> action id
    public String getButtonAction(String btn, String defAction) {
        return sp.getString("btn@" + btn, defAction);
    }
    public void setButtonAction(String btn, String action) {
        sp.edit().putString("btn@" + btn, action).apply();
    }

    public List<File> listBackups() {
        List<File> out = new ArrayList<>();
        File[] files = backupDir().listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && f.getName().endsWith(".json")) out.add(f);
            }
            out.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        }
        return out;
    }

    public int exportDatedBackup() {
        int n = exportBackup();
        if (n >= 0) {
            try {
                String date = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(new java.util.Date());
                File src = new File(backupDir(), BACKUP_FILE);
                File dated = new File(backupDir(), "orbit_backup_" + date + ".json");
                if (src.exists()) copyFile(src, dated);
                setLastAutoBackup(System.currentTimeMillis());
            } catch (Exception ignored) {}
        }
        return n;
    }

    public int importBackupFile(File jsonFile) {
        if (jsonFile == null || !jsonFile.exists()) return -1;
        try {
            File std = new File(backupDir(), BACKUP_FILE);
            if (!jsonFile.equals(std)) copyFile(jsonFile, std);
            return importBackup();
        } catch (Exception e) {
            return -1;
        }
    }

    public File coversDir() {
        File dir = new File(ctx.getExternalFilesDir(null), "covers");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static File publicOrbitDir() {
        File dir = new File(Environment.getExternalStorageDirectory(), "Orbit");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public File backupDirActive() {
        String custom = getCustomBackupDir();
        if (!custom.isEmpty()) {
            File f = new File(custom);
            if (!f.exists()) f.mkdirs();
            if (f.exists() && f.isDirectory()) return f;
        }
        return backupDir();
    }

    public static File backupDir() {
        File dir = new File(Environment.getExternalStorageDirectory(), BACKUP_DIR_NAME);
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    /** Export all SharedPreferences + covers into /sdcard/Orbit/backup/ (or custom sync folder). */
    public int exportBackup() {
        try {
            File bDir = backupDirActive();
            JSONObject root = new JSONObject();
            root.put("version", 2);
            root.put("exportedAt", System.currentTimeMillis());

            JSONObject prefsJson = new JSONObject();
            for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
                Object val = e.getValue();
                if (val instanceof Boolean || val instanceof Integer || val instanceof Long || val instanceof Float || val instanceof String) {
                    JSONObject item = new JSONObject();
                    item.put("t", val.getClass().getSimpleName());
                    item.put("v", val);
                    prefsJson.put(e.getKey(), item);
                } else if (val instanceof Set) {
                    JSONArray arr = new JSONArray();
                    for (Object x : (Set<?>) val) arr.put(String.valueOf(x));
                    JSONObject item = new JSONObject();
                    item.put("t", "Set");
                    item.put("v", arr);
                    prefsJson.put(e.getKey(), item);
                }
            }
            root.put("prefs", prefsJson);

            File jsonFile = new File(bDir, BACKUP_FILE);
            try (FileOutputStream fos = new FileOutputStream(jsonFile)) {
                fos.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
            }

            File covBackup = new File(bDir, "covers");
            if (!covBackup.exists()) covBackup.mkdirs();
            File[] srcCovers = coversDir().listFiles();
            int copied = 0;
            if (srcCovers != null) {
                for (File f : srcCovers) {
                    if (f.isFile() && f.length() > 0) {
                        copyFile(f, new File(covBackup, f.getName()));
                        copied++;
                    }
                }
            }
            return copied;
        } catch (Exception e) {
            return -1;
        }
    }

    /** Restore SharedPreferences + covers from active backup dir. Returns count of covers restored or -1 on error. */
    public int importBackup() {
        try {
            File bDir = backupDirActive();
            File jsonFile = new File(bDir, BACKUP_FILE);
            if (!jsonFile.exists()) return -1;
            byte[] data = readAll(jsonFile);
            JSONObject root = new JSONObject(new String(data, StandardCharsets.UTF_8));
            JSONObject prefsJson = root.optJSONObject("prefs");
            if (prefsJson != null) {
                SharedPreferences.Editor ed = sp.edit();
                Iterator<String> it = prefsJson.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    JSONObject item = prefsJson.optJSONObject(k);
                    if (item == null) continue;
                    String t = item.optString("t");
                    if ("Boolean".equals(t)) ed.putBoolean(k, item.optBoolean("v"));
                    else if ("Integer".equals(t)) ed.putInt(k, item.optInt("v"));
                    else if ("Long".equals(t)) ed.putLong(k, item.optLong("v"));
                    else if ("Float".equals(t)) ed.putFloat(k, (float) item.optDouble("v"));
                    else if ("String".equals(t)) ed.putString(k, item.optString("v"));
                    else if ("Set".equals(t)) {
                        JSONArray arr = item.optJSONArray("v");
                        Set<String> s = new HashSet<>();
                        if (arr != null) for (int i = 0; i < arr.length(); i++) s.add(arr.optString(i));
                        ed.putStringSet(k, s);
                    }
                }
                ed.apply();
                Strings.setLanguage(getLanguage());
            }

            int restored = 0;
            File covBackup = new File(bDir, "covers");
            File[] src = covBackup.listFiles();
            if (src != null) {
                File destDir = coversDir();
                for (File f : src) {
                    if (f.isFile() && f.length() > 0) {
                        copyFile(f, new File(destDir, f.getName()));
                        restored++;
                    }
                }
            }
            return restored;
        } catch (Exception e) {
            return -1;
        }
    }

    private void putOrRemove(String k, String v) {
        if (v == null || v.trim().isEmpty()) sp.edit().remove(k).apply();
        else sp.edit().putString(k, v.trim()).apply();
    }

    public static void copyFile(File src, File dst) throws Exception {
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    private static byte[] readAll(File f) throws Exception {
        byte[] buf = new byte[(int) f.length()];
        try (FileInputStream in = new FileInputStream(f)) {
            int off = 0;
            while (off < buf.length) {
                int r = in.read(buf, off, buf.length - off);
                if (r < 0) break;
                off += r;
            }
        }
        return buf;
    }
}
