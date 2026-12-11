package com.slashpromo.app;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, application=Application.class)
public class TipsStationViewTest {
    private ActivityController<Activity> controller;
    private Activity activity;
    private TipsStationView view;
    private final AtomicInteger saved = new AtomicInteger(-1), finished = new AtomicInteger(), original = new AtomicInteger();

    @Before public void create() {
        controller = Robolectric.buildActivity(Activity.class).setup(); activity = controller.get();
    }
    @After public void close() { controller.pause().stop().destroy(); }

    static JSONObject fixture() throws Exception {
        JSONArray questions = new JSONArray();
        for (int i = 1; i <= 3; i++) {
            JSONObject question = new JSONObject().put("question", "Synthetic question " + i + "?")
                    .put("answer", "Synthetic answer " + i);
            if (i == 3) question.put("clinicalUpdate", "Separately reviewed teaching update")
                    .put("references", new JSONArray().put("https://example.org/teaching"));
            questions.put(question);
        }
        return new JSONObject().put("scenario", "Synthetic case without a diagnosis in its heading.")
                .put("questions", questions);
    }

    private void open(int position) throws Exception { open(fixture(), position); }

    private void open(JSONObject station, int position) throws Exception {
        view = new TipsStationView(activity, station, position, saved::set, original::incrementAndGet, finished::incrementAndGet);
        ScrollView scroll = new ScrollView(activity); scroll.addView(view); activity.setContentView(scroll);
    }

    @Test public void eachQuestionRequiresRevealAndFutureAnswersStayHidden() throws Exception {
        open(0);
        assertEquals(0, saved.get());
        assertNull(text(view, "Synthetic answer 1"));
        assertNull(text(view, "Synthetic question 2?"));
        assertFalse(button("Next question").isEnabled());
        button("Reveal answer").performClick();
        assertNotNull(text(view, "Synthetic answer 1"));
        button("Hide answer").performClick();
        assertNull(text(view, "Synthetic answer 1"));
        button("Next question").performClick();
        assertEquals(1, saved.get());
        assertNotNull(text(view, "Synthetic question 2?"));
        assertNull(text(view, "Synthetic answer 2"));
        assertNull(text(view, "Synthetic answer 1"));
        assertFalse(button("Next question").isEnabled());
    }

    @Test public void previousRestartAndResumeHideAnswersAndKeepPosition() throws Exception {
        open(2);
        assertEquals(2, saved.get());
        assertNull(text(view, "Separately reviewed teaching update"));
        button("Reveal answer").performClick();
        assertNotNull(text(view, "Clinical update · separate from the PDF"));
        assertNotNull(text(view, "Separately reviewed teaching update"));
        button("Previous question").performClick();
        assertEquals(1, saved.get());
        assertNull(text(view, "Separately reviewed teaching update"));
        open(saved.get());
        assertNotNull(text(view, "Synthetic question 2?"));
        assertNull(text(view, "Synthetic answer 2"));
        button("Restart station").performClick();
        assertEquals(0, saved.get());
        assertNotNull(text(view, "Synthetic question 1?"));
    }

    @Test public void originalPrintIsExplicitAndCompletionRequiresFinalReveal() throws Exception {
        open(2);
        button("Original print · includes answers").performClick();
        assertEquals(1, original.get());
        assertEquals(2, saved.get());
        assertFalse(button("Finish station").isEnabled());
        button("Reveal answer").performClick();
        button("Finish station").performClick();
        assertEquals(1, finished.get());
    }

    @Test public void stationControlsAndScenarioImageWorkBeforeRevealingAnyAnswer() throws Exception {
        AtomicInteger nextStation=new AtomicInteger();
        Bitmap scan=Bitmap.createBitmap(200,100,Bitmap.Config.ARGB_8888);
        JSONObject station=fixture().put("scenarioImageCaption","CT abdomen from original PDF");
        view=new TipsStationView(activity,station,0,saved::set,original::incrementAndGet,finished::incrementAndGet,
            null,nextStation::incrementAndGet,scan);
        activity.setContentView(view);
        assertFalse(button("Previous station").isEnabled());assertTrue(button("Next station").isEnabled());
        assertNotNull(text(view,"CT abdomen from original PDF"));assertNull(text(view,"Synthetic answer 1"));
        button("Next station").performClick();assertEquals(1,nextStation.get());
        assertNull(text(view,"Synthetic answer 1"));
    }

