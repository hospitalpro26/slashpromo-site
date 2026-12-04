package com.slashpromo.app;

import android.app.Application;
import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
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
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

/**
 * Exercises the doctor's actual form, authorization cache and encrypted vault. Only network,
 * hardware key access and PDF layout are replaced; real PDF output is covered by device tests.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class,
    instrumentedPackages = {"com.slashpromo.app"}, shadows = {
        MlcStampOptionTest.AccountTransport.class,
        MlcStampOptionTest.DeviceKey.class,
        MlcStampOptionTest.PdfLayoutBoundary.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class MlcStampOptionTest {
    private static final String ACCOUNT = "11111111111111111111111111111111";
    private static final String SESSION = "b".repeat(64);
    private static final String INSTALLATION = "a".repeat(64);
    private static final String PASSWORD = "Synthetic-test-password-123";
    private static final String PMDC = "PROFILE-PMDC-123";
    private static final String PRINTABLE_STAMP = "SYNTHETIC STAMP\nFOR TESTS ONLY";
    private static final String STORED_STAMP = "SYNTHETIC STAMP\nPMDC: " + PMDC + "\nFOR TESTS ONLY";
    private Context context;
    private ActivityController<MlcActivity> controller;
    private MlcActivity activity;
    private String legacyId, disabledId, approvedProfile;

    @Before public void prepareSyntheticDrafts() throws Exception {
        context = RuntimeEnvironment.getApplication();
        if (context.getNoBackupFilesDir().exists()) try (var files = Files.walk(context.getNoBackupFilesDir().toPath())) {
            files.sorted(Comparator.reverseOrder()).forEach(path -> {
                try { Files.delete(path); }
                catch (Exception error) { throw new RuntimeException(error); }
            });
        }
        PdfLayoutBoundary.lastForm = null;
        AccountTransport.grant = grant();
        MlcAuthorization authorization = new MlcAuthorization(context, new AccountClient(context));
        authorization.accept(AccountTransport.grant, SESSION);
        approvedProfile = authorization.current().getJSONObject("profile").toString();
        MlcVault seed = new MlcVault(context, ACCOUNT);
        seed.create(PASSWORD.toCharArray());
        JSONObject legacy = form("SYNTHETIC-LEGACY-001");
        legacy.remove("useStamp");
        legacyId = seed.saveDraft(AccountTransport.grant, legacy, null).getString("id");
        disabledId = seed.saveDraft(AccountTransport.grant,
            form("SYNTHETIC-NO-STAMP-002").put("useStamp", false), null).getString("id");
        seed.lock();
        controller = Robolectric.buildActivity(MlcActivity.class);
        activity = controller.create().start().resume().get();
        unlock();
        await(() -> button("New MLC certificate") != null);
    }

    @After public void closeActivity() throws Exception {
        if (controller != null) {
            ExecutorService worker = ReflectionHelpers.getField(activity, "worker");
            controller.pause().stop().destroy();
            worker.shutdown();
            assertTrue("Activity worker did not finish", worker.awaitTermination(10, TimeUnit.SECONDS));
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
    }

    @Test public void newCertificateChoiceAutosavesAndSurvivesLockAndUnlock() throws Exception {
        button("New MLC certificate").performClick();
        await(() -> stampSwitch() != null);
        String id = ReflectionHelpers.getField(activity, "editingId");
        assertTrue("New forms keep the existing stamp-on default", stampSwitch().isChecked());
        assertTrue(unlockedVault().read(id).getJSONObject("form").getBoolean("useStamp"));

        stampSwitch().performClick();
        assertFalse(stampSwitch().isChecked());
        // Advance only the form's debounce, not the five-minute inactivity lock.
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS);
        workerBarrier();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse("Changing only the switch must trigger encrypted autosave",
            unlockedVault().read(id).getJSONObject("form").getBoolean("useStamp"));

        controller.pause().stop();
        workerBarrier();
        controller.start().resume();
        unlock();
        await(() -> stampSwitch() != null);
        assertFalse("Reopening the encrypted draft must restore stamp off", stampSwitch().isChecked());
        assertEquals(id, ReflectionHelpers.<String>getField(activity, "editingId"));

        // Save-and-lock must capture the most recent change even before autosave fires.
        stampSwitch().performClick();
        button("Save & lock").performClick();
        workerBarrier();
        unlock();
        await(() -> stampSwitch() != null);
        assertTrue(stampSwitch().isChecked());
        assertTrue(unlockedVault().read(id).getJSONObject("form").getBoolean("useStamp"));
        assertApprovedProfileUnchanged();
    }

    @Test public void legacyDraftDefaultsOnAndReviewSeparatesProfilePmdcFromPrintableStamp() throws Exception {
        assertFalse(unlockedVault().read(legacyId).getJSONObject("form").has("useStamp"));
        openDraft("SYNTHETIC-LEGACY-001");
        assertTrue("Drafts created before the switch retain their stamp", stampSwitch().isChecked());
        openReview();

        assertTrue(hasText("Stamp: On"));
        assertTrue("Review must show the same printable stamp as the PDF", hasText(PRINTABLE_STAMP));
        assertFalse("Raw legacy stamp text must not be shown as printable", hasText(STORED_STAMP));
        assertTrue(visibleText().contains("PMDC (profile only): " + PMDC));
        assertTrue(new JSONObject(PdfLayoutBoundary.lastForm).getBoolean("useStamp"));
        assertTrue(unlockedVault().read(legacyId).getJSONObject("form").getBoolean("useStamp"));
        assertApprovedProfileUnchanged();
    }

    @Test public void savedStampOffRemainsOffThroughReviewAndEditingWithoutChangingApprovedSignature() throws Exception {
        openDraft("SYNTHETIC-NO-STAMP-002");
        assertFalse(stampSwitch().isChecked());
        openReview();

        assertTrue(hasText("Stamp: Off"));
        assertFalse("A disabled stamp must not appear in the certificate review", hasText(PRINTABLE_STAMP));
        assertFalse(hasText(STORED_STAMP));
        assertFalse(new JSONObject(PdfLayoutBoundary.lastForm).getBoolean("useStamp"));
        assertFalse(unlockedVault().read(disabledId).getJSONObject("form").getBoolean("useStamp"));
        assertTrue("A configured signature remains available with stamp off",
            button("Issue & download signed PDF").isEnabled());

        button("Edit this draft").performClick();
        await(() -> stampSwitch() != null);
        assertFalse(stampSwitch().isChecked());
        assertApprovedProfileUnchanged();
    }

    private void assertApprovedProfileUnchanged() throws Exception {
        JSONObject cached = new MlcAuthorization(context, new AccountClient(context)).current().getJSONObject("profile");
        assertEquals("Stamp choice is certificate data, not an owner-profile change", approvedProfile, cached.toString());
        assertEquals(PMDC, cached.getJSONObject("doctor").getString("pmdc"));
        assertEquals(STORED_STAMP, cached.getJSONObject("doctor").getString("stampText"));
        assertFalse(cached.getJSONObject("doctor").getString("signaturePng").isEmpty());
    }

    private void openDraft(String number) throws Exception {
        button("Saved drafts & issued certificates").performClick();
        await(() -> recordButton(number) != null);
        recordButton(number).performClick();
        await(() -> stampSwitch() != null && button("Review & download PDF") != null);
    }

    private void openReview() throws Exception {
        PdfLayoutBoundary.lastForm = null;
        button("Review & download PDF").performClick();
        await(() -> PdfLayoutBoundary.lastForm != null
            && button("Download unsigned draft PDF") != null
            && button("Download unsigned draft PDF").isEnabled());
    }

    private void unlock() throws Exception {
        await(() -> button("Unlock MLC Centre") != null);
        for (View view : views()) if (view instanceof EditText) {
            ((EditText) view).setText(PASSWORD); break;
        }
        usePasswordOnlyAccess();
        button("Unlock MLC Centre").performClick();
        await(() -> unlockedVault() != null);
    }

    private void usePasswordOnlyAccess() {
        // These stamp regressions intentionally verify restoration after password-only locking.
        for (View view : views()) if (view instanceof CheckBox
                && "Remember MLC on this device".contentEquals(((CheckBox) view).getText())) {
            ((CheckBox) view).setChecked(false);
            return;
        }
        fail("Expected the Remember MLC on this device option");
    }

    private MlcVault unlockedVault() { return ReflectionHelpers.getField(activity, "vault"); }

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

    private boolean hasText(String text) {
        for (View view : views()) if (view instanceof TextView
                && !(view instanceof EditText) && text.contentEquals(((TextView) view).getText())) return true;
        return false;
    }

    private List<View> views() {
        List<View> result = new ArrayList<>();
        if (activity != null) collect(activity.findViewById(android.R.id.content), result);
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

    private String visibleText() {
        StringBuilder text = new StringBuilder();
        for (View view : views()) if (view instanceof TextView && !(view instanceof EditText))
            text.append(((TextView) view).getText()).append(" | ");
        return text.toString();
    }

    private void workerBarrier() throws Exception {
        ExecutorService worker = ReflectionHelpers.getField(activity, "worker");
        worker.submit(() -> {}).get(10, TimeUnit.SECONDS);
    }

    private void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(5);
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue("Timed out; visible text: " + visibleText(), condition.getAsBoolean());
    }

    private static JSONObject grant() throws Exception {
        JSONObject hospital = new JSONObject().put("id", "synthetic-hospital").put("name", "Synthetic Hospital")
            .put("district", "Test only").put("templateId", "sindh-provisional-v1").put("templateVersion", 1);
        String signature = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAYAAABytg0kAAAAC0lEQVR4nGNgQAcAABIAAXfx+gAAAAAASUVORK5CYII=";
        JSONObject doctor = new JSONObject().put("name", "Synthetic Test Doctor").put("designation", "Test officer")
            .put("pmdc", PMDC).put("stampText", STORED_STAMP).put("signaturePng", signature);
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

    @Implements(value = AccountClient.class, isInAndroidSdk = false)
    public static class AccountTransport {
        static volatile JSONObject grant;
        @Implementation protected String session() { return SESSION; }
        @Implementation protected String deviceId() { return INSTALLATION; }
        @Implementation protected AccountClient.Result request(String path, JSONObject payload, String token) throws Exception {
            assertEquals("No real network requests are allowed", "/v1/mlc/profile", path);
            assertNull(payload);
            assertEquals(SESSION, token);
            return new AccountClient.Result(200, new JSONObject(grant.toString()));
        }
    }

    @Implements(value = MlcAuthorization.class, isInAndroidSdk = false)
    public static class DeviceKey {
        private static final SecretKey KEY = new SecretKeySpec(new byte[32], "AES");
        @Implementation protected static SecretKey deviceKey() { return KEY; }
    }

    @Implements(value = MlcPdf.class, isInAndroidSdk = false)
    public static class PdfLayoutBoundary {
        static volatile String lastForm;
        @Implementation protected static void checkSinglePage(JSONObject profile, JSONObject form) {
            lastForm = form.toString();
        }
    }
}
