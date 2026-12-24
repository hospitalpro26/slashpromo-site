package com.slashpromo.app;

import android.content.Context;
import android.net.Uri;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** APK-signed metadata pins each download to an immutable release asset. */
final class ToacsCatalog {
    private final JSONObject catalog;

    ToacsCatalog(Context context) {
        try (InputStream in = context.getResources().openRawResource(R.raw.toacs_catalog);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            catalog = new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
        } catch (IOException | JSONException error) {
            throw new IllegalStateException("Cannot read study catalog", error);
        }
    }

    private ToacsCatalog(JSONObject catalog) {
        this.catalog = catalog;
    }

    static ToacsCatalog fetchLatest() throws Exception {
        String root = "https://api.github.com/repos/hospitalpro26/slashpromo-site/releases?per_page=30";
        // Android builds also occupy release slots. Follow older pages when a page has no study release.
        java.util.List<JSONObject> studyReleases = new java.util.ArrayList<>();
        for (int page = 1; page <= 5 && studyReleases.isEmpty(); page++) {
            String address = page == 1 ? root : root + "&page=" + page;
            JSONArray releases = new JSONArray(new String(fetch(address, 2_000_000), StandardCharsets.UTF_8));
            for (int i = 0; i < releases.length(); i++) {
                JSONObject release = releases.getJSONObject(i);
                String tag = release.optString("tag_name");
                if (tag.matches("study-packs-[a-f0-9]{24}") && !release.optBoolean("draft")
                        && release.optBoolean("prerelease")) {
                    studyReleases.add(release);
                }
            }
            if (releases.length() < 30) break;
        }
        studyReleases.sort(java.util.Comparator.comparing(
                (JSONObject release) -> release.optString("published_at")).reversed());
        for (JSONObject release : studyReleases) {
            String tag = release.optString("tag_name");
            JSONArray assets = release.getJSONArray("assets");
            for (int j = 0; j < assets.length(); j++) {
                JSONObject asset = assets.getJSONObject(j);
                if (!"catalog.json".equals(asset.optString("name"))) continue;
                byte[] data = fetch("https://github.com/hospitalpro26/slashpromo-site/releases/download/"
                        + tag + "/catalog.json", 512_000);
                StringBuilder digest = new StringBuilder("sha256:");
                for (byte value : MessageDigest.getInstance("SHA-256").digest(data))
                    digest.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
                JSONObject catalog = new JSONObject(new String(data, StandardCharsets.UTF_8));
                if (!digest.toString().equals(asset.optString("digest")) || !tag.equals(catalog.optString("tag")))
                    throw new IOException("Study catalog verification failed");
                JSONObject packs = catalog.getJSONObject("packs");
                for (ToacsCategory category : ToacsCategory.values()) {
                    if (packs.has(category.id)) readEntry(category, tag, packs.getJSONObject(category.id));
                }
                return new ToacsCatalog(catalog);
            }
        }
        throw new IOException("No published study catalog found");
    }

