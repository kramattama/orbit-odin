package id.orbit.odin;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Optional RetroAchievements integration (uses user's username & Web API key).
 * Fetches recent game completion percentages and maps them onto matching library entries.
 */
public final class RetroAch {

    public interface Callback {
        void onSynced(int matchedCount, String summary);
    }

    private final Prefs prefs;
    private final ExecutorService pool = Executors.newSingleThreadExecutor();

    public RetroAch(Prefs prefs) {
        this.prefs = prefs;
    }

    public boolean configured() {
        return !prefs.getRaUser().isEmpty() && !prefs.getRaKey().isEmpty();
    }

    public void sync(List<Models.GameEntry> library, Callback cb) {
        if (!configured()) {
            cb.onSynced(0, "");
            return;
        }
        pool.submit(() -> {
            HttpURLConnection c = null;
            try {
                String u = URLEncoder.encode(prefs.getRaUser(), "UTF-8");
                String k = URLEncoder.encode(prefs.getRaKey(), "UTF-8");
                String url = "https://retroachievements.org/API/API_GetUserCompletionProgress.php?u=" + u + "&y=" + k + "&c=100";
                c = (HttpURLConnection) new URL(url).openConnection();
                c.setRequestProperty("User-Agent", "OrbitOdin/2.3");
                c.setConnectTimeout(7000);
                c.setReadTimeout(10000);
                if (c.getResponseCode() != 200) {
                    cb.onSynced(0, "HTTP " + c.getResponseCode());
                    return;
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                try (InputStream in = c.getInputStream()) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                JSONObject root = new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
                JSONArray results = root.optJSONArray("Results");
                if (results == null) {
                    cb.onSynced(0, "0 games");
                    return;
                }
                Map<String, String> byTitle = new HashMap<>();
                for (int i = 0; i < results.length(); i++) {
                    JSONObject o = results.getJSONObject(i);
                    String title = o.optString("Title", "");
                    int earned = o.optInt("NumAwarded", 0);
                    int max = o.optInt("MaxPossible", 0);
                    if (max > 0) {
                        int pct = Math.round(100f * earned / max);
                        byTitle.put(Registry.norm(title), earned + "/" + max + " · " + pct + "%");
                    }
                }
                int matched = 0;
                for (Models.GameEntry g : library) {
                    String hit = byTitle.get(Registry.norm(g.title));
                    if (hit != null) {
                        g.raBadge = hit;
                        prefs.setRaBadge(g.id, hit);
                        matched++;
                    }
                }
                cb.onSynced(matched, matched + " / " + results.length());
            } catch (Exception e) {
                cb.onSynced(0, e.getMessage());
            } finally {
                if (c != null) c.disconnect();
            }
        });
    }

    public void shutdown() {
        pool.shutdownNow();
    }
}
