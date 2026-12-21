package com.slashpromo.app;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,manifest=Config.NONE,application=Application.class)
public class QuizRevisionSourceTest {
    private Context app;
    private SharedPreferences prefs;
    private final List<RevisionItem> rows=new ArrayList<>();

    @Before public void setup(){
        app=RuntimeEnvironment.getApplication();
        prefs=app.getSharedPreferences("quiz-revision-fixture",0);
        prefs.edit().clear().commit();
    }

    @Test public void cmdtIndexesOnlyThisAccountAndKeepsRegularQueue()throws Exception{
        CmdtMcqBank.Subject subject=CmdtMcqBank.Subject.CARDIO;
        CmdtMcqBank bank=new CmdtMcqBank(CmdtQuizTestData.bank(subject));
        McqReviewState state=new McqReviewState(prefs,bank,"cmdt.alice.mcq."+subject.prefs+".v1.");
        McqReviewState.Session regular=state.begin(McqReviewState.ALL,-1,false);
        state.answer(regular,0,0);
        state.toggleImportant(0);state.toggleImportant(1);
        state.visit(regular,42);
        QuizRevisionSource.cmdtRows(prefs,"bob",bank,subject,rows);
        assertTrue(rows.isEmpty());
        QuizRevisionSource.cmdtRows(prefs,"alice",bank,subject,rows);
        assertEquals(2,rows.size());assertEquals(RevisionItem.WRONG,rows.get(0).state);
        assertTrue(rows.get(0).important);assertEquals(RevisionItem.UNANSWERED,rows.get(1).state);
        Intent link=rows.get(0).target.open(app);
        assertEquals(subject.slug,link.getStringExtra(QuizRevisionSource.CATEGORY));
        assertEquals(0,link.getIntExtra(QuizRevisionSource.INDEX,-1));
        McqReviewState.Session retry=new McqReviewState.Session("dashboard",QuizRevisionSource.MODE,0,
                Collections.singletonList(0),true);
        state.visit(retry,0);
        assertEquals(-1,state.visibleAnswer(retry,0));
        assertTrue(state.answer(retry,0,1));
        assertFalse(state.wrong(0));assertTrue(state.important(0));
        assertEquals(regular.id,state.restore().id);assertEquals(42,state.restore().position);
    }

    @Test public void tipsRetryPreservesStationAndMark()throws Exception{
        TipsQuizBank.Item[] items=new TipsQuizBank.Item[2];
        for(int i=0;i<2;i++)items[i]=new TipsQuizBank.Item(new JSONObject()
                .put("s",i+1).put("p",1).put("a",1).put("q","Synthetic question "+i)
                .put("topic","Test").put("e","Explanation")
                .put("o",new JSONArray().put("A").put("B").put("C").put("D")),2);
        TipsQuizReview state=new TipsQuizReview(prefs,items);
        TipsQuizReview.Session regular=state.begin(TipsQuizReview.ALL,0,false);
        state.answer(regular,0,0);state.visit(regular,1);state.toggleImportant(0);
        QuizRevisionSource.tipsRows(prefs,items,TipsQuizBank.Set.RENAL,rows);
        assertEquals(1,rows.size());assertEquals("Station 1",rows.get(0).topic);
        assertEquals(RevisionItem.WRONG,rows.get(0).state);
        Intent link=rows.get(0).target.open(app);
        assertEquals(TipsQuizBank.Set.RENAL.category.id,link.getStringExtra("tips.section"));
        assertEquals("quiz",link.getStringExtra("tips.mode"));
        TipsQuizReview.Session retry=new TipsQuizReview.Session(QuizRevisionSource.MODE,1,
                Collections.singletonList(0),true);
        state.visit(retry,0);state.answer(retry,0,1);
        assertFalse(state.wrong(0));assertTrue(state.important(0));
        assertEquals(1,state.restore().position);
        assertEquals(0,state.restore().station);
    }

    @Test public void tbRevealCardsPreserveMarksWithoutChangingGradesOrResume()throws Exception{
        ExamReview progress=new ExamReview(prefs,"alice");
        progress.remember(ToacsCategory.TB_MCQS,"regular","all");
        for(ToacsCategory c:new ToacsCategory[]{ToacsCategory.TB_GUIDES,ToacsCategory.TB_RADIOLOGY}){
            String id="sample-"+c.id;
            JSONObject card=new JSONObject().put("id",id).put("title","Study").put("questions",new JSONArray().put(new JSONObject()));
            JSONArray cards=new JSONArray().put(card);
            assertTrue(QuizRevisionSource.supported(c));
            progress.toggle(id);
            rows.clear();QuizRevisionSource.examRows(progress,c,cards,rows);
            assertEquals(1,rows.size());assertTrue(rows.get(0).important);assertFalse(rows.get(0).graded());
            assertEquals(id,rows.get(0).target.open(app).getStringExtra(QuizRevisionSource.CARD));
            progress.assess(app,c,id,RevisionItem.REVISE);
            rows.clear();QuizRevisionSource.examRows(progress,c,cards,rows);
            assertTrue(rows.get(0).missed());assertFalse(rows.get(0).graded());
            progress.assess(app,c,id,RevisionItem.RECALLED);
            rows.clear();QuizRevisionSource.examRows(progress,c,cards,rows);
            assertEquals(RevisionItem.RECALLED,rows.get(0).state);assertTrue(rows.get(0).important);
            assertEquals(-1,progress.result(c,id));assertEquals("regular",progress.resume("tb","id",""));
            rows.clear();QuizRevisionSource.examRows(new ExamReview(prefs,"bob",false),c,cards,rows);
            assertTrue(rows.isEmpty());
            progress.assess(app,c,id,RevisionItem.UNANSWERED);progress.toggle(id);
            QuizRevisionSource.examRows(progress,c,cards,rows);assertTrue(rows.isEmpty());
        }
    }

