package com.slashpromo.app;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.pdf.PdfDocument;
import android.net.ConnectivityManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=29)
public class CmdtReaderInstrumentedTest {
    private static final String ACCOUNT="acaabbcc00112233445566778899aa11";
    private static final String TOKEN="0101010101010101010101010101010101010101010101010101010101010101";
    @Test public void approvedOfflineReaderFindsTopicsAndOriginalPages()throws Exception{
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        AccountClient client=new AccountClient(context);
        File dir=CmdtBook.directory(context,ACCOUNT);
        int airplane=Settings.Global.getInt(context.getContentResolver(),Settings.Global.AIRPLANE_MODE_ON,0);
        try{
            ShortCaseOfflineInstrumentedTest.shell("cmd connectivity airplane-mode enable");
            ShortCaseOfflineInstrumentedTest.awaitAirplaneNetworkShutdown((ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE));
            client.saveSession(TOKEN);
            ExamDeviceGrant.allow(context,client,ACCOUNT,TOKEN,0);
            assertTrue(dir.mkdirs()||dir.isDirectory());
            createBook(dir);
            try(SQLiteDatabase db=CmdtBook.open(dir)){
                String[] words=CmdtBook.expressions("COPD");
                assertEquals("Android topic search",1,CmdtBook.searchTitles(db,words," AND c.id=9","COPD",0).size());
                assertEquals("Android page search",1,CmdtBook.searchPages(db,words," AND c.id=9",0).size());
                assertEquals("Single search term",1,CmdtBook.searchPages(db,CmdtBook.expressions("pulmonary"),"",0).size());
            }
            CmdtMcqBank.install(context,ACCOUNT,quizFixture(CmdtMcqBank.Subject.CARDIO));
            CmdtMcqBank.install(context,ACCOUNT,CmdtMcqBank.Subject.LUNG,quizFixture(CmdtMcqBank.Subject.LUNG));
            CmdtMcqBank.install(context,ACCOUNT,CmdtMcqBank.Subject.HEME,quizFixture(CmdtMcqBank.Subject.HEME));
            CmdtMcqBank.install(context,ACCOUNT,CmdtMcqBank.Subject.GI,quizFixture(CmdtMcqBank.Subject.GI));
            CmdtMcqBank.install(context,ACCOUNT,CmdtMcqBank.Subject.OBGYN,quizFixture(CmdtMcqBank.Subject.OBGYN));
            CmdtMcqBank.install(context,ACCOUNT,CmdtMcqBank.Subject.RHEUM,quizFixture(CmdtMcqBank.Subject.RHEUM));
            CmdtMcqBank.install(context,ACCOUNT,CmdtMcqBank.Subject.RENAL,quizFixture(CmdtMcqBank.Subject.RENAL));
            CmdtMcqBank.install(context,ACCOUNT,CmdtMcqBank.Subject.NEURO,quizFixture(CmdtMcqBank.Subject.NEURO));
            CmdtMcqBank.Subject[] added={CmdtMcqBank.Subject.ENDO,CmdtMcqBank.Subject.ID,CmdtMcqBank.Subject.EMERGENCY,
                    CmdtMcqBank.Subject.ONC, CmdtMcqBank.Subject.ORTHO, CmdtMcqBank.Subject.SEX, CmdtMcqBank.Subject.GENERAL, CmdtMcqBank.Subject.SENSE};
            for(CmdtMcqBank.Subject subject:added)
                CmdtMcqBank.install(context,ACCOUNT,subject,quizFixture(subject));
            assertNull(CmdtMcqBank.load(context,"f123456789abcdef0123456789abcdef"));
            ExamDeviceGrant.allow(context,client,ACCOUNT,TOKEN,1,BookEdition.CMDT.slug);
            assertTrue(ExamPolicy.allowed(context,BookEdition.OXFORD.slug,ACCOUNT));
            try(ActivityScenario<CmdtActivity> locked=ActivityScenario.launch(CmdtActivity.class)){
                await(locked,"Check section access");
                locked.onActivity(a->{
                    assertNull(field(a.body));assertNull(find(a.body,"Cardiovascular MCQs"));
                    assertNull(find(a.body,"Browse by system"));assertFalse(hasPage(a.body));
                });
            }
            android.content.Intent treatment=new android.content.Intent(context,CmdtActivity.class)
                    .putExtra("treatmentSystem","neurology").putExtra("treatmentPage",1)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            ExamDeviceGrant.allowTreatment(context,client,ACCOUNT,TOKEN,2,true,false);
            try(ActivityScenario<CmdtActivity> denied=ActivityScenario.launch(treatment)){
                await(denied,"This page requires owner permission");
                denied.onActivity(a->assertFalse(hasPage(a.body)));
                tap(denied,"Back to CMDT");
                await(denied,"Cardiovascular MCQs");
                tap(denied,"Pulmonology collection");tap(denied,"Pulmonary Disorders");
                denied.onActivity(a->assertNull(find(a.body,"Open original chapter")));
                tap(denied,"Asthma");await(denied,"Synthetic asthma note");
                denied.onActivity(a->assertNull(find(a.body,"Original print")));
            }
            ExamDeviceGrant.allowTreatment(context,client,ACCOUNT,TOKEN,3,false,true);
            try(ActivityScenario<CmdtActivity> denied=ActivityScenario.launch(treatment)){
                await(denied,"This page requires owner permission");
                denied.onActivity(a->assertFalse(hasPage(a.body)));
            }
            ExamDeviceGrant.allowTreatment(context,client,ACCOUNT,TOKEN,4,true,true);
            try(ActivityScenario<CmdtActivity> linked=ActivityScenario.launch(treatment)){
                await(linked,"Printed p. 1");
                ExamDeviceGrant.allowTreatment(context,client,ACCOUNT,TOKEN,5,true,false);
                linked.recreate();
                await(linked,"This page requires owner permission");
                linked.onActivity(a->assertFalse(hasPage(a.body)));
            }
            ExamDeviceGrant.allowTreatment(context,client,ACCOUNT,TOKEN,6,true,true);
            try(ActivityScenario<CmdtActivity> app=ActivityScenario.launch(CmdtActivity.class)){
                app.onActivity(a->{
                    android.content.SharedPreferences.Editor reset=a.getPreferences(0).edit();
                    for(String key:a.getPreferences(0).getAll().keySet())
                        if(key.startsWith("cmdt."+ACCOUNT+".mcq."))reset.remove(key);
                    reset.apply();
                });
                tap(app,"Cardiovascular MCQs");tap(app,"Synthetic set 1");tap(app,"Start all questions");await(app,"Synthetic item 1");
                app.onActivity(a->assertNull(find(a.body,"Synthetic explanation")));
                tap(app,"B. Two");await(app,"Correct · B. Two");await(app,"Synthetic explanation");
                tap(app,"Next question");await(app,"Synthetic item 2");app.onActivity(CmdtActivity::onBackPressed);
                await(app,"1 of 25 answered");await(app,"1 correct");tap(app,"Continue all questions");tap(app,"Previous question");
                await(app,"Correct · B. Two");app.onActivity(CmdtActivity::onBackPressed);app.onActivity(CmdtActivity::onBackPressed);app.onActivity(CmdtActivity::onBackPressed);
                tap(app,"Pulmonology MCQs");tap(app,"Synthetic set 1");tap(app,"Start all questions");await(app,"Respiratory item 1");
                app.onActivity(a->assertNull(find(a.body,"Synthetic explanation")));
                app.recreate();await(app,"Respiratory item 1");
                app.onActivity(CmdtActivity::onBackPressed);app.onActivity(CmdtActivity::onBackPressed);app.onActivity(CmdtActivity::onBackPressed);
                tap(app,"Hematology MCQs");tap(app,"Synthetic set 1");tap(app,"Start all questions");await(app,"Hematology item 1");
                app.onActivity(a->assertNull(find(a.body,"Synthetic explanation")));
                tap(app,"B. Two");await(app,"Correct · B. Two");app.recreate();await(app,"Correct · B. Two");
                app.onActivity(CmdtActivity::onBackPressed);app.onActivity(CmdtActivity::onBackPressed);app.onActivity(CmdtActivity::onBackPressed);
                tap(app,"Gastroenterology & Hepatology MCQs");tap(app,"Synthetic set 1");tap(app,"Start all questions");await(app,"Gastroenterology & Hepatology item 1");
                app.onActivity(a->assertNull(find(a.body,"Synthetic explanation")));
                tap(app,"B. Two");app.recreate();await(app,"Correct · B. Two");
                app.onActivity(CmdtActivity::onBackPressed);app.onActivity(CmdtActivity::onBackPressed);app.onActivity(CmdtActivity::onBackPressed);
                tap(app,"Breast, Gynecology & Obstetrics MCQs");tap(app,"Synthetic set 1");tap(app,"Start all questions");await(app,"Breast, Gynecology & Obstetrics item 1");
                app.onActivity(a->assertNull(find(a.body,"Synthetic explanation")));
                tap(app,"B. Two");app.recreate();await(app,"Correct · B. Two");
                app.onActivity(CmdtActivity::onBackPressed);app.onActivity(CmdtActivity::onBackPressed);app.onActivity(CmdtActivity::onBackPressed);
                tap(app,"Rheumatology, Immunology & Allergy MCQs");tap(app,"Synthetic set 1");tap(app,"Start all questions");await(app,"Rheumatology, Immunology & Allergy item 1");
                app.onActivity(a->assertNull(find(a.body,"Synthetic explanation")));
                tap(app,"B. Two");app.recreate();await(app,"Correct · B. Two");
                app.onActivity(CmdtActivity::onBackPressed);app.onActivity(CmdtActivity::onBackPressed);app.onActivity(CmdtActivity::onBackPressed);
                tap(app,"Nephrology & Urology MCQs");tap(app,"Synthetic set 1");tap(app,"Start all questions");await(app,"Nephrology & Urology item 1");
                app.onActivity(a->assertNull(find(a.body,"Synthetic explanation")));
                tap(app,"B. Two");app.recreate();await(app,"Correct · B. Two");
                app.onActivity(CmdtActivity::onBackPressed);app.onActivity(CmdtActivity::onBackPressed);app.onActivity(CmdtActivity::onBackPressed);
                tap(app,"Neurology & Psychiatry MCQs");tap(app,"Synthetic set 1");tap(app,"Start all questions");await(app,"Neurology & Psychiatry item 1");
                app.onActivity(a->assertNull(find(a.body,"Synthetic explanation")));
                tap(app,"B. Two");app.recreate();await(app,"Correct · B. Two");
                app.onActivity(CmdtActivity::onBackPressed);app.onActivity(CmdtActivity::onBackPressed);app.onActivity(CmdtActivity::onBackPressed);
                for(CmdtMcqBank.Subject subject:added){
                    tap(app,subject.label+" MCQs");tap(app,"Synthetic set 1");tap(app,"Start all questions");await(app,subject.label+" item 1");
                    app.onActivity(a->assertNull(find(a.body,"Synthetic explanation")));
                    tap(app,"B. Two");app.recreate();await(app,"Correct · B. Two");
                    app.onActivity(CmdtActivity::onBackPressed);app.onActivity(CmdtActivity::onBackPressed);app.onActivity(CmdtActivity::onBackPressed);
                }
                tap(app,"Pulmonology collection");tap(app,"Pulmonary Disorders");tap(app,"Asthma");
                await(app,"Synthetic asthma note");
                tap(app,"Practice recall");app.onActivity(a->assertFalse(find(a.body,"Synthetic asthma note").isShown()));
                tap(app,"Reveal answer");app.onActivity(a->assertTrue(find(a.body,"Synthetic asthma note").isShown()));
                tap(app,"Original print");await(app,"Printed p. 1");
                for(int i=0;i<100;i++){
                    AtomicBoolean rendered=new AtomicBoolean();app.onActivity(a->rendered.set(hasPage(a.body)));
                    if(rendered.get())break;SystemClock.sleep(50);
                }
                tap(app,"Enlarge page"); BookZoomChecks.check(app,true);
                app.onActivity(a->{assertTrue(hasPage(a.body));a.onBackPressed();a.onBackPressed();});
                tap(app,"Search within this chapter");
                app.onActivity(a->field(a.body).setText("COPD"));
                await(app,"Chronic obstructive pulmonary disease");
                tap(app,"Chronic obstructive pulmonary disease");await(app,"Synthetic airflow note");
            }
            try(ActivityScenario<CmdtActivity> app=ActivityScenario.launch(CmdtActivity.class)){
                await(app,"Browse by system");
                app.onActivity(a->a.startTransfer(StudyTransfer.Kind.CMDT));
                app.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
                assertTrue(StudyTransfer.pending(context,StudyTransfer.Kind.CMDT,ACCOUNT));
                android.app.job.JobInfo job=context.getSystemService(android.app.job.JobScheduler.class)
                        .getPendingJob(StudyTransfer.Kind.CMDT.id);
                assertTrue(job.isPersisted());
                if(android.os.Build.VERSION.SDK_INT>=34)assertTrue(job.isUserInitiated());
                app.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
                assertTrue(StudyTransfer.pending(context,StudyTransfer.Kind.CMDT,ACCOUNT));
            }finally{StudyTransfer.cancel(context,StudyTransfer.Kind.CMDT,ACCOUNT);}
            client.clearSession();
            assertFalse("Sign-out must invalidate CMDT",ExamPolicy.allowed(context,BookEdition.CMDT.slug,ACCOUNT));
        }finally{
            client.clearSession();
            for(File f:dir.listFiles()==null?new File[0]:dir.listFiles())f.delete();
            dir.delete();
            if(airplane==0)ShortCaseOfflineInstrumentedTest.shell("cmd connectivity airplane-mode disable");
        }
    }
    @Test public void davidsonBanBlocksInstalledPagesWithoutLockingCmdt()throws Exception{
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        AccountClient client=new AccountClient(context);
        File dir=DavidsonBook.directory(context,ACCOUNT);
        int airplane=Settings.Global.getInt(context.getContentResolver(),Settings.Global.AIRPLANE_MODE_ON,0);
        try{
            ShortCaseOfflineInstrumentedTest.shell("cmd connectivity airplane-mode enable");
            ShortCaseOfflineInstrumentedTest.awaitAirplaneNetworkShutdown((ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE));
            client.saveSession(TOKEN);
            ExamDeviceGrant.allow(context,client,ACCOUNT,TOKEN,0);
            assertTrue(dir.mkdirs()||dir.isDirectory());createDavidsonBook(dir);
            assertTrue("Complete synthetic Davidson download passes the real readiness check",DavidsonOfflineState.isInstalled(dir));
            try(android.os.ParcelFileDescriptor fd=android.os.ParcelFileDescriptor.open(new File(dir,"original.pdf"),android.os.ParcelFileDescriptor.MODE_READ_ONLY);
                    android.graphics.pdf.PdfRenderer pdf=new android.graphics.pdf.PdfRenderer(fd)){
                assertEquals("Every indexed synthetic page exists in the original PDF",DavidsonBook.PAGES,pdf.getPageCount());
            }
            android.content.Intent intent=new android.content.Intent(context,DavidsonActivity.class).putExtra("query","COPD")
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            ExamDeviceGrant.allow(context,client,ACCOUNT,TOKEN,1,BookEdition.DAVIDSON.slug);
            try(ActivityScenario<DavidsonActivity> locked=ActivityScenario.launch(intent)){
                assertDavidsonOfflineLocked(locked);
            }
            assertTrue("Section bans must keep the downloaded files",DavidsonOfflineState.isInstalled(dir));
            assertTrue(ExamPolicy.allowed(context,BookEdition.CMDT.slug,ACCOUNT));
            ExamDeviceGrant.allow(context,client,ACCOUNT,TOKEN,2);
            try(ActivityScenario<DavidsonActivity> app=ActivityScenario.launch(intent)){
                tap(app,"Chronic obstructive pulmonary disease");
                await(app,"Right column");tap(app,"Left column");
                AtomicBoolean rendered=new AtomicBoolean();
                for(int i=0;i<100&&!rendered.get();i++){
                    app.onActivity(a->rendered.set(hasPage(a.body)));if(!rendered.get())SystemClock.sleep(100);
                }
                assertTrue("Column view rendered the synthetic original PDF",rendered.get());
                app.onActivity(DavidsonActivity::onBackPressed);
                tap(app,"Page text");await(app,"Pulmonary Disorders");
                app.recreate();await(app,"Pulmonary Disorders");
            }
            ExamDeviceGrant.allow(context,client,ACCOUNT,TOKEN,3,BookEdition.DAVIDSON.slug);
            try(ActivityScenario<DavidsonActivity> lockedAgain=ActivityScenario.launch(intent)){
                assertDavidsonOfflineLocked(lockedAgain);
            }
            assertTrue("A restored ban must keep the downloaded files",DavidsonOfflineState.isInstalled(dir));
        }finally{
            client.clearSession();CmdtBook.discard(dir);
            if(airplane==0)ShortCaseOfflineInstrumentedTest.shell("cmd connectivity airplane-mode disable");
        }
    }
    @Test public void archiveRejectsAMismatchedSource()throws Exception{
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File stage=new File(context.getCacheDir(),"cmdt-fixture");assertTrue(stage.mkdir()||stage.isDirectory());
        try{
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            try(ZipOutputStream zip=new ZipOutputStream(bytes)){
                zip.putNextEntry(new ZipEntry("original.pdf"));zip.write(new byte[]{1,2,3});zip.closeEntry();
            }
            try{CmdtBook.readArchive(new ByteArrayInputStream(bytes.toByteArray()),stage,CmdtBook.PDF_HASH,CmdtBook.DB_HASH);fail();}
            catch(IOException expected){assertTrue(expected.getMessage().contains("does not match"));}
        }finally{CmdtBook.discard(stage);}
    }
    private static void createBook(File dir)throws Exception{
        File data=new File(dir,"study.db");if(data.exists())assertTrue(data.delete());
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(data,null)){
            String[] sql={
                "CREATE TABLE systems(id INTEGER PRIMARY KEY,title TEXT)","CREATE TABLE chapters(id INTEGER PRIMARY KEY,system INTEGER,title TEXT,first INTEGER,last INTEGER)",
                "CREATE TABLE topics(id INTEGER PRIMARY KEY,chapter INTEGER,title TEXT,page INTEGER)","CREATE TABLE sections(id INTEGER PRIMARY KEY,topic INTEGER,title TEXT,page INTEGER,notes TEXT)",
                "CREATE TABLE pages(id INTEGER PRIMARY KEY,chapter INTEGER,label TEXT)","CREATE VIRTUAL TABLE topic_search USING fts4(title,section,tokenize=unicode61)",
                "CREATE VIRTUAL TABLE page_search USING fts4(text,tokenize=unicode61)","INSERT INTO systems VALUES(2,'Pulmonology collection')",
                "INSERT INTO chapters VALUES(9,2,'Pulmonary Disorders',1,1)","INSERT INTO topics VALUES(1,9,'Asthma',1),(2,9,'Chronic obstructive pulmonary disease',1)",
                "INSERT INTO sections VALUES(1,1,'Diagnosis',1,'Synthetic asthma note'),(2,2,'Overview',1,'Synthetic airflow note')",
                "INSERT INTO pages VALUES(1,9,'1')","INSERT INTO topic_search(docid,title,section) SELECT id,title,'' FROM topics",
                "INSERT INTO page_search(docid,text) VALUES(1,'Synthetic text about chronic obstructive pulmonary disease')"
            };for(String stmt:sql)db.execSQL(stmt);
        }
        PdfDocument pdf=new PdfDocument();
        try(FileOutputStream out=new FileOutputStream(new File(dir,"original.pdf"))){
            PdfDocument.Page page=pdf.startPage(new PdfDocument.PageInfo.Builder(320,440,1).create());
            android.graphics.Paint paint=new android.graphics.Paint();
            paint.setColor(android.graphics.Color.RED);page.getCanvas().drawRect(0,0,160,440,paint);
            paint.setColor(android.graphics.Color.BLUE);page.getCanvas().drawRect(160,220,320,440,paint);
            pdf.finishPage(page);pdf.writeTo(out);
        }finally{pdf.close();}
    }
    /** The Davidson readiness contract needs a full index; this separate fixture leaves CMDT unchanged. */
    private static void createDavidsonBook(File dir)throws Exception{
        File data=new File(dir,"study.db");if(data.exists())assertTrue(data.delete());
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(data,null)){
            String[] sql={
                "CREATE TABLE systems(id INTEGER PRIMARY KEY,title TEXT)",
                "CREATE TABLE chapters(id INTEGER PRIMARY KEY,system INTEGER,title TEXT,first INTEGER,last INTEGER)",
                "CREATE TABLE topics(id INTEGER PRIMARY KEY,chapter INTEGER,title TEXT,context TEXT,page INTEGER,col INTEGER,y REAL)",
                "CREATE TABLE pages(id INTEGER PRIMARY KEY,chapter INTEGER,label TEXT)",
                "CREATE VIRTUAL TABLE topic_search USING fts4(title,tokenize=unicode61)",
                "CREATE VIRTUAL TABLE page_search USING fts4(body,tokenize=unicode61)",
                "INSERT INTO systems VALUES(2,'Pulmonology collection'),(10,'Synthetic gastrointestinal system')",
                "INSERT INTO chapters VALUES(9,2,'Pulmonary Disorders',1,904),(23,10,'Synthetic pancreatic chapter',905,909),(24,10,'Synthetic remaining chapter',910,"+DavidsonBook.PAGES+")",
                "INSERT INTO topics VALUES(1,9,'Asthma','',1,2,0.3),(2,9,'Chronic obstructive pulmonary disease','',1,2,0.3),(3,23,'Synthetic pancreas topic','',905,0,0),(4,24,'Synthetic remaining topic','',910,0,0)",
                "INSERT INTO topic_search(docid,title) SELECT id,title FROM topics"
            };for(String stmt:sql)db.execSQL(stmt);
            db.beginTransaction();
            try{
                for(int page=1;page<=DavidsonBook.PAGES;page++){
                    boolean pancreas=page>=905&&page<=909;
                    int chapter=page<905?9:pancreas?23:24;
                    String label=page==1?"1":pancreas?String.valueOf(page-55):"fixture-"+page;
                    String text=page==1?"Synthetic text about chronic obstructive pulmonary disease":"Synthetic source page "+page;
                    db.execSQL("INSERT INTO pages VALUES(?,?,?)",new Object[]{page,chapter,label});
                    db.execSQL("INSERT INTO page_search(docid,body) VALUES(?,?)",new Object[]{page,text});
                }
                db.setTransactionSuccessful();
            }finally{db.endTransaction();}
        }
        PdfDocument pdf=new PdfDocument();
        try(FileOutputStream out=new FileOutputStream(new File(dir,"original.pdf"))){
            android.graphics.Paint paint=new android.graphics.Paint();
            for(int number=1;number<=DavidsonBook.PAGES;number++){
                PdfDocument.Page page=pdf.startPage(new PdfDocument.PageInfo.Builder(320,440,number).create());
                if(number==1){
                    paint.setColor(android.graphics.Color.RED);page.getCanvas().drawRect(0,0,160,440,paint);
                    paint.setColor(android.graphics.Color.BLUE);page.getCanvas().drawRect(160,220,320,440,paint);
                }else{
                    paint.setColor(android.graphics.Color.BLACK);
                    page.getCanvas().drawText("Synthetic page "+number,20,30,paint);
                }
                pdf.finishPage(page);
            }
            pdf.writeTo(out);
        }finally{pdf.close();}
    }
    private static void assertDavidsonOfflineLocked(ActivityScenario<DavidsonActivity> app){
        await(app,"Check section access");
        app.onActivity(a->{
            assertTrue(a.notice.getText().toString().contains("restricted this section"));
            assertEquals("",a.approvedAccount);assertEquals("",a.approvedSession);
            assertNull("A blocked book must not prompt for a code",field(a.body));
            assertNull(find(a.body,"Unlock Exam Preparation"));
            assertNull(find(a.body,"Search the whole book"));
            assertNull(find(a.body,"Chronic obstructive pulmonary disease"));
            assertFalse("A blocked section must not expose original pages",hasPage(a.body));
        });
    }
    private static TextView find(View v,String text){
        if(v instanceof TextView && !(v instanceof EditText)&&((TextView)v).getText().toString().startsWith(text))return (TextView)v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){TextView found=find(g.getChildAt(i),text);if(found!=null)return found;}}return null;
    }
    private static EditText field(View v){
        if(v instanceof EditText)return (EditText)v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){EditText found=field(g.getChildAt(i));if(found!=null)return found;}}return null;
    }
    private static boolean hasPage(View v){
        if(v instanceof ImageView&&((ImageView)v).getDrawable() instanceof android.graphics.drawable.BitmapDrawable)return true;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)if(hasPage(g.getChildAt(i)))return true;}return false;
    }
    private static org.json.JSONObject quizFixture(CmdtMcqBank.Subject subject) throws org.json.JSONException {
        org.json.JSONArray sets=new org.json.JSONArray();
        for(int s=0;s<12;s++){
            org.json.JSONArray items=new org.json.JSONArray();
            for(int n=0;n<25;n++){
                int id=s*25+n+1;
                items.put(new org.json.JSONObject().put("id",id).put("stem",(subject==CmdtMcqBank.Subject.CARDIO?"Synthetic item ":subject==CmdtMcqBank.Subject.LUNG?"Respiratory item ":subject.label+" item ")+id)
                        .put("options",new org.json.JSONArray().put("One").put("Two").put("Three").put("Four"))
                        .put("answer",1).put("why","Synthetic explanation").put("page",subject.first).put("source",""));
            }
            sets.put(new org.json.JSONObject().put("title","Synthetic set "+(s+1)).put("items",items).put("sources",new org.json.JSONObject()));
        }
        return new org.json.JSONObject().put("system",subject.title).put("version",1).put("sets",sets);
    }
    private static <T extends BookApprovalActivity> void await(ActivityScenario<T> app,String text){
        for(int i=0;i<120;i++){AtomicBoolean found=new AtomicBoolean();app.onActivity(a->found.set(find(a.body,text)!=null));
            if(found.get())return;SystemClock.sleep(150);}
        app.onActivity(a->{StringBuilder shown=new StringBuilder(a.notice.getText());visibleText(a.body,shown);
            fail("Missing "+text+" on synthetic test screen: "+shown);});
    }
    private static void visibleText(View view,StringBuilder out){
        if(view instanceof TextView&&view.isShown())out.append(" | ").append(((TextView)view).getText());
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)visibleText(group.getChildAt(i),out);}
    }
    private static <T extends BookApprovalActivity> void tap(ActivityScenario<T> app,String text){await(app,text);app.onActivity(a->{
        View v=find(a.body,text);while(v!=null&&!v.isClickable())v=v.getParent() instanceof View?(View)v.getParent():null;
        assertNotNull(v);assertTrue(v.performClick());
    });}
}
