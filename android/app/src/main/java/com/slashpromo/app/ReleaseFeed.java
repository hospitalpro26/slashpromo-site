package com.slashpromo.app;

import java.io.IOException;
import org.json.JSONArray;
import org.json.JSONObject;

/** Public release metadata only. No account token, credentials or executable code. */
final class ReleaseFeed {
    static final String ASSET = "https://github.com/hospitalpro26/slashpromo-site/releases/latest/download/slashview-update.json";
    static final String API = "https://api.github.com/repos/hospitalpro26/slashpromo-site/releases/latest";
    private static final String PREFIX = "https://github.com/hospitalpro26/slashpromo-site/releases/download/";
    private static final long MAX_APK = 150L * 1024 * 1024;

    interface Source { JSONObject read(String url) throws Exception; }

    static final class Unavailable extends IOException {
        Unavailable(Exception primary, Exception fallback) {
            super("Both official release sources are unavailable", fallback);
            addSuppressed(primary);
        }
    }

    static JSONObject latest(Source source) throws Exception {
        return latest(source, 0L);
    }

    static JSONObject latest(Source source, long installedVersion) throws Exception {
        JSONObject asset;
        try { asset = validate(source.read(ASSET)); }
        catch (Exception primary) {
            try { return validate(source.read(API)); }
            catch (Exception fallback) { throw new Unavailable(primary, fallback); }
        }
        // The stable asset redirect can still point to the prior release after publication.
        // Keep the single-request path whenever it already offers a verified upgrade.
        long assetVersion = version(asset);
        if (assetVersion > installedVersion) return asset;
        try {
            JSONObject direct = validate(source.read(API));
            return version(direct) > assetVersion ? direct : asset;
        } catch (Exception unavailable) {
            // A rate limit or invalid secondary response must not displace a valid asset.
            return asset;
        }
    }

    private static long version(JSONObject verified) throws Exception {
        return Long.parseLong(verified.getString("tag_name").substring("android-".length()));
    }

    static JSONObject validate(JSONObject release) throws Exception {
        if (release == null || !Boolean.FALSE.equals(release.opt("draft"))
                || !Boolean.FALSE.equals(release.opt("prerelease")))
            throw new IOException("Release is not published and stable");
        String tag = release.getString("tag_name");
        if (!tag.matches("android-[1-9][0-9]{0,9}"))
            throw new IOException("Unknown release tag");
        JSONArray assets = release.getJSONArray("assets");
        JSONObject approved = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            if (!"slashpromo-release.apk".equals(asset.optString("name"))) continue;
            long size = asset.optLong("size", -1);
            if (approved != null || !"uploaded".equals(asset.optString("state"))
                    || !asset.optString("browser_download_url").equals(PREFIX + tag + "/slashpromo-release.apk")
                    || !asset.optString("digest").matches("sha256:[a-f0-9]{64}")
                    || size <= 0 || size > MAX_APK)
                throw new IOException("Invalid signed release metadata");
            approved = asset;
        }
        if (approved == null) throw new IOException("No verified APK in release");
        // UpdateActivity.verify still checks the actual APK hash, package, signing certificate
        // and strictly increasing Android version before storing or installing any download.
        return release;
    }

    private ReleaseFeed() {}
}
