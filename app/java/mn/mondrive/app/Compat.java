package mn.mondrive.app;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;

/** API 23-аас хойшхи функцүүдийг reflection-оор дуудна (API 23 платформоор компайл хийдэг тул). */
final class Compat {
    static final int FLAG_IMMUTABLE = 1 << 26;

    static int mutable() { return Build.VERSION.SDK_INT >= 31 ? 1 << 25 : 0; }

    static boolean canInstall(Context c) {
        if (Build.VERSION.SDK_INT < 26) return true;
        try {
            return (Boolean) PackageManager.class.getMethod("canRequestPackageInstalls").invoke(c.getPackageManager());
        } catch (Exception e) {
            return false;
        }
    }

    /** Android 12+: өөрийгөө асуулгүй шинэчлэхийг хүснэ. */
    static void requestSilent(PackageInstaller.SessionParams p) {
        if (Build.VERSION.SDK_INT < 31) return;
        try {
            // USER_ACTION_NOT_REQUIRED = 2
            PackageInstaller.SessionParams.class.getMethod("setRequireUserAction", int.class).invoke(p, 2);
        } catch (Exception ignored) {
        }
    }

    static Notification.Builder notification(Context c, String channel, String title) {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                Class<?> ch = Class.forName("android.app.NotificationChannel");
                Object o = ch.getConstructor(String.class, CharSequence.class, int.class).newInstance(channel, title, 2);
                NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
                NotificationManager.class.getMethod("createNotificationChannel", ch).invoke(nm, o);
                return Notification.Builder.class.getConstructor(Context.class, String.class).newInstance(c, channel);
            } catch (Exception ignored) {
            }
        }
        return new Notification.Builder(c);
    }

    static void startForeground(Context c, Intent i) {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                Context.class.getMethod("startForegroundService", Intent.class).invoke(c, i);
                return;
            } catch (Exception ignored) {
            }
        }
        c.startService(i);
    }

    private Compat() {}
}
