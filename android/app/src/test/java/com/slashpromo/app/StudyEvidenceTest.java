package com.slashpromo.app;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class StudyEvidenceTest {
    private StudyEvidence.Page page(int number,String heading,String body) {
        return new StudyEvidence.Page("fixture","Practice reader",number,heading,body);
    }

    @Test public void supportingSentenceIsVerbatimAndBoundToItsPage() {
        String quote="Tuberculosis symptoms include the following practice examples.";
        StudyEvidence.Page source=page(73,"Respiratory","A separate topic. "+quote+" Another topic.");
        List<StudyEvidence.Answer> found=StudyEvidence.answer("What are the symptoms of TB?",
                Arrays.asList(page(44,"TB","Unrelated text about examinations."),source));
        assertEquals(1,found.size());
        assertSame(source,found.get(0).source);
        assertEquals(quote,found.get(0).quote);
    }
    @Test public void weightedHeadingsAndAbbreviationsRequireSpecificTerms() {
        String quote="Management: See the treatment section for this exercise.";
        StudyEvidence.Page source=page(12,"Chronic obstructive pulmonary disease",quote);
        List<StudyEvidence.Answer> found=StudyEvidence.answer("How is COPD treated?",Arrays.asList(
            page(1,"Other reference","COPD is the focus of today's example."),
            page(2,"Other reference","Management and treatments for a separate topic."),source));
        assertEquals(1,found.size());assertSame(source,found.get(0).source);
        assertTrue(StudyEvidence.terms("Management of COPD?").contains("obstructive"));
        assertTrue(StudyEvidence.terms("anaemia").containsAll(Arrays.asList("anaemia","anemia")));
        assertTrue(StudyEvidence.terms("chronic kidney disease").contains("ckd"));
        assertTrue(StudyEvidence.terms("What is the treatment?").isEmpty());
    }
    @Test public void unmatchedOrUnsupportedQuestionsCannotReturnGenericSentences() {
        List<StudyEvidence.Page> pages=Arrays.asList(null,page(0,"TB","TB treatment: sample text."),
            page(1,"TB","What is the treatment of TB?"),
            page(2,"TB","The introduction discusses a synthetic topic."),
            page(3,"Other","TBX treatment is discussed elsewhere."));
        for(String query:new String[]{"", "Treatment of TB?", "Symptoms of TB?", "TB dose in pregnancy?",
                    "How to treat unknownterm?", "What is the management of 123?"})
            assertTrue(StudyEvidence.answer(query,pages).isEmpty());
    }
    @Test public void negationCannotBeStrippedOrInvented() {
        String quote="The example finding does not establish a diagnosis of TB.";
        List<StudyEvidence.Answer> hits=StudyEvidence.answer("What does not establish a diagnosis of TB?",
            Arrays.asList(page(5,"Study","The example finding does establish a diagnosis of TB."),page(6,"Study",quote)));
        assertEquals(1,hits.size());assertEquals(quote,hits.get(0).quote);
    }
    @Test public void extractsAreBoundedDistinctAndPreserveDecimals() {
        List<StudyEvidence.Page> pages=new ArrayList<>();
        String first="Anaemia example 0.5 appears in this exercise.";
        pages.add(page(1,"Lesson",first));pages.add(page(2,"Lesson",first));
        for(int i=3;i<=9;i++)pages.add(page(i,"Lesson","Anaemia example "+i+" appears in this exercise."));
        List<StudyEvidence.Answer> hits=StudyEvidence.answer("Anemia",pages);
        assertEquals(4,hits.size());
        Set<String> unique=new HashSet<>();
        for(StudyEvidence.Answer a:hits){
            assertTrue(a.source.text.contains(a.quote));
            assertTrue(unique.add(a.quote));
        }
        assertEquals(first,StudyEvidence.answer("Anemia",pages.subList(0,2)).get(0).quote);
    }
    @Test public void requiresLineOfTherapyAndAcceptsDefinitionUnderNamedHeading() {
        StudyEvidence.Page source=page(19,"Anaemia","Definition: The example definition in this chapter. Second-line treatment for anaemia is discussed here.");
        List<StudyEvidence.Page> pages=Collections.singletonList(source);
        assertTrue(StudyEvidence.answer("first-line treatment of anemia",pages).isEmpty());
        assertEquals("Definition: The example definition in this chapter.",
            StudyEvidence.answer("Define anemia",Collections.singletonList(
                page(20,"Anaemia","Definition: The example definition in this chapter."))).get(0).quote);
    }

    @Test public void directSectionOutranksIncidentalMentionsAndKeepsAbbreviations(){
        String body="A. Example and B. Example are included in the practice list.";
        StudyEvidence.Page source=new StudyEvidence.Page("fixture","Practice reader",73,"Tuberculosis",body,"Risk factors",true);
        StudyEvidence.Page other=new StudyEvidence.Page("fixture","Practice reader",71,"Tuberculosis",
                "Other risks appear in an unrelated exercise.","Other examples",true);
        List<StudyEvidence.Answer> results=StudyEvidence.answer("Which risk factors are associated with TB?",Arrays.asList(other,source));
        assertEquals(1,results.size());assertSame(source,results.get(0).source);
        assertEquals(body,results.get(0).quote);
    }
}
