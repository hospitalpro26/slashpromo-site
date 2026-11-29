package com.slashpromo.app;

import android.content.Context;
import android.content.SharedPreferences;

/** Durable references to future Android DownloadManager jobs.
 * Actual job status must be reconciled with DownloadManager by the controller.
 * This class does not enqueue, cancel or install downloads.
 */
final class ToacsDownloadState {
    private final SharedPreferences prefs;

    ToacsDownloadState(Context context) {
        prefs = context.getSharedPreferences("toacs.download.jobs.v1", Context.MODE_PRIVATE);
    }

    long jobId(ToacsCategory category) {
        return prefs.getLong(category.id + ".job", -1L);
    }

    boolean recordJob(ToacsCategory category, long jobId) {
        if (jobId < 0) throw new IllegalArgumentException("Invalid download job");
        return prefs.edit().putLong(category.id + ".job", jobId).commit();
    }

    boolean clearJob(ToacsCategory category, long expectedJobId) {
        synchronized (ToacsDownloadState.class) {
            if (jobId(category) != expectedJobId) return false;
            return prefs.edit().remove(category.id + ".job").commit();
        }
    }
}
