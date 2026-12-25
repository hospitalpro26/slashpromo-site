package com.slashpromo.app;

import android.net.ConnectivityManager;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;

/** DRs Clinical uses the same master exam monitor and Long Cases grant as the native case reader. */
public final class DrsClinicalActivity extends ShortCaseScreen {
    private static final String RESTORE_ORIGIN = "drs.readerOrigin";
    private LongCaseOffline offline;
    private WebView reader;
    private String readerAccount, readerToken, readerOrigin, restoreOrigin;
    private boolean paused, pageReady;
    private String pendingNavigation;
    private int incomingPage;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        offline = new LongCaseOffline(this, client);
        if (saved == null) {
            int page = getIntent().getIntExtra("phaseOnePage", 0);
            if (page >= 13 && page <= 99999) incomingPage = page;
        } else restoreOrigin = saved.getString(RESTORE_ORIGIN);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        // The member-scoped origin is only a hint. Never serialize the book, token or WebView.
        if (reader != null) state.putString(RESTORE_ORIGIN, readerOrigin);
        else if (restoreOrigin != null) state.putString(RESTORE_ORIGIN, restoreOrigin);
    }

    @Override boolean pauseReader() {
        if (reader == null) return false;
        reader.setVisibility(View.INVISIBLE);
        if (!paused) reader.onPause();
        paused = true;
        return true;
    }

    private boolean canResume(String account, String token) {
        // A second start or policy refresh can arrive after onResume. The
        // pause flag describes WebView state, not ownership of the document.
        return reader != null && account.equals(readerAccount) && token.equals(readerToken);
    }

    @Override void refresh() {
        if (!requireExamAccess()) return;
        String token = client.session();
        String account;
        try { account = offline.current(token); }
        catch (Exception invalid) { showExamLock(); return; }
        if (!canResume(account, token)) screen("DRs Clinical");
        else if (!paused) pauseReader(); // Keep the document hidden throughout every recheck.
        ConnectivityManager network = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (network != null && network.getActiveNetwork() == null) {
            index(account, token);
            return;
        }
        message("Checking Long Cases access…");
        call(LongCaseService.ACCESS, null, result -> {
            if (result == null || result.status >= 500 || result.status == 429) {
                index(account, token);
            } else if (result.ok() && "approved".equals(result.body.optString("status"))
                    && account.equals(result.body.optString("accountId"))) {
                index(account, token);
            } else showExamLock();
        });
    }

    private boolean allowed(String account, String token) {
        return foreground && !isFinishing() && !isDestroyed() && !token.isEmpty()
                && token.equals(client.session()) && ExamPolicy.allowed(this, "long-cases", account);
    }

    private void index(String account, String token) {
        if (!allowed(account, token)) { showExamLock(); return; }
        if (canResume(account, token)) {
            message("");
            if (paused) reader.onResume();
            paused = false;
            reader.setVisibility(View.VISIBLE);
            navigateWhenReady();
            return;
        }
        screen("DRs Clinical");
        StudySharing.section(this, "long");
        boolean saved = offline.hasDrs(account);
        if (restoreOrigin != null) {
            try {
                if (!saved || !restoreOrigin.equals(DrsClinicalPack.origin(account))) restoreOrigin = null;
            } catch (Exception invalid) { restoreOrigin = null; }
        }
        OwnerUi.label(body, "FCPS-II  /  LONG CASES");
        OwnerUi.gap(body, 12);
        LinearLayout card = OwnerUi.card(body);
        OwnerUi.text(card, "Clinical long cases", 23, OwnerUi.NAVY, true);
        OwnerUi.gap(card, 6);
        OwnerUi.text(card, "Respiratory medicine, cardiology, gastroenterology, hepatology and HIV", 18, OwnerUi.TEAL, true);
        OwnerUi.gap(card, 6);
        OwnerUi.text(card, "Browse the topic index, search headings and text, or practise the viva.",
                15, OwnerUi.MUTED, false);
        OwnerUi.gap(card, 12);
        OwnerUi.button(card, saved ? "Open saved book" : "Open book", true,
                () -> load(account, token, saved, false));
        OwnerUi.button(card, saved ? "Refresh offline copy" : "Download for offline study", false,
                () -> load(account, token, false, true));
        if (saved) OwnerUi.text(body, "Tap Refresh offline copy while online to get the latest chapters and keep your bookmarks.",
                14, OwnerUi.TEAL, false);
        OwnerUi.text(body, "Offline copies are encrypted on this device and require valid exam access.",
                14, OwnerUi.MUTED, false);
        if (saved && (incomingPage != 0 || restoreOrigin != null)) load(account, token, true, false);
    }

    private void load(String account, String token, boolean cached, boolean save) {
        if (busy) return;
        if (!allowed(account, token)) { showExamLock(); return; }
        int version = generation;
        busy = true;
        message(cached ? "Opening saved book…" : "Downloading book…");
        worker.execute(() -> {
            byte[] bytes = null;
            try {
                if (!account.equals(offline.current(token))) throw new SecurityException();
                bytes = cached ? offline.readDrs(account, token)
                        : DrsClinicalPack.fetch(token, client.deviceId(), progress ->
                            runOnUiThread(() -> {
                                if (foreground && generation == version && busy)
                                    message("Downloading book · " + progress + "%");
                            }));
                String html = DrsClinicalPack.validate(bytes);
                String origin = DrsClinicalPack.origin(account);
                if (save) offline.saveDrs(account, token, bytes);
                runOnUiThread(() -> {
                    if (!foreground || generation != version) return;
                    busy = false;
                    if (!allowed(account, token)) { showExamLock(); return; }
                    if (save) {
                        index(account, token);
                        message("100% · Saved for offline study");
                    } else open(html, origin,account,token);
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (!foreground || generation != version) return;
                    busy = false;
                    if (error instanceof SecurityException || !allowed(account, token)) {
                        showExamLock();
                        return;
                    }
                    message(cached ? "This copy could not be opened. Refresh it online."
                            : "Unable to load this book. Check your connection and try again.");
                });
            } finally {
                MlcCrypto.wipe(bytes);
            }
        });
    }

    static String navigation(int page, boolean restore) {
        if (page >= 13 && page <= 99999) {
            // The offline reader renders results synchronously. Older editions can keep the query.
            return "(function(){var q=document.getElementById('drsQuery');if(!q)return;"
                    + "q.value='" + page + "';q.dispatchEvent(new Event('input',{bubbles:true}));"
                    + "var b=document.querySelector('#dlResults button[data-read=\"" + page + "\"]');"
                    + "if(b)b.click();})()";
        }
        return restore ? "(function(){var b=document.querySelector('button.dl-resume[data-read]');"
                + "if(b)b.click();})()" : null;
    }

    private void navigateWhenReady() {
        if (pendingNavigation == null || !pageReady || paused || reader == null
                || !allowed(readerAccount, readerToken)) return;
        String script = pendingNavigation;
        pendingNavigation = null;
        reader.evaluateJavascript(script, null);
    }

    private void open(String html, String origin, String account, String token) {
        screen("DRs Clinical");
        readerAccount = account;
        readerToken = token;
        readerOrigin = origin;
        pendingNavigation = navigation(incomingPage, origin.equals(restoreOrigin));
        incomingPage = 0;
        restoreOrigin = null;
        // Keep the native toolbar and insets. The document handles its own scrolling.
        root.removeView((ViewGroup) body.getParent());
        reader = new WebView(this);
        reader.setSaveEnabled(false);
        reader.setSaveFromParentEnabled(false);
        reader.setLongClickable(false);
        reader.setOnLongClickListener(v -> true);
        WebSettings settings = reader.getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setBlockNetworkLoads(true);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setGeolocationEnabled(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(true);
        // Only local review marks and reading position, isolated by a per-member synthetic origin.
        settings.setDomStorageEnabled(true);
        settings.setJavaScriptEnabled(true);
        reader.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view,String url){
                if (view != reader) return;
                pageReady = true;
                navigateWhenReady();
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) { return true; }
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) { return true; }
        });
        reader.setDownloadListener((url, agent, disposition, type, length) -> { });
        root.addView(reader, new LinearLayout.LayoutParams(-1, 0, 1));
        reader.loadDataWithBaseURL(origin, html, "text/html", "UTF-8", null);
    }

    @Override void clearContent() {
        readerAccount = readerToken = readerOrigin = pendingNavigation = null;
        paused = pageReady = false;
        if (reader != null) {
            root.removeView(reader);
            reader.stopLoading();
            reader.destroy();
            reader = null;
        }
        super.clearContent();
    }

    @Override void clearExamState() {
        incomingPage = 0;
        restoreOrigin = null;
    }

    @Override protected void onDestroy() {
        clearContent();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        clearExamState();
        if (reader != null || busy) {
            clearContent();
            refresh();
        }
        else super.onBackPressed();
    }
}
