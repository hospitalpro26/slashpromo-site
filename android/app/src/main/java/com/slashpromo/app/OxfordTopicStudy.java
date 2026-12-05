package com.slashpromo.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripperByArea;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.json.JSONArray;
import org.json.JSONObject;

/** Layout metadata is public. Every answer is read from an account's private local source. */
final class OxfordTopicStudy {
    static final String PDF_HASH = "a15f0ebd16d97fec53707f6b48f644e151f4ddb29bbfb21e1827bd005130f1ab";
    static final String PACK_HASH = "99ac70093cc20c8e86372a3b65b419380dc93ead8815f3b6c0e464b10717cf88";
    private JSONObject index;
    private File verifiedPdf;
    private long verifiedLength, verifiedModified;

    static final class Section {
        final int page;
        final RectF rect;
        final String label;
        final boolean visual;
        Section(JSONArray row) throws Exception {
            page = row.getInt(0);
            int left = page % 2 == 0 ? 52 : 41;
            rect = new RectF(left, row.getInt(1), left + (page % 2 == 0 ? 240 : 239), row.getInt(2));
            label = row.getString(3);
            visual = row.getInt(4) == 1;
        }
    }

    static final class Answer {
        final String text;
        final Bitmap image;
        Answer(String text, Bitmap image) { this.text = text; this.image = image; }
    }

    List<Section> sections(Context context, String topic) throws Exception {
        if (index == null) {
            try (InputStream in = context.getResources().openRawResource(R.raw.oxford_study_index)) {
                index = new JSONObject(readText(in));
            }
        }
        List<Section> result = new ArrayList<>();
        JSONArray rows = index.getJSONArray(topic);
        for (int i = 0; i < rows.length(); i++) result.add(new Section(rows.getJSONArray(i)));
        return result;
    }

    static String question(String topic, String section) {
        String label = section.replaceFirst("[:.?]+$", "");
        switch (label.toLowerCase(Locale.ROOT)) {
            case "causes": case "aetiology": return "What causes " + topic + "?";
            case "symptoms": return "Which symptoms suggest " + topic + "?";
            case "signs": return "Which examination findings suggest " + topic + "?";
            case "presentation": case "clinical features": return "How does " + topic + " present?";
            case "tests": case "investigations": return "Which investigations are described for " + topic + "?";
            case "diagnosis": return "How is " + topic + " diagnosed?";
            case "treatment": case "management": return "How does this edition approach management of " + topic + "?";
            case "complications": return "What complications can occur with " + topic + "?";
            case "differential diagnosis": return "What are the differential diagnoses for " + topic + "?";
            case "overview": return "What should you recall about " + topic + "?";
            default: return "What does the section on “" + label + "” explain about " + topic + "?";
        }
    }

    Answer read(String topic, int at, Section section, File pack, File pdf) throws Exception {
        if (pack.isFile()) {
            try (ZipFile zip = new ZipFile(pack)) {
                if (section.visual) {
                    try (InputStream in = entry(zip, topic + "/" + at + ".webp")) {
                        Bitmap image = BitmapFactory.decodeStream(in);
                        if (image == null) throw new IOException("Unreadable source illustration");
                        return new Answer("", image);
                    }
                }
                try (InputStream in = entry(zip, topic + ".json")) {
                    return new Answer(new JSONArray(readText(in)).getString(at), null);
                }
            }
        }
        if (!pdf.equals(verifiedPdf) || pdf.length() != verifiedLength || pdf.lastModified() != verifiedModified) {
            if (!PDF_HASH.equals(digest(pdf))) throw new IOException("Use the private study file for this PDF layout.");
            verifiedPdf = pdf;
            verifiedLength = pdf.length();
            verifiedModified = pdf.lastModified();
        }
        return readRegion(pdf, section);
    }

    static Answer readRegion(File pdf, Section section) throws IOException {
        int page = OxfordClinicalIndex.physicalIndex(section.page);
        if (!section.visual) {
            try (PDDocument doc = PDDocument.load(pdf, MemoryUsageSetting.setupTempFileOnly())) {
                PDFTextStripperByArea reader = new PDFTextStripperByArea();
                reader.setSortByPosition(true);
                reader.addRegion("answer", section.rect);
                reader.extractRegions(doc.getPage(page));
                String text = reader.getTextForRegion("answer").trim();
                if (!text.isEmpty()) return new Answer(readableSymbols(text), null);
            }
        }
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(fd); PdfRenderer.Page sheet = renderer.openPage(page)) {
            float scale = 3f;
            Bitmap image = Bitmap.createBitmap(Math.round(section.rect.width() * scale),
                    Math.round(section.rect.height() * scale), Bitmap.Config.ARGB_8888);
            image.eraseColor(Color.WHITE);
            Matrix transform = new Matrix();
            transform.setScale(scale, scale);
            transform.postTranslate(-section.rect.left * scale, -section.rect.top * scale);
            sheet.render(image, null, transform, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            return new Answer("", image);
        }
    }

    // Embedded glyphs in this edition were checked against their printed shapes.
    private static String readableSymbols(String value) {
        return value
                .replace("\ue000", "↑")
                .replace("\ue001", "↓")
                .replace("\ue002", "⇄")
                .replace("\ue003", "→")
                .replace("\ue005", "≲")
                .replace("\ue006", "≳")
                .replace("\ue007", "▶")
                .replace("\ue008", "δ")
                .replace("\ue009", "↔")
                .replace("\ue013", "∵")
                .replace("\ue014", "℞")
                .replace("\ue018", "∴")
                .replace("\ue020", "β")
                .replace("\ue022", "▶▶")
                .replace("\ue025", "α")
                .replace("\ue028", "✓")
                .replace("\ue031", "Δ")
                .replace("\ue032", "♂")
                .replace("\ue033", "♀")
                .replace("\ue034", "γ")
                .replace("\ue045", "▪")
                .replace("\ue056", "≈")
                .replace("\ue057", "℞")
                .replace("\ue058", "β")
                .replace("\ue059", "Δ")
                .replace("\ue098", "⚠");
    }

    static String digest(File file) throws Exception {
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[65536];
            for (int n; (n = in.read(buffer)) != -1;) hash.update(buffer, 0, n);
        }
        StringBuilder result = new StringBuilder(64);
        for (byte b : hash.digest()) result.append(String.format(Locale.ROOT, "%02x", b & 255));
        return result.toString();
    }

    private static InputStream entry(ZipFile zip, String name) throws IOException {
        ZipEntry item = zip.getEntry(name);
        if (item == null) throw new IOException("Missing study section");
        return zip.getInputStream(item);
    }

    private static String readText(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int n; (n = in.read(buffer)) != -1;) {
            if (out.size() + n > 2_000_000) throw new IOException("Study index too large");
            out.write(buffer, 0, n);
        }
        return out.toString(StandardCharsets.UTF_8.name());
    }
}
