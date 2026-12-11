package com.slashpromo.app;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import java.io.ByteArrayInputStream;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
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

/** Synthetic picker/approval lifecycle tests. No real textbook data or network calls. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class,
    instrumentedPackages = {"com.slashpromo.app"}, shadows = {LongCasePickerTest.Transport.class,BookOfflineAccessTest.DeviceKey.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class LongCasePickerTest {
    private static final String FIRST = "0123456789abcdef0123456789abcdef";
    private static final String SECOND = "abcdef0123456789abcdef0123456789";

    @Test public void resultBeforeOnStartSurvivesTheNewApprovalCheck() throws Exception {
        exercisePicker(false);
    }

    @Test public void changedAccountCannotConsumeAnotherAccountsPickerResult() throws Exception {
        exercisePicker(true);
    }

    @Test public void examRevocationCannotRestoreSystemMenusThroughBackOrStaleControls() throws Exception {
        Transport.account=FIRST;BookOfflineAccessTest.DeviceKey.fail=false;
        ExamAccessTestSupport.grant(org.robolectric.RuntimeEnvironment.getApplication(),FIRST,"a".repeat(64));
        ActivityController<LongCaseBookActivity> controller=Robolectric.buildActivity(LongCaseBookActivity.class).create().start().resume();
        LongCaseBookActivity member=controller.get();
        try {
            finishRequest(member);
            View stale=findText(member.root,"Respiratory System · 15 cases");assertNotNull(stale);
            while(!stale.isClickable()&&stale.getParent() instanceof View)stale=(View)stale.getParent();
            assertTrue(stale.performClick());Shadows.shadowOf(Looper.getMainLooper()).idle();
            ExamAccessTestSupport.revoke(member);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(5,TimeUnit.SECONDS);
            assertNotNull(button(member.root,"Unlock Exam Preparation"));
            stale.performClick();Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertNotNull(button(member.root,"Unlock Exam Preparation"));
            member.onBackPressed();Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertNull(findText(member.root,"Respiratory System · 15 cases"));
            assertNull(button(member.root,"Import original Long Cases PDF"));
        } finally { controller.pause().stop().destroy(); }
    }

    private void exercisePicker(boolean changeAccount) throws Exception {
        Transport.account = FIRST;
        BookOfflineAccessTest.DeviceKey.fail=false;
        ExamAccessTestSupport.grant(org.robolectric.RuntimeEnvironment.getApplication(),FIRST,"a".repeat(64));
        ActivityController<LongCaseBookActivity> controller = Robolectric.buildActivity(LongCaseBookActivity.class);
        LongCaseBookActivity member = controller.create().start().resume().get();
        try {
            finishRequest(member);
            Button choose = button(member.body, "Import original Long Cases PDF");
            assertNotNull("Approved member must be able to choose an optional local PDF", choose);
            assertNotNull("The system collection is accessible without importing a PDF", findText(member.body,"Respiratory System · 15 cases"));
            assertTrue(choose.performClick());
            var request = Shadows.shadowOf(member).getNextStartedActivityForResult();
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, request.intent.getAction());
            Uri source = Uri.parse("content://synthetic-long-cases/invalid-pdf");
            AtomicInteger opened = new AtomicInteger();
            Shadows.shadowOf(member.getContentResolver()).registerInputStreamSupplier(source, () -> {
                opened.incrementAndGet();
                return new ByteArrayInputStream(new byte[32]);
            });

            controller.pause().stop();
            // Android can deliver the result before restarting the stopped activity.
            member.onActivityResult(request.requestCode, Activity.RESULT_OK, new Intent().setData(source));
            assertEquals(0, opened.get());
            if (changeAccount) {
                Transport.account = SECOND;
                ExamAccessTestSupport.grant(member,SECOND,"a".repeat(64));
            }
            controller.restart().start().resume();
            finishRequest(member);
            finishRequest(member);
            if (changeAccount) {
                assertEquals(0, opened.get());
                assertTrue(member.notice.getText().toString().contains("Account changed"));
                assertNotNull(button(member.body, "Import original Long Cases PDF"));
            } else {
                assertEquals(1, opened.get());
                assertTrue(member.notice.getText().toString().contains("not the complete book"));
                assertNotNull(button(member.body, "Choose another PDF"));
            }
        } finally {
            controller.pause().stop().destroy();
        }
    }

    private static void finishRequest(ShortCaseScreen screen) throws Exception {
        screen.worker.submit(() -> {}).get(10, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static android.widget.TextView findText(View view,String text){
        if(view instanceof android.widget.TextView&&((android.widget.TextView)view).getText().toString().equals(text))return (android.widget.TextView)view;
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++){android.widget.TextView match=findText(group.getChildAt(i),text);if(match!=null)return match;}}
        return null;
    }

    private static Button button(View view, String text) {
        if (view instanceof Button && ((Button)view).getText().toString().equals(text))
            return (Button)view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i=0; i<group.getChildCount(); i++) {
                Button match = button(group.getChildAt(i), text);
                if (match != null) return match;
            }
        }
        return null;
    }

    @Implements(value = AccountClient.class, isInAndroidSdk = false)
    public static class Transport {
        static volatile String account;
        @Implementation protected String session() { return "a".repeat(64); }
        @Implementation protected AccountClient.Result request(String path, JSONObject payload, String token) throws Exception {
            assertTrue(LongCaseService.ACCESS.equals(path)||BookEdition.EXAM.access.equals(path));
            return new AccountClient.Result(200, new JSONObject().put("status", "approved")
                    .put("accountId", account).put("revision", 1));
        }
    }
}
