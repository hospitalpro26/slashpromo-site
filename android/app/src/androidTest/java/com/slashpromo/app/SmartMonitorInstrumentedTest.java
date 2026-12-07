package com.slashpromo.app;

import android.content.Context;
import android.net.ConnectivityManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.TextView;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=29)
public class SmartMonitorInstrumentedTest {
    private static View find(View v, java.util.function.Predicate<View> predicate) {
        if (predicate.test(v)) return v;
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)v;
            for (int i=0; i<group.getChildCount(); i++) {
                View match = find(group.getChildAt(i), predicate);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static void awaitJs(ActivityScenario<SmartMonitorActivity> app, String expression) throws Exception {
        long end = SystemClock.elapsedRealtime() + 18000;
        while (SystemClock.elapsedRealtime() < end) {
            AtomicReference<String> result = new AtomicReference<>();
            CountDownLatch ready = new CountDownLatch(1);
            app.onActivity(activity -> {
                WebView view = (WebView)find(activity.getWindow().getDecorView(), v -> v instanceof WebView);
                if (view == null) ready.countDown();
                else {
                    assertTrue(view.getSettings().getBlockNetworkLoads());
                    assertFalse(view.getSettings().getAllowFileAccess());
                    view.evaluateJavascript(expression, value -> { result.set(value); ready.countDown(); });
                }
            });
            if (ready.await(2, TimeUnit.SECONDS) && "true".equals(result.get())) return;
            SystemClock.sleep(100);
        }
        fail("Dashboard condition did not complete: " + expression);
    }

    @Test public void memberNeedsOfflineGrantAndFreshConsentAfterLeaving() throws Exception {
        Context ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AccountClient client = new AccountClient(ctx);
        String token = "ad".repeat(32);
        int airplane = Settings.Global.getInt(ctx.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0);
        try {
            ShortCaseOfflineInstrumentedTest.shell("cmd connectivity airplane-mode enable");
            ShortCaseOfflineInstrumentedTest.awaitAirplaneNetworkShutdown((ConnectivityManager)ctx.getSystemService(Context.CONNECTIVITY_SERVICE));
            client.saveSession(token);
            OxfordClinicalOffline grant = OxfordClinicalOffline.smartMonitor(ctx, client);
            grant.revoke();
            try (ActivityScenario<SmartMonitorActivity> app = ActivityScenario.launch(SmartMonitorActivity.class)) {
                AtomicReference<View> lock = new AtomicReference<>();
                long end = SystemClock.elapsedRealtime() + 8000;
                while (lock.get() == null && SystemClock.elapsedRealtime() < end) {
                    app.onActivity(a -> lock.set(find(a.getWindow().getDecorView(), v -> v instanceof TextView &&
                        ((TextView)v).getText().toString().contains("Connect to verify"))));
                    SystemClock.sleep(100);
                }
                assertNotNull(lock.get());
                app.onActivity(a -> assertNull(find(a.getWindow().getDecorView(), v -> v instanceof WebView)));
            }
            grant.accept("b9".repeat(16), 1, token);
            try (ActivityScenario<SmartMonitorActivity> app = ActivityScenario.launch(SmartMonitorActivity.class)) {
                awaitJs(app, "document.readyState==='complete' && field('signal-lab').hidden && field('drop').disabled");
            }
            grant.accept("b9".repeat(16), 1, token, true);
            try (ActivityScenario<SmartMonitorActivity> app = ActivityScenario.launch(SmartMonitorActivity.class)) {
                awaitJs(app, "document.readyState==='complete' && field('start').disabled && !field('consent').checked");
                awaitJs(app, "(field('consent').click(), field('start').click(), session.phase==='running' && field('hr').textContent!=='—')");
                awaitJs(app, "!field('signal-lab').hidden && !field('drop').disabled");
                awaitJs(app, "(field('drop').click(), field('signal-state').textContent==='Signal lost' && field('hr').textContent==='—' && field('rr').textContent==='—' && field('presence').textContent==='Unknown')");
                awaitJs(app, "(field('restore').click(), field('signal-state').textContent==='Signal available' && session.history.some(f => f.signalLost))");
                awaitJs(app, "session.history.length >= 2");
                awaitJs(app, "(field('pause').click(), session.phase==='paused' && !field('replay').hidden)");
                awaitJs(app, "(field('previous').click(), selectedSecond===session.history[session.history.length-2].seconds && field('hrcursor').getAttribute('visibility')==='visible')");
                awaitJs(app, "(field('next').click(), field('next').disabled && field('start').textContent==='Resume demo')");
                awaitJs(app, "(field('start').click(), field('consent').click(), field('replay').hidden && selectedSecond===null && session.history.length===0)");
                awaitJs(app, "(field('consent').click(), field('start').click(), session.phase==='running')");
                app.moveToState(Lifecycle.State.CREATED);
                app.moveToState(Lifecycle.State.RESUMED);
                awaitJs(app, "document.readyState==='complete' && session.phase==='stopped' && !field('consent').checked && !session.history.length");
            }
        } finally {
            client.clearSession();
            if (airplane == 0) ShortCaseOfflineInstrumentedTest.shell("cmd connectivity airplane-mode disable");
        }
    }
}
