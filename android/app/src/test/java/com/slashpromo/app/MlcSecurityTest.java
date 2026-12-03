package com.slashpromo.app;

import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import org.json.JSONObject;
import org.junit.Test;

public final class MlcSecurityTest {
    @Test public void authenticatedEncryptionRejectsTamperingAndCrossAccountReplay() throws Exception {
        byte[] key = MlcCrypto.random(32);
        byte[] plain = "Synthetic MLC patient data".getBytes(StandardCharsets.UTF_8);
        String binding = "mlc:account-a:record-1";
        byte[] sealed = MlcCrypto.encrypt(plain, MlcCrypto.aes(key), binding);
        assertArrayEquals(plain, MlcCrypto.decrypt(sealed, MlcCrypto.aes(key), binding));
        expectRejected(() -> MlcCrypto.decrypt(sealed, MlcCrypto.aes(key), "mlc:account-b:record-1"));
        expectRejected(() -> MlcCrypto.decrypt(sealed, MlcCrypto.aes(key), "mlc:account-a:record-2"));
        byte[] modified = sealed.clone();
        modified[modified.length - 1] ^= 1;
        expectRejected(() -> MlcCrypto.decrypt(modified, MlcCrypto.aes(key), binding));
        expectRejected(() -> MlcCrypto.decrypt(sealed, MlcCrypto.aes(MlcCrypto.random(32)), binding));
    }

    @Test public void everyEncryptionUsesAFreshNonceAndTruncationFailsClosed() throws Exception {
        byte[] key = MlcCrypto.random(32), plain = new byte[1024];
        byte[] first = MlcCrypto.encrypt(plain, MlcCrypto.aes(key), "record");
        byte[] second = MlcCrypto.encrypt(plain, MlcCrypto.aes(key), "record");
        assertFalse(Arrays.equals(first, second));
        for (int cut : new int[]{0, 1, 12, 28, first.length - 1}) {
            final byte[] truncated = Arrays.copyOf(first, cut);
            expectRejected(() -> MlcCrypto.decrypt(truncated, MlcCrypto.aes(key), "record"));
        }
    }

    @Test public void passwordKeysDependOnPasswordAndRandomSalt() throws Exception {
        byte[] salt = MlcCrypto.random(32);
        byte[] a = MlcCrypto.derive("test-only-password-one".toCharArray(), salt,
                "PBKDF2WithHmacSHA256", MlcCrypto.ITERATIONS);
        byte[] b = MlcCrypto.derive("test-only-password-two".toCharArray(), salt,
                "PBKDF2WithHmacSHA256", MlcCrypto.ITERATIONS);
        byte[] c = MlcCrypto.derive("test-only-password-one".toCharArray(), MlcCrypto.random(32),
                "PBKDF2WithHmacSHA256", MlcCrypto.ITERATIONS);
        assertEquals(32, a.length);
        assertFalse(Arrays.equals(a, b));
        assertFalse(Arrays.equals(a, c));
        expectRejected(() -> MlcCrypto.derive("test-only-password".toCharArray(), salt,
                "PBKDF2WithHmacSHA256", 1));
    }

    @Test public void offlineLeaseUsesMonotonicTimeAndExpiresExactlyAtItsBoundary() {
        long server = 1_800_000_000_000L, start = 1000, last = 2000, wall = 1_800_000_000_500L;
        long expires = server + MlcLease.MAX_LEASE_MS;
        assertTrue(MlcLease.valid(server, expires, start, last,
                start + MlcLease.MAX_LEASE_MS - 1, wall, wall, "boot:4", "boot:4"));
        assertFalse(MlcLease.valid(server, expires, start, last,
                start + MlcLease.MAX_LEASE_MS, wall, wall, "boot:4", "boot:4"));
        assertFalse(MlcLease.valid(server, expires + 1, start, last, last,
                wall, wall, "boot:4", "boot:4"));
    }

    @Test public void rebootClockRollbackAndElapsedRollbackRequireOnlineRefresh() {
        long server = 1_800_000_000_000L, wall = server + 100;
        assertFalse(MlcLease.valid(server, server + 60000, 1000, 2000, 2500,
                wall, wall, "boot:4", "boot:5"));
        assertFalse(MlcLease.valid(server, server + 60000, 1000, 2000, 1500,
                wall, wall, "boot:4", "boot:4"));
        assertFalse(MlcLease.valid(server, server + 60000, 1000, 2000, 2500,
                wall, wall - MlcLease.CLOCK_TOLERANCE_MS - 1, "boot:4", "boot:4"));
        assertFalse(MlcLease.valid(server, server + 60000, 1000, 2000, 2500,
                wall, wall, "process:a", "process:b"));
    }

    @Test public void realBackendAccountShapeAndPendingSignatureRemainUsableForDrafts() throws Exception {
        JSONObject grant = grant();
        MlcAuthorization.validate(grant, installation());
        grant.getJSONObject("profile").getJSONObject("doctor").put("signaturePng", "");
        MlcAuthorization.validate(grant, installation());
    }

    @Test public void crossInstallationUnsupportedTemplateAndDisabledGrantAreRejected() throws Exception {
        JSONObject crossInstallation = grant().put("installationId", "b".repeat(64));
        rejectGrant(crossInstallation);
        JSONObject disabled = grant().put("enabled", false);
        rejectGrant(disabled);
        JSONObject unsupported = grant();
        unsupported.getJSONObject("profile").getJSONObject("hospital").put("templateVersion", 2);
        rejectGrant(unsupported);
        JSONObject overlong = grant();
        overlong.put("expiresAt", overlong.getLong("serverTime") + MlcLease.MAX_LEASE_MS + 1);
        rejectGrant(overlong);
    }

    private static String installation() { return "a".repeat(64); }

    private static JSONObject grant() throws Exception {
        JSONObject doctor = new JSONObject().put("name", "Test Doctor").put("designation", "Medical Officer")
                .put("pmdc", "TEST-ONLY").put("stampText", "TEST ONLY").put("signaturePng", "");
        JSONObject hospital = new JSONObject().put("id", "test-hospital").put("name", "Synthetic hospital")
                .put("templateId", "sindh-provisional-v1").put("templateVersion", 1);
        JSONObject profile = new JSONObject().put("accountId", "1".repeat(32)).put("revision", 1)
                .put("doctor", doctor).put("hospital", hospital);
        return new JSONObject().put("enabled", true).put("installationId", installation())
                .put("serverTime", 1_800_000_000_000L).put("expiresAt", 1_800_000_060_000L)
                .put("profile", profile);
    }

    private static void rejectGrant(JSONObject grant) throws Exception {
        try {
            MlcAuthorization.validate(grant, installation());
            fail("Invalid authorization was accepted");
        } catch (SecurityException expected) { }
    }

    private interface CryptoAction { byte[] run() throws Exception; }
    private static void expectRejected(CryptoAction action) throws Exception {
        try {
            action.run();
            fail("Tampered or invalid data was accepted");
        } catch (GeneralSecurityException expected) { }
    }
}
