package com.slashpromo.app;

import android.content.Context;
import android.os.SystemClock;
import android.util.AtomicFile;
import android.util.Base64;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Locale;
import java.util.UUID;
import javax.crypto.AEADBadTagException;
import org.json.JSONArray;
import org.json.JSONObject;

/** Per-account, password-protected MLC records. No plaintext records or PDFs are written here. */
final class MlcVault {
    static final int MAX_PDF_BYTES = 2 * 1024 * 1024;
    private static final int MAX_RECORD_BYTES = 4 * 1024 * 1024;
    private static final int MAX_FORM_BYTES = 160_000;
    private static final Object FILE_LOCK = new Object();
    private final String accountId;
    private final File root;
    private final MlcAuthorization authorization;
    private byte[] masterKey;
    private long signatureConfirmationElapsed = -1;

    MlcVault(Context context, String accountId) throws Exception {
        if (!accountId.matches("[a-f0-9]{32}")) throw new IllegalArgumentException("Invalid MLC account.");
        this.accountId = accountId;
        this.root = new File(new File(context.getNoBackupFilesDir(), "mlc-vaults-v1"),
                MlcAuthorization.digest(accountId));
        this.authorization = new MlcAuthorization(context, new AccountClient(context));
    }

    boolean exists() { return new File(root, "vault.meta").exists(); }

    synchronized boolean isUnlocked() { return masterKey != null; }

    synchronized void lock() {
        MlcCrypto.wipe(masterKey);
        masterKey = null;
        signatureConfirmationElapsed = -1;
    }

    /** The caller owns password entry only; this method always clears its char[] argument. */
    synchronized void create(char[] password) throws Exception {
        byte[] derived = null, nextMaster = null;
        try {
            requireAccount();
            requirePasswordLength(password);
            synchronized (FILE_LOCK) {
                if (exists()) throw new IOException("An MLC password is already set for this account.");
                byte[] salt = MlcCrypto.random(32);
                String kdf = MlcCrypto.supportedKdf();
                derived = MlcCrypto.derive(password, salt, kdf, MlcCrypto.ITERATIONS);
                nextMaster = MlcCrypto.random(32);
                byte[] wrapped = MlcCrypto.encrypt(nextMaster, MlcCrypto.aes(derived), purpose("master"));
                JSONObject metadata = new JSONObject()
                        .put("version", 1).put("kdf", kdf).put("iterations", MlcCrypto.ITERATIONS)
                        .put("salt", MlcCrypto.hex(salt)).put("wrappedKey", encode(wrapped));
                requireAccount();
                writeDevice("attempts", new JSONObject().put("failures", 0).put("nextAttempt", 0));
                writeDevice("vault.meta", metadata);
                lock();
                masterKey = nextMaster;
                nextMaster = null;
            }
        } finally {
            MlcCrypto.wipe(password);
            MlcCrypto.wipe(derived);
            MlcCrypto.wipe(nextMaster);
        }
    }

    synchronized boolean unlock(char[] password) throws Exception {
        lock();
        try {
            requireAccount();
            synchronized (FILE_LOCK) {
                byte[] recovered = passwordKey(password);
                if (recovered == null) return false;
                try { requireAccount(); }
                catch (Exception changedAuthorization) { MlcCrypto.wipe(recovered); throw changedAuthorization; }
                masterKey = recovered;
                return true;
            }
        } finally { MlcCrypto.wipe(password); }
    }

    /** Reconfirm the separate MLC password immediately before applying the saved signature. */
    synchronized boolean confirmPassword(char[] password) throws Exception {
        byte[] recovered = null;
        try {
            requireAccount();
            requireUnlocked();
            synchronized (FILE_LOCK) {
                recovered = passwordKey(password);
                boolean confirmed = recovered != null && MessageDigest.isEqual(masterKey, recovered);
                signatureConfirmationElapsed = confirmed ? SystemClock.elapsedRealtime() : -1;
                return confirmed;
            }
        } finally {
            MlcCrypto.wipe(password);
            MlcCrypto.wipe(recovered);
        }
    }

