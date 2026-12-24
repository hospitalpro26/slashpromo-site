package com.slashpromo.app;

import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.os.Bundle;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Future;

public final class ShortCaseBookActivity extends ShortCaseScreen {
    private static final int COLLECTIONS_PER_RANGE = 10;
    private static final String TITLE = "Short Cases in Clinical Medicine";
    private final Handler timer = new Handler(Looper.getMainLooper());
    private WebView reader;
    private LinearLayout readingControls, reviewControls;
    private boolean fullScreen;
    private int savedSystemUi, readingTextSize=150;
    private volatile Chapter chapter;
    private String approvedAccount = "", approvedSession = "", returningSession = "";
    private ReadingPlace pausedPlace;
    private ShortCaseOffline offline;
    private ShortCaseOffline.Grant grant;
    private boolean offlineMenu, pausedOffline;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        offline = new ShortCaseOffline(this, client);
    }

    private boolean disconnected() {
        ConnectivityManager network = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        return network != null && network.getActiveNetwork() == null;
    }

    private ShortCaseOffline.Grant cached(String token) {
        try { return offline.current(token); }
        catch (Exception unavailable) { return null; }
    }

    @Override protected void onStop() {
        if (reader != null && chapter != null) {
            pausedPlace = rememberPlace();
            returningSession = chapter.token;
            pausedOffline = chapter.offline;
        }
        if (menu == Menu.TOPICS) saveTopicPosition();
        super.onStop();
    }

    @Override void refresh() {
        if (!requireExamAccess()) return;
        screen(TITLE);
        String token = client.session();
        if (token.isEmpty()) { signIn(); return; }
        if (disconnected() && showDownloads(token)) return;
        message("Checking book access…");
        call(ShortCaseService.ACCESS, null, result -> {
            if (result == null || !result.ok()) {
                if ((result == null || result.status >= 500) && showDownloads(token)) return;
                if (result != null && result.status == 403) { clearExamState(); showExamLock(); return; }
                retry(failure(result) + " Connect to verify or renew offline access.");
                return;
            }
            String status = result.body.optString("status");
            String account = result.body.optString("accountId");
            if (!"approved".equals(status) || !ExamPolicy.allowed(this, "short-cases", account)) {
                clearExamState(); showExamLock(); return;
            }
            try { grant = offline.accept(account, result.body.optInt("revision"), token); }
            catch (Exception unavailable) { grant = null; }
            offlineMenu = false;
            showAccess(account);
        });
    }

    private boolean showDownloads(String token) {
        grant = cached(token);
        if (grant == null) return false;
        offlineMenu = true;
        showAccess(grant.account);
        return true;
    }

    @Override void clearExamState() {
        StudySharing.section(this, "");
        if (reader != null && chapter != null) rememberPlace();
        timer.removeCallbacksAndMessages(null);
        approvedAccount = approvedSession = returningSession = "";
        grant = null;
        pausedPlace = null;
        offlineMenu = pausedOffline = false;
        resetNavigation();
    }

    private boolean requireReaderAccess() {
        if (!foreground || isFinishing() || isDestroyed() || !requireExamAccess()) return false;
        if (approvedAccount.isEmpty() || approvedSession.isEmpty() || !approvedSession.equals(client.session())) {
            refresh(); return false;
        }
        return true;
    }

    private void showAccess(String accountId) {
        if (!requireExamAccess()) return;
        if (!ExamPolicy.allowed(this, "short-cases", accountId)) { showExamLock(); return; }
        screen(TITLE);
        if (!approvedAccount.isEmpty() && !approvedAccount.equals(accountId)) resetNavigation();
        approvedAccount = accountId;
        approvedSession = client.session();
        StudySharing.section(this, "short");
        if(ClinicalRevisionSource.launched(this)){
            RecallReview.Focus focus=ClinicalRevisionSource.target(getIntent(),approvedAccount,"short-cases");
            if(focus==null || ReadingPlace.recallPlace(focus.id())==null){finish();return;}
            reviewPlace(focus);
            return;
        }
        if (!returningSession.equals(approvedSession)) pausedPlace = null;
        if (pausedPlace != null) {
            ReadingPlace returning = pausedPlace;
            pausedPlace = null;
            boolean local = pausedOffline || offlineMenu;
            if (!local || offline.saved(grant, returning.system)) {
                openChapter(returning, local);
                return;
            }
        }
        readingOptions();
    }

    private enum Menu { HOME, GROUP, DOWNLOADS, TOPICS }
    private Menu menu = Menu.HOME;
    private ShortCaseChapter.Section group = ShortCaseChapter.Section.SHORT_CASES;
    private ShortCaseChapter selected;
    private String groupQuery = "", topicQuery = "";
    private int groupScroll, topicIndex, topicOffset, series;
    private ShortCaseSearchDialog topicPanel;

    private void resetNavigation() {
        menu = Menu.HOME;
        selected = null;
        groupQuery = topicQuery = "";
        groupScroll = topicIndex = topicOffset = series = 0;
    }

    private int count(ShortCaseChapter.Section section) {
        int total = 0;
        for (ShortCaseChapter unit : ShortCaseChapter.values())
            if ((section == null || unit.section == section) && (!offlineMenu || offline.saved(grant, unit))) total++;
        return total;
    }

    private void readingOptions() {
        if (offlineMenu && menu == Menu.DOWNLOADS) message("Offline · downloaded material");
        if (menu == Menu.TOPICS && selected != null && offlineMenu && !offline.saved(grant, selected)) menu = Menu.GROUP;
        switch (menu) {
            case HOME: home(); break;
            case GROUP: case DOWNLOADS: directory(); break;
            case TOPICS: topics(); break;
        }
    }

    private void switchMenu(Menu next) {
        if (!requireReaderAccess()) return;
        menu = next;
        showAccess(approvedAccount);
    }

    private RecallReview review() {
        return RecallReview.book(this,approvedAccount,"short-cases");
    }

    private void reviewPlace(RecallReview.Focus focus) {
        if(!requireReaderAccess())return;
        ReadingPlace place=ReadingPlace.recallPlace(focus.id());
        if(place==null)return;
        boolean local=offline.saved(grant,place.system);
        if(offlineMenu&&!local){message("Download this chapter to revise it offline.");return;}
        openChapter(place,local,focus);
    }

    private void home() {
        ShortCaseLibraryUi.toolbar(this, "Exam", "Downloads", R.drawable.sc_download, () -> {
            groupQuery = ""; groupScroll = 0; switchMenu(Menu.DOWNLOADS);
        });
        boolean compact = ShortCaseLibraryUi.compact(this);
        if (offlineMenu) ShortCaseLibraryUi.offlineBadge(this);
        ShortCaseLibraryUi.title(body, TITLE, compact ? 25 : 33);
        OwnerUi.text(body, "ABM Abdullah · Sixth Edition", compact ? 15 : 17, ShortCaseLibraryUi.MUTED, false);
        OwnerUi.gap(body, compact ? 9 : 17);
        ShortCaseLibraryUi.searchAction(body, "Search the whole book", () -> {
            selected = null; topicQuery = ""; topicIndex = topicOffset = 0; switchMenu(Menu.TOPICS);
        });
        review().menu(body,id->{
            ReadingPlace place=ReadingPlace.recallPlace(id);
            if(place==null || (offlineMenu&&!offline.saved(grant,place.system)))return null;
            return place.label();
        },this::reviewPlace,this::showDialog);
        ReadingPlace saved = ReadingPlace.load(bookmarks(), approvedAccount);
        if (saved != null && (!offlineMenu || offline.saved(grant, saved.system))) {
            OwnerUi.gap(body, compact ? 10 : 18);
            ShortCaseLibraryUi.resume(body, saved.system.title, () -> openChapter(saved, offline.saved(grant, saved.system)));
        }
        OwnerUi.gap(body, compact ? 12 : 20);
        ShortCaseLibraryUi.title(body, "Browse the book", compact ? 20 : 23);
        OwnerUi.gap(body, compact ? 5 : 8);
        LinearLayout rows = ShortCaseLibraryUi.rows(body);
        for (ShortCaseChapter.Section section : ShortCaseChapter.Section.values()) {
            int n = count(section);
            if (offlineMenu && n == 0) continue;
            boolean collections = section == ShortCaseChapter.Section.SYSTEM_WISE;
            int icon = collections ? R.drawable.sc_collections : section == ShortCaseChapter.Section.SHORT_CASES
                    ? R.drawable.sc_clinical : R.drawable.sc_interpretations;
            String noun = collections ? (n == 1 ? " collection" : " collections") : (n == 1 ? " chapter" : " chapters");
            ShortCaseLibraryUi.row(rows, ShortCaseLibraryUi.group(section), n + noun, icon, ShortCaseLibraryUi.tint(icon), "", () -> {
                group = section; groupQuery = ""; groupScroll = 0;
                series = 0;
                switchMenu(Menu.GROUP);
            });
        }
        if (offlineMenu && count(null) == 0) {
            OwnerUi.text(body, "Connect to download your first chapter.", 16, OwnerUi.INK, false);
            OwnerUi.button(body, "Check connection", false, this::refresh);
        }
    }

    private void accessFooter() {
        OwnerUi.gap(body, 18);
        if (grant != null) {
            String date = java.text.DateFormat.getDateInstance().format(new java.util.Date(grant.expires));
            OwnerUi.text(body, "Offline access until " + date, 13, ShortCaseLibraryUi.MUTED, false);
        } else OwnerUi.text(body, "Offline storage is unavailable on this device.", 13, ShortCaseLibraryUi.MUTED, false);
        if (offlineMenu) OwnerUi.button(body, "Check connection", false, this::refresh);
    }

    private void directory() {
        boolean downloads = menu == Menu.DOWNLOADS;
        boolean systems = !downloads && group == ShortCaseChapter.Section.SYSTEM_WISE;
        ShortCaseLibraryUi.toolbar(this, "Book home", null, 0, null);
        boolean compact = ShortCaseLibraryUi.compact(this);
        if (offlineMenu && !downloads) ShortCaseLibraryUi.offlineBadge(this);
        ShortCaseLibraryUi.title(body, downloads ? "Downloads" : ShortCaseLibraryUi.group(group), compact ? 25 : 31);
        int total = count(downloads ? null : group);
        int saved = 0;
        for (ShortCaseChapter unit : ShortCaseChapter.values()) if (offline.saved(grant, unit)) saved++;
        OwnerUi.text(body, downloads ? saved + " saved on this device" : total + (systems ? " collections" : " chapters"),
                16, ShortCaseLibraryUi.MUTED, false);
        OwnerUi.gap(body, compact ? 10 : 14);
        LinearLayout results = OwnerUi.column(this);
        ShortCaseLibraryUi.filter(body, systems ? "Find a system" : "Find a chapter", groupQuery, value -> {
            groupQuery = value; groupScroll = 0; directoryRows(results, downloads);
        });
        OwnerUi.gap(body, compact ? 10 : 14); body.addView(results, -1, -2);
        directoryRows(results, downloads);
        if (downloads) accessFooter();
        if (groupScroll > 0) {
            ScrollView scroll = (ScrollView) body.getParent();
            int y = groupScroll;
            scroll.post(() -> scroll.scrollTo(0, y));
        }
    }

    private void directoryRows(LinearLayout results, boolean downloads) {
        if (!requireReaderAccess()) return;
        results.removeAllViews();
        String query = ShortCaseTopics.normalize(groupQuery);
        if (!downloads && group == ShortCaseChapter.Section.SYSTEM_WISE && query.isEmpty()) {
            collectionRanges(results);
        }
        LinearLayout list = ShortCaseLibraryUi.rows(results);
        int ordinal = 0;
        for (ShortCaseChapter unit : ShortCaseChapter.values()) {
            if (!downloads && unit.section != group) continue;
            boolean system = unit.section == ShortCaseChapter.Section.SYSTEM_WISE;
            if (system) ordinal++;
            if (!downloads && system && query.isEmpty() && (ordinal - 1) / COLLECTIONS_PER_RANGE != series) continue;
            boolean saved = offline.saved(grant, unit);
            if (offlineMenu && !saved) continue;
            String key = ShortCaseTopics.normalize(unit.title + (system ? " " + ordinal : ""));
            boolean matches = true;
            for (String word : query.split(" ")) if (!key.contains(word)) { matches = false; break; }
            if (!matches) continue;
            int image = ShortCaseLibraryUi.icon(unit);
            String sub = saved ? "Downloaded" : downloads ? "Available to download" : "";
            ShortCaseLibraryUi.row(list, unit.title, sub, image, ShortCaseLibraryUi.tint(image),
                    system && !downloads ? String.valueOf(ordinal) : "", () -> {
                groupScroll = ((ScrollView) body.getParent()).getScrollY();
                if (downloads) { manage(unit); return; }
                selected = unit; topicQuery = ""; topicIndex = topicOffset = 0;
                switchMenu(Menu.TOPICS);
            });
        }
        if (list.getChildCount() == 0) OwnerUi.text(results, "No matches", 15, ShortCaseLibraryUi.MUTED, false);
    }

    private void collectionRanges(LinearLayout results) {
        List<Integer> available = new ArrayList<>();
        int total = 0;
        for (ShortCaseChapter unit : ShortCaseChapter.values()) {
            if (unit.section != ShortCaseChapter.Section.SYSTEM_WISE) continue;
            int range = total++ / COLLECTIONS_PER_RANGE;
            if (offlineMenu && !offline.saved(grant, unit)) continue;
            if (available.isEmpty() || available.get(available.size() - 1) != range) available.add(range);
        }
        if (available.isEmpty()) return;
        if (!available.contains(series)) series = available.get(0);

        android.content.res.Configuration config = getResources().getConfiguration();
        int minWidth = Math.round(68 * Math.max(1f, config.fontScale));
        int columns = Math.max(1, Math.min(available.size(), (config.screenWidthDp - 32) / minWidth));
        LinearLayout tabs = null;
        for (int index = 0; index < available.size(); index++) {
            if (index % columns == 0) {
                if (index > 0) OwnerUi.gap(results, 4);
                tabs = OwnerUi.row(this);
                tabs.setWeightSum(columns);
                results.addView(tabs, -1, -2);
            }
            int part = available.get(index);
            int first = part * COLLECTIONS_PER_RANGE + 1;
            int last = Math.min(total, first + COLLECTIONS_PER_RANGE - 1);
            String range = first == last ? String.valueOf(first) : first + "–" + last;
            boolean selected = part == series;
            TextView tab = OwnerUi.text(this, range, 15, selected ? 0xffffffff : ShortCaseLibraryUi.INK, true);
            tab.setGravity(android.view.Gravity.CENTER);
            tab.setMinimumHeight(dp(48));
            tab.setSelected(selected);
            tab.setContentDescription((first == last ? "Collection " : "Collections ") + range);
            OwnerUi.clickable(tab, selected ? 0xff095e54 : 0xfff1efec, 10, 0, () -> {
                series = part;
                groupScroll = 0;
                directoryRows(results, false);
                ((ScrollView) body.getParent()).scrollTo(0, 0);
            });
            LinearLayout.LayoutParams param = new LinearLayout.LayoutParams(0, -2, 1);
            if (index % columns > 0) param.setMarginStart(dp(4));
            tabs.addView(tab, param);
        }
        OwnerUi.gap(results, 10);
    }

    private void manage(ShortCaseChapter unit) {
        if (!requireReaderAccess()) return;
        if (busy) return;
        saveTopicPosition();
        boolean saved = offline.saved(grant, unit);
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (saved) {
            labels.add("Read offline");
            actions.add(() -> openChapter(new ReadingPlace(unit, "", 0), true));
        }
        if (!offlineMenu) {
            labels.add("Read online");
            actions.add(() -> openChapter(new ReadingPlace(unit, "", 0), false));
        }
        if (grant != null && !offlineMenu) {
            boolean queued=StudyTransfer.pending(this,StudyTransfer.Kind.SHORT,approvedAccount,unit.name());
            labels.add(queued?"View download progress":saved?"Refresh offline copy":"Download for offline");
            actions.add(() -> download(unit));
        }
        if (saved) {
            labels.add("Remove download");
            actions.add(() -> confirmRemoval(unit));
        }
        showDialog(new android.app.AlertDialog.Builder(this).setTitle(unit.title)
                .setItems(labels.toArray(new String[0]), (dialog, index) -> actions.get(index).run())
                .setNegativeButton("Close", null));
    }

    private void topics() {
        ShortCaseChapter unit = selected;
        ShortCaseLibraryUi.toolbar(this, unit == null ? "Book home" : ShortCaseLibraryUi.group(group),
                unit == null ? null : "Downloads", R.drawable.sc_download, unit == null ? null : () -> manage(unit));
        ShortCaseLibraryUi.title(body, unit == null ? "Search the whole book" : unit.title, ShortCaseLibraryUi.compact(this) ? 25 : 29);
        if (unit != null && offline.saved(grant, unit)) OwnerUi.text(body, "Downloaded", 14, OwnerUi.TEAL, true);
        OwnerUi.gap(body, 12);
        searchTopics(unit, offlineMenu || (unit != null && offline.saved(grant, unit)), true);
    }

    private void saveTopicPosition() {
        if (topicPanel == null) return;
        topicQuery = topicPanel.query();
        topicIndex = topicPanel.first();
        topicOffset = topicPanel.offset();
    }

    private void searchTopics(ShortCaseChapter scope, boolean preferLocal) {
        searchTopics(scope, preferLocal, false);
    }

    private void searchTopics(ShortCaseChapter scope, boolean preferLocal, boolean inline) {
        if (!requireReaderAccess()) return;
        if (busy || approvedAccount.isEmpty()) return;
        String token = client.session();
        if (token.isEmpty()) { signIn(); return; }
        int version = generation;
        String account = approvedAccount;
        ShortCaseOffline.Grant origin = grant;
        ShortCaseSearchDialog search = new ShortCaseSearchDialog(this, scope, inline,
                inline ? topicQuery : "", inline ? topicIndex : 0, inline ? topicOffset : 0,
                (topic, local) -> {
                    if (inline) saveTopicPosition();
                    openSearchResult(topic, local, version, account, token, origin);
                });
        if (inline) topicPanel = search;
        Future<?> task = worker.submit(() -> loadTopics(search, scope, preferLocal, version, account, token, origin));
        search.onClose(() -> task.cancel(true));
    }

    private void openSearchResult(ShortCaseTopics.Topic topic, boolean local, int version, String account,
                                  String token, ShortCaseOffline.Grant origin) {
        if (!current(version)) return;
        if (!token.equals(client.session()) || !account.equals(approvedAccount)
                || (local && !validSearchGrant(token, origin))) { refresh(); return; }
        // Let a pending access check finish first. A denial changes the screen generation.
        if (busy) {
            timer.postDelayed(() -> openSearchResult(topic, local, version, account, token, origin), 100);
            return;
        }
        if (reader != null && chapter != null) rememberPlace();
        openChapter(new ReadingPlace(topic.chapter, topic.anchor, 0), local);
    }

    private boolean validSearchGrant(String token, ShortCaseOffline.Grant origin) {
        ShortCaseOffline.Grant now = cached(token);
        return origin != null && now != null && origin.revision == now.revision && origin.scope.equals(now.scope);
    }

    private void loadTopics(ShortCaseSearchDialog search, ShortCaseChapter scope, boolean preferLocal,
                            int version, String account, String token, ShortCaseOffline.Grant origin) {
        List<ShortCaseTopics.Topic> topics = new ArrayList<>();
        boolean local = preferLocal;
        int unreadable = 0;
        try {
            if (!ExamPolicy.allowed(this, "short-cases", account) || !token.equals(client.session())) return;
            if (!local || !disconnected()) {
                String path = local ? ShortCaseService.ACCESS : ShortCaseService.TOPICS;
                AccountClient.Result result = null;
                try { result = client.request(path, null, token); }
                catch (Exception unavailable) {
                    if (!validSearchGrant(token, origin)) throw unavailable;
                }
                if (result != null && result.status < 500) {
                    if (local && result.ok()) {
                        try { new OxfordClinicalOffline(this, client, BookEdition.EXAM).updateExamPolicy(result.body, token); }
                        catch (Exception invalid) {
                            if (token.equals(client.session())) ExamAccess.revoke(this);
                        }
                        if (!ExamPolicy.allowed(this, "short-cases", account)) {
                            runOnUiThread(() -> { if (foreground && generation == version) showExamLock(); });
                            return;
                        }
                    }
                    if (!result.ok() || (local && (!"approved".equals(result.body.optString("status"))
                            || !account.equals(result.body.optString("accountId"))
                            || origin == null || origin.revision != result.body.optInt("revision")))) {
                        final int status = result.status;
                        runOnUiThread(() -> {
                            if (!current(version) || !search.showing()) return;
                            if (status == 401) client.clearSession();
                            if (status == 401 || status == 403) { ExamAccess.revoke(this); showExamLock(); }
                            else if (status == 200) { clearExamState(); refresh(); }
                            else search.status("Could not load the topic index. Close search and try again.");
                        });
                        return;
                    }
                    if (!local) topics.addAll(ShortCaseTopics.fromCatalog(result.body, scope));
                } else local = true;
            }
            if (local) {
                if (!validSearchGrant(token, origin)) throw new IOException("Offline access unavailable");
                for (ShortCaseChapter system : ShortCaseChapter.values()) {
                    if ((scope != null && scope != system) || !offline.saved(origin, system)) continue;
                    List<ShortCaseTopics.Topic> extracted;
                    try (InputStream in = offline.open(origin, token, system)) {
                        extracted = ShortCaseTopics.fromDownload(system, in);
                    } catch (IOException error) {
                        if (Thread.currentThread().isInterrupted()) return;
                        unreadable++;
                        continue;
                    }
                    if (extracted.isEmpty()) unreadable++;
                    topics.addAll(extracted);
                }
            }
            final boolean downloaded = local;
            final int damaged = unreadable;
            runOnUiThread(() -> {
                if (!current(version) || !search.showing()) return;
                if (!token.equals(client.session()) || !account.equals(approvedAccount)
                        || (downloaded && !validSearchGrant(token, origin))) { refresh(); return; }
                search.loaded(topics, downloaded, damaged);
                timer.postDelayed(() -> verifyTopicSearch(search, version, account, token, downloaded, origin), 60_000);
            });
        } catch (Exception error) {
            runOnUiThread(() -> {
                if (current(version) && search.showing()) search.status("Topic search is unavailable. Connect to verify book access or update your download.");
            });
        }
    }

    private void verifyTopicSearch(ShortCaseSearchDialog search, int version, String account, String token,
                                   boolean downloaded, ShortCaseOffline.Grant origin) {
        if (!current(version) || !search.showing()) return;
        if (!token.equals(client.session()) || (downloaded && !validSearchGrant(token, origin))) { refresh(); return; }
        Runnable next = () -> verifyTopicSearch(search, version, account, token, downloaded, origin);
        if (downloaded && disconnected()) { timer.postDelayed(next, 60_000); return; }
        // A chapter access check may already be in progress underneath this dialog.
        if (busy) { timer.postDelayed(next, 2_000); return; }
        call(ShortCaseService.ACCESS, null, result -> {
            if (!search.showing()) return;
            if (result == null || result.status >= 500) {
                if (!downloaded || !validSearchGrant(token, origin)) { refresh(); return; }
            } else if (!result.ok() || !"approved".equals(result.body.optString("status"))
                    || !account.equals(result.body.optString("accountId"))
                    || (downloaded && result.body.optInt("revision") != origin.revision)) {
                clearExamState();
                refresh();
                return;
            }
            timer.postDelayed(next, 60_000);
        });
    }

    private void confirmRemoval(ShortCaseChapter system) {
        if (!requireReaderAccess()) return;
        if (busy || grant == null) return;
        showDialog(new android.app.AlertDialog.Builder(this).setTitle("Remove offline download?")
                .setMessage(system.title + " will still be available to read online.")
                .setNegativeButton("Cancel", null).setPositiveButton("Remove", (unused, which) -> {
                    if (!requireReaderAccess()) return;
                    StudyTransfer.cancel(this,StudyTransfer.Kind.SHORT,approvedAccount,system.name());
                    boolean removed = offline.remove(grant, system);
                    showAccess(approvedAccount);
                    message(removed ? "Download removed." : "Could not remove the download. Try again.");
                }));
    }

    private void download(ShortCaseChapter system) {
        if (!requireReaderAccess()) return;
        if (busy || grant == null) return;
        downloadCase(StudyTransfer.Kind.SHORT,system.name(),approvedAccount,()->{
            showAccess(approvedAccount);message(system.title+" is ready to read offline.");
        });
    }

    private void retry(String explanation) {
        screen(TITLE);
        message(explanation);
        OwnerUi.button(body, "Check book access", true, this::refresh);
    }

    @Override void clearContent() {
        if(fullScreen) leaveFullScreen();
        readingControls=reviewControls=null;
        if (topicPanel != null) {
            topicPanel.closePanel();
            topicPanel = null;
        }
        timer.removeCallbacksAndMessages(null);
        Chapter old = chapter;
        chapter = null;
        if (reader != null) {
            if (reader.getParent() instanceof ViewGroup) ((ViewGroup) reader.getParent()).removeView(reader);
            reader.stopLoading();
            reader.destroy();
            reader = null;
        }
        if (old != null) old.close();
        super.clearContent();
    }

    @Override public void onBackPressed() {
        if (!requireExamAccess()) { super.onBackPressed(); return; }
        if(fullScreen){leaveFullScreen();return;}
        if(ClinicalRevisionSource.launched(this)){finish();return;}
        if (reader != null && reader.canGoBack()) {
            rememberPlace();
            reader.goBack();
            return;
        }
        navigateUp();
    }

    @Override void navigateUp() {
        if(ClinicalRevisionSource.launched(this)){finish();return;}
        if (!requireExamAccess()) { super.onBackPressed(); return; }
        if (reader != null) { rememberPlace(); refresh(); return; }
        if (approvedAccount.isEmpty() || menu == Menu.HOME) { super.onBackPressed(); return; }
        if (menu == Menu.TOPICS && selected != null) switchMenu(Menu.GROUP);
        else { resetNavigation(); switchMenu(Menu.HOME); }
    }

    private SharedPreferences bookmarks() {
        return getSharedPreferences("short_case_reading_places", MODE_PRIVATE);
    }

    private ReadingPlace rememberPlace() {
        ReadingPlace place = chapter.openedAt;
        String url = reader.getUrl();
        if (chapter.loaded && url != null) {
            Uri uri = Uri.parse(url);
            if (place.system.contains(uri)) {
                place = new ReadingPlace(place.system, uri.getEncodedFragment(), reader.getScrollY());
                if(!chapter.reviewing)place.save(bookmarks(), approvedAccount);
            }
        }
        return place;
    }

    /** A local bookmark contains only an allowlisted chapter/anchor and scroll offset. */
    static final class ReadingPlace {
        final ShortCaseChapter system;
        final String anchor;
        final int offset;

        ReadingPlace(ShortCaseChapter system, String anchor, int offset) {
            this.system = system;
            this.anchor = anchor != null && anchor.matches("[A-Za-z0-9_-]{1,100}") ? anchor : "";
            this.offset = Math.max(0, offset);
        }

        // Use an allowlisted topic fragment when available, otherwise a scroll position.
        String recallId() {
            boolean topic=!anchor.isEmpty()&&!"contents".equals(anchor);
            return system.id+"."+(topic?anchor:"")+"."+(topic?0:offset/128*128);
        }

        static ReadingPlace recallPlace(String id) {
            String[] parts=id.split("\\.",-1);
            if(parts.length!=3)return null;
            ShortCaseChapter unit=ShortCaseChapter.byId(parts[0]);
            if(unit==null)return null;
            try{
                ReadingPlace place=new ReadingPlace(unit,parts[1],Integer.parseInt(parts[2]));
                return place.recallId().equals(id)?place:null;
            }catch(NumberFormatException invalid){return null;}
        }

        String label(){
            return system.title+" · "+(!anchor.isEmpty()&&!"contents".equals(anchor)
                    ?anchor.replace('-',' '):offset<128?"Start":"Position "+(offset/128+1));
        }

        String location() { return anchor.isEmpty() ? system.page : system.page + "#" + anchor; }

        void save(SharedPreferences prefs, String account) {
            if (account.isEmpty()) return;
            // Returning through the contents should keep the last topic available to resume.
            if ((anchor.isEmpty() || "contents".equals(anchor)) && prefs.contains(account + ".system")) return;
            prefs.edit().putString(account + ".system", system.id).putString(account + ".anchor", anchor)
                    .putInt(account + ".offset", offset).apply();
        }

        static ReadingPlace load(SharedPreferences prefs, String account) {
            if (account.isEmpty()) return null;
            ShortCaseChapter system = ShortCaseChapter.byId(prefs.getString(account + ".system", ""));
            if (system == null) return null;
            return new ReadingPlace(system, prefs.getString(account + ".anchor", ""), prefs.getInt(account + ".offset", 0));
        }
    }

    private void openChapter(ReadingPlace place, boolean local) {
        openChapter(place,local,null);
    }

    private void openChapter(ReadingPlace place, boolean local, RecallReview.Focus focus) {
        if (!requireReaderAccess()) return;
        if (busy) return;
        String token = client.session();
        if (token.isEmpty()) { signIn(); return; }
        if (local && !offline.saved(grant, place.system)) { refresh(); return; }
        if (local && !disconnected()) {
            message("Checking offline reading access…");
            call(ShortCaseService.ACCESS, null, result -> {
                if (result == null || result.status >= 500) {
                    if (cached(token) != null) renderChapter(place, true, token, focus);
                    else retry("Connect to renew offline book access.");
                    return;
                }
                if (!result.ok() || !"approved".equals(result.body.optString("status"))
                        || !grant.account.equals(result.body.optString("accountId"))
                        || grant.revision != result.body.optInt("revision")) {
                    if (result.ok() || result.status == 403) clearExamState();
                    refresh();
                    return;
                }
                renderChapter(place, true, token, focus);
            });
            return;
        }
        renderChapter(place, local, token, focus);
    }

    private void renderChapter(ReadingPlace place, boolean local, String token, RecallReview.Focus focus) {
        if (!requireReaderAccess()) return;
        screen(place.system.title);
        message("Opening the chapter…");
        root.removeViewAt(root.getChildCount() - 1);
        LinearLayout toolbar = (LinearLayout) root.getChildAt(0);
        toolbar.getChildAt(1).setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.Button search = new android.widget.Button(this);
        search.setText("Search");
        search.setAllCaps(false);
        search.setContentDescription("Search topics in " + place.system.title);
        search.setOnClickListener(view -> searchTopics(place.system, local));
        toolbar.addView(search, -2, dp(48));
        android.widget.Button expand=new android.widget.Button(this);
        expand.setAllCaps(false);expand.setText("Full screen");
        expand.setOnClickListener(v->enterFullScreen());
        toolbar.addView(expand,-2,dp(48));
        reader = new WebView(this);
        reader.setSaveEnabled(false);
        reader.setSaveFromParentEnabled(false);
        WebSettings settings = reader.getSettings();
        settings.setJavaScriptEnabled(false);
        settings.setDomStorageEnabled(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSupportMultipleWindows(false);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        Chapter active = new Chapter(token, place, local, grant);
        active.reviewing=focus!=null;
        returningSession = "";
        chapter = active;
        reader.setWebViewClient(new ChapterNavigation(active));
        RecallReview review=review();
        reviewControls=OwnerUi.column(this);
        root.addView(reviewControls,-1,-2);
        OwnerUi.button(reviewControls,"★ Important · Assess recall",false,()->{
            if(active!=chapter||!requireReaderAccess()||!active.loaded)return;
            ReadingPlace current=focus==null?rememberPlace():place;
            review.assess(current.recallId(),current.label(),this::showDialog);
        });
        review.navigation(reviewControls,focus,this::reviewPlace,this::refresh);
        root.addView(reader, new LinearLayout.LayoutParams(-1, 0, 1));
        reader.loadUrl(place.location());
        timer.postDelayed(() -> verifyOpenChapter(active), 60_000);
    }

    private void enterFullScreen() {
        if (!requireReaderAccess()) return;
        if (fullScreen || reader==null) return;
        fullScreen=true;
        if(reviewControls!=null)reviewControls.setVisibility(View.GONE);
        savedSystemUi=getWindow().getDecorView().getSystemUiVisibility();
        root.getChildAt(0).setVisibility(View.GONE);
        BookPageZoom.immersive(getWindow());
        reader.getSettings().setTextZoom(readingTextSize);
        readingControls=OwnerUi.row(this);root.addView(readingControls,-1,-2);
        readingAction("A−","Smaller text",()->resizeText(-25));
        readingAction("A+","Larger text",()->resizeText(25));
        readingAction("−","Zoom out",()->reader.zoomOut());
        readingAction("+","Zoom in",()->reader.zoomIn());
        readingAction("×","Close full screen",this::leaveFullScreen);
    }
    private void readingAction(String label,String description,Runnable action) {
        android.widget.Button button=OwnerUi.button(readingControls,label,false,()->{
            if(requireReaderAccess() && reader!=null)action.run();
        });
        button.setPadding(0,0,0,0);button.setMinWidth(0);button.setContentDescription(description);
        button.setLayoutParams(new LinearLayout.LayoutParams(0,dp(48),1));
    }
    private void resizeText(int change) {
        if (!requireReaderAccess()) return;
        readingTextSize=Math.max(75,Math.min(350,readingTextSize+change));
        reader.getSettings().setTextZoom(readingTextSize);
    }
    private void leaveFullScreen() {
        if (!fullScreen) return;
        fullScreen=false;
        if(reviewControls!=null)reviewControls.setVisibility(View.VISIBLE);
        getWindow().getDecorView().setSystemUiVisibility(savedSystemUi);
        if (readingControls!=null) root.removeView(readingControls);
        readingControls=null;root.getChildAt(0).setVisibility(View.VISIBLE);
        if (reader!=null) reader.getSettings().setTextZoom(100);
    }

    private void verifyOpenChapter(Chapter active) {
        if (!requireReaderAccess()) return;
        if (active != chapter) return;
        if (!active.token.equals(client.session())) { refresh(); return; }
        if (active.offline && !active.stillAuthorized()) { refresh(); return; }
        if (active.offline && disconnected()) {
            timer.postDelayed(() -> verifyOpenChapter(active), 60_000);
            return;
        }
        call(ShortCaseService.ACCESS, null, result -> {
            if (active != chapter) return;
            if (result == null || !result.ok()) {
                if (active.offline && (result == null || result.status >= 500) && active.stillAuthorized()) {
                    timer.postDelayed(() -> verifyOpenChapter(active), 60_000);
                    return;
                }
                if (result != null && result.status == 403) { clearExamState(); showExamLock(); return; }
                retry(failure(result));
                return;
            }
            String status = result.body.optString("status");
            if (!status.equals("approved")) { clearExamState(); showExamLock(); return; }
            if (!approvedAccount.equals(result.body.optString("accountId"))
                    || (grant != null && grant.revision != result.body.optInt("revision"))) {
                clearExamState(); refresh(); return;
            }
            timer.postDelayed(() -> verifyOpenChapter(active), 60_000);
        });
    }

    private final class ChapterNavigation extends WebViewClient {
        private final Chapter source;

        ChapterNavigation(Chapter value) { source = value; }

        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            if (!requireReaderAccess() || source != chapter || !request.isForMainFrame()
                    || !source.openedAt.system.contains(request.getUrl())) return true;
            if (source == chapter && source.loaded) rememberPlace();
            return false;
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            if ("data".equals(uri.getScheme()) && !request.isForMainFrame()) return null;
            if (request.isForMainFrame() && source.openedAt.system.contains(uri) && source == chapter) {
                try {
                    InputStream stream = source.open();
                    Map<String, String> headers = new HashMap<>();
                    headers.put("Cache-Control", "no-store");
                    headers.put("Content-Security-Policy", "default-src 'none'; img-src data:; style-src 'unsafe-inline'; "
                            + "base-uri 'none'; form-action 'none'; object-src 'none'; frame-src 'none'");
                    return new WebResourceResponse("text/html", "UTF-8", 200, "OK", headers, stream);
                } catch (IOException | RuntimeException error) {
                    chapterFailure(source, error);
                }
            }
            return new WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", null,
                    new ByteArrayInputStream(new byte[0]));
        }

        @Override public void onPageFinished(WebView view, String url) {
            if (source == chapter && requireReaderAccess() && source.openedAt.system.contains(Uri.parse(url))) {
                message("");
                source.loaded = true;
                int offset = source.scrollToRestore;
                source.scrollToRestore = 0;
                if (offset > 0) view.post(() -> { if (source == chapter) view.scrollTo(0, offset); });
            }
        }
    }

    private void chapterFailure(Chapter failed, Exception error) {
        runOnUiThread(() -> {
            if (!foreground || failed != chapter) return;
            if (error instanceof ShortCaseService.ChapterError) {
                int status = ((ShortCaseService.ChapterError) error).status;
                if (status == 401 || status == 403) {
                    if (failed.token.equals(client.session())) ExamAccess.revoke(this);
                    showExamLock(); return;
                }
            }
            retry(failed.offline ? "Could not read this download. Connect and update the chapter."
                    : "Could not load the complete chapter. Check your connection and try again.");
        });
    }

    /** Owns the single active stream until the renderer finishes or the screen closes. */
    private final class Chapter {
        final String token;
        private InputStream openStream;
        private boolean closed;

        final ReadingPlace openedAt;
        boolean reviewing;
        boolean loaded;
        int scrollToRestore;

        final boolean offline;
        final ShortCaseOffline.Grant origin;

        Chapter(String token, ReadingPlace place, boolean offline, ShortCaseOffline.Grant origin) {
            this.offline = offline;
            this.origin = origin;
            this.token = token;
            this.openedAt = place;
            this.scrollToRestore = place.offset;
        }

        boolean stillAuthorized() {
            if (!ExamPolicy.allowed(ShortCaseBookActivity.this, "short-cases")) return false;
            ShortCaseOffline.Grant current = cached(token);
            return current != null && origin != null && origin.revision == current.revision && origin.scope.equals(current.scope);
        }

        InputStream open() throws IOException {
            if (!token.equals(client.session()) || !ExamPolicy.allowed(ShortCaseBookActivity.this, "short-cases"))
                throw new IOException("Short Cases access required.");
            InputStream remote = offline ? ShortCaseBookActivity.this.offline.open(origin, token, openedAt.system)
                    : ShortCaseService.openChapter(client, token, openedAt.system);
            synchronized (this) {
                if (closed || this != chapter || !token.equals(client.session())
                        || !ExamPolicy.allowed(ShortCaseBookActivity.this, "short-cases")) {
                    remote.close(); throw new IOException("Reader closed");
                }
                openStream = remote;
            }
            return new FilterInputStream(remote) {
                @Override public int read(byte[] bytes, int offset, int length) throws IOException {
                    try { return super.read(bytes, offset, length); }
                    catch (IOException error) { chapterFailure(Chapter.this, error); throw error; }
                }
                @Override public int read() throws IOException {
                    try { return super.read(); }
                    catch (IOException error) { chapterFailure(Chapter.this, error); throw error; }
                }
            };
        }

        synchronized void close() {
            closed = true;
            InputStream stream = openStream;
            openStream = null;
            if (stream != null) worker.execute(() -> {
                try { stream.close(); } catch (IOException ignored) { }
            });
        }
    }
}
