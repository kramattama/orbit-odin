package id.orbit.odin;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.text.format.Formatter;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.List;

/**
 * Lightweight LAN HTTP Web Manager for Orbit (runs only while toggled ON by user).
 * Allows editing titles/descriptions, uploading covers, and downloading backups
 * straight from a PC/phone browser over Wi-Fi without USB cables.
 */
public final class WebManager {

    public interface Host {
        List<Models.GameEntry> getAllGames();
        void onGameEdited(Models.GameEntry g, boolean coverUpdated);
    }

    public static final int PORT = 8787;
    private final Prefs prefs;
    private final ImageStore images;
    private final Host host;
    private ServerSocket server = null;
    private volatile boolean running = false;

    public WebManager(Context ctx, Prefs prefs, ImageStore images, Host host) {
        this.prefs = prefs;
        this.images = images;
        this.host = host;
    }

    public boolean isRunning() { return running; }

    public String getUrl() {
        String ip = localIp();
        return "http://" + (ip != null ? ip : "127.0.0.1") + ":" + PORT;
    }

    public synchronized boolean start() {
        if (running) return true;
        try {
            server = new ServerSocket(PORT);
            running = true;
            new Thread(() -> {
                while (running) {
                    try {
                        Socket s = server.accept();
                        new Thread(() -> handle(s), "orbit-web-req").start();
                    } catch (Exception e) {
                        if (!running) break;
                    }
                }
            }, "orbit-web").start();
            return true;
        } catch (Exception e) {
            running = false;
            return false;
        }
    }

    public synchronized void stop() {
        running = false;
        if (server != null) {
            try { server.close(); } catch (Exception ignored) {}
            server = null;
        }
    }

