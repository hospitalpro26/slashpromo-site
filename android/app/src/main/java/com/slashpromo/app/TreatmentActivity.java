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
    private static final int SYSTEM_LIST = 0, CATEGORIES = 1, ALPHABETICAL = 2, BOOKMARKS = 3,
            TABLE = 4, DAILY = 5;
    private static final int QUICK = 0, CLINICAL = 1, EXAM = 2, COMPARE = 3;
    private int mode, question;
    private String compareId = "";
    private boolean revealed;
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
        offset = tab = mode = 0;
        resetAnswers();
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
        resetAnswers();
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
        resetAnswers();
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
        LinearLayout hero;
        if (tab == DAILY)
            hero = header("CMDT 2026  /  Exam practice", "Daily review",
                    "Up to ten topics. Due cards come first, followed by a random selection from " +
                    (all ? "your permitted systems." : name(scope) + "."));
        else if (tab == TABLE)
            hero = header("CMDT 2026  /  Adult medicine", "Treatment choices",
                    "Open a topic for doses, exceptions and escalation. Check local protocols before prescribing.");
        else hero = header("CMDT 2026  /  Adult medicine", all ? "Find a treatment" : name(scope),
                all ? "Search all permitted systems by condition, abbreviation or medicine."
                        : "Browse by category or name. Select a topic to review treatment.");
        output = column(this);
        body.addView(output, -1, -2);
        if (tab == DAILY) { results(); return; }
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

    private LinearLayout strip() { return strip(output); }

    private LinearLayout strip(LinearLayout parent) {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout items = row(this);
        scroll.addView(items, -2, -2);
        parent.addView(scroll, -1, -2);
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
        if (old) text(panel, "Earlier download. Update your offline copy for CMDT summaries and viva questions.", 14, AMBER, true);
        if (shelf != null && shelf.study == null)
            text(panel, "Progress is unavailable. Your study record was kept.", 14, AMBER, false);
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
        if (!search) {
            LinearLayout tools = row(this);
            output.addView(tools, -1, -2);
            compact(tools, "Daily review", tab == DAILY, () -> selectTab(DAILY));
            compact(tools, "Treatment table", tab == TABLE, () -> selectTab(TABLE));
            gap(output, 10);
        }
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
            } else if (tab == DAILY) daily(policy);
            else list(items);
        }
        if (!scope.isEmpty() && (!search || items.isEmpty())) button(output, "All systems", false, () -> enter(""));
    }

    private static String core(JSONObject card) {
        return card.optString("core", card.optString("first"));
    }

    private Button compact(LinearLayout rail, String title, boolean active, Runnable action) {
        Button button = button(rail, title, active, action);
        button.setPadding(dp(4), dp(8), dp(4), dp(8));
        button.setTextSize(14);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        if (rail.getChildCount() > 1) params.leftMargin = dp(6);
        button.setLayoutParams(params);
        button.setSelected(active);
        return button;
    }

    private void openTopic(TreatmentSearch.Entry entry, int view) {
        if (busy) return;
        if (pending.containsKey(entry.system)) { message("Wait for the download to finish."); return; }
        ExamPolicy policy = access();
        if (policy == null || !policy.allowsTreatment(entry.system)) return;
        system = entry.system;
        mode = view;
        history.clear();
        resetAnswers();
        detail(entry.id);
    }

    private JSONObject recall(TreatmentSearch.Entry item) {
        return shelves.get(item.system).study.optJSONObject(TreatmentRevision.key(item.id));
    }

    private TreatmentRevision.Round queue(ExamPolicy policy) {
        ArrayList<TreatmentSearch.Entry> list = new ArrayList<>();
        for (String slug : SYSTEMS) {
            if (!scope.isEmpty() && !slug.equals(scope)) continue;
            TreatmentShelf shelf = shelves.get(slug);
            if (shelf != null && shelf.study != null && policy.allowsTreatment(slug))
                list.addAll(shelf.entries);
        }
        return TreatmentRevision.daily(list, this::recall, TreatmentRevision.today(), member);
    }

    private void daily(ExamPolicy policy) {
        if (!pending.isEmpty()) {
            text(output, "Preparing your review…", 15, MUTED, false);
            return;
        }
        TreatmentRevision.Round round = queue(policy);
        LinearLayout panel = card(output);
        int remaining = round.items.size();
        text(panel, round.reviewed + " reviewed today  ·  " + remaining + " left", 18, INK, true);
        gap(panel, 8);
        if (remaining == 0) {
            text(panel, "No further cards in today’s round. You can still open Exam on any topic.", 15, TEAL, false);
            if (round.nextDue != Integer.MAX_VALUE)
                text(panel, "Next scheduled review " + dueLabel(round.nextDue) + ".", 15, MUTED, false);
            return;
        }
        int due = Math.min(remaining, round.overdue);
        text(panel, due + " due  ·  " + (remaining - due) + " new. Your answers stay on this device.", 14, MUTED, false);
        button(panel, "Start review", true, () -> openTopic(round.items.get(0), EXAM));
        for (TreatmentSearch.Entry item : round.items) {
            JSONObject state = recall(item);
            topic(item.title, name(item.system) + "  ·  " + (state == null ? "New" : "Due"),
                    () -> openTopic(item, EXAM));
        }
    }

    private static String dueLabel(int due) {
        int n = due - TreatmentRevision.today();
        return n <= 0 ? "due today" : n == 1 ? "tomorrow" : "in " + n + " days";
    }

    private void choiceRow(TreatmentSearch.Entry item, JSONObject card) {
        LinearLayout box = card(output);
        text(box, item.title, 17, INK, true);
        gap(box, 3);
        text(box, name(item.system) + "  ·  PDF p. " + card.optInt("page") + "   ›", 13, BLUE, true);
        gap(box, 10);
        text(box, card.has("core") ? "CMDT 2026" : "Initial treatment", 13, TEAL, true);
        text(box, core(card), 15, INK, false);
        if (card.has("core") && !core(card).equals(card.optString("first"))) {
            gap(box, 8);
            text(box, "Clinical approach", 13, TEAL, true);
            text(box, card.optString("first"), 15, INK, false);
        }
        gap(box, 8);
        text(box, card.optString("caution", card.optString("avoid")), 14, RED, false);
        clickable(box, WHITE, 18, BORDER, () -> openTopic(item, CLINICAL));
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
            if (tab == TABLE) {
                choiceRow(item, shelves.get(item.system).cards.get(item.id));
                continue;
            }
            if (marked(item)) sub += " · Bookmarked";
            if (shelves.get(item.system).study != null && recall(item) != null)
                sub += " · Review " + dueLabel(recall(item).optInt("due"));
            topic(item.title, sub, () -> openTopic(item, QUICK));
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

    private void resetAnswers() {
        question = 0;
        revealed = false;
        compareId = "";
    }

    private void showMode(int next) {
        if (busy || !allowed()) return;
        mode = next;
        resetAnswers();
        detail(selected);
    }

    private void modes(boolean compare) {
        LinearLayout rail = row(this);
        body.addView(rail, -1, -2);
        compact(rail, "30 sec", mode == QUICK, () -> showMode(QUICK));
        compact(rail, "Clinical", mode == CLINICAL, () -> showMode(CLINICAL));
        compact(rail, "Exam", mode == EXAM, () -> showMode(EXAM));
        if (compare) compact(rail, "Compare", mode == COMPARE, () -> showMode(COMPARE));
        gap(body, 12);
    }

    private void quick(JSONObject item) {
        section(item.has("core") ? "CMDT 2026  ·  Management" : "First-line treatment", core(item), TEAL, MINT, false);
        section("Watch out", item.optString("caution", item.optString("avoid")), RED, PALE_RED, false);
        section("Memory aid", item.optString("mnemonic"), BLUE, PALE_BLUE, false);
        updatePanel(item);
        if (item.has("core"))
            section("First-line treatment", item.optString("first"), TEAL, WHITE, true);
        section("Don’t confuse with", item.optString("compare"), BLUE, WHITE, true);
        section("Exam pearl", item.optString("pearl"), BLUE, WHITE, true);
    }

    private void updatePanel(JSONObject item) {
        String supplement = item.optString("update").trim();
        if (!supplement.isEmpty())
            section("Guideline update  ·  Supplement", supplement, BLUE, PALE_BLUE, false);
    }

    private void step(LinearLayout panel, int number, String title, String copy) {
        if (number > 1) gap(panel, 16);
        LinearLayout line = row(this);
        panel.addView(line, -1, -2);
        line.addView(badge(this, String.valueOf(number), WHITE, TEAL));
        TextView heading = text(line, title, 16, TEAL, true);
        heading.setPadding(dp(9), 0, 0, 0);
        gap(panel, 6);
        text(panel, copy, 16, INK, false);
    }

    private void clinical(JSONObject item) {
        if (item.has("core")) section("CMDT 2026  ·  Management", core(item), TEAL, MINT, false);
        updatePanel(item);
        LinearLayout path = card(body);
        text(path, "Clinical management", 19, INK, true);
        gap(path, 5);
        text(path, "Textbook and supplementary sources. Check individual dosing and local protocols.", 14, MUTED, false);
        gap(path, 16);
        int n = 1;
        step(path, n++, "First steps", item.optString("immediate"));
        step(path, n++, "First-line treatment", item.optString("first"));
        if (!item.optString("regimen").trim().isEmpty())
            step(path, n++, "Dose and duration", item.optString("regimen"));
        if (!item.optString("special").trim().isEmpty())
            step(path, n++, "Special situations and monitoring", item.optString("special"));
        step(path, n, "Alternatives and escalation", item.optString("alternative"));
        section("Precautions and common mistakes", item.optString("avoid"), RED, PALE_RED, false);
        section("Don’t confuse with", item.optString("compare"), BLUE, PALE_BLUE, false);
        section("Memory aid", item.optString("mnemonic"), TEAL, MINT, false);
        section("Exam pearl", item.optString("pearl"), BLUE, WHITE, true);
    }

    private void openRelated(String next) {
        if (busy || !allowed()) return;
        if (history.size() >= 20) history.removeFirst();
        history.addLast(selected);
        mode = QUICK;
        resetAnswers();
        detail(next);
    }

    private void comparisonRow(LinearLayout table, String label, List<JSONObject> cards,
                               java.util.function.Function<JSONObject, String> get) {
        boolean heading = label.isEmpty();
        if (!heading) {
            gap(table, 14);
            text(table, label, 13, MUTED, true);
            gap(table, 5);
        }
        LinearLayout line = row(this);
        table.addView(line, -1, -2);
        int[] shades = heading ? new int[]{TEAL, BLUE, NAVY} : new int[]{MINT, PALE_BLUE, BACKGROUND};
        for (int i = 0; i < cards.size(); i++) {
            TextView cell = text(this, get.apply(cards.get(i)), 15, heading ? WHITE : INK, heading);
            cell.setBackground(background(this, shades[i], 10, 0));
            cell.setPadding(dp(9), dp(10), dp(9), dp(10));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1);
            if (i != 0) params.leftMargin = dp(6);
            line.addView(cell, params);
        }
    }

    private void comparisons(JSONObject item, Map<String, JSONObject> cards, List<String> links) {
        JSONArray pairs = item.optJSONArray("pairs");
        boolean trio = links.size() > 1 && pairs != null && pairs.length() > 1
                && links.get(0).equals(pairs.optString(0)) && links.get(1).equals(pairs.optString(1));
        if (!links.contains(compareId)) compareId = trio ? "" : links.get(0);
        ArrayList<JSONObject> topics = new ArrayList<>();
        topics.add(item);
        if (compareId.isEmpty()) {
            topics.add(cards.get(links.get(0)));
            topics.add(cards.get(links.get(1)));
        } else topics.add(cards.get(compareId));
        if (links.size() > 1) {
            text(body, "Compare with", 15, INK, true);
            gap(body, 6);
            LinearLayout choices = strip(body);
            if (trio) chip(choices, "Suggested group", compareId.isEmpty(), () -> showMode(COMPARE));
            for (String option : links) {
                chip(choices, cards.get(option).optString("name"), compareId.equals(option), () -> {
                    if (busy || !allowed()) return;
                    compareId = option;
                    detail(selected);
                });
            }
            gap(body, 12);
        }
        LinearLayout panel = card(body);
        panel.setPadding(dp(10), dp(10), dp(10), dp(10));
        LinearLayout table = panel;
        if (topics.size() == 3) {
            text(panel, "Swipe sideways to compare all three.", 14, MUTED, false);
            gap(panel, 8);
            HorizontalScrollView scroll = new HorizontalScrollView(this);
            scroll.setFillViewport(true);
            panel.addView(scroll, -1, -2);
            table = column(this);
            scroll.addView(table, dp(552), -2);
        }
        comparisonRow(table, "", topics, r -> r.optString("name"));
        comparisonRow(table, "Recognition", topics, r -> r.optString("cue", r.optString("overview")));
        if (item.has("core")) comparisonRow(table, "CMDT 2026", topics, r -> r.optString("core", "—"));
        comparisonRow(table, "First-line approach", topics, r -> r.optString("first"));
        comparisonRow(table, "Precautions", topics, r -> r.optString("caution", r.optString("avoid")));
        comparisonRow(table, "Alternatives and escalation", topics, r -> r.optString("alternative"));
        comparisonRow(table, "Memory aid", topics, r -> r.optString("mnemonic"));
        boolean update = false;
        for (JSONObject topic : topics) if (!topic.optString("update").isEmpty()) update = true;
        if (update) comparisonRow(table, "Supplementary guidance", topics, r -> r.optString("update", "—"));
        comparisonRow(table, "CMDT PDF pages", topics, r -> String.valueOf(r.optInt("page")));
        for (int i = 1; i < topics.size(); i++) {
            JSONObject target = topics.get(i);
            button(panel, "Open " + target.optString("name"), false, () -> openRelated(target.optString("id")));
        }
        section("Don’t confuse with", item.optString("compare"), BLUE, PALE_BLUE, false);
    }

    private void exam(JSONObject item, JSONObject study) {
        ArrayList<String[]> questions = new ArrayList<>();
        if (item.has("viva")) questions.add(new String[]{item.optString("viva"), item.optString("answer")});
        questions.add(new String[]{"What do you assess or do first?", item.optString("immediate")});
        questions.add(new String[]{"Which initial treatment would you choose?", item.optString("first")});
        if (!item.optString("regimen").trim().isEmpty())
            questions.add(new String[]{"What dose or duration should you remember?", item.optString("regimen")});
        questions.add(new String[]{"When would you change course or escalate care?", item.optString("alternative")});
        if (item.has("special"))
            questions.add(new String[]{"What needs extra care or monitoring?", item.optString("special")});
        questions.add(new String[]{"Which pitfall could change management?", item.optString("avoid")});
        questions.add(new String[]{"Which features help distinguish similar conditions?", item.optString("compare")});
        if (question >= questions.size()) question = 0;
        String[] prompt = questions.get(question);
        LinearLayout panel = card(body);
        text(panel, "VIVA   ·   " + (question + 1) + " OF " + questions.size(), 12, TEAL, true);
        gap(panel, 9);
        text(panel, prompt[0], 18, INK, true);
        if (revealed) {
            gap(panel, 12);
            text(panel, "Model answer", 14, TEAL, true);
            gap(panel, 4);
            text(panel, prompt[1], 16, INK, false);
            if (question == 2 && !item.optString("update").isEmpty()) {
                gap(panel, 8);
                text(panel, "Supplementary guidance", 14, BLUE, true);
                text(panel, item.optString("update"), 15, INK, false);
            }
        }
        button(panel, revealed ? "Hide answer" : "Reveal answer", !revealed, () -> {
            if (busy || !allowed()) return;
            revealed = !revealed;
            detail(selected);
        });
        LinearLayout navigation = row(this);
        panel.addView(navigation, -1, -2);
        if (question > 0) compact(navigation, "Previous", false, () -> nextQuestion(-1, questions.size()));
        compact(navigation, question + 1 < questions.size() ? "Next question" : "Start again", false,
                () -> nextQuestion(1, questions.size()));
        if (revealed && study != null) {
            LinearLayout rating = card(body);
            text(rating, "How well did you recall this topic?", 16, INK, true);
            gap(rating, 6);
            boolean advance = tab == DAILY && history.isEmpty();
            text(rating, advance ? "Choose the next review interval to continue the round."
                    : "Rate the whole topic to schedule your next review.", 14, MUTED, false);
            String key = TreatmentRevision.key(selected);
            JSONObject previous = study.optJSONObject(key);
            int today = TreatmentRevision.today();
            if (previous != null && previous.optInt("day") == today)
                text(rating, "Next review " + dueLabel(previous.optInt("due")) + ". Rating again replaces today’s grade.", 14, TEAL, true);
            for (int i = 0; i < 4; i += 2) {
                LinearLayout choices = row(this);
                rating.addView(choices, -1, -2);
                for (int j = i; j < i + 2; j++) {
                    int choice = j;
                    int days = TreatmentRevision.interval(previous, choice, today);
                    String date = days == 1 ? "1 day" : days + " days";
                    compact(choices, TreatmentRevision.GRADES[choice] + " · " + date, false, () -> {
                        if (busy || !allowed()) return;
                        try {
                            saveProgress(key, TreatmentRevision.grade(previous, choice, TreatmentRevision.today()), advance);
                        } catch (org.json.JSONException e) { message("Could not schedule a review."); }
                    });
                }
            }
        }
        if (tab == DAILY) button(body, "Back to daily review", false, () -> { if (!busy && allowed()) browse(); });
    }

    private void nextQuestion(int direction, int count) {
        if (busy || !allowed()) return;
        question = (question + direction + count) % count;
        revealed = false;
        detail(selected);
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
        List<String> related = TreatmentRevision.comparisons(item, cards);
        if (mode == COMPARE && related.isEmpty()) mode = QUICK;
        String summary = mode == CLINICAL ? item.optString("overview") : mode == EXAM
                ? "Recall the answer before revealing it." : mode == COMPARE
                ? "Compare clinical clues and treatment side by side." : item.optString("cue", item.optString("overview"));
        header("CMDT 2026  /  " + item.optString("category", name(system)), item.optString("name"), summary);
        modes(!related.isEmpty());
        if (shelf.legacy)
            text(body, "Earlier download. Update your offline copy from the system index.", 14, AMBER, false);
        if (mode == CLINICAL) clinical(item);
        else if (mode == COMPARE) comparisons(item, cards, related);
        else if (mode == EXAM) {
            exam(item, study);
            // Notes, source labels and related diagnoses can disclose an answer.
            if (!revealed) return;
        } else quick(item);
        if (mode != COMPARE && mode != EXAM && !related.isEmpty()) {
            LinearLayout links = card(body);
            text(links, "Related conditions", 16, INK, true);
            for (String other : related)
                button(links, "Compare with " + cards.get(other).optString("name"), false, () -> {
                    if (busy || !allowed()) return;
                    mode = COMPARE;
                    compareId = other;
                    detail(selected);
                });
        }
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
        text(refs, "Summaries for adult exam revision. Memory aids and questions are study tools. Check local guidance before clinical use.", 14, MUTED, false);
        if (ExamPolicy.originalPdf(this, member)) {
            button(refs, "Open original CMDT PDF", true, () -> {
                if (!allowed()) return;
                if (!ExamPolicy.originalPdf(this, member)) { refresh(); return; }
                startActivity(new Intent(this, CmdtActivity.class)
                        .putExtra("treatmentPage", pageNumber).putExtra("treatmentSystem", system));
            });
        } else text(refs, "Original PDF requires separate owner permission.", 14, AMBER, true);
        JSONArray sources = item.optJSONArray("sources");
        if (sources.length() > 0) {
            gap(refs, 14);
            text(refs, "Supplementary references", 15, BLUE, true);
        }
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
        button(body, "All " + name(system) + " conditions", false, () -> { if (!busy && allowed()) enter(system); });
    }

    private void saveProgress(String key, Object value) {
        saveProgress(key, value, false);
    }

    private void saveProgress(String key, Object value, boolean advance) {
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
                    if (advance) {
                        ExamPolicy latest = access();
                        if (latest == null) return;
                        TreatmentRevision.Round round = queue(latest);
                        if (round.items.isEmpty()) browse();
                        else openTopic(round.items.get(0), EXAM);
                    } else detail(selected);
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
        if (busy && !selected.isEmpty()) return;
        if (!selected.isEmpty()) {
            if (history.isEmpty() || !shelves.containsKey(system)) browse();
            else {
                String last = history.removeLast();
                resetAnswers();
                compareId = selected;
                mode = COMPARE;
                detail(last);
            }
        } else if (!query.isEmpty()) { query = ""; offset = 0; browse(); }
        else if (!group.isEmpty() || !letter.isEmpty()) selectTab(tab);
        else if (!scope.isEmpty() && tab != CATEGORIES) selectTab(CATEGORIES);
        else if (!scope.isEmpty()) enter("");
        else if (tab != SYSTEM_LIST) selectTab(SYSTEM_LIST);
        else finish();
    }
}
