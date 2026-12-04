package com.slashpromo.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.View;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Records the book navigation layouts exercised by the synthetic airplane-mode fixture. */
final class ShortCaseLayoutChecks {
    static void capture(ShortCaseBookActivity activity, String name) {
        View root = activity.root;
        View decor = activity.getWindow().getDecorView();
        int width = root.getWidth() > 0 ? root.getWidth() : decor.getWidth();
        int height = root.getHeight() > 0 ? root.getHeight() : decor.getHeight();
        assertTrue("Expected a visible book layout", width > 0 && height > 0);
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);

        File directory = new File(activity.getExternalFilesDir(null), "exam-menu-test-artifacts");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        Bitmap image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try (FileOutputStream file = new FileOutputStream(new File(directory, name + ".png"))) {
            root.draw(new Canvas(image));
            assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, file));
            if (name.equals("book-home") && ShortCaseLibraryUi.compact(activity)
                    && width >= activity.dp(320) && height >= activity.dp(600)
                    && Math.abs(activity.getResources().getConfiguration().fontScale - 1f) < 0.01f) {
                checkCompactHome(activity, image);
            }
        } catch (IOException failure) {
            throw new AssertionError("Could not save the synthetic book layout", failure);
        } finally {
            image.recycle();
        }
    }

    private static void checkCompactHome(ShortCaseBookActivity activity, Bitmap image) {
        ArrayList<View> matches = new ArrayList<>();
        activity.root.findViewsWithText(matches, "Short Cases in Clinical Medicine", View.FIND_VIEWS_WITH_TEXT);
        assertEquals(1, matches.size());
        assertTrue("Book title exceeded two lines", ((TextView) matches.get(0)).getLineCount() <= 2);
        int previousBottom = activity.root.getPaddingTop();
        for (String name : new String[]{"Clinical chapters", "Interpretations", "System collections"}) {
            matches.clear();
            activity.root.findViewsWithText(matches, name, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            assertEquals("Expected one browse target for " + name, 1, matches.size());
            View row = matches.get(0);
            assertTrue(name + " must be tappable", row.isClickable() && row.getHeight() >= activity.dp(48));
            Rect visible = new Rect();
            assertTrue(name + " is offscreen", row.getGlobalVisibleRect(visible));
            assertEquals(name + " is vertically clipped", row.getHeight(), visible.height());
            assertEquals(name + " is horizontally clipped", row.getWidth(), visible.width());
            Rect bounds = new Rect();
            row.getDrawingRect(bounds);
            activity.root.offsetDescendantRectToMyCoords(row, bounds);
            assertTrue(name + " overlaps another row or the system navigation bar",
                    bounds.top >= previousBottom && bounds.bottom <= image.getHeight() - activity.root.getPaddingBottom());
            previousBottom = bounds.bottom;
            boolean hasInk = false;
            for (int y = bounds.top; y < bounds.bottom && !hasInk; y++) {
                for (int x = bounds.left + bounds.width() / 4; x < bounds.centerX(); x++) {
                    if (image.getPixel(x, y) == ShortCaseLibraryUi.INK) { hasInk = true; break; }
                }
            }
            assertTrue("The captured row does not show the " + name + " label", hasInk);
        }
    }

    private ShortCaseLayoutChecks() {}
}
