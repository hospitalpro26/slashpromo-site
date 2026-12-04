package com.slashpromo.app;

import android.content.SharedPreferences;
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
    private final Handler timer = new Handler(Looper.getMainLooper());
    private WebView reader;
    private volatile Chapter chapter;
    private String approvedAccount = "", returningSession = "";
    private ReadingPlace pausedPlace;

    @Override protected void onStop() {
        if (reader != null && chapter != null) {
            pausedPlace = rememberPlace();
            returningSession = chapter.token;
        }
        super.onStop();
    }

    @Override void refresh() {
        screen(TITLE);
        message("Checking book access…");
        call(ShortCaseService.ACCESS, null, result -> {
            if (result == null || !result.ok()) { retry(failure(result)); return; }
            showAccess(result.body.optString("status"), result.body.optString("accountId"));
        });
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
                    openChapter(returning);
                    return;
                }
                ReadingPlace saved = ReadingPlace.load(bookmarks(), approvedAccount);
                if (saved != null) {
                    OwnerUi.button(body, "Continue reading · " + saved.system.title, true, () -> openChapter(saved));
                }
                OwnerUi.text(body, "Systems", 20, OwnerUi.INK, true);
                for (ShortCaseChapter system : ShortCaseChapter.values()) {
                    OwnerUi.button(body, system.title, false, () -> openChapter(new ReadingPlace(system, "", 0)));
                }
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
                        showAccess(result.body.optString("status"), result.body.optString("accountId"));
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

    private void openChapter(ReadingPlace place) {
        if (busy) return;
        String token = client.session();
        if (token.isEmpty()) { signIn(); return; }
        screen(place.system.title);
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
        Chapter active = new Chapter(token, place);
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
        call(ShortCaseService.ACCESS, null, result -> {
            if (active != chapter) return;
            if (result == null || !result.ok()) { retry(failure(result)); return; }
            String status = result.body.optString("status");
            if (!status.equals("approved")) { showAccess(status, ""); return; }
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

        final ReadingPlace openedAt;
        boolean loaded;
        int scrollToRestore;

        Chapter(String token, ReadingPlace place) {
            this.token = token;
            this.openedAt = place;
            this.scrollToRestore = place.offset;
        }

        InputStream open() throws IOException {
            InputStream remote = ShortCaseService.openChapter(client, token, openedAt.system);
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
