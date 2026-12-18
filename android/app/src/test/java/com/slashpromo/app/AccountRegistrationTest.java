package com.slashpromo.app;

import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, manifest=Config.NONE, application=Application.class, instrumentedPackages={"com.slashpromo.app"}, shadows=AccountRegistrationTest.Transport.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class AccountRegistrationTest {
    private ActivityController<AccountPreviewActivity> controller;

    @Implements(AccountClient.class)
    public static class Transport {
        static volatile boolean enabled;
        static volatile int submissions, policyReads;
        @Implementation protected String session(){return "";}
        @Implementation protected AccountClient.Result request(String path, JSONObject input, String token) throws Exception {
            if (path.equals("/v1/registration-policy")) {
                policyReads++;
                return new AccountClient.Result(200,new JSONObject().put("emailEnabled",enabled).put("googleEnabled",true));
            }
            if (path.equals("/v1/register")) {
                submissions++;
                return submissions==1 ? new AccountClient.Result(503,new JSONObject().put("error","Please retry"))
                        : new AccountClient.Result(202,new JSONObject().put("message","Request received for owner approval"));
            }
            throw new IllegalArgumentException(path);
        }
    }

    private void open(boolean enabled){
        Transport.enabled=enabled;Transport.policyReads=0;Transport.submissions=0;
        controller=Robolectric.buildActivity(AccountPreviewActivity.class).setup();
    }
    @After public void close(){if(controller!=null)controller.pause().stop().destroy();}
    private List<View> views(){
        List<View> list=new ArrayList<>();list.add(controller.get().getWindow().getDecorView());
        for(int i=0;i<list.size();i++)if(list.get(i) instanceof ViewGroup){
            ViewGroup group=(ViewGroup)list.get(i);
            for(int j=0;j<group.getChildCount();j++)list.add(group.getChildAt(j));
        }
        return list;
    }
    private TextView text(String value){
        for(View v:views())if(v instanceof TextView && v.getVisibility()==View.VISIBLE && value.contentEquals(((TextView)v).getText()))return (TextView)v;
        return null;
    }
    private EditText field(String hint){
        for(View v:views())if(v instanceof EditText && hint.contentEquals(((EditText)v).getHint()))return (EditText)v;
        throw new AssertionError(hint);
    }
    private void await(BooleanSupplier condition) throws Exception {
        long until=System.nanoTime()+5_000_000_000L;
        while(System.nanoTime()<until){
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if(condition.getAsBoolean())return;
            Thread.sleep(10);
        }
        fail("Expected account screen was not reached");
    }
    @Test public void examEntryOffersOnlyGoogleEvenWithManualRegistrationEnabled() {
        Transport.enabled=true;Transport.policyReads=0;
        android.content.Intent intent=new android.content.Intent(org.robolectric.RuntimeEnvironment.getApplication(),
                AccountPreviewActivity.class).putExtra("examGoogle",true);
        controller=Robolectric.buildActivity(AccountPreviewActivity.class,intent).setup();
        assertNotNull(text("Continue with Google"));
        assertNull(text("Sign in with password"));
        assertNull(text("Register with email"));
        assertEquals(0,Transport.policyReads);
    }
    @Test public void googleIsDefaultAndManualFormIsHiddenWhenOff() throws Exception {
        open(false);
        await(()->Transport.policyReads>0 && text("Continue with Google")!=null);
        assertNull(text("Register with email"));
        assertNotNull(text("Sign in with password"));
    }
    @Test public void formKeepsCredentialsOnFailureAndGoesToPasswordSignInAfterSuccess() throws Exception {
        open(true);
        await(()->text("Register with email")!=null);
        text("Register with email").performClick();
        await(()->text("Request registration")!=null);
        field("Full name").setText("Test Member");field("Email address").setText("member@example.test");
        field("City *").setText("Sukkur");
        EditText password=field("Password (12–128 characters)");
        password.setText("Synthetic password!");
        field("Confirm password").setText("Synthetic password!");
        for(View v:views())if(v instanceof CheckBox)((CheckBox)v).setChecked(true);
        text("Request registration").performClick();
        await(()->text("Please retry")!=null);
        assertEquals("Synthetic password!",password.getText().toString());
        text("Request registration").performClick();
        await(()->text("Request received for owner approval")!=null);
        assertEquals("member@example.test",field("Email address").getText().toString());
        assertNotNull(text("Sign in with password"));
        assertNull(text("Request email code"));
    }
}
