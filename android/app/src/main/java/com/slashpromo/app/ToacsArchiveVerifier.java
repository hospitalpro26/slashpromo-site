package com.slashpromo.app;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.security.MessageDigest;

/** Copies a completed download into private storage, enforcing trusted metadata.
 * Caller must authenticate the catalog and serialize operations per category.
 */
final class ToacsArchiveVerifier {
    private static final long MAX_BYTES = 256L * 1024 * 1024;
    private ToacsArchiveVerifier() {}

    static void copyVerified(InputStream source, File destination, long expectedBytes,
                             String expectedSha256) throws Exception {
        if (expectedBytes <= 0 || expectedBytes > MAX_BYTES || expectedSha256 == null
                || !expectedSha256.matches("[a-fA-F0-9]{64}"))
            throw new IOException("Invalid trusted archive metadata");
        File parent = destination.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create private storage");
        if (destination.exists()) throw new IOException("Existing archive must be reconciled first");
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        long total = 0;
        boolean verified = false;
        try {
            try (FileOutputStream out = new FileOutputStream(destination)) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = source.read(buffer)) != -1) {
                    total += count;
                    if (total > expectedBytes) throw new IOException("Archive exceeds expected size");
                    digest.update(buffer, 0, count);
                    out.write(buffer, 0, count);
                }
                StringBuilder hex = new StringBuilder();
                for (byte value : digest.digest())
                    hex.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
                if (total != expectedBytes || !expectedSha256.equalsIgnoreCase(hex.toString()))
                    throw new IOException("Archive integrity mismatch");
                out.getFD().sync();
            }
            verified = true;
        } finally {
            if (!verified && destination.exists() && !destination.delete())
                throw new IOException("Cannot remove failed archive copy");
        }
    }
}
