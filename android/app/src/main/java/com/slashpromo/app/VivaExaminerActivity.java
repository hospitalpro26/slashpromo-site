package com.slashpromo.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.speech.RecognizerIntent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.Toast;

import org.json.JSONObject;
import java.util.ArrayList;

/** Private practice bank. The exam monitor and section lock are inherited from ShortCaseScreen. */
public final class VivaExaminerActivity extends ShortCaseScreen {
    static final String SECTION = "clinical-cases";
    static final String REVIEW = "viva.review";
    private VoiceBridge bridge;
    private static final String BRIDGE = "SlashviewViva";
    private static final int SPEECH = 7302;
    private WebView page;
    private String session, account;
    private boolean resumed, listening;
    private String transcript, speechError;
    private final VivaAssessment assessment = new VivaAssessment(this, this::active,
            (id, result) -> send("onVivaAssessment", id, result));
    private final VivaSpeaker speaker = new VivaSpeaker(this, this::active,
            error -> send("onVivaSpoken", error));

    @Override void refresh() {
        if (!requireExamAccess()) return;
        if (page != null && authorized()) return;
        options("");
    }

    private void options(String note) {
        if (!requireExamAccess()) return;
        screen("Exam Preparation");
        session = client.session();
        try {
            account = new OxfordClinicalOffline(this, client, BookEdition.EXAM).current(session);
        } catch (Exception unavailable) { showExamLock(); return; }
        if (!authorized()) { showExamLock(); return; }
        VivaCases cases = new VivaCases(this, client, account, session);
        boolean saved = cases.saved(), upgrade = cases.needsUpgrade();
        int version = generation;
        LinearLayout card = OwnerUi.card(body);
        OwnerUi.text(card, "AI Viva Examiner", 23, OwnerUi.NAVY, true);
        OwnerUi.gap(card, 8);
        OwnerUi.text(card, "Practise 100 internal medicine cases with spoken questions, follow-ups and feedback.",
                16, OwnerUi.INK, false);
        OwnerUi.gap(card, 8);
        OwnerUi.text(card, "Offline cases and revision scores are encrypted for your account on this phone. Your spoken and typed answers stay in this round.",
                14, OwnerUi.MUTED, false);
        if (upgrade) {
            OwnerUi.gap(card, 8);
            OwnerUi.text(card, "You can still practise your 8 saved cases offline. Connect to download all 100.",
                    14, OwnerUi.TEAL, true);
        }
        if (saved) OwnerUi.button(card, upgrade ? "Open 8 saved cases" : "Open saved cases",
                !upgrade, () -> load(version, cases, true, false));
        OwnerUi.button(card, upgrade ? "Upgrade to 100 cases" : saved ? "Refresh saved cases" : "Save offline and open",
                !saved || upgrade, () -> load(version, cases, false, true));
        OwnerUi.button(card, "Open without saving cases", false, () -> load(version, cases, false, false));
        if (saved) OwnerUi.button(card, "Remove saved cases", false, () -> {
            if (generation != version || busy || !authorized()) return;
            showDialog(new AlertDialog.Builder(this)
                    .setTitle("Remove saved cases?")
                    .setMessage("This removes your saved viva cases from this phone. Your revision scores will be kept.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Remove", (dialog, which) -> {
                        if (generation != version || busy || !authorized()) return;
                        try { cases.remove(); options("Saved viva cases removed."); }
                        catch (Exception error) { options("Saved cases could not be removed."); }
                    }));
        });
        message(note);
    }

    private void load(int version, VivaCases cases, boolean cached, boolean save) {
        if (busy || version != generation || !foreground) return;
        if (!authorized()) { showExamLock(); return; }
        busy = true;
        message(cached ? "Opening saved cases…" : "Downloading cases…");
        worker.execute(() -> {
            try {
                String html = cases.load(cached, save, progress -> runOnUiThread(() -> {
                    if (version == generation && busy && authorized()) message("Downloading cases · " + progress + "%");
                }));
                runOnUiThread(() -> {
                    if (version != generation || !foreground) return;
                    busy = false;
                    if (!authorized()) { showExamLock(); return; }
                    message("");
                    try { open(html); }
                    catch (RuntimeException failure) { options("Unable to open the viva. Check Android System WebView."); }
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (version != generation || !foreground) return;
                    busy = false;
                    if (error instanceof SecurityException || !authorized()) { showExamLock(); return; }
                    options(cached ? "Saved cases could not be verified. Refresh them while online."
                            : "Could not open the case set. Check your connection and try again.");
                });
            }
        });
    }

    private boolean authorized() {
        return foreground && !isFinishing() && !isDestroyed() && session != null
                && !session.isEmpty() && session.equals(client.session()) && ExamPolicy.allowed(this, SECTION, account);
    }

    private boolean active() {
        return resumed && page != null && AppLock.get(this).open() && authorized();
    }

