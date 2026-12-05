package com.slashpromo.app;

import org.junit.Test;
import java.lang.reflect.Field;
import static org.junit.Assert.*;

/** Metadata and endpoint guardrails for the first protected Long Cases review system. */
public final class LongCaseReviewTest {
    @Test public void respiratoryContainsExactlyTheFifteenVerifiedBookCases() throws Exception {
        Field titles=LongCaseBookActivity.class.getDeclaredField("CASES");
        Field starts=LongCaseBookActivity.class.getDeclaredField("START");
        Field ends=LongCaseBookActivity.class.getDeclaredField("END");
        titles.setAccessible(true);starts.setAccessible(true);ends.setAccessible(true);
        String[] names=(String[])titles.get(null);
        int[] first=(int[])starts.get(null),last=(int[])ends.get(null);
        assertEquals(15,names.length);assertEquals(15,first.length);assertEquals(15,last.length);
        assertEquals("Bronchial Asthma",names[0]);
        assertEquals("Cystic Fibrosis",names[14]);
        assertEquals(59,first[0]);assertEquals(158,last[14]);
        for(int i=0;i<names.length;i++) {
            assertTrue(first[i]<=last[i]);
            if(i>0)assertEquals(last[i-1]+1,first[i]);
        }
    }
    @Test public void longCaseApprovalNeverAliasesShortCaseRoutes() {
        assertTrue(LongCaseService.isJsonPath(LongCaseService.ACCESS));
        assertTrue(LongCaseService.isJsonPath(LongCaseService.REQUEST));
        assertTrue(LongCaseService.isJsonPath(LongCaseService.OWNER+"/issue"));
        assertTrue(LongCaseService.isJsonPath(LongCaseService.OWNER+"/approve"));
        assertTrue(LongCaseService.isJsonPath(LongCaseService.OWNER+"/revoke"));
        assertFalse(ShortCaseService.isJsonPath(LongCaseService.ACCESS));
        assertFalse(LongCaseService.isJsonPath(ShortCaseService.ACCESS));
        assertFalse(LongCaseService.isJsonPath("/v1/long-cases/content/respiratory.pdf"));
    }
}
