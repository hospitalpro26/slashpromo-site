package com.slashpromo.app;

import android.app.Activity;
import android.app.Application;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static com.slashpromo.app.RecallReview.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=Application.class)
public class RecallReviewTest {
    private ActivityController<Activity> controller;
    private Activity activity;
    private RecallReview state;
    private boolean allowed;

    @Before public void start(){
        controller=Robolectric.buildActivity(Activity.class).setup();
        activity=controller.get();
        activity.getSharedPreferences("recall.v1.member.book",0).edit().clear().commit();
        allowed=true;
        state=new RecallReview(activity,"member","book",()->allowed);
    }

    @After public void stop(){controller.pause().stop().destroy();}

    private static TextView text(View view,String title) {
        if(view==null || view.getVisibility()!=View.VISIBLE)return null;
        if(view instanceof TextView&&title.contentEquals(((TextView)view).getText()))return (TextView)view;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){
                TextView found=text(group.getChildAt(i),title);
                if(found!=null)return found;
            }
        }
        return null;
    }

    @Test public void selfRatingAndImportancePersistIndependentlyAcrossReopen(){
        state.toggle("x",AGAIN);
        state.toggle("x",IMPORTANT);
        assertEquals(AGAIN|IMPORTANT,state.flags("x"));
        state.toggle("x",KNOWN);
        RecallReview next=new RecallReview(activity,"member","book",()->true);
        assertEquals(KNOWN|IMPORTANT,next.flags("x"));
        assertTrue(next.select(AGAIN,id->id).isEmpty());
        assertEquals(Collections.singletonList("x"),next.select(IMPORTANT,id->id));
        next.toggle("x",IMPORTANT);
        assertEquals(KNOWN,state.flags("x"));
        next.toggle("x",KNOWN);
        assertEquals(0,state.flags("x"));
    }

    @Test public void accountCollectionAndStaleScreenCannotChangeAnotherSession(){
        LinearLayout row=OwnerUi.column(activity);
        state.controls(row,"q");
        text(row,"Needs revision").performClick();
        assertEquals(AGAIN,state.flags("q"));
        assertEquals(0,new RecallReview(activity,"another","book",()->true).flags("q"));
        assertEquals(0,new RecallReview(activity,"member","other",()->true).flags("q"));
        allowed=false;
        text(row,"Important").performClick();
        text(row,"Recalled correctly").performClick();
        assertEquals(AGAIN,state.flags("q"));
    }

    @Test public void focusedSessionKeepsItsOrderAndResumeWhenMarksChange(){
        state.toggle("first",AGAIN);state.toggle("second",AGAIN);
        List<String> ids=state.select(AGAIN,id->id);
        Focus focus=new Focus(ids,AGAIN,0);
        LinearLayout panel=OwnerUi.column(activity);
        AtomicReference<Focus> opened=new AtomicReference<>();
        state.navigation(panel,focus,opened::set,()->{});
        state.toggle("first",KNOWN);
        text(panel,"Next").performClick();
        assertEquals("second",opened.get().id());
        assertEquals("second",activity.getSharedPreferences("recall.v1.member.book",0)
                .getString("last."+AGAIN,""));
        assertEquals(Collections.singletonList("second"),state.select(AGAIN,id->id));
        opened.set(null);
        allowed=false;
        text(panel,"Next").performClick();
        assertNull(opened.get());
    }

    @Test public void promptKeysFollowStationIdsAndRejectRemovedQuestions()throws Exception{
        JSONObject a=TipsStationViewTest.fixture().put("id","a.12");
        JSONObject b=TipsStationViewTest.fixture().put("id","b");
        JSONArray stations=new JSONArray().put(b).put(a);
        assertArrayEquals(new int[]{1,2},find(stations,prompt(a,2)));
        assertNull(find(stations,"b.-1"));
        assertNull(find(stations,"gone.1"));
        assertNull(find(stations,"a.12.3"));
        assertNull(find(stations,"a.12.bad"));
        state.toggle("gone.1",IMPORTANT);state.toggle("b.2",IMPORTANT);
        assertEquals(Collections.singletonList("b.2"),state.select(IMPORTANT,id->describe(stations,id)));
    }

    @Test public void focusedTipsPromptCanBeRatedWithoutShowingTheOtherQuestions()throws Exception{
        JSONObject station=TipsStationViewTest.fixture().put("id","s");
        state.toggle("s.1",AGAIN);
        Focus focus=new Focus(Arrays.asList("s.1","s.2"),AGAIN,0);
        AtomicReference<Focus> next=new AtomicReference<>();
        TipsStationView view=new TipsStationView(activity,station,1,p->{},()->{},()->{},
                null,null,null,state,focus,next::set,()->{});
        assertNotNull(text(view,"Synthetic question 2?"));
        assertNull(text(view,"Synthetic answer 2"));
        assertNull(text(view,"Next question"));
        text(view,"Important").performClick();
        text(view,"Reveal answer").performClick();
        assertNotNull(text(view,"Synthetic answer 2"));
        text(view,"Recalled correctly").performClick();
        assertEquals(KNOWN|IMPORTANT,state.flags("s.1"));
        text(view,"Next").performClick();
        assertEquals("s.2",next.get().id());
    }

    @Test public void shortCasePositionsOnlyOpenKnownChaptersAndLocalFragments(){
        ShortCaseBookActivity.ReadingPlace topic=new ShortCaseBookActivity.ReadingPlace(
                ShortCaseChapter.RESPIRATORY,"topic-3",520);
        assertEquals(topic.location(),ShortCaseBookActivity.ReadingPlace.recallPlace(topic.recallId()).location());
        ShortCaseBookActivity.ReadingPlace offset=new ShortCaseBookActivity.ReadingPlace(
                ShortCaseChapter.RESPIRATORY,"",513);
        assertEquals(512,ShortCaseBookActivity.ReadingPlace.recallPlace(offset.recallId()).offset);
        assertNull(ShortCaseBookActivity.ReadingPlace.recallPlace("missing.example.0"));
        assertNull(ShortCaseBookActivity.ReadingPlace.recallPlace(ShortCaseChapter.RESPIRATORY.id+".invalid/path.0"));
        assertNull(ShortCaseBookActivity.ReadingPlace.recallPlace(ShortCaseChapter.RESPIRATORY.id+"..-1"));
    }
}
