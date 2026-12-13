package com.slashpromo.app;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

public final class SlashviewApplication extends Application implements Application.ActivityLifecycleCallbacks {
    StudySharing sharing;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private int started;
    private boolean fetching;
    private long nextSessionCheck;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (started == 0) return;
            sharing.minute();
            DictionaryRequests.flush(SlashviewApplication.this);
            if (!fetching) {
                fetching = true;
                long revision = ScreenshotPolicy.revision();
                long now = android.os.SystemClock.elapsedRealtime();
                boolean checkSession = now >= nextSessionCheck;
                worker.execute(() -> {
                    AccountClient client = new AccountClient(SlashviewApplication.this);
                    if (checkSession) {
                        try {
                            String token = client.session();
                            if (!token.isEmpty()) {
                                AccountClient.Result session = client.request("/v1/me", null, token);
                                sharing.verified(token, session);
                                if (session.status < 500 && session.status != 429) {
                                    main.post(() -> nextSessionCheck = now + 6 * 60 * 60 * 1000L);
                                }
                            }
                        } catch (Exception ignored) { /* Retry on the next online check. */ }
                    }
                    try {
                        AccountClient.Result result = client.request("/v1/screenshot-policy", null, "");
                        if (result.ok() && result.body.opt("allowScreenshots") instanceof Boolean)
                            ScreenshotPolicy.saveIfCurrent(SlashviewApplication.this,
                                    result.body.getBoolean("allowScreenshots"), revision);
                    } catch (Exception ignored) { /* Preserve the last verified setting offline. */ }
                    finally { main.post(() -> fetching = false); }
                });
            }
            main.postDelayed(this, 60000);
        }
    };
    @Override public void onCreate() {
        super.onCreate();
        sharing = new StudySharing(this);
        registerActivityLifecycleCallbacks(this);
    }
    @Override public void onActivityCreated(Activity a, Bundle b) {
        AppLock.restore(a, b);
        ScreenshotPolicy.apply(this, a.getWindow());
    }
    @Override public void onActivityStarted(Activity a) {
        ScreenshotPolicy.apply(this, a.getWindow());
        if (started++ == 0) { main.removeCallbacks(refresh); main.post(refresh); }
    }
    @Override public void onActivityResumed(Activity a) {
        ScreenshotPolicy.apply(this, a.getWindow());
        sharing.resumed(a);
    }
    @Override public void onActivityStopped(Activity a) {
        if (--started == 0) {
            main.removeCallbacks(refresh);
            if (!a.isChangingConfigurations()) sharing.background();
        }
    }
    @Override public void onActivityPaused(Activity a) { sharing.paused(a); }
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
    @Override public void onActivityDestroyed(Activity a) {}
}
