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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fast, multi-source online cover art picker (zero API key required!).
 * Priority:
 * 1. SteamGridDB (if user configured free API key -> 600x900 portrait grids)
 * 2. Steam Store public search (FREE, official 600x900 library_600x900.jpg!)
 * 3. Libretro Thumbnails CDN (FREE official console Named_Boxarts)
 * 4. Wikipedia fuzzy list=search -> rest_v1/page/summary/ (with 429 retry & dedupe)
 *
 * Previews decode in parallel and stream incrementally to the UI so covers appear fast.
 */
public final class CoverSearch {

    public static final class Candidate {
        public final String source;
        public final String label;
        public final String url;
        public volatile Bitmap preview;

        Candidate(String source, String label, String url) {
            this.source = source;
            this.label = label;
            this.url = url;
        }
    }

    public interface SearchCallback {
        void onResults(List<Candidate> candidates);
        void onPreviewLoaded();
    }

    public interface ApplyCallback {
        void onApplied(boolean ok, String source);
    }

    private static final String UA = "OrbitOdin/3.2 (https://github.com/kramattama/orbit-odin; handheld-frontend)";
    private final Prefs prefs;
    private final ExecutorService searchPool = Executors.newSingleThreadExecutor();
    private final ExecutorService thumbPool = Executors.newFixedThreadPool(4);

    public CoverSearch(Prefs prefs) {
        this.prefs = prefs;
    }

    public void search(Models.GameEntry g, Map<String, Models.SystemDef> systems, SearchCallback cb) {
        searchWithQuery(g, g.title, systems, cb);
    }

    public void searchWithQuery(Models.GameEntry g, String customQuery, Map<String, Models.SystemDef> systems, SearchCallback cb) {
        final String query = (customQuery != null && !customQuery.trim().isEmpty()) ? customQuery.trim() : g.title;
        searchPool.submit(() -> {
            List<Candidate> out = new ArrayList<>();
            Set<String> seenUrls = new HashSet<>();

            // 1. SteamGridDB (optional API key -> best quality 600x900 grids)
            String key = prefs.getSgdbKey();
            if (!key.isEmpty()) {
                fetchSteamGridDb(query, key, out, seenUrls);
            }

            // 2. Steam Store public search -> official 600x900 portrait box art (FREE, ultra-fast!)
            fetchSteamStore(query, out, seenUrls);

            // 3. Libretro Thumbnails public box art (try game system + fallback console archives)
            fetchLibretro(g, query, systems, out, seenUrls);

            // 4. Wikipedia fuzzy MediaWiki list=search -> REST summary (returns fair-use box art!)
            fetchWikipediaFuzzy(query, out, seenUrls);

            // Publish candidate list immediately so user sees results fast!
            cb.onResults(out);

            // Fetch & decode thumbnail previews in parallel (4 threads!)
            for (Candidate c : out) {
                thumbPool.submit(() -> {
                    try {
                        byte[] img = httpGet(c.url, null, 0);
                        if (img != null && img.length > 1024) {
                            BitmapFactory.Options o = new BitmapFactory.Options();
                            o.inSampleSize = 2;
                            c.preview = BitmapFactory.decodeByteArray(img, 0, img.length, o);
                            if (c.preview != null) cb.onPreviewLoaded();
                        }
                    } catch (Exception ignored) {}
                });
            }
        });
    }

    private void fetchSteamGridDb(String query, String key, List<Candidate> out, Set<String> seen) {
        try {
            String q = URLEncoder.encode(query, "UTF-8");
            byte[] sj = httpGet("https://www.steamgriddb.com/api/v2/search/autocomplete/" + q, "Bearer " + key, 0);
            if (sj == null) return;
            JSONArray data = new JSONObject(new String(sj, StandardCharsets.UTF_8)).optJSONArray("data");
            if (data == null || data.length() == 0) return;
            int gid = data.getJSONObject(0).optInt("id", 0);
            byte[] gj = httpGet("https://www.steamgriddb.com/api/v2/grids/game/" + gid
                    + "?dimensions=600x900&types=static&nsfw=false&humor=false", "Bearer " + key, 0);
            if (gj == null) return;
            JSONArray gd = new JSONObject(new String(gj, StandardCharsets.UTF_8)).optJSONArray("data");
            if (gd == null) return;
            for (int i = 0; i < Math.min(4, gd.length()); i++) {
                JSONObject o = gd.getJSONObject(i);
                addUnique(out, seen, "SteamGridDB", o.optString("style", "Grid") + " #" + (i + 1), o.optString("url", ""));
            }
        } catch (Exception ignored) {}
    }

    private void fetchSteamStore(String query, List<Candidate> out, Set<String> seen) {
        try {
            String q = URLEncoder.encode(query, "UTF-8");
            byte[] sj = httpGet("https://store.steampowered.com/api/storesearch/?term=" + q + "&l=english&cc=US", null, 0);
            if (sj == null) return;
            JSONArray items = new JSONObject(new String(sj, StandardCharsets.UTF_8)).optJSONArray("items");
            if (items == null) return;
            for (int i = 0; i < Math.min(4, items.length()); i++) {
                JSONObject o = items.getJSONObject(i);
                int appid = o.optInt("id", 0);
                String name = o.optString("name", "Steam");
                if (appid <= 0) continue;
                String portUrl = "https://cdn.cloudflare.steamstatic.com/steam/apps/" + appid + "/library_600x900.jpg";
                if (headOk(portUrl)) {
                    addUnique(out, seen, "Steam", name, portUrl);
                }
            }
        } catch (Exception ignored) {}
    }

