package com.slashpromo.app;

import android.app.Application;
import android.content.Context;
import android.provider.Settings;
import android.util.AtomicFile;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

/** Real vault/lease/encryption; synthetic identity, key and a targeted AtomicFile failure. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class,
        instrumentedPackages = {"com.slashpromo.app"},
        shadows = {MlcRememberedAccessTest.AccountIdentity.class, MlcRememberedAccessTest.DeviceKey.class,
                MlcRememberedAccessTest.TicketDeletion.class})
public class MlcRememberedAccessTest {
    private static final String ACCOUNT = "1".repeat(32), OTHER_ACCOUNT = "2".repeat(32);
    private static final String SESSION = "a".repeat(64), INSTALLATION = "b".repeat(64);
    private static final String PASSWORD = "Synthetic-remembered-password-123";
    private static final byte[] PDF = "%PDF-1.4\nSYNTHETIC TEST CERTIFICATE\n%%EOF".getBytes(StandardCharsets.US_ASCII);
    private final List<MlcVault> instances = new ArrayList<>();
    private Context context;
    private MlcAuthorization authorization;
    private MlcVault vault;
    private JSONObject grant, record;

    @Before public void seedAnApprovedAccountAndEncryptedDraft() throws Exception {
        context = RuntimeEnvironment.getApplication();
        if (context.getNoBackupFilesDir().exists()) {
            try (var paths = Files.walk(context.getNoBackupFilesDir().toPath())) {
                paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try { Files.delete(path); } catch (Exception error) { throw new RuntimeException(error); }
                });
            }
        }
        AccountIdentity.session = SESSION; AccountIdentity.installation = INSTALLATION;
        TicketDeletion.refuse = false;
        Settings.Global.putInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, 8);
        authorization = new MlcAuthorization(context, new AccountClient(context));
        grant = grant(ACCOUNT, 1, 3_600_000);
        authorization.accept(grant, SESSION);
        vault = instance(ACCOUNT);
        vault.create(PASSWORD.toCharArray());
        record = vault.saveDraft(grant, form("SYNTHETIC-001"), null);
    }

    @After public void wipeEveryOpenedKey() {
        for (MlcVault opened : instances) opened.lock();
        TicketDeletion.refuse = false;
    }

    @Test public void newInstanceRecoversRememberedKeyWithoutPasswordAndPreservesRecords() throws Exception {
        byte[] originalRecord = Files.readAllBytes(recordFile().toPath());
        byte[] master = ((byte[]) ReflectionHelpers.getField(vault, "masterKey")).clone();
        vault.rememberAccess();
        assertTrue(vault.remembersAccess());
        byte[] sealed = Files.readAllBytes(ticket(ACCOUNT).toPath());
        assertFalse("The password must never be stored in the ticket", contains(sealed, PASSWORD.getBytes(StandardCharsets.UTF_8)));
        assertFalse("The ticket cannot contain the plaintext vault key", contains(sealed, master));
        Arrays.fill(master, (byte) 0);
        vault.lock();
        assertFalse(vault.isUnlocked());
        assertFalse(vault.remembersAccess());
        assertTrue("Background locking retains remembered access", ticket(ACCOUNT).isFile());
        MlcVault reopened = instance(ACCOUNT);
        assertTrue(reopened.unlockRemembered());
        assertTrue(reopened.remembersAccess());
        assertEquals("SYNTHETIC PATIENT", reopened.read(record.getString("id")).getJSONObject("form").getString("patientName"));
        assertArrayEquals(originalRecord, Files.readAllBytes(recordFile().toPath()));
    }

    @Test public void missingTicketReturnsToPasswordWithoutResettingTheVault() throws Exception {
        vault.lock();
        MlcVault reopened = instance(ACCOUNT);
        assertFalse(reopened.unlockRemembered());
        assertTrue(reopened.exists());
        assertTrue(reopened.unlock(PASSWORD.toCharArray()));
        assertFalse(reopened.remembersAccess());
        assertEquals(1, reopened.list().length());
    }

    @Test public void aDifferentSessionCannotUseTheTicketEvenWithAFreshApprovedGrant() throws Exception {
        vault.rememberAccess(); vault.lock();
        AccountIdentity.session = "c".repeat(64);
        authorization.accept(grant, AccountIdentity.session);
        MlcVault reopened = instance(ACCOUNT);
        assertFalse(reopened.unlockRemembered());
        assertFalse(reopened.isUnlocked());
        assertTrue(reopened.unlock(PASSWORD.toCharArray()));
        assertEquals("SYNTHETIC PATIENT", reopened.read(record.getString("id")).getJSONObject("form").getString("patientName"));
        reopened.rememberAccess(); reopened.lock();
        assertTrue("An explicit password entry can remember the new session", reopened.unlockRemembered());
    }

    @Test public void rememberedOpenInstanceLocksWhenItsSessionChanges() throws Exception {
        vault.rememberAccess();
        AccountIdentity.session = "c".repeat(64);
        authorization.accept(grant, AccountIdentity.session);
        expectDenied(() -> vault.read(record.getString("id")));
        assertFalse(vault.isUnlocked());
    }

    @Test public void copiedTicketCannotUnlockAnotherAccountsVault() throws Exception {
        vault.rememberAccess();
        byte[] originalTicket = Files.readAllBytes(ticket(ACCOUNT).toPath());
        vault.lock();
        AccountIdentity.session = "c".repeat(64);
        JSONObject otherGrant = grant(OTHER_ACCOUNT, 1, 3_600_000);
        authorization.accept(otherGrant, AccountIdentity.session);
        MlcVault other = instance(OTHER_ACCOUNT);
        other.create(PASSWORD.toCharArray()); other.lock();
        Files.write(ticket(OTHER_ACCOUNT).toPath(), originalTicket);
        assertFalse(other.unlockRemembered());
        assertFalse(vault.unlockRemembered());
        AccountIdentity.session = SESSION;
        authorization.accept(grant, SESSION);
        assertTrue(vault.unlockRemembered());
        assertEquals(1, vault.list().length());
    }

    @Test public void changedInstallationCannotReuseTheRememberedTicket() throws Exception {
        vault.rememberAccess(); vault.lock();
        AccountIdentity.installation = "d".repeat(64);
        JSONObject changed = new JSONObject(grant.toString()).put("installationId", AccountIdentity.installation);
        authorization.accept(changed, SESSION);
        assertFalse(vault.unlockRemembered());
        AccountIdentity.installation = INSTALLATION;
        authorization.accept(grant, SESSION);
        assertTrue(vault.unlockRemembered());
    }

    @Test public void tamperedTicketCannotExposeOrDamageTheEncryptedRecords() throws Exception {
        vault.rememberAccess(); vault.lock();
        byte[] original = Files.readAllBytes(recordFile().toPath());
        byte[] corrupt = Files.readAllBytes(ticket(ACCOUNT).toPath());
        corrupt[corrupt.length - 1] ^= 1;
        Files.write(ticket(ACCOUNT).toPath(), corrupt);
        assertFalse(vault.unlockRemembered());
        assertFalse(vault.isUnlocked());
        assertArrayEquals(original, Files.readAllBytes(recordFile().toPath()));
        assertTrue(vault.unlock(PASSWORD.toCharArray()));
        assertEquals(1, vault.list().length());
    }

    @Test public void rememberedKeyIsBoundToTheActualVaultMetadata() throws Exception {
        vault.rememberAccess(); vault.lock();
        File metadataFile = new File(directory(ACCOUNT), "vault.meta");
        byte[] original = Files.readAllBytes(metadataFile.toPath());
        String purpose = "slashview.mlc.v1:" + ACCOUNT + ":vault.meta";
        byte[] plain = MlcCrypto.decrypt(original, DeviceKey.KEY, purpose);
        JSONObject altered = new JSONObject(new String(plain, StandardCharsets.UTF_8));
        MlcCrypto.wipe(plain);
        altered.put("salt", MlcCrypto.hex(MlcCrypto.random(32)));
        Files.write(metadataFile.toPath(), MlcCrypto.encrypt(altered.toString().getBytes(StandardCharsets.UTF_8), DeviceKey.KEY, purpose));
        assertFalse(vault.unlockRemembered());
        assertFalse(vault.isUnlocked());
        Files.write(metadataFile.toPath(), original);
        assertTrue(vault.unlockRemembered());
        assertEquals(1, vault.list().length());
    }

    @Test public void manualForgettingAllowsFinalSaveButStopsQueuedRememberingAndFutureUnlock() throws Exception {
        vault.rememberAccess();
        vault.forgetRememberedAccess();
        assertFalse(ticket(ACCOUNT).exists());
        assertFalse(vault.remembersAccess());
        assertTrue(vault.isUnlocked());
        vault.saveDraft(grant, form("SYNTHETIC-001").put("history", "Final saved edit"), record.getString("id"));
        expectDenied(vault::rememberAccess);
        expectDenied(vault::confirmRememberedIssue);
        vault.lock();
        MlcVault reopened = instance(ACCOUNT);
        assertFalse(reopened.unlockRemembered());
        assertTrue(reopened.unlock(PASSWORD.toCharArray()));
        assertEquals("Final saved edit", reopened.read(record.getString("id")).getJSONObject("form").getString("history"));
        reopened.rememberAccess(); reopened.lock();
        assertTrue(reopened.unlockRemembered());
    }

    @Test public void failedTicketDeletionInvalidatesBaseAndBackupsWithoutChangingRecords() throws Exception {
        vault.rememberAccess();
        byte[] originalRecord = Files.readAllBytes(recordFile().toPath());
        byte[] originalMetadata = Files.readAllBytes(new File(directory(ACCOUNT), "vault.meta").toPath());
        File base = ticket(ACCOUNT);
        byte[] sealed = Files.readAllBytes(base.toPath());
        File backup = new File(base.getPath() + ".bak"), pending = new File(base.getPath() + ".new");
        Files.write(backup.toPath(), sealed);
        Files.write(pending.toPath(), sealed);
        TicketDeletion.refuse = true;
        vault.forgetRememberedAccess();
        assertFalse(vault.remembersAccess());
        assertTrue("The final draft save can still use the open key", vault.isUnlocked());
        for (File component : new File[] {base, backup, pending})
            assertArrayEquals("Every surviving copy must be unusable", new byte[] {0}, Files.readAllBytes(component.toPath()));
        expectDenied(vault::rememberAccess);
        vault.lock();
        MlcVault reopened = instance(ACCOUNT);
        assertFalse("Backup restoration must not restore remembered access", reopened.unlockRemembered());
        assertTrue(reopened.unlock(PASSWORD.toCharArray()));
        assertEquals(1, reopened.list().length());
        assertArrayEquals(originalRecord, Files.readAllBytes(recordFile().toPath()));
        assertArrayEquals(originalMetadata, Files.readAllBytes(new File(directory(ACCOUNT), "vault.meta").toPath()));
    }

    @Test public void expiryRebootAndRevocationDenyAccessUntilOwnerAuthorizationIsRefreshed() throws Exception {
        vault.rememberAccess(); vault.lock();
        authorization.accept(grant(ACCOUNT, 1, 1000), SESSION);
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2));
        assertFalse(vault.unlockRemembered());
        authorization.accept(grant, SESSION);
        assertTrue(vault.unlockRemembered()); vault.lock();
        Settings.Global.putInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, 9);
        assertFalse(vault.unlockRemembered());
        authorization.accept(grant, SESSION);
        assertTrue(vault.unlockRemembered()); vault.lock();
        authorization.revoke();
        assertFalse(vault.unlockRemembered());
        assertTrue("An authorization refresh does not require resetting the remembered key", ticket(ACCOUNT).isFile());
        authorization.accept(grant, SESSION);
        assertTrue(vault.unlockRemembered());
    }

    @Test public void rememberedUnlockNeverAuthorizesIssuanceWithoutExplicitOneUseConfirmation() throws Exception {
        vault.rememberAccess(); vault.lock();
        assertTrue(vault.unlockRemembered());
        expectDenied(() -> vault.issue(grant, record.getJSONObject("form"), record.getString("id"), PDF));
        vault.confirmRememberedIssue();
        JSONObject issued = vault.issue(grant, record.getJSONObject("form"), record.getString("id"), PDF);
        assertArrayEquals(PDF, vault.pdf(issued.getString("id")));
        JSONObject second = vault.saveDraft(grant, form("SYNTHETIC-002"), null);
        expectDenied(() -> vault.issue(grant, second.getJSONObject("form"), second.getString("id"), PDF));
        vault.confirmRememberedIssue();
        ShadowSystemClock.advanceBy(Duration.ofSeconds(121));
        expectDenied(() -> vault.issue(grant, second.getJSONObject("form"), second.getString("id"), PDF));
        assertArrayEquals("Issuance attempts do not rewrite an existing PDF", PDF, vault.pdf(issued.getString("id")));
    }

    @Test public void confirmationCannotSurviveAChangedOwnerProfileOrRevokedGrant() throws Exception {
        vault.rememberAccess(); vault.confirmRememberedIssue();
        JSONObject changed = grant(ACCOUNT, 2, 3_600_000);
        authorization.accept(changed, SESSION);
        expectDenied(() -> vault.issue(changed, record.getJSONObject("form"), record.getString("id"), PDF));
        vault.confirmRememberedIssue();
        authorization.revoke();
        expectDenied(() -> vault.issue(changed, record.getJSONObject("form"), record.getString("id"), PDF));
        assertFalse(vault.isUnlocked());
    }

    @Test public void passwordConfirmationRemainsAvailableWhenAccessIsNotRemembered() throws Exception {
        expectDenied(vault::confirmRememberedIssue);
        assertFalse(vault.remembersAccess());
        assertTrue(vault.confirmPassword(PASSWORD.toCharArray()));
        JSONObject issued = vault.issue(grant, record.getJSONObject("form"), record.getString("id"), PDF);
        assertArrayEquals(PDF, vault.pdf(issued.getString("id")));
        assertFalse(ticket(ACCOUNT).exists());
    }

    private MlcVault instance(String account) throws Exception {
        MlcVault opened = new MlcVault(context, account); instances.add(opened); return opened;
    }

    private File directory(String account) throws Exception {
        return new File(new File(context.getNoBackupFilesDir(), "mlc-vaults-v1"), MlcAuthorization.digest(account));
    }

    private File ticket(String account) throws Exception { return new File(directory(account), "remembered.access"); }
    private File recordFile() throws Exception { return new File(directory(ACCOUNT), record.getString("id") + ".record"); }

    private static JSONObject form(String number) throws Exception {
        return MlcForm.empty().put("certificateNumber", number).put("certificateDate", "2026-12-04")
                .put("patientName", "SYNTHETIC PATIENT").put("history", "Synthetic test only");
    }

    private static JSONObject grant(String account, int revision, long duration) throws Exception {
        JSONObject doctor = new JSONObject().put("name", "Synthetic Test Doctor").put("designation", "Test officer")
                .put("pmdc", "TEST-ONLY").put("stampText", "TEST ONLY").put("signaturePng", "SYNTHETIC-SIGNATURE");
        JSONObject hospital = new JSONObject().put("id", "synthetic-hospital").put("name", "Synthetic hospital")
                .put("templateId", "sindh-provisional-v1").put("templateVersion", 1);
        long now = System.currentTimeMillis();
        return new JSONObject().put("enabled", true).put("installationId", AccountIdentity.installation)
                .put("serverTime", now).put("expiresAt", now + duration)
                .put("profile", new JSONObject().put("accountId", account).put("revision", revision)
                        .put("doctor", doctor).put("hospital", hospital));
    }

    private static boolean contains(byte[] haystack, byte[] needle) {
        outer: for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) if (haystack[i + j] != needle[j]) continue outer;
            return true;
        }
        return false;
    }

    private interface Operation { void run() throws Exception; }
    private static void expectDenied(Operation operation) throws Exception {
        try { operation.run(); fail("Unconfirmed or unauthorized access was accepted"); }
        catch (SecurityException expected) { }
    }

    @Implements(value = AccountClient.class, isInAndroidSdk = false)
    public static class AccountIdentity {
        static volatile String session, installation;
        @Implementation protected String session() { return session; }
        @Implementation protected String deviceId() { return installation; }
        @Implementation protected AccountClient.Result request(String path, JSONObject payload, String token) {
            throw new AssertionError("Remembered access must never call a live API in these tests");
        }
    }

    @Implements(value = MlcAuthorization.class, isInAndroidSdk = false)
    public static class DeviceKey {
        static final SecretKey KEY = new SecretKeySpec(new byte[32], "AES");
        @Implementation protected static SecretKey deviceKey() { return KEY; }
    }

    @Implements(AtomicFile.class)
    public static class TicketDeletion {
        static boolean refuse;
        @RealObject private AtomicFile real;
        @Implementation protected void delete() {
            if (refuse && "remembered.access".equals(real.getBaseFile().getName())) return;
            Shadow.directlyOn(real, AtomicFile.class, "delete");
        }
    }
}
