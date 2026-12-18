package com.slashpromo.app;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import org.json.JSONObject;

/** Prepared off the UI thread. Each shelf belongs to a single open, authorized visit. */
final class TreatmentShelf {
    final LinkedHashMap<String, JSONObject> cards;
    final ArrayList<TreatmentSearch.Entry> entries = new ArrayList<>();
    final boolean legacy;
    JSONObject study;

    TreatmentShelf(String slug, JSONObject pack, TreatmentStore local, boolean save) throws Exception {
        cards = TreatmentStore.index(pack, slug);
        boolean outdated = false;
        for (JSONObject row : cards.values()) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            if ("neurology".equals(slug) && !row.has("category")) outdated = true;
            entries.add(new TreatmentSearch.Entry(slug, row));
        }
        legacy = outdated;
        if (save) local.save(pack, false);
        try { study = local.read(true); }
        catch (Exception unreadable) { study = null; }
    }
}
