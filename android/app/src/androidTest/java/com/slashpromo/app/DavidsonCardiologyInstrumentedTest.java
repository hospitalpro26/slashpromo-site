package com.slashpromo.app;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.graphics.Paint;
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
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Exercises real PDF text/rendering in airplane mode with a generated, non-clinical book. */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=29)
public class DavidsonCardiologyInstrumentedTest {
    private static final String ACCOUNT="ca00112233445566778899aabbccddee";
    private static final String TOKEN="0404040404040404040404040404040404040404040404040404040404040404";

    @Test public void downloadedCardiologyTextOriginalPagesAndSearchWorkInAirplaneMode() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        AccountClient client=new AccountClient(context);
        File directory=DavidsonBook.directory(context,ACCOUNT);
        int airplane=Settings.Global.getInt(context.getContentResolver(),Settings.Global.AIRPLANE_MODE_ON,0);
        try{
            ShortCaseOfflineInstrumentedTest.shell("cmd connectivity airplane-mode enable");
            ShortCaseOfflineInstrumentedTest.awaitAirplaneNetworkShutdown((ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE));
            client.saveSession(TOKEN);
            ExamDeviceGrant.allow(context,client,ACCOUNT,TOKEN,0);
            DavidsonEndocrinology.Catalog catalog=DavidsonEndocrinology.loadCardiology(context);
            DavidsonEndocrinology.Topic angina=null;
            for(DavidsonEndocrinology.Topic topic:catalog.search("angina",""))
                if(topic.title.equals("Angina pectoris"))angina=topic;
            assertNotNull(angina);
            DavidsonEndocrinology.Section textSection=null,imageSection=null;
            for(DavidsonEndocrinology.Section section:angina.sections){
                for(DavidsonEndocrinology.Region region:section.regions){
                    if(region.kind==0&&textSection==null)textSection=section;
                    if(region.kind==1&&imageSection==null)imageSection=section;
                }
            }
            assertNotNull("Angina pectoris must have readable source text",textSection);
            createFixture(directory,catalog,angina);
            long sourceBytes=DavidsonOfflineState.downloadedBytes(directory);
            assertTrue(DavidsonOfflineState.isInstalled(directory));
            ExamDeviceGrant.allow(context,client,ACCOUNT,TOKEN,1,BookEdition.DAVIDSON.slug);
            assertTrue(ExamPolicy.allowed(context,BookEdition.OXFORD.slug,ACCOUNT));
            try(ActivityScenario<DavidsonActivity> locked=ActivityScenario.launch(DavidsonActivity.class)){
                await(locked,"Check section access");
                locked.onActivity(a->assertNull(field(a.body)));
                locked.onActivity(a->{assertNull(find(a.body,"Cardiology"));assertNull(find(a.body,"Angina pectoris"));});
            }
            ExamDeviceGrant.allow(context,client,ACCOUNT,TOKEN,2);
            try(ActivityScenario<DavidsonActivity> app=ActivityScenario.launch(DavidsonActivity.class)){
                tap(app,"Cardiology");await(app,"Cardiology · Downloaded · 100%");tap(app,"Coronary artery disease");tap(app,"Angina pectoris");
                if(!angina.sections.get(0).id.equals(textSection.id))tap(app,textSection.title);
                await(app,"Synthetic cardiac region");
                await(app,"Text ready · 100% · Available offline");
                await(app,"Cardiology · Downloaded · 100%");
                AtomicReference<String> beforeRecreation=new AtomicReference<>();
                app.onActivity(a->{
                    beforeRecreation.set(find(a.body,"Synthetic cardiac region").getText().toString());
                    assertNull("A ready answer must not retain its preparation spinner",a.body.findViewWithTag("davidson-text-progress"));
                    ShortCaseLayoutChecks.capture(a,"davidson-cardiology-text-ready");
                });
                assertTrue("Prepared text is saved privately for reopening",hasSavedText(directory));
                app.recreate();await(app,"Text ready · 100% · Available offline");
                app.onActivity(a->assertEquals("Reopening preserves the exact source text",beforeRecreation.get(),find(a.body,"Synthetic cardiac region").getText().toString()));
                tap(app,"Original pages");tap(app,"Original · Page 426");
                await(app,"Enlarge page · Full screen");awaitImage(app);
                app.onActivity(DavidsonActivity::onBackPressed);await(app,"Original · Page 426");
                app.onActivity(DavidsonActivity::onBackPressed);await(app,"Acute coronary syndrome");
                app.onActivity(DavidsonActivity::onBackPressed);await(app,"Diseases of the aorta");
                tap(app,"Original chapter index · Page 385");await(app,"Cardiology · 385");awaitImage(app);
                app.onActivity(DavidsonActivity::onBackPressed);tap(app,"Search Cardiology");
                app.onActivity(a->{EditText input=field(a.body);assertNotNull(input);input.setText("angina");});
                tap(app,"Angina pectoris");await(app,"Text form");
                tap(app,"Downloads & offline");await(app,"Read downloaded book");
                app.onActivity(a->{
                    assertNotNull(find(a.body,"Downloaded · 100% · Book saved on this device"));
                    assertNull("A completed book must not be shown as downloading",find(a.body,"Downloading Davidson"));
                    ShortCaseLayoutChecks.capture(a,"davidson-download-complete");
                });
            }
            if(imageSection!=null){
                DavidsonEndocrinology.Answer answer=catalog.read(directory,imageSection);
                try{
                    boolean image=false;
                    for(DavidsonEndocrinology.Block block:answer.blocks)if(block.image!=null){
                        image=true;assertTrue(block.image.getWidth()>0);assertTrue(block.image.getHeight()>0);
                    }
                    assertTrue("Source illustrations retain a renderable original layout",image);
                }finally{answer.discard();}
            }
            ExamDeviceGrant.allow(context,client,ACCOUNT,TOKEN,3,BookEdition.DAVIDSON.slug);
            try(ActivityScenario<DavidsonActivity> lockedAgain=ActivityScenario.launch(DavidsonActivity.class)){
                await(lockedAgain,"Check section access");lockedAgain.onActivity(a->assertNull(find(a.body,"Cardiology")));
            }
            assertTrue("A section ban keeps the downloaded source",DavidsonOfflineState.isInstalled(directory));
            assertEquals("Navigation and local text reuse the downloaded book",sourceBytes,DavidsonOfflineState.downloadedBytes(directory));
            assertFalse(StudyTransfer.pending(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT));
        }finally{
            client.clearSession();CmdtBook.discard(directory);
            if(airplane==0)ShortCaseOfflineInstrumentedTest.shell("cmd connectivity airplane-mode disable");
        }
    }

    @Test public void preparedTextReopensFromPrivateCacheWithIdenticalTextAndIllustrations() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File directory=DavidsonBook.directory(context,ACCOUNT);
        int airplane=Settings.Global.getInt(context.getContentResolver(),Settings.Global.AIRPLANE_MODE_ON,0);
        DavidsonEndocrinology.Answer cold=null,warm=null;
        try{
            ShortCaseOfflineInstrumentedTest.shell("cmd connectivity airplane-mode enable");
            ShortCaseOfflineInstrumentedTest.awaitAirplaneNetworkShutdown((ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE));
            DavidsonEndocrinology.Catalog catalog=DavidsonEndocrinology.loadCardiology(context);
            DavidsonEndocrinology.Topic topic=topic(catalog,"Angina pectoris");
            assertNotNull(topic);
            createFixture(directory,catalog,topicForSection(catalog,illustratedSection(catalog)));
            assertFalse("Fresh downloads have no prepared text yet",hasSavedText(directory));
            ArrayList<String> coldStages=new ArrayList<>(),warmStages=new ArrayList<>();
            DavidsonEndocrinology.Section section=illustratedSection(catalog);
            cold=catalog.read(directory,section,(stage,completed,total)->coldStages.add(stage));
            assertTrue("The first read actually extracts the source",coldStages.stream().anyMatch(s->s.startsWith("Preparing text · page ")));
            assertTrue("Prepared text is stored alongside this account's private source",hasSavedText(directory));
            warm=catalog.read(directory,section,(stage,completed,total)->warmStages.add(stage));
            assertTrue("Reopening reads the saved text",warmStages.contains("Opening saved text"));
            assertFalse("Reopening must not repeat PDF text extraction",warmStages.stream().anyMatch(s->s.startsWith("Preparing text · page ")));
            assertEquals("Text ready offline",warmStages.get(warmStages.size()-1));
            assertEquals(cold.blocks.size(),warm.blocks.size());
            boolean text=false,image=false;
            for(int i=0;i<cold.blocks.size();i++){
                DavidsonEndocrinology.Block first=cold.blocks.get(i),reopened=warm.blocks.get(i);
                assertEquals(first.page,reopened.page);assertEquals(first.text,reopened.text);
                if(first.image!=null){
                    image=true;assertNotNull(reopened.image);
                    assertTrue("The original illustration remains unchanged",first.image.sameAs(reopened.image));
                }else{
                    text=true;assertNull(reopened.image);
                    assertTrue(first.text.contains("Synthetic cardiac region"));
                }
            }
            assertTrue("The fixture covers both exact text and original illustrations",text&&image);
        }finally{
            if(cold!=null)cold.discard();if(warm!=null)warm.discard();CmdtBook.discard(directory);
            if(airplane==0)ShortCaseOfflineInstrumentedTest.shell("cmd connectivity airplane-mode disable");
        }
    }

    private static DavidsonEndocrinology.Topic topic(DavidsonEndocrinology.Catalog catalog,String title){
        for(DavidsonEndocrinology.Topic candidate:catalog.search(title,""))if(candidate.title.equals(title))return candidate;
        return null;
    }
    private static DavidsonEndocrinology.Section illustratedSection(DavidsonEndocrinology.Catalog catalog){
        for(DavidsonEndocrinology.Group group:catalog.groups())for(DavidsonEndocrinology.Topic topic:catalog.groupTopics(group.id))
            for(DavidsonEndocrinology.Section section:topic.sections){
                boolean text=!section.textRegions.isEmpty(),image=false;
                for(DavidsonEndocrinology.Region region:section.regions){text|=region.kind==0;image|=region.kind==1;}
                if(text&&image)return section;
            }
        throw new AssertionError("Cardiology must preserve source text and original illustrations");
    }
    private static DavidsonEndocrinology.Topic topicForSection(DavidsonEndocrinology.Catalog catalog,DavidsonEndocrinology.Section selected){
        for(DavidsonEndocrinology.Group group:catalog.groups())for(DavidsonEndocrinology.Topic topic:catalog.groupTopics(group.id))
            if(topic.sections.contains(selected))return topic;
        throw new AssertionError("Section is not part of this catalog");
    }

    private static boolean hasSavedText(File directory){
        File[] files=new File(directory,"endocrine-text-v1").listFiles((parent,name)->name.endsWith(".json"));
        return files!=null&&files.length>0;
    }

    private static void createFixture(File directory,DavidsonEndocrinology.Catalog catalog,DavidsonEndocrinology.Topic selected) throws Exception {
        CmdtBook.discard(directory);assertTrue(directory.mkdirs());
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(new File(directory,"study.db"),null)){
            db.execSQL("CREATE TABLE systems(id INTEGER PRIMARY KEY,title TEXT)");
            db.execSQL("CREATE TABLE chapters(id INTEGER PRIMARY KEY,system INTEGER,title TEXT,first INTEGER,last INTEGER)");
            db.execSQL("CREATE TABLE topics(id INTEGER PRIMARY KEY,chapter INTEGER,title TEXT,context TEXT,page INTEGER,col INTEGER,y REAL)");
            db.execSQL("CREATE TABLE pages(id INTEGER PRIMARY KEY,chapter INTEGER,label TEXT)");
            db.execSQL("CREATE VIRTUAL TABLE topic_search USING fts4(title,tokenize=unicode61)");
            db.execSQL("CREATE VIRTUAL TABLE page_search USING fts4(body,tokenize=unicode61)");
            db.execSQL("INSERT INTO systems VALUES(1,'Synthetic reference'),(9,'Cardiovascular system'),(10,'Synthetic gastrointestinal system')");
            db.execSQL("INSERT INTO chapters VALUES(1,1,'Synthetic reference',1,1428),(16,9,'Cardiology',429,522),(23,10,'Synthetic pancreas',905,909)");
            db.beginTransaction();
            try{
                for(int physical=1;physical<=DavidsonBook.PAGES;physical++){
                    boolean cardiac=physical>=429&&physical<=522,pancreas=physical>=905&&physical<=909;
                    String label=cardiac?String.valueOf(physical-44):pancreas?String.valueOf(physical-55):"fixture-"+physical;
                    db.execSQL("INSERT INTO pages VALUES(?,?,?)",new Object[]{physical,cardiac?16:pancreas?23:1,label});
                    db.execSQL("INSERT INTO page_search(docid,body) VALUES(?,?)",new Object[]{physical,"Synthetic reference page "+physical});
                }
                int id=1;
                for(DavidsonEndocrinology.Group group:catalog.groups())for(DavidsonEndocrinology.Topic topic:catalog.groupTopics(group.id)){
                    db.execSQL("INSERT INTO topics VALUES(?,16,?,?,?,0,0)",new Object[]{id,topic.title,topic.context,topic.first+44});
                    db.execSQL("INSERT INTO topic_search(docid,title) VALUES(?,?)",new Object[]{id,topic.title+" "+topic.context});id++;
                }
                db.setTransactionSuccessful();
            }finally{db.endTransaction();}
        }
        ArrayList<DavidsonEndocrinology.Region> regions=new ArrayList<>();
        for(DavidsonEndocrinology.Section section:selected.sections){regions.addAll(section.textRegions);regions.addAll(section.regions);}
        PdfDocument pdf=new PdfDocument();
        try(FileOutputStream output=new FileOutputStream(new File(directory,"original.pdf"))){
            Paint paint=new Paint();
            for(int physical=1;physical<=DavidsonBook.PAGES;physical++){
                PdfDocument.Page page=pdf.startPage(new PdfDocument.PageInfo.Builder(612,782,physical).create());
                paint.setColor(Color.BLACK);paint.setTextSize(8);page.getCanvas().drawText("Synthetic source page "+physical,20,20,paint);
                int index=0;
                for(DavidsonEndocrinology.Region region:regions){
                    if(region.page+44!=physical){index++;continue;}
                    if(region.kind==0){
                        paint.setColor(Color.BLACK);paint.setTextSize(Math.min(6,region.rect.height()*.4f));
                        page.getCanvas().drawText("Synthetic cardiac region "+index,region.rect.left+1,region.rect.top+paint.getTextSize()+1,paint);
                    }else{
                        paint.setColor(Color.rgb(40,130,150));page.getCanvas().drawRect(region.rect,paint);
                    }
                    index++;
                }
                pdf.finishPage(page);
            }
            pdf.writeTo(output);
        }finally{pdf.close();}
    }

    private static TextView find(View view,String text){
        if(view instanceof TextView&&!(view instanceof EditText)&&((TextView)view).getText().toString().startsWith(text))return (TextView)view;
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
    private static boolean hasImage(View view){
        if(view instanceof ImageView&&((ImageView)view).getDrawable() instanceof android.graphics.drawable.BitmapDrawable)return true;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)if(hasImage(((ViewGroup)view).getChildAt(i)))return true;
        return false;
    }
    private static void await(ActivityScenario<DavidsonActivity> app,String text){
        for(int i=0;i<120;i++){
            AtomicBoolean found=new AtomicBoolean();app.onActivity(a->found.set(find(a.body,text)!=null));
            if(found.get())return;SystemClock.sleep(150);
        }
        fail("Missing control or source text: "+text);
    }
    private static void awaitImage(ActivityScenario<DavidsonActivity> app){
        for(int i=0;i<120;i++){
            AtomicBoolean image=new AtomicBoolean();app.onActivity(a->image.set(hasImage(a.body)));
            if(image.get())return;SystemClock.sleep(100);
        }
        fail("Original PDF page was not rendered");
    }
    private static View control(View view,String text){
        if(view instanceof TextView&&!(view instanceof EditText)&&((TextView)view).getText().toString().equals(text)){
            View target=view;
            while(target!=null&&!target.isClickable())target=target.getParent() instanceof View?(View)target.getParent():null;
            if(target!=null)return target;
        }
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){
            View found=control(((ViewGroup)view).getChildAt(i),text);if(found!=null)return found;
        }
        return null;
    }
    private static void tap(ActivityScenario<DavidsonActivity> app,String text){
        // Status text can start with a control label, so only activate an exact clickable match.
        for(int i=0;i<120;i++){
            AtomicBoolean clicked=new AtomicBoolean();
            app.onActivity(a->{View target=control(a.body,text);if(target!=null)clicked.set(target.performClick());});
            if(clicked.get())return;SystemClock.sleep(150);
        }
        fail("Missing clickable control: "+text);
    }
}
