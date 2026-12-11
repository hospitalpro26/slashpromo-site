package com.slashpromo.app;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;
import static org.junit.Assert.*;

public class DrugReferenceCatalogTest {
    static JSONObject sourceData() throws Exception {
        return new JSONObject(new String(Files.readAllBytes(Paths.get("src/main/res/raw/drugs_dosages.json")), StandardCharsets.UTF_8));
    }

    @Test public void bundledTreatmentOptionsAreReachableFromSystemAndDrug() throws Exception {
        DrugReferenceCatalog catalog = new DrugReferenceCatalog(sourceData());
        for (int i = 0; i < catalog.drugs.length(); i++) {
            String id = catalog.drugs.getJSONObject(i).getString("id");
            assertFalse("Every drug needs a condition-specific regimen: " + id, catalog.conditionsForDrug(id).isEmpty());
        }
        for (int i = 0; i < catalog.systems.length(); i++) {
            String id = catalog.systems.getJSONObject(i).getString("id");
            assertFalse("Empty system cannot be presented as covered: " + id, catalog.conditionsForSystem(id).isEmpty());
        }
        for (int i = 0; i < catalog.conditions.length(); i++) {
            JSONObject condition = catalog.conditions.getJSONObject(i);
            assertContains(catalog.conditionsForSystem(condition.getString("systemId")), condition.getString("id"));
            JSONArray regimens = condition.getJSONArray("regimens");
            for (int j = 0; j < regimens.length(); j++) {
                JSONObject regimen = regimens.getJSONObject(j);
                JSONObject drug = catalog.drug(regimen.getString("drugId"));
                assertNotNull("Every regimen must link to a drug monograph", drug);
                assertContains(catalog.conditionsForDrug(drug.getString("id")), condition.getString("id"));
                assertContains(catalog.search(drug.getString("name"), "conditions"), condition.getString("id"));
                assertContains(catalog.search(condition.getString("name"), "drugs"), drug.getString("id"));
            }
        }
    }

    @Test public void searchHandlesCaseMultipleWordsAndConditionAliases() throws Exception {
        DrugReferenceCatalog catalog = new DrugReferenceCatalog(sourceData());
        boolean checkedAlias = false, checkedMultipleWords = false;
        for (int i = 0; i < catalog.conditions.length(); i++) {
            JSONObject condition = catalog.conditions.getJSONObject(i);
            String name = condition.getString("name");
            assertContains(catalog.search(name.toUpperCase(Locale.ROOT), "conditions"), condition.getString("id"));
            String[] terms = DrugReferenceCatalog.normalize(name).split(" ");
            if (terms.length > 1) {
                assertContains(catalog.search("  " + terms[terms.length - 1] + "   " + terms[0] + "  ", "conditions"), condition.getString("id"));
                checkedMultipleWords = true;
            }
            JSONArray aliases = condition.optJSONArray("aliases");
            if (aliases != null && aliases.length() > 0) {
                assertContains(catalog.search(aliases.getString(0).toUpperCase(Locale.ROOT), "conditions"), condition.getString("id"));
                checkedAlias = true;
            }
        }
        assertTrue("The bundled reference should exercise multiword condition search", checkedMultipleWords);
        assertTrue("The bundled reference should support at least one condition alias", checkedAlias);
        assertTrue(catalog.search("zzzz-unlisted-reference-zzzz", "conditions").isEmpty());
        assertTrue(catalog.search("zzzz-unlisted-reference-zzzz", "drugs").isEmpty());
    }

    @Test public void refusesUnverifiableAndOrphanedRegimens() throws Exception {
        JSONObject noSource = sourceData();
        noSource.getJSONArray("conditions").getJSONObject(0).getJSONArray("regimens").getJSONObject(0)
                .put("sourceIds", new JSONArray());
        rejects(noSource, "Missing prescribing source");

        JSONObject unknownDrug = sourceData();
        unknownDrug.getJSONArray("conditions").getJSONObject(0).getJSONArray("regimens").getJSONObject(0)
                .put("drugId", "unlisted-drug");
        rejects(unknownDrug, "Unknown medication");

        JSONObject unknownSource = sourceData();
        unknownSource.getJSONArray("drugs").getJSONObject(0).put("sourceIds", new JSONArray().put("unlisted-source"));
        rejects(unknownSource, "Unknown prescribing source");
    }

    @Test public void refusesUnsafeSourceLinksAndMissingDoseContext() throws Exception {
        JSONObject unsafe = sourceData();
        unsafe.getJSONArray("sources").getJSONObject(0).put("url", "javascript:alert(1)");
        rejects(unsafe, "Unsafe source link");
        for (String field : new String[]{"dose", "route", "frequency", "duration", "maxDose"}) {
            JSONObject data = sourceData();
            data.getJSONArray("conditions").getJSONObject(0).getJSONArray("regimens").getJSONObject(0).put(field, " ");
            rejects(data, "Missing " + field);
        }
    }

    @Test public void procedureLedConditionNeedsAnExplicitPlanAndRemainsSearchable() throws Exception {
        JSONObject data = sourceData();
        JSONObject condition = data.getJSONArray("conditions").getJSONObject(0);
        String id = condition.getString("id");
        condition.put("regimens", new JSONArray());
        condition.remove("nonDrugManagement");
        rejects(data, "Missing nonDrugManagement");
        condition.put("nonDrugManagement", 123);
        rejects(data, "Missing nonDrugManagement");
        condition.put("nonDrugManagement", " ");
        rejects(data, "Missing nonDrugManagement");
        condition.put("nonDrugManagement", "Urgent specialist assessment for definitive procedural treatment; stabilize and monitor while arranging transfer.");
        DrugReferenceCatalog catalog = new DrugReferenceCatalog(data);
        assertContains(catalog.search(condition.getString("name"), "conditions"), id);
        assertContains(catalog.conditionsForSystem(condition.getString("systemId")), id);
        assertEquals(0, catalog.condition(id).getJSONArray("regimens").length());
        assertTrue(catalog.condition(id).getString("nonDrugManagement").contains("procedural treatment"));
    }

    private static void rejects(JSONObject data, String reason) {
        try { new DrugReferenceCatalog(data); fail("Invalid reference must be rejected: " + reason); }
        catch (JSONException expected) { assertEquals(reason, expected.getMessage()); }
    }
    private static void assertContains(List<JSONObject> items, String id) {
        for (JSONObject item : items) if (id.equals(item.optString("id"))) return;
        fail("Search or navigation did not include " + id);
    }
}
