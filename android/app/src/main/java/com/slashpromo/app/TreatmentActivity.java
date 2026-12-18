package com.slashpromo.app;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;
import static com.slashpromo.app.OwnerUi.*;

/** Home entry with the same Google, one-time code and offline exam ticket as the readers. */
public final class TreatmentActivity extends BookApprovalActivity {
    private static final String TITLE = "Latest Treatment & Guidelines";
    private final ExamAccessMonitor monitor = new ExamAccessMonitor(this, this::showExamLock, this::refresh);
    private String member = "", system = "", selected = "", query = "";
    private final ArrayDeque<String> history = new ArrayDeque<>();
    private LinkedHashMap<String, JSONObject> cards = new LinkedHashMap<>();
    private JSONObject study;
    private boolean savedOnly;

    @Override BookEdition book() { return BookEdition.EXAM; }
    @Override boolean showOfflineNotice() { return false; }

    @Override void signIn() {
        screen(TITLE);
        message("Sign in with Google to use your one-time exam password.");
        button(body, "Continue with Google", true,
                () -> startActivity(new Intent(this, AccountPreviewActivity.class).putExtra("examGoogle", true)));
    }

    @Override void clearBook() {
        monitor.stop();
        approvedAccount = approvedSession = member = "";
        resetIndex();
    }

    private void resetIndex() {
        system = selected = query = "";
        cards.clear();
        history.clear();
        savedOnly = false;
        study = null;
    }

    @Override protected void onStop() {
        monitor.stop();
        cards.clear();
        study = null;
        super.onStop();
    }

    @Override void refresh() {
        monitor.stop();
        cards.clear();
        study = null;
        super.refresh();
    }

    @Override void approved(String account, String token) {
        if (!account.equals(member)) resetIndex();
        approvedAccount = member = account;
        approvedSession = token;
        ExamPolicy policy = verified();
        if (policy == null) { showExamLock(); return; }
        monitor.start();
        if (!policy.treatmentKnown || !policy.treatmentEnabled || !policy.allowsTreatment(system)) systems();
        else load(system, false, false);
    }

    private ExamPolicy verified() {
        if (!foreground || approvedSession.isEmpty() || !approvedSession.equals(client.session())
                || !approvedAccount.equals(offlineAccount())) return null;
        return ExamPolicy.current(this);
    }

    private boolean allowed() {
        ExamPolicy policy = verified();
        if (policy == null) { showExamLock(); return false; }
        if (!policy.allowsTreatment(system)) { systems(); return false; }
        return true;
    }

    private static String name(String slug) {
        return "neurology".equals(slug) ? "Neurology" : "Cardiology";
    }

    private TreatmentStore store(String slug) {
        return new TreatmentStore(this, approvedAccount, approvedSession, slug);
    }

    private LinearLayout header(String kicker, String title, String summary) {
        LinearLayout hero = card(body);
        hero.setBackground(background(this, NAVY, 18, 0));
        TextView label = text(hero, kicker.toUpperCase(Locale.ROOT), 12, 0xff97e7d2, true);
        label.setLetterSpacing(.08f);
        gap(hero, 8);
        text(hero, title, 23, WHITE, true);
        gap(hero, 8);
        text(hero, summary, 15, 0xffe2edff, false);
        return hero;
    }

    private void systems() {
        resetIndex();
        screen(TITLE);
        ExamPolicy policy = verified();
        if (policy == null) { showExamLock(); return; }
        if (!policy.treatmentEnabled) {
            message(policy.treatmentKnown ? "The owner has restricted treatment summaries for this member."
                    : "Connect to refresh your treatment permissions.");
            button(body, "Check access", true, this::refresh);
            return;
        }
        header("CMDT 2026  /  Adult medicine", "Choose a system",
                "Review first steps, compare similar conditions and practise recall with memory aids.");
        for (String slug : new String[]{"neurology", "cardiology"}) {
            LinearLayout panel = card(body);
            text(panel, name(slug), 19, INK, true);
            gap(panel, 6);
            if (!policy.allowsTreatment(slug)) {
                text(panel, "Locked by the owner", 14, AMBER, true);
                continue;
            }
            boolean local = store(slug).downloaded();
            text(panel, local ? "Downloaded · Ready offline" : "Online · Optional offline download", 14, TEAL, true);
            button(panel, "Open " + name(slug), true, () -> load(slug, false, false));
            button(panel, local ? "Update offline copy" : "Download for offline study", false,
                    () -> load(slug, true, true));
        }
        text(body, "For study only. Check current local protocols, doses and patient factors before prescribing. Offline access requires a valid exam approval.", 14, MUTED, false);
    }

