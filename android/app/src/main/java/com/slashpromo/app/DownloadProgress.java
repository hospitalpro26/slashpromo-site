package com.slashpromo.app;

import android.content.SharedPreferences;
import java.util.Locale;

/** Persistent transfer state; a saved book's approval and readability are checked separately. */
final class DownloadProgress {
    enum Stage { IDLE, QUEUED, CONNECTING, DOWNLOADING, VERIFYING, INSTALLING, READY, SAVED, PAUSED, RETRYING, ERROR }
    final Stage stage;
    final long received, total;
    final String message;

    DownloadProgress(Stage stage, long received, long total, String message) {
        this.stage = stage;
        this.total = Math.max(0, total);
        this.received = Math.max(0, this.total > 0 ? Math.min(received, this.total) : received);
        this.message = message;
    }

    boolean active() {
        return stage == Stage.QUEUED || stage == Stage.CONNECTING || stage == Stage.DOWNLOADING
                || stage == Stage.VERIFYING || stage == Stage.INSTALLING || stage == Stage.RETRYING;
    }
    boolean determinate() { return stage == Stage.READY || stage == Stage.DOWNLOADING && total > 0; }
    int percent() {
        if (stage == Stage.READY) return 100;
        if (stage != Stage.DOWNLOADING || total <= 0) return -1;
        // Receiving all bytes is not completion: integrity, installation and approval still follow.
        return (int)Math.min(99, 100d * received / total);
    }
    String detail() {
        if (stage == Stage.DOWNLOADING && total > 0)
            return String.format(Locale.US, "Downloading · %d%% · %.1f / %.1f MB", percent(), received / 1_000_000d, total / 1_000_000d);
        return message;
    }
    void save(SharedPreferences.Editor editor, String key) {
        editor.putString(key, detail()).putString(key + ".stage", stage.name())
                .putLong(key + ".received", received).putLong(key + ".total", total);
    }
    static DownloadProgress read(SharedPreferences prefs, String key) {
        String legacy = prefs.getString(key, "Not downloaded");
        Stage stage;
        try { stage = Stage.valueOf(prefs.getString(key + ".stage", "")); }
        catch (IllegalArgumentException missing) {
            stage = !prefs.contains(key) ? Stage.IDLE : "Complete".equals(legacy) ? Stage.READY
                    : legacy.startsWith("Download saved") ? Stage.SAVED
                    : legacy.startsWith("Paused") ? Stage.PAUSED
                    : legacy.startsWith("Download stopped") || legacy.startsWith("Download could not") ? Stage.ERROR
                    : legacy.startsWith("Interrupted") || legacy.startsWith("Waiting to resume") ? Stage.RETRYING
                    : legacy.startsWith("Connecting") ? Stage.CONNECTING
                    : legacy.contains("%") ? Stage.DOWNLOADING : Stage.QUEUED;
        }
        return new DownloadProgress(stage, prefs.getLong(key + ".received", 0), prefs.getLong(key + ".total", 0), legacy);
    }
}
