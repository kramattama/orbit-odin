package id.orbit.odin;

import android.content.Context;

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
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Multi-source cover art & metadata scraper:
 * 1. SteamGridDB (optional, user API key -> crisp 600x900 portrait grids!)
 * 2. Libretro Thumbnails (official public Named_Boxarts archive)
 * 3. GameTDB (for known Nintendo/PS2/Switch assets)
 * 4. Wikipedia REST API (description summary + cover fallback, with 429 retry/backoff)
 */
public final class Scraper {

    public interface Callback {
        void onGameUpdated(Models.GameEntry g, boolean coverUpdated);
        void onBatchProgress(int done, int total, String currentTitle);
        void onBatchFinished(int updated, int total);
        void onRateLimited();
    }

    private static final String USER_AGENT = "OrbitOdin/3.2 (https://github.com/kramattama/orbit-odin; handheld-frontend)";
    private final Prefs prefs;
    private final ImageStore images;
    private final Callback callback;
    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final AtomicBoolean batchRunning = new AtomicBoolean(false);
    private final AtomicBoolean cancelRequested = new AtomicBoolean(false);

    public Scraper(Context ctx, Prefs prefs, ImageStore images, Callback callback) {
        this.prefs = prefs;
        this.images = images;
        this.callback = callback;
    }

    public boolean isBatchRunning() {
        return batchRunning.get();
    }

    public void cancelBatch() {
        cancelRequested.set(true);
    }

    public void shutdown() {
        cancelRequested.set(true);
        pool.shutdownNow();
    }

    public void fetchOne(Models.GameEntry g, Map<String, Models.SystemDef> systems, boolean forceCover) {
        if (g == null || g.loading) return;
        g.loading = true;
        pool.submit(() -> {
            try {
                boolean cov = fetchSync(g, systems, forceCover);
                if (callback != null) callback.onGameUpdated(g, cov);
            } finally {
                g.loading = false;
            }
        });
    }

    public void fetchBatch(List<Models.GameEntry> items, Map<String, Models.SystemDef> systems, boolean missingOnly) {
        if (batchRunning.get()) return;
        List<Models.GameEntry> queue = new ArrayList<>();
        for (Models.GameEntry g : items) {
            if (g.hidden || Models.SYS_APP.equals(g.system) || Models.SYS_EMULATOR.equals(g.system)) continue;
            if (missingOnly && g.hasCover) continue;
            queue.add(g);
        }
        if (queue.isEmpty()) {
            if (callback != null) callback.onBatchFinished(0, 0);
            return;
        }
        batchRunning.set(true);
        cancelRequested.set(false);
        pool.submit(() -> {
            int updated = 0;
            int total = queue.size();
            try {
                for (int i = 0; i < total; i++) {
                    if (cancelRequested.get()) break;
                    Models.GameEntry g = queue.get(i);
                    if (callback != null) callback.onBatchProgress(i + 1, total, g.title);
                    g.loading = true;
                    boolean ok = false;
                    try {
                        ok = fetchSync(g, systems, !missingOnly);
                        if (ok) updated++;
                        if (callback != null) callback.onGameUpdated(g, ok);
                    } finally {
                        g.loading = false;
                    }
                    // Polite delay between requests
                    try { Thread.sleep(320L); } catch (InterruptedException e) { break; }
                }
            } finally {
                batchRunning.set(false);
                if (callback != null) callback.onBatchFinished(updated, total);
            }
        });
    }

