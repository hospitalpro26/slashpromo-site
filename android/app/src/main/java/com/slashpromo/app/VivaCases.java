package com.slashpromo.app;

import android.content.Context;
import android.util.AtomicFile;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.function.IntConsumer;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;

/** The APK contains only the examiner code and the reviewed bank's digest. */
final class VivaCases {
    static final int SIZE = 63854;
    static final String DIGEST = "5ee3ead4d1a0b3eeaf3b64cdc19ae76d8a3c269d268c651537f4dfb6b7ce0c95";
    static final String SLOT = "__SLASHVIEW_VIVA_BANK__";
    private static final String ENDPOINT = "https://app.slashview.workers.dev/material/viva";
    private final Context context;
    private final AccountClient client;
    private final OxfordClinicalOffline ticket;
    private final String account, token;
    private final AtomicFile file;

    VivaCases(Context context, AccountClient client, String account, String token) {
        if (account == null || !account.matches("[a-f0-9]{32}")) throw new SecurityException();
        this.context = context.getApplicationContext();
        this.client = client;
        this.token = token;
        this.account = account;
        ticket = new OxfordClinicalOffline(this.context, client, BookEdition.EXAM);
        file = new AtomicFile(new File(this.context.getNoBackupFilesDir(), "viva-v1-" + account + ".enc"));
    }

    private void check() {
        if (token == null || !token.equals(client.session())
                || !ExamPolicy.allowed(context, VivaExaminerActivity.SECTION, account)) throw new SecurityException();
    }

    boolean saved() { return file.getBaseFile().isFile(); }

    void remove() throws IOException {
        check();
        synchronized (VivaCases.class) {
            file.delete();
            if (saved()) throw new IOException("Unable to remove saved cases");
        }
    }

    private byte[] read() throws Exception {
        byte[] sealed;
        synchronized (VivaCases.class) {
            sealed = MlcAuthorization.readBounded(file, SIZE + 128);
        }
        return ticket.protectViva(sealed, account, token, false);
    }

    private byte[] fetch(IntConsumer progress) throws Exception {
        String installation = client.deviceId();
        if (!token.matches("[a-f0-9]{64}") || !installation.matches("[a-f0-9]{64}"))
            throw new SecurityException();
        HttpsURLConnection conn = (HttpsURLConnection) new URL(ENDPOINT).openConnection();
        try {
            conn.setUseCaches(false);
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Accept-Encoding", "identity");
            conn.setRequestProperty("Authorization", "Bearer " + token);
            conn.setRequestProperty("X-Slashview-Installation", installation);
            conn.setRequestProperty("X-Slashview-Exam", "2");
            conn.setRequestProperty("X-Slashview-Treatment", "1");
            conn.setRequestProperty("X-Slashview", "android-viva-1");
            int status = conn.getResponseCode();
            if (status == 401 || status == 403) throw new SecurityException();
            String type = conn.getContentType();
            if (status != 200 || type == null || !"application/json".equalsIgnoreCase(type.split(";", 2)[0].trim()))
                throw new IOException("Unexpected case response");
            long size = conn.getContentLengthLong();
            if (size >= 0 && size != SIZE) throw new IOException("Unexpected bank length");
            try (InputStream in = conn.getInputStream()) {
                byte[] bytes = new byte[SIZE];
                int last = 0;
                for (int offset = 0; offset < SIZE;) {
                    int n = in.read(bytes, offset, SIZE - offset);
                    if (n <= 0 || Thread.currentThread().isInterrupted()) throw new IOException("Download interrupted");
                    offset += n;
                    int percent = offset * 99 / SIZE;
                    if (percent - last >= 5) { progress.accept(percent); last = percent; }
                }
                if (in.read() != -1) throw new IOException("Unexpected bank length");
                return bytes;
            }
        } finally { conn.disconnect(); }
    }

    static String verify(byte[] bytes) throws Exception {
        if (bytes == null || bytes.length != SIZE ||
                !DIGEST.equals(MlcCrypto.hex(MessageDigest.getInstance("SHA-256").digest(bytes))))
            throw new IOException("Case verification failed");
        String json = new String(bytes, StandardCharsets.UTF_8);
        if (new JSONArray(json).length() != 8) throw new IOException("Incomplete case set");
        return json;
    }

    static String inject(String shell, String json) throws IOException {
        if (!shell.contains(SLOT) || shell.indexOf(SLOT) != shell.lastIndexOf(SLOT))
            throw new IOException("Missing case placeholder");
        return shell.replace(SLOT, json.replace("<", "\\u003c")
                .replace("\u2028", "\\u2028").replace("\u2029", "\\u2029"));
    }

    String load(boolean cached, boolean save, IntConsumer progress) throws Exception {
        check();
        byte[] bytes = cached ? read() : fetch(progress);
        try (InputStream input = context.getResources().openRawResource(R.raw.viva_examiner);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            String json = verify(bytes);
            byte[] buffer = new byte[8192];
            for (int n; (n = input.read(buffer)) != -1;) output.write(buffer, 0, n);
            String html = inject(output.toString(StandardCharsets.UTF_8.name()), json);
            check();
            if (save && !cached) {
                byte[] sealed = ticket.protectViva(bytes, account, token, true);
                synchronized (VivaCases.class) {
                    check();
                    MlcAuthorization.write(file, sealed);
                }
            }
            return html;
        } finally { MlcCrypto.wipe(bytes); }
    }
}
