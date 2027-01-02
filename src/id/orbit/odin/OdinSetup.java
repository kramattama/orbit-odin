package id.orbit.odin;

import android.content.Context;
import android.provider.Settings;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Odin 2 One-Tap Setup Wizard helper.
 * Checks and (when granted WRITE_SETTINGS / WRITE_SECURE_SETTINGS) applies:
 * 1. hide_nav_bar=1 (removes white gesture handle in games)
 * 2. policy_control=immersive.full=... (prevents black bar in targetSdk=35 apps like Yakumo)
 * 3. EXCLUDE_KEY_FOCUS_LIST (keeps gamepad focus locked)
 */
public final class OdinSetup {

    public static final class Status {
        public boolean hideNavBar;
        public boolean policyHasOrbit;
        public boolean focusSupported;
        public int missingFocusCount;
        public boolean canWriteSystem;
        public boolean canWriteSecure;
    }

    public static Status inspect(Context ctx, List<Models.GameEntry> library) {
        Status st = new Status();
        try {
            st.hideNavBar = Settings.Global.getInt(ctx.getContentResolver(), "hide_nav_bar", 0) == 1;
        } catch (Exception ignored) {}
        try {
            String pc = Settings.Global.getString(ctx.getContentResolver(), "policy_control");
            st.policyHasOrbit = pc != null && pc.contains(ctx.getPackageName());
        } catch (Exception ignored) {}
        Models.FocusAudit fa = Focus.audit(ctx, library);
        st.focusSupported = fa.supported;
        st.missingFocusCount = fa.missingGames.size();
        st.canWriteSystem = fa.canWriteDirectly;
        try {
            st.canWriteSecure = ctx.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
        } catch (Exception ignored) {}
        return st;
    }

    public static boolean applyAll(Context ctx, List<Models.GameEntry> library) {
        boolean ok = false;
        try {
            if (Settings.System.canWrite(ctx)) {
                ok |= Focus.applyDirectly(ctx, library);
            }
        } catch (Exception ignored) {}
        try {
            if (ctx.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                    == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Settings.Global.putInt(ctx.getContentResolver(), "hide_nav_bar", 1);
                String cur = Settings.Global.getString(ctx.getContentResolver(), "policy_control");
                if (cur == null || !cur.startsWith("immersive.full=")) {
                    cur = "immersive.full=com.odin.odinlauncher," + ctx.getPackageName() + ",io.github.teamgdb.yakumo";
                } else {
                    if (!cur.contains(ctx.getPackageName())) cur += "," + ctx.getPackageName();
                    if (!cur.contains("io.github.teamgdb.yakumo")) cur += ",io.github.teamgdb.yakumo";
                }
                Settings.Global.putString(ctx.getContentResolver(), "policy_control", cur);
                ok = true;
            }
        } catch (Exception ignored) {}
        return ok;
    }

    public static File exportAdbSetupScript() {
        try {
            File out = new File(Prefs.publicOrbitDir(), "Odin2-Setup.ps1");
            String script = "# Orbit 3.1 Odin 2 One-Tap Setup (run via ADB on PC)\n"
                    + "param([string]$Adb = 'adb')\n"
                    + "& $Adb shell \"settings put global hide_nav_bar 1\"\n"
                    + "& $Adb shell \"settings put global policy_control 'immersive.full=com.odin.odinlauncher,id.orbit.odin,io.github.teamgdb.yakumo'\"\n"
                    + "& $Adb shell \"pm grant id.orbit.odin android.permission.WRITE_SECURE_SETTINGS\"\n"
                    + "& $Adb shell \"cmd package set-home-activity id.orbit.odin/.Main\"\n"
                    + "Write-Host 'Odin 2 setup complete!'\n";
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(script.getBytes(StandardCharsets.UTF_8));
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }
}
