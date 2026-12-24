package com.slashpromo.app;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** A small public index identifies compatible revisions. Private bytes still use the approved account route. */
final class BookRefresh {
    private static final String RAW = "https://raw.githubusercontent.com/hospitalpro26/slashpromo-site/main/android/";
    private static final int DRUG_LIMIT = 8 * 1024 * 1024;
    static final int BOOK_LIMIT = 175 * 1024 * 1024;
    final long size;
    final String sha, pdf, db;

    private static byte[] read(String relative, int limit) throws Exception {
        HttpsURLConnection c = (HttpsURLConnection) new URL(RAW + relative).openConnection();
        c.setUseCaches(false);
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(12000);
        c.setReadTimeout(25000);
        c.setRequestProperty("Cache-Control", "no-cache");
        c.setRequestProperty("Accept-Encoding", "identity");
        try {
            if (c.getResponseCode() != 200 || c.getContentLengthLong() > limit) throw new IOException();
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[16384];
                for (int n; (n = in.read(buffer)) != -1;) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                    if (bytes.size() + n > limit) throw new IOException();
                    bytes.write(buffer, 0, n);
                }
                return bytes.toByteArray();
            }
        } finally { c.disconnect(); }
    }

    static JSONObject index() throws Exception {
        return new JSONObject(new String(read("study/books-v1.json", 32768), StandardCharsets.UTF_8));
    }

    private static String digest(JSONObject obj, String key) throws Exception {
        String hash = obj.getString(key);
        if (!hash.matches("[0-9a-f]{64}")) throw new IOException("Invalid file digest");
        return hash;
    }

    BookRefresh(JSONObject index, PrivateBookDownload.Part part) throws Exception {
        if (index.getInt("version") != 1) throw new IOException("Unsupported material version");
        JSONObject item = index.getJSONObject(part == null ? "DRUGS" : part.name());
        size = item.getLong("size");
        if (size <= 0 || size > (part == null ? DRUG_LIMIT : BOOK_LIMIT)) throw new IOException("Invalid size");
        sha = digest(item, "sha");
        boolean archive = part == PrivateBookDownload.Part.CMDT || part == PrivateBookDownload.Part.DAVIDSON;
        pdf = archive ? digest(item, "pdf") : null;
        db = archive ? digest(item, "db") : null;
        // The page map is edition-specific. Never apply a different original to the existing page numbers.
        if (part == PrivateBookDownload.Part.OXFORD_PRINT && !sha.equals(part.hash)
                || part == PrivateBookDownload.Part.CMDT && !pdf.equals(CmdtBook.PDF_HASH)
                || part == PrivateBookDownload.Part.DAVIDSON && !pdf.equals(DavidsonBook.PDF_HASH))
            throw new IOException("Incompatible edition");
        if (part != null && sha.equals(part.hash) && (size != part.bytes || archive &&
                !db.equals(part == PrivateBookDownload.Part.CMDT ? CmdtBook.DB_HASH : DavidsonBook.DB_HASH)))
            throw new IOException("Inconsistent material details");
    }

    boolean current(File dest) throws Exception {
        if (pdf == null)
            return dest.isFile() && dest.length() == size && sha.equals(OxfordTopicStudy.digest(dest));
        File print = new File(dest, "original.pdf"), study = new File(dest, "study.db");
        return print.isFile() && study.isFile() && db.equals(OxfordTopicStudy.digest(study))
                && pdf.equals(OxfordTopicStudy.digest(print));
    }

    static AtomicFile drugFile(Context context) {
        return new AtomicFile(new File(context.getNoBackupFilesDir(), "drugs-dosages-v1.json"));
    }

    static DrugReferenceCatalog parse(byte[] bytes) throws Exception {
        return new DrugReferenceCatalog(new JSONObject(new String(bytes, StandardCharsets.UTF_8)));
    }

    static synchronized DrugReferenceCatalog refreshDrugs(Context context) throws Exception {
        BookRefresh wanted = new BookRefresh(index(), null);
        AtomicFile file = drugFile(context);
        if (wanted.current(file.getBaseFile())) return parse(file.readFully());
        byte[] bytes = read("app/src/main/res/raw/drugs_dosages.json", (int)wanted.size);
        if (bytes.length != wanted.size || !wanted.sha.equals(MlcCrypto.hex(MessageDigest.getInstance("SHA-256").digest(bytes))))
            throw new IOException("Unexpected reference");
        DrugReferenceCatalog checked = parse(bytes);
        FileOutputStream out = file.startWrite();
        try { out.write(bytes); file.finishWrite(out); }
        catch (Exception failure) { file.failWrite(out); throw failure; }
        return checked;
    }
}
