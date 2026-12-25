package mn.mondrive.app;

import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/** Цонхны горимд аппыг амьд байлгаж, хөдөлгөөний хамгаалалтад GPS ашиглах боломж олгоно. */
public class FloatService extends Service {
    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), Compat.FLAG_IMMUTABLE);
        startForeground(2, Compat.notification(this, "window", "Цонхны горим")
                .setSmallIcon(R.drawable.ic_float)
                .setContentTitle("MonDrive цонхоор нээлттэй")
                .setContentText("Дарвал бүтэн дэлгэцээр нээнэ")
                .setContentIntent(open)
                .setOngoing(true)
                .build());
        return START_NOT_STICKY;
    }
}
