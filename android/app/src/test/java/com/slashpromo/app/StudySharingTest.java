package com.slashpromo.app;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

/** Synthetic preference responses. Invalid test session records cannot make a network request. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, manifest=Config.NONE, application=SlashviewApplication.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class StudySharingTest {
    private SlashviewApplication app;
    private SharedPreferences session, local;
    private StudySharing t;
    private MrcpActivity reader;
    private static final String USER = "1".repeat(32);

    @Before public void start() {
        app = (SlashviewApplication)RuntimeEnvironment.getApplication();
        t = app.sharing;
        session = app.getSharedPreferences("slashview_account_v1",Context.MODE_PRIVATE);
        local = app.getSharedPreferences("slashview_sharing_v1",Context.MODE_PRIVATE);
        session.edit().putString("session","synthetic-a").commit();
        reader = Robolectric.buildActivity(MrcpActivity.class).get();
        ReflectionHelpers.setField(t,"build",157);
    }
    private Object call(String name,Class<?>[] args,Object... values) throws Exception {
        Method m = StudySharing.class.getDeclaredMethod(name,args);
        m.setAccessible(true);
        return m.invoke(t,values);
    }
    private void response(String id,String mode,int revision) throws Exception {
        String key = (String)call("binding",new Class<?>[0]);
        JSONObject state = new JSONObject().put("accountId",id).put("mode",mode).put("revision",revision);
        assertEquals(Boolean.TRUE,call("accept",new Class<?>[]{JSONObject.class,String.class,String.class},state,key,id));
        // Exercise batching explicitly. No timed requests are needed in this fixture.
        ReflectionHelpers.setField(t,"nextSend",Long.MAX_VALUE);
    }
    private JSONObject flight() throws Exception {
        return (JSONObject)call("flight",new Class<?>[0]);
    }
    private static JSONObject row(JSONObject batch,String section) throws Exception {
        JSONArray rows = batch.getJSONArray("rows");
        for (int i=0; i<rows.length(); i++)
            if (section.equals(rows.getJSONObject(i).getString("section"))) return rows.getJSONObject(i);
        return null;
    }
    private void simulateStudy() {
        t.resumed(reader);
        StudySharing.section(reader,"mrcp-haem");
        StudySharing.answer(reader,"mrcp-haem",true);
        StudySharing.answer(reader,"mrcp-haem",false);
        StudySharing.complete(reader,"toacs");
        StudySharing.download(app,"cmdt",true,USER);
        StudySharing.download(app,"cmdt",false,"other-account");
        StudySharing.section(reader,"private-file.pdf");
        StudySharing.answer(reader,"free text",false);
        t.paused(reader);
    }
    private void shows(String expected) {
        String summary = StudySharing.summary(app);
        assertTrue(summary, summary.toLowerCase(Locale.ROOT).contains(expected));
    }
    @Test public void membershipSummaryReflectsOnlyThisSessionAndNeverOptsIn() throws Exception {
        shows("unconfirmed");
        assertFalse(local.contains("mode"));
        simulateStudy();
        assertNull(flight());
        response(USER,"off",0);
        shows("off");
        simulateStudy();
        assertNull(flight());
        assertEquals("off",local.getString("mode",""));
        assertEquals(0,local.getInt("revision",-1));
        response(USER,"basic",1);
        shows("basic activity");
        response(USER,"study",2);
        shows("study totals");
        session.edit().putString("session","synthetic-b").commit();
        shows("unconfirmed");
        assertFalse(StudySharing.summary(app).toLowerCase(Locale.ROOT).contains("study totals"));
        simulateStudy();
        assertNull(flight());
    }
    @Test public void settingsOpenOnlyOnRequestAndClosingDoesNotEnableSharing() throws Exception {
        // Attach a window without starting the app's foreground network timer.
        var controller = Robolectric.buildActivity(Activity.class).create();
        Activity screen = controller.get();
        t.resumed(screen);
        try {
            var previous = ShadowAlertDialog.getLatestAlertDialog();
            response(USER,"off",0);
            t.minute();
            shows("off");
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertSame(previous,ShadowAlertDialog.getLatestAlertDialog());
            StudySharing.open(screen);
            var settings = ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(settings);
            assertNotSame(previous,settings);
            assertTrue(settings.isShowing());
            settings.dismiss();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            shows("off");
            assertEquals(0,local.getInt("revision",-1));
            assertNull(flight());
        } finally {
            t.paused(screen);
            controller.destroy();
        }
    }
    @Test public void defaultAndBasicScopesNeverIncludeStudyRows() throws Exception {
        simulateStudy();
        assertNull(flight());
        response(USER,"off",0);
        simulateStudy();
        assertNull(flight());
        response(USER,"basic",1);
        simulateStudy();
        JSONObject batch = flight();
        assertEquals(1,batch.getJSONArray("rows").length());
        assertEquals(1,row(batch,"app").getInt("opens"));
        assertEquals(0,row(batch,"app").getInt("attempts"));
        assertFalse(batch.toString().contains("mrcp"));
    }
    @Test public void offlineRetriesReuseBatchAndRejectUnlistedNamesAndOtherAccounts() throws Exception {
        response(USER,"study",1);
        simulateStudy();
        JSONObject first = flight();
        assertEquals(2,row(first,"mrcp-haem").getInt("attempts"));
        assertEquals(1,row(first,"mrcp-haem").getInt("correct"));
        assertEquals(1,row(first,"toacs").getInt("completed"));
        assertEquals(1,row(first,"cmdt").getInt("downloads"));
        assertEquals(0,row(first,"cmdt").getInt("failures"));
        assertFalse(first.toString().contains("private-file"));
        assertFalse(first.toString().contains("free text"));
        simulateStudy();
        assertEquals(first.toString(),flight().toString());
        local.edit().remove("flight").apply();
        JSONObject later = flight();
        assertNotEquals(first.getString("batch"),later.getString("batch"));
        assertEquals(2,row(later,"mrcp-haem").getInt("attempts"));
        session.edit().putString("session","synthetic-b").commit();
        simulateStudy();
        assertNull(flight());
        assertFalse(local.contains("flight"));
    }
    @Test public void withdrawalStaysBlockedThroughRestartAndAccountChange() throws Exception {
        response(USER,"study",1);
        simulateStudy();
        assertNotNull(flight());
        call("change",new Class<?>[]{String.class,Activity.class},"off",null);
        ExecutorService io = ReflectionHelpers.getField(t,"network");
        io.submit(()->{}).get(10,TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull(flight());
        shows("pending");
        session.edit().remove("session").commit();
        session.edit().putString("session","synthetic-c").commit();
        app.sharing = t = new StudySharing(app);
        ReflectionHelpers.setField(t,"build",157);
        // Server still has the old consent after an offline withdrawal.
        response(USER,"study",1);
        shows("pending");
        simulateStudy();
        assertNull(flight());
        response(USER,"off",2);
        shows("off");
        assertFalse(StudySharing.summary(app).toLowerCase(Locale.ROOT).contains("pending"));
        simulateStudy();
        assertNull(flight());
        response(USER,"basic",3);
        simulateStudy();
        assertNotNull(flight());
    }
    @Test public void privateScreensNeverGenerateActivityAndDaysUsePakistanTime() throws Exception {
        response(USER,"study",1);
        Activity privateScreen = Robolectric.buildActivity(SmartMonitorActivity.class).get();
        t.resumed(privateScreen);
        StudySharing.section(privateScreen,"reader");
        StudySharing.answer(privateScreen,"mrcp",true);
        t.paused(privateScreen);
        assertNull(flight());
        assertEquals("2026-12-13",StudySharing.day(Instant.parse("2026-12-13T18:59:59Z").toEpochMilli()));
        assertEquals("2026-12-14",StudySharing.day(Instant.parse("2026-12-13T19:00:00Z").toEpochMilli()));
    }
}
