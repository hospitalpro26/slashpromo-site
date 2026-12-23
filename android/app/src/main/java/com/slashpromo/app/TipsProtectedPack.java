package com.slashpromo.app;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.security.MessageDigest;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Only the integrity manifest ships with the app. Keep credentials out of DownloadManager. */
final class TipsProtectedPack {
    private static final String ROOT = "https://app.slashview.workers.dev/material/stations/";
    private static final TipsProtectedPack CHEST = new TipsProtectedPack(
            ToacsCategory.TIPS_CHEST, R.raw.tipschest_metadata, "android-chest-4", 4);
    private static final TipsProtectedPack SKULL = new TipsProtectedPack(
            ToacsCategory.TIPS_SKULL, R.raw.tipsskull_metadata, "android-skull-3", 3);
    private static final TipsProtectedPack SPINE = new TipsProtectedPack(
            ToacsCategory.TIPS_SPINE, R.raw.tipsspine_metadata, "android-spine-3", 3);
    private static final TipsProtectedPack HAND = new TipsProtectedPack(
            ToacsCategory.TIPS_HAND, R.raw.tipshand_metadata, "android-hand-3", 3);
    private static final TipsProtectedPack SCAN = new TipsProtectedPack(
            ToacsCategory.TIPS_SCAN, R.raw.tipsscan_metadata, "android-scan-2", 2);
    private static final TipsProtectedPack INSTRUMENTS = new TipsProtectedPack(
            ToacsCategory.TIPS_INSTRUMENTS, R.raw.tipsinstruments_metadata, "android-instruments-3", 3);

    private static final TipsProtectedPack MISCELLANEOUS = new TipsProtectedPack(
            ToacsCategory.TIPS_MISCELLANEOUS, R.raw.tipsmiscellaneous_metadata, "android-miscellaneous-2", 2);

    final ToacsCategory category;
    private final int resource;
    private final String clientHeader;
    private final int revision;

    TipsProtectedPack(ToacsCategory category, int resource, String clientHeader) {
        this(category, resource, clientHeader, 1);
    }

    private TipsProtectedPack(ToacsCategory category, int resource, String clientHeader, int revision) {
        this.category = category;
        this.resource = resource;
        this.clientHeader = clientHeader;
        this.revision = revision;
    }

    boolean updateAvailable(long installedRevision) {
        return installedRevision > 0 && installedRevision < revision;
    }

    String updateLabel(int installedCount) {
        return category.bundledStationCount > installedCount
                ? "Update to " + category.bundledStationCount + " stations"
                : "Update station content";
    }

    static boolean illustrated(ToacsCategory category) {
        return category != ToacsCategory.TIPS_ECG && forCategory(category) != null;
    }

    static boolean usesModelAnswers(String title) {
        return CHEST.category.tipsTitle().equals(title) || SKULL.category.tipsTitle().equals(title)
                || SPINE.category.tipsTitle().equals(title) || HAND.category.tipsTitle().equals(title)
                || SCAN.category.tipsTitle().equals(title) || INSTRUMENTS.category.tipsTitle().equals(title)
                || MISCELLANEOUS.category.tipsTitle().equals(title);
    }

    static TipsProtectedPack forCategory(ToacsCategory category) {
        if (category == ToacsCategory.TIPS_ECG) return TipsEcgPack.DOWNLOAD;
        if (category == ToacsCategory.TIPS_CHEST) return CHEST;
        if (category == ToacsCategory.TIPS_SKULL) return SKULL;
        if (category == ToacsCategory.TIPS_SPINE) return SPINE;
        if (category == ToacsCategory.TIPS_HAND) return HAND;
        if (category == ToacsCategory.TIPS_SCAN) return SCAN;
        if (category == ToacsCategory.TIPS_INSTRUMENTS) return INSTRUMENTS;
        if (category == ToacsCategory.TIPS_MISCELLANEOUS) return MISCELLANEOUS;
        return null;
    }

    JSONObject metadata(Context context) throws Exception {
        try (InputStream in = context.getResources().openRawResource(resource);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            JSONObject metadata = new JSONObject(out.toString("UTF-8"));
            JSONObject manifest = metadata.getJSONObject("manifest");
            long size = metadata.getLong("archiveBytes");
            if (size <= 0 || size > 256L * 1024 * 1024
                    || !metadata.getString("archiveSha256").matches("[a-f0-9]{64}")
                    || !category.id.equals(manifest.getString("category"))
                    || revision != manifest.getInt("version")
                    || category.bundledStationCount != manifest.getInt("stationCount"))
                throw new IOException("Invalid exam download metadata");
            return metadata;
        }
    }

    synchronized void install(Context context, String token, String installation,
            IntConsumer progress, BooleanSupplier approved) throws Exception {
        if (token == null || !token.matches("[a-f0-9]{64}") || installation == null
                || !installation.matches("[a-f0-9]{64}") || !approved.getAsBoolean())
            throw new SecurityException();
        ToacsPackStore.requireSection(context, category);
        JSONObject meta = metadata(context);
        long length = meta.getLong("archiveBytes");
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        HttpsURLConnection conn = (HttpsURLConnection) new URL(ROOT + category.id).openConnection();
        File file = File.createTempFile(category.id + "-", ".part", context.getCacheDir());
        try {
            conn.setUseCaches(false);
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(45000);
            conn.setRequestProperty("Accept", "application/zip");
            conn.setRequestProperty("Accept-Encoding", "identity");
            conn.setRequestProperty("Authorization", "Bearer " + token);
            conn.setRequestProperty("X-Slashview-Installation", installation);
            conn.setRequestProperty("X-Slashview-Exam", "2");
            conn.setRequestProperty("X-Slashview-Treatment", "1");
            conn.setRequestProperty("X-Slashview", clientHeader);
            int code = conn.getResponseCode();
            if (code == 401 || code == 403) throw new SecurityException();
            if (code != 200 || conn.getContentType() == null
                    || !conn.getContentType().startsWith("application/zip"))
                throw new IOException("Exam download unavailable");
            long bytes = 0;
            try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(file)) {
                byte[] buffer = new byte[32768];
                int n, last = -1;
                while ((n = in.read(buffer)) != -1) {
                    bytes += n;
                    if (bytes > length || Thread.currentThread().isInterrupted())
                        throw new IOException("Exam download interrupted");
                    digest.update(buffer, 0, n);
                    out.write(buffer, 0, n);
                    int percent = (int) (100 * bytes / length);
                    if (percent != last) progress.accept(last = percent);
                }
            }
            if (bytes != length || !meta.getString("archiveSha256").equals(MlcCrypto.hex(digest.digest())))
                throw new IOException("Exam verification failed");
            if (!approved.getAsBoolean()) throw new SecurityException();
            synchronized (ToacsDownloadController.class) {
                new ToacsPackInstaller(new ToacsPackStore(context))
                        .install(category, file, meta.getJSONObject("manifest"));
            }
        } finally {
            conn.disconnect();
            file.delete();
        }
    }
}
