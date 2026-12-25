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
    private final Runnable denied, policyChanged, verified, unavailable;
    private final java.util.function.Consumer<Boolean> connectionChanged;
    private int policyRevision = -1;
    private String session = "";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean running, checking, wasConnected;
    private long generation, checkedAt;

    ExamAccessMonitor(Activity activity, Runnable denied) {
        this(activity, denied, denied);
    }

    ExamAccessMonitor(Activity activity, Runnable denied, Runnable policyChanged) {
        this(activity,denied,policyChanged,()->{},()->{},online->{});
    }

    ExamAccessMonitor(Activity activity, Runnable denied, Runnable policyChanged,
                      Runnable verified, Runnable unavailable,
                      java.util.function.Consumer<Boolean> connectionChanged) {
        this.activity=activity;this.denied=denied;this.policyChanged=policyChanged;
        this.verified=verified;this.unavailable=unavailable;this.connectionChanged=connectionChanged;
    }

    void start() {
        if (running) return;
        running = true; checking = false; checkedAt = 0; wasConnected = false; generation++;
        session = new AccountClient(activity).session();
        if (policyRevision < 0) {
            ExamPolicy policy = ExamPolicy.current(activity);
            if (policy != null) policyRevision = policy.revision;
        }
        handler.post(tick);
    }

    void stop() {
        running = false; generation++; checking = false; session = "";
        handler.removeCallbacks(tick);
    }

    private boolean connected() {
        ConnectivityManager manager = (ConnectivityManager) activity.getSystemService(Activity.CONNECTIVITY_SERVICE);
        NetworkCapabilities network = manager == null ? null : manager.getNetworkCapabilities(manager.getActiveNetwork());
        return network != null && network.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && network.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    private void deny() { stop(); policyRevision = -1; denied.run(); }

    private boolean checkPolicy() {
        ExamPolicy policy = ExamPolicy.current(activity);
        if (policy == null || !session.equals(new AccountClient(activity).session())) {
            deny(); return false;
        }
        int previous = policyRevision;
        policyRevision = policy.revision;
        long version = generation;
        if (previous >= 0 && previous != policyRevision) policyChanged.run();
        return running && version == generation;
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running || activity.isFinishing() || activity.isDestroyed()) return;
            if (!checkPolicy()) return;
            boolean online = connected();
            if(online!=wasConnected)connectionChanged.accept(online);
            if(!running)return;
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
                    if (!ExamAccess.approved(activity)) deny();else unavailable.run();
                    return;
                }
                if (result.ok() && "approved".equals(result.body.optString("status"))) {
                    try {
                        new OxfordClinicalOffline(activity, client, BookEdition.EXAM).renewExam(result.body, token);
                    } catch (Exception invalid) {
                        if (token.equals(client.session())) ExamAccess.revoke(activity);
                        deny();
                        return;
                    }
                    if(checkPolicy())verified.run();
                    return;
                }
                if (result.status == 401) client.clearSession();
                ExamAccess.revoke(activity);
                deny();
            });
        }, "Slashview-exam-access").start();
    }
}
