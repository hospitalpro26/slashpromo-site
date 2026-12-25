package com.slashpromo.app;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class AskBooksTest {
    private ExamPolicy grant(String blocked) throws Exception {
        return new ExamPolicy(new JSONObject("{\"revision\":4,\"blocked\":"+blocked+"}"));
    }
    private List<StudyEvidence.Answer> passages(AskBooks source) {
        return StudyEvidence.answer("exercise",Collections.singletonList(
                new StudyEvidence.Page(source.scope,"Synthetic reader",43,"",
                    source==AskBooks.OXFORD?"This exercise discusses patterns and diagrams.":"This exercise covers historical figures and timelines.")));
    }
    @Test public void eachModeChecksEveryRequiredGrant() throws Exception {
        for(AskBooks book:AskBooks.values()){
            assertFalse(book.permitted(null));
            assertTrue(book.permitted(grant("[]")));
            assertFalse(book.permitted(grant("[\"davidson-24\",\"oxford-clinical\"]")));
        }
        ExamPolicy d=grant("[\"oxford-clinical\"]"),o=grant("[\"davidson-24\"]");
        assertTrue(AskBooks.DAVIDSON.permitted(d));
        assertTrue(AskBooks.OXFORD.permitted(o));
        assertFalse(AskBooks.OXFORD.permitted(d));
        assertFalse(AskBooks.DAVIDSON.permitted(o));
        assertFalse(AskBooks.BOTH.permitted(d));
        assertFalse(AskBooks.BOTH.permitted(o));
    }
    @Test public void individualQuestionsNeverReadTheOtherEdition() throws Exception {
        List<AskBooks> opened=new ArrayList<>();
        AskBooks.Results result=AskBooks.OXFORD.collect(()->true,book->{opened.add(book);return passages(book);});
        assertEquals(Collections.singletonList(AskBooks.OXFORD),opened);
        assertTrue(result.davidson.isEmpty());
        assertEquals("oxford-clinical",result.oxford.get(0).source.bookId);
        assertFalse(result.empty());
        assertThrows(SecurityException.class,()->AskBooks.OXFORD.collect(()->true,book->passages(AskBooks.DAVIDSON)));
    }
    @Test public void compareStopsWhenEitherPermissionIsLost() {
        List<AskBooks> opened=new ArrayList<>();
        AtomicBoolean allowed=new AtomicBoolean(true);
        assertThrows(SecurityException.class,()->AskBooks.BOTH.collect(allowed::get,book->{
            opened.add(book);allowed.set(false);return passages(book);
        }));
        assertEquals(Collections.singletonList(AskBooks.DAVIDSON),opened);
        allowed.set(true);
        assertThrows(SecurityException.class,()->AskBooks.BOTH.collect(allowed::get,book->{
            if(book==AskBooks.OXFORD)allowed.set(false);
            return passages(book);
        }));
    }
    @Test public void incompleteResultsAreNotTreatedAsAgreement()throws Exception{
        AskBooks.Results result=AskBooks.BOTH.collect(()->true,
                book->book==AskBooks.OXFORD?Collections.emptyList():passages(book));
        assertEquals(1,result.davidson.size());
        assertTrue(result.oxford.isEmpty());
        assertFalse(result.empty());
        assertTrue(AskBooks.BOTH.collect(()->true,book->Collections.emptyList()).empty());
    }
    @Test public void localModelReceivesOnlyOneValidatedSource(){
        List<StudyEvidence.Answer> o=passages(AskBooks.OXFORD),d=passages(AskBooks.DAVIDSON);
        String prompt=DavidsonStudy.prompt(AskBooks.OXFORD,"exercise",o);
        assertTrue(prompt.contains("diagrams"));assertFalse(prompt.contains("timelines"));
        assertTrue(DavidsonStudy.prompt(AskBooks.OXFORD,"exercise",d).isEmpty());
        assertTrue(DavidsonStudy.prompt(AskBooks.BOTH,"exercise",o).isEmpty());
        List<StudyEvidence.Answer> mixed=new ArrayList<>(o);mixed.addAll(d);
        assertFalse(DavidsonStudy.canSummarize(AskBooks.OXFORD,"exercise",mixed));
        assertFalse(DavidsonStudy.canSummarize(AskBooks.OXFORD,"what dose?",o));
        assertFalse(DavidsonStudy.canSummarize(AskBooks.OXFORD,"exercise 5",o));
        assertTrue(DavidsonStudy.checked(AskBooks.OXFORD,d.get(0).quote,"exercise",o).isEmpty());
        assertEquals(o.get(0).quote,DavidsonStudy.checked(AskBooks.OXFORD,o.get(0).quote,"exercise",o));
    }
    @Test public void comparisonPhrasingAndFollowupsKeepMedicalQualifiers(){
        String q=AskBooks.BOTH.question("Compare the management of acute pancreatitis according to Davidson and Oxford.","");
        assertEquals("acute pancreatitis",StudyEvidence.subject(q));
        assertTrue(StudyEvidence.terms(q).contains("treatment"));
        assertEquals("ckd",StudyEvidence.subject(AskBooks.OXFORD.question("How is it treated?","ckd")));
        assertEquals("copd",StudyEvidence.subject(AskBooks.BOTH.question("What are the symptoms of COPD?","ckd")));
        assertTrue(AskBooks.BOTH.question("Compare treatment of stage 3 CKD in both books","").contains("stage 3 CKD"));
        assertTrue(AskBooks.BOTH.question("Compare what is not recommended","").contains("not"));
    }
}
