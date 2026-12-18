package com.slashpromo.app;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=Application.class,instrumentedPackages={"com.slashpromo.app"},
    shadows={TipsActivityTest.Transport.class,BookOfflineAccessTest.DeviceKey.class,BookOfflineAccessTest.Connection.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class TipsActivityTest {
    @org.robolectric.annotation.Implements(value=AccountClient.class,isInAndroidSdk=false)
    public static class Transport {
        static String session,status;static int requests,revision;static boolean fail;
        @org.robolectric.annotation.Implementation protected String session(){return session;}
        @org.robolectric.annotation.Implementation protected String deviceId(){return "b".repeat(64);}
        @org.robolectric.annotation.Implementation protected AccountClient.Result request(String path,JSONObject body,String token)throws Exception {
            if(BookEdition.EXAM.access.equals(path)) return new AccountClient.Result(200,
                    ExamAccessTestSupport.approval(BookOfflineAccessTest.ACCOUNT).put("status",status));
            assertEquals(BookEdition.TIPS.access,path);assertEquals(BookOfflineAccessTest.SESSION,token);requests++;
            if(fail)throw new java.io.IOException("Synthetic offline connection");
            return new AccountClient.Result(200,ExamAccessTestSupport.approval(BookOfflineAccessTest.ACCOUNT)
                    .put("status",status).put("revision",revision));
        }
    }
    private ActivityController<TipsActivity> controller;
    private TipsActivity activity;
    private ToacsCategory selected = ToacsCategory.TIPS_NEPHROLOGY;
    private OxfordClinicalOffline cache;
    @Before public void prepare() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        TipsActivityTest.Transport.session=BookOfflineAccessTest.SESSION;
        TipsActivityTest.Transport.status="approved"; TipsActivityTest.Transport.revision=3;
        TipsActivityTest.Transport.requests=0; TipsActivityTest.Transport.fail=false;
        BookOfflineAccessTest.DeviceKey.fail=false;
        BookOfflineAccessTest.Connection.connected=false;BookOfflineAccessTest.Connection.validated=false;
        ExamAccessTestSupport.grant(context);
        cache=new OxfordClinicalOffline(context,new AccountClient(context),BookEdition.TIPS);cache.revoke();
        context.getSharedPreferences("LibraryActivity",0).edit().clear().putString("study.legacy.bookmarks","7,12").commit();
        new ToacsPackInstaller(new ToacsPackStore(context)).remove(ToacsCategory.TIPS_NEPHROLOGY);
        new ToacsPackInstaller(new ToacsPackStore(RuntimeEnvironment.getApplication())).remove(ToacsCategory.TIPS_INFECTIOUS);
        new ToacsPackInstaller(new ToacsPackStore(context)).remove(ToacsCategory.TIPS_EMERGENCIES);
    }
    @After public void close() throws Exception {
        if(controller!=null)controller.pause().stop().destroy();
        new ToacsPackInstaller(new ToacsPackStore(RuntimeEnvironment.getApplication())).remove(ToacsCategory.TIPS_NEPHROLOGY);
        new ToacsPackInstaller(new ToacsPackStore(RuntimeEnvironment.getApplication())).remove(ToacsCategory.TIPS_INFECTIOUS);
        new ToacsPackInstaller(new ToacsPackStore(RuntimeEnvironment.getApplication())).remove(ToacsCategory.TIPS_EMERGENCIES);
        cache.revoke();
    }
    private void grant() throws Exception {
        ExamAccessTestSupport.grant(RuntimeEnvironment.getApplication(),BookOfflineAccessTest.ACCOUNT,
                BookOfflineAccessTest.SESSION,ExamAccessTestSupport.policy(2,false,false));
    }
    private void open(Bundle state) {
        Intent intent=new Intent(RuntimeEnvironment.getApplication(),TipsActivity.class)
            .putExtra("tips.section",selected.id).putExtra("tips.mode","system");
        controller=Robolectric.buildActivity(TipsActivity.class,intent);
        activity=controller.create(state).start().resume().get();
    }
    private void settle() throws Exception {
        activity.worker.submit(()->{}).get(10,TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private void system() throws Exception {
        var method=TipsActivity.class.getDeclaredMethod("system");method.setAccessible(true);method.invoke(activity);
    }
    private View root(){return activity.root;}
    @Test public void sectionBanClosesDownloadedStationsWithoutRemovingPacks() throws Exception {
        open(null);fixture(6);system();
        assertNotNull(text(root(),"Exam practice"));
        ExamAccessTestSupport.restrict(activity,"toacs-tips");activity.refresh();
        assertNotNull(text(root(),"Check section access"));
        assertNull(text(root(),"Exam practice"));
        assertFalse(TipsAccess.approved(activity));assertTrue(ExamAccess.approved(activity));
        assertThrows(java.io.IOException.class,()->new ToacsDownloadController(activity).enqueueSelected(activity,
            ToacsCategory.TIPS_NEPHROLOGY,new ToacsCatalog(activity).entry(ToacsCategory.TIPS_NEPHROLOGY),false));
        assertTrue(new ToacsPackStore(activity).hasInstalledFiles(ToacsCategory.TIPS_NEPHROLOGY));
    }
    @Test public void approvedOfflineNavigationHidesAnswersAndRestoresQuestionWithoutAnotherCode() throws Exception {
        grant();open(null);fixture(6);system();
        assertNotNull(text(root(),"6 stations · Answers stay hidden until revealed"));
        text(root(),"Exam practice").performClick();
        assertFalse(text(root(),"Previous station").isEnabled());
        text(root(),"Reveal answer").performClick();text(root(),"Next question").performClick();
        text(root(),"Next station").performClick();
        assertNotNull(text(root(),"Nephrology · Station 2 of 6"));
        assertNotNull(text(root(),"Synthetic question 1?"));assertNull(text(root(),"Synthetic answer 1"));
        text(root(),"Reveal answer").performClick();text(root(),"Next question").performClick();
        Bundle state=new Bundle();controller.pause().saveInstanceState(state).stop().destroy();controller=null;
        open(state);assertNotNull(text(root(),"Synthetic question 2?"));assertNull(text(root(),"Synthetic answer 2"));
        text(root(),"Previous station").performClick();assertNotNull(text(root(),"Synthetic question 1?"));
        assertFalse(text(root(),"Previous station").isEnabled());
        for(int i=1;i<6;i++)text(root(),"Next station").performClick();
        assertFalse(text(root(),"Next station").isEnabled());
        assertEquals(0,TipsActivityTest.Transport.requests);
        assertEquals("7,12",activity.getSharedPreferences("LibraryActivity",0).getString("study.legacy.bookmarks",""));
    }
    @Test public void revokedApprovalAndAnotherSessionLockExistingDownloads() throws Exception {
        grant();open(null);fixture(6);system();text(root(),"Exam practice").performClick();
        text(root(),"Reveal answer").performClick();assertNotNull(text(root(),"Synthetic answer 1"));
        BookOfflineAccessTest.Connection.connected=BookOfflineAccessTest.Connection.validated=true;
        TipsActivityTest.Transport.status="revoked";activity.refresh();settle();
        assertNull(text(root(),"Synthetic answer 1"));assertFalse(TipsAccess.approved(activity));
        assertTrue(new ToacsPackStore(activity).hasInstalledFiles(ToacsCategory.TIPS_NEPHROLOGY));
        grant();BookOfflineAccessTest.Connection.connected=false;
        TipsActivityTest.Transport.session="c".repeat(64);
        activity.refresh();
        assertNull(text(root(),"Exam practice"));assertFalse(TipsAccess.approved(activity));
    }
    @Test public void infectiousDownloadsRequireApprovalAndShareStationNavigation() throws Exception {
        selected = ToacsCategory.TIPS_INFECTIOUS;
        open(null); fixture(6); system();
        ExamAccessTestSupport.restrict(activity,"toacs-tips");activity.refresh();
        assertNull(text(root(),"Exam practice"));
        assertThrows(java.io.IOException.class,()->new ToacsDownloadController(activity).enqueueSelected(activity,
            selected,new ToacsCatalog(activity).entry(selected),false));
        grant(); activity.refresh();
        assertNotNull(text(root(),"Exam practice"));
        text(root(),"Exam practice").performClick();
        text(root(),"Reveal answer").performClick();
        text(root(),"Next station").performClick();
        assertNotNull(text(root(),"Infectious Diseases · Station 2 of 6"));
        assertNull(text(root(),"Synthetic answer 1"));
        text(root(),"Previous station").performClick();
        assertFalse(text(root(),"Previous station").isEnabled());
        assertEquals(0,Transport.requests);
    }

    @Test public void emergencyStationsKeepApprovalHiddenAnswersAndAllOriginalPagesOffline() throws Exception {
        selected = ToacsCategory.TIPS_EMERGENCIES;
        open(null); fixture(12); system();
        ExamAccessTestSupport.restrict(activity,"toacs-tips");activity.refresh();
        assertNull(text(root(), "Exam practice"));
        assertThrows(java.io.IOException.class, () -> new ToacsDownloadController(activity)
                .enqueueSelected(activity, selected, new ToacsCatalog(activity).entry(selected), false));
        grant(); activity.refresh();
        assertNotNull(text(root(), "12 stations · Answers stay hidden until revealed"));
        text(root(), "Exam practice").performClick();
        ToacsPackStore store = new ToacsPackStore(activity);
        int totalPages = 0;
        for (int i = 1; i <= 12; i++) {
            assertNotNull(text(root(), "Clinical Emergencies & Poisoning · Station " + i + " of 12"));
            assertNotNull(text(root(), "Synthetic question 1?"));
            assertNull(text(root(), "Synthetic answer 1"));
            assertEquals(i > 1, text(root(), "Previous station").isEnabled());
            assertEquals(i < 12, text(root(), "Next station").isEnabled());
            String path = String.format(java.util.Locale.ROOT, "tipsemergencies/station-%02d.pdf", i);
            try (com.tom_roush.pdfbox.pdmodel.PDDocument pdf =
                    com.tom_roush.pdfbox.pdmodel.PDDocument.load(store.originalPdfFile(selected, path))) {
                int expectedPages = i == 4 || i == 5 ? 2 : 1;
                assertEquals(expectedPages, pdf.getNumberOfPages());
                totalPages += pdf.getNumberOfPages();
            }
            text(root(), "Reveal answer").performClick();
            assertNotNull(text(root(), "Synthetic answer 1"));
            if (i < 12) text(root(), "Next station").performClick();
        }
        assertEquals(14, totalPages);
        text(root(), "Previous station").performClick();
        assertNotNull(text(root(), "Clinical Emergencies & Poisoning · Station 11 of 12"));
        assertNull(text(root(), "Synthetic answer 1"));
        assertEquals(0, Transport.requests);
        assertEquals("7,12", activity.getSharedPreferences("LibraryActivity", 0)
                .getString("study.legacy.bookmarks", ""));
    }

    @Test public void mcqBanCanBeLiftedWithoutAnotherCodeOrChangingStationAccess() throws Exception {
        ExamAccessTestSupport.restrict(RuntimeEnvironment.getApplication(),"tips-mcqs");
        open(null);activity.navigateUp();
        assertNull(text(root(),"MCQs"));
        assertNotNull(text(root(),"MCQs are restricted for this account."));
        assertTrue(TipsAccess.approved(activity));
        grant(); activity.refresh();
        assertNotNull(text(root(),"MCQs"));
        text(root(),"MCQs").performClick();
        assertNotNull(text(root(),"Choose a system"));
        assertEquals(4,TipsQuizBank.Set.values().length);
        for (TipsQuizBank.Set set : TipsQuizBank.Set.values()) {
            assertTrue(set.count>=100);
            assertTrue(set.sha.matches("[a-f0-9]{64}"));
            assertNotNull(text(root(),set.category.tipsTitle()));
            assertThrows(java.io.IOException.class,()->new TipsQuizBank(new byte[1],set));
        }
        assertNotNull(text(root(),"Download MCQs"));
        ExamAccess.revoke(activity);activity.refresh();
        assertNull(text(root(),"Download MCQs"));
        assertNull(text(root(),"MCQs"));
    }
    @Test public void quizChoicesRevealSourceOnlyAfterAnswerAndRememberMisses() throws Exception {
        grant();open(null);
        TipsQuizBank.Set set=TipsQuizBank.Set.RENAL;
        activity.getSharedPreferences(set.key(BookOfflineAccessTest.ACCOUNT),0).edit().clear().commit();
        JSONObject row=new JSONObject().put("q","Synthetic quiz question").put("topic","Hidden topic")
                .put("o",new JSONArray().put("Alpha").put("Beta").put("Gamma").put("Delta"))
                .put("s",1).put("p",1).put("a",2).put("e","Synthetic reasoning");
        TipsQuizBank.Item item=new TipsQuizBank.Item(row,6);
        TipsQuiz quiz=new TipsQuiz(activity);
        TipsQuiz.Practice practice=quiz.new Practice(set,new TipsQuizBank.Item[]{item});
        practice.summary();
        text(root(),"Start practice").performClick();
        assertNull(text(root(),"Synthetic reasoning"));
        assertNull(text(root(),"Hidden topic · Station 1 · PDF p. 1"));
        text(root(),"B    Beta").performClick();
        assertNotNull(text(root(),"Correct answer · C"));
        assertNotNull(text(root(),"Synthetic reasoning"));
        assertNotNull(text(root(),"Hidden topic · Station 1 · PDF p. 1"));
        text(root(),"Save question").performClick();
        text(root(),"Results").performClick();
        assertNotNull(text(root(),"Saved questions · 1"));
        text(root(),"Review missed · 1").performClick();
        text(root(),"Try again").performClick();
        assertNull(text(root(),"Synthetic reasoning"));
        text(root(),"C    Gamma").performClick();
        text(root(),"Results").performClick();
        assertNotNull(text(root(),"1 correct · 0 missed · 1 saved"));
        assertNull(text(root(),"Review missed · 1"));
        ExamAccess.revoke(activity);activity.refresh();
        assertNull(text(root(),"Resume practice"));
    }

    private void fixture() throws Exception { fixture(1); }

    private void fixture(int count) throws Exception {
        ToacsCategory category = selected;
        String original = category.id + "/station-01.pdf";
        String indexedOriginal = String.format(java.util.Locale.ROOT, category.id + "/station-%02d.pdf", count);
        JSONObject station = TipsStationViewTest.fixture().put("id", "tips-synthetic-01")
                .put("title", "Station 1").put("system", category.tipsTitle()).put("findings", new JSONArray())
                .put("originalPdf", original).put("originalPages", new JSONArray().put(1).put(2));
        java.util.Map<String, byte[]> files = new java.util.LinkedHashMap<>();
        JSONArray stations = new JSONArray();
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(activity);
        for (int i = 1; i <= count; i++) {
            JSONObject item = new JSONObject(station.toString());
            item.put("id", String.format(java.util.Locale.ROOT, "tips-synthetic-%02d", i));
            item.put("title", "Station " + i);
            if (category == ToacsCategory.TIPS_EMERGENCIES) {
                int firstPage = i < 5 ? i : i == 5 ? 6 : i + 2;
                JSONArray pages = new JSONArray().put(firstPage);
                if (i == 4 || i == 5) pages.put(firstPage + 1);
                String path = String.format(java.util.Locale.ROOT, category.id + "/station-%02d.pdf", i);
                item.put("originalPdf", path).put("originalPages", pages);
                files.put(path, pdfBytes(pages.length()));
            } else {
                if (i == 1 && count > 1) item.put("originalIndexPdf", indexedOriginal)
                        .put("originalIndexPages", new JSONArray().put(16).put(17).put(18))
                        .put("originalIndexStartPage", 2);
                if (i == count && count > 1) item.put("originalPdf", indexedOriginal)
                        .put("originalPages", new JSONArray().put(16).put(17).put(18));
            }
            stations.put(item);
        }
        files.put(category.stationFileName(), stations.toString().getBytes(StandardCharsets.UTF_8));
        if (category != ToacsCategory.TIPS_EMERGENCIES) {
            files.put(original, pdfBytes(2));
            if (count > 1) files.put(indexedOriginal, pdfBytes(3));
        }
        JSONObject hashes = new JSONObject();
        for (java.util.Map.Entry<String, byte[]> file : files.entrySet()) {
            StringBuilder digest = new StringBuilder();
            for (byte value : java.security.MessageDigest.getInstance("SHA-256").digest(file.getValue()))
                digest.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
            hashes.put(file.getKey(), digest.toString());
        }
        JSONObject manifest = new JSONObject().put("schemaVersion", 1).put("category", category.id)
                .put("stationCount", count).put("version", 1).put("sha256", hashes);
        File archive = File.createTempFile("tips-navigation-", ".zip", activity.getCacheDir());
        try {
            try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(archive.toPath()))) {
                for (java.util.Map.Entry<String, byte[]> file : files.entrySet()) {
                    zip.putNextEntry(new java.util.zip.ZipEntry(file.getKey()));
                    zip.write(file.getValue()); zip.closeEntry();
                }
            }
            ToacsPackStore store = new ToacsPackStore(activity);
            new ToacsPackInstaller(store).install(category, archive, manifest);
            assertTrue("Both exam text and original PDF must be installed", store.hasInstalledFiles(category));
        } finally { archive.delete(); }
    }
    private byte[] pdfBytes(int pages) throws Exception {
        try (com.tom_roush.pdfbox.pdmodel.PDDocument document = new com.tom_roush.pdfbox.pdmodel.PDDocument();
             java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream()) {
            for (int page = 0; page < pages; page++)
                document.addPage(new com.tom_roush.pdfbox.pdmodel.PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle.A4));
            document.save(output);
            return output.toByteArray();
        }
    }
    private static TextView text(View view,String title) {
        if(view==null || view.getVisibility()!=View.VISIBLE)return null;
        if(view instanceof TextView && title.contentEquals(((TextView)view).getText()))return (TextView)view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){
            TextView found=text(((ViewGroup)view).getChildAt(i),title);if(found!=null)return found;
        }
        return null;
    }
}
