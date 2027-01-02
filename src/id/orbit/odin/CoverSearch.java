package id.orbit.odin;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Multi-candidate online Cover Picker helper.
 * Fetches candidate cover URLs and thumbnail previews from SteamGridDB,
 * Libretro Thumbnails, Wikipedia REST + MediaWiki Search so the user can
 * visually choose the best cover directly with D-pad or touch.
 */
public final class CoverSearch {

    public static final class Candidate {
        public final String source;
        public final String label;
        public final String url;
        public Bitmap preview;

        Candidate(String source, String label, String url) {
            this.source = source;
            this.label = label;
            this.url = url;
        }
    }

    public interface SearchCallback {
        void onResults(List<Candidate> candidates);
    }

    public interface ApplyCallback {
        void onApplied(boolean ok, String source);
    }

    private static final String UA = "OrbitOdin/2.3 (personal handheld frontend; Android)";
    private final Prefs prefs;
    private final ExecutorService pool = Executors.newFixedThreadPool(2);

    public CoverSearch(Prefs prefs) {
        this.prefs = prefs;
    }

    public void search(Models.GameEntry g, Map<String, Models.SystemDef> systems, SearchCallback cb) {
        pool.submit(() -> {
            List<Candidate> out = new ArrayList<>();
            // 1. SteamGridDB candidates (up to 6 portrait grids)
            String key = prefs.getSgdbKey();
            if (!key.isEmpty()) {
                try {
                    String q = URLEncoder.encode(g.title, "UTF-8");
                    byte[] sj = httpGet("https://www.steamgriddb.com/api/v2/search/autocomplete/" + q, "Bearer " + key);
                    if (sj != null) {
                        JSONArray data = new JSONObject(new String(sj, StandardCharsets.UTF_8)).optJSONArray("data");
                        if (data != null && data.length() > 0) {
                            int gid = data.getJSONObject(0).optInt("id", 0);
                            byte[] gj = httpGet("https://www.steamgriddb.com/api/v2/grids/game/" + gid
                                    + "?dimensions=600x900&types=static&nsfw=false&humor=false", "Bearer " + key);
                            if (gj != null) {
                                JSONArray gd = new JSONObject(new String(gj, StandardCharsets.UTF_8)).optJSONArray("data");
                                if (gd != null) {
                                    for (int i = 0; i < Math.min(6, gd.length()); i++) {
                                        JSONObject o = gd.getJSONObject(i);
                                        String u = o.optString("url", "");
                                        String style = o.optString("style", "Grid");
                                        if (u.startsWith("https://")) out.add(new Candidate("SteamGridDB", style + " #" + (i + 1), u));
                                    }
                                }
                            }
                        }
                    }
                } catch (Exception ignored) {}
            }

            // 2. Libretro Boxart direct check
            String sysName = Registry.PORT_COVER_SYSTEM.getOrDefault(Registry.norm(g.title), g.system);
            Models.SystemDef sd = systems.get(sysName);
            if (sd != null && sd.libretroDir != null) {
                String base = g.title.replace(":", " -").replace("/", "-").replaceAll("\\s+", " ").trim();
                String encDir = encPath(sd.libretroDir);
                for (String reg : new String[]{" (USA)", " (World)", " (Europe)", ""}) {
                    String u = "https://thumbnails.libretro.com/" + encDir + "/Named_Boxarts/" + encPath(base + reg) + ".png";
                    if (headOk(u)) {
                        out.add(new Candidate("Libretro", reg.isEmpty() ? "Default" : reg.trim(), u));
                    }
                }
            }

            // 3. Wikipedia OpenSearch -> REST Summary (returns fair-use video game box art!)
            try {
                String wq = URLEncoder.encode(Registry.wikiQueryFor(g), "UTF-8");
                byte[] sb = httpGet("https://en.wikipedia.org/w/api.php?action=opensearch&limit=5&format=json&search=" + wq, null);
                if (sb != null) {
                    JSONArray arr = new JSONArray(new String(sb, StandardCharsets.UTF_8));
                    JSONArray titles = arr.optJSONArray(1);
                    if (titles != null) {
                        for (int i = 0; i < titles.length() && out.size() < 10; i++) {
                            String pTitle = titles.optString(i, "");
                            if (pTitle.isEmpty()) continue;
                            byte[] sumB = httpGet("https://en.wikipedia.org/api/rest_v1/page/summary/"
                                    + URLEncoder.encode(pTitle.replace(' ', '_'), "UTF-8"), null);
                            if (sumB != null) {
                                JSONObject sj = new JSONObject(new String(sumB, StandardCharsets.UTF_8));
                                JSONObject th = sj.optJSONObject("thumbnail");
                                String src = th != null ? th.optString("source", "") : "";
                                if (src.startsWith("https://upload.wikimedia.org/")) {
                                    out.add(new Candidate("Wikipedia", pTitle, src));
                                }
                            }
                        }
                    }
                }
            } catch (Exception ignored) {}

            // Decode small thumbnails for instant picker rendering
            for (Candidate c : out) {
                try {
                    byte[] img = httpGet(c.url, null);
                    if (img != null && img.length > 1024) {
                        BitmapFactory.Options o = new BitmapFactory.Options();
                        o.inSampleSize = 2;
                        c.preview = BitmapFactory.decodeByteArray(img, 0, img.length, o);
                    }
                } catch (Exception ignored) {}
            }
            cb.onResults(out);
        });
    }

    public void applyCandidate(Candidate c, File dest, ApplyCallback cb) {
        pool.submit(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(c.url);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestProperty("User-Agent", UA);
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(12000);
                if (conn.getResponseCode() != 200) {
                    cb.onApplied(false, c.source);
                    return;
                }
                File tmp = new File(dest.getParentFile(), dest.getName() + ".tmp");
                try (InputStream in = conn.getInputStream();
                     FileOutputStream out = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                if (dest.exists()) dest.delete();
                cb.onApplied(tmp.renameTo(dest), c.source);
            } catch (Exception e) {
                cb.onApplied(false, c.source);
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    public void shutdown() {
        pool.shutdownNow();
    }

    private boolean headOk(String u) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(u).openConnection();
            c.setRequestMethod("HEAD");
            c.setRequestProperty("User-Agent", UA);
            c.setConnectTimeout(4000);
            c.setReadTimeout(4000);
            return c.getResponseCode() == 200;
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private byte[] httpGet(String urlStr, String auth) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setRequestProperty("User-Agent", UA);
            if (auth != null) c.setRequestProperty("Authorization", auth);
            c.setConnectTimeout(6000);
            c.setReadTimeout(9000);
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream();
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return out.toByteArray();
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String encPath(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return s.replace(" ", "%20");
        }
    }
}
