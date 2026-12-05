package com.slashpromo.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class OxfordClinicalIndexTest {
    @Test public void everyOriginalPageAndTopicIsInBounds(){
        assertEquals(0,OxfordClinicalIndex.physicalIndex(-9));
        assertEquals(9,OxfordClinicalIndex.physicalIndex(0));
        assertEquals(93,OxfordClinicalIndex.physicalIndex(84));
        assertEquals(887,OxfordClinicalIndex.physicalIndex(878));
        assertEquals(23,OxfordClinicalIndex.CHAPTERS.length);
        int next=0,count=0;
        for(int c=0;c<OxfordClinicalIndex.CHAPTERS.length;c++){
            OxfordClinicalIndex.Chapter group=OxfordClinicalIndex.CHAPTERS[c];
            assertEquals(next,group.start);
            for(int p=group.start;p<=group.end;p++)assertEquals(c,OxfordClinicalIndex.chapterAt(p));
            next=group.end+1;
            int previous=group.start;
            for(int i=0;i<group.topics.size();i++){
                OxfordClinicalIndex.Topic t=group.topics.get(i);
                assertTrue(t.page>=previous&&t.page<=group.end);
                assertTrue(group.topicEnd(i)>=t.page&&group.topicEnd(i)<=group.end);
                assertFalse(t.title.isEmpty());previous=t.page;count++;
            }
        }
        assertEquals(879,next);assertEquals(585,count);
        assertEquals(585,OxfordClinicalIndex.TOPIC_COUNT);
        assertEquals("Chest medicine",OxfordClinicalIndex.CHAPTERS[3].title);
        assertTrue(OxfordClinicalIndex.CHAPTERS[3].topics.stream().anyMatch(t->t.title.equals("Asthma")&&t.page==160));
        assertTrue(OxfordClinicalIndex.CHAPTERS[5].topics.stream().anyMatch(t->t.title.equals("Coeliac disease")&&t.page==262));
        assertTrue(OxfordClinicalIndex.CHAPTERS[18].topics.stream().anyMatch(t->t.title.equals("Sepsis")&&t.page==772));
        assertEquals("Cardiac arrest",OxfordClinicalIndex.CHAPTERS[22].title);
    }
    @Test public void ownerAndMemberEndpointsAreAllowlistedSeparately(){
        assertTrue(OxfordClinicalService.isJsonPath(OxfordClinicalService.ACCESS));
        assertTrue(OxfordClinicalService.isJsonPath(OxfordClinicalService.REQUEST));
        assertTrue(OxfordClinicalService.isJsonPath(OxfordClinicalService.OWNER+"/issue"));
        assertTrue(OxfordClinicalService.isJsonPath(OxfordClinicalService.OWNER+"/approve"));
        assertTrue(OxfordClinicalService.isJsonPath(OxfordClinicalService.OWNER+"/revoke"));
        assertTrue(OxfordClinicalService.isJsonPath(OxfordClinicalService.listPath(true,"","")));
        assertFalse(OxfordClinicalService.isJsonPath(LongCaseService.ACCESS));
        assertFalse(LongCaseService.isJsonPath(OxfordClinicalService.ACCESS));
        assertFalse(OxfordClinicalService.isJsonPath(OxfordClinicalService.OWNER+"/download"));
    }
}
