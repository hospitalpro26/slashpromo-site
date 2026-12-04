package com.slashpromo.app;

import android.app.Application;
import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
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
 * Actual Activity, vault, authorization and encrypted files. Synthetic account transport and a
 * software device key replace network/AndroidKeyStore; latches control real vault creation timing.
 * This verifies UI orchestration, not hardware-backed key storage or a physical-device install.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class,
    instrumentedPackages = {"com.slashpromo.app"}, shadows = {
        MlcPasswordFlowTest.TestAccountClient.class,
        MlcPasswordFlowTest.TestAuthorizationKey.class,
        MlcPasswordFlowTest.PausableVault.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class MlcPasswordFlowTest {
    private static final String ACCOUNT = "11111111111111111111111111111111";
    private static final String SESSION = "b".repeat(64);
    private static final String INSTALLATION = "a".repeat(64);
    private static final String PASSWORD = "Synthetic-test-password-123";
    private Context context;
    private ActivityController<MlcActivity> controller;
    private MlcActivity activity;

    @Before public void prepareSyntheticAccount() throws Exception {
        context = RuntimeEnvironment.getApplication();
        if (context.getNoBackupFilesDir().exists()) {
            try (var files = Files.walk(context.getNoBackupFilesDir().toPath())) {
                files.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try { Files.delete(path); } catch (Exception e) { throw new RuntimeException(e); }
                });
            }
        }
        TestAccountClient.started = new CountDownLatch(1);
        TestAccountClient.release = new CountDownLatch(1);
        TestAccountClient.session = SESSION;
        PausableVault.entered = new CountDownLatch(1);
        PausableVault.before = new CountDownLatch(0);
        PausableVault.created = new CountDownLatch(1);
        PausableVault.release = new CountDownLatch(0);
        TestAccountClient.grant = syntheticGrant();
        new MlcAuthorization(context, new AccountClient(context)).accept(TestAccountClient.grant, SESSION);
    }

    @After public void cleanUpActivity() throws Exception {
        TestAccountClient.release.countDown();
        PausableVault.before.countDown();
        PausableVault.release.countDown();
        if (controller != null) {
            ExecutorService worker = ReflectionHelpers.getField(activity, "worker");
            controller.pause().stop().destroy();
            worker.shutdown();
            assertTrue("Activity worker did not finish", worker.awaitTermination(10, TimeUnit.SECONDS));
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
    }

    @Test public void delayedRefreshDoesNotExposePasswordSetupUntilItFinishes() throws Exception {
        launch();
        assertTrue("Initial approval request did not start", TestAccountClient.started.await(5, TimeUnit.SECONDS));
        assertNull("A create button during refresh can enqueue stale setup", button("Create private MLC vault"));
        assertTrue("Password inputs should wait for refresh", edits().isEmpty());
        TestAccountClient.release.countDown();
        await(() -> button("Create private MLC vault") != null);
        assertEquals(2, edits().size());
    }

    @Test public void returningBeforeDelayedRefreshFinishesDoesNotStrandTheProgressScreen() throws Exception {
        launch();
        assertTrue(TestAccountClient.started.await(5, TimeUnit.SECONDS));
        controller.pause().stop().start().resume();
        TestAccountClient.release.countDown();
        await(() -> button("Create private MLC vault") != null);
        assertEquals(2, edits().size());
    }

    @Test public void validFirstPasswordOpensCentreAndNewCertificateForm() throws Exception {
        launchAfterRefresh();
        enterAndSubmit(PASSWORD, PASSWORD);
        await(() -> button("New MLC certificate") != null);
        assertTrue(new MlcVault(context, ACCOUNT).exists());
        button("New MLC certificate").performClick();
        await(() -> hasText("New provisional MLC"));
        assertNotNull(button("Save encrypted draft"));
    }

    @Test public void shortAndMismatchedPasswordsKeepEnteredTextWithFieldErrors() throws Exception {
        launchAfterRefresh();
        enterAndSubmit("short", "short");
        List<EditText> entries = edits();
        assertEquals("short", entries.get(0).getText().toString());
        assertEquals("short", entries.get(1).getText().toString());
        assertNotNull("Password length error must be beside its field", entries.get(0).getError());
        enterAndSubmit(PASSWORD, PASSWORD + "-different");
        entries = edits();
        assertEquals(PASSWORD, entries.get(0).getText().toString());
        assertEquals(PASSWORD + "-different", entries.get(1).getText().toString());
        assertNotNull("Confirmation mismatch must be beside its field", entries.get(1).getError());
        assertFalse(new MlcVault(context, ACCOUNT).exists());
    }

    @Test public void backgroundDuringCreationReturnsToExistingVaultUnlock() throws Exception {
        launchAfterRefresh();
        PausableVault.release = new CountDownLatch(1);
        enterAndSubmit(PASSWORD, PASSWORD);
        assertTrue("Actual vault creation did not finish", PausableVault.created.await(10, TimeUnit.SECONDS));
        assertTrue(new MlcVault(context, ACCOUNT).exists());
        controller.pause().stop();
        PausableVault.release.countDown();
        workerBarrier();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        controller.start().resume();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        await(() -> button("Unlock MLC Centre") != null);
        assertNull(button("Create private MLC vault"));
        assertNull(button("New MLC certificate"));
        assertEquals(1, edits().size());
        edits().get(0).setText(PASSWORD);
        usePasswordOnlyAccess();
        button("Unlock MLC Centre").performClick();
        await(() -> button("New MLC certificate") != null);
    }

    @Test public void staleSetupUnlocksExistingVaultAndPreservesItsSavedDraft() throws Exception {
        launchAfterRefresh();
        MlcVault existing = new MlcVault(context, ACCOUNT);
        existing.create(PASSWORD.toCharArray());
        JSONObject grant = new MlcAuthorization(context, new AccountClient(context)).current();
        JSONObject record = existing.saveDraft(grant,
            MlcForm.empty().put("patientName", "SYNTHETIC SENTINEL ONLY"), null);
        existing.lock();
        // Simulates first setup finishing after this now-stale screen was drawn.
        assertNotNull(button("Create private MLC vault"));
        enterAndSubmit(PASSWORD, PASSWORD);
        await(() -> button("New MLC certificate") != null);
        MlcVault opened = ReflectionHelpers.getField(activity, "vault");
        assertEquals("SYNTHETIC SENTINEL ONLY",
            opened.read(record.getString("id")).getJSONObject("form").getString("patientName"));
        assertEquals(1, opened.list().length());
    }

    @Test public void changedSignInCannotCreateVaultFromAnOldPasswordScreen() throws Exception {
        launchAfterRefresh();
        TestAccountClient.session = "c".repeat(64);
        enterAndSubmit(PASSWORD, PASSWORD);
        workerBarrier();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(new MlcVault(context, ACCOUNT).exists());
        assertNull(button("New MLC certificate"));
        assertTrue(hasText("Your sign-in changed. Reopen MLC and check your approval."));
    }

    @Test public void incorrectExistingPasswordShowsFieldErrorThenCorrectPasswordUnlocks() throws Exception {
        launchAfterRefresh();
        enterAndSubmit(PASSWORD, PASSWORD);
        await(() -> button("New MLC certificate") != null);
        button("Lock MLC Centre").performClick();
        await(() -> button("Unlock MLC Centre") != null);
        edits().get(0).setText("Synthetic-wrong-password");
        usePasswordOnlyAccess();
        button("Unlock MLC Centre").performClick();
        await(() -> edits().size() == 1 && edits().get(0).getError() != null);
        assertTrue(edits().get(0).getError().toString().contains("Incorrect MLC password"));
        assertNull(button("New MLC certificate"));
        edits().get(0).setText(PASSWORD);
        usePasswordOnlyAccess();
        button("Unlock MLC Centre").performClick();
        await(() -> button("New MLC certificate") != null);
    }

    private void launch() {
        controller = Robolectric.buildActivity(MlcActivity.class);
        activity = controller.create().start().resume().get();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private void launchAfterRefresh() throws Exception {
        TestAccountClient.release.countDown();
        launch();
        await(() -> button("Create private MLC vault") != null
            && !Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "refreshing")));
    }
    private void enterAndSubmit(String password, String confirmation) {
        List<EditText> entries = edits();
        assertEquals(2, entries.size());
        entries.get(0).setText(password);
        entries.get(1).setText(confirmation);
        usePasswordOnlyAccess();
        button("Create private MLC vault").performClick();
    }
    private void usePasswordOnlyAccess() {
        // Keep these original password/lifecycle regressions in the explicit opt-out mode.
        for (View view : views()) if (view instanceof CheckBox
                && "Remember MLC on this device".contentEquals(((CheckBox) view).getText())) {
            ((CheckBox) view).setChecked(false);
            return;
        }
        fail("Expected the Remember MLC on this device option");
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
    private List<View> views() {
        List<View> result = new ArrayList<>();
        if (activity != null) collect(activity.findViewById(android.R.id.content), result);
        return result;
    }
    private void collect(View view, List<View> out) {
        if (view == null) return;
        out.add(view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), out);
        }
    }
    private Button button(String value) {
        for (View view : views()) if (view instanceof Button && value.contentEquals(((Button) view).getText())) return (Button) view;
        return null;
    }
    private List<EditText> edits() {
        List<EditText> result = new ArrayList<>();
        for (View view : views()) if (view instanceof EditText) result.add((EditText) view);
        return result;
    }
    private boolean hasText(String text) {
        for (View view : views()) if (view instanceof TextView && text.contentEquals(((TextView) view).getText())) return true;
        return false;
    }
    private String visibleText() {
        StringBuilder text = new StringBuilder();
        for (View view : views()) if (view instanceof TextView && !(view instanceof EditText)) text.append(((TextView) view).getText()).append(" | ");
        return text.toString();
    }
    private static JSONObject syntheticGrant() throws Exception {
        long now = System.currentTimeMillis();
        JSONObject hospital = new JSONObject().put("id", "synthetic-hospital").put("name", "Synthetic Hospital")
            .put("district", "Test only").put("templateId", "sindh-provisional-v1").put("templateVersion", 1);
        JSONObject doctor = new JSONObject().put("name", "Synthetic Test Doctor").put("designation", "Test officer")
            .put("pmdc", "TEST-ONLY").put("stampText", "TEST ONLY").put("signaturePng", "");
        JSONObject profile = new JSONObject().put("accountId", ACCOUNT).put("revision", 1)
            .put("hospital", hospital).put("doctor", doctor);
        return new JSONObject().put("enabled", true).put("installationId", INSTALLATION)
            .put("serverTime", now).put("expiresAt", now + 3_600_000).put("profile", profile);
    }

    @Implements(value = AccountClient.class, isInAndroidSdk = false)
    public static class TestAccountClient {
        static volatile CountDownLatch started, release;
        static volatile JSONObject grant;
        static volatile String session;
        @Implementation protected String session() { return session; }
        @Implementation protected String deviceId() { return INSTALLATION; }
        @Implementation protected AccountClient.Result request(String path, JSONObject payload, String token) throws Exception {
            assertEquals("No real network endpoint is allowed", "/v1/mlc/profile", path);
            assertNull(payload);
            assertEquals(SESSION, token);
            started.countDown();
            assertTrue("Test approval response was never released", release.await(15, TimeUnit.SECONDS));
            return new AccountClient.Result(200, new JSONObject(grant.toString()));
        }
    }

    @Implements(value = MlcAuthorization.class, isInAndroidSdk = false)
    public static class TestAuthorizationKey {
        private static final SecretKey KEY = new SecretKeySpec(new byte[32], "AES");
        @Implementation protected static SecretKey deviceKey() { return KEY; }
    }

    /** Calls the production create(), then can pause its return to control a lifecycle interleaving. */
    @Implements(value = MlcVault.class, isInAndroidSdk = false)
    public static class PausableVault {
        @RealObject private MlcVault real;
        static volatile CountDownLatch entered, before, created, release;
        @Implementation protected void create(char[] password) throws Exception {
            entered.countDown();
            assertTrue("Test vault creation was never started", before.await(15, TimeUnit.SECONDS));
            Shadow.directlyOn(real, MlcVault.class, "create", ClassParameter.from(char[].class, password));
            created.countDown();
            assertTrue("Test vault creation was never released", release.await(15, TimeUnit.SECONDS));
        }
    }
}
