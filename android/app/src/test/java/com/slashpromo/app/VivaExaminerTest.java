package com.slashpromo.app;

import android.app.Application;
import android.content.Context;
import android.view.View;
import android.webkit.WebSettings;
import android.webkit.WebView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, application=Application.class, instrumentedPackages={"com.slashpromo.app"},
        shadows={HomeDashboardTest.DeviceLock.class, BookOfflineAccessTest.Transport.class,
                BookOfflineAccessTest.DeviceKey.class, BookOfflineAccessTest.Connection.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class VivaExaminerTest {
    private Context context;
    private ActivityController<VivaExaminerActivity> controller;

    @Before public void setup() throws Exception {
        context = RuntimeEnvironment.getApplication();
        BookOfflineAccessTest.Transport.session = BookOfflineAccessTest.SESSION;
        BookOfflineAccessTest.DeviceKey.fail = false;
        BookOfflineAccessTest.Connection.connected = BookOfflineAccessTest.Connection.validated = false;
        ExamAccessTestSupport.revoke(context);
        AppLock.get(context).confirmed(null);
    }

    @After public void close() {
        if (controller != null) controller.pause().stop().destroy();
        BookOfflineAccessTest.Transport.session = BookOfflineAccessTest.SESSION;
        ExamAccessTestSupport.revoke(context);
    }

    private View last() {
        var root = controller.get().root;
        return root.getChildAt(root.getChildCount() - 1);
    }

    @Test public void directLaunchRejectsMissingAndBlockedExamTickets() throws Exception {
        controller = Robolectric.buildActivity(VivaExaminerActivity.class).create().start().resume();
        assertFalse(last() instanceof WebView);
        controller.pause().stop();
        ExamAccessTestSupport.restrict(context, "clinical-cases");
        controller.restart().start().resume();
        assertFalse(last() instanceof WebView);
        assertTrue(ExamPolicy.allowed(context, "long-cases"));
    }

    @Test public void localPageHiddenDuringDictationAndDiscardedOnRestriction() throws Exception {
        ExamAccessTestSupport.grant(context);
        controller = Robolectric.buildActivity(VivaExaminerActivity.class).create().start().resume();
        // Never fetch cases in CI. Use a blank document to exercise the protected WebView lifecycle.
        var open = VivaExaminerActivity.class.getDeclaredMethod("open", String.class);
        open.setAccessible(true);
        open.invoke(controller.get(), "<html><head></head><body></body></html>");
        WebView page = (WebView) last();
        assertEquals(View.VISIBLE, page.getVisibility());
        WebSettings settings = page.getSettings();
        assertFalse(settings.getAllowFileAccess());
        assertFalse(settings.getAllowContentAccess());
        assertFalse(settings.getDomStorageEnabled());
        assertFalse(page.isSaveEnabled());
        controller.pause().stop();
        assertEquals(View.INVISIBLE, page.getVisibility());
        controller.restart().start().resume();
        assertSame(page, last());
        assertEquals(View.VISIBLE, page.getVisibility());
        controller.pause().stop();
        ExamAccessTestSupport.restrict(context, "clinical-cases");
        controller.restart().start().resume();
        assertNull(page.getParent());
        assertFalse(last() instanceof WebView);
    }

    @Test public void shellRequiresVerifiedDataAndEscapesScriptBoundaries() throws Exception {
        String shell;
        try (var input = context.getResources().openRawResource(R.raw.viva_examiner)) {
            shell = new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        assertTrue(shell.contains("const vivaBank=" + VivaCases.SLOT + ";"));
        String injected = VivaCases.inject(shell, "[\"</script>\"]");
        assertFalse(injected.contains(VivaCases.SLOT));
        assertTrue(injected.contains("\\u003c/script>"));
        assertThrows(java.io.IOException.class, () -> VivaCases.verify(new byte[VivaCases.SIZE]));
        assertThrows(java.io.IOException.class, () -> VivaCases.inject(shell + VivaCases.SLOT, "[]"));
    }

    @Test public void encryptedBankRequiresSameSessionAndClinicalPermission() throws Exception {
        ExamAccessTestSupport.grant(context);
        var ticket = new OxfordClinicalOffline(context, new AccountClient(context), BookEdition.EXAM);
        String account = BookOfflineAccessTest.ACCOUNT, token = BookOfflineAccessTest.SESSION;
        byte[] fixture = new byte[]{11, 22, 33};
        byte[] sealed = ticket.protectViva(fixture, account, token, true);
        assertArrayEquals(fixture, ticket.protectViva(sealed, account, token, false));
        assertThrows(SecurityException.class, () -> ticket.protectViva(sealed, account, "wrong", false));
        ExamAccessTestSupport.restrict(context, "clinical-cases");
        assertThrows(SecurityException.class, () -> ticket.protectViva(sealed, account, token, false));
    }

    private static final String ROW = "{\"id\":\"example-1\",\"at\":1700000000000,\"asked\":4095,"
            + "\"hits\":1024,\"first\":0,\"secs\":86400}";

    @Test public void historyIsStrictAndCannotAcceptAnswers() throws Exception {
        String valid = "[" + String.join(",", java.util.Collections.nCopies(200, ROW)) + "]";
        assertEquals(200, new org.json.JSONArray(VivaHistory.validate(valid)).length());
        for (String invalid : new String[]{
                valid.replaceFirst("example-1", "two words"),
                "[" + ROW + "," + valid.substring(1),
                "[" + ROW.replace("4095", "4096") + "]",
                "[" + ROW.replace("86400", "86401") + "]",
                "[" + ROW.replace("1024", "\"1024\"") + "]",
                "[" + ROW.replace("1024", "-1") + "]",
                "[" + ROW.replace("4095", "0") + "]",
                "[" + ROW.replace("}", ",\"answer\":\"text\"}") + "]",
                "[" + ROW.replace("}", ",\"at\":1}") + "]",
                "[{}]", "[] trailing", "[[]]"})
            assertThrows(Exception.class, () -> VivaHistory.validate(invalid));
    }

    @Test public void protectedHistoryChecksPermissionSessionAndForeground() throws Exception {
        ExamAccessTestSupport.grant(context);
        var client = new AccountClient(context);
        var live = new java.util.concurrent.atomic.AtomicBoolean(true);
        String account = BookOfflineAccessTest.ACCOUNT, token = BookOfflineAccessTest.SESSION;
        var history = new VivaHistory(context, client, account, token, live::get);
        assertTrue(history.write("[" + ROW + "]"));
        assertFalse(history.write("[{}]"));
        assertEquals("example-1", new org.json.JSONArray(history.read()).getJSONObject(0).getString("id"));
        live.set(false);
        assertEquals("[]", history.read());
        assertFalse(history.write("[]"));
        live.set(true);
        ExamAccessTestSupport.restrict(context, "clinical-cases");
        assertEquals("[]", history.read());
        assertFalse(history.write("[]"));
        ExamAccessTestSupport.revoke(context);
        String next = "e".repeat(64);
        BookOfflineAccessTest.Transport.session = next;
        ExamAccessTestSupport.grant(context, account, next);
        assertFalse(history.write("[]"));
        var reopened = new VivaHistory(context, client, account, next, live::get);
        assertEquals(1, new org.json.JSONArray(reopened.read()).length());
        assertTrue(reopened.write("[]"));
        assertEquals("[]", reopened.read());
    }

    @Test public void localModelCanOnlyReturnChecklistItemNumbers() {
        assertEquals("1 3", VivaAssessment.coverage(" 1 3 "));
        assertEquals("0", VivaAssessment.coverage("0"));
        for (String invalid : new String[]{null, "4", "2 3 1 2", "1: explanation", "0 2", "1; alert(1)"})
            assertEquals("", VivaAssessment.coverage(invalid));
    }
}
