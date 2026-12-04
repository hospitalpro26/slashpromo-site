package com.slashpromo.app;

import android.app.Application;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.TextView;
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
        instrumentedPackages = {"com.slashpromo.app"}, shadows = ShortCaseBookTest.Transport.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class ShortCaseBookTest {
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
            assertTrue(contains(member.root, "Awaiting owner approval"));
            assertFalse(contains(member.root, "Browse system-wise short cases"));
            for (ShortCaseChapter chapter : ShortCaseChapter.values()) {
                assertFalse(contains(member.root, chapter.title));
            }
            controller.pause().stop();
            assertEquals(0, member.root.getChildCount());
            Transport.status = "approved";
            controller.restart().start().resume();
            finishRequest(member);
            for (ShortCaseChapter chapter : ShortCaseChapter.values()) {
                assertTrue(contains(member.root, chapter.title));
            }
            for (ShortCaseChapter.Section section : ShortCaseChapter.Section.values()) {
                assertTrue(contains(member.root, section.title));
            }
            TextView browse = label(member.body, "Browse system-wise short cases");
            assertNotNull(browse);
            TextView firstSection = label(member.body, ShortCaseChapter.Section.SHORT_CASES.title);
            TextView systemSection = label(member.body, ShortCaseChapter.Section.SYSTEM_WISE.title);
            assertTrue(member.body.indexOfChild((View) browse.getParent()) < member.body.indexOfChild(firstSection));
            browse.performClick();
            assertTrue(systemSection.hasFocus());
            int firstSystem = member.body.indexOfChild(systemSection) + 1;
            ShortCaseChapter[] systems = {ShortCaseChapter.HEPATOBILIARY, ShortCaseChapter.GASTROINTESTINAL,
                    ShortCaseChapter.PERIPHERAL_VASCULAR, ShortCaseChapter.LYMPHATIC, ShortCaseChapter.NEUROMUSCULAR};
            for (int i = 0; i < systems.length; i++) {
                assertEquals(ShortCaseChapter.Section.SYSTEM_WISE, systems[i].section);
                View card = member.body.getChildAt(firstSystem + i);
                assertTrue(contains(card, systems[i].title));
                assertTrue(contains(card, "Read online"));
            }
            assertFalse(contains(member.root, "Request access"));
            controller.pause().stop();
            Transport.status = "revoked";
            controller.restart().start().resume();
            finishRequest(member);
            assertFalse(contains(member.root, "Cardiovascular System"));
            assertTrue(contains(member.root, "Request access"));
            assertFalse(contains(member.root, "Respiratory System"));
            assertFalse(contains(member.root, "Browse system-wise short cases"));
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
            TextView resume = label(member.root, "Continue reading · Respiratory System");
            assertNotNull(resume);
            resume.performClick();
            WebView reader = (WebView) member.root.getChildAt(member.root.getChildCount() - 1);
            assertEquals(ShortCaseChapter.RESPIRATORY.page + "#topic-3", Shadows.shadowOf(reader).getLastLoadedUrl());
            member.navigateUp();
            finishRequest(member);
            ViewGroup cardiovascular = (ViewGroup) label(member.root, "Cardiovascular System").getParent();
            label(cardiovascular, "Read online").performClick();
            reader = (WebView) member.root.getChildAt(member.root.getChildCount() - 1);
            assertEquals(ShortCaseChapter.CARDIOVASCULAR.page, Shadows.shadowOf(reader).getLastLoadedUrl());
            member.navigateUp();
            finishRequest(member);
            ViewGroup systemCard = (ViewGroup) label(member.root, ShortCaseChapter.HEPATOBILIARY.title).getParent();
            label(systemCard, "Read online").performClick();
            reader = (WebView) member.root.getChildAt(member.root.getChildCount() - 1);
            assertEquals(ShortCaseChapter.HEPATOBILIARY.page, Shadows.shadowOf(reader).getLastLoadedUrl());
        } finally { controller.pause().stop().destroy(); }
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
            assertEquals(ShortCaseService.ACCESS, path);
            return new AccountClient.Result(200, new JSONObject().put("status", status).put("accountId", ACCOUNT).put("revision", 3));
        }
    }
}
