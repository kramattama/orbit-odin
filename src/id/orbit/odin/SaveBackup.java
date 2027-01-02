package id.orbit.odin;

import android.os.Environment;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 1-Tap Save Game Backup helper for native ports & ROM save folders on Odin 2.
 * Copies detected save folder into /sdcard/Orbit/saves_backup/<coverKey>/<timestamp>/.
 */
public final class SaveBackup {

    public static File backupRoot() {
        File d = new File(Environment.getExternalStorageDirectory(), "Orbit/saves_backup");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File detectSaveDir(Models.GameEntry g) {
        if (g == null) return null;
        File ext = Environment.getExternalStorageDirectory();
        String k = g.coverKey();

        // Check common Odin 2 native port save locations
        if (k.contains("darksouls")) {
            File f = new File(ext, "Download/DSRNative/save");
            if (f.exists()) return f;
        }
        if (k.contains("witcher3")) {
            File f = new File(ext, "Witcher3/save");
            if (f.exists()) return f;
            File f2 = new File(ext, "Download/Witcher 3");
            if (f2.exists()) return f2;
        }
        if (k.contains("drakengard")) {
            File f = new File(ext, "Drakengard3/save");
            if (f.exists()) return f;
        }
        if (k.contains("alphasapphire") || k.contains("pokemon")) {
            File f = new File(ext, "Download/pokemon /Saves");
            if (f.exists()) return f;
        }
        if (g.source != null) {
            File parent = new File(g.source).getParentFile();
            if (parent != null) {
                File s1 = new File(parent, "Saves");
                if (s1.exists()) return s1;
                File s2 = new File(parent, "save");
                if (s2.exists()) return s2;
                File s3 = new File(parent, "savedata");
                if (s3.exists()) return s3;
            }
        }
        return null;
    }

    public static int backupGameSave(Models.GameEntry g) {
        File src = detectSaveDir(g);
        if (src == null || !src.exists()) return -1;
        try {
            String ts = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
            File dst = new File(backupRoot(), g.coverKey() + "/" + ts);
            dst.mkdirs();
            return copyRecursive(src, dst);
        } catch (Exception e) {
            return -1;
        }
    }

    private static int copyRecursive(File src, File dst) throws Exception {
        int count = 0;
        if (src.isDirectory()) {
            if (!dst.exists()) dst.mkdirs();
            File[] children = src.listFiles();
            if (children != null) {
                for (File c : children) {
                    count += copyRecursive(c, new File(dst, c.getName()));
                }
            }
        } else if (src.isFile()) {
            Prefs.copyFile(src, dst);
            count++;
        }
        return count;
    }
}
