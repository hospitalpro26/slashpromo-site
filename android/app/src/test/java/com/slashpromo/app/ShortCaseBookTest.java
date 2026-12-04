package com.slashpromo.app;

import android.app.Application;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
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
    @Test public void ownerCanPageWithRealAccountIdAndEscapedSearch() {
        String id = "0123456789abcdef0123456789abcdef";
        assertTrue(ShortCaseService.isJsonPath(ShortCaseService.listPath(false, "a+b@example.pk", id)));
        assertTrue(ShortCaseService.isJsonPath(ShortCaseService.listPath(true, "", id)));
        assertTrue(ShortCaseService.isJsonPath(ShortCaseService.listPath(false, "", id)));
        assertFalse(ShortCaseService.isJsonPath(ShortCaseService.OWNER + "?after=bad"));
        assertFalse(ShortCaseService.isJsonPath(ShortCaseService.OWNER + "/issue/other"));
        assertTrue(ShortCaseBookActivity.localPage(Uri.parse(ShortCaseBookActivity.PAGE + "#case-15")));
        assertFalse(ShortCaseBookActivity.localPage(Uri.parse(ShortCaseBookActivity.PAGE + "?redirect=outside")));
        assertFalse(ShortCaseBookActivity.localPage(Uri.parse("https://example.org/#case-15")));
    }

    @Test public void memberApprovalIsCheckedAgainAfterLeavingScreen() throws Exception {
        Transport.status = "pending";
        ActivityController<ShortCaseBookActivity> controller = Robolectric.buildActivity(ShortCaseBookActivity.class);
        ShortCaseBookActivity member = controller.create().start().resume().get();
        try {
            finishRequest(member);
            assertTrue(contains(member.root, "Awaiting owner approval"));
            assertFalse(contains(member.root, "Cardiovascular System"));
            controller.pause().stop();
            assertEquals(0, member.root.getChildCount());
            Transport.status = "approved";
            controller.restart().start().resume();
            finishRequest(member);
            assertTrue(contains(member.root, "Cardiovascular System"));
            assertFalse(contains(member.root, "Request access"));
            controller.pause().stop();
            Transport.status = "revoked";
            controller.restart().start().resume();
            finishRequest(member);
            assertFalse(contains(member.root, "Cardiovascular System"));
            assertTrue(contains(member.root, "Request access"));
        } finally { controller.pause().stop().destroy(); }
    }

    private static void finishRequest(ShortCaseScreen screen) throws Exception {
        screen.worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static boolean contains(View view, String label) {
        if (view instanceof TextView && ((TextView) view).getText().toString().equals(label)) return true;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) if (contains(group.getChildAt(i), label)) return true;
        }
        return false;
    }

    @Implements(value = AccountClient.class, isInAndroidSdk = false)
    public static class Transport {
        static volatile String status;

        @Implementation protected String session() { return "a".repeat(64); }

        @Implementation protected AccountClient.Result request(String path, JSONObject payload, String token) throws Exception {
            assertEquals(ShortCaseService.ACCESS, path);
            return new AccountClient.Result(200, new JSONObject().put("status", status));
        }
    }
}
