package com.slashpromo.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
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
        } catch (IOException failure) {
            throw new AssertionError("Could not save the synthetic book layout", failure);
        } finally {
            image.recycle();
        }
    }

    private ShortCaseLayoutChecks() {}
}
