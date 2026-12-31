package id.orbit.odin;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight GitHub Releases OTA updater for Orbit.
 * Checks https://api.github.com/repos/kramattama/orbit-odin/releases/latest,
 * compares numeric SemVer tags, downloads APK with live progress, and hands off
 * installation safely to Android's standard Package Installer via Bridge URI.
 */
public final class OtaUpdater {

    public static final String REPO = "kramattama/orbit-odin";
    private static final String LATEST_API = "https://api.github.com/repos/" + REPO + "/releases/latest";

    public static final class ReleaseInfo {
        public final String tag;
        public final String version;
        public final String apkUrl;
        public final String apkName;
        public final long size;
        public final String sha256;
        public final String notes;

        ReleaseInfo(String tag, String version, String apkUrl, String apkName, long size, String sha256, String notes) {
            this.tag = tag;
            this.version = version;
            this.apkUrl = apkUrl;
            this.apkName = apkName;
            this.size = size;
            this.sha256 = sha256;
            this.notes = notes;
        }
    }

    public interface CheckCallback {
        void onResult(ReleaseInfo latest, boolean isNewer, String error);
    }

    public interface DownloadCallback {
        void onProgress(float progress, String label);
        void onDone(File apkFile, String error);
    }

    private final Context ctx;
    private final ExecutorService pool = Executors.newSingleThreadExecutor();

    public OtaUpdater(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    public String currentVersion() {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionName != null ? pi.versionName : "0.0.0";
        } catch (Exception e) {
            return "0.0.0";
        }
    }

    public void checkForUpdates(CheckCallback cb) {
        pool.submit(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(LATEST_API);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("User-Agent", "OrbitOdin/" + currentVersion());
                conn.setConnectTimeout(7000);
                conn.setReadTimeout(9000);
                int code = conn.getResponseCode();
                if (code != 200) {
                    cb.onResult(null, false, "HTTP " + code);
                    return;
                }
                byte[] data;
                try (InputStream in = conn.getInputStream();
                     ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    data = out.toByteArray();
                }
                JSONObject json = new JSONObject(new String(data, StandardCharsets.UTF_8));
                String tag = json.optString("tag_name", "").trim();
                String ver = tag.replaceFirst("^[vV]", "");
                String notes = json.optString("body", "").trim();
                String apkUrl = null;
                String apkName = null;
                String sha256 = "";
                long apkSize = 0;

                JSONArray assets = json.optJSONArray("assets");
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject a = assets.getJSONObject(i);
                        String name = a.optString("name", "");
                        if (name.toLowerCase().endsWith(".apk")) {
                            apkName = name;
                            apkUrl = a.optString("browser_download_url", "");
                            apkSize = a.optLong("size", 0);
                            String dig = a.optString("digest", "");
                            if (dig.startsWith("sha256:")) sha256 = dig.substring(7).trim().toLowerCase();
                            break;
                        }
                    }
                }
                if (apkUrl == null || apkUrl.isEmpty()) {
                    cb.onResult(null, false, "No APK asset");
                    return;
                }
                ReleaseInfo info = new ReleaseInfo(tag, ver, apkUrl, apkName, apkSize, sha256, notes);
                boolean newer = compareSemVer(ver, currentVersion()) > 0;
                cb.onResult(info, newer, null);
            } catch (Exception e) {
                cb.onResult(null, false, e.getMessage());
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    public void downloadApk(ReleaseInfo info, DownloadCallback cb) {
        pool.submit(() -> {
            HttpURLConnection conn = null;
            try {
                File dir = new File(ctx.getExternalCacheDir(), "ota");
                if (!dir.exists()) dir.mkdirs();
                File dst = new File(dir, info.apkName != null ? info.apkName : "orbit-update.apk");
                if (dst.exists()) dst.delete();

                URL url = new URL(info.apkUrl);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestProperty("User-Agent", "OrbitOdin/" + currentVersion());
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(20000);
                int code = conn.getResponseCode();
                if (code != 200) {
                    cb.onDone(null, "HTTP " + code);
                    return;
                }
                long total = info.size > 0 ? info.size : conn.getContentLengthLong();
                long got = 0;
                try (InputStream in = conn.getInputStream();
                     FileOutputStream out = new FileOutputStream(dst)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        got += n;
                        if (total > 0) {
                            cb.onProgress((float) got / total,
                                    Strings.t("ota_downloading") + " " + Math.round(100f * got / total) + "%");
                        }
                    }
                }
                // Verify SHA-256 digest when provided by GitHub Releases API
                if (info.sha256 != null && !info.sha256.isEmpty()) {
                    String actual = sha256File(dst);
                    if (actual == null || !actual.equalsIgnoreCase(info.sha256)) {
                        dst.delete();
                        cb.onDone(null, "SHA-256 mismatch");
                        return;
                    }
                }
                cb.onDone(dst, null);
            } catch (Exception e) {
                cb.onDone(null, e.getMessage());
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private static String sha256File(File f) {
        try (InputStream in = new java.io.FileInputStream(f)) {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b & 0xFF));
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    public boolean canInstallPackages() {
        return ctx.getPackageManager().canRequestPackageInstalls();
    }

    public void openInstallPermission(Context activityCtx) {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + ctx.getPackageName()));
            activityCtx.startActivity(i);
        } catch (Exception ignored) {}
    }

    public void installApk(Context activityCtx, File apkFile) {
        try {
            Uri uri = Bridge.uriFor(apkFile);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            activityCtx.startActivity(i);
        } catch (Exception ignored) {}
    }

    public void shutdown() {
        pool.shutdownNow();
    }

    public static int compareSemVer(String a, String b) {
        int[] pa = parseParts(a);
        int[] pb = parseParts(b);
        int len = Math.max(pa.length, pb.length);
        for (int i = 0; i < len; i++) {
            int va = i < pa.length ? pa[i] : 0;
            int vb = i < pb.length ? pb[i] : 0;
            if (va != vb) return Integer.compare(va, vb);
        }
        return 0;
    }

    private static int[] parseParts(String v) {
        if (v == null || v.isEmpty()) return new int[]{0};
        String[] s = v.split("[^0-9]+");
        int[] out = new int[s.length];
        for (int i = 0; i < s.length; i++) {
            try { out[i] = Integer.parseInt(s[i]); } catch (Exception ignored) {}
        }
        return out;
    }
}
