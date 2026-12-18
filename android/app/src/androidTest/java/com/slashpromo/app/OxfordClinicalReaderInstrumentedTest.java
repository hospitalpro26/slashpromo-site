package com.slashpromo.app;

import android.content.Context;
import android.net.ConnectivityManager;
import android.provider.Settings;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.EditText;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import android.graphics.Bitmap;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=29)
public class OxfordClinicalReaderInstrumentedTest {
    private static final String ACCOUNT="01112222333344445555666677778888";
    private static final String TOKEN="1999888877776666555544443333222211112222333344445555666677778888";
    private static final String MARKER="Synthetic Oxford asthma reference marker";
    @Test public void privateSourceAndRecallUseExamAccessAndRespectTheOxfordBan()throws Exception{
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        PDFBoxResourceLoader.init(context);
        AccountClient client=new AccountClient(context);
        File directory=new File(context.getNoBackupFilesDir(),"oxford-clinical-private-v1");
        assertTrue(directory.isDirectory()||directory.mkdirs());
        File file=new File(directory,ACCOUNT+"-eleventh-edition.pdf");
        File deck=new File(directory,ACCOUNT+"-topic-study.zip");
        int airplane=Settings.Global.getInt(context.getContentResolver(),Settings.Global.AIRPLANE_MODE_ON,0);
        try{
            ShortCaseOfflineInstrumentedTest.shell("cmd connectivity airplane-mode enable");
            ShortCaseOfflineInstrumentedTest.awaitAirplaneNetworkShutdown((ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE));
            client.saveSession(TOKEN);
            ExamDeviceGrant.allow(context,client,ACCOUNT,TOKEN,0);
            createDeck(context,deck);
            if (file.exists()) assertTrue(file.delete());
            try(ActivityScenario<OxfordClinicalActivity> onlyDeck=ActivityScenario.launch(OxfordClinicalActivity.class)){
                tap(onlyDeck,"Chest medicine");tap(onlyDeck,"Asthma");
                tap(onlyDeck,"Study questions");
                onlyDeck.onActivity(a->assertNull(find(a.body,"Synthetic section 0")));
                tap(onlyDeck,"Reveal answer");
                await(onlyDeck,"Synthetic section 0");
                tap(onlyDeck,"Hide answer");
                onlyDeck.onActivity(a->assertFalse(find(a.body,"Synthetic section 0").isShown()));
                tap(onlyDeck,"Next →");
                await(onlyDeck,"Question 2 of");
                onlyDeck.onActivity(a->{assertNull(find(a.body,"Hide answer"));assertNotNull(find(a.body,"Reveal answer"));});
                tap(onlyDeck,"Reveal answer");
                await(onlyDeck,"Synthetic section 1");
                tap(onlyDeck,"Mark topic revised");
                await(onlyDeck,"Mark for revision again");
            }
            createBook(file);
            OxfordClinicalPdf.verify(file);
            assertTrue(OxfordClinicalPdf.readPage(file,160).contains(MARKER));
            OxfordClinicalPdf.SearchResult matches=OxfordClinicalPdf.search(file,152,195,OxfordClinicalIndex.normal(MARKER),()->false);
            assertEquals(1,matches.total);assertEquals(Integer.valueOf(160),matches.pages.get(0));
            ExamDeviceGrant.allow(context,client,ACCOUNT,TOKEN,1,BookEdition.OXFORD.slug);
            assertTrue(ExamPolicy.allowed(context,"long-cases",ACCOUNT));
            try(ActivityScenario<OxfordClinicalActivity> locked=ActivityScenario.launch(OxfordClinicalActivity.class)){
                await(locked,"Check section access");
                locked.onActivity(a->{
                    assertNull(findField(a.body));assertNull(find(a.body,"Chest medicine"));
                    assertNull(find(a.body,"Search topics or the entire book"));assertFalse(hasImage(a.body));
                });
            }
            assertTrue(file.isFile());assertTrue(deck.isFile());
            ExamDeviceGrant.allow(context,client,ACCOUNT,TOKEN,2);
            try(ActivityScenario<OxfordClinicalActivity> reader=ActivityScenario.launch(OxfordClinicalActivity.class)){
                await(reader,"Chest medicine");
                tap(reader,"Chest medicine");
                tap(reader,"Asthma");
                tap(reader,"Original print");
                await(reader,"Next →");
                reader.onActivity(a->{
                    assertTrue(hasImage(a.body));
                    assertNotNull(find(a.body,"Printed p. 160"));
                });
                tap(reader,"Enlarge page · Full screen"); BookZoomChecks.check(reader,false);
                tap(reader,"Text");
                await(reader,MARKER);
                tap(reader,"Study questions");
                await(reader,"Reveal answer");
                tap(reader,"Reveal answer");
                await(reader,"Hide answer");
                reader.onActivity(a->{a.onBackPressed();a.onBackPressed();});
                tap(reader,"Search topics or the entire book");
                reader.onActivity(a->{EditText field=findField(a.body);assertNotNull(field);field.setText("Coeliac disease");});
                tap(reader,"Coeliac disease");
                tap(reader,"Enlarged print");
                await(reader,"Synthetic Oxford coeliac reference marker");
            }
            ExamDeviceGrant.allow(context,client,ACCOUNT,TOKEN,3,BookEdition.OXFORD.slug);
            assertFalse(ExamPolicy.allowed(context,BookEdition.OXFORD.slug,ACCOUNT));
            assertTrue(file.isFile());assertTrue(deck.isFile());
        }finally{
            client.clearSession();if(deck.exists())assertTrue(deck.delete());if(file.exists())assertTrue(file.delete());
            if(airplane==0)ShortCaseOfflineInstrumentedTest.shell("cmd connectivity airplane-mode disable");
        }
    }
    @Test public void sharedPageAnswersEndBeforeTheNextHeading() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        PDFBoxResourceLoader.init(context);
        File tmp=File.createTempFile("oxford-region",".pdf",context.getCacheDir());
        try {
            try (PDDocument pdf=new PDDocument()) {
                for(int i=0;i<=OxfordClinicalIndex.physicalIndex(262);i++)pdf.addPage(new PDPage(new PDRectangle(331,558)));
                try(PDPageContentStream out=new PDPageContentStream(pdf,pdf.getPage(OxfordClinicalIndex.physicalIndex(262)))){
                    line(out,60,558-90,"First condition");
                    line(out,60,558-200,"Second condition");
                    line(out,60,558-400,"Third condition");
                }
                pdf.save(tmp);
            }
            OxfordTopicStudy.Section middle=new OxfordTopicStudy.Section(new JSONArray("[262,177,374,\"Overview\",0]"));
            String value=OxfordTopicStudy.readRegion(tmp,middle).text;
            assertTrue(value.contains("Second condition"));
            assertFalse(value.contains("First condition"));assertFalse(value.contains("Third condition"));
        } finally { assertTrue(tmp.delete()); }
    }
    private static void line(PDPageContentStream out,int x,int y,String value)throws IOException{
        out.beginText();out.setFont(PDType1Font.HELVETICA,10);out.newLineAtOffset(x,y);out.showText(value);out.endText();
    }
    private static void createDeck(Context context, File file)throws Exception {
        OxfordTopicStudy index=new OxfordTopicStudy();
        try(ZipOutputStream zip=new ZipOutputStream(new FileOutputStream(file))){
            // A trusted private test fixture. Production imports authenticate exact bytes.
            String id="3-4";List<OxfordTopicStudy.Section> parts=index.sections(context,id);
            JSONArray text=new JSONArray();
            for(int i=0;i<parts.size();i++){
                text.put("Synthetic section "+i);
                if(parts.get(i).visual){
                    zip.putNextEntry(new ZipEntry(id+"/"+i+".webp"));
                    Bitmap image=Bitmap.createBitmap(16,16,Bitmap.Config.ARGB_8888);
                    image.compress(Bitmap.CompressFormat.PNG,100,zip);image.recycle();zip.closeEntry();
                }
            }
            zip.putNextEntry(new ZipEntry(id+".json"));
            zip.write(text.toString().getBytes(StandardCharsets.UTF_8));zip.closeEntry();
        }
    }
    private static void createBook(File file)throws IOException{
        try(PDDocument pdf=new PDDocument()){
            for(int p=0;p<888;p++)pdf.addPage(new PDPage());
            put(pdf,-8,"Oxford Handbook of Clinical Medicine Eleventh Edition");
            put(pdf,-7,"Copyright 2024");
            for(int c=0;c<20;c++)put(pdf,OxfordClinicalIndex.CHAPTERS[c].start,OxfordClinicalIndex.CHAPTERS[c].title);
            put(pdf,878,"Cardiac arrest");
            put(pdf,160,MARKER);put(pdf,262,"Synthetic Oxford coeliac reference marker");
            pdf.save(file);
        }
    }
    private static void put(PDDocument pdf,int printed,String text)throws IOException{
        try(PDPageContentStream out=new PDPageContentStream(pdf,pdf.getPage(OxfordClinicalIndex.physicalIndex(printed)))){
            out.beginText();out.setFont(PDType1Font.HELVETICA,14);out.newLineAtOffset(50,700);out.showText(text);out.endText();
        }
    }
    private static TextView find(View v,String text){
        if(v instanceof TextView&&!(v instanceof EditText)&&((TextView)v).getText().toString().startsWith(text))return (TextView)v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){TextView found=find(g.getChildAt(i),text);if(found!=null)return found;}}
        return null;
    }
    private static EditText findField(View v){
        if(v instanceof EditText)return (EditText)v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){EditText found=findField(g.getChildAt(i));if(found!=null)return found;}}return null;
    }
    private static boolean hasImage(View v){
        if(v instanceof ImageView&&((ImageView)v).getDrawable() instanceof android.graphics.drawable.BitmapDrawable)return true;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)if(hasImage(g.getChildAt(i)))return true;}return false;
    }
    private static void click(View root,String text){
        View v=find(root,text);assertNotNull(text,v);
        while(v!=null&&!v.isClickable()){android.view.ViewParent p=v.getParent();v=p instanceof View?(View)p:null;}
        assertNotNull("Clickable "+text,v);assertTrue(v.performClick());
    }
    private static void tap(ActivityScenario<OxfordClinicalActivity> a,String text){await(a,text);a.onActivity(v->click(v.body,text));}
    private static void await(ActivityScenario<OxfordClinicalActivity> a,String text){
        for(int i=0;i<120;i++){
            AtomicBoolean found=new AtomicBoolean(false);a.onActivity(v->found.set(v.body!=null&&find(v.body,text)!=null));
            if(found.get())return;SystemClock.sleep(250);
        }
        fail("Could not find "+text);
    }
}