    private byte[] passwordKey(char[] password) throws Exception {
        if (!exists()) throw new IOException("Set your separate MLC password first.");
        JSONObject attempts = readDevice("attempts");
        long now = System.currentTimeMillis();
        if (now < attempts.optLong("nextAttempt", 0)) {
            throw new SecurityException("Too many password attempts. Wait before trying again.");
        }
        byte[] derived = null;
        try {
            requirePasswordLength(password);
            JSONObject metadata = readDevice("vault.meta");
            if (metadata.optInt("version") != 1) throw new IOException("Unsupported MLC vault version.");
            derived = MlcCrypto.derive(password, MlcCrypto.unhex(metadata.getString("salt"), 32),
                    metadata.getString("kdf"), metadata.getInt("iterations"));
            byte[] recovered = MlcCrypto.decrypt(decode(metadata.getString("wrappedKey"), 128),
                    MlcCrypto.aes(derived), purpose("master"));
            if (recovered.length != 32) {
                MlcCrypto.wipe(recovered);
                throw new GeneralSecurityException("Invalid MLC vault key.");
            }
            writeDevice("attempts", new JSONObject().put("failures", 0).put("nextAttempt", 0));
            return recovered;
        } catch (AEADBadTagException | IllegalArgumentException wrongPassword) {
            int failures = Math.min(20, attempts.optInt("failures") + 1);
            long delay = failures < 5 ? 0 : Math.min(15 * 60_000L, 30_000L << Math.min(5, failures - 5));
            writeDevice("attempts", new JSONObject().put("failures", failures).put("nextAttempt", now + delay));
            return null;
        } finally { MlcCrypto.wipe(derived); }
    }

    synchronized JSONObject saveDraft(JSONObject grant, JSONObject form, String existingId) throws Exception {
        requireUnlocked();
        JSONObject approved = requireGrant(grant);
        synchronized (FILE_LOCK) {
            JSONObject record = prepare(approved, form, existingId);
            appendAudit(record, "draft_saved");
            requireGrant(approved);
            writeRecord(record);
            return new JSONObject(record.toString());
        }
    }

    /** Creates an immutable issued record; re-export must use pdf(id), never issue it again. */
    synchronized JSONObject issue(JSONObject grant, JSONObject form, String existingId, byte[] pdf) throws Exception {
        requireUnlocked();
        JSONObject approved = requireGrant(grant);
        long confirmationAge = SystemClock.elapsedRealtime() - signatureConfirmationElapsed;
        if (signatureConfirmationElapsed < 0 || confirmationAge < 0 || confirmationAge > 120_000) {
            throw new SecurityException("Confirm your MLC password before issuing this certificate.");
        }
        signatureConfirmationElapsed = -1;
        JSONObject doctor = approved.getJSONObject("profile").getJSONObject("doctor");
        if (doctor.optString("signaturePng").isEmpty()) {
            throw new SecurityException("Your approved signature is pending. Only unsigned draft PDFs are available.");
        }
        if (pdf == null || pdf.length < 5 || pdf.length > MAX_PDF_BYTES
                || pdf[0] != '%' || pdf[1] != 'P' || pdf[2] != 'D' || pdf[3] != 'F' || pdf[4] != '-') {
            throw new IOException("The generated PDF is invalid or too large.");
        }
        String number = form.optString("certificateNumber").trim();
        if (number.isEmpty() || number.length() > 96 || form.optString("patientName").trim().isEmpty()
                || !form.optString("certificateDate").matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
            throw new IllegalArgumentException("Enter the official certificate number, date and patient's name.");
        }
        synchronized (FILE_LOCK) {
            JSONObject record = prepare(approved, form, existingId);
            String hospitalId = record.getString("hospitalId");
            String normalizedNumber = number.toUpperCase(Locale.ROOT);
            for (File file : recordFiles()) {
                JSONObject other = readRecord(file.getName().replace(".record", ""));
                if ("issued".equals(other.optString("status")) && hospitalId.equals(other.optString("hospitalId"))
                        && normalizedNumber.equals(other.getJSONObject("form").optString("certificateNumber")
                        .trim().toUpperCase(Locale.ROOT))) {
                    throw new IllegalArgumentException("This certificate number has already been issued on this device.");
                }
            }
            record.put("status", "issued");
            record.put("issuedAt", System.currentTimeMillis());
            record.put("pdfBase64", encode(pdf));
            record.put("pdfSha256", MlcCrypto.hex(MessageDigest.getInstance("SHA-256").digest(pdf)));
            appendAudit(record, "certificate_issued");
            requireGrant(approved);
            writeRecord(record);
            return new JSONObject(record.toString());
        }
    }