    private void open(String html) {
        if (!authorized()) { showExamLock(); return; }
        if (!resumed || !AppLock.get(this).open()) {
            message("Reopen the cases to continue.");
            return;
        }
        root.removeView((ViewGroup) body.getParent());
        page = new WebView(this);
        page.setVisibility(View.INVISIBLE);
        page.setSaveEnabled(false);
        page.setSaveFromParentEnabled(false);
        if (Build.VERSION.SDK_INT >= 26) {
            page.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        }
        WebSettings settings = page.getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setBlockNetworkLoads(true);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setDomStorageEnabled(false);
        settings.setGeolocationEnabled(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(true);
        settings.setJavaScriptEnabled(true);
        page.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri link = request.getUrl();
                // Reference links require a user gesture and must occur verbatim in the verified case set.
                if (view == page && active() && request.isForMainFrame() && request.hasGesture()
                        && "https".equals(link.getScheme()) && link.getHost() != null
                        && html.contains("\"" + link + "\"")) {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, link)); }
                    catch (RuntimeException error) {
                        Toast.makeText(VivaExaminerActivity.this, "No browser available", Toast.LENGTH_SHORT).show();
                    }
                }
                return true;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) { return true; }
        });
        page.setDownloadListener((url, agent, disposition, type, length) -> {});
        bridge = new VoiceBridge(page);
        bridge.visible = true;
        page.addJavascriptInterface(bridge, BRIDGE);
        root.addView(page, new LinearLayout.LayoutParams(-1, 0, 1));
        // The only document loaded is the local resource. No files, frames, form posts or network subresources.
        String csp = "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; "
                + "script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; font-src data:; "
                + "base-uri 'none'; form-action 'none'; frame-src 'none'\">";
        if (!html.contains("<head>")) throw new IllegalArgumentException("Missing examiner header");
        page.loadDataWithBaseURL("https://viva.invalid/", html.replace("<head>", "<head>" + csp),
                "text/html", "UTF-8", null);
        if (active()) page.setVisibility(View.VISIBLE);
    }

    private static String quoted(String text) {
        return JSONObject.quote(text).replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
    }

    private void send(String callback, String... args) {
        if (!active()) return;
        StringBuilder js = new StringBuilder("window.").append(callback).append(" && window.")
                .append(callback).append("(");
        for (int i = 0; i < args.length; i++) {
            if (i != 0) js.append(',');
            js.append(quoted(args[i]));
        }
        page.evaluateJavascript(js.append(")").toString(), null);
    }

    /** Only the local document receives this narrow bridge. No arbitrary intents, files or network API. */
    private final class VoiceBridge {
        private final WebView source;
        // Android runs synchronous bridge calls on its bridge thread. No UI-thread waits.
        private volatile boolean visible;
        private final boolean review;
        private final VivaHistory history;
        VoiceBridge(WebView source) {
            this.source = source;
            review = getIntent() != null && getIntent().getBooleanExtra(REVIEW, false);
            history = new VivaHistory(VivaExaminerActivity.this, client, account, session, () -> visible);
        }
        @JavascriptInterface public String readHistory() { return history.read(); }
        @JavascriptInterface public boolean writeHistory(String value) { return history.write(value); }
        @JavascriptInterface public boolean preferReview() { return visible && review; }
        private void dispatch(Runnable work) {
            runOnUiThread(() -> { if (page == source && active()) work.run(); });
        }
        @JavascriptInterface public void speak(String text) { dispatch(() -> speaker.speak(text)); }
        @JavascriptInterface public void stop() { dispatch(speaker::stop); }
        @JavascriptInterface public void listen() { dispatch(VivaExaminerActivity.this::dictate); }
        @JavascriptInterface public void close() { dispatch(VivaExaminerActivity.this::finish); }
        @JavascriptInterface public boolean hasModel() { return assessment.available(); }
        @JavascriptInterface public void assess(String id, String prompt) { dispatch(() -> assessment.assess(id, prompt)); }
        @JavascriptInterface public void cancelAssessment() { dispatch(assessment::cancel); }
    }

    private void dictate() {
        if (listening) return;
        speaker.stop();
        Intent recognizer = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-GB")
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your answer to the practice case");
        listening = true;
        try { startActivityForResult(recognizer, SPEECH); }
        catch (RuntimeException error) {
            listening = false;
            send("onVivaSpeech", "", "Speech input is unavailable. Type your answer instead.");
        }
    }

    @Override protected void onActivityResult(int code, int status, Intent data) {
        super.onActivityResult(code, status, data);
        if (code != SPEECH || !listening || page == null) return;
        listening = false;
        transcript = "";
        try {
            ArrayList<String> results = status == RESULT_OK && data != null
                    ? data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS) : null;
            if (results != null && !results.isEmpty() && results.get(0) != null)
                transcript = results.get(0).trim();
        } catch (RuntimeException malformed) { /* Treat a malformed provider result as no speech. */ }
        if (transcript.length() > 5000) transcript = transcript.substring(0, 5000);
        speechError = transcript.isEmpty() ? "No speech captured. Try again or type your answer." : "";
        if (active()) deliverTranscript();
    }

    private void deliverTranscript() {
        if (transcript == null) return;
        send("onVivaSpeech", transcript, speechError);
        transcript = speechError = null;
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (page == null) return;
        if (!authorized()) { showExamLock(); return; }
        if (!active()) return;
        bridge.visible = true;
        page.onResume();
        page.setVisibility(View.VISIBLE);
        deliverTranscript();
    }

    @Override boolean pauseReader() {
        if (page == null) return false;
        if (bridge != null) bridge.visible = false;
        page.setVisibility(View.INVISIBLE);
        page.onPause();
        return true;
    }

    @Override protected void onPause() {
        resumed = false;
        assessment.cancel();
        speaker.release();
        pauseReader();
        super.onPause();
    }

    @Override void clearContent() {
        if (bridge != null) { bridge.visible = false; bridge = null; }
        assessment.cancel();
        speaker.release();
        listening = false;
        session = account = transcript = speechError = null;
        if (page != null) {
            root.removeView(page);
            page.removeJavascriptInterface(BRIDGE);
            page.stopLoading();
            page.destroy();
            page = null;
        }
        super.clearContent();
    }

    @Override public void onBackPressed() {
        if (busy && authorized()) { options(""); return; }
        if (!active()) { super.onBackPressed(); return; }
        WebView current = page;
        current.evaluateJavascript("!!(window.onVivaBack && window.onVivaBack())", handled -> {
            if (page == current && active() && !"true".equals(handled)) options("");
        });
    }

    @Override protected void onDestroy() {
        clearContent();
        super.onDestroy();
    }
}
