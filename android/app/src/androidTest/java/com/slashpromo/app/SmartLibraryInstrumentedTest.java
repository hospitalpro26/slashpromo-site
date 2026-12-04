package com.slashpromo.app;

import android.app.Activity;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.text.Layout;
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
                Resources resources = host.getResources();
                Configuration original = new Configuration(resources.getConfiguration());
                File directory = new File(host.getExternalFilesDir(null), "exam-menu-test-artifacts");
                assertTrue(directory.isDirectory() || directory.mkdirs());
                try {
                    ViewGroup regular = renderPhone(host, original, 390, 844, 1f,
                            new File(directory, "smart-library.png"));
                    float regularTitleSize = bookTitle(regular, "Bedside ECG").getTextSize();
                    ViewGroup compact = renderPhone(host, original, 320, 720, 1.3f,
                            new File(directory, "smart-library-compact.png"));
                    TextView compactTitle = bookTitle(compact, "Clinical Examination");
                    assertTrue(compactTitle.getTextSize() > regularTitleSize);
                    Layout layout = compactTitle.getLayout();
                    assertNotNull(layout);
                    assertTrue("The compact book title has no text area", layout.getWidth() > 0);
                    int lastLine = layout.getLineCount() - 1;
                    assertTrue(lastLine >= 0);
                    assertEquals("The compact shelf must show the complete book title",
                            0, layout.getEllipsisCount(lastLine));
                    assertTrue("The shelf row must retain a 48dp tap target",
                            clickableAncestor(compactTitle).getHeight() >= dp(compact, 48));
                } finally {
                    resources.updateConfiguration(original, null);
                }
            });
        }
    }

    private static ViewGroup renderPhone(Activity host, Configuration original, int width, int height,
                                         float fontScale, File target) {
        // Request the actual configuration before creating the views so adaptive layouts and sp
        // metrics use the same device width and font size as the bitmap we capture.
        Configuration device = new Configuration(original);
        device.screenWidthDp = width;
        device.screenHeightDp = height;
        device.smallestScreenWidthDp = width;
        device.fontScale = fontScale;
        host.getResources().updateConfiguration(device, null);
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
        render(root, width, height, target);
        TextView title = bookTitle(root, "Bedside ECG");
        assertTrue(clickableAncestor(title).performClick());
        assertEquals(1, opens.get());
        for (String name : new String[]{"Home", "Library", "Study"}) {
            TextView caption = bookTitle(root, name);
            ViewGroup tab = (ViewGroup) clickableAncestor(caption);
            View icon = tab.getChildAt(0);
            Layout layout = caption.getLayout();
            assertNotNull(layout);
            float inkCenter = caption.getLeft() + caption.getCompoundPaddingLeft()
                    + (layout.getLineLeft(0) + layout.getLineRight(0)) / 2f;
            assertEquals(name + " caption should sit under its icon",
                    icon.getLeft() + icon.getWidth() / 2f, inkCenter, dp(root, 2));
        }
        return root;
    }

    private static TextView bookTitle(ViewGroup root, String text) {
        ArrayList<View> matches = new ArrayList<>();
        root.findViewsWithText(matches, text, View.FIND_VIEWS_WITH_TEXT);
        for (View match : matches) {
            if (match instanceof TextView && text.contentEquals(((TextView) match).getText())) {
                return (TextView) match;
            }
        }
        throw new AssertionError("Missing visible text " + text);
    }

    private static View clickableAncestor(View view) {
        while (!view.isClickable() && view.getParent() instanceof View) {
            view = (View) view.getParent();
        }
        assertTrue("Missing book action", view.isClickable());
        return view;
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
