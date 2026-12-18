package com.slashpromo.app;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.io.File;
import java.io.InterruptedIOException;
import java.util.Collections;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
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
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;

/** Real nested reader screens, an encrypted offline grant and a synthetic local index. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=Application.class,instrumentedPackages={"com.slashpromo.app"},
    shadows={BookOfflineAccessTest.Transport.class,BookOfflineAccessTest.DeviceKey.class,BookOfflineAccessTest.Connection.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class DavidsonEndocrinologyUiTest {
    private File directory;
    private OxfordClinicalOffline grant;
    private ActivityController<DavidsonActivity> controller;

    @Before public void prepare() throws Exception {
        ControlledReader.requests.clear();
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
        grant=new OxfordClinicalOffline(context,new AccountClient(context),BookEdition.DAVIDSON);
        grant.revoke();grant.accept(BookOfflineAccessTest.ACCOUNT,3,BookOfflineAccessTest.SESSION);
        directory=DavidsonBook.directory(context,BookOfflineAccessTest.ACCOUNT);
        DavidsonOfflineStateTest.deleteFixture(directory);DavidsonOfflineStateTest.writeFixture(directory);
        try(SQLiteDatabase db=SQLiteDatabase.openDatabase(new File(directory,"study.db").getPath(),null,SQLiteDatabase.OPEN_READWRITE)){
            db.execSQL("INSERT INTO systems VALUES(9,'Endocrinology, metabolism and diabetes')");
            db.execSQL("INSERT INTO chapters VALUES(20,9,'Endocrinology',99,153)");
            for(int printed=647;printed<=701;printed++){
                int physical=printed-548;
                db.execSQL("UPDATE pages SET chapter=20,label=? WHERE id=?",new Object[]{String.valueOf(printed),physical});
                db.execSQL("INSERT INTO page_search(docid,body) VALUES(?,?)",new Object[]{physical,"Synthetic endocrine source page "+printed});
            }
            int id=100;
            DavidsonEndocrinology.Catalog catalog=DavidsonEndocrinology.load(context);
            for(DavidsonEndocrinology.Group group:catalog.groups())for(DavidsonEndocrinology.Topic topic:catalog.groupTopics(group.id)){
                db.execSQL("INSERT INTO topics VALUES(?,20,?,?,?,0,0)",new Object[]{id,topic.title,topic.context,topic.first-548});
                db.execSQL("INSERT INTO topic_search(docid,title) VALUES(?,?)",new Object[]{id,topic.title+" "+topic.context});id++;
            }
            db.execSQL("INSERT INTO topics VALUES(?,20,'Management','Thyrotoxicosis',106,2,0.3)",new Object[]{id});
            db.execSQL("INSERT INTO topic_search(docid,title) VALUES(?,'Management Thyrotoxicosis')",new Object[]{id});
        }
        assertTrue(DavidsonOfflineState.isInstalled(directory));
    }

    @After public void cleanup(){
        if(controller!=null)controller.pause().stop().destroy();
        if(grant!=null)grant.revoke();
        DavidsonOfflineStateTest.deleteFixture(directory);
    }

    @Test @Config(shadows={ControlledReader.class})
    public void preparingLocalTextHasRealProgressWithoutStartingAnotherDownload() throws Exception {
        long bytes=DavidsonOfflineState.downloadedBytes(directory);
        open(null);tap("Endocrinology");tap("The thyroid gland");tapImmediately("Thyrotoxicosis");
        ReadRequest request=nextRead();
        assertNotNull(find(controller.get().root,"Book download complete · No internet needed"));
        ProgressBar bar=controller.get().root.findViewWithTag("davidson-text-progress");
        assertNotNull("Text preparation must have its own visible progress control",bar);
        request.progress.update("Preparing text · Page 652",1,4);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(bar.isIndeterminate());assertEquals(25,bar.getProgress());
        TextView status=controller.get().root.findViewWithTag("davidson-text-status");
        assertTrue(status.getText().toString().contains("25%"));
        request.finish("Synthetic prepared overview");settle();
        assertNotNull(find(controller.get().root,"Synthetic prepared overview"));
        assertNull(controller.get().root.findViewWithTag("davidson-text-progress"));
        assertEquals(bytes,DavidsonOfflineState.downloadedBytes(directory));
        assertFalse(StudyTransfer.pending(RuntimeEnvironment.getApplication(),StudyTransfer.Kind.DAVIDSON,BookOfflineAccessTest.ACCOUNT));
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test @Config(shadows={ControlledReader.class})
    public void changingSectionCancelsOldPreparationAndShowsOnlyTheNewAnswer() throws Exception {
        open(null);tap("Endocrinology");tap("The thyroid gland");tapImmediately("Thyrotoxicosis");
        ReadRequest overview=nextRead();
        tapImmediately("Management");
        assertTrue("The previous section must stop when another one is selected",overview.interrupted.await(10,TimeUnit.SECONDS));
        ReadRequest management=nextRead();
        assertNotEquals(overview.section,management.section);
        overview.progress.update("Stale preparation must stay hidden",3,4);
        management.finish("Synthetic management answer");settle();
        assertNotNull(find(controller.get().root,"Synthetic management answer"));
        assertNull(find(controller.get().root,"Stale preparation must stay hidden"));
        assertFalse(StudyTransfer.pending(RuntimeEnvironment.getApplication(),StudyTransfer.Kind.DAVIDSON,BookOfflineAccessTest.ACCOUNT));
    }

    @Test @Config(shadows={ControlledReader.class})
    public void slowTextPreparationOffersRetryAndOriginalPageInsteadOfAnEndlessSpinner() throws Exception {
        open(null);tap("Endocrinology");tap("The thyroid gland");tapImmediately("Thyrotoxicosis");
        ReadRequest first=nextRead();
        assertNotNull("The original page should be available while text is being prepared",find(controller.get().root,"View original page"));
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(61,TimeUnit.SECONDS);
        assertTrue(first.interrupted.await(10,TimeUnit.SECONDS));
        assertNotNull(find(controller.get().root,"Retry"));
        assertNotNull(find(controller.get().root,"View original page"));
        assertNull(controller.get().root.findViewWithTag("davidson-text-progress"));
        tapImmediately("Retry");
        ReadRequest retry=nextRead();retry.finish("Synthetic answer after retry");settle();
        assertNotNull(find(controller.get().root,"Synthetic answer after retry"));
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test @Config(shadows={ControlledReader.class})
    public void leavingTopicCancelsPreparationWithoutBlockingTheBookMenus() throws Exception {
        open(null);tap("Endocrinology");tap("The thyroid gland");tapImmediately("Thyrotoxicosis");
        ReadRequest request=nextRead();
        controller.get().onBackPressed();Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(request.interrupted.await(10,TimeUnit.SECONDS));
        assertNotNull(find(controller.get().root,"Hypothyroidism"));
        request.progress.update("Stale text progress",1,2);
        request.preview("Stale text preview");
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull(controller.get().root.findViewWithTag("davidson-text-progress"));
        assertNull(find(controller.get().root,"Stale text progress"));
        assertNull(find(controller.get().root,"Stale text preview"));
        tapImmediately("Thyrotoxicosis");ReadRequest retry=nextRead();
        retry.finish("Synthetic reopened overview");settle();
        assertNotNull(find(controller.get().root,"Synthetic reopened overview"));
    }

    @Test @Config(shadows={ControlledReader.class})
    public void preparedTextAppearsBeforeIllustrationsAndSurvivesTheirTimeout() throws Exception {
        open(null);tap("Endocrinology");tap("The thyroid gland");tapImmediately("Thyrotoxicosis");
        ReadRequest request=nextRead();
        request.preview("Synthetic text ready before illustrations");
        request.progress.update("Preparing illustration · page 652",1,2);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(find(controller.get().root,"Synthetic text ready before illustrations"));
        assertEquals("The full answer is still being prepared",1,request.finish.getCount());
        ProgressBar bar=controller.get().root.findViewWithTag("davidson-text-progress");
        assertNotNull(bar);assertEquals(50,bar.getProgress());
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(61,TimeUnit.SECONDS);
        assertTrue(request.interrupted.await(10,TimeUnit.SECONDS));
        assertNotNull("A slow illustration must not remove already prepared text",
                find(controller.get().root,"Synthetic text ready before illustrations"));
        assertNotNull(find(controller.get().root,"Text ready · Illustrations could not be prepared. Open the original page or retry."));
        assertNotNull(find(controller.get().root,"Retry"));
        assertNotNull(find(controller.get().root,"View original page"));
        assertEquals(View.GONE,bar.getVisibility());
        request.preview("Late preview must not replace readable text");
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull(find(controller.get().root,"Late preview must not replace readable text"));
        assertNotNull(find(controller.get().root,"Synthetic text ready before illustrations"));
    }

    @Test public void nestedThyroidMenuKeepsParentHistoryAndTabStateOffline() throws Exception {
        open(null);
        tap("Endocrinology");tap("The thyroid gland");tap("Thyrotoxicosis");
        assertNotNull(find(controller.get().root,"Text form"));
        assertNotNull(find(controller.get().root,"Original pages"));
        tap("Original pages");
        assertNotNull(find(controller.get().root,"Original · Page 652"));
        controller.recreate();settle();
        assertNotNull("Recreating the activity must preserve the chosen tab",find(controller.get().root,"Original · Page 652"));
        controller.get().onBackPressed();settle();
        assertNotNull(find(controller.get().root,"Hypothyroidism"));
        assertNull(find(controller.get().root,"Original · Page 652"));
        controller.get().onBackPressed();settle();
        assertNotNull(find(controller.get().root,"The adrenal glands"));
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test public void offlineSearchOpensStructuredConditionAndReusesTheInstalledDownload() throws Exception {
        long bytes=DavidsonOfflineState.downloadedBytes(directory);
        open(null);tap("Endocrinology");tap("Search Endocrinology");
        EditText field=field(controller.get().root);assertNotNull(field);field.setText("thyrotoxicosis");settle();
        tap("Thyrotoxicosis");
        assertNotNull(find(controller.get().root,"Text form"));
        tap("Downloads & offline");
        assertNotNull(find(controller.get().root,"Read downloaded book"));
        assertEquals("Reading new menus must not replace an installed book",bytes,DavidsonOfflineState.downloadedBytes(directory));
        assertTrue(RuntimeEnvironment.getApplication().getSystemService(android.app.job.JobScheduler.class).getAllPendingJobs().isEmpty());
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test public void globalSearchDeepLinkUsesTheStructuredEndocrineReader() throws Exception {
        open(new Intent(RuntimeEnvironment.getApplication(),DavidsonActivity.class).putExtra("query","Thyrotoxicosis"));
        tap("Thyrotoxicosis");
        assertNotNull(find(controller.get().root,"Text form"));
        assertNotNull(find(controller.get().root,"Original pages"));
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test public void offlineApprovalIsStillRequiredForAnEndocrineSearchDeepLink() throws Exception {
        ExamAccessTestSupport.restrict(RuntimeEnvironment.getApplication(),"davidson-24");
        open(new Intent(RuntimeEnvironment.getApplication(),DavidsonActivity.class).putExtra("query","Thyrotoxicosis"));
        assertNotNull(find(controller.get().root,"Check section access"));
        assertNull(find(controller.get().root,"Thyrotoxicosis"));
        assertNull(find(controller.get().root,"Text form"));
        assertTrue(DavidsonOfflineState.isInstalled(directory));
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test public void chapterIndexOpensItsPrintedPageOutsideTheTextContentRange() throws Exception {
        open(null);tap("Endocrinology");tap("Original chapter index · Page 647");
        assertNotNull(find(controller.get().root,"Endocrinology · 647 · PDF 99 / 1428"));
        assertNotNull(find(controller.get().root,"Enlarge page · Full screen"));
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test public void aToZManagementHeadingKeepsItsLabelAndOpensTheMatchingConditionSection() throws Exception {
        open(null);tap("A–Z topic index");tap("Choose letter · A");
        android.app.AlertDialog dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        dialog.getListView().performItemClick(dialog.getListView().getChildAt(12),12,12);settle();
        assertNotNull("An M entry must retain its indexed heading",find(controller.get().root,"Management"));
        tap("Management");
        assertNotNull(find(controller.get().root,"Thyrotoxicosis"));
        View heading=find(controller.get().root,"Management");assertNotNull(heading);
        ViewGroup section=(ViewGroup)heading.getParent();
        assertTrue("The matching subsection must open immediately",section.getChildCount()>1&&section.getChildAt(1).getVisibility()==View.VISIBLE);
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    private void open(Intent intent) throws Exception {
        controller=(intent==null?Robolectric.buildActivity(DavidsonActivity.class):Robolectric.buildActivity(DavidsonActivity.class,intent))
                .create().start().resume();settle();
    }
    private void settle() throws Exception {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(200,TimeUnit.MILLISECONDS);
        controller.get().worker.submit(()->{}).get(10,TimeUnit.SECONDS);
        controller.get().endocrineWorker.submit(()->{}).get(10,TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private void tapImmediately(String text) {
        View target=find(controller.get().root,text);assertNotNull("Missing control: "+text,target);
        while(!target.isClickable()&&target.getParent() instanceof View)target=(View)target.getParent();
        assertTrue("Could not open "+text,target.performClick());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private void tap(String text) throws Exception {
        View target=find(controller.get().root,text);assertNotNull("Missing control: "+text,target);
        while(!target.isClickable()&&target.getParent() instanceof View)target=(View)target.getParent();
        assertTrue("Could not open "+text,target.performClick());settle();
    }
    private static TextView find(View view,String text){
        if(view instanceof TextView&&!(view instanceof EditText)&&text.contentEquals(((TextView)view).getText()))return (TextView)view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){
            TextView found=find(((ViewGroup)view).getChildAt(i),text);if(found!=null)return found;
        }
        return null;
    }
    private static EditText field(View view){
        if(view instanceof EditText)return (EditText)view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){
            EditText found=field(((ViewGroup)view).getChildAt(i));if(found!=null)return found;
        }
        return null;
    }

    private static ReadRequest nextRead() throws Exception {
        ReadRequest request=ControlledReader.requests.poll(10,TimeUnit.SECONDS);
        assertNotNull("Text preparation did not start",request);return request;
    }
    static final class ReadRequest {
        final String section;
        final DavidsonEndocrinology.ReadProgress progress;
        final CountDownLatch finish=new CountDownLatch(1),interrupted=new CountDownLatch(1);
        volatile String text="Synthetic prepared text";
        ReadRequest(String section,DavidsonEndocrinology.ReadProgress progress){this.section=section;this.progress=progress;}
        void finish(String answer){text=answer;finish.countDown();}
        void preview(String answer){progress.textReady(Collections.singletonList(new DavidsonEndocrinology.Block(answer,null,652)));}
    }
    /** Controllable IO boundary: the activity, approval and task cancellation still run unchanged. */
    @Implements(value=DavidsonEndocrinology.Catalog.class,isInAndroidSdk=false)
    public static class ControlledReader {
        static final BlockingQueue<ReadRequest> requests=new LinkedBlockingQueue<>();
        @Implementation protected DavidsonEndocrinology.Answer read(File directory,DavidsonEndocrinology.Section section,
                DavidsonEndocrinology.ReadProgress progress)throws Exception{
            ReadRequest request=new ReadRequest(section.id,progress);requests.add(request);
            try{
                if(!request.finish.await(30,TimeUnit.SECONDS))throw new java.io.IOException("Synthetic read timed out");
            }catch(InterruptedException cancelled){request.interrupted.countDown();throw new InterruptedIOException("Synthetic read cancelled");}
            return new DavidsonEndocrinology.Answer(Collections.singletonList(
                    new DavidsonEndocrinology.Block(request.text,null,section.first)));
        }
    }
}
