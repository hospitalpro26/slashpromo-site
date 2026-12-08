package com.slashpromo.app;

import android.database.sqlite.SQLiteDatabase;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import java.io.File;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28)
public class DavidsonTextLoadingTest {
    @Test public void firstReadReportsRealWorkAndReopeningUsesExactPrivateText() throws Exception {
        File directory=fixture();
        try {
            DavidsonEndocrinology.Catalog catalog=catalog(110);
            List<String> stages=new ArrayList<>();
            List<Integer> done=new ArrayList<>();
            DavidsonEndocrinology.ReadProgress progress=(stage,completed,total)->{
                stages.add(stage);
                if(total>0){assertTrue(completed>=0&&completed<=total);done.add(completed);}
            };
            String cold=read(catalog,directory,progress);
            assertTrue(stages.stream().anyMatch(s->s.startsWith("Preparing text")));
            assertTrue(done.contains(0));assertEquals(Integer.valueOf(2),done.get(done.size()-1));
            assertEquals("Text ready offline",stages.get(stages.size()-1));
            stages.clear();
            assertEquals(cold,read(catalog,directory,progress));
            assertTrue(stages.contains("Opening saved text"));
            assertFalse(stages.stream().anyMatch(s->s.startsWith("Preparing text")));
            assertTrue(cold.contains("Synthetic condition text"));
            assertFalse(cold.contains("Adjacent condition"));
        } finally { DavidsonOfflineStateTest.deleteFixture(directory); }
    }

    @Test public void sourceReplacementAndMetadataChangesCannotReuseOldText() throws Exception {
        File directory=fixture();
        try {
            DavidsonEndocrinology.Catalog catalog=catalog(110);
            read(catalog,directory,(s,d,t)->{});
            File pdf=new File(directory,"original.pdf");long modified=pdf.lastModified();
            writePdf(directory,"Updated synthetic condition");
            assertTrue(pdf.setLastModified(modified+2000));
            assertTrue(read(catalog,directory,(s,d,t)->{}).contains("Updated synthetic condition"));
            List<String> stages=new ArrayList<>();
            String widened=read(catalog(400),directory,(s,d,t)->stages.add(s));
            assertTrue(stages.stream().anyMatch(s->s.startsWith("Preparing text")));
            assertTrue(widened.contains("Adjacent condition"));
        } finally { DavidsonOfflineStateTest.deleteFixture(directory); }
    }