    @Test public void scanDoesNotClaimUnownedHistoryAndChallengeRetryKeepsProgress()throws Exception{
        ToacsCategory category=ToacsCategory.CRITERIA;
        JSONObject correct=new JSONObject().put("correct",true);
        JSONObject incorrect=new JSONObject().put("correct",false);
        JSONObject card=new JSONObject().put("id","one").put("system","Test").put("scenario","Case")
                .put("challenge",new JSONArray().put(correct).put(incorrect));
        JSONArray cards=new JSONArray().put(card);
        prefs.edit().putStringSet("offlineStudy.toacsSaved",Collections.singleton("one")).commit();
        ExamReview history=new ExamReview(prefs,"alice",false);
        QuizRevisionSource.examRows(history,category,cards,rows);
        assertTrue(rows.isEmpty());assertEquals(1,prefs.getAll().size());
        history=new ExamReview(prefs,"bob");
        ExamReview.Bank bank=history.new Bank(category,Collections.singletonList(card),true,"");
        ExamReview.Bank.Session ordinary=bank.begin(ExamReview.ALL,null);
        ordinary.submit(Collections.singletonList(incorrect));
        QuizRevisionSource.examRows(history,category,cards,rows);
        assertEquals(1,rows.size());assertTrue(rows.get(0).important);
        assertEquals(RevisionItem.WRONG,rows.get(0).state);
        assertEquals("one",rows.get(0).target.open(app).getStringExtra(QuizRevisionSource.CARD));
        ExamReview.Bank.Session retry=bank.new Session(QuizRevisionSource.MODE,Collections.singletonList("one"));
        retry.submit(Collections.singletonList(correct));
        assertEquals(1,history.result(category,"one"));assertEquals(ExamReview.ALL,bank.latest());
        assertTrue(bank.restore(ExamReview.ALL).answered.contains("one"));
    }

    @Test public void onlineMrcpHistoryIsBoundToExactEditionAndChoice()throws Exception{
        MrcpBank.Edition e=MrcpBank.Edition.HAEM;
        prefs.edit().putInt("pick.0",1).putBoolean("flag.3",true).commit();
        QuizRevisionSource.mrcpRows(prefs,null,e,rows);
        assertEquals(1,rows.size());assertEquals(RevisionItem.UNANSWERED,rows.get(0).state);
        assertTrue(rows.get(0).important);
        JSONArray choices=new JSONArray();
        for(int i=0;i<5;i++)choices.put(new JSONArray().put("Option "+i).put("Test").put("Why").put("Clue").put("01234"));
        JSONObject group=new JSONObject().put("topic","Test").put("name","Test").put("refs","Test")
                .put("ask","Test").put("rows",choices);
        List<MrcpBank.Question> questions=Collections.nCopies(MrcpBank.COUNT,new MrcpBank.Question(group,0,null,false));
        QuizRevisionSource.indexMrcp(prefs,questions,e);
        assertEquals(0,QuizRevisionSource.score(prefs,e,0));
        assertEquals(-1,QuizRevisionSource.score(prefs,MrcpBank.Edition.EMERG,0));
        rows.clear();QuizRevisionSource.mrcpRows(prefs,null,e,rows);
        assertEquals(2,rows.size());assertEquals(RevisionItem.WRONG,rows.get(0).state);
        assertEquals(e.id,rows.get(0).target.open(app).getStringExtra(MrcpActivity.BANK));
        MrcpReview state=new MrcpReview(prefs,questions,new JSONObject());
        MrcpReview.Session ordinary=state.begin(MrcpReview.ALL,0,"");
        state.visit(ordinary,23);
        MrcpReview.Session retry=new MrcpReview.Session(QuizRevisionSource.MODE,1,Collections.singletonList(0));
        state.visit(retry,0);assertTrue(state.submit(retry,0));
        assertEquals(-1,QuizRevisionSource.score(prefs,e,0));
        QuizRevisionSource.indexMrcp(prefs,questions,e);
        assertEquals(1,QuizRevisionSource.score(prefs,e,0));assertEquals(23,state.restore().position);
    }
}
