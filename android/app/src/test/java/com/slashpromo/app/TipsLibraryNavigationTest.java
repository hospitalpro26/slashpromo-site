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
    private static View find(View v, String value) {
        return find(v, value, false);
    }

    private static View find(View v, String value, boolean includeText) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if ((includeText || v instanceof android.widget.Button)
                && v instanceof android.widget.TextView && value.contentEquals(((android.widget.TextView)v).getText()))
            return v;
        if ((v instanceof android.widget.ImageView || v instanceof android.widget.Button)
                && value.equals(v.getContentDescription())) return v;
        if (v instanceof ViewGroup group) {
            for (int i=0; i<group.getChildCount(); i++) {
                View found = find(group.getChildAt(i), value, includeText);
                if (found != null) return found;
            }
        }
        return null;
    }

    @Test public void fullStationRevealsEachEntireAnswerIndependentlyAndGatesNotes() throws Exception {
        var context = org.robolectric.RuntimeEnvironment.getApplication();
        String treatment = "Management\n" + "Follow-up instructions on the first page.\n".repeat(45)
                + "Pharmacological treatment\nContinuation from the second page.\nLast treatment line.";
        var questions = new org.json.JSONArray()
                .put(new org.json.JSONObject().put("question","Diagnosis?").put("answer","Diagnostic answer"))
                .put(new org.json.JSONObject().put("question","Investigations?").put("answer","All investigations"))
                .put(new org.json.JSONObject().put("question","Treatment?").put("answer",treatment)
                        .put("clinicalUpdate","Separate treatment update")
                        .put("references",new org.json.JSONArray().put("https://example.org/clinical")));
        for (var category : ToacsCategory.values()) {
            boolean supported = java.util.Arrays.asList("tipsneurology","tipsinfectious",
                    "tipsnephrology","tipsemergencies","tipsinstruments","tipsgastroenterology","tipsrheumatology",
                    "tipsendocrinology","tipshematology",
                    "tipsscan", "tipschest", "tipsspine", "tipshand", "tipsskull").contains(category.id);
            assertEquals(supported, TipsStationView.supportsFullStation(category));
            if (!supported) continue;
            var item = new org.json.JSONObject().put("system",category.tipsTitle())
                    .put("scenario","Full patient history").put("questions",questions)
                    .put("findings",new org.json.JSONArray().put("Finding from the solution"))
                    .put("sourceNote","Original source note")
                    .put("sourceNotes","Additional notes from page two")
                    .put("scenarioImageCaption","Case illustration")
                    .put("clinicalUpdate","Separate station update")
                    .put("examTips",new org.json.JSONArray().put("Learning point"))
                    .put("mnemonic","Memory prompt")
                    .put("references",new org.json.JSONArray().put("https://example.org/source"));
            int[] events = {0,0,0};
            var bitmap = android.graphics.Bitmap.createBitmap(32,40,android.graphics.Bitmap.Config.ARGB_8888);
            var page = TipsStationView.fullStation(context, item, bitmap, ()->events[0]++,
                    ()->events[1]++, ()->events[2]++);
            page.measure(View.MeasureSpec.makeMeasureSpec(320,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
            for (String expected : new String[]{"Full patient history","Case illustration","Diagnosis?",
                    "Investigations?","Treatment?"})
                assertNotNull(category.id + " missing " + expected,find(page,expected,true));
            assertNotNull(find(page,"Case illustration"));
            String[] notes = {"Original source note","Finding from the solution","Additional notes from page two",
                    "Separate station update","• Learning point","Memory prompt","https://example.org/source"};
            for (String hidden : notes) assertNull(find(page,hidden,true));
            for (String hidden : new String[]{"Diagnostic answer","All investigations",treatment,
                    "Separate treatment update","https://example.org/clinical"})
                assertNull(find(page,hidden,true));
            find(page,"Reveal answer for question 3").performClick();
            assertNull(find(page,"Diagnostic answer",true));
            assertNull(find(page,"All investigations",true));
            assertNotNull(find(page,"Separate treatment update",true));
            assertNotNull(find(page,"https://example.org/clinical",true));
            for (String hidden : notes) assertNull(find(page,hidden,true));
            var answer = (android.widget.TextView)find(page,treatment,true);
            assertNull(answer.getEllipsize());
            assertTrue(answer.getMaxLines() < 0 || answer.getMaxLines() == Integer.MAX_VALUE);
            find(page,"Reveal answer for question 1").performClick();
            find(page,"Reveal answer for question 2").performClick();
            assertNotNull(find(page,"Diagnostic answer",true));
            assertNotNull(find(page,"All investigations",true));
            assertNotNull(find(page,treatment,true));
            assertNull(find(page,"Reveal answer"));
            find(page,"Hide answer for question 3").performClick();
            assertNull(find(page,treatment,true));
            assertNull(find(page,"Separate treatment update",true));
            assertNotNull(find(page,"All investigations",true));
            find(page,"Show notes and tips · may reveal answers").performClick();
            for (String shown : notes) assertNotNull(find(page,shown,true));
            assertNull(find(page,treatment,true));
            find(page,"Hide notes and tips").performClick();
            for (String hidden : notes) assertNull(find(page,hidden,true));
            find(page,"Reveal answer for question 3").performClick();
            assertSame(answer,find(page,treatment,true));
            assertNull(find(page,"Finish station"));
            assertArrayEquals(new int[]{0,0,0}, events);
            find(page,category.modifiedStudyBook() ? "Study pages · includes answers" : "Original print · includes answers").performClick();
            find(page,"Previous station").performClick();
            find(page,"Next station").performClick();
            assertArrayEquals(new int[]{1,1,1},events);
        }
    }

    @Test public void instrumentsUseOriginalPrintAndRevealTheDiagramOnlyWithItsAnswer() throws Exception {
        var context = org.robolectric.RuntimeEnvironment.getApplication();
        var questions = new org.json.JSONArray();
        for (int i=1; i<=3; i++)
            questions.put(new org.json.JSONObject().put("question","Q"+i).put("answer","A"+i));
        var item = new org.json.JSONObject().put("id","tipsinstruments-01").put("system","Instruments")
                .put("originalPdf","tipsinstruments/station-01.pdf").put("questions",questions)
                .put("scenario","Examine the picture.").put("scenarioImageCaption","Study image")
                .put("answerImage","tipsinstruments/parts-01.jpg")
                .put("answerImageQuestion",2).put("answerImageCaption","Parts diagram");
        var stations = new org.json.JSONArray().put(item);
        assertNull(RecallReview.find(stations,"tipsinstruments-01.1"));
        assertArrayEquals(new int[]{0,1},RecallReview.find(stations,RecallReview.prompt(item,1)));
        var image = android.graphics.Bitmap.createBitmap(32,40,android.graphics.Bitmap.Config.ARGB_8888);
        for (boolean full : new boolean[]{true,false}) {
            int[] calls={0,0};
            Runnable original = ()->calls[0]++;
            var reader = full ? TipsStationView.fullStation(context,item,image,original,null,null)
                    : new TipsStationView(context,item,0,n->{},original,()->{},null,null,image);
            reader.setAnswerImageLoader(()->{ calls[1]++; return image; });
            assertNotNull(find(reader,"Study image"));
            find(reader,"Original print · includes answers").performClick();
            find(reader,full ? "Reveal answer for question 1" : "Reveal answer").performClick();
            if (!full) find(reader,"Next question").performClick();
            assertArrayEquals(new int[]{1,0},calls);
            assertNull(find(reader,"Parts diagram"));
            find(reader,full ? "Reveal answer for question 2" : "Reveal answer").performClick();
            assertNotNull(find(reader,"Parts diagram"));
            assertNull(find(reader,"A3",true));
            find(reader,full ? "Hide answer for question 2" : "Hide answer").performClick();
            assertNull(find(reader,"Parts diagram"));
            find(reader,full ? "Reveal answer for question 2" : "Reveal answer").performClick();
            assertArrayEquals(new int[]{1,1},calls);
        }
    }

    @Test public void imagingRevealsTheAnnotatedFilmWithOnlyTheFirstAnswer() throws Exception {
        var context = org.robolectric.RuntimeEnvironment.getApplication();
        var questions = new org.json.JSONArray();
        for (int i=1; i<=3; i++)
            questions.put(new org.json.JSONObject().put("question","Q"+i).put("answer","A"+i));
        var image = android.graphics.Bitmap.createBitmap(32,40,android.graphics.Bitmap.Config.ARGB_8888);
        for (var category : ToacsCategory.values()) if (category.isImagingBook()) {
            var item = new org.json.JSONObject().put("id",category.id+"-01").put("system",category.tipsTitle())
                    .put("originalPdf",category.id+"/station-01.pdf").put("questions",questions)
                    .put("scenario","Read the image.").put("scenarioImageCaption","Study image")
                    .put("answerImage",category.id+"/parts-01.jpg")
                    .put("answerImageQuestion",1).put("answerImageCaption","Annotated image");
            var stations = new org.json.JSONArray().put(item);
            assertNull(RecallReview.find(stations,category.id+"-01.0"));
            assertArrayEquals(new int[]{0,0},RecallReview.find(stations,RecallReview.prompt(item,0)));
            for (boolean full : new boolean[]{true,false}) {
                int[] calls={0};
                var reader = full ? TipsStationView.fullStation(context,item,image,()->{},null,null)
                        : new TipsStationView(context,item,0,n->{},()->{},()->{},null,null,image);
                reader.setAnswerImageLoader(()->{calls[0]++; return image;});
                assertNotNull(find(reader,"Study image"));
                assertNotNull(find(reader,"Original print · includes answers"));
                assertNull(find(reader,"Annotated image"));
                assertEquals(0,calls[0]);
                find(reader,full ? "Reveal answer for question 1" : "Reveal answer").performClick();
                assertNotNull(find(reader,"Annotated image"));
                assertNull(find(reader,"A2",true));
                find(reader,full ? "Hide answer for question 1" : "Hide answer").performClick();
                if (!full) find(reader,"Next question").performClick();
                find(reader,full ? "Reveal answer for question 2" : "Reveal answer").performClick();
                assertNull(find(reader,"Annotated image"));
                assertEquals(1,calls[0]);
            }
        }
    }

    @Test public void miscellaneousDiagramLoadsOnlyOnRevealingQuestionTwo() throws Exception {
        checkIllustratedReader(ToacsCategory.TIPS_MISCELLANEOUS);
    }

    @Test public void fundoscopyKeepsFourProtectedStationsAndFiveQuizGroups() throws Exception {
        var category = ToacsCategory.TIPS_FUNDOSCOPY;
        var context = org.robolectric.RuntimeEnvironment.getApplication();
        assertSame(category, ToacsCategory.fromId("tipsfundoscopy"));
        assertEquals("toacs-tips", category.examSection());
        assertTrue(TipsProtectedPack.illustrated(category));
        assertFalse(category.acceptsRevision(1));
        assertTrue(category.acceptsRevision(2));
        assertNull(new ToacsCatalog(context).entry(category));
        assertEquals(4, category.bundledStationCount);
        var manifest = TipsProtectedPack.forCategory(category).metadata(context).getJSONObject("manifest");
        assertEquals(2, manifest.getInt("version"));
        assertEquals(4, manifest.getInt("stationCount"));
        var files = manifest.getJSONObject("sha256");
        assertEquals(13, files.length());
        assertTrue(files.has(category.stationFileName()));
        for (int n = 1; n <= 4; n++) {
            String suffix = String.format(java.util.Locale.ROOT, "%02d", n);
            assertTrue(files.has(category.id + "/film-" + suffix + ".jpg"));
            assertTrue(files.has(category.id + "/parts-" + suffix + ".jpg"));
            assertTrue(files.has(category.id + "/study-" + suffix + ".pdf"));
        }
        var quiz = TipsQuizBank.Set.forCategory(category);
        assertSame(TipsQuizBank.Set.FUNDUS, quiz);
        assertEquals(5, quiz.stations());
        assertEquals(100, quiz.count);
        assertEquals("Group 5", quiz.scopeLabel(5));
        checkIllustratedReader(category);
    }

    private void checkIllustratedReader(ToacsCategory category) throws Exception {
        var questions = new org.json.JSONArray();
        for (int i=1; i<=3; i++)
            questions.put(new org.json.JSONObject().put("question","Q"+i).put("answer","A"+i));
        var station = new org.json.JSONObject().put("system",category.tipsTitle()).put("questions",questions)
                .put("studyPdf",category.id + "/study-01.pdf")
                .put("answerImageQuestion",2).put("answerImageCaption","Diagram");
        var reader = new TipsStationView(org.robolectric.RuntimeEnvironment.getApplication(),
                station,0,n->{},()->{},()->{});
        int[] opened={0};
        reader.addStudyPages(()->opened[0]++);
        find(reader,"Study pages · illustrated answers").performClick();
        assertEquals(1,opened[0]);
        assertNull(find(reader,"Original print · includes answers"));
        int[] loads={0};
        reader.setAnswerImageLoader(()->{
            loads[0]++;
            return android.graphics.Bitmap.createBitmap(32,40,android.graphics.Bitmap.Config.ARGB_8888);
        });
        find(reader,"Reveal answer").performClick();
        assertNull(find(reader,"Diagram"));
        find(reader,"Next question").performClick();
        assertEquals(0,loads[0]);
        assertNull(find(reader,"Diagram"));
        find(reader,"Reveal answer").performClick();
        assertEquals(1,loads[0]);
        View diagram = find(reader,"Diagram");
        assertNotNull(diagram);
        View pan = (View) diagram.getParent();
        int width = View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY);
        int height = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        pan.measure(width,height);
        assertEquals(320,diagram.getMeasuredWidth());
        diagram.performClick();
        pan.measure(width,height);
        assertEquals(640,diagram.getMeasuredWidth());
        diagram.performClick();
        pan.measure(width,height);
        assertEquals(320,diagram.getMeasuredWidth());
        find(reader,"Hide answer").performClick();
        assertNull(find(reader,"Diagram"));
        find(reader,"Reveal answer").performClick();
        assertEquals(1,loads[0]);
        find(reader,"Next question").performClick();
        find(reader,"Reveal answer").performClick();
        assertNull(find(reader,"Diagram"));
        find(reader,"Previous question").performClick();
        assertNull(find(reader,"Diagram"));
        assertEquals(1,loads[0]);
    }

    @Test public void originalStationReaderPreservesPrintAndRevealNavigation() throws Exception {
        var context = org.robolectric.RuntimeEnvironment.getApplication();
        for (var category : new ToacsCategory[]{ToacsCategory.TIPS_NEUROLOGY, ToacsCategory.TIPS_INFECTIOUS,
                ToacsCategory.TIPS_NEPHROLOGY, ToacsCategory.TIPS_EMERGENCIES}) {
            assertFalse(TipsProtectedPack.illustrated(category));
            assertNull(TipsProtectedPack.forCategory(category));
            var station = new org.json.JSONObject().put("system", category.tipsTitle())
                    .put("scenario", "Scenario")
                    .put("questions", new org.json.JSONArray()
                            .put(new org.json.JSONObject().put("question", "Q1").put("answer", "A1"))
                            .put(new org.json.JSONObject().put("question", "Q2").put("answer", "A2")))
                    .put("originalPdf", category.id + "/station-01.pdf");
            int[] events = {0,0,0,0};
            var reader = new TipsStationView(context, station, 0, n->events[0]=n, ()->events[1]++, ()->{},
                    ()->events[2]++, ()->events[3]++, null);
            assertNull(find(reader, "Study pages · illustrated answers"));
            find(reader, "Original print · includes answers").performClick();
            assertFalse(find(reader, "Next question").isEnabled());
            find(reader, "Reveal answer").performClick();
            assertNotNull(find(reader, "Hide answer"));
            find(reader, "Next question").performClick();
            assertEquals(1,events[0]);
            find(reader, "Previous question").performClick();
            find(reader, "Previous station").performClick();
            find(reader, "Next station").performClick();
            assertArrayEquals(new int[]{0,1,1,1}, events);
        }
    }

    @Test public void revisedClinicalBooksUsePrivatePacksAndSeparateStationQuizzes() throws Exception {
        var context = org.robolectric.RuntimeEnvironment.getApplication();
        for (var category : new ToacsCategory[]{ToacsCategory.TIPS_GASTRO, ToacsCategory.TIPS_RHEUM,
                ToacsCategory.TIPS_ENDO, ToacsCategory.TIPS_HEME}) {
            assertEquals("toacs-tips", category.examSection());
            assertTrue(TipsStationView.supportsFullStation(category));
            assertNull(new ToacsCatalog(context).entry(category));
            var quiz = TipsQuizBank.Set.forCategory(category);
            assertEquals(100,quiz.count);
            assertEquals(category.id, "tips" + quiz.slug);
            assertEquals(category == ToacsCategory.TIPS_GASTRO ? 13 : category == ToacsCategory.TIPS_RHEUM ? 10
                    : category == ToacsCategory.TIPS_ENDO ? 11 : 7, quiz.stations());
            var manifest = TipsProtectedPack.forCategory(category).metadata(context).getJSONObject("manifest");
            assertEquals(quiz.stations(),manifest.getInt("stationCount"));
            var files = manifest.getJSONObject("sha256");
            assertTrue(files.has(category.stationFileName()));
            assertTrue(files.has(category.id+"/index.pdf"));
            for(int n=1;n<=quiz.stations();n++)
                assertTrue(files.has(category.id+String.format(java.util.Locale.ROOT,"/station-%02d.pdf",n)));
        }
        assertNull(TipsQuizBank.Set.forCategory(ToacsCategory.GASTRO));
        assertNull(TipsQuizBank.Set.forCategory(ToacsCategory.RHEUM));
        assertNull(TipsQuizBank.Set.forCategory(ToacsCategory.ENDO));
        assertNull(TipsQuizBank.Set.forCategory(ToacsCategory.HEME));
    }

    @Test public void tipsCatalogKeepsOriginalSystemsAndAddsProtectedImagingBooks() throws Exception {
        var ids = new java.util.ArrayList<String>();
        for (var item : ToacsCategory.values()) if (item.isTips()) ids.add(item.id);
        assertEquals(java.util.Arrays.asList("tipsneurology","tipsinfectious","tipsnephrology",
                "tipsemergencies","tipsmiscellaneous","tipsecg","tipsinstruments",
                "tipsscan","tipschest","tipsspine","tipshand","tipsskull","tipsfundoscopy",
                "tipsgastroenterology","tipsrheumatology","tipsendocrinology","tipshematology"), ids);
        var context = org.robolectric.RuntimeEnvironment.getApplication();
        int[] counts = {13,10,2,4,5};
        int index = 0;
        for (var category : ToacsCategory.values()) if (category.isImagingBook()) {
            assertEquals("toacs-tips", category.examSection());
            assertNull(new ToacsCatalog(context).entry(category));
            for (int revision=1; revision<5; revision++) assertFalse(category.acceptsRevision(revision));
            assertTrue(category.acceptsRevision(5));
            var book = TipsProtectedPack.forCategory(category).metadata(context).getJSONObject("manifest");
            assertEquals(5,book.getInt("version"));
            int count = counts[index++];
            assertEquals(count,book.getInt("stationCount"));
            var files = book.getJSONObject("sha256");
            assertEquals(count * 3 + 2,files.length());
            assertTrue(files.has(category.stationFileName()));
            assertTrue(files.has(category.id + "/index.pdf"));
            for (int number=1; number<=count; number++) {
                String suffix=String.format(java.util.Locale.ROOT,"%02d",number);
                assertTrue(files.has(category.id + "/film-"+suffix+".jpg"));
                assertTrue(files.has(category.id + "/parts-"+suffix+".jpg"));
                assertTrue(files.has(category.id + "/station-"+suffix+".pdf"));
            }
        }
        assertEquals(counts.length,index);
    }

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
            var misc=ToacsCategory.TIPS_MISCELLANEOUS;
            assertNull(new ToacsCatalog(activity).entry(misc));
            assertFalse(misc.acceptsScenarioImage("tipsecg/trace-01.jpg"));
            assertFalse(misc.acceptsOriginalPdf("tipsmiscellaneous/../station-01.pdf"));
            var download=TipsProtectedPack.forCategory(misc);
            assertSame(misc,download.category);
            var manifest=download.metadata(activity).getJSONObject("manifest");
            assertEquals(misc.id,manifest.getString("category"));
            assertEquals(5,manifest.getInt("stationCount"));
            assertEquals(2,manifest.getInt("version"));
            assertTrue(TipsProtectedPack.illustrated(misc));
            var hashes=manifest.getJSONObject("sha256");
            assertTrue(hashes.has(misc.stationFileName()));
            assertEquals(16, hashes.length());
            for (int station = 1; station <= 5; station++) {
                String suffix = String.format(java.util.Locale.ROOT, "%02d", station);
                assertTrue(hashes.has(misc.id + "/study-" + suffix + ".pdf"));
                assertTrue(hashes.has(misc.id + "/film-" + suffix + ".jpg"));
                assertTrue(hashes.has(misc.id + "/parts-" + suffix + ".jpg"));
                assertFalse(hashes.has(misc.id + "/station-" + suffix + ".pdf"));
            }
            assertFalse(download.updateAvailable(0));
            assertTrue(download.updateAvailable(1));
            assertEquals("Update station content",download.updateLabel(5));
            assertFalse(download.updateAvailable(2));
            assertNull(TipsProtectedPack.forCategory(ToacsCategory.INSTRUMENTS));
            var instruments=ToacsCategory.TIPS_INSTRUMENTS;
            system.invoke(activity,instruments);
            opened=Shadows.shadowOf(activity).getNextStartedActivity();
            assertEquals(TipsActivity.class.getName(),opened.getComponent().getClassName());
            assertEquals(instruments.id,opened.getStringExtra("tips.section"));
            assertEquals("toacs-tips",instruments.examSection());
            assertNull(new ToacsCatalog(activity).entry(instruments));
            assertFalse(instruments.acceptsRevision(1));
            assertFalse(instruments.acceptsRevision(2));
            assertFalse(instruments.acceptsRevision(3));
            assertTrue(instruments.acceptsRevision(4));
            var book=TipsProtectedPack.forCategory(instruments).metadata(activity).getJSONObject("manifest");
            assertEquals(12,book.getInt("stationCount"));
            assertEquals(4,book.getInt("version"));
            var files=book.getJSONObject("sha256");
            assertEquals(38,files.length());
            assertTrue(files.has(instruments.stationFileName()));
            assertTrue(files.has("tipsinstruments/index.pdf"));
            for (int number=1; number<=12; number++) {
                String suffix=String.format(java.util.Locale.ROOT,"%02d",number);
                assertTrue(files.has("tipsinstruments/film-"+suffix+".jpg"));
                assertTrue(files.has("tipsinstruments/parts-"+suffix+".jpg"));
                assertTrue(files.has("tipsinstruments/station-"+suffix+".pdf"));
            }
            assertEquals("7,12",preferences.getString("study.legacy.bookmarks",""));
        } finally {controller.pause().stop().destroy();}
    }
}
