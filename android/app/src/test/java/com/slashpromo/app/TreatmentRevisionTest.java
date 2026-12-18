package com.slashpromo.app;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class TreatmentRevisionTest {
    private ArrayList<TreatmentSearch.Entry> fixtures(int count) throws Exception {
        ArrayList<TreatmentSearch.Entry> cards = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            JSONObject card = new JSONObject().put("id", "test-" + i).put("name", "Topic " + i);
            cards.add(new TreatmentSearch.Entry("neurology", card));
        }
        return cards;
    }

    @Test public void ratingsUseDayBoundariesAndRepeatedSuccessExtendsInterval() throws Exception {
        JSONObject good = TreatmentRevision.grade(null, 2, 1500);
        assertEquals(1507, good.getInt("due"));
        assertEquals(1507, TreatmentRevision.grade(good, 2, 1500).getInt("due"));
        JSONObject again = TreatmentRevision.grade(good, 0, 1500);
        assertEquals(1507, TreatmentRevision.grade(again, 2, 1500).getInt("due"));
        assertEquals(1504, TreatmentRevision.grade(again, 2, 1501).getInt("due"));
        assertEquals(1508, TreatmentRevision.grade(again, 3, 1501).getInt("due"));
        assertEquals(14, TreatmentRevision.interval(good, 2, 1507));
        JSONObject repeated = TreatmentRevision.grade(good, 2, 1507);
        assertEquals(1521, repeated.getInt("due"));
        assertEquals(14, TreatmentRevision.interval(repeated, 2, 1521));
        assertEquals(1, TreatmentRevision.interval(repeated, 0, 1521));
        assertEquals(3, TreatmentRevision.interval(repeated, 1, 1521));
        assertEquals(14, TreatmentRevision.interval(null, 3, 1500));
        assertThrows(IllegalArgumentException.class, () -> TreatmentRevision.interval(null, 9, 1500));
    }

    @Test public void dueFirstThenStableDailySelectionWithoutDuplicatesOrReplacement() throws Exception {
        ArrayList<TreatmentSearch.Entry> cards = fixtures(55);
        Map<TreatmentSearch.Entry, JSONObject> state = new HashMap<>();
        state.put(cards.get(0), TreatmentRevision.grade(null, 0, 122)); // Due today
        state.put(cards.get(1), TreatmentRevision.grade(null, 0, 119)); // Older
        state.put(cards.get(2), TreatmentRevision.grade(null, 2, 121)); // Future
        TreatmentRevision.Round round = TreatmentRevision.daily(cards, state::get, 123, "member-989");
        assertEquals(2, round.overdue);
        assertEquals(128, round.nextDue);
        assertEquals(10, round.items.size());
        assertEquals(10, new HashSet<>(round.items).size());
        assertTrue(round.items.subList(0, 2).containsAll(cards.subList(0, 2)));
        assertFalse(round.items.contains(cards.get(2)));
        assertEquals(round.items, TreatmentRevision.daily(cards, state::get, 123, "member-989").items);
        assertNotEquals(round.items, TreatmentRevision.daily(cards, state::get, 124, "member-989").items);
        for (int i = 0; i < 10; i++) {
            state.put(round.items.get(i), TreatmentRevision.grade(null, 0, 123));
            TreatmentRevision.Round rest = TreatmentRevision.daily(cards, state::get, 123, "member-989");
            assertEquals(i + 1, rest.reviewed);
            assertEquals(round.items.subList(i + 1, 10), rest.items);
        }
        assertEquals(10, TreatmentRevision.daily(cards, state::get, 124, "member-989").overdue);
        assertEquals(0, TreatmentRevision.daily(cards.subList(0, 2), state::get, 123, "member-989").items.size());
    }

    @Test public void comparisonsPrioritizeCuratedPeersAndNeverJumpOutsideTheOpenPack() throws Exception {
        Map<String, JSONObject> pack = new HashMap<>();
        JSONObject current = new JSONObject().put("id","one")
                .put("pairs",new JSONArray().put("two").put("unavailable").put("one"))
                .put("related",new JSONArray().put("three").put("two").put("other/two"));
        pack.put("one", current);
        pack.put("two", new JSONObject());
        pack.put("three", new JSONObject());
        assertEquals(Arrays.asList("two","three"), TreatmentRevision.comparisons(current, pack));
        assertTrue(TreatmentRevision.comparisons(pack.get("two"), pack).isEmpty());
    }

    @Test public void enrichedCardsValidateAndAllNewFieldsAreSearchable() throws Exception {
        JSONObject data = new JSONObject().put("id", "card").put("page", 20)
                .put("related", new JSONArray()).put("sources", new JSONArray()).put("pairs",new JSONArray());
        for (String field : new String[]{"name","first","overview","immediate","alternative","mnemonic",
                "compare","avoid","pearl","core","cue","caution","special","viva","answer","regimen","update"})
            data.put(field, "term" + field);
        JSONObject pack = new JSONObject().put("system", "neurology").put("edition", "CMDT 2026")
                .put("cards", new JSONArray().put(data));
        assertEquals(1, TreatmentStore.index(pack, "neurology").size());
        List<TreatmentSearch.Entry> cards = Arrays.asList(new TreatmentSearch.Entry("neurology", data));
        for (String key : new String[]{"core","cue","caution","special","viva","answer","regimen","update"})
            assertEquals(key, 1, TreatmentSearch.find(cards, "term" + key).size());
        data.put("answer", "");
        assertThrows(IllegalArgumentException.class, () -> TreatmentStore.index(pack, "neurology"));
        data.put("answer", "answer").put("regimen", 12);
        assertThrows(IllegalArgumentException.class, () -> TreatmentStore.index(pack, "neurology"));
    }
}
