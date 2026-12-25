package com.slashpromo.app;

import java.io.File;
import java.net.URL;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.CancellationException;
import org.junit.Test;
import static org.junit.Assert.*;

public class DavidsonStudyTest {
    private final String sentence="The example chapter includes illustrations and diagrams for study.";
    private List<StudyEvidence.Answer> sample(String id,String text){
        return StudyEvidence.answer("example",Collections.singletonList(
            new StudyEvidence.Page(id,"Synthetic textbook",83,"",text)));
    }
    @Test public void inferenceRequiresMatchingSourceAndTopic() {
        assertEquals("",DavidsonStudy.prompt("example",Collections.emptyList()));
        assertEquals("",DavidsonStudy.prompt("example",sample("other",sentence)));
        List<StudyEvidence.Answer> hits=sample("davidson-24",sentence);
        String request=DavidsonStudy.prompt("example",hits);
        assertTrue(request.contains(sentence));assertFalse(request.contains("Synthetic textbook"));
        assertEquals("ckd",StudyEvidence.subject("What are the symptoms of chronic kidney disease?"));
        assertEquals("",StudyEvidence.subject("Complications?"));
    }
    @Test public void unsupportedNumbersAndNovelTermsAreRejected() {
        List<StudyEvidence.Answer> hits=sample("davidson-24",sentence);
        String concise="The example chapter includes illustrations.";
        assertEquals(concise,DavidsonStudy.checked(concise,"example",hits));
        for(String fabricated:new String[]{"The example chapter includes thirty tables.","It includes 36 illustrations.",
                "The chapter includes no illustrations.","UNKNOWN","xyz","The example chapter includes illustrations <script>."})
            assertEquals("",DavidsonStudy.checked(fabricated,"example",hits));
        assertFalse(DavidsonStudy.canSummarize("dose for example",hits));
        assertFalse(DavidsonStudy.canSummarize("example",sample("davidson-24","The example chapter includes 42 illustrations.")));
    }
    @Test public void recallUsesOnlyTheSelectedPassage(){
        DavidsonStudy.Quiz q=DavidsonStudy.quiz(sentence);
        assertNotNull(q);assertTrue(q.choices.contains(q.answer));
        assertEquals(3,new HashSet<>(q.choices).size());
        for(String choice:q.choices)assertTrue(sentence.contains(choice));
        assertEquals(sentence,q.exercise.replace("_____",q.answer));
        assertNull(DavidsonStudy.quiz("Short."));
    }
    @Test public void onlyExpectedHttpsModelHosts()throws Exception{
        assertTrue(DavidsonModel.permitted(new URL("https://huggingface.co/model")));
        assertTrue(DavidsonModel.permitted(new URL("https://cas-bridge.xethub.hf.co/model")));
        for(String bad:new String[]{"http://huggingface.co","https://huggingface.co.invalid","https://other@huggingface.co","https://huggingface.co:8000"})
            assertFalse(DavidsonModel.permitted(new URL(bad)));
    }
    @Test public void interruptedAndCorruptDownloadsNeverPassVerification()throws Exception{
        File fixture=File.createTempFile("sample","model");
        try{
            Files.write(fixture.toPath(),new byte[]{97,98,99});
            String expected="ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
            assertTrue(DavidsonModel.verify(fixture,3,expected,()->true));
            assertFalse(DavidsonModel.verify(fixture,3,DavidsonModel.HASH,()->true));
            assertFalse(DavidsonModel.verify(fixture,DavidsonModel.SIZE,expected,()->true));
            assertThrows(CancellationException.class,()->DavidsonModel.verify(fixture,3,expected,()->false));
        } finally{fixture.delete();}
    }
}
