package com.slashpromo.app;

import android.app.Application;
import android.content.Context;
import android.os.Looper;
import android.view.*;
import android.widget.TextView;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, application=Application.class, shadows=DictionaryRequestsTest.Transport.class,
        instrumentedPackages={"com.slashpromo.app"})
@LooperMode(LooperMode.Mode.PAUSED)
public class DictionaryRequestsTest {
    private Context context;
    private DictionaryRequests requests;
    private static final String session="a".repeat(64);
    private static final long START=1800000000000L;

    @Implements(value=AccountClient.class,isInAndroidSdk=false)
    public static class Transport {
        static volatile String token;
        static volatile int attempts;
        static volatile boolean offline,denied;
        static volatile JSONObject last;
        @Implementation protected String session(){return token;}
        @Implementation protected AccountClient.Result request(String path,JSONObject data,String supplied)throws Exception{
            assertEquals(token,supplied);
            attempts++;
            last=data;
            if(offline)throw new IOException("Offline");
            if(denied)return new AccountClient.Result(403,new JSONObject());
            if(DictionaryRequests.SUBMIT.equals(path))
                return new AccountClient.Result(200,new JSONObject().put("accepted",true));
            if(DictionaryRequests.LIST.equals(path))
                return new AccountClient.Result(200,new JSONObject()
                        .put("counts",new JSONObject().put("new",1))
                        .put("items",new JSONArray().put(new JSONObject().put("term","sample term")
                            .put("reports",3).put("lastDay","2026-12-12"))));
            throw new AssertionError(path);
        }
    }

    @Before public void setup(){
        context=RuntimeEnvironment.getApplication();
        Transport.token=session;Transport.attempts=0;Transport.last=null;
        Transport.offline=Transport.denied=false;
        DictionaryRequests.stop(context);
        requests=new DictionaryRequests(context);
    }

    @Test public void defaultOffAndNoPartialSearchesOrPersonalFields(){
        assertFalse(requests.enabled());
        assertTrue(requests.queue("sample term",session,START).isEmpty());
        assertFalse(DictionaryRequests.eligible(false,true,"All","","abc"));
        assertFalse(DictionaryRequests.eligible(true,false,"All","","abc"));
        assertFalse(DictionaryRequests.eligible(true,true,"All","clinical","abc"));
        for(String mode:new String[]{"Saved","Recent"})assertFalse(DictionaryRequests.eligible(true,true,mode,"","abc"));
        for(String term:new String[]{"","ab","Dr Jones","1111","Name: Example","me@example.test","I have fever","patient fever","case 1234","one two three four five six"})
            assertEquals("",DictionaryRequests.clean(term));
        assertEquals("faget's sign",DictionaryRequests.clean("  Faget’s  SIGN "));
        assertTrue(DictionaryRequests.eligible(true,true,"All","","example term"));
        assertFalse(DictionaryRequests.path("/v1/dictionary/misses?term=secret"));
        requests.send(START+20000);
        assertEquals(0,Transport.attempts);
    }

    @Test public void optInUndoStopAndSwitchSignIn(){
        assertTrue(requests.start(session));
        String key=requests.queue("rare sign",session,START);
        assertFalse(key.isEmpty());
        requests.send(START+5000);
        assertTrue(requests.undo(key,START+6000));
        requests.send(START+20000);
        assertFalse(requests.queue("rare sign",session,START+30000).isEmpty());
        Transport.token="b".repeat(64);
        assertFalse(requests.enabled());
        requests.send(START+60000);
        DictionaryRequests.stop(context);
        Transport.token=session;
        assertFalse(requests.enabled());
        assertTrue(requests.start(session));
        requests.send(START+70000);
        assertEquals(0,Transport.attempts);
    }

    @Test public void offlineRetriesAreIdempotentAndContainOnlyConsentedTerms() throws Exception{
        assertTrue(requests.start(session));
        assertFalse(requests.queue("Rare Sign",session,START).isEmpty());
        assertTrue(requests.queue("rare    sign",session,START).isEmpty());
        Transport.offline=true;
        requests.send(START+20000);
        String id=Transport.last.getString("receipt");
        assertEquals(3,Transport.last.length());
        assertEquals("rare sign",Transport.last.getString("term"));
        assertEquals("misses-v1",Transport.last.getString("consent"));
        Transport.offline=false;
        new DictionaryRequests(context).send(START+40000);
        assertEquals(id,Transport.last.getString("receipt"));
        assertTrue(requests.queue("rare sign",session,START+50000).isEmpty());
        requests.send(START+60000);
        assertEquals(2,Transport.attempts);
        assertFalse(requests.queue("rare sign",session,START+DictionaryRequests.DAY).isEmpty());
        requests.send(START+10*DictionaryRequests.DAY);
        assertEquals(2,Transport.attempts);
    }

    private static boolean contains(View v,String label){
        if(v instanceof TextView && ((TextView)v).getText().toString().contains(label))return true;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++)if(contains(g.getChildAt(i),label))return true;
        }
        return false;
    }
    @Test public void ownerQueueDisplaysCountsAndHidesDataWhenAuthorizationFails() throws Exception{
        for(boolean deny:new boolean[]{false,true}){
            Transport.denied=deny;
            try(var controller=Robolectric.buildActivity(OwnerDictionaryActivity.class).setup()){
                OwnerDictionaryActivity activity=controller.get();
                ExecutorService worker=ReflectionHelpers.getField(activity,"worker");
                worker.submit(()->{}).get(5,TimeUnit.SECONDS);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                View root=activity.getWindow().getDecorView();
                assertEquals(!deny,contains(root,"sample term"));
                assertEquals(!deny,contains(root,"3 reports"));
                assertEquals(deny,contains(root,"Sign in as the owner"));
            }
        }
    }
}
