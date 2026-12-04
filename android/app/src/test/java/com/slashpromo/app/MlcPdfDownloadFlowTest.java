package com.slashpromo.app;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;
import static org.junit.Assert.*;

/**
 * Actual Activity, encrypted records and ContentResolver lifecycle. Issued PDFs are seeded with a
 * valid synthetic PDF and must be exported byte for byte. Native layout/rendering is replaced here:
 * actual page layout and PdfDocument serialization are checked by the real-device instrumentation gate.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class,
    instrumentedPackages = {"com.slashpromo.app"}, shadows = {
        MlcPdfDownloadFlowTest.AccountTransport.class,
        MlcPdfDownloadFlowTest.DeviceKey.class,
        MlcPdfDownloadFlowTest.DraftRendererBoundary.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class MlcPdfDownloadFlowTest {
    private static final String ACCOUNT = "11111111111111111111111111111111";
    private static final String SESSION = "b".repeat(64);
    private static final String INSTALLATION = "a".repeat(64);
    private static final String PASSWORD = "Synthetic-test-password-123";
    private Context context;
    private ActivityController<MlcActivity> controller;
    private MlcActivity activity;
    private DownloadsProvider downloads;
    private String issuedId, draftId;
    private byte[] pdf;

    @Before public void seedSyntheticEncryptedRecords() throws Exception {
        context = RuntimeEnvironment.getApplication();
        if (context.getNoBackupFilesDir().exists()) try (var files = Files.walk(context.getNoBackupFilesDir().toPath())) {
            files.sorted(Comparator.reverseOrder()).forEach(path -> {
                try { Files.delete(path); } catch (Exception error) { throw new RuntimeException(error); }
            });
        }
        pdf = validPdf();
        DraftRendererBoundary.pdf = pdf;
        DraftRendererBoundary.calls = 0;
        DraftRendererBoundary.rejectLayout = false;
        AccountTransport.grant = grant();
        MlcAuthorization authorization = new MlcAuthorization(context, new AccountClient(context));
        authorization.accept(AccountTransport.grant, SESSION);
        MlcVault seed = new MlcVault(context, ACCOUNT);
        seed.create(PASSWORD.toCharArray());
        JSONObject issuedForm = form("SYNTHETIC-ISSUED-001");
        JSONObject first = seed.saveDraft(AccountTransport.grant, issuedForm, null);
        assertTrue(seed.confirmPassword(PASSWORD.toCharArray()));
        issuedId = seed.issue(AccountTransport.grant, issuedForm, first.getString("id"), pdf.clone()).getString("id");
        draftId = seed.saveDraft(AccountTransport.grant, form("SYNTHETIC-DRAFT-002"), null).getString("id");
        seed.lock();
        downloads = new DownloadsProvider();
        ProviderInfo info = new ProviderInfo(); info.authority = "media";
        downloads.attachInfo(context, info);
        ShadowContentResolver.registerProviderInternal("media", downloads);
        launch(null);
        unlock();
    }

    @After public void closeActivity() throws Exception {
        if (downloads != null && downloads.continueWrite != null) downloads.continueWrite.countDown();
        if (controller != null) {
            ExecutorService worker = ReflectionHelpers.getField(activity, "worker");
            controller.pause().stop().destroy();
            worker.shutdown();
            assertTrue(worker.awaitTermination(10, TimeUnit.SECONDS));
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
    }

    @Test public void issuedOriginalDownloadsLocallyWithExactRetainedBytes() throws Exception {
        openIssued();
        button("Download original PDF again").performClick();
        await(() -> downloads.published == 1);
        assertNull("Modern Android should not open a second file chooser",
            Shadows.shadowOf(activity).getNextStartedActivityForResult());
        assertEquals(1, downloads.rows.size());
        DownloadsProvider.Row row = downloads.rows.values().iterator().next();
        assertEquals("application/pdf", row.initial.getAsString("mime_type"));
        assertEquals("Download/Slashview", trimSlash(row.initial.getAsString("relative_path")));
        assertEquals(Integer.valueOf(1), row.initial.getAsInteger("is_pending"));
        assertEquals(Integer.valueOf(0), row.current.getAsInteger("is_pending"));
        assertArrayEquals(pdf, row.bytes.toByteArray());
        assertArrayEquals(pdf, unlockedVault().pdf(issuedId));
    }

    @Test public void unsignedDraftAlsoDownloadsThroughTheRealProviderAndVault() throws Exception {
        button("Saved drafts & issued certificates").performClick();
        await(() -> recordButton("SYNTHETIC-DRAFT-002") != null);
        recordButton("SYNTHETIC-DRAFT-002").performClick();
        await(() -> button("Review & download PDF") != null);
        button("Review & download PDF").performClick();
        await(() -> button("Download unsigned draft PDF") != null && button("Download unsigned draft PDF").isEnabled());
        button("Download unsigned draft PDF").performClick();
        await(() -> downloads.published == 1);
        DownloadsProvider.Row row = downloads.rows.values().iterator().next();
        assertTrue(row.initial.getAsString("_display_name").contains("UNSIGNED_DRAFT"));
        assertArrayEquals(pdf, row.bytes.toByteArray());
        assertEquals("draft", unlockedVault().read(draftId).getString("status"));
    }

    @Test public void oversizedSinglePageDraftStaysEditableWithoutIssuingOrDownloading() throws Exception {
        DraftRendererBoundary.rejectLayout = true;
        String savedForm = unlockedVault().read(draftId).getJSONObject("form").toString();
        button("Saved drafts & issued certificates").performClick();
        await(() -> recordButton("SYNTHETIC-DRAFT-002") != null);
        recordButton("SYNTHETIC-DRAFT-002").performClick();
        await(() -> button("Review & download PDF") != null);
        button("Review & download PDF").performClick();
        await(() -> {
            for (View view : views()) if (view instanceof TextView
                    && ((TextView)view).getText().toString().contains("too long for the single-page A4")) return true;
            return false;
        });
        assertFalse(button("Download unsigned draft PDF").isEnabled());
        assertFalse(button("Issue & download signed PDF").isEnabled());
        assertTrue(button("Edit this draft").isEnabled());
        assertEquals(0, downloads.published);
        assertTrue(downloads.rows.isEmpty());
        assertEquals(0, DraftRendererBoundary.calls);
        assertEquals("draft", unlockedVault().read(draftId).getString("status"));
        assertEquals(savedForm, unlockedVault().read(draftId).getJSONObject("form").toString());
        button("Edit this draft").performClick();
        await(() -> {
            for (View view : views()) if (view instanceof EditText && view.isEnabled()) return true;
            return false;
        });
    }

    @Test public void failedLocalWriteDeletesPendingFileAndLeavesARetryPath() throws Exception {
        downloads.failWrites = true;
        openIssued();
        button("Download original PDF again").performClick();
        await(() -> downloads.deleted == 1 && retryIsAvailable());
        assertEquals(0, downloads.published);
        assertTrue(downloads.rows.isEmpty());
        assertFalse("An export error must not strand a progress screen", hasProgress());
        assertArrayEquals(pdf, unlockedVault().pdf(issuedId));
    }

    @Test public void pausingDuringWriteDoesNotPublishAndResumeRestoresRetry() throws Exception {
        downloads.outputWritten = new CountDownLatch(1);
        downloads.continueWrite = new CountDownLatch(1);
        openIssued();
        button("Download original PDF again").performClick();
        assertTrue("Provider did not receive the PDF", downloads.outputWritten.await(10, TimeUnit.SECONDS));
        controller.pause();
        downloads.continueWrite.countDown();
        workerBarrier();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(0, downloads.published);
        assertEquals(1, downloads.deleted);
        assertTrue(downloads.rows.isEmpty());
        controller.resume();
        await(this::retryIsAvailable);
        assertFalse(hasProgress());
        assertArrayEquals(pdf, unlockedVault().pdf(issuedId));
    }

    @Test public void completedIssuanceCallbackDuringPauseRetainsOriginalForExplicitRetry() throws Exception {
        openIssued();
        JSONObject issued = unlockedVault().read(issuedId);
        String originalRecord = issued.toString();
        controller.pause();
        // Model the real late callback after issuance has already persisted its immutable PDF.
        ReflectionHelpers.callInstanceMethod(activity, "prepareExport",
            ClassParameter.from(String.class, issuedId), ClassParameter.from(boolean.class, false),
            ClassParameter.from(JSONObject.class, issued.getJSONObject("form")));
        workerBarrier();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue("A paused Activity must not start a download", downloads.rows.isEmpty());
        assertEquals(0, downloads.published);
        assertNull(Shadows.shadowOf(activity).getNextStartedActivityForResult());
        assertEquals(0, DraftRendererBoundary.calls);
        controller.resume();
        await(() -> button("Retry PDF download") != null);
        assertTrue("Resume must wait for explicit continuation", downloads.rows.isEmpty());
        button("Retry PDF download").performClick();
        await(() -> downloads.published == 1);
        assertArrayEquals(pdf, downloads.rows.values().iterator().next().bytes.toByteArray());
        assertArrayEquals(pdf, unlockedVault().pdf(issuedId));
        assertEquals("Issuance must not run again or change the audit record", originalRecord,
            unlockedVault().read(issuedId).toString());
        assertEquals(2, unlockedVault().list().length());
        assertEquals("A retained issued PDF must never be regenerated", 0, DraftRendererBoundary.calls);
    }

    @Test @Config(sdk = 28)
    public void legacyPickerPreservesExportAcrossActivityRecreation() throws Exception {
        openIssued();
        button("Download original PDF again").performClick();
        var request = Shadows.shadowOf(activity).getNextStartedActivityForResult();
        assertNotNull(request);
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, request.intent.getAction());
        assertEquals("application/pdf", request.intent.getType());
        Uri destination = Uri.parse("content://synthetic-document-provider/issued.pdf");
        ByteArrayOutputStream saved = new ByteArrayOutputStream();
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(destination, saved);
        Bundle state = new Bundle();
        ExecutorService oldWorker = ReflectionHelpers.getField(activity, "worker");
        controller.pause().saveInstanceState(state).stop().destroy();
        assertTrue(oldWorker.awaitTermination(10, TimeUnit.SECONDS));
        assertFalse("Password must not enter the Activity state", state.toString().contains(PASSWORD));
        assertFalse("Patient details must not enter the Activity state", state.toString().contains("SYNTHETIC PERSON"));
        launch(state);
        Shadows.shadowOf(activity).callOnActivityResult(request.requestCode, android.app.Activity.RESULT_OK,
            new Intent().setData(destination));
        unlock();
        await(() -> saved.size() == pdf.length);
        assertArrayEquals(pdf, saved.toByteArray());
        assertArrayEquals(pdf, unlockedVault().pdf(issuedId));
    }

    @Test @Config(sdk = 28)
    public void legacyWriteFailureAfterReunlockDoesNotLeaveAnOpeningSpinner() throws Exception {
        openIssued();
        button("Download original PDF again").performClick();
        var request = Shadows.shadowOf(activity).getNextStartedActivityForResult();
        assertNotNull(request);
        Uri destination = Uri.parse("content://synthetic-document-provider/unwritable.pdf");
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(destination, new OutputStream() {
            @Override public void write(int value) throws IOException { throw new IOException("Synthetic provider failure"); }
        });
        controller.pause().stop();
        workerBarrier();
        controller.start();
        Shadows.shadowOf(activity).callOnActivityResult(request.requestCode, android.app.Activity.RESULT_OK,
            new Intent().setData(destination));
        controller.resume();
        unlock();
        await(this::retryIsAvailable);
        assertFalse("Failed export after password entry must restore usable controls", hasProgress());
        assertArrayEquals(pdf, unlockedVault().pdf(issuedId));
    }

    private void launch(Bundle state) {
        controller = Robolectric.buildActivity(MlcActivity.class);
        activity = controller.create(state).start().resume().get();
    }
    private void unlock() throws Exception {
        await(() -> button("Unlock MLC Centre") != null);
        for (View view : views()) if (view instanceof EditText) { ((EditText) view).setText(PASSWORD); break; }
        usePasswordOnlyAccess();
        button("Unlock MLC Centre").performClick();
        await(() -> unlockedVault() != null);
    }
    private void usePasswordOnlyAccess() {
        // Preserve the existing picker/re-unlock and download interruption coverage.
        for (View view : views()) if (view instanceof CheckBox
                && "Remember MLC on this device".contentEquals(((CheckBox) view).getText())) {
            ((CheckBox) view).setChecked(false);
            return;
        }
        fail("Expected the Remember MLC on this device option");
    }
    private MlcVault unlockedVault() {
        return ReflectionHelpers.getField(activity, "vault");
    }
    private void openIssued() throws Exception {
        await(() -> button("Saved drafts & issued certificates") != null);
        button("Saved drafts & issued certificates").performClick();
        await(() -> recordButton("SYNTHETIC-ISSUED-001") != null);
        recordButton("SYNTHETIC-ISSUED-001").performClick();
        await(() -> button("Download original PDF again") != null);
    }
    private Button recordButton(String prefix) {
        for (View view : views()) if (view instanceof Button && ((Button) view).getText().toString().startsWith(prefix)) return (Button) view;
        return null;
    }
    private Button button(String value) {
        for (View view : views()) if (view instanceof Button && value.contentEquals(((Button) view).getText())) return (Button) view;
        return null;
    }
    private boolean retryIsAvailable() {
        for (View view : views()) if (view instanceof Button && view.isEnabled()) {
            String value = ((Button) view).getText().toString().toLowerCase(java.util.Locale.ROOT);
            if (value.contains("retry") || value.contains("try again") || value.equals("saved drafts & issued certificates")) return true;
        }
        return false;
    }
    private boolean hasProgress() {
        for (View view : views()) if (view instanceof ProgressBar) return true;
        return false;
    }
    private List<View> views() {
        List<View> result = new ArrayList<>();
        collect(activity.findViewById(android.R.id.content), result);
        return result;
    }
    private static void collect(View view, List<View> out) {
        if (view == null) return;
        out.add(view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), out);
        }
    }
    private void workerBarrier() throws Exception {
        ExecutorService worker = ReflectionHelpers.getField(activity, "worker");
        worker.submit(() -> {}).get(10, TimeUnit.SECONDS);
    }
    private void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5);
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        StringBuilder screen = new StringBuilder();
        for (View view : views()) if (view instanceof TextView && !(view instanceof EditText)) screen.append(((TextView) view).getText()).append(" | ");
        assertTrue("Timed out; screen: " + screen, condition.getAsBoolean());
    }
    private static String trimSlash(String value) {
        return value != null && value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
    private static JSONObject grant() throws Exception {
        JSONObject hospital = new JSONObject().put("id", "synthetic-hospital").put("name", "Synthetic Hospital")
            .put("district", "Test only").put("templateId", "sindh-provisional-v1").put("templateVersion", 1);
        // A valid tiny PNG fixture; no real signature or patient record is used.
        String syntheticPng = "iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAYAAABytg0kAAAAC0lEQVR4nGNgQAcAABIAAXfx+gAAAAAASUVORK5CYII=";
        JSONObject doctor = new JSONObject().put("name", "Synthetic Test Doctor").put("designation", "Test officer")
            .put("pmdc", "TEST-ONLY").put("stampText", "TEST ONLY")
            .put("signaturePng", "data:image/png;base64," + syntheticPng);
        JSONObject profile = new JSONObject().put("accountId", ACCOUNT).put("revision", 1).put("hospital", hospital).put("doctor", doctor);
        long now = System.currentTimeMillis();
        return new JSONObject().put("enabled", true).put("installationId", INSTALLATION)
            .put("serverTime", now).put("expiresAt", now + 3_600_000).put("profile", profile);
    }
    private static JSONObject form(String number) throws Exception {
        JSONObject form = MlcForm.empty().put("certificateNumber", number).put("patientName", "SYNTHETIC PERSON")
            .put("policeStation", "Test station").put("age", "Test age").put("sex", "Test sex")
            .put("address", "Synthetic address").put("identification1", "Test mark 1").put("identification2", "Test mark 2")
            .put("broughtBy", "Self").put("arrivalDate", MlcForm.today()).put("arrivalTime", "10:00").put("history", "Synthetic only");
        return form.put("injuries", new JSONArray().put(new JSONObject().put("description", "Synthetic description")
            .put("nature", "Test").put("weapon", "Test").put("duration", "Test")));
    }
    /** Small standards-valid one-page fixture, with an actual xref and EOF (not merely a PDF magic header). */
    private static byte[] validPdf() throws IOException {
        String content = "BT /F1 12 Tf 40 780 Td (SYNTHETIC TEST PDF - NOT A MEDICAL DOCUMENT) Tj ET\n";
        String[] objects = {
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
            "<< /Length " + content.length() + " >>\nstream\n" + content + "endstream"
        };
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write("%PDF-1.4\n".getBytes(StandardCharsets.US_ASCII));
        int[] offsets = new int[objects.length + 1];
        for (int i = 0; i < objects.length; i++) {
            offsets[i + 1] = out.size();
            out.write(((i + 1) + " 0 obj\n" + objects[i] + "\nendobj\n").getBytes(StandardCharsets.US_ASCII));
        }
        int xref = out.size();
        out.write(("xref\n0 " + offsets.length + "\n0000000000 65535 f \n").getBytes(StandardCharsets.US_ASCII));
        for (int i = 1; i < offsets.length; i++) out.write(String.format(java.util.Locale.ROOT, "%010d 00000 n \n", offsets[i]).getBytes(StandardCharsets.US_ASCII));
        out.write(("trailer\n<< /Size " + offsets.length + " /Root 1 0 R >>\nstartxref\n" + xref + "\n%%EOF\n").getBytes(StandardCharsets.US_ASCII));
        return out.toByteArray();
    }

    @Implements(value = AccountClient.class, isInAndroidSdk = false)
    public static class AccountTransport {
        static volatile JSONObject grant;
        @Implementation protected String session() { return SESSION; }
        @Implementation protected String deviceId() { return INSTALLATION; }
        @Implementation protected AccountClient.Result request(String path, JSONObject payload, String token) throws Exception {
            assertEquals("No real network requests are allowed", "/v1/mlc/profile", path);
            return new AccountClient.Result(200, new JSONObject(grant.toString()));
        }
    }
    @Implements(value = MlcAuthorization.class, isInAndroidSdk = false)
    public static class DeviceKey {
        private static final SecretKey KEY = new SecretKeySpec(new byte[32], "AES");
        @Implementation protected static SecretKey deviceKey() { return KEY; }
    }
    @Implements(value = MlcPdf.class, isInAndroidSdk = false)
    public static class DraftRendererBoundary {
        static byte[] pdf;
        static volatile int calls;
        static volatile boolean rejectLayout;
        @Implementation protected static void checkSinglePage(JSONObject profile, JSONObject form) {
            if (rejectLayout) throw new IllegalArgumentException("This certificate is too long for the single-page A4 proforma. Shorten the entries, then review again.");
        }
        @Implementation protected static byte[] render(JSONObject profile, JSONObject form, boolean draft) {
            calls++;
            assertTrue("Issued re-export must use the retained original, never render it again", draft);
            assertEquals("synthetic-hospital", profile.optJSONObject("hospital").optString("id"));
            return pdf.clone();
        }
    }
    public static class DownloadsProvider extends ContentProvider {
        final Map<Uri, Row> rows = new LinkedHashMap<>();
        volatile int published, deleted;
        int nextId;
        volatile boolean failWrites;
        CountDownLatch outputWritten, continueWrite;
        static class Row {
            final ContentValues initial, current;
            final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            Row(ContentValues values) { initial = new ContentValues(values); current = new ContentValues(values); }
        }
        @Override public boolean onCreate() { return true; }
        @Override public Uri insert(Uri collection, ContentValues values) {
            assertEquals("content://media/external_primary/downloads", collection.toString());
            Uri item = ContentUris.withAppendedId(collection, ++nextId);
            Row row = new Row(values); rows.put(item, row);
            Shadows.shadowOf(getContext().getContentResolver()).registerOutputStreamSupplier(item, () ->
                failWrites ? new OutputStream() {
                    @Override public void write(int value) throws IOException { throw new IOException("Synthetic disk full"); }
                } : continueWrite == null ? row.bytes : new OutputStream() {
                    @Override public void write(int value) { row.bytes.write(value); }
                    @Override public void write(byte[] bytes, int offset, int count) throws IOException {
                        row.bytes.write(bytes, offset, count);
                        outputWritten.countDown();
                        try {
                            if (!continueWrite.await(10, TimeUnit.SECONDS)) throw new IOException("Test write was not released");
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt(); throw new IOException(interrupted);
                        }
                    }
                });
            return item;
        }
        @Override public int update(Uri item, ContentValues values, String where, String[] args) {
            Row row = rows.get(item); if (row == null) return 0;
            row.current.putAll(values);
            if (Integer.valueOf(0).equals(values.getAsInteger("is_pending"))) published++;
            return 1;
        }
        @Override public int delete(Uri item, String where, String[] args) {
            if (rows.remove(item) == null) return 0;
            deleted++; return 1;
        }
        @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sortOrder) { return null; }
        @Override public String getType(Uri uri) { return "application/pdf"; }
    }
}
