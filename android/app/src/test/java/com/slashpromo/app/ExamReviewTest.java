package com.slashpromo.app;

import android.app.Application;
import android.content.SharedPreferences;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static com.slashpromo.app.ExamReview.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,manifest=Config.NONE,application=Application.class)
public class ExamReviewTest {
    private SharedPreferences prefs;
    private ExamReview member;
    private ExamReview.Bank bank;
    private JSONObject first,second,game;

    private JSONObject card(String id,boolean challenge)throws Exception {
        JSONArray choices=new JSONArray();
        for(int i=0;i<4;i++)choices.put(new JSONObject().put("text","Choice "+i)
                .put("correct",i==1 || (challenge&&i==3)));
        return new JSONObject().put("id",id).put(challenge?"challenge":"options",choices);
    }

    @Before public void setup()throws Exception {
        prefs=RuntimeEnvironment.getApplication().getSharedPreferences("exam-review-test",0);
        prefs.edit().clear().commit();
        first=card("first",false);second=card("second",false);game=card("third",true);
        member=new ExamReview(prefs,"alice");
        bank=member.new Bank(ToacsCategory.TB_MCQS,Arrays.asList(first,second),false,"");
    }
    private void answer(ExamReview.Bank.Session s,JSONObject item,int index)throws Exception {
        s.submit(Collections.singletonList(item.getJSONArray("options").getJSONObject(index)));
    }

    @Test public void legacyFlagsRemainAvailableWithoutInventingAnAnswer()throws Exception {
        prefs.edit().putStringSet("offlineStudy.toacsSaved",Collections.singleton("first"))
                .putInt("offlineStudy.tb.result.first",0).putString("offlineStudy.tb.resume.id","first").apply();
        assertEquals("first",member.resume("tb","id",""));
        assertTrue(member.marked("first"));
        assertEquals(Collections.singletonList("first"),bank.select(WRONG));
        assertEquals(Collections.singletonList("second"),bank.select(NEW));
        assertTrue(bank.selection("first",false).startsWith("Not recorded"));
        assertEquals("Choice 1",bank.selection("first",true));
        answer(bank.begin(WRONG,null),first,1);
        assertTrue(bank.select(WRONG).isEmpty());
        assertTrue(member.marked("first"));
    }

    @Test public void submittedOptionsUseAuthoredPositionsAndDoNotStoreStudyText()throws Exception {
        ExamReview.Bank.Session s=bank.begin(ALL,null);
        answer(s,first,2);
        assertEquals("Choice 2",bank.selection("first",false));
        assertFalse(prefs.getAll().toString().contains("Choice 2"));
        first.getJSONArray("options").getJSONObject(2).put("text","Edited choice");
        assertTrue(bank.selection("first",false).startsWith("Not recorded"));
    }

    @Test public void retryQueueRetainsCorrectedItemsAndLeavesOrdinaryPositionIntact()throws Exception {
        ExamReview.Bank.Session full=bank.begin(ALL,null);
        answer(full,first,0);full.index=1;answer(full,second,0);
        ExamReview.Bank.Session retry=bank.begin(WRONG,null);
        answer(retry,first,1);
        assertEquals(Collections.singletonList("second"),bank.select(WRONG));
        ExamReview.Bank.Session saved=bank.restore(WRONG);
        assertEquals(Arrays.asList("first","second"),saved.queue);
        assertEquals("first",saved.id());
        assertEquals("second",bank.restore(ALL).id());
        assertEquals(Collections.singleton("first"),saved.answered);
    }

    @Test public void skippedOrUnsubmittedRetryDoesNotEraseOldMistake()throws Exception {
        ExamReview.Bank.Session s=bank.begin(ALL,null);
        answer(s,first,2);s.retry();s.finished=true;s.save();
        ExamReview.Bank.Session latest=bank.restore(bank.latest());
        assertTrue(latest.finished);assertTrue(latest.answered.isEmpty());
        assertEquals(Collections.singletonList("first"),bank.select(WRONG));
        assertEquals("Choice 2",bank.selection("first",false));
    }

    @Test public void challengesUseExactSetsAndKeepMarksWhenCorrect()throws Exception {
        for(ToacsCategory category:Arrays.asList(ToacsCategory.CRITERIA,ToacsCategory.HEPA,ToacsCategory.TB_TOPICS)){
            ExamReview.Bank games=member.new Bank(category,Arrays.asList(game,first),true,"");
            assertEquals(1,games.cards.size());
            if(!member.marked("third"))member.toggle("third");
            JSONArray choices=game.getJSONArray("challenge");
            JSONObject a=choices.getJSONObject(1),b=choices.getJSONObject(3),wrong=choices.getJSONObject(0);
            ExamReview.Bank.Session s=games.begin(ALL,null);
            s.submit(Collections.singletonList(a));
            assertEquals(0,member.result(category,"third"));
            s.submit(Arrays.asList(a,b,wrong));
            assertEquals(0,member.result(category,"third"));
            s.submit(Arrays.asList(b,a));
            assertEquals(1,member.result(category,"third"));
            assertTrue(games.select(WRONG).isEmpty());
            assertEquals(games.selection("third",true),games.selection("third",false));
            assertTrue(member.marked("third"));
        }
    }

    @Test public void membershipAndQuestionTypesDoNotShareSessions()throws Exception {
        prefs.edit().putInt("offlineStudy.tb.result.second",0)
                .putStringSet("offlineStudy.toacsSaved",Collections.singleton("second")).apply();
        member.toggle("first");member.remember(ToacsCategory.TB_MCQS,"first","mcq");
        answer(bank.begin(ALL,null),first,0);
        ExamReview other=new ExamReview(prefs,"bob");
        ExamReview.Bank otherBank=other.new Bank(ToacsCategory.TB_MCQS,bank.cards,false,"");
        assertFalse(other.marked("first"));assertFalse(other.marked("second"));
        assertEquals("",other.resume("tb","id",""));
        assertNull(otherBank.restore(ALL));assertTrue(otherBank.select(WRONG).isEmpty());
        assertNull(member.new Bank(ToacsCategory.HEPA,bank.cards,false,"").restore(ALL));
        assertNull(member.new Bank(ToacsCategory.TB_MCQS,bank.cards,false,"subset").restore(ALL));
    }

    @Test public void unmarkDoesNotChangeQueueAndRemovedItemsDoNotResume()throws Exception {
        member.toggle("first");member.toggle("second");
        bank.begin(IMPORTANT,"second");
        member.toggle("first");
        assertEquals(Collections.singletonList("second"),bank.select(IMPORTANT));
        assertEquals(2,bank.restore(IMPORTANT).queue.size());
        ExamReview.Bank revised=member.new Bank(ToacsCategory.TB_MCQS,Collections.singletonList(second),false,"");
        assertNull(revised.restore(IMPORTANT));assertTrue(member.marked("second"));
    }
}
