package com.slashpromo.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Build;

public final class AutomaticUpdateService extends JobService {
    private static final int JOB = 8401;
    private static final int NOTIFICATION = 8402;
    private static final String CHANNEL = "app_updates";
    private Thread running;

    static boolean enabled(Context context) {
        return context.getSharedPreferences("automatic_app_updates", MODE_PRIVATE)
                .getBoolean("enabled", false);
    }

    static boolean configure(Context context, boolean enabled) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) return false;
        android.content.SharedPreferences preferences = context.getSharedPreferences("automatic_app_updates", MODE_PRIVATE);
        if (!preferences.edit().putBoolean("enabled", enabled).commit()) return false;
        if (!enabled) {
            scheduler.cancel(JOB);
            return true;
        }
        JobInfo job = new JobInfo.Builder(JOB, new ComponentName(context, AutomaticUpdateService.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                .setPersisted(true)
                .setPeriodic(6 * 60 * 60 * 1000L)
                .build();
        if (scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS) return true;
        preferences.edit().putBoolean("enabled", false).apply();
        return false;
    }

    static boolean onWifi(Context context) {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        if (manager == null) return false;
        NetworkCapabilities capabilities = manager.getNetworkCapabilities(manager.getActiveNetwork());
        return capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
    }

    @Override public boolean onStartJob(JobParameters params) {
        if (!enabled(this)) return false;
        running = new Thread(() -> {
            boolean retry = false;
            try {
                Context context = getApplicationContext();
                if (onWifi(context) && UpdateActivity.downloadAutomatically(context)) notifyReady();
            } catch (Exception error) {
                retry = enabled(this);
                android.util.Log.w("Slashview", "Automatic app update could not finish", error);
            }
            if (!Thread.currentThread().isInterrupted()) jobFinished(params, retry);
        }, "Slashview update");
        running.start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        if (running != null) running.interrupt();
        return enabled(this);
    }

    private void notifyReady() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return;
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL, "Slashview app updates", NotificationManager.IMPORTANCE_DEFAULT));
        }
        Intent open = AppLock.entry(new Intent(this, UpdateActivity.class));
        PendingIntent action = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder notification = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        manager.notify(NOTIFICATION, notification
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Slashview update ready to install")
                .setContentText("Tap to open App Updates and install the verified APK.")
                .setContentIntent(action).setAutoCancel(true).build());
    }
}
