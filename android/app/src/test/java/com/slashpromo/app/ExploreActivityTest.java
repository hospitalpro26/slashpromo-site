package com.slashpromo.app;

import android.app.Application;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.view.WindowManager;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,manifest=Config.NONE,application=Application.class,qualifiers="w320dp-h568dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class ExploreActivityTest {
    private boolean label(View v,String title){
        if(v instanceof TextView&&title.contentEquals(((TextView)v).getText()))return true;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++)if(label(g.getChildAt(i),title))return true;
        }
        return false;
    }
    @Test public void signedOutMembersStayInsideTheApp(){
        var c=Robolectric.buildActivity(ExploreActivity.class).create().start().resume();
        ExploreActivity a=c.get();
        assertTrue(label(a.body,"Open my account"));
        assertNull(Shadows.shadowOf(a).getNextStartedActivity());
        assertTrue((a.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE)!=0);
        a.onBackPressed();assertTrue(a.isFinishing());c.pause().stop().destroy();
    }
    @Test public void nativeTilesFollowPermissionsAndBackStaysInTheSameActivity(){
        var c=Robolectric.buildActivity(ExploreActivity.class).create().start().resume();
        ExploreActivity a=c.get();
        JSONObject state=a.obj("user",a.obj("owner",false,"name","Ali"),"access",a.obj("chat",true,"jobs",true,"market",true,"med",true));
        a.showHub(state);
        for(String name:new String[]{"Community chat","Private messages","Study groups","Marketplace","Jobs & residency","MedConnect"})
            assertTrue(name,label(a.body,name));
        assertFalse(label(a.body,"Explore more settings"));
        a.page("Study groups",()->a.showHub(state));
        assertFalse(label(a.body,"Marketplace"));
        a.onBackPressed();
        assertFalse(a.isFinishing());assertTrue(label(a.body,"Marketplace"));
        a.showHub(a.obj("user",a.obj("owner",true),"access",a.obj("chat",false,"market",false)));
        assertTrue(label(a.body,"Explore more settings"));
        assertFalse(label(a.body,"Community chat"));assertFalse(label(a.body,"Marketplace"));
        assertNull(Shadows.shadowOf(a).getNextStartedActivity());
        c.pause().stop().destroy();
    }
}
