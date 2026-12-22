package com.slashpromo.app;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.Shadows;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, application=Application.class, instrumentedPackages={"com.slashpromo.app"}, shadows={HomeDashboardTest.DeviceLock.class,
    BookOfflineAccessTest.Transport.class,BookOfflineAccessTest.DeviceKey.class,BookOfflineAccessTest.Connection.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class TipsLibraryNavigationTest {
    @Test public void sectionAndSavedResumeAlwaysRouteThroughApprovalActivity() throws Exception {
        BookOfflineAccessTest.Transport.session=BookOfflineAccessTest.SESSION;
        BookOfflineAccessTest.DeviceKey.fail=false;
        BookOfflineAccessTest.Connection.connected=BookOfflineAccessTest.Connection.validated=false;
        var context=org.robolectric.RuntimeEnvironment.getApplication();
        ExamAccessTestSupport.grant(context);
        var controller=Robolectric.buildActivity(LibraryActivity.class).create().start().resume();
        LibraryActivity activity=controller.get();
        try {
            AppLockTest.unlock(controller);
            var preferences=activity.getPreferences(0);
            preferences.edit().putString("study.legacy.bookmarks","7,12").commit();
            var menu=LibraryActivity.class.getDeclaredMethod("tipsMenu"); menu.setAccessible(true); menu.invoke(activity);
            Intent opened=Shadows.shadowOf(activity).getNextStartedActivity();
            assertEquals(TipsActivity.class.getName(),opened.getComponent().getClassName());
            assertEquals("menu",opened.getStringExtra("tips.mode"));
            var system=LibraryActivity.class.getDeclaredMethod("tipsSystem",ToacsCategory.class);
            system.setAccessible(true);system.invoke(activity,ToacsCategory.TIPS_NEPHROLOGY);
            opened=Shadows.shadowOf(activity).getNextStartedActivity();
            assertEquals(TipsActivity.class.getName(),opened.getComponent().getClassName());
            assertEquals("tipsnephrology",opened.getStringExtra("tips.section"));
            preferences.edit().putString(TipsActivity.RESUME+"section","tipsnephrology")
                .putString(TipsActivity.RESUME+"id","tips-nephrology-02").putInt(TipsActivity.RESUME+"question",2).commit();
            var resume=LibraryActivity.class.getDeclaredMethod("resumeStation",ToacsCategory.class,String.class);resume.setAccessible(true);resume.invoke(activity,ToacsCategory.TIPS_NEPHROLOGY,"tips-nephrology-02");
            opened=Shadows.shadowOf(activity).getNextStartedActivity();
            assertEquals(TipsActivity.class.getName(),opened.getComponent().getClassName());
            assertEquals("tips-nephrology-02",opened.getStringExtra("tips.station"));
            assertEquals(-1,opened.getIntExtra("tips.question",99));
            system.invoke(activity,ToacsCategory.TIPS_EMERGENCIES);
            opened=Shadows.shadowOf(activity).getNextStartedActivity();
            assertEquals(TipsActivity.class.getName(),opened.getComponent().getClassName());
            assertEquals("tipsemergencies",opened.getStringExtra("tips.section"));
            preferences.edit().putString(TipsActivity.RESUME+"section","tipsemergencies")
                .putString(TipsActivity.RESUME+"id","tips-emergencies-05").putInt(TipsActivity.RESUME+"question",2).commit();
            resume.invoke(activity,ToacsCategory.TIPS_EMERGENCIES,"tips-emergencies-05");
            opened=Shadows.shadowOf(activity).getNextStartedActivity();
            assertEquals(TipsActivity.class.getName(),opened.getComponent().getClassName());
            assertEquals("tips-emergencies-05",opened.getStringExtra("tips.station"));
            assertEquals(-1,opened.getIntExtra("tips.question",99));
            system.invoke(activity,ToacsCategory.TIPS_MISCELLANEOUS);
            opened=Shadows.shadowOf(activity).getNextStartedActivity();
            assertEquals(TipsActivity.class.getName(),opened.getComponent().getClassName());
            assertEquals("tipsmiscellaneous",opened.getStringExtra("tips.section"));
            assertEquals("toacs-tips",ToacsCategory.TIPS_MISCELLANEOUS.examSection());
            assertEquals(5,ToacsCategory.TIPS_MISCELLANEOUS.bundledStationCount);
            system.invoke(activity,ToacsCategory.TIPS_ECG);
            opened=Shadows.shadowOf(activity).getNextStartedActivity();
            assertEquals(TipsActivity.class.getName(),opened.getComponent().getClassName());
            assertEquals("tipsecg",opened.getStringExtra("tips.section"));
            assertEquals("toacs-tips",ToacsCategory.TIPS_ECG.examSection());
            assertEquals(29,ToacsCategory.TIPS_ECG.bundledStationCount);
            assertNull(new ToacsCatalog(activity).entry(ToacsCategory.TIPS_ECG));
            var ecg=TipsEcgPack.metadata(activity).getJSONObject("manifest");
            assertEquals("tipsecg",ecg.getString("category"));
            assertEquals(29,ecg.getInt("stationCount"));
            assertEquals(58,ecg.getJSONObject("sha256").length());
            assertEquals("7,12",preferences.getString("study.legacy.bookmarks",""));
        } finally {controller.pause().stop().destroy();}
    }
}
