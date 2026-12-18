package com.slashpromo.app;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.util.Locale;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONException;
import org.json.JSONObject;

/** The member and owner services use the same device-bound Slashview account session. */
final class ShortCaseService {
    static final String ACCESS = "/v1/short-cases/access";
    static final String TOPICS = "/v1/short-cases/topics";
    static final String REQUEST = "/v1/short-cases/request";
    static final String OWNER = "/v1/owner/short-cases";
    private static final Pattern OWNER_LIST = Pattern.compile(
            "/v1/owner/short-cases(?:\\?(?:q=[A-Za-z0-9%+_.~*\\-]{1,800}|status=pending)(?:&after=[a-f0-9]{32})?|\\?after=[a-f0-9]{32})?");
    static final long MAX_CHAPTER_BYTES = 64L * 1024 * 1024;

    static boolean isJsonPath(String path) {
        return ACCESS.equals(path) || TOPICS.equals(path) || REQUEST.equals(path) || (path != null && OWNER_LIST.matcher(path).matches())
                || (OWNER + "/issue").equals(path) || (OWNER + "/approve").equals(path) || (OWNER + "/revoke").equals(path);
    }

    static String listPath(boolean pendingOnly, String query, String after) {
        String filter = "";
        if (!query.isEmpty()) {
            try { filter = "?q=" + URLEncoder.encode(query, "UTF-8"); }
            catch (java.io.UnsupportedEncodingException impossible) { throw new AssertionError(impossible); }
        } else if (pendingOnly) filter = "?status=pending";
        if (!after.isEmpty()) filter += (filter.isEmpty() ? "?" : "&") + "after=" + after;
        return OWNER + filter;
    }

    static JSONObject changes(Object... values) {
        JSONObject object = new JSONObject();
        try {
            for (int i = 0; i < values.length; i += 2) object.put((String) values[i], values[i + 1]);
        } catch (JSONException invalid) { throw new IllegalArgumentException(invalid); }
        return object;
    }

    /** Stream the approved chapter without buffering the whole file in memory. */
    static ChapterStream openChapter(AccountClient client, String token, ShortCaseChapter chapter) throws IOException {
        if (token.isEmpty() || !token.equals(client.session())) throw new IOException("Session changed");
        HttpsURLConnection connection = (HttpsURLConnection) AccountClient.shortCaseChapterUrl(chapter).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(30000);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "text/html");
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty("X-Slashview-Installation", client.deviceId());
            connection.setRequestProperty("X-Slashview-Exam", "2");
            int status = connection.getResponseCode();
            if (status != 200) throw new ChapterError(status);
            String mime = connection.getContentType();
            long expected = connection.getHeaderFieldLong("X-Slashview-Chapter-Bytes", -1);
            if (mime == null || !mime.toLowerCase(Locale.ROOT).split(";", 2)[0].trim().equals("text/html")
                    || expected < 1 || expected > MAX_CHAPTER_BYTES) throw new IOException("Invalid chapter");
            return new ChapterStream(connection, expected, connection.getHeaderField("X-Slashview-Chapter-SHA256"));
        } catch (IOException | RuntimeException error) {
            connection.disconnect();
            throw error;
        }
    }

    static final class ChapterStream extends FilterInputStream {
        final long expected;
        final String digest;
        private final HttpsURLConnection connection;
        private long size;

        ChapterStream(HttpsURLConnection connection, long expected, String digest) throws IOException {
            super(connection.getInputStream());
            this.connection = connection;
            this.expected = expected;
            this.digest = digest;
        }

        private void checked(int count) throws IOException {
            if (count > 0 && (size += count) > expected) throw new IOException("Unexpected chapter length");
            if (count == -1 && size != expected) throw new IOException("Incomplete chapter");
        }

        @Override public int read(byte[] bytes, int offset, int length) throws IOException {
            int count = super.read(bytes, offset, length);
            checked(count);
            return count;
        }

        @Override public int read() throws IOException {
            int next = super.read();
            checked(next == -1 ? -1 : 1);
            return next;
        }

        @Override public void close() throws IOException {
            try { super.close(); }
            finally { connection.disconnect(); }
        }
    }

    static final class ChapterError extends IOException {
        final int status;
        ChapterError(int status) { super("Chapter unavailable"); this.status = status; }
    }
}
