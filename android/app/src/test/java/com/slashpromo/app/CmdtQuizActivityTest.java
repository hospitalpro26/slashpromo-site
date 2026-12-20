package com.slashpromo.app;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;

/** Real activity navigation with synthetic downloaded banks and an offline exam grant. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=Application.class,instrumentedPackages={"com.slashpromo.app"},
        shadows={BookOfflineAccessTest.Transport.class,BookOfflineAccessTest.DeviceKey.class,BookOfflineAccessTest.Connection.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class CmdtQuizActivityTest {
    private ActivityController<CmdtActivity> controller;
    private CmdtActivity activity;
    private SharedPreferences prefs;
    private static final CmdtMcqBank.Subject CARDIO=CmdtMcqBank.Subject.CARDIO;
    private static final String PREFIX="cmdt."+BookOfflineAccessTest.ACCOUNT+".mcq.cardio.v1.";
    @Before public void prepare()throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        BookOfflineAccessTest.Transport.session=BookOfflineAccessTest.SESSION;
        BookOfflineAccessTest.Transport.requests=0;BookOfflineAccessTest.Transport.fail=false;
        BookOfflineAccessTest.Transport.status="approved";BookOfflineAccessTest.Transport.revision=3;
        BookOfflineAccessTest.DeviceKey.fail=false;
        BookOfflineAccessTest.Connection.connected=BookOfflineAccessTest.Connection.validated=false;
        ExamAccessTestSupport.revoke(context);
        ExamAccessTestSupport.grant(context,BookOfflineAccessTest.ACCOUNT,BookOfflineAccessTest.SESSION,
                ExamAccessTestSupport.policy(2,false,false));
        CmdtMcqBank.install(context,BookOfflineAccessTest.ACCOUNT,CARDIO,CmdtQuizTestData.bank(CARDIO));
        CmdtMcqBank.install(context,BookOfflineAccessTest.ACCOUNT,CmdtMcqBank.Subject.LUNG,CmdtQuizTestData.bank(CmdtMcqBank.Subject.LUNG));
        open(null);prefs=activity.getPreferences(0);prefs.edit().clear().commit();
    }
    @After public void close() {
        if(controller!=null)controller.pause().stop().destroy();
        ExamAccessTestSupport.revoke(RuntimeEnvironment.getApplication());
    }
    private void open(Bundle saved) {
        controller=Robolectric.buildActivity(CmdtActivity.class);
        activity=controller.create(saved).start().resume().get();
    }
    private void recreate() {
        Bundle saved=new Bundle();controller.pause().saveInstanceState(saved).stop().destroy();controller=null;
        open(saved);prefs=activity.getPreferences(0);
    }
    private TextView text(String value){return text(activity.root,value);}
    private static TextView text(View view,String value) {
        if(view==null||view.getVisibility()!=View.VISIBLE)return null;
        if(view instanceof TextView&&value.contentEquals(((TextView)view).getText()))return (TextView)view;
        if(view instanceof ViewGroup)for(int n=0;n<((ViewGroup)view).getChildCount();n++){
            TextView found=text(((ViewGroup)view).getChildAt(n),value);if(found!=null)return found;
        }
        return null;
    }
    private void tap(String value) {
        View view=text(value);assertNotNull("Missing action: "+value,view);
        while(view!=null&&!view.isClickable())view=view.getParent() instanceof View?(View)view.getParent():null;
        assertNotNull("Action is not clickable: "+value,view);assertTrue(view.performClick());
    }
    private void set(int group){tap(CARDIO.label+" MCQs · 300");tap("Synthetic set "+(group+1));}
    private String stem(int id){return CmdtQuizTestData.stem(CARDIO,id);}
    @Test public void finishingASetShowsExactlyItsWrongQuestionsAndRetryCorrectsOnlyThose() {
        set(0);tap("Start all questions");
        for(int n=0;n<25;n++) {
            assertNotNull(text(stem(n+1)));
            if(n==1)tap("☆ Mark important");
            tap(n==1||n==3?"A. One":"B. Two");
            if(n<24)tap("Next question");
        }
        tap("Results");
        assertNotNull(text("23 correct · 2 wrong · 0 unanswered"));
        assertNotNull(text(stem(2)));assertNotNull(text(stem(4)));assertNull(text(stem(1)));
        tap(stem(2));assertNotNull(text("Your answer · A. One"));assertNotNull(text("Correct answer · B. Two"));
        assertNotNull(text("Synthetic explanation 2"));assertNull(text("Read CMDT p. "+CARDIO.first));
        tap("Back to wrong questions");tap("Practise previous wrong questions · 2");
        assertNotNull(text(stem(2)));assertNull(text("Synthetic explanation 2"));assertEquals(0,prefs.getInt(PREFIX+"answer.1",-1));
        tap("B. Two");tap("Next question");assertNotNull(text(stem(4)));tap("B. Two");tap("Results");
        assertNotNull(text("2 correct · 0 wrong · 0 unanswered"));assertNotNull(text("No recorded wrong answers in this selection."));
        assertTrue(prefs.getBoolean(PREFIX+"important.1",false));
        tap("Choose questions");tap("Practise all again");
        assertNotNull(text(stem(1)));assertNull(text("Synthetic explanation 1"));
        assertEquals(1,prefs.getInt(PREFIX+"answer.0",-1));assertTrue(prefs.getBoolean(PREFIX+"important.1",false));
    }
    @Test public void filteredOfflineSessionSurvivesActivityRecreationWithoutChangingTheNormalCursor() {
        prefs.edit().putInt(PREFIX+"answer.0",0).putInt(PREFIX+"answer.1",2).putInt(PREFIX+"last",24)
                .putString("cmdt.unrelated.note","keep").commit();
        set(0);tap("Previous wrong questions · 2");
        tap("B. Two");tap("Next question");tap("☆ Mark important");
        View oldAnswer=text("A. One");recreate();
        assertNotNull(text(stem(2)));assertNull(text("Synthetic explanation 2"));
        assertEquals(2,prefs.getInt(PREFIX+"answer.1",-1));assertEquals(24,prefs.getInt(PREFIX+"last",-1));
        oldAnswer.performClick();assertEquals(2,prefs.getInt(PREFIX+"answer.1",-1));
        tap("B. Two");tap("Results");assertNotNull(text("2 correct · 0 wrong · 0 unanswered"));
        assertTrue(prefs.getBoolean(PREFIX+"important.1",false));assertEquals("keep",prefs.getString("cmdt.unrelated.note",""));
        assertEquals(0,BookOfflineAccessTest.Transport.requests);
    }
    @Test public void abandonedRetryKeepsPreviousMistakeAndResultsDistinguishSkippedQuestions() {
        prefs.edit().putInt(PREFIX+"answer.0",0).putInt(PREFIX+"last",0).commit();
        set(0);tap("Continue all questions");tap("Try again");
        assertEquals(0,prefs.getInt(PREFIX+"answer.0",-1));assertNull(text("Synthetic explanation 1"));
        tap("View session results");assertNotNull(text("0 correct · 0 wrong · 25 unanswered"));
        assertNotNull(text(stem(1)));assertNull(text(stem(2)));
        tap("Choose questions");tap("Resume session · Set 1 · All · 1/25");
        assertNull(text("Synthetic explanation 1"));assertEquals(0,prefs.getInt(PREFIX+"answer.0",-1));
        tap("B. Two");tap("View session results");
        assertNotNull(text("1 correct · 0 wrong · 24 unanswered"));assertNotNull(text("No recorded wrong answers in this selection."));
    }
    @Test public void wholeBankImportantPracticeKeepsItsQueueWhenAQuestionIsUnmarked() {
        prefs.edit().putBoolean(PREFIX+"important.0",true).putBoolean(PREFIX+"important.25",true).putInt(PREFIX+"last",7).commit();
        tap(CARDIO.label+" MCQs · 300");tap("Important questions · 2");
        tap("★ Important · tap to remove");tap("B. Two");tap("Set results");
        assertNotNull(text("Set 1 · Results"));tap("Continue next set");
        assertNotNull(text(stem(26)));assertNotNull(text("Important · 2 of 2 in this session"));
        recreate();assertNotNull(text(stem(26)));tap("B. Two");tap("Results");
        assertNotNull(text("2 correct · 0 wrong · 0 unanswered"));
        assertFalse(prefs.getBoolean(PREFIX+"important.0",true));assertTrue(prefs.getBoolean(PREFIX+"important.25",false));
        assertEquals(7,prefs.getInt(PREFIX+"last",-1));
    }
    @Test public void newSectionRestrictionBlocksStaleAnswerMarkerAndSavedReviewRoutes()throws Exception {
        set(0);tap("Start all questions");View answer=text("A. One"),mark=text("☆ Mark important");
        ExamAccessTestSupport.grant(activity,BookOfflineAccessTest.ACCOUNT,BookOfflineAccessTest.SESSION,
                ExamAccessTestSupport.policy(3,false,false,"cmdt-2026"));
        assertTrue(ExamAccess.approved(activity));assertFalse(ExamPolicy.allowed(activity,"cmdt-2026"));
        answer.performClick();mark.performClick();
        assertFalse(prefs.contains(PREFIX+"answer.0"));assertFalse(prefs.getBoolean(PREFIX+"important.0",false));
        Bundle review=new Bundle();review.putString("view","mcq-review");review.putString("bank",CARDIO.slug);review.putInt("id",0);
        activity.showQuizRoute(review);
        assertNull(text(stem(1)));assertNotNull(text("Check section access"));
        assertNotNull(CmdtMcqBank.load(activity,BookOfflineAccessTest.ACCOUNT,CARDIO));
    }
    @Test public void banksAndMembersCannotSeeEachOthersWrongOrImportantQuestions()throws Exception {
        prefs.edit().putInt(PREFIX+"answer.0",0).putBoolean(PREFIX+"important.0",true).commit();
        set(0);tap("Previous wrong questions · 1");View oldAnswer=text("A. One");
        activity.onBackPressed();activity.onBackPressed();activity.onBackPressed();
        tap(CmdtMcqBank.Subject.LUNG.label+" MCQs · 300");
        assertNotNull(text("0 of 300 answered"));assertNotNull(text("0 correct · 0 wrong · 0 important"));
        String other="2".repeat(32),session="c".repeat(64);
        BookOfflineAccessTest.Transport.session=session;
        ExamAccessTestSupport.grant(activity,other,session,ExamAccessTestSupport.policy(3,false,false));activity.refresh();
        oldAnswer.performClick();assertEquals(0,prefs.getInt(PREFIX+"answer.0",-1));
        tap(CARDIO.label+" MCQs · 300");assertNotNull(text("Download 300 MCQs"));assertNull(text(stem(1)));
        assertFalse(prefs.contains("cmdt."+other+".mcq.cardio.v1.answer.0"));
    }
    @Test public void olderSavedQuestionRouteStillOpensTheSameSetAndRecordedAnswer() {
        prefs.edit().putInt(PREFIX+"answer.37",1).putInt(PREFIX+"last",37).commit();
        Bundle old=new Bundle();old.putString("view","mcq");old.putString("bank",CARDIO.slug);old.putInt("id",37);
        activity.showQuizRoute(old);
        assertNotNull(text(stem(38)));assertNotNull(text("Question 13 of 25 · Bank 38 of 300"));
        assertNotNull(text("Correct · B. Two"));assertEquals(1,prefs.getInt(PREFIX+"answer.37",-1));
        recreate();assertNotNull(text(stem(38)));assertNotNull(text("Correct · B. Two"));
        activity.onBackPressed();assertNotNull(text("Set 2 · 25 questions"));
    }
}