    private static byte[] fetch(String address, int limit) throws IOException {
        URL url = new URL(address);
        for (int hop = 0; hop < 4; hop++) {
            if (!"https".equals(url.getProtocol()) || url.getUserInfo() != null
                    || !java.util.Arrays.asList("api.github.com", "github.com",
                            "release-assets.githubusercontent.com", "objects.githubusercontent.com")
                            .contains(url.getHost())) throw new IOException("Unexpected study catalog host");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setUseCaches(false);
            connection.setRequestProperty("Cache-Control", "no-cache");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(15000);
            connection.setInstanceFollowRedirects(false);
            try {
                int response = connection.getResponseCode();
                if (response >= 300 && response < 400) {
                    String location = connection.getHeaderField("Location");
                    if (location == null) throw new IOException("Missing redirect");
                    url = new URL(url, location);
                    continue;
                }
                if (response != 200) throw new IOException("Study catalog HTTP " + response);
                try (InputStream in = connection.getInputStream();
                     ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                    byte[] buffer = new byte[4096];
                    int count;
                    while ((count = in.read(buffer)) != -1) {
                        if (out.size() + count > limit) throw new IOException("Study catalog exceeds limit");
                        out.write(buffer, 0, count);
                    }
                    return out.toByteArray();
                }
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Too many study catalog redirects");
    }

    /** A refresh never falls back to the APK or downgrades a newer installed pack. */
    static ToacsCatalog forRefresh(Context context, ToacsCategory category) throws Exception {
        ToacsPackStore.requireSection(context, category);
        ToacsCatalog result = fetchLatest();
        Entry latest = result.entry(category);
        Entry bundled = new ToacsCatalog(context).entry(category);
        long minimum = Math.max(new ToacsPackStore(context).installedRevision(category),
                bundled == null ? 0 : bundled.manifest.getLong("version"));
        if (latest == null || latest.manifest.getLong("version") < minimum)
            throw new IOException("Compatible study update unavailable");
        ToacsPackStore.requireSection(context, category);
        return result;
    }

    // Run on the worker. An intact manifest can outlive a damaged station file or image.
    static boolean verifiedOfflineCopy(ToacsPackStore store, ToacsCategory category, Entry expected) {
        if (expected == null || !store.matchesInstalled(category, expected)) return false;
        try {
            ToacsPackValidator.validate(store.installedDirectory(category), category, expected.manifest);
            return true;
        } catch (Exception damaged) {
            return false;
        }
    }

    boolean hasUnsupportedPacks() {
        JSONObject packs = catalog.optJSONObject("packs");
        if (packs == null) return false;
        java.util.Iterator<String> keys = packs.keys();
        while (keys.hasNext()) {
            try {
                ToacsCategory.fromId(keys.next());
            } catch (IllegalArgumentException unknownCategory) {
                return true;
            }
        }
        return false;
    }

    boolean includesSupportedPacksFrom(ToacsCatalog baseline) {
        for (ToacsCategory category : ToacsCategory.values()) {
            Entry bundled = baseline.entry(category);
            if (bundled == null) continue;
            Entry online = entry(category);
            if (online == null || online.manifest.optLong("version") < bundled.manifest.optLong("version"))
                return false;
        }
        return true;
    }

    long newestRevision() {
        JSONObject packs = catalog.optJSONObject("packs");
        long newest = 0;
        if (packs != null) {
            java.util.Iterator<String> keys = packs.keys();
            while (keys.hasNext()) {
                JSONObject pack = packs.optJSONObject(keys.next());
                JSONObject manifest = pack == null ? null : pack.optJSONObject("manifest");
                if (manifest != null) newest = Math.max(newest, manifest.optLong("version"));
            }
        }
        return newest;
    }

    static final class Entry {
        final Uri url;
        final long bytes;
        final String digest;
        final JSONObject manifest;
        final JSONObject metadata;

        Entry(Uri url, long bytes, String digest, JSONObject manifest, JSONObject metadata) {
            this.url = url;
            this.bytes = bytes;
            this.digest = digest;
            this.manifest = manifest;
            this.metadata = metadata;
        }
    }

    Entry entry(ToacsCategory category) {
        JSONObject packs = catalog.optJSONObject("packs");
        JSONObject pack = packs == null ? null : packs.optJSONObject(category.id);
        if (pack == null) return null;
        return readEntry(category, catalog.optString("tag"), pack);
    }

    static Entry readEntry(ToacsCategory category, String tag, JSONObject pack) {
        try {
            String digest = pack.getString("archiveSha256");
            String filename = pack.getString("filename");
            if (!tag.matches("study-packs-[a-f0-9]{24}") || !digest.matches("[a-f0-9]{64}")
                    || !filename.equals("toacs-" + category.id + "-" + digest + ".zip"))
                throw new IllegalStateException("Invalid study asset metadata");
            long bytes = pack.getLong("archiveBytes");
            JSONObject manifest = pack.getJSONObject("manifest");
            if (bytes <= 0 || bytes > 256L * 1024 * 1024 || !category.id.equals(manifest.getString("category"))
                    || manifest.getInt("schemaVersion") != 1 || manifest.getLong("version") < 1)
                throw new IllegalStateException("Invalid study manifest");
            Uri url = Uri.parse("https://github.com/hospitalpro26/slashpromo-site/releases/download/")
                    .buildUpon().appendPath(tag).appendPath(filename).build();
            return new Entry(url, bytes, digest, manifest,
                    new JSONObject().put("tag", tag).put("pack", pack));
        } catch (JSONException error) {
            throw new IllegalStateException("Invalid study catalog", error);
        }
    }
}
