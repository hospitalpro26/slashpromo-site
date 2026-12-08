package com.slashpromo.app;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/** Lightweight readiness check. Edition hashes are checked during installation, not on every screen. */
final class DavidsonOfflineState {
    static boolean isInstalled(File directory) {
        if (directory == null || !directory.isDirectory()) return false;
        File pdf = new File(directory, "original.pdf"), index = new File(directory, "study.db");
        if (!pdf.isFile() || !pdf.canRead() || !index.isFile() || !index.canRead() || index.length() < 100)
            return false;
        try (RandomAccessFile file = new RandomAccessFile(pdf, "r")) {
            if (file.length() < 16) return false;
            byte[] header = new byte[5];
            file.readFully(header);
            if (!"%PDF-".equals(new String(header, StandardCharsets.US_ASCII))) return false;
            int length = (int)Math.min(1024, file.length());
            byte[] end = new byte[length];
            file.seek(file.length() - length);
            file.readFully(end);
            if (!new String(end, StandardCharsets.US_ASCII).contains("%%EOF")) return false;
        } catch (Exception unavailable) { return false; }
        try (SQLiteDatabase db = CmdtBook.open(directory)) {
            try (Cursor pages = db.rawQuery("SELECT count(*),min(id),max(id) FROM pages", null)) {
                if (!pages.moveToFirst() || pages.getInt(0) != DavidsonBook.PAGES
                        || pages.getInt(1) != 1 || pages.getInt(2) != DavidsonBook.PAGES) return false;
            }
            // Compile and read the columns used by system/topic navigation.
            try (Cursor navigation = db.rawQuery("SELECT s.id,s.title,c.id,c.title,c.first,c.last,"
                    + "t.id,t.title,t.context,t.page,t.col,t.y,p.label FROM systems s "
                    + "JOIN chapters c ON c.system=s.id JOIN topics t ON t.chapter=c.id "
                    + "JOIN pages p ON p.id=t.page LIMIT 1", null)) {
                if (!navigation.moveToFirst()) return false;
            }
            try (Cursor topic = db.rawQuery("SELECT docid,title FROM topic_search LIMIT 1", null);
                 Cursor page = db.rawQuery("SELECT docid,body FROM page_search LIMIT 1", null)) {
                if (!topic.moveToFirst() || !page.moveToFirst()) return false;
            }
            // A readable table without its FTS index is not a usable search download.
            try (Cursor topic = db.rawQuery("SELECT docid FROM topic_search WHERE title MATCH ? LIMIT 1",
                         new String[]{"slashviewreadinesscheck"});
                 Cursor page = db.rawQuery("SELECT docid FROM page_search WHERE page_search MATCH ? LIMIT 1",
                         new String[]{"slashviewreadinesscheck"})) {
                topic.moveToFirst(); page.moveToFirst();
            }
            try (Cursor pancreas = db.rawQuery("SELECT count(DISTINCT label) FROM pages WHERE chapter=23 "
                    + "AND label IN ('850','851','852','853','854')", null)) {
                return pancreas.moveToFirst() && pancreas.getInt(0) == 5;
            }
        } catch (Exception unavailable) { return false; }
    }

    static long downloadedBytes(File directory) {
        if (directory == null) return 0;
        return new File(directory, "original.pdf").length() + new File(directory, "study.db").length();
    }

    private DavidsonOfflineState() { }
}
