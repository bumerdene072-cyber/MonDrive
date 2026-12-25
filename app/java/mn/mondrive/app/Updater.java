package mn.mondrive.app;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/** GitHub Releases-ээс шинэ хувилбар шалгаж, татаж, суулгана. */
final class Updater {
    interface Listener { void onUpdate(); }

    // Бүгд үндсэн thread дээр өөрчлөгдөнө.
    static String state = "idle"; // idle | checking | latest | downloading | ready | installing | error
    static String message = "";
    static String newVersion = "";
    static int percent;
    static Listener listener;
    static boolean foreground;

    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static Intent pendingConfirm;
    private static boolean busy;
    private static boolean autoTried;

    private static void set(final String s, final String m) {
        UI.post(new Runnable() {
            @Override public void run() {
                state = s;
                message = m;
                if (listener != null) listener.onUpdate();
            }
        });
    }

    static void failed(String m) { set("error", m); }

    static int versionCode(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    static String versionName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private static File apk(Context c) { return new File(c.getFilesDir(), "update.apk"); }

    static void check(Context ctx) {
        final Context c = ctx.getApplicationContext();
        if (busy || state.equals("ready") || state.equals("installing")) return;
        busy = true;
        set("checking", "");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    byte[] raw = get(Config.VERSION_URL);
                    if (raw == null) {
                        set("latest", "Нийтэлсэн хувилбар алга");
                        return;
                    }
                    final JSONObject v = new JSONObject(new String(raw, "UTF-8"));
                    int code = v.getInt("versionCode");
                    String sha = v.getString("sha256");
                    if (code <= versionCode(c)) {
                        apk(c).delete();
                        set("latest", "");
                        return;
                    }
                    final String vn = v.getString("versionName");
                    UI.post(new Runnable() {
                        @Override public void run() { newVersion = vn; percent = 0; }
                    });
                    File f = apk(c);
                    if (!f.exists() || !sha.equalsIgnoreCase(sha256(f))) {
                        set("downloading", "");
                        download(Config.APK_URL, f);
                        if (!sha.equalsIgnoreCase(sha256(f))) {
                            f.delete();
                            throw new IOException("файл гэмтсэн байна");
                        }
                    }
                    PackageInfo pi = c.getPackageManager().getPackageArchiveInfo(f.getPath(), 0);
                    if (pi == null || !c.getPackageName().equals(pi.packageName) || pi.versionCode != code) {
                        f.delete();
                        throw new IOException("буруу APK байна");
                    }
                    set("ready", "");
                } catch (Exception e) {
                    set("error", "Шинэчлэл шалгаж чадсангүй. Интернэтээ шалгана уу.");
                } finally {
                    UI.post(new Runnable() {
                        @Override public void run() { busy = false; }
                    });
                }
            }
        }, "update").start();
    }

    /** Апп хаагдахад дуудна. Android 12+ дээр л асуулгүй суулгах боломжтой. */
    static void installInBackground(Context c) {
        if (Build.VERSION.SDK_INT < 31 || autoTried || !state.equals("ready") || !Compat.canInstall(c)) return;
        autoTried = true;
        install(c);
    }

    static void install(Context ctx) {
        final Context c = ctx.getApplicationContext();
        if (pendingConfirm != null) {
            Intent i = pendingConfirm;
            pendingConfirm = null;
            launch(c, i);
            return;
        }
        if (!state.equals("ready")) return;
        autoTried = true; // зөвшөөрлийн цонх нээлттэй үед давхар эхлүүлэхгүй
        state = "installing";
        set("installing", "");
        new Thread(new Runnable() {
            @Override public void run() {
                PackageInstaller.Session s = null;
                try {
                    File f = apk(c);
                    PackageInstaller pi = c.getPackageManager().getPackageInstaller();
                    PackageInstaller.SessionParams p =
                            new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                    p.setAppPackageName(c.getPackageName());
                    p.setSize(f.length());
                    Compat.requestSilent(p);
                    int sid = pi.createSession(p);
                    s = pi.openSession(sid);
                    InputStream in = new FileInputStream(f);
                    try {
                        OutputStream out = s.openWrite("app", 0, f.length());
                        try {
                            copy(in, out);
                            s.fsync(out);
                        } finally {
                            out.close();
                        }
                    } finally {
                        in.close();
                    }
                    PendingIntent cb = PendingIntent.getBroadcast(c, sid, new Intent(c, InstallReceiver.class),
                            Compat.mutable() | PendingIntent.FLAG_UPDATE_CURRENT);
                    s.commit(cb.getIntentSender());
                    s.close();
                } catch (Exception e) {
                    if (s != null) s.abandon();
                    failed("Суулгаж чадсангүй: " + e.getMessage());
                }
            }
        }, "install").start();
    }

    static void needsConfirm(Context c, Intent confirm) {
        if (foreground) {
            set("ready", "Дэлгэц дээр гарсан цонхонд зөвшөөрнө үү");
            launch(c, confirm);
        } else {
            pendingConfirm = confirm;
            set("ready", "");
        }
    }

    private static void launch(Context c, Intent i) {
        try {
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            failed("Суулгах цонх нээгдсэнгүй");
        }
    }

    // ---- туслах ----

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(30000);
        h.setUseCaches(false);
        return h;
    }

    /** 404 бол null буцаана. */
    static byte[] get(String url) throws IOException {
        HttpURLConnection h = open(url);
        try {
            int code = h.getResponseCode();
            if (code == 404) return null;
            if (code != 200) throw new IOException("HTTP " + code);
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            copy(h.getInputStream(), b);
            return b.toByteArray();
        } finally {
            h.disconnect();
        }
    }

    private static void download(String url, File to) throws IOException {
        HttpURLConnection h = open(url);
        File tmp = new File(to.getPath() + ".part");
        try {
            if (h.getResponseCode() != 200) throw new IOException("HTTP " + h.getResponseCode());
            long total = h.getContentLength(), done = 0;
            InputStream in = h.getInputStream();
            OutputStream out = new FileOutputStream(tmp);
            try {
                byte[] buf = new byte[32768];
                int n, last = 0;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    done += n;
                    final int pc = total > 0 ? (int) (done * 100 / total) : 0;
                    if (pc != last) {
                        last = pc;
                        UI.post(new Runnable() {
                            @Override public void run() {
                                percent = pc;
                                if (listener != null) listener.onUpdate();
                            }
                        });
                    }
                }
            } finally {
                out.close();
            }
            if (!tmp.renameTo(to)) throw new IOException("rename");
        } finally {
            h.disconnect();
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[32768];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }

    private static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        InputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[32768];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        } finally {
            in.close();
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }

    private Updater() {}
}