    private boolean fetchSync(Models.GameEntry g, Map<String, Models.SystemDef> systems, boolean forceCover) {
        File covFile = images.coverFileFor(g);
        boolean needCover = forceCover || !covFile.exists() || covFile.length() < 500;
        boolean coverUpdated = false;
        String coverSource = null;

        // 1. SteamGridDB (highest quality portrait box art if user configured API key)
        if (needCover && !prefs.getSgdbKey().isEmpty()) {
            if (trySteamGridDB(g, covFile)) {
                coverUpdated = true;
                needCover = false;
                coverSource = "SteamGridDB";
            }
        }

        // 2. Steam Store public search -> official 600x900 portrait box art (FREE, no API key, zero 429!)
        if (needCover) {
            if (trySteamStore(g, covFile)) {
                coverUpdated = true;
                needCover = false;
                coverSource = "Steam";
            }
        }

        // 3. Libretro Thumbnails public box art archive
        if (needCover) {
            if (tryLibretro(g, systems, covFile)) {
                coverUpdated = true;
                needCover = false;
                coverSource = "Libretro";
            }
        }

        // 4. Wikipedia REST API + fuzzy MediaWiki list=search fallback (synopsis + cover)
        boolean needDesc = (g.desc == null || g.desc.trim().isEmpty());
        if (needCover || needDesc) {
            String wikiSrc = tryWikipedia(g, covFile, needCover, needDesc);
            if ("cover".equals(wikiSrc) || "both".equals(wikiSrc)) {
                coverUpdated = true;
                coverSource = "Wikipedia";
            }
        }

        if (coverUpdated) {
            g.hasCover = true;
            images.evict(g);
            if (coverSource != null) {
                g.metaSource = coverSource;
                prefs.setMetaSource(g.id, coverSource);
            }
        }
        return coverUpdated;
    }

    private boolean trySteamGridDB(Models.GameEntry g, File dest) {
        String key = prefs.getSgdbKey();
        if (key.isEmpty()) return false;
        try {
            String q = URLEncoder.encode(g.title, "UTF-8");
            byte[] searchJson = httpGet("https://www.steamgriddb.com/api/v2/search/autocomplete/" + q, "Bearer " + key);
            if (searchJson == null) return false;
            JSONObject root = new JSONObject(new String(searchJson, StandardCharsets.UTF_8));
            JSONArray data = root.optJSONArray("data");
            if (data == null || data.length() == 0) return false;
            int gameId = data.getJSONObject(0).optInt("id", 0);
            if (gameId <= 0) return false;

            byte[] gridsJson = httpGet("https://www.steamgriddb.com/api/v2/grids/game/" + gameId
                    + "?dimensions=600x900&types=static&nsfw=false&humor=false", "Bearer " + key);
            if (gridsJson == null) return false;
            JSONObject gRoot = new JSONObject(new String(gridsJson, StandardCharsets.UTF_8));
            JSONArray gData = gRoot.optJSONArray("data");
            if (gData == null || gData.length() == 0) return false;
            String imgUrl = gData.getJSONObject(0).optString("url", "");
            if (imgUrl.startsWith("https://")) {
                return downloadImage(imgUrl, dest);
            }
        } catch (Exception ignored) {}
        return false;
    }

