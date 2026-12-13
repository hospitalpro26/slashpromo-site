package com.slashpromo.app;

import android.app.Application;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static com.slashpromo.app.MedicalDictionary.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class)
public class MedicalDictionaryTest {
    private List<Pack> packs;
    private Context context;
    private final Transfer transfer=new Transfer(){
        public boolean active(){return true;}
        public void update(DownloadProgress progress){
            if(progress.stage==DownloadProgress.Stage.DOWNLOADING)assertTrue(progress.percent()<100);
        }
    };

    @Before public void init(){
        context=RuntimeEnvironment.getApplication();
        packs=catalog(context);
        assertEquals(9,packs.size());
        cleanup();
    }
    @After public void cleanup(){if(packs!=null)for(Pack p:packs)p.target.delete();}
    private static File archive(Pack p){
        for(String folder:new String[]{"../dictionary","dictionary","android/dictionary"}) {
            File f=new File(folder,p.file);
            if(f.isFile())return f;
        }
        throw new AssertionError("Missing pack "+p.key);
    }
    private static boolean has(View v,String needle) {
        if(v instanceof TextView && ((TextView)v).getText().toString().contains(needle))return true;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++)if(has(g.getChildAt(i),needle))return true;
        }
        return false;
    }
    @Test public void noDownloadOrExamGateOnOpening(){
        try(var activity=Robolectric.buildActivity(MedicalDictionaryActivity.class).setup()){
            View root=activity.get().getWindow().getDecorView();
            assertTrue(has(root,"Download all"));
            assertTrue(has(root,"Signs, symptoms"));
            assertFalse(StudyTransfer.pending(context,StudyTransfer.Kind.DICTIONARY,""));
        }
    }
    @Test public void realPacksInstallAndResolveAfterReopeningOffline() throws Exception {
        int n=0;
        for(Pack p:packs) {
            try(InputStream in=new FileInputStream(archive(p))){install(p,in,0,p.bytes,transfer);}
            assertTrue(p.installed());n+=p.count;
        }
        assertEquals(68415,n);
        String saved;
        try(Index db=new Index(packs)){
            Hit h=db.search("dyspnoea","signs","",10).get(0);
            assertEquals("Dyspnea",h.title);
            assertFalse(db.read(h).related.isEmpty());
            saved=h.id;
            assertEquals("Polycythaemia vera",db.search("polycythemia vera","","",10).get(0).title);
            assertEquals("Acute Kidney Injury",db.search("AKI","","",10).get(0).title);
            assertEquals("Murphy sign",db.search("Murphy’s sign","signs","",10).get(0).title);
            Hit profile=db.search("asthma","","",10).get(0);
            assertTrue(profile.pack.internal());
            Definition info=db.read(profile);
            assertTrue(info.guide.length()>1000);
            Hit classic=info.related.stream().filter(row->!row.pack.internal()).findFirst().get();
            assertTrue(db.read(classic).related.stream().anyMatch(row->profile.id.equals(row.id)));
            assertEquals(1,db.search("asthma","","",100).stream().filter(row->row.term.equals("asthma")).count());
            assertTrue(db.search("","clinical","B",10).get(0).term.startsWith("b"));
            assertTrue(db.search("%%%","","",10).isEmpty());
        }
        try(Index reopened=new Index(catalog(context))){
            assertEquals("Dyspnea",reopened.resolve(Collections.singletonList(saved)).get(0).title);
        }
    }
    private Pack installProfiles() throws Exception{
        Pack p=packs.stream().filter(Pack::internal).findFirst().get();
        assertEquals(500,p.count);
        assertEquals(13,p.specialties.size());
        assertTrue(p.url(false).contains("/android-163/android/dictionary/"));
        for(Pack original:packs)if(!original.internal()){
            assertTrue(original.url(false).contains("/android-158/android/dictionary/"));
            assertFalse(original.installed());
        }
        try(InputStream in=new FileInputStream(archive(p))){install(p,in,0,p.bytes,transfer);}
        return p;
    }
    @Test public void internalMedicineIsIndependentAndComplete() throws Exception{
        Pack medicine=installProfiles();
        Set<String> terms=new HashSet<>(),summaries=new HashSet<>(),details=new HashSet<>();
        try(Index index=new Index(packs)){
            for(Map.Entry<String,Integer> group:medicine.specialties.entrySet()){
                List<Hit> items=index.search("",INTERNAL,"",501,group.getKey());
                assertEquals(group.getValue().intValue(),items.size());
                for(Hit h:items){
                    Definition d=index.read(h);
                    assertEquals(group.getKey(),h.specialty);
                    assertEquals(h.specialty,d.source);
                    assertTrue(terms.add(h.term));
                    assertTrue(d.notes.length()>=60 && summaries.add(d.notes));
                    assertTrue(d.guide.length()>=140 && details.add(d.guide));
                    assertTrue(d.credit.contains("https://medlineplus.gov/") || d.credit.contains("https://meshb.nlm.nih.gov/"));
                    assertEquals(h.id,index.search(h.title,INTERNAL,"",1).get(0).id);
                }
            }
            assertEquals(500,terms.size());
            assertEquals("Diabetic ketoacidosis",index.search("DKA","","",1).get(0).title);
            assertEquals("Coeliac disease",index.search("celiac disease",INTERNAL,"",1).get(0).title);
            assertEquals("Iron deficiency anaemia",index.search("iron deficiency anemia",INTERNAL,"",1).get(0).title);
            assertEquals("Dengue fever",index.search("retro-orbital pain",INTERNAL,"",1,"Infectious diseases").get(0).title);
            assertTrue(index.search("retro-orbital pain",INTERNAL,"",10,"Gastroenterology").isEmpty());
            assertTrue(index.search("chest pain",INTERNAL,"",100).stream().anyMatch(h->h.rank==6&&h.title.equals("Aortic dissection")));
            assertTrue(index.search("",INTERNAL,"P",501).stream().allMatch(h->h.term.startsWith("p")));
        }
    }

    private TextView find(View v,String prefix){
        if(v instanceof TextView && ((TextView)v).getText().toString().startsWith(prefix))return (TextView)v;
        if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){
            TextView found=find(((ViewGroup)v).getChildAt(i),prefix);
            if(found!=null)return found;
        }
        return null;
    }
    private void finishLookup(MedicalDictionaryActivity activity) throws Exception{
        java.lang.reflect.Field field=MedicalDictionaryActivity.class.getDeclaredField("io");
        field.setAccessible(true);
        ((java.util.concurrent.ExecutorService)field.get(activity)).submit(()->{}).get(10,java.util.concurrent.TimeUnit.SECONDS);
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    }
    @Test public void internalProfileRendersAndSavesOffline() throws Exception{
        installProfiles();
        try(var controller=Robolectric.buildActivity(MedicalDictionaryActivity.class).setup()){
            MedicalDictionaryActivity a=controller.get();
            View root=a.getWindow().getDecorView();
            find(root,"Internal Medicine  ·  500").performClick();
            finishLookup(a);
            assertTrue(has(root,"All specialties  ·  500"));
            ((View)find(root,"Acromegaly").getParent()).performClick();
            finishLookup(a);
            assertTrue(has(root,"COMMON SYMPTOMS & SIGNS"));
            assertTrue(has(root,"Increasing ring or shoe size"));
            assertTrue(has(root,"CLINICAL OVERVIEW"));
            assertTrue(has(root,"Open reference online"));
            find(root,"Save").performClick();
            assertTrue(has(root,"Saved"));
            a.onBackPressed();
            finishLookup(a);
            find(root,"Saved").performClick();
            finishLookup(a);
            assertTrue(has(root,"Acromegaly"));
            assertFalse(has(root,"Acute Bronchitis"));
            assertFalse(StudyTransfer.pending(context,StudyTransfer.Kind.DICTIONARY,""));
        }
    }
    @Test public void damagedOrStoppedDownloadsAreNeverInstalled() throws Exception{
        Pack p=packs.get(0);
        byte[] bytes=Files.readAllBytes(archive(p).toPath());
        assertThrows(IOException.class,()->install(p,new ByteArrayInputStream(bytes,0,512),0,p.bytes,transfer));
        assertFalse(p.installed());
        assertThrows(InterruptedIOException.class,()->install(p,new ByteArrayInputStream(bytes),0,p.bytes,
                new Transfer(){
                    public boolean active(){return false;}
                    public void update(DownloadProgress progress){fail("Cancelled");}
                }));
        assertFalse(p.installed());
    }
}
