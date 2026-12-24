package com.slashpromo.app;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** The illustrated Exam index. Only the saved station gets the teal continuation card. */
final class ExamMenuView extends LinearLayout {
    private static final int PAPER = 0xfff8f1e6;
    private static final int INK = 0xff0a2637;
    private static final int SLATE = 0xff314753;
    private static final int TEAL = 0xff104c4d;
    private static final int GOLD = 0xffc98422;
    private static final int LINE = 0xffd9cdbd;
    private static final int MATCH = LayoutParams.MATCH_PARENT;
    private static final int WRAP = LayoutParams.WRAP_CONTENT;
    private static final Typeface SERIF = Typeface.create("serif", Typeface.BOLD);
    private static final Typeface BOLD = Typeface.create("sans-serif", Typeface.BOLD);
    private static final Typeface REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);

    final LinearLayout content;
    private final LinearLayout index;
    private final Window window;
    private final Paint insetPaint = new Paint();
    private final int iconWidth;
    private int oldStatusColor, oldNavigationColor, oldBarIcons;

    ExamMenuView(Activity activity, Runnable goBack) {
        super(activity);
        window = activity.getWindow();
        iconWidth = getResources().getConfiguration().screenWidthDp <= 340 ? 56 : 70;
        setOrientation(VERTICAL);
        setBackgroundColor(PAPER);
        setWillNotDraw(false);
        insetPaint.setColor(TEAL);

        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        addView(scroll, new LayoutParams(MATCH, MATCH));
        content = column();
        BitmapDrawable paper = (BitmapDrawable) activity.getDrawable(R.drawable.exam_paper).mutate();
        paper.setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        content.setBackground(paper);
        content.setPadding(dp(13), dp(4), dp(13), dp(24));
        scroll.addView(content);
        addToolbar(goBack);

        TextView heading = text("Exam", 37, INK, SERIF);
        heading.setPadding(dp(3), dp(13), 0, dp(12));
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        content.addView(heading);

        index = column();
        GradientDrawable border = rounded(0x38ffffff, 15);
        border.setStroke(dp(1), LINE);
        index.setBackground(border);
        index.setClipToOutline(true);
        index.setPadding(dp(1), dp(2), dp(1), dp(2));
        content.addView(index, new LayoutParams(MATCH, WRAP));
    }

    private void addToolbar(Runnable goBack) {
        LinearLayout toolbar = new LinearLayout(getContext());
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("←  Library menu", 17, INK, REGULAR);
        back.setGravity(Gravity.CENTER_VERTICAL);
        back.setPadding(dp(7), dp(4), dp(4), dp(4));
        back.setMinHeight(dp(48));
        action(back, "Library menu", goBack, 0x23104c4d);
        toolbar.addView(back, new LayoutParams(0, WRAP, 1));

        LinearLayout brand = column();
        brand.setGravity(Gravity.CENTER_HORIZONTAL);
        brand.setPadding(dp(4), dp(4), dp(4), dp(4));
        TextView name = text("Slashview", 19, INK, SERIF);
        name.setSingleLine(true);
        brand.addView(name, new LayoutParams(WRAP, WRAP));
        View rule = new View(getContext());
        rule.setBackground(rounded(GOLD, 1));
        brand.addView(rule, new LayoutParams(dp(34), dp(2)));
        toolbar.addView(brand, new LayoutParams(WRAP, WRAP));
        content.addView(toolbar);
        divider(content, GOLD, 0);
    }

    void resume(String location, Runnable open) {
        FrameLayout card = new FrameLayout(getContext());
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff155858, 0xff084448});
        fill.setCornerRadius(dp(13));
        card.setBackground(fill);
        card.setClipToOutline(true);
        action(card, "Resume station, " + location, open, 0x40ffffff);

        ImageView ribbon = illustration(R.drawable.exam_ribbon);
        ribbon.setScaleType(ImageView.ScaleType.FIT_XY);
        ribbon.setAlpha(0.44f);
        FrameLayout.LayoutParams ribbonSize = new FrameLayout.LayoutParams(dp(47), dp(70),
                Gravity.TOP | Gravity.END);
        ribbonSize.setMarginEnd(dp(73));
        card.addView(ribbon, ribbonSize);

        LinearLayout row = new LinearLayout(getContext());
        row.setMinimumHeight(dp(85));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(11), dp(16), dp(11));
        LinearLayout caption = column();
        caption.addView(text("Resume station", 23, 0xffffffff, BOLD));
        TextView detail = text(location, 15, 0xffd0ece7, REGULAR);
        detail.setPadding(0, dp(3), 0, 0);
        caption.addView(detail);
        row.addView(caption, new LayoutParams(0, WRAP, 1));

        TextView play = text("▶︎", 17, 0xffffffff, REGULAR);
        play.setGravity(Gravity.CENTER);
        play.setIncludeFontPadding(false);
        play.setBackground(rounded(GOLD, 22));
        LayoutParams playSize = new LayoutParams(dp(37), dp(37));
        playSize.setMarginStart(dp(8));
        row.addView(play, playSize);
        card.addView(row, new FrameLayout.LayoutParams(MATCH, WRAP));
        LayoutParams cardSize = new LayoutParams(MATCH, WRAP);
        cardSize.bottomMargin = dp(15);
        content.addView(card, content.indexOfChild(index), cardSize);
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
                "Respiratory Systems · Heart failure · Topic index and search", () -> {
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
            TextView message = text("No exam sections are enabled for this account. Contact the owner for access.", 16, SLATE, REGULAR);
            message.setPadding(dp(16), dp(16), dp(16), dp(16));
            index.addView(message);
        }
    }

    private void section(int art, String title, String description, Runnable open) {
        if (open == null) return;
        if (index.getChildCount() > 0) divider(index, LINE, 9);
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(9), dp(12), dp(9));
        action(row, title + ", " + description, open, 0x21104c4d);
        row.addView(illustration(art), new LayoutParams(dp(iconWidth), dp(iconWidth - 4)));

        LinearLayout caption = column();
        caption.addView(text(title, 18, INK, BOLD));
        TextView detail = text(description, 14, SLATE, REGULAR);
        detail.setPadding(0, dp(3), 0, 0);
        caption.addView(detail);
        LayoutParams textSize = new LayoutParams(0, WRAP, 1);
        textSize.setMarginStart(dp(12));
        textSize.setMarginEnd(dp(6));
        row.addView(caption, textSize);

        TextView chevron = text("›", 26, TEAL, REGULAR);
        chevron.setGravity(Gravity.CENTER);
        row.addView(chevron, new LayoutParams(dp(14), WRAP));
        index.addView(row, new LayoutParams(MATCH, WRAP));
    }

    private void action(View target, String description, Runnable listener, int ripple) {
        target.setContentDescription(description);
        target.setFocusable(true);
        target.setOnClickListener(v -> listener.run());
        target.setForeground(new RippleDrawable(ColorStateList.valueOf(ripple), null,
                rounded(0xffffffff, 9)));
    }

    private ImageView illustration(int resource) {
        ImageView image = new ImageView(getContext());
        image.setImageResource(resource);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return image;
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(VERTICAL);
        return column;
    }

    private TextView text(String label, int sp, int color, Typeface typeface) {
        TextView view = new TextView(getContext());
        view.setText(label);
        view.setTextSize(sp);
        view.setTypeface(typeface);
        view.setTextColor(color);
        view.setIncludeFontPadding(true);
        return view;
    }

    private void divider(LinearLayout parent, int color, int inset) {
        View line = new View(getContext());
        line.setBackgroundColor(color);
        LayoutParams size = new LayoutParams(MATCH, dp(1));
        size.setMargins(dp(inset), 0, dp(inset), 0);
        parent.addView(line, size);
    }

    private GradientDrawable rounded(int fill, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawRect(0, 0, getWidth(), getPaddingTop(), insetPaint);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        oldStatusColor = window.getStatusBarColor();
        oldNavigationColor = window.getNavigationBarColor();
        window.setStatusBarColor(TEAL);
        window.setNavigationBarColor(Build.VERSION.SDK_INT >= 26 ? PAPER : TEAL);
        if (Build.VERSION.SDK_INT >= 26) {
            oldBarIcons = window.getDecorView().getSystemUiVisibility();
            window.getDecorView().setSystemUiVisibility(
                    (oldBarIcons & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }

    @Override protected void onDetachedFromWindow() {
        window.setStatusBarColor(oldStatusColor);
        window.setNavigationBarColor(oldNavigationColor);
        if (Build.VERSION.SDK_INT >= 26) window.getDecorView().setSystemUiVisibility(oldBarIcons);
        super.onDetachedFromWindow();
    }
}
