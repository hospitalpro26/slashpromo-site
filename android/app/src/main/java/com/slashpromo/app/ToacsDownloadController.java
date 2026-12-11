package com.slashpromo.app;

import android.app.DownloadManager;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import java.io.IOException;

/** Explicitly enqueues one selected category. Catalog caller must authenticate
 * metadata and verify archive digest before passing bytes to the installer.
 * No constructor or status query starts a download.
 */
final class ToacsDownloadController {
    private final DownloadManager manager;
    private final Context app;
    private final ToacsDownloadState state;

    ToacsDownloadController(Context context) {
        app = context.getApplicationContext();
        manager = (DownloadManager) app.getSystemService(Context.DOWNLOAD_SERVICE);
        state = new ToacsDownloadState(app);
    }

    static final class Progress {
        final int status;
        final long received, total;
        Progress(int status, long received, long total) {
            this.status = status;
            this.received = received;
            this.total = total;
        }
    }

    long enqueueSelected(Context context, ToacsCategory category, ToacsCatalog.Entry entry,
                         boolean wifiOnly) throws IOException {
        synchronized (ToacsDownloadController.class) {
            ExamAccess.requireApproved(app);
            if (category.isTips() && !TipsAccess.approved(context))
                throw new IOException("TOACS at Your Tips owner approval is required");
            Uri archive = entry.url;
            if (archive == null || !"https".equalsIgnoreCase(archive.getScheme())
                    || archive.getHost() == null || archive.getUserInfo() != null)
                throw new IOException("Invalid HTTPS archive URL");
            long existing = state.jobId(category);
            if (existing >= 0) throw new IOException("Existing category job must be reconciled first");
            DownloadManager.Request request = new DownloadManager.Request(archive);
            request.setTitle("Slashview: " + category.title);
            request.setDescription("TOACS category download");
            request.setAllowedOverRoaming(false);
            if (wifiOnly) request.setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI);
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS,
                    "toacs-" + category.id + "-" + java.util.UUID.randomUUID() + ".zip");
            long id = manager.enqueue(request);
            if (id < 0) throw new IOException("Download could not be queued");
            if (!state.recordJob(category, id, entry)) {
                manager.remove(id);
                throw new IOException("Cannot save download reference");
            }
            return id;
        }
    }

    Progress progress(ToacsCategory category) {
        long id = state.jobId(category);
        if (id < 0) return new Progress(0, 0, -1);
        try (Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(id))) {
            if (cursor == null || !cursor.moveToFirst()) return new Progress(0, 0, -1);
            return new Progress(cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                    cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                    cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)));
        }
    }

    // Caller must close descriptor and verify the trusted archive size/hash.
    android.os.ParcelFileDescriptor openCompleted(ToacsCategory category) throws IOException {
        synchronized (ToacsDownloadController.class) {
            ExamAccess.requireApproved(app);
            if (category.isTips() && !TipsAccess.approved(app))
                throw new IOException("TOACS at Your Tips owner approval is required");
            long id = state.jobId(category);
            if (id < 0 || progress(category).status != DownloadManager.STATUS_SUCCESSFUL)
                throw new IOException("Category download is not complete");
            return manager.openDownloadedFile(id);
        }
    }

    // Invoke only on explicit cancellation, or after successful verified installation.
    boolean discardJob(ToacsCategory category, long expectedId) {
        synchronized (ToacsDownloadController.class) {
            if (expectedId < 0 || state.jobId(category) != expectedId) return false;
            manager.remove(expectedId);
            return state.clearJob(category, expectedId);
        }
    }
}
