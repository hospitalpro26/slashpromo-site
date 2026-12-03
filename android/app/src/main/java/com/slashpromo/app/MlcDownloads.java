package com.slashpromo.app;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.IOException;
import java.io.OutputStream;

/** A user-requested PDF download. Incomplete rows stay private and are removed on failure. */
final class MlcDownloads {
    interface Guard { void check() throws Exception; }

    private MlcDownloads() {}

    static Uri save(Context context, String fileName, byte[] pdf, Guard guard) throws Exception {
        if (Build.VERSION.SDK_INT < 29) throw new IllegalStateException("Use the document picker on this Android version.");
        if (fileName == null || !fileName.matches("MLC_[A-Za-z0-9_-]+\\.pdf"))
            throw new IllegalArgumentException("Invalid PDF filename.");
        if (pdf == null || pdf.length < 5 || pdf[0] != '%' || pdf[1] != 'P'
                || pdf[2] != 'D' || pdf[3] != 'F' || pdf[4] != '-')
            throw new IllegalArgumentException("The certificate PDF could not be prepared.");
        guard.check();
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
        values.put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Slashview/");
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri created = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
        if (created == null) throw new IOException("Android could not create the download.");
        boolean published = false;
        try {
            guard.check();
            try (OutputStream output = resolver.openOutputStream(created, "w")) {
                if (output == null) throw new IOException("Android could not open the download.");
                output.write(pdf);
                output.flush();
            }
            // A lock, account change or expired approval during the write must not publish it.
            guard.check();
            ContentValues complete = new ContentValues();
            complete.put(MediaStore.MediaColumns.IS_PENDING, 0);
            if (resolver.update(created, complete, null, null) != 1)
                throw new IOException("Android could not finish the download.");
            published = true;
            return created;
        } finally {
            if (!published) {
                // This URI was inserted by this call. Never delete an existing user document.
                try { resolver.delete(created, null, null); } catch (Exception ignored) {}
            }
        }
    }
}
