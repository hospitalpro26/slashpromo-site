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
 * One-page A4 renderer for the owner-assigned Sindh provisional MLC proforma.
 * Measures every complete entry and reserves the signing area before drawing.
 * Never truncates a finding, creates a second page, or changes an issued PDF.
 */
final class MlcPdf {
    private static final int PAGE_WIDTH = 595;
    private static final int PAGE_HEIGHT = 842;
    private static final float LEFT = 30f;
    private static final float RIGHT = PAGE_WIDTH - LEFT;
    private static final float WIDTH = RIGHT - LEFT;
    private static final float BODY_BOTTOM = 782f;
    private static final float PAD = 2.5f;
    private static final float[] BODY_SIZES = {9.5f, 9f, 8.5f};
    private static final int MAX_INJURIES = 200;
    private static final int MAX_FORM_CHARS = 250000;
    private static final int MAX_PNG_BYTES = 262144;
    private static final int INK = Color.rgb(24, 28, 34);
    private static final int STAMP_BLUE = Color.rgb(25, 61, 117);
    private static final String TOO_LONG = "This certificate is too long for the single-page A4 proforma. "
            + "Shorten the entries or approved stamp, then review again. Your draft is retained; no text has been removed.";

    private MlcPdf() {}

    /** A non-mutating layout check, also used before enabling issue/download. */
    static void checkSinglePage(JSONObject profile, JSONObject form) {
        JSONArray injuries = validate(profile, form, true);
        Planner planner = new Planner(profile.optJSONObject("hospital"), profile.optJSONObject("doctor"), form, true, null);
        planner.compose(injuries);
    }

    static byte[] render(JSONObject profile, JSONObject form, boolean draft) throws Exception {
        JSONArray injuries = validate(profile, form, draft);
        Bitmap signature = null;
        PdfDocument document = new PdfDocument();
        try {
            if (!draft) signature = signature(value(profile.optJSONObject("doctor"), "signaturePng"));
            Planner planner = new Planner(profile.optJSONObject("hospital"), profile.optJSONObject("doctor"), form, draft, signature);
            planner.compose(injuries);
            PdfDocument.Page page = document.startPage(new PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create());
            try {
                Canvas canvas = page.getCanvas();
                canvas.drawColor(Color.WHITE);
                for (Op op : planner.pages.get(0).ops) op.draw(canvas);
                if (draft) drawWatermark(canvas);
                drawFooter(canvas, planner.reference, 1, 1, draft);
            } finally { document.finishPage(page); }
            try (ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                document.writeTo(bytes);
                return bytes.toByteArray();
            }
        } finally {
            document.close();
            if (signature != null) signature.recycle();
        }
    }

    private static JSONArray validate(JSONObject profile, JSONObject form, boolean draft) {
        if (profile == null || form == null) throw new IllegalArgumentException("Certificate information is missing.");
        JSONObject hospital = profile.optJSONObject("hospital"), doctor = profile.optJSONObject("doctor");
        if (hospital == null || doctor == null || value(hospital, "name").isEmpty() || value(doctor, "name").isEmpty())
            throw new IllegalArgumentException("An owner-approved hospital and doctor profile are required.");
        if (!"sindh-provisional-v1".equals(value(hospital, "templateId")) || hospital.optInt("templateVersion", 0) != 1)
            throw new IllegalArgumentException("This hospital proforma is not supported by this app version.");
        if (form.toString().length() > MAX_FORM_CHARS) throw new IllegalArgumentException("This certificate is too large to export.");
        JSONArray injuries = form.optJSONArray("injuries");
        if (injuries == null) injuries = new JSONArray();
        if (injuries.length() > MAX_INJURIES) throw new IllegalArgumentException(TOO_LONG);
        if (value(doctor, "stampText").length() > 1200) throw new IllegalArgumentException("The approved stamp text is too long.");
        if (!draft && (value(form, "certificateNumber").isEmpty() || value(form, "certificateDate").isEmpty()
                || value(form, "patientName").isEmpty()))
            throw new IllegalArgumentException("Certificate number, date and injured person's name are required.");
        for (int i = 0; i < injuries.length(); i++)
            if (injuries.optJSONObject(i) == null) throw new IllegalArgumentException("An injury entry is invalid.");
        return injuries;
    }

    private interface Op { void draw(Canvas canvas); }
    private static final class PagePlan { final List<Op> ops = new ArrayList<>(); }

    private static final class Cell {
        final String text;
        final float width;
        final boolean bold;
        final Layout.Alignment alignment;
        Cell(String text, float width) { this(text, width, false, Layout.Alignment.ALIGN_NORMAL); }
        Cell(String text, float width, boolean bold, Layout.Alignment alignment) {
            this.text = text; this.width = width; this.bold = bold; this.alignment = alignment;
        }
    }
    private static final class Table {
        final Cell[] header;
        Table(Cell... header) { this.header = header; }
    }

