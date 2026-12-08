package com.slashpromo.app;

import android.util.AtomicFile;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Exact region text stays beside the account's approved book in its private, non-backed-up folder. */
final class DavidsonTextCache {
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final String DIRECTORY = "endocrine-text-v1";
    private final AtomicFile file;
    private final File source, index;
    private final String key;

    DavidsonTextCache(File directory, String metadata, String section, String mapping) throws Exception {
        source = new File(directory, "original.pdf");
        index = new File(directory, "study.db");
        key = digest("v1\n" + DavidsonEndocrinology.PDF_HASH + "\n" + metadata + "\n" + section + "\n" + mapping
                + "\n" + source.length() + ":" + source.lastModified() + "\n" + index.length() + ":" + index.lastModified());
        file = new AtomicFile(new File(new File(directory, DIRECTORY), digest(section) + ".json"));
    }

    List<String> read(int count) throws Exception {
        DavidsonPdfText.check();
        // Removing/replacing the downloaded book must never leave a stand-alone readable cache.
        if (!source.isFile() || !index.isFile()) return null;
        try (FileInputStream in = file.openRead()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) != -1;) {
                DavidsonPdfText.check();
                if (out.size() + n > MAX_BYTES) return null;
                out.write(buffer, 0, n);
            }
            JSONObject stored = new JSONObject(out.toString("UTF-8"));
            String body = stored.getString("body");
            if (!key.equals(stored.getString("key")) || !digest(body).equals(stored.getString("sha256"))) return null;
            JSONArray rows = new JSONArray(body);
            if (rows.length() != count) return null;
            ArrayList<String> result = new ArrayList<>();
            for (int i = 0; i < rows.length(); i++) {
                String value = rows.getString(i);
                if (value.trim().isEmpty()) return null;
                result.add(value);
            }
            DavidsonPdfText.check();
            return result;
        } catch (java.io.InterruptedIOException cancelled) { throw cancelled; }
        catch (Exception staleOrUnavailable) { return null; }
    }

    void write(List<String> text) throws Exception {
        DavidsonPdfText.check();
        String body = new JSONArray(text).toString();
        byte[] bytes = new JSONObject().put("key", key).put("sha256", digest(body)).put("body", body)
                .toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES) return;
        FileOutputStream out = null;
        try {
            out = file.startWrite();
            DavidsonPdfText.check();
            out.write(bytes);
            DavidsonPdfText.check();
            file.finishWrite(out);
            out = null;
        } catch (IOException unavailable) {
            // Storage pressure may prevent caching, but must not discard text already extracted.
            if (out != null) { file.failWrite(out); out = null; }
            DavidsonPdfText.check();
        } finally { if (out != null) file.failWrite(out); }
    }

    /** Remove only this reader's flat cache when its source book is discarded or replaced. */
    static void discard(File directory) {
        File cache = new File(directory, DIRECTORY);
        try {
            File expected = new File(directory.getCanonicalFile(), DIRECTORY);
            if (!cache.getCanonicalFile().equals(expected)) {
                // Unlink a substituted cache-directory link; never traverse its target.
                cache.delete();
                return;
            }
            File[] entries = cache.listFiles();
            if (entries == null) return;
            for (File entry : entries) {
                if (!entry.getName().matches("[a-f0-9]{64}\\.json(?:\\.(?:bak|new))?")) continue;
                // Unknown directories are deliberately retained, including ones with a cache-like name.
                // Deleting a file symlink unlinks the entry; it does not delete its target.
                if (!entry.isDirectory() && entry.getParentFile().getCanonicalFile().equals(expected)) entry.delete();
            }
            // Succeeds only if no unrelated entries remain.
            cache.delete();
        } catch (IOException | SecurityException unavailable) {
            // Cleanup remains best effort, as it is for the original PDF and index.
        }
    }

    static String digest(String value) throws Exception {
        byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder result = new StringBuilder();
        for (byte b : bytes) result.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
        return result.toString();
    }
}
