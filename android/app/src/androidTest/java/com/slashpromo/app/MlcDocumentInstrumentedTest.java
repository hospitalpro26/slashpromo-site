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
import java.io.ByteArrayOutputStream;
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
            assertTrue(renderer.getPageCount() > 0);
            assertTrue("The reopened PDF must contain visible form content", countInk(renderer, false) > 500);
        } finally { Arrays.fill(pdf, (byte)0); }
    }

    @Test public void signedMultipagePdfIncludesTheApprovedImageAndReopensFromDownloads() throws Exception {
        JSONObject profile = profile();
        profile.getJSONObject("doctor").put("signaturePng", syntheticSignature());
        JSONObject form = form();
        JSONArray injuries = new JSONArray();
        for (int i = 0; i < 30; i++) injuries.put(new JSONObject()
            .put("description", "SYNTHETIC INJURY " + (i + 1) + ": " +
                "Test-only long description for pagination. ".repeat(8))
            .put("nature", "TEST ONLY").put("weapon", "TEST ONLY").put("duration", "TEST ONLY"));
        form.put("injuries", injuries);
        byte[] pdf = MlcPdf.render(profile, form, false);
        assertPdfHeader(pdf);
        Uri uri = MlcDownloads.save(context, fileName("signed"), pdf, () -> {});
        createdDownloads.add(uri);
        assertPublishedDownload(uri);
        assertArrayEquals(pdf, read(uri));
        try (ParcelFileDescriptor file = context.getContentResolver().openFileDescriptor(uri, "r");
             PdfRenderer renderer = new PdfRenderer(file)) {
            assertTrue("Long injury entries must continue on additional pages", renderer.getPageCount() > 1);
            assertTrue("The approved synthetic magenta signature must survive real PDF serialization",
                countInk(renderer, true) > 20);
        } finally { Arrays.fill(pdf, (byte)0); }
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
            .put("designation", "TEST ONLY").put("pmdc", "TEST ONLY")
            .put("stampText", "SYNTHETIC TEST STAMP\nNOT FOR CLINICAL USE").put("signaturePng", "");
        return new JSONObject().put("accountId", "11111111111111111111111111111111")
            .put("revision", 1).put("hospital", hospital).put("doctor", doctor);
    }

    private static JSONObject form() throws Exception {
        return MlcForm.empty().put("certificateNumber", "SYNTHETIC-ONLY-001")
            .put("certificateDate", "2026-12-03").put("patientName", "SYNTHETIC TEST PATIENT")
            .put("age", "25").put("sex", "Test only")
            .put("history", "Synthetic verification only. اردو متن کی جانچ")
            .put("opinion", "This document contains synthetic test data only.");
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
