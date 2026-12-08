package com.slashpromo.app;

import android.app.Application;
import android.content.Context;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;

/** Opens the actual Davidson menus using an encrypted offline grant and synthetic local book index. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=Application.class,instrumentedPackages={"com.slashpromo.app"},
    shadows={BookOfflineAccessTest.Transport.class,BookOfflineAccessTest.DeviceKey.class,BookOfflineAccessTest.Connection.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class DavidsonOfflineUiTest {
    private File directory;
    private OxfordClinicalOffline cache;
    private ActivityController<DavidsonActivity> controller;

    @Before public void prepareOfflineBook() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        BookOfflineAccessTest.Transport.session=BookOfflineAccessTest.SESSION;
        BookOfflineAccessTest.Transport.status="approved";
        BookOfflineAccessTest.Transport.requests=0;
        BookOfflineAccessTest.Transport.fail=false;
        BookOfflineAccessTest.Transport.revision=3;
        BookOfflineAccessTest.DeviceKey.fail=false;
        BookOfflineAccessTest.Connection.connected=false;
        BookOfflineAccessTest.Connection.validated=false;
        Settings.Global.putInt(context.getContentResolver(),Settings.Global.BOOT_COUNT,8);
        context.getSystemService(android.app.job.JobScheduler.class).cancelAll();
        cache=new OxfordClinicalOffline(context,new AccountClient(context),BookEdition.DAVIDSON);
        cache.revoke();cache.accept(BookOfflineAccessTest.ACCOUNT,3,BookOfflineAccessTest.SESSION);
        directory=DavidsonBook.directory(context,BookOfflineAccessTest.ACCOUNT);
        DavidsonOfflineStateTest.deleteFixture(directory);
        DavidsonOfflineStateTest.writeFixture(directory);
    }

    @After public void cleanup(){
        if(controller!=null)controller.pause().stop().destroy();
        if(cache!=null)cache.revoke();
        DavidsonOfflineStateTest.deleteFixture(directory);
    }

    @Test public void downloadedBookAndPancreatitisMenusOpenWithNoNetworkRequests() {
        controller=Robolectric.buildActivity(DavidsonActivity.class).create().start().resume();
        DavidsonActivity activity=controller.get();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        String ready="Downloaded · Original pages and text available offline";
        assertNotNull(find(activity.root,ready));
        tap(activity,"Downloads & offline");
        assertNotNull(find(activity.root,"Read downloaded book"));
        assertNotNull(find(activity.root,ready));
        tap(activity,"Read downloaded book");
        tap(activity,"A–Z topic index");
        tap(activity,"Acute pancreatitis");
        assertNotNull(find(activity.root,ready));
        assertNotNull(find(activity.root,"Overview"));
        assertNotNull(find(activity.root,"Causes"));
        tap(activity,"Original pages");
        assertNotNull(find(activity.root,"Original · Page 850"));
        assertNotNull(find(activity.root,"Original · Page 851"));
        assertNotNull(find(activity.root,"Original · Page 852"));
        tap(activity,"Text form");
        assertNotNull(find(activity.root,"Overview"));
        assertEquals("Offline navigation must not require the approval endpoint",0,BookOfflineAccessTest.Transport.requests);
    }

    private static TextView find(View root,String label){
        if(root instanceof TextView&&label.contentEquals(((TextView)root).getText()))return (TextView)root;
        if(root instanceof ViewGroup){
            ViewGroup group=(ViewGroup)root;
            for(int i=0;i<group.getChildCount();i++){
                TextView found=find(group.getChildAt(i),label);if(found!=null)return found;
            }
        }
        return null;
    }
    private static void tap(DavidsonActivity activity,String label){
        View target=find(activity.root,label);assertNotNull("Missing control: "+label,target);
        while(!target.isClickable()&&target.getParent() instanceof View)target=(View)target.getParent();
        assertTrue("Control did not open: "+label,target.performClick());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
}
