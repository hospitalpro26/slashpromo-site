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
        this(new File(context.getFilesDir(), "toacs-packs"));
    }

    ToacsPackStore(File root) {
        this.root = root;
    }

    org.json.JSONObject readInstalledManifest(ToacsCategory category) {
        if (!hasInstalledFiles(category)) return null;
        try (InputStream in = new FileInputStream(installedManifest(category));
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (out.size() + count > 512000) return null;
                out.write(buffer, 0, count);
            }
            return new org.json.JSONObject(out.toString("UTF-8"));
        } catch (IOException | org.json.JSONException error) {
            return null;
        }
    }

    long installedRevision(ToacsCategory category) {
        org.json.JSONObject manifest = readInstalledManifest(category);
        return manifest == null ? 0 : manifest.optLong("version");
    }

    int installedStationCount(ToacsCategory category) {
        org.json.JSONObject manifest = readInstalledManifest(category);
        return manifest == null ? 0 : manifest.optInt("stationCount");
    }

    boolean updateAvailable(ToacsCategory category, ToacsCatalog.Entry entry) {
        return entry != null && hasInstalledFiles(category)
                && entry.manifest.optLong("version") >= installedRevision(category)
                && !matchesInstalled(category, entry);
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

    boolean matchesInstalled(ToacsCategory category, ToacsCatalog.Entry entry) {
        if (!hasInstalledFiles(category)) return false;
        try (InputStream in = new FileInputStream(installedManifest(category));
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (out.size() + count > 512000) return false;
                out.write(buffer, 0, count);
            }
            org.json.JSONObject current = new org.json.JSONObject(out.toString("UTF-8"));
            org.json.JSONObject currentHashes = current.getJSONObject("sha256");
            org.json.JSONObject expected = entry.manifest.getJSONObject("sha256");
            if (currentHashes.length() != expected.length()) return false;
            java.util.Iterator<String> paths = expected.keys();
            while (paths.hasNext()) {
                String path = paths.next();
                if (!expected.getString(path).equals(currentHashes.optString(path))) return false;
            }
            return true;
        } catch (IOException | org.json.JSONException error) {
            return false;
        }
    }

    InputStream openStations(ToacsCategory category) throws IOException {
        return openInstalledFile(category, category.stationFileName());
    }

    InputStream openImage(ToacsCategory category, String relativePath) throws IOException {
        if (!category.acceptsImage(relativePath)) {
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
