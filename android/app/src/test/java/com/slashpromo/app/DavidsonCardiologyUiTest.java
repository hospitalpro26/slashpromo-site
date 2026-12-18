package com.slashpromo.app;

import android.app.Application;
import android.app.job.JobScheduler;
import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.os.Looper;
import android.os.PersistableBundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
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

/** Real chapter routes and offline approval, with both chapters in a synthetic local index. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=Application.class,instrumentedPackages={"com.slashpromo.app"},
    shadows={BookOfflineAccessTest.Transport.class,BookOfflineAccessTest.DeviceKey.class,BookOfflineAccessTest.Connection.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class DavidsonCardiologyUiTest {
    private File directory;
    private OxfordClinicalOffline grant;
    private ActivityController<DavidsonActivity> controller;
    private DavidsonEndocrinology.Catalog cardiology,endocrine;
    private DavidsonEndocrinology.Topic cardiacManagement,endocrineManagement;

    @Before public void prepare() throws Exception {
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
        context.getSystemService(JobScheduler.class).cancelAll();
        context.getSharedPreferences("user_downloads",Context.MODE_PRIVATE).edit().clear().commit();
        grant=new OxfordClinicalOffline(context,new AccountClient(context),BookEdition.DAVIDSON);
        grant.revoke();grant.accept(BookOfflineAccessTest.ACCOUNT,3,BookOfflineAccessTest.SESSION);
        directory=DavidsonBook.directory(context,BookOfflineAccessTest.ACCOUNT);
        DavidsonOfflineStateTest.deleteFixture(directory);DavidsonOfflineStateTest.writeFixture(directory);
        cardiology=DavidsonEndocrinology.loadCardiology(context);endocrine=DavidsonEndocrinology.load(context);
        writeChapters();
        assertTrue(DavidsonOfflineState.isInstalled(directory));
    }

    private void writeChapters() throws Exception {
        try(SQLiteDatabase db=SQLiteDatabase.openDatabase(new File(directory,"study.db").getPath(),null,SQLiteDatabase.OPEN_READWRITE)){
            db.execSQL("INSERT INTO systems VALUES(6,'Cardiovascular system'),(9,'Endocrinology, metabolism and diabetes')");
            int id=100;
            for(DavidsonEndocrinology.Catalog catalog:new DavidsonEndocrinology.Catalog[]{cardiology,endocrine}){
                db.execSQL("INSERT INTO chapters VALUES(?,?,?,?,?)",new Object[]{catalog.chapter,catalog.chapter==16?6:9,catalog.title,catalog.indexPage+offset(catalog),catalog.last+offset(catalog)});
                for(int printed=catalog.indexPage;printed<=catalog.last;printed++){
                    db.execSQL("UPDATE pages SET chapter=?,label=? WHERE id=?",new Object[]{catalog.chapter,String.valueOf(printed),printed+offset(catalog)});
                    db.execSQL("INSERT INTO page_search(docid,body) VALUES(?,?)",new Object[]{printed+offset(catalog),"Synthetic "+catalog.title+" source page "+printed});
                }
                for(DavidsonEndocrinology.Group group:catalog.groups())for(DavidsonEndocrinology.Topic topic:catalog.groupTopics(group.id)){
                    insertTopic(db,id++,catalog,topic.title,topic.context,topic.start);
                }
                DavidsonEndocrinology.Topic management=withSection(catalog,"Management");
                assertNotNull(catalog.title+" needs a source Management heading",management);
                insertTopic(db,id++,catalog,"Management",management.title,section(management,"Management").first);
                DavidsonEndocrinology.Topic overview=withSection(catalog,"Overview");
                assertNotNull(catalog.title+" needs an Overview heading",overview);
                insertTopic(db,id++,catalog,"Overview",overview.title,section(overview,"Overview").first);
                if(catalog.chapter==16)cardiacManagement=management;else endocrineManagement=management;
            }
        }
    }

    @After public void cleanup(){
        if(controller!=null)controller.pause().stop().destroy();
        if(grant!=null)grant.revoke();
        RuntimeEnvironment.getApplication().getSystemService(JobScheduler.class).cancelAll();
        DavidsonOfflineStateTest.deleteFixture(directory);
    }

    @Test public void nestedCoronaryMenuRetainsItsChapterHistoryAndOriginalTab() throws Exception {
        open(null);tap("Cardiology");tap("Coronary artery disease");tap("Angina pectoris");
        assertNotNull(find(root(),"Cardiology · Coronary artery disease"));
        assertNotNull(find(root(),"Text form"));tap("Original pages");
        assertNotNull(find(root(),"Original · Page 426"));
        controller.recreate();settle();
        assertNotNull("Recreation retains this chapter and tab",find(root(),"Original · Page 426"));
        controller.get().onBackPressed();settle();
        assertNotNull(find(root(),"Acute coronary syndrome"));
        assertNull(find(root(),"Thyrotoxicosis"));
        controller.get().onBackPressed();settle();
        assertNotNull(find(root(),"Diseases of the aorta"));
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test public void sourceIndexUsesPrintedPage385InChapter16() throws Exception {
        open(null);tap("Cardiology");tap("Original chapter index · Page 385");
        assertNotNull(find(root(),"Cardiology · 385 · PDF 429 / 1428"));
        assertNotNull(find(root(),"Enlarge page · Full screen"));
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test public void cardiacSearchAndGlobalDeepLinkReuseTheApprovedBook() throws Exception {
        long bytes=DavidsonOfflineState.downloadedBytes(directory);
        open(new Intent(RuntimeEnvironment.getApplication(),DavidsonActivity.class).putExtra("query","Angina pectoris"));
        tap("Angina pectoris");assertNotNull(find(root(),"Cardiology · Coronary artery disease"));
        tap("Downloads & offline");assertNotNull(find(root(),"Read downloaded book"));
        tap("Read downloaded book");tap("Cardiology");tap("Search Cardiology");
        field(root()).setText("angina");settle();tap("Angina pectoris");
        assertNotNull(find(root(),"Text form"));
        assertEquals(bytes,DavidsonOfflineState.downloadedBytes(directory));
        assertTrue(RuntimeEnvironment.getApplication().getSystemService(JobScheduler.class).getAllPendingJobs().isEmpty());
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test public void chapterSearchDoesNotAddAnotherChaptersCondition() throws Exception {
        open(null);tap("Cardiology");tap("Search Cardiology");
        field(root()).setText("thyrotoxicosis");settle();
        assertNull("Endocrinology catalog extras must respect chapter scope",find(root(),"Thyrotoxicosis"));
        controller.get().onBackPressed();settle();controller.get().onBackPressed();settle();
        tap("Endocrinology");tap("Search Endocrinology");field(root()).setText("angina");settle();
        assertNull("Cardiology catalog extras must respect chapter scope",find(root(),"Angina pectoris"));
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test public void chapterPageTextSearchOpensItsMappedOriginalPageOffline() throws Exception {
        open(null);tap("Cardiology");tap("Search Cardiology");tap("Page text");
        field(root()).setText("source page 426");settle();tap("Cardiology · 426");
        assertNotNull(find(root(),"Cardiology · 426 · PDF 470 / 1428"));
        assertNotNull(find(root(),"Enlarge page · Full screen"));
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test public void repeatedManagementIndexHeadingsOpenTheirOwnChapterSection() throws Exception {
        open(null);tap("A–Z topic index");chooseLetter("M");
        tapRow("Management","Cardiology · "+cardiacManagement.title);
        assertNotNull(find(root(),cardiacManagement.title));
        assertNotNull(find(root(),"Cardiology · "+cardiology.group(cardiacManagement.group).title));
        assertExpanded("Management");
        controller.get().onBackPressed();settle();
        tapRow("Management","Endocrinology · "+endocrineManagement.title);
        assertNotNull(find(root(),endocrineManagement.title));
        assertNotNull(find(root(),"Endocrinology · "+endocrine.group(endocrineManagement.group).title));
        assertExpanded("Management");
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test public void repeatedOverviewIndexHeadingsDoNotCrossChapters() throws Exception {
        DavidsonEndocrinology.Topic cardiac=withSection(cardiology,"Overview"),endo=withSection(endocrine,"Overview");
        open(null);tap("A–Z topic index");chooseLetter("O");
        tapRow("Overview","Cardiology · "+cardiac.title);
        assertNotNull(find(root(),"Cardiology · "+cardiology.group(cardiac.group).title));
        assertExpanded("Overview");controller.get().onBackPressed();settle();
        tapRow("Overview","Endocrinology · "+endo.title);
        assertNotNull(find(root(),"Endocrinology · "+endocrine.group(endo.group).title));
        assertExpanded("Overview");
    }

    @Test public void cardiologyDeepLinkStillRequiresOfflineApprovalAndKeepsStoredFiles() throws Exception {
        ExamAccessTestSupport.restrict(RuntimeEnvironment.getApplication(),"davidson-24");
        open(new Intent(RuntimeEnvironment.getApplication(),DavidsonActivity.class).putExtra("query","Angina pectoris"));
        assertNotNull(find(root(),"Check section access"));
        assertNull(find(root(),"Angina pectoris"));assertNull(find(root(),"Text form"));
        assertTrue(DavidsonOfflineState.isInstalled(directory));assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test @Config(shadows={DavidsonEndocrinologyUiTest.ControlledReader.class})
    public void cardiologyTextProgressIsLocalAndDoesNotStartAnotherBookDownload() throws Exception {
        DavidsonEndocrinologyUiTest.ControlledReader.requests.clear();
        long bytes=DavidsonOfflineState.downloadedBytes(directory);
        open(null);tap("Cardiology");tap("Coronary artery disease");tapImmediately("Angina pectoris");
        DavidsonEndocrinologyUiTest.ReadRequest request=DavidsonEndocrinologyUiTest.ControlledReader.requests.poll(10,TimeUnit.SECONDS);
        assertNotNull("The local Cardiology text reader must start",request);
        request.progress.update("Preparing text · Page 426",1,4);Shadows.shadowOf(Looper.getMainLooper()).idle();
        ProgressBar bar=root().findViewWithTag("davidson-text-progress");assertNotNull(bar);
        assertFalse(bar.isIndeterminate());assertEquals(25,bar.getProgress());
        TextView status=root().findViewWithTag("davidson-text-status");assertTrue(status.getText().toString().contains("25%"));
        assertNotNull(find(root(),"Book download complete · No internet needed"));
        request.finish("Synthetic cardiac source text");settle();
        assertNotNull(find(root(),"Synthetic cardiac source text"));
        assertNull(root().findViewWithTag("davidson-text-progress"));
        assertEquals(bytes,DavidsonOfflineState.downloadedBytes(directory));
        assertFalse(StudyTransfer.pending(RuntimeEnvironment.getApplication(),StudyTransfer.Kind.DAVIDSON,BookOfflineAccessTest.ACCOUNT));
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test public void portionStatusShowsTheInstalledBookAndDoesNotDownloadItAgain() throws Exception {
        long bytes=DavidsonOfflineState.downloadedBytes(directory);
        open(null);tap("Cardiology");
        assertEquals("Cardiology · Downloaded · 100%",chapterStatus().getText().toString());
        assertEquals(100,chapterProgress().getProgress());assertFalse(chapterProgress().isIndeterminate());
        assertNotNull(find(root(),"Original pages and text source are saved on this device. Topic text is prepared locally when opened. No separate download needed."));
        tap("Coronary artery disease");
        assertEquals("Cardiology · Downloaded · 100%",chapterStatus().getText().toString());
        tap("Angina pectoris");
        assertEquals("Cardiology · Downloaded · 100%",chapterStatus().getText().toString());
        tap("Downloads & offline");
        assertEquals("Cardiology · Downloaded · 100%",chapterStatus().getText().toString());
        assertNotNull(find(root(),"Read downloaded book"));
        assertEquals(bytes,DavidsonOfflineState.downloadedBytes(directory));
        assertTrue(RuntimeEnvironment.getApplication().getSystemService(JobScheduler.class).getAllPendingJobs().isEmpty());
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test public void missingPortionShowsLiveBookPercentageAndWaitsForVerifiedInstallation() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        DavidsonOfflineStateTest.deleteFixture(directory);
        open(null);tap("Cardiology");
        assertEquals("Cardiology · Not downloaded",chapterStatus().getText().toString());
        assertNull(find(root(),"Text form"));
        assertTrue(StudyTransfer.enqueue(context,StudyTransfer.Kind.DAVIDSON,BookOfflineAccessTest.ACCOUNT,new PersistableBundle()));
        // Return to this screen after the user starts a persistent book transfer.
        controller.get().onBackPressed();settle();tap("Cardiology");tick();
        assertTrue(chapterProgress().isIndeterminate());
        progress(DownloadProgress.Stage.DOWNLOADING,16_000_000,64_000_000,"Downloading");tick();
        assertEquals("Cardiology · Downloading · 25%",chapterStatus().getText().toString());
        assertEquals(25,chapterProgress().getProgress());assertFalse(chapterProgress().isIndeterminate());
        progress(DownloadProgress.Stage.DOWNLOADING,32_000_000,64_000_000,"Downloading");tick();
        assertEquals("Cardiology · Downloading · 50%",chapterStatus().getText().toString());
        assertEquals(50,chapterProgress().getProgress());
        progress(DownloadProgress.Stage.DOWNLOADING,64_000_000,64_000_000,"Downloading");tick();
        assertEquals("Received bytes are not a verified offline book",99,chapterProgress().getProgress());
        assertNull(find(root(),"Cardiology · Downloaded · 100%"));
        progress(DownloadProgress.Stage.VERIFYING,64_000_000,64_000_000,"Verifying download…");tick();
        assertTrue(chapterProgress().isIndeterminate());
        progress(DownloadProgress.Stage.INSTALLING,64_000_000,64_000_000,"Installing original pages and search…");tick();
        assertTrue(chapterProgress().isIndeterminate());
        assertNull(find(root(),"Cardiology · Downloaded · 100%"));
        DavidsonOfflineStateTest.writeFixture(directory);writeChapters();
        progress(DownloadProgress.Stage.READY,64_000_000,64_000_000,"Complete");
        context.getSystemService(JobScheduler.class).cancelAll();tick();settle();
        assertEquals("Cardiology · Downloaded · 100%",chapterStatus().getText().toString());
        assertEquals(100,chapterProgress().getProgress());
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test public void stoppedPortionDownloadShowsPausedInsteadOfFrozenPercentage() throws Exception {
        Context context=RuntimeEnvironment.getApplication();DavidsonOfflineStateTest.deleteFixture(directory);
        open(null);assertTrue(StudyTransfer.enqueue(context,StudyTransfer.Kind.DAVIDSON,BookOfflineAccessTest.ACCOUNT,new PersistableBundle()));
        tap("Cardiology");progress(DownloadProgress.Stage.DOWNLOADING,32_000_000,64_000_000,"Downloading");tick();
        assertEquals("Cardiology · Downloading · 50%",chapterStatus().getText().toString());
        context.getSystemService(JobScheduler.class).cancelAll();tick();
        assertEquals("Cardiology · Download paused",chapterStatus().getText().toString());
        assertEquals(View.GONE,chapterProgress().getVisibility());
        assertNull(find(root(),"Cardiology · Downloaded · 100%"));
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    @Test public void missingPortionCannotClaimReadyFromOldDownloadHistory() throws Exception {
        DavidsonOfflineStateTest.deleteFixture(directory);
        progress(DownloadProgress.Stage.READY,64_000_000,64_000_000,"Complete");
        open(null);tap("Cardiology");
        assertEquals("Cardiology · Not downloaded",chapterStatus().getText().toString());
        assertNull(find(root(),"Cardiology · Downloaded · 100%"));
        tap("Coronary artery disease");tap("Angina pectoris");
        assertNull("No reader starts before its original book exists",find(root(),"Text form"));
        assertNull(root().findViewWithTag("davidson-text-progress"));
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }

    private TextView chapterStatus(){
        TextView status=root().findViewWithTag("davidson-chapter-16-status");assertNotNull("Cardiology needs a clearly labelled download status",status);return status;
    }
    private ProgressBar chapterProgress(){
        ProgressBar progress=root().findViewWithTag("davidson-chapter-16-progress");assertNotNull("Cardiology needs its own progress indicator",progress);return progress;
    }
    private static void progress(DownloadProgress.Stage stage,long bytes,long total,String message){
        StudyTransfer.saveProgress(RuntimeEnvironment.getApplication(),StudyTransfer.Kind.DAVIDSON,
                BookOfflineAccessTest.ACCOUNT,"",new DownloadProgress(stage,bytes,total,message));
    }
    private static void tick(){Shadows.shadowOf(Looper.getMainLooper()).idleFor(900,TimeUnit.MILLISECONDS);}

    private static int offset(DavidsonEndocrinology.Catalog catalog){return catalog.chapter==16?44:51;}
    private static void insertTopic(SQLiteDatabase db,int id,DavidsonEndocrinology.Catalog catalog,String title,String context,int page){
        db.execSQL("INSERT INTO topics VALUES(?,?,?,?,?,0,0)",new Object[]{id,catalog.chapter,title,context,page+offset(catalog)});
        db.execSQL("INSERT INTO topic_search(docid,title) VALUES(?,?)",new Object[]{id,title+" "+context});
    }
    private static DavidsonEndocrinology.Topic withSection(DavidsonEndocrinology.Catalog catalog,String title){
        for(DavidsonEndocrinology.Group group:catalog.groups())for(DavidsonEndocrinology.Topic topic:catalog.groupTopics(group.id))
            if(section(topic,title)!=null)return topic;
        return null;
    }
    private static DavidsonEndocrinology.Section section(DavidsonEndocrinology.Topic topic,String title){
        for(DavidsonEndocrinology.Section section:topic.sections)if(section.title.equals(title))return section;
        return null;
    }
    private View root(){return controller.get().root;}
    private void open(Intent intent) throws Exception {
        controller=(intent==null?Robolectric.buildActivity(DavidsonActivity.class):Robolectric.buildActivity(DavidsonActivity.class,intent)).create().start().resume();settle();
    }
    private void settle() throws Exception {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(200,TimeUnit.MILLISECONDS);
        controller.get().worker.submit(()->{}).get(10,TimeUnit.SECONDS);
        controller.get().endocrineWorker.submit(()->{}).get(10,TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private void tapImmediately(String text){
        View target=find(root(),text);assertNotNull("Missing control: "+text,target);
        while(!target.isClickable()&&target.getParent() instanceof View)target=(View)target.getParent();
        assertTrue("Could not open "+text,target.performClick());Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private void tap(String text) throws Exception {tapImmediately(text);settle();}
    private void tapRow(String title,String context) throws Exception {
        View target=findRow(root(),title,context);assertNotNull("Missing indexed row: "+title+" / "+context,target);
        assertTrue(target.performClick());settle();
    }
    private void chooseLetter(String letter) throws Exception {
        tap("Choose letter · A");android.app.AlertDialog dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);int index=letter.charAt(0)-'A';dialog.getListView().performItemClick(null,index,index);settle();
    }
    private void assertExpanded(String title){
        View heading=find(root(),title);assertNotNull(heading);ViewGroup section=(ViewGroup)heading.getParent();
        assertTrue("The indexed section must open immediately",section.getChildCount()>1&&section.getChildAt(1).getVisibility()==View.VISIBLE);
    }
    private static View findRow(View view,String title,String context){
        if(view.isClickable()&&find(view,title)!=null&&view.getContentDescription()!=null&&view.getContentDescription().toString().contains(context))return view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){
            View found=findRow(((ViewGroup)view).getChildAt(i),title,context);if(found!=null)return found;
        }
        return null;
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
}
