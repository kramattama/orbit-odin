package id.orbit.odin;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Asynchronous library scanner: discovers installed Android games/emulators/apps
 * and ROM files across internal storage, microSD cards, and user-added folders.
 * Includes binary disc header inspection and duplicate detection.
 */
public final class Scanner {

    private static final Pattern TITLE_ID_PATTERN = Pattern.compile("(?i)(?<![0-9a-f])(01[0-9a-f]{14})(?![0-9a-f])");

    private final Context ctx;
    private final Prefs prefs;
    private final PackageManager pm;

    public Scanner(Context ctx, Prefs prefs) {
        this.ctx = ctx.getApplicationContext();
        this.prefs = prefs;
        this.pm = ctx.getPackageManager();
    }

    public List<Models.GameEntry> scanAll(Map<String, Models.SystemDef> systems) {
        List<Models.GameEntry> out = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();
        File covDir = prefs.coversDir();

        // Build extension -> system name lookup (for unambiguous extensions)
        Map<String, List<String>> extMap = new HashMap<>();
        for (Models.SystemDef d : systems.values()) {
            for (String e : d.exts) {
                extMap.computeIfAbsent(e, k -> new ArrayList<>()).add(d.name);
            }
        }

        // 1. Scan installed Android apps
        scanApps(out, seenIds, covDir);

        // 2. Scan ROM folders across all mounted storage volumes + extra roots
        Set<String> roots = collectScanRoots();
        for (String rootPath : roots) {
            File dir = new File(rootPath);
            if (dir.exists() && dir.isDirectory()) {
                walk(dir, 0, 5, extMap, systems, out, seenIds, covDir);
            }
        }

        // 3. Detect duplicate entries across normalized titles
        markDuplicates(out);

        return out;
    }

