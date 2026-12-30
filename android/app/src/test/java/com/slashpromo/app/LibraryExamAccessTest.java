package com.slashpromo.app;

import android.app.Activity;
import android.app.Application;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.lang.reflect.Method;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

/** Exam authorization applies to every entry, including saved station shortcuts. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=Application.class,instrumentedPackages={"com.slashpromo.app"},
    shadows={HomeDashboardTest.DeviceLock.class,BookOfflineAccessTest.Transport.class,
        BookOfflineAccessTest.DeviceKey.class,BookOfflineAccessTest.Connection.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class LibraryExamAccessTest {
    private ActivityController<LibraryActivity> controller;
    private LibraryActivity activity;
    private OxfordClinicalOffline approval;
    private File installed;

    @Before public void setup() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        BookOfflineAccessTest.Transport.session=BookOfflineAccessTest.SESSION;
        BookOfflineAccessTest.DeviceKey.fail=false;
        BookOfflineAccessTest.Connection.connected=BookOfflineAccessTest.Connection.validated=false;
        approval=new OxfordClinicalOffline(context,new AccountClient(context),BookEdition.EXAM);
        approval.revoke();
        controller=Robolectric.buildActivity(LibraryActivity.class).create().start().resume();
        activity=controller.get();
        activity.getPreferences(0).edit().putBoolean("onlineAccount.promptSeen",true)
            .putString("study.legacy.bookmarks","7,12").commit();
        AppLockTest.unlock(controller);
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }
    @After public void close() {
        controller.pause().stop().destroy();approval.revoke();
    }
    private void grant() throws Exception {ExamAccessTestSupport.grant(activity);}
    private void call(String name,Class<?>[] types,Object... args) throws Exception {
        Method method=LibraryActivity.class.getDeclaredMethod(name,types);method.setAccessible(true);method.invoke(activity,args);
    }
    private void call(String name) throws Exception {call(name,new Class<?>[0]);}
    private void resume() throws Exception {call("resumeStation",new Class<?>[]{ToacsCategory.class,String.class},ToacsCategory.GASTRO,"exam-synthetic");}
    private View root(){return activity.findViewById(android.R.id.content);}
    private TextView text(String title){return text(root(),title);}
    private static TextView text(View view,String title){
        if(view==null||view.getVisibility()!=View.VISIBLE)return null;
        if(view instanceof TextView&&title.contentEquals(((TextView)view).getText()))return (TextView)view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){
            TextView found=text(((ViewGroup)view).getChildAt(i),title);if(found!=null)return found;
        }
        return null;
    }
    private void assertGate() {
        Intent opened=Shadows.shadowOf(activity).getNextStartedActivity();
        assertNotNull(opened);assertEquals(ExamAccessActivity.class.getName(),opened.getComponent().getClassName());
        assertNotNull(text("Exam preparation · Locked"));assertNull(text("Synthetic exam scenario"));
    }
    private void fixture() throws Exception {
        installed=new ToacsPackStore(activity).installedDirectory(ToacsCategory.GASTRO);
        assertTrue(installed.isDirectory()||installed.mkdirs());
        JSONObject station=new JSONObject().put("id","exam-synthetic").put("scenario","Synthetic exam scenario")
            .put("findings",new JSONArray()).put("additionalQuestions","Synthetic additional answer")
            .put("questions",new JSONArray().put(new JSONObject().put("question","Synthetic question?")
                .put("answer","Synthetic exam answer").put("marks",1)));
        Files.write(new File(installed,ToacsCategory.GASTRO.stationFileName()).toPath(),
            new JSONArray().put(station).toString().getBytes(StandardCharsets.UTF_8));
        Files.write(new File(installed,"manifest.json").toPath(),
            new JSONObject().put("version",1).put("stationCount",1).toString().getBytes(StandardCharsets.UTF_8));
        activity.getPreferences(0).edit().putString("offlineStudy.toacsResume.section",ToacsCategory.GASTRO.id)
            .putString("offlineStudy.toacsResume.id","exam-synthetic").putInt("offlineStudy.toacsResume.question",0).commit();
    }

    @Test public void guestsCannotEnterExamLandingAndCancellationDoesNotReopenGate() throws Exception {
        BookOfflineAccessTest.Transport.session="";
        call("examMenu");assertGate();
        controller.pause().resume();
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        assertNotNull(text("Open exam access"));
        controller.pause().resume();
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }

    @Test public void savedHomeStationWaitsForApprovalThenReturnsToRequestedStationOffline() throws Exception {
        fixture();call("home");
        TextView label=text("Resume station");assertNotNull(label);
        View action=label;while(!action.isClickable())action=(View)action.getParent();
        action.performClick();assertGate();
        assertEquals("7,12",activity.getPreferences(0).getString("study.legacy.bookmarks",""));
        controller.pause();grant();controller.resume();
        assertNotNull(text("Synthetic exam scenario"));assertNull(text("Synthetic exam answer"));
        text("Reveal answer").performClick();assertNotNull(text("Synthetic exam answer"));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }

    @Test public void cachedAnswersAndDialogsDisappearOnLogoutWithoutDeletingStudyFiles() throws Exception {
        fixture();grant();resume();
        TextView reveal=text("Reveal answer");assertNotNull(reveal);reveal.performClick();
        text("View additional questions").performClick();
        AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();assertTrue(dialog.isShowing());
        BookOfflineAccessTest.Transport.session="";
        controller.pause().resume();
        assertFalse(dialog.isShowing());assertNull(text("Synthetic exam answer"));assertNotNull(text("Exam preparation · Locked"));
        var field=LibraryActivity.class.getDeclaredField("stationPacks");field.setAccessible(true);
        assertTrue(((Map<?,?>)field.get(activity)).isEmpty());
        reveal.performClick();assertNull(text("Synthetic exam answer"));
        assertTrue(new File(installed,ToacsCategory.GASTRO.stationFileName()).isFile());
        assertEquals("7,12",activity.getPreferences(0).getString("study.legacy.bookmarks",""));
        assertEquals("exam-synthetic",activity.getPreferences(0).getString("offlineStudy.toacsResume.id",""));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }


    @Test public void revocationBlocksAVisibleRevealImmediatelyWithoutAnotherPasswordPrompt() throws Exception {
        fixture();grant();resume();
        TextView reveal=text("Reveal answer");assertNotNull(reveal);
        approval.revoke();reveal.performClick();
        assertNotNull(text("Exam preparation · Locked"));assertNull(text("Synthetic exam answer"));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        assertTrue(new File(installed,ToacsCategory.GASTRO.stationFileName()).isFile());
    }

    @Test public void eachStandaloneSectionAndBulkDownloadsRejectAnUnapprovedAccount() throws Exception {
        for(String section:new String[]{"toacsMenu","diagnosticCriteria","tuberculosisMenu","hepatologyMenu","clinicalMenu"}){
            call(section);assertNotNull(text("Exam preparation · Locked"));
        }
        call("bulkStudyMenu",new Class<?>[]{boolean.class,boolean.class,boolean.class},true,false,false);
        assertNotNull(text("Exam preparation · Locked"));
        assertFalse(BulkStudyService.selected(activity,ToacsCategory.GASTRO));
        assertGate();assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }

    @Test public void personalLibrarySearchAndBackupsRemainAvailableWithoutExamApproval() throws Exception {
        BookOfflineAccessTest.Transport.session="";
        call("searchAllBooks");assertNotNull(text("Universal smart search"));
        call("backupMenu");assertNotNull(text("Private backup & restore"));
        call("home");assertNotNull(text("My library"));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }

    @Test public void treatmentHomeSearchOpensOnlyForAllowedMembersAndRechecksBeforeLaunching() throws Exception {
        call("home");
        assertEquals(View.GONE, root().findViewWithTag("home-treatment-row").getVisibility());
        JSONObject treatment = new JSONObject().put("enabled",true).put("neurology",true)
                .put("cardiology",false).put("originalPdf",false);
        ExamAccessTestSupport.grant(activity, BookOfflineAccessTest.ACCOUNT, BookOfflineAccessTest.SESSION,
                ExamAccessTestSupport.policy(1,false,false).put("treatment",treatment));
        call("home");
        assertEquals(View.VISIBLE, root().findViewWithTag("home-treatment-row").getVisibility());
        android.widget.EditText field=root().findViewWithTag("home-treatment-query");
        assertFalse(field.isSaveEnabled());
        field.setText("GBS");
        field.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        Intent result=Shadows.shadowOf(activity).getNextStartedActivity();
        assertNotNull(result);
        assertEquals(TreatmentActivity.class.getName(),result.getComponent().getClassName());
        assertEquals("GBS",result.getStringExtra("query"));
        approval.revoke();
        field.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        assertEquals(View.GONE, root().findViewWithTag("home-treatment-row").getVisibility());
    }

    @Test public void tipsSavedStationAlsoWaitsForGlobalExamApproval() throws Exception {
        call("resumeStation",new Class<?>[]{ToacsCategory.class,String.class},ToacsCategory.TIPS_INFECTIOUS,"tips-infectious-06");
        assertGate();controller.pause();grant();controller.resume();
        Intent reader=Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(TipsActivity.class.getName(),reader.getComponent().getClassName());
        assertEquals("tips-infectious-06",reader.getStringExtra("tips.station"));
    }

    private void changePolicy(int revision, String... blocked) throws Exception {
        ExamAccessTestSupport.grant(activity, BookOfflineAccessTest.ACCOUNT, BookOfflineAccessTest.SESSION,
                ExamAccessTestSupport.policy(revision, false, false, blocked));
    }

    private View action(String title) {
        View view = text(title);
        assertNotNull(title, view);
        while (!view.isClickable()) view = (View) view.getParent();
        return view;
    }

    @Test public void blockedSectionsHideShortcutsAndCannotBeOpenedThroughResumeOrBulk() throws Exception {
        fixture();
        changePolicy(1, "fcps-toacs", "clinical-cases", "diagnostic-criteria", "tuberculosis",
                "hepatology", "short-cases", "long-cases", "oxford-clinical", "cmdt-2026", "davidson-24");
        call("home");
        assertNull(text("Resume station"));
        call("examMenu");
        for (String title : new String[]{"FCPS II TOACS", "Oxford Handbook of Clinical Medicine",
                "CMDT 2026", "Davidson’s Medicine", "Short Cases in Clinical Medicine",
                "Long Cases in Clinical Medicine", "Diagnostic Criteria", "Tuberculosis", "Hepatology"})
            assertNull(title, text(title));
        resume();
        assertNull(text("Synthetic exam scenario"));
        for (String name : new String[]{"clinicalMenu","diagnosticCriteria","tuberculosisMenu","hepatologyMenu"})
            call(name);
        call("bulkStudyMenu",new Class<?>[]{boolean.class,boolean.class,boolean.class},false,false,false);
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        assertNull(text("Exam preparation · Locked"));
        call("searchAllBooks",new Class<?>[]{String.class},"renal");
        assertTrue(action("Search accessible material").performClick());
        assertNotNull(text("Search Medical Dictionary"));
        assertNull(text("Search Davidson’s Medicine"));
        assertNull(text("Search Oxford Clinical Medicine"));
        assertNull(text("Search original CMDT"));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        call("examMenu");
        assertNull(text("Davidson’s Medicine"));
        assertFalse(BulkStudyService.selected(activity, ToacsCategory.GASTRO));
        assertTrue(action("TOACS at Your Tips").performClick());
        assertEquals(TipsActivity.class.getName(),
                Shadows.shadowOf(activity).getNextStartedActivity().getComponent().getClassName());
    }

    @Test public void sectionBanDismissesOpenDialogAndDisarmsStaleActionsWithoutClearingDownloads() throws Exception {
        fixture(); grant(); resume();
        TextView reveal = text("Reveal answer");
        text("View additional questions").performClick();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(dialog.isShowing());
        changePolicy(1, "fcps-toacs");
        controller.pause().resume();
        assertFalse(dialog.isShowing());
        reveal.performClick();
        assertNull(text("Synthetic exam answer"));
        assertNull(text("Resume station"));
        assertNotNull(text("CMDT 2026"));
        assertTrue(new File(installed,ToacsCategory.GASTRO.stationFileName()).isFile());
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        changePolicy(2);
        controller.pause().resume();
        action("Resume station").performClick();
        assertNotNull(text("Synthetic exam scenario"));
    }

    @Test public void studyCentreVivaRevisionRechecksClinicalCases() throws Exception {
        var centre = new SmartStudyCentre(activity, () -> {});
        centre.open();
        assertNull(text("Viva revision"));
        grant();
        centre.open();
        View stale = action("Viva revision");
        changePolicy(1, "clinical-cases");
        stale.performClick();
        assertNull(text("Viva revision"));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        changePolicy(2);
        centre.open();
        assertTrue(action("Viva revision").performClick());
        Intent intent = Shadows.shadowOf(activity).getNextStartedActivity();
        assertNotNull(intent);
        assertEquals(VivaExaminerActivity.class.getName(), intent.getComponent().getClassName());
        assertTrue(intent.getBooleanExtra(VivaExaminerActivity.REVIEW, false));
    }

    @Test public void vivaRequiresClinicalAccessEvenWhenTheTileIsAlreadyVisible() throws Exception {
        grant();
        call("examMenu");
        View stale = action("AI Viva Examiner");
        changePolicy(1, "clinical-cases");
        stale.performClick();
        assertNull(text("AI Viva Examiner"));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        changePolicy(2, "long-cases", "toacs-tips");
        call("examMenu");
        assertTrue(action("AI Viva Examiner").performClick());
        Intent intent = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(VivaExaminerActivity.class.getName(), intent.getComponent().getClassName());
    }

    @Test public void staleMenuChecksBothBookAndTipsAtTapAndAllowsSiblingWithoutAnotherCode() throws Exception {
        grant(); call("examMenu");
        View cmdt = action("CMDT 2026");
        changePolicy(1, "cmdt-2026", "toacs-tips");
        cmdt.performClick();
        assertNull(text("CMDT 2026"));
        assertNull(text("TOACS at Your Tips"));
        call("resumeStation",new Class<?>[]{ToacsCategory.class,String.class},ToacsCategory.TIPS_INFECTIOUS,"tips-infectious-06");
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        action("Oxford Handbook of Clinical Medicine").performClick();
        assertEquals(OxfordClinicalActivity.class.getName(),
                Shadows.shadowOf(activity).getNextStartedActivity().getComponent().getClassName());
    }
}
