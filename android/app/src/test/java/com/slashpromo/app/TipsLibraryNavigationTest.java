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
            assertSame(TipsEcgPack.DOWNLOAD,TipsProtectedPack.forCategory(ToacsCategory.TIPS_ECG));
            assertNull(TipsProtectedPack.forCategory(ToacsCategory.XRAY));
            assertNull(TipsProtectedPack.forCategory(ToacsCategory.TIPS_NEPHROLOGY));
            var films=new ToacsCategory[]{ToacsCategory.TIPS_CHEST,ToacsCategory.TIPS_SKULL,
                    ToacsCategory.TIPS_SPINE,ToacsCategory.TIPS_HAND,ToacsCategory.TIPS_SCAN};
            String[] ids={"tipschest","tipsskull","tipsspine","tipshand","tipsscan"};
            String[] labels={"Chest X-rays","Skull X-rays","Spine X-rays","Hand X-rays","CT Scan"};
            int[] counts={10,5,2,4,13};
            int[] revisions={3,2,2,2,1};
            for (int i=0;i<films.length;i++) {
                var film=films[i];
                system.invoke(activity,film);
                opened=Shadows.shadowOf(activity).getNextStartedActivity();
                assertEquals(TipsActivity.class.getName(),opened.getComponent().getClassName());
                assertEquals(ids[i],opened.getStringExtra("tips.section"));
                assertEquals("toacs-tips",film.examSection());
                assertEquals(labels[i],film.tipsTitle());
                assertTrue(TipsProtectedPack.usesModelAnswers(labels[i]));
                assertEquals(counts[i],film.bundledStationCount);
                assertNull(new ToacsCatalog(activity).entry(film));
                assertFalse(film.acceptsScenarioImage("tipsecg/trace-01.jpg"));
                assertFalse(film.acceptsOriginalPdf(ids[i]+"/../station-01.pdf"));
                var download=TipsProtectedPack.forCategory(film);
                assertSame(film,download.category);
                var manifest=download.metadata(activity).getJSONObject("manifest");
                assertEquals(ids[i],manifest.getString("category"));
                assertEquals(counts[i],manifest.getInt("stationCount"));
                assertEquals(revisions[i],manifest.getInt("version"));
                assertTrue(manifest.getJSONObject("sha256").has(film.stationFileName()));
                assertFalse(download.updateAvailable(0));
                assertEquals(revisions[i]>1,download.updateAvailable(1));
                assertEquals("Update station content",download.updateLabel(counts[i]));
                if (film==ToacsCategory.TIPS_CHEST)
                    assertEquals("Update to 10 stations",download.updateLabel(8));
                assertEquals(revisions[i]>2,download.updateAvailable(2));
                assertFalse(download.updateAvailable(3));
                assertFalse(download.updateAvailable(4));
            }
            assertFalse(TipsProtectedPack.usesModelAnswers("ECG"));
            assertEquals("toacs-tipsscan.json",ToacsCategory.TIPS_SCAN.stationFileName());
            assertTrue(ToacsCategory.TIPS_SCAN.acceptsOriginalPdf("tipsscan/station-01.pdf"));
            assertTrue(ToacsCategory.TIPS_SCAN.acceptsScenarioImage("tipsscan/film-01.jpg"));
            resume.invoke(activity,ToacsCategory.TIPS_SCAN,"tipsscan-01");
            opened=Shadows.shadowOf(activity).getNextStartedActivity();
            assertEquals(TipsActivity.class.getName(),opened.getComponent().getClassName());
            assertEquals("tipsscan",opened.getStringExtra("tips.section"));
            assertEquals("tipsscan-01",opened.getStringExtra("tips.station"));
            assertEquals(-1,opened.getIntExtra("tips.question",99));
            assertEquals("7,12",preferences.getString("study.legacy.bookmarks",""));
        } finally {controller.pause().stop().destroy();}
    }
}
