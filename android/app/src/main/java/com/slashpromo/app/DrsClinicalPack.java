package com.slashpromo.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.function.IntConsumer;
import javax.net.ssl.HttpsURLConnection;

/** Only native code handles credentials. The document never receives the account session. */
final class DrsClinicalPack {
    static final int LIMIT = 3 * 1024 * 1024;
    static final String ENDPOINT = "https://app.slashview.workers.dev/material/drs-clinical/respiratory";
    private static final String MARKER = "<meta name=\"slashview-case\" content=\"drs-respiratory-v1\">";

    private DrsClinicalPack() { }

    static String origin(String account) throws Exception {
        if (account == null || !account.matches("[a-f0-9]{32}")) throw new SecurityException();
        byte[] hash = MessageDigest.getInstance("SHA-256")
                .digest(("drs-clinical:" + account).getBytes(StandardCharsets.UTF_8));
        return "https://" + MlcCrypto.hex(hash).substring(0, 40) + ".drs.invalid/";
    }

    static byte[] fetch(String token, String installation, IntConsumer progress) throws Exception {
        if (token == null || !token.matches("[a-f0-9]{64}") ||
                installation == null || !installation.matches("[a-f0-9]{64}")) throw new SecurityException();
        HttpsURLConnection connection = (HttpsURLConnection) new URL(ENDPOINT).openConnection();
        try {
            connection.setUseCaches(false);
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(30000);
            connection.setRequestProperty("Accept", "text/plain");
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty("X-Slashview-Installation", installation);
            connection.setRequestProperty("X-Slashview-Exam", "2");
            connection.setRequestProperty("X-Slashview-Treatment", "1");
            connection.setRequestProperty("X-Slashview", "android-drs-1");
            int status = connection.getResponseCode();
            if (status == 401 || status == 403) throw new SecurityException();
            String type = connection.getContentType();
            if (status != 200 || type == null || !"text/plain".equalsIgnoreCase(type.split(";", 2)[0].trim()))
                throw new IOException("Unexpected case response");
            try (InputStream in = connection.getInputStream()) {
                return read(in, connection.getContentLengthLong(), progress);
            }
        } finally {
            connection.disconnect();
        }
    }

    static byte[] read(InputStream in, long length, IntConsumer progress) throws IOException {
        if (length > LIMIT || length == 0) throw new IOException("Invalid case size");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16384];
        int last = 0;
        for (int count; (count = in.read(buffer)) != -1;) {
            if (Thread.currentThread().isInterrupted() || out.size() + count > LIMIT)
                throw new IOException("Case download interrupted");
            out.write(buffer, 0, count);
            int percent = length > 0 ? (int) Math.min(99, 100L * out.size() / length) : 0;
            if (percent >= last + 5) {
                progress.accept(percent);
                last = percent;
            }
        }
        if (length > 0 && out.size() != length) throw new IOException("Incomplete case");
        return out.toByteArray();
    }

    static String validate(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length == 0 || bytes.length > LIMIT) throw new IOException("Invalid case");
        String html = new String(bytes, StandardCharsets.UTF_8).trim();
        int head = html.indexOf("</head>");
        int marker = html.indexOf(MARKER);
        if (!html.regionMatches(true, 0, "<!doctype html>", 0, 15) || marker < 0 || head <= marker
                || !html.endsWith("</html>")) throw new IOException("Unrecognized case version");
        return html;
    }
}
