package com.slashpromo.app;

import android.content.Context;
import android.os.SystemClock;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import org.json.JSONObject;

/** Device-private chapter files. The encrypted index only locates files, the exam ticket grants access. */
final class ShortCaseOffline {
    static final long VALIDITY = 30L * 24 * 60 * 60 * 1000;
    private static final String ALIAS = "slashview.shortcases.offline.v1";
    private static final Object LOCK = new Object();
    // Transfers can outlive their Activity. A newer update or removal supersedes the old one.
    private static final Map<File, File> TRANSFERS = new HashMap<>();
    private static final int BLOCK = 128 * 1024;
    private static final int ENVELOPE_OVERHEAD = 29; // Version byte, 12-byte IV and 16-byte GCM tag.
    private final Context context;
    private final AccountClient client;
    private final File folder;
    private final AtomicFile ticket;

    ShortCaseOffline(Context context, AccountClient client) {
        this.context = context.getApplicationContext();
        this.client = client;
        folder = new File(context.getNoBackupFilesDir(), "short-cases-v1");
        ticket = new AtomicFile(new File(folder, "approval"));
    }

    static final class Grant {
        final String account, scope;
        final int revision;
        final long expires;

        Grant(String account, int revision, int fileRevision, String sessionHash, long verified) {
            this.account = account;
            this.revision = revision;
            this.scope = account + "-" + fileRevision + "-" + sessionHash;
            this.expires = verified + VALIDITY;
        }
    }

