package com.slashpromo.app;

import android.app.Activity;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/** Revalidates a displayed exam without discarding downloaded material. */
final class ExamAccessMonitor {
    private final Activity activity;
    private final Runnable denied;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean running, checking, wasConnected;
    private long generation, checkedAt;

    ExamAccessMonitor(Activity activity, Runnable denied) {
        this.activity = activity; this.denied = denied;
    }

    void start() {
        if (running) return;
        running = true; checking = false; checkedAt = 0; wasConnected = false; generation++;
        handler.post(tick);
    }

    void stop() {
        running = false; generation++; checking = false;
        handler.removeCallbacks(tick);
    }

    private boolean connected() {
        ConnectivityManager manager = (ConnectivityManager) activity.getSystemService(Activity.CONNECTIVITY_SERVICE);
        NetworkCapabilities network = manager == null ? null : manager.getNetworkCapabilities(manager.getActiveNetwork());
        return network != null && network.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && network.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    private void deny() { stop(); denied.run(); }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running || activity.isFinishing() || activity.isDestroyed()) return;
            if (!ExamAccess.approved(activity)) { deny(); return; }
            boolean online = connected();
            long now = SystemClock.elapsedRealtime();
            if (online && !checking && (!wasConnected || checkedAt == 0 || now - checkedAt >= 60_000)) verify();
            wasConnected = online;
            handler.postDelayed(this, 5_000);
        }
    };

    private void verify() {
        checking = true; checkedAt = SystemClock.elapsedRealtime();
        final long version = generation;
        final AccountClient client = new AccountClient(activity);
        final String token = client.session();
        new Thread(() -> {
            AccountClient.Result response = null;
            try { response = client.request(BookEdition.EXAM.access, null, token); }
            catch (Exception unavailable) { /* A valid offline ticket remains usable. */ }
            final AccountClient.Result result = response;
            handler.post(() -> {
                if (!running || version != generation || activity.isFinishing() || activity.isDestroyed()) return;
                checking = false;
                if (!token.equals(client.session())) { deny(); return; }
                if (result == null || result.status == 429 || result.status >= 500) {
                    if (!ExamAccess.approved(activity)) deny();
                    return;
                }
                if (result.ok() && "approved".equals(result.body.optString("status"))) {
                    OxfordClinicalOffline offline = new OxfordClinicalOffline(activity, client, BookEdition.EXAM);
                    try {
                        String account = offline.current(token);
                        if (account.equals(result.body.optString("accountId"))) {
                            offline.accept(account, result.body.getInt("revision"), token);
                            return;
                        }
                    } catch (Exception invalid) { }
                }
                if (result.status == 401) client.clearSession();
                ExamAccess.revoke(activity);
                deny();
            });
        }, "Slashview-exam-access").start();
    }
}
