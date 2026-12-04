package com.slashpromo.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class SmartLibraryInstrumentedTest {
    @Test public void shelfRendersAndRoutesAtPhoneWidths() {
        try (ActivityScenario<SupportActivity> scenario = ActivityScenario.launch(SupportActivity.class)) {
            scenario.onActivity(host -> {
                AtomicInteger opens = new AtomicInteger();
                Runnable ignore = () -> {};
                SmartLibraryView shelf = new SmartLibraryView(host);
                ViewGroup root = shelf.dashboard.root;
                host.setContentView(root);
                shelf.header(ignore, ignore, ignore);
                shelf.resume("Clinical Medicine", 375, 500, opens::incrementAndGet);
                shelf.shelf("All books", 3, ignore);
                shelf.book("Clinical Medicine", "Medicine", true, "Page 375 of 500", 75,
                        opens::incrementAndGet, ignore, ignore);
                shelf.book("Bedside ECG", "Cardiology", false, "Page 42 of 180", 23,
                        opens::incrementAndGet, ignore, ignore);
                shelf.book("Clinical Examination", "", false, "Not started", -1,
                        opens::incrementAndGet, ignore, ignore);
                shelf.navigation(ignore, ignore, ignore);

                File directory = new File(host.getExternalFilesDir(null), "exam-menu-test-artifacts");
                assertTrue(directory.isDirectory() || directory.mkdirs());
                render(root, 390, 844, new File(directory, "smart-library.png"));
                View title = bookTitle(root, "Bedside ECG");
                assertNotNull("Book title needs a direct tap action", title);
                assertTrue(clickableAncestor(title).performClick());
                assertEquals(1, opens.get());

                enlargeText(root);
                render(root, 320, 720, new File(directory, "smart-library-compact.png"));
                TextView compactTitle = bookTitle(root, "Clinical Examination");
                assertNotNull(compactTitle);
                assertNotNull(compactTitle.getLayout());
                assertTrue("The compact book title has no text area", compactTitle.getLayout().getWidth() > 0);
                int lastLine = compactTitle.getLayout().getLineCount() - 1;
                assertTrue(lastLine >= 0);
                assertEquals("The compact shelf must show the complete book title",
                        0, compactTitle.getLayout().getEllipsisCount(lastLine));
                assertTrue("The shelf row must retain a 48dp tap target",
                        clickableAncestor(compactTitle).getHeight() >= dp(root, 48));
            });
        }
    }

    private static TextView bookTitle(ViewGroup root, String text) {
        ArrayList<View> matches = new ArrayList<>();
        root.findViewsWithText(matches, text, View.FIND_VIEWS_WITH_TEXT);
        for (View match : matches) {
            if (match instanceof TextView && text.contentEquals(((TextView) match).getText())) {
                return (TextView) match;
            }
        }
        return null;
    }

    private static View clickableAncestor(View view) {
        while (!view.isClickable() && view.getParent() instanceof View) {
            view = (View) view.getParent();
        }
        assertTrue("Missing book action", view.isClickable());
        return view;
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

    private static int dp(View view, int value) {
        return Math.round(value * view.getResources().getDisplayMetrics().density);
    }

    private static void render(View view, int widthDp, int heightDp, File target) {
        int width = dp(view, widthDp);
        int height = dp(view, heightDp);
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try (FileOutputStream output = new FileOutputStream(target)) {
            view.draw(new Canvas(bitmap));
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
        } catch (IOException failure) {
            throw new AssertionError("Could not save the library preview", failure);
        } finally {
            bitmap.recycle();
        }
    }
}
