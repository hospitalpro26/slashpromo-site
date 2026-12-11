package com.slashpromo.app;

import android.app.Application;
import android.content.Context;
import android.app.job.JobScheduler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.ProgressBar;
import java.io.File;
import java.util.concurrent.TimeUnit;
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
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;

/** Opens the actual Davidson menus using an encrypted offline grant and synthetic local book index. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=Application.class,instrumentedPackages={"com.slashpromo.app"},
    shadows={BookOfflineAccessTest.Transport.class,BookOfflineAccessTest.DeviceKey.class,BookOfflineAccessTest.Connection.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class DavidsonOfflineUiTest {
    private File directory;
    private OxfordClinicalOffline cache;
    private ActivityController<DavidsonActivity> controller;

    @Before public void prepareOfflineBook() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        BookOfflineAccessTest.Transport.session=BookOfflineAccessTest.SESSION;
        BookOfflineAccessTest.Transport.status="approved";
        BookOfflineAccessTest.Transport.requests=0;
        BookOfflineAccessTest.Transport.fail=false;
        BookOfflineAccessTest.Transport.revision=3;
        BookOfflineAccessTest.DeviceKey.fail=false;
        BookOfflineAccessTest.Connection.connected=false;
        ExamAccessTestSupport.grant(context);
        BookOfflineAccessTest.Connection.validated=false;
        Settings.Global.putInt(context.getContentResolver(),Settings.Global.BOOT_COUNT,8);
        context.getSystemService(android.app.job.JobScheduler.class).cancelAll();
        context.getSharedPreferences("user_downloads",Context.MODE_PRIVATE).edit().clear().commit();
        cache=new OxfordClinicalOffline(context,new AccountClient(context),BookEdition.DAVIDSON);
        cache.revoke();cache.accept(BookOfflineAccessTest.ACCOUNT,3,BookOfflineAccessTest.SESSION);
        directory=DavidsonBook.directory(context,BookOfflineAccessTest.ACCOUNT);
        DavidsonOfflineStateTest.deleteFixture(directory);
        DavidsonOfflineStateTest.writeFixture(directory);
    }

    @After public void cleanup(){
        if(controller!=null)controller.pause().stop().destroy();
        if(cache!=null)cache.revoke();
        DavidsonOfflineStateTest.deleteFixture(directory);
    }

    @Test public void downloadedBookAndPancreatitisMenusOpenWithNoNetworkRequests() {
        controller=Robolectric.buildActivity(DavidsonActivity.class).create().start().resume();
        DavidsonActivity activity=controller.get();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        String ready="Downloaded · 100% · Book saved on this device";
        assertNotNull(find(activity.root,ready));
        tap(activity,"Downloads & offline");
        assertNotNull(find(activity.root,"Read downloaded book"));
        assertNotNull(find(activity.root,ready));
        tap(activity,"Read downloaded book");
        tap(activity,"A–Z topic index");
        tap(activity,"Acute pancreatitis");
        assertNotNull(find(activity.root,ready));
        assertNotNull(find(activity.root,"Overview"));
        assertNotNull(find(activity.root,"Causes"));
        tap(activity,"Original pages");
        assertNotNull(find(activity.root,"Original · Page 850"));
        assertNotNull(find(activity.root,"Original · Page 851"));
        assertNotNull(find(activity.root,"Original · Page 852"));
        tap(activity,"Text form");
        assertNotNull(find(activity.root,"Overview"));
        assertEquals("Offline navigation must not require the approval endpoint",0,BookOfflineAccessTest.Transport.requests);
    }

    @Test public void examRevocationCannotBeUndoneByBackOrAStaleTopicControl() throws Exception {
        controller=Robolectric.buildActivity(DavidsonActivity.class).create().start().resume();
        DavidsonActivity activity=controller.get();
        tap(activity,"A–Z topic index");tap(activity,"Acute pancreatitis");
        assertNotNull(find(activity.root,"Overview"));
        View stale=find(activity.root,"Original pages");assertNotNull(stale);
        while(!stale.isClickable()&&stale.getParent() instanceof View)stale=(View)stale.getParent();
        long savedBytes=DavidsonOfflineState.downloadedBytes(directory);
        ExamAccessTestSupport.revoke(activity);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(5,TimeUnit.SECONDS);
        assertNotNull(find(activity.root,"Unlock Exam Preparation"));
        stale.performClick();Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(find(activity.root,"Unlock Exam Preparation"));
        assertNull(find(activity.root,"Original · Page 850"));
        activity.onBackPressed();Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull(find(activity.root,"A–Z topic index"));assertNull(find(activity.root,"Overview"));
        assertEquals(BookOfflineAccessTest.ACCOUNT,cache.current(BookOfflineAccessTest.SESSION));
        assertEquals(savedBytes,DavidsonOfflineState.downloadedBytes(directory));
    }

    @Test public void downloadScreenUpdatesBytesAndPercentageThenWaitsForVerifiedInstallation() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        DavidsonOfflineStateTest.deleteFixture(directory);
        controller=Robolectric.buildActivity(DavidsonActivity.class).create().start().resume();
        DavidsonActivity activity=controller.get();
        assertTrue(StudyTransfer.enqueue(context,StudyTransfer.Kind.DAVIDSON,BookOfflineAccessTest.ACCOUNT,new PersistableBundle()));
        tap(activity,"Downloads & offline");
        tick();
        TextView status=activity.root.findViewWithTag("davidson-download-status");
        ProgressBar bar=activity.root.findViewWithTag("davidson-download-progress");
        assertNotNull(status);assertNotNull(bar);assertTrue(bar.isIndeterminate());
        assertTrue(status.getText().toString().contains("Waiting"));

        progress(DownloadProgress.Stage.DOWNLOADING,16_000_000,64_000_000,"Downloading");tick();
        assertFalse(bar.isIndeterminate());assertEquals(25,bar.getProgress());
        assertNotNull(find(activity.root,"Downloading · 25% · 16.0 / 64.0 MB"));
        progress(DownloadProgress.Stage.DOWNLOADING,64_000_000,64_000_000,"Downloading");tick();
        assertEquals("Receiving all bytes does not mean verification and installation succeeded",99,bar.getProgress());
        assertNull(find(activity.root,"Downloaded · 100% · Book saved on this device"));
        assertNull(find(activity.root,"Read downloaded book"));

        progress(DownloadProgress.Stage.VERIFYING,64_000_000,64_000_000,"Verifying download…");tick();
        assertTrue(bar.isIndeterminate());assertEquals("Verifying download…",status.getText().toString());
        progress(DownloadProgress.Stage.INSTALLING,64_000_000,64_000_000,"Installing original pages and search…");tick();
        assertTrue(bar.isIndeterminate());assertNull(find(activity.root,"Read downloaded book"));
        DavidsonOfflineStateTest.writeFixture(directory);
        progress(DownloadProgress.Stage.READY,64_000_000,64_000_000,"Complete");
        context.getSystemService(JobScheduler.class).cancelAll();tick();
        assertNotNull(find(activity.root,"Downloaded · 100% · Book saved on this device"));
        assertNotNull(find(activity.root,"Read downloaded book"));
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test public void existingBookRemainsReadableWhileItsTransferProgressUpdatesOnHome() {
        Context context=RuntimeEnvironment.getApplication();
        assertTrue(StudyTransfer.enqueue(context,StudyTransfer.Kind.DAVIDSON,BookOfflineAccessTest.ACCOUNT,new PersistableBundle()));
        controller=Robolectric.buildActivity(DavidsonActivity.class).create().start().resume();
        DavidsonActivity activity=controller.get();
        progress(DownloadProgress.Stage.DOWNLOADING,12_000_000,48_000_000,"Downloading");tick();
        ProgressBar bar=activity.root.findViewWithTag("davidson-download-progress");
        assertNotNull(bar);assertEquals(25,bar.getProgress());
        assertNotNull(find(activity.root,"Downloaded · 100% · Book saved on this device"));
        assertNotNull(find(activity.root,"A–Z topic index"));
        progress(DownloadProgress.Stage.DOWNLOADING,24_000_000,48_000_000,"Downloading");tick();
        assertEquals("Home must update progress without reopening the screen",50,bar.getProgress());
        tap(activity,"Downloads & offline");
        assertNotNull(find(activity.root,"Read downloaded book"));
        assertNotNull(find(activity.root,"Downloading · 50% · 24.0 / 48.0 MB"));
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test public void interruptedTransferDoesNotClaimDownloadedOrKeepAnUnchangingPercentage() {
        Context context=RuntimeEnvironment.getApplication();
        DavidsonOfflineStateTest.deleteFixture(directory);
        controller=Robolectric.buildActivity(DavidsonActivity.class).create().start().resume();
        DavidsonActivity activity=controller.get();
        assertTrue(StudyTransfer.enqueue(context,StudyTransfer.Kind.DAVIDSON,BookOfflineAccessTest.ACCOUNT,new PersistableBundle()));
        tap(activity,"Downloads & offline");
        progress(DownloadProgress.Stage.DOWNLOADING,32_000_000,64_000_000,"Downloading");tick();
        context.getSystemService(JobScheduler.class).cancelAll();tick();
        TextView status=activity.root.findViewWithTag("davidson-download-status");
        assertTrue(status.getText().toString().contains("paused"));
        assertNull(find(activity.root,"Read downloaded book"));
        assertNull(find(activity.root,"Downloaded · 100% · Book saved on this device"));
        assertNotNull(find(activity.root,"Download required for offline reading"));
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test public void historicalCompletionCannotClaimDownloadedAfterTheFilesAreMissing() {
        DavidsonOfflineStateTest.deleteFixture(directory);
        progress(DownloadProgress.Stage.READY,64_000_000,64_000_000,"Complete");
        controller=Robolectric.buildActivity(DavidsonActivity.class).create().start().resume();
        DavidsonActivity activity=controller.get();tap(activity,"Downloads & offline");
        assertNotNull(find(activity.root,"Downloaded files are unavailable. Please download again."));
        assertNotNull(find(activity.root,"Download required for offline reading"));
        assertNull(find(activity.root,"Downloaded · 100% · Book saved on this device"));
        assertNull(find(activity.root,"Download complete · 100%"));
        assertNull(find(activity.root,"Read downloaded book"));
        ProgressBar bar=activity.root.findViewWithTag("davidson-download-progress");
        assertNotNull(bar);assertEquals(View.GONE,bar.getVisibility());
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    private static void progress(DownloadProgress.Stage stage,long bytes,long total,String message){
        StudyTransfer.saveProgress(RuntimeEnvironment.getApplication(),StudyTransfer.Kind.DAVIDSON,
                BookOfflineAccessTest.ACCOUNT,"",new DownloadProgress(stage,bytes,total,message));
    }
    private static void tick(){Shadows.shadowOf(Looper.getMainLooper()).idleFor(900,TimeUnit.MILLISECONDS);}

    private static TextView find(View root,String label){
        if(root instanceof TextView&&label.contentEquals(((TextView)root).getText()))return (TextView)root;
        if(root instanceof ViewGroup){
            ViewGroup group=(ViewGroup)root;
            for(int i=0;i<group.getChildCount();i++){
                TextView found=find(group.getChildAt(i),label);if(found!=null)return found;
            }
        }
        return null;
    }
    private static void tap(DavidsonActivity activity,String label){
        View target=find(activity.root,label);assertNotNull("Missing control: "+label,target);
        while(!target.isClickable()&&target.getParent() instanceof View)target=(View)target.getParent();
        assertTrue("Control did not open: "+label,target.performClick());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
}
