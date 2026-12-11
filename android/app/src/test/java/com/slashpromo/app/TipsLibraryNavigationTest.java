package com.slashpromo.app;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, application=Application.class, shadows=HomeDashboardTest.DeviceLock.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class TipsLibraryNavigationTest {
    private ActivityController<LibraryActivity> controller;
    private LibraryActivity activity;

    @Before public void prepare() throws Exception {
        start(null);
        activity.getPreferences(0).edit().clear().putBoolean("onlineAccount.promptSeen", true)
                .putString("study.legacy.bookmarks", "7,12").commit();
        new ToacsPackInstaller(new ToacsPackStore(activity)).remove(ToacsCategory.TIPS_NEUROLOGY);
        unlock();
    }
    @After public void close() throws Exception {
        if (controller != null) {
            new ToacsPackInstaller(new ToacsPackStore(activity)).remove(ToacsCategory.TIPS_NEUROLOGY);
            controller.pause().stop().destroy();
        }
    }
    private void start(Bundle state) {
        controller = Robolectric.buildActivity(LibraryActivity.class);
        activity = controller.create(state).start().resume().get();
    }
    private void unlock() {
        var request = Shadows.shadowOf(activity).getNextStartedActivityForResult();
        assertNotNull("Existing device credential gate remains required", request);
        assertEquals(32, request.requestCode);
        activity.onActivityResult(32, Activity.RESULT_OK, null);
    }

    @Test public void newSectionIsNestedAndUndownloadedSystemIsClearlyLabelled() throws Exception {
        call("toacsMenu");
        assertNotNull(control(root(), "TOACS at Your Tips"));
        assertNotNull(control(root(), "Neurology"));
        assertNull(control(root(), "TOACS at Your Tips · Neurology"));
        control(root(), "TOACS at Your Tips").performClick();
        assertNotNull(text(root(), "TOACS at Your Tips"));
        View neurology = control(root(), "Neurology"); assertNotNull(neurology);
        assertTrue(neurology.getContentDescription().toString().contains("Not downloaded"));
        activity.onBackPressed();
        assertNotNull(text(root(), "FCPS II TOACS"));
        assertEquals("7,12", activity.getPreferences(0).getString("study.legacy.bookmarks", ""));
    }

    @Test public void installedStationRestoresQuestionAfterCredentialCheckedRecreation() throws Exception {
        fixture();
        call("tipsSystem", ToacsCategory.class, ToacsCategory.TIPS_NEUROLOGY);
        assertNotNull(control(root(), "Original print"));
        control(root(), "Exam practice").performClick();
        assertNotNull(text(root(), "Synthetic question 1?"));
        text(root(), "Reveal answer").performClick(); text(root(), "Next question").performClick();
        assertNotNull(text(root(), "Synthetic question 2?"));
        assertNull(text(root(), "Synthetic answer 2"));
        Bundle state = new Bundle();
        controller.pause().saveInstanceState(state).stop().destroy(); controller = null;
        assertEquals("tipsneurology", state.getString("tips.section"));
        start(state); unlock();
        assertNotNull(text(root(), "Synthetic question 2?"));
        assertNull(text(root(), "Synthetic answer 1")); assertNull(text(root(), "Synthetic answer 2"));
        activity.onBackPressed();
        assertNotNull(text(root(), "Resume exam practice"));
        text(root(), "Resume exam practice").performClick();
        assertNotNull(text(root(), "Synthetic question 2?"));
        text(root(), "Restart station").performClick();
        assertNotNull(text(root(), "Synthetic question 1?"));
        assertEquals("7,12", activity.getPreferences(0).getString("study.legacy.bookmarks", ""));
    }

    private void fixture() throws Exception {
        ToacsCategory category = ToacsCategory.TIPS_NEUROLOGY;
        File directory = new ToacsPackStore(activity).installedDirectory(category);
        assertTrue(directory.isDirectory() || directory.mkdirs());
        JSONObject station = TipsStationViewTest.fixture().put("id", "tips-synthetic-01")
                .put("system", "Neurology").put("findings", new JSONArray())
                .put("originalPdf", "tipsneurology/station-01.pdf").put("originalPages", new JSONArray().put(1).put(2));
        Files.write(new File(directory, category.stationFileName()).toPath(),
                new JSONArray().put(station).toString().getBytes(StandardCharsets.UTF_8));
        Files.write(new File(directory, "manifest.json").toPath(),
                new JSONObject().put("stationCount", 1).put("version", 1).toString().getBytes(StandardCharsets.UTF_8));
    }
    private View root() { return activity.findViewById(android.R.id.content); }
    private void call(String name) throws Exception {
        var method = LibraryActivity.class.getDeclaredMethod(name); method.setAccessible(true); method.invoke(activity);
    }
    private void call(String name, Class<?> type, Object value) throws Exception {
        var method = LibraryActivity.class.getDeclaredMethod(name, type); method.setAccessible(true); method.invoke(activity, value);
    }
    private static TextView text(View view, String title) {
        if (view.getVisibility() != View.VISIBLE) return null;
        if (view instanceof TextView && title.contentEquals(((TextView)view).getText())) return (TextView)view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++) {
            TextView match = text(((ViewGroup)view).getChildAt(i), title); if (match != null) return match;
        }
        return null;
    }
    private static View control(View view, String title) {
        CharSequence description = view.getContentDescription();
        if (view.isClickable() && description != null && description.toString().startsWith(title + ". ")) return view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++) {
            View match = control(((ViewGroup)view).getChildAt(i), title); if (match != null) return match;
        }
        return null;
    }
}
