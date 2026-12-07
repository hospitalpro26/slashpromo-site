package com.slashpromo.app;

import android.database.sqlite.SQLiteDatabase;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.io.File;
import java.nio.file.Files;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28)
public class DavidsonPancreatitisTest {
    @Test public void searchFindsBothTopicsAndRelevantSubheadings(){
        assertTrue(DavidsonPancreatitis.matches("acute","pancreatitis"));
        assertTrue(DavidsonPancreatitis.matches("chronic","PANCREATITIS"));
        assertTrue(DavidsonPancreatitis.matches("acute","acute pancreatitis management"));
        assertTrue(DavidsonPancreatitis.matches("chronic","chronic pancreatitis malabsorption"));
        assertFalse(DavidsonPancreatitis.matches("acute","chronic pancreatitis"));
        assertFalse(DavidsonPancreatitis.matches("chronic","asthma"));
        assertEquals("acute",DavidsonPancreatitis.key("Pancreatitis, acute"));
        assertEquals("chronic",DavidsonPancreatitis.key("Chronic pancreatitis"));
    }
    @Test public void resolvesPrintedPagesInsteadOfAssumingPdfOffset(){
        try(SQLiteDatabase db=SQLiteDatabase.create(null)){
            db.execSQL("CREATE TABLE pages(id INTEGER,chapter INTEGER,label TEXT)");
            db.execSQL("INSERT INTO pages VALUES(905,23,'850'),(907,23,'852'),(909,23,'854'),(22,1,'850')");
            assertEquals(905,DavidsonPancreatitis.physical(db,850));
            assertEquals(909,DavidsonPancreatitis.physical(db,854));
            try{DavidsonPancreatitis.physical(db,999);fail("Missing page must fail");}catch(IllegalStateException expected){}
        }
    }
    @Test public void extractionKeepsColumnOrderAndExcludesAdjacentTopic()throws Exception{
        PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication());
        File dir=Files.createTempDirectory("davidson-region-test").toFile();
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(new File(dir,"study.db"),null)){
            db.execSQL("CREATE TABLE pages(id INTEGER,chapter INTEGER,label TEXT)");
            db.execSQL("INSERT INTO pages VALUES(1,23,'852')");
        }
        try(PDDocument doc=new PDDocument()){
            PDPage page=new PDPage(new PDRectangle(612,782));doc.addPage(page);
            try(PDPageContentStream out=new PDPageContentStream(doc,page)){
                out.beginText();out.setFont(PDType1Font.HELVETICA,10);out.newLineAtOffset(50,700);out.showText("First column source.");out.endText();
                out.beginText();out.setFont(PDType1Font.HELVETICA,10);out.newLineAtOffset(320,700);out.showText("Continuation source.");out.endText();
                out.beginText();out.setFont(PDType1Font.HELVETICA,10);out.newLineAtOffset(320,400);out.showText("Unrelated topic excluded.");out.endText();
            }
            doc.save(new File(dir,"original.pdf"));
        }
        JSONObject section=new JSONObject("{\"regions\":[[852,47,60,298,100,0],[852,308,60,559,100,0]]}");
        DavidsonPancreatitis.Answer result=DavidsonPancreatitis.read(dir,section);
        assertEquals("First column source.\n\nContinuation source.",result.text);
        assertTrue(result.images.isEmpty());
    }
    @Test public void regionsStayInsideTopicBoundaries()throws Exception{
        JSONObject index=new JSONObject(new String(Files.readAllBytes(new File("src/main/res/raw/davidson_pancreatitis.json").toPath()),java.nio.charset.StandardCharsets.UTF_8));
        for(String key:DavidsonPancreatitis.KEYS){
            JSONArray sections=index.getJSONArray(key);assertEquals(13,sections.length());
            for(int i=0;i<sections.length();i++){
                JSONObject section=sections.getJSONObject(i);
                for(String field:new String[]{"regions","textRegions"}){
                    JSONArray regions=section.optJSONArray(field);if(regions==null)continue;
                    for(int j=0;j<regions.length();j++){
                        JSONArray r=regions.getJSONArray(j);int p=r.getInt(0);
                        assertTrue(p>=DavidsonPancreatitis.first(key)&&p<=DavidsonPancreatitis.last(key));
                        assertTrue(r.getDouble(1)>=0&&r.getDouble(3)<=612&&r.getDouble(1)<r.getDouble(3));
                        assertTrue(r.getDouble(2)>=40&&r.getDouble(4)<=746&&r.getDouble(2)<r.getDouble(4));
                        if(key.equals("acute")&&p==852&&r.getDouble(1)>300)assertTrue(r.getDouble(4)<396);
                        if(key.equals("chronic")&&p==854&&r.getDouble(1)>300)assertTrue(r.getDouble(4)<222);
                    }
                }
            }
        }
        assertEquals("fibrosis fluid • pancreatic",DavidsonPancreatitis.readable("\ue01ebrosis \ue01fuid \ue04c pancre-\natic"));
    }
}
