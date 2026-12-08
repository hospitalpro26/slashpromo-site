package com.slashpromo.app;

import android.database.sqlite.SQLiteDatabase;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.cos.COSDictionary;
import com.tom_roush.pdfbox.cos.COSName;
import com.tom_roush.pdfbox.cos.COSStream;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import com.tom_roush.pdfbox.text.TextPosition;
import com.tom_roush.pdfbox.util.Matrix;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Synthetic source fixtures verify shared reading without including textbook passages. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28)
public class DavidsonCardiologyTest {
    @Test public void completeCardiologyCatalogPreservesTheContentsAndNamedConditions() throws Exception {
        JSONObject source=new JSONObject(new String(Files.readAllBytes(new File("src/main/res/raw/davidson_cardiology.json").toPath()),StandardCharsets.UTF_8));
        DavidsonEndocrinology.Catalog catalog=DavidsonEndocrinology.parseCardiology(source);
        assertEquals(13,catalog.groups().size());
        Set<String> ids=new LinkedHashSet<>(),titles=new LinkedHashSet<>();
        for(DavidsonEndocrinology.Group group:catalog.groups()){
            assertFalse(catalog.groupTopics(group.id).isEmpty());
            for(DavidsonEndocrinology.Topic topic:catalog.groupTopics(group.id)){
                assertTrue(ids.add(topic.id));titles.add(topic.title);assertFalse(topic.sections.isEmpty());
                assertTrue(topic.first>=386&&topic.last<=478);
                assertNotNull("Each indexed condition must remain searchable: "+topic.title,
                        catalog.search(topic.title,topic.group).stream().filter(hit->hit.id.equals(topic.id)).findFirst().orElse(null));
            }
        }
        assertTrue(ids.size()>=100);
        for(String title:new String[]{"Electrocardiogram","Cardiac biomarkers","Cardiac catheterisation","Chest pain on exertion",
                "Heart failure","Atrial fibrillation","Ventricular tachycardia","Anti-arrhythmic drugs","Angina pectoris",
                "Acute coronary syndrome","Aortic aneurysm","Aortic dissection","Hypertension","Mitral stenosis",
                "Aortic stenosis","Infective endocarditis","Atrial septal defect","Ventricular septal defect",
                "Tetralogy of Fallot","Myocarditis","Cardiomyopathy","Acute pericarditis","Cardiac tamponade"})
            assertTrue("Missing Cardiology topic: "+title,titles.contains(title));
        assertEquals("Clinical examination of the cardiovascular system",catalog.groups().get(0).title);
        assertEquals("Diseases of the pericardium",catalog.groups().get(12).title);
    }

    @Test public void chapterIdentityAndBoundariesAreIndependentOfEndocrinology() throws Exception {
        DavidsonEndocrinology.Catalog cardiac=DavidsonEndocrinology.parseCardiology(metadata(16,400));
        assertEquals(16,cardiac.chapter);assertEquals("Cardiology",cardiac.title);
        assertEquals(385,cardiac.indexPage);assertEquals(386,cardiac.first);assertEquals(478,cardiac.last);
        assertTrue(cardiac.containsPage(386));assertTrue(cardiac.containsPage(478));
        for(int page:new int[]{385,479,648,701})assertFalse(cardiac.containsPage(page));
        DavidsonEndocrinology.Catalog endocrine=DavidsonEndocrinology.parse(metadata(20,652));
        assertEquals(20,endocrine.chapter);assertEquals("Endocrinology",endocrine.title);
        assertEquals(647,endocrine.indexPage);assertEquals(648,endocrine.first);assertEquals(701,endocrine.last);
        for(JSONObject invalid:Arrays.asList(metadata(20,652),metadata(16,385),metadata(16,479),
                metadata(16,400).put("first",385),metadata(16,400).put("last",479),
                metadata(16,400).put("indexPage",384),metadata(16,400).put("pdfSha256","wrong"))){
            try{DavidsonEndocrinology.parseCardiology(invalid);fail("Invalid Cardiology source must fail");}
            catch(IOException expected){}
        }
        try{DavidsonEndocrinology.parse(metadata(16,400));fail("Default parser remains Endocrinology");}
        catch(IOException expected){}
    }

