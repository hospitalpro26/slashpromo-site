package com.slashpromo.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.ColorDrawable;
import android.widget.ScrollView;
import android.text.Layout;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Real Android typography, drawable decoding and section controls, using a synthetic resume entry. */
@RunWith(AndroidJUnit4.class)
public class ExamMenuInstrumentedTest {
    // Keep the assertions in the same order as the callbacks in ExamMenuView.sections.
    private static final String[] DESTINATIONS = {"FCPS II TOACS", "TOACS at Your Tips", "Short Cases in Clinical Medicine",
            "Long Cases in Clinical Medicine", "Diagnostic Criteria", "Tuberculosis", "Hepatology", "Oxford Handbook of Clinical Medicine", "CMDT 2026", "Davidson’s Medicine"};

    @Test public void illustratedMenuRendersAndRoutesAtRegularAndCompactWidths() {
        try (ActivityScenario<SupportActivity> host = ActivityScenario.launch(SupportActivity.class)) {
            host.onActivity(activity -> {
                AtomicInteger opened = new AtomicInteger(-1);
                ExamMenuView menu = new ExamMenuView(activity, () -> opened.set(10));
                activity.setContentView(menu);
                assertNull(control(menu, "AI Viva Examiner"));
                menu.viva(null);
                assertNull(control(menu, "AI Viva Examiner"));
                menu.viva(() -> opened.set(12));
                View viva = control(menu, "AI Viva Examiner");
                assertNotNull(viva);
                assertTrue(viva.performClick());
                assertEquals(12, opened.get());
                menu.sections(() -> opened.set(0), () -> opened.set(1), () -> opened.set(2),
                        () -> opened.set(3), () -> opened.set(4), () -> opened.set(5), () -> opened.set(6), () -> opened.set(7), () -> opened.set(8), () -> opened.set(9));
                assertNull(control(menu, "Resume station"));
                assertNotNull(control(menu, "DRs Clinical"));
                for (int i = 0; i < DESTINATIONS.length; i++) {
                    View destination = control(menu, DESTINATIONS[i]);
                    assertNotNull(DESTINATIONS[i], destination);
                    assertTrue(destination.performClick());
                    assertEquals(i, opened.get());
                }
                assertTrue(control(menu, "Library menu").performClick());
                assertEquals(10, opened.get());
                menu.resume("Gastroenterology · Question 5", () -> opened.set(11));
                View resume = control(menu, "Resume station");
                assertEquals("Resume station, Gastroenterology · Question 5", resume.getContentDescription());
                assertTrue(resume.performClick());
                assertEquals(11, opened.get());

                File output = new File(activity.getExternalFilesDir(null), "exam-menu-test-artifacts");
                assertTrue(output.isDirectory() || output.mkdirs());
                render(menu, 390, 844, new File(output, "exam-menu.png"));
                enlargeText(menu);
                render(menu, 320, 735, new File(output, "exam-menu-compact.png"));
            });
        }
    }

    @Test public void examSharesTheDashboardPaperWordmarkAndTextColors() {
        try (ActivityScenario<SupportActivity> host = ActivityScenario.launch(SupportActivity.class)) {
            host.onActivity(activity -> {
                ExamMenuView menu = new ExamMenuView(activity, () -> { });
                activity.setContentView(menu);
                menu.sections(() -> { }, null, null, null, null, null, null, null, null, null);
                assertTrue(menu.content.getParent() instanceof ScrollView);
                ScrollView scroll = (ScrollView) menu.content.getParent();
                assertEquals(HomeDashboard.PAPER, ((ColorDrawable) scroll.getBackground()).getColor());
                assertNull(menu.content.getBackground());
                assertEquals(HomeDashboard.BLUE, label(menu, "Slashview").getCurrentTextColor());
                assertEquals(HomeDashboard.INK, label(menu, "Exam").getCurrentTextColor());
                assertEquals(HomeDashboard.INK, label(menu, "FCPS II TOACS").getCurrentTextColor());
                assertEquals(HomeDashboard.MUTED, label(menu, "Station practice").getCurrentTextColor());
            });
        }
    }

    private static TextView label(View view, String value) {
        if (view instanceof TextView && value.contentEquals(((TextView) view).getText())) return (TextView) view;
        if (view instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) view;
            for (int i = 0; i < parent.getChildCount(); ++i) {
                TextView result = label(parent.getChildAt(i), value);
                if (result != null) return result;
            }
        }
        return null;
    }

    @Test public void allowedTipsCanOpenWhenOtherSectionsAreUnavailable() {
        try (ActivityScenario<SupportActivity> host = ActivityScenario.launch(SupportActivity.class)) {
            host.onActivity(activity -> {
                AtomicInteger opened = new AtomicInteger();
                ExamMenuView menu = new ExamMenuView(activity, () -> { });
                activity.setContentView(menu);
                menu.sections(null, opened::incrementAndGet, null, null, null, null, null, null, null, null);
                assertNull(control(menu, "FCPS II TOACS"));
                assertNull(control(menu, "DRs Clinical"));
                assertNull(control(menu, "CMDT 2026"));
                assertNull(control(menu, "Oxford Handbook of Clinical Medicine"));
                assertTrue(control(menu, "TOACS at Your Tips").performClick());
                assertEquals(1, opened.get());
            });
        }
    }

    private static View control(View view, String label) {
        CharSequence description = view.getContentDescription();
        if (view.isClickable() && description != null && (description.toString().equals(label)
                || description.toString().startsWith(label + ", "))) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = control(group.getChildAt(i), label);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void enlargeText(View view) {
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            text.setTextSize(TypedValue.COMPLEX_UNIT_PX, text.getTextSize() * 1.3f);
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) enlargeText(group.getChildAt(i));
        }
    }

    private static void render(ExamMenuView menu, int widthDp, int heightDp, File target) {
        float density = menu.getResources().getDisplayMetrics().density;
        int width = Math.round(widthDp * density), height = Math.round(heightDp * density);
        menu.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        menu.layout(0, 0, width, height);
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try (FileOutputStream output = new FileOutputStream(target)) {
            menu.draw(new Canvas(bitmap));
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
        } catch (IOException exception) {
            throw new AssertionError(exception);
        } finally {
            bitmap.recycle();
        }
        checkText(menu);
    }

    private static void checkText(View view) {
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            Layout layout = text.getLayout();
            assertNotNull(text.getText().toString(), layout);
            assertEquals(text.getText().length(), layout.getLineEnd(layout.getLineCount() - 1));
            for (int i = 0; i < layout.getLineCount(); i++) {
                assertEquals(text.getText().toString(), 0, layout.getEllipsisCount(i));
            }
            assertTrue(text.getText() + " needs " + layout.getHeight() + " px of text height, view has "
                    + text.getHeight() + " px at width " + text.getWidth(), layout.getHeight() <= text.getHeight());
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) checkText(group.getChildAt(i));
        }
    }
}