    private void load(String slug, boolean online, boolean save) {
        system = slug;
        if (!allowed()) return;
        screen(name(slug));
        TreatmentStore local = store(slug);
        if (!online && local.downloaded()) {
            message("Opening encrypted download…");
            prepare(local, null, false);
            return;
        }
        message(save ? "Downloading " + name(slug) + "…" : "Opening " + name(slug) + "…");
        call("/v1/exam-preparation/treatment/" + slug, null, response -> {
            if (!allowed()) return;
            if (response != null && response.status == 403) {
                clearBook();
                screen(TITLE);
                message("Access changed. Reconnect and check your permissions.");
                button(body, "Check access", true, this::refresh);
            } else if (response == null || !response.ok()) {
                message(failure(response));
                button(body, "Try again", true, () -> load(slug, true, save));
                button(body, "All systems", false, this::systems);
            } else prepare(local, response.body, save);
        });
    }

    private void prepare(TreatmentStore local, JSONObject response, boolean save) {
        int version = generation;
        String slug = system;
        worker.execute(() -> {
            try {
                JSONObject pack = response == null ? local.read(false) : response;
                LinkedHashMap<String, JSONObject> items = TreatmentStore.index(pack, slug);
                if (save) local.save(pack, false);
                JSONObject progress;
                try { progress = local.read(true); }
                catch (Exception invalid) { progress = null; }
                JSONObject previous = progress;
                runOnUiThread(() -> {
                    if (!current(version) || !allowed()) return;
                    cards = items;
                    study = previous;
                    if (cards.containsKey(selected)) detail(selected);
                    else index();
                    if (previous == null) message("Personal notes unavailable. Existing data was kept.");
                    else if (save) message(name(slug) + " saved for offline study.");
                });
            } catch (Exception unavailable) {
                runOnUiThread(() -> {
                    if (!current(version) || !allowed()) return;
                    message("Could not verify this copy. Connect and try again.");
                    button(body, "Download again", true, () -> load(slug, true, true));
                    button(body, "All systems", false, this::systems);
                });
            }
        });
    }