    @Test public void clinicalNotationUsesOriginalLayoutWherePlainTextLosesScriptFormatting() throws Exception {
        JSONObject source=new JSONObject(new String(Files.readAllBytes(new File("src/main/res/raw/davidson_cardiology.json").toPath()),StandardCharsets.UTF_8));
        DavidsonEndocrinology.Catalog catalog=DavidsonEndocrinology.parseCardiology(source);
        // Verified source locations cover the I_f channel, CHA2DS2-VASc, beta receptor indices,
        // ECG lead indices, isotope superscript and squared valve-area units.
        originalNotation(catalog,"coronary-artery-disease-angina-pectoris","if-channel-antagonist",430,80,578);
        originalNotation(catalog,"arrhythmias-atrial-fibrillation","prevention-of-thromboembolism-and-stroke",415,100,70);
        originalNotation(catalog,"arrhythmia-management-class-ii-drugs","non-selective-blockers",420,100,690);
        originalNotation(catalog,"investigations-the-12-lead-ecg","overview",393,100,380);
        originalNotation(catalog,"investigations-myocardial-perfusion-scanning","overview",397,400,590);
        originalNotation(catalog,"heart-valves-mitral-stenosis","pathogenesis",453,400,540);
    }

    private static void originalNotation(DavidsonEndocrinology.Catalog catalog,String topicId,String sectionId,
                                         int page,float x,float y){
        DavidsonEndocrinology.Topic topic=catalog.topic(topicId);assertNotNull(topic);
        boolean original=false;
        for(DavidsonEndocrinology.Section section:topic.sections)if(section.id.equals(sectionId)){
            List<DavidsonEndocrinology.Region> regions=new ArrayList<>(section.regions);regions.addAll(section.textRegions);
            for(DavidsonEndocrinology.Region region:regions)if(region.page==page&&region.rect.contains(x,y)){
                assertEquals("Script-bearing source must keep its exact original layout",1,region.kind);original=true;
            }
        }
        assertTrue("Verified notation remains available in the original layout",original);
    }

    @Test public void sourceRegionsAndTableTextCannotEscapeTheSelectedChapter() throws Exception {
        for(String regionKey:new String[]{"regions","textRegions"}){
            JSONObject invalid=metadata(16,400);
            invalid.getJSONArray("topics").getJSONObject(0).getJSONArray("sections").getJSONObject(0)
                    .put(regionKey,new JSONArray("[[652,40,60,290,140,0]]"));
            try{DavidsonEndocrinology.parseCardiology(invalid);fail("Region must stay in Cardiology");}
            catch(IOException expected){}
        }
    }

    @Test public void conditionAndGenericHeadingsNeverMatchAnotherChapter() throws Exception {
        DavidsonEndocrinology.Catalog cardiac=DavidsonEndocrinology.parseCardiology(metadata(16,400));
        assertEquals("condition",cardiac.match("Synthetic condition",16,"400","Cardiac group").id);
        assertEquals("condition",cardiac.match("Overview",16,"400","Synthetic condition").id);
        assertNull(cardiac.match("Overview",16,"400","Unrelated condition"));
        assertNull(cardiac.match("Synthetic condition",20,"400","Cardiac group"));
        assertNull(cardiac.match("Overview",20,"652","Synthetic condition"));
        assertNull(cardiac.match("Synthetic condition",16,"401","Cardiac group"));
        assertEquals("condition",cardiac.search("synthetic","").get(0).id);
    }

