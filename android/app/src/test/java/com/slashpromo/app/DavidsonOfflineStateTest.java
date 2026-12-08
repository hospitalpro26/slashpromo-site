package com.slashpromo.app;

import android.database.sqlite.SQLiteDatabase;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28,shadows={DavidsonOfflineStateTest.RealFileRename.class})
public class DavidsonOfflineStateTest {
    private File directory;
    private final ArrayList<File> temporaryStages=new ArrayList<>();

    /** Robolectric 4.14 has no Os.rename implementation; exercise swaps against real fixture files. */
    @Implements(Os.class)
    public static class RealFileRename {
        @Implementation protected static void rename(String oldPath,String newPath)throws ErrnoException{
            try{
                Files.move(new File(oldPath).toPath(),new File(newPath).toPath(),StandardCopyOption.ATOMIC_MOVE);
            }catch(IOException failure){
                int error=failure instanceof NoSuchFileException?OsConstants.ENOENT:OsConstants.EIO;
                throw new ErrnoException("rename",error,failure);
            }
        }
    }

    @Before public void createDirectory() throws Exception {
        directory=Files.createTempDirectory("davidson-readiness").toFile();
    }

    @After public void removeFixture(){
        deleteFixture(directory);
        for(File stage:temporaryStages)deleteFixture(stage);
    }

    private void pdf() throws Exception {
        pdf(directory);
    }
    private static void pdf(File directory) throws Exception {
        // The readiness check only inspects file framing; installation checks the full edition hash.
        Files.write(new File(directory,"original.pdf").toPath(),
                "%PDF-1.7\nSynthetic local readiness fixture\n%%EOF\n".getBytes(StandardCharsets.US_ASCII));
    }

