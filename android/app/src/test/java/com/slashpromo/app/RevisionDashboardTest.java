package com.slashpromo.app;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static com.slashpromo.app.RevisionIndex.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,manifest=Config.NONE,application=Application.class)
public class RevisionDashboardTest {
    private static final int DAY=20000;
    private static final String EXAM="tips-mcqs";
    private static ExamPolicy grant(String... denied) throws Exception {
        return new ExamPolicy(new JSONObject().put("revision",7).put("blocked",new JSONArray(Arrays.asList(denied))));
    }
    private static RevisionItem item(String id,String section,int state,boolean mark){
        return new RevisionItem(id,section,section==null?"MRCP":"Exam",id,"Prompt "+id,state,mark,
            ctx->new Intent(ctx,LibraryActivity.class));
    }
    private static RevisionSchedule.Entry empty(){return RevisionSchedule.Entry.read(null);}

    @Test public void aCorrectRetryReturnsTomorrowAndTheIntervalsDoNotSkipWhenStudiedEarly(){
        RevisionSchedule.Entry e=empty().record(false,false,DAY);
        assertEquals(1,e.misses);assertEquals(DAY,e.due);
        e=e.record(true,true,DAY);
        assertEquals(1,e.misses);assertEquals(DAY+1,e.due);
        assertEquals(e.due,e.record(true,false,DAY).due);
        for(int gap:new int[]{3,7,14,30,30}){
            int at=e.due;
            e=RevisionSchedule.Entry.read(e.encode()).record(true,false,at);
            assertEquals(at+gap,e.due);
        }
        e=e.record(false,false,e.due-1);
        assertEquals(0,e.step);assertEquals(2,e.misses);assertEquals(e.reviewed,e.due);
    }
    @Test public void latestAnswersAndClinicalRatingsUseSeparateDenominators() throws Exception {
        List<RevisionItem> items=Arrays.asList(item("a",EXAM,RevisionItem.WRONG,true),
                item("b",EXAM,RevisionItem.CORRECT,false),item("c","long-cases",RevisionItem.RECALLED,false),
                item("d","short-cases",RevisionItem.REVISE,true),item("e",null,RevisionItem.UNANSWERED,true));
        RevisionIndex x=new RevisionIndex(items,Collections.emptyMap(),DAY,grant(),true);
        assertEquals(50,x.total.percent());assertEquals(2,x.total.graded);
        assertEquals(1,x.total.recalled);assertEquals(1,x.total.revise);
        assertEquals(3,x.list(IMPORTANT,null,null).size());
        assertEquals(1,x.list(WRONG,null,null).size());
        assertEquals(1,x.list(CLINICAL,null,null).size());
        assertEquals(3,x.list(FINAL,null,null).size());assertEquals(3,x.list(TODAY,null,null).size());
        assertEquals(2,x.list(FINAL,"Exam",null).size());assertEquals(-1,x.subjects.get("MRCP").percent());
    }
    @Test public void deniedPacksDoNotLeakEvenSubjectNamesAndMRCPIsIndependent() throws Exception {
        List<RevisionItem> items=Arrays.asList(item("a",EXAM,RevisionItem.WRONG,true),
                item("b","oxford-clinical",RevisionItem.REVISE,true),item("c",null,RevisionItem.WRONG,true));
        for(ExamPolicy p:new ExamPolicy[]{null,grant("toacs-tips","oxford-clinical"),grant(EXAM,"oxford-clinical")}){
            RevisionIndex x=new RevisionIndex(items,Collections.emptyMap(),DAY,p,true);
            assertEquals(Collections.singleton("c"),x.rows.keySet());assertEquals(1,x.weak.size());
            assertFalse(x.subjects.containsKey("Exam"));assertEquals(1,x.total.misses);
            assertTrue(new RevisionIndex(items,Collections.emptyMap(),DAY,p,false).rows.isEmpty());
        }
        assertEquals(2,new RevisionIndex(items,Collections.emptyMap(),DAY,grant(),false).rows.size());
    }
    @Test public void aCorrectedMistakeStaysInWeakTopicsButOnlyReturnsWhenDue(){
        RevisionItem old=item("old",null,RevisionItem.WRONG,false);
        RevisionItem fixed=item("fixed",null,RevisionItem.CORRECT,false);
        RevisionSchedule.Entry e=empty().record(false,true,DAY).record(true,true,DAY);
        List<RevisionItem> list=Arrays.asList(old,fixed,old);
        RevisionIndex x=new RevisionIndex(list,Collections.singletonMap("fixed",e.encode()),DAY,null,true);
        assertEquals(2,x.total.graded);assertEquals(1,x.list(TODAY,null,null).size());
        assertEquals("fixed",x.weak.get(0).topic);assertEquals(1,x.weak.get(0).repeat);
        assertEquals(1,x.list(FINAL,null,null).size());assertEquals(1,x.list(WEAK,"MRCP","fixed").size());
        x=new RevisionIndex(list,Collections.singletonMap("fixed",e.encode()),DAY+1,null,true);
        assertEquals(2,x.list(TODAY,null,null).size());
    }
    @Test public void aNewMarkIsDueImmediatelyWithoutInventingAnIncorrectAttempt(){
        RevisionSchedule.Entry old=empty().record(true,false,DAY).mark(true);
        RevisionItem q=item("q",null,RevisionItem.CORRECT,true);
        RevisionIndex x=new RevisionIndex(Collections.singletonList(q),Collections.singletonMap("q",old.encode()),DAY,null,true);
        assertTrue(x.weak.isEmpty());assertEquals(1,x.list(TODAY,null,null).size());
        assertEquals(DAY+1,old.record(true,false,DAY).due);
    }
    @Test public void staleOrMalformedMetadataCannotCreateActivity() {
        RevisionIndex x=new RevisionIndex(Collections.emptyList(),Collections.singletonMap("orphan","1,1,1,1,0"),DAY,null,true);
        assertEquals(0,x.rows.size());
        for(String bad:new String[]{"oops","0,99,3,1,0","-1,3,1,2,0"}){
            assertEquals(0,RevisionSchedule.Entry.read(bad).misses);
            assertEquals(0,RevisionSchedule.Entry.read(bad).step);
        }
    }
    @Test public void memberCalendarIsIsolatedAndDoesNotStoreText(){
        Context c=RuntimeEnvironment.getApplication();
        RevisionSchedule.record(c,"alice","q1",false,false);
        RevisionSchedule.mark(c,"alice","q1",true);
        assertTrue(RevisionSchedule.history(c,"bob").isEmpty());
        RevisionSchedule.Entry entry=RevisionSchedule.Entry.read(RevisionSchedule.history(c,"alice").get("q1"));
        assertEquals(1,entry.misses);assertTrue(entry.marked);
        RevisionSchedule.clear(c,"alice","q1");
        assertTrue(RevisionSchedule.history(c,"alice").isEmpty());
    }
}
