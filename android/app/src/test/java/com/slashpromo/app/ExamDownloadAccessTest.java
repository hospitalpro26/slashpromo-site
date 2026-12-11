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
        BookOfflineAccessTest.DeviceKey.class})
public class ExamDownloadAccessTest {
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

    @Test public void approvedExamAccountCanQueueStudyWhileTipsStillNeedsItsOwnApproval() throws Exception {
        ExamAccessTestSupport.grant(context);
        assertTrue(StudyTransfer.enqueue(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT,new PersistableBundle()));
        assertTrue(downloads.enqueueSelected(context,ToacsCategory.NEURO,entry(ToacsCategory.NEURO),false)>=0);
        assertThrows(IOException.class,()->downloads.enqueueSelected(context,ToacsCategory.TIPS_NEUROLOGY,
                entry(ToacsCategory.TIPS_NEUROLOGY),false));
        assertFalse(BulkStudyService.start(context,Collections.singletonMap(ToacsCategory.TIPS_NEUROLOGY,
                entry(ToacsCategory.TIPS_NEUROLOGY))));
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
