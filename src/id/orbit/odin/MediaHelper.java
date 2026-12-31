package id.orbit.odin;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Environment;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Local game media (screenshots & .mp4 previews in /sdcard/Orbit/media/<coverKey>/)
 * and Odin 2 battery/hardware telemetry reader.
 */
public final class MediaHelper {

    public static File mediaRoot() {
        File d = new File(Environment.getExternalStorageDirectory(), "Orbit/media");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File mediaDirFor(Models.GameEntry g) {
        return new File(mediaRoot(), g.coverKey());
    }

    public static List<File> screenshotsFor(Models.GameEntry g) {
        List<File> out = new ArrayList<>();
        File dir = mediaDirFor(g);
        if (!dir.exists() || !dir.isDirectory()) return out;
        File[] files = dir.listFiles();
        if (files == null) return out;
        Arrays.sort(files);
        for (File f : files) {
            if (!f.isFile()) continue;
            String n = f.getName().toLowerCase(Locale.US);
            if (n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".webp")) {
                out.add(f);
            }
        }
        return out;
    }

    public static File videoPreviewFor(Models.GameEntry g) {
        File direct = new File(mediaRoot(), g.coverKey() + ".mp4");
        if (direct.exists() && direct.isFile()) return direct;
        File dir = mediaDirFor(g);
        if (dir.exists() && dir.isDirectory()) {
            File[] files = dir.listFiles();
            if (files != null) {
                for (File f : files) {
                    if (f.isFile() && f.getName().toLowerCase(Locale.US).endsWith(".mp4")) return f;
                }
            }
        }
        return null;
    }

    public static final class HardwareStats {
        public float batteryTempC = -1f;
        public float powerWatts = 0f;
        public boolean charging = false;
        public int voltageMv = 0;
        public String cpuTemp = "";
    }

    public static HardwareStats readHardware(Context ctx) {
        HardwareStats hs = new HardwareStats();
        try {
            Intent bi = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bi != null) {
                int temp = bi.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
                if (temp > 0) hs.batteryTempC = temp / 10f;
                hs.voltageMv = bi.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
                int status = bi.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                hs.charging = (status == BatteryManager.BATTERY_STATUS_CHARGING
                        || status == BatteryManager.BATTERY_STATUS_FULL);
            }
            BatteryManager bm = (BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
            if (bm != null && hs.voltageMv > 0) {
                int uA = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
                if (uA != Integer.MIN_VALUE && uA != 0) {
                    float amps = Math.abs(uA) / (Math.abs(uA) > 10000 ? 1_000_000f : 1_000f);
                    hs.powerWatts = amps * (hs.voltageMv / 1000f);
                }
            }
        } catch (Exception ignored) {}

        // Optional thermal zone peek (silently ignored if restricted)
        String[] zones = {"/sys/class/thermal/thermal_zone0/temp", "/sys/class/thermal/thermal_zone1/temp"};
        for (String z : zones) {
            try (BufferedReader br = new BufferedReader(new FileReader(z))) {
                String line = br.readLine();
                if (line != null) {
                    int val = Integer.parseInt(line.trim());
                    float c = val > 200 ? val / 1000f : val;
                    if (c > 10f && c < 110f) {
                        hs.cpuTemp = String.format(Locale.US, "%.0f°C", c);
                        break;
                    }
                }
            } catch (Exception ignored) {}
        }
        return hs;
    }
}
