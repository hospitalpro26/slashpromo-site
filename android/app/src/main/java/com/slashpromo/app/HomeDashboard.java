package com.slashpromo.app;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.text.TextUtils;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Shared reader shell and presentation of the home screen. LibraryActivity owns data and actions. */
final class HomeDashboard {
    static final int PAPER = 0xfff6f8fa, WHITE = Color.WHITE, INK = 0xff15253c;
    static final int NAVY = 0xff102f51, BLUE = 0xff1248ba, TEAL = 0xff086f66;
    static final int MINT = 0xffdef4ee, BORDER = 0xffd6dfe6, MUTED = 0xff506274;

    private final Activity context;
    final LinearLayout root, body;
    final TextView status;
    private LinearLayout toolbar, rows, examPanel;
    private View updateButton;
    private TextView securityDetail;
    private View securityRow;

    void refreshSecurity() {
        if (securityRow == null) return;
        String summary = AppLock.get(context).summary();
        securityDetail.setText(summary);
        securityRow.setContentDescription("Security. " + summary);
    }

    HomeDashboard(Activity context) {
        this.context = context;
        root = OwnerUi.column(context);
        root.setBackgroundColor(WHITE);
        // Both screens draw light surfaces under Android's edge-to-edge bars.
        // Limit these changes to the dashboard and restore only our icon flags.
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            private final Window window = context.getWindow();
            private final int icons = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR |
                    (Build.VERSION.SDK_INT >= 26 ? View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0);
            private int previous, statusColor, navigationColor;

            @Override public void onViewAttachedToWindow(View v) {
                View decor = window.getDecorView();
                previous = decor.getSystemUiVisibility();
                statusColor = window.getStatusBarColor();
                navigationColor = window.getNavigationBarColor();
                window.setStatusBarColor(WHITE);
                window.setNavigationBarColor(Build.VERSION.SDK_INT >= 26 ? WHITE : NAVY);
                decor.setSystemUiVisibility(previous | icons);
            }

            @Override public void onViewDetachedFromWindow(View v) {
                View decor = window.getDecorView();
                window.setStatusBarColor(statusColor);
                window.setNavigationBarColor(navigationColor);
                decor.setSystemUiVisibility((decor.getSystemUiVisibility() & ~icons) | (previous & icons));
            }
        });
        ScrollView scroll = new ScrollView(context);
        scroll.setBackgroundColor(PAPER);
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        body = OwnerUi.column(context);
        pad(body, 16, 14, 16, 16);
        scroll.addView(body);
        status = text("", 15, MUTED, false);
        body.addView(status);
        status.setVisibility(View.GONE);
    }

    int dp(int value) { return OwnerUi.dp(context, value); }

    void pad(View view, int left, int top, int right, int bottom) {
        view.setPaddingRelative(dp(left), dp(top), dp(right), dp(bottom));
    }

    TextView text(String value, int size, int color, boolean bold) {
        return OwnerUi.text(context, value, size, color, bold);
    }

    void surface(View view, int color, int radius, int border) {
        view.setBackground(OwnerUi.background(context, color, radius, border));
    }

    void action(View view, String label, int fill, int radius, int border, Runnable callback) {
        view.setContentDescription(label);
        if (callback == null) {
            surface(view, fill, radius, border);
            view.setEnabled(false);
            view.setAlpha(.52f);
        } else {
            OwnerUi.clickable(view, fill, radius, border, callback);
        }
    }

    void addBlock(View view, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.topMargin = dp(top);
        body.addView(view, params);
    }

    LinearLayout.LayoutParams weighted() {
        return new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1);
    }

    View glyph(String name, int color, int size) {
        View icon = new Glyph(context, name, color, dp(size));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return icon;
    }

    LinearLayout toolbar() {
        toolbar = OwnerUi.row(context);
        toolbar.setBackgroundColor(WHITE);
        toolbar.setElevation(dp(1));
        toolbar.setMinimumHeight(dp(56));
        pad(toolbar, 8, 2, 8, 2);
        root.addView(toolbar, 0, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        return toolbar;
    }

    private void brand() {
        ImageView logo = new ImageView(context);
        logo.setImageResource(R.drawable.ic_launcher);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        toolbar.addView(logo, dp(46), dp(46));
        TextView wordmark = text("Slashview", 24, BLUE, true);
        wordmark.setTypeface(Typeface.DEFAULT_BOLD);
        toolbar.addView(wordmark, weighted());
    }

    void examHeader(Runnable goBack) {
        toolbar();
        View back = glyph("back", INK, 23);
        action(back, "Library menu", WHITE, 24, 0, goBack);
        back.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        toolbar.addView(back, dp(48), dp(48));
        brand();
    }

    void header(Runnable account, Runnable availableUpdate) {
        toolbar();
        brand();
        View profile = glyph("account", INK, 25);
        action(profile, "Account options", WHITE, 24, 0, account);
        profile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        toolbar.addView(profile, dp(48), dp(48));
        if (availableUpdate != null) showAvailableUpdate(availableUpdate);
    }

    void showAvailableUpdate(Runnable open) {
        if (updateButton != null || open == null) return;
        updateButton = glyph("updateAvailable", BLUE, 25);
        action(updateButton, "App update available", WHITE, 24, 0, open);
        updateButton.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        toolbar.addView(updateButton, toolbar.getChildCount() - 1,
                new LinearLayout.LayoutParams(dp(48), dp(48)));
    }

    void reader(String title, int page, int total, Runnable open) {
        boolean hasBook = title != null;
        LinearLayout card = OwnerUi.row(context);
        surface(card, NAVY, 17, 0);
        pad(card, 12, 17, 16, 17);
        ImageView cover = new ImageView(context);
        cover.setImageResource(R.drawable.home_medical_book);
        cover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(cover, dp(74), dp(106));
        LinearLayout copy = OwnerUi.column(context);
        pad(copy, 12, 0, 0, 0);
        card.addView(copy, weighted());
        copy.addView(text(hasBook ? "Continue reading" : "Your library", 13, 0xffcae4e8, true));
        TextView heading = text(hasBook ? title : "Your first book", 23, WHITE, true);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setMaxLines(2);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        pad(heading, 0, 4, 0, 4);
        copy.addView(heading);
        if (hasBook) {
            copy.addView(text("Page " + page + (total > 0 ? " of " + total : ""), 13, 0xffdae8f2, false));
            if (total > 0) {
                View progress = new ReadingProgress(context, Math.min(1f, Math.max(0f, (float) page / total)));
                LinearLayout.LayoutParams track = new LinearLayout.LayoutParams(MATCH_PARENT, dp(5));
                track.topMargin = dp(8);
                copy.addView(progress, track);
            }
        }
        String cta = hasBook ? "Resume reading" : "Import your first book";
        TextView button = text(cta, 15, NAVY, true);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(48));
        pad(button, 10, 5, 10, 5);
        action(button, cta, WHITE, 9, 0, open);
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        buttonParams.topMargin = dp(10);
        copy.addView(button, buttonParams);
        addBlock(card, 0);
    }

    void exam(Runnable open) {
        examPanel = OwnerUi.column(context);
        surface(examPanel, WHITE, 13, BORDER);
        LinearLayout card = item("exam", "Exam preparation", "FCPS-II TOACS · Short cases · Long cases", BLUE);
        View accent = new View(context);
        surface(accent, BLUE, 2, 0);
        LinearLayout.LayoutParams rule = new LinearLayout.LayoutParams(dp(3), dp(34));
        rule.setMarginEnd(dp(9));
        card.addView(accent, 0, rule);
        action(card, "Exam preparation. FCPS-II TOACS, short cases and long cases", WHITE, 13, BORDER, open);
        examPanel.addView(card);
        addBlock(examPanel, 10);
    }

    void resumeStation(String location, Runnable resume) {
        LinearLayout line = OwnerUi.row(context);
        line.setMinimumHeight(dp(48));
        pad(line, 12, 8, 12, 8);
        String label = "Resume station";
        LinearLayout detail = OwnerUi.column(context);
        detail.addView(text(label, 14, BLUE, true));
        detail.addView(text(location, 12, MUTED, false));
        line.addView(detail, weighted());
        line.addView(glyph("arrow", BLUE, 18), dp(24), dp(24));
        action(line, label + ". " + location, 0xffedf3ff, 12, BORDER, resume);
        examPanel.addView(line);
    }

    void section(String name) {
        TextView title = text(name, 20, INK, true);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        pad(title, 0, 0, 0, 8);
        addBlock(title, 19);
    }

    LinearLayout group() {
        rows = OwnerUi.column(context);
        surface(rows, WHITE, 13, BORDER);
        pad(rows, 1, 1, 1, 1);
        addBlock(rows, 0);
        return rows;
    }

    void divider(LinearLayout parent) {
        View line = new View(context);
        line.setBackgroundColor(BORDER);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, dp(1));
        params.setMarginStart(dp(48));
        params.setMarginEnd(dp(12));
        parent.addView(line, params);
    }

    private LinearLayout item(String icon, String title, String detail, int tint) {
        LinearLayout item = OwnerUi.row(context);
        pad(item, 12, 10, 10, 10);
        item.setMinimumHeight(dp(50));
        item.addView(glyph(icon, tint, 23), dp(26), dp(28));
        boolean trailing = detail != null && ("library".equals(icon) || "goal".equals(icon))
                && context.getResources().getConfiguration().fontScale <= 1.25f;
        LinearLayout copy = OwnerUi.column(context);
        pad(copy, 10, 0, 6, 0);
        item.addView(copy, weighted());
        copy.addView(text(title, 16, INK, true));
        if (detail != null) {
            if (trailing) item.addView(text(detail, 13, MUTED, false));
            else {
                TextView sub = text(detail, 13, MUTED, false);
                pad(sub, 0, 3, 0, 0);
                copy.addView(sub);
                if ("security".equals(icon)) {
                    securityDetail = sub;
                    securityRow = item;
                }
            }
        }
        item.addView(glyph("chevron", MUTED, 16), dp(20), dp(22));
        return item;
    }

    void row(String icon, String title, String detail, Runnable open) {
        if (rows.getChildCount() > 0) divider(rows);
        LinearLayout entry = item(icon, title, detail, TEAL);
        action(entry, detail == null ? title : title + ". " + detail, WHITE, 11, 0, open);
        rows.addView(entry);
    }

    void shortcuts(String[] icons, String[] titles, Runnable... actions) {
        boolean pair = titles.length == 2;
        LinearLayout strip = OwnerUi.row(context);
        if (!pair) group();
        for (int i = 0; i < titles.length; i++) {
            LinearLayout choice = pair ? OwnerUi.row(context) : OwnerUi.column(context);
            choice.setGravity(Gravity.CENTER);
            choice.setMinimumHeight(dp(pair ? 50 : 68));
            pad(choice, 3, 8, 3, 8);
            choice.addView(glyph(icons[i], TEAL, 23), dp(26), dp(26));
            TextView label = text(titles[i], 14, INK, true);
            label.setGravity(Gravity.CENTER);
            pad(label, pair ? 4 : 0, pair ? 0 : 4, 0, 0);
            choice.addView(label);
            action(choice, titles[i], WHITE, 12, pair ? BORDER : 0, actions[i]);
            LinearLayout.LayoutParams params = weighted();
            params.height = MATCH_PARENT;
            if (pair && i > 0) params.setMarginStart(dp(8));
            strip.addView(choice, params);
        }
        if (pair) addBlock(strip, 7);
        else rows.addView(strip);
    }

    void explore(Runnable open) {
        String title = "Explore more";
        String detail = "Community chat, study groups, marketplace, jobs and MedConnect"
                + "\nOpens in your browser. You may need to sign in again.";
        LinearLayout card = item("compass", title, detail, TEAL);
        action(card, title + ". " + detail, MINT, 13, BORDER, open);
        addBlock(card, 16);
    }

    void clinical(Runnable open) {
        LinearLayout card = item("lockedDocument", "MLC Certificates", "Approved hospital access", TEAL);
        action(card, "MLC Certificates. Approved hospital access", WHITE, 13, BORDER, open);
        addBlock(card, 12);
    }

    void share(Runnable send) {
        String title = "Share Slashview with friends";
        String detail = "Send the official Android download link";
        LinearLayout card = item("share", title, detail, TEAL);
        action(card, title + ". " + detail, MINT, 13, 0, send);
        addBlock(card, 16);
    }

    void navigation(Runnable home, Runnable library, Runnable study) {
        navigation(home, library, study, false);
    }

    void navigation(Runnable home, Runnable library, Runnable study, boolean libraryActive) {
        LinearLayout bar = OwnerUi.row(context);
        bar.setBackgroundColor(WHITE);
        bar.setElevation(dp(3));
        pad(bar, 8, 4, 8, 4);
        navItem(bar, "home", "Home", !libraryActive, home);
        navItem(bar, "library", "Library", libraryActive, library);
        navItem(bar, "study", "Study", false, study);
        root.addView(bar, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
    }

    private void navItem(LinearLayout bar, String icon, String title, boolean active, Runnable open) {
        LinearLayout tab = OwnerUi.column(context);
        tab.setGravity(Gravity.CENTER);
        tab.setMinimumHeight(dp(54));
        View picture = glyph(icon, active ? TEAL : MUTED, 21);
        if (active) surface(picture, MINT, 16, 0);
        tab.addView(picture, dp(54), dp(27));
        TextView caption = text(title, 12, active ? TEAL : INK, true);
        caption.setGravity(Gravity.CENTER);
        tab.addView(caption);
        action(tab, title, WHITE, 10, 0, open);
        tab.setSelected(active);
        bar.addView(tab, weighted());
    }

    private static final class ReadingProgress extends View {
        private final float proportion;
        private final int trackColor, fillColor;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        ReadingProgress(Context context, float proportion) {
            this(context, proportion, 0xff44637c, 0xff57dfc0);
        }

        ReadingProgress(Context context, float proportion, int trackColor, int fillColor) {
            super(context);
            this.proportion = proportion;
            this.trackColor = trackColor;
            this.fillColor = fillColor;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            float radius = getHeight() / 2f;
            paint.setColor(trackColor);
            canvas.drawRoundRect(0, 0, getWidth(), getHeight(), radius, radius, paint);
            paint.setColor(fillColor);
            canvas.drawRoundRect(0, 0, getWidth() * proportion, getHeight(), radius, radius, paint);
        }
    }

    View shelfProgress(int percent) {
        return new ReadingProgress(context, Math.min(100, Math.max(0, percent)) / 100f, MINT, TEAL);
    }

    /** Home icons use a shared 24-unit stroke grid and scale to the available space. */
    private static final class Glyph extends View {
        private final String name;
        private final float size;
        private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);

        Glyph(Context context, String name, int color, float size) {
            super(context);
            this.name = name;
            this.size = size;
            pen.setColor(color);
            pen.setStyle(Paint.Style.STROKE);
            pen.setStrokeWidth(1.75f);
            pen.setStrokeJoin(Paint.Join.ROUND);
            pen.setStrokeCap(Paint.Cap.ROUND);
        }

        private void path(Canvas c, float... points) {
            Path path = new Path();
            path.moveTo(points[0], points[1]);
            for (int i = 2; i < points.length; i += 2) path.lineTo(points[i], points[i + 1]);
            c.drawPath(path, pen);
        }

        @Override protected void onDraw(Canvas c) {
            c.save();
            float side = Math.min(size, Math.min(getWidth(), getHeight()));
            c.translate((getWidth() - side) / 2, (getHeight() - side) / 2);
            c.scale(side / 24f, side / 24f);
            switch (name) {
                case "back":
                    path(c, 10,5, 3,12, 10,19); path(c, 3,12, 21,12); break;
                case "more":
                    c.drawCircle(12,5,.65f,pen); c.drawCircle(12,12,.65f,pen); c.drawCircle(12,19,.65f,pen); break;
                case "filter":
                    path(c, 3,6, 21,6); path(c, 6,12, 18,12); path(c, 9,18, 15,18); break;
                case "volume":
                    c.drawRoundRect(4,2,20,22,2,2,pen); path(c, 8,3, 8,21);
                    path(c, 11,7, 17,7); path(c, 11,10, 15,10); break;
                case "favourite":
                    path(c, 12,2, 15,8.5f, 22,9.5f, 17,14.5f, 18.4f,22,
                            12,18.3f, 5.6f,22, 7,14.5f, 2,9.5f, 9,8.5f, 12,2); break;
                case "home":
                    path(c, 2,11, 12,3, 22,11); path(c, 5,10, 5,21, 10,21, 10,15, 14,15, 14,21, 19,21, 19,10); break;
                case "library":
                    path(c, 12,6, 7,4, 2,4, 2,18, 7,18, 12,20, 17,18, 22,18, 22,4, 17,4, 12,6, 12,20); break;
                case "medicines":
                    c.save(); c.rotate(40,12,12);
                    c.drawRoundRect(6,2,18,22,6,6,pen); path(c, 6,12, 18,12);
                    c.restore(); break;
                case "study":
                    path(c, 1,9, 12,4, 23,9, 12,14, 1,9); path(c, 5,11, 5,16, 12,20, 19,16, 19,11); break;
                case "account":
                    c.drawCircle(12,12,9.5f,pen); c.drawCircle(12,9,3,pen); c.drawArc(6,14,18,23,190,160,false,pen); break;
                case "updateAvailable":
                    path(c, 5,13, 12,6, 19,13); path(c, 12,6, 12,20); c.drawCircle(20,4,2,pen); break;
                case "security":
                    c.drawArc(7,2,17,14,180,180,false,pen); path(c,7,8,7,10); path(c,17,8,17,10);
                    c.drawRoundRect(4,10,20,22,2,2,pen); path(c,12,15,12,17); break;
                case "updates":
                    c.drawArc(3,3,21,21,5,282,false,pen); path(c, 20,3, 20,9, 14,9); break;
                case "exam":
                    c.drawRoundRect(4,5,20,22,2,2,pen); c.drawRoundRect(8,2,16,7,1,1,pen);
                    path(c, 7,13, 9,15, 12,11); path(c, 14,13, 17,13); path(c, 8,18, 16,18); break;
                case "revision":
                    path(c, 2,8, 12,3, 22,8, 12,13, 2,8); path(c, 2,12, 12,17, 22,12); path(c, 2,16, 12,21, 22,16); break;
                case "flashcards":
                    c.drawRoundRect(6,4,22,17,2,2,pen); path(c, 3,8, 3,20, 18,20); path(c, 10,9, 18,9); path(c, 10,12, 15,12); break;
                case "timer":
                    c.drawCircle(12,14,8,pen); path(c, 9,2, 15,2); path(c, 12,2, 12,6); path(c, 12,9, 12,14, 15,16); break;
                case "goal":
                    c.drawArc(2,3,21,22,-65,324,false,pen); c.drawArc(6,7,17,18,-60,310,false,pen);
                    path(c, 12,12, 20,4); path(c, 18,2, 18,6, 22,6); break;
                case "search":
                    c.drawCircle(10,10,7,pen); path(c, 15,15, 21,21); break;
                case "import":
                    path(c, 12,2, 12,15); path(c, 7,10, 12,15, 17,10); path(c, 3,15, 3,21, 21,21, 21,15); break;
                case "scan":
                    path(c, 3,8, 3,3, 8,3); path(c, 16,3, 21,3, 21,8); path(c, 21,16, 21,21, 16,21); path(c, 8,21, 3,21, 3,16); break;
                case "notes":
                    path(c, 5,2, 14,2, 19,7, 19,21, 5,21, 5,2); path(c, 14,2, 14,7, 19,7);
                    path(c, 8,12, 15,12); path(c, 8,16, 15,16); break;
                case "gallery":
                    c.drawRoundRect(3,3,21,21,2,2,pen); c.drawCircle(8,8,1.5f,pen); path(c, 4,18, 10,12, 14,16, 17,13, 21,17); break;
                case "lockedDocument":
                    path(c, 11,21, 4,21, 4,2, 14,2, 19,7, 19,10); path(c, 13,3, 13,8, 18,8); path(c, 7,11, 11,11);
                    c.drawRoundRect(13,15,22,22,1.5f,1.5f,pen); c.drawArc(15,10,20,18,180,180,false,pen); break;
                case "compass":
                    c.drawCircle(12,12,9.5f,pen);
                    path(c, 16.5f,7.5f, 14,14, 7.5f,16.5f, 10,10, 16.5f,7.5f); break;
                case "chat":
                    path(c, 3,4, 21,4, 21,17, 10,17, 4,21, 5,17, 3,17, 3,4); break;
                case "help":
                    c.drawCircle(12,12,9.5f,pen); c.drawArc(9,6,15,12,190,320,false,pen);
                    path(c, 13,12, 12,14); c.drawPoint(12,17,pen); break;
                case "share":
                    c.drawCircle(5,12,2.5f,pen); c.drawCircle(18,5,2.5f,pen); c.drawCircle(18,19,2.5f,pen);
                    path(c, 7.5f,11, 15.5f,6); path(c, 7.5f,13, 15.5f,18); break;
                case "arrow":
                    path(c, 3,12, 20,12); path(c, 14,6, 20,12, 14,18); break;
                default:
                    path(c, 9,5, 16,12, 9,19); break;
            }
            c.restore();
        }
    }
}
