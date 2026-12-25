package com.slashpromo.app;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class StudyModeTest {
    @Test public void studyShortcutsChooseOnlyKnownViewsAfterAccessChecks() {
        assertEquals(RevisionIndex.TODAY, RevisionActivity.studyMode("today", true));
        assertEquals(RevisionIndex.WEAK, RevisionActivity.studyMode("weak", true));
        for (String invalid : new String[]{null,"","other","weak","today"}) {
            assertEquals(0, RevisionActivity.studyMode(invalid, false));
        }
        assertEquals(0, RevisionActivity.studyMode("other", true));
        assertEquals(0, RevisionActivity.studyMode(null, true));
    }
}
