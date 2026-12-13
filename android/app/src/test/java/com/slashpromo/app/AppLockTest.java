package com.slashpromo.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ListView;
import java.time.Duration;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowSystemClock;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, manifest=Config.NONE, application=Application.class, shadows=HomeDashboardTest.DeviceLock.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class AppLockTest {
    private static Intent nextGate(Activity host) {
        Intent gate = Shadows.shadowOf(host).getNextStartedActivity();
        assertNotNull("Expected a lock screen", gate);
        assertEquals(AppLockActivity.class.getName(), gate.getComponent().getClassName());
        assertEquals(-1,Shadows.shadowOf(host).getNextStartedActivityForResult().requestCode);
        assertNull("Only one lock screen", Shadows.shadowOf(host).getNextStartedActivity());
        return gate;
    }

    private static int credential(AppLockActivity gate) {
        var request = Shadows.shadowOf(gate).getNextStartedActivityForResult();
        assertNotNull("Expected Android credential confirmation",request);
        assertEquals("android.app.action.CONFIRM_DEVICE_CREDENTIAL",request.intent.getAction());
        assertEquals(32,request.requestCode);
        assertNull(Shadows.shadowOf(gate).getNextStartedActivityForResult());
        // The same startActivityForResult is also kept in Robolectric's normal launch stack.
        assertEquals(request.intent.getAction(),Shadows.shadowOf(gate).getNextStartedActivity().getAction());
        return request.requestCode;
    }

    static void unlock(ActivityController<LibraryActivity> host) {
        Intent intent = nextGate(host.get());
        assertEquals(View.INVISIBLE,host.get().findViewById(android.R.id.content).getVisibility());
        host.pause();
        try (var control = Robolectric.buildActivity(AppLockActivity.class,intent).create().start().resume()) {
            AppLockActivity gate = control.get();
            gate.onActivityResult(credential(gate),Activity.RESULT_OK,null);
            assertTrue(gate.isFinishing());
        }
        host.resume();
        assertEquals(View.VISIBLE,host.get().findViewById(android.R.id.content).getVisibility());
    }

    private static ActivityController<LibraryActivity> launch() {
        var host = Robolectric.buildActivity(LibraryActivity.class).create();
        host.get().getPreferences(0).edit().putBoolean("onlineAccount.promptSeen",true).apply();
        return host.start().resume();
    }

    @Test public void foregroundUseAndBriefReturnsDoNotPromptButFiveMinutesAwayDoes() {
        try (var host=launch()) {
            assertEquals(5,AppLock.get(host.get()).minutes());
            unlock(host);
            ShadowSystemClock.advanceBy(Duration.ofHours(2));
            host.pause().resume();
            assertNull(Shadows.shadowOf(host.get()).getNextStartedActivity());
            host.pause().stop();
            ShadowSystemClock.advanceBy(Duration.ofSeconds(299));
            host.restart().resume();
            assertNull(Shadows.shadowOf(host.get()).getNextStartedActivity());
            host.pause().stop();
            ShadowSystemClock.advanceBy(Duration.ofMinutes(5));
            host.restart().resume();
            assertFalse(AppLock.get(host.get()).open());
            unlock(host);
            assertTrue(AppLock.get(host.get()).open());
        }
    }

    @Test public void recreationAndInternalNavigationKeepAnImmediateSessionOpen() {
        try (var host=launch()) {
            unlock(host);
            AppLock lock = AppLock.get(host.get());
            lock.confirmed(0);
            host.recreate();
            assertNull(Shadows.shadowOf(host.get()).getNextStartedActivity());
            host.pause();
            try (var child=Robolectric.buildActivity(Activity.class).create().start().resume()) {
                host.stop();
                ShadowSystemClock.advanceBy(Duration.ofMinutes(30));
                assertTrue(lock.open());
                assertNull(Shadows.shadowOf(child.get()).getNextStartedActivity());
                child.pause().stop();
                child.restart().resume();
                nextGate(child.get());
                assertFalse(lock.open());
            }
        }
    }

    @Test public void rotatingOrCancellingSystemPromptDoesNotStartAnotherPrompt() {
        try (var host=launch(); var screen=Robolectric.buildActivity(AppLockActivity.class,nextGate(host.get())).create().start().resume()) {
            int code=credential(screen.get());
            screen.recreate();
            assertNull(Shadows.shadowOf(screen.get()).getNextStartedActivityForResult());
            screen.get().onActivityResult(code,Activity.RESULT_CANCELED,null);
            screen.pause().resume();
            assertNull(Shadows.shadowOf(screen.get()).getNextStartedActivity());
            screen.get().onActivityResult(code,Activity.RESULT_OK,null);
            assertFalse(AppLock.get(host.get()).open());
        }
    }

    @Test public void changesRequireDeviceConfirmationAndOffIsExplicit() {
        try (var host=launch()) {
            unlock(host);
            AppLock lock=AppLock.get(host.get());
            for (int result : new int[]{Activity.RESULT_CANCELED,Activity.RESULT_OK}) {
                lock.settings(host.get());
                AlertDialog sheet=ShadowAlertDialog.getLatestAlertDialog();
                ListView list=sheet.getListView();
                assertEquals("Off", list.getItemAtPosition(6));
                list.setItemChecked(6,true);
                sheet.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
                AlertDialog warning=ShadowAlertDialog.getLatestAlertDialog();
                assertNotSame(sheet,warning);
                warning.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
                Intent change=nextGate(host.get());
                assertEquals(AppLock.OFF,change.getIntExtra(AppLock.CHANGE,999));
                try (var screen=Robolectric.buildActivity(AppLockActivity.class,change).create().start().resume()) {
                    assertEquals(5,lock.minutes());
                    screen.get().onActivityResult(credential(screen.get()),result,null);
                    assertEquals(result==Activity.RESULT_OK?AppLock.OFF:5,lock.minutes());
                }
            }
            host.pause().stop();
            ShadowSystemClock.advanceBy(Duration.ofDays(1));
            host.restart().resume();
            assertNull(Shadows.shadowOf(host.get()).getNextStartedActivity());
            host.get().getSharedPreferences("slashview_security",0).edit().putInt("minutes",-10).apply();
            assertEquals(5,lock.minutes());
        }
    }

    @Test public void notificationEntryAndRestorationDoNotTrustAStoredSession() {
        Intent entry = AppLock.entry(new Intent(org.robolectric.RuntimeEnvironment.getApplication(), Activity.class));
        try (var child = Robolectric.buildActivity(Activity.class,entry).create()) {
            AppLock.restore(child.get(), null);
            child.start().resume();
            nextGate(child.get());
            assertFalse(AppLock.get(child.get()).open());
        }
    }

    @Test public void personalDelaySurvivesRestartButAuthenticationDoesNot() throws Exception {
        try (var host = launch()) {
            unlock(host);
            AppLock lock = AppLock.get(host.get());
            lock.confirmed(30);
            assertTrue(lock.open());
            var ctor = AppLock.class.getDeclaredConstructor(Application.class);
            ctor.setAccessible(true);
            AppLock fresh = ctor.newInstance(host.get().getApplication());
            host.get().getApplication().unregisterActivityLifecycleCallbacks(fresh);
            assertEquals(30, fresh.minutes());
            assertFalse(fresh.open());
        }
    }

    @Test public void lockNowAndRestoredPrivateScreensRequireAnUnlock() {
        try (var host=launch()) {
            unlock(host);
            AppLock lock=AppLock.get(host.get());
            lock.settings(host.get());
            ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertFalse(lock.open());
            unlock(host);
            assertTrue(lock.open());
            Bundle saved=new Bundle();
            lock.onActivitySaveInstanceState(host.get(),saved);
            assertFalse(saved.containsKey("unlocked"));
            assertEquals(1,saved.size());
        }
    }
}