    @Test public void outOfRangeResumeIsClampedAndOriginalZoomFits() throws Exception {
        open(99); assertEquals(2, view.position());
        open(-1); assertEquals(0, view.position());
        Bitmap image = Bitmap.createBitmap(400, 600, Bitmap.Config.ARGB_8888);
        TipsOriginalReader.PageView page = new TipsOriginalReader.PageView(activity, image);
        page.layout(0, 0, 320, 500);
        page.change(100); assertEquals(8, page.zoom(), 0.001f);
        page.change(0.001f); assertEquals(1, page.zoom(), 0.001f);
        page.change(2); assertEquals(2, page.zoom(), 0.001f);
        page.fitPage(); assertEquals(1, page.zoom(), 0.001f);
        image.recycle();
    }

    @Test public void originalAndAddedTeachingAreSeparatedAndHiddenBeforeReveal() throws Exception {
        JSONObject station = fixture().put("sourceNotes", "Original supplementary note")
                .put("clinicalUpdate", "Current reviewed station guidance")
                .put("reviewedDate", "2026-12-11")
                .put("references", new JSONArray().put("https://example.org/current-guidance"))
                .put("examTips", new JSONArray().put("Synthetic examination pearl"))
                .put("mnemonic", "Synthetic memory aid");
        open(station, 0);
        assertNull(text(view, "Clinical updates & exam tips"));
        assertNull(text(view, "Original supplementary note"));
        assertNull(text(view, "Current reviewed station guidance"));
        assertNull(text(view, "Synthetic memory aid"));
        button("Reveal answer").performClick();
        assertNotNull(text(view, "Synthetic answer 1"));
        assertNotNull(text(view,
                "Clinical guidance has been updated. Review Clinical updates & exam tips before applying treatment."));
        assertNull(text(view, "Current reviewed station guidance"));
        button("Clinical updates & exam tips").performClick();
        assertNotNull(text(view, "Learning notes · separate from the PDF"));
        assertNotNull(text(view, "Current reviewed station guidance"));
        assertNotNull(text(view, "• Synthetic examination pearl"));
        assertNotNull(text(view, "Synthetic memory aid"));
        assertNotNull(text(view, "Reviewed 2026-12-11"));
        assertNotNull(text(view, "https://example.org/current-guidance"));
        assertNull(text(view, "Original supplementary note"));
        button("More from the original PDF").performClick();
        assertNotNull(text(view, "Additional notes from the PDF"));
        assertNotNull(text(view, "Original supplementary note"));
        button("Hide answer").performClick();
        assertNull(text(view, "Current reviewed station guidance"));
        assertNull(text(view, "Original supplementary note"));
        button("Next question").performClick();
        assertNull(text(view, "Clinical updates & exam tips"));
        assertNull(text(view, "Synthetic memory aid"));
    }

    @Test public void legacyStationsDoNotShowEmptyLearningPanels() throws Exception {
        open(0);
        button("Reveal answer").performClick();
        assertNotNull(text(view, "Synthetic answer 1"));
        assertNull(text(view, "Clinical updates & exam tips"));
        assertNull(text(view, "More from the original PDF"));
    }

    @Test public void questionScenarioOverrideFollowsPositionAndDoesNotRevealAnswers() throws Exception {
        JSONObject station = fixture();
        station.getJSONArray("questions").getJSONObject(1).put("scenario", "Second synthetic clinical scenario");
        open(station, 0);
        assertNotNull(text(view, "Synthetic case without a diagnosis in its heading."));
        assertNull(text(view, "Second synthetic clinical scenario"));
        button("Reveal answer").performClick();
        button("Next question").performClick();
        assertNotNull(text(view, "Second synthetic clinical scenario"));
        assertNull(text(view, "Synthetic case without a diagnosis in its heading."));
        assertNull(text(view, "Synthetic answer 2"));
        open(station, saved.get());
        assertNotNull(text(view, "Second synthetic clinical scenario"));
        assertNull(text(view, "Synthetic answer 2"));
        button("Previous question").performClick();
        assertNotNull(text(view, "Synthetic case without a diagnosis in its heading."));
    }

    private Button button(String title) { TextView found = text(view, title); assertNotNull(title, found); return (Button) found; }
    private static TextView text(View view, String label) {
        if (view.getVisibility() != View.VISIBLE) return null;
        if (view instanceof TextView && label.contentEquals(((TextView)view).getText())) return (TextView)view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView result = text(group.getChildAt(i), label); if (result != null) return result;
            }
        }
        return null;
    }
}
