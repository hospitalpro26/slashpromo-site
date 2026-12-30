package com.slashpromo.app;

import android.content.Context;
import android.util.AtomicFile;
import android.util.JsonReader;
import android.util.JsonToken;
import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.function.BooleanSupplier;
import org.json.JSONArray;
import org.json.JSONObject;

/** Per-member revision records. Never persist answers, generated text, audio or study content. */
final class VivaHistory {
    private static final int LIMIT = 49152;
    private final Context context;
    private final AccountClient client;
    private final OxfordClinicalOffline ticket;
    private final String account, token;
    private final BooleanSupplier visible;
    private final AtomicFile file;
    private boolean unreadable;

    VivaHistory(Context context, AccountClient client, String account, String token, BooleanSupplier visible) {
        if (account == null || !account.matches("[a-f0-9]{32}")) throw new SecurityException();
        this.context = context.getApplicationContext();
        this.client = client;
        this.account = account;
        this.token = token;
        this.visible = visible;
        ticket = new OxfordClinicalOffline(this.context, client, BookEdition.EXAM);
        file = new AtomicFile(new File(this.context.getNoBackupFilesDir(), "viva-history-v1-" + account + ".enc"));
    }

    private boolean allowed() {
        return visible.getAsBoolean() && token != null && !token.isEmpty() && token.equals(client.session())
                && ExamPolicy.allowed(context, VivaExaminerActivity.SECTION, account);
    }

    private static long number(JsonReader reader, long min, long max) throws IOException {
        if (reader.peek() != JsonToken.NUMBER) throw new IOException("Expected number");
        String value = reader.nextString();
        if (!value.matches("0|[1-9][0-9]{0,14}")) throw new IOException("Expected whole number");
        long n = Long.parseLong(value);
        if (n < min || n > max) throw new IOException("Value out of range");
        return n;
    }

    // Decode a fixed, shallow schema and serialize only the six allowed fields.
    static String validate(String input) throws Exception {
        if (input == null || input.length() > LIMIT) throw new IOException("Invalid history length");
        JSONArray rows = new JSONArray();
        try (JsonReader reader = new JsonReader(new StringReader(input))) {
            reader.beginArray();
            while (reader.hasNext()) {
                if (rows.length() >= 200) throw new IOException("Too many records");
                reader.beginObject();
                JSONObject row = new JSONObject();
                while (reader.hasNext()) {
                    String key = reader.nextName();
                    if (row.has(key)) throw new IOException("Duplicate field");
                    switch (key) {
                        case "id":
                            if (reader.peek() != JsonToken.STRING) throw new IOException("Invalid identifier");
                            String id = reader.nextString();
                            if (!id.matches("[a-z0-9-]{1,64}")) throw new IOException("Invalid identifier");
                            row.put(key, id);
                            break;
                        case "at": row.put(key, number(reader, 0, 253402300799999L)); break;
                        case "asked": row.put(key, number(reader, 1, 4095)); break;
                        case "hits":
                        case "first": row.put(key, number(reader, 0, 4095)); break;
                        case "secs": row.put(key, number(reader, 0, 86400)); break;
                        default: throw new IOException("Unexpected field");
                    }
                }
                reader.endObject();
                if (row.length() != 6) throw new IOException("Incomplete record");
                rows.put(row);
            }
            reader.endArray();
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException("Trailing data");
        }
        return rows.toString();
    }

    String read() {
        synchronized (VivaHistory.class) {
            byte[] plain = null;
            try {
                if (!allowed()) return "[]";
                if (!file.getBaseFile().isFile()) return "[]";
                byte[] sealed = MlcAuthorization.readBounded(file, LIMIT + 128);
                plain = ticket.protectVivaHistory(sealed, account, token, false);
                String value = validate(new String(plain, StandardCharsets.UTF_8));
                unreadable = false;
                return allowed() ? value : "[]";
            } catch (Exception error) {
                unreadable = true;
                return "[]";
            } finally { MlcCrypto.wipe(plain); }
        }
    }

    boolean write(String input) {
        synchronized (VivaHistory.class) {
            byte[] plain = null;
            try {
                if (!allowed()) return false;
                String value = validate(input);
                if ("[]".equals(value)) {
                    if (!allowed()) return false;
                    file.delete();
                    unreadable = file.getBaseFile().isFile();
                    return !unreadable;
                }
                if (unreadable) return false;
                plain = value.getBytes(StandardCharsets.UTF_8);
                byte[] sealed = ticket.protectVivaHistory(plain, account, token, true);
                if (!allowed()) return false;
                MlcAuthorization.write(file, sealed);
                return true;
            } catch (Exception error) { return false; }
            finally { MlcCrypto.wipe(plain); }
        }
    }
}
