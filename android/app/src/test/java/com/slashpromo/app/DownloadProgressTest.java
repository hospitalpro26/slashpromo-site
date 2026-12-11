package com.slashpromo.app;

import android.app.Application;
import android.app.job.JobScheduler;
import android.content.Context;
import android.os.PersistableBundle;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,manifest=Config.NONE,application=Application.class,
    instrumentedPackages={"com.slashpromo.app"},shadows={BookOfflineAccessTest.Transport.class,
        BookOfflineAccessTest.DeviceKey.class})
public class DownloadProgressTest {
    private static final String ACCOUNT="1".repeat(32), OTHER="2".repeat(32);
    private Context context;
    private static final StudyTransfer.Kind BOOK=StudyTransfer.Kind.DAVIDSON;

    @Before public void setup() throws Exception{
        context=RuntimeEnvironment.getApplication();
        BookOfflineAccessTest.Transport.session=BookOfflineAccessTest.SESSION;
        BookOfflineAccessTest.DeviceKey.fail=false;
        ExamAccessTestSupport.grant(context);
        context.getSystemService(JobScheduler.class).cancelAll();
        context.getSharedPreferences("user_downloads",Context.MODE_PRIVATE).edit().clear().commit();
    }
    private void save(DownloadProgress.Stage stage,long received,long total,String message){
        StudyTransfer.saveProgress(context,BOOK,ACCOUNT,"",new DownloadProgress(stage,received,total,message));
    }

    @Test public void aNewAccountIsNotReportedAsQueuedOrDownloaded(){
        assertEquals(DownloadProgress.Stage.IDLE,StudyTransfer.progress(context,BOOK,ACCOUNT).stage);
        assertFalse(StudyTransfer.progress(context,BOOK,ACCOUNT).active());
        assertEquals(-1,StudyTransfer.progress(context,BOOK,ACCOUNT).percent());
    }
    @Test public void transferProgressPersistsAndIsScopedToAccount(){
        assertTrue(StudyTransfer.enqueue(context,BOOK,ACCOUNT,new PersistableBundle()));
        assertEquals(DownloadProgress.Stage.QUEUED,StudyTransfer.progress(context,BOOK,ACCOUNT).stage);
        save(DownloadProgress.Stage.DOWNLOADING,32_000_000,64_000_000,"Downloading");
        DownloadProgress restored=StudyTransfer.progress(context,BOOK,ACCOUNT);
        assertEquals(50,restored.percent());assertTrue(restored.determinate());
        assertEquals("Downloading · 50% · 32.0 / 64.0 MB",restored.detail());
        assertEquals(DownloadProgress.Stage.IDLE,StudyTransfer.progress(context,BOOK,OTHER).stage);
        assertTrue(StudyTransfer.status(context,BOOK,ACCOUNT).contains("50%"));
    }
    @Test public void fullBytesNeverMeanFinishedUntilVerificationAndInstallationFinish(){
        assertTrue(StudyTransfer.enqueue(context,BOOK,ACCOUNT,new PersistableBundle()));
        save(DownloadProgress.Stage.DOWNLOADING,64_000_000,64_000_000,"Downloading");
        assertEquals(99,StudyTransfer.progress(context,BOOK,ACCOUNT).percent());
        for(DownloadProgress.Stage stage:new DownloadProgress.Stage[]{DownloadProgress.Stage.VERIFYING,DownloadProgress.Stage.INSTALLING}){
            save(stage,64_000_000,64_000_000,"Checking files");
            DownloadProgress state=StudyTransfer.progress(context,BOOK,ACCOUNT);
            assertFalse(state.determinate());assertEquals(-1,state.percent());assertTrue(state.active());
        }
        save(DownloadProgress.Stage.READY,64_000_000,64_000_000,"Complete");
        context.getSystemService(JobScheduler.class).cancelAll();
        assertEquals(100,StudyTransfer.progress(context,BOOK,ACCOUNT).percent());
        assertFalse(StudyTransfer.progress(context,BOOK,ACCOUNT).active());
    }
    @Test public void disappearingJobAndExplicitPauseCannotLeaveAnEndlessDownloadingLabel(){
        assertTrue(StudyTransfer.enqueue(context,BOOK,ACCOUNT,new PersistableBundle()));
        save(DownloadProgress.Stage.DOWNLOADING,8_000_000,64_000_000,"Downloading");
        context.getSystemService(JobScheduler.class).cancelAll();
        assertEquals(DownloadProgress.Stage.PAUSED,StudyTransfer.progress(context,BOOK,ACCOUNT).stage);
        assertTrue(StudyTransfer.enqueue(context,BOOK,ACCOUNT,new PersistableBundle()));
        save(DownloadProgress.Stage.DOWNLOADING,12_000_000,64_000_000,"Downloading");
        StudyTransfer.cancel(context,BOOK,ACCOUNT);
        DownloadProgress paused=StudyTransfer.progress(context,BOOK,ACCOUNT);
        assertEquals(DownloadProgress.Stage.PAUSED,paused.stage);assertEquals(12_000_000,paused.received);
        assertFalse(paused.active());assertFalse(StudyTransfer.pending(context,BOOK,ACCOUNT));
    }
    @Test public void filesSavedWithoutOfflineApprovalAreNotShownAsComplete(){
        save(DownloadProgress.Stage.SAVED,64_000_000,64_000_000,"Download saved. Open the book online to enable offline reading.");
        DownloadProgress state=StudyTransfer.progress(context,BOOK,ACCOUNT);
        assertFalse(state.active());assertFalse(state.determinate());assertEquals(-1,state.percent());
        assertTrue(state.detail().contains("Open the book online"));
    }
}
