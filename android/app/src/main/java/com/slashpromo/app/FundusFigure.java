package com.slashpromo.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.Base64;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import static com.slashpromo.app.OwnerUi.*;

/** Inline photo with answer-only annotations. Coordinates are original image pixels. */
final class FundusFigure extends View {
    private final Bitmap photo;
    private final Rect source;
    private final RectF frame = new RectF();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path arrow = new Path();
    private final JSONArray points;
    private final TextView hint;
    private boolean marked, zoomed;
    private float focusX, focusY, tapX = -1, tapY;

    static void add(LinearLayout parent, JSONObject image, JSONArray points, boolean answered) {
        if (image == null) return;
        Bitmap bmp = null;
        try {
            byte[] data = Base64.decode(image.optString("data"), Base64.DEFAULT);
            bmp = BitmapFactory.decodeByteArray(data, 0, data.length);
        } catch (IllegalArgumentException ignored) { /* damaged offline image */ }
        if (bmp == null || image.optInt("width") != bmp.getWidth()
                || image.optInt("height") != bmp.getHeight()) {
            text(parent, "Photo unavailable. Refresh the offline copy.", 14, RED, true);
            return;
        }
        Context context = parent.getContext();
        gap(parent, 8);
        TextView hint = text(context, "", 13, MUTED, false);
        FundusFigure figure = new FundusFigure(context, bmp, image.optInt("visibleHeight", bmp.getHeight()),
                answered ? points : null, hint);
        parent.addView(figure, new LinearLayout.LayoutParams(-1, -2));
        gap(parent, 6);
        parent.addView(hint, new LinearLayout.LayoutParams(-1, -2));
        if (figure.marked) {
            for (int i = 0; i < points.length(); i++) {
                JSONObject p = points.optJSONObject(i);
                Button focus = button(parent, (i + 1) + "  ·  " + p.optString("label"), false,
                        () -> figure.zoom((float)p.optDouble("x"), (float)p.optDouble("y")));
                focus.setTextColor(TEAL);
                focus.setContentDescription("Zoom to " + focus.getText());
            }
            Button toggle = button(parent, "Hide arrows", false, () -> {});
            toggle.setOnClickListener(v -> {
                figure.marked = !figure.marked;
                toggle.setText(figure.marked ? "Hide arrows" : "Show arrows");
                figure.invalidate();
            });
        }
        gap(parent, 6);
    }

    private FundusFigure(Context c, Bitmap bmp, int height, JSONArray points, TextView hint) {
        super(c);
        this.photo = bmp;
        this.source = new Rect(0, 0, bmp.getWidth(), Math.max(1, Math.min(height, bmp.getHeight())));
        this.points = points;
        this.hint = hint;
        marked = points != null && points.length() > 0;
        setSaveEnabled(false);
        setFocusable(true);
        setOnClickListener(v -> {
            if (zoomed) {
                zoomed = false;
                updateHint();
                invalidate();
            } else if (tapX < 0) {
                zoom(source.width()/2f, source.height()/2f);
            } else {
                zoom(tapX * source.width()/getWidth(), tapY * source.height()/getHeight());
            }
            tapX = -1;
        });
        updateHint();
    }

    private void updateHint() {
        String message = zoomed ? "Tap the photo to reset." : "Tap anywhere on the photo to zoom in.";
        hint.setText(points == null ? message : message + " Tap a finding to focus.");
        setContentDescription("Fundus photograph. " + message);
    }

    private void zoom(float x, float y) {
        focusX = x;
        focusY = y;
        zoomed = true;
        updateHint();
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        // Keep ordinary View click handling so that vertical scrolling still works.
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            tapX = event.getX();
            tapY = event.getY();
        } else if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) tapX = -1;
        return super.onTouchEvent(event);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int height = Math.round(width * (float)source.height() / source.width());
        setMeasuredDimension(width, resolveSize(height, heightSpec));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight(), z = zoomed ? 3f : 1f;
        float sx = w * z / source.width(), sy = h * z / source.height();
        float left = Math.max(w - w*z, Math.min(0f, w/2 - focusX*sx));
        float top = Math.max(h - h*z, Math.min(0f, h/2 - focusY*sy));
        frame.set(left, top, left+w*z, top+h*z);
        // The same transform maps the cropped photo, the arrow tips and focused zoom.
        canvas.drawBitmap(photo, source, frame, paint);
        if (!marked) return;
        float unit = Math.min(getResources().getDisplayMetrics().density, Math.min(w,h)/118f);
        if (unit <= 0) return;
        canvas.save();
        canvas.scale(unit, unit);
        for (int i = 0; i < points.length(); i++) {
            JSONObject p = points.optJSONObject(i);
            float x = (left + sx*(float)p.optDouble("x")) / unit;
            float y = (top + sy*(float)p.optDouble("y")) / unit;
            if (x < 0 || x > w/unit || y < 0 || y > h/unit) continue;
            float dx = 0, dy = 0;
            if (points.length() == 2) {
                JSONObject other = points.optJSONObject(1-i);
                dx = sx * (float)(p.optDouble("x") - other.optDouble("x")) / unit;
                dy = sy * (float)(p.optDouble("y") - other.optDouble("y")) / unit;
            }
            drawMarker(canvas, i, x, y, dx, dy, w/unit, h/unit);
        }
        canvas.restore();
    }

    private void drawMarker(Canvas canvas, int index, float x, float y, float dx, float dy,
                            float width, float height) {
        // Prefer directions away from a neighbouring lesion, keeping the badge in frame.
        float best = -Float.MAX_VALUE, ux = 1, uy = 0;
        for (int n = 0; n < 16; n++) {
            double angle = n*Math.PI/8;
            float a = (float)Math.cos(angle), b = (float)Math.sin(angle);
            float cx = x + a*44, cy = y + b*44;
            float margin = Math.min(Math.min(cx,width-cx), Math.min(cy,height-cy));
            if (margin < 13) continue;
            float score = a*dx + b*dy + Math.min(margin, 18)*0.15f + (index==0 ? -a-b : a+b);
            if (score > best) { best = score; ux = a; uy = b; }
        }
        int fill = index == 0 ? 0xffffe45c : 0xff88f4ff;
        int dark = 0xff071d30;
        float cx = x + 44*ux, cy = y + 44*uy;
        // Leave a clear 5 dp gap at the target so a pinpoint lesion stays visible.
        arrow.rewind();
        arrow.moveTo(cx,cy);
        arrow.lineTo(x+6*ux,y+6*uy);
        arrow.lineTo(x+14*ux-5*uy,y+14*uy+5*ux);
        arrow.moveTo(x+6*ux,y+6*uy);
        arrow.lineTo(x+14*ux+5*uy,y+14*uy-5*ux);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(dark);
        paint.setStrokeWidth(5f);
        canvas.drawPath(arrow,paint);
        paint.setColor(fill);
        paint.setStrokeWidth(2.5f);
        canvas.drawPath(arrow,paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(dark);
        canvas.drawCircle(cx,cy,12,paint);
        paint.setColor(fill);
        canvas.drawCircle(cx,cy,10.5f,paint);
        paint.setColor(dark);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(13);
        canvas.drawText(index == 0 ? "1" : "2",cx,cy-(paint.ascent()+paint.descent())/2,paint);
    }
}
