package com.slashpromo.app;

import org.junit.Test;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

/** Metadata and endpoint guardrails for the first protected Long Cases review system. */
public final class LongCaseReviewTest {
    @Test public void allElevenSystemsPreserveVerifiedBookOrderAndPageBoundaries() throws Exception {
        Field titles=LongCaseBookActivity.class.getDeclaredField("CASES");
        Field starts=LongCaseBookActivity.class.getDeclaredField("START");
        Field ends=LongCaseBookActivity.class.getDeclaredField("END");
        titles.setAccessible(true);starts.setAccessible(true);ends.setAccessible(true);
        String[] names=(String[])titles.get(null);
        int[] first=(int[])starts.get(null),last=(int[])ends.get(null);
        assertEquals(112,names.length);assertEquals(112,first.length);assertEquals(112,last.length);
        assertEquals("Bronchial Asthma",names[0]);
        assertEquals("Cystic Fibrosis",names[14]);
        assertEquals(59,first[0]);assertEquals(157,last[14]);
        assertEquals("Mitral Stenosis",names[15]);assertEquals("Hypertrophic Cardiomyopathy",names[31]);
        assertEquals(162,first[15]);assertEquals(260,last[31]);
        for(int i=0;i<names.length;i++) {
            assertTrue(first[i]<=last[i]);
            if(i>0&&!java.util.Arrays.asList(15,32,39,48,55,62,76,86,95,108).contains(i))assertEquals(last[i-1]+1,first[i]);
        }
        assertEquals(16,LongCaseQuestions.offset(59));
        assertEquals(16,LongCaseQuestions.offset(157));
        assertEquals(15,LongCaseQuestions.offset(162));
        assertEquals(15,LongCaseQuestions.offset(260));
        assertEquals(15,LongCaseQuestions.offset(683));
        assertEquals(14,LongCaseQuestions.offset(687));
        assertEquals(14,LongCaseQuestions.offset(805));
        assertEquals("Chronic Duodenal Ulcer",names[32]);
        assertEquals("Pyrexia of Unknown Origin (HIV/AIDS)",names[111]);
        assertEquals(263,first[32]);assertEquals(805,last[111]);
        Class<?> groupClass=Class.forName("com.slashpromo.app.LongCaseBookActivity$SystemGroup");
        Object[] systems=groupClass.getEnumConstants();
        assertEquals(11,systems.length);
        Field groupFirst=groupClass.getDeclaredField("first"),groupEnd=groupClass.getDeclaredField("end");
        groupFirst.setAccessible(true);groupEnd.setAccessible(true);
        int[] boundaries={0,15,32,39,48,55,62,76,86,95,108,112};
        for(int i=0;i<systems.length;i++){
            assertEquals(boundaries[i],groupFirst.getInt(systems[i]));
            assertEquals(boundaries[i+1],groupEnd.getInt(systems[i]));
        }
    }
    @Test public void questionsKeepTheirOriginalPageAndDoNotAbsorbTheNextSection() {
        List<LongCaseQuestions.Entry> entries = LongCaseQuestions.parse(Arrays.asList(
                "Case introduction\nQ. Which printed\nmarker is visible?\nA. First line",
                "Continued answer\nRelated Questions and Answers\nSection introduction\n"
                        + "Q. Second prompt?\nA. Separate answer.\nRead the following topics\nExtra reading"), 61);
        assertEquals(2, entries.size());
        assertEquals("Which printed marker is visible?", entries.get(0).question);
        assertEquals("First line\nContinued answer", entries.get(0).answer);
        assertEquals(61, entries.get(0).page);
        assertEquals("Second prompt?", entries.get(1).question);
        assertEquals("Separate answer.", entries.get(1).answer);
        assertEquals(62, entries.get(1).page);
    }
    @Test public void longCaseApprovalNeverAliasesShortCaseRoutes() {
        assertTrue(LongCaseService.isJsonPath(LongCaseService.ACCESS));
        assertTrue(LongCaseService.isJsonPath(LongCaseService.REQUEST));
        assertTrue(LongCaseService.isJsonPath(LongCaseService.CARDIOVASCULAR));
        for(String id:new String[]{"gastroenterology","hepatobiliary","nephrology","rheumatology","neurology","endocrinology","hematology","dermatology","miscellaneous"})assertTrue(LongCaseService.isJsonPath(LongCaseService.studyPath(id)));
        assertFalse(LongCaseService.isJsonPath("/v1/long-cases/study/unknown"));
        assertFalse(LongCaseService.isJsonPath("/v1/long-cases/study/dermatology/other"));
        assertTrue(LongCaseService.isJsonPath(LongCaseService.OWNER+"/issue"));
        assertTrue(LongCaseService.isJsonPath(LongCaseService.OWNER+"/approve"));
        assertTrue(LongCaseService.isJsonPath(LongCaseService.OWNER+"/revoke"));
        assertFalse(ShortCaseService.isJsonPath(LongCaseService.ACCESS));
        assertFalse(LongCaseService.isJsonPath(ShortCaseService.ACCESS));
        assertFalse(LongCaseService.isJsonPath("/v1/long-cases/content/respiratory.pdf"));
    }
}
