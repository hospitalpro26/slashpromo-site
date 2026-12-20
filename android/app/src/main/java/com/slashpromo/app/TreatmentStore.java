package com.slashpromo.app;

import android.content.Context;
import android.util.AtomicFile;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import org.json.JSONArray;
import org.json.JSONObject;

/** Downloaded cards and personal revision data are separate account-bound records. */
final class TreatmentStore {
    private final String account, token, system;
    private final OxfordClinicalOffline ticket;
    private final File directory;
    private static final int LIMIT = 768 * 1024;

    TreatmentStore(Context context, String account, String token, String system) {
        if (!account.matches("[a-f0-9]{32}") || !system.matches("neurology|cardiology|gastroenterology"))
            throw new IllegalArgumentException();
        this.account = account;
        this.token = token;
        this.system = system;
        directory = new File(context.getNoBackupFilesDir(), "treatment-v1/" + account);
        ticket = new OxfordClinicalOffline(context, new AccountClient(context), BookEdition.EXAM);
    }

    private AtomicFile file(boolean study) {
        return new AtomicFile(new File(directory, system + (study ? ".study" : ".pack")));
    }

    boolean downloaded() { return file(false).getBaseFile().isFile(); }

    JSONObject read(boolean study) throws Exception {
        AtomicFile record = file(study);
        if (study && !record.getBaseFile().exists() && !new File(record.getBaseFile() + ".bak").exists())
            return new JSONObject();
        byte[] data = ticket.protectTreatment(MlcAuthorization.readBounded(record, LIMIT + 64),
                account, token, system, study, false);
        try { return new JSONObject(new String(data, StandardCharsets.UTF_8)); }
        finally { MlcCrypto.wipe(data); }
    }

    void save(JSONObject value, boolean study) throws Exception {
        byte[] data = value.toString().getBytes(StandardCharsets.UTF_8);
        try {
            if (data.length > LIMIT) throw new IllegalArgumentException();
            MlcAuthorization.write(file(study), ticket.protectTreatment(data, account, token, system, study, true));
        } finally { MlcCrypto.wipe(data); }
    }

    static LinkedHashMap<String, JSONObject> index(JSONObject pack, String system) throws Exception {
        if (!system.equals(pack.getString("system")) || !"CMDT 2026".equals(pack.getString("edition")))
            throw new IllegalArgumentException("Unexpected treatment edition");
        JSONArray rows = pack.getJSONArray("cards");
        if (rows.length() < 1 || rows.length() > 400) throw new IllegalArgumentException();
        LinkedHashMap<String, JSONObject> cards = new LinkedHashMap<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            String id = row.getString("id");
            if (!id.matches("[a-z0-9_-]{1,100}") || cards.put(id, row) != null
                    || row.getInt("page") < 1 || row.getInt("page") > CmdtBook.PAGES)
                throw new IllegalArgumentException();
            for (String field : new String[]{"name", "overview", "immediate", "first", "alternative",
                    "mnemonic", "compare", "avoid", "pearl"})
                if (!(row.opt(field) instanceof String) || row.getString(field).trim().isEmpty())
                    throw new IllegalArgumentException();
            if (row.has("category") && (!(row.opt("category") instanceof String)
                    || row.optString("category").trim().isEmpty())) throw new IllegalArgumentException();
            if (row.has("aliases")) {
                JSONArray aliases = row.getJSONArray("aliases");
                for (int a = 0; a < aliases.length(); a++)
                    if (!(aliases.opt(a) instanceof String)) throw new IllegalArgumentException();
            }
            // Keep older, authenticated offline packs readable until they can be updated.
            if (row.has("core")) {
                for (String key : new String[]{"core", "cue", "caution", "special", "viva", "answer"})
                    if (!(row.opt(key) instanceof String) || row.getString(key).trim().isEmpty())
                        throw new IllegalArgumentException("Incomplete study card");
            }
            for (String key : new String[]{"update", "regimen"})
                if (row.has(key) && !(row.opt(key) instanceof String)) throw new IllegalArgumentException();
            if (row.has("pairs")) {
                JSONArray links = row.getJSONArray("pairs");
                for (int n = 0; n < links.length(); n++)
                    if (!(links.opt(n) instanceof String)) throw new IllegalArgumentException();
            }
            row.getJSONArray("related");
            row.getJSONArray("sources");
        }
        return cards;
    }
}