    private boolean trySteamStore(Models.GameEntry g, File dest) {
        try {
            String q = URLEncoder.encode(g.title, "UTF-8");
            byte[] sj = httpGet("https://store.steampowered.com/api/storesearch/?term=" + q + "&l=english&cc=US", null);
            if (sj == null) return false;
            JSONArray items = new JSONObject(new String(sj, StandardCharsets.UTF_8)).optJSONArray("items");
            if (items == null || items.length() == 0) return false;
            String want = Registry.norm(g.title);
            for (int i = 0; i < Math.min(3, items.length()); i++) {
                JSONObject o = items.getJSONObject(i);
                String name = o.optString("name", "");
                String got = Registry.norm(name);
                // Guard against unrelated Steam matches: require strong title overlap
                if (!got.equals(want) && !got.contains(want) && !want.contains(got)) continue;
                int appid = o.optInt("id", 0);
                if (appid <= 0) continue;
                String portUrl = "https://cdn.cloudflare.steamstatic.com/steam/apps/" + appid + "/library_600x900.jpg";
                if (downloadImage(portUrl, dest)) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private boolean tryLibretro(Models.GameEntry g, Map<String, Models.SystemDef> systems, File dest) {
        // Resolve system directory (check port override for native Android recomps like BOTW/ACNH/GT4!)
        String sysName = g.system;
        String overrideSys = Registry.PORT_COVER_SYSTEM.get(Registry.norm(g.title));
        if (overrideSys != null) sysName = overrideSys;
        Models.SystemDef sd = systems.get(sysName);
        if (sd == null || sd.libretroDir == null || sd.libretroDir.isEmpty()) return false;

        // Try common region variants + subtitle-stripped fuzzy variants
        String base = g.title.replace(":", " -").replace("/", "-").replaceAll("\\s+", " ").trim();
        String noSub = base.contains(" - ") ? base.substring(0, base.indexOf(" - ")).trim() : base;
        String[] candidates = {
                base + " (USA)",
                base + " (World)",
                base + " (Europe)",
                base + " (USA) (En,Fr,Es)",
                base,
                noSub + " (USA)",
                noSub + " (Europe)"
        };
        String encDir = encodePath(sd.libretroDir);
        for (String name : candidates) {
            String url = "https://thumbnails.libretro.com/" + encDir + "/Named_Boxarts/" + encodePath(name) + ".png";
            if (downloadImage(url, dest)) return true;
        }
        return false;
    }

    private String tryWikipedia(Models.GameEntry g, File dest, boolean wantCover, boolean wantDesc) {
        try {
            String query = Registry.wikiQueryFor(g);
            String enc = URLEncoder.encode(query.replace(' ', '_'), "UTF-8");
            byte[] body = httpGet("https://en.wikipedia.org/api/rest_v1/page/summary/" + enc, null);
            if (body == null) return "";

            JSONObject json = new JSONObject(new String(body, StandardCharsets.UTF_8));
            boolean gotDesc = false;
            boolean gotCover = false;

            if (wantDesc) {
                String extract = json.optString("extract", "").trim();
                if (!extract.isEmpty()) {
                    // Extract release year & genre heuristics from Wikipedia summary!
                    java.util.regex.Matcher ym = java.util.regex.Pattern.compile("\\b(19[89]\\d|20[0-3]\\d)\\b").matcher(extract);
                    if (ym.find()) {
                        g.year = ym.group(1);
                        prefs.setGameYear(g.id, g.year);
                    }
                    String[] knownGenres = { "action role-playing", "action-adventure", "role-playing", "racing", "platform", "social simulation", "fighting", "shooter", "strategy", "hack and slash", "puzzle" };
                    String le = extract.toLowerCase();
                    for (String gn : knownGenres) {
                        if (le.contains(gn)) {
                            g.genre = Character.toUpperCase(gn.charAt(0)) + gn.substring(1);
                            prefs.setGameGenre(g.id, g.genre);
                            break;
                        }
                    }
                    // Trim nicely to ~260 chars
                    if (extract.length() > 260) {
                        int cut = extract.lastIndexOf('.', 260);
                        extract = (cut > 90) ? extract.substring(0, cut + 1) : extract.substring(0, 257) + "…";
                    }
                    g.desc = extract;
                    prefs.setDescOverride(g.id, extract);
                    if (g.metaSource == null || g.metaSource.isEmpty()) {
                        g.metaSource = "Wikipedia";
                        prefs.setMetaSource(g.id, "Wikipedia");
                    }
                    gotDesc = true;
                }
            }

            if (wantCover) {
                String imgUrl = null;
                JSONObject orig = json.optJSONObject("originalimage");
                JSONObject thumb = json.optJSONObject("thumbnail");
                if (thumb != null && thumb.optString("source", "").startsWith("https://upload.wikimedia.org/")) {
                    imgUrl = thumb.optString("source");
                } else if (orig != null && orig.optString("source", "").startsWith("https://upload.wikimedia.org/")) {
                    imgUrl = orig.optString("source");
                }
                if (imgUrl != null && downloadImage(imgUrl, dest)) {
                    gotCover = true;
                }
            }

            // Secondary fallback: try "<query> (video game)" via REST summary (returns fair-use box art!)
            if (wantCover && !gotCover) {
                try {
                    String q2 = URLEncoder.encode((query + " (video game)").replace(' ', '_'), "UTF-8");
                    byte[] b2 = httpGet("https://en.wikipedia.org/api/rest_v1/page/summary/" + q2, null);
                    if (b2 != null) {
                        JSONObject j2 = new JSONObject(new String(b2, StandardCharsets.UTF_8));
                        JSONObject th = j2.optJSONObject("thumbnail");
                        JSONObject og = j2.optJSONObject("originalimage");
                        String src = th != null ? th.optString("source", "") : (og != null ? og.optString("source", "") : "");
                        if (src.startsWith("https://upload.wikimedia.org/") && downloadImage(src, dest)) {
                            gotCover = true;
                        }
                    }
                } catch (Exception ignored) {}
            }

            // Tertiary fallback: fuzzy MediaWiki list=search -> REST summary (handles missing colons/accents!)
            if (wantCover && !gotCover) {
                try {
                    String sUrl = "https://en.wikipedia.org/w/api.php?action=query&list=search&srlimit=4&format=json&srsearch="
                            + URLEncoder.encode(query + " video game", "UTF-8");
                    byte[] sBody = httpGet(sUrl, null);
                    if (sBody != null) {
                        JSONObject qObj = new JSONObject(new String(sBody, StandardCharsets.UTF_8)).optJSONObject("query");
                        JSONArray hits = qObj != null ? qObj.optJSONArray("search") : null;
                        if (hits != null) {
                            for (int i = 0; i < hits.length() && !gotCover; i++) {
                                String t = hits.getJSONObject(i).optString("title", "");
                                if (t.isEmpty()) continue;
                                try { Thread.sleep(160L); } catch (InterruptedException ignored) {}
                                String encT = URLEncoder.encode(t.replace(' ', '_'), "UTF-8");
                                byte[] b3 = httpGet("https://en.wikipedia.org/api/rest_v1/page/summary/" + encT, null);
                                if (b3 != null) {
                                    JSONObject j3 = new JSONObject(new String(b3, StandardCharsets.UTF_8));
                                    if ("disambiguation".equals(j3.optString("type"))) continue;
                                    JSONObject th = j3.optJSONObject("thumbnail");
                                    String src = th != null ? th.optString("source", "") : "";
                                    if (src.startsWith("https://upload.wikimedia.org/") && !src.toLowerCase().contains(".svg")
                                            && downloadImage(src, dest)) {
                                        gotCover = true;
                                    }
                                }
                            }
                        }
                    }
                } catch (Exception ignored) {}
            }

            if (gotCover && gotDesc) return "both";
            if (gotCover) return "cover";
            if (gotDesc) return "desc";
        } catch (Exception ignored) {}
        return "";
    }

    private boolean downloadImage(String urlStr, File dest) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(10000);
            conn.setInstanceFollowRedirects(true);
            int code = conn.getResponseCode();
            if (code == 429) {
                if (callback != null) callback.onRateLimited();
                Thread.sleep(2000L);
                return false;
            }
            if (code != 200) return false;
            String ct = conn.getContentType();
            if (ct != null && !ct.toLowerCase().contains("image")) return false;

            File tmp = new File(dest.getParentFile(), dest.getName() + ".tmp");
            long total = 0;
            try (InputStream in = conn.getInputStream();
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    total += n;
                    if (total > 8 * 1024 * 1024) return false; // guard against huge files
                }
            }
            if (total < 1024) {
                tmp.delete();
                return false;
            }
            if (dest.exists()) dest.delete();
            return tmp.renameTo(dest);
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private byte[] httpGet(String urlStr, String authHeader) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestProperty("User-Agent", USER_AGENT);
            if (authHeader != null) conn.setRequestProperty("Authorization", authHeader);
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(9000);
            int code = conn.getResponseCode();
            if (code == 429) {
                int retryAfter = conn.getHeaderFieldInt("Retry-After", 2);
                if (callback != null) callback.onRateLimited();
                Thread.sleep(Math.min(10, Math.max(1, retryAfter)) * 1000L);
                return null;
            }
            if (code != 200) return null;
            try (InputStream in = conn.getInputStream();
                 ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) baos.write(buf, 0, n);
                return baos.toByteArray();
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String encodePath(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return s.replace(" ", "%20");
        }
    }
}