    private void index() {
        index(directory);
    }
    private static void index(File directory) {
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(new File(directory,"study.db"),null)){
            db.execSQL("CREATE TABLE systems(id INTEGER PRIMARY KEY,title TEXT)");
            db.execSQL("CREATE TABLE chapters(id INTEGER PRIMARY KEY,system INTEGER,title TEXT,first INTEGER,last INTEGER)");
            db.execSQL("CREATE TABLE topics(id INTEGER PRIMARY KEY,chapter INTEGER,title TEXT,context TEXT,page INTEGER,col INTEGER,y REAL)");
            db.execSQL("CREATE TABLE pages(id INTEGER PRIMARY KEY,chapter INTEGER,label TEXT)");
            db.execSQL("CREATE VIRTUAL TABLE topic_search USING fts4(title)");
            db.execSQL("CREATE VIRTUAL TABLE page_search USING fts4(body)");
            db.execSQL("INSERT INTO systems VALUES(10,'Synthetic system')");
            db.execSQL("INSERT INTO chapters VALUES(23,10,'Synthetic chapter',1,1428)");
            db.execSQL("INSERT INTO topics VALUES(1,23,'Synthetic topic','',905,0,0)");
            db.execSQL("INSERT INTO topic_search(docid,title) VALUES(1,'Synthetic topic')");
            db.execSQL("INSERT INTO page_search(docid,body) VALUES(905,'Synthetic source text')");
            db.beginTransaction();
            try{
                for(int page=1;page<=DavidsonBook.PAGES;page++){
                    String label=page>=905&&page<=909?String.valueOf(page-55):"page-"+page;
                    db.execSQL("INSERT INTO pages VALUES(?,?,?)",new Object[]{page,23,label});
                }
                db.setTransactionSuccessful();
            }finally{db.endTransaction();}
        }
    }

    static void writeFixture(File directory) throws Exception {
        if(!directory.isDirectory()&&!directory.mkdirs())throw new java.io.IOException("Cannot create fixture");
        pdf(directory);index(directory);
    }
    static void deleteFixture(File directory){
        if(directory==null)return;
        File[] files=directory.listFiles();
        if(files!=null)for(File file:files)deleteFixture(file);
        directory.delete();
    }
    private File stage()throws Exception{
        File stage=Files.createTempDirectory("davidson-repair-stage").toFile();
        temporaryStages.add(stage);writeFixture(stage);return stage;
    }

    @Test public void directoryAloneDoesNotMeanDownloaded() throws Exception {
        assertFalse(DavidsonOfflineState.isInstalled(directory));
        assertFalse(new File(directory,"study.db").exists());
        pdf();
        assertFalse(DavidsonOfflineState.isInstalled(directory));
        assertFalse(new File(directory,"study.db").exists());
        index();
        assertTrue(DavidsonOfflineState.isInstalled(directory));
        assertEquals(new File(directory,"original.pdf").length()+new File(directory,"study.db").length(),
                DavidsonOfflineState.downloadedBytes(directory));
    }

    @Test public void truncatedOriginalDoesNotClaimOfflineReady() throws Exception {
        index();pdf();
        assertTrue(DavidsonOfflineState.isInstalled(directory));
        Files.write(new File(directory,"original.pdf").toPath(),
                "%PDF-1.7\nInterrupted transfer without EOF".getBytes(StandardCharsets.US_ASCII));
        assertFalse(DavidsonOfflineState.isInstalled(directory));
        pdf();
        assertTrue(DavidsonOfflineState.isInstalled(directory));
        assertTrue(new File(directory,"original.pdf").delete());
        assertFalse(DavidsonOfflineState.isInstalled(directory));
    }

    @Test public void missingSearchIndexAndTopicPagesNeedRepair() throws Exception {
        index();pdf();
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(new File(directory,"study.db"),null)){
            db.execSQL("UPDATE pages SET label='missing' WHERE id=907");
        }
        assertFalse(DavidsonOfflineState.isInstalled(directory));
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(new File(directory,"study.db"),null)){
            db.execSQL("UPDATE pages SET label='852' WHERE id=907");
        }
        assertTrue(DavidsonOfflineState.isInstalled(directory));
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(new File(directory,"study.db"),null)){
            db.execSQL("DROP TABLE page_search");
        }
        assertFalse(DavidsonOfflineState.isInstalled(directory));
    }

    @Test public void partialOrUnreadableDatabaseNeedsRepair() throws Exception {
        index();pdf();
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(new File(directory,"study.db"),null)){
            db.execSQL("DELETE FROM pages WHERE id=100");
        }
        assertFalse(DavidsonOfflineState.isInstalled(directory));
        Files.write(new File(directory,"study.db").toPath(),new byte[512]);
        assertFalse(DavidsonOfflineState.isInstalled(directory));
    }

    @Test public void repairReplacesIncompleteDestinationWithVerifiedStagedFiles() throws Exception {
        Files.write(new File(directory,"original.pdf").toPath(),new byte[]{1,2,3});
        assertFalse(DavidsonOfflineState.isInstalled(directory));
        File replacement=stage();
        DavidsonBook.install(replacement,directory);
        assertTrue(DavidsonOfflineState.isInstalled(directory));
        assertFalse(replacement.exists());
    }

    @Test public void failedStageRenameRestoresOriginalIncompleteFiles() throws Exception {
        byte[] original={4,5,6,7};
        Files.write(new File(directory,"original.pdf").toPath(),original);
        File missing=new File(directory.getParentFile(),"missing-stage-"+java.util.UUID.randomUUID());
        try{DavidsonBook.install(missing,directory);fail("Missing staged files must fail installation");}
        catch(Exception expected){ }
        assertTrue(directory.isDirectory());
        assertArrayEquals(original,Files.readAllBytes(new File(directory,"original.pdf").toPath()));
        assertFalse(DavidsonOfflineState.isInstalled(directory));
    }

    @Test public void intactDownloadIsReusedInsteadOfReplaced() throws Exception {
        writeFixture(directory);
        byte[] original=Files.readAllBytes(new File(directory,"original.pdf").toPath());
        File replacement=stage();
        Files.write(new File(replacement,"original.pdf").toPath(),
                "%PDF-1.7\nDifferent staged readiness fixture\n%%EOF\n".getBytes(StandardCharsets.US_ASCII));
        DavidsonBook.install(replacement,directory);
        assertArrayEquals(original,Files.readAllBytes(new File(directory,"original.pdf").toPath()));
        assertTrue(DavidsonOfflineState.isInstalled(directory));
        assertFalse(replacement.exists());
    }
}
