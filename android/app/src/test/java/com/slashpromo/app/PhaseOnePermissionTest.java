package com.slashpromo.app;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

/** Exercises the same rule used by both phase-one panels. */
public class PhaseOnePermissionTest {
    private ExamPolicy policy(String blocked, boolean original, boolean gastro) throws Exception {
        return new ExamPolicy(new JSONObject("{\"revision\":2,\"blocked\":"+blocked+
                ",\"treatment\":{\"enabled\":true,\"neurology\":false,\"cardiology\":false,"+
                "\"gastroenterology\":"+gastro+",\"pulmonary\":false,\"poisoning\":false,\"originalPdf\":"+original+"}}"));
    }
    @Test public void blockedAndUnknownSectionsFailClosed() throws Exception {
        ExamPolicy p=policy("[\"davidson-24\",\"toacs-tips\"]",false,true);
        assertFalse(p.allowsDiscovery("davidson-24"));
        assertFalse(p.allowsDiscovery("toacs-tips"));
        assertFalse(p.allowsDiscovery("tips-mcqs"));
        assertFalse(p.allowsDiscovery("unknown"));
        assertFalse(p.allowsDiscovery(null));
        assertTrue(p.allowsDiscovery("short-cases"));
    }
    @Test public void legacyTicketsDoNotEnableOptionalContent() throws Exception {
        ExamPolicy p=new ExamPolicy(new JSONObject("{\"revision\":1,\"blocked\":[]}"));
        assertFalse(p.allowsDiscovery("cmdt-original"));
        assertFalse(p.allowsDiscovery("treatment"));
        assertFalse(p.allowsDiscovery("treatment-cardiology"));
        assertFalse(p.allowsDiscovery("treatment-unknown"));
    }
    @Test public void treatmentAndOriginalAreIndependent() throws Exception {
        ExamPolicy p=policy("[]",false,true);
        assertTrue(p.allowsDiscovery("treatment"));
        assertTrue(p.allowsDiscovery("treatment-gastroenterology"));
        assertFalse(p.allowsDiscovery("treatment-neurology"));
        assertFalse(p.allowsDiscovery("cmdt-original"));
        assertTrue(p.allowsDiscovery("cmdt-2026"));
        assertFalse(policy("[\"cmdt-2026\"]",true,false).allowsDiscovery("cmdt-original"));
        assertFalse(policy("[]",false,false).allowsDiscovery("treatment"));
    }
}
