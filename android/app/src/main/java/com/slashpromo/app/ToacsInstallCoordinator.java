package com.slashpromo.app;

import android.content.Context;
import android.app.DownloadManager;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import org.json.JSONObject;

/** Worker-thread bridge for a completed, explicitly selected download.
 * The caller must supply authenticated metadata pinned to this specific job
 * and coordinate reader access, cancellation and removal with installation.
 */
final class ToacsInstallCoordinator {
    private final Context app;
    private final ToacsPackStore store;
    private final ToacsPackInstaller installer;
    private final ToacsDownloadController downloads;
    private final ToacsDownloadState state;

    ToacsInstallCoordinator(Context context) {
        app = context.getApplicationContext();
        // A persisted background download may finish before any reader activity opens.
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(app);
        store = new ToacsPackStore(app);
        installer = new ToacsPackInstaller(store);
        downloads = new ToacsDownloadController(app);
        state = new ToacsDownloadState(app);
    }

    void installCompleted(ToacsCategory category, long expectedJobId,
                          long archiveBytes, String archiveSha256,
                          JSONObject trustedManifest) throws Exception {
        synchronized (ToacsDownloadController.class) {
            ExamAccess.requireApproved(app);
            if (category.isTips() && !TipsAccess.approved(app))
                throw new IOException("TOACS at Your Tips owner approval is required");
            if (expectedJobId < 0 || state.jobId(category) != expectedJobId
                    || downloads.progress(category).status != DownloadManager.STATUS_SUCCESSFUL)
                throw new IOException("Selected download is not ready");
            if (!category.id.equals(trustedManifest.getString("category")))
                throw new IOException("Category mismatch");
            installer.recover(category);
            File archive = store.partialArchive(category);
            // This path is only a private verification copy, not the original
            // DownloadManager transfer. The original remains available on failure.
            if (archive.exists() && !archive.delete())
                throw new IOException("Cannot reconcile private archive copy");
            try {
                try (InputStream input = new ParcelFileDescriptor.AutoCloseInputStream(
                        downloads.openCompleted(category))) {
                    ToacsArchiveVerifier.copyVerified(input, archive, archiveBytes, archiveSha256);
                }
                ExamAccess.requireApproved(app);
                if (category.isTips() && !TipsAccess.approved(app))
                    throw new IOException("TOACS at Your Tips owner approval is required");
                installer.install(category, archive, trustedManifest);
            } finally {
                // Leave the original completed transfer intact unless installation succeeded.
                if (archive.exists()) archive.delete();
            }
            if (!downloads.discardJob(category, expectedJobId))
                throw new IOException("Pack installed; download cleanup requires reconciliation");
        }
    }
}
