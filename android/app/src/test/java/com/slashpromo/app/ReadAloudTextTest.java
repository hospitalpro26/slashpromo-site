package com.slashpromo.app;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class ReadAloudTextTest {
    @Test public void blankPagesAndOcrSpacing() {
        assertTrue(ReadAloudText.chunks(null).isEmpty());
        assertTrue(ReadAloudText.chunks(" \t\n\u00a0\u200b ").isEmpty());
        assertEquals(Arrays.asList("Alpha beta gamma"), ReadAloudText.chunks("Alpha\nbeta\u00a0gamma"));
    }
    @Test public void clinicalQuantitiesAreKept() {
        String text = "No. 2 contains 0.125 mg, 20 µg/mL, ≤5% and 140/90.";
        assertEquals(text, ReadAloudText.chunks("Page 5 of 120 "+text+" Page 5 of 120").get(0));
        assertEquals("E C G 0.125 mg", ReadAloudText.speak("ECG 0.125 mg"));
    }
    @Test public void longPagesAreBoundedAndOrdered() {
        String page = ("First paragraph. Next sentence plus symbol α. ").repeat(180).trim();
        List<String> chunks = ReadAloudText.chunks(page);
        assertTrue(chunks.size()>10);
        for (String c : chunks) assertTrue(!c.isEmpty() && c.length()<=ReadAloudText.LIMIT);
        assertEquals(page, String.join(" ",chunks));
    }
    @Test public void oversizedScannedWordsPreserveUnicode() {
        String word = "a" + "𝛽".repeat(730);
        List<String> chunks = ReadAloudText.chunks(word);
        for (String chunk : chunks) {
            assertFalse(Character.isLowSurrogate(chunk.charAt(0)));
            assertFalse(Character.isHighSurrogate(chunk.charAt(chunk.length()-1)));
        }
        assertEquals(word, String.join("",chunks));
    }
    @Test public void resumptionAndReverseNavigationAreBounded() {
        assertEquals(2,ReadAloudText.position(2,10));
        assertEquals(1,ReadAloudText.position(100,2));
        assertEquals(0,ReadAloudText.position(1,0));
        assertEquals(3,ReadAloudText.position(-1,4));
    }
}