    @Test public void physicalPagesUseChapterAndLabelIncludingTheOriginalContents() throws Exception {
        DavidsonEndocrinology.Catalog cardiac=DavidsonEndocrinology.parseCardiology(metadata(16,400));
        try(SQLiteDatabase db=SQLiteDatabase.create(null)){
            db.execSQL("CREATE TABLE pages(id INTEGER,chapter INTEGER,label TEXT)");
            db.execSQL("INSERT INTO pages VALUES(429,16,'385'),(444,16,'400'),(700,20,'400'),(703,20,'652')");
            assertEquals(429,cardiac.physical(db,385));assertEquals(444,cardiac.physical(db,400));
            assertEquals(703,DavidsonEndocrinology.physical(db,652));
            try{cardiac.physical(db,401);fail("Missing page must fail");}catch(IllegalStateException expected){}
            try{cardiac.physical(db,652);fail("Another chapter must fail");}catch(IllegalArgumentException expected){}
            db.execSQL("INSERT INTO pages VALUES(445,16,'400')");
            try{cardiac.physical(db,400);fail("Duplicate source mapping must fail");}catch(IllegalStateException expected){}
        }
    }

    @Test public void chaptersReadTheirOwnTextAndKeepSeparatePrivateCaches() throws Exception {
        File directory=fixture();
        try{
            DavidsonEndocrinology.Catalog cardiac=DavidsonEndocrinology.parseCardiology(metadata(16,400));
            DavidsonEndocrinology.Catalog endocrine=DavidsonEndocrinology.parse(metadata(20,652));
            assertEquals("Synthetic cardiac source",read(cardiac,directory,new ArrayList<>()));
            assertEquals("Synthetic endocrine source",read(endocrine,directory,new ArrayList<>()));
            List<String> stages=new ArrayList<>();
            assertEquals("Synthetic cardiac source",read(cardiac,directory,stages));
            assertTrue(stages.contains("Opening saved text"));
            assertFalse(stages.stream().anyMatch(stage->stage.startsWith("Preparing text")));
            assertEquals(2,new File(directory,"endocrine-text-v1").listFiles().length);
            try{cardiac.read(directory,endocrine.topic("condition").sections.get(0));fail("Foreign section must fail");}
            catch(IOException expected){}
            try(SQLiteDatabase db=SQLiteDatabase.openDatabase(new File(directory,"study.db").getPath(),null,SQLiteDatabase.OPEN_READWRITE)){
                db.execSQL("UPDATE pages SET chapter=20 WHERE label='400'");
            }
            try{read(cardiac,directory,new ArrayList<>());fail("Saved text cannot bypass chapter validation");}
            catch(IllegalStateException expected){}
            CmdtBook.discard(directory);assertFalse(directory.exists());
        }finally{DavidsonOfflineStateTest.deleteFixture(directory);}
    }

