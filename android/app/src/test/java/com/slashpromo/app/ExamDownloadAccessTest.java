package com.slashpromo.app;

import android.app.Application;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.content.Context;
import android.os.PersistableBundle;
import java.io.IOException;
import java.util.Collections;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

/** Real encrypted Exam grants protect every queue and persisted worker entry point. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,manifest=Config.NONE,application=Application.class,
    instrumentedPackages={"com.slashpromo.app"},shadows={BookOfflineAccessTest.Transport.class,
        BookOfflineAccessTest.DeviceKey.class,ExamDownloadAccessTest.ChapterKey.class})
public class ExamDownloadAccessTest {
    @org.robolectric.annotation.Implements(value=ShortCaseOffline.class,isInAndroidSdk=false)
    public static class ChapterKey {
        @org.robolectric.annotation.Implementation protected static javax.crypto.SecretKey deviceKey() {
            return MlcCrypto.aes(new byte[32]);
        }
    }

    private static final String ACCOUNT=BookOfflineAccessTest.ACCOUNT, SESSION=BookOfflineAccessTest.SESSION;
    private Context context;
    private JobScheduler scheduler;
    private ToacsDownloadController downloads;

    @Before public void setup() {
        context=RuntimeEnvironment.getApplication();
        BookOfflineAccessTest.Transport.session=SESSION;
        BookOfflineAccessTest.DeviceKey.fail=false;
        scheduler=context.getSystemService(JobScheduler.class);
        scheduler.cancelAll();
        context.getSharedPreferences("user_downloads",Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("selected_study_downloads",Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("toacs.download.jobs.v1",Context.MODE_PRIVATE).edit().clear().commit();
        ExamAccessTestSupport.revoke(context);
        new OxfordClinicalOffline(context,new AccountClient(context),BookEdition.TIPS).revoke();
        downloads=new ToacsDownloadController(context);
    }

    private static ToacsCatalog.Entry entry(ToacsCategory category) throws Exception {
        String digest="0".repeat(64);
        JSONObject manifest=new JSONObject().put("schemaVersion",1).put("category",category.id)
                .put("version",1).put("stationCount",1).put("sha256",new JSONObject());
        JSONObject pack=new JSONObject().put("archiveSha256",digest).put("archiveBytes",1)
                .put("filename","toacs-"+category.id+"-"+digest+".zip").put("manifest",manifest);
        return ToacsCatalog.readEntry(category,"study-packs-"+"a".repeat(24),pack);
    }

    private static JobParameters parameters(JobInfo info) {
        JobParameters params=Shadow.newInstanceOf(JobParameters.class);
        ReflectionHelpers.setField(params,"extras",info.getExtras());
        ReflectionHelpers.setField(params,"jobId",info.getId());
        return params;
    }

    @Test public void registrationAloneCannotQueueAnyStudyDownload() throws Exception {
        assertFalse(StudyTransfer.enqueue(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT,new PersistableBundle()));
        assertFalse(BulkStudyService.start(context,Collections.singletonMap(ToacsCategory.NEURO,entry(ToacsCategory.NEURO))));
        assertThrows(IOException.class,()->downloads.enqueueSelected(context,ToacsCategory.NEURO,entry(ToacsCategory.NEURO),false));
        assertTrue(scheduler.getAllPendingJobs().isEmpty());
        assertFalse(BulkStudyService.selected(context,ToacsCategory.NEURO));
    }

    @Test public void individualBookApprovalDoesNotReplaceExamApproval() throws Exception {
        new OxfordClinicalOffline(context,new AccountClient(context),BookEdition.DAVIDSON).accept(ACCOUNT,1,SESSION);
        new OxfordClinicalOffline(context,new AccountClient(context),BookEdition.TIPS).accept(ACCOUNT,1,SESSION);
        assertFalse(StudyTransfer.enqueue(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT,new PersistableBundle()));
        assertThrows(IOException.class,()->downloads.enqueueSelected(context,ToacsCategory.TIPS_NEUROLOGY,
                entry(ToacsCategory.TIPS_NEUROLOGY),false));
    }

    @Test public void oneExamUnlockCoversBookAndTipsQueuesWithoutChildCodes() throws Exception {
        ExamAccessTestSupport.grant(context);
        assertTrue(StudyTransfer.enqueue(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT,new PersistableBundle()));
        assertTrue(downloads.enqueueSelected(context,ToacsCategory.NEURO,entry(ToacsCategory.NEURO),false)>=0);
        assertTrue(downloads.enqueueSelected(context,ToacsCategory.TIPS_NEUROLOGY,
                entry(ToacsCategory.TIPS_NEUROLOGY),false)>=0);
        assertTrue(BulkStudyService.start(context,Collections.singletonMap(ToacsCategory.TIPS_INFECTIOUS,
                entry(ToacsCategory.TIPS_INFECTIOUS))));
    }

    private void setPdf(int revision, boolean original, String... blocked)throws Exception {
        JSONObject policy=ExamAccessTestSupport.policy(revision,false,false,blocked);
        policy.put("treatment",new JSONObject().put("enabled",true).put("neurology",true)
                .put("cardiology",true).put("originalPdf",original));
        ExamAccessTestSupport.grant(context,ACCOUNT,SESSION,policy);
    }

    @Test public void originalPdfRequiresSpecificPermissionWithoutRevokingQuestionBanks()throws Exception {
        ExamAccessTestSupport.grant(context);
        assertFalse(StudyTransfer.enqueue(context,StudyTransfer.Kind.CMDT,ACCOUNT,new PersistableBundle()));
        setPdf(1,true);
        assertTrue(StudyTransfer.enqueue(context,StudyTransfer.Kind.CMDT,ACCOUNT,new PersistableBundle()));
        JobInfo queued=scheduler.getPendingJob(StudyTransfer.Kind.CMDT.id);
        setPdf(2,false);
        StudyTransfer service=Robolectric.buildService(StudyTransfer.class).create().get();
        assertFalse(service.onStartJob(parameters(queued)));
        assertFalse(service.onStopJob(parameters(queued)));
        assertTrue(StudyTransfer.examApprovedFor(context,StudyTransfer.Kind.CARDIO,ACCOUNT));
        assertTrue(ExamPolicy.treatment(context,"neurology"));
    }

    @Test public void sectionBanCoversQueuedWorkAndCmdtBanksWithoutBlockingOtherBooks() throws Exception {
        setPdf(0,true);
        assertTrue(StudyTransfer.enqueue(context,StudyTransfer.Kind.CMDT,ACCOUNT,new PersistableBundle()));
        JobInfo queued=scheduler.getPendingJob(StudyTransfer.Kind.CMDT.id);
        setPdf(1,true,"cmdt-2026","short-cases","long-cases");
        StudyTransfer service=Robolectric.buildService(StudyTransfer.class).create().get();
        assertFalse(service.onStartJob(parameters(queued)));
        assertFalse(service.onStopJob(parameters(queued)));
        for(StudyTransfer.Kind kind:StudyTransfer.Kind.values()){
            if(kind.edition==BookEdition.CMDT||kind==StudyTransfer.Kind.LONG||kind==StudyTransfer.Kind.SHORT)
                assertFalse(kind.name(),StudyTransfer.examApprovedFor(context,kind,ACCOUNT));
        }
        assertTrue(StudyTransfer.enqueue(context,StudyTransfer.Kind.OXFORD,ACCOUNT,new PersistableBundle()));
        assertTrue(StudyTransfer.enqueue(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT,new PersistableBundle()));
        assertTrue(StudyTransfer.examApprovedFor(context,StudyTransfer.Kind.DICTIONARY,""));
        assertTrue(StudyTransfer.examApprovedFor(context,StudyTransfer.Kind.ENGLISH,""));
        assertTrue(ExamAccess.approved(context));
    }

    @Test public void blockedPacksCannotBeQueuedReadOrInstalledThroughOtherRoutes() throws Exception {
        ExamAccessTestSupport.grant(context);
        ToacsCategory tips=ToacsCategory.TIPS_NEUROLOGY;
        new OxfordClinicalOffline(context,new AccountClient(context),BookEdition.TIPS).accept(ACCOUNT,1,SESSION);
        long selected=downloads.enqueueSelected(context,tips,entry(tips),false);
        ExamAccessTestSupport.restrict(context,"toacs-tips","clinical-cases","diagnostic-criteria",
                "hepatology","tuberculosis");
        ToacsPackStore store=new ToacsPackStore(context);
        for(ToacsCategory category:new ToacsCategory[]{tips,ToacsCategory.CLINICAL_RESP,ToacsCategory.CRITERIA,
                ToacsCategory.HEPASCITES,ToacsCategory.TB_MCQS}){
            assertFalse(BulkStudyService.start(context,Collections.singletonMap(category,entry(category))));
            assertThrows(IOException.class,()->downloads.enqueueSelected(context,category,entry(category),false));
            assertThrows(IOException.class,()->store.requireInstallAccess(category));
            assertThrows(IOException.class,()->store.openStations(category));
        }
        assertThrows(IOException.class,()->downloads.openCompleted(tips));
        assertThrows(IOException.class,()->new ToacsInstallCoordinator(context)
                .installCompleted(tips,selected,1,"0".repeat(64),new JSONObject()));
        assertTrue(downloads.enqueueSelected(context,ToacsCategory.HEPATOBILIARYCT,
                entry(ToacsCategory.HEPATOBILIARYCT),false)>=0);
        assertEquals(selected,new ToacsDownloadState(context).jobId(tips));
    }

    @Test public void blockedLongCasesInvalidateOfflineReadsButOtherSectionsRemainAvailable() throws Exception {
        ExamAccessTestSupport.grant(context);
        LongCaseOffline cache=new LongCaseOffline(context,new AccountClient(context));
        assertEquals(ACCOUNT,cache.current(SESSION));
        setPdf(1,true,"long-cases");
        assertThrows(SecurityException.class,()->cache.current(SESSION));
        assertTrue(StudyTransfer.examApprovedFor(context,StudyTransfer.Kind.SHORT,ACCOUNT));
        assertTrue(StudyTransfer.examApprovedFor(context,StudyTransfer.Kind.CMDT,ACCOUNT));
        ExamAccessTestSupport.grant(context,ACCOUNT,SESSION,ExamAccessTestSupport.policy(2,false,false));
        assertEquals(ACCOUNT,cache.current(SESSION));
    }

    @Test public void updatedExamUnlockReusesEncryptedChaptersButBanStopsReading() throws Exception {
        ExamAccessTestSupport.grant(context);
        ShortCaseOffline cache=new ShortCaseOffline(context,new AccountClient(context));
        ShortCaseChapter chapter=ShortCaseChapter.RESPIRATORY;
        byte[] data={1,2,3};
        String digest=MlcCrypto.hex(java.security.MessageDigest.getInstance("SHA-256").digest(data));
        ShortCaseOffline.Grant old=cache.accept(ACCOUNT,3,SESSION);
        cache.save(old,SESSION,chapter,new java.io.ByteArrayInputStream(data),data.length,digest,null);
        ShortCaseOffline.Grant fresh=cache.accept(ACCOUNT,1,SESSION);
        assertEquals(old.scope,fresh.scope);
        assertTrue(cache.saved(fresh,chapter));
        assertThrows(IOException.class,()->cache.open(old,SESSION,chapter));
        try(java.io.InputStream stream=cache.open(fresh,SESSION,chapter)){
            assertEquals(1,stream.read());
        }
        ExamAccessTestSupport.restrict(context,"short-cases");
        assertThrows(IOException.class,()->cache.open(fresh,SESSION,chapter));
        assertThrows(IOException.class,()->cache.accept(ACCOUNT,1,SESSION));
        assertTrue(cache.saved(fresh,chapter));
        ExamAccessTestSupport.grant(context,ACCOUNT,SESSION,ExamAccessTestSupport.policy(2,false,false));
        try(java.io.InputStream stream=cache.open(cache.current(SESSION),SESSION,chapter)){
            assertEquals(1,stream.read());
        }
    }

    @Test public void oneAccountCannotQueueAnotherAccountsBook() throws Exception {
        ExamAccessTestSupport.grant(context);
        String other="2".repeat(32);
        assertFalse(StudyTransfer.enqueue(context,StudyTransfer.Kind.DAVIDSON,other,new PersistableBundle()));
        assertFalse(StudyTransfer.pending(context,StudyTransfer.Kind.DAVIDSON,other));
    }

    @Test public void applicationUpdatesRemainAvailableWithoutExamRegistration() {
        BookOfflineAccessTest.Transport.session="";
        assertTrue(StudyTransfer.enqueue(context,StudyTransfer.Kind.UPDATE,"",new PersistableBundle()));
        assertTrue(StudyTransfer.pending(context,StudyTransfer.Kind.UPDATE,""));
    }

    @Test public void logoutBlocksQueuedBookWorkerAndKeepsItsProgress() throws Exception {
        ExamAccessTestSupport.grant(context);
        assertTrue(StudyTransfer.enqueue(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT,new PersistableBundle()));
        JobInfo queued=scheduler.getPendingJob(StudyTransfer.Kind.DAVIDSON.id);
        StudyTransfer.saveProgress(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT,"",
                new DownloadProgress(DownloadProgress.Stage.DOWNLOADING,321,1000,"Downloading"));
        BookOfflineAccessTest.Transport.session="";
        StudyTransfer service=Robolectric.buildService(StudyTransfer.class).create().get();
        assertFalse(service.onStartJob(parameters(queued)));
        assertEquals(DownloadProgress.Stage.PAUSED,StudyTransfer.progress(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT).stage);
        assertEquals(321,StudyTransfer.progress(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT).received);
        assertFalse(service.onStopJob(parameters(queued)));
        assertFalse(StudyTransfer.enqueue(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT,new PersistableBundle()));
    }

    @Test public void revocationStopsSelectedPackWorkerWithoutDroppingItsSelection() throws Exception {
        ExamAccessTestSupport.grant(context);
        assertTrue(BulkStudyService.start(context,Collections.singletonMap(ToacsCategory.NEURO,entry(ToacsCategory.NEURO))));
        ExamAccessTestSupport.revoke(context);
        BulkStudyService service=Robolectric.buildService(BulkStudyService.class).create().get();
        assertFalse(service.onStartJob(null));
        assertFalse(service.onStopJob(null));
        assertTrue(BulkStudyService.selected(context,ToacsCategory.NEURO));
    }

    @Test public void revokedExamCannotOpenOrInstallCompletedTransfers() throws Exception {
        ExamAccessTestSupport.grant(context);
        long selected=downloads.enqueueSelected(context,ToacsCategory.NEURO,entry(ToacsCategory.NEURO),false);
        ExamAccessTestSupport.revoke(context);
        IOException denied=assertThrows(IOException.class,()->downloads.openCompleted(ToacsCategory.NEURO));
        assertTrue(denied.getMessage().contains("Exam Preparation"));
        ToacsInstallCoordinator installer=new ToacsInstallCoordinator(context);
        assertThrows(IOException.class,()->installer.installCompleted(ToacsCategory.NEURO,selected,1,"0".repeat(64),new JSONObject()));
        assertEquals(selected,new ToacsDownloadState(context).jobId(ToacsCategory.NEURO));
    }


    @Test public void lostApprovalStillAllowsTheUserToCancelQueuedDownloads() throws Exception {
        ExamAccessTestSupport.grant(context);
        assertTrue(StudyTransfer.enqueue(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT,new PersistableBundle()));
        StudyTransfer.saveProgress(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT,"",
                new DownloadProgress(DownloadProgress.Stage.DOWNLOADING,321,1000,"Downloading"));
        long selected=downloads.enqueueSelected(context,ToacsCategory.NEURO,entry(ToacsCategory.NEURO),false);
        ExamAccessTestSupport.revoke(context);
        StudyTransfer.cancel(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT);
        assertFalse(StudyTransfer.pending(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT));
        assertEquals(321,StudyTransfer.progress(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT).received);
        assertTrue(downloads.discardJob(ToacsCategory.NEURO,selected));
        assertEquals(-1,new ToacsDownloadState(context).jobId(ToacsCategory.NEURO));
    }

    @Test public void expiredExamApprovalCannotQueueOrStartPersistedDownloads() throws Exception {
        ExamAccessTestSupport.grant(context);
        assertTrue(StudyTransfer.enqueue(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT,new PersistableBundle()));
        JobInfo queued=scheduler.getPendingJob(StudyTransfer.Kind.DAVIDSON.id);
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofDays(30));
        assertFalse(StudyTransfer.enqueue(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT,new PersistableBundle()));
        assertFalse(Robolectric.buildService(StudyTransfer.class).create().get().onStartJob(parameters(queued)));
        assertThrows(IOException.class,()->downloads.enqueueSelected(context,ToacsCategory.NEURO,entry(ToacsCategory.NEURO),false));
    }
}
