package com.slashpromo.app;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONObject;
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
import org.robolectric.shadows.ShadowSystemClock;
import static org.junit.Assert.*;

/** The exam-wide ticket must be present in addition to each reader's own approval. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,manifest=Config.NONE,application=Application.class,
    instrumentedPackages={"com.slashpromo.app"},shadows={ExamAccessTest.Transport.class,
        ExamAccessTest.DeviceKey.class,BookOfflineAccessTest.Connection.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class ExamAccessTest {
    private static final String ACCOUNT="1".repeat(32),SESSION="a".repeat(64),CODE="c".repeat(32);
    private Context context;
    private OxfordClinicalOffline book;

    @Before public void setup() {
        context=RuntimeEnvironment.getApplication();
        Transport.session=SESSION;Transport.device="b".repeat(64);
        Transport.examStatus="locked";Transport.examFailure=false;Transport.examHttp=200;
        Transport.examRequests=Transport.bookRequests=Transport.codeRequests=0;Transport.requestedCode="";
        Transport.examThread=null;
        DeviceKey.fail=false;
        BookOfflineAccessTest.Connection.connected=BookOfflineAccessTest.Connection.validated=false;
        Settings.Global.putInt(context.getContentResolver(),Settings.Global.BOOT_COUNT,8);
        ExamAccessTestSupport.revoke(context);
        book=new OxfordClinicalOffline(context,new AccountClient(context),BookEdition.DAVIDSON);
        book.revoke();
        context.getSystemService(android.app.job.JobScheduler.class).cancelAll();
    }

    @Test public void guestSeesRegistrationBeforeAnyPasswordOrBookRequest() throws Exception {
        Transport.session="";
        ActivityController<ExamAccessActivity> controller=Robolectric.buildActivity(ExamAccessActivity.class).create().start().resume();
        try {
            ExamAccessActivity gate=controller.get();
            assertTrue(text(gate.root).contains("Register or sign in"));
            assertNull(find(gate.root,EditText.class));
            button(gate.root,"Register or sign in").performClick();
            Intent account=Shadows.shadowOf(gate).getNextStartedActivity();
            assertEquals(AccountPreviewActivity.class.getName(),account.getComponent().getClassName());
            assertEquals(0,Transport.examRequests);assertEquals(0,Transport.bookRequests);
            assertFalse(ExamAccess.approved(context));
        } finally { controller.pause().stop().destroy(); }
    }

    @Test public void oneTimePasswordOnlyCreatesPendingRequestUntilOwnerApproves() throws Exception {
        online();
        ActivityController<ExamAccessActivity> controller=Robolectric.buildActivity(ExamAccessActivity.class).create().start().resume();
        try {
            ExamAccessActivity gate=controller.get();settle(gate);
            EditText field=find(gate.root,EditText.class);assertNotNull(field);field.setText(CODE);
            button(gate.root,"Request owner approval").performClick();settle(gate);
            assertEquals(CODE,Transport.requestedCode);assertEquals(1,Transport.codeRequests);
            assertTrue(text(gate.root).contains("Awaiting owner approval"));
            assertFalse(gate.isFinishing());assertFalse(ExamAccess.approved(context));
            assertNull(find(gate.root,EditText.class));
            Transport.examStatus="approved";
            button(gate.root,"Check approval").performClick();settle(gate);
            assertTrue(ExamAccess.approved(context));assertTrue(gate.isFinishing());
            assertEquals(Activity.RESULT_OK,Shadows.shadowOf(gate).getResultCode());
            assertEquals(0,Transport.bookRequests);
        } finally { controller.pause().stop().destroy(); }
    }

    @Test public void approvalCannotReturnSuccessWhenItsDeviceTicketCannotBeSaved() throws Exception {
        online();Transport.examStatus="approved";DeviceKey.fail=true;
        ActivityController<ExamAccessActivity> controller=Robolectric.buildActivity(ExamAccessActivity.class).create().start().resume();
        try {
            settle(controller.get());
            assertFalse(controller.get().isFinishing());assertFalse(ExamAccess.approved(context));
            assertNotNull(button(controller.get().root,"Retry access check"));
        } finally { controller.pause().stop().destroy(); }
    }

    @Test public void approvedOfflineGateReturnsWithoutRequestingAnotherPassword() throws Exception {
        ExamAccessTestSupport.grant(context,ACCOUNT,SESSION);
        ActivityController<ExamAccessActivity> controller=Robolectric.buildActivity(ExamAccessActivity.class).create().start().resume();
        try {
            assertTrue(controller.get().isFinishing());
            assertEquals(Activity.RESULT_OK,Shadows.shadowOf(controller.get()).getResultCode());
            assertEquals(0,Transport.examRequests);assertEquals(0,Transport.codeRequests);
        } finally { controller.pause().stop().destroy(); }
    }

    @Test public void directBookEntryCannotUsePerBookApprovalToBypassExamApproval() throws Exception {
        book.accept(ACCOUNT,3,SESSION);
        ActivityController<Reader> controller=openReader();
        try {
            assertLocked(controller.get());
            button(controller.get().root,"Unlock Exam Preparation").performClick();
            assertEquals(ExamAccessActivity.class.getName(),Shadows.shadowOf(controller.get())
                    .getNextStartedActivity().getComponent().getClassName());
            assertEquals(ACCOUNT,book.current(SESSION));assertEquals(0,Transport.bookRequests);
        } finally { controller.pause().stop().destroy(); }
    }

    @Test public void shortAndLongCaseEntryPointsRequireExamApprovalBeforeTheirOwnRequests() {
        ActivityController<ShortCaseBookActivity> shortCase=Robolectric.buildActivity(ShortCaseBookActivity.class).create().start().resume();
        try { assertLocked(shortCase.get());assertEquals(0,Transport.bookRequests); }
        finally { shortCase.pause().stop().destroy(); }
        ActivityController<LongCaseBookActivity> longCase=Robolectric.buildActivity(LongCaseBookActivity.class).create().start().resume();
        try { assertLocked(longCase.get());assertEquals(0,Transport.bookRequests); }
        finally { longCase.pause().stop().destroy(); }
    }

    @Test public void examApprovalDoesNotReplaceTheBooksSeparateApproval() throws Exception {
        ExamAccessTestSupport.grant(context,ACCOUNT,SESSION);
        ActivityController<Reader> controller=openReader();
        try {
            assertTrue(text(controller.get().root).contains("Connect once"));
            assertFalse(text(controller.get().root).contains("Downloaded content"));
            assertFalse(text(controller.get().root).contains("Unlock Exam Preparation"));
            assertEquals(0,Transport.bookRequests);
        } finally { controller.pause().stop().destroy(); }
    }

    @Test public void bothApprovalsPermitOfflineReadingAfterActivityRestart() throws Exception {
        grantBoth();ActivityController<Reader> controller=openReader();
        try {
            assertTrue(text(controller.get().root).contains("Downloaded content"));
            controller.pause().stop();assertEquals(0,controller.get().root.getChildCount());
            controller.restart().start().resume();
            assertTrue(text(controller.get().root).contains("Downloaded content"));
            assertEquals(0,Transport.examRequests);assertEquals(0,Transport.bookRequests);
        } finally { controller.pause().stop().destroy(); }
    }

    @Test public void logoutWhileReaderIsVisibleRemovesContentAndRejectsOldCallbacks() throws Exception {
        grantBoth();ActivityController<Reader> controller=openReader();
        try {
            Reader reader=controller.get();int oldView=reader.generation;
            new AccountClient(context).clearSession();
            Transport.session="";
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5));
            assertLocked(reader);assertFalse(reader.current(oldView));assertFalse(ExamAccess.approved(context));
        } finally { controller.pause().stop().destroy(); }
    }

    @Test public void anotherSessionCannotResumeAnExistingReadersExamApproval() throws Exception {
        grantBoth();ActivityController<Reader> controller=openReader();
        try {
            controller.pause().stop();Transport.session="d".repeat(64);
            controller.restart().start().resume();
            assertLocked(controller.get());assertFalse(ExamAccess.approved(context));
            Transport.session=SESSION;
            assertEquals(ACCOUNT,book.current(SESSION));
        } finally { controller.pause().stop().destroy(); }
    }

    @Test public void examTicketIsDeviceBoundAndExpiresAfterThirtyDays() throws Exception {
        ExamAccessTestSupport.grant(context,ACCOUNT,SESSION);assertTrue(ExamAccess.approved(context));
        Transport.device="e".repeat(64);assertFalse(ExamAccess.approved(context));
        Transport.device="b".repeat(64);assertTrue(ExamAccess.approved(context));
        ShadowSystemClock.advanceBy(Duration.ofDays(30));assertFalse(ExamAccess.approved(context));
    }

    @Test public void onlineExamRevocationLocksOpenReaderAndKeepsPerBookTicket() throws Exception {
        grantBoth();Transport.examStatus="revoked";online();
        ActivityController<Reader> controller=openReader();
        try {
            awaitUi(()->text(controller.get().root).contains("Unlock Exam Preparation"));
            assertLocked(controller.get());assertFalse(ExamAccess.approved(context));
            assertEquals(ACCOUNT,book.current(SESSION));assertTrue(Transport.examRequests>0);
        } finally { controller.pause().stop().destroy(); }
    }

    @Test public void staleImageZoomCallbackCannotReopenContentAfterExamRevocation() throws Exception {
        grantBoth();ActivityController<Reader> controller=openReader();
        android.graphics.Bitmap excerpt=android.graphics.Bitmap.createBitmap(8,8,android.graphics.Bitmap.Config.ARGB_8888);
        try {
            ExamAccessTestSupport.revoke(context);
            BookPageZoom.showImage(controller.get(),excerpt,"Synthetic book page");
            assertLocked(controller.get());assertNull(controller.get().bookZoomWindow);
            assertEquals(ACCOUNT,book.current(SESSION));
        } finally { controller.pause().stop().destroy();excerpt.recycle(); }
    }

    @Test public void temporaryExamServiceFailureRetainsValidOfflineReading() throws Exception {
        grantBoth();Transport.examFailure=true;online();
        assertTransientExamFailureKeepsReader();
    }

    @Test public void throttledExamServiceRetainsValidOfflineReading() throws Exception {
        grantBoth();Transport.examHttp=429;online();
        assertTransientExamFailureKeepsReader();
    }

    private void assertTransientExamFailureKeepsReader() throws Exception {
        ActivityController<Reader> controller=openReader();
        try {
            settle(controller.get());awaitUi(()->Transport.examRequests>0);
            assertNotNull(Transport.examThread);
            Transport.examThread.join(10_000);assertFalse(Transport.examThread.isAlive());
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertTrue(ExamAccess.approved(context));
            assertTrue(text(controller.get().root).contains("Downloaded content"));
        } finally { controller.pause().stop().destroy(); }
    }

    private void grantBoth() throws Exception { ExamAccessTestSupport.grant(context,ACCOUNT,SESSION);book.accept(ACCOUNT,3,SESSION); }
    private static void online() { BookOfflineAccessTest.Connection.connected=BookOfflineAccessTest.Connection.validated=true; }
    private static ActivityController<Reader> openReader() { return Robolectric.buildActivity(Reader.class).create().start().resume(); }
    private static void settle(ShortCaseScreen activity) throws Exception {
        activity.worker.submit(()->{}).get(10,TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private static void awaitUi(BooleanSupplier condition) throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
        do { Shadows.shadowOf(Looper.getMainLooper()).idle();if(condition.getAsBoolean())return;Thread.sleep(10); }
        while(System.nanoTime()<deadline);
        assertTrue("Expected exam access state was not displayed",condition.getAsBoolean());
    }
    private static void assertLocked(ShortCaseScreen activity) {
        assertTrue(text(activity.root).contains("Unlock Exam Preparation"));
        assertFalse(text(activity.root).contains("Downloaded content"));
    }
    private static String text(View view) {
        if(view==null)return "";
        StringBuilder result=new StringBuilder();
        if(view instanceof TextView)result.append(((TextView)view).getText()).append('\n');
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)result.append(text(((ViewGroup)view).getChildAt(i)));
        return result.toString();
    }
    private static <T extends View> T find(View view,Class<T> type) {
        if(type.isInstance(view))return type.cast(view);
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++) {
            T found=find(((ViewGroup)view).getChildAt(i),type);if(found!=null)return found;
        }
        return null;
    }
    private static Button button(View view,String label) {
        if(view instanceof Button&&label.contentEquals(((Button)view).getText()))return (Button)view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++) {
            Button found=button(((ViewGroup)view).getChildAt(i),label);if(found!=null)return found;
        }
        return null;
    }

    public static class Reader extends BookApprovalActivity {
        @Override BookEdition book(){return BookEdition.DAVIDSON;}
        @Override boolean showOfflineNotice(){return true;}
        @Override void approved(String account,String token){screen("Downloaded content");}
        @Override void clearBook(){}
    }
    @Implements(value=AccountClient.class,isInAndroidSdk=false)
    public static class Transport {
        static volatile String session,device,examStatus,requestedCode;
        static volatile int examRequests,bookRequests,codeRequests,examHttp;
        static volatile boolean examFailure;
        static volatile Thread examThread;
        @Implementation protected String session(){return session;}
        @Implementation protected String deviceId(){return device;}
        @Implementation protected AccountClient.Result request(String path,JSONObject body,String token)throws Exception {
            assertEquals(session,token);
            if(BookEdition.EXAM.request.equals(path)) {
                codeRequests++;requestedCode=body.getString("code");examStatus="pending";
                return new AccountClient.Result(200,new JSONObject().put("status","pending"));
            }
            if(BookEdition.EXAM.access.equals(path)) {
                examThread=Thread.currentThread();
                examRequests++;
                if(examFailure)throw new java.io.IOException("Synthetic exam service outage");
                return new AccountClient.Result(examHttp,new JSONObject().put("status",examStatus).put("accountId",ACCOUNT).put("revision",1));
            }
            bookRequests++;assertEquals(BookEdition.DAVIDSON.access,path);
            return new AccountClient.Result(200,new JSONObject().put("status","approved").put("accountId",ACCOUNT).put("revision",3));
        }
    }
    @Implements(value=OxfordClinicalOffline.class,isInAndroidSdk=false)
    public static class DeviceKey {
        static boolean fail;
        @Implementation protected SecretKey deviceKey()throws Exception {
            if(fail)throw new Exception("Synthetic keystore failure");
            return new SecretKeySpec(new byte[32],"AES");
        }
    }
}
