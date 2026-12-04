package com.slashpromo.app;

import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.os.Bundle;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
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
    private static final String TITLE = "Short Cases in Clinical Medicine";
    private final Handler timer = new Handler(Looper.getMainLooper());
    private WebView reader;
    private volatile Chapter chapter;
    private String approvedAccount = "", returningSession = "";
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
        super.onStop();
    }

    @Override void refresh() {
        screen(TITLE);
        String token = client.session();
        if (token.isEmpty()) { signIn(); return; }
        if (disconnected() && showDownloads(token)) return;
        message("Checking book access…");
        call(ShortCaseService.ACCESS, null, result -> {
            if (result == null || !result.ok()) {
                if ((result == null || result.status >= 500) && showDownloads(token)) return;
                if (result != null && result.status == 403) forgetAccess();
                retry(failure(result) + " Connect to verify or renew offline access.");
                return;
            }
            String status = result.body.optString("status");
            String account = result.body.optString("accountId");
            if ("approved".equals(status)) {
                try { grant = offline.accept(account, result.body.optInt("revision"), token); }
                catch (Exception unavailable) { grant = null; }
            } else forgetAccess();
            offlineMenu = false;
            showAccess(status, account);
        });
    }

    private boolean showDownloads(String token) {
        grant = cached(token);
        if (grant == null) return false;
        offlineMenu = true;
        showAccess("approved", grant.account);
        return true;
    }

    private void forgetAccess() {
        offline.revoke();
        grant = null;
        pausedPlace = null;
    }

    private void showAccess(String status, String accountId) {
        screen(TITLE);
        approvedAccount = "approved".equals(status) && accountId.matches("[a-f0-9]{32}") ? accountId : "";
        if (!"approved".equals(status) || !returningSession.equals(client.session())) pausedPlace = null;
        LinearLayout card = OwnerUi.card(body);
        OwnerUi.text(card, "ABM Abdullah", 21, OwnerUi.INK, true);
        OwnerUi.text(card, "Sixth Edition", 15, OwnerUi.MUTED, false);
        switch (status) {
            case "approved":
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
                break;
            case "pending":
                OwnerUi.text(body, "Awaiting owner approval", 20, OwnerUi.INK, true);
                OwnerUi.text(body, "Your personal code was accepted. Access will open here after approval.", 15, OwnerUi.MUTED, false);
                OwnerUi.button(body, "Check approval", true, this::refresh);
                break;
            case "locked": case "issued": case "revoked":
                OwnerUi.text(body, "Personal book code", 20, OwnerUi.INK, true);
                OwnerUi.text(body, status.equals("revoked") ? "Your access was revoked. Ask the owner for a new code."
                        : "Enter the code issued to your Slashview account to request approval.", 15, OwnerUi.MUTED, false);
                EditText code = new EditText(this);
                code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                code.setHint("Personal code");
                code.setSingleLine(true);
                code.setSaveEnabled(false);
                if (android.os.Build.VERSION.SDK_INT >= 26) code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
                code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
                OwnerUi.styleField(code);
                body.addView(code);
                OwnerUi.button(body, "Request access", true, () -> {
                    String value = code.getText().toString().trim();
                    if (value.isEmpty()) { code.setError("Enter your personal code."); return; }
                    message("Submitting request…");
                    call(ShortCaseService.REQUEST, ShortCaseService.changes("code", value), result -> {
                        if (result == null || !result.ok()) { message(failure(result)); return; }
                        code.setText("");
                        refresh();
                    });
                });
                OwnerUi.button(body, "Check access", false, this::refresh);
                break;
            default: retry("The book access status could not be verified.");
        }
    }

    private void readingOptions() {
        if (offlineMenu) message("Offline · showing downloaded chapters");
        ReadingPlace saved = ReadingPlace.load(bookmarks(), approvedAccount);
        if (saved != null && (!offlineMenu || offline.saved(grant, saved.system))) {
            OwnerUi.button(body, "Continue reading · " + saved.system.title, true,
                    () -> openChapter(saved, offlineMenu));
        }
        if (grant != null) {
            String date = java.text.DateFormat.getDateInstance().format(new java.util.Date(grant.expires));
            OwnerUi.text(body, "Offline access until " + date + ". Open this section online to renew.", 14, OwnerUi.MUTED, false);
        } else {
            OwnerUi.text(body, "Offline storage is unavailable on this device.", 14, OwnerUi.MUTED, false);
        }
        LinearLayout shortcuts = OwnerUi.column(this);
        body.addView(shortcuts);
        OwnerUi.button(shortcuts, "Search the book", false, () -> searchTopics(null, offlineMenu));
        ShortCaseChapter.Section visibleSection = null;
        for (ShortCaseChapter system : ShortCaseChapter.values()) {
            boolean downloaded = offline.saved(grant, system);
            if (offlineMenu && !downloaded) continue;
            if (system.section != visibleSection) {
                TextView heading = OwnerUi.text(body, system.section.title, 18, OwnerUi.INK, true);
                if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
                if (system.section == ShortCaseChapter.Section.SYSTEM_WISE && visibleSection != null) {
                    heading.setFocusableInTouchMode(true);
                    OwnerUi.button(shortcuts, "Browse system-wise short cases", false, () -> {
                        heading.requestFocus();
                        ((ScrollView) body.getParent()).smoothScrollTo(0, heading.getTop());
                    });
                }
                visibleSection = system.section;
            }
            LinearLayout card = OwnerUi.card(body);
            OwnerUi.text(card, system.title, 19, OwnerUi.INK, true);
            ReadingPlace place = new ReadingPlace(system, "", 0);
            OwnerUi.button(card, "Search this chapter", false, () -> searchTopics(system, offlineMenu));
            if (!offlineMenu) OwnerUi.button(card, "Read online", true, () -> openChapter(place, false));
            if (downloaded) {
                OwnerUi.button(card, "Read offline", offlineMenu, () -> openChapter(place, true));
                if (!offlineMenu) OwnerUi.button(card, "Update download", false, () -> download(system));
                OwnerUi.button(card, "Remove download", false, () -> confirmRemoval(system));
            } else if (grant != null) {
                OwnerUi.button(card, "Download for offline", false, () -> download(system));
            }
        }
        if (visibleSection == null) OwnerUi.text(body, "Connect to download your first chapter.", 16, OwnerUi.INK, false);
        if (offlineMenu) OwnerUi.button(body, "Check connection", false, this::refresh);
    }

    private void searchTopics(ShortCaseChapter scope, boolean preferLocal) {
        if (busy || approvedAccount.isEmpty()) return;
        String token = client.session();
        if (token.isEmpty()) { signIn(); return; }
        int version = generation;
        String account = approvedAccount;
        ShortCaseOffline.Grant origin = grant;
        ShortCaseSearchDialog search = new ShortCaseSearchDialog(this, scope, (topic, local) ->
                openSearchResult(topic, local, version, account, token, origin));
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
        return origin != null && now != null && origin.scope.equals(now.scope);
    }

    private void loadTopics(ShortCaseSearchDialog search, ShortCaseChapter scope, boolean preferLocal,
                            int version, String account, String token, ShortCaseOffline.Grant origin) {
        List<ShortCaseTopics.Topic> topics = new ArrayList<>();
        boolean local = preferLocal;
        int unreadable = 0;
        try {
            if (!local || !disconnected()) {
                String path = local ? ShortCaseService.ACCESS : ShortCaseService.TOPICS;
                AccountClient.Result result = null;
                try { result = client.request(path, null, token); }
                catch (Exception unavailable) {
                    if (!validSearchGrant(token, origin)) throw unavailable;
                }
                if (result != null && result.status < 500) {
                    if (!result.ok() || (local && (!"approved".equals(result.body.optString("status"))
                            || !account.equals(result.body.optString("accountId"))
                            || origin == null || origin.revision != result.body.optInt("revision")))) {
                        final int status = result.status;
                        runOnUiThread(() -> {
                            if (!current(version) || !search.showing()) return;
                            if (status == 401) client.clearSession();
                            if (status == 401 || status == 403 || status == 200) { forgetAccess(); refresh(); }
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
                forgetAccess();
                refresh();
                return;
            }
            timer.postDelayed(next, 60_000);
        });
    }

    private void confirmRemoval(ShortCaseChapter system) {
        if (busy || grant == null) return;
        showDialog(new android.app.AlertDialog.Builder(this).setTitle("Remove offline download?")
                .setMessage(system.title + " will still be available to read online.")
                .setNegativeButton("Cancel", null).setPositiveButton("Remove", (unused, which) -> {
                    boolean removed = offline.remove(grant, system);
                    showAccess("approved", approvedAccount);
                    message(removed ? "Download removed." : "Could not remove the download. Try again.");
                }));
    }

    private void download(ShortCaseChapter system) {
        if (busy || grant == null) return;
        String token = client.session();
        ShortCaseOffline.Grant origin = grant;
        int version = generation;
        busy = true;
        message("Downloading " + system.title + "…");
        worker.execute(() -> {
            try (ShortCaseService.ChapterStream source = ShortCaseService.openChapter(client, token, system)) {
                int[] last = {-1};
                offline.save(origin, token, system, source, source.expected, source.digest, (read, total) -> {
                    int percent = (int) (100 * read / total);
                    if (percent / 5 == last[0]) return;
                    last[0] = percent / 5;
                    runOnUiThread(() -> {
                        if (current(version)) message("Downloading " + system.title + " · " + percent + "%");
                    });
                });
                runOnUiThread(() -> {
                    if (!current(version)) return;
                    if (!token.equals(client.session())) { refresh(); return; }
                    showAccess("approved", approvedAccount);
                    message(system.title + " is ready to read offline.");
                });
            } catch (Exception error) {
                boolean denied = error instanceof ShortCaseService.ChapterError &&
                        (((ShortCaseService.ChapterError) error).status == 401 || ((ShortCaseService.ChapterError) error).status == 403);
                if (denied && token.equals(client.session())) offline.revoke();
                runOnUiThread(() -> {
                    if (!current(version)) return;
                    busy = false;
                    if (denied || !token.equals(client.session())) refresh();
                    else message("Download incomplete. Check your connection and available storage, then try again.");
                });
            }
        });
    }

    private void retry(String explanation) {
        screen(TITLE);
        message(explanation);
        OwnerUi.button(body, "Check book access", true, this::refresh);
    }

    @Override void clearContent() {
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
        if (reader != null && reader.canGoBack()) {
            rememberPlace();
            reader.goBack();
            return;
        }
        navigateUp();
    }

    @Override void navigateUp() {
        if (reader == null) { super.onBackPressed(); return; }
        rememberPlace();
        refresh();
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
                place.save(bookmarks(), approvedAccount);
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
        if (busy) return;
        String token = client.session();
        if (token.isEmpty()) { signIn(); return; }
        if (local && !offline.saved(grant, place.system)) { refresh(); return; }
        if (local && !disconnected()) {
            message("Checking offline reading access…");
            call(ShortCaseService.ACCESS, null, result -> {
                if (result == null || result.status >= 500) {
                    if (cached(token) != null) renderChapter(place, true, token);
                    else retry("Connect to renew offline book access.");
                    return;
                }
                if (!result.ok() || !"approved".equals(result.body.optString("status"))
                        || !grant.account.equals(result.body.optString("accountId"))
                        || grant.revision != result.body.optInt("revision")) {
                    if (result.ok() || result.status == 403) forgetAccess();
                    refresh();
                    return;
                }
                renderChapter(place, true, token);
            });
            return;
        }
        renderChapter(place, local, token);
    }

    private void renderChapter(ReadingPlace place, boolean local, String token) {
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
        returningSession = "";
        chapter = active;
        reader.setWebViewClient(new ChapterNavigation(active));
        root.addView(reader, new LinearLayout.LayoutParams(-1, 0, 1));
        reader.loadUrl(place.location());
        timer.postDelayed(() -> verifyOpenChapter(active), 60_000);
    }

    private void verifyOpenChapter(Chapter active) {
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
                if (result != null && result.status == 403) forgetAccess();
                retry(failure(result));
                return;
            }
            String status = result.body.optString("status");
            if (!status.equals("approved")) { forgetAccess(); showAccess(status, ""); return; }
            if (!approvedAccount.equals(result.body.optString("accountId"))
                    || (grant != null && grant.revision != result.body.optInt("revision"))) {
                forgetAccess(); refresh(); return;
            }
            timer.postDelayed(() -> verifyOpenChapter(active), 60_000);
        });
    }

    private final class ChapterNavigation extends WebViewClient {
        private final Chapter source;

        ChapterNavigation(Chapter value) { source = value; }

        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            if (!request.isForMainFrame() || !source.openedAt.system.contains(request.getUrl())) return true;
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
            if (source == chapter && source.openedAt.system.contains(Uri.parse(url))) {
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
                if (status == 401 || status == 403) { forgetAccess(); refresh(); return; }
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
            ShortCaseOffline.Grant current = cached(token);
            return current != null && origin != null && origin.scope.equals(current.scope);
        }

        InputStream open() throws IOException {
            InputStream remote = offline ? ShortCaseBookActivity.this.offline.open(origin, token, openedAt.system)
                    : ShortCaseService.openChapter(client, token, openedAt.system);
            synchronized (this) {
                if (closed || this != chapter) { remote.close(); throw new IOException("Reader closed"); }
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
