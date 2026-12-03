package com.slashpromo.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Offline A4 renderer for the owner-assigned Sindh provisional MLC proforma.
 * Receives an already authenticated, unlocked profile; never reads storage or
 * the network and never accepts hospital/stamp/signature overrides from a form.
 */
final class MlcPdf {
    private static final int PAGE_WIDTH = 595;
    private static final int PAGE_HEIGHT = 842;
    private static final float LEFT = 32f;
    private static final float RIGHT = PAGE_WIDTH - LEFT;
    private static final float WIDTH = RIGHT - LEFT;
    private static final float BODY_BOTTOM = 782f;
    private static final float PAD = 4f;
    private static final int MAX_PAGES = 120;
    private static final int MAX_INJURIES = 200;
    private static final int MAX_FORM_CHARS = 250000;
    private static final int MAX_PNG_BYTES = 262144;
    private static final int INK = Color.rgb(24, 28, 34);
    private static final int STAMP_BLUE = Color.rgb(25, 61, 117);

    private MlcPdf() {}

    static byte[] render(JSONObject profile, JSONObject form, boolean draft) throws Exception {
        if (profile == null || form == null) throw new IllegalArgumentException("Certificate information is missing.");
        JSONObject hospital = profile.optJSONObject("hospital");
        JSONObject doctor = profile.optJSONObject("doctor");
        if (hospital == null || doctor == null || value(hospital, "name").isEmpty()
                || value(doctor, "name").isEmpty()) {
            throw new IllegalArgumentException("An owner-approved hospital and doctor profile are required.");
        }
        if (!"sindh-provisional-v1".equals(value(hospital, "templateId"))
                || hospital.optInt("templateVersion", 0) != 1) {
            throw new IllegalArgumentException("This hospital proforma is not supported by this app version.");
        }
        if (form.toString().length() > MAX_FORM_CHARS) throw new IllegalArgumentException("This certificate is too large to export.");
        JSONArray injuries = form.optJSONArray("injuries");
        if (injuries != null && injuries.length() > MAX_INJURIES) {
            throw new IllegalArgumentException("A certificate can contain up to 200 injury entries.");
        }
        String stampText = value(doctor, "stampText");
        if (stampText.length() > 1200) throw new IllegalArgumentException("The approved stamp text is too long.");
        if (!draft && (value(form, "certificateNumber").isEmpty() || value(form, "certificateDate").isEmpty()
                || value(form, "patientName").isEmpty())) {
            throw new IllegalArgumentException("Certificate number, date and injured person's name are required.");
        }

        Bitmap signature = null;
        PdfDocument document = new PdfDocument();
        try {
            if (!draft) signature = signature(value(doctor, "signaturePng"));
            Planner planner = new Planner(hospital, doctor, form, draft, signature);
            planner.compose(injuries == null ? new JSONArray() : injuries);
            int total = planner.pages.size();
            for (int i = 0; i < total; i++) {
                PdfDocument.Page page = document.startPage(new PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, i + 1).create());
                try {
                    Canvas canvas = page.getCanvas();
                    canvas.drawColor(Color.WHITE);
                    for (Op op : planner.pages.get(i).ops) op.draw(canvas);
                    if (draft) drawWatermark(canvas);
                    drawFooter(canvas, planner.reference, i + 1, total, draft);
                } finally {
                    document.finishPage(page);
                }
            }
            try (ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                document.writeTo(bytes);
                return bytes.toByteArray();
            }
        } finally {
            document.close();
            if (signature != null) signature.recycle();
        }
    }

    private interface Op { void draw(Canvas canvas); }

    private static final class PagePlan {
        final List<Op> ops = new ArrayList<>();
    }

    private static final class Cell {
        final String text;
        final float width;
        final boolean bold;
        final Layout.Alignment alignment;
        Cell(String text, float width) { this(text, width, false, Layout.Alignment.ALIGN_NORMAL); }
        Cell(String text, float width, boolean bold, Layout.Alignment alignment) {
            this.text = text;
            this.width = width;
            this.bold = bold;
            this.alignment = alignment;
        }
    }

    private static final class Table {
        final Cell[] header;
        Table(Cell... header) { this.header = header; }
    }

    private static final class Planner {
        final JSONObject hospital;
        final JSONObject doctor;
        final JSONObject form;
        final boolean draft;
        final Bitmap signature;
        final String reference;
        final List<PagePlan> pages = new ArrayList<>();
        PagePlan page;
        float y;

        Planner(JSONObject hospital, JSONObject doctor, JSONObject form, boolean draft, Bitmap signature) {
            this.hospital = hospital;
            this.doctor = doctor;
            this.form = form;
            this.draft = draft;
            this.signature = signature;
            String prefix = value(hospital, "referencePrefix");
            String number = value(form, "certificateNumber");
            reference = number.startsWith(prefix) ? number : prefix + number;
        }

        void compose(JSONArray injuries) {
            newPage(false);
            String phone = value(hospital, "phone");
            if (!phone.isEmpty()) text("Phone: " + phone, 8.5f, false, Layout.Alignment.ALIGN_OPPOSITE, 2f);
            String heading = value(hospital, "heading");
            text(heading.isEmpty() ? "OFFICE OF THE CASUALTY MEDICAL OFFICER" : heading,
                    11.5f, true, Layout.Alignment.ALIGN_CENTER, 2f);
            String hospitalLine = value(hospital, "name");
            String district = value(hospital, "district");
            if (!district.isEmpty()) hospitalLine += ", DISTRICT " + district;
            text(hospitalLine.toUpperCase(Locale.ROOT), 11f, true, Layout.Alignment.ALIGN_CENTER, 5f);
            row(null, false, 20f,
                    new Cell("No: " + display(reference), WIDTH * .59f),
                    new Cell("Dated: " + date(value(form, "certificateDate")), WIDTH * .41f));
            text("To,\nThe S.H.O.\nPolice Station: " + display(value(form, "policeStation")),
                    10f, false, Layout.Alignment.ALIGN_NORMAL, 6f);
            heading("PROVISIONAL MEDICOLEGAL CERTIFICATE");

            row(null, false, 22f, new Cell("Name of Injured: " + field("patientName"), WIDTH));
            row(null, false, 22f,
                    new Cell("Age: " + field("age"), WIDTH * .21f),
                    new Cell("Sex: " + field("sex"), WIDTH * .25f),
                    new Cell("Caste: " + field("caste"), WIDTH * .54f));
            row(null, false, 25f, new Cell("Address: " + field("address"), WIDTH));
            heading("MARKS OF IDENTIFICATION");
            row(null, false, 22f, new Cell("01: " + field("identification1"), WIDTH));
            row(null, false, 22f, new Cell("02: " + field("identification2"), WIDTH));
            row(null, false, 22f,
                    new Cell("Brought by (Self / Police): " + field("broughtBy"), WIDTH * .5f),
                    new Cell("P.S. No: " + field("policeReference"), WIDTH * .5f));
            row(null, false, 22f, new Cell("Police reference dated: " + date(value(form, "policeReferenceDate")), WIDTH));
            row(null, false, 22f,
                    new Cell("Date of incident: " + date(value(form, "incidentDate")), WIDTH * .5f),
                    new Cell("Time of incident: " + field("incidentTime"), WIDTH * .5f));
            row(null, false, 22f,
                    new Cell("Date of arrival: " + date(value(form, "arrivalDate")), WIDTH * .5f),
                    new Cell("Time of arrival: " + field("arrivalTime"), WIDTH * .5f));
            row(null, false, 38f, new Cell("History of: " + field("history"), WIDTH));

            Table descriptions = new Table(
                    headerCell("INJURY\nNO.", 42f),
                    headerCell("DESCRIPTION OF INJURIES", WIDTH - 42f));
            tableHeader(descriptions);
            if (injuries.length() == 0) {
                row(descriptions, true, 60f, new Cell("—", 42f), new Cell("—", WIDTH - 42f));
            } else {
                for (int i = 0; i < injuries.length(); i++) {
                    JSONObject injury = injuries.optJSONObject(i);
                    if (injury == null) throw new IllegalArgumentException("An injury entry is invalid.");
                    row(descriptions, true, 32f,
                            new Cell(Integer.toString(i + 1), 42f),
                            new Cell(display(value(injury, "description")), WIDTH - 42f));
                }
            }

            Table investigation = new Table(headerCell("INVESTIGATIONS", WIDTH));
            tableHeader(investigation);
            row(investigation, false, 40f, new Cell(field("investigations"), WIDTH));

            float natureWidth = 229f;
            float weaponWidth = 125f;
            float durationWidth = WIDTH - 42f - natureWidth - weaponWidth;
            Table nature = new Table(headerCell("INJURY\nNO.", 42f), headerCell("NATURE OF INJURY", natureWidth),
                    headerCell("KIND OF WEAPON", weaponWidth), headerCell("DURATION OF INJURY", durationWidth));
            tableHeader(nature);
            if (injuries.length() == 0) {
                row(nature, true, 32f, new Cell("—", 42f), new Cell("—", natureWidth),
                        new Cell("—", weaponWidth), new Cell("—", durationWidth));
            } else {
                for (int i = 0; i < injuries.length(); i++) {
                    JSONObject injury = injuries.optJSONObject(i);
                    row(nature, true, 28f, new Cell(Integer.toString(i + 1), 42f),
                            new Cell(display(value(injury, "nature")), natureWidth),
                            new Cell(display(value(injury, "weapon")), weaponWidth),
                            new Cell(display(value(injury, "duration")), durationWidth));
                }
            }
            if (!value(form, "opinion").isEmpty()) {
                Table opinion = new Table(headerCell("MEDICAL OFFICER'S OPINION / REMARKS", WIDTH));
                tableHeader(opinion);
                row(opinion, false, 30f, new Cell(value(form, "opinion"), WIDTH));
            }
            signatureBlock();
        }

        String field(String name) { return display(value(form, name)); }

        void newPage(boolean continuation) {
            if (pages.size() >= MAX_PAGES) throw new IllegalArgumentException("The certificate exceeds 120 pages.");
            page = new PagePlan();
            pages.add(page);
            y = 30f;
            if (continuation) {
                addText("MEDICOLEGAL CERTIFICATE — CONTINUATION", LEFT, y, WIDTH, 10f, true,
                        Layout.Alignment.ALIGN_CENTER, INK);
                y += 19f;
                StaticLayout summary = layout("No: " + display(reference) + "    •    Injured: " + field("patientName"),
                        WIDTH, 8.5f, false, Layout.Alignment.ALIGN_NORMAL, INK);
                addLayout(summary, LEFT, y);
                y += summary.getHeight() + 10f;
                if (y > BODY_BOTTOM - 120f) throw new IllegalArgumentException("Certificate reference or injured person's name is too long.");
            }
        }

        void text(String text, float size, boolean bold, Layout.Alignment align, float gap) {
            StaticLayout block = layout(text, WIDTH, size, bold, align, INK);
            int start = 0;
            while (start < block.getLineCount()) {
                int end = fitLines(block, start, BODY_BOTTOM - y);
                if (end == start) { newPage(true); continue; }
                float height = lineHeight(block, start, end);
                page.ops.add(new TextSlice(block, LEFT, y, WIDTH, height, start));
                y += height;
                start = end;
                if (start < block.getLineCount()) newPage(true);
            }
            y += gap;
        }

        void heading(String label) {
            row(null, false, 23f, headerCell(label, WIDTH));
        }

        void tableHeader(Table table) {
            float h = measuredHeight(table.header, 9f, 26f);
            if (BODY_BOTTOM - y < h + 30f) newPage(true);
            drawUnsplit(table.header, 9f, h, true);
        }

        void row(Table table, boolean repeatNumber, float minHeight, Cell... cells) {
            StaticLayout[] layouts = new StaticLayout[cells.length];
            int[] positions = new int[cells.length];
            float fullHeight = minHeight;
            for (int i = 0; i < cells.length; i++) {
                Cell cell = cells[i];
                layouts[i] = layout(cell.text, cell.width - 2 * PAD, 9.5f, cell.bold, cell.alignment, INK);
                fullHeight = Math.max(fullHeight, layouts[i].getHeight() + 2 * PAD);
            }
            float headerHeight = table == null ? 0 : measuredHeight(table.header, 9f, 26f);
            float freshCapacity = BODY_BOTTOM - 95f - headerHeight;
            if (fullHeight <= freshCapacity && fullHeight > BODY_BOTTOM - y) {
                newPage(true);
                if (table != null) drawUnsplit(table.header, 9f, headerHeight, true);
            }
            boolean more = true;
            while (more) {
                float available = BODY_BOTTOM - y;
                if (available < 27f) {
                    newPage(true);
                    if (table != null) drawUnsplit(table.header, 9f, headerHeight, true);
                    available = BODY_BOTTOM - y;
                }
                int[] ends = new int[cells.length];
                float height = Math.min(minHeight, available);
                boolean progressed = false;
                more = false;
                for (int i = 0; i < cells.length; i++) {
                    int start = positions[i];
                    ends[i] = fitLines(layouts[i], start, available - 2 * PAD);
                    if (ends[i] > start) {
                        progressed = true;
                        height = Math.max(height, lineHeight(layouts[i], start, ends[i]) + 2 * PAD);
                    }
                    if (ends[i] < layouts[i].getLineCount()) more = true;
                }
                if (!progressed) throw new IllegalArgumentException("The certificate contains text which cannot fit on an A4 page.");
                float x = LEFT;
                for (int i = 0; i < cells.length; i++) {
                    int start = positions[i];
                    int end = ends[i];
                    // Repeat injury numbers when a very long table row continues.
                    if (repeatNumber && i == 0 && start >= layouts[i].getLineCount()) {
                        start = 0;
                        end = layouts[i].getLineCount();
                    }
                    page.ops.add(new Box(x, y, cells[i].width, height, cells[i].bold ? Color.rgb(241, 243, 245) : Color.TRANSPARENT));
                    if (end > start) page.ops.add(new TextSlice(layouts[i], x + PAD, y + PAD,
                            cells[i].width - 2 * PAD, height - 2 * PAD, start));
                    x += cells[i].width;
                    positions[i] = ends[i];
                }
                y += height;
                if (more) {
                    newPage(true);
                    if (table != null) drawUnsplit(table.header, 9f, headerHeight, true);
                }
            }
        }

        void drawUnsplit(Cell[] cells, float size, float height, boolean shaded) {
            float x = LEFT;
            for (Cell cell : cells) {
                StaticLayout block = layout(cell.text, cell.width - 2 * PAD, size, cell.bold, cell.alignment, INK);
                page.ops.add(new Box(x, y, cell.width, height, shaded ? Color.rgb(241, 243, 245) : Color.TRANSPARENT));
                addLayout(block, x + PAD, y + PAD);
                x += cell.width;
            }
            y += height;
        }

        void signatureBlock() {
            String stamp = value(doctor, "stampText");
            if (stamp.isEmpty()) stamp = value(doctor, "name") + "\n" + value(doctor, "designation") + "\n" + value(hospital, "name");
            String pmdc = value(doctor, "pmdc");
            if (!pmdc.isEmpty()) stamp += "\nPMDC: " + pmdc;
            float blockWidth = 248f;
            StaticLayout stampLayout = layout(stamp, blockWidth, 10f, true, Layout.Alignment.ALIGN_CENTER, STAMP_BLUE);
            StaticLayout label = layout(draft ? "Unsigned draft — not issued" : "Authorized medical officer",
                    blockWidth, 8.5f, false, Layout.Alignment.ALIGN_CENTER, INK);
            float height = 76f + stampLayout.getHeight() + label.getHeight();
            if (height > BODY_BOTTOM - 100f) throw new IllegalArgumentException("The approved stamp is too large for the proforma.");
            if (BODY_BOTTOM - y < height + 9f) newPage(true);
            y += 9f;
            float x = RIGHT - blockWidth;
            final float imageTop = y;
            if (!draft && signature != null) {
                final float maxWidth = blockWidth - 24f;
                final float scale = Math.min(maxWidth / signature.getWidth(), 57f / signature.getHeight());
                final float drawWidth = signature.getWidth() * scale;
                final float drawHeight = signature.getHeight() * scale;
                final RectF rect = new RectF(x + (blockWidth - drawWidth) / 2f,
                        imageTop + (58f - drawHeight) / 2f,
                        x + (blockWidth + drawWidth) / 2f,
                        imageTop + (58f + drawHeight) / 2f);
                page.ops.add(canvas -> canvas.drawBitmap(signature, null, rect, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG)));
            } else {
                addText("SIGNATURE NOT APPLIED", x, y + 25f, blockWidth, 8.5f, false, Layout.Alignment.ALIGN_CENTER, Color.DKGRAY);
            }
            y += 62f;
            addLayout(stampLayout, x, y);
            y += stampLayout.getHeight() + 5f;
            addLayout(label, x, y);
            y += label.getHeight() + 8f;
        }

        void addText(String text, float x, float top, float width, float size, boolean bold,
                     Layout.Alignment alignment, int color) {
            addLayout(layout(text, width, size, bold, alignment, color), x, top);
        }

        void addLayout(StaticLayout block, float x, float top) {
            page.ops.add(canvas -> {
                int save = canvas.save();
                canvas.translate(x, top);
                block.draw(canvas);
                canvas.restoreToCount(save);
            });
        }
    }

    private static Cell headerCell(String text, float width) {
        return new Cell(text, width, true, Layout.Alignment.ALIGN_CENTER);
    }

    private static float measuredHeight(Cell[] cells, float size, float minimum) {
        float height = minimum;
        for (Cell cell : cells) height = Math.max(height,
                layout(cell.text, cell.width - 2 * PAD, size, cell.bold, cell.alignment, INK).getHeight() + 2 * PAD);
        return height;
    }

    private static final class TextSlice implements Op {
        final StaticLayout layout;
        final float x, y, width, height;
        final int start;
        TextSlice(StaticLayout layout, float x, float y, float width, float height, int start) {
            this.layout = layout; this.x = x; this.y = y; this.width = width; this.height = height; this.start = start;
        }
        @Override public void draw(Canvas canvas) {
            int save = canvas.save();
            canvas.clipRect(x, y, x + width, y + height);
            canvas.translate(x, y - layout.getLineTop(start));
            layout.draw(canvas);
            canvas.restoreToCount(save);
        }
    }

    private static final class Box implements Op {
        final float x, y, width, height;
        final int fill;
        Box(float x, float y, float width, float height, int fill) {
            this.x = x; this.y = y; this.width = width; this.height = height; this.fill = fill;
        }
        @Override public void draw(Canvas canvas) {
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            if (fill != Color.TRANSPARENT) {
                paint.setColor(fill);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawRect(x, y, x + width, y + height, paint);
            }
            paint.setColor(Color.rgb(75, 79, 85));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(.6f);
            canvas.drawRect(x, y, x + width, y + height, paint);
        }
    }

    private static StaticLayout layout(String text, float width, float size, boolean bold,
                                       Layout.Alignment alignment, int color) {
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        paint.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        paint.setTextSize(size);
        paint.setColor(color);
        return StaticLayout.Builder.obtain(text, 0, text.length(), paint, Math.max(1, (int) Math.floor(width)))
                .setAlignment(alignment)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
                .setLineSpacing(1f, 1f)
                .setIncludePad(true)
                .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                .build();
    }

    private static int fitLines(StaticLayout block, int first, float space) {
        if (first >= block.getLineCount()) return first;
        int end = first;
        while (end < block.getLineCount() && block.getLineBottom(end) - block.getLineTop(first) <= space + .01f) end++;
        return end;
    }

    private static float lineHeight(StaticLayout block, int first, int end) {
        return end <= first ? 0f : block.getLineBottom(end - 1) - block.getLineTop(first);
    }

    private static Bitmap signature(String dataUrl) {
        if (dataUrl.isEmpty()) throw new IllegalArgumentException("The owner must approve a signature before issuing a signed PDF.");
        String encoded = dataUrl.startsWith("data:image/png;base64,") ? dataUrl.substring(22) : dataUrl;
        if (encoded.length() > ((MAX_PNG_BYTES + 2) / 3) * 4 + 16 || !encoded.matches("[A-Za-z0-9+/=\\r\\n]+")) {
            throw new IllegalArgumentException("The approved signature must be a PNG of up to 256 KB.");
        }
        byte[] bytes;
        try { bytes = Base64.decode(encoded, Base64.DEFAULT); }
        catch (IllegalArgumentException e) { throw new IllegalArgumentException("The approved signature PNG is invalid."); }
        try {
            byte[] magic = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};
            if (bytes.length < 33 || bytes.length > MAX_PNG_BYTES || !Arrays.equals(magic, Arrays.copyOf(bytes, 8))) {
                throw new IllegalArgumentException("The approved signature must be a valid PNG.");
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            if (bounds.outWidth < 1 || bounds.outHeight < 1 || bounds.outWidth > 2048 || bounds.outHeight > 1024
                    || (long) bounds.outWidth * bounds.outHeight > 2097152L || !"image/png".equals(bounds.outMimeType)) {
                throw new IllegalArgumentException("The approved signature PNG dimensions are invalid.");
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = 1;
            while (Math.max(bounds.outWidth, bounds.outHeight) / options.inSampleSize > 1200) options.inSampleSize *= 2;
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
            if (bitmap == null) throw new IllegalArgumentException("The approved signature PNG could not be decoded.");
            return bitmap;
        } finally { Arrays.fill(bytes, (byte) 0); }
    }

    private static String value(JSONObject source, String key) {
        if (source == null || source.isNull(key)) return "";
        return source.optString(key, "").replace("\r\n", "\n").replace('\r', '\n').trim();
    }

    private static String display(String value) { return value == null || value.isEmpty() ? "—" : value; }

    private static String date(String value) {
        if (value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) return value.substring(8) + "-" + value.substring(5, 7) + "-" + value.substring(0, 4);
        return display(value);
    }

    private static void drawWatermark(Canvas canvas) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        paint.setTextSize(48f);
        paint.setColor(Color.argb(45, 160, 28, 28));
        paint.setTextAlign(Paint.Align.CENTER);
        int save = canvas.save();
        canvas.rotate(-35f, PAGE_WIDTH / 2f, PAGE_HEIGHT / 2f);
        canvas.drawText("DRAFT — UNSIGNED", PAGE_WIDTH / 2f, PAGE_HEIGHT / 2f, paint);
        canvas.restoreToCount(save);
    }

    private static void drawFooter(Canvas canvas, String reference, int page, int total, boolean draft) {
        Paint rule = new Paint(Paint.ANTI_ALIAS_FLAG);
        rule.setColor(Color.LTGRAY);
        rule.setStrokeWidth(.6f);
        canvas.drawLine(LEFT, 795f, RIGHT, 795f, rule);
        String status = draft ? "DRAFT — UNSIGNED" : "Provisional medicolegal certificate";
        StaticLayout footer = layout(status + "  •  No: " + display(reference), WIDTH - 95f, 7.5f, false,
                Layout.Alignment.ALIGN_NORMAL, Color.DKGRAY);
        if (footer.getHeight() > 32f) throw new IllegalArgumentException("The certificate reference is too long for the page footer.");
        int save = canvas.save();
        canvas.translate(LEFT, 801f);
        footer.draw(canvas);
        canvas.restoreToCount(save);
        Paint number = new Paint(Paint.ANTI_ALIAS_FLAG);
        number.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        number.setTextSize(8f);
        number.setTextAlign(Paint.Align.RIGHT);
        number.setColor(Color.DKGRAY);
        canvas.drawText("Page " + page + " of " + total, RIGHT, 811f, number);
    }
}
