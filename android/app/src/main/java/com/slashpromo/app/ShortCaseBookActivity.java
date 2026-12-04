package com.slashpromo.app;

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
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

public final class ShortCaseBookActivity extends ShortCaseScreen {
    private static final String TITLE = "Short Cases in Clinical Medicine";
    static final String PAGE = "https://appassets.androidplatform.net/short-cases/cardiovascular";
    private final Handler timer = new Handler(Looper.getMainLooper());
    private WebView reader;
    private volatile Chapter chapter;
    private String returningSession = "", returningFragment = "";
    private int returningScroll;

    @Override protected void onStop() {
        if (reader != null && chapter != null) {
            returningSession = chapter.token;
            String url = reader.getUrl();
            Uri uri = url == null ? null : Uri.parse(url);
            returningFragment = localPage(uri) && uri.getEncodedFragment() != null ? "#" + uri.getEncodedFragment() : "";
            returningScroll = reader.getScrollY();
        }
        super.onStop();
    }

    @Override void refresh() {
        screen(TITLE);
        message("Checking book access…");
        call(ShortCaseService.ACCESS, null, result -> {
            if (result == null || !result.ok()) { retry(failure(result)); return; }
            showAccess(result.body.optString("status"));
        });
    }

    private void showAccess(String status) {
        screen(TITLE);
        if (!"approved".equals(status) || !returningSession.equals(client.session())) returningSession = "";
        LinearLayout card = OwnerUi.card(body);
        OwnerUi.text(card, "ABM Abdullah", 21, OwnerUi.INK, true);
        OwnerUi.text(card, "Sixth Edition", 15, OwnerUi.MUTED, false);
        switch (status) {
            case "approved":
                if (!returningSession.isEmpty() && returningSession.equals(client.session())) {
                    openChapter(); return;
                }
                OwnerUi.text(body, "Systems", 20, OwnerUi.INK, true);
                OwnerUi.button(body, "Cardiovascular System", true, this::openChapter);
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
                        showAccess(result.body.optString("status"));
                    });
                });
                OwnerUi.button(body, "Check access", false, this::refresh);
                break;
            default: retry("The book access status could not be verified.");
        }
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
        if (reader != null && reader.canGoBack()) { reader.goBack(); return; }
        if (reader != null) { refresh(); return; }
        super.onBackPressed();
    }

    static boolean localPage(Uri uri) {
        return uri != null && PAGE.equals(uri.buildUpon().fragment(null).build().toString());
    }

    private void openChapter() {
        if (busy) return;
        String token = client.session();
        if (token.isEmpty()) { signIn(); return; }
        screen("Cardiovascular System");
        message("Opening the chapter…");
        root.removeViewAt(root.getChildCount() - 1);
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
        boolean returning = token.equals(returningSession);
        Chapter active = new Chapter(token, returning ? returningScroll : 0);
        String location = PAGE + (returning ? returningFragment : "");
        returningSession = "";
        chapter = active;
        reader.setWebViewClient(new ChapterNavigation(active));
        root.addView(reader, new LinearLayout.LayoutParams(-1, 0, 1));
        reader.loadUrl(location);
        timer.postDelayed(() -> verifyOpenChapter(active), 60_000);
    }

    private void verifyOpenChapter(Chapter active) {
        if (active != chapter) return;
        if (!active.token.equals(client.session())) { refresh(); return; }
        call(ShortCaseService.ACCESS, null, result -> {
            if (active != chapter) return;
            if (result == null || !result.ok()) { retry(failure(result)); return; }
            String status = result.body.optString("status");
            if (!status.equals("approved")) { showAccess(status); return; }
            timer.postDelayed(() -> verifyOpenChapter(active), 60_000);
        });
    }

    private final class ChapterNavigation extends WebViewClient {
        private final Chapter source;

        ChapterNavigation(Chapter value) { source = value; }

        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return !request.isForMainFrame() || !localPage(request.getUrl());
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            if ("data".equals(uri.getScheme()) && !request.isForMainFrame()) return null;
            if (request.isForMainFrame() && localPage(uri) && source == chapter) {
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
            if (source == chapter && localPage(Uri.parse(url))) {
                message("");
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
                if (status == 401 || status == 403) { refresh(); return; }
            }
            retry("Could not load the complete chapter. Check your connection and try again.");
        });
    }

    /** Owns the single active stream until the renderer finishes or the screen closes. */
    private final class Chapter {
        final String token;
        private InputStream openStream;
        private boolean closed;

        int scrollToRestore;

        Chapter(String token, int scrollToRestore) {
            this.token = token;
            this.scrollToRestore = scrollToRestore;
        }

        InputStream open() throws IOException {
            InputStream remote = ShortCaseService.openChapter(client, token);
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
