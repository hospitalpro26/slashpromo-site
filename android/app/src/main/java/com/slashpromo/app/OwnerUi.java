package com.slashpromo.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small, native UI primitives shared by the owner workspaces. */
final class OwnerUi {
    static final int BACKGROUND = 0xfff4f7fb;
    static final int WHITE = 0xffffffff;
    static final int INK = 0xff142c49;
    static final int MUTED = 0xff586b81;
    static final int NAVY = 0xff112d4e;
    static final int TEAL = 0xff087f78;
    static final int MINT = 0xffe4f5ef;
    static final int BLUE = 0xff315fc1;
    static final int PALE_BLUE = 0xffeaf0ff;
    static final int BORDER = 0xffdce5ee;
    static final int AMBER = 0xff875619;
    static final int PALE_AMBER = 0xfffff2dc;
    static final int RED = 0xffa13b45;
    static final int PALE_RED = 0xffffedf0;

    private OwnerUi() { }

    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable background(Context context, int color, int radius, int border) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(context, radius));
        if (border != 0) shape.setStroke(dp(context, 1), border);
        return shape;
    }

    static void clickable(View view, int color, int radius, int border, Runnable action) {
        Context context = view.getContext();
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x16087f78),
                background(context, color, radius, border), null));
        view.setClickable(true);
        view.setFocusable(true);
        view.setOnClickListener(v -> action.run());
    }

    static LinearLayout column(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    static LinearLayout row(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    static LinearLayout card(LinearLayout parent) {
        Context context = parent.getContext();
        LinearLayout card = column(context);
        card.setPadding(dp(context, 18), dp(context, 16), dp(context, 18), dp(context, 16));
        card.setBackground(background(context, WHITE, 18, BORDER));
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.bottomMargin = dp(context, 12);
        parent.addView(card, layout);
        return card;
    }

    static TextView text(Context context, String value, int size, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setFontFeatureSettings("kern");
        view.setIncludeFontPadding(false);
        view.setLineSpacing(dp(context, 3), 1);
        if (bold) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setSaveEnabled(false);
        return view;
    }

    static TextView text(LinearLayout parent, String value, int size, int color, boolean bold) {
        TextView view = text(parent.getContext(), value, size, color, bold);
        parent.addView(view, new LinearLayout.LayoutParams(-1, -2));
        return view;
    }

    static TextView label(LinearLayout parent, String value) {
        TextView label = text(parent, value, 12, MUTED, true);
        label.setLetterSpacing(0.08f);
        return label;
    }

    static void gap(LinearLayout parent, int height) {
        View gap = new View(parent.getContext());
        gap.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        parent.addView(gap, new LinearLayout.LayoutParams(1, dp(parent.getContext(), height)));
    }

    static TextView badge(Context context, String value, int color, int fill) {
        TextView badge = text(context, value, 11, color, true);
        badge.setGravity(Gravity.CENTER);
        badge.setPadding(dp(context, 9), dp(context, 5), dp(context, 9), dp(context, 5));
        badge.setBackground(background(context, fill, 8, 0));
        return badge;
    }

    static Button button(LinearLayout parent, String title, boolean primary, Runnable action) {
        Context context = parent.getContext();
        Button button = new Button(context);
        button.setText(title);
        button.setTextSize(14);
        button.setAllCaps(false);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setTextColor(primary ? WHITE : INK);
        button.setMinHeight(dp(context, 50));
        button.setMinimumHeight(dp(context, 50));
        button.setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12));
        button.setStateListAnimator(null);
        button.setBackgroundTintList(null);
        clickable(button, primary ? TEAL : WHITE, 12, primary ? 0 : BORDER, action);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(context, 8);
        parent.addView(button, params);
        return button;
    }

    static void styleField(EditText field) {
        Context context = field.getContext();
        field.setTextSize(15);
        field.setTextColor(INK);
        field.setHintTextColor(MUTED);
        field.setMinHeight(dp(context, 52));
        field.setPadding(dp(context, 14), dp(context, 14), dp(context, 14), dp(context, 14));
        field.setBackgroundTintList(null);
        field.setBackground(background(context, WHITE, 12, BORDER));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(context, 6);
        params.bottomMargin = dp(context, 10);
        field.setLayoutParams(params);
    }

    static View icon(Context context, String name, int color, int fill) {
        Icon view = new Icon(context, name, color);
        view.setBackground(background(context, fill, 13, 0));
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    static View iconButton(Context context, String icon, String description, Runnable action) {
        Icon view = new Icon(context, icon, INK);
        view.setContentDescription(description);
        view.setMinimumHeight(dp(context, 48));
        view.setMinimumWidth(dp(context, 48));
        clickable(view, WHITE, 14, 0, action);
        return view;
    }

    private static final class Icon extends View {
        private final String name;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Icon(Context context, String name, int color) {
            super(context);
            this.name = name;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.65f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        private void line(Canvas canvas, float... coordinates) {
            Path path = new Path();
            path.moveTo(coordinates[0], coordinates[1]);
            for (int i = 2; i < coordinates.length; i += 2) path.lineTo(coordinates[i], coordinates[i + 1]);
            canvas.drawPath(path, paint);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.save();
            float size = Math.min(getWidth(), getHeight()) * 0.52f;
            canvas.translate((getWidth() - size) / 2, (getHeight() - size) / 2);
            canvas.scale(size / 24f, size / 24f);
            switch (name) {
                case "back": line(canvas, 14, 5, 7, 12, 14, 19); line(canvas, 7, 12, 21, 12); break;
                case "chevron": line(canvas, 9, 5, 16, 12, 9, 19); break;
                case "refresh":
                    canvas.drawArc(new RectF(4, 4, 20, 20), 40, 290, false, paint);
                    line(canvas, 20, 4, 20, 10, 14, 10); break;
                case "members":
                    canvas.drawCircle(9, 8, 3, paint);
                    canvas.drawArc(new RectF(2, 13, 16, 24), 180, 180, false, paint);
                    canvas.drawArc(new RectF(13, 5, 20, 11), 270, 170, false, paint);
                    canvas.drawArc(new RectF(14, 13, 23, 23), 270, 90, false, paint); break;
                case "messages":
                    line(canvas, 4, 4, 20, 4, 20, 16, 10, 16, 4, 21, 4, 4);
                    line(canvas, 8, 8, 16, 8); line(canvas, 8, 12, 13, 12); break;
                case "notifications":
                    Path bell = new Path(); bell.moveTo(5, 17); bell.lineTo(7, 14); bell.lineTo(7, 9);
                    bell.cubicTo(7, 2, 17, 2, 17, 9); bell.lineTo(17, 14); bell.lineTo(19, 17); bell.close();
                    canvas.drawPath(bell, paint); canvas.drawArc(new RectF(9, 17, 15, 23), 0, 180, false, paint); break;
                case "book":
                    line(canvas, 12, 6, 7, 4, 2, 4, 2, 18, 7, 18, 12, 20, 17, 18, 22, 18, 22, 4, 17, 4, 12, 6, 12, 20); break;
                case "mlc":
                    canvas.drawRoundRect(new RectF(5, 3, 19, 21), 2, 2, paint);
                    line(canvas, 12, 6, 12, 12); line(canvas, 9, 9, 15, 9);
                    line(canvas, 9, 16, 15, 16); break;
                case "shield":
                    Path shield = new Path(); shield.moveTo(12, 2); shield.lineTo(20, 5); shield.lineTo(20, 11);
                    shield.cubicTo(20, 17, 15, 21, 12, 22); shield.cubicTo(9, 21, 4, 17, 4, 11); shield.lineTo(4, 5); shield.close();
                    canvas.drawPath(shield, paint); line(canvas, 8, 12, 11, 15, 16, 9); break;
                case "check": line(canvas, 5, 12, 10, 17, 20, 6); break;
                default:
                    canvas.drawCircle(12, 12, 9, paint); line(canvas, 12, 7, 12, 12, 16, 14); break;
            }
            canvas.restore();
        }
    }
}
