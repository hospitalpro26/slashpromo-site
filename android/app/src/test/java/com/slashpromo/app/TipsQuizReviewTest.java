package com.slashpromo.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Arrays;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Synthetic questions exercise local revision state without medical content or network access. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28)
public class TipsQuizReviewTest {
    private Context context;
    private SharedPreferences prefs;
    private TipsQuizBank.Item[] items;
    private TipsQuizReview review;
    @Before public void prepare() throws Exception {
        context=RuntimeEnvironment.getApplication();
        prefs=context.getSharedPreferences(TipsQuizBank.Set.RENAL.key("a".repeat(32)),0);
        prefs.edit().clear().commit();
        items=new TipsQuizBank.Item[]{item(1,0),item(1,1),item(2,2),item(2,3)};
        review=new TipsQuizReview(prefs,items);
    }
    private static TipsQuizBank.Item item(int station,int number) throws Exception {
        return new TipsQuizBank.Item(new JSONObject().put("s",station).put("p",1).put("a",2)
                .put("q","Synthetic question "+number).put("topic","Synthetic station "+station)
                .put("o",new JSONArray().put("Alpha").put("Beta").put("Gamma").put("Delta"))
                .put("e","Synthetic explanation "+number),20);
    }
    @Test public void legacyAnswersMarkersAndNormalPositionSurviveNewModes() {
        prefs.edit().putInt("a0",0).putInt("a1",2).putBoolean("m1",true).putInt("last",3)
                .putString("existing.note","keep").commit();
        TipsQuizReview.Session session=review.begin(TipsQuizReview.WRONG,0,false);
        assertEquals(Arrays.asList(0),session.order);
        assertEquals(0,review.selected(0));assertEquals(2,review.selected(1));
        assertTrue(review.important(1));assertEquals(3,prefs.getInt("last",-1));
        assertEquals("keep",prefs.getString("existing.note",""));
        assertEquals(-1,review.visibleAnswer(session,0));
    }
    @Test public void correctedWrongQuestionStaysInFixedQueueAndNextRemainsTheNextMistake() {
        prefs.edit().putInt("a0",0).putInt("a2",1).commit();
        TipsQuizReview.Session session=review.begin(TipsQuizReview.WRONG,0,false);
        assertEquals(Arrays.asList(0,2),session.order);
        review.answer(session,0,2);review.visit(session,1);
        assertEquals(Arrays.asList(0,2),session.order);
        assertFalse(review.wrong(0));assertEquals(2,(int)session.order.get(session.position));
        TipsQuizReview.Session restored=new TipsQuizReview(prefs,items).restore();
        assertNotNull(restored);assertEquals(Arrays.asList(0,2),restored.order);assertEquals(1,restored.position);
        assertEquals(2,review.visibleAnswer(restored,0));assertEquals(-1,review.visibleAnswer(restored,2));
        assertEquals(1,review.selected(2));
    }
    @Test public void startingOrAbandoningRetryNeverRemovesThePreviousWrongAnswer() {
        prefs.edit().putInt("a0",1).commit();
        TipsQuizReview.Session session=review.begin(TipsQuizReview.ALL,1,false);
        review.retry(session,0);
        assertEquals(1,review.selected(0));assertTrue(review.wrong(0));assertEquals(-1,review.visibleAnswer(session,0));
        TipsQuizReview.Session restored=review.restore();
        assertNotNull(restored);assertEquals(-1,review.visibleAnswer(restored,0));
        review.visit(restored,1);assertTrue(review.wrong(0));
        review.visit(restored,0);review.answer(restored,0,2);
        assertFalse(review.wrong(0));assertEquals(2,review.visibleAnswer(restored,0));
    }
    @Test public void importanceIsIndependentAndUnmarkingDoesNotChangeTheRunningQueue() {
        prefs.edit().putBoolean("m0",true).putBoolean("m2",true).putInt("a0",1).commit();
        TipsQuizReview.Session session=review.begin(TipsQuizReview.IMPORTANT,0,false);
        assertEquals(Arrays.asList(0,2),session.order);
        review.toggleImportant(0);review.answer(session,0,2);review.visit(session,1);
        assertFalse(review.important(0));assertTrue(review.important(2));
        assertEquals(Arrays.asList(0,2),session.order);assertEquals(2,(int)session.order.get(session.position));
        assertEquals(Arrays.asList(2),review.questions(0,TipsQuizReview.IMPORTANT));
        assertEquals(Arrays.asList(0,2),review.restore().order);
    }
    @Test public void unattemptedAndInvalidChoicesAreNotWrongAndEmptyModesDoNotEraseProgress() {
        prefs.edit().putInt("a0",8).putInt("a1",2).commit();
        TipsQuizReview.Session all=review.begin(TipsQuizReview.ALL,0,false);
        assertEquals(3,review.unanswered(all,all.order));
        assertTrue(review.questions(0,TipsQuizReview.WRONG).isEmpty());
        assertNull(review.begin(TipsQuizReview.WRONG,0,false));
        assertNull(review.begin(TipsQuizReview.IMPORTANT,0,false));
        assertNotNull(review.restore());assertEquals(TipsQuizReview.ALL,review.restore().mode);
        assertEquals(2,review.selected(1));
    }
    @Test public void retryPositionDoesNotOverwriteAllOrStationResumePositions() {
        prefs.edit().putInt("a0",0).commit();
        TipsQuizReview.Session all=review.begin(TipsQuizReview.ALL,0,false);review.visit(all,3);
        TipsQuizReview.Session station=review.begin(TipsQuizReview.ALL,1,false);review.visit(station,1);
        TipsQuizReview.Session wrong=review.begin(TipsQuizReview.WRONG,0,false);review.visit(wrong,0);
        assertEquals(3,prefs.getInt("last",-1));assertEquals(1,prefs.getInt("review.last.station.1",-1));
        assertEquals(3,review.begin(TipsQuizReview.ALL,0,false).position);
        assertEquals(1,review.begin(TipsQuizReview.ALL,1,false).position);
    }
    @Test public void completionKeepsSkippedQuestionsDistinctFromLatestWrongAnswers() {
        prefs.edit().putInt("a0",0).putInt("a2",1).commit();
        TipsQuizReview.Session session=review.begin(TipsQuizReview.WRONG,0,false);
        review.answer(session,0,2);review.finish(session);
        assertTrue(review.restore().finished);assertEquals(1,review.unanswered(session,session.order));
        assertEquals(Arrays.asList(2),review.questions(0,TipsQuizReview.WRONG));
        review.visit(session,1);assertFalse(review.restore().finished);assertEquals(-1,review.visibleAnswer(session,2));
    }
    @Test public void accountAndBankNamespacesKeepMembersAndSystemsSeparate() {
        prefs.edit().putInt("a0",0).putBoolean("m0",true).commit();
        review.begin(TipsQuizReview.WRONG,0,false);
        for(SharedPreferences other:new SharedPreferences[]{
                context.getSharedPreferences(TipsQuizBank.Set.RENAL.key("b".repeat(32)),0),
                context.getSharedPreferences(TipsQuizBank.Set.NEURO.key("a".repeat(32)),0)}) {
            other.edit().clear().commit();TipsQuizReview isolated=new TipsQuizReview(other,items);
            assertNull(isolated.restore());assertFalse(isolated.wrong(0));assertFalse(isolated.important(0));
        }
        assertTrue(review.wrong(0));assertTrue(review.important(0));assertNotNull(review.restore());
    }
    @Test public void everyExistingSystemAndStationUsesTheSameScopedReviewRules() throws Exception {
        int total=0;
        for(TipsQuizBank.Set set:TipsQuizBank.Set.values()) {
            int stations=set.category.bundledStationCount;total+=stations;
            TipsQuizBank.Item[] bank=new TipsQuizBank.Item[stations*2];
            for(int n=0;n<stations;n++) {bank[n*2]=item(n+1,n*2);bank[n*2+1]=item(n+1,n*2+1);}
            SharedPreferences store=context.getSharedPreferences(set.key("c".repeat(32)),0);store.edit().clear().commit();
            TipsQuizReview each=new TipsQuizReview(store,bank);
            for(int n=1;n<=stations;n++) {
                int id=(n-1)*2;store.edit().putInt("a"+id,0).putBoolean("m"+id,true).commit();
                assertEquals(Arrays.asList(id,id+1),each.questions(n,TipsQuizReview.ALL));
                assertEquals(Arrays.asList(id),each.begin(TipsQuizReview.WRONG,n,false).order);
                assertEquals(Arrays.asList(id),each.begin(TipsQuizReview.IMPORTANT,n,false).order);
                assertEquals(Arrays.asList(id+1),each.questions(n,TipsQuizReview.NEW));
            }
        }
        assertEquals(33,total);
    }
    @Test public void corruptSavedSessionCannotRemoveLegacyProgressOrEscapeTheBank() {
        prefs.edit().putInt("a0",0).putBoolean("m0",true).putString("review.session.v1",
                "{\"version\":1,\"mode\":\"Previous wrong\",\"station\":1,\"order\":[0,999],\"position\":0}").commit();
        assertNull(review.restore());assertTrue(review.wrong(0));assertTrue(review.important(0));
        prefs.edit().putString("review.session.v1","not json").commit();
        assertNull(review.restore());assertTrue(review.wrong(0));
    }
    @Test public void practisingAllAgainHidesAnswersWhilePreservingLatestResultsAndStars() {
        prefs.edit().putInt("a0",1).putInt("a1",2).putBoolean("m0",true).commit();
        TipsQuizReview.Session session=review.begin(TipsQuizReview.ALL,1,true);
        assertEquals(-1,review.visibleAnswer(session,0));assertEquals(-1,review.visibleAnswer(session,1));
        assertEquals(1,review.selected(0));assertEquals(2,review.selected(1));assertTrue(review.important(0));
        review.answer(session,0,2);review.retry(session,0);
        assertEquals(2,review.selected(0));assertEquals(-1,review.visibleAnswer(review.restore(),0));
    }
    @Test public void answerCannotBeSubmittedTwiceWithoutExplicitRetry() {
        TipsQuizReview.Session session=review.begin(TipsQuizReview.ALL,1,false);
        review.answer(session,0,0);review.answer(session,0,2);assertEquals(0,review.selected(0));
        review.retry(session,0);review.answer(session,0,2);assertEquals(2,review.selected(0));
        review.answer(session,2,0);assertEquals(-1,review.selected(2));
    }
}
