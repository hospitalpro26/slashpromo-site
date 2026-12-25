package com.slashpromo.app;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class StudyComparisonTest {
    private List<StudyEvidence.Answer> excerpt(String id,String sentence){
        List<StudyEvidence.Answer> hits=StudyEvidence.answer("sample",Collections.singletonList(
                new StudyEvidence.Page(id,"Synthetic edition",18,"",sentence)));
        assertEquals(1,hits.size());
        return hits;
    }
    private List<StudyEvidence.Answer> davidson(String sentence){return excerpt("davidson-24",sentence);}
    private List<StudyEvidence.Answer> oxford(String sentence){return excerpt("oxford-clinical",sentence);}

    @Test public void sharedAndDistinctTermsStayWithTheirOriginalBooks(){
        String result=StudyComparison.overview("sample",
                davidson("This sample includes pattern recognition and structured observation."),
                oxford("This sample includes pattern recognition and practical exercises."));
        assertTrue(result.contains("Both excerpts mention “pattern recognition”"));
        assertTrue(result.contains("Davidson wording · “structured observation”"));
        assertTrue(result.contains("Oxford wording · “practical exercises”"));
        assertFalse(result.contains("sample"));
    }

    @Test public void onlyTheFullPassagesAreUsedForQuantitiesAndNegation(){
        for(String text:Arrays.asList("The sample excludes the amber label.","The sample contains no amber label.",
                "The sample isn't amber.","The sample contains 5 mg.","The sample specifies a dose.")){
            String result=StudyComparison.overview("sample",davidson(text),oxford("This sample includes an amber label."));
            assertTrue(result.contains("full passages"));
            assertFalse(result.contains("amber"));
            assertFalse(result.contains("5 mg"));
        }
    }

    @Test public void neverCompareMixedOrUnexpectedSources(){
        List<StudyEvidence.Answer> good=oxford("The sample includes bookbinding.");
        List<StudyEvidence.Answer> mixed=new ArrayList<>(davidson("The sample includes publishing."));
        mixed.addAll(excerpt("another-book","The sample includes restricted material."));
        for(List<StudyEvidence.Answer> first:Arrays.asList(mixed,good)){
            String result=StudyComparison.overview("sample",first,good);
            assertTrue(result.startsWith("Comparison unavailable"));
            assertFalse(result.contains("publishing"));
            assertFalse(result.contains("restricted"));
            assertFalse(result.contains("bookbinding"));
        }
    }

    @Test public void incompleteMatchesNeverImplyTheOtherBookOmitsTheTopic(){
        List<StudyEvidence.Answer> none=Collections.emptyList();
        assertTrue(StudyComparison.overview("sample",none,none).startsWith("No clear match"));
        assertTrue(StudyComparison.overview("sample",none,oxford("The sample includes an index.")).startsWith("Only Oxford"));
        assertTrue(StudyComparison.overview("sample",davidson("The sample includes an index."),none).startsWith("Only Davidson"));
    }
}
