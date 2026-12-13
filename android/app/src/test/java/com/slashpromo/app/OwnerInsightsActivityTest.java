package com.slashpromo.app;

import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.TextView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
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
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, manifest=Config.NONE, application=Application.class,
        qualifiers="w320dp-h760dp-port-xhdpi", instrumentedPackages={"com.slashpromo.app"},
        shadows=OwnerInsightsActivityTest.Transport.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class OwnerInsightsActivityTest {
    private static final String ID = "a".repeat(32);
    private ActivityController<OwnerInsightsActivity> controller;
    private OwnerInsightsActivity activity;
    private ExecutorService worker;

    @Before public void setup() {
        Transport.token = "b".repeat(64);
        Transport.mode = "study";
        Transport.status = 200;
        Transport.swap = Transport.empty = false;
    }

    private void launch() throws Exception {
        controller = Robolectric.buildActivity(OwnerInsightsActivity.class);
        activity = controller.create().start().resume().visible().get();
        worker = ReflectionHelpers.getField(activity, "worker");
        settle();
    }

    private void settle() throws Exception {
        worker.submit(() -> {}).get(10, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @After public void stop() throws Exception {
        if (controller != null) controller.pause().stop().destroy();
        if (worker != null) assertTrue(worker.awaitTermination(10, TimeUnit.SECONDS));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private View root() { return activity.findViewById(android.R.id.content); }
    private void click(String tag) throws Exception {
        View target = root().findViewWithTag(tag);
        assertNotNull(tag, target);
        assertTrue(target.performClick());
        settle();
    }
    private static String shown(View view) {
        if (view.getVisibility() != View.VISIBLE) return "";
        if (view instanceof TextView) return ((TextView)view).getText().toString();
        if (!(view instanceof ViewGroup)) return "";
        ViewGroup group = (ViewGroup)view;
        StringBuilder text = new StringBuilder();
        for (int i=0; i<group.getChildCount(); i++) text.append(shown(group.getChildAt(i))).append(" ");
        return text.toString();
    }

    @Test public void ownerCanFilterNavigateAndReturn() throws Exception {
        launch();
        assertTrue((activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0);
        assertTrue(shown(root()).contains("Cardiology"));
        click("period-30");
        assertEquals("/v1/owner/insights?days=30", Transport.path);
        click("daily-toggle");
        assertTrue(shown(root()).contains("2026-12-13"));
        click("insights-directory");
        ((EditText)root().findViewWithTag("insights-search")).setText("A & B");
        click("insights-submit");
        assertEquals("/v1/owner/insights/members?days=30&q=A+%26+B&after=", Transport.path);
        click("insights-next");
        assertTrue(Transport.path.endsWith("&after="+ID));
        click("insights-prev");
        assertTrue(Transport.path.endsWith("&after="));
        click("insights-person-0");
        assertEquals("/v1/owner/insights/member?days=30&id="+ID, Transport.path);
        assertTrue(shown(root()).contains("75% correct"));
        assertTrue(shown(root()).contains("13 Dec 2026"));
        activity.onBackPressed();
        settle();
        assertNotNull(root().findViewWithTag("insights-search"));
        activity.onBackPressed();
        settle();
        assertNotNull(root().findViewWithTag("insights-directory"));
    }

    @Test public void hidesDataForNonparticipantsAndBasicAccounts() throws Exception {
        launch();
        Transport.mode = "off";
        click("insights-directory");
        click("insights-person-0");
        assertTrue(shown(root()).contains("Activity is private"));
        assertFalse(shown(root()).contains("Last sync"));
        assertFalse(shown(root()).contains("Cardiology"));
        Transport.mode = "basic";
        click("period-1");
        assertTrue(shown(root()).contains("Last sync"));
        assertFalse(shown(root()).contains("MCQ attempts"));
        assertFalse(shown(root()).contains("Cardiology"));
    }

    @Test public void sessionChangeAndRejectionRemovePrivateContent() throws Exception {
        launch();
        click("insights-directory");
        assertTrue(shown(root()).contains("Example member"));
        Transport.swap = true;
        click("insights-person-0");
        assertTrue(shown(root()).contains("Owner access required"));
        assertFalse(shown(root()).contains("Example member"));
        Transport.swap = false;
        Transport.status = 403;
        click("insights-retry");
        assertNull(root().findViewWithTag("insights-directory"));
        assertTrue(shown(root()).contains("Owner access required"));
    }

    @Test public void noActivityDoesNotInventScores() throws Exception {
        Transport.empty = true;
        launch();
        assertTrue(shown(root()).contains("No sections shared"));
        assertFalse(shown(root()).contains("% correct"));
        click("insights-directory");
        assertTrue(shown(root()).contains("No matching members"));
    }

    @Implements(value=AccountClient.class, isInAndroidSdk=false)
    public static class Transport {
        static volatile String token, mode, path;
        static volatile int status;
        static volatile boolean swap, empty;
        @Implementation protected String session() { return token; }
        @Implementation protected AccountClient.Result request(String route, JSONObject body, String auth) throws Exception {
            path = route;
            if (body != null || !auth.equals(token) || !route.startsWith("/v1/owner/insights")) throw new AssertionError(route);
            if (swap) token = "c".repeat(64);
            int days = Integer.parseInt(route.split("days=")[1].split("&")[0]);
            JSONObject member = new JSONObject().put("id", ID).put("name", "Example member").put("mode", mode)
                    .put("lastSync", "2026-12-12T23:50:00.000Z").put("seconds", 600).put("attempts", 4).put("correct", 3);
            JSONObject section = new JSONObject().put("section", "mrcp-cardio").put("seconds", 240)
                    .put("members", 3).put("attempts", 4).put("correct", 3);
            JSONObject reply = new JSONObject().put("days", days).put("total", 125).put("member", member)
                    .put("daily", new JSONArray().put(new JSONObject().put("day","2026-12-13").put("active",1)))
                    .put("members", empty ? new JSONArray() : new JSONArray().put(member))
                    .put("sections", empty ? new JSONArray() : new JSONArray().put(section))
                    .put("next", empty || route.endsWith(ID) ? JSONObject.NULL : ID);
            return new AccountClient.Result(status, reply);
        }
    }
}
