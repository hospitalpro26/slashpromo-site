package com.slashpromo.app;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Offline original-page viewer with bounded rendering and independent page zoom. */
final class TipsOriginalReader extends Dialog {
    private final Activity activity;
    private final String pageLabel;
    private final File source;
    private final int[] sourcePages;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>());
    private final FrameLayout pageArea;
    private final TextView caption;
    private final Button previous, next;
    private PageView pageView;
    private Bitmap displayed;
    private int page, ticket;
    private boolean closed;

    TipsOriginalReader(Activity activity, File source, int[] sourcePages) {
        this(activity, source, sourcePages, 0);
    }

    TipsOriginalReader(Activity activity, File source, int[] sourcePages, int initialPage) {
        this(activity, source, sourcePages, initialPage, false);
    }

    TipsOriginalReader(Activity activity, File source, int[] sourcePages, int initialPage, boolean study) {
        super(activity, android.R.style.Theme_Material_Light_NoActionBar_Fullscreen);
        pageLabel = study ? "Study page" : "Original page";
        this.activity = activity; this.source = source; this.sourcePages = sourcePages.clone();
        int startPage = Math.max(0, Math.min(initialPage, sourcePages.length - 1));
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(0xfff8f1e6);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        caption = new TextView(activity); caption.setTextSize(16); caption.setTextColor(0xff0a2637);
        caption.setGravity(Gravity.CENTER); caption.setPadding(8, 8, 8, 8);
        root.addView(caption, new LinearLayout.LayoutParams(-1, -2));
        pageArea = new FrameLayout(activity);
        root.addView(pageArea, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout pages = new LinearLayout(activity);
        root.addView(pages, new LinearLayout.LayoutParams(-1, -2));
        previous = control(pages, "Previous", study ? "Previous study page" : "Previous original page", () -> load(page - 1));
        control(pages, "−", "Zoom out", () -> { if (pageView != null) pageView.change(1f / 1.4f); });
        control(pages, "Fit", study ? "Fit study page" : "Fit original page", () -> { if (pageView != null) pageView.fitPage(); });
        control(pages, "+", "Zoom in", () -> { if (pageView != null) pageView.change(1.4f); });
        next = control(pages, "Next", study ? "Next study page" : "Next original page", () -> load(page + 1));
        Button close = new Button(activity); close.setText("Back to station"); close.setAllCaps(false);
        close.setMinHeight(dp(48)); close.setOnClickListener(v -> dismiss());
        root.addView(close, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
        setOnDismissListener(dialog -> {
            closed = true; ticket++; worker.getQueue().clear(); worker.shutdownNow();
            clearPage();
        });
        ScreenshotPolicy.apply(activity, getWindow());
        setOnShowListener(dialog -> {
            getWindow().setLayout(-1, -1); root.requestApplyInsets(); load(startPage);
        });
    }

    private Button control(LinearLayout row, String title, String description, Runnable action) {
        Button button = new Button(activity); button.setText(title); button.setAllCaps(false);
        button.setContentDescription(description); button.setPadding(0, 0, 0, 0);
        button.setMinWidth(0); button.setMinimumWidth(0); button.setMinHeight(dp(48));
        button.setTextSize(14); button.setOnClickListener(v -> action.run());
        row.addView(button, new LinearLayout.LayoutParams(0, -2, 1));
        return button;
    }

    private void clearPage() {
        pageArea.removeAllViews(); pageView = null;
        if (displayed != null) { displayed.recycle(); displayed = null; }
    }

    private String pageCaption(int index) {
        if (pageLabel.equals("Study page")) return pageLabel + " " + (index + 1);
        return pageLabel + " " + sourcePages[index] + " · " + (index + 1);
    }

    private void load(int requested) {
        if (closed || requested < 0 || requested >= sourcePages.length) return;
        page = requested;
        int current = ++ticket;
        clearPage(); worker.getQueue().clear();
        previous.setEnabled(page > 0); next.setEnabled(page + 1 < sourcePages.length);
        caption.setText(pageCaption(page) + " of "
                + sourcePages.length + " · Loading…");
        int physical = page;
        worker.execute(() -> {
            Bitmap bitmap = null;
            try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY);
                 PdfRenderer document = new PdfRenderer(fd)) {
                if (document.getPageCount() != sourcePages.length) throw new java.io.IOException("Page count mismatch");
                try (PdfRenderer.Page sheet = document.openPage(physical)) {
                    float scale = Math.min(2000f / sheet.getWidth(), 2800f / sheet.getHeight());
                    bitmap = Bitmap.createBitmap(Math.max(1, Math.round(sheet.getWidth() * scale)),
                            Math.max(1, Math.round(sheet.getHeight() * scale)), Bitmap.Config.ARGB_8888);
                    bitmap.eraseColor(Color.WHITE);
                    sheet.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                }
                Bitmap result = bitmap;
                activity.runOnUiThread(() -> {
                    if (closed || ticket != current || !isShowing() || activity.isDestroyed()) { result.recycle(); return; }
                    displayed = result;
                    pageView = new PageView(activity, result, pageLabel);
                    pageArea.addView(pageView, new FrameLayout.LayoutParams(-1, -1));
                    caption.setText(pageCaption(physical)
                            + " of " + sourcePages.length + " · Pinch to zoom");
                });
            } catch (Exception error) {
                if (bitmap != null) bitmap.recycle();
                activity.runOnUiThread(() -> {
                    if (!closed && ticket == current && isShowing())
                        caption.setText(pageLabel + " unavailable. Close and repair this system’s download.");
                });
            }
        });
    }

    private int dp(int value) { return Math.round(value * activity.getResources().getDisplayMetrics().density); }

    static final class PageView extends View {
        private final Bitmap image;
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final ScaleGestureDetector pinch;
        private float zoom = 1, x, y, lastX, lastY;
        PageView(Activity activity, Bitmap image) {
            this(activity, image, "Original page");
        }

        PageView(Activity activity, Bitmap image, String label) {
            super(activity); this.image = image;
            setBackgroundColor(0xffe4e9e9);
            setContentDescription(label.equals("Study page") ? "Study page. Pinch to zoom and drag to read."
                    : "Original PDF page. Pinch to zoom and drag to read.");
            pinch = new ScaleGestureDetector(activity, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector detector) {
                    scale(zoom * detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY()); return true;
                }
            });
        }
        float zoom() { return zoom; }
        void fitPage() { zoom = 1; x = y = 0; bound(); invalidate(); }
        void change(float multiplier) { scale(zoom * multiplier, getWidth() / 2f, getHeight() / 2f); }
        private float fit() { return Math.min((float)getWidth() / image.getWidth(), (float)getHeight() / image.getHeight()); }
        private void scale(float requested, float focusX, float focusY) {
            float next = Math.max(1, Math.min(8, requested)), ratio = next / zoom;
            x = focusX - (focusX - x) * ratio; y = focusY - (focusY - y) * ratio;
            zoom = next; bound(); invalidate();
        }
        private void bound() {
            float width = image.getWidth() * fit() * zoom, height = image.getHeight() * fit() * zoom;
            x = width <= getWidth() ? (getWidth() - width) / 2 : Math.max(getWidth() - width, Math.min(0, x));
            y = height <= getHeight() ? (getHeight() - height) / 2 : Math.max(getHeight() - height, Math.min(0, y));
        }
        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) { bound(); }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (image.isRecycled()) return;
            canvas.save(); canvas.translate(x, y); canvas.scale(fit() * zoom, fit() * zoom);
            canvas.drawBitmap(image, 0, 0, paint); canvas.restore();
        }
        @Override public boolean onTouchEvent(MotionEvent event) {
            pinch.onTouchEvent(event);
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) { lastX = event.getX(); lastY = event.getY(); }
            else if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                if (!pinch.isInProgress() && event.getPointerCount() == 1) {
                    x += event.getX() - lastX; y += event.getY() - lastY; bound(); invalidate();
                }
                lastX = event.getX(); lastY = event.getY();
            } else if (event.getActionMasked() == MotionEvent.ACTION_POINTER_UP) {
                int remaining = event.getActionIndex() == 0 ? 1 : 0;
                lastX = event.getX(remaining); lastY = event.getY(remaining);
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP) performClick();
            return true;
        }
        @Override public boolean performClick() { super.performClick(); return true; }
    }
}
