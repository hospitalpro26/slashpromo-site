package com.slashpromo.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Only public verification data. Neither credentials nor edition choices go to this host. */
final class StudyRefresh {
    private static final String FEED =
            "https://raw.githubusercontent.com/hospitalpro26/slashpromo-site/main/android/study/refresh-v1.json";
    static final int MRCP_LIMIT = 8 * 1024 * 1024, QUIZ_LIMIT = 1024 * 1024;
    private static final int MAGIC = 0x53565131; // SVQ1 inside the existing account-bound encryption.
    private static final int HEADER = 4 + 8 + 32;
    private StudyRefresh() {}

    static JSONObject fetch() throws Exception {
        HttpsURLConnection c = (HttpsURLConnection)new URL(FEED).openConnection();
        try {
            c.setUseCaches(false);
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            c.setRequestProperty("Cache-Control", "no-cache");
            if (c.getResponseCode() != 200) throw new IOException("Study feed unavailable");
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    if (out.size() + n > 512000 || Thread.currentThread().isInterrupted())
                        throw new IOException("Study feed unavailable");
                    out.write(buffer, 0, n);
                }
                JSONObject feed = new JSONObject(out.toString("UTF-8"));
                if (feed.getInt("schema") != 1) throw new IOException("Unknown study feed format");
                return feed;
            }
        } finally { c.disconnect(); }
    }

    /** A compatible revision keeps question IDs, answer positions and counts stable. */
    static final class Pin {
        final long revision;
        final int bytes;
        final String digest;
        Pin(int bytes, String digest) { this(1, bytes, digest); }
        private Pin(long revision, int bytes, String digest) {
            this.revision = revision;
            this.bytes = bytes;
            this.digest = digest;
        }

        Pin select(JSONObject entry, int limit) throws Exception {
            long next = entry.getLong("revision"), size = entry.getLong("bytes");
            String sha = entry.getString("sha256");
            if (next < revision || size < 1 || size > limit || !sha.matches("[a-f0-9]{64}")
                    || (next == revision && (size != bytes || !sha.equals(digest))))
                throw new IOException("Incompatible study revision");
            return new Pin(next, (int)size, sha);
        }

        Pin latest(String key, int limit, boolean refreshing) throws Exception {
            JSONObject feed;
            try { feed = fetch(); }
            catch (IOException offline) {
                // A first download can still verify the bundled edition during a feed outage.
                if (refreshing || Thread.currentThread().isInterrupted()) throw offline;
                return this;
            }
            return select(feed.getJSONObject("questions").getJSONObject(key), limit);
        }

        void verify(byte[] data) throws Exception {
            if (data.length != bytes || !digest.equals(MlcCrypto.hex(MessageDigest.getInstance("SHA-256").digest(data))))
                throw new IOException("Incomplete or unexpected question bank");
        }

        // Only encrypted by the existing device-and-account-specific key. Legacy files remain readable.
        byte[] record(byte[] data) throws Exception {
            verify(data);
            if (revision == 1) return data;
            return ByteBuffer.allocate(HEADER + data.length).putInt(MAGIC).putLong(revision)
                    .put(MessageDigest.getInstance("SHA-256").digest(data)).put(data).array();
        }

        static long revisionOf(byte[] decrypted) {
            return decrypted.length > HEADER && ByteBuffer.wrap(decrypted).getInt() == MAGIC
                    ? ByteBuffer.wrap(decrypted).getLong(4) : 1;
        }

        void checkReplacement(byte[] decrypted) throws IOException {
            long previous = revisionOf(decrypted);
            if (previous > revision || (previous == revision && revision > 1
                    && !digest.equals(MlcCrypto.hex(Arrays.copyOfRange(decrypted, 12, HEADER)))))
                throw new IOException("Outdated or conflicting study revision");
        }

        static Pin saved(byte[] decrypted, Pin bundled) throws IOException {
            long version = revisionOf(decrypted);
            if (version == 1) return bundled;
            if (version < 2) throw new IOException("Invalid study revision");
            return new Pin(version, decrypted.length - HEADER, MlcCrypto.hex(Arrays.copyOfRange(decrypted, 12, HEADER)));
        }

        byte[] content(byte[] decrypted) {
            return revision == 1 ? decrypted : Arrays.copyOfRange(decrypted, HEADER, decrypted.length);
        }
    }
}
