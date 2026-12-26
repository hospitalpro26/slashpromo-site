package com.slashpromo.app;

import android.app.*;
import android.content.*;
import android.os.*;

/** Foreground lifetime only for playback started in the private library. No file paths,
 * account, title or text in the notification, extras or saved service state. */
public final class ReadAloudService extends Service {
    private static final String CHANNEL = "slashview.read.aloud";
    private static final int ID = 75261;
    private static final String PAUSE = "com.slashpromo.app.PAUSE_READING";
    private PowerManager.WakeLock cpu;
    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && PAUSE.equals(intent.getAction())) {
            ReadAloud.pausePersonal();
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (!ReadAloud.playingPersonal()) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        try {
            Notification.Builder builder;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager manager = getSystemService(NotificationManager.class);
                manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                        "Read aloud", NotificationManager.IMPORTANCE_LOW));
                builder = new Notification.Builder(this, CHANNEL);
            } else builder = new Notification.Builder(this);
            PendingIntent pause = PendingIntent.getService(this, 0,
                    new Intent(this, ReadAloudService.class).setAction(PAUSE), PendingIntent.FLAG_IMMUTABLE);
            Notification notification = builder.setSmallIcon(android.R.drawable.ic_media_play)
                    .setContentTitle("Slashview · Read aloud")
                    .setContentText("Reading offline. Tap to pause.").setContentIntent(pause)
                    .setVisibility(Notification.VISIBILITY_PRIVATE).setOnlyAlertOnce(true)
                    .setOngoing(true).setCategory(Notification.CATEGORY_TRANSPORT)
                    .addAction(android.R.drawable.ic_media_pause, "Pause", pause).build();
            startForeground(ID, notification);
            if (cpu == null) {
                cpu = getSystemService(PowerManager.class).newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK, "Slashview:ReadAloud");
                cpu.setReferenceCounted(false);
            }
            cpu.acquire(3 * 60 * 60 * 1000L);
        } catch (RuntimeException unavailable) {
            ReadAloud.pausePersonal();
            stopSelf(startId);
        }
        return START_NOT_STICKY;
    }
    @Override public void onDestroy() {
        if (cpu != null && cpu.isHeld()) cpu.release();
        super.onDestroy();
    }
}
