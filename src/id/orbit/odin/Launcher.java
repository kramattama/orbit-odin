package id.orbit.odin;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.widget.Toast;

import java.io.File;
import java.util.Map;

/**
 * Platform-aware game & emulator launcher with playtime session tracking.
 * Supports PPSSPP, ARMSX2, AetherSX2, Lime3DS/Azahar, Eden/Yuzu, Dolphin,
 * Cemu, DuckStation, Peanuts Native (.nup via Bridge), and Android apps.
 */
public final class Launcher {

    public static boolean launch(Context ctx, Prefs prefs, Models.GameEntry g, Map<String, Models.SystemDef> systems) {
        if (g == null) return false;
        try {
            Intent intent = buildIntent(ctx, prefs, g, systems, false);
            if (intent == null) {
                Toast.makeText(ctx, Strings.t("d_launch_failed"), Toast.LENGTH_SHORT).show();
                return false;
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            // Apply optional per-game custom launch arguments (key=value;key2=value2)
            String rawArgs = prefs.getLaunchArgs(g.id);
            if (rawArgs != null && !rawArgs.trim().isEmpty()) {
                for (String pair : rawArgs.split(";")) {
                    int eq = pair.indexOf('=');
                    if (eq > 0) {
                        intent.putExtra(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
                    }
                }
            }
            prefs.recordLaunch(g.id);
            g.plays = prefs.getPlays(g.id);
            g.lastPlayed = prefs.getLastPlayed(g.id);
            ctx.startActivity(intent);
            return true;
        } catch (Exception e) {
            Toast.makeText(ctx, Strings.t("d_launch_failed") + ": " + e.getMessage(), Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    public static boolean launchEmulatorOnly(Context ctx, String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        try {
            Intent i = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) return false;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static Intent buildIntent(Context ctx, Prefs prefs, Models.GameEntry g,
                                      Map<String, Models.SystemDef> systems, boolean appOnly) {
        PackageManager pm = ctx.getPackageManager();

        // 1. Native Android app / emulator / recomp / custom Activity
        if (g.source == null) {
            if (g.pkg == null) return null;
            String customAct = prefs.getCustomActivity(g.id);
            if (customAct != null && !customAct.isEmpty()) {
                Intent ci = new Intent(Intent.ACTION_MAIN);
                ci.setComponent(new ComponentName(g.pkg, customAct));
                return ci;
            }
            // Peanuts wrapper launching a .nup directly if user enabled it
            if (Registry.PEANUTS_PKG.equals(g.pkg) && !appOnly && !prefs.isPeanutAppOnly(g.id)) {
                return pm.getLaunchIntentForPackage(g.pkg);
            }
            return pm.getLaunchIntentForPackage(g.pkg);
        }

        // 2. ROM file -> determine emulator package
        File rom = new File(g.source);
        if (!rom.exists()) return null;

        String emu = prefs.getGameEmulator(g.id);
        if (emu == null || emu.isEmpty()) emu = prefs.getSystemEmulator(g.system);
        if (emu == null || emu.isEmpty()) emu = g.pkg;
        if (emu == null || emu.isEmpty()) {
            Models.SystemDef sd = systems.get(g.system);
            if (sd != null) {
                for (String cand : sd.emulators) {
                    if (pm.getLaunchIntentForPackage(cand) != null) {
                        emu = cand;
                        break;
                    }
                }
            }
        }
        if (emu == null || emu.isEmpty()) return null;

        // Peanuts .nup bridge (always launches .nup via Peanuts even when categorized under Switch!)
        if (rom.getName().toLowerCase().endsWith(".nup") || Models.SYS_NUP.equals(g.system) || Registry.PEANUTS_PKG.equals(emu)) {
            if (prefs.isPeanutAppOnly(g.id)) return pm.getLaunchIntentForPackage(Registry.PEANUTS_PKG);
            Uri uri = Bridge.uriFor(rom);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setComponent(new ComponentName(Registry.PEANUTS_PKG, Registry.PEANUTS_LAUNCH));
            i.setDataAndType(uri, "application/octet-stream");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (g.titleId != null && !g.titleId.isEmpty()) i.putExtra("title_id", g.titleId);
            if (pm.resolveActivity(i, 0) != null) return i;
            return pm.getLaunchIntentForPackage(Registry.PEANUTS_PKG);
        }

        // PPSSPP
        if (emu.contains("ppsspp")) {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setClassName(emu, "org.ppsspp.ppsspp.PpssppActivity");
            i.setDataAndType(Uri.fromFile(rom), "application/octet-stream");
            if (pm.resolveActivity(i, 0) != null) return i;
            return pm.getLaunchIntentForPackage(emu);
        }

        // ARMSX2 / AetherSX2
        if (emu.contains("armsx2") || emu.contains("aethersx2")) {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.setClassName(emu, emu.contains("armsx2") ? "com.armsx2.MainActivity" : "xyz.aethersx2.android.EmulationActivity");
            i.putExtra("bootPath", rom.getAbsolutePath());
            if (pm.resolveActivity(i, 0) != null) return i;
            return fallbackViewIntent(pm, emu, rom);
        }

        // Lime3DS / Azahar / Citra
        if (emu.contains("lime3ds") || emu.contains("azahar") || emu.contains("citra")) {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setPackage(emu);
            i.setClassName(emu, "org.citra.citra_emu.activities.EmulationActivity");
            i.setData(Uri.fromFile(rom));
            if (pm.resolveActivity(i, 0) != null) return i;
            return fallbackViewIntent(pm, emu, rom);
        }

        // Eden / Yuzu / Sudachi
        if (emu.contains("eden_emulator") || emu.contains("yuzu") || emu.contains("sudachi")) {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setPackage(emu);
            i.setClassName(emu, "org.yuzu.yuzu_emu.activities.EmulationActivity");
            i.setData(Uri.fromFile(rom));
            if (pm.resolveActivity(i, 0) != null) return i;
            return fallbackViewIntent(pm, emu, rom);
        }

        // Dolphin / DuckStation / Cemu / Generic emulator fallback
        return fallbackViewIntent(pm, emu, rom);
    }

    private static Intent fallbackViewIntent(PackageManager pm, String emu, File rom) {
        Intent v = new Intent(Intent.ACTION_VIEW);
        v.setPackage(emu);
        v.setDataAndType(Uri.fromFile(rom), "application/octet-stream");
        if (pm.resolveActivity(v, 0) != null) return v;
        return pm.getLaunchIntentForPackage(emu);
    }
}
