package com.slashpromo.app;

import android.content.Context;
import android.net.Uri;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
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
            Uri url = Uri.parse("https://github.com/hospitalpro26/slashpromo-site/releases/download/")
                    .buildUpon().appendPath(tag).appendPath(filename).build();
            return new Entry(url, pack.getLong("archiveBytes"), digest, pack.getJSONObject("manifest"),
                    new JSONObject().put("tag", tag).put("pack", pack));
        } catch (JSONException error) {
            throw new IllegalStateException("Invalid study catalog", error);
        }
    }
}
