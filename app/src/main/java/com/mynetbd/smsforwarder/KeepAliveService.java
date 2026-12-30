package com.mynetbd.smsforwarder;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

/** The fixed notification keeps phones such as Vivo from stopping the app, and shows what is waiting. */
public class KeepAliveService extends Service {
    private static final int ID = 1;
    private static final String CHANNEL = "status";
    private static volatile boolean running;

    static void start(Context c) {
        if (!new Prefs(c).ready()) return;
        if (running) { refresh(c); return; }
        try {
            Intent i = new Intent(c, KeepAliveService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) c.startForegroundService(i);
            else c.startService(i);
        } catch (RuntimeException e) { // Android may refuse from the background; the jobs still run
            Log.w("MyNetSms", "Service not started: " + e.getClass().getSimpleName());
        }
    }

    static void refresh(Context c) {
        if (running) c.getSystemService(NotificationManager.class).notify(ID, build(c));
    }

    private static Notification build(Context c) {
        Db db = Db.get(c);
        int wait = db.count(Db.PENDING), bad = db.count(Db.FAILED);
        String text = wait + bad == 0 ? "সব পাঠানো হয়েছে" : "বাকি " + wait + " · ব্যর্থ " + bad;
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
        return b.setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("MyNet SMS চলছে").setContentText(text)
                .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).build();
    }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager.class).createNotificationChannel(
                    new NotificationChannel(CHANNEL, "চালু আছে", NotificationManager.IMPORTANCE_LOW));
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(ID, build(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(ID, build(this));
        }
        running = true;
        return START_STICKY;
    }

    @Override public void onDestroy() { running = false; super.onDestroy(); }
    @Override public IBinder onBind(Intent i) { return null; }
}
