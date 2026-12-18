package com.slashpromo.app;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** Run off the UI thread. All callers must serialize reader/cache changes with
 * installation. The catalog must authenticate the manifest before calling.
 */
final class ToacsPackInstaller {
    private final ToacsPackStore store;

    ToacsPackInstaller(ToacsPackStore store) {
        this.store = store;
    }

    private File backup(ToacsCategory category) {
        return new File(store.installedDirectory(category).getParentFile(), "previous");
    }

    synchronized void recover(ToacsCategory category) throws IOException {
        File installed = store.installedDirectory(category);
        File previous = backup(category);
        if (!installed.exists() && previous.exists() && !previous.renameTo(installed))
            throw new IOException("Cannot restore previous pack");
        // Keep the previous version until the next validated installation.
        // Do not erase staging or partial downloads during ordinary startup.
    }

    synchronized void install(ToacsCategory category, File archive, JSONObject trustedManifest) throws Exception {
        store.requireInstallAccess(category);
        recover(category);
        if (store.hasInstalledFiles(category)
                && trustedManifest.optLong("version") < store.installedRevision(category))
            throw new IOException("Cannot replace newer installed material with an older pack");
        File installed = store.installedDirectory(category);
        File staging = store.stagingDirectory(category);
        File previous = backup(category);
        deleteTree(staging);
        boolean promoted = false;
        try {
            ToacsPackExtractor.extract(archive, staging, category);
            ToacsPackValidator.validate(staging, category, trustedManifest);
            try (FileOutputStream out = new FileOutputStream(new File(staging, "manifest.json"))) {
                out.write(trustedManifest.toString().getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
            }
            store.requireInstallAccess(category);
            deleteTree(previous);
            if (installed.exists() && !installed.renameTo(previous))
                throw new IOException("Cannot retain previous pack");
            if (!staging.renameTo(installed)) {
                recover(category);
                throw new IOException("Cannot publish validated pack");
            }
            promoted = true;
        } finally {
            if (!promoted) {
                recover(category);
                deleteTree(staging);
            }
        }
        // Caller reconciles the download job and archive after success.
        // No user notes, bookmarks, preferences or book files are touched.
    }

    void remove(ToacsCategory category) throws IOException {
        synchronized (ToacsDownloadController.class) {
            File installed = store.installedDirectory(category);
            File removed = new File(installed.getParentFile(), "removed");
            deleteTree(removed);
            deleteTree(backup(category));
            deleteTree(store.stagingDirectory(category));
            deleteTree(store.partialArchive(category));
            if (installed.exists() && !installed.renameTo(removed))
                throw new IOException("Cannot remove installed pack");
            deleteTree(removed);
        }
    }

    private static void deleteTree(File file) throws IOException {
        if (!file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children == null) throw new IOException("Cannot inspect pack directory");
            for (File child : children) {
                if (!child.getCanonicalFile().getParentFile().equals(file.getCanonicalFile()))
                    throw new IOException("Unsafe pack directory");
                deleteTree(child);
            }
        }
        if (!file.delete()) throw new IOException("Cannot clean pack directory");
    }
}
