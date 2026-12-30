package com.slashpromo.app;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Build;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import static com.slashpromo.app.HomeDashboard.*;

/** Reuse the dashboard shell so Exam and Home always share branding and colors. */
final class ExamMenuView extends LinearLayout {
    private static final int MATCH = LayoutParams.MATCH_PARENT;
    private static final int WRAP = LayoutParams.WRAP_CONTENT;
    private final HomeDashboard dashboard;
    final LinearLayout content;
    private final LinearLayout index;

    ExamMenuView(Activity activity, Runnable goBack) {
        super(activity);
        setOrientation(VERTICAL);
        setBackgroundColor(WHITE);
        dashboard = new HomeDashboard(activity);
        dashboard.examHeader(goBack);
        addView(dashboard.root, new LayoutParams(MATCH, MATCH));
        content = dashboard.body;
        content.removeView(dashboard.status);

        TextView heading = dashboard.text("Exam", 24, INK, true);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        dashboard.pad(heading, 0, 0, 0, 12);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        content.addView(heading);
        index = dashboard.group();
        index.setClipToOutline(true);
    }

    void resume(String location, Runnable open) {
        LinearLayout card = OwnerUi.row(getContext());
        dashboard.pad(card, 16, 16, 16, 16);
        dashboard.action(card, "Resume station, " + location, NAVY, 17, 0, open);
        LinearLayout caption = OwnerUi.column(getContext());
        TextView title = dashboard.text("Resume station", 20, WHITE, true);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        caption.addView(title);
        TextView detail = dashboard.text(location, 14, WHITE, false);
        dashboard.pad(detail, 0, 4, 8, 0);
        caption.addView(detail);
        card.addView(caption, dashboard.weighted());
        View arrow = dashboard.glyph("arrow", TEAL, 22);
        dashboard.surface(arrow, MINT, 20, 0);
        card.addView(arrow, dp(40), dp(40));
        LayoutParams params = new LayoutParams(MATCH, WRAP);
        params.bottomMargin = dp(12);
        content.addView(card, content.indexOfChild(index), params);
    }

    void viva(Runnable open) {
        section(R.drawable.exam_clinical, "AI Viva Examiner", "Speak or type your answers and review each case", open);
    }

    void sections(Runnable toacs, Runnable tips, Runnable book, Runnable longCases, Runnable criteria, Runnable tuberculosis,
                  Runnable hepatology, Runnable oxford, Runnable cmdt, Runnable davidson) {
        section(R.drawable.exam_toacs, "FCPS II TOACS", "Station practice", toacs);
        section(R.drawable.exam_toacs, "TOACS at Your Tips", "System practice and original pages", tips);
        section(R.drawable.exam_book, "Short Cases in Clinical Medicine", "ABM Abdullah · Sixth Edition",
                book);
        section(R.drawable.exam_clinical, "Long Cases in Clinical Medicine", "ABM Abdullah · First Edition", longCases);
        // DRs Clinical has its own entry, under the existing Long Cases permission.
        if (longCases != null) section(R.drawable.exam_book, "DRs Clinical",
                "Clinical long cases · Topic index and search", () -> {
                    if (ExamPolicy.allowed(getContext(), "long-cases")) {
                        getContext().startActivity(AppLock.entry(
                                new android.content.Intent(getContext(), DrsClinicalActivity.class)));
                    }
                });
        section(R.drawable.exam_criteria, "Diagnostic Criteria", "Criteria by specialty", criteria);
        section(R.drawable.exam_tb, "Tuberculosis", "Topics, MCQs and radiology", tuberculosis);
        section(R.drawable.exam_liver, "Hepatology", "Viral hepatitis, liver disease and procedures", hepatology);
        section(R.drawable.exam_book, "Oxford Handbook of Clinical Medicine", "11th edition · Smart book", oxford);
        section(R.drawable.exam_book, "CMDT 2026", "Current Medical Diagnosis & Treatment", cmdt);
        section(R.drawable.exam_book, "Davidson’s Medicine", "24th edition · Systems, topics and original pages", davidson);
        if (index.getChildCount() == 0) {
            TextView message = dashboard.text("No exam sections are enabled for this account. Contact the owner for access.", 16, MUTED, false);
            message.setPadding(dp(16), dp(16), dp(16), dp(16));
            index.addView(message);
        }
    }

    private void section(int art, String title, String description, Runnable open) {
        if (open == null) return;
        int size = getResources().getConfiguration().screenWidthDp <= 340 ? 40 : 48;
        if (index.getChildCount() > 0) {
            View divider = new View(getContext());
            divider.setBackgroundColor(BORDER);
            LayoutParams line = new LayoutParams(MATCH, dp(1));
            line.setMarginStart(dp(size + 24));
            line.setMarginEnd(dp(12));
            index.addView(divider, line);
        }

        LinearLayout row = OwnerUi.row(getContext());
        dashboard.pad(row, 12, 10, 10, 10);
        dashboard.action(row, title + ", " + description, WHITE, 11, 0, open);
        ImageView image = new ImageView(getContext());
        image.setImageResource(art);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(image, dp(size), dp(size));

        LinearLayout caption = OwnerUi.column(getContext());
        dashboard.pad(caption, 12, 0, 6, 0);
        caption.addView(dashboard.text(title, 16, INK, true));
        TextView detail = dashboard.text(description, 13, MUTED, false);
        dashboard.pad(detail, 0, 3, 0, 0);
        caption.addView(detail);
        row.addView(caption, dashboard.weighted());
        row.addView(dashboard.glyph("chevron", MUTED, 16), dp(20), dp(22));
        index.addView(row, new LayoutParams(MATCH, WRAP));
    }

    private int dp(int value) { return dashboard.dp(value); }
}
