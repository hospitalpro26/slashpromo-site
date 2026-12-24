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

/** One Google-linked exam ticket grants offline reading subject to the owner's current policy. */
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
        Transport.examThread=null;Transport.policy=null;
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
            button(gate.root,"Continue with Google").performClick();
            Intent account=Shadows.shadowOf(gate).getNextStartedActivity();
            assertEquals(AccountPreviewActivity.class.getName(),account.getComponent().getClassName());
            assertTrue(account.getBooleanExtra("examGoogle", false));
            assertEquals(0,Transport.examRequests);assertEquals(0,Transport.bookRequests);
            assertFalse(ExamAccess.approved(context));
        } finally { controller.pause().stop().destroy(); }
    }

    @Test public void nonGoogleMemberCannotEnterAnExamCode() throws Exception {
        online();Transport.examStatus="google_required";
        ActivityController<ExamAccessActivity> controller=Robolectric.buildActivity(ExamAccessActivity.class).create().start().resume();
        try {
            ExamAccessActivity gate=controller.get();settle(gate);
            assertNotNull(button(gate.root,"Continue with Google"));
            assertNull(find(gate.root,EditText.class));
            assertEquals(0,Transport.codeRequests);assertFalse(ExamAccess.approved(context));
        } finally { controller.pause().stop().destroy(); }
    }

    @Test public void oneTimePasswordImmediatelyUnlocksAllPermittedSections() throws Exception {
        online();
        ActivityController<ExamAccessActivity> controller=Robolectric.buildActivity(ExamAccessActivity.class).create().start().resume();
        try {
            ExamAccessActivity gate=controller.get();settle(gate);
            EditText field=find(gate.root,EditText.class);assertNotNull(field);field.setText(CODE);
            button(gate.root,"Unlock Exam Preparation").performClick();settle(gate);
            assertEquals(CODE,Transport.requestedCode);assertEquals(1,Transport.codeRequests);
            for (String slug : ExamPolicy.SECTIONS) assertTrue(slug, ExamPolicy.allowed(context,slug));
            assertFalse(ExamPolicy.copy(context));assertFalse(ExamPolicy.whatsapp(context));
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

    @Test public void examApprovalAloneOpensDownloadedContentWithoutABookCode() throws Exception {
        ExamAccessTestSupport.grant(context,ACCOUNT,SESSION);
        ActivityController<Reader> controller=openReader();
        try {
            assertTrue(text(controller.get().root).contains("Downloaded content"));
            assertNull(find(controller.get().root, EditText.class));
            assertFalse(text(controller.get().root).contains("Unlock Exam Preparation"));
            assertEquals(0,Transport.bookRequests);
        } finally { controller.pause().stop().destroy(); }
    }

    @Test public void existingBooksStillOpenOfflineAfterActivityRestart() throws Exception {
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

    @Test public void masterGrantRequiresGoogleAndAnExplicitPolicy() throws Exception {
        OxfordClinicalOffline master = new OxfordClinicalOffline(context,new AccountClient(context),BookEdition.EXAM);
        assertThrows(SecurityException.class, () -> master.accept(ACCOUNT,1,SESSION));
        JSONObject absent = ExamAccessTestSupport.approval(ACCOUNT);
        absent.remove("policy");
        assertThrows(Exception.class, () -> master.acceptExam(absent,SESSION));
        assertThrows(SecurityException.class, () -> master.acceptExam(
                ExamAccessTestSupport.approval(ACCOUNT).put("googleLinked",false),SESSION));
        assertFalse(ExamAccess.approved(context));
    }

    @Test public void legacyTicketNeedsOneOnlineRefreshWithoutAnotherCode() throws Exception {
        grantBoth();
        OxfordClinicalOffline master = new OxfordClinicalOffline(context,new AccountClient(context),BookEdition.EXAM);
        JSONObject legacy = master.approval(SESSION);
        legacy.remove("policy");
        String binding = BookEdition.EXAM.alias + ":" + Transport.device + ":" + MlcCrypto.hex(
                java.security.MessageDigest.getInstance("SHA-256").digest(SESSION.getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
        java.io.File folder = new java.io.File(context.getNoBackupFilesDir(), BookEdition.EXAM.folder);
        MlcAuthorization.write(new android.util.AtomicFile(new java.io.File(folder,"approval")),
                MlcCrypto.encrypt(legacy.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8),
                        new SecretKeySpec(new byte[32],"AES"),binding));
        assertFalse(ExamAccess.approved(context));assertFalse(ExamPolicy.allowed(context,"davidson-24"));
        online();Transport.examStatus="approved";
        ActivityController<ExamAccessActivity> controller=Robolectric.buildActivity(ExamAccessActivity.class).create().start().resume();
        try {
            settle(controller.get());
            assertTrue(controller.get().isFinishing()); assertTrue(ExamAccess.approved(context));
            assertEquals(1,Transport.examRequests);assertEquals(0,Transport.codeRequests);
            assertEquals(ACCOUNT,book.current(SESSION));
        } finally { controller.pause().stop().destroy(); }
        ExamAccess.revoke(context);
        assertThrows(Exception.class, () -> master.renewExam(ExamAccessTestSupport.approval(ACCOUNT),SESSION));
        assertFalse(ExamAccess.approved(context));
    }

    @Test public void staleResponsesCannotRemoveSectionBansOrRestoreSharing() throws Exception {
        ExamAccessTestSupport.grant(context,ACCOUNT,SESSION,ExamAccessTestSupport.policy(1,true,false));
        assertTrue(ExamPolicy.copy(context)); assertFalse(ExamPolicy.whatsapp(context));
        ExamAccessTestSupport.grant(context,ACCOUNT,SESSION,ExamAccessTestSupport.policy(2,false,true,"cmdt-2026"));
        assertFalse(ExamPolicy.copy(context)); assertTrue(ExamPolicy.whatsapp(context));
        assertFalse(ExamPolicy.allowed(context,"cmdt-2026"));assertTrue(ExamPolicy.allowed(context,"oxford-clinical"));
        assertFalse(ExamPolicy.allowed(context,"oxford-clinical","2".repeat(32)));
        assertFalse(ExamPolicy.allowed(context,"unknown"));
        ExamAccessTestSupport.grant(context,ACCOUNT,SESSION,ExamAccessTestSupport.policy(3,true,true,"toacs-tips"));
        ExamAccessTestSupport.grant(context,ACCOUNT,SESSION,ExamAccessTestSupport.policy(2,true,true));
        assertFalse(ExamPolicy.allowed(context,"toacs-tips")); assertFalse(ExamPolicy.allowed(context,"tips-mcqs"));
        assertFalse(ExamPolicy.copy(context));assertFalse(ExamPolicy.whatsapp(context));
        assertTrue(ExamPolicy.allowed(context,"short-cases"));
        ExamAccessTestSupport.grant(context,ACCOUNT,SESSION,ExamAccessTestSupport.policy(4,true,true,"tips-mcqs"));
        assertTrue(ExamPolicy.allowed(context,"toacs-tips"));assertFalse(ExamPolicy.allowed(context,"tips-mcqs"));
        assertFalse(ExamPolicy.copy(context));assertFalse(ExamPolicy.whatsapp(context));
    }

    @Test public void gastroGrantIsSeparateFromLegacySystemsAndOriginalBook() throws Exception {
        JSONObject t = new JSONObject().put("enabled", true).put("neurology", false)
                .put("cardiology", false).put("originalPdf", false);
        ExamAccessTestSupport.grant(context, ACCOUNT, SESSION,
                ExamAccessTestSupport.policy(1, false, false).put("treatment", t));
        String gi = "gastroenterology";
        assertFalse(ExamPolicy.treatment(context, gi));
        assertEquals("Gastroenterology", TreatmentSearch.systemTitle(gi));
        TreatmentStore local = new TreatmentStore(context, ACCOUNT, SESSION, gi);
        assertThrows(Exception.class, () -> local.save(new JSONObject(), false));
        ExamAccessTestSupport.grant(context, ACCOUNT, SESSION,
                ExamAccessTestSupport.policy(2, false, false).put("treatment", t.put(gi, true)));
        assertTrue(ExamPolicy.treatment(context, gi));
        assertFalse(ExamPolicy.treatment(context, "neurology"));
        assertFalse(ExamPolicy.originalPdf(context));
        local.save(new JSONObject().put("fixture", "GI"), false);
        assertEquals("GI",local.read(false).getString("fixture"));
        ExamAccessTestSupport.grant(context, ACCOUNT, SESSION,
                ExamAccessTestSupport.policy(3, false, false).put("treatment", t.put(gi, false)));
        assertFalse(ExamPolicy.treatment(context, gi));
        assertThrows(Exception.class, () -> local.read(false));
        assertFalse(new ExamPolicy(ExamAccessTestSupport.policy(4, false, false)
                .put("treatment", t.put(gi, "true"))).allowsTreatment(gi));
    }

    @Test public void pulmonaryRequiresItsOwnGrantEvenOnAnUnrestrictedLegacyTicket() throws Exception {
        JSONObject t = new JSONObject().put("enabled", true).put("neurology", true)
                .put("cardiology", true).put("gastroenterology", true).put("originalPdf", false);
        JSONObject policy = ExamAccessTestSupport.policy(1, false, false).put("treatment", t);
        ExamAccessTestSupport.grant(context, ACCOUNT, SESSION, policy);
        TreatmentStore local = new TreatmentStore(context, ACCOUNT, SESSION, "pulmonary");
        assertFalse(ExamPolicy.treatment(context, "pulmonary"));
        assertTrue(ExamPolicy.treatment(context, "gastroenterology"));
        assertThrows(Exception.class, () -> local.save(new JSONObject(), false));
        assertFalse(new ExamPolicy(policy.put("treatment", t.put("pulmonary", "true"))).allowsTreatment("pulmonary"));

        // An owner can receive the expanded policy at the same revision on first refresh.
        OxfordClinicalOffline ticket = new OxfordClinicalOffline(context, new AccountClient(context), BookEdition.EXAM);
        JSONObject response = new JSONObject().put("accountId", ACCOUNT).put("status", "approved")
                .put("googleLinked", true).put("policy", policy.put("treatment", t.put("pulmonary", true)));
        ticket.updateExamPolicy(response, SESSION);
        assertTrue(ExamPolicy.treatment(context, "pulmonary"));
        assertFalse(ExamPolicy.originalPdf(context));
        local.save(new JSONObject().put("fixture", "pack"), false);
        local.save(new JSONObject().put("fixture", "notes"), true);
        assertEquals("pack", local.read(false).getString("fixture"));
        assertEquals("notes", local.read(true).getString("fixture"));

        JSONObject revoked = ExamAccessTestSupport.policy(2, false, false)
                .put("treatment", t.put("pulmonary", false).put("originalPdf", true));
        ticket.updateExamPolicy(response.put("policy", revoked), SESSION);
        assertFalse(ExamPolicy.treatment(context, "pulmonary"));
        assertTrue(ExamPolicy.treatment(context, "gastroenterology"));
        assertTrue(ExamPolicy.originalPdf(context));
        assertThrows(Exception.class, () -> local.read(false));
        assertThrows(Exception.class, () -> local.read(true));
    }

    @Test public void poisoningNeedsAnExplicitGrantAndRevocationLocksDownloadedData() throws Exception {
        JSONObject flags = new JSONObject().put("enabled", true).put("neurology", true)
                .put("cardiology", true).put("gastroenterology", true)
                .put("pulmonary", true).put("originalPdf", false);
        JSONObject policy = ExamAccessTestSupport.policy(1, false, false).put("treatment", flags);
        ExamAccessTestSupport.grant(context, ACCOUNT, SESSION, policy);
        TreatmentStore local = new TreatmentStore(context, ACCOUNT, SESSION, "poisoning");
        assertFalse(ExamPolicy.treatment(context, "poisoning"));
        assertTrue(ExamPolicy.treatment(context, "pulmonary"));
        assertThrows(Exception.class, () -> local.save(new JSONObject(), false));
        flags.put("poisoning", "true");
        assertFalse(new ExamPolicy(policy).allowsTreatment("poisoning"));

        // The owner can receive a new system without a policy revision bump.
        OxfordClinicalOffline ticket = new OxfordClinicalOffline(context, new AccountClient(context), BookEdition.EXAM);
        flags.put("poisoning", true);
        JSONObject response = new JSONObject().put("accountId", ACCOUNT).put("status", "approved")
                .put("googleLinked", true).put("policy", policy);
        ticket.updateExamPolicy(response, SESSION);
        assertTrue(ExamPolicy.treatment(context, "poisoning"));
        assertFalse(ExamPolicy.originalPdf(context));
        local.save(new JSONObject().put("fixture", "pack"), false);
        local.save(new JSONObject().put("fixture", "notes"), true);
        assertEquals("pack", local.read(false).getString("fixture"));
        assertEquals("notes", local.read(true).getString("fixture"));

        JSONObject revoked = ExamAccessTestSupport.policy(2, false, false)
                .put("treatment", flags.put("poisoning", false).put("originalPdf", true));
        ticket.updateExamPolicy(response.put("policy", revoked), SESSION);
        assertFalse(ExamPolicy.treatment(context, "poisoning"));
        assertTrue(ExamPolicy.treatment(context, "pulmonary"));
        assertTrue(ExamPolicy.originalPdf(context));
        assertThrows(Exception.class, () -> local.read(false));
        assertThrows(Exception.class, () -> local.read(true));
    }

    @Test public void treatmentPacksAndNotesUseIndependentMemberAndSystemPermissions() throws Exception {
        ExamAccessTestSupport.grant(context, ACCOUNT, SESSION);
        assertFalse(ExamPolicy.originalPdf(context));
        assertFalse(ExamPolicy.treatment(context, "neurology"));
        JSONObject t = new JSONObject().put("enabled", true).put("neurology", true)
                .put("cardiology", false).put("originalPdf", false);
        ExamAccessTestSupport.grant(context, ACCOUNT, SESSION,
                ExamAccessTestSupport.policy(1, false, false).put("treatment", t));
        assertTrue(ExamPolicy.treatment(context, "neurology"));
        assertFalse(ExamPolicy.treatment(context, "cardiology"));
        assertFalse(ExamPolicy.treatment(context, "unknown"));
        TreatmentStore local = new TreatmentStore(context, ACCOUNT, SESSION, "neurology");
        local.save(new JSONObject().put("fixture", "cards"), false);
        local.save(new JSONObject().put("fixture", "notes"), true);
        assertEquals("notes", local.read(true).getString("fixture"));
        assertEquals("cards", local.read(false).getString("fixture"));
        assertThrows(Exception.class, () -> new TreatmentStore(context, ACCOUNT, SESSION, "cardiology")
                .save(new JSONObject(), false));
        assertThrows(Exception.class, () -> new TreatmentStore(context, "2".repeat(32), SESSION, "neurology")
                .save(new JSONObject(), true));
        t.put("enabled", false).put("originalPdf", true);
        ExamAccessTestSupport.grant(context, ACCOUNT, SESSION,
                ExamAccessTestSupport.policy(2, false, false).put("treatment", t));
        assertTrue(ExamPolicy.originalPdf(context));
        assertFalse(ExamPolicy.treatment(context, "neurology"));
        assertThrows(Exception.class, () -> local.read(false));
        assertThrows(Exception.class, () -> local.read(true));
        ExamAccessTestSupport.grant(context, ACCOUNT, SESSION,
                ExamAccessTestSupport.policy(3, false, false, "cmdt-2026").put("treatment", t.put("enabled", true)));
        assertFalse(ExamPolicy.originalPdf(context));
        assertTrue(ExamPolicy.treatment(context, "neurology"));
        assertEquals("notes", local.read(true).getString("fixture"));
        t.put("originalPdf", "true");
        ExamAccessTestSupport.grant(context, ACCOUNT, SESSION,
                ExamAccessTestSupport.policy(4, false, false).put("treatment", t));
        assertFalse(ExamPolicy.originalPdf(context));
        assertFalse(ExamPolicy.treatment(context, "neurology"));
    }

    @Test public void delayedTreatmentSearchUsesOnlyPermittedCopiesAndRechecksRevocation() throws Exception {
        JSONObject t = new JSONObject().put("enabled",true).put("neurology",true)
                .put("cardiology",false).put("originalPdf",false);
        ExamAccessTestSupport.grant(context,ACCOUNT,SESSION,ExamAccessTestSupport.policy(1,false,false).put("treatment",t));
        org.json.JSONArray rows = new org.json.JSONArray();
        for (int i=0; i<18; i++) {
            JSONObject item = new JSONObject().put("id","topic-"+i).put("name","Synthetic condition "+i)
                    .put("aliases",new org.json.JSONArray().put("testalias"+i)).put("page",i+1)
                    .put("related",new org.json.JSONArray()).put("sources",new org.json.JSONArray());
            for (String key : new String[]{"overview","immediate","first","alternative","mnemonic","compare","avoid","pearl"})
                item.put(key, "Synthetic");
            rows.put(item);
        }
        TreatmentStore local=new TreatmentStore(context,ACCOUNT,SESSION,"neurology");
        local.save(new JSONObject().put("edition","CMDT 2026").put("system","neurology").put("cards",rows),false);
        ActivityController<TreatmentActivity> controller=Robolectric.buildActivity(TreatmentActivity.class)
                .create().start().resume();
        try {
            TreatmentActivity reader=controller.get();
            awaitUi(()->text(reader.root).contains("Earlier download"));
            assertNull(button(reader.root,"Open Cardiology"));
            assertNotNull(button(reader.root,"Refresh offline copy"));
            EditText query=reader.body.findViewWithTag("treatment-search");
            query.setText("synthetic");
            query.setText("testalias17");
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
            awaitUi(()->text(reader.root).contains("Synthetic condition 17"));
            assertFalse(text(reader.root).contains("Synthetic condition 2"));
            query.setText("synthetic");
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
            awaitUi(()->button(reader.root,"Next results")!=null);
            assertFalse(text(reader.root).contains("Synthetic condition 9"));
            query.setText("testalias17");
            ExamAccessTestSupport.grant(context,ACCOUNT,SESSION,
                    ExamAccessTestSupport.policy(2,false,false).put("treatment",t.put("enabled",false)));
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
            awaitUi(()->text(reader.root).contains("restricted treatment access"));
            assertFalse(text(reader.root).contains("Synthetic condition"));
            assertEquals(0,Transport.bookRequests);
        } finally { controller.pause().stop().destroy(); }
    }

    @Test public void treatmentDailyReviewHidesAnswersStoresGradesAndHonorsRevocation() throws Exception {
        JSONObject permission = new JSONObject().put("enabled",true).put("neurology",true)
                .put("cardiology",false).put("originalPdf",false);
        ExamAccessTestSupport.grant(context,ACCOUNT,SESSION,
                ExamAccessTestSupport.policy(1,false,false).put("treatment",permission));
        org.json.JSONArray rows = new org.json.JSONArray();
        for (int i = 0; i < 3; i++) {
            JSONObject card = new JSONObject().put("id","trial-"+i).put("name","Trial condition "+i)
                    .put("page",i+1).put("category","Fixtures")
                    .put("related",new org.json.JSONArray()).put("sources",new org.json.JSONArray())
                    .put("pairs",new org.json.JSONArray().put("trial-"+((i+1)%3)).put("trial-"+((i+2)%3)));
            for (String key : new String[]{"overview","immediate","first","alternative","mnemonic","compare",
                    "avoid","pearl","core","cue","caution","special","viva","answer","regimen","update"})
                card.put(key, "Fixture "+key+" "+i);
            rows.put(card);
        }
        TreatmentStore local = new TreatmentStore(context, ACCOUNT, SESSION,"neurology");
        local.save(new JSONObject().put("edition","CMDT 2026").put("system","neurology").put("cards",rows),false);
        local.save(new JSONObject().put("note.trial-1","Private example").put("mark.trial-1",true),true);
        ActivityController<TreatmentActivity> controller = Robolectric.buildActivity(TreatmentActivity.class)
                .create().start().resume();
        try {
            TreatmentActivity reader = controller.get();
            awaitUi(() -> text(reader.root).contains("3 conditions"));
            button(reader.root,"Treatment table").performClick();
            assertTrue(text(reader.root).contains("Fixture core 0"));
            button(reader.root,"Daily review").performClick();
            button(reader.root,"Start review").performClick();
            assertTrue(text(reader.root).contains("Fixture viva"));
            assertFalse(text(reader.root).contains("Fixture answer"));
            assertFalse(text(reader.root).contains("Private example"));
            button(reader.root,"Reveal answer").performClick();
            assertTrue(text(reader.root).contains("Fixture answer"));
            button(reader.root,"Good · 7 days").performClick();
            awaitUi(() -> button(reader.root,"Reveal answer") != null && !reader.busy);
            JSONObject study = local.read(true);
            assertTrue(study.getBoolean("mark.trial-1"));
            assertEquals("Private example", study.getString("note.trial-1"));
            assertEquals(3,study.length());
            assertFalse(text(reader.root).contains("Fixture answer"));
            button(reader.root,"30 sec").performClick();
            assertTrue(text(reader.root).contains("Fixture caution"));
            button(reader.root,"Clinical").performClick();
            assertTrue(text(reader.root).contains("Fixture regimen"));
            assertTrue(text(reader.root).contains("Fixture update"));
            assertNull(button(reader.root,"Open original CMDT PDF"));
            button(reader.root,"Compare").performClick();
            assertNotNull(button(reader.root,"Suggested group"));
            for (int i=0;i<3;i++) assertTrue(text(reader.root).contains("Fixture cue "+i));
            button(reader.root,"Exam").performClick();
            ExamAccessTestSupport.grant(context,ACCOUNT,SESSION,
                    ExamAccessTestSupport.policy(2,false,false).put("treatment",permission.put("enabled",false)));
            button(reader.root,"Reveal answer").performClick();
            awaitUi(() -> text(reader.root).contains("restricted treatment access"));
            assertFalse(text(reader.root).contains("Fixture answer"));
            assertEquals(0,Transport.bookRequests);
        } finally { controller.pause().stop().destroy(); }
    }

    @Test public void blockedReaderRejectsCachedContentAndHasNoPasswordForm() throws Exception {
        grantBoth(); ExamAccessTestSupport.restrict(context,"davidson-24");
        ActivityController<Reader> controller=openReader();
        try {
            assertNotNull(button(controller.get().root,"Check section access"));
            assertNull(find(controller.get().root,EditText.class));
            assertFalse(text(controller.get().root).contains("Downloaded content"));
            assertTrue(ExamAccess.approved(context));assertEquals(ACCOUNT,book.current(SESSION));
            assertEquals(0,Transport.bookRequests);
        } finally { controller.pause().stop().destroy(); }
    }

    @Test public void monitorLocksOpenBookWhenOwnerBlocksOnlyThatSection() throws Exception {
        grantBoth();Transport.examStatus="approved";Transport.policy=ExamAccessTestSupport.policy(1,false,false,"davidson-24");
        ActivityController<Reader> controller=openReader();
        try {
            Reader reader = controller.get();int initial=reader.generation;
            assertTrue(text(reader.root).contains("Downloaded content"));
            online();Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5));
            awaitUi(()->button(reader.root,"Check section access")!=null);
            assertFalse(reader.current(initial));assertFalse(text(reader.root).contains("Downloaded content"));
            assertTrue(ExamAccess.approved(context));assertTrue(ExamPolicy.allowed(context,"oxford-clinical"));
            assertFalse(ExamPolicy.allowed(context,"davidson-24"));assertEquals(ACCOUNT,book.current(SESSION));
        } finally { controller.pause().stop().destroy(); }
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
        static volatile JSONObject policy;
        @Implementation protected String session(){return session;}
        @Implementation protected String deviceId(){return device;}
        @Implementation protected AccountClient.Result request(String path,JSONObject body,String token)throws Exception {
            assertEquals(session,token);
            if(BookEdition.EXAM.request.equals(path)) {
                codeRequests++;requestedCode=body.getString("code");examStatus="approved";
                return new AccountClient.Result(200,ExamAccessTestSupport.approval(ACCOUNT));
            }
            if(BookEdition.EXAM.access.equals(path)) {
                examThread=Thread.currentThread();
                examRequests++;
                if(examFailure)throw new java.io.IOException("Synthetic exam service outage");
                JSONObject response=ExamAccessTestSupport.approval(ACCOUNT).put("status",examStatus)
                        .put("googleLinked",!"google_required".equals(examStatus));
                if (policy!=null) response.put("policy", policy);
                return new AccountClient.Result(examHttp,response);
            }
            bookRequests++;assertEquals(BookEdition.DAVIDSON.access,path);
            return new AccountClient.Result(200,ExamAccessTestSupport.approval(ACCOUNT));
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
