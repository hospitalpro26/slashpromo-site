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
            OxfordClinicalOffline oxford=new OxfordClinicalOffline(context,client);
            OxfordClinicalOffline cmdt=new OxfordClinicalOffline(context,client,BookEdition.CMDT);
            cmdt.revoke();oxford.accept(ACCOUNT,1,TOKEN);
            try{cmdt.current(TOKEN);fail("Oxford must not authorize CMDT");}catch(Exception expected){}
            cmdt.accept(ACCOUNT,1,TOKEN);
            assertTrue(dir.mkdirs()||dir.isDirectory());
            createBook(dir);
            try(SQLiteDatabase db=CmdtBook.open(dir)){
                String[] words=CmdtBook.expressions("COPD");
                assertEquals("Android topic search",1,CmdtBook.searchTitles(db,words," AND c.id=9","COPD",0).size());
                assertEquals("Android page search",1,CmdtBook.searchPages(db,words," AND c.id=9",0).size());
                assertEquals("Single search term",1,CmdtBook.searchPages(db,CmdtBook.expressions("pulmonary"),"",0).size());
            }
            try(ActivityScenario<CmdtActivity> app=ActivityScenario.launch(CmdtActivity.class)){
                tap(app,"Pulmonology");tap(app,"Pulmonary Disorders");tap(app,"Asthma");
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
            client.clearSession();
            try{cmdt.current(TOKEN);fail("Sign-out must invalidate CMDT");}catch(Exception expected){}
        }finally{
            client.clearSession();
            for(File f:dir.listFiles()==null?new File[0]:dir.listFiles())f.delete();
            dir.delete();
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
                "CREATE VIRTUAL TABLE page_search USING fts4(text,tokenize=unicode61)","INSERT INTO systems VALUES(0,'Pulmonology')",
                "INSERT INTO chapters VALUES(9,0,'Pulmonary Disorders',1,1)","INSERT INTO topics VALUES(1,9,'Asthma',1),(2,9,'Chronic obstructive pulmonary disease',1)",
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
    private static void await(ActivityScenario<CmdtActivity> app,String text){
        for(int i=0;i<120;i++){AtomicBoolean found=new AtomicBoolean();app.onActivity(a->found.set(find(a.body,text)!=null));
            if(found.get())return;SystemClock.sleep(150);}
        app.onActivity(a->{StringBuilder shown=new StringBuilder(a.notice.getText());visibleText(a.body,shown);
            fail("Missing "+text+" on synthetic test screen: "+shown);});
    }
    private static void visibleText(View view,StringBuilder out){
        if(view instanceof TextView&&view.isShown())out.append(" | ").append(((TextView)view).getText());
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)visibleText(group.getChildAt(i),out);}
    }
    private static void tap(ActivityScenario<CmdtActivity> app,String text){await(app,text);app.onActivity(a->{
        View v=find(a.body,text);while(v!=null&&!v.isClickable())v=v.getParent() instanceof View?(View)v.getParent():null;
        assertNotNull(v);assertTrue(v.performClick());
    });}
}
