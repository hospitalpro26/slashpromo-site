package com.slashpromo.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class InsightsPathTest {
    @Test public void allowSpecifiedRoutesOnly() {
        String base = "/v1/owner/insights";
        String id = "9876543210abcdef9876543210abcdef";
        for(String path:new String[]{"/v1/insights", "/v1/insights/consent", "/v1/insights/sync",
                base+"?days=1",base+"?days=90",base+"/member?days=7&id="+id,
                base+"/members?days=30&q=&after=",base+"/members?days=7&q=A+%40+B&after="+id})
            assertTrue(path,AccountClient.isInsightsPath(path));
        for(String path:new String[]{null,"","/v1/insights?accountId="+id,"/v1/insights/../me",
                "https://example.test"+base+"?days=1",base+"?days=365",base+"/member?days=30&id=123",
                base+"/members?days=7&q=A&role=owner&after=",base+"?days=7&days=1",base+"/sync"})
            assertFalse(path,AccountClient.isInsightsPath(path));
    }
}
