package com.slashpromo.app;

import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Looper;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.json.JSONArray;
import org.json.JSONObject;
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
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

/** Actual native owner UI with synthetic transport only; never connects to the account service. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class,
    qualifiers = "w411dp-h891dp-port-xxhdpi", instrumentedPackages = {"com.slashpromo.app"},
    shadows = OwnerCentreActivityTest.OwnerTransport.class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class OwnerCentreActivityTest {
    private static final String SESSION = "b".repeat(64);
    private static final String PENDING = "11111111-1111-4111-8111-111111111111";
    private static final String APPROVED = "22222222-2222-4222-8222-222222222222";
    private ActivityController<OwnerCentreActivity> controller;
    private OwnerCentreActivity activity;
    private CountDownLatch queuedMutationRelease;

    @Before public void prepareSyntheticOwner() throws Exception {
        OwnerTransport.session = SESSION;
        OwnerTransport.summaryStatus = 200;
        OwnerTransport.policySaveStatus = 200;
        OwnerTransport.summaryLoads = 0;
        OwnerTransport.approvals = 0;
        OwnerTransport.resets = 0;
        OwnerTransport.policySaves = 0;
        OwnerTransport.lastMember = null;
        OwnerTransport.memberAllowed=false;OwnerTransport.only=false;OwnerTransport.query="";
        OwnerTransport.allow = true;
        OwnerTransport.summary = fixture();
        OwnerTransport.entered = new CountDownLatch(1);
        OwnerTransport.release = new CountDownLatch(0);
        OwnerTransport.policyEntered = new CountDownLatch(1);
        OwnerTransport.policyRelease = new CountDownLatch(0);
        RuntimeEnvironment.getApplication().getSharedPreferences("owner_controls", Context.MODE_PRIVATE)
            .edit().clear().commit();
        RuntimeEnvironment.getApplication().getSharedPreferences("slashview_screenshot_policy", Context.MODE_PRIVATE)
            .edit().clear().commit();
    }

    @After public void closeOwnerWorkspace() throws Exception {
        OwnerTransport.release.countDown();
        OwnerTransport.policyRelease.countDown();
        if (queuedMutationRelease != null) queuedMutationRelease.countDown();
        if (controller != null) {
            ExecutorService worker = ReflectionHelpers.getField(activity, "worker");
            controller.pause().stop().destroy();
            worker.shutdown();
            assertTrue("Owner requests did not finish", worker.awaitTermination(10, TimeUnit.SECONDS));
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
        RuntimeEnvironment.setFontScale(1f);
    }

    @Test public void ownerControlsSimulatedDemoAccess() throws Exception {
        OwnerTransport.monitorEnabled = false;
        launchAndLoad();
        click("owner-smart-monitor");
        await(() -> tagged("owner-smart-monitor-switch") != null && tagged("owner-smart-monitor-switch").isEnabled());
        android.widget.Switch toggle = (android.widget.Switch) tagged("owner-smart-monitor-switch");
        assertFalse(toggle.isChecked());
        toggle.performClick();
        await(() -> OwnerTransport.monitorEnabled && toggle.isEnabled());
        assertTrue(toggle.isChecked());
        toggle.performClick();
        await(() -> !OwnerTransport.monitorEnabled && toggle.isEnabled());
        assertFalse(toggle.isChecked());
    }

    @Test public void ownerCanSwitchManualRegistrationOnAndOff() throws Exception {
        OwnerTransport.manualRegistration = false;
        launchAndLoad();
        click("owner-registration");
        await(() -> tagged("owner-registration-switch") != null && tagged("owner-registration-switch").isEnabled());
        android.widget.Switch toggle = (android.widget.Switch) tagged("owner-registration-switch");
        assertFalse(toggle.isChecked());
        toggle.performClick();
        await(() -> OwnerTransport.manualRegistration && toggle.isEnabled());
        assertTrue(toggle.isChecked());
        toggle.performClick();
        await(() -> !OwnerTransport.manualRegistration && toggle.isEnabled());
        assertFalse(toggle.isChecked());
    }

    @Test public void verifiedOwnerGetsFocusedNavigationAndANameFilteredRecentList() throws Exception {
        launchAndLoad();
        for (String target : new String[]{"members", "messages", "notifications", "mlc", "settings", "dictionary-requests"})
            assertNotNull("Missing owner destination " + target, tagged("owner-" + target));
        assertNotNull(tagged("owner-exam-preparation"));
        for (String route : new String[]{"short-cases", "long-cases", "oxford-clinical", "davidson-24", "cmdt-2026", "toacs-tips"})
            assertNull("Replaced by the unified exam panel", tagged("owner-" + route));
        assertNull("Registration does not belong on the owner dashboard", button("Register"));
        assertFalse("Dashboard must not inline member records", visibleText().contains("Demo Dr Nadia Khan"));
        click("owner-members");
        EditText search = (EditText) tagged("owner-member-search");
        assertNotNull(search);
        assertTrue(visibleText().contains("Demo Dr Nadia Khan"));
        assertTrue(visibleText().contains("Demo Dr Ali Raza"));
        assertNull("Unverified registrations must not be approvable",
            tagged("owner-approve-44444444-4444-4444-8444-444444444444"));
        search.setText("nadia");
        assertTrue(visibleText().contains("Demo Dr Nadia Khan"));
        assertFalse(visibleText().contains("Demo Dr Ali Raza"));
        search.setText("no-such-demo-name");
        assertFalse(visibleText().contains("Demo Dr Nadia Khan"));
        assertTrue("Empty search must explain it applies to recent members", visibleText().toLowerCase().contains("recent"));
        activity.onBackPressed();
        assertNotNull(tagged("owner-notifications"));
    }

    @Test public void memberApprovalRequiresConfirmationThenRefreshesTheQueue() throws Exception {
        launchAndLoad();
        click("owner-members");
        View approve = tagged("owner-approve-" + PENDING);
        assertNotNull(approve);
        approve.performClick();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        assertEquals("Merely opening the confirmation must not approve", 0, OwnerTransport.approvals);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        await(() -> OwnerTransport.approvals == 1 && tagged("owner-approve-" + PENDING) == null);
        assertEquals(PENDING, OwnerTransport.lastMember);
        assertTrue("Successful approval should refresh authoritative member data", OwnerTransport.summaryLoads >= 2);
        assertEquals(1, OwnerTransport.approvals);
    }

    @Test public void deviceResetUsesTheSelectedMemberAndAnExplicitConfirmation() throws Exception {
        launchAndLoad();
        click("owner-members");
        View reset = tagged("owner-reset-" + APPROVED);
        assertNotNull(reset);
        reset.performClick();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        assertEquals(0, OwnerTransport.resets);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        assertEquals("Cancel must leave device authorizations intact", 0, OwnerTransport.resets);
        reset.performClick();
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        await(() -> OwnerTransport.resets == 1);
        assertEquals(APPROVED, OwnerTransport.lastMember);
    }

    @Test public void forbiddenOwnerResponseDoesNotExposeMemberDataOrAdministrativeControls() throws Exception {
        OwnerTransport.summaryStatus = 403;
        launch();
        workerBarrier();
        assertNoEnabledOwnerDestinations();
        assertFalse(visibleText().contains("Demo Dr Nadia Khan"));
        assertTrue("An access failure should have a readable explanation", visibleText().toLowerCase().contains("owner"));
    }

    @Test public void delayedResponseFromPreviousSignInCannotUnlockOwnerControls() throws Exception {
        OwnerTransport.release = new CountDownLatch(1);
        launch();
        assertTrue(OwnerTransport.entered.await(5, TimeUnit.SECONDS));
        OwnerTransport.session = "c".repeat(64);
        OwnerTransport.summaryStatus = 403;
        OwnerTransport.release.countDown();
        workerBarrier();
        assertNoEnabledOwnerDestinations();
        assertFalse(visibleText().contains("Demo Dr Nadia Khan"));
        assertEquals(0, OwnerTransport.approvals);
    }

    @Test public void queuedApprovalCannotSubmitAfterTheOwnerSessionChanges() throws Exception {
        launchAndLoad();
        click("owner-members");
        ExecutorService worker = ReflectionHelpers.getField(activity, "worker");
        CountDownLatch queued = new CountDownLatch(1);
        queuedMutationRelease = new CountDownLatch(1);
        worker.execute(() -> {
            queued.countDown();
            try { assertTrue(queuedMutationRelease.await(10, TimeUnit.SECONDS)); }
            catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new AssertionError(error); }
        });
        assertTrue(queued.await(5, TimeUnit.SECONDS));
        click("owner-approve-" + PENDING);
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        OwnerTransport.session = "c".repeat(64);
        queuedMutationRelease.countDown();
        workerBarrier();
        assertEquals("A queued operation must recheck sign-in before sending", 0, OwnerTransport.approvals);
        assertNoEnabledOwnerDestinations();
    }

    @Test public void leavingASlowPolicyReadDoesNotFreezeAnotherWorkspace() throws Exception {
        launchAndLoad();
        OwnerTransport.policyRelease = new CountDownLatch(1);
        click("owner-settings");
        assertTrue(OwnerTransport.policyEntered.await(5, TimeUnit.SECONDS));
        activity.onBackPressed();
        assertNotNull("A read-only request should not trap Back navigation", tagged("owner-members"));
        OwnerTransport.policyRelease.countDown();
        workerBarrier();
        click("owner-members");
        View approve = tagged("owner-approve-" + PENDING);
        assertNotNull(approve);
        assertTrue("Stale policy callbacks must not keep the workspace busy", approve.isEnabled());
        assertFalse("A stale policy response must not repaint Members", visibleText().contains("Screenshots & screen recording"));
    }

    @Test public void allowOneMemberThenRemoveAndReturnToBlockedDefault() throws Exception {
        OwnerTransport.allow=false;
        launchAndLoad();
        click("owner-settings");
        await(()->tagged("owner-policy-change")!=null);
        click("owner-capture-members");
        final String tag="capture-"+OwnerTransport.memberId;
        await(()->tagged(tag)!=null);
        assertTrue(visibleText().contains("DEFAULT · BLOCKED"));
        ((EditText)tagged("capture-query")).setText("ali@example.test");
        click("capture-search");await(()->tagged(tag)!=null);
        assertEquals("ali@example.test",OwnerTransport.query);
        click(tag);
        AlertDialog confirm=ShadowAlertDialog.getLatestAlertDialog();
        assertTrue((confirm.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0);
        confirm.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        assertFalse(OwnerTransport.memberAllowed);
        click(tag);
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        await(()->tagged(tag)!=null && visibleText().contains("ALLOWED BY OWNER"));
        assertTrue(OwnerTransport.memberAllowed);
        assertFalse(OwnerTransport.allow);
        assertEquals(0,OwnerTransport.policySaves);
        click("capture-filter");await(()->tagged(tag)!=null);
        assertTrue(OwnerTransport.only);
        click(tag);
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        await(()->visibleText().contains("No matching exceptions"));
        assertFalse(OwnerTransport.memberAllowed);
        activity.onBackPressed();
        await(()->tagged("owner-policy-change")!=null);
        assertTrue(visibleText().contains("Default is off"));
    }

    @Test public void savingAnExceptionRequiresTheSameOwnerAndAConfirmedResponse() throws Exception {
        launchAndLoad();
        click("owner-settings");await(()->tagged("owner-policy-change")!=null);
        click("owner-capture-members");
        String tag="capture-"+OwnerTransport.memberId;
        await(()->tagged(tag)!=null);
        assertTrue(visibleText().contains("DEFAULT · ALLOWED"));
        OwnerTransport.policySaveStatus=503;
        click(tag);
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        await(()->tagged("capture-retry")!=null);
        assertFalse(OwnerTransport.memberAllowed);
        click("capture-retry");await(()->tagged(tag)!=null);
        OwnerTransport.policySaveStatus=200;
        click(tag);
        OwnerTransport.session="f".repeat(64);
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        workerBarrier();
        assertFalse(OwnerTransport.memberAllowed);
        assertNull(tagged(tag));
        assertNotNull(tagged("owner-retry"));
    }

    @Test public void failedScreenshotPolicySaveKeepsTheLastConfirmedPolicy() throws Exception {
        launchAndLoad();
        click("owner-settings");
        await(() -> tagged("owner-policy-change") != null && tagged("owner-policy-change").isEnabled());
        workerBarrier();
        assertTrue(RuntimeEnvironment.getApplication().getSharedPreferences("slashview_screenshot_policy", Context.MODE_PRIVATE)
            .getBoolean("allow", false));
        OwnerTransport.policySaveStatus = 503;
        click("owner-policy-change");
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("Changing policy should require an explicit review", dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        await(() -> OwnerTransport.policySaves == 1);
        workerBarrier();
        assertTrue("An unconfirmed save must not alter the cached policy",
            RuntimeEnvironment.getApplication().getSharedPreferences("slashview_screenshot_policy", Context.MODE_PRIVATE)
                .getBoolean("allow", false));
        assertTrue("Owner information stays private even when study screenshots are allowed",
            (activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0);
    }

    @Test public void nativeOverviewMembersAndPrivacyScreensRenderWithoutClippedLabels() throws Exception {
        launchAndLoad();
        render("Owner_Centre_Overview", 411, 891, false);
        click("owner-members");
        render("Owner_Centre_Members", 411, 891, true);
        activity.onBackPressed();
        click("owner-settings");
        await(() -> tagged("owner-policy-change") != null && tagged("owner-policy-change").isEnabled());
        render("Owner_Centre_Privacy", 411, 891, false);
    }

    @Test public void compactPhoneWithLargerTextKeepsEveryOwnerDestinationReadable() throws Exception {
        RuntimeEnvironment.setQualifiers("w320dp-h760dp-port-xhdpi");
        RuntimeEnvironment.setFontScale(1.3f);
        launchAndLoad();
        render("Owner_Centre_Compact_Large_Text", 320, 760, true);
    }

    private void launch() {
        controller = Robolectric.buildActivity(OwnerCentreActivity.class);
        activity = controller.create().start().resume().visible().get();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private void launchAndLoad() throws Exception {
        launch();
        await(() -> tagged("owner-members") != null && tagged("owner-members").isEnabled());
        workerBarrier();
    }

    private void workerBarrier() throws Exception {
        ExecutorService worker = ReflectionHelpers.getField(activity, "worker");
        worker.submit(() -> {}).get(10, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(5);
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue("Timed out: " + visibleText(), condition.getAsBoolean());
    }

    private List<View> views() {
        List<View> result = new ArrayList<>();
        if (activity != null) collect(activity.findViewById(android.R.id.content), result);
        return result;
    }

    private static void collect(View view, List<View> result) {
        if (view == null || view.getVisibility() != View.VISIBLE) return;
        result.add(view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), result);
        }
    }

    private View tagged(String value) {
        for (View view : views()) if (value.equals(view.getTag())) return view;
        return null;
    }

    private void click(String tag) {
        View view = tagged(tag);
        assertNotNull("Missing control: " + tag + " | " + visibleText(), view);
        assertTrue("Control disabled: " + tag, view.isEnabled());
        assertTrue(view.performClick());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private Button button(String value) {
        for (View view : views()) if (view instanceof Button && value.contentEquals(((Button) view).getText())) return (Button) view;
        return null;
    }

    private String visibleText() {
        StringBuilder result = new StringBuilder();
        for (View view : views()) if (view instanceof TextView && !(view instanceof EditText))
            result.append(((TextView) view).getText()).append(" | ");
        return result.toString();
    }

    private void assertNoEnabledOwnerDestinations() {
        for (String name : new String[]{"members", "messages", "notifications", "mlc", "settings", "dictionary-requests"}) {
            View destination = tagged("owner-" + name);
            assertTrue("Access failure retained enabled control: " + name, destination == null || !destination.isEnabled());
        }
    }

    private void render(String filename, int widthDp, int heightDp, boolean fullContent) throws Exception {
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(widthDp * density), height = Math.round(heightDp * density);
        View root = activity.findViewById(android.R.id.content);
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        if (fullContent) {
            int extended = height;
            for (View view : views()) if (view instanceof ScrollView && ((ScrollView) view).getChildCount() > 0)
                extended = Math.max(extended, ((ScrollView) view).getChildAt(0).getMeasuredHeight() + Math.round(90 * density));
            height = extended;
            root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, width, height);
        }
        for (View view : views()) if (view instanceof TextView && !(view instanceof EditText)) {
            TextView text = (TextView) view;
            if (text.getText().length() == 0 || text.getLayout() == null) continue;
            Layout layout = text.getLayout();
            int availableWidth = text.getWidth() - text.getCompoundPaddingLeft() - text.getCompoundPaddingRight();
            assertTrue("Zero width: " + text.getText(), availableWidth > 0);
            for (int line = 0; line < layout.getLineCount(); line++) {
                assertEquals("Ellipsized owner label: " + text.getText(), 0, layout.getEllipsisCount(line));
                assertTrue("Owner label wider than its view: " + text.getText(), layout.getLineWidth(line) <= availableWidth + 2);
            }
            assertTrue("Owner label taller than its view: " + text.getText(),
                layout.getHeight() <= text.getHeight() - text.getCompoundPaddingTop() - text.getCompoundPaddingBottom() + 2);
        }
        String output = System.getProperty("owner.preview.dir", "");
        if (output.isEmpty()) return;
        File destination = new File(output, filename + ".png");
        assertTrue(destination.getParentFile().isDirectory() || destination.getParentFile().mkdirs());
        Bitmap image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try (FileOutputStream stream = new FileOutputStream(destination)) {
            Canvas canvas = new Canvas(image);
            canvas.drawColor(Color.WHITE);
            root.draw(canvas);
            assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, stream));
        } finally { image.recycle(); }
    }

    private static JSONObject fixture() throws Exception {
        JSONArray recent = new JSONArray()
            .put(member(PENDING, "Demo Dr Nadia Khan", "pending", true, false, null, null))
            .put(member(APPROVED, "Demo Dr Ali Raza", "approved", true, false, "2027-02-03T12:00:00Z", null))
            .put(member("33333333-3333-4333-8333-333333333333", "Demo Dr Sara Ahmed", "approved", true, false, null, "2027-01-03T12:00:00Z"))
            .put(member("44444444-4444-4444-8444-444444444444", "Demo Dr Hasan Siddiqui", "pending", false, false, null, null))
            .put(member("55555555-5555-4555-8555-555555555555", "Demo Owner", "approved", true, true, null, null));
        return new JSONObject().put("counts", new JSONObject().put("total", 128).put("pending", 6).put("trial", 87).put("paid", 29))
            .put("recent", recent);
    }

    private static JSONObject member(String id, String name, String status, boolean verified, boolean self,
            String trialUntil, String paidUntil) throws Exception {
        return new JSONObject().put("id", id).put("name", name).put("status", status).put("verified", verified ? 1 : 0)
            .put("self", self).put("trial_until", trialUntil == null ? JSONObject.NULL : trialUntil)
            .put("paid_until", paidUntil == null ? JSONObject.NULL : paidUntil);
    }

    @Implements(value = AccountClient.class, isInAndroidSdk = false)
    public static class OwnerTransport {
        static final String memberId="a".repeat(32);
        static volatile boolean memberAllowed, only;
        static volatile String query;
        static volatile String session;
        static volatile JSONObject summary;
        static volatile int summaryStatus, policySaveStatus, summaryLoads, approvals, resets, policySaves;
        static volatile String lastMember;
        static volatile boolean allow, manualRegistration, monitorEnabled;
        static volatile CountDownLatch entered, release, policyEntered, policyRelease;

        @Implementation protected String session() { return session; }
        @Implementation protected String deviceId() { return "a".repeat(64); }
        @Implementation protected void clearSession() { session = ""; }

        @Implementation protected AccountClient.Result request(String path, JSONObject payload, String token) throws Exception {
            if (path.equals("/v1/owner/summary")) {
                summaryLoads++;
                int status = summaryStatus;
                JSONObject response = new JSONObject(summary.toString());
                entered.countDown();
                assertTrue("Synthetic response gate not released", release.await(15, TimeUnit.SECONDS));
                return status == 200 ? new AccountClient.Result(200, response)
                    : new AccountClient.Result(status, new JSONObject().put("error", "Owner access is required."));
            }
            if (path.equals("/v1/owner/smart-monitor")) {
                if (payload != null) monitorEnabled = payload.getBoolean("enabled");
                return new AccountClient.Result(200, new JSONObject().put("enabled", monitorEnabled));
            }
            if (path.equals("/v1/owner/registration-policy")) {
                if (payload != null) manualRegistration = payload.getBoolean("emailEnabled");
                return new AccountClient.Result(200, new JSONObject().put("emailEnabled", manualRegistration).put("googleEnabled", true));
            }
            if (path.equals(ScreenshotPolicy.DIRECTORY)) {
                assertEquals(SESSION,token);
                query=payload.getString("query");
                only=payload.getBoolean("allowedOnly");
                JSONArray members=new JSONArray();
                if(!only||memberAllowed)members.put(new JSONObject().put("id",memberId).put("name","Demo Ali")
                        .put("email","ali@example.test").put("allowed",memberAllowed).put("self",false));
                return new AccountClient.Result(200,new JSONObject().put("allowScreenshots",allow).put("members",members).put("next",""));
            }
            if (path.equals(ScreenshotPolicy.CHANGE)) {
                assertEquals(SESSION,token);
                assertEquals(memberId,payload.getString("id"));
                if(policySaveStatus!=200)return new AccountClient.Result(policySaveStatus,new JSONObject());
                memberAllowed=payload.getBoolean("allowed");
                return new AccountClient.Result(200,new JSONObject().put("id",memberId).put("allowed",memberAllowed).put("self",false));
            }
            if (path.equals("/v1/screenshot-policy")) {
                policyEntered.countDown();
                assertTrue("Synthetic policy gate not released", policyRelease.await(15, TimeUnit.SECONDS));
                return new AccountClient.Result(200, new JSONObject().put("allowScreenshots", allow));
            }
            if (path.equals("/v1/owner/screenshot-policy")) {
                policySaves++;
                if (policySaveStatus != 200) return new AccountClient.Result(policySaveStatus, new JSONObject().put("error", "Could not save screenshot policy."));
                allow = payload.getBoolean("allowScreenshots");
                return new AccountClient.Result(200, new JSONObject().put("allowScreenshots", allow));
            }
            if (path.equals("/v1/owner/approve")) {
                approvals++;
                lastMember = payload.getString("id");
                JSONArray recent = summary.getJSONArray("recent");
                for (int i = 0; i < recent.length(); i++) if (recent.getJSONObject(i).getString("id").equals(lastMember))
                    recent.getJSONObject(i).put("status", "approved").put("trial_until", "2027-03-03T12:00:00Z");
                JSONObject counts = summary.getJSONObject("counts");
                counts.put("pending", counts.getInt("pending") - 1).put("trial", counts.getInt("trial") + 1);
                return new AccountClient.Result(200, new JSONObject().put("message", "Member approved. Trial started."));
            }
            if (path.equals("/v1/owner/devices/reset")) {
                resets++;
                lastMember = payload.getString("id");
                return new AccountClient.Result(200, new JSONObject().put("message", "Device authorizations reset."));
            }
            if (path.startsWith("/v1/messages")) return new AccountClient.Result(200,
                new JSONObject().put("owner", true).put("notificationsSupported", true).put("threads", new JSONArray()).put("next", 0));
            throw new AssertionError("Unexpected endpoint; real network is forbidden in UI tests: " + path);
        }
    }
}
