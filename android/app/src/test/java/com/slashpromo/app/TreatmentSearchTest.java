package com.slashpromo.app;

import java.util.Arrays;
import java.util.List;
import org.json.JSONObject;
import org.json.JSONArray;
import org.junit.Test;
import static org.junit.Assert.*;

public class TreatmentSearchTest {
    private TreatmentSearch.Entry entry(String id, String name, String alias, String first, String avoid) throws Exception {
        return new TreatmentSearch.Entry("neurology", new JSONObject()
            .put("id", id).put("name", name).put("category", "Headache")
            .put("aliases", new JSONArray().put(alias)).put("first", first).put("avoid", avoid));
    }

    @Test public void resultsPrioritizeNamesAndAliasesAndLabelIncidentalMentions() throws Exception {
        List<TreatmentSearch.Entry> topics = Arrays.asList(
            entry("bad", "Incidental mention", "another", "", "migraine"),
            entry("med", "Medication notes", "example", "migraine", ""),
            entry("alias", "Condition with alias", "migraine", "", ""),
            entry("exact", "Migraine", "sample", "", ""));
        List<TreatmentSearch.Hit> matches = TreatmentSearch.find(topics, "migraine");
        assertEquals(4, matches.size());
        assertEquals("exact", matches.get(0).entry.id);
        assertEquals("alias", matches.get(1).entry.id);
        assertEquals("Treatment text", matches.get(2).reason);
        assertEquals("Mentioned in notes", matches.get(3).reason);
        assertTrue(TreatmentSearch.find(topics, "...").isEmpty());
    }

    @Test public void accentAcronymVariantTranspositionAndMedicineSearch() throws Exception {
        List<TreatmentSearch.Entry> topics = Arrays.asList(
            entry("gbs", "Guillain–Barré syndrome", "GBS", "intravenous immunoglobulin", ""),
            entry("stroke", "Ischemic stroke", "CVA", "alteplase", "symptoms"),
            entry("ms", "Multiple sclerosis", "MS", "", "immunoglobulin"),
            new TreatmentSearch.Entry("cardiology",new JSONObject().put("id","atrial-fibrillation").put("name","Atrial fibrillation")));
        for (String q : new String[]{"guillain barre", "G.B.S.", "syndrome guillain", "guillain immunoglobulin"})
            assertEquals("gbs", TreatmentSearch.find(topics, q).get(0).entry.id);
        assertEquals("stroke", TreatmentSearch.find(topics, "ischaemic").get(0).entry.id);
        assertEquals("stroke", TreatmentSearch.find(topics, "storke").get(0).entry.id);
        assertEquals("stroke", TreatmentSearch.find(topics, "stroke alteplase").get(0).entry.id);
        assertEquals("stroke", TreatmentSearch.find(topics, "altepl").get(0).entry.id);
        assertTrue(TreatmentSearch.find(topics, "alteplsae").isEmpty());
        assertEquals(1, TreatmentSearch.find(topics, "MS").size());
        assertEquals("atrial-fibrillation", TreatmentSearch.find(topics, "AFib").get(0).entry.id);
        assertEquals("Cardiology", topics.get(3).category);
    }

    @Test public void pulmonaryInTheGlobalIndexSupportsSystemAliasAndDrugSearch() throws Exception {
        assertEquals("Pulmonary Disorders", TreatmentSearch.systemTitle("pulmonary"));
        assertTrue(TreatmentSearch.SYSTEMS.contains("pulmonary"));
        assertFalse(TreatmentSearch.SYSTEMS.contains("pulmonary-study2"));
        assertFalse(TreatmentSearch.SYSTEMS.contains("pulmonary?x=1"));
        List<TreatmentSearch.Entry> topics = Arrays.asList(
                entry("headache", "Headache", "sample", "", ""),
                new TreatmentSearch.Entry("pulmonary", new JSONObject().put("id", "asthma")
                        .put("name", "Asthma").put("category", "Airways")
                        .put("aliases", new JSONArray().put("bronchial asthma"))
                        .put("first", "budesonide")));
        for (String query : new String[]{"pulmonary disorders", "bronchial asthma", "respiratory budesonide", "pulmonology"}) {
            List<TreatmentSearch.Hit> hits = TreatmentSearch.find(topics, query);
            assertEquals(query, 1, hits.size());
            assertEquals("asthma", hits.get(0).entry.id);
        }
    }

    @Test public void poisoningInGlobalSearchMatchesConditionsAndAntidotes() throws Exception {
        assertEquals("Poisoning", TreatmentSearch.systemTitle("poisoning"));
        assertTrue(TreatmentSearch.SYSTEMS.contains("poisoning"));
        assertFalse(TreatmentSearch.SYSTEMS.contains("poisoning-study2"));
        assertFalse(TreatmentSearch.SYSTEMS.contains("poisoning?x=1"));
        List<TreatmentSearch.Entry> topics = Arrays.asList(
                entry("headache", "Headache", "sample", "", ""),
                new TreatmentSearch.Entry("poisoning", new JSONObject().put("id", "opioids")
                        .put("name", "Opioid toxicity").put("category", "Analgesics")
                        .put("aliases", new JSONArray().put("opiate"))
                        .put("first", "naloxone")));
        for (String query : new String[]{"poisoning", "toxicology naloxone", "opiate overdose",
                "opioid antidote", "toxidrome"}) {
            List<TreatmentSearch.Hit> hits = TreatmentSearch.find(topics, query);
            assertEquals(query, 1, hits.size());
            assertEquals("opioids", hits.get(0).entry.id);
        }
    }

    @Test public void pageAndSourceAreSearchableWithoutReadingProtectedPdf() throws Exception {
        List<TreatmentSearch.Entry> topics = Arrays.asList(
                new TreatmentSearch.Entry("neurology", new JSONObject().put("id", "example")
                        .put("name", "Example").put("page", 1023).put("sources",
                                new JSONArray().put(new JSONObject().put("label", "NICE pathway")))));
        assertEquals("PDF page 1023", TreatmentSearch.find(topics, "PDF page 1023").get(0).reason);
        assertEquals("Reference source", TreatmentSearch.find(topics, "NICE").get(0).reason);
        assertTrue(TreatmentSearch.find(topics,"PDF 1024").isEmpty());
    }

    @Test public void indexAcceptsExpandedPackAndRejectsOversizeOrMalformedEntries() throws Exception {
        JSONArray rows = new JSONArray();
        for (int i = 0; i < 400; i++) {
            JSONObject row = new JSONObject().put("id", "topic-" + i).put("name", "Topic " + i)
                    .put("related", new JSONArray()).put("sources", new JSONArray()).put("page", i + 1)
                    .put("category", "Test").put("aliases", new JSONArray().put("A" + i));
            for (String key : new String[]{"overview","immediate","first","alternative","mnemonic","compare","avoid","pearl"})
                row.put(key, "Synthetic");
            rows.put(row);
        }
        JSONObject pack = new JSONObject().put("system", "neurology").put("edition", "CMDT 2026").put("cards", rows);
        assertEquals(400, TreatmentStore.index(pack,"neurology").size());
        rows.getJSONObject(0).put("aliases", new JSONArray().put(42));
        assertThrows(IllegalArgumentException.class, () -> TreatmentStore.index(pack, "neurology"));
        rows.getJSONObject(0).put("aliases", new JSONArray());
        rows.put(rows.getJSONObject(0));
        assertThrows(IllegalArgumentException.class, () -> TreatmentStore.index(pack, "neurology"));
    }
}