    private void scanApps(List<Models.GameEntry> out, Set<String> seenIds, File covDir) {
        Intent mainIntent = new Intent(Intent.ACTION_MAIN);
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> launchables = pm.queryIntentActivities(mainIntent, 0);

        String self = ctx.getPackageName();
        boolean showSysApps = prefs.isShowSystemApps();

        for (ResolveInfo ri : launchables) {
            ApplicationInfo ai = ri.activityInfo != null ? ri.activityInfo.applicationInfo : null;
            if (ai == null) continue;
            String pkg = ai.packageName;
            if (self.equals(pkg) || !seenIds.add("pkg:" + pkg)) continue;

            boolean isSys = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    && (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
            if (isSys && !showSysApps) continue;

            String rawLabel = String.valueOf(ri.loadLabel(pm)).trim();
            if (rawLabel.isEmpty()) rawLabel = pkg;

            String titleId = extractTitleId(pkg);
            String sysOverride = prefs.getSystemOverride(pkg);
            String system;
            if (sysOverride != null && !sysOverride.isEmpty()) {
                system = Models.SYS_NUP.equals(sysOverride) ? "Switch" : sysOverride;
            } else if (Registry.PEANUTS_PKG.equals(pkg)) {
                // Peanuts Native is an emulator app, while .nup ROM files belong under Switch
                system = Models.SYS_EMULATOR;
            } else if (Registry.EMU_PATTERN.matcher(pkg).find() || Registry.EMU_PATTERN.matcher(rawLabel).find()) {
                system = Models.SYS_EMULATOR;
            } else if (ai.category == ApplicationInfo.CATEGORY_GAME
                    || Registry.NATIVE_PORT_PATTERN.matcher(pkg).matches()
                    || Registry.GAME_LABEL_PATTERN.matcher(rawLabel).matches()) {
                system = Models.SYS_ANDROID;
            } else if (isSys) {
                system = Models.SYS_APP;
            } else {
                // Keep third-party apps categorized cleanly so user can reclassify anytime
                system = Models.SYS_APP;
            }

            Models.GameEntry g = new Models.GameEntry();
            g.id = pkg;
            g.pkg = pkg;
            g.raw = rawLabel;
            g.titleId = titleId != null ? titleId : prefs.getPeanutId(pkg);
            g.system = system;
            g.isSystemApp = isSys;

            String titleOv = prefs.getTitleOverride(pkg);
            g.title = (titleOv != null && !titleOv.isEmpty())
                    ? titleOv
                    : Registry.resolveTitle(pkg, rawLabel, g.titleId);

            // Auto-link NUP file for Peanuts native wrappers if known Title ID matches
            hydrateCommonFields(g, covDir);
            out.add(g);
        }
    }

    private Set<String> collectScanRoots() {
        Set<String> roots = new HashSet<>();
        // Extra user-added folders always scanned
        roots.addAll(prefs.getExtraRoots());

        // Discover primary + removable SD volumes
        try {
            StorageManager sm = (StorageManager) ctx.getSystemService(Context.STORAGE_SERVICE);
            if (sm != null) {
                for (StorageVolume vol : sm.getStorageVolumes()) {
                    File d = vol.getDirectory();
                    if (d == null || !d.exists()) continue;
                    File[] children = d.listFiles();
                    if (children == null) continue;
                    for (File child : children) {
                        if (!child.isDirectory() || child.isHidden()) continue;
                        if (Registry.AUTO_ROOT_PATTERN.matcher(child.getName().trim()).matches()) {
                            roots.add(child.getAbsolutePath());
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        return roots;
    }

    private void walk(File dir, int depth, int maxDepth,
                      Map<String, List<String>> extMap,
                      Map<String, Models.SystemDef> systems,
                      List<Models.GameEntry> out,
                      Set<String> seenIds,
                      File covDir) {
        if (depth > maxDepth) return;
        File[] files = dir.listFiles();
        if (files == null) return;

        for (File f : files) {
            String name = f.getName();
            String trimmedName = name.trim();
            if (name.startsWith(".")) continue;
            if (f.isDirectory()) {
                if (Registry.SKIP_DIR_PATTERN.matcher(trimmedName).matches()) continue;
                walk(f, depth + 1, maxDepth, extMap, systems, out, seenIds, covDir);
                continue;
            }
            if (!f.isFile()) continue;
            // Skip tiny stubs/archives under 64 KB except small retro ROMs
            int dot = name.lastIndexOf('.');
            if (dot <= 0) continue;
            String ext = name.substring(dot + 1).toLowerCase(Locale.US);
            List<String> candidates = extMap.get(ext);
            if (candidates == null || candidates.isEmpty()) continue;

            // Skip Switch DLC/Updates
            if (("nsp".equals(ext) || "xci".equals(ext)) && Registry.UPDATE_DLC_PATTERN.matcher(name).matches()) {
                continue;
            }
            // Skip loose BIOS/README/non-ROM bins/zips/utilities
            String lowerName = trimmedName.toLowerCase(Locale.US);
            String lowerParent = f.getParent() != null ? f.getParent().toLowerCase(Locale.US) : "";
            if (lowerName.matches(".*(bios|firmware|readme|ark4|ark_|fasterark|psp-update|turnip|qualcomm|prodkeys|patch|cheat|driver|fivepocket|naturalshadows|sharpshadows|questcounter|rise-medicine|ciso|jiso|dax\\.exe|spirv|shader|pipeline|cache|savedata\\d*|memcard|memorycard|sram|eeprom|savegame).*")) {
                continue;
            }
            if (lowerParent.contains("savedata") || lowerParent.contains("memcard") || lowerParent.contains("saves")) {
                continue;
            }
            // Skip generic archives/executables/VPKs unless placed inside an explicit matching system folder
            if ("zip".equals(ext) || "7z".equals(ext) || "exe".equals(ext) || "bat".equals(ext)
                    || "jar".equals(ext) || "appimage".equals(ext) || "vpk".equals(ext)) {
                boolean explicitFolder = lowerParent.matches(".*[/\\\\](arcade|mame|fbneo|neogeo|naomi|dos|windows|pc-games|vita|psvita|j2me|pico-8|scummvm)([/\\\\].*)?$");
                if (!explicitFolder) continue;
            }
            // Skip generic EBOOT.PBP updaters / homebrew inside PSP utility folders
            if ("pbp".equals(ext) && lowerName.equals("eboot.pbp")) {
                if (lowerParent.contains("update") || lowerParent.contains("ark") || lowerParent.contains("finalspeed")) {
                    continue;
                }
            }
            if (("bin".equals(ext) || "gz".equals(ext)) && f.length() < 1024L * 1024L) {
                continue;
            }

            String id = "rom:" + UUID.nameUUIDFromBytes(f.getAbsolutePath().getBytes(StandardCharsets.UTF_8));
            if (!seenIds.add(id)) continue;

            String titleId = extractTitleId(f.getAbsolutePath());
            String sysOverride = prefs.getSystemOverride(id);
            String system = (sysOverride != null && !sysOverride.isEmpty())
                    ? (Models.SYS_NUP.equals(sysOverride) ? "Switch" : sysOverride)
                    : detectRomSystem(f, ext, candidates, systems);

            // For .7z/.zip that aren't recognized as Arcade/Naomi, skip noisy generic downloads
            if (system == null) continue;

            Models.GameEntry g = new Models.GameEntry();
            g.id = id;
            g.source = f.getAbsolutePath();
            g.size = f.length();
            g.raw = name;
            g.titleId = titleId != null ? titleId : prefs.getPeanutId(id);
            g.system = system;

            String titleOv = prefs.getTitleOverride(id);
            if (titleOv != null && !titleOv.isEmpty()) {
                g.title = titleOv;
            } else {
                // Prefer actual filename first, then Peanuts pack/game.tsv metadata, then Title ID map
                String tsvTitle = readGameTsvTitle(f.getParentFile());
                String fromFile = Registry.resolveTitle(null, name, null);
                if (tsvTitle != null && !tsvTitle.isEmpty()) {
                    // Use pack/game.tsv exact official title if it looks cleaner or filename is generic
                    g.title = tsvTitle;
                } else if (fromFile != null && !fromFile.isEmpty() && !fromFile.matches("(?i)01[0-9a-f]{14}")) {
                    g.title = fromFile;
                } else {
                    g.title = Registry.resolveTitle(null, name, g.titleId);
                }
            }

            // Auto-choose emulator: .nup files always default to Peanuts Native!
            Models.SystemDef sd = systems.get(system);
            String savedEmu = prefs.getGameEmulator(id);
            if (savedEmu != null && !savedEmu.isEmpty()) {
                g.pkg = savedEmu;
            } else if ("nup".equals(ext)) {
                g.pkg = Registry.PEANUTS_PKG;
            } else if (sd != null) {
                String sysEmu = prefs.getSystemEmulator(system);
                if (sysEmu != null && !sysEmu.isEmpty()) {
                    g.pkg = sysEmu;
                } else {
                    for (String emu : sd.emulators) {
                        if (isInstalled(emu)) {
                            g.pkg = emu;
                            break;
                        }
                    }
                }
            }

            hydrateCommonFields(g, covDir);
            out.add(g);
        }
    }

    private String detectRomSystem(File f, String ext, List<String> candidates, Map<String, Models.SystemDef> systems) {
        if ("nup".equals(ext)) return "Switch";
        if (candidates.size() == 1) return candidates.get(0);

        // Folder hint check (handles trailing spaces like "/pokemon /" cleanly!)
        String parentPath = f.getParent() != null ? f.getParent().toLowerCase(Locale.US) : "";
        if (parentPath.contains("ps2") || parentPath.contains("playstation 2")) return "PS2";
        if (parentPath.contains("psx") || parentPath.contains("ps1")) return "PS1";
        if (parentPath.contains("psp")) return "PSP";
        if (parentPath.contains("switch")) return "Switch";
        if (parentPath.contains("3ds")) return "3DS";
        if (parentPath.contains("wiiu") || parentPath.contains("wii u")) return "Wii U";
        if (parentPath.contains("wii")) return "Wii";
        if (parentPath.contains("gamecube") || parentPath.contains("gcn")) return "GameCube";
        if (parentPath.contains("nds")) return "Nintendo DS";
        if (parentPath.contains("xbox 360") || parentPath.contains("x360")) return "Xbox 360";
        if (parentPath.contains("xbox")) return "Xbox";
        if (parentPath.contains("dreamcast")) return "Dreamcast";
        if (parentPath.contains("saturn")) return "Saturn";
        if (parentPath.contains("segacd") || parentPath.contains("sega cd")) return "Sega CD";

        // Binary header inspection for ISO/CSO/RVZ
        if ("iso".equals(ext)) {
            String discSys = sniffIsoSystem(f);
            if (discSys != null) return discSys;
            return Models.SYS_UNKNOWN;
        }
        if ("rvz".equals(ext)) return "GameCube";
        if ("cso".equals(ext)) return "PSP";
        if ("chd".equals(ext)) return "PS2";
        if ("cue".equals(ext)) return "PS1";
        return candidates.get(0);
    }

    /** Fast lightweight ISO header sniffing for PS2, PSP, Xbox, Wii/GC. */
    private String sniffIsoSystem(File f) {
        if (f.length() < 0x10000L) return null;
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            byte[] buf = new byte[4096];
            // Check Nintendo GameCube/Wii magic at 0x18 / 0x1C
            raf.seek(0x18);
            int wiiMagic = raf.readInt();
            int gcMagic = raf.readInt();
            if (wiiMagic == 0x5D1C9EA3) return "Wii";
            if (gcMagic == 0xC2339F3D) return "GameCube";

            // Check PSP/PS2 primary volume descriptor + root
            raf.seek(0x8000);
            int r = raf.read(buf);
            if (r > 0) {
                String hdr = new String(buf, 0, r, StandardCharsets.ISO_8859_1);
                if (hdr.contains("PSP GAME") || hdr.contains("PSP_GAME")) return "PSP";
                if (hdr.contains("PLAYSTATION")) {
                    // Check typical early sectors for PS2 BOOT2 marker
                    long[] probeOffsets = {0x9300, 0x10000, 0x80000, 0x100000};
                    byte[] small = new byte[4096];
                    for (long off : probeOffsets) {
                        if (off + small.length >= f.length()) break;
                        raf.seek(off);
                        int n = raf.read(small);
                        if (n > 0) {
                            String s = new String(small, 0, n, StandardCharsets.ISO_8859_1);
                            if (s.contains("BOOT2") || s.contains("cdrom0:")) return "PS2";
                        }
                    }
                    return "PS1";
                }
            }

            // Check Xbox XDVDFS header at 0x10000
            if (f.length() > 0x10200L) {
                raf.seek(0x10000);
                int n = raf.read(buf, 0, 64);
                if (n >= 20) {
                    String s = new String(buf, 0, n, StandardCharsets.ISO_8859_1);
                    if (s.startsWith("MICROSOFT*XBOX*MEDIA")) return "Xbox";
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private void hydrateCommonFields(Models.GameEntry g, File covDir) {
        g.desc = prefs.getDescOverride(g.id);
        g.metaSource = prefs.getMetaSource(g.id);
        g.wikiTitle = prefs.getWikiOverride(g.id);
        g.favorite = prefs.isFavorite(g.id);
        g.hidden = prefs.isHidden(g.id);
        g.plays = prefs.getPlays(g.id);
        g.lastPlayed = prefs.getLastPlayed(g.id);
        g.playtimeMs = prefs.getPlaytimeMs(g.id);
        g.raBadge = prefs.getRaBadge(g.id);
        g.year = prefs.getGameYear(g.id);
        g.genre = prefs.getGameGenre(g.id);
        g.developer = prefs.getGameDev(g.id);
        g.missingRom = (g.source != null && !new File(g.source).exists());
        long seenAt = prefs.getFirstSeen(g.id);
        long nowMs = System.currentTimeMillis();
        if (seenAt <= 0L) {
            // For brand-new files/apps, check file/install timestamp when available
            long ts = (g.source != null) ? new File(g.source).lastModified() : 0L;
            if (ts <= 0L && g.pkg != null) {
                try { ts = pm.getPackageInfo(g.pkg, 0).firstInstallTime; } catch (Exception ignored) {}
            }
            seenAt = ts > 0L ? ts : nowMs;
            prefs.setFirstSeen(g.id, seenAt);
        }
        g.isNew = (nowMs - seenAt) < (7L * 24L * 3600_000L);

        File cov = new File(covDir, g.coverKey() + ".jpg");
        g.hasCover = cov.exists() && cov.length() > 500;
    }

    private void markDuplicates(List<Models.GameEntry> list) {
        Map<String, Integer> counts = new HashMap<>();
        for (Models.GameEntry g : list) {
            if (g.hidden || Models.SYS_APP.equals(g.system) || Models.SYS_EMULATOR.equals(g.system)) continue;
            String k = Registry.norm(g.title);
            if (k.length() < 3) continue;
            g.dupGroup = k;
            counts.put(k, counts.getOrDefault(k, 0) + 1);
        }
        for (Models.GameEntry g : list) {
            if (g.dupGroup != null && counts.getOrDefault(g.dupGroup, 0) > 1) {
                g.isDuplicate = true;
            } else {
                g.isDuplicate = false;
            }
        }
    }

    public static String extractTitleId(String text) {
        if (text == null) return null;
        Matcher m = TITLE_ID_PATTERN.matcher(text);
        if (m.find()) return m.group(1).toUpperCase(Locale.US);
        return null;
    }

    /** Reads exact official game title from Peanuts `pack/game.tsv` if present beside a .nup file. */
    private static String readGameTsvTitle(File parentDir) {
        if (parentDir == null) return null;
        File tsv = new File(parentDir, "pack/game.tsv");
        if (!tsv.exists() || !tsv.isFile() || tsv.length() > 262_144L) return null;
        try (java.io.BufferedReader br = new java.io.BufferedReader(
                new java.io.InputStreamReader(new java.io.FileInputStream(tsv), StandardCharsets.UTF_8))) {
            String line;
            int read = 0;
            String headerGuess = null;
            while ((line = br.readLine()) != null && read++ < 40) {
                String tr = line.trim();
                if (tr.startsWith("name\t")) {
                    String val = tr.substring(5).trim();
                    if (!val.isEmpty()) return val;
                }
                if (headerGuess == null && tr.startsWith("# Game profile of ")) {
                    String rest = tr.substring("# Game profile of ".length()).trim();
                    int par = rest.indexOf(" (");
                    if (par > 0) rest = rest.substring(0, par).trim();
                    if (!rest.isEmpty()) headerGuess = rest;
                }
                if (headerGuess == null && tr.startsWith("# PEANUTS: ")) {
                    String rest = tr.substring("# PEANUTS: ".length()).trim();
                    int comma = rest.indexOf(',');
                    if (comma > 0) rest = rest.substring(0, comma).trim();
                    if (!rest.isEmpty()) headerGuess = rest;
                }
            }
            return headerGuess;
        } catch (Exception ignored) {
            return null;
        }
    }

    private boolean isInstalled(String pkg) {
        try {
            pm.getPackageInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