    @Test public void damagedCacheIsRebuiltAndMissingSourceNeverReadsCache() throws Exception {
        File directory=fixture();
        try {
            DavidsonEndocrinology.Catalog catalog=catalog(110);
            String expected=read(catalog,directory,(s,d,t)->{});
            File[] files=new File(directory,"endocrine-text-v1").listFiles();
            assertNotNull(files);assertEquals(1,files.length);
            Files.write(files[0].toPath(),"{\"key\":\"broken\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            List<String> stages=new ArrayList<>();
            assertEquals(expected,read(catalog,directory,(s,d,t)->stages.add(s)));
            assertTrue(stages.stream().anyMatch(s->s.startsWith("Preparing text")));
            assertTrue(new File(directory,"original.pdf").delete());
            try { read(catalog,directory,(s,d,t)->{});fail("No stand-alone cached book"); }
            catch(java.io.IOException expectedFailure) { }
        } finally { DavidsonOfflineStateTest.deleteFixture(directory); }
    }

    @Test public void cancellationStopsBeforeExtractionAndDoesNotPoisonTheNextRead() throws Exception {
        File directory=fixture();
        try {
            DavidsonEndocrinology.Catalog catalog=catalog(110);
            try {
                read(catalog,directory,(stage,done,total)->{
                    if(stage.startsWith("Preparing text"))Thread.currentThread().interrupt();
                });
                fail("Cancelled work must not finish or populate cache");
            } catch(InterruptedIOException expected) { }
            finally { Thread.interrupted(); }
            assertFalse(new File(directory,"endocrine-text-v1").exists());
            assertTrue(read(catalog,directory,(s,d,t)->{}).contains("Synthetic condition text"));
        } finally { Thread.interrupted();DavidsonOfflineStateTest.deleteFixture(directory); }
    }

    @Test public void readableTextArrivesBeforeIllustrationsAndSurvivesTheirCancellation() throws Exception {
        File directory=fixture();
        try {
            JSONObject source=metadata(110);
            source.getJSONArray("topics").getJSONObject(0).getJSONArray("sections").getJSONObject(0)
                    .getJSONArray("regions").put(new JSONArray("[652,40,350,290,400,1]"));
            DavidsonEndocrinology.Catalog catalog=DavidsonEndocrinology.parse(source);
            List<DavidsonEndocrinology.Block> preview=new ArrayList<>();
            List<String> stages=new ArrayList<>();
            try {
                read(catalog,directory,new DavidsonEndocrinology.ReadProgress(){
                    @Override public void update(String stage,int done,int total){stages.add(stage);}
                    @Override public void textReady(List<DavidsonEndocrinology.Block> text){
                        preview.addAll(text);Thread.currentThread().interrupt();
                    }
                });
                fail("Cancellation must stop before the image engine opens");
            } catch(InterruptedIOException expected) { }
            finally { Thread.interrupted(); }
            assertEquals(1,preview.size());assertNull(preview.get(0).image);
            assertTrue(preview.get(0).text.contains("Synthetic condition text"));
            assertFalse(preview.get(0).text.contains("Adjacent condition"));
            assertFalse(stages.stream().anyMatch(stage->stage.startsWith("Preparing illustration")));
            assertFalse(stages.contains("Text ready offline"));
        } finally { Thread.interrupted();DavidsonOfflineStateTest.deleteFixture(directory); }
    }

    @Test public void repeatedOverviewIdsOnTheSamePageNeverShareAConditionsText() throws Exception {
        File directory=fixture();
        try {
            JSONObject source=metadata(110);
            JSONObject second=new JSONObject(source.getJSONArray("topics").getJSONObject(0).toString());
            second.put("id","condition-two").put("title","Second condition");
            second.getJSONArray("sections").getJSONObject(0).put("regions",new JSONArray("[[652,40,360,290,400,0]]"));
            source.getJSONArray("topics").put(second);
            source.getJSONArray("groups").getJSONObject(0).getJSONArray("topics").put("condition-two");
            DavidsonEndocrinology.Catalog catalog=DavidsonEndocrinology.parse(source);
            String first=read(catalog,directory,(s,d,t)->{});
            DavidsonEndocrinology.Answer answer=catalog.read(directory,catalog.topic("condition-two").sections.get(0));
            try {
                assertTrue(answer.blocks.get(0).text.contains("Adjacent condition"));
                assertFalse(answer.blocks.get(0).text.contains("Synthetic condition text"));
            } finally { answer.discard(); }
            List<String> stages=new ArrayList<>();
            assertEquals(first,read(catalog,directory,(s,d,t)->stages.add(s)));
            assertTrue(stages.contains("Opening saved text"));
            assertEquals(2,new File(directory,"endocrine-text-v1").listFiles().length);
        } finally { DavidsonOfflineStateTest.deleteFixture(directory); }
    }

    @Test public void cachedReadsStillValidatePrintedPageMapping() throws Exception {
        File directory=fixture();
        try {
            DavidsonEndocrinology.Catalog catalog=catalog(110);
            read(catalog,directory,(s,d,t)->{});
            try(SQLiteDatabase db=SQLiteDatabase.openDatabase(new File(directory,"study.db").getPath(),null,SQLiteDatabase.OPEN_READWRITE)){
                db.execSQL("UPDATE pages SET chapter=21");
            }
            try { read(catalog,directory,(s,d,t)->{});fail("Wrong chapter must reject cached text"); }
            catch(IllegalStateException expected) { }
        } finally { DavidsonOfflineStateTest.deleteFixture(directory); }
    }

    @Test public void discardingBookRemovesReaderCacheAndAtomicWriteFiles() throws Exception {
        File directory=fixture();
        try {
            read(catalog(110),directory,(s,d,t)->{});
            File cache=new File(directory,"endocrine-text-v1");
            File[] entries=cache.listFiles();assertNotNull(entries);assertEquals(1,entries.length);
            byte[] saved=Files.readAllBytes(entries[0].toPath());
            Files.write(new File(cache,entries[0].getName()+".bak").toPath(),saved);
            Files.write(new File(cache,entries[0].getName()+".new").toPath(),saved);
            // Exercise every known SQLite sidecar, regardless of the platform's journal mode.
            for(String suffix:new String[]{"-journal","-wal","-shm"})
                Files.write(new File(directory,"study.db"+suffix).toPath(),new byte[]{1});
            CmdtBook.discard(directory);
            assertFalse("Discarding a downloaded book must also remove its extracted text",cache.exists());
            assertFalse("The book directory can be reused after removal or repair; remaining: "
                    +java.util.Arrays.toString(directory.list()),directory.exists());
            assertTrue(directory.mkdirs());
        } finally { DavidsonOfflineStateTest.deleteFixture(directory); }
    }

    @Test public void cacheCleanupKeepsBookFilesAndUnrelatedFilesAndDirectories() throws Exception {
        File directory=fixture();
        try {
            read(catalog(110),directory,(s,d,t)->{});
            File cache=new File(directory,"endocrine-text-v1");
            File generated=cache.listFiles()[0];
            File sibling=new File(directory,"notes.txt"),unknown=new File(cache,"notes.txt");
            File nested=new File(cache,DavidsonTextCache.digest("unknown-directory")+".json");
            assertTrue(nested.mkdir());
            File nestedNote=new File(nested,"note.txt");
            for(File item:new File[]{sibling,unknown,nestedNote})Files.write(item.toPath(),new byte[]{42});
            DavidsonTextCache.discard(directory);
            assertFalse(generated.exists());
            assertTrue(new File(directory,"original.pdf").isFile());
            assertTrue(new File(directory,"study.db").isFile());
            for(File item:new File[]{sibling,unknown,nestedNote})assertArrayEquals(new byte[]{42},Files.readAllBytes(item.toPath()));
            CmdtBook.discard(directory);
            assertFalse(new File(directory,"original.pdf").exists());assertFalse(new File(directory,"study.db").exists());
            assertTrue(directory.isDirectory());assertTrue(nested.isDirectory());
            for(File item:new File[]{sibling,unknown,nestedNote})assertArrayEquals(new byte[]{42},Files.readAllBytes(item.toPath()));
        } finally { DavidsonOfflineStateTest.deleteFixture(directory); }
    }

    @Test public void cacheCleanupUnlinksSubstitutedCacheFolderWithoutFollowingIt() throws Exception {
        File directory=fixture(),outside=Files.createTempDirectory("davidson-cache-outside").toFile();
        File cache=new File(directory,"endocrine-text-v1");
        try {
            read(catalog(110),directory,(s,d,t)->{});
            String generatedName=cache.listFiles()[0].getName();
            DavidsonTextCache.discard(directory);
            assertFalse(cache.exists());
            File external=new File(outside,generatedName);Files.write(external.toPath(),new byte[]{11,22});
            Files.createSymbolicLink(cache.toPath(),outside.toPath());
            CmdtBook.discard(directory);
            assertFalse(Files.isSymbolicLink(cache.toPath()));
            assertFalse("Remaining after linked cache removal: "+java.util.Arrays.toString(directory.list()),directory.exists());
            assertArrayEquals(new byte[]{11,22},Files.readAllBytes(external.toPath()));
        } finally {
            if(Files.isSymbolicLink(cache.toPath()))Files.delete(cache.toPath());
            DavidsonOfflineStateTest.deleteFixture(directory);DavidsonOfflineStateTest.deleteFixture(outside);
        }
    }

    private static String read(DavidsonEndocrinology.Catalog catalog,File directory,DavidsonEndocrinology.ReadProgress progress) throws Exception {
        DavidsonEndocrinology.Answer answer=catalog.read(directory,catalog.topic("condition").sections.get(0),progress);
        try { StringBuilder text=new StringBuilder();for(DavidsonEndocrinology.Block b:answer.blocks)text.append(b.text);return text.toString(); }
        finally { answer.discard(); }
    }
    private static DavidsonEndocrinology.Catalog catalog(int bottom) throws Exception {
        return DavidsonEndocrinology.parse(metadata(bottom));
    }
    private static JSONObject metadata(int bottom) throws Exception {
        JSONObject section=new JSONObject().put("id","overview").put("title","Overview")
                .put("regions",new JSONArray("[[652,40,60,290,"+bottom+",0]]"));
        JSONObject topic=new JSONObject().put("id","condition").put("group","thyroid").put("title","Condition")
                .put("first",652).put("last",652).put("sections",new JSONArray().put(section));
        JSONObject group=new JSONObject().put("id","thyroid").put("title","Thyroid").put("first",652).put("last",652)
                .put("topics",new JSONArray().put("condition"));
        return new JSONObject().put("version",1).put("chapter",20)
                .put("groups",new JSONArray().put(group)).put("topics",new JSONArray().put(topic));
    }
    private static File fixture() throws Exception {
        PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication());
        File directory=Files.createTempDirectory("davidson-loading").toFile();
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(new File(directory,"study.db"),null)){
            db.execSQL("CREATE TABLE pages(id INTEGER,chapter INTEGER,label TEXT)");db.execSQL("INSERT INTO pages VALUES(1,20,'652')");
        }
        writePdf(directory,"Synthetic condition text");return directory;
    }
    private static void writePdf(File directory,String label) throws Exception {
        try(PDDocument document=new PDDocument()){
            PDPage page=new PDPage(new PDRectangle(612,782));document.addPage(page);
            try(PDPageContentStream out=new PDPageContentStream(document,page)){
                out.beginText();out.setFont(PDType1Font.HELVETICA,10);out.newLineAtOffset(50,700);out.showText(label);out.endText();
                out.beginText();out.setFont(PDType1Font.HELVETICA,10);out.newLineAtOffset(50,400);out.showText("Adjacent condition");out.endText();
            }
            document.save(new File(directory,"original.pdf"));
        }
    }
}