    synchronized JSONArray list() throws Exception {
        requireUnlocked();
        JSONObject current = requireAccount().getJSONObject("profile");
        synchronized (FILE_LOCK) {
            ArrayList<JSONObject> summaries = new ArrayList<>();
            for (File file : recordFiles()) {
                JSONObject record = readRecord(file.getName().replace(".record", ""));
                JSONObject form = record.getJSONObject("form");
                summaries.add(new JSONObject()
                        .put("id", record.getString("id"))
                        .put("status", record.getString("status"))
                        .put("certificateNumber", form.optString("certificateNumber"))
                        .put("patientName", form.optString("patientName"))
                        .put("hospitalName", record.getJSONObject("profile").getJSONObject("hospital").optString("name"))
                        .put("updatedAt", record.getLong("updatedAt"))
                        .put("matchesCurrentProfile", matchesProfile(record, current)));
            }
            summaries.sort(Comparator.comparingLong((JSONObject item) -> item.optLong("updatedAt")).reversed());
            JSONArray result = new JSONArray();
            for (JSONObject summary : summaries) result.put(summary);
            return result;
        }
    }

    synchronized JSONObject read(String id) throws Exception {
        requireUnlocked();
        requireAccount();
        synchronized (FILE_LOCK) { return readRecord(id); }
    }

    synchronized byte[] pdf(String id) throws Exception {
        JSONObject record = read(id);
        if (!"issued".equals(record.optString("status"))) throw new IOException("This is an unsigned draft.");
        byte[] pdf = decode(record.getString("pdfBase64"), MAX_PDF_BYTES);
        String actual = MlcCrypto.hex(MessageDigest.getInstance("SHA-256").digest(pdf));
        if (!actual.equals(record.optString("pdfSha256"))) {
            MlcCrypto.wipe(pdf);
            throw new IOException("The saved certificate could not be verified.");
        }
        return pdf;
    }

    private JSONObject prepare(JSONObject grant, JSONObject form, String id) throws Exception {
        if (form.toString().getBytes(StandardCharsets.UTF_8).length > MAX_FORM_BYTES) {
            throw new IllegalArgumentException("The MLC form is too large. Shorten the longest entries.");
        }
        JSONObject profile = grant.getJSONObject("profile");
        JSONObject record;
        if (id != null && !id.isEmpty()) {
            record = readRecord(id);
            if (!"draft".equals(record.optString("status"))) throw new SecurityException("Issued certificates cannot be changed.");
            if (!matchesProfile(record, profile)) {
                throw new SecurityException("This draft belongs to a previous hospital profile. Start a new certificate.");
            }
        } else {
            record = new JSONObject().put("id", UUID.randomUUID().toString())
                    .put("status", "draft").put("createdAt", System.currentTimeMillis())
                    .put("profileId", accountId).put("profileRevision", profile.getInt("revision"))
                    .put("hospitalId", profile.getJSONObject("hospital").getString("id"))
                    .put("templateId", profile.getJSONObject("hospital").getString("templateId"))
                    .put("profile", new JSONObject(profile.toString())).put("audit", new JSONArray());
        }
        record.put("form", new JSONObject(form.toString()));
        record.put("updatedAt", System.currentTimeMillis());
        return record;
    }

    static boolean matchesProfile(JSONObject record, JSONObject profile) {
        JSONObject hospital = profile.optJSONObject("hospital");
        return hospital != null
                && profile.optString("accountId").equals(record.optString("profileId"))
                && profile.optInt("revision", -1) == record.optInt("profileRevision", -2)
                && hospital.optString("id").equals(record.optString("hospitalId"))
                && hospital.optString("templateId").equals(record.optString("templateId"));
    }

    private JSONObject requireAccount() throws Exception {
        JSONObject grant = authorization.current();
        if (!accountId.equals(grant.getJSONObject("profile").optString("accountId"))) {
            lock();
            throw new SecurityException("This MLC vault belongs to another account.");
        }
        return grant;
    }

