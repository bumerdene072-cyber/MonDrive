package mn.mondrive.app;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/** FM станцуудыг интернетээр тоглуулна. Өөр апп руу шилжсэн ч үргэлжилнэ. */
public class RadioService extends Service implements AudioManager.OnAudioFocusChangeListener {
    static final String PLAY = "play", STOP = "stop";
    interface Listener { void onRadio(); }

    // Бүгд үндсэн thread дээр өөрчлөгдөнө.
    static String state = "stopped";   // stopped | loading | playing | error
    static String id = "", name = "";
    static Listener listener;

    private MediaPlayer player;
    private String url;
    private int retries;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable retry = new Runnable() {
        @Override public void run() { open(); }
    };

    private final Runnable licenseCheck = new Runnable() {
        @Override public void run() {
            if (!LicenseGate.cachedAllowed(RadioService.this)) { finish("stopped"); return; }
            ui.postDelayed(this, 5000L);
        }
    };

    static boolean active() { return state.equals("loading") || state.equals("playing"); }

    static void play(Context c, String id, String name, String url) {
        if (!LicenseGate.cachedAllowed(c)) return;
        Intent i = new Intent(c, RadioService.class).setAction(PLAY)
                .putExtra("id", id).putExtra("name", name).putExtra("url", url);
        Compat.startForeground(c, i);
    }

    static void stop(Context c) {
        if (active()) c.startService(new Intent(c, RadioService.class).setAction(STOP));
        else set("stopped");
    }

    private static void set(String s) {
        state = s;
        if (listener != null) listener.onRadio();
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        if (i == null || !PLAY.equals(i.getAction())) {
            finish("stopped");
            return START_NOT_STICKY;
        }
        id = i.getStringExtra("id");
        name = i.getStringExtra("name");
        url = i.getStringExtra("url");
        retries = 0;
        startForeground(1, buildNotification());
        ui.removeCallbacks(licenseCheck);
        if (!LicenseGate.cachedAllowed(this)) { finish("stopped"); return START_NOT_STICKY; }
        ui.postDelayed(licenseCheck, 5000L);
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        am.requestAudioFocus(this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        open();
        return START_NOT_STICKY;
    }

    private Notification buildNotification() {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), Compat.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, RadioService.class).setAction(STOP), Compat.FLAG_IMMUTABLE);
        return Compat.notification(this, "radio", "Радио")
                .setSmallIcon(R.drawable.ic_radio)
                .setContentTitle(name)
                .setContentText("MonDrive радио")
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(R.drawable.ic_radio, "Зогсоох", stop)
                .build();
    }

    private void release() {
        ui.removeCallbacks(retry);
        if (player != null) {
            player.setOnErrorListener(null);
            player.setOnCompletionListener(null);
            player.setOnPreparedListener(null);
            player.release();
            player = null;
        }
    }

    private void open() {
        release();
        set("loading");
        final MediaPlayer p = new MediaPlayer();
        player = p;
        try {
            p.setAudioStreamType(AudioManager.STREAM_MUSIC);
            p.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            p.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override public void onPrepared(MediaPlayer mp) {
                    retries = 0;
                    mp.start();
                    set("playing");
                }
            });
            p.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override public boolean onError(MediaPlayer mp, int what, int extra) {
                    failed();
                    return true;
                }
            });
            p.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override public void onCompletion(MediaPlayer mp) { failed(); }
            });
            p.setDataSource(this, Uri.parse(url));
            p.prepareAsync();
        } catch (Exception e) {
            failed();
        }
    }

    /** Сүлжээ тасарвал 5 удаа, завсарлагыг нь уртасгаж дахин оролдоно. */
    private void failed() {
        release();
        if (retries < 5) {
            retries++;
            set("loading");
            ui.postDelayed(retry, 1500L * retries);
        } else {
            finish("error");
        }
    }

    private void finish(String s) {
        ui.removeCallbacks(licenseCheck);
        release();
        ((AudioManager) getSystemService(AUDIO_SERVICE)).abandonAudioFocus(this);
        stopForeground(true);
        stopSelf();
        set(s);
    }

    @Override public void onAudioFocusChange(int change) {
        if (change == AudioManager.AUDIOFOCUS_LOSS) {
            finish("stopped");
        } else if (player != null && state.equals("playing")) {
            try {
                if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                    player.setVolume(0f, 0f);       // утасны дуудлага
                } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                    player.setVolume(0.25f, 0.25f); // замын заавар
                } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
                    player.setVolume(1f, 1f);
                }
            } catch (IllegalStateException ignored) {
            }
        }
    }

    @Override public void onDestroy() {
        ui.removeCallbacks(licenseCheck);
        release();
        if (active()) set("stopped");
        super.onDestroy();
    }
}
