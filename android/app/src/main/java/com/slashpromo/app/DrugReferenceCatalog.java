package com.slashpromo.app;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Indication-specific medication reference. No calculations or prescribing decisions. */
final class DrugReferenceCatalog {
    final JSONObject data;
    final JSONArray systems, conditions, drugs, sources;

    static DrugReferenceCatalog load(Context context) throws IOException, JSONException {
        synchronized (BookRefresh.class) {
            try { return BookRefresh.parse(BookRefresh.drugFile(context).readFully()); }
            catch (Exception absent) { /* The packaged reference is always available offline. */ }
        }
        try (InputStream input = context.getResources().openRawResource(R.raw.drugs_dosages);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            return new DrugReferenceCatalog(new JSONObject(output.toString(StandardCharsets.UTF_8.name())));
        }
    }

    DrugReferenceCatalog(JSONObject data) throws JSONException {
        this.data = data;
        if (data.getInt("schemaVersion") != 1) throw new JSONException("Unsupported drug reference");
        systems = data.getJSONArray("systems");
        conditions = data.getJSONArray("conditions");
        drugs = data.getJSONArray("drugs");
        sources = data.getJSONArray("sources");
        Set<String> systemIds = ids(systems), drugIds = ids(drugs), sourceIds = ids(sources);
        ids(conditions);
        if (systems.length() == 0 || conditions.length() == 0 || drugs.length() == 0)
            throw new JSONException("Empty drug reference");
        for (int i = 0; i < sources.length(); i++) {
            JSONObject source = sources.getJSONObject(i);
            if (!source.getString("url").startsWith("https://")) throw new JSONException("Unsafe source link");
        }
        for (int i = 0; i < drugs.length(); i++) {
            JSONObject drug = drugs.getJSONObject(i);
            for (String field : new String[]{"name", "drugClass", "summary", "contraindications",
                    "interactions", "renal", "hepatic", "pregnancy", "monitoring"}) require(drug, field);
            checkSources(drug, sourceIds);
        }
        for (int i = 0; i < conditions.length(); i++) {
            JSONObject condition = conditions.getJSONObject(i);
            require(condition, "name");
            if (!systemIds.contains(condition.getString("systemId"))) throw new JSONException("Unknown system");
            checkSources(condition, sourceIds);
            JSONArray regimens = condition.getJSONArray("regimens");
            // Some diagnoses require a procedure, supportive care or a specialist-selected
            // protocol. Do not invent a medication merely to make a condition navigable.
            if (regimens.length() == 0 || condition.has("nonDrugManagement")) {
                Object management = condition.opt("nonDrugManagement");
                if (!(management instanceof String) || ((String) management).trim().isEmpty())
                    throw new JSONException("Missing nonDrugManagement");
            }
            for (int j = 0; j < regimens.length(); j++) {
                JSONObject regimen = regimens.getJSONObject(j);
                if (!drugIds.contains(regimen.getString("drugId"))) throw new JSONException("Unknown medication");
                for (String field : new String[]{"role", "dose", "route", "frequency", "duration", "maxDose"})
                    require(regimen, field);
                checkSources(regimen, sourceIds);
            }
        }
    }

    private static void require(JSONObject value, String field) throws JSONException {
        if (value.getString(field).trim().isEmpty()) throw new JSONException("Missing " + field);
    }
    private static Set<String> ids(JSONArray array) throws JSONException {
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < array.length(); i++) {
            String id = array.getJSONObject(i).getString("id");
            if (!id.matches("[a-z0-9-]+") || !ids.add(id)) throw new JSONException("Invalid or repeated ID");
        }
        return ids;
    }
    private static void checkSources(JSONObject value, Set<String> known) throws JSONException {
        JSONArray refs = value.getJSONArray("sourceIds");
        if (refs.length() == 0) throw new JSONException("Missing prescribing source");
        for (int i = 0; i < refs.length(); i++)
            if (!known.contains(refs.getString(i))) throw new JSONException("Unknown prescribing source");
    }

    JSONObject condition(String id) { return find(conditions, id); }
    JSONObject drug(String id) { return find(drugs, id); }
    JSONObject source(String id) { return find(sources, id); }
    private static JSONObject find(JSONArray array, String id) {
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item != null && item.optString("id").equals(id)) return item;
        }
        return null;
    }
    List<JSONObject> conditionsForSystem(String systemId) {
        List<JSONObject> result = new ArrayList<>();
        for (int i = 0; i < conditions.length(); i++) {
            JSONObject condition = conditions.optJSONObject(i);
            if (condition.optString("systemId").equals(systemId)) result.add(condition);
        }
        sort(result); return result;
    }
    List<JSONObject> conditionsForDrug(String drugId) {
        List<JSONObject> result = new ArrayList<>();
        for (int i = 0; i < conditions.length(); i++) {
            JSONObject condition = conditions.optJSONObject(i);
            JSONArray regimens = condition.optJSONArray("regimens");
            for (int j = 0; regimens != null && j < regimens.length(); j++) {
                if (regimens.optJSONObject(j).optString("drugId").equals(drugId)) {
                    result.add(condition); break;
                }
            }
        }
        sort(result); return result;
    }
    List<JSONObject> search(String query, String kind) {
        JSONArray array = "drugs".equals(kind) ? drugs : conditions;
        String normalized = normalize(query);
        String[] terms = normalized.isEmpty() ? new String[0] : normalized.split(" +");
        List<JSONObject> result = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            StringBuilder content = new StringBuilder(item.optString("name"))
                    .append(' ').append(item.optString("drugClass"))
                    .append(' ').append(joined(item.optJSONArray("aliases")));
            if ("drugs".equals(kind)) {
                for (JSONObject condition : conditionsForDrug(item.optString("id")))
                    content.append(' ').append(condition.optString("name"))
                            .append(' ').append(joined(condition.optJSONArray("aliases")));
            } else {
                JSONObject system = find(systems, item.optString("systemId"));
                if (system != null) content.append(' ').append(system.optString("title"));
                JSONArray regimens = item.optJSONArray("regimens");
                for (int j = 0; regimens != null && j < regimens.length(); j++) {
                    JSONObject drug = drug(regimens.optJSONObject(j).optString("drugId"));
                    if (drug != null) content.append(' ').append(drug.optString("name"));
                }
            }
            String haystack = normalize(content.toString());
            boolean matches = true;
            for (String term : terms) if (!haystack.contains(term)) { matches = false; break; }
            if (matches) result.add(item);
        }
        sort(result); return result;
    }
    private static void sort(List<JSONObject> items) {
        items.sort((a,b) -> a.optString("name").compareToIgnoreCase(b.optString("name")));
    }
    static String normalize(String value) {
        return Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }
    static String text(JSONObject value, String key) { return value == null ? "" : value.optString(key, ""); }
    static String joined(JSONArray array) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; array != null && i < array.length(); i++) {
            if (out.length() > 0) out.append("\n");
            out.append(array.optString(i));
        }
        return out.toString();
    }
}
