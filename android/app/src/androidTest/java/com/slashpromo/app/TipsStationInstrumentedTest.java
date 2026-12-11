package com.slashpromo.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import android.net.ConnectivityManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Real offline page rendering and exam controls with a generated non-clinical fixture. */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=29)
public class TipsStationInstrumentedTest {
    @Test public void sequentialPracticeAndTwoOriginalPagesWorkWithoutNetwork() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        int airplane = Settings.Global.getInt(context.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0);
        File pdf = new File(context.getCacheDir(), "tips-synthetic-station.pdf");
        createPdf(pdf);
        AtomicReference<TipsOriginalReader> dialog = new AtomicReference<>();
        AtomicInteger finished = new AtomicInteger();
        context.getSharedPreferences("tips-device-test", 0).edit().clear().commit();
        try {
            ShortCaseOfflineInstrumentedTest.shell("cmd connectivity airplane-mode enable");
            ShortCaseOfflineInstrumentedTest.awaitAirplaneNetworkShutdown(
                    (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE));
            try (ActivityScenario<SupportActivity> app = ActivityScenario.launch(SupportActivity.class)) {
                try {
                    app.onActivity(activity -> attach(activity, pdf, dialog, finished));
                    app.onActivity(activity -> {
                        View root = activity.findViewById(android.R.id.content);
                        assertNull(text(root, "Synthetic diagnosis"));
                        assertNull(text(root, "Clinical updates & exam tips"));
                        assertNull(text(root, "Synthetic station update"));
                        assertFalse(text(root, "Next question").isEnabled());
                        tap(root, "Reveal answer");
                        assertNotNull(text(root, "Synthetic diagnosis"));
                        assertNotNull(text(root,
                                "Clinical guidance has been updated. Review Clinical updates & exam tips before applying treatment."));
                        assertNull(text(root, "Synthetic station update"));
                        tap(root, "Clinical updates & exam tips");
                        assertNotNull(text(root, "Learning notes · separate from the PDF"));
                        assertNotNull(text(root, "Synthetic station update"));
                        assertNotNull(text(root, "• Synthetic exam pearl"));
                        assertNotNull(text(root, "Synthetic mnemonic"));
                        assertNotNull(text(root, "https://example.org/reviewed-teaching"));
                        tap(root, "More from the original PDF");
                        assertNotNull(text(root, "Synthetic original source note"));
                        tap(root, "Hide answer"); assertNull(text(root, "Synthetic diagnosis"));
                        assertNull(text(root, "Synthetic station update"));
                        assertNull(text(root, "Synthetic original source note"));
                        tap(root, "Next question");
                        assertNotNull(text(root, "How would you investigate?"));
                        assertNull(text(root, "Synthetic investigation"));
                    });
                    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                    app.onActivity(activity -> capture(activity, activity.findViewById(android.R.id.content), "toacs-tips-question.png"));
                    app.recreate();
                    app.onActivity(activity -> {
                        attach(activity, pdf, dialog, finished);
                        View root = activity.findViewById(android.R.id.content);
                        assertNotNull(text(root, "Question 2 of 3"));
                        assertNull(text(root, "Synthetic investigation"));
                        tap(root, "Reveal answer"); tap(root, "Next question");
                        assertNull(text(root, "Separate current teaching note"));
                        tap(root, "Reveal answer");
                        assertNotNull(text(root, "Synthetic management"));
                        assertNotNull(text(root, "Separate current teaching note"));
                        tap(root, "Previous question"); assertNull(text(root, "Synthetic investigation"));
                        tap(root, "Restart station"); assertNotNull(text(root, "Question 1 of 3"));
                        tap(root, "Original print · includes answers");
                    });
                    awaitPage(app, dialog, "Original page 1 · 1 of 2 · Pinch to zoom");
                    AtomicInteger firstColor = new AtomicInteger();
                    app.onActivity(activity -> {
                        View root = dialog.get().getWindow().getDecorView();
                        TipsOriginalReader.PageView page = page(root);
                        assertNotNull(page); firstColor.set(center(page));
                        assertFalse(description(root, "Previous original page").isEnabled());
                        description(root, "Zoom in").performClick(); assertTrue(page.zoom() > 1);
                        description(root, "Fit original page").performClick(); assertEquals(1, page.zoom(), 0.001f);
                        capture(activity, root, "toacs-tips-original.png");
                        description(root, "Next original page").performClick();
                    });
                    awaitPage(app, dialog, "Original page 2 · 2 of 2 · Pinch to zoom");
                    app.onActivity(activity -> {
                        View root = dialog.get().getWindow().getDecorView();
                        assertNotEquals("Second original page renders its own source", firstColor.get(), center(page(root)));
                        assertFalse(description(root, "Next original page").isEnabled());
                        description(root, "Previous original page").performClick();
                    });
                    awaitPage(app, dialog, "Original page 1 · 1 of 2 · Pinch to zoom");
                    app.onActivity(activity -> {
                        tap(dialog.get().getWindow().getDecorView(), "Back to station");
                        View root = activity.findViewById(android.R.id.content);
                        assertNotNull(text(root, "Question 1 of 3"));
                        assertNull(text(root, "Synthetic diagnosis"));
                        for (int i = 0; i < 2; i++) { tap(root, "Reveal answer"); tap(root, "Next question"); }
                        tap(root, "Reveal answer"); tap(root, "Finish station"); assertEquals(1, finished.get());
                    });
                } finally {
                    app.onActivity(activity -> { if (dialog.get() != null) dialog.get().dismiss(); });
                }
            }
        } finally {
            pdf.delete(); context.getSharedPreferences("tips-device-test", 0).edit().clear().commit();
            if (airplane == 0) ShortCaseOfflineInstrumentedTest.shell("cmd connectivity airplane-mode disable");
        }
    }

    @Test public void originalIndexStartsAtItsOwnPageAndClampsSavedPage() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File pdf = new File(context.getCacheDir(), "tips-synthetic-index.pdf");
        createPdf(pdf, 3);
        AtomicReference<TipsOriginalReader> dialog = new AtomicReference<>();
        try (ActivityScenario<SupportActivity> app = ActivityScenario.launch(SupportActivity.class)) {
            try {
                app.onActivity(activity -> {
                    TipsOriginalReader reader = new TipsOriginalReader(activity, pdf, new int[]{16, 17, 18}, 2);
                    dialog.set(reader); reader.show();
                });
                awaitPage(app, dialog, "Original page 18 · 3 of 3 · Pinch to zoom");
                app.onActivity(activity -> {
                    View root = dialog.get().getWindow().getDecorView();
                    assertFalse(description(root, "Next original page").isEnabled());
                    assertTrue(description(root, "Previous original page").isEnabled());
                    description(root, "Previous original page").performClick();
                });
                awaitPage(app, dialog, "Original page 17 · 2 of 3 · Pinch to zoom");
                app.onActivity(activity -> {
                    dialog.get().dismiss();
                    TipsOriginalReader reader = new TipsOriginalReader(activity, pdf, new int[]{16, 17, 18}, 99);
                    dialog.set(reader); reader.show();
                });
                awaitPage(app, dialog, "Original page 18 · 3 of 3 · Pinch to zoom");
                app.onActivity(activity -> {
                    dialog.get().dismiss();
                    TipsOriginalReader reader = new TipsOriginalReader(activity, pdf, new int[]{16, 17, 18}, -1);
                    dialog.set(reader); reader.show();
                });
                awaitPage(app, dialog, "Original page 16 · 1 of 3 · Pinch to zoom");
            } finally {
                app.onActivity(activity -> { if (dialog.get() != null) dialog.get().dismiss(); });
            }
        } finally { pdf.delete(); }
    }

    private static void attach(SupportActivity activity, File pdf,
                               AtomicReference<TipsOriginalReader> dialog, AtomicInteger finished) {
        try {
            android.content.SharedPreferences prefs = activity.getSharedPreferences("tips-device-test", 0);
            JSONObject station = new JSONObject().put("scenario", "A synthetic examination scenario used to test offline learning.")
                    .put("sourceNotes", "Synthetic original source note")
                    .put("clinicalUpdate", "Synthetic station update")
                    .put("examTips", new JSONArray().put("Synthetic exam pearl"))
                    .put("mnemonic", "Synthetic mnemonic")
                    .put("reviewedDate", "2026-12-11")
                    .put("references", new JSONArray().put("https://example.org/reviewed-teaching"))
                    .put("questions", new JSONArray()
                            .put(new JSONObject().put("question", "What is your diagnosis?").put("answer", "Synthetic diagnosis"))
                            .put(new JSONObject().put("question", "How would you investigate?").put("answer", "Synthetic investigation"))
                            .put(new JSONObject().put("question", "How would you manage?").put("answer", "Synthetic management")
                                    .put("clinicalUpdate", "Separate current teaching note")));
            TipsStationView practice = new TipsStationView(activity, station, prefs.getInt("question", 0),
                    position -> prefs.edit().putInt("question", position).apply(), () -> {
                        TipsOriginalReader reader = new TipsOriginalReader(activity, pdf, new int[]{1, 2});
                        dialog.set(reader); reader.show();
                    }, finished::incrementAndGet);
            practice.setPadding(20, 20, 20, 20);
            ScrollView scroll = new ScrollView(activity); scroll.addView(practice); activity.setContentView(scroll);
        } catch (Exception error) { throw new AssertionError(error); }
    }

    private static void createPdf(File file) throws Exception { createPdf(file, 2); }

    private static void createPdf(File file, int pages) throws Exception {
        PdfDocument document = new PdfDocument();
        try {
            Paint paint = new Paint();
            for (int index = 0; index < pages; index++) {
                PdfDocument.Page page = document.startPage(new PdfDocument.PageInfo.Builder(600, 800, index + 1).create());
                page.getCanvas().drawColor(Color.WHITE);
                paint.setColor(index == 0 ? 0xffddeeff : 0xffffe7c2); page.getCanvas().drawRect(0, 100, 600, 700, paint);
                paint.setColor(Color.BLACK); paint.setTextSize(30);
                page.getCanvas().drawText("Synthetic original page " + (index + 1), 30, 80, paint);
                document.finishPage(page);
            }
            try (FileOutputStream output = new FileOutputStream(file)) { document.writeTo(output); }
        } finally { document.close(); }
    }

    private static void awaitPage(ActivityScenario<SupportActivity> app, AtomicReference<TipsOriginalReader> dialog, String label) {
        long end = SystemClock.elapsedRealtime() + 15000;
        while (SystemClock.elapsedRealtime() < end) {
            AtomicInteger ready = new AtomicInteger();
            app.onActivity(activity -> {
                View root = dialog.get().getWindow().getDecorView();
                TipsOriginalReader.PageView page = page(root);
                if (text(root, label) != null && page != null && page.getWidth() > 0 && page.getHeight() > 0) ready.set(1);
            });
            if (ready.get() == 1) return;
            SystemClock.sleep(60);
        }
        fail("Original PDF did not render: " + label);
    }

    private static int center(TipsOriginalReader.PageView page) {
        Bitmap image = Bitmap.createBitmap(page.getWidth(), page.getHeight(), Bitmap.Config.ARGB_8888);
        try { page.draw(new Canvas(image)); return image.getPixel(image.getWidth() / 2, image.getHeight() / 2); }
        finally { image.recycle(); }
    }
    private static void capture(SupportActivity activity, View root, String name) {
        File directory = new File(activity.getExternalFilesDir(null), "exam-menu-test-artifacts");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        if (root.getWidth() == 0 || root.getHeight() == 0) return;
        Bitmap image = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        try (FileOutputStream output = new FileOutputStream(new File(directory, name))) {
            root.draw(new Canvas(image)); assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, output));
        } catch (Exception error) { throw new AssertionError(error); }
        finally { image.recycle(); }
    }
    private static void tap(View root, String title) { TextView control = text(root, title); assertNotNull(title, control); assertTrue(control.performClick()); }
    private static TextView text(View view, String title) {
        if (view.getVisibility() != View.VISIBLE) return null;
        if (view instanceof TextView && title.contentEquals(((TextView)view).getText())) return (TextView)view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++) {
            TextView match = text(((ViewGroup)view).getChildAt(i), title); if (match != null) return match;
        }
        return null;
    }
    private static View description(View view, String title) {
        if (title.contentEquals(view.getContentDescription() == null ? "" : view.getContentDescription())) return view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++) {
            View match = description(((ViewGroup)view).getChildAt(i), title); if (match != null) return match;
        }
        return null;
    }
    private static TipsOriginalReader.PageView page(View view) {
        if (view instanceof TipsOriginalReader.PageView) return (TipsOriginalReader.PageView)view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++) {
            TipsOriginalReader.PageView match = page(((ViewGroup)view).getChildAt(i)); if (match != null) return match;
        }
        return null;
    }
}