    private void fetchLibretro(Models.GameEntry g, String query, Map<String, Models.SystemDef> systems,
                               List<Candidate> out, Set<String> seen) {
        List<String> dirs = new ArrayList<>();
        String primary = Registry.PORT_COVER_SYSTEM.getOrDefault(Registry.norm(query), g.system);
        Models.SystemDef sd = systems.get(primary);
        if (sd != null && sd.libretroDir != null && !sd.libretroDir.isEmpty()) dirs.add(sd.libretroDir);
        // Common fallback console archives if primary isn't matched
        String[] extras = {
                "Nintendo - Switch", "Sony - PlayStation 2", "Sony - PlayStation Portable",
                "Nintendo - GameCube", "Nintendo - Nintendo 3DS", "Sony - PlayStation 3"
        };
        for (String e : extras) if (!dirs.contains(e) && dirs.size() < 3) dirs.add(e);

        String base = query.replace(":", " -").replace("/", "-").replaceAll("\\s+", " ").trim();
        for (String dir : dirs) {
            String encDir = encPath(dir);
            for (String reg : new String[]{" (USA)", " (World)", " (Europe)"}) {
                String u = "https://thumbnails.libretro.com/" + encDir + "/Named_Boxarts/" + encPath(base + reg) + ".png";
                if (!seen.contains(u) && headOk(u)) {
                    addUnique(out, seen, "Libretro", dir.replace("Nintendo - ", "").replace("Sony - ", ""), u);
                    break;
                }
            }
        }
    }

    private void fetchWikipediaFuzzy(String query, List<Candidate> out, Set<String> seen) {
        try {
            String sq = URLEncoder.encode(query + " video game", "UTF-8");
            byte[] body = httpGet("https://en.wikipedia.org/w/api.php?action=query&list=search&srlimit=5&format=json&srsearch=" + sq, null, 1);
            if (body == null) return;
            JSONObject qObj = new JSONObject(new String(body, StandardCharsets.UTF_8)).optJSONObject("query");
            JSONArray hits = qObj != null ? qObj.optJSONArray("search") : null;
            if (hits == null) return;

            for (int i = 0; i < Math.min(5, hits.length()) && out.size() < 12; i++) {
                String title = hits.getJSONObject(i).optString("title", "");
                if (title.isEmpty()) continue;
                try { Thread.sleep(160L); } catch (InterruptedException ignored) { break; }
                String enc = URLEncoder.encode(title.replace(' ', '_'), "UTF-8");
                byte[] sb = httpGet("https://en.wikipedia.org/api/rest_v1/page/summary/" + enc, null, 1);
                if (sb == null) continue;
                JSONObject j = new JSONObject(new String(sb, StandardCharsets.UTF_8));
                if ("disambiguation".equals(j.optString("type"))) continue;
                JSONObject th = j.optJSONObject("thumbnail");
                JSONObject og = j.optJSONObject("originalimage");
                String src = th != null ? th.optString("source", "") : (og != null ? og.optString("source", "") : "");
                String clean = stripQuery(src);
                if (clean.startsWith("https://upload.wikimedia.org/") && !clean.toLowerCase().endsWith(".svg")) {
                    addUnique(out, seen, "Wikipedia", j.optString("title", title), clean);
                }
            }
        } catch (Exception ignored) {}
    }

    private static void addUnique(List<Candidate> out, Set<String> seen, String source, String label, String url) {
        if (url == null || !url.startsWith("https://")) return;
        String clean = stripQuery(url);
        if (seen.add(clean)) {
            out.add(new Candidate(source, label, url));
        }
    }

    private static String stripQuery(String u) {
        int q = u.indexOf('?');
        return q > 0 ? u.substring(0, q) : u;
    }

    public void applyCandidate(Candidate c, File dest, ApplyCallback cb) {
        searchPool.submit(() -> {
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
        searchPool.shutdownNow();
        thumbPool.shutdownNow();
    }

    private boolean headOk(String u) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(u).openConnection();
            c.setRequestMethod("HEAD");
            c.setRequestProperty("User-Agent", UA);
            c.setConnectTimeout(3500);
            c.setReadTimeout(3500);
            return c.getResponseCode() == 200;
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private byte[] httpGet(String urlStr, String auth, int retries) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setRequestProperty("User-Agent", UA);
            if (auth != null) c.setRequestProperty("Authorization", auth);
            c.setConnectTimeout(5500);
            c.setReadTimeout(8500);
            int code = c.getResponseCode();
            if (code == 429 && retries > 0) {
                int waitSec = Math.min(4, Math.max(1, c.getHeaderFieldInt("Retry-After", 1)));
                try { Thread.sleep(waitSec * 1000L); } catch (InterruptedException ignored) {}
                return httpGet(urlStr, auth, retries - 1);
            }
            if (code != 200) return null;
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
