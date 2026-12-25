package com.slashpromo.app;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28)
public class DavidsonEvidenceTest {
    private File directory;

    @Before public void create() throws Exception {
        directory = Files.createTempDirectory("davidson-ask").toFile();
        DavidsonOfflineStateTest.writeFixture(directory);
        try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(new File(directory,"study.db"),null)) {
            db.beginTransaction();
            try {
                for (int page=1; page<=125; page++)
                    db.execSQL("INSERT INTO page_search(docid,body) VALUES(?,?)",
                            new Object[]{page,"These symptoms refer to an unrelated topic."});
                db.execSQL("INSERT INTO page_search(docid,body) VALUES(1301,'Tuberculosis symptoms include the following fictional examples. A second sentence.')");
                db.execSQL("INSERT INTO page_search(docid,body) VALUES(1360,'An unrelated heading. Anaemia is discussed in this demonstration.')");
                db.execSQL("INSERT INTO page_search(docid,body) VALUES(5000,'Tuberculosis symptoms should never be read from an invalid page.')");
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        }
    }

    @After public void remove() { DavidsonOfflineStateTest.deleteFixture(directory); }

    @Test public void retrievesSpecificLatePageAndPreservesItsExactSource() {
        List<Integer> progress = new ArrayList<>();
        try (SQLiteDatabase db = CmdtBook.open(directory)) {
            List<StudyEvidence.Answer> result = DavidsonEvidence.search(db,
                    "What are the symptoms of TB?",()->true,progress::add);
            assertEquals(1,result.size());
            assertEquals("davidson-24",result.get(0).source.bookId);
            assertEquals(1301,result.get(0).source.page);
            assertEquals("Tuberculosis symptoms include the following fictional examples.",result.get(0).quote);
            assertFalse(progress.isEmpty());
            for (int i=1;i<progress.size();i++) assertTrue(progress.get(i)>=progress.get(i-1));
            assertEquals(1360,DavidsonEvidence.search(db,"Anemia",()->true,p->{}).get(0).source.page);
        }
    }

    @Test public void missingEvidenceAndFtsOperatorsCannotSubstituteAnotherTopic() {
        try (SQLiteDatabase db = CmdtBook.open(directory)) {
            assertTrue(DavidsonEvidence.search(db,"What is the treatment of TB?",()->true,p->{}).isEmpty());
            assertTrue(DavidsonEvidence.search(db,"UnknownTerm\" OR tb*",()->true,p->{}).isEmpty());
            assertTrue(DavidsonEvidence.search(db,"Treatment?",()->true,p->{}).isEmpty());
        }
    }

    @Test public void adjacentHeadingNeedsMatchingQuestionAndCompleteIntroduction() {
        String quote = "Chronic obstructive pulmonary disease\nClinical features\nThis example is a complete introductory sentence.";
        try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(new File(directory,"study.db"),null)) {
            db.execSQL("INSERT INTO page_search(docid,body) VALUES(?,?)",
                    new Object[]{517,quote+"\nAcute kidney injury\nManagement\nA different example follows."});
            db.execSQL("INSERT INTO page_search(docid,body) VALUES(?,?)",
                    new Object[]{518,"COPD\nManagement\nUnfinished fragment"});
            List<StudyEvidence.Answer> results = DavidsonEvidence.search(db,"What are the symptoms of COPD?",()->true,p->{});
            assertEquals(1,results.size());
            assertEquals(517,results.get(0).source.page);
            assertEquals(quote,results.get(0).quote);
            assertTrue(DavidsonEvidence.search(db,"How is COPD managed?",()->true,p->{}).isEmpty());
        }
    }

    @Test public void revocationBeforeDisplayDiscardsResults() {
        try (SQLiteDatabase db = CmdtBook.open(directory)) {
            AtomicBoolean live = new AtomicBoolean(true);
            assertThrows(CancellationException.class, () ->
                DavidsonEvidence.search(db,"TB",live::get,percent->{if (percent>=80) live.set(false);}));
        }
    }

    @Test public void missingGrantAndInvalidPageCannotOpenOrSearch() {
        Context app = RuntimeEnvironment.getApplication();
        assertFalse(DavidsonEvidence.available(app,""));
        assertNull(DavidsonEvidence.open(app,"",1301));
        assertNull(DavidsonEvidence.open(app,"session",0));
        assertNull(DavidsonEvidence.open(app,"session",DavidsonBook.PAGES+1));
        assertThrows(SecurityException.class, () ->
            DavidsonEvidence.answer(app,"","Anemia",()->true,p->{}));
    }
}
