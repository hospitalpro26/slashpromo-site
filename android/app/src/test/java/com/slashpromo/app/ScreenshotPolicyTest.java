package com.slashpromo.app;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.Window;
import android.view.WindowManager;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class)
public class ScreenshotPolicyTest {
    private Context app;
    private SharedPreferences account;
    private ActivityController<Activity> host;
    private Window window;

    @Before public void setup(){
        app=RuntimeEnvironment.getApplication();
        account=app.getSharedPreferences(AccountClient.ACCOUNT_PREFS,Context.MODE_PRIVATE);
        account.edit().clear().putString("session","synthetic").commit();
        ScreenshotPolicy.save(app,false);
        host=Robolectric.buildActivity(Activity.class).setup();
        window=host.get().getWindow();
        ScreenshotPolicy.apply(app,window);
    }
    @After public void close(){
        account.edit().clear().commit();
        host.close();
    }
    private boolean blocked(){
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        return (window.getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE)!=0;
    }
    private AccountClient.Result policy(boolean global,boolean allowed)throws Exception{
        return new AccountClient.Result(200,new JSONObject().put("allowScreenshots",global).put("memberAllowed",allowed));
    }
    private void receive(AccountClient.Result r){
        ScreenshotPolicy.received(app,r,true,ScreenshotPolicy.revision());
    }
    @Test public void signedInExceptionSurvivesOfflineButNeverFollowsLogout()throws Exception{
        assertTrue(blocked());
        receive(policy(false,true));
        assertFalse(blocked());
        receive(new AccountClient.Result(503,new JSONObject()));
        assertFalse(blocked());
        long old=ScreenshotPolicy.revision();
        new AccountClient(app).clearSession();
        assertTrue(blocked());
        assertFalse(account.contains(ScreenshotPolicy.GRANT));
        account.edit().putString("session","next").commit();
        ScreenshotPolicy.received(app,policy(false,true),true,old);
        assertTrue(blocked());
    }
    @Test public void globalAndPersonalPermissionsStayIndependent()throws Exception{
        receive(policy(true,false));assertFalse(blocked());
        receive(policy(false,false));assertTrue(blocked());
        receive(policy(false,true));assertFalse(blocked());
        ScreenshotPolicy.save(app,false);assertFalse(blocked());
        receive(policy(false,false));assertTrue(blocked());
        receive(policy(false,true));assertFalse(blocked());
        receive(new AccountClient.Result(401,new JSONObject()));assertTrue(blocked());
        receive(policy(false,true));assertFalse(blocked());
        receive(new AccountClient.Result(403,new JSONObject()));assertTrue(blocked());
    }
    @Test public void privateWindowsAlwaysStaySecure()throws Exception{
        ScreenshotPolicy.protectPrivateWindow(app,window);
        receive(policy(true,true));
        ScreenshotPolicy.apply(app,window);
        assertTrue(blocked());
        receive(policy(false,true));assertTrue(blocked());
    }
}
