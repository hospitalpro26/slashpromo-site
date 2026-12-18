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
import android.os.Handler;
import android.os.Looper;
import android.widget.HorizontalScrollView;
import android.widget.Button;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.Comparator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.LinkedHashMap;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;
import static com.slashpromo.app.OwnerUi.*;

/** Home entry with the same Google, one-time code and offline exam ticket as the readers. */
public final class TreatmentActivity extends BookApprovalActivity {
    private static final String TITLE = "Latest Treatment & Guidelines";
    private final ExamAccessMonitor monitor = new ExamAccessMonitor(this, this::showExamLock, this::refresh);
    private static final String[] SYSTEMS = {"neurology", "cardiology"};
    private static final int PAGE = 12;
    private static final int SYSTEM_LIST = 0, CATEGORIES = 1, ALPHABETICAL = 2, BOOKMARKS = 3;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService readers = Executors.newFixedThreadPool(2);
    private final Map<String, TreatmentShelf> shelves = new LinkedHashMap<>();
    private final Map<String, Future<?>> pending = new LinkedHashMap<>();
    private final Map<String, String> errors = new LinkedHashMap<>();
    private final ArrayDeque<String> history = new ArrayDeque<>();
    private final Runnable redraw = this::results;
    private String member = "", scope = "", system = "", selected = "", query = "";
    private String group = "", letter = "";
    private int tab, offset, visit, request, revision;
    private LinearLayout output;
    private Future<?> matching;
    private boolean consumedQuery;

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
        scope = system = selected = query = group = letter = "";
        history.clear();
        offset = tab = 0;
        releaseIndexes();
    }

    private void cancelSearch() {
        request++;
        main.removeCallbacks(redraw);
        if (matching != null) matching.cancel(true);
        matching = null;
    }

    private void releaseIndexes() {
        visit++;
        cancelSearch();
        for (Future<?> work : pending.values()) work.cancel(true);
        pending.clear();
        errors.clear();
        shelves.clear();
        output = null;
    }

    @Override void screen(String title) {
        cancelSearch();
        output = null;
        super.screen(title);
    }

    @Override protected void onStop() {
        monitor.stop();
        releaseIndexes();
        super.onStop();
    }

    @Override protected void onDestroy() {
        readers.shutdownNow();
        super.onDestroy();
    }

    @Override void refresh() {
        monitor.stop();
        releaseIndexes();
        super.refresh();
    }

    @Override void approved(String account, String token) {
        if (!account.equals(member)) resetIndex();
        approvedAccount = member = account;
        approvedSession = token;
        ExamPolicy policy = verified();
        if (policy == null) { showExamLock(); return; }
        revision = policy.revision;
        monitor.start();
        if (!policy.treatmentEnabled || (!scope.isEmpty() && !policy.allowsTreatment(scope))
                || (!system.isEmpty() && !policy.allowsTreatment(system))) resetIndex();
        if (!consumedQuery) {
            consumedQuery = true;
            String term = getIntent().getStringExtra("query");
            if (term != null && policy.treatmentEnabled) query = term.substring(0, Math.min(120, term.length()));
        }
        if (selected.isEmpty()) browse();
        else {
            screen(name(system));
            message("Opening condition…");
            load(system, false);
        }
    }

    private ExamPolicy verified() {
        if (!foreground || approvedSession.isEmpty() || !approvedSession.equals(client.session())
                || !approvedAccount.equals(offlineAccount())) return null;
        return ExamPolicy.current(this);
    }

    private boolean allowed() {
        ExamPolicy policy = verified();
        if (policy == null) { showExamLock(); return false; }
        if (policy.revision != revision || !policy.allowsTreatment(system)) { refresh(); return false; }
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

    private ExamPolicy access() {
        ExamPolicy policy = verified();
        if (policy == null) { showExamLock(); return null; }
        if (policy.revision != revision) { refresh(); return null; }
        return policy;
    }

    // At most one read per permitted system. The visit number prevents an earlier
    // account, permission revision or backgrounded screen from supplying results.
    private void load(String slug, boolean save) {
        ExamPolicy policy = access();
        if (policy == null || !policy.allowsTreatment(slug) || pending.containsKey(slug)) return;
        TreatmentStore local = store(slug);
        int version = visit;
        String token = approvedSession;
        errors.remove(slug);
        boolean disk = !save && local.downloaded();
        pending.put(slug, readers.submit(() -> {
            boolean denied = false;
            TreatmentShelf ready = null;
            try {
                if (!token.equals(client.session()) || !ExamPolicy.treatment(this, slug)) return;
                JSONObject pack;
                if (disk) pack = local.read(false);
                else {
                    android.net.ConnectivityManager manager = getSystemService(android.net.ConnectivityManager.class);
                    if (manager != null && manager.getActiveNetwork() == null) throw new java.io.IOException();
                    AccountClient.Result result = client.request("/v1/exam-preparation/treatment/" + slug, null, token);
                    denied = result.status == 401 || result.status == 403;
                    if (!result.ok()) throw new java.io.IOException();
                    pack = result.body;
                }
                ready = new TreatmentShelf(slug, pack, local, save);
            } catch (Exception unavailable) { /* Keep any previous validated copy. */ }
            finally {
                TreatmentShelf value = ready;
                boolean lost = denied;
                runOnUiThread(() -> {
                    if (version != visit || !foreground || isFinishing() || isDestroyed()) return;
                    pending.remove(slug);
                    ExamPolicy active = access();
                    if (active == null) return;
                    if (lost || !active.allowsTreatment(slug)) {
                        clearBook();
                        screen(TITLE);
                        message("Access changed. Reconnect and check your permissions.");
                        button(body, "Check access", true, this::refresh);
                        return;
                    }
                    if (value != null) {
                        shelves.put(slug, value);
                        if (save && output != null) message(name(slug) + " saved for offline study.");
                    } else errors.put(slug, disk ? "Could not verify the offline copy." :
                            local.downloaded() ? "Update unavailable. Your earlier copy is kept." :
                            "Not searched. No offline download is available. Connect to load this system.");
                    if (output != null) results();
                    else if (slug.equals(system) && !selected.isEmpty()) {
                        if (value != null) detail(selected);
                        else browse();
                    }
                });
            }
        }));
    }

    private void enter(String slug) {
        scope = slug;
        selectTab(scope.isEmpty() ? SYSTEM_LIST : CATEGORIES);
    }

    private void selectTab(int mode) {
        tab = mode;
        group = letter = query = "";
        offset = 0;
        browse();
    }

    private void browse() {
        selected = system = "";
        history.clear();
        screen(scope.isEmpty() ? TITLE : name(scope));
        ExamPolicy policy = access();
        if (policy == null) return;
        if (!policy.treatmentEnabled || (!scope.isEmpty() && !policy.allowsTreatment(scope))) {
            message(policy.treatmentKnown ? "The owner has restricted treatment access for this member."
                    : "Connect to refresh your treatment permissions.");
            button(body, "Check access", true, this::refresh);
            return;
        }
        boolean all = scope.isEmpty();
        LinearLayout hero = header("CMDT 2026  /  Adult medicine", all ? "Find a treatment" : name(scope),
                all ? "Search all permitted systems by condition, abbreviation or medicine."
                        : "Browse by category or name. Select a topic to review treatment.");
        EditText field = new EditText(this);
        styleField(field);
        field.setSaveEnabled(false);
        field.setSingleLine(true);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
        field.setHint(all ? "Search all permitted systems" : "Search " + name(scope));
        field.setText(query);
        field.setSelection(field.getText().length());
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        field.setTag("treatment-search");
        gap(hero, 6);
        hero.addView(field);
        output = column(this);
        body.addView(output, -1, -2);
        int version = generation;
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (!current(version) || output == null) return;
                cancelSearch();
                query = s.toString();
                offset = 0;
                output.removeAllViews();
                main.postDelayed(redraw, 165);
            }
        });
        results();
    }

    private LinearLayout strip() {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout items = row(this);
        scroll.addView(items, -2, -2);
        output.addView(scroll, -1, -2);
        return items;
    }

    private void chip(LinearLayout strip, String title, boolean active, Runnable click) {
        Button item = button(strip, title, active, click);
        item.setSingleLine(true);
        item.setMinWidth(dp(44));
        item.setMinimumWidth(dp(44));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.rightMargin = dp(6);
        item.setLayoutParams(params);
        if (active) item.post(() -> {
            if (strip.getParent() instanceof HorizontalScrollView)
                ((HorizontalScrollView) strip.getParent()).scrollTo(Math.max(0, item.getLeft() - dp(50)), 0);
        });
    }

    private void status(String slug, boolean chooser) {
        TreatmentShelf shelf = shelves.get(slug);
        boolean saved = store(slug).downloaded();
        boolean loading = pending.containsKey(slug);
        String error = errors.get(slug);
        boolean old = shelf != null && shelf.legacy && saved;
        if (!chooser && !loading && error == null && !old && (shelf == null || shelf.study != null)) return;
        LinearLayout panel = card(output);
        text(panel, name(slug), 18, INK, true);
        gap(panel, 4);
        String count = shelf == null ? "" : shelf.cards.size() + " conditions · ";
        text(panel, count + (loading ? "Loading…" : saved ? "Downloaded" : "Online"), 14, TEAL, true);
        if (old) text(panel, "Earlier download. Update your offline copy for the expanded index.", 14, AMBER, true);
        if (error != null) text(panel, error, 14, AMBER, false);
        if (shelf != null && shelf.study == null)
            text(panel, "Personal notes unavailable. Existing data was kept.", 14, AMBER, false);
        if (chooser) button(panel, "Open " + name(slug), true, () -> enter(slug));
        if (!loading && (chooser || old || error != null)) {
            if (!saved && error != null) button(panel, "Retry online", false, () -> {
                load(slug, false);
                results();
            });
            button(panel, saved ? "Update offline copy" : "Download for offline study", false, () -> {
                load(slug, true);
                results();
            });
        }
    }

    private void results() {
        if (output == null || !foreground) return;
        cancelSearch();
        ExamPolicy policy = access();
        if (policy == null) return;
        output.removeAllViews();
        String term = query.trim();
        boolean search = !term.isEmpty();
        boolean chooser = !search && tab == SYSTEM_LIST;
        LinearLayout tabs = strip();
        if (search) {
            chip(tabs, "Clear search", false, () -> { query = ""; offset = 0; browse(); });
            if (!scope.isEmpty()) chip(tabs, "Search all systems", false, () -> {
                scope = group = letter = "";
                tab = SYSTEM_LIST;
                offset = 0;
                browse();
            });
        } else {
            if (scope.isEmpty()) chip(tabs, "Systems", chooser, () -> selectTab(SYSTEM_LIST));
            chip(tabs, "Categories", tab == CATEGORIES, () -> selectTab(CATEGORIES));
            chip(tabs, "A–Z", tab == ALPHABETICAL, () -> selectTab(ALPHABETICAL));
            chip(tabs, "Bookmarks", tab == BOOKMARKS, () -> selectTab(BOOKMARKS));
        }
        gap(output, 12);
        ArrayList<TreatmentSearch.Entry> items = new ArrayList<>();
        int available = 0;
        for (String slug : SYSTEMS) {
            if (!scope.isEmpty() && !scope.equals(slug)) continue;
            if (!policy.allowsTreatment(slug)) {
                if (chooser) text(card(output), name(slug) + " · Locked by the owner", 15, MUTED, true);
                continue;
            }
            available++;
            TreatmentShelf shelf = shelves.get(slug);
            if (shelf == null && !pending.containsKey(slug) && !errors.containsKey(slug)
                    && (!chooser || store(slug).downloaded())) load(slug, false);
            if (output == null) return;
            status(slug, chooser);
            if (shelf != null) items.addAll(shelf.entries);
        }
        if (available == 0) {
            text(output, "No treatment systems are currently enabled for this account.", 15, MUTED, false);
        } else if (chooser) {
            text(output, "For study only. Check current local protocols, doses and patient factors before prescribing. Offline access requires a valid exam approval.", 14, MUTED, false);
        } else if (!items.isEmpty()) {
            if (search) {
                int expected = request;
                text(output, "Ranking results…", 14, MUTED, false);
                LinearLayout target = output;
                View progress = output.getChildAt(output.getChildCount() - 1);
                matching = worker.submit(() -> {
                    List<TreatmentSearch.Hit> hits = TreatmentSearch.find(items, term);
                    runOnUiThread(() -> {
                        if (expected != request || output != target || !foreground) return;
                        ExamPolicy latest = access();
                        if (latest == null) return;
                        for (TreatmentSearch.Entry entry : items)
                            if (!latest.allowsTreatment(entry.system)) { refresh(); return; }
                        target.removeView(progress);
                        rows(hits);
                        if (!scope.isEmpty()) button(output, "All systems", false, () -> enter(""));
                    });
                });
            } else list(items);
        }
        if (!scope.isEmpty() && (!search || items.isEmpty())) button(output, "All systems", false, () -> enter(""));
    }

    private String categoryKey(TreatmentSearch.Entry e) { return e.system + "/" + e.category; }

    private void list(ArrayList<TreatmentSearch.Entry> items) {
        if (tab == CATEGORIES) {
            Map<String, Integer> groups = new LinkedHashMap<>();
            for (TreatmentSearch.Entry item : items) {
                String key = categoryKey(item);
                groups.put(key, groups.getOrDefault(key, 0) + 1);
            }
            if (group.isEmpty() || !groups.containsKey(group)) {
                String previous = "";
                int i = 0;
                if (offset >= groups.size()) offset = 0;
                for (Map.Entry<String, Integer> entry : groups.entrySet()) {
                    if (i++ < offset) continue;
                    if (i > offset + PAGE) break;
                    String key = entry.getKey();
                    String slug = key.substring(0, key.indexOf('/'));
                    if (scope.isEmpty() && !previous.equals(slug)) {
                        text(output, name(slug), 17, INK, true);
                        gap(output, 8);
                    }
                    previous = slug;
                    int n = entry.getValue();
                    topic(key.substring(key.indexOf('/') + 1), n + (n == 1 ? " condition" : " conditions"), () -> {
                        group = key;
                        offset = 0;
                        browse();
                    });
                }
                if (offset > 0) button(output, "Previous categories", false, () -> { offset -= PAGE; browse(); });
                if (offset + PAGE < groups.size())
                    button(output, "More categories", true, () -> { offset += PAGE; browse(); });
                return;
            }
            items.removeIf(item -> !group.equals(categoryKey(item)));
            text(output, group.substring(group.indexOf('/') + 1), 18, INK, true);
        } else {
            items.sort(Comparator.comparing(item -> item.key));
            if (tab == ALPHABETICAL) {
                TreeSet<String> letters = new TreeSet<>();
                for (TreatmentSearch.Entry e : items) letters.add(e.letter);
                LinearLayout alphabet = strip();
                chip(alphabet, "All", letter.isEmpty(), () -> selectTab(ALPHABETICAL));
                for (String initial : letters) chip(alphabet, initial, letter.equals(initial), () -> {
                    letter = initial;
                    offset = 0;
                    browse();
                });
                if (!letter.isEmpty()) items.removeIf(item -> !item.letter.equals(letter));
            } else if (tab == BOOKMARKS) items.removeIf(item -> !marked(item));
        }
        List<TreatmentSearch.Hit> rows = new ArrayList<>();
        for (TreatmentSearch.Entry entry : items) rows.add(new TreatmentSearch.Hit(entry, 0, ""));
        rows(rows);
    }

    private boolean marked(TreatmentSearch.Entry item) {
        TreatmentShelf shelf = shelves.get(item.system);
        return shelf != null && shelf.study != null && shelf.study.optBoolean("mark." + item.id);
    }

    private void rows(List<TreatmentSearch.Hit> hits) {
        int count = hits.size();
        if (count == 0) {
            text(output, query.trim().isEmpty() && tab == BOOKMARKS ? "No bookmarks yet."
                    : "No matching conditions. Try a different name, abbreviation or medicine.", 15, MUTED, false);
            return;
        }
        if (offset >= count) offset = 0;
        int end = Math.min(offset + PAGE, count);
        gap(output, 8);
        text(output, (offset + 1) + "–" + end + " of " + count + (query.trim().isEmpty() ? " topics" : " matches"), 14, MUTED, true);
        gap(output, 10);
        for (int i = offset; i < end; i++) {
            TreatmentSearch.Hit hit = hits.get(i);
            TreatmentSearch.Entry item = hit.entry;
            String sub = hit.reason.isEmpty() ? item.category : hit.reason;
            if (scope.isEmpty() && !sub.equals(name(item.system))) sub = name(item.system) + " · " + sub;
            if (!sub.startsWith("PDF page ") && !sub.contains("· PDF page ")) {
                TreatmentShelf shelf = shelves.get(item.system);
                sub += " · PDF " + shelf.cards.get(item.id).optInt("page");
            }
            if (marked(item)) sub += " · Bookmarked";
            topic(item.title, sub, () -> { system = item.system; detail(item.id); });
        }
        if (offset > 0) button(output, "Previous results", false, () -> { offset -= PAGE; browse(); });
        if (end < count) button(output, "Next results", true, () -> { offset += PAGE; browse(); });
    }

    private void topic(String title, String sub, Runnable open) {
        LinearLayout box = card(output);
        text(box, title, 17, INK, true);
        gap(box, 5);
        text(box, sub + "   ›", 14, TEAL, true);
        clickable(box, WHITE, 18, BORDER, open);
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
        TreatmentShelf shelf = shelves.get(system);
        if (shelf == null || !shelf.cards.containsKey(id)) { browse(); return; }
        LinkedHashMap<String, JSONObject> cards = shelf.cards;
        JSONObject study = shelf.study;
        JSONObject item = cards.get(id);
        selected = id;
        screen(name(system));
        header("CMDT 2026  /  " + item.optString("category", name(system)), item.optString("name"), item.optString("overview"));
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
        button(body, "All " + name(system) + " conditions", false, () -> enter(system));
    }

    private void saveProgress(String key, Object value) {
        if (busy || !allowed()) return;
        TreatmentShelf shelf = shelves.get(system);
        if (shelf == null || shelf.study == null) return;
        int version = generation;
        TreatmentStore local = store(system);
        String currentStudy = shelf.study.toString();
        busy = true;
        worker.execute(() -> {
            try {
                JSONObject update = new JSONObject(currentStudy).put(key, value);
                local.save(update, true);
                runOnUiThread(() -> {
                    shelf.study = update;
                    if (!current(version) || !allowed()) return;
                    busy = false;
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
        if (verified() == null) { finish(); return; }
        if (!selected.isEmpty()) {
            if (history.isEmpty() || !shelves.containsKey(system)) browse();
            else detail(history.removeLast());
        } else if (!query.isEmpty()) { query = ""; offset = 0; browse(); }
        else if (!group.isEmpty() || !letter.isEmpty()) selectTab(tab);
        else if (!scope.isEmpty()) enter("");
        else if (tab != SYSTEM_LIST) selectTab(SYSTEM_LIST);
        else finish();
    }
}