    private static final class Planner {
        final JSONObject hospital, doctor, form;
        final boolean draft;
        final Bitmap signature;
        final String reference;
        final List<PagePlan> pages = new ArrayList<>();
        PagePlan page;
        float y, bodySize, tableBottom, signingHeight;
        StaticLayout stampLayout, signingLabel;
        final float stampWidth = 248f;

        Planner(JSONObject hospital, JSONObject doctor, JSONObject form, boolean draft, Bitmap signature) {
            this.hospital = hospital; this.doctor = doctor; this.form = form;
            this.draft = draft; this.signature = signature;
            String prefix = value(hospital, "referencePrefix"), number = value(form, "certificateNumber");
            reference = number.startsWith(prefix) ? number : prefix + number;
        }

        void compose(JSONArray injuries) {
            // Reflow complete text at bounded, legible sizes. There is no cropped or
            // scaled-to-invisibility fallback and no pagination path.
            for (float size : BODY_SIZES) {
                bodySize = size;
                prepareSigningArea();
                reset();
                composeBody(injuries, 0f, 0f, 0f);
                if (y > tableBottom + .01f) continue;
                float spare = Math.max(0f, tableBottom - y);
                float investigationSpace = Math.min(24f, spare * .14f);
                float classificationSpace = Math.min(Math.max(0, 4 - Math.max(1, injuries.length())) * 15f, spare * .18f);
                float descriptionSpace = spare - investigationSpace - classificationSpace;
                reset();
                composeBody(injuries, descriptionSpace, investigationSpace, classificationSpace);
                if (y > tableBottom + .1f) throw new IllegalArgumentException(TOO_LONG);
                signatureBlock();
                return;
            }
            pages.clear();
            throw new IllegalArgumentException(TOO_LONG);
        }

        void reset() {
            pages.clear(); page = new PagePlan(); pages.add(page); y = 25f;
        }

        void prepareSigningArea() {
            String stamp = value(doctor, "stampText");
            if (stamp.isEmpty()) stamp = value(doctor, "name") + "\n" + value(doctor, "designation") + "\n" + value(hospital, "name");
            String pmdc = value(doctor, "pmdc");
            boolean pmdcAlreadyPrinted = Arrays.stream(stamp.split("\n"))
                    .anyMatch(line -> line.trim().equalsIgnoreCase("PMDC: " + pmdc));
            if (!pmdc.isEmpty() && !pmdcAlreadyPrinted) stamp += "\nPMDC: " + pmdc;
            stampLayout = layout(stamp, stampWidth, bodySize, true, Layout.Alignment.ALIGN_CENTER, STAMP_BLUE);
            signingLabel = layout(draft ? "Unsigned draft - not issued" : "Authorized medical officer",
                    stampWidth, 8.5f, false, Layout.Alignment.ALIGN_CENTER, INK);
            signingHeight = 41f + stampLayout.getHeight() + 4f + signingLabel.getHeight();
            tableBottom = BODY_BOTTOM - signingHeight - 8f;
        }

