package com.slashpromo.app;

import android.app.Application;
import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,manifest=Config.NONE,application=Application.class,
        qualifiers="w320dp-h568dp-mdpi",shadows=HomeDashboardTest.DeviceLock.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class SmartStudyCentreTest {
    private ActivityController<LibraryActivity> controller;
    private LibraryActivity activity;
    private SharedPreferences prefs;
    @Before public void setup() {
        controller=Robolectric.buildActivity(LibraryActivity.class).create().start().resume();
        activity=controller.get();prefs=activity.getPreferences(0);
        prefs.edit().putBoolean("onlineAccount.promptSeen",true).apply();
        AppLockTest.unlock(controller);
    }
    @After public void stop() { controller.pause().stop().destroy(); }
    private View find(View view,String name) {
        if(view.getVisibility()!=View.VISIBLE)return null;
        if(view instanceof TextView && name.contentEquals(((TextView)view).getText()))return view;
        if(view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++) {
                View match=find(group.getChildAt(i),name);
                if(match!=null)return match;
            }
        }
        return null;
    }
    private View find(String name){return find(activity.findViewById(android.R.id.content),name);}
    private void tap(String name) {
        View view=find(name);
        assertNotNull(name,view);
        while(!view.isClickable() && view.getParent() instanceof View)view=(View)view.getParent();
        assertTrue(name,view.performClick());
    }
    @Test public void emptyVisitDoesNotPreventBackupRestore() {
        tap("Smart Study Centre");
        assertNotNull(find("Create flashcard"));
        assertFalse(prefs.contains(PersonalDeck.KEY));
    }
    @Test public void personalReviewRevealsOnDemandAndSearchDoesNotExposeLockedBooks() throws Exception {
        prefs.edit().putString(PersonalDeck.KEY,"[{\"topic\":\"ECG\",\"question\":\"Front\",\"answer\":\"Back of card\"}]").apply();
        tap("Smart Study Centre");tap("Review due cards");
        assertNotNull(find("Front"));assertNull(find("Back of card"));
        tap("Find related material · ECG");
        assertNotNull(find("Search Medical Dictionary"));
        assertNull(find("Search Davidson’s Medicine"));
        assertNull(find("Search Oxford Clinical Medicine"));
        assertNull(find("Search original CMDT"));
        assertNull(find("Search treatment summaries"));
        tap("← Study");
        tap("Reveal answer");assertNotNull(find("Back of card"));
        tap("Good\n1 day");
        assertEquals(1,new PersonalDeck(prefs.getString(PersonalDeck.KEY,"[]")).reviews(0));
        assertNotNull(find("All caught up"));
    }
}
