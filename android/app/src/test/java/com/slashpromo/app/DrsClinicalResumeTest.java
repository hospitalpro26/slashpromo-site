package com.slashpromo.app;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.webkit.WebView;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import static com.slashpromo.app.BookOfflineAccessTest.ACCOUNT;
import static com.slashpromo.app.BookOfflineAccessTest.SESSION;
import static org.junit.Assert.*;

/** Exercise the actual encrypted download, page shortcut and Activity stop/start path. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, application=Application.class, instrumentedPackages={"com.slashpromo.app"},
        shadows={HomeDashboardTest.DeviceLock.class, BookOfflineAccessTest.Transport.class,
                BookOfflineAccessTest.DeviceKey.class, BookOfflineAccessTest.Connection.class,
                DrsClinicalResumeTest.BookKey.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class DrsClinicalResumeTest {
    @Implements(value=LongCaseOffline.class, isInAndroidSdk=false)
    public static class BookKey {
        @Implementation protected SecretKey deviceKey() {
            return new SecretKeySpec(new byte[32], "AES");
        }
    }

    private Context context;
    private ActivityController<DrsClinicalActivity> controller;
    private DrsClinicalActivity activity;
    private WebView reader;

    @Before public void openDownloadedBook() throws Exception {
        context = RuntimeEnvironment.getApplication();
        BookOfflineAccessTest.Transport.session = SESSION;
        BookOfflineAccessTest.DeviceKey.fail = false;
        BookOfflineAccessTest.Connection.connected = BookOfflineAccessTest.Connection.validated = false;
        ExamAccessTestSupport.revoke(context);
        ExamAccessTestSupport.grant(context);
        String html = "<!doctype html><html><head><meta name=\"slashview-case\" "
                + "content=\"drs-respiratory-v1\"></head><body>Test page</body></html>";
        new LongCaseOffline(context, new AccountClient(context))
                .saveDrs(ACCOUNT, SESSION, html.getBytes(StandardCharsets.UTF_8));
        Intent intent = new Intent(context, DrsClinicalActivity.class).putExtra("phaseOnePage", 73);
        controller = Robolectric.buildActivity(DrsClinicalActivity.class, intent).create().start().resume();
        activity = controller.get();
        reader = awaitReader();
    }

    private WebView awaitReader() throws Exception {
        activity.worker.submit(() -> {}).get(10, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        View last = activity.root.getChildAt(activity.root.getChildCount() - 1);
        assertTrue(last instanceof WebView);
        return (WebView) last;
    }

    @After public void close() {
        if (controller != null) controller.pause().stop().destroy();
        BookOfflineAccessTest.Transport.session = SESSION;
        ExamAccessTestSupport.revoke(context);
    }

    @Test public void repeatedHomeAndReturnKeepsLiveDocumentUntilBack() {
        for (int i = 0; i < 3; i++) {
            controller.pause().stop();
            assertEquals(View.INVISIBLE, reader.getVisibility());
            controller.restart().start().resume();
            assertSame(activity.root, reader.getParent());
            assertEquals(View.VISIBLE, reader.getVisibility());
            activity.refresh();
            assertSame(activity.root, reader.getParent());
            assertEquals(View.VISIBLE, reader.getVisibility());
        }
        activity.onBackPressed();
        assertNull(reader.getParent());
        assertFalse(activity.busy);
    }

    @Test public void restrictionWhileStoppedDiscardsDocument() throws Exception {
        controller.pause().stop();
        ExamAccessTestSupport.restrict(context, "long-cases");
        controller.restart().start().resume();
        assertNull(reader.getParent());
        assertFalse(ExamPolicy.allowed(activity, "long-cases"));
    }

    @Test public void replacingSessionCannotReuseDocumentEvenForSameMember() throws Exception {
        controller.pause().stop();
        String replacement = "d".repeat(64);
        BookOfflineAccessTest.Transport.session = replacement;
        ExamAccessTestSupport.grant(context, ACCOUNT, replacement);
        controller.restart().start().resume();
        assertNull(reader.getParent());
        assertFalse(activity.busy);
    }

    @Test public void recreationReopensSavedCopyOnlyAfterFreshChecks() throws Exception {
        Bundle state = new Bundle();
        controller.pause().saveInstanceState(state).stop().destroy();
        assertEquals(DrsClinicalPack.origin(ACCOUNT), state.getString("drs.readerOrigin"));
        assertNull(reader.getParent());
        controller = Robolectric.buildActivity(DrsClinicalActivity.class).create(state).start().resume();
        activity = controller.get();
        assertNotSame(reader, awaitReader());
    }

    @Test public void shortcutTargetsExactNumericPageAndNeverReplaysOnResume() {
        assertNull(DrsClinicalActivity.navigation(12, false));
        assertNull(DrsClinicalActivity.navigation(100000, false));
        String script = DrsClinicalActivity.navigation(73, false);
        assertTrue(script.contains("button[data-read=\"73\"]"));
        assertTrue(script.contains("if(b)b.click()"));
        assertTrue(DrsClinicalActivity.navigation(0, true).contains("dl-resume"));
    }
}