    private void handle(Socket sock) {
        try (InputStream rawIn = new BufferedInputStream(sock.getInputStream());
             OutputStream out = sock.getOutputStream()) {
            String reqLine = readLine(rawIn);
            if (reqLine == null || reqLine.isEmpty()) return;
            String[] parts = reqLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0];
            String fullPath = parts[1];
            String path = fullPath.contains("?") ? fullPath.substring(0, fullPath.indexOf('?')) : fullPath;
            String query = fullPath.contains("?") ? fullPath.substring(fullPath.indexOf('?') + 1) : "";

            int contentLen = 0;
            String line;
            while ((line = readLine(rawIn)) != null && !line.isEmpty()) {
                if (line.toLowerCase().startsWith("content-length:")) {
                    try { contentLen = Integer.parseInt(line.substring(15).trim()); } catch (Exception ignored) {}
                }
            }

            if ("GET".equals(method) && "/".equals(path)) {
                send(out, "200 OK", "text/html; charset=utf-8", htmlPage().getBytes(StandardCharsets.UTF_8));
            } else if ("GET".equals(method) && "/api/games".equals(path)) {
                JSONArray arr = new JSONArray();
                for (Models.GameEntry g : host.getAllGames()) {
                    JSONObject o = new JSONObject();
                    o.put("id", g.id);
                    o.put("title", g.title);
                    o.put("system", g.system);
                    o.put("desc", g.desc == null ? "" : g.desc);
                    o.put("hasCover", g.hasCover);
                    arr.put(o);
                }
                send(out, "200 OK", "application/json", arr.toString().getBytes(StandardCharsets.UTF_8));
            } else if ("GET".equals(method) && "/api/backup".equals(path)) {
                prefs.exportDatedBackup();
                File f = new File(Prefs.backupDir(), Prefs.BACKUP_FILE);
                byte[] bytes = f.exists() ? readFile(f) : "{}".getBytes(StandardCharsets.UTF_8);
                send(out, "200 OK", "application/json", bytes);
            } else if ("POST".equals(method) && "/api/restore".equals(path)) {
                byte[] body = readBody(rawIn, contentLen);
                if (body.length > 10) {
                    File dst = new File(Prefs.backupDir(), Prefs.BACKUP_FILE);
                    try (FileOutputStream fos = new FileOutputStream(dst)) { fos.write(body); }
                    int n = prefs.importBackup();
                    host.onGameEdited(null, true);
                    send(out, "200 OK", "application/json", ("{\"ok\":" + (n >= 0) + "}").getBytes(StandardCharsets.UTF_8));
                } else {
                    send(out, "400 Bad Request", "application/json", "{\"ok\":false}".getBytes(StandardCharsets.UTF_8));
                }
            } else if ("GET".equals(method) && "/api/thumb".equals(path)) {
                Models.GameEntry g = findGame(param(query, "id"));
                File cov = g != null ? images.coverFileFor(g) : null;
                if (cov != null && cov.exists()) {
                    send(out, "200 OK", "image/jpeg", readFile(cov));
                } else {
                    send(out, "404 Not Found", "text/plain", new byte[0]);
                }
            } else if ("POST".equals(method) && "/api/edit".equals(path)) {
                byte[] body = readBody(rawIn, contentLen);
                JSONObject j = new JSONObject(new String(body, StandardCharsets.UTF_8));
                Models.GameEntry g = findGame(j.optString("id"));
                if (g != null) {
                    String nt = j.optString("title", "").trim();
                    String nd = j.optString("desc", "").trim();
                    if (!nt.isEmpty()) { g.title = nt; prefs.setTitleOverride(g.id, nt); }
                    g.desc = nd; prefs.setDescOverride(g.id, nd);
                    host.onGameEdited(g, false);
                    send(out, "200 OK", "application/json", "{\"ok\":true}".getBytes(StandardCharsets.UTF_8));
                } else {
                    send(out, "404 Not Found", "application/json", "{\"ok\":false}".getBytes(StandardCharsets.UTF_8));
                }
            } else if ("POST".equals(method) && "/api/cover".equals(path)) {
                String id = param(query, "id");
                Models.GameEntry g = findGame(id);
                if (g == null || contentLen <= 0 || contentLen > 8 * 1024 * 1024) {
                    send(out, "400 Bad Request", "application/json", "{\"ok\":false}".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                byte[] body = readBody(rawIn, contentLen);
                File dst = images.coverFileFor(g);
                try (FileOutputStream fos = new FileOutputStream(dst)) { fos.write(body); }
                g.hasCover = true;
                g.metaSource = "Wi-Fi";
                prefs.setMetaSource(g.id, "Wi-Fi");
                images.evict(g);
                host.onGameEdited(g, true);
                send(out, "200 OK", "application/json", "{\"ok\":true}".getBytes(StandardCharsets.UTF_8));
            } else {
                send(out, "404 Not Found", "text/plain", "Not Found".getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        } finally {
            try { sock.close(); } catch (Exception ignored) {}
        }
    }

    private Models.GameEntry findGame(String id) {
        if (id == null) return null;
        for (Models.GameEntry g : host.getAllGames()) if (id.equals(g.id)) return g;
        return null;
    }

    private static String param(String q, String key) {
        for (String pair : q.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equals(key)) {
                try { return URLDecoder.decode(pair.substring(eq + 1), "UTF-8"); } catch (Exception e) { return pair.substring(eq + 1); }
            }
        }
        return null;
    }

    private static String readLine(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
        }
        if (c == -1 && b.size() == 0) return null;
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    private static byte[] readBody(InputStream in, int len) throws Exception {
        byte[] buf = new byte[Math.max(0, len)];
        int off = 0;
        while (off < buf.length) {
            int r = in.read(buf, off, buf.length - off);
            if (r < 0) break;
            off += r;
        }
        return buf;
    }

    private static byte[] readFile(File f) throws Exception {
        try (InputStream in = new java.io.FileInputStream(f)) {
            return readBody(in, (int) f.length());
        }
    }

    private static void send(OutputStream out, String status, String mime, byte[] body) throws Exception {
        String hdr = "HTTP/1.1 " + status + "\r\nContent-Type: " + mime
                + "\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n";
        out.write(hdr.getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }

    private static String localIp() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static String htmlPage() {
        return "<!doctype html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"
                + "<title>Orbit Web Manager</title>"
                + "<style>body{background:#0c1018;color:#f2f4f8;font-family:system-ui,sans-serif;margin:0;padding:24px}"
                + "h1{color:#ffd373;margin:0 0 8px}a.btn,button{background:#ffd373;color:#111;border:0;border-radius:99px;padding:8px 16px;font-weight:700;cursor:pointer;text-decoration:none}"
                + ".card{background:#182130;border-radius:14px;padding:14px;margin:10px 0;display:flex;gap:12px;align-items:center;justify-content:space-between}"
                + "input,textarea{background:#0c1018;color:#fff;border:1px solid #30405a;border-radius:8px;padding:6px 10px;width:100%;margin-top:4px}</style></head>"
                + "<body><h1>Orbit Web Manager v2</h1><p>Manage titles, descriptions, covers &amp; backups over Wi-Fi. "
                + "<a class=btn href='/api/backup' download='orbit_backup.json'>Download Backup</a> "
                + "<label class=btn>Restore Backup<input type=file accept='.json' hidden onchange='restore(this)'></label></p>"
                + "<div id=list>Loading...</div><script>"
                + "async function restore(i){if(!i.files[0])return;await fetch('/api/restore',{method:'POST',body:i.files[0]});alert('Restored!');load();}"
                + "async function load(){const r=await fetch('/api/games');const arr=await r.json();const el=document.getElementById('list');el.innerHTML='';"
                + "arr.forEach(g=>{const d=document.createElement('div');d.className='card';const img=g.hasCover?`<img src='/api/thumb?id=${encodeURIComponent(g.id)}' style='width:54px;height:72px;object-fit:cover;border-radius:8px'>`:`<div style='width:54px;height:72px;border-radius:8px;background:#26324a'></div>`;"
                + "const info=document.createElement('div');info.style.flex='1';"
                + "info.innerHTML=`<b>${g.system}</b> <input value=\"${(g.title||'').replace(/\"/g,'&quot;')}\"><textarea rows=1 placeholder='Description'>${g.desc||''}</textarea>`;"
                + "d.innerHTML=img;const acts=document.createElement('div');const b=document.createElement('button');b.textContent='Save';b.onclick=async()=>{"
                + "await fetch('/api/edit',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({id:g.id,title:info.querySelector('input').value,desc:info.querySelector('textarea').value})});b.textContent='Saved!';setTimeout(()=>b.textContent='Save',1200);};"
                + "const fi=document.createElement('input');fi.type='file';fi.accept='image/*';fi.style.width='160px';fi.onchange=async()=>{"
                + "if(!fi.files[0])return;await fetch('/api/cover?id='+encodeURIComponent(g.id),{method:'POST',body:fi.files[0]});load();};"
                + "acts.append(b,document.createElement('br'),fi);d.append(info,acts);el.append(d);});}load();</script></body></html>";
    }
}