    private void index() {
        if (!allowed()) return;
        selected = "";
        history.clear();
        screen(name(system));
        header("CMDT 2026  /  " + cards.size() + " topics", "Common conditions",
                store(system).downloaded() ? "Your offline copy is ready." : "You’re reading online.");
        EditText field = new EditText(this);
        field.setSaveEnabled(false);
        styleField(field);
        field.setSingleLine(true);
        field.setHint("Search conditions or treatments");
        field.setText(query);
        body.addView(field);
        button(body, savedOnly ? "Show all conditions" : "Bookmarks only", false,
                () -> { savedOnly = !savedOnly; index(); });
        gap(body, 14);
        LinearLayout results = column(this);
        body.addView(results, -1, -2);
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                query = s.toString();
                rows(results);
            }
        });
        rows(results);
    }

    private void rows(LinearLayout results) {
        results.removeAllViews();
        String match = query.toLowerCase(Locale.ROOT).trim();
        for (JSONObject item : cards.values()) {
            String id = item.optString("id");
            boolean marked = study != null && study.optBoolean("mark." + id);
            if (savedOnly && !marked) continue;
            if (!match.isEmpty()) {
                boolean found = false;
                for (String field : new String[]{"name", "overview", "immediate", "first", "alternative", "mnemonic", "compare", "avoid", "pearl"}) {
                    if (item.optString(field).toLowerCase(Locale.ROOT).contains(match)) { found = true; break; }
                }
                if (!found) continue;
            }
            LinearLayout row = card(results);
            text(row, item.optString("name"), 18, INK, true);
            gap(row, 5);
            text(row, (marked ? "Bookmarked   ·   " : "") + "Review treatment   ›", 14, TEAL, true);
            clickable(row, WHITE, 18, BORDER, () -> detail(id));
        }
        if (results.getChildCount() == 0) text(results, "No matching conditions.", 16, MUTED, false);
    }

    private void section(String title, String value, int color, int fill, boolean collapsed) {
        LinearLayout box = card(body);
        TextView heading = text(box, title, 16, color, true);
        TextView copy = text(box, value, 16, INK, false);
        copy.setPadding(0, dp(8), 0, 0);
        if (collapsed) {
            heading.setText(title + "   +");
            copy.setVisibility(View.GONE);
        }
        clickable(box, fill, 18, fill == WHITE ? BORDER : 0, () -> {
            if (!allowed()) return;
            boolean show = copy.getVisibility() == View.GONE;
            copy.setVisibility(show ? View.VISIBLE : View.GONE);
            heading.setText(show ? title : title + "   +");
        });
    }

    private void detail(String id) {
        if (!allowed()) return;
        JSONObject item = cards.get(id);
        if (item == null) { index(); return; }
        selected = id;
        screen(name(system));
        header("CMDT 2026  /  Adult treatment", item.optString("name"), item.optString("overview"));
        section("First steps", item.optString("immediate"), AMBER, PALE_AMBER, false);
        section("First-line treatment", item.optString("first"), TEAL, WHITE, false);
        section("Alternatives", item.optString("alternative"), TEAL, WHITE, true);
        section("Common mistakes", item.optString("avoid"), RED, PALE_RED, false);
        section("Memory aid", item.optString("mnemonic"), TEAL, MINT, false);
        section("Don’t confuse with", item.optString("compare"), BLUE, PALE_BLUE, false);
        JSONArray related = item.optJSONArray("related");
        for (int n = 0; n < related.length(); n++) {
            String next = related.optString(n);
            if (cards.containsKey(next) && !next.equals(id)) {
                button(body, "Compare with " + cards.get(next).optString("name"), false, () -> {
                    if (history.size() >= 20) history.removeFirst();
                    history.addLast(id);
                    detail(next);
                });
            }
        }
        gap(body, 14);
        section("Reveal exam pearl", item.optString("pearl"), BLUE, WHITE, true);
        if (study != null) {
            LinearLayout revision = card(body);
            text(revision, "My revision", 17, INK, true);
            boolean marked = study.optBoolean("mark." + id);
            button(revision, marked ? "Remove bookmark" : "Bookmark condition", false,
                    () -> saveProgress("mark." + id, !marked));
            String note = study.optString("note." + id);
            if (!note.isEmpty()) text(revision, note, 15, MUTED, false);
            button(revision, note.isEmpty() ? "Add personal note" : "Edit personal note", false, () -> {
                if (!allowed()) return;
                EditText edit = new EditText(this);
                edit.setSaveEnabled(false);
                edit.setHint("Study notes only. Omit patient details.");
                edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2000)});
                edit.setText(note);
                styleField(edit);
                showDialog(new AlertDialog.Builder(this).setTitle("My revision note").setView(edit)
                        .setPositiveButton("Save", (dialog, which) -> saveProgress("note." + id, edit.getText().toString().trim()))
                        .setNegativeButton("Cancel", null));
            });
        }
        LinearLayout refs = card(body);
        int pageNumber = item.optInt("page");
        text(refs, "CMDT 2026  ·  PDF page " + pageNumber, 16, INK, true);
        gap(refs, 6);
        text(refs, "Study summaries with added memory aids and guideline references. Check the current local protocol for clinical decisions.", 14, MUTED, false);
        if (ExamPolicy.originalPdf(this, member)) {
            button(refs, "Open original CMDT PDF", true, () -> {
                if (!allowed()) return;
                if (!ExamPolicy.originalPdf(this, member)) { refresh(); return; }
                startActivity(new Intent(this, CmdtActivity.class)
                        .putExtra("treatmentPage", pageNumber).putExtra("treatmentSystem", system));
            });
        } else text(refs, "Original PDF requires separate owner permission.", 14, AMBER, true);
        JSONArray sources = item.optJSONArray("sources");
        for (int i = 0; i < sources.length(); i++) {
            JSONObject source = sources.optJSONObject(i);
            if (source == null) continue;
            Uri url = Uri.parse(source.optString("url"));
            if (!"https".equals(url.getScheme()) || url.getHost() == null || url.getUserInfo() != null) continue;
            button(refs, source.optString("label") + "  ↗", false, () -> {
                if (!allowed()) return;
                try { startActivity(new Intent(Intent.ACTION_VIEW, url)); }
                catch (ActivityNotFoundException unavailable) { message("No browser available."); }
            });
        }
        button(body, "All " + name(system) + " conditions", false, this::index);
    }

    private void saveProgress(String key, Object value) {
        if (busy || !allowed() || study == null) return;
        int version = generation;
        TreatmentStore local = store(system);
        String currentStudy = study.toString();
        busy = true;
        worker.execute(() -> {
            try {
                JSONObject update = new JSONObject(currentStudy).put(key, value);
                local.save(update, true);
                runOnUiThread(() -> {
                    if (!current(version) || !allowed()) return;
                    busy = false;
                    study = update;
                    detail(selected);
                    message("Saved on this device.");
                });
            } catch (Exception unavailable) {
                runOnUiThread(() -> {
                    if (!current(version) || !allowed()) return;
                    busy = false;
                    message("Could not save your changes.");
                });
            }
        });
    }

    @Override public void onBackPressed() {
        if (system.isEmpty() || verified() == null) { finish(); return; }
        if (!selected.isEmpty() && !cards.isEmpty()) {
            if (history.isEmpty()) index();
            else detail(history.removeLast());
        } else systems();
    }
}
