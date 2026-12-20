package com.slashpromo.app;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** In-memory index for the currently permitted packs. Never store queries or send them to the API. */
final class TreatmentSearch {
    static final List<String> SYSTEMS = Collections.unmodifiableList(Arrays.asList(
            "neurology", "cardiology", "gastroenterology", "pulmonary", "poisoning"));

    static String systemTitle(String system) {
        if ("poisoning".equals(system)) return "Poisoning";
        if ("pulmonary".equals(system)) return "Pulmonary Disorders";
        if ("gastroenterology".equals(system)) return "Gastroenterology";
        if ("cardiology".equals(system)) return "Cardiology";
        if ("neurology".equals(system)) return "Neurology";
        return "";
    }

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern SEPARATORS = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern POSSESSIVE = Pattern.compile("['’]s\\b");
    private static final Pattern INITIALS = Pattern.compile("(?<![a-z])(?:[a-z]\\.){2,}[a-z]?");
    private static final Pattern SINGLE_INITIAL = Pattern.compile("(?<=[a-z])\\.(?=[a-z]\\b)");
    static String normalize(String raw) {
        String folded = Normalizer.normalize(raw.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        folded = MARKS.matcher(folded).replaceAll("");
        folded = POSSESSIVE.matcher(folded).replaceAll("");
        if (INITIALS.matcher(folded).find()) folded = SINGLE_INITIAL.matcher(folded).replaceAll("");
        return SEPARATORS.matcher(folded).replaceAll(" ").trim()
                .replace("haem", "hem").replace("ischaem", "ischem").replace("oedema", "edema")
                .replace("diarrhoe", "diarrhe").replace("oesophag", "esophag")
                .replace("coeliac", "celiac").replace("faec", "fec");
    }

    // Earlier offline files and the initial cardiology collection have no aliases.
    private static String fallback(String id) {
        switch (id) {
            case "hypertension": return "HTN|high blood pressure";
            case "stable-angina": return "angina|CAD|chronic coronary syndrome|CCS";
            case "nste-acs": return "ACS|NSTEACS|non ST elevation myocardial infarction|unstable angina";
            case "stemi": return "STEMI|MI|ACS|heart attack";
            case "hfref": return "HFrEF|systolic heart failure|CHF";
            case "atrial-fibrillation": return "AFib|A fib|AF";
            case "ischemic-stroke": return "CVA|AIS|ischemic stroke";
            case "intracerebral-hemorrhage": return "ICH|hemorrhagic stroke";
            case "epilepsy": return "seizures|status epilepticus";
            case "multiple-sclerosis": return "MS";
            case "myasthenia-gravis": return "MG";
            case "guillain-barre": return "GBS";
            case "parkinson-disease": return "PD|Parkinsons";
            default: return "";
        }
    }

    static final class Entry {
        final String system, id, title, category, key, letter;
        private final String[] aliases, nameWords;
        private final String headings, treatment, reference, heading, citations, page;
        Entry(String system, JSONObject row) {
            this.system = system;
            id = row.optString("id");
            title = row.optString("name");
            key = normalize(title);
            letter = key.isEmpty() ? "#" : key.substring(0, 1).toUpperCase(Locale.ROOT);
            category = row.optString("category", "").trim().isEmpty()
                    ? systemTitle(system) : row.optString("category").trim();
            String systemTerms = "";
            if ("pulmonary".equals(system)) systemTerms = " disorders pulmonology respiratory lung chest";
            if ("poisoning".equals(system)) systemTerms = " toxicology overdose antidote toxidrome";
            heading = normalize(category + " " + system + systemTerms);
            page = Integer.toString(row.optInt("page"));
            JSONArray sources = row.optJSONArray("sources");
            StringBuilder labels = new StringBuilder();
            if (sources != null) for (int i = 0; i < sources.length(); i++) {
                JSONObject source = sources.optJSONObject(i);
                if (source != null) labels.append(' ').append(source.optString("label"));
            }
            citations = normalize(labels.toString());
            List<String> names = new ArrayList<>();
            JSONArray alts = row.optJSONArray("aliases");
            if (alts != null) for (int i = 0; i < alts.length(); i++) names.add(normalize(alts.optString(i)));
            for (String alias : fallback(id).split("\\|")) if (!alias.isEmpty()) names.add(normalize(alias));
            aliases = names.toArray(new String[0]);
            StringBuilder words = new StringBuilder(key);
            for (String alias : aliases) words.append(' ').append(alias);
            headings = words.toString();
            nameWords = headings.split(" ");
            treatment = fields(row, "core", "first", "immediate", "alternative", "regimen", "special", "update");
            reference = fields(row, "compare", "avoid", "overview", "mnemonic", "pearl", "cue", "caution", "viva", "answer");
        }

        private static String fields(JSONObject row, String... fields) {
            StringBuilder s = new StringBuilder();
            for (String field : fields) s.append(' ').append(row.optString(field, ""));
            return normalize(s.toString());
        }
    }

    static final class Hit {
        final Entry entry;
        final String reason;
        final int score;
        Hit(Entry entry, int score, String reason) {
            this.entry = entry;
            this.score = score;
            this.reason = reason;
        }
    }

    private static boolean word(String text, String token, boolean prefix) {
        // Bound both ends of short abbreviations so "MS" cannot match "symptoms".
        int n = token.length();
        for (int i = text.indexOf(token); i >= 0; i = text.indexOf(token, i + 1)) {
            if ((i == 0 || text.charAt(i - 1) == ' ') &&
                    (prefix || i + n == text.length() || text.charAt(i + n) == ' ')) return true;
        }
        return false;
    }

    // One insertion, deletion, substitution or adjacent transposition in a condition or alias.
    // Never fuzzy-match a drug name in a dose or treatment paragraph.
    private static boolean close(String token, String other) {
        int a = token.length(), b = other.length();
        if (a < 5 || b < 4 || Math.abs(a - b) > 1) return false;
        int i = 0;
        while (i < a && i < b && token.charAt(i) == other.charAt(i)) i++;
        if (a != b) return a > b ? token.regionMatches(i + 1, other, i, b - i)
                : other.regionMatches(i + 1, token, i, a - i);
        if (i == a || token.regionMatches(i + 1, other, i + 1, a - i - 1)) return true;
        return i + 1 < a && token.charAt(i) == other.charAt(i + 1) &&
                token.charAt(i + 1) == other.charAt(i) && token.regionMatches(i + 2, other, i + 2, a - i - 2);
    }

    private static Hit match(Entry e, String q, String[] terms) {
        if (e.key.equals(q)) return new Hit(e, 1000, "");
        for (String a : e.aliases) if (a.equals(q)) return new Hit(e, 975, "Alias");
        if (e.key.startsWith(q)) return new Hit(e, 950, "");
        if (word(e.key, q, false)) return new Hit(e, 925, "");
        if (q.length() >= 3 && word(e.key, q, true)) return new Hit(e, 900, "");
        int score = 860;
        for (String term : terms) {
            if (term.equals(e.page) && !e.page.equals("0")) { score = Math.min(score, 330); continue; }
            if (term.equals("p") || term.equals("page") || term.equals("pdf")) {
                if (terms.length > 1 && word(q, e.page, false)) { score = Math.min(score, 330); continue; }
            }
            boolean prefix = term.length() >= 3;
            if (word(e.headings, term, prefix)) continue;
            if (word(e.heading, term, prefix)) { score = Math.min(score, 720); continue; }
            if (term.length() >= 3 && word(e.treatment, term, term.length() >= 4)) {
                score = Math.min(score, 550);
                continue;
            }
            if (term.length() >= 3 && word(e.reference, term, term.length() >= 4)) {
                score = Math.min(score, 400);
                continue;
            }
            if (term.length() >= 3 && word(e.citations, term, term.length() >= 4)) {
                score = Math.min(score, 300);
                continue;
            }
            boolean possible = false;
            for (String name : e.nameWords) if (close(term, name)) { possible = true; break; }
            if (!possible) return null;
            score = Math.min(score, 650);
        }
        String why = score == 330 ? "PDF page " + e.page : score == 300 ? "Reference source" :
                score == 720 ? "Category" : score == 650 ? "Similar spelling" :
                score == 550 ? "Treatment text" : score == 400 ? "Mentioned in notes" : "Name or alias";
        return new Hit(e, score, why);
    }

    static List<Hit> find(List<Entry> entries, String raw) {
        String query = normalize(raw);
        ArrayList<Hit> hits = new ArrayList<>();
        if (query.isEmpty()) return hits;
        String[] terms = query.split(" ");
        for (Entry entry : entries) {
            if (Thread.currentThread().isInterrupted()) break;
            Hit hit = match(entry, query, terms);
            if (hit != null) hits.add(hit);
        }
        hits.sort(Comparator.comparingInt((Hit h) -> h.score).reversed().thenComparing(h -> h.entry.key));
        return hits;
    }

    private TreatmentSearch() {}
}
