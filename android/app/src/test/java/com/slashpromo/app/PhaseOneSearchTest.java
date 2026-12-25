package com.slashpromo.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class PhaseOneSearchTest {
    @Test public void abbreviationsMatchWholeWordsOnly() {
        assertEquals(-1,PhaseOneSearch.rank("TB","Outbreak","TBX"));
        assertEquals(1,PhaseOneSearch.rank("TB","TB: treatment",""));
        assertEquals(4,PhaseOneSearch.rank("TB","Outbreak","Pulmonary TB"));
    }
    @Test public void headingPriorityAndSpelling() {
        assertEquals(0,PhaseOneSearch.rank("anaemia","Anemia",""));
        assertTrue(PhaseOneSearch.rank("heart failure","Heart failure treatment","")
                <PhaseOneSearch.rank("heart failure","Clinical case","heart failure"));
        assertEquals(1,PhaseOneSearch.rank("coeliac","Celiac disease",""));
        assertEquals(-1,PhaseOneSearch.rank("TB","Tibia",""));
        assertEquals(-1,PhaseOneSearch.rank("nephritis","Cardiology",""));
    }
}
