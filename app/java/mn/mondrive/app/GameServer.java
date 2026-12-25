package mn.mondrive.app;

import android.content.Context;
import android.content.res.AssetManager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PushbackInputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;

/**
 * Жижиг дотоод веб сервер: тоглоомын дэлгэц (game.html) болон утасны джойстик (pad.html)-ийг
 * нэг Wi-Fi/hotspot доторх төхөөрөмжүүдэд үзүүлж, оролтыг дамжуулна. WebSocket ашиглахгүй —
 * джойстик өөрчлөлт болгонд /in дуудаж, тоглоом /inputs-ийг түргэн уншина.
 */
class GameServer {
    private final Context ctx;
    private ServerSocket server;
    private volatile boolean running;
    private int port;

    // Тоглогч бүрийн дарагдсан товч + сүүлд холбогдсон хугацаа.
    private final Map<String, String> keys = new HashMap<String, String>();
    private final Map<String, Long> seen = new HashMap<String, Long>();

    GameServer(Context c) { ctx = c.getApplicationContext(); }

    int port() { return port; }

    synchronized boolean start() {
        if (running) return true;
        for (int p = 8766; p < 8780; p++) {
            try {
                server = new ServerSocket(p);
                port = p;
                break;
            } catch (IOException e) {
                server = null;
            }
        }
        if (server == null) return false;
        running = true;
        new Thread(new Runnable() {
            @Override public void run() { accept(); }
        }, "gamesrv").start();
        return true;
    }

    synchronized void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (IOException ignored) {}
        server = null;
        synchronized (keys) { keys.clear(); seen.clear(); }
    }

    private void accept() {
        while (running) {
            final Socket s;
            try {
                s = server.accept();
            } catch (IOException e) {
                return; // хаагдсан
            }
            new Thread(new Runnable() {
                @Override public void run() { handle(s); }
            }, "gameconn").start();
        }
    }

    private void handle(Socket s) {
        try {
            s.setTcpNoDelay(true);
            PushbackInputStream in = new PushbackInputStream(s.getInputStream(), 2);
            String line = readLine(in);
            if (line == null) { s.close(); return; }
            // "GET /path?q HTTP/1.1"
            String[] parts = line.split(" ");
            if (parts.length < 2) { s.close(); return; }
            String target = parts[1];
            while (true) {              // толгойнуудыг алгасна
                String h = readLine(in);
                if (h == null || h.isEmpty()) break;
            }
            String path = target, query = "";
            int qm = target.indexOf('?');
            if (qm >= 0) { path = target.substring(0, qm); query = target.substring(qm + 1); }

            OutputStream out = s.getOutputStream();
            if (path.equals("/info")) {
                sendJson(out, info());
            } else if (path.equals("/inputs")) {
                sendJson(out, inputs());
            } else if (path.equals("/in")) {
                Map<String, String> q = parseQuery(query);
                String p = q.get("p");
                if (p != null && p.matches("[1-4]")) {
                    String k = q.get("k");
                    synchronized (keys) {
                        keys.put(p, k == null ? "" : k);
                        seen.put(p, System.currentTimeMillis());
                    }
                }
                sendJson(out, "{\"ok\":1}");
            } else {
                sendAsset(out, path);
            }
            out.flush();
            s.close();
        } catch (IOException e) {
            try { s.close(); } catch (IOException ignored) {}
        }
    }

    // ---- хариултууд ----

    private String info() {
        StringBuilder b = new StringBuilder();
        b.append("{\"ip\":\"").append(lanIp()).append("\",\"port\":").append(port);
        long now = System.currentTimeMillis();
        b.append(",\"players\":{");
        synchronized (keys) {
            for (int i=1;i<=4;i++) {
                if(i>1)b.append(',');
                Long a=seen.get(String.valueOf(i));
                b.append('"').append(i).append("\":").append(a!=null && now-a<6000);
            }
        }
        b.append("}}");
        return b.toString();
    }

    private String inputs() {
        synchronized (keys) {
            StringBuilder b=new StringBuilder("{");
            for(int i=1;i<=4;i++){
                if(i>1)b.append(',');
                String p=String.valueOf(i);
                Long a=seen.get(p);
                b.append('"').append(p).append("\":").append(arr(a!=null && System.currentTimeMillis()-a<3000 ? keys.get(p):null));
            }
            return b.append('}').toString();
        }
    }

    private static String arr(String csv) {
        if (csv == null || csv.isEmpty()) return "[]";
        String[] k = csv.split(",");
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < k.length; i++) {
            if (i > 0) b.append(',');
            b.append('"').append(k[i].replaceAll("[^a-z]", "")).append('"');
        }
        return b.append(']').toString();
    }

    private void sendJson(OutputStream out, String json) throws IOException {
        byte[] body = json.getBytes("UTF-8");
        header(out, "200 OK", "application/json; charset=utf-8", body.length, true);
        out.write(body);
    }

    private void sendAsset(OutputStream out, String path) throws IOException {
        if (path.equals("/") || path.isEmpty()) path = "/game.html";
        if (path.contains("..")) { notFound(out); return; }
        AssetManager am = ctx.getAssets();
        InputStream a = null;
        try {
            a = am.open("game" + path);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = a.read(buf)) > 0) bo.write(buf, 0, n);
            byte[] body = bo.toByteArray();
            header(out, "200 OK", mime(path), body.length, false);
            out.write(body);
        } catch (IOException e) {
            notFound(out);
        } finally {
            if (a != null) try { a.close(); } catch (IOException ignored) {}
        }
    }

    private void notFound(OutputStream out) throws IOException {
        header(out, "404 Not Found", "text/plain", 0, true);
    }

    private void header(OutputStream out, String status, String type, int len, boolean noCache) throws IOException {
        StringBuilder h = new StringBuilder();
        h.append("HTTP/1.1 ").append(status).append("\r\n");
        h.append("Content-Type: ").append(type).append("\r\n");
        h.append("Content-Length: ").append(len).append("\r\n");
        if (noCache) h.append("Cache-Control: no-store\r\n");
        h.append("Connection: close\r\n\r\n");
        out.write(h.toString().getBytes("UTF-8"));
    }

    private static String mime(String p) {
        if (p.endsWith(".html")) return "text/html; charset=utf-8";
        if (p.endsWith(".js")) return "application/javascript; charset=utf-8";
        if (p.endsWith(".css")) return "text/css; charset=utf-8";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".svg")) return "image/svg+xml";
        return "application/octet-stream";
    }

    // ---- туслах ----

    private static String readLine(PushbackInputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
        }
        if (c == -1 && b.size() == 0) return null;
        return new String(b.toByteArray(), "UTF-8");
    }

    private static Map<String, String> parseQuery(String q) {
        Map<String, String> m = new HashMap<String, String>();
        for (String pair : q.split("&")) {
            int e = pair.indexOf('=');
            if (e < 0) continue;
            try {
                m.put(pair.substring(0, e), java.net.URLDecoder.decode(pair.substring(e + 1), "UTF-8"));
            } catch (Exception ignored) {}
        }
        return m;
    }

    /** Идэвхтэй Wi-Fi/hotspot дээрх төхөөрөмжийн IPv4 хаяг. */
    static String lanIp() {
        String fallback = null;
        try {
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            while (ifs.hasMoreElements()) {
                NetworkInterface ni = ifs.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress()) continue;
                    String ip = a.getHostAddress();
                    if (a.isSiteLocalAddress()) return ip; // 10./172.16-31./192.168.
                    if (fallback == null) fallback = ip;
                }
            }
        } catch (Exception ignored) {}
        return fallback != null ? fallback : "127.0.0.1";
    }
}
