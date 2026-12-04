package com.slashpromo.app;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.Base64;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Runs on a real Android runtime: no PdfDocument, MediaStore or PdfRenderer shadows. */
@RunWith(AndroidJUnit4.class)
public class MlcDocumentInstrumentedTest {
    private Context context;
    private final List<Uri> createdDownloads = new ArrayList<>();

    @Before public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        PDFBoxResourceLoader.init(context);
    }

    @After public void removeOnlySyntheticDownloads() {
        for (Uri uri : createdDownloads) context.getContentResolver().delete(uri, null, null);
    }

    @Test public void unsignedDraftGeneratesDownloadsAndReopensAsAnActualPdf() throws Exception {
        byte[] pdf = MlcPdf.render(profile(), form(), true);
        assertPdfHeader(pdf);
        AtomicInteger checks = new AtomicInteger();
        Uri uri = MlcDownloads.save(context, fileName("draft"), pdf, () -> checks.incrementAndGet());
        createdDownloads.add(uri);
        assertTrue("Authorization guard must run before publishing", checks.get() >= 3);
        assertPublishedDownload(uri);
        assertArrayEquals(pdf, read(uri));
        try (ParcelFileDescriptor file = context.getContentResolver().openFileDescriptor(uri, "r");
             PdfRenderer renderer = new PdfRenderer(file)) {
            assertSingleA4Page(renderer);
            retainSyntheticPreview("unsigned-one-page", pdf, renderer);
            assertTrue("The reopened PDF must contain visible form content", countInk(renderer, false) > 500);
        } finally { Arrays.fill(pdf, (byte)0); }
    }

    @Test public void signedFiveInjuryPdfKeepsAllTextStampAndSignatureOnOneA4Page() throws Exception {
        JSONObject profile = profile();
        profile.getJSONObject("doctor").put("signaturePng", syntheticSignature());
        String approvedProfile = profile.toString();
        JSONObject form = form().put("useStamp", true);
        JSONArray injuries = new JSONArray();
        for (int i = 1; i <= 5; i++) injuries.put(new JSONObject()
            .put("description", "DESC_" + i + ": Synthetic observation measuring 2 x 1 cm, entered for layout testing only. END_" + i)
            .put("nature", "NATURE_" + i).put("weapon", "WEAPON_" + i).put("duration", "DURATION_" + i));
        form.put("injuries", injuries);
        MlcPdf.checkSinglePage(profile, form);
        byte[] pdf = MlcPdf.render(profile, form, false);
        assertPdfHeader(pdf);
        Uri uri = MlcDownloads.save(context, fileName("signed"), pdf, () -> {});
        createdDownloads.add(uri);
        assertPublishedDownload(uri);
        assertArrayEquals(pdf, read(uri));
        try (PDDocument document = PDDocument.load(pdf)) {
            assertEquals("The serialized PDF must have one page", 1, document.getNumberOfPages());
            String text = new PDFTextStripper().getText(document).replaceAll("\\s+", " ");
            String[] expected = {"SYNTHETIC-ONLY-001", "03-12-2026", "Test Police Station", "SYNTHETIC TEST PATIENT",
                "35 years", "Male", "Test caste", "AddressMarker", "IdentificationOne", "IdentificationTwo",
                "Police", "POLICE-REF-002", "02-12-2026", "10:15", "11:30", "HistoryMarker",
                "InvestigationsMarker", "OpinionEndMarker", "SYNTHETIC TEST STAMP", "NOT FOR CLINICAL USE"};
            for (String marker : expected) assertTrue("Missing field in PDF: " + marker, text.contains(marker));
            assertFalse("Registration stays in the doctor profile, never in the printed stamp", text.contains("TEST-PMDC-001"));
            assertFalse("Legacy registration labels must also be absent", text.contains("PMDC"));
            for (int i = 1; i <= 5; i++) for (String prefix : new String[]{"DESC_", "END_", "NATURE_", "WEAPON_", "DURATION_"})
                assertTrue("Missing injury entry " + prefix + i, text.contains(prefix + i));
        }
        try (ParcelFileDescriptor file = context.getContentResolver().openFileDescriptor(uri, "r");
             PdfRenderer renderer = new PdfRenderer(file)) {
            assertSingleA4Page(renderer);
            assertSigningAreaOnSamePage(renderer, true, true);
            retainSyntheticPreview("signed-one-page", pdf, renderer);
        } finally { Arrays.fill(pdf, (byte)0); }
        assertEquals("Rendering must not rewrite the approved doctor profile", approvedProfile, profile.toString());
    }

    @Test public void stampOffKeepsApprovedSignatureAndOfficerLabelOnTheSameA4Page() throws Exception {
        JSONObject profile = profile();
        profile.getJSONObject("doctor").put("signaturePng", syntheticSignature());
        String approvedProfile = profile.toString();
        JSONObject form = form().put("useStamp", false);
        MlcPdf.checkSinglePage(profile, form);
        byte[] pdf = MlcPdf.render(profile, form, false);
        assertPdfHeader(pdf);
        Uri uri = MlcDownloads.save(context, fileName("signed-no-stamp"), pdf, () -> {});
        createdDownloads.add(uri);
        assertPublishedDownload(uri);
        assertArrayEquals(pdf, read(uri));
        try (PDDocument document = PDDocument.load(pdf)) {
            assertEquals(1, document.getNumberOfPages());
            String text = new PDFTextStripper().getText(document);
            assertTrue("The signature's issuing role remains visible", text.contains("Authorized medical officer"));
            assertTrue(text.contains("SYNTHETIC TEST PATIENT"));
            assertFalse(text.contains("SYNTHETIC TEST STAMP"));
            assertFalse("Stamp off must not substitute the fallback stamp", text.contains("SYNTHETIC TEST DOCTOR"));
            assertFalse(text.contains("TEST-PMDC-001"));
            assertFalse(text.contains("PMDC"));
            assertFalse(text.contains("SIGNATURE NOT APPLIED"));
        }
        try (ParcelFileDescriptor file = context.getContentResolver().openFileDescriptor(uri, "r");
             PdfRenderer renderer = new PdfRenderer(file)) {
            assertSingleA4Page(renderer);
            assertSigningAreaOnSamePage(renderer, false, true);
            retainSyntheticPreview("signed-no-stamp", pdf, renderer);
        } finally { Arrays.fill(pdf, (byte)0); }
        assertEquals("The display choice cannot remove registration or signature from the approved profile",
                approvedProfile, profile.toString());
    }

    @Test public void unsignedDraftRespectsStampOffAndNeverAppliesTheApprovedSignature() throws Exception {
        JSONObject profile = profile();
        profile.getJSONObject("doctor").put("signaturePng", syntheticSignature());
        JSONObject form = form().put("useStamp", false);
        MlcPdf.checkSinglePage(profile, form);
        byte[] pdf = MlcPdf.render(profile, form, true);
        Uri uri = MlcDownloads.save(context, fileName("draft-no-stamp"), pdf, () -> {});
        createdDownloads.add(uri);
        try (PDDocument document = PDDocument.load(pdf)) {
            assertEquals(1, document.getNumberOfPages());
            String text = new PDFTextStripper().getText(document);
            assertTrue(text.contains("SIGNATURE NOT APPLIED"));
            assertTrue(text.contains("Unsigned draft - not issued"));
            assertFalse(text.contains("SYNTHETIC TEST STAMP"));
            assertFalse(text.contains("TEST-PMDC-001"));
            assertFalse(text.contains("PMDC"));
        }
        try (ParcelFileDescriptor file = context.getContentResolver().openFileDescriptor(uri, "r");
             PdfRenderer renderer = new PdfRenderer(file)) {
            assertSingleA4Page(renderer);
            assertSigningAreaOnSamePage(renderer, false, false);
            assertTrue(countInk(renderer, false) > 500);
            retainSyntheticPreview("unsigned-no-stamp", pdf, renderer);
        } finally { Arrays.fill(pdf, (byte)0); }
    }

    @Test public void excessiveTextIsRejectedBeforeAnySinglePagePdfIsEmitted() throws Exception {
        JSONObject form = form().put("history", "Synthetic long history that must remain complete if exported. ".repeat(1500));
        try {
            MlcPdf.checkSinglePage(profile(), form);
            fail("Preflight must reject an unreadable one-page layout");
        } catch (IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("single-page A4")); }
        try {
            MlcPdf.render(profile(), form, true);
            fail("The renderer must not truncate text or create a second page");
        } catch (IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("single-page A4")); }
    }

    @Test public void authorizationLossBeforePublicationRemovesTheUnfinishedDownload() throws Exception {
        byte[] pdf = MlcPdf.render(profile(), form(), true);
        String name = fileName("cancelled");
        AtomicInteger checks = new AtomicInteger();
        try {
            MlcDownloads.save(context, name, pdf, () -> {
                if (checks.incrementAndGet() >= 3) throw new SecurityException("Synthetic authorization expired");
            });
            fail("Expired authorization must not publish a PDF");
        } catch (SecurityException expected) {
            assertEquals("Synthetic authorization expired", expected.getMessage());
        } finally { Arrays.fill(pdf, (byte)0); }
        Bundle query = new Bundle();
        query.putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE);
        query.putString(ContentResolver.QUERY_ARG_SQL_SELECTION, MediaStore.Downloads.DISPLAY_NAME + " = ?");
        query.putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, new String[]{name});
        try (Cursor cursor = context.getContentResolver().query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Downloads._ID}, query, null)) {
            assertNotNull(cursor);
            assertEquals("An unsuccessful export must not leave an empty or pending download", 0, cursor.getCount());
        }
    }

    private static void assertSingleA4Page(PdfRenderer renderer) {
        assertEquals("Every new certificate must be exactly one page", 1, renderer.getPageCount());
        try (PdfRenderer.Page page = renderer.openPage(0)) {
            assertEquals(595, page.getWidth());
            assertEquals(842, page.getHeight());
        }
    }

    private static void assertSigningAreaOnSamePage(PdfRenderer renderer, boolean stampExpected, boolean signatureExpected) {
        try (PdfRenderer.Page page = renderer.openPage(0)) {
            Bitmap bitmap = Bitmap.createBitmap(page.getWidth(), page.getHeight(), Bitmap.Config.ARGB_8888);
            try {
                bitmap.eraseColor(Color.WHITE);
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                int magenta = 0, blue = 0;
                for (int y = 0; y < bitmap.getHeight(); y++) for (int x = 0; x < bitmap.getWidth(); x++) {
                    int pixel = bitmap.getPixel(x, y);
                    boolean signature = Color.red(pixel) > 180 && Color.blue(pixel) > 180 && Color.green(pixel) < 80;
                    boolean stamp = Color.red(pixel) < 80 && Color.green(pixel) < 120 && Color.blue(pixel) > 90;
                    if (signature || stamp) {
                        assertTrue("Stamp and signature must be in the lower-right signing area", x > 295 && y > 550 && y < 783);
                        if (signature) magenta++;
                        if (stamp) blue++;
                    }
                }
                if (signatureExpected) assertTrue("Approved signature must be visible on this page", magenta > 20);
                else assertEquals("Unsigned drafts must not apply the signature", 0, magenta);
                if (stampExpected) assertTrue("Approved blue stamp must be visible on this page", blue > 20);
                else assertEquals("Stamp off must leave no stamp-colored text", 0, blue);
            } finally { bitmap.recycle(); }
        }
    }

    private void retainSyntheticPreview(String stem, byte[] pdf, PdfRenderer renderer) throws Exception {
        File root = new File(context.getExternalFilesDir(null), "mlc-test-artifacts");
        assertTrue(root.isDirectory() || root.mkdirs());
        try (FileOutputStream output = new FileOutputStream(new File(root, stem + ".pdf"))) { output.write(pdf); }
        try (PdfRenderer.Page page = renderer.openPage(0)) {
            Bitmap bitmap = Bitmap.createBitmap(page.getWidth() * 2, page.getHeight() * 2, Bitmap.Config.ARGB_8888);
            try {
                bitmap.eraseColor(Color.WHITE);
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                try (FileOutputStream output = new FileOutputStream(new File(root, stem + ".png"))) {
                    assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
                }
            } finally { bitmap.recycle(); }
        }
    }

    private void assertPublishedDownload(Uri uri) {
        try (Cursor cursor = context.getContentResolver().query(uri,
                new String[]{MediaStore.Downloads.MIME_TYPE, MediaStore.Downloads.RELATIVE_PATH,
                    MediaStore.Downloads.IS_PENDING}, null, null, null)) {
            assertNotNull(cursor);
            assertTrue(cursor.moveToFirst());
            assertEquals("application/pdf", cursor.getString(0));
            assertEquals("Download/Slashview/", cursor.getString(1));
            assertEquals(0, cursor.getInt(2));
        }
    }

    private byte[] read(Uri uri) throws Exception {
        try (InputStream input = context.getContentResolver().openInputStream(uri);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            assertNotNull(input);
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            return output.toByteArray();
        }
    }

    private static long countInk(PdfRenderer renderer, boolean signatureOnly) {
        long count = 0;
        for (int i = 0; i < renderer.getPageCount(); i++) {
            try (PdfRenderer.Page page = renderer.openPage(i)) {
                Bitmap bitmap = Bitmap.createBitmap(page.getWidth(), page.getHeight(), Bitmap.Config.ARGB_8888);
                try {
                    bitmap.eraseColor(Color.WHITE);
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    int[] pixels = new int[bitmap.getWidth() * bitmap.getHeight()];
                    bitmap.getPixels(pixels, 0, bitmap.getWidth(), 0, 0, bitmap.getWidth(), bitmap.getHeight());
                    for (int pixel : pixels) {
                        if (signatureOnly ? Color.red(pixel) > 180 && Color.blue(pixel) > 180 && Color.green(pixel) < 80
                            : Color.red(pixel) < 200 && Color.green(pixel) < 200 && Color.blue(pixel) < 200) count++;
                    }
                } finally { bitmap.recycle(); }
            }
        }
        return count;
    }

    private static void assertPdfHeader(byte[] pdf) {
        assertTrue("Native renderer must produce a nonempty PDF", pdf.length > 1024);
        assertEquals("%PDF-", new String(pdf, 0, 5, StandardCharsets.US_ASCII));
    }

    private static String fileName(String type) {
        return "MLC_SYNTHETIC_TEST_" + type + "_" + UUID.randomUUID() + ".pdf";
    }

    private static JSONObject profile() throws Exception {
        JSONObject hospital = new JSONObject().put("id", "synthetic-hospital")
            .put("name", "SYNTHETIC TEST HOSPITAL").put("district", "TEST ONLY")
            .put("heading", "TEST DOCUMENT — NOT A MEDICAL CERTIFICATE")
            .put("phone", "").put("referencePrefix", "TEST/")
            .put("templateId", "sindh-provisional-v1").put("templateVersion", 1);
        JSONObject doctor = new JSONObject().put("name", "SYNTHETIC TEST DOCTOR")
            .put("designation", "TEST ONLY").put("pmdc", "TEST-PMDC-001")
            .put("stampText", "SYNTHETIC TEST STAMP\nPMDC: TEST-PMDC-001\nNOT FOR CLINICAL USE").put("signaturePng", "");
        return new JSONObject().put("accountId", "11111111111111111111111111111111")
            .put("revision", 1).put("hospital", hospital).put("doctor", doctor);
    }

    private static JSONObject form() throws Exception {
        return MlcForm.empty().put("certificateNumber", "SYNTHETIC-ONLY-001")
            .put("certificateDate", "2026-12-03").put("policeStation", "Test Police Station")
            .put("patientName", "SYNTHETIC TEST PATIENT").put("age", "35 years").put("sex", "Male")
            .put("caste", "Test caste").put("address", "AddressMarker: Test address only")
            .put("identification1", "IdentificationOne").put("identification2", "IdentificationTwo")
            .put("broughtBy", "Police").put("policeReference", "POLICE-REF-002").put("policeReferenceDate", "2026-12-02")
            .put("incidentDate", "2026-12-02").put("incidentTime", "10:15")
            .put("arrivalDate", "2026-12-03").put("arrivalTime", "11:30")
            .put("history", "HistoryMarker: Synthetic verification only. اردو متن کی جانچ")
            .put("investigations", "InvestigationsMarker: Synthetic test results")
            .put("opinion", "OpinionEndMarker: This document contains synthetic test data only.");
    }

    private static String syntheticSignature() {
        Bitmap bitmap = Bitmap.createBitmap(400, 100, Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(bitmap);
            canvas.drawColor(Color.WHITE);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(Color.MAGENTA); paint.setStrokeWidth(12);
            canvas.drawLine(20, 70, 110, 20, paint);
            canvas.drawLine(110, 20, 190, 70, paint);
            canvas.drawLine(190, 70, 370, 30, paint);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes));
            return "data:image/png;base64," + Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP);
        } finally { bitmap.recycle(); }
    }
}
