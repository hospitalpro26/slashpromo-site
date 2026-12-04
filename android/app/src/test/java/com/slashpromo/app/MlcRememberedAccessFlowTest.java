package com.slashpromo.app;

import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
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
import org.robolectric.annotation.RealObject;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;
import static org.junit.Assert.*;

/**
 * Actual Activity, owner authorization and encrypted vault/tickets. Network, the hardware
 * device key, native PDF rendering and final download I/O are deterministic boundaries.
 * Native document layout and ContentResolver publication are covered by their existing tests.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class,
    instrumentedPackages = {"com.slashpromo.app"}, shadows = {
        MlcRememberedAccessFlowTest.AccountTransport.class,
        MlcRememberedAccessFlowTest.DeviceKey.class,
        MlcRememberedAccessFlowTest.PausableCreation.class,
        MlcRememberedAccessFlowTest.PdfBoundary.class,
        MlcRememberedAccessFlowTest.DownloadBoundary.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class MlcRememberedAccessFlowTest {
    private static final String ACCOUNT = "11111111111111111111111111111111";
    private static final String SESSION = "b".repeat(64);
    private static final String INSTALLATION = "a".repeat(64);
    private static final String PASSWORD = "Synthetic-test-password-123";
    private static final String REMEMBER = "Remember MLC on this device";
    private Context context;
    private ActivityController<MlcActivity> controller;
    private MlcActivity activity;

    @Before public void prepareSyntheticAccount() throws Exception {
        context = RuntimeEnvironment.getApplication();
        if (context.getNoBackupFilesDir().exists()) try (var files = Files.walk(context.getNoBackupFilesDir().toPath())) {
            files.sorted(Comparator.reverseOrder()).forEach(path -> {
                try { Files.delete(path); }
                catch (Exception error) { throw new RuntimeException(error); }
            });
        }
        AccountTransport.session = SESSION;
        AccountTransport.grant = grant();
        new MlcAuthorization(context, new AccountClient(context)).accept(AccountTransport.grant, SESSION);
        PausableCreation.entered = new CountDownLatch(1);
        PausableCreation.release = new CountDownLatch(0);
        PdfBoundary.pdf = validPdf();
        PdfBoundary.calls = 0;
        DownloadBoundary.saved = 0;
        DownloadBoundary.bytes = null;
    }

    @After public void closeActivity() throws Exception {
        PausableCreation.release.countDown();
        destroyActivity();
    }

    @Test public void firstEntryRemembersAccessAcrossInactivityAndANewActivity() throws Exception {
        launch();
        await(() -> button("Create private MLC vault") != null);
        assertTrue("Remembered access should be the visible default", rememberChoice().isChecked());
        submitPassword(true);
        await(() -> button("New MLC certificate") != null);
        MlcVault first = unlockedVault();

        // The previous five-minute lock must not reintroduce the password prompt in this mode.
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(6, TimeUnit.MINUTES);
        workerBarrier();
        await(() -> button("New MLC certificate") != null);
        assertNull(button("Unlock MLC Centre"));

        destroyActivity();
        assertFalse("Backgrounding still clears the old in-memory vault key", first.isUnlocked());
        launch();
        await(() -> button("New MLC certificate") != null);
        assertNotSame("Access must be restored from encrypted state, not a surviving Activity", first, unlockedVault());
        assertNull(button("Unlock MLC Centre"));
        assertTrue("No password field should be displayed after remembered reopening", edits(views()).isEmpty());
    }

    @Test public void backgroundResumeRestoresTheEncryptedDraftWithoutAnotherPassword() throws Exception {
        createRememberedVault();
        button("New MLC certificate").performClick();
        await(() -> stampSwitch() != null);
        String id = ReflectionHelpers.getField(activity, "editingId");
        Map<String, EditText> fields = ReflectionHelpers.getField(activity, "fields");
        fields.get("patientName").setText("SYNTHETIC REMEMBERED DRAFT");
        fields.get("history").setText("Synthetic unsaved changes before leaving the screen.");
        stampSwitch().setChecked(false);
        MlcVault first = unlockedVault();

        // Leave immediately, before the usual autosave debounce.
        controller.pause().stop();
        workerBarrier();
        assertFalse(first.isUnlocked());
        controller.start().resume();
        await(() -> stampSwitch() != null);

        assertNull(button("Unlock MLC Centre"));
        assertEquals(id, ReflectionHelpers.<String>getField(activity, "editingId"));
        JSONObject saved = unlockedVault().read(id).getJSONObject("form");
        assertEquals("SYNTHETIC REMEMBERED DRAFT", saved.getString("patientName"));
        assertEquals("Synthetic unsaved changes before leaving the screen.", saved.getString("history"));
        assertFalse("The remembered-access lifecycle must preserve certificate stamp choice", saved.getBoolean("useStamp"));
        assertFalse(stampSwitch().isChecked());
    }

    @Test public void backgroundDuringFirstSetupStillRemembersAccessOnReturn() throws Exception {
        launch();
        await(() -> button("Create private MLC vault") != null);
        PausableCreation.release = new CountDownLatch(1);
        submitPassword(true);
        assertTrue("Vault setup did not reach the controlled worker boundary",
            PausableCreation.entered.await(10, TimeUnit.SECONDS));
        assertFalse("The Activity leaves before vault setup finishes", new MlcVault(context, ACCOUNT).exists());
        controller.pause().stop();

        PausableCreation.release.countDown();
        workerBarrier();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue("Successful setup must remain persisted while backgrounded", new MlcVault(context, ACCOUNT).exists());
        assertNull("Sensitive MLC content must not reopen in the background", button("New MLC certificate"));
        controller.start().resume();
        await(() -> button("New MLC certificate") != null);
        assertNull(button("Unlock MLC Centre"));
        assertTrue("Returning after setup must not request the password again", edits(views()).isEmpty());
    }

    @Test public void explicitLockForgetsAccessAndCannotAutoOpenAfterRecreation() throws Exception {
        createRememberedVault();
        button("Lock MLC Centre").performClick();
        await(() -> button("Unlock MLC Centre") != null);
        workerBarrier();
        assertNull(button("New MLC certificate"));
        assertEquals(1, edits(views()).size());

        destroyActivity();
        launch();
        await(() -> button("Unlock MLC Centre") != null);
        workerBarrier();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull("Manual lock must not be undone by a later authorization refresh", button("New MLC certificate"));
        assertEquals("The previously entered password must never be restored into a view", "", edits(views()).get(0).getText().toString());
        submitPassword(true);
        await(() -> button("New MLC certificate") != null);
    }

    @Test public void optingOutKeepsPasswordRequiredWhenReturning() throws Exception {
        launch();
        await(() -> button("Create private MLC vault") != null);
        submitPassword(false);
        await(() -> button("New MLC certificate") != null);

        controller.pause().stop();
        workerBarrier();
        controller.start().resume();
        await(() -> button("Unlock MLC Centre") != null);
        assertNull(button("New MLC certificate"));
        submitPassword(false);
        await(() -> button("New MLC certificate") != null);

        destroyActivity();
        launch();
        await(() -> button("Unlock MLC Centre") != null);
        assertNull("Opting out must not silently persist a remembered ticket", button("New MLC certificate"));
    }

    @Test public void aNewSignInCannotReuseThePreviousSessionsRememberedAccess() throws Exception {
        createRememberedVault();
        destroyActivity();
        AccountTransport.session = "c".repeat(64);
        launch();
        await(() -> button("Unlock MLC Centre") != null);
        workerBarrier();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull("A successful owner refresh for a new session must not reuse the old remembered ticket",
            button("New MLC certificate"));
        assertNull(unlockedVault());
        assertEquals("", edits(views()).get(0).getText().toString());
    }

    @Test public void rememberedSigningOmitsPasswordButStillRequiresExplicitReviewAndIssue() throws Exception {
        createRememberedVault();
        JSONObject record = unlockedVault().saveDraft(AccountTransport.grant, form("SYNTHETIC-REMEMBERED-001"), null);
        String id = record.getString("id");
        button("Saved drafts & issued certificates").performClick();
        await(() -> recordButton("SYNTHETIC-REMEMBERED-001") != null);
        recordButton("SYNTHETIC-REMEMBERED-001").performClick();
        await(() -> button("Review & download PDF") != null);
        button("Review & download PDF").performClick();
        await(() -> button("Issue & download signed PDF") != null && button("Issue & download signed PDF").isEnabled());
        button("Issue & download signed PDF").performClick();
        // Dialog.show posts OnShow; let the Activity install its explicit Issue handler
        // before simulating a separate user button press on the paused main looper.
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        AlertDialog dialog = ReflectionHelpers.getField(activity, "signingDialog");
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        List<View> dialogViews = new ArrayList<>();
        collect(dialog.getWindow().getDecorView(), dialogViews);
        assertTrue("Remembered signing must not ask for the same password again", edits(dialogViews).isEmpty());
        CheckBox review = null;
        for (View view : dialogViews) if (view instanceof CheckBox) review = (CheckBox) view;
        assertNotNull("Doctor review confirmation remains required", review);
        assertFalse(review.isChecked());

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        workerBarrier();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue("Issue without the review checkbox must leave confirmation open", dialog.isShowing());
        assertEquals(0, PdfBoundary.calls);
        assertEquals(0, DownloadBoundary.saved);
        assertEquals("draft", unlockedVault().read(id).getString("status"));

        review.setChecked(true);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        await(() -> DownloadBoundary.saved == 1 && button("Open downloaded PDF") != null);
        assertEquals(1, PdfBoundary.calls);
        assertEquals("issued", unlockedVault().read(id).getString("status"));
        assertArrayEquals(PdfBoundary.pdf, unlockedVault().pdf(id));
        assertArrayEquals(PdfBoundary.pdf, DownloadBoundary.bytes);
    }

    @Test @Config(sdk = 28)
    public void legacyPickerReturnBeforeResumeUsesRememberedAccessAfterRecreation() throws Exception {
        createRememberedVault();
        JSONObject form = form("SYNTHETIC-REMEMBERED-PICKER");
        JSONObject draft = unlockedVault().saveDraft(AccountTransport.grant, form, null);
        assertTrue(unlockedVault().confirmPassword(PASSWORD.toCharArray()));
        String id = unlockedVault().issue(AccountTransport.grant, form, draft.getString("id"), PdfBoundary.pdf.clone()).getString("id");
        button("Saved drafts & issued certificates").performClick();
        await(() -> recordButton("SYNTHETIC-REMEMBERED-PICKER") != null);
        recordButton("SYNTHETIC-REMEMBERED-PICKER").performClick();
        await(() -> button("Download original PDF again") != null);
        button("Download original PDF again").performClick();
        var request = Shadows.shadowOf(activity).getNextStartedActivityForResult();
        assertNotNull(request);
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, request.intent.getAction());

        Uri destination = Uri.parse("content://synthetic-document-provider/remembered-issued.pdf");
        ByteArrayOutputStream saved = new ByteArrayOutputStream();
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(destination, saved);
        Bundle state = new Bundle();
        ExecutorService oldWorker = ReflectionHelpers.getField(activity, "worker");
        controller.pause().saveInstanceState(state).stop().destroy();
        assertTrue("Old Activity worker did not finish", oldWorker.awaitTermination(15, TimeUnit.SECONDS));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse("The remembered password must not enter Activity state", state.toString().contains(PASSWORD));
        assertFalse("Patient information must not enter Activity state", state.toString().contains("SYNTHETIC PERSON"));

        controller = Robolectric.buildActivity(MlcActivity.class);
        activity = controller.create(state).start().get();
        Shadows.shadowOf(activity).callOnActivityResult(request.requestCode, android.app.Activity.RESULT_OK,
            new Intent().setData(destination));
        controller.resume();
        await(() -> saved.size() == PdfBoundary.pdf.length && button("Open downloaded PDF") != null);
        assertNull(button("Unlock MLC Centre"));
        assertArrayEquals(PdfBoundary.pdf, saved.toByteArray());
        assertArrayEquals(PdfBoundary.pdf, unlockedVault().pdf(id));
        assertEquals("The original PDF must be exported without rendering or issuing it again", 0, PdfBoundary.calls);
    }

    private void createRememberedVault() throws Exception {
        launch();
        await(() -> button("Create private MLC vault") != null);
        submitPassword(true);
        await(() -> button("New MLC certificate") != null);
    }

    private void submitPassword(boolean remember) {
        CompoundButton choice = rememberChoice();
        assertNotNull("The password screen must offer remembered access", choice);
        choice.setChecked(remember);
        List<EditText> inputs = edits(views());
        assertTrue(inputs.size() == 1 || inputs.size() == 2);
        for (EditText input : inputs) input.setText(PASSWORD);
        Button submit = button(inputs.size() == 2 ? "Create private MLC vault" : "Unlock MLC Centre");
        assertNotNull(submit);
        submit.performClick();
    }

    private void launch() {
        controller = Robolectric.buildActivity(MlcActivity.class);
        activity = controller.create().start().resume().get();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private void destroyActivity() throws Exception {
        if (controller == null) return;
        ExecutorService worker = ReflectionHelpers.getField(activity, "worker");
        controller.pause().stop().destroy();
        worker.shutdown();
        assertTrue("Activity worker did not finish", worker.awaitTermination(15, TimeUnit.SECONDS));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        controller = null;
        activity = null;
    }

    private MlcVault unlockedVault() { return ReflectionHelpers.getField(activity, "vault"); }

    private CompoundButton rememberChoice() {
        for (View view : views()) if (view instanceof CompoundButton
                && REMEMBER.contentEquals(((CompoundButton) view).getText())) return (CompoundButton) view;
        return null;
    }

    private Switch stampSwitch() {
        for (View view : views()) if (view instanceof Switch
                && "Use stamp on certificate".contentEquals(((Switch) view).getText())) return (Switch) view;
        return null;
    }

    private Button button(String text) {
        for (View view : views()) if (view instanceof Button
                && text.contentEquals(((Button) view).getText())) return (Button) view;
        return null;
    }

    private Button recordButton(String prefix) {
        for (View view : views()) if (view instanceof Button
                && ((Button) view).getText().toString().startsWith(prefix)) return (Button) view;
        return null;
    }

    private List<View> views() {
        List<View> result = new ArrayList<>();
        if (activity != null) collect(activity.findViewById(android.R.id.content), result);
        return result;
    }

    private static List<EditText> edits(List<View> views) {
        List<EditText> result = new ArrayList<>();
        for (View view : views) if (view instanceof EditText) result.add((EditText) view);
        return result;
    }

    private static void collect(View view, List<View> result) {
        if (view == null) return;
        result.add(view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), result);
        }
    }

    private void workerBarrier() throws Exception {
        ExecutorService worker = ReflectionHelpers.getField(activity, "worker");
        worker.submit(() -> {}).get(15, TimeUnit.SECONDS);
    }

    private void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(5);
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        StringBuilder visible = new StringBuilder();
        for (View view : views()) if (view instanceof TextView && !(view instanceof EditText))
            visible.append(((TextView) view).getText()).append(" | ");
        assertTrue("Timed out; visible text: " + visible, condition.getAsBoolean());
    }

    private static JSONObject grant() throws Exception {
        JSONObject hospital = new JSONObject().put("id", "synthetic-hospital").put("name", "Synthetic Hospital")
            .put("district", "Test only").put("templateId", "sindh-provisional-v1").put("templateVersion", 1);
        String signature = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAYAAABytg0kAAAAC0lEQVR4nGNgQAcAABIAAXfx+gAAAAAASUVORK5CYII=";
        JSONObject doctor = new JSONObject().put("name", "Synthetic Test Doctor").put("designation", "Test officer")
            .put("pmdc", "SYNTHETIC-PMDC-001").put("stampText", "TEST ONLY").put("signaturePng", signature);
        JSONObject profile = new JSONObject().put("accountId", ACCOUNT).put("revision", 1)
            .put("hospital", hospital).put("doctor", doctor);
        long now = System.currentTimeMillis();
        return new JSONObject().put("enabled", true).put("installationId", INSTALLATION)
            .put("serverTime", now).put("expiresAt", now + 3_600_000).put("profile", profile);
    }

    private static JSONObject form(String number) throws Exception {
        return MlcForm.empty().put("certificateNumber", number).put("patientName", "SYNTHETIC PERSON")
            .put("policeStation", "Test station").put("age", "30 years").put("sex", "Test sex")
            .put("address", "Synthetic address").put("identification1", "Test mark 1").put("identification2", "Test mark 2")
            .put("broughtBy", "Self").put("arrivalDate", MlcForm.today()).put("arrivalTime", "10:00")
            .put("history", "Synthetic only")
            .put("injuries", new JSONArray().put(new JSONObject().put("description", "Synthetic description")
                .put("nature", "Test").put("weapon", "Test").put("duration", "Test")));
    }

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
        static volatile String session;
        @Implementation protected String session() { return session; }
        @Implementation protected String deviceId() { return INSTALLATION; }
        @Implementation protected AccountClient.Result request(String path, JSONObject payload, String token) throws Exception {
            assertEquals("No real network requests are allowed", "/v1/mlc/profile", path);
            assertNull(payload);
            assertEquals(session, token);
            return new AccountClient.Result(200, new JSONObject(grant.toString()));
        }
    }

    @Implements(value = MlcAuthorization.class, isInAndroidSdk = false)
    public static class DeviceKey {
        private static final SecretKey KEY = new SecretKeySpec(new byte[32], "AES");
        @Implementation protected static SecretKey deviceKey() { return KEY; }
    }

    /** Calls the actual vault setup after a latch-controlled lifecycle interleaving. */
    @Implements(value = MlcVault.class, isInAndroidSdk = false)
    public static class PausableCreation {
        @RealObject private MlcVault real;
        static volatile CountDownLatch entered, release;
        @Implementation protected void create(char[] password) throws Exception {
            entered.countDown();
            assertTrue("Test setup was never released", release.await(15, TimeUnit.SECONDS));
            Shadow.directlyOn(real, MlcVault.class, "create", ClassParameter.from(char[].class, password));
        }
    }

    @Implements(value = MlcPdf.class, isInAndroidSdk = false)
    public static class PdfBoundary {
        static byte[] pdf;
        static volatile int calls;
        @Implementation protected static void checkSinglePage(JSONObject profile, JSONObject form) { }
        @Implementation protected static byte[] render(JSONObject profile, JSONObject form, boolean draft) {
            assertFalse("This fixture exercises signed issuance", draft);
            calls++;
            return pdf.clone();
        }
    }

    @Implements(value = MlcDownloads.class, isInAndroidSdk = false)
    public static class DownloadBoundary {
        static volatile int saved;
        static volatile byte[] bytes;
        @Implementation protected static Uri save(Context context, String fileName, byte[] pdf, MlcDownloads.Guard guard) throws Exception {
            guard.check();
            bytes = pdf.clone();
            saved++;
            return Uri.parse("content://media/external_primary/downloads/1");
        }
    }
}
