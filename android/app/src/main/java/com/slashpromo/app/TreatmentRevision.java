package com.slashpromo.app;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.function.Function;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Dates and recall grades stay in the member's existing encrypted study record. */
final class TreatmentRevision {
    static final int DAILY_LIMIT = 10;
    static final String[] GRADES = {"Again", "Hard", "Good", "Easy"};
    static String key(String id) { return "review." + id; }

    // Represent a local calendar date without saving a precise reading time.
    static int today() {
        long now = System.currentTimeMillis();
        return (int) ((now + TimeZone.getDefault().getOffset(now)) / 86400000L);
    }

    private static final int[] INTERVALS = {1, 3, 7, 14};

    private static int base(JSONObject previous, int day) {
        if (previous == null) return 1;
        // Changing another answer today corrects the grade without advancing twice.
        int level = previous.optInt(previous.optInt("day") == day ? "base" : "level", 1);
        return level >= 0 && level <= 3 ? level : 1;
    }

    private static int level(int base, int choice) {
        switch (choice) {
            case 0: return 0;
            case 1: return 1;
            case 2: return Math.min(base + 1, 3);
            case 3: return Math.min(base + 2, 3);
            default: throw new IllegalArgumentException("Unknown recall grade");
        }
    }

    static int interval(JSONObject previous, int choice, int day) {
        return INTERVALS[level(base(previous, day), choice)];
    }

    static JSONObject grade(JSONObject previous, int choice, int day) throws JSONException {
        int base = base(previous, day);
        int level = level(base, choice);
        return new JSONObject().put("day", day).put("base", base).put("level", level)
                .put("due", day + INTERVALS[level]).put("rating", GRADES[choice]);
    }

    private static long position(String daySeed, TreatmentSearch.Entry e) {
        int hash = 0x811c9dc5;
        String key = daySeed + e.system + "|" + e.id;
        for (int i = 0; i < key.length(); i++) hash = (hash ^ key.charAt(i)) * 16777619;
        return hash & 0xffffffffL;
    }

    static final class Round {
        final ArrayList<TreatmentSearch.Entry> items = new ArrayList<>();
        int reviewed, overdue, nextDue = Integer.MAX_VALUE;
    }

    // The caller passes entries for the current authorized scope only. A stable
    // shuffle keeps the queue recognizable if a student leaves and reopens it.
    static Round daily(List<TreatmentSearch.Entry> available, Function<TreatmentSearch.Entry, JSONObject> lookup,
                       int day, String member) {
        Round round = new Round();
        ArrayList<TreatmentSearch.Entry> fresh = new ArrayList<>();
        ArrayList<TreatmentSearch.Entry> randomized = new ArrayList<>(available);
        String seed = day + "|" + member + "|";
        randomized.sort(Comparator.comparingLong(item -> position(seed, item)));
        for (TreatmentSearch.Entry entry : randomized) {
            JSONObject state = lookup.apply(entry);
            if (state == null) fresh.add(entry);
            else if (state.optInt("day") == day) round.reviewed++;
            else if (state.optInt("due") <= day) round.items.add(entry);
            if (state != null && state.optInt("due") > day)
                round.nextDue = Math.min(round.nextDue, state.optInt("due"));
        }
        round.overdue = round.items.size();
        // Prioritize the oldest outstanding dates. Equal due dates retain the daily shuffle.
        round.items.sort(Comparator.comparingInt(item -> lookup.apply(item).optInt("due")));
        round.items.addAll(fresh);
        int remaining = Math.max(0, DAILY_LIMIT - round.reviewed);
        if (round.items.size() > remaining) round.items.subList(remaining, round.items.size()).clear();
        return round;
    }

    static List<String> comparisons(JSONObject current, Map<String, JSONObject> permittedCards) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String field : new String[]{"pairs", "related"}) {
            JSONArray links = current.optJSONArray(field);
            if (links == null) continue;
            for (int i = 0; i < links.length(); i++) {
                String id = links.optString(i);
                if (permittedCards.containsKey(id) && !id.equals(current.optString("id"))) result.add(id);
            }
        }
        return new ArrayList<>(result);
    }

    private TreatmentRevision() {}
}
