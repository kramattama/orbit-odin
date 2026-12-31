package id.orbit.odin;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Odin 2 `EXCLUDE_KEY_FOCUS_LIST` companion receiver, on-device auditor,
 * optional direct writer (when WRITE_SETTINGS is granted), and script exporter.
 */
public final class Focus extends BroadcastReceiver {
    public static final String KEY = "EXCLUDE_KEY_FOCUS_LIST";
    private static final String FILE_ALIVE = "focus-alive";
    private static final String FILE_REQUEST = "focus-request";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getStringExtra("cmd");
        if (action == null) action = intent.getAction();
        File alive = new File(context.getExternalFilesDir(null), FILE_ALIVE);
        try {
            if (!alive.exists()) alive.createNewFile();
            else alive.setLastModified(System.currentTimeMillis());
        } catch (Exception ignored) {}

        if ("audit".equals(action)) {
            setResultData(String.join(",", readCurrentList(context)));
        } else if ("request".equals(action)) {
            signal(context);
            setResultData("OK");
        }
    }

    public static boolean supported(Context ctx) {
        try {
            String cur = Settings.System.getString(ctx.getContentResolver(), KEY);
            return cur != null;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean companionAlive(Context ctx) {
        File alive = new File(ctx.getExternalFilesDir(null), FILE_ALIVE);
        if (!alive.exists()) return false;
        return (System.currentTimeMillis() - alive.lastModified()) < 45_000L;
    }

    public static void signal(Context ctx) {
        try {
            File req = new File(ctx.getExternalFilesDir(null), FILE_REQUEST);
            if (!req.exists()) req.createNewFile();
            else req.setLastModified(System.currentTimeMillis());
        } catch (Exception ignored) {}
    }

    public static List<String> readCurrentList(Context ctx) {
        List<String> out = new ArrayList<>();
        try {
            String raw = Settings.System.getString(ctx.getContentResolver(), KEY);
            if (raw != null && !raw.trim().isEmpty()) {
                for (String s : raw.split(",")) {
                    String t = s.trim();
                    if (!t.isEmpty()) out.add(t);
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static Models.FocusAudit audit(Context ctx, List<Models.GameEntry> library) {
        Models.FocusAudit a = new Models.FocusAudit();
        a.supported = supported(ctx);
        a.companionAlive = companionAlive(ctx);
        a.canWriteDirectly = Settings.System.canWrite(ctx);
        a.currentList = readCurrentList(ctx);

        Set<String> existing = new LinkedHashSet<>(a.currentList);
        Set<String> seen = new LinkedHashSet<>();

        // Orbit itself should always be included
        if (!existing.contains(ctx.getPackageName())) {
            a.missingGames.add(ctx.getPackageName());
            seen.add(ctx.getPackageName());
        }

        for (Models.GameEntry g : library) {
            if (g.pkg == null || g.pkg.isEmpty() || g.isSystemApp) continue;
            if (Models.SYS_APP.equals(g.system)) continue;
            if (!existing.contains(g.pkg) && seen.add(g.pkg)) {
                a.missingGames.add(g.pkg);
            }
        }
        for (String emu : Registry.knownEmulatorPackages()) {
            if (!existing.contains(emu) && isInstalled(ctx, emu) && seen.add(emu)) {
                a.missingGames.add(emu);
            }
        }
        return a;
    }

    public static boolean applyDirectly(Context ctx, List<Models.GameEntry> library) {
        if (!Settings.System.canWrite(ctx)) return false;
        try {
            Set<String> merged = new LinkedHashSet<>(readCurrentList(ctx));
            merged.add(ctx.getPackageName());
            for (Models.GameEntry g : library) {
                if (g.pkg != null && !g.pkg.isEmpty() && !g.isSystemApp && !Models.SYS_APP.equals(g.system)) {
                    merged.add(g.pkg);
                }
            }
            for (String emu : Registry.knownEmulatorPackages()) {
                if (isInstalled(ctx, emu)) merged.add(emu);
            }
            return Settings.System.putString(ctx.getContentResolver(), KEY, String.join(",", merged));
        } catch (Exception e) {
            return false;
        }
    }

    public static File exportCompanionScript(List<String> extraPkgs) {
        try {
            File out = new File(Prefs.publicOrbitDir(), "Orbit-Focus.ps1");
            StringBuilder sb = new StringBuilder();
            sb.append("# Orbit 2.0 Odin 2 Focus Companion Script\n");
            sb.append("# Keeps EXCLUDE_KEY_FOCUS_LIST synced so game controllers never lose focus.\n");
            sb.append("param([string]$Adb = 'adb', [int]$IntervalSec = 15, [switch]$Once)\n\n");
            sb.append("$Known = @(\n");
            Set<String> defaults = new LinkedHashSet<>(Arrays.asList("id.orbit.odin"));
            defaults.addAll(Registry.knownEmulatorPackages());
            if (extraPkgs != null) defaults.addAll(extraPkgs);
            for (String p : defaults) {
                sb.append("  '").append(p).append("',\n");
            }
            sb.append(")\n\n");
            sb.append("function Sync-Focus {\n");
            sb.append("  $cur = (& $Adb shell settings get system EXCLUDE_KEY_FOCUS_LIST).Trim()\n");
            sb.append("  if ($cur -eq 'null') { Write-Warning 'EXCLUDE_KEY_FOCUS_LIST not available.'; return }\n");
            sb.append("  $set = [System.Collections.Generic.HashSet[string]]::new()\n");
            sb.append("  foreach ($p in ($cur -split ',')) { if ($p.Trim()) { [void]$set.Add($p.Trim()) } }\n");
            sb.append("  foreach ($p in $Known) { [void]$set.Add($p) }\n");
            sb.append("  $merged = ($set -join ',')\n");
            sb.append("  if ($merged -ne $cur) {\n");
            sb.append("    & $Adb shell settings put system EXCLUDE_KEY_FOCUS_LIST \"$merged\"\n");
            sb.append("    Write-Host \"Updated EXCLUDE_KEY_FOCUS_LIST ($($set.Count) pkgs)\"\n");
            sb.append("  }\n");
            sb.append("  & $Adb shell touch /sdcard/Android/data/id.orbit.odin/files/focus-alive\n");
            sb.append("}\n\n");
            sb.append("do {\n");
            sb.append("  Sync-Focus\n");
            sb.append("  if ($Once) { break }\n");
            sb.append("  Start-Sleep -Seconds $IntervalSec\n");
            sb.append("} while ($true)\n");
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isInstalled(Context ctx, String pkg) {
        try {
            ctx.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
