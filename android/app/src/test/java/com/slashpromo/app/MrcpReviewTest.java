package com.slashpromo.app;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;
import static com.slashpromo.app.BookOfflineAccessTest.*;
import static com.slashpromo.app.MrcpBank.Edition.*;
import static com.slashpromo.app.MrcpReview.*;

/** Exercise the real five-option question decoder with synthetic rows only. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,manifest=Config.NONE,application=Application.class,qualifiers="w320dp-h568dp-mdpi",
    instrumentedPackages={"com.slashpromo.app"},shadows={Transport.class,DeviceKey.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class MrcpReviewTest {
    private Context context;
    private SharedPreferences prefs;
    private MrcpReview bank;
    private OxfordClinicalOffline gate;
    private ActivityController<MrcpActivity> controller;
    private View root;

    @Before public void prepare()throws Exception {
        context=RuntimeEnvironment.getApplication();
        Transport.session=SESSION;DeviceKey.fail=false;Transport.requests=0;
        gate=OxfordClinicalOffline.mrcp(context,new AccountClient(context));
        gate.revoke();gate.accept(ACCOUNT,1,SESSION);
        prefs=context.getSharedPreferences(HAEM.preferences(ACCOUNT),0);
        prefs.edit().clear().commit();
        List<MrcpBank.Question> questions=new ArrayList<>();
        for(int group=0;group<30;group++){
            JSONArray rows=new JSONArray();
            JSONObject set=new JSONObject().put("topic","Topic "+group/3).put("name","Section "+group)
                    .put("refs","example").put("ask","Choose one option").put("rows",rows);
            for(int j=0;j<10;j++) {
                int number=group*10+j+1;
                rows.put(new JSONArray().put("Option "+number).put("Scenario "+number+".")
                        .put("Explanation "+number+".").put("Clue "+number+".").put(j<5?"01234":"56789"));
            }
            for(int j=0;j<10;j++)questions.add(new MrcpBank.Question(set,j,null,false));
        }
        bank=new MrcpReview(prefs,questions,new JSONObject().put("example",
                new JSONArray().put("Synthetic reference").put("https://example.org/")));
    }
    @After public void clean(){
        if(controller!=null)controller.pause().stop().destroy();
        gate.revoke();
    }
    private void open()throws Exception {
        if(controller!=null)controller.pause().stop().destroy();
        Intent intent=new Intent(context,MrcpActivity.class).putExtra(MrcpActivity.BANK,HAEM.id);
        controller=Robolectric.buildActivity(MrcpActivity.class,intent).setup();
        MrcpActivity a=controller.get();
        ExecutorService io=ReflectionHelpers.getField(a,"io");
        io.submit(()->{}).get(15,TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        root=a.getWindow().getDecorView();
        assertNotNull(find("Download for offline practice"));
        // Inject only the decoded synthetic rows. The normal registered-account
        // gate and the activity's per-account preference selection run first.
        SharedPreferences memberPrefs=ReflectionHelpers.getField(a,"prefs");
        assertNotNull(memberPrefs);assertEquals(prefs.getAll(),memberPrefs.getAll());
        prefs=memberPrefs;
        bank=new MrcpReview(prefs,bank.questions,bank.sources);
        ReflectionHelpers.setField(a,"bank",bank);
        ReflectionHelpers.setField(a,"offline",true);
        ReflectionHelpers.callInstanceMethod(a,"dashboard");
    }
    private TextView find(String prefix){return MrcpTest.find(root,prefix);}
    private void tap(String prefix){
        TextView target=find(prefix);
        assertNotNull("Missing "+prefix,target);assertTrue("Disabled "+prefix,target.isEnabled());
        assertTrue("Not clickable "+prefix,target.performClick());
    }
    @Test public void previousVersionRetryQueueAndBookmarksResumeWithoutRevealingUnansweredCases(){
        prefs.edit().putInt("pick.9",0).putInt("pick.2",2).putBoolean("flag.9",true)
            .putString("queue","[2,9]").putInt("last",9).putBoolean("review",true)
            .putStringSet("retried",Collections.singleton("2")).commit();
        Session restored=bank.restore();
        assertNotNull(restored);assertEquals(WRONG,restored.mode);assertEquals(9,restored.id());
        assertEquals(2,bank.visible(restored,2));assertEquals(-1,bank.visible(restored,9));
        assertEquals(Arrays.asList(9),bank.select(IMPORTANT,0,""));
        assertEquals(Arrays.asList(9),bank.select(WRONG,0,""));
        assertTrue(bank.submit(restored,4));assertFalse(bank.wrong(9));assertTrue(bank.marked(9));
        assertEquals(Arrays.asList(2,9),bank.restore().queue);
    }
    @Test public void eachBankAndSetKeepsItsOwnAnswerAndImportantHistory(){
        int sets=0,cases=0;
        for(MrcpBank.Edition edition:MrcpBank.Edition.values()){
            SharedPreferences records=context.getSharedPreferences(edition.preferences(ACCOUNT),0);
            records.edit().clear().commit();
            MrcpReview study=new MrcpReview(records,bank.questions,bank.sources);
            for(int set=1;set<=30;set++){
                Session run=study.begin(ALL,set,"");sets++;cases+=run.queue.size();
                assertEquals(10,run.queue.size());assertEquals((set-1)*10,run.id());
                assertTrue(study.submit(run,1));study.toggle(run.id());
                assertEquals(Collections.singletonList(run.id()),study.select(WRONG,set,""));
                assertEquals(Collections.singletonList(run.id()),study.select(IMPORTANT,set,""));
            }
            assertEquals(30,study.select(WRONG,0,"").size());
            assertEquals(30,study.select(IMPORTANT,0,"").size());
            MrcpReview other=new MrcpReview(context.getSharedPreferences(edition.preferences("2".repeat(32)),0),bank.questions,bank.sources);
            assertTrue(other.select(WRONG,0,"").isEmpty());assertTrue(other.select(IMPORTANT,0,"").isEmpty());assertNull(other.restore());
        }
        assertEquals(300,sets);assertEquals(3000,cases);
    }
    @Test public void scopedAndFilteredPracticeLeaveOrdinaryBankPositionIntact(){
        Session all=bank.begin(ALL,0,"");bank.visit(all,219);
        Session set=bank.begin(ALL,3,"");bank.visit(set,7);assertEquals(27,set.id());bank.submit(set,1);bank.toggle(27);
        Session wrong=bank.begin(WRONG,0,"");assertEquals(27,wrong.id());
        assertEquals(-1,bank.visible(wrong,27));bank.submit(wrong,2);
        Session marked=bank.begin(IMPORTANT,0,"");assertEquals(-1,bank.visible(marked,27));
        assertEquals(219,bank.begin(ALL,0,"").id());assertEquals(27,bank.begin(ALL,3,"").id());
        assertEquals(30,bank.begin(TOPIC,0,"Topic 0").queue.size());
        assertEquals(299,bank.begin(NEW,0,"").queue.size());
    }
    @Test public void oldOrdinaryQueueStillSeedsBankPositionIfFirstActionIsFilteredPractice(){
        JSONArray all=new JSONArray();for(int i=0;i<300;i++)all.put(i);
        prefs.edit().putString("queue",all.toString()).putInt("last",173).putBoolean("flag.4",true).commit();
        assertEquals(4,bank.begin(IMPORTANT,0,"").id());
        assertEquals(173,bank.begin(ALL,0,"").id());
    }
    @Test public void damagedSessionDoesNotClearAnswersOrAllowOutOfScopeQuestions(){
        prefs.edit().putInt("pick.2",0).putBoolean("flag.2",true).putString("queue","[2]").putInt("last",2).commit();
        for(String bad:new String[]{"broken","[]","[2,2]","[2,-1]","[2,300]","[9]"}){
            prefs.edit().putString("queue",bad).commit();assertNull(bank.restore());
        }
        prefs.edit().putString("queue","[2,10]").putInt("practice.set",1).commit();
        assertNull(bank.restore());assertTrue(bank.wrong(2));assertTrue(bank.marked(2));
        assertNotNull(bank.begin(WRONG,1,""));assertNotNull(bank.restore());
    }
    @Test public void freshReplayAndPendingRetryRetainOldAnswersUntilSubmission(){
        prefs.edit().putInt("pick.0",1).putInt("pick.1",1).commit();
        Session replay=bank.begin(REPLAY,1,"");
        assertTrue(bank.wrong(0));assertEquals(-1,bank.visible(replay,0));
        bank.finish(replay,false);assertNull(bank.retryMistakes(replay));
        bank.visit(replay,0);assertTrue(bank.submit(replay,2));assertFalse(bank.submit(replay,0));
        bank.retry(replay);Session saved=bank.restore();assertEquals(-1,bank.visible(saved,0));
        assertEquals(2,bank.chosen(0));assertFalse(bank.submit(saved,5));assertTrue(bank.submit(saved,0));assertFalse(bank.wrong(0));
    }
    @Test public void numberedSetResultsIncludeChosenCorrectAndAllFiveExplanations()throws Exception{
        open();tap("Choose a 10-question set");tap("Set 1  ·");tap("Start all questions");
        for(int j=0;j<10;j++){
            assertNotNull(find("Scenario "+(j+1)+"."));
            assertNull(find("Explanation "));assertNull(find("Clue "));
            if(j==0)tap("☆  Mark important");
            int choice=j==0||j==9?1:j%5;
            tap((char)('A'+choice)+"    Option ");tap("Check answer");
            if(j<9)tap("Next question");
        }
        tap("Finish set");assertNotNull(find("8 correct  ·  2 wrong  ·  0 unanswered"));
        assertNotNull(find("Scenario 1."));assertNotNull(find("Scenario 10."));assertNull(find("Scenario 2."));
        assertNotNull(find("Your answer: B. Option 2"));assertNotNull(find("Correct answer: A. Option 1"));
        tap("Review question and explanation");assertNotNull(find("Explanation 1."));
        for(int i=1;i<=5;i++)assertNotNull(find("Clue "+i+"."));
        tap("Back to review");tap("Retry these mistakes");assertNull(find("Explanation 1."));
        tap("A    Option 1");tap("Check answer");tap("Next question");assertNotNull(find("Scenario 10."));
        open();tap("Resume question 10");assertNull(find("Explanation 10."));
        tap("E    Option 10");tap("Check answer");tap("Finish set");
        assertNotNull(find("2 correct  ·  0 wrong  ·  0 unanswered"));assertTrue(bank.marked(0));
        assertTrue(bank.select(WRONG,0,"").isEmpty());assertEquals(0,Transport.requests);
    }
    @Test public void importantQueueIsFixedAndCorrectingAnAnswerDoesNotRemoveItsMark()throws Exception{
        prefs.edit().putInt("pick.0",1).putBoolean("flag.0",true).putBoolean("flag.10",true).commit();
        open();tap("Important questions");assertNull(find("Explanation "));
        tap("A    Option 1");tap("Check answer");assertTrue(bank.marked(0));assertFalse(bank.wrong(0));
        tap("★  Important");tap("Next question");assertNotNull(find("Scenario 11."));
        open();tap("Resume question 11");tap("‹  Previous question");assertNotNull(find("Explanation 1."));
        tap("Review this practice");assertNotNull(find("1 correct  ·  0 wrong  ·  1 unanswered"));
        tap("Continue unanswered questions");assertNotNull(find("Scenario 11."));
        assertFalse(bank.marked(0));assertTrue(bank.marked(10));
    }
    @Test public void skippedRetryDoesNotShowTheOldMistakeInCurrentResultsButKeepsTheWrongList()throws Exception{
        prefs.edit().putInt("pick.0",1).commit();
        open();tap("Previous wrong questions");tap("Finish set");
        assertNotNull(find("0 correct  ·  0 wrong  ·  1 unanswered"));
        assertNull(find("Scenario 1."));assertNull(find("Your answer: "));
        tap("Practice choices");tap("View wrong questions");assertNotNull(find("Scenario 1."));
        tap("Review question and explanation");assertNotNull(find("Explanation 1."));
        controller.get().onBackPressed();assertNotNull(find("Your answer: B. Option 2"));
        open();tap("View saved results");assertNotNull(find("0 correct  ·  0 wrong  ·  1 unanswered"));
        assertEquals(1,bank.chosen(0));
    }
    @Test public void wholeBankShowsPerSetResultsBeforeAdvancingAndPreservesThemOnReopen()throws Exception{
        open();tap("Start all questions");tap("B    Option 2");tap("Check answer");
        for(int j=0;j<9;j++)tap("Next question");
        tap("Set results");assertNotNull(find("0 correct  ·  1 wrong  ·  9 unanswered"));
        open();tap("View saved results");tap("Continue to the next set");
        assertNotNull(find("Scenario 11."));assertEquals(10,prefs.getInt("last",-1));
    }
    @Test public void staleScreenAndChangedAccountCannotSubmitOrBookmark()throws Exception{
        open();tap("Start all questions");tap("B    Option 2");
        TextView submit=find("Check answer"),mark=find("☆  Mark important");
        tap("Next question");submit.performClick();mark.performClick();
        assertEquals(-1,bank.chosen(0));assertFalse(bank.marked(0));
        tap("A    Option 1");submit=find("Check answer");mark=find("☆  Mark important");
        Transport.session="b".repeat(64);
        submit.performClick();mark.performClick();
        assertNotNull(find("Registration required"));assertNull(find("Scenario "));
        assertEquals(-1,bank.chosen(1));assertFalse(bank.marked(1));
    }
}
