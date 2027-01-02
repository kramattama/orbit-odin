package id.orbit.odin;

import android.graphics.Color;
import android.os.Environment;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Loads optional custom JSON themes from /sdcard/Orbit/themes/*.json
 * Format: { "name": "Cyberpunk", "bg": "#090418", "card": "#180D32", "panel": "#100824", "ink": "#FFFFFF", "muted": "#BBA8E8", "accent": "#FF2E97" }
 */
public final class ThemeLoader {

    public static File themesDir() {
        File d = new File(Environment.getExternalStorageDirectory(), "Orbit/themes");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static List<File> listThemes() {
        List<File> out = new ArrayList<>();
        File[] files = themesDir().listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && f.getName().toLowerCase().endsWith(".json")) out.add(f);
            }
        }
        return out;
    }

    public static boolean applyJson(File f, ThemeEngine target) {
        if (f == null || !f.exists() || f.length() > 65536) return false;
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int r = in.read(buf);
            if (r <= 0) return false;
            JSONObject o = new JSONObject(new String(buf, 0, r, StandardCharsets.UTF_8));
            if (o.has("bg")) target.bgBase = Color.parseColor(o.getString("bg"));
            if (o.has("card")) target.bgCard = Color.parseColor(o.getString("card"));
            if (o.has("panel")) target.bgPanel = Color.parseColor(o.getString("panel"));
            if (o.has("ink")) target.inkMain = Color.parseColor(o.getString("ink"));
            if (o.has("muted")) target.inkMuted = Color.parseColor(o.getString("muted"));
            if (o.has("accent")) target.defaultAccent = Color.parseColor(o.getString("accent"));
            target.isLight = o.optBoolean("light", false);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
