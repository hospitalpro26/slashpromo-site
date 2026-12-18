package com.slashpromo.app;

import android.app.Application;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.TextView;
import android.widget.EditText;
import android.widget.ListView;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class,
        instrumentedPackages = {"com.slashpromo.app"}, shadows = {ShortCaseBookTest.Transport.class,BookOfflineAccessTest.DeviceKey.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class ShortCaseBookTest {
    @org.junit.Before public void approveExamPreparation() throws Exception {
        BookOfflineAccessTest.DeviceKey.fail=false;
        ExamAccessTestSupport.grant(org.robolectric.RuntimeEnvironment.getApplication(),Transport.ACCOUNT,"a".repeat(64));
    }
    @Test public void offlineGrantExpiresAtThirtyDaysAndRejectsClockRollback() {
        long start = 1_800_000_000_000L;
        assertTrue(ShortCaseOffline.validTime(start, start + 100, 10, 110, true));
        assertTrue(ShortCaseOffline.validTime(start, start + 100, 10, 1, false));
        assertFalse(ShortCaseOffline.validTime(start, start - 1, 10, 110, false));
        assertFalse(ShortCaseOffline.validTime(start, start + ShortCaseOffline.VALIDITY, 10, 11, false));
        assertFalse(ShortCaseOffline.validTime(start, start + 10, 10, 10 + ShortCaseOffline.VALIDITY, true));
    }

    @Test public void ownerCanPageWithRealAccountIdAndEscapedSearch() {
        String id = "0123456789abcdef0123456789abcdef";
        assertTrue(ShortCaseService.isJsonPath(ShortCaseService.listPath(false, "a+b@example.pk", id)));
        assertTrue(ShortCaseService.isJsonPath(ShortCaseService.listPath(true, "", id)));
        assertTrue(ShortCaseService.isJsonPath(ShortCaseService.listPath(false, "", id)));
        assertFalse(ShortCaseService.isJsonPath(ShortCaseService.OWNER + "?after=bad"));
        assertFalse(ShortCaseService.isJsonPath(ShortCaseService.OWNER + "/issue/other"));
        for (ShortCaseChapter chapter : ShortCaseChapter.values()) {
            assertTrue(chapter.contains(Uri.parse(chapter.page + "#topic-15")));
            assertFalse(chapter.contains(Uri.parse(chapter.page + "?redirect=outside")));
            assertFalse(chapter.contains(Uri.parse("https://example.org/#topic-15")));
        }
        assertFalse(ShortCaseChapter.RESPIRATORY.contains(Uri.parse(ShortCaseChapter.CARDIOVASCULAR.page)));
    }

    @Test public void memberApprovalIsCheckedAgainAfterLeavingScreen() throws Exception {
        Transport.status = "pending";
        ActivityController<ShortCaseBookActivity> controller = Robolectric.buildActivity(ShortCaseBookActivity.class);
        ShortCaseBookActivity member = controller.create().start().resume().get();
        try {
            finishRequest(member);
            assertTrue(contains(member.root, "Unlock Exam Preparation"));
            assertFalse(contains(member.root, "Personal book code"));
            assertFalse(contains(member.root, "Browse system-wise short cases"));
            assertFalse(contains(member.root, "Search the whole book"));
            for (ShortCaseChapter chapter : ShortCaseChapter.values()) {
                assertFalse(contains(member.root, chapter.title));
            }
            controller.pause().stop();
            assertEquals(0, member.root.getChildCount());
            Transport.status = "approved";
            ExamAccessTestSupport.grant(member,Transport.ACCOUNT,"a".repeat(64));
            controller.restart().start().resume();
            finishRequest(member);
            assertTrue(contains(member.root, "Clinical chapters"));
            assertTrue(contains(member.root, "Interpretations"));
            assertTrue(contains(member.root, "System collections"));
            assertTrue(contains(member.root, "12 chapters"));
            assertTrue(contains(member.root, "6 chapters"));
            assertTrue(contains(member.root, "36 collections"));
            assertFalse(contains(member.root, "Read online"));
            tap(member.root, "System collections");
            assertTrue(contains(member.root, "Hepatobiliary"));
            assertFalse(contains(member.root, "Congenital heart disease"));
            tap(member.root, "11–20");
            assertTrue(contains(member.root, "Congenital heart disease"));
            assertFalse(contains(member.root, "Hepatobiliary"));
            EditText filter = findView(member.root, EditText.class);
            filter.setText("pleural");
            assertTrue(contains(member.root, "Pleural disease"));
            tap(member.root, "Pleural disease");
            finishRequest(member);
            assertTrue(contains(member.body, "Pleural disease"));
            member.navigateUp();
            assertEquals("pleural", findView(member.root, EditText.class).getText().toString());
            findView(member.root, EditText.class).setText("");
            assertTrue(contains(member.root, "Congenital heart disease"));
            tap(member.root, "Congenital heart disease");
            finishRequest(member);
            assertTrue(contains(member.body, "Congenital heart disease"));
            member.navigateUp();
            member.navigateUp();
            assertFalse(contains(member.root, "Request access"));
            controller.pause().stop();
            Transport.status = "revoked";
            controller.restart().start().resume();
            finishRequest(member);
            assertFalse(contains(member.root, "Cardiovascular System"));
            assertTrue(contains(member.root, "Unlock Exam Preparation"));
            assertFalse(contains(member.root, "Request access"));
            assertFalse(contains(member.root, "Respiratory System"));
            assertFalse(contains(member.root, "Browse system-wise short cases"));
            assertFalse(contains(member.root, "Search the whole book"));
        } finally { controller.pause().stop().destroy(); }
    }

    @Test public void finalRangePreservesNumberingAndSearchSpansAllCollections() throws Exception {
        Transport.status = "approved";
        ActivityController<ShortCaseBookActivity> controller = Robolectric.buildActivity(ShortCaseBookActivity.class);
        ShortCaseBookActivity member = controller.create().start().resume().get();
        try {
            finishRequest(member);
            tap(member.root, "System collections");
            tap(member.root, "21–30");
            assertTrue(contains(member.root, ShortCaseChapter.EXAMINATION_FOUNDATIONS.title));
            assertTrue(contains(member.root, ShortCaseChapter.GENETIC_ENDOCRINE.title));
            tap(member.root, "31–36");
            assertTrue(label(member.root, "31–36").isSelected());
            assertTrue(contains(member.root, ShortCaseChapter.SKIN_INFECTIONS.title));
            assertTrue(contains(member.root, ShortCaseChapter.BEDSIDE_INSTRUMENTS.title));
            assertTrue(contains(member.root, "36"));
            assertFalse(contains(member.root, "31–40"));
            assertFalse(contains(member.root, ShortCaseChapter.GENETIC_ENDOCRINE.title));
            EditText filter = findView(member.root, EditText.class);
            filter.setText("GENETIC   reproductive");
            tap(member.root, ShortCaseChapter.GENETIC_ENDOCRINE.title);
            finishRequest(member);
            member.navigateUp();
            assertEquals("GENETIC   reproductive", findView(member.root, EditText.class).getText().toString());
            findView(member.root, EditText.class).setText("");
            assertTrue(label(member.root, "31–36").isSelected());
            tap(member.root, ShortCaseChapter.BEDSIDE_INSTRUMENTS.title);
            finishRequest(member);
            assertTrue(contains(member.body, ShortCaseChapter.BEDSIDE_INSTRUMENTS.title));
        } finally { controller.pause().stop().destroy(); }
    }

    @Test public void examRevocationCannotRestoreReaderContentThroughBackNavigation() throws Exception {
        Transport.status="approved";
        ActivityController<ShortCaseBookActivity> controller=Robolectric.buildActivity(ShortCaseBookActivity.class).create().start().resume();
        ShortCaseBookActivity member=controller.get();
        try {
            finishRequest(member);tap(member.root,"System collections");tap(member.root,"Pleural disease");finishRequest(member);
            ListView topics=findView(member.root,ListView.class);assertNotNull(topics);
            int row=topics.getHeaderViewsCount();topics.performItemClick(null,row,row);finishRequest(member);
            assertNotNull(findView(member.root,WebView.class));
            ExamAccessTestSupport.revoke(member);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(5,TimeUnit.SECONDS);
            assertTrue(contains(member.root,"Unlock Exam Preparation"));assertNull(findView(member.root,WebView.class));
            member.onBackPressed();Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertNull(findView(member.root,WebView.class));assertFalse(contains(member.root,"Clinical chapters"));
            assertFalse(contains(member.root,"System collections"));
        } finally { controller.pause().stop().destroy(); }
    }

    @Test public void savedPositionIsScopedToTheApprovedAccountAndSystem() throws Exception {
        Transport.status = "approved";
        ActivityController<ShortCaseBookActivity> controller = Robolectric.buildActivity(ShortCaseBookActivity.class);
        ShortCaseBookActivity member = controller.create().get();
        SharedPreferences prefs = member.getSharedPreferences("short_case_reading_places", 0);
        ShortCaseBookActivity.ReadingPlace saved = new ShortCaseBookActivity.ReadingPlace(
                ShortCaseChapter.RESPIRATORY, "topic-3", 420);
        saved.save(prefs, Transport.ACCOUNT);
        new ShortCaseBookActivity.ReadingPlace(ShortCaseChapter.RESPIRATORY, "contents", 0).save(prefs, Transport.ACCOUNT);
        assertNull(ShortCaseBookActivity.ReadingPlace.load(prefs, "different-account"));
        assertEquals(420, ShortCaseBookActivity.ReadingPlace.load(prefs, Transport.ACCOUNT).offset);
        controller.start().resume();
        try {
            finishRequest(member);
            assertTrue(contains(member.root, "Continue reading"));
            tap(member.root, "Continue reading");
            WebView reader = (WebView) member.root.getChildAt(member.root.getChildCount() - 1);
            assertEquals(ShortCaseChapter.RESPIRATORY.page + "#topic-3", Shadows.shadowOf(reader).getLastLoadedUrl());
            member.navigateUp();
            finishRequest(member);
            tap(member.root, "Downloads");
            assertTrue(contains(member.root, "Available to download"));
            assertTrue(contains(member.root, "Cardiovascular System"));
            member.navigateUp();
            tap(member.root, "Clinical chapters");
            assertTrue(contains(member.root, "Cardiovascular System"));
            assertFalse(contains(member.root, "Hepatobiliary"));
        } finally { controller.pause().stop().destroy(); }
    }

    @Test public void wholeBookAndReaderSearchOpenExactScopedTopic() throws Exception {
        Transport.status = "approved";
        ActivityController<ShortCaseBookActivity> controller = Robolectric.buildActivity(ShortCaseBookActivity.class);
        ShortCaseBookActivity member = controller.create().start().resume().get();
        try {
            finishRequest(member);
            tap(member.root, "Search the whole book");
            finishRequest(member);
            EditText query = findView(member.body, EditText.class);
            ListView list = findView(member.root, ListView.class);
            assertEquals(2, list.getCount() - list.getHeaderViewsCount());
            query.setText("effusion pleural");
            assertEquals(1, list.getCount() - list.getHeaderViewsCount());
            member.busy = true;
            int row = list.getHeaderViewsCount();
            list.performItemClick(null, row, row);
            member.busy = false;
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(101, TimeUnit.MILLISECONDS);
            WebView reader = (WebView) member.root.getChildAt(member.root.getChildCount() - 1);
            assertEquals(ShortCaseChapter.PLEURAL.page + "#respiratory-topic-3", Shadows.shadowOf(reader).getLastLoadedUrl());
            label(member.root, "Search").performClick();
            finishRequest(member);
            list = findView(member.dialog.getWindow().getDecorView(), ListView.class);
            assertEquals(1, list.getAdapter().getCount());
            assertSame(ShortCaseChapter.PLEURAL, ((ShortCaseTopics.Topic) list.getAdapter().getItem(0)).chapter);
            member.dialog.dismiss();
            member.navigateUp();
            finishRequest(member);
            finishRequest(member);
            assertEquals("effusion pleural", findView(member.body, EditText.class).getText().toString());
            list = findView(member.root, ListView.class);
            assertEquals(1, list.getCount() - list.getHeaderViewsCount());
        } finally { controller.pause().stop().destroy(); }
    }

    private static void tap(View root, String title) {
        View control = label(root, title);
        assertNotNull("Missing " + title, control);
        while (!control.isClickable() && control.getParent() instanceof View) control = (View) control.getParent();
        assertTrue("No action for " + title, control.performClick());
    }

    private static <T extends View> T findView(View root, Class<T> type) {
        if (type.isInstance(root)) return type.cast(root);
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                T child = findView(group.getChildAt(i), type);
                if (child != null) return child;
            }
        }
        return null;
    }

    private static void finishRequest(ShortCaseScreen screen) throws Exception {
        screen.worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static boolean contains(View view, String label) {
        return label(view, label) != null;
    }

    private static TextView label(View view, String label) {
        if (view instanceof TextView && ((TextView) view).getText().toString().equals(label)) return (TextView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView match = label(group.getChildAt(i), label);
                if (match != null) return match;
            }
        }
        return null;
    }

    @Implements(value = AccountClient.class, isInAndroidSdk = false)
    public static class Transport {
        static final String ACCOUNT = "0123456789abcdef0123456789abcdef";
        static volatile String status;

        @Implementation protected String session() { return "a".repeat(64); }

        @Implementation protected AccountClient.Result request(String path, JSONObject payload, String token) throws Exception {
            if (BookEdition.EXAM.access.equals(path)) return new AccountClient.Result(200, ExamAccessTestSupport.approval(ACCOUNT));
            if (ShortCaseService.TOPICS.equals(path)) {
                if (!"approved".equals(status)) return new AccountClient.Result(403, new JSONObject());
                return new AccountClient.Result(200, new JSONObject("{\"chapters\":[{\"id\":\"system-pleural\",\"topics\":["
                        + "{\"anchor\":\"respiratory-topic-3\",\"title\":\"Pleural effusion\"}]},"
                        + "{\"id\":\"abdomen\",\"topics\":[{\"anchor\":\"topic-4\",\"title\":\"Another case\"}]}]}"));
            }
            assertEquals(ShortCaseService.ACCESS, path);
            return new AccountClient.Result(200, ExamAccessTestSupport.approval(ACCOUNT).put("status", status).put("revision", 3));
        }
    }
}