    private JSONObject requireGrant(JSONObject supplied) throws Exception {
        JSONObject actual = requireAccount();
        JSONObject expected = supplied.getJSONObject("profile");
        JSONObject trusted = actual.getJSONObject("profile");
        if (!expected.optString("accountId").equals(trusted.optString("accountId"))
                || expected.optInt("revision", -1) != trusted.optInt("revision", -2)
                || !expected.getJSONObject("hospital").optString("id")
                .equals(trusted.getJSONObject("hospital").optString("id"))) {
            throw new SecurityException("Your MLC authorization changed. Refresh before continuing.");
        }
        return actual;
    }

    private void requireUnlocked() {
        if (masterKey == null) throw new SecurityException("Unlock the MLC Centre with your separate password.");
    }

    private static void requirePasswordLength(char[] password) {
        if (password == null || password.length < 12 || password.length > 128) {
            throw new IllegalArgumentException("Use an MLC password of 12–128 characters.");
        }
    }

    private void appendAudit(JSONObject record, String action) throws Exception {
        JSONArray audit = record.getJSONArray("audit");
        if (audit.length() >= 500) throw new IOException("This draft has reached its revision limit. Start a new certificate.");
        audit.put(new JSONObject().put("action", action).put("at", System.currentTimeMillis())
                .put("profileRevision", record.getInt("profileRevision")));
    }

    private File[] recordFiles() {
        File[] files = root.listFiles((dir, name) -> name.matches("[a-f0-9-]{36}\\.record"));
        return files == null ? new File[0] : files;
    }

    private JSONObject readRecord(String id) throws Exception {
        if (id == null || !id.matches("[a-f0-9-]{36}")) throw new IllegalArgumentException("Invalid certificate record.");
        byte[] plain = MlcCrypto.decrypt(MlcAuthorization.readBounded(
                new AtomicFile(new File(root, id + ".record")), MAX_RECORD_BYTES),
                MlcCrypto.aes(masterKey), purpose("record:" + id));
        try {
            JSONObject record = new JSONObject(new String(plain, StandardCharsets.UTF_8));
            if (!id.equals(record.optString("id")) || !accountId.equals(record.optString("profileId"))) {
                throw new SecurityException("Certificate ownership does not match.");
            }
            return record;
        } finally { MlcCrypto.wipe(plain); }
    }

    private void writeRecord(JSONObject record) throws Exception {
        String id = record.getString("id");
        byte[] plain = record.toString().getBytes(StandardCharsets.UTF_8);
        try {
            if (plain.length > MAX_RECORD_BYTES - 64) throw new IOException("The certificate record is too large.");
            byte[] sealed = MlcCrypto.encrypt(plain, MlcCrypto.aes(masterKey), purpose("record:" + id));
            MlcAuthorization.write(new AtomicFile(new File(root, id + ".record")), sealed);
        } finally { MlcCrypto.wipe(plain); }
    }

    private JSONObject readDevice(String name) throws Exception {
        byte[] plain = MlcCrypto.decrypt(MlcAuthorization.readBounded(
                new AtomicFile(new File(root, name)), 16_384),
                MlcAuthorization.deviceKey(), purpose(name));
        try { return new JSONObject(new String(plain, StandardCharsets.UTF_8)); }
        finally { MlcCrypto.wipe(plain); }
    }

    private void writeDevice(String name, JSONObject value) throws Exception {
        byte[] plain = value.toString().getBytes(StandardCharsets.UTF_8);
        try {
            MlcAuthorization.write(new AtomicFile(new File(root, name)),
                    MlcCrypto.encrypt(plain, MlcAuthorization.deviceKey(), purpose(name)));
        } finally { MlcCrypto.wipe(plain); }
    }

    private String purpose(String kind) { return "slashview.mlc.v1:" + accountId + ":" + kind; }
    private static String encode(byte[] bytes) { return Base64.encodeToString(bytes, Base64.NO_WRAP); }
    private static byte[] decode(String value, int limit) throws IOException {
        if (value.length() > (limit + 2L) / 3 * 4) throw new IOException("Encrypted field exceeds limit.");
        byte[] bytes = Base64.decode(value, Base64.NO_WRAP);
        if (bytes.length > limit) throw new IOException("Encrypted field exceeds limit.");
        return bytes;
    }
}