        void composeBody(JSONArray injuries, float descriptionSpace, float investigationSpace, float classificationSpace) {
            String phone = value(hospital, "phone");
            if (!phone.isEmpty()) text("Phone No: " + phone, 8.5f, false, Layout.Alignment.ALIGN_CENTER, 0f);
            String heading = value(hospital, "heading");
            text(heading.isEmpty() ? "OFFICE OF THE CASUALTY MEDICAL OFFICER" : heading,
                    10.5f, true, Layout.Alignment.ALIGN_CENTER, 0f);
            String hospitalLine = value(hospital, "name"), district = value(hospital, "district");
            if (!district.isEmpty()) hospitalLine += ", DISTRICT " + district;
            text(hospitalLine.toUpperCase(Locale.ROOT), 10.5f, true, Layout.Alignment.ALIGN_CENTER, 2f);
            row(false, bodySize, 14f,
                    new Cell("No: " + display(reference), WIDTH * .61f),
                    new Cell("Dated: " + date(value(form, "certificateDate")), WIDTH * .39f));
            text("To,", bodySize, false, Layout.Alignment.ALIGN_NORMAL, 0f);
            StaticLayout recipient = layout("The S.H.O.\nPolice Station: " + field("policeStation"),
                    WIDTH - 100f, bodySize, true, Layout.Alignment.ALIGN_NORMAL, INK);
            addLayout(recipient, LEFT + 100f, y); y += recipient.getHeight() + 5f;
            float titleWidth = Math.min(WIDTH, 405f), titleX = LEFT + (WIDTH - titleWidth) / 2f;
            StaticLayout title = layout("PROVISIONAL MEDICOLEGAL CERTIFICATE", titleWidth - PAD * 2, 10.5f,
                    true, Layout.Alignment.ALIGN_CENTER, INK);
            float titleHeight = title.getHeight() + PAD * 2;
            page.ops.add(new Box(titleX, y, titleWidth, titleHeight));
            addLayout(title, titleX + PAD, y + PAD); y += titleHeight + 4f;

            row(new Cell("Name of Injured: " + field("patientName"), WIDTH));
            row(new Cell("Age: " + field("age"), WIDTH * .22f),
                    new Cell("Sex: " + field("sex"), WIDTH * .25f), new Cell("Caste: " + field("caste"), WIDTH * .53f));
            row(new Cell("Address: " + field("address"), WIDTH));
            heading("MARKS OF IDENTIFICATION");
            row(new Cell("01: " + field("identification1"), WIDTH));
            row(new Cell("02: " + field("identification2"), WIDTH));
            row(new Cell("Brought by (Self/Police): " + field("broughtBy"), WIDTH * .43f),
                    new Cell("P.S. No: " + field("policeReference"), WIDTH * .30f),
                    new Cell("Dated: " + date(value(form, "policeReferenceDate")), WIDTH * .27f));
            row(new Cell("Date of incident: " + date(value(form, "incidentDate")), WIDTH * .5f),
                    new Cell("Time of incident: " + field("incidentTime"), WIDTH * .5f));
            row(new Cell("Date of arrival: " + date(value(form, "arrivalDate")), WIDTH * .5f),
                    new Cell("Time of arrival: " + field("arrivalTime"), WIDTH * .5f));
            row(new Cell("History of: " + field("history"), WIDTH));

            float numberWidth = 42f;
            Table descriptions = new Table(headerCell("INJURY\nNO.", numberWidth), headerCell("DESCRIPTION OF INJURIES", WIDTH - numberWidth));
            tableHeader(descriptions);
            if (injuries.length() == 0) row(new Cell("-", numberWidth), new Cell("-", WIDTH - numberWidth));
            for (int i = 0; i < injuries.length(); i++)
                row(new Cell(Integer.toString(i + 1), numberWidth),
                        new Cell(display(value(injuries.optJSONObject(i), "description")), WIDTH - numberWidth));
            blankRows(descriptions, descriptionSpace);

            heading("INVESTIGATIONS");
            row(true, bodySize, 24f, new Cell(field("investigations"), WIDTH));
            blankRows(new Table(headerCell("", WIDTH)), investigationSpace);

            float natureWidth = WIDTH * .5f, weaponWidth = WIDTH * .22f;
            float durationWidth = WIDTH - numberWidth - natureWidth - weaponWidth;
            Table classification = new Table(headerCell("INJURY\nNO.", numberWidth), headerCell("NATURE OF INJURY", natureWidth),
                    headerCell("KIND OF WEAPON", weaponWidth), headerCell("DURATION OF INJURY", durationWidth));
            tableHeader(classification);
            if (injuries.length() == 0) row(new Cell("-", numberWidth), new Cell("-", natureWidth), new Cell("-", weaponWidth), new Cell("-", durationWidth));
            for (int i = 0; i < injuries.length(); i++) {
                JSONObject injury = injuries.optJSONObject(i);
                row(new Cell(Integer.toString(i + 1), numberWidth), new Cell(display(value(injury, "nature")), natureWidth),
                        new Cell(display(value(injury, "weapon")), weaponWidth), new Cell(display(value(injury, "duration")), durationWidth));
            }
            blankRows(classification, classificationSpace);
            if (!value(form, "opinion").isEmpty()) {
                heading("MEDICAL OFFICER'S OPINION / REMARKS");
                row(new Cell(value(form, "opinion"), WIDTH));
            }
        }

        String field(String name) { return display(value(form, name)); }
        void heading(String label) { row(true, bodySize, 16f, headerCell(label, WIDTH)); }
        void tableHeader(Table table) { row(true, bodySize, 21f, table.header); }
        void row(Cell... cells) { row(true, bodySize, bodySize + 6f, cells); }

        void row(boolean bordered, float size, float minimum, Cell... cells) {
            StaticLayout[] blocks = new StaticLayout[cells.length];
            float height = minimum;
            for (int i = 0; i < cells.length; i++) {
                Cell cell = cells[i];
                blocks[i] = layout(cell.text, cell.width - PAD * 2f, size, cell.bold, cell.alignment, INK);
                height = Math.max(height, blocks[i].getHeight() + PAD * 2f);
            }
            float x = LEFT;
            for (int i = 0; i < cells.length; i++) {
                if (bordered) page.ops.add(new Box(x, y, cells[i].width, height));
                addLayout(blocks[i], x + PAD, y + PAD);
                x += cells[i].width;
            }
            y += height;
        }

