package com.slashpromo.app;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static com.slashpromo.app.RecallReview.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=Application.class)
public class ClinicalRevisionSourceTest {
    private final Context context=RuntimeEnvironment.getApplication();

    private static ExamPolicy policy(String... sections) throws Exception {
        JSONArray blocked=new JSONArray();
        for(String section:sections)blocked.put(section);
        return new ExamPolicy(new JSONObject().put("revision",3).put("blocked",blocked));
    }

    private void save(String scope,String id,int flags){
        preferences(context,"member",scope).edit().putInt("item."+id,flags).commit();
    }

    private Map<String,RevisionItem> read(String account,ExamPolicy policy) {
        List<RevisionItem> items=new ArrayList<>();
        ClinicalRevisionSource.collect(context,account,policy,items);
        Map<String,RevisionItem> result=new HashMap<>();
        for(RevisionItem item:items)assertNull(result.put(item.id,item));
        return result;
    }

    @Test public void legacyMarksStayInTheirOwnBookAccountAndSection() throws Exception {
        String place=new ShortCaseBookActivity.ReadingPlace(ShortCaseChapter.RESPIRATORY,"topic-3",0).recallId();
        save("short-cases",place,AGAIN|IMPORTANT);
        save("long-cases","case.1.4",KNOWN);
        save("long-cases","pdf.1.4",IMPORTANT);
        save("oxford-clinical","0-2-1",IMPORTANT);
        save("oxford-clinical","0-2-900",AGAIN);
        save("short-cases","broken",AGAIN);
        save("long-cases","case.900.8",IMPORTANT);
        save("long-cases","case.2.0",AGAIN|KNOWN);
        preferences(context,"member","long-cases").edit().putString("item.case.1.3","invalid").commit();

        Map<String,RevisionItem> items=read("member",policy());
        assertEquals(4,items.size());
        RevisionItem shortCase=items.get(ClinicalRevisionSource.key("short-cases",place));
        assertTrue(shortCase.important);
        assertEquals(RevisionItem.REVISE,shortCase.state);
        assertTrue(shortCase.title.contains("topic 3"));
        assertEquals(RevisionItem.RECALLED,items.get(ClinicalRevisionSource.key("long-cases","case.1.4")).state);
        assertEquals(RevisionItem.UNANSWERED,items.get(ClinicalRevisionSource.key("long-cases","pdf.1.4")).state);
        assertTrue(items.get(ClinicalRevisionSource.key("oxford-clinical","0-2-1")).important);
        assertEquals(1,read("member",policy("oxford-clinical","long-cases")).size());
        assertTrue(read("member",null).isEmpty());
        assertTrue(read("other",policy()).isEmpty());
        assertTrue(RevisionSchedule.history(context,"member").isEmpty());
    }

    @Test public void missingPacksKeepDistinctRoutesAndCheckMemberBeforeReopening() throws Exception {
        String id="station-012.1";
        save("station.ecg",id,AGAIN);
        save("station.clinicalcardio",id,KNOWN|IMPORTANT);
        save("toacs-tips.tipsneurology",id,IMPORTANT);
        save("station.tbmcqs",id,AGAIN);
        save("station.ecg","bad id",IMPORTANT);
        Map<String,RevisionItem> items=read("member",policy("tips-mcqs"));
        assertEquals(3,items.size());
        assertEquals(1,read("member",policy("fcps-toacs","clinical-cases")).size());
        assertEquals(2,read("member",policy("toacs-tips")).size());
        for(RevisionItem item:items.values()){
            assertTrue(item.title.contains("Download"));
            Intent intent=item.target.open(context);
            String scope=intent.getStringExtra(ClinicalRevisionSource.SCOPE);
            assertNull(ClinicalRevisionSource.target(intent,"member",scope));
            intent.putExtra(RevisionItem.ACCOUNT,"member");
            assertNull(ClinicalRevisionSource.target(intent,"other",scope));
            assertNull(ClinicalRevisionSource.target(intent,"member","wrong-scope"));
            Focus focus=ClinicalRevisionSource.target(intent,"member",scope);
            assertEquals(DASHBOARD,focus.mode);
            assertEquals(id,focus.id());
            boolean tips="toacs-tips".equals(item.section);
            assertEquals((tips?TipsActivity.class:LibraryActivity.class).getName(),intent.getComponent().getClassName());
            assertNotNull(ClinicalRevisionSource.stationCategory(scope,tips));
            assertNull(ClinicalRevisionSource.stationCategory(scope,!tips));
        }
    }

    @Test public void selfAssessmentTransitionsUpdateTheSameCalendarItem(){
        String scope="long-cases",id="case.3.2",key=ClinicalRevisionSource.key(scope,id);
        RecallReview review=new RecallReview(context,"learner",scope,()->true);
        review.toggle(id,IMPORTANT);
        review.toggle(id,AGAIN);
        RevisionSchedule.Entry miss=RevisionSchedule.Entry.read(RevisionSchedule.history(context,"learner").get(key));
        assertEquals(1,miss.misses);
        assertTrue(miss.marked);
        review.toggle(id,KNOWN);
        RevisionSchedule.Entry recovered=RevisionSchedule.Entry.read(RevisionSchedule.history(context,"learner").get(key));
        assertEquals(1,recovered.misses);
        assertEquals(RevisionSchedule.today()+1,recovered.due);
        review.toggle(id,KNOWN);
        assertEquals(IMPORTANT,review.flags(id));
        assertFalse(RevisionSchedule.history(context,"learner").containsKey(key));
    }
}
