package com.slashpromo.app;

import android.content.Context;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/** Private storage layout for independently installed TOACS packs.
 * The future installer must validate a complete pack before publishing it.
 * This class never starts a download or changes existing study data.
 */
final class ToacsPackStore {
    private final File root;

    ToacsPackStore(Context context) {
        root = new File(context.getFilesDir(), "toacs-packs");
    }

    File installedDirectory(ToacsCategory category) {
        return new File(new File(root, category.id), "installed");
    }

    File stagingDirectory(ToacsCategory category) {
        return new File(new File(root, category.id), "staging");
    }

    File partialArchive(ToacsCategory category) {
        return new File(new File(root, category.id), "download.part");
    }

    File installedManifest(ToacsCategory category) {
        return new File(installedDirectory(category), "manifest.json");
    }

    // Presence alone is not proof of integrity. Installer owns verification.
    boolean hasInstalledFiles(ToacsCategory category) {
        return installedManifest(category).isFile()
                && new File(installedDirectory(category), category.stationFileName()).isFile();
    }

    InputStream openStations(ToacsCategory category) throws IOException {
        return openInstalledFile(category, category.stationFileName());
    }

    InputStream openImage(ToacsCategory category, String relativePath) throws IOException {
        if ((category != ToacsCategory.ECG && category != ToacsCategory.XRAY)
                || relativePath == null
                || !relativePath.matches(category.id + "/[a-zA-Z0-9_-]+[.](png|jpg|webp)")) {
            throw new IOException("Invalid clinical image path");
        }
        return openInstalledFile(category, relativePath);
    }

    private InputStream openInstalledFile(ToacsCategory category, String relativePath) throws IOException {
        File directory = installedDirectory(category).getCanonicalFile();
        File file = new File(directory, relativePath).getCanonicalFile();
        if (!file.getPath().startsWith(directory.getPath() + File.separator) || !file.isFile()) {
            throw new IOException("Pack file unavailable");
        }
        return new FileInputStream(file);
    }
}
