package com.slashpromo.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Offline, indication-specific medicine reference. No patient data or dose calculations. */
public final class DrugsDosagesActivity extends Activity {
    private static final int PAPER = 0xfff8f4ed;
    private static final int TEAL = 0xff104c4d;
    private static final int INK = 0xff142c3b;
    private static final int MAX_QUERY_LENGTH = 120;
    private DrugReferenceCatalog catalog;
    private SharedPreferences preferences;
    private LinearLayout root, toolbar, body;
    private ScrollView scroll;
    private String page = "home", itemId = "", query = "";
    private final ArrayList<Bundle> history = new ArrayList<>();
    private final Set<String> expanded = new HashSet<>();

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        StudySharing.section(this, "drugs");
        ScreenshotPolicy.apply(this, getWindow());
        preferences = getSharedPreferences("drug-reference", MODE_PRIVATE);
        root = OwnerUi.column(this);
        root.setBackgroundColor(PAPER);
        toolbar = OwnerUi.row(this);
        toolbar.setPadding(dp(8), dp(5), dp(12), dp(5));
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        body = OwnerUi.column(this);
        body.setPadding(dp(16), dp(12), dp(16), dp(28));
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        root.requestApplyInsets();
        try {
            catalog = DrugReferenceCatalog.load(this);
        } catch (Exception unavailable) {
            toolbar();
            heading(body, "Reference unavailable", 27);
            paragraph(body, "The medicine reference could not be opened. Reopen this section or update Slashview.");
            OwnerUi.button(body, "Back to library", true, this::finish);
            return;
        }
        int position = 0;
        if (savedInstanceState != null) {
            restore(savedInstanceState);
            position = savedInstanceState.getInt("scroll", 0);
            ArrayList<Bundle> savedHistory = savedInstanceState.getParcelableArrayList("history");
            if (savedHistory != null) history.addAll(savedHistory);
        } else {
            String incoming = getIntent().getStringExtra("query");
            if (incoming != null && !incoming.trim().isEmpty()) {
                history.add(snapshot());
                page = "search";
                query = boundedQuery(incoming.trim());
            }
        }
        render(position);
    }

    private int dp(int value) { return OwnerUi.dp(this, value); }
    private String text(JSONObject object, String key) { return DrugReferenceCatalog.text(object, key); }

    private void toolbar() {
        toolbar.removeAllViews();
        toolbar.addView(OwnerUi.iconButton(this, "back", history.isEmpty() ? "Back to library" : "Back", this::back),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = OwnerUi.text(this, "Drugs & Dosages", 18, TEAL, true);
        toolbar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        if (!"home".equals(page) && catalog != null) {
            Button home = new Button(this);
            home.setText("Home");
            home.setAllCaps(false);
            home.setTextSize(14);
            home.setTextColor(TEAL);
            home.setMinHeight(dp(48));
            home.setMinimumHeight(dp(48));
            home.setMinWidth(dp(48));
            home.setMinimumWidth(dp(48));
            home.setPadding(dp(12), dp(8), dp(12), dp(8));
            home.setOnClickListener(v -> returnHome());
            toolbar.addView(home, new LinearLayout.LayoutParams(-2, -2));
        }
    }

    private void render(int position) {
        toolbar();
        body.removeAllViews();
        if (catalog == null) return;
        switch (page) {
            case "systems": systems(); break;
            case "system": system(); break;
            case "conditions": conditionIndex(catalog.search("", "conditions"), "Conditions A–Z"); break;
            case "drugs": drugIndex(catalog.search("", "drugs"), "Drugs A–Z"); break;
            case "condition": condition(catalog.condition(itemId)); break;
            case "drug": drug(catalog.drug(itemId)); break;
            case "search": search(); break;
            case "favorites": favorites(); break;
            default: page = "home"; home(); break;
        }
        final int restorePosition = Math.max(0, position);
        scroll.post(() -> scroll.scrollTo(0, restorePosition));
    }

    private boolean refreshing;
    private void refreshOffline() {
        if (refreshing) return;
        refreshing = true;
        render(0);
        new Thread(() -> {
            DrugReferenceCatalog next = null;
            try { next = BookRefresh.refreshDrugs(getApplicationContext()); }
            catch (Exception unavailable) { /* Keep using the last verified copy. */ }
            DrugReferenceCatalog updated = next;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                refreshing = false;
                if (updated != null) catalog = updated;
                if ("home".equals(page)) render(0);
                Toast.makeText(this, updated == null ? "Refresh failed. Your offline copy is still available."
                        : "Offline reference is up to date", Toast.LENGTH_LONG).show();
            });
        }, "Refresh drug reference").start();
    }

    private void home() {
        heading(body, "Find a treatment.\nKnow the medicine.", 30);
        paragraph(body, text(catalog.data, "audience") + " · Offline reference");
        searchField(body, query);
        LinearLayout routes = OwnerUi.card(body);
        OwnerUi.button(routes, "Browse by system", true, () -> navigate("systems", "", ""));
        OwnerUi.button(routes, "Conditions A–Z · " + catalog.conditions.length(), false,
                () -> navigate("conditions", "", ""));
        OwnerUi.button(routes, "Drugs A–Z · " + catalog.drugs.length(), false,
                () -> navigate("drugs", "", ""));
        OwnerUi.button(routes, "Saved references", false, () -> navigate("favorites", "", ""));
        OwnerUi.button(routes, refreshing ? "Checking offline copy…" : "Refresh offline copy", false, this::refreshOffline).setEnabled(!refreshing);
        LinearLayout scope = OwnerUi.card(body);
        heading(scope, "Included in this reference", 18);
        paragraph(scope, text(catalog.data, "scope"));
        paragraph(scope, "Sources checked: " + text(catalog.data, "reviewedAt"));
        paragraph(scope, "Doses are specific to the condition and formulation shown. Check renal and hepatic function, pregnancy, interactions and local prescribing guidance before use.");
    }

    private void systems() {
        heading(body, "Systems", 30);
        paragraph(body, "Choose a system, then a condition to see its treatment options.");
        for (int i = 0; i < catalog.systems.length(); i++) {
            JSONObject system = catalog.systems.optJSONObject(i);
            if (system == null) continue;
            String id = text(system, "id");
            List<JSONObject> entries = catalog.conditionsForSystem(id);
            if (entries.isEmpty()) continue;
            row(body, text(system, "title"), entries.size() + " conditions", () -> navigate("system", id, ""));
        }
    }

    private void system() {
        String title = "Conditions";
        for (int i = 0; i < catalog.systems.length(); i++) {
            JSONObject candidate = catalog.systems.optJSONObject(i);
            if (itemId.equals(text(candidate, "id"))) title = text(candidate, "title");
        }
        conditionIndex(catalog.conditionsForSystem(itemId), title);
    }

    private void conditionIndex(List<JSONObject> values, String title) {
        heading(body, title, 30);
        paragraph(body, values.size() + " conditions · " + text(catalog.data, "audience"));
        if (values.isEmpty()) empty("No conditions are included here yet.");
        for (JSONObject condition : values) conditionRow(body, condition);
    }

    private void drugIndex(List<JSONObject> values, String title) {
        heading(body, title, 30);
        paragraph(body, values.size() + " drugs · Doses shown by indication");
        if (values.isEmpty()) empty("No medicines match this selection.");
        String previous = "";
        for (JSONObject drug : values) {
            String name = text(drug, "name");
            String initial = name.isEmpty() ? "" : name.substring(0, 1).toUpperCase(java.util.Locale.ROOT);
            if (!initial.equals(previous)) {
                heading(body, initial, 20);
                previous = initial;
            }
            drugRow(body, drug);
        }
    }

    private void searchField(LinearLayout parent, String initial) {
        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(MAX_QUERY_LENGTH)});
        field.setHint("Search condition or generic drug");
        field.setContentDescription("Search condition or generic drug");
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        field.setText(initial);
        OwnerUi.styleField(field);
        parent.addView(field);
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { query = s.toString(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        Runnable submit = () -> {
            String value = field.getText().toString().trim();
            if (value.isEmpty()) { field.setError("Enter a condition or drug name"); return; }
            InputMethodManager keyboard = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(field.getWindowToken(), 0);
            navigate("search", "", value);
        };
        field.setOnEditorActionListener((v, action, event) -> {
            if (action == EditorInfo.IME_ACTION_SEARCH) { submit.run(); return true; }
            return false;
        });
        OwnerUi.button(parent, "Search", true, submit);
        OwnerUi.gap(parent, 18);
    }

    private void search() {
        heading(body, "Search reference", 30);
        searchField(body, query);
        List<JSONObject> conditions = catalog.search(query, "conditions");
        List<JSONObject> drugs = catalog.search(query, "drugs");
        if (conditions.isEmpty() && drugs.isEmpty()) {
            empty("No match in this edition. Try a generic drug name or a shorter condition name. This is a selected reference, not a complete formulary.");
            return;
        }
        heading(body, "Conditions · " + conditions.size(), 21);
        for (JSONObject condition : conditions) conditionRow(body, condition);
        heading(body, "Drugs · " + drugs.size(), 21);
        for (JSONObject drug : drugs) drugRow(body, drug);
    }

    private void condition(JSONObject condition) {
        if (condition == null) { empty("This condition is not available in the current reference."); return; }
        heading(body, text(condition, "name"), 29);
        paragraph(body, text(catalog.data, "audience") + " · Condition and treatment");
        favoriteButton(body, "c:" + text(condition, "id"));
        paragraph(body, text(condition, "overview"));
        String redFlags = DrugReferenceCatalog.joined(condition.optJSONArray("redFlags"));
        if (!redFlags.isEmpty()) {
            LinearLayout urgent = OwnerUi.card(body);
            urgent.setBackground(OwnerUi.background(this, OwnerUi.PALE_AMBER, 16, 0));
            heading(urgent, "Assessment and escalation", 18);
            paragraph(urgent, redFlags);
        }
        accordion(body, "approach", "Treatment approach", DrugReferenceCatalog.joined(condition.optJSONArray("approach")), true);
        String nonDrugManagement = text(condition, "nonDrugManagement");
        if (!nonDrugManagement.isEmpty()) {
            LinearLayout management = OwnerUi.card(body);
            heading(management, "Supportive, procedural or specialist management", 20);
            paragraph(management, nonDrugManagement);
        }
        JSONArray regimens = condition.optJSONArray("regimens");
        if (regimens != null && regimens.length() > 0) {
            heading(body, "Medicines for this condition", 22);
            paragraph(body, "Read each medicine’s role. Options listed together are not necessarily prescribed together.");
            for (int i = 0; i < regimens.length(); i++) {
                JSONObject regimen = regimens.optJSONObject(i);
                if (regimen != null) regimen(body, regimen, text(condition, "name"), true);
            }
        }
        sources(body, condition.optJSONArray("sourceIds"));
        checkedDate();
    }

    private void drug(JSONObject drug) {
        if (drug == null) { empty("This drug is not available in the current reference."); return; }
        heading(body, text(drug, "name"), 29);
        paragraph(body, text(drug, "drugClass"));
        favoriteButton(body, "d:" + text(drug, "id"));
        paragraph(body, text(drug, "summary"));
        LinearLayout warnings = OwnerUi.card(body);
        heading(warnings, "Before prescribing", 19);
        field(warnings, "Contraindications and key cautions", text(drug, "contraindications"));
        field(warnings, "Important interactions", text(drug, "interactions"));
        accordion(body, "renal", "Renal impairment", text(drug, "renal"), true);
        accordion(body, "hepatic", "Hepatic impairment", text(drug, "hepatic"), false);
        accordion(body, "pregnancy", "Pregnancy considerations", text(drug, "pregnancy"), false);
        accordion(body, "monitoring", "Monitoring", text(drug, "monitoring"), false);
        heading(body, "Doses by condition", 22);
        List<JSONObject> conditions = catalog.conditionsForDrug(text(drug, "id"));
        if (conditions.isEmpty()) empty("No condition-specific regimens are included for this medicine.");
        for (JSONObject condition : conditions) {
            String conditionId = text(condition, "id");
            row(body, text(condition, "name"), "Open full treatment approach", () -> navigate("condition", conditionId, ""));
            JSONArray regimens = condition.optJSONArray("regimens");
            if (regimens == null) continue;
            for (int i = 0; i < regimens.length(); i++) {
                JSONObject regimen = regimens.optJSONObject(i);
                if (regimen != null && text(drug, "id").equals(text(regimen, "drugId"))) {
                    regimen(body, regimen, text(condition, "name"), false);
                }
            }
        }
        sources(body, drug.optJSONArray("sourceIds"));
        checkedDate();
    }

    private void regimen(LinearLayout parent, JSONObject regimen, String indication, boolean linkDrug) {
        JSONObject drug = catalog.drug(text(regimen, "drugId"));
        LinearLayout card = OwnerUi.card(parent);
        heading(card, linkDrug ? text(drug, "name") : indication, 21);
        paragraph(card, text(regimen, "role"));
        TextView dose = OwnerUi.text(card, text(regimen, "dose"), 21, TEAL, true);
        dose.setTextIsSelectable(true);
        OwnerUi.gap(card, 10);
        field(card, "Route / formulation", text(regimen, "route"));
        field(card, "Frequency", text(regimen, "frequency"));
        field(card, "Duration / review", text(regimen, "duration"));
        field(card, "Dose limit", text(regimen, "maxDose"));
        String notes = DrugReferenceCatalog.joined(regimen.optJSONArray("notes"));
        if (!notes.isEmpty()) field(card, "Regimen notes", notes);
        if (linkDrug && drug != null) {
            String drugId = text(drug, "id");
            field(card, "Key cautions", text(drug, "contraindications"));
            OwnerUi.button(card, "Drug details, adjustments & interactions", false, () -> navigate("drug", drugId, ""));
        }
        sources(card, regimen.optJSONArray("sourceIds"));
    }

    private void checkedDate() {
        OwnerUi.gap(body, 6);
        paragraph(body, "Sources checked: " + text(catalog.data, "reviewedAt") + ". Source links need internet; reference text is available offline.");
    }

    private void sources(LinearLayout parent, JSONArray ids) {
        if (ids == null || ids.length() == 0) return;
        OwnerUi.gap(parent, 8);
        heading(parent, "Sources", 16);
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < ids.length(); i++) {
            String sourceId = ids.optString(i);
            if (!seen.add(sourceId)) continue;
            JSONObject source = catalog.source(sourceId);
            if (source == null) continue;
            String url = text(source, "url");
            OwnerUi.button(parent, text(source, "title") + " ↗", false, () -> openSource(url));
        }
    }

    private void openSource(String value) {
        Uri uri = Uri.parse(value);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
            Toast.makeText(this, "This source link is unavailable.", Toast.LENGTH_SHORT).show();
            return;
        }
        try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); }
        catch (ActivityNotFoundException unavailable) {
            Toast.makeText(this, "Install a browser to open the source.", Toast.LENGTH_LONG).show();
        }
    }

    private void favoriteButton(LinearLayout parent, String key) {
        boolean saved = favoritesSet().contains(key);
        Button button = OwnerUi.button(parent, saved ? "★ Saved · tap to remove" : "☆ Save reference", false, () -> { });
        button.setOnClickListener(v -> {
            Set<String> values = favoritesSet();
            boolean removing = values.remove(key);
            if (!removing) values.add(key);
            preferences.edit().putStringSet("favorites", values).apply();
            button.setText(removing ? "☆ Save reference" : "★ Saved · tap to remove");
            button.announceForAccessibility(removing ? "Reference removed from saved" : "Reference saved");
        });
        OwnerUi.gap(parent, 14);
    }

    private Set<String> favoritesSet() {
        return new HashSet<>(preferences.getStringSet("favorites", new HashSet<>()));
    }

    private void favorites() {
        heading(body, "Saved references", 30);
        Set<String> saved = favoritesSet();
        int count = 0;
        for (JSONObject condition : catalog.search("", "conditions")) if (saved.contains("c:" + text(condition, "id"))) {
            conditionRow(body, condition); count++;
        }
        for (JSONObject drug : catalog.search("", "drugs")) if (saved.contains("d:" + text(drug, "id"))) {
            drugRow(body, drug); count++;
        }
        if (count == 0) empty("Save a condition or drug to find it quickly here. Saved references stay on this device.");
    }

    private void conditionRow(LinearLayout parent, JSONObject condition) {
        String id = text(condition, "id");
        row(parent, text(condition, "name"), "Condition · treatment approach and doses", () -> navigate("condition", id, ""));
    }

    private void drugRow(LinearLayout parent, JSONObject drug) {
        String id = text(drug, "id");
        row(parent, text(drug, "name"), text(drug, "drugClass"), () -> navigate("drug", id, ""));
    }

    private void row(LinearLayout parent, String title, String detail, Runnable open) {
        LinearLayout card = OwnerUi.card(parent);
        card.setMinimumHeight(dp(64));
        heading(card, title + "  ›", 19);
        TextView caption = OwnerUi.text(card, detail, 15, OwnerUi.MUTED, false);
        caption.setPadding(0, dp(2), 0, dp(10));
        OwnerUi.clickable(card, OwnerUi.WHITE, 16, OwnerUi.BORDER, open);
        card.setContentDescription(title + ". " + detail);
    }

    private void accordion(LinearLayout parent, String key, String title, String value, boolean initiallyOpen) {
        if (value.isEmpty()) return;
        LinearLayout card = OwnerUi.card(parent);
        String stateKey = page + ":" + itemId + ":" + key;
        String closedKey = "closed:" + stateKey;
        boolean open = expanded.contains(stateKey) || initiallyOpen && !expanded.contains(closedKey);
        TextView detail = OwnerUi.text(this, value, 16, INK, false);
        detail.setTextIsSelectable(true);
        detail.setVisibility(open ? View.VISIBLE : View.GONE);
        Button toggle = OwnerUi.button(card, (open ? "−  " : "+  ") + title, false, () -> { });
        toggle.setContentDescription(title + (open ? ", expanded" : ", collapsed"));
        toggle.setOnClickListener(v -> {
            boolean show = detail.getVisibility() != View.VISIBLE;
            detail.setVisibility(show ? View.VISIBLE : View.GONE);
            expanded.remove(show ? closedKey : stateKey);
            expanded.add(show ? stateKey : closedKey);
            toggle.setText((show ? "−  " : "+  ") + title);
            toggle.setContentDescription(title + (show ? ", expanded" : ", collapsed"));
        });
        OwnerUi.gap(card, 10);
        card.addView(detail, new LinearLayout.LayoutParams(-1, -2));
    }

    private void field(LinearLayout parent, String label, String value) {
        if (value.isEmpty()) return;
        OwnerUi.gap(parent, 7);
        OwnerUi.text(parent, label, 13, OwnerUi.MUTED, true);
        paragraph(parent, value);
    }

    private void heading(LinearLayout parent, String value, int size) {
        TextView heading = OwnerUi.text(parent, value, size, INK, true);
        if (size >= 27) heading.setTypeface(Typeface.create("serif", Typeface.BOLD));
        heading.setPadding(0, dp(5), 0, dp(9));
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
    }

    private void paragraph(LinearLayout parent, String value) {
        if (value.isEmpty()) return;
        TextView text = OwnerUi.text(parent, value, 16, INK, false);
        text.setPadding(0, dp(2), 0, dp(10));
        text.setTextIsSelectable(true);
    }

    private void empty(String message) { paragraph(OwnerUi.card(body), message); }

    private Bundle snapshot() {
        Bundle state = new Bundle();
        state.putString("page", page);
        state.putString("item", itemId);
        state.putString("query", query);
        state.putInt("scroll", scroll == null ? 0 : scroll.getScrollY());
        state.putStringArrayList("expanded", new ArrayList<>(expanded));
        return state;
    }

    private void restore(Bundle state) {
        page = state.getString("page", "home");
        itemId = state.getString("item", "");
        query = boundedQuery(state.getString("query", ""));
        expanded.clear();
        ArrayList<String> values = state.getStringArrayList("expanded");
        if (values != null) expanded.addAll(values);
    }

    private void navigate(String nextPage, String id, String term) {
        history.add(snapshot());
        if (history.size() > 40) history.remove(0);
        page = nextPage;
        itemId = id;
        query = boundedQuery(term);
        expanded.clear();
        render(0);
    }

    private void returnHome() {
        history.clear();
        page = "home";
        itemId = "";
        query = "";
        expanded.clear();
        render(0);
    }

    private static String boundedQuery(String value) {
        if (value == null) return "";
        if (value.length() <= MAX_QUERY_LENGTH) return value;
        int end = MAX_QUERY_LENGTH;
        if (Character.isHighSurrogate(value.charAt(end - 1))) end--;
        return value.substring(0, end);
    }

    private void back() {
        if (history.isEmpty() || catalog == null) { finish(); return; }
        Bundle previous = history.remove(history.size() - 1);
        restore(previous);
        render(previous.getInt("scroll", 0));
    }

    @Override public void onBackPressed() { back(); }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putAll(snapshot());
        state.putParcelableArrayList("history", history);
    }
}
