package com.slashpromo.app;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReleaseFeedTest {
    private static JSONObject release() throws Exception {
        return new JSONObject().put("tag_name","android-111").put("draft",false).put("prerelease",false)
                .put("name","Slashview 0.27.2").put("assets",new JSONArray().put(new JSONObject()
                        .put("name","slashpromo-release.apk").put("state","uploaded").put("size",1234)
                        .put("digest","sha256:"+"a".repeat(64))
                        .put("browser_download_url","https://github.com/hospitalpro26/slashpromo-site/releases/download/android-111/slashpromo-release.apk")));
    }

    @Test public void validAssetAvoidsRateLimitedApiEntirely() throws Exception {
        List<String> visited = new ArrayList<>();
        JSONObject result = ReleaseFeed.latest(url -> {
            visited.add(url);
            if (ReleaseFeed.API.equals(url)) throw new IOException("HTTP 403");
            return release();
        });
        assertEquals(111,UpdateActivity.releaseCode(result));
        assertEquals(Arrays.asList(ReleaseFeed.ASSET),visited);
    }

    @Test public void olderReleaseWithoutAssetCanUseRest() throws Exception {
        List<String> visited = new ArrayList<>();
        JSONObject result = ReleaseFeed.latest(url -> {
            visited.add(url);
            if (ReleaseFeed.ASSET.equals(url)) throw new IOException("HTTP 404");
            return release();
        });
        assertEquals(111,UpdateActivity.releaseCode(result));
        assertEquals(Arrays.asList(ReleaseFeed.ASSET,ReleaseFeed.API),visited);
    }

    @Test public void invalidMetadataCannotAdvertiseAnUntrustedDownload() throws Exception {
        for (String field : new String[]{"digest","browser_download_url","state","size"}) {
            JSONObject bad = release();
            bad.getJSONArray("assets").getJSONObject(0).put(field,"invalid");
            try {
                ReleaseFeed.latest(url -> bad);
                fail("Accepted invalid " + field);
            } catch (ReleaseFeed.Unavailable expected) { }
        }
        JSONObject draft = release().put("draft",true);
        try { ReleaseFeed.latest(url -> draft); fail("Accepted draft"); }
        catch (ReleaseFeed.Unavailable expected) { }
        JSONObject prerelease = release().put("prerelease",true);
        try { ReleaseFeed.latest(url -> prerelease); fail("Accepted prerelease"); }
        catch (ReleaseFeed.Unavailable expected) { }
    }

    @Test public void bothBlockedSourcesReportUnavailableNotUpToDate() throws Exception {
        List<String> visited = new ArrayList<>();
        try {
            ReleaseFeed.latest(url -> { visited.add(url); throw new IOException("HTTP 403"); });
            fail("Expected unavailable");
        } catch (ReleaseFeed.Unavailable expected) {
            assertEquals("HTTP 403",expected.getCause().getMessage());
            assertEquals(1,expected.getSuppressed().length);
        }
        assertEquals(Arrays.asList(ReleaseFeed.ASSET,ReleaseFeed.API),visited);
    }

    @Test public void badAssetFallsBackToValidatedRestResponse() throws Exception {
        JSONObject bad = release();
        bad.getJSONArray("assets").getJSONObject(0).put("browser_download_url","https://example.org/unsigned.apk");
        JSONObject result = ReleaseFeed.latest(url -> ReleaseFeed.ASSET.equals(url) ? bad : release());
        assertEquals(111,UpdateActivity.releaseCode(result));
    }

    private static JSONObject build(int code) throws Exception {
        JSONObject item = release().put("tag_name", "android-" + code);
        JSONObject apk = item.getJSONArray("assets").getJSONObject(0);
        apk.put("browser_download_url", apk.getString("browser_download_url")
                .replace("android-111", "android-" + code));
        return item;
    }

    @Test public void staleAssetChecksValidatedRestWhenEqualOrOlderThanInstalled() throws Exception {
        for (int cached : new int[] {203, 204}) {
            List<String> visited = new ArrayList<>();
            JSONObject result = ReleaseFeed.latest(url -> {
                visited.add(url);
                return build(ReleaseFeed.ASSET.equals(url) ? cached : 205);
            }, 204);
            assertEquals(205, UpdateActivity.releaseCode(result));
            assertEquals(Arrays.asList(ReleaseFeed.ASSET, ReleaseFeed.API), visited);
        }
    }

    @Test public void alreadyNewerAssetKeepsSingleRequestPath() throws Exception {
        List<String> visited = new ArrayList<>();
        JSONObject result = ReleaseFeed.latest(url -> { visited.add(url); return build(205); }, 204);
        assertEquals(205, UpdateActivity.releaseCode(result));
        assertEquals(Arrays.asList(ReleaseFeed.ASSET), visited);
    }

    @Test public void invalidOlderOrRateLimitedSecondaryCannotOverrideValidPrimary() throws Exception {
        JSONObject cached = build(204);
        JSONObject unsafe = build(205);
        unsafe.getJSONArray("assets").getJSONObject(0).put("browser_download_url","https://example.org/unsigned.apk");
        for (JSONObject fallback : new JSONObject[]{build(203), unsafe, build(205).put("prerelease",true), null}) {
            JSONObject result = ReleaseFeed.latest(url -> {
                if (ReleaseFeed.ASSET.equals(url)) return cached;
                if (fallback == null) throw new IOException("HTTP 403");
                return fallback;
            }, 204);
            assertSame(cached, result);
        }
    }
}
