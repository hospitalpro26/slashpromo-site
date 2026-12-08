package com.slashpromo.app;

import android.database.sqlite.SQLiteDatabase;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Source-independent checks: the fixture contains no textbook prose or pages. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28)
public class DavidsonEndocrinologyTest {
    private static DavidsonEndocrinology.Catalog production() throws Exception {
        File file=new File("src/main/res/raw/davidson_endocrinology.json");
        return DavidsonEndocrinology.parse(new JSONObject(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8)));
    }

    @Test public void completeIndexRetainsAllNineSectionsAndNamedConditions() throws Exception {
        DavidsonEndocrinology.Catalog catalog=production();
        assertEquals(9,catalog.groups().size());
        Set<String> ids=new HashSet<>(),titles=new HashSet<>();
        int count=0;
        for(DavidsonEndocrinology.Group group:catalog.groups()){
            assertSame(group,catalog.group(group.id));
            List<DavidsonEndocrinology.Topic> topics=catalog.groupTopics(group.id);
            assertFalse("An index section must be readable: "+group.title,topics.isEmpty());
            for(DavidsonEndocrinology.Topic topic:topics){
                assertTrue("Stable IDs must be unique",ids.add(topic.id));
                assertEquals(group.id,topic.group);
                assertSame(topic,catalog.topic(topic.id));
                assertTrue(topic.first>=648&&topic.last<=701&&topic.last>=topic.first);
                assertFalse("No empty text view for "+topic.title,topic.sections.isEmpty());
                titles.add(topic.title);count++;
            }
        }
        assertTrue("The complete chapter index includes anatomy and presenting problems",count>=61);
        for(String title:new String[]{"Clinical examination in endocrine disease","Thyrotoxicosis","Hypothyroidism",
                "Autoimmune thyroid disease","Transient thyroiditis","Thyroid neoplasia","Delayed puberty",
                "Amenorrhoea","Male hypogonadism","Infertility","Gynaecomastia","Hirsutism",
                "Polycystic ovary syndrome","Turner syndrome","Klinefelter syndrome","Hypercalcaemia",
                "Hypocalcaemia","Primary hyperparathyroidism","Hypoparathyroidism","Cushing’s syndrome",
                "Adrenal insufficiency","Primary hyperaldosteronism","Congenital adrenal hyperplasia",
                "Spontaneous hypoglycaemia","Hypopituitarism","Pituitary tumour","Prolactinoma","Acromegaly",
                "Craniopharyngioma","Diabetes insipidus","Multiple endocrine neoplasia",
                "Autoimmune polyendocrine syndromes","Endocrine effects of cancer immunotherapy",
                "Late effects of childhood cancer therapy","Opioid-induced endocrine dysfunction"})
            assertTrue("Missing content-index entry: "+title,titles.contains(title));
        assertTrue(catalog.containsPage(648));assertTrue(catalog.containsPage(701));
        assertFalse(catalog.containsPage(647));assertFalse(catalog.containsPage(702));
    }

    @Test public void searchFindsConditionsWithinTheirSystemAndKeepsGenericHeadingsScoped() throws Exception {
        DavidsonEndocrinology.Catalog catalog=production();
        List<DavidsonEndocrinology.Topic> hits=catalog.search("THYROTOXICOSIS","");
        DavidsonEndocrinology.Topic topic=withTitle(hits,"Thyrotoxicosis");
        assertNotNull(topic);
        assertTrue(catalog.group(topic.group).title.toLowerCase(java.util.Locale.ROOT).contains("thyroid"));
        assertNotNull(withTitle(catalog.search("thyrotoxicosis",topic.group),"Thyrotoxicosis"));
        for(DavidsonEndocrinology.Group group:catalog.groups())if(!group.id.equals(topic.group))
            assertNull(withTitle(catalog.search("thyrotoxicosis",group.id),"Thyrotoxicosis"));
        assertNull("A chapter outside Endocrinology must retain its own page route",
                catalog.match("Thyrotoxicosis",21,"652",topic.context));
        assertNotNull(catalog.match(topic.title,20,"652",topic.context));
        assertNull(catalog.match(topic.title,20,"700",topic.context));
    }

    @Test public void repeatedTitlesResolveOnlyToTheirSourcePageAndContext() throws Exception {
        DavidsonEndocrinology.Catalog catalog=DavidsonEndocrinology.parse(fixture());
        assertEquals("left",catalog.match("Functional anatomy",20,"652","Thyroid").id);
        assertEquals("right",catalog.match("Functional anatomy",20,"652","Adrenal").id);
        assertNull("Ambiguous generic headings must not open another condition",
                catalog.match("Functional anatomy",20,"652","Unrelated"));
        assertNull(catalog.match("Functional anatomy",23,"652","Thyroid"));
        assertNull(catalog.match("Functional anatomy",20,"850","Thyroid"));
    }

    @Test public void printedPagesUseTheDownloadedIndexAndRejectAmbiguousMappings(){
        try(SQLiteDatabase db=SQLiteDatabase.create(null)){
            db.execSQL("CREATE TABLE pages(id INTEGER,chapter INTEGER,label TEXT)");
            db.execSQL("INSERT INTO pages VALUES(17,20,'652'),(91,20,'653'),(22,23,'652')");
            assertEquals(17,DavidsonEndocrinology.physical(db,652));
            assertEquals(91,DavidsonEndocrinology.physical(db,653));
            try{DavidsonEndocrinology.physical(db,654);fail("Missing page must fail");}catch(IllegalStateException expected){}
            db.execSQL("INSERT INTO pages VALUES(23,20,'652')");
            try{DavidsonEndocrinology.physical(db,652);fail("Duplicate page must fail");}catch(IllegalStateException expected){}
        }
    }

    @Test public void textExtractionPreservesRegionOrderAndExcludesTheAdjacentCondition() throws Exception {
        PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication());
        File directory=Files.createTempDirectory("endocrine-regions").toFile();
        try{
            writeSource(directory);
            DavidsonEndocrinology.Catalog catalog=DavidsonEndocrinology.parse(fixture());
            DavidsonEndocrinology.Answer answer=catalog.read(directory,catalog.topic("left").sections.get(0));
            try{
                StringBuilder text=new StringBuilder();
                for(DavidsonEndocrinology.Block block:answer.blocks){assertNull(block.image);text.append(block.text).append('\n');}
                String actual=text.toString();
                assertTrue(actual.contains("Synthetic left source 12.5 mmol/L"));
                assertTrue(actual.contains("Synthetic right continuation"));
                assertTrue(actual.contains("Synthetic second page"));
                assertTrue(actual.indexOf("left source")<actual.indexOf("right continuation"));
                assertTrue(actual.indexOf("right continuation")<actual.indexOf("second page"));
                assertFalse(actual.contains("Adjacent condition must stay out"));
            }finally{answer.discard();}
        }finally{DavidsonOfflineStateTest.deleteFixture(directory);}
    }

    @Test public void missingSourcePageFailsInsteadOfReturningAnotherChapter() throws Exception {
        PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication());
        File directory=Files.createTempDirectory("endocrine-missing-source").toFile();
        try{
            writeSource(directory);
            try(SQLiteDatabase db=SQLiteDatabase.openDatabase(new File(directory,"study.db").getPath(),null,SQLiteDatabase.OPEN_READWRITE)){
                db.execSQL("UPDATE pages SET chapter=21 WHERE label='653'");
            }
            DavidsonEndocrinology.Catalog catalog=DavidsonEndocrinology.parse(fixture());
            try{catalog.read(directory,catalog.topic("left").sections.get(0));fail("Do not leak text from a different chapter");}
            catch(Exception expected){}
        }finally{DavidsonOfflineStateTest.deleteFixture(directory);}
    }

    @Test public void normalizationPreservesClinicalUnitsSuperscriptsAndVerifiedSourceSymbols() throws Exception {
        java.util.Map<Integer,String> glyphs=new java.util.LinkedHashMap<>();
        glyphs.put(0xe001,"μ");glyphs.put(0xe002,"≤");glyphs.put(0xe003,"fi");
        assertEquals("μg ≤ 0.5 mg/m²; T₄; fibrosis",DavidsonEndocrinology.readable("\ue001g \ue002 0.5 mg/m²; T₄; \ue003brosis",glyphs));
        assertEquals("hypopituitarism",DavidsonEndocrinology.readable("hypopitui-\ntarism",glyphs));
        try{DavidsonEndocrinology.readable("Unverified \ue099 symbol",glyphs);fail("Unknown clinical symbols must not be silently removed");}
        catch(java.io.IOException expected){}
    }

    private static DavidsonEndocrinology.Topic withTitle(List<DavidsonEndocrinology.Topic> topics,String title){
        for(DavidsonEndocrinology.Topic topic:topics)if(title.equals(topic.title))return topic;
        return null;
    }

    private static JSONObject fixture() throws Exception {
        JSONObject root=new JSONObject().put("version",1).put("chapter",20).put("glyphs",new JSONObject());
        JSONArray groups=new JSONArray(),topics=new JSONArray();
        for(String id:new String[]{"thyroid","adrenal"})groups.put(new JSONObject().put("id",id)
                .put("title",id.equals("thyroid")?"Thyroid":"Adrenal").put("first",652).put("last",653)
                .put("topics",new JSONArray().put(id.equals("thyroid")?"left":"right")));
        for(String id:new String[]{"left","right"}){
            JSONArray regions=id.equals("left")?new JSONArray("[[652,40,60,290,110,0],[652,310,60,580,110,0],[653,40,60,290,110,0]]"):
                    new JSONArray("[[652,310,60,580,110,0]]");
            topics.put(new JSONObject().put("id",id).put("group",id.equals("left")?"thyroid":"adrenal")
                    .put("title","Functional anatomy").put("context",id.equals("left")?"Thyroid":"Adrenal")
                    .put("first",652).put("last",653).put("sections",new JSONArray().put(new JSONObject()
                            .put("id",id+"-source").put("title","Source passage").put("regions",regions))));
        }
        return root.put("groups",groups).put("topics",topics);
    }

    private static void writeSource(File directory) throws Exception {
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(new File(directory,"study.db"),null)){
            db.execSQL("CREATE TABLE pages(id INTEGER,chapter INTEGER,label TEXT)");
            db.execSQL("INSERT INTO pages VALUES(1,20,'652'),(2,20,'653')");
        }
        try(PDDocument document=new PDDocument()){
            PDPage first=new PDPage(new PDRectangle(612,782)),second=new PDPage(new PDRectangle(612,782));
            document.addPage(first);document.addPage(second);
            try(PDPageContentStream out=new PDPageContentStream(document,first)){
                write(out,50,700,"Synthetic left source 12.5 mmol/L");
                write(out,320,700,"Synthetic right continuation");
                write(out,320,400,"Adjacent condition must stay out");
            }
            try(PDPageContentStream out=new PDPageContentStream(document,second)){
                write(out,50,700,"Synthetic second page");
            }
            document.save(new File(directory,"original.pdf"));
        }
    }
    private static void write(PDPageContentStream out,float x,float y,String text) throws Exception {
        out.beginText();out.setFont(PDType1Font.HELVETICA,10);out.newLineAtOffset(x,y);out.showText(text);out.endText();
    }
}