        void blankRows(Table table, float space) {
            // Only unused space gets writing rules. Never rule through entered text.
            if (space < 10f) return;
            int count = Math.max(1, Math.round(space / 14f));
            float height = space / count;
            for (int i = 0; i < count; i++) {
                float x = LEFT;
                for (Cell cell : table.header) { page.ops.add(new Box(x, y, cell.width, height)); x += cell.width; }
                y += height;
            }
        }

        void text(String text, float size, boolean bold, Layout.Alignment align, float gap) {
            StaticLayout block = layout(text, WIDTH, size, bold, align, INK);
            addLayout(block, LEFT, y); y += block.getHeight() + gap;
        }

        void signatureBlock() {
            // Anchored on this page, regardless of the number of injury rows.
            float x = RIGHT - stampWidth, top = BODY_BOTTOM - signingHeight;
            if (!draft && signature != null) {
                float scale = Math.min((stampWidth - 24f) / signature.getWidth(), 37f / signature.getHeight());
                float width = signature.getWidth() * scale, height = signature.getHeight() * scale;
                RectF rect = new RectF(x + (stampWidth - width) / 2f, top + (38f - height) / 2f,
                        x + (stampWidth + width) / 2f, top + (38f + height) / 2f);
                page.ops.add(new SignatureImage(signature, rect));
            } else {
                addLayout(layout("SIGNATURE NOT APPLIED", stampWidth, 8.5f, false,
                        Layout.Alignment.ALIGN_CENTER, Color.DKGRAY), x, top + 14f);
            }
            addLayout(stampLayout, x, top + 41f);
            addLayout(signingLabel, x, top + 41f + stampLayout.getHeight() + 4f);
        }

        void addLayout(StaticLayout block, float x, float top) {
            page.ops.add(new TextSlice(block, x, top, block.getWidth(), block.getHeight(), 0));
        }
    }

    private static Cell headerCell(String text, float width) {
        return new Cell(text, width, true, Layout.Alignment.ALIGN_CENTER);
    }

    /** The full measured layout is drawn; partial-line rendering is never used. */
    private static final class TextSlice implements Op {
        final StaticLayout layout;
        final float x, y, width, height;
        final int start;
        TextSlice(StaticLayout layout, float x, float y, float width, float height, int start) {
            this.layout = layout; this.x = x; this.y = y; this.width = width; this.height = height; this.start = start;
        }
        @Override public void draw(Canvas canvas) {
            int save = canvas.save();
            canvas.translate(x, y);
            layout.draw(canvas);
            canvas.restoreToCount(save);
        }
    }

    private static final class SignatureImage implements Op {
        final Bitmap bitmap;
        final RectF rect;
        SignatureImage(Bitmap bitmap, RectF rect) { this.bitmap = bitmap; this.rect = rect; }
        @Override public void draw(Canvas canvas) {
            canvas.drawBitmap(bitmap, null, rect, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
        }
    }

    private static final class Box implements Op {
        final float x, y, width, height;
        Box(float x, float y, float width, float height) { this.x = x; this.y = y; this.width = width; this.height = height; }
        @Override public void draw(Canvas canvas) {
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(Color.rgb(50, 53, 58));
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(.55f);
            canvas.drawRect(x, y, x + width, y + height, paint);
        }
    }

    private static StaticLayout layout(String text, float width, float size, boolean bold,
                                       Layout.Alignment alignment, int color) {
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        paint.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        paint.setTextSize(size); paint.setColor(color);
        return StaticLayout.Builder.obtain(text, 0, text.length(), paint, Math.max(1, (int)Math.floor(width)))
                .setAlignment(alignment).setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
                .setLineSpacing(0f, 1f).setIncludePad(true)
                .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE).build();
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

    private static String display(String value) { return value == null || value.isEmpty() ? "-" : value; }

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
        canvas.drawText("DRAFT - UNSIGNED", PAGE_WIDTH / 2f, PAGE_HEIGHT / 2f, paint);
        canvas.restoreToCount(save);
    }

    private static void drawFooter(Canvas canvas, String reference, int page, int total, boolean draft) {
        Paint rule = new Paint(Paint.ANTI_ALIAS_FLAG);
        rule.setColor(Color.LTGRAY);
        rule.setStrokeWidth(.6f);
        canvas.drawLine(LEFT, 795f, RIGHT, 795f, rule);
        String status = draft ? "DRAFT - UNSIGNED" : "Provisional medicolegal certificate";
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
