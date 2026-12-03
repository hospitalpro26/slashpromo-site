package com.slashpromo.app;

import android.content.Context;
import android.os.SystemClock;
import android.provider.Settings;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.UUID;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import org.json.JSONObject;

/** Owner-approved lease fetched via the authenticated API and sealed on this installation. */
final class MlcAuthorization {
    private static final String ALIAS = "slashview.mlc.device.v1";
    private static final String PURPOSE = "slashview.mlc.authorization.v1";
    private static final Object FILE_LOCK = new Object();
    private static final String PROCESS_BOOT = UUID.randomUUID().toString();
    private static final int MAX_GRANT_BYTES = 512_000;
    private final Context context;
    private final AccountClient client;
    private final AtomicFile file;

    MlcAuthorization(Context context, AccountClient client) {
        this.context = context.getApplicationContext();
        this.client = client;
        this.file = new AtomicFile(new File(this.context.getNoBackupFilesDir(), "mlc-authorization-v1"));
    }

    /**
     * Only accept a successful /v1/mlc/profile response received over authenticated TLS.
     * requestSession must be the exact token used for that request, captured before network I/O.
     */
    JSONObject accept(JSONObject response, String requestSession) throws Exception {
        synchronized (FILE_LOCK) {
            String session = requiredSession();
            if (requestSession == null || !MessageDigest.isEqual(session.getBytes(StandardCharsets.US_ASCII),
                    requestSession.getBytes(StandardCharsets.US_ASCII))) {
                throw new SecurityException("Your sign-in changed during the approval check. Connect again.");
            }
            validate(response, client.deviceId());
            long elapsed = SystemClock.elapsedRealtime();
            long wall = System.currentTimeMillis();
            JSONObject state = new JSONObject();
            state.put("grant", new JSONObject(response.toString()));
            // Bind to the originating request even if another Activity logs out during persistence.
            state.put("sessionDigest", digest(requestSession));
            state.put("acceptedElapsed", elapsed);
            state.put("lastElapsed", elapsed);
            state.put("lastWall", wall);
            state.put("boot", boot());
            persist(state);
            if (!requestSession.equals(client.session())) {
                file.delete();
                throw new SecurityException("Your sign-in changed during the approval check. Connect again.");
            }
            return new JSONObject(response.toString());
        }
    }

    /** All MLC entry, reading, editing and issuing should recheck this method. */
    JSONObject current() throws Exception {
        synchronized (FILE_LOCK) {
            String session = requiredSession();
            if (!file.getBaseFile().exists()) {
                throw new SecurityException("Connect to refresh your Owner-approved MLC access.");
            }
            JSONObject state;
            try {
                byte[] plain = MlcCrypto.decrypt(readBounded(file, MAX_GRANT_BYTES), deviceKey(), PURPOSE);
                try { state = new JSONObject(new String(plain, StandardCharsets.UTF_8)); }
                finally { MlcCrypto.wipe(plain); }
            } catch (Exception error) {
                throw new SecurityException("MLC authorization could not be verified. Connect to refresh access.");
            }
            JSONObject grant = state.getJSONObject("grant");
            validate(grant, client.deviceId());
            if (!MessageDigest.isEqual(digest(session).getBytes(StandardCharsets.US_ASCII),
                    state.optString("sessionDigest").getBytes(StandardCharsets.US_ASCII))) {
                throw new SecurityException("Your sign-in changed. Connect to refresh MLC access.");
            }
            long elapsed = SystemClock.elapsedRealtime();
            long wall = System.currentTimeMillis();
            if (!MlcLease.valid(grant.getLong("serverTime"), grant.getLong("expiresAt"),
                    state.getLong("acceptedElapsed"), state.getLong("lastElapsed"), elapsed,
                    state.getLong("lastWall"), wall, state.optString("boot"), boot())) {
                throw new SecurityException("MLC access needs an online refresh after expiry, restart or clock change.");
            }
            state.put("lastElapsed", elapsed);
            state.put("lastWall", Math.max(wall, state.getLong("lastWall")));
            persist(state);
            if (!session.equals(client.session())) {
                file.delete();
                throw new SecurityException("Your sign-in changed. Connect to refresh MLC access.");
            }
            return new JSONObject(grant.toString());
        }
    }

    /** Revoke immediately after an authoritative 401/403, while keeping patient records encrypted. */
    void revoke() {
        synchronized (FILE_LOCK) { file.delete(); }
    }

    private String requiredSession() {
        String session = client.session();
        if (session.isEmpty()) throw new SecurityException("Sign in to use the MLC Centre.");
        return session;
    }

    private String boot() {
        try {
            int bootCount = Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT);
            if (bootCount >= 0) return "boot:" + bootCount;
        } catch (Exception ignored) { }
        // If a vendor hides BOOT_COUNT, deny cached access after a process restart.
        return "process:" + PROCESS_BOOT;
    }

    private void persist(JSONObject state) throws Exception {
        byte[] plain = state.toString().getBytes(StandardCharsets.UTF_8);
        try {
            if (plain.length > MAX_GRANT_BYTES - 64) throw new IOException("MLC profile is too large.");
            write(file, MlcCrypto.encrypt(plain, deviceKey(), PURPOSE));
        } finally { MlcCrypto.wipe(plain); }
    }

    static void validate(JSONObject response, String installationId) throws Exception {
        if (!response.optBoolean("enabled") || !installationId.matches("[a-f0-9]{64}")
                || !installationId.equals(response.optString("installationId"))) {
            throw new SecurityException("MLC access is not approved for this installation.");
        }
        long issued = response.getLong("serverTime"), expires = response.getLong("expiresAt");
        if (issued <= 0 || expires <= issued || expires - issued > MlcLease.MAX_LEASE_MS) {
            throw new SecurityException("Invalid offline authorization period.");
        }
        JSONObject profile = response.getJSONObject("profile");
        JSONObject hospital = profile.getJSONObject("hospital");
        JSONObject doctor = profile.getJSONObject("doctor");
        if (!profile.optString("accountId").matches("[a-f0-9]{32}")
                || profile.optInt("revision") < 1
                || hospital.optString("id").trim().isEmpty()
                || hospital.optString("name").trim().isEmpty()
                || !"sindh-provisional-v1".equals(hospital.optString("templateId"))
                || hospital.optInt("templateVersion") != 1
                || doctor.optString("name").trim().isEmpty()
                || doctor.optString("stampText").trim().isEmpty()) {
            throw new SecurityException("The Owner-approved hospital profile is incomplete or unsupported.");
        }
    }

    static String digest(String value) throws Exception {
        return MlcCrypto.hex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    static SecretKey deviceKey() throws Exception {
        synchronized (FILE_LOCK) {
            KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
            keyStore.load(null);
            if (keyStore.containsAlias(ALIAS)) return (SecretKey) keyStore.getKey(ALIAS, null);
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build());
            return generator.generateKey();
        }
    }

    static byte[] readBounded(AtomicFile file, int limit) throws IOException {
        try (java.io.InputStream in = file.openRead();
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (out.size() + count > limit) throw new IOException("Encrypted record exceeds limit.");
                out.write(buffer, 0, count);
            }
            return out.toByteArray();
        }
    }

    static void write(AtomicFile file, byte[] bytes) throws IOException {
        File parent = file.getBaseFile().getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot save MLC data.");
        FileOutputStream output = null;
        try {
            output = file.startWrite();
            output.write(bytes);
            file.finishWrite(output);
        } catch (IOException failure) {
            if (output != null) file.failWrite(output);
            throw failure;
        }
    }
}