    private static SecretKey deviceKey() throws Exception {
        synchronized (LOCK) {
            KeyStore store = KeyStore.getInstance("AndroidKeyStore");
            store.load(null);
            if (store.containsAlias(ALIAS)) return (SecretKey) store.getKey(ALIAS, null);
            KeyGenerator generator = KeyGenerator.getInstance("AES", "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
            return generator.generateKey();
        }
    }

    private static String hash(String value) throws Exception {
        return MlcCrypto.hex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII)));
    }

    private String purpose(String token) throws Exception {
        if (token.isEmpty() || !token.equals(client.session())) throw new IOException("Sign-in changed");
        return ALIAS + ":" + client.deviceId() + ":" + hash(token);
    }

    private JSONObject readReceipt(String binding) throws Exception {
        byte[] record = MlcCrypto.decrypt(MlcAuthorization.readBounded(ticket, 2048), deviceKey(), binding);
        try { return new JSONObject(new String(record, StandardCharsets.UTF_8)); }
        finally { MlcCrypto.wipe(record); }
    }

    private JSONObject exam(String token) throws Exception {
        JSONObject master = new OxfordClinicalOffline(context, client, BookEdition.EXAM).approval(token);
        if (!new ExamPolicy(master.getJSONObject("policy")).allows("short-cases"))
            throw new IOException("Short Cases access required");
        return master;
    }

    Grant accept(String account, int revision, String requestToken) throws Exception {
        synchronized (LOCK) {
            String binding = purpose(requestToken);
            JSONObject master = exam(requestToken);
            if (revision < 1 || !master.getString("account").equals(account))
                throw new IOException("Short Cases access required");
            long verified = master.getLong("wall");
            // Old chapter encryption uses the book revision. Keep that file key when
            // the server switches to the shared exam revision on this same session.
            int fileRevision = revision;
            try {
                JSONObject prior = readReceipt(binding);
                if (account.equals(prior.getString("account")))
                    fileRevision = prior.optInt("fileRevision", prior.getInt("revision"));
            } catch (Exception unavailable) { /* First authorization for this session. */ }
            Grant grant = new Grant(account, revision, fileRevision, hash(requestToken), verified);
            JSONObject record = new JSONObject().put("account", account).put("revision", revision)
                    .put("fileRevision", fileRevision);
            MlcAuthorization.write(ticket, MlcCrypto.encrypt(record.toString().getBytes(StandardCharsets.UTF_8), deviceKey(), binding));
            // Only one signed-in account and approval revision may have chapter copies here.
            File[] old = folder.listFiles(file ->
                    (file.getName().endsWith(".book") && !file.getName().startsWith(grant.scope + "-")) ||
                    (file.getName().endsWith(".part") && !TRANSFERS.containsValue(file)));
            if (old != null) for (File file : old) file.delete();
            return grant;
        }
    }

    Grant current(String token) throws Exception {
        synchronized (LOCK) {
            JSONObject master = exam(token);
            JSONObject state = readReceipt(purpose(token));
            String account = state.getString("account");
            if (!master.getString("account").equals(account)) throw new IOException("Account changed");
            long verified = master.getLong("wall");
            int boot = android.provider.Settings.Global.getInt(context.getContentResolver(),
                    android.provider.Settings.Global.BOOT_COUNT, -1);
            if (!validTime(verified, System.currentTimeMillis(), master.getLong("elapsed"),
                    SystemClock.elapsedRealtime(), boot == master.getInt("boot")))
                throw new IOException("Reconnect to renew exam access");
            int revision = state.getInt("revision");
            return new Grant(account, revision, state.optInt("fileRevision", revision), hash(token), verified);
        }
    }

    static boolean validTime(long start, long now, long startElapsed, long elapsed, boolean sameBoot) {
        if (now < start || now - start >= VALIDITY) return false;
        return !sameBoot || (elapsed >= startElapsed && elapsed - startElapsed < VALIDITY);
    }

    void revoke() {
        synchronized (LOCK) {
            TRANSFERS.clear();
            ticket.delete();
            File[] chapters = folder.listFiles();
            if (chapters != null) for (File file : chapters) file.delete();
        }
    }

    private File file(Grant grant, ShortCaseChapter chapter) {
        return new File(folder, grant.scope + "-" + chapter.id + ".book");
    }

    boolean saved(Grant grant, ShortCaseChapter chapter) {
        return grant != null && file(grant, chapter).isFile();
    }

    boolean remove(Grant grant, ShortCaseChapter chapter) {
        synchronized (LOCK) {
            File file = file(grant, chapter);
            TRANSFERS.remove(file);
            return !file.exists() || file.delete();
        }
    }

    private void require(Grant expected, String token) throws Exception {
        Grant active = current(token);
        if (expected == null || active.revision != expected.revision || !active.scope.equals(expected.scope))
            throw new IOException("Book approval changed");
    }

    interface Progress { void transferred(long read, long total); }

    /** Verify every byte before switching the active file. A failed refresh preserves the old copy. */
    void save(Grant grant, String token, ShortCaseChapter chapter, InputStream source, long size,
              String digest, Progress progress) throws Exception {
        if (size < 1 || size > ShortCaseService.MAX_CHAPTER_BYTES || digest == null || !digest.matches("[a-f0-9]{64}"))
            throw new IOException("Invalid chapter metadata");
        require(grant, token);
        File target = file(grant, chapter);
        File staged;
        synchronized (LOCK) {
            staged = File.createTempFile("transfer-", ".part", folder);
            TRANSFERS.put(target, staged);
        }
        String aad = grant.scope + ":" + chapter.id + ":" + size + ":" + digest;
        byte[] key = MlcCrypto.random(32);
        byte[] block = new byte[BLOCK];
        try {
            SecretKey contentKey = MlcCrypto.aes(key);
            MessageDigest verifier = MessageDigest.getInstance("SHA-256");
            try (FileOutputStream raw = new FileOutputStream(staged);
                 DataOutputStream out = new DataOutputStream(new BufferedOutputStream(raw))) {
                out.writeLong(size);
                out.writeUTF(digest);
                out.write(MlcCrypto.encrypt(key, deviceKey(), aad));
                DataInputStream input = new DataInputStream(source);
                int part = 0;
                for (long read = 0; read < size;) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                    int length = (int) Math.min(BLOCK, size - read);
                    input.readFully(block, 0, length);
                    verifier.update(block, 0, length);
                    byte[] plain = length == BLOCK ? block : Arrays.copyOf(block, length);
                    try { out.write(MlcCrypto.encrypt(plain, contentKey, aad + ":" + part++)); }
                    finally { if (plain != block) MlcCrypto.wipe(plain); }
                    read += length;
                    if (progress != null) progress.transferred(read, size);
                }
                if (input.read() != -1 || !MlcCrypto.hex(verifier.digest()).equals(digest))
                    throw new IOException("Incomplete or altered chapter");
                out.flush();
                raw.getFD().sync();
            }
            synchronized (LOCK) {
                require(grant, token);
                if (!staged.equals(TRANSFERS.get(target))) throw new IOException("Download was superseded");
                if (!staged.renameTo(target)) throw new IOException("Cannot save chapter");
            }
        } finally {
            MlcCrypto.wipe(block);
            MlcCrypto.wipe(key);
            synchronized (LOCK) {
                if (staged.equals(TRANSFERS.get(target))) TRANSFERS.remove(target);
                staged.delete();
            }
        }
    }

    /** Each block is independently authenticated before any of its plaintext reaches the renderer. */
    InputStream open(Grant grant, String token, ShortCaseChapter chapter) throws IOException {
        DataInputStream in = null;
        try {
            synchronized (LOCK) {
                require(grant, token);
                in = new DataInputStream(new BufferedInputStream(new FileInputStream(file(grant, chapter))));
            }
            long size = in.readLong();
            String digest = in.readUTF();
            if (size < 1 || size > ShortCaseService.MAX_CHAPTER_BYTES || !digest.matches("[a-f0-9]{64}"))
                throw new IOException("Unreadable offline chapter");
            String aad = grant.scope + ":" + chapter.id + ":" + size + ":" + digest;
            byte[] wrapped = new byte[32 + ENVELOPE_OVERHEAD];
            in.readFully(wrapped);
            byte[] key = MlcCrypto.decrypt(wrapped, deviceKey(), aad);
            try { return new ChapterInput(in, size, MlcCrypto.aes(key), aad); }
            finally { MlcCrypto.wipe(key); }
        } catch (Exception error) {
            if (in != null) in.close();
            throw new IOException("Cannot open this offline chapter", error);
        }
    }

    private static final class ChapterInput extends InputStream {
        private final DataInputStream in;
        private final String aad;
        private final SecretKey key;
        private int index, offset;
        private long unread;
        private byte[] block = new byte[0];

        ChapterInput(DataInputStream in, long size, SecretKey key, String aad) {
            this.in = in; this.unread = size; this.key = key; this.aad = aad;
        }

        private boolean ready() throws IOException {
            if (offset < block.length) return true;
            if (unread == 0) return false;
            MlcCrypto.wipe(block);
            int length = (int) Math.min(unread, BLOCK);
            byte[] envelope = new byte[length + ENVELOPE_OVERHEAD];
            in.readFully(envelope);
            try { block = MlcCrypto.decrypt(envelope, key, aad + ":" + index++); }
            catch (Exception error) { throw new IOException("Damaged offline chapter", error); }
            offset = 0;
            unread -= length;
            if (unread == 0 && in.read() != -1) throw new IOException("Unexpected offline data");
            return true;
        }

        @Override public int read(byte[] buffer, int off, int len) throws IOException {
            if (len == 0) return 0;
            if (!ready()) return -1;
            int n = Math.min(len, block.length - offset);
            System.arraycopy(block, offset, buffer, off, n);
            offset += n;
            return n;
        }

        @Override public int read() throws IOException { return ready() ? block[offset++] & 255 : -1; }
        @Override public void close() throws IOException { MlcCrypto.wipe(block); in.close(); }
    }
}