    @Test public void fontSpecificLigaturesRetainTheirSourceGeometryAndUnknownGlyphs() throws Exception {
        PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication());
        Map<String,Map<Integer,String>> fonts=new LinkedHashMap<>();
        fonts.put("Helvetica",Collections.singletonMap(0xe01f,"fl"));
        fonts.put("Helvetica-Bold",Collections.singletonMap(0xe01f,"fi"));
        TextPosition original=position(PDType1Font.HELVETICA,"\ue01f");
        TextPosition replaced=DavidsonPdfText.replaceFontGlyphs(original,fonts);
        assertEquals("fl",replaced.getUnicode());
        assertEquals(original.getX(),replaced.getX(),0);assertEquals(original.getY(),replaced.getY(),0);
        assertEquals(original.getWidth(),replaced.getWidth(),0);assertEquals(original.getHeight(),replaced.getHeight(),0);
        assertSame(original.getFont(),replaced.getFont());
        assertEquals("fi",DavidsonPdfText.replaceFontGlyphs(position(PDType1Font.HELVETICA_BOLD,"\ue01f"),fonts).getUnicode());
        TextPosition unknown=position(PDType1Font.TIMES_ROMAN,"\ue01f");
        assertSame(unknown,DavidsonPdfText.replaceFontGlyphs(unknown,fonts));
        try{DavidsonEndocrinology.readable(unknown.getUnicode(),Collections.emptyMap());fail("Unknown font cannot guess a ligature");}
        catch(IOException expected){}
        assertEquals("μg ≤ 0.5 mg/m²; T₄",DavidsonPdfText.replaceFontGlyphs(position(PDType1Font.HELVETICA,"μg ≤ 0.5 mg/m²; T₄"),fonts).getUnicode());
    }

    @Test public void extractionUsesFontSpecificGlyphsBeforeSavingExactText() throws Exception {
        File directory=fixture();
        try{
            writeFontSource(directory);
            JSONObject metadata=metadata(16,400).put("glyphsByFont",new JSONObject()
                    .put("Helvetica",new JSONObject().put("e01f","fl"))
                    .put("Helvetica-Bold",new JSONObject().put("e01f","fi")));
            DavidsonEndocrinology.Catalog cardiac=DavidsonEndocrinology.parseCardiology(metadata);
            assertEquals("fl\nfi",read(cardiac,directory,new ArrayList<>()));
            List<String> stages=new ArrayList<>();
            assertEquals("fl\nfi",read(cardiac,directory,stages));assertTrue(stages.contains("Opening saved text"));
            metadata.getJSONObject("glyphsByFont").remove("Helvetica-Bold");
            try{read(DavidsonEndocrinology.parseCardiology(metadata),directory,new ArrayList<>());fail("Missing font mapping must fail");}
            catch(IOException expected){}
            metadata.put("glyphs",new JSONObject().put("e01f"," "));
            try{DavidsonEndocrinology.parseCardiology(metadata);fail("Ambiguous fallback must fail");}
            catch(IOException expected){}
        }finally{DavidsonOfflineStateTest.deleteFixture(directory);}
    }

    @Test public void sourceOrderKeepsScriptSequenceAndExcludesOnlyTheVerifiedOverlayFont() throws Exception {
        File directory=fixture();
        try{
            try(PDDocument document=new PDDocument()){
                document.addPage(new PDPage(new PDRectangle(612,782)));
                PDPage page=new PDPage(new PDRectangle(612,782));document.addPage(page);
                try(PDPageContentStream out=new PDPageContentStream(document,page)){
                    out.beginText();out.setFont(PDType1Font.HELVETICA,10);out.newLineAtOffset(50,700);out.showText("CHA");
                    out.setFont(PDType1Font.HELVETICA,6);out.setTextRise(-5);out.showText("2");
                    out.setFont(PDType1Font.HELVETICA,10);out.setTextRise(0);out.showText("DS");
                    out.setFont(PDType1Font.HELVETICA,6);out.setTextRise(-5);out.showText("2");
                    out.setFont(PDType1Font.HELVETICA,10);out.setTextRise(0);out.showText("-VASc");out.endText();
                    write(out,PDType1Font.HELVETICA,670,"CABG");
                    write(out,PDType1Font.TIMES_ITALIC,670,"LEGEND");
                    write(out,PDType1Font.TIMES_ROMAN,650,"SAFE");
                }
                document.save(new File(directory,"original.pdf"));
            }
            JSONObject source=metadata(16,400).put("textOrder","source")
                    .put("excludedTextFonts",new JSONArray().put("Times-Italic"));
            DavidsonEndocrinology.Catalog cardiac=DavidsonEndocrinology.parseCardiology(source);
            String cold=read(cardiac,directory,new ArrayList<>());
            assertEquals("CHA2DS2-VAScCABGSAFE",cold.replaceAll("\\s+",""));
            List<String> stages=new ArrayList<>();
            assertEquals("CHA2DS2-VAScCABGSAFE",read(cardiac,directory,stages).replaceAll("\\s+",""));
            assertTrue(stages.contains("Opening saved text"));
            source.remove("excludedTextFonts");
            assertTrue("Only an explicitly verified font may be removed",
                    read(DavidsonEndocrinology.parseCardiology(source),directory,new ArrayList<>()).contains("LEGEND"));
            source.put("textOrder","guessed");
            try{DavidsonEndocrinology.parseCardiology(source);fail("Unknown text order must fail");}
            catch(IOException expected){}
        }finally{DavidsonOfflineStateTest.deleteFixture(directory);}
    }

    private static TextPosition position(PDType1Font font,String text){
        return new TextPosition(0,612,782,new Matrix(1,0,0,1,50,700),60,700,10,10,3,text,new int[]{65},font,10,10);
    }
    private static JSONObject metadata(int chapter,int page) throws Exception {
        JSONObject section=new JSONObject().put("id","overview").put("title","Overview")
                .put("regions",new JSONArray("[["+page+",40,60,290,140,0]]"));
        JSONObject topic=new JSONObject().put("id","condition").put("group","group").put("title","Synthetic condition")
                .put("first",page).put("last",page).put("sections",new JSONArray().put(section));
        JSONObject group=new JSONObject().put("id","group").put("title","Cardiac group").put("first",page).put("last",page)
                .put("topics",new JSONArray().put("condition"));
        return new JSONObject().put("version",1).put("chapter",chapter)
                .put("groups",new JSONArray().put(group)).put("topics",new JSONArray().put(topic));
    }
    private static String read(DavidsonEndocrinology.Catalog catalog,File directory,List<String> stages) throws Exception {
        DavidsonEndocrinology.Answer answer=catalog.read(directory,catalog.topic("condition").sections.get(0),(stage,done,total)->{
            stages.add(stage);if(total>0)assertTrue(done>=0&&done<=total);
        });
        try{StringBuilder text=new StringBuilder();for(DavidsonEndocrinology.Block block:answer.blocks)text.append(block.text);return text.toString();}
        finally{answer.discard();}
    }
    private static File fixture() throws Exception {
        PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication());
        File directory=Files.createTempDirectory("davidson-cardiology").toFile();
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(new File(directory,"study.db"),null)){
            db.execSQL("CREATE TABLE pages(id INTEGER,chapter INTEGER,label TEXT)");
            db.execSQL("INSERT INTO pages VALUES(1,20,'652'),(2,16,'400')");
        }
        try(PDDocument document=new PDDocument()){
            for(String label:new String[]{"Synthetic endocrine source","Synthetic cardiac source"}){
                PDPage page=new PDPage(new PDRectangle(612,782));document.addPage(page);
                try(PDPageContentStream out=new PDPageContentStream(document,page)){write(out,PDType1Font.HELVETICA,700,label);}
            }
            document.save(new File(directory,"original.pdf"));
        }
        return directory;
    }
    private static void writeFontSource(File directory) throws Exception {
        try(PDDocument document=new PDDocument()){
            document.addPage(new PDPage(new PDRectangle(612,782)));
            PDPage page=new PDPage(new PDRectangle(612,782));document.addPage(page);
            PDType1Font normal=new PDType1Font(new COSDictionary(PDType1Font.HELVETICA.getCOSObject()));
            PDType1Font bold=new PDType1Font(new COSDictionary(PDType1Font.HELVETICA_BOLD.getCOSObject()));
            try(PDPageContentStream out=new PDPageContentStream(document,page)){
                write(out,normal,700,"A");write(out,bold,670,"A");
            }
            String cmap="/CIDInit /ProcSet findresource begin 12 dict begin begincmap "
                    +"/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def "
                    +"/CMapName /Synthetic def /CMapType 2 def 1 begincodespacerange <00> <FF> endcodespacerange "
                    +"1 beginbfchar <41> <E01F> endbfchar endcmap CMapName currentdict /CMap defineresource pop end end";
            for(PDType1Font font:new PDType1Font[]{normal,bold}){
                COSStream stream=document.getDocument().createCOSStream();
                try(OutputStream out=stream.createOutputStream()){out.write(cmap.getBytes(StandardCharsets.US_ASCII));}
                font.getCOSObject().setItem(COSName.TO_UNICODE,stream);
            }
            document.save(new File(directory,"original.pdf"));
        }
    }
    private static void write(PDPageContentStream out,PDType1Font font,float y,String text) throws Exception {
        out.beginText();out.setFont(font,10);out.newLineAtOffset(50,y);out.showText(text);out.endText();
    }
}
