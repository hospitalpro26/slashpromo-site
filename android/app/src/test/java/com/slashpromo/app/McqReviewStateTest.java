package com.slashpromo.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Arrays;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28)
public class McqReviewStateTest {
    private static final String PREFIX="cmdt."+"a".repeat(32)+".mcq.cardio.v1.";
    private Context context;
    private SharedPreferences prefs;
    private McqReviewState review;
    private final McqReviewState.Bank bank=new McqReviewState.Bank(){
        public int count(){return 6;}
        public int groupCount(){return 3;}
        public int group(int id){return id/2;}
        public int answer(int id){return 1;}
        public int optionCount(int id){return 4;}
    };
    @Before public void prepare() {
        context=RuntimeEnvironment.getApplication();prefs=context.getSharedPreferences("CmdtReviewStateTest",0);
        prefs.edit().clear().commit();review=new McqReviewState(prefs,bank,PREFIX);
    }
    private String key(String suffix){return PREFIX+suffix;}
    @Test public void legacyAnswerAndNormalPositionKeysAreRetainedWithoutMigration() {
        prefs.edit().putInt(key("answer.0"),0).putInt(key("answer.1"),1).putInt(key("last"),5)
                .putString("cmdt.other.notes","keep").commit();
        McqReviewState.Session session=review.begin(McqReviewState.WRONG,-1,false);
        assertEquals(Arrays.asList(0),session.order);assertEquals(-1,review.visibleAnswer(session,0));
        assertEquals(0,prefs.getInt(key("answer.0"),-1));assertEquals(1,prefs.getInt(key("answer.1"),-1));
        assertEquals(5,prefs.getInt(key("last"),-1));assertEquals("keep",prefs.getString("cmdt.other.notes",""));
    }
    @Test public void correctionKeepsTheFixedQueueAndReloadRestoresTheNextWrongQuestion() {
        prefs.edit().putInt(key("answer.0"),0).putInt(key("answer.3"),2).commit();
        McqReviewState.Session session=review.begin(McqReviewState.WRONG,-1,false);
        assertTrue(review.answer(session,0,1));review.visit(session,1);
        assertEquals(Arrays.asList(0,3),session.order);assertFalse(review.wrong(0));assertTrue(review.wrong(3));
        McqReviewState.Session restored=new McqReviewState(prefs,bank,PREFIX).restore();
        assertNotNull(restored);assertEquals(session.id,restored.id);assertEquals(1,restored.position);
        assertEquals(Arrays.asList(0,3),restored.order);assertEquals(1,review.visibleAnswer(restored,0));
        assertEquals(-1,review.visibleAnswer(restored,3));assertEquals(2,review.selected(3));
    }
    @Test public void cancelledRetryPreservesLatestAnswerAndPendingStateAcrossReload() {
        prefs.edit().putInt(key("answer.0"),0).commit();
        McqReviewState.Session session=review.begin(McqReviewState.ALL,0,false);
        review.retry(session,0);review.visit(session,1);
        McqReviewState.Session restored=review.restore();
        assertEquals(0,review.selected(0));assertTrue(review.wrong(0));assertEquals(-1,review.visibleAnswer(restored,0));
        review.visit(restored,0);assertTrue(review.answer(restored,0,1));assertFalse(review.wrong(0));
    }
    @Test public void importanceDoesNotDependOnAnswersAndUnmarkingCannotRemoveAnActiveQueueItem() {
        review.toggleImportant(0);review.toggleImportant(4);
        McqReviewState.Session session=review.begin(McqReviewState.IMPORTANT,-1,false);
        assertEquals(Arrays.asList(0,4),session.order);review.toggleImportant(0);review.answer(session,0,1);review.visit(session,1);
        assertEquals(Arrays.asList(0,4),session.order);assertEquals(Arrays.asList(4),review.questions(-1,McqReviewState.IMPORTANT));
        assertEquals(Arrays.asList(0,4),review.restore().order);assertEquals(-1,review.selected(4));
    }
    @Test public void filteredSessionsDoNotOverwriteNormalBankOrSetPositions() {
        prefs.edit().putInt(key("answer.0"),0).commit();
        McqReviewState.Session all=review.begin(McqReviewState.ALL,-1,false);review.visit(all,5);
        McqReviewState.Session set=review.begin(McqReviewState.ALL,1,false);review.visit(set,1);
        assertEquals(5,prefs.getInt(key("last"),-1));assertEquals(3,prefs.getInt(key("review.last.group.1"),-1));
        McqReviewState.Session wrong=review.begin(McqReviewState.WRONG,0,false);review.visit(wrong,0);
        review.toggleImportant(4);review.visit(review.begin(McqReviewState.IMPORTANT,-1,false),0);
        assertEquals(5,prefs.getInt(key("last"),-1));assertEquals(3,prefs.getInt(key("review.last.group.1"),-1));
        assertEquals(5,review.begin(McqReviewState.ALL,-1,false).position);
        assertEquals(1,review.begin(McqReviewState.ALL,1,false).position);
    }
    @Test public void oldSetEntryKeepsLastQuestionOrUsesTheFirstUnansweredQuestion() {
        prefs.edit().putInt(key("answer.0"),1).putInt(key("last"),5).commit();
        assertEquals(1,review.begin(McqReviewState.ALL,0,false).position);
        prefs.edit().putInt(key("last"),0).commit();
        assertEquals(0,review.begin(McqReviewState.ALL,0,false).position);
    }
    @Test public void unansweredQuestionsAreNotWrongAndAnIncompleteResultCanResume() {
        prefs.edit().putInt(key("answer.0"),0).putInt(key("answer.3"),2).putInt(key("answer.4"),99).commit();
        McqReviewState.Session session=review.begin(McqReviewState.WRONG,-1,false);
        review.answer(session,0,1);review.finish(session);
        assertTrue(review.restore().finished);assertEquals(1,review.unanswered(session,session.order));
        assertEquals(Arrays.asList(3),review.questions(-1,McqReviewState.WRONG));assertFalse(review.wrong(4));
        review.visit(session,1);assertFalse(review.restore().finished);assertEquals(-1,review.visibleAnswer(session,3));
    }
    @Test public void accountAndBankPrefixesKeepResultsMarkersAndSessionsIndependent() {
        prefs.edit().putInt(key("answer.0"),0).commit();review.toggleImportant(0);review.begin(McqReviewState.WRONG,-1,false);
        for(String prefix:new String[]{"cmdt."+"b".repeat(32)+".mcq.cardio.v1.","cmdt."+"a".repeat(32)+".mcq.pulmonology.v1."}) {
            McqReviewState other=new McqReviewState(prefs,bank,prefix);
            assertEquals(-1,other.selected(0));assertFalse(other.important(0));assertNull(other.restore());
        }
        assertTrue(review.wrong(0));assertTrue(review.important(0));assertNotNull(review.restore());
    }
    @Test public void malformedSessionCannotEscapeItsSetOrRemoveLegacyResults() {
        prefs.edit().putInt(key("answer.0"),0).putBoolean(key("important.0"),true).commit();
        McqReviewState.Session good=review.begin(McqReviewState.WRONG,0,false);
        String raw=prefs.getString(key("review.session.v1"),"");
        prefs.edit().putString(key("review.session.v1"),raw.replace("\"order\":[0]","\"order\":[4]")).commit();
        assertNull(review.restore());assertTrue(review.wrong(0));assertTrue(review.important(0));
        prefs.edit().putString(key("review.session.v1"),"not json").commit();assertNull(review.restore());
        review.save(good);assertNotNull(review.restore());
    }
    @Test public void practisingACompletedSetAgainHidesAnswersWithoutClearingAnyAnswerOrMarker() {
        prefs.edit().putInt(key("answer.0"),0).putInt(key("answer.1"),1).putBoolean(key("important.1"),true).commit();
        McqReviewState.Session session=review.begin(McqReviewState.ALL,0,true);
        assertEquals(-1,review.visibleAnswer(session,0));assertEquals(-1,review.visibleAnswer(session,1));
        assertEquals(0,review.selected(0));assertEquals(1,review.selected(1));assertTrue(review.important(1));
        assertTrue(review.answer(session,0,1));review.retry(session,0);
        assertEquals(1,review.selected(0));assertEquals(-1,review.visibleAnswer(review.restore(),0));
    }
    @Test public void repeatedOrOutOfScopeSubmissionsCannotReplaceAnAnswerWithoutRetry() {
        McqReviewState.Session session=review.begin(McqReviewState.ALL,0,false);
        assertTrue(review.answer(session,0,0));assertFalse(review.answer(session,0,1));assertEquals(0,review.selected(0));
        assertFalse(review.answer(session,4,1));assertEquals(-1,review.selected(4));
        assertFalse(review.answer(session,-1,1));assertFalse(review.answer(session,1,4));
        review.retry(session,0);assertTrue(review.answer(session,0,1));assertEquals(1,review.selected(0));
    }
    @Test public void allSixteenCmdtBanksAndTheir192SetsUseTheSameReviewRules()throws Exception {
        int banks=0,sets=0,questions=0;
        for(CmdtMcqBank.Subject subject:CmdtMcqBank.Subject.values()) {
            CmdtMcqBank content=CmdtMcqBank.install(context,"c".repeat(32),subject,CmdtQuizTestData.bank(subject));
            McqReviewState bankReview=new McqReviewState(prefs,content,"cmdt."+"c".repeat(32)+".mcq."+subject.prefs+".v1.");
            banks++;sets+=content.groupCount();questions+=content.count();
            for(int group=0;group<content.groupCount();group++) {
                List<Integer> ids=bankReview.questions(group,McqReviewState.ALL);assertEquals(25,ids.size());
                assertEquals(group*25,(int)ids.get(0));assertEquals(group*25+24,(int)ids.get(24));
                McqReviewState.Session session=bankReview.begin(McqReviewState.ALL,group,false);
                bankReview.answer(session,ids.get(0),0);bankReview.toggleImportant(ids.get(0));
                assertEquals(Arrays.asList(ids.get(0)),bankReview.begin(McqReviewState.WRONG,group,false).order);
                assertEquals(Arrays.asList(ids.get(0)),bankReview.begin(McqReviewState.IMPORTANT,group,false).order);
            }
        }
        assertEquals(16,banks);assertEquals(192,sets);assertEquals(4800,questions);
    }
    @Test public void emptySelectionsLeaveTheExistingActiveSessionAndResultsIntact() {
        McqReviewState.Session session=review.begin(McqReviewState.ALL,0,false);review.answer(session,0,1);
        assertNull(review.begin(McqReviewState.WRONG,0,false));assertNull(review.begin(McqReviewState.IMPORTANT,0,false));
        assertNull(review.begin(McqReviewState.ALL,99,false));assertNull(review.begin("Unknown",0,false));
        assertEquals(session.id,review.restore().id);assertEquals(1,review.selected(0));
    }
}
