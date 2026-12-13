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
        assertEquals(8,packs.size());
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
        assertEquals(67915,n);
        String saved;
        try(Index db=new Index(packs)){
            Hit h=db.search("dyspnoea","signs","",10).get(0);
            assertEquals("Dyspnea",h.title);
            assertFalse(db.read(h).related.isEmpty());
            saved=h.id;
            assertEquals("Polycythaemia vera",db.search("polycythemia vera","","",10).get(0).title);
            assertEquals("Acute Kidney Injury",db.search("AKI","","",10).get(0).title);
            assertEquals("Murphy sign",db.search("Murphy’s sign","signs","",10).get(0).title);
            assertTrue(db.read(db.search("asthma","","",10).get(0)).guide.length()>1000);
            assertTrue(db.search("","clinical","B",10).get(0).term.startsWith("b"));
            assertTrue(db.search("%%%","","",10).isEmpty());
        }
        try(Index reopened=new Index(catalog(context))){
            assertEquals("Dyspnea",reopened.resolve(Collections.singletonList(saved)).get(0).title);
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
