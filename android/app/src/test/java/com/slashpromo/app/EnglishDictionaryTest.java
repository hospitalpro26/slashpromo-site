package com.slashpromo.app;

import android.app.Application;
import android.content.*;
import android.os.Looper;
import android.text.Spanned;
import android.text.style.ClickableSpan;
import android.view.*;
import android.widget.TextView;
import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static com.slashpromo.app.MedicalDictionary.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class)
public class EnglishDictionaryTest {
    private Context app;
    private List<Pack> packs;
    @Before public void init(){
        app=RuntimeEnvironment.getApplication();
        packs=catalog(app,true);
        cleanup();
    }
    @After public void cleanup(){if(packs!=null)for(Pack p:packs)p.target.delete();}
    private void installCore()throws Exception{
        for(Pack p:packs)if(p.common){
            File file=null;
            for(String prefix:new String[]{"../lexicon","lexicon","android/lexicon"}){
                file=new File(prefix,p.file);
                if(file.isFile())break;
            }
            try(InputStream stream=new FileInputStream(file)){
                install(p,stream,0,p.bytes,new Transfer(){
                    public boolean active(){return true;}
                    public void update(DownloadProgress p){}
                });
            }
            assertTrue(p.installed());
        }
    }
    @Test public void verifiedPacksSupportOfflineLookup()throws Exception{
        int total=0;
        for(Pack p:packs)total+=p.count;
        assertEquals(608095,total);
        installCore();
        EnglishLexicon lex=new EnglishLexicon(packs);
        try{
            assertEquals("bank",lex.find("BANK").title);
            assertTrue(lex.find("bank").body.getJSONArray("g").length()>=3);
            assertTrue(lex.find("apple").body.has("sample"));
            assertTrue(lex.find("hospital").body.has("ur"));
            assertTrue(lex.find("went").bases.contains("go"));
            assertTrue(lex.suggest("running").contains("run"));
            assertNull(lex.find("thisisnotawordzzzzzz"));
            assertEquals("doctor's",EnglishLexicon.key("  DOCTOR’S  "));
        }finally{lex.close();}
    }
    @Test public void linksIncludePossessiveHyphenAndCommonWords(){
        TextView view=new TextView(app);
        view.setText("A patient’s long-term plan, 2026.");
        List<String> opened=new ArrayList<>();
        WordLinks.bind(view,opened::add);
        Spanned span=(Spanned)view.getText();
        for(ClickableSpan link:span.getSpans(0,span.length(),ClickableSpan.class))link.onClick(view);
        assertEquals(Arrays.asList("A","patient’s","long-term","plan"),opened);
    }
    @Test public void bilingualPracticeIsComplete(){
        WordPractice game=new WordPractice(app.getResources().openRawResource(R.raw.english_study));
        assertTrue(game.deck.size()>=60);
        for(String[] row:game.deck){
            assertEquals(7,row.length);
            assertTrue(row[0],row[3].toLowerCase(Locale.ROOT).contains(row[0]));
        }
        for(int mode=0;mode<WordPractice.MODES.length;mode++){
            game.begin(mode);
            Set<String> seen=new HashSet<>();
            for(int i=0;i<10;i++){
                game.number=i;game.prepare();
                assertTrue(seen.add(game.current()[0]));
                if(mode==2)assertTrue(game.prompt().contains("_____"));
                Set<String> options=new HashSet<>();
                for(int j:game.choices)assertTrue(options.add(game.answer(game.deck.get(j))));
                assertTrue(options.contains(game.answer(game.current())));
                assertTrue(game.check(game.answer(game.current())));
                assertFalse(game.check(game.answer(game.current())));
            }
            assertEquals(10,game.score);assertEquals(10,game.best);
        }
    }
    private TextView find(View view,String value){
        if(view instanceof TextView && ((TextView)view).getText().toString().startsWith(value))return (TextView)view;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){
                TextView t=find(group.getChildAt(i),value);
                if(t!=null)return t;
            }
        }
        return null;
    }
    private TextView await(View root,String value)throws Exception{
        for(int i=0;i<150;i++){
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            TextView view=find(root,value);
            if(view!=null)return view;
            Thread.sleep(20);
        }
        throw new AssertionError("Missing "+value);
    }
    @Test public void installedEnglishPacksOfferRefreshWithoutAutomaticDownload() throws Exception {
        installCore();
        try(var controller=Robolectric.buildActivity(EnglishDictionaryActivity.class).setup()){
            View root=controller.get().getWindow().getDecorView();
            assertNotNull(find(root,"Refresh all offline copies"));
            find(root,"Offline").performClick();
            assertNotNull(find(root,"Refresh offline copy"));
            assertNotNull(find(root,"Refresh all offline copies"));
            assertNotNull(find(root,"Remove offline copy"));
            assertFalse(StudyTransfer.pending(app,StudyTransfer.Kind.ENGLISH,""));
        }
    }
    @Test public void noAutomaticDownloadAndPracticeAvailable(){
        try(var controller=Robolectric.buildActivity(EnglishDictionaryActivity.class).setup()){
            View root=controller.get().getWindow().getDecorView();
            assertNotNull(find(root,"Download all"));
            assertFalse(StudyTransfer.pending(app,StudyTransfer.Kind.ENGLISH,""));
            assertTrue(find(root,"Games").performClick());
            assertTrue(find(root,"Urdu match").performClick());
            assertNotNull(find(root,"Question 1 of 10"));
        }
    }
    @Test public void supplementalUsagesAreAvailableOffline()throws Exception{
        for(String[] pair:new String[][]{{"hardware-dependent","Requiring a particular"},{"light-emitting","Producing or giving"}}){
            Intent intent=new Intent(app,EnglishDictionaryActivity.class).putExtra("word",pair[0]);
            try(var controller=Robolectric.buildActivity(EnglishDictionaryActivity.class,intent).setup()){
                View root=controller.get().getWindow().getDecorView();
                assertNotNull(await(root,pair[1]));
            }
        }
    }
    @Test public void nestedDefinitionAndBackStayOnDevice()throws Exception{
        installCore();
        Intent intent=new Intent(app,EnglishDictionaryActivity.class).putExtra("word","bank");
        try(var controller=Robolectric.buildActivity(EnglishDictionaryActivity.class,intent).setup()){
            EnglishDictionaryActivity activity=controller.get();
            View root=activity.getWindow().getDecorView();
            TextView def=await(root,"An institution where");
            Spanned text=(Spanned)def.getText();
            int start=text.toString().indexOf("money");
            assertTrue(start>0);
            text.getSpans(start,start+5,ClickableSpan.class)[0].onClick(def);
            assertNotNull(await(root,"money"));
            activity.onBackPressed();
            assertNotNull(await(root,"An institution where"));
            assertFalse(StudyTransfer.pending(app,StudyTransfer.Kind.ENGLISH,""));
        }
    }
}
