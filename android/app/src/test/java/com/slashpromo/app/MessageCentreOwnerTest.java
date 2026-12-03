package com.slashpromo.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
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
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

/** Exercises the actual owner workspace with synthetic accounts and a local transport. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class,
    instrumentedPackages = {"com.slashpromo.app"}, shadows = MessageCentreOwnerTest.Transport.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class MessageCentreOwnerTest {
    private ActivityController<Activity> controller;
    private Activity activity;
    private LinearLayout parent;
    private TextView status;
    private ExecutorService worker;
    private MessageCentre centre;
    private CountDownLatch release;

    @Before public void setup() {
        Transport.reset();
        controller = Robolectric.buildActivity(Activity.class).setup();
        activity = controller.get();
        parent = new LinearLayout(activity);
        parent.setOrientation(LinearLayout.VERTICAL);
        status = new TextView(activity);
        parent.addView(status);
        activity.setContentView(parent);
        worker = Executors.newSingleThreadExecutor();
    }

    @After public void cleanup() throws Exception {
        if (release != null) release.countDown();
        if (Transport.release != null) Transport.release.countDown();
        if (centre != null) centre.close();
        if (controller != null) controller.pause().stop().destroy();
        worker.shutdown();
        assertTrue(worker.awaitTermination(10, TimeUnit.SECONDS));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void notificationTabsRequestTheCorrectFolderAndKeepActionsSeparate() throws Exception {
        open(true);
        await(() -> button("All members") != null);
        assertTrue(Transport.paths.contains("/v1/messages?notifications=1"));
        assertNotNull(parent.findViewWithTag("owner_message_tab_inbox"));
        button("Sent").performClick();
        await(() -> Transport.paths.contains("/v1/messages?notifications=1&sent=1") && button("All members").isEnabled());
        assertTrue(parent.findViewWithTag("owner_message_tab_sent").isSelected());
        assertFalse(centre.onBackPressed());
    }

    @Test public void memberResponseCannotExposeOwnerComposeActions() throws Exception {
        Transport.owner = false;
        open(false);
        await(() -> status.getText().toString().contains("Owner access"));
        assertNull(button("New message"));
        assertNull(button("Broadcast"));
        assertFalse(allText().contains("Synthetic Member"));
    }

    @Test public void onlyCurrentOwnerAccessLossNotifiesTheParentToClearItsCache() throws Exception {
        List<String> losses = new ArrayList<>();
        centre = new MessageCentre(activity, parent, status, new AccountClient(activity), worker, false, true, losses::add);
        centre.open();
        await(() -> button("Broadcast") != null);
        centre.close();
        assertTrue("Routine navigation must not lock the parent", losses.isEmpty());

        parent.removeAllViews();
        parent.addView(status);
        Transport.owner = false;
        centre = new MessageCentre(activity, parent, status, new AccountClient(activity), worker, false, true, losses::add);
        centre.open();
        await(() -> losses.size() == 1);
        assertTrue(losses.get(0).contains("Owner access"));
        assertNull(button("Broadcast"));
        centre.close();
        assertEquals("Loss is reported once, before ordinary closure", 1, losses.size());
    }

    @Test public void aChangedSessionDiscardsAnInflightInboxResponse() throws Exception {
        Transport.entered = new CountDownLatch(1);
        Transport.release = new CountDownLatch(1);
        open(false);
        assertTrue(Transport.entered.await(5, TimeUnit.SECONDS));
        Transport.token = "replacement-session";
        Transport.release.countDown();
        await(() -> status.getText().toString().contains("sign-in changed"));
        assertFalse(allText().contains("Synthetic Member"));
        assertNull(button("Broadcast"));
    }

    @Test public void aDetachedWorkspaceDoesNotRenderLateMemberRecords() throws Exception {
        Transport.entered = new CountDownLatch(1);
        Transport.release = new CountDownLatch(1);
        open(false);
        assertTrue(Transport.entered.await(5, TimeUnit.SECONDS));
        activity.setContentView(new LinearLayout(activity));
        Transport.release.countDown();
        worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(allText().contains("Synthetic Member"));
    }

    @Test public void backFromNonemptyComposerRequiresAnExplicitDiscard() throws Exception {
        open(true);
        await(() -> button("All members") != null);
        button("All members").performClick();
        field("Notification title").setText("Synthetic announcement");
        field("Message (up to 2,000 characters)").setText("Synthetic message body");
        assertTrue(centre.onBackPressed());
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(dialog.isShowing());
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        assertEquals("Synthetic message body", field("Message (up to 2,000 characters)").getText().toString());
        assertTrue(centre.onBackPressed());
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        await(() -> button("All members") != null);
        assertTrue(Transport.broadcastIds.isEmpty());
    }

    @Test public void retryingAnUncertainBroadcastKeepsItsIdempotencyKeyAndDraft() throws Exception {
        Transport.failBroadcasts = 1;
        open(true);
        await(() -> button("All members") != null);
        button("All members").performClick();
        field("Notification title").setText("Synthetic announcement");
        field("Message (up to 2,000 characters)").setText("Synthetic message body");
        confirmSend();
        await(() -> status.getText().toString().contains("Could not confirm delivery"));
        assertEquals("Synthetic message body", field("Message (up to 2,000 characters)").getText().toString());
        confirmSend();
        await(() -> allText().contains("Update sent"));
        assertEquals(2, Transport.broadcastIds.size());
        assertEquals(Transport.broadcastIds.get(0), Transport.broadcastIds.get(1));
    }

    @Test public void toolbarRefreshPreservesAComposerInsteadOfDiscardingText() throws Exception {
        open(true);
        await(() -> button("All members") != null);
        button("All members").performClick();
        field("Notification title").setText("Synthetic announcement");
        field("Message (up to 2,000 characters)").setText("Synthetic message body");
        int requests = Transport.paths.size();
        centre.refresh();
        assertEquals("Synthetic message body", field("Message (up to 2,000 characters)").getText().toString());
        assertEquals(requests, Transport.paths.size());
        assertTrue(Transport.broadcastIds.isEmpty());
    }

    @Test public void closingAWorkspaceBeforeAQueuedSendPreventsTheWrite() throws Exception {
        open(true);
        await(() -> button("All members") != null);
        button("All members").performClick();
        field("Notification title").setText("Synthetic announcement");
        field("Message (up to 2,000 characters)").setText("Synthetic message body");
        CountDownLatch started = new CountDownLatch(1);
        release = new CountDownLatch(1);
        worker.execute(() -> {
            started.countDown();
            try { release.await(5, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        });
        assertTrue(started.await(5, TimeUnit.SECONDS));
        confirmSend();
        centre.close();
        release.countDown();
        worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(Transport.broadcastIds.isEmpty());
    }

    private void open(boolean notifications) {
        centre = new MessageCentre(activity, parent, status, new AccountClient(activity), worker, notifications, true);
        centre.open();
    }

    private void confirmSend() {
        Button send = button("Send notification");
        assertNotNull(send);
        assertTrue(send.isEnabled());
        send.performClick();
        AlertDialog confirm = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(confirm);
        confirm.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    }

    private Button button(String title) {
        for (View view : views(parent))
            if (view instanceof Button && title.contentEquals(((Button) view).getText())) return (Button) view;
        return null;
    }

    private EditText field(String hint) {
        for (View view : views(parent))
            if (view instanceof EditText && hint.contentEquals(((EditText) view).getHint())) return (EditText) view;
        return null;
    }

    private String allText() {
        StringBuilder result = new StringBuilder();
        for (View view : views(parent)) if (view instanceof TextView) result.append(((TextView) view).getText()).append('\n');
        return result.toString();
    }

    private static List<View> views(View view) {
        List<View> result = new ArrayList<>();
        result.add(view);
        if (view instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) view;
            for (int i = 0; i < parent.getChildCount(); i++) result.addAll(views(parent.getChildAt(i)));
        }
        return result;
    }

    private void await(BooleanSupplier condition) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < end) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (condition.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("Owner messaging did not reach the expected state: " + allText());
    }

    @Implements(value = AccountClient.class, isInAndroidSdk = false)
    public static class Transport {
        static volatile String token;
        static volatile boolean owner;
        static volatile int failBroadcasts;
        static CountDownLatch entered, release;
        static final List<String> paths = Collections.synchronizedList(new ArrayList<>());
        static final List<String> broadcastIds = Collections.synchronizedList(new ArrayList<>());

        static void reset() {
            token = "synthetic-owner-session"; owner = true; failBroadcasts = 0;
            entered = null; release = null; paths.clear(); broadcastIds.clear();
        }

        @Implementation protected void __constructor__(android.content.Context context) { }
        @Implementation protected String session() { return token; }
        @Implementation protected AccountClient.Result request(String path, JSONObject payload, String session) throws Exception {
            paths.add(path);
            if (path.equals("/v1/messages/broadcast")) {
                assertEquals(Boolean.TRUE, payload.get("confirmed"));
                broadcastIds.add(payload.getString("id"));
                if (failBroadcasts-- > 0) throw new IOException("Synthetic uncertain response");
                return new AccountClient.Result(200, new JSONObject().put("recipient_count", 2));
            }
            if (entered != null) { entered.countDown(); assertTrue(release.await(5, TimeUnit.SECONDS)); }
            JSONObject thread = new JSONObject().put("id", "01234567-89ab-cdef-0123-456789abcdef")
                .put("subject", "Feedback").put("member_name", "Synthetic Member").put("unread", 2);
            return new AccountClient.Result(200, new JSONObject().put("owner", owner)
                .put("notificationsSupported", true).put("threads", new JSONArray().put(thread)));
        }
    }
}
